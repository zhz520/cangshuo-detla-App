package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.WeChatV3.*;
import cn.cangshuo.delta.WeChatAppJournal.Profile;
import cn.cangshuo.delta.WeChatAppPayments.Attempt;

/**
 * Explicitly constructed, isolated APP reconciliation. No bean, endpoint, job,
 * production transport or caller-supplied financial result. A verified original
 * receipt and two distinct authenticated GETs are required. Nothing here
 * books merchant cash, settles a split, releases a wallet or approves a refund.
 */
final class WeChatAppReconciliation {
    enum Result { PENDING, PAID, CLOSED_UNPAID, REVIEW }
    // Only in-memory, original signed encrypted notices. Never accept decoded
    // fields as evidence, and never log or persist the envelope.
    record Envelope(HttpHeaders headers,byte[] bytes) {
        Envelope {
            require(headers!=null && bytes!=null && bytes.length<=LIMIT);
            bytes=bytes.clone();
        }
        @Override public byte[] bytes() { return bytes.clone(); }
        @Override public String toString() { return "Captured encrypted notice"; }
    }
    private record Observation(String key,String digest,String outcome,String transaction,Long paid) {}
    private record Proof(String bodyDigest,String signatureDigest,String nonceDigest,
                         String transcriptDigest,long timestamp,boolean matches) {
        boolean independentOf(Proof prior) {
            return !signatureDigest.equals(prior.signatureDigest) && !nonceDigest.equals(prior.nonceDigest)
                && !transcriptDigest.equals(prior.transcriptDigest);
        }
        boolean fresh(long now) { return Math.abs(now-timestamp)<300; }
    }
    private record Checks(Proof notice,Proof first,Proof second) {
        boolean fresh(long now) { return first.fresh(now) && second.fresh(now) && (notice==null || notice.fresh(now)); }
        String disagreement(Observation original) {
            if(notice!=null && !notice.matches() || !first.matches() || !second.matches()) return "SIGNED_MISMATCH";
            if(!second.independentOf(first)) return "SIGNATURE_REPLAY";
            if(second.timestamp()<first.timestamp()) return "SIGNATURE_REORDER";
            // An earlier query omitted its payer_total snapshot in V020. A matching
            // signed body recovers the exact original amount. A notice instead
            // needs its own original, re-authenticated encrypted envelope.
            if(notice==null && !first.bodyDigest().equals(original.digest())
                && !second.bodyDigest().equals(original.digest())) return "INVALID_RECEIPT";
            return null;
        }
    }

    private final Db db;
    private final Profile profile;
    private final String app;
    private final WeChatV3 wire;
    private final TransactionTemplate tx;
    private final Function<String,Envelope> captured;

    WeChatAppReconciliation(Db db,Profile profile,String app,WeChatV3 wire,PlatformTransactionManager manager) {
        this(db,profile,app,wire,manager,key->null);
    }

    WeChatAppReconciliation(Db db,Profile profile,String app,WeChatV3 wire,PlatformTransactionManager manager,
                            Function<String,Envelope> captured) {
        require(profile.spMerchant().equals(wire.merchant()));
        this.captured=Objects.requireNonNull(captured);
        this.db=db;
        this.profile=profile;
        this.app=app;
        this.wire=wire;
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    // A trusted worker supplies only an action ID relative to its fixed profile.
    // No arbitrary order IDs, stage flags, decoded payments or amounts accepted.
    Result reconcile(long action) {
        require(!TransactionSynchronizationManager.isActualTransactionActive());
        require(db.isolated(false));
        require(db.find("SELECT 1 FROM wx_pay_member WHERE club_id=? AND action_id=?",profile.club(),action)==null);
        Attempt a=snapshot(action);
        var stage=dispatch(action,false);
        if(stage.get("held")!=null) return Result.REVIEW;
        if(!conflict(stage) && !terminal(stage)) return Result.PENDING;
        Observation original=receipt(action);
        if(conflict(stage) || !consistent(stage,original) || stage.get("resolved")!=null || otherReceipt(action,original)!=null)
            return tx.execute(status->apply(a,original,null));
        Checks checks;
        try {
            Proof notice=null;
            if(original.key().startsWith("N:")) {
                var source=captured.apply(original.key());
                if(source==null) return Result.PENDING;
                var authenticated=wire.authenticate(source.headers(),source.bytes(),"TRANSACTION.SUCCESS","transaction");
                require(original.digest().equals(authenticated.bodyDigest()) && original.key().equals("N:"+authenticated.eventId()));
                notice=inspect(a,original,source.headers(),source.bytes(),authenticated.plaintext());
                if(!notice.matches()) return mismatch(action,notice);
            }
            var first=confirm(a,original);
            if(!first.matches()) return mismatch(action,first);
            var second=confirm(a,original);
            checks=new Checks(notice,first,second);
        } catch(Unconfirmed unknown) { return Result.PENDING; }
        return tx.execute(status->apply(a,original,checks));
    }

    private Result mismatch(long action,Proof proof) {
        return tx.execute(status->{
            require(db.isolated(true));
            var stage=dispatch(action,true);
            if(stage.get("held")!=null) return Result.REVIEW;
            return hold(action,"SIGNED_MISMATCH",proof.bodyDigest(),proof);
        });
    }

    private Attempt snapshot(long action) {
        var r=db.find("""
            SELECT a.*,LOWER(HEX(a.binding)) fingerprint FROM wx_app_attempt a
            JOIN pay_config_version v ON v.club_id=a.club_id AND v.channel=a.channel AND v.config_version=a.config_version
            WHERE a.club_id=? AND a.action_id=? AND a.config_version=? AND a.sp_mchid=? AND BINARY a.app_id=BINARY ?
              AND BINARY a.channel=BINARY 'WECHAT_ISV_PS' AND BINARY a.currency=BINARY 'CNY'
              AND BINARY v.credential_ref=BINARY ? AND BINARY v.app_ref=BINARY a.app_id
              AND BINARY v.receiver_ref=BINARY a.sub_mchid AND v.is_verified=1
              AND v.operator_id<>v.reviewer_id AND v.state IN ('ACTIVE','RETIRED')
            """,profile.club(),action,profile.version(),profile.spMerchant(),app,profile.credentialRef());
        require(r!=null);
        var a=new Attempt(profile.club(),num(r,"order_id"),num(r,"buyer_id"),action,profile.version(),app,
            profile.spMerchant(),(String)r.get("sub_mchid"),(String)r.get("attempt_no"),num(r,"amount_cents"),num(r,"expires_at_s"));
        require(a.binding().equals(r.get("fingerprint")));
        return a;
    }

    private Map<String,Object> dispatch(long action,boolean lock) {
        if(lock) db.one("SELECT action_id FROM wx_app_dispatch WHERE club_id=? AND action_id=? FOR UPDATE",
            profile.club(),action);
        return db.one("""
            SELECT d.state,d.transaction_id,LOWER(HEX(d.conflict_digest)) conflict,x.action_id held,y.outcome resolved,
                TIMESTAMPDIFF(SECOND,'1970-01-01 00:00:00',d.observed_paid_at) paid,
                MICROSECOND(d.observed_paid_at) fraction
            FROM wx_app_dispatch d LEFT JOIN wx_app_review x USING(club_id,action_id)
              LEFT JOIN wx_app_resolution y USING(club_id,action_id)
            WHERE d.club_id=? AND d.action_id=?
            """,profile.club(),action);
    }

    private Observation receipt(long action) {
        var r=db.find("""
            SELECT receipt_key,LOWER(HEX(payload_digest)) digest,outcome,transaction_id,
              TIMESTAMPDIFF(SECOND,'1970-01-01 00:00:00',paid_at) paid
            FROM wx_app_receipt WHERE club_id=? AND action_id=? AND sp_mchid=? AND outcome<>'PENDING'
              AND (paid_at IS NULL OR MICROSECOND(paid_at)=0)
            ORDER BY recorded_at,receipt_key LIMIT 1
            """,profile.club(),action,profile.spMerchant());
        if(r==null) return null;
        return new Observation((String)r.get("receipt_key"),(String)r.get("digest"),(String)r.get("outcome"),
            (String)r.get("transaction_id"),r.get("paid")==null?null:num(r,"paid"));
    }

    // V020 retains only a digest for each distinct terminal envelope. A
    // second one may hide another payer_total even when time and transaction ID
    // agree. Never choose a convenient receipt or load an unbounded history.
    private String otherReceipt(long action,Observation original) {
        var row=db.find("""
            SELECT LOWER(HEX(payload_digest)) fingerprint FROM wx_app_receipt
            WHERE club_id=? AND action_id=? AND sp_mchid=? AND outcome<>'PENDING'
              AND receipt_key<>? LIMIT 1
            """,profile.club(),action,profile.spMerchant(),original.key());
        return row==null?null:(String)row.get("fingerprint");
    }

    private static boolean conflict(Map<String,Object> stage) {
        return "REVIEW".equals(stage.get("state")) || stage.get("conflict")!=null;
    }

    private static boolean terminal(Map<String,Object> stage) {
        return "PAID_EVIDENCE".equals(stage.get("state")) || "CLOSED_EVIDENCE".equals(stage.get("state"));
    }

    private static boolean consistent(Map<String,Object> stage,Observation original) {
        if(original==null) return false;
        boolean query=original.key().equals("Q:"+original.digest());
        if("CLOSED_EVIDENCE".equals(stage.get("state")))
            return query && "CLOSED_UNPAID".equals(original.outcome()) && original.transaction()==null;
        return (query || original.key().matches("N:[a-zA-Z0-9_-]{1,36}")) && "PAID_EVIDENCE".equals(stage.get("state"))
            && "PAID".equals(original.outcome()) && original.transaction().equals(stage.get("transaction_id"))
            && original.paid()==num(stage,"paid") && num(stage,"fraction")==0;
    }

    // Independent GET only. Signature verification and transport errors are
    // nonterminal. An authenticated but contradictory body is a permanent hold.
    private Proof confirm(Attempt a,Observation original) {
        String path="/v3/pay/partner/transactions/out-trade-no/"+a.attemptNo()
            +"?sp_mchid="+a.spMerchant()+"&sub_mchid="+a.subMerchant();
        var reply=wire.exchange(path,null,200);
        return inspect(a,original,reply.headers(),reply.body(),null);
    }

    private Proof inspect(Attempt a,Observation original,HttpHeaders headers,byte[] raw,JsonNode decrypted) {
        String signature=headers.firstValue("Wechatpay-Signature").orElseThrow();
        String timestamp=headers.firstValue("Wechatpay-Timestamp").orElseThrow();
        String nonce=headers.firstValue("Wechatpay-Nonce").orElseThrow();
        byte[] prefix=(timestamp+"\n"+nonce+"\n").getBytes(StandardCharsets.US_ASCII);
        byte[] transcript=Arrays.copyOf(prefix,prefix.length+raw.length+1);
        System.arraycopy(raw,0,transcript,prefix.length,raw.length);
        transcript[transcript.length-1]='\n';
        boolean matches;
        try { matches=match(a,original,decrypted==null?parse(raw):decrypted); }
        catch(Unconfirmed | DateTimeParseException invalid) { matches=false; }
        return new Proof(digest(raw),digest(Base64.getDecoder().decode(signature)),
            digest(nonce.getBytes(StandardCharsets.US_ASCII)),digest(transcript),Long.parseLong(timestamp),matches);
    }

    private boolean match(Attempt a,Observation original,JsonNode result) {
        if(!a.appId().equals(text(result,"sp_appid")) || result.has("sub_appid")
            || !a.spMerchant().equals(text(result,"sp_mchid")) || !a.subMerchant().equals(text(result,"sub_mchid"))
            || !a.attemptNo().equals(text(result,"out_trade_no")) || !"APP".equals(text(result,"trade_type"))
            || !a.binding().equals(text(result,"attach"))) return false;
        var amount=result.path("amount");
        var total=amount.path("total");
        var actual=amount.path("payer_total");
        if(!total.isIntegralNumber() || !total.canConvertToLong() || total.longValue()!=a.amountCents()
            || !"CNY".equals(text(amount,"currency"))) return false;
        if(amount.has("payer_total") && (!actual.isIntegralNumber() || !actual.canConvertToLong())) return false;
        if(amount.has("payer_currency") && !"CNY".equals(text(amount,"payer_currency"))) return false;
        if("CLOSED_UNPAID".equals(original.outcome()))
            return "CLOSED".equals(text(result,"trade_state")) && !result.has("transaction_id")
                && !result.has("success_time") && (!amount.has("payer_total") || actual.longValue()==0);
        // Discounts need separate channel evidence before automatic application.
        String time=text(result,"success_time");
        return "SUCCESS".equals(text(result,"trade_state")) && "CNY".equals(text(amount,"payer_currency"))
            && actual.isIntegralNumber() && actual.longValue()==a.amountCents()
            && original.transaction().matches("[0-9]{1,32}") && original.transaction().equals(text(result,"transaction_id"))
            && time.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(Z|[+-][0-9]{2}:[0-9]{2})")
            && original.paid()==OffsetDateTime.parse(time).toEpochSecond();
    }

    private Result hold(long action,String reason,String digest) {
        return hold(action,reason,digest,null);
    }

    private Result hold(long action,String reason,String digest,Object evidence) {
        db.update("""
            INSERT INTO wx_app_review(club_id,action_id,reason,conflict_digest,proofs) VALUES(?,?,?,UNHEX(?),?)
            """,profile.club(),action,reason,digest,Checkout.json(evidence));
        return Result.REVIEW;
    }

    private Result apply(Attempt a,Observation original,Checks checks) {
        require(db.isolated(true));
        long action=a.actionId();
        var stage=dispatch(action,true);
        if(stage.get("held")!=null) return Result.REVIEW;
        if(conflict(stage)) return hold(action,"CONFLICT",(String)stage.get("conflict"));
        if(!terminal(stage)) return Result.PENDING;
        if(!consistent(stage,original)) return hold(action,"INVALID_RECEIPT",null);
        // The V020 writer also locks dispatch before inserting a receipt.
        // Recheck even on replay after a completed resolution.
        String other=otherReceipt(action,original);
        if(other!=null) return hold(action,"MULTIPLE_TERMINALS",other,checks);
        if(checks==null)
            return stage.get("resolved")==null?Result.PENDING:Result.valueOf((String)stage.get("resolved"));
        // An earlier concurrent worker may have committed. Its immutable result
        // must never erase contradictory signed evidence observed in flight.
        var proof=checks.second();
        String mismatch=checks.disagreement(original);
        if(mismatch!=null) return hold(action,mismatch,proof.bodyDigest(),checks);
        if(stage.get("resolved")!=null) return Result.valueOf((String)stage.get("resolved"));
        long now=db.jdbcTime().toEpochSecond(ZoneOffset.UTC);
        if(!checks.fresh(now)) return Result.PENDING;
        boolean paid="PAID".equals(original.outcome());
        if(!eligible(a)) return hold(action,"INELIGIBLE",proof.bodyDigest());
        if(!a.equals(snapshot(action)) || !source(a,original))
            return hold(action,"ORIGINAL",proof.bodyDigest());
        LocalDateTime time=paid?LocalDateTime.ofEpochSecond(original.paid(),0,ZoneOffset.UTC):null;
        List<Map<String,Object>> locks=paid?db.list("""
            SELECT lock_id,cs_staff_id FROM cs_boss_lock_record
            WHERE club_id=? AND boss_user_id=? AND locked_at<=? AND expire_at>?
              AND lock_status IN ('ACTIVE','EXPIRED') ORDER BY lock_id LIMIT 2 FOR UPDATE
            """,a.clubId(),a.buyerId(),time,time):List.of();
        if(locks.size()>1) return hold(action,"AMBIGUOUS_LOCK",proof.bodyDigest());
        // Re-check freshness after any contention on the order/account locks.
        now=db.jdbcTime().toEpochSecond(ZoneOffset.UTC);
        if(!checks.fresh(now)) return Result.PENDING;
        if(paid && (original.paid()>now || original.paid()>checks.first().timestamp() || original.paid()>=a.expiresAt()
            || original.paid()<a.expiresAt()-900)) return hold(action,"ORIGINAL",proof.bodyDigest());
        save(a,original,checks,time,locks.isEmpty()?null:locks.getFirst());
        return Result.valueOf(original.outcome());
    }

    private boolean source(Attempt a,Observation original) {
        String instruction=new WeChatIsv.Instruction("PAY",a.attemptNo(),a.amountCents(),a.configVersion(),
            a.subMerchant(),null).toString();
        return db.find("""
            SELECT 1 FROM trd_order o JOIN order_contract c USING(club_id,order_id)
            JOIN payment_attempt p USING(club_id,order_id)
            JOIN fin_action f USING(club_id,order_id,action_id)
            JOIN pay_config_version v ON v.club_id=c.club_id AND v.channel=c.channel AND v.config_version=c.config_version
            WHERE o.club_id=? AND o.order_id=? AND o.customer_user_id=? AND p.action_id=? AND c.config_version=?
              AND BINARY v.credential_ref=BINARY ? AND BINARY v.app_ref=BINARY ? AND BINARY v.receiver_ref=BINARY ?
              AND v.is_verified=1 AND v.state IN ('ACTIVE','RETIRED') AND v.operator_id<>v.reviewer_id
              AND c.verified=1 AND BINARY c.client_type=BINARY 'APP_ANDROID' AND BINARY c.channel=BINARY 'WECHAT_ISV_PS'
              AND BINARY v.channel=BINARY c.channel
              AND BINARY o.pay_scene=BINARY 'APP' AND BINARY o.pay_channel=BINARY c.channel AND BINARY o.order_status=BINARY 'WAIT_PAY'
              AND o.paid_at IS NULL AND o.paid_attempt_no IS NULL AND o.channel_trade_no='' AND o.paid_config_version IS NULL
              AND o.settled_status='UNSETTLED' AND o.refund_pending_cents=0 AND o.refunded_online_cents=0
              AND BINARY c.receiver_ref=BINARY v.receiver_ref AND BINARY o.sub_mchid=BINARY c.receiver_ref
              AND o.pay_amount_cents=? AND p.amount_cents=o.pay_amount_cents AND f.amount_cents=p.amount_cents
              AND BINARY p.channel=BINARY c.channel AND BINARY f.channel=BINARY c.channel AND BINARY p.attempt_no=BINARY ?
              AND BINARY f.kind=BINARY 'PAY' AND BINARY f.currency=BINARY 'CNY' AND f.parent_no IS NULL AND f.request_digest=UNHEX(?)
              AND f.config_version=c.config_version AND f.cfg_verified=1 AND BINARY f.receiver_ref=BINARY c.receiver_ref
              AND BINARY f.biz_no=BINARY p.attempt_no AND p.state='PENDING_CONFIRM' AND p.occupied=1
              AND f.state IN ('READY','SENT','UNKNOWN') AND f.channel_no IS NULL AND f.evidence_ref IS NULL
              AND TIMESTAMPDIFF(SECOND,'1970-01-01 00:00:00',o.created_at)+900=?
              AND (? IS NULL OR TIMESTAMPDIFF(SECOND,'1970-01-01 00:00:00',p.created_at)<=?)
              AND NOT EXISTS (SELECT 1 FROM fin_action z WHERE z.club_id=o.club_id AND z.order_id=o.order_id
                    AND z.action_id<>p.action_id AND z.state NOT IN ('CLOSED','FAILED') FOR SHARE)
              AND NOT EXISTS (SELECT 1 FROM fin_action z WHERE z.kind='PAY' AND z.channel=c.channel
                    AND z.channel_no=? FOR SHARE)
              AND NOT EXISTS (SELECT 1 FROM trd_order_refund r WHERE r.club_id=o.club_id AND r.order_id=o.order_id FOR SHARE)
            FOR UPDATE
            """,a.clubId(),a.orderId(),a.buyerId(),a.actionId(),a.configVersion(),profile.credentialRef(),a.appId(),
            a.subMerchant(),a.amountCents(),a.attemptNo(),digest(instruction.getBytes(StandardCharsets.UTF_8)),
            a.expiresAt(),original.paid(),original.paid(),original.transaction())!=null;
    }

    boolean groupEligible(Attempt a,WeChatPayProvider.Line line) {
        return eligible(a) && a.equals(snapshot(a.actionId()))
            && source(a,new Observation(null,null,null,line.transaction(),line.paid()));
    }

    // Caller has authenticated a complete, ordered group twice, persisted its
    // envelope proof and locked every child. Reuse the V022 business CAS.
    void applyMember(WeChatPayProvider.Group group,Attempt a,WeChatPayProvider.Line line,
                     String outcome,String receipt,String digest,String signature,
                     WeChatPayProvider.Signature first,WeChatPayProvider.Signature second,
                     Map<String,Object> lock) {
        require(db.isolated(true) && db.find("""
            SELECT 1 FROM wx_pay_member m JOIN wx_pay_proof y USING(club_id,group_no)
            WHERE m.club_id=? AND m.action_id=? AND m.group_no=? AND y.outcome=?
             AND y.signature_digest=UNHEX(?) AND y.second_signature_digest=UNHEX(?) FOR SHARE
            """,a.clubId(),a.actionId(),group.number(),outcome,first.signature(),second.signature())!=null);
        Proof notice=signature==null?null:new Proof(digest,signature,null,null,0,true);
        var checks=new Checks(notice,childProof(group,a,first),childProof(group,a,second));
        var original=new Observation(receipt,digest,outcome,line.transaction(),line.paid());
        save(a,original,checks,line.paid()==null?null:LocalDateTime.ofEpochSecond(line.paid(),0,ZoneOffset.UTC),lock);
    }

    private static Proof childProof(WeChatPayProvider.Group group,Attempt a,WeChatPayProvider.Signature value) {
        return new Proof(value.body(),value.forMember(group,a),value.nonce(),value.transcript(),value.signed(),true);
    }

    private boolean eligible(Attempt a) {
        return db.find("""
            SELECT 1 FROM club_tenant t JOIN club_member_binding b USING(club_id) JOIN usr_account u USING(user_id)
            JOIN plat_system_config m ON m.config_key='maintenance_enabled'
            WHERE t.club_id=? AND b.user_id=? AND t.is_official_demo=0 AND t.club_status='ACTIVE'
              AND b.member_status='JOINED' AND u.account_status='ACTIVE' AND u.age_status<>'MINOR'
              AND LOWER(m.config_value) IN ('0','false')
              AND NOT EXISTS (SELECT 1 FROM usr_delete_request q WHERE q.pending_user_id=u.user_id FOR SHARE)
            FOR SHARE
            """,a.clubId(),a.buyerId())!=null;
    }

    private void save(Attempt a,Observation r,Checks checks,LocalDateTime time,Map<String,Object> lock) {
        long club=a.clubId(),action=a.actionId(),order=a.orderId();
        boolean paid=time!=null;
        var first=checks.first();
        var second=checks.second();
        require(db.update("""
            INSERT INTO wx_app_resolution(club_id,action_id,order_id,sp_mchid,receipt_key,receipt_digest,binding,
              notice_signature_digest,query_digest,signature_digest,nonce_digest,transcript_digest,query_signed_s,
              second_query_digest,second_signature_digest,second_nonce_digest,second_transcript_digest,second_signed_s,
              outcome,transaction_id,paid_at)
            VALUES(?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),?,
                   UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),?,?,?,?)
            """,club,action,order,a.spMerchant(),r.key(),r.digest(),a.binding(),
            checks.notice()==null?null:checks.notice().signatureDigest(),
            first.bodyDigest(),first.signatureDigest(),first.nonceDigest(),first.transcriptDigest(),first.timestamp(),
            second.bodyDigest(),second.signatureDigest(),second.nonceDigest(),second.transcriptDigest(),second.timestamp(),
            r.outcome(),r.transaction(),time)==1);
        require(db.update("""
            UPDATE payment_attempt SET state=? WHERE club_id=? AND order_id=? AND action_id=?
              AND BINARY attempt_no=BINARY ? AND state='PENDING_CONFIRM'
            """,paid?"PAID_CONFIRMED":"CLOSED_UNPAID",club,order,action,a.attemptNo())==1);
        require(db.update("""
            UPDATE fin_action SET state=?,channel_no=?,evidence_ref=?,next_check_at=NULL
            WHERE club_id=? AND order_id=? AND action_id=? AND kind='PAY'
              AND state IN ('READY','SENT','UNKNOWN') AND channel_no IS NULL
            """,paid?"SUCCESS":"CLOSED",r.transaction(),"WX_APP:"+a.spMerchant()+":"+r.key(),club,order,action)==1);
        if(!paid) return;
        Object staff=lock==null?null:lock.get("cs_staff_id");
        Object lockId=lock==null?null:lock.get("lock_id");
        require(db.update("""
            UPDATE trd_order SET paid_at=?,paid_attempt_no=?,paid_config_version=?,channel_trade_no=?,
              attribution_cs_staff_id=?,attribution_lock_id=?,order_status='WAIT_GRAB'
            WHERE club_id=? AND order_id=? AND customer_user_id=? AND order_status='WAIT_PAY'
              AND paid_at IS NULL AND paid_attempt_no IS NULL AND channel_trade_no=''
            """,time,a.attemptNo(),a.configVersion(),r.transaction(),staff,lockId,club,order,a.buyerId())==1);
        if(lock!=null) {
            require(db.update("""
                UPDATE cs_boss_lock_record SET matched_order_count=matched_order_count+1,
                    matched_pay_cents=matched_pay_cents+?,cooldown_until=NULL
                WHERE club_id=? AND lock_id=? AND boss_user_id=? AND cs_staff_id=?
                """,a.amountCents(),club,lockId,a.buyerId(),staff)==1);
            require(db.update("""
                INSERT INTO cs_performance_ledger(perf_id,club_id,cs_staff_id,order_id,refund_id,
                  lock_id,event_type,amount_delta_cents,idempotency_key,occurred_at)
                VALUES(?,?,?,?,0,?,'ORDER_PAID',?,?,?)
                """,id(),club,staff,order,lockId,a.amountCents(),order+":0",time)==1);
        }
    }
}
