package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.WeChatBill.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Isolated read-only comparison against the original channel evidence.
 * No endpoint, scheduler, platform report, journal or ledger writes.
 * A payment slice match is NOT a fee, refund, settlement or full audit pass.
 */
final class WeChatBillCheck {
    enum State { NOT_VERIFIABLE, REVIEW, PAYMENT_COMPONENT_MATCH }
    record Result(State state,Problem reason,Integer rows,String manifestSha256,String fileSha256) {
        @Override public String toString() { return state.name()+":"+reason.name(); }
    }
    private final Db db;
    private final WeChatAppJournal.Profile profile;
    private final WeChatV3 wire;
    private final Files files;
    private final TransactionTemplate read;

    WeChatBillCheck(Db db,WeChatAppJournal.Profile profile,WeChatV3 wire,Files files,PlatformTransactionManager manager) {
        this.db=db;
        this.profile=profile;
        this.wire=wire;
        this.files=files;
        read=new TransactionTemplate(manager);
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    Result compare(LocalDate day,Kind kind) {
        try {
            check(!TransactionSynchronizationManager.isActualTransactionActive(),Problem.SNAPSHOT);
            Scope scope=read.execute(tx->scope());
            var bill=fetch(wire,files,scope,day,kind);
            return read.execute(tx->{
                check(scope.equals(scope()),Problem.SCOPE);
                var reason=inspect(bill,scope,day,kind);
                var state=switch(reason) {
                    case PAYMENT_SLICE_ONLY -> State.PAYMENT_COMPONENT_MATCH;
                    case CHECK_REQUIRED -> State.REVIEW;
                    default -> State.NOT_VERIFIABLE;
                };
                return new Result(state,reason,bill.entries().size(),bill.manifestSha256(),bill.fileSha256());
            });
        } catch(Unavailable ex) { return new Result(State.NOT_VERIFIABLE,ex.reason,null,null,null); }
        catch(RuntimeException ex) { return new Result(State.NOT_VERIFIABLE,Problem.SNAPSHOT,null,null,null); }
    }

    Scope scope() {
        check(db.isolated(true),Problem.SNAPSHOT);
        // The manifest is scoped to a sub-merchant, NOT a club/config. Do
        // not silently partition a shared merchant or decide version reuse.
        var v=db.find("""
            SELECT v.app_ref,v.receiver_ref FROM pay_config_version v JOIN club_tenant t USING(club_id)
            WHERE v.club_id=? AND v.config_version=? AND BINARY v.channel=BINARY 'WECHAT_ISV_PS'
              AND v.is_verified=1 AND v.state IN ('ACTIVE','RETIRED') AND v.operator_id<>v.reviewer_id
              AND BINARY v.credential_ref=BINARY ? AND t.is_official_demo=0
              AND NOT EXISTS(SELECT 1 FROM pay_config_version x WHERE x.is_verified=1
                AND x.receiver_ref=v.receiver_ref AND (x.club_id<>v.club_id OR x.config_version<>v.config_version))
              AND EXISTS(SELECT 1 FROM wx_app_attempt a WHERE a.club_id=v.club_id
                AND a.config_version=v.config_version AND BINARY a.sp_mchid=BINARY ?
                AND BINARY a.sub_mchid=BINARY v.receiver_ref AND BINARY a.app_id=BINARY v.app_ref)
              AND NOT EXISTS(SELECT 1 FROM wx_app_attempt a WHERE a.club_id=v.club_id
                AND a.config_version=v.config_version AND BINARY a.sp_mchid<>BINARY ?)
            """,profile.club(),profile.version(),profile.credentialRef(),profile.spMerchant(),profile.spMerchant());
        check(v!=null,Problem.SCOPE);
        return new Scope(profile.club(),profile.version(),(String)v.get("app_ref"),profile.spMerchant(),
            (String)v.get("receiver_ref"));
    }

    private Problem inspect(Verified bill,Scope s,LocalDate day,Kind kind) {
        var start=LocalDateTime.ofInstant(day.atStartOfDay(ZONE).toInstant(),ZoneOffset.UTC);
        var end=start.plusDays(1);
        boolean trade=kind==Kind.TRADE_ALL;
        boolean review=false,unknown=false,discount=false,refund=false;
        Map<String,Entry> paid=new HashMap<>();
        List<Entry> related=new ArrayList<>();
        for(var e:bill.entries()) {
            discount|=e.discounted();
            refund|=e.type()==Type.CUSTOMER_REFUND;
            if(e.type()==Type.PAY) paid.put(e.transaction(),e);
            else related.add(e);
        }
        if(trade) {
            var originals=db.list("""
                SELECT r.transaction_id,a.attempt_no,LOWER(HEX(a.binding)) attach,a.amount_cents,
                  TIMESTAMPDIFF(SECOND,'1970-01-01',r.paid_at) moment,
                """+VALID+"""
                   AS confirmed
                """+SOURCE+"""
                 WHERE a.club_id=? AND a.config_version=? AND r.outcome='PAID' AND r.paid_at>=? AND r.paid_at<?
                 LIMIT 20001
                """,s.app(),s.service(),s.sub(),s.club(),s.version(),start,end);
            check(originals.size()<=MAX_ROWS,Problem.LIMIT);
            for(var row:originals) {
                if(!flag(row,"confirmed")) unknown=true;
                var e=paid.remove(row.get("transaction_id"));
                review|=e==null || !e.actionNo().equals(row.get("attempt_no")) || !e.binding().equals(row.get("attach"))
                    || e.face()!=num(row,"amount_cents") || e.time()!=num(row,"moment");
            }
            review|=!paid.isEmpty();
            // A local pay with no usable original event or an unresolved
            // attempt overlapping this date prevents a complete match.
            unknown|=db.number("""
                SELECT COUNT(*) FROM trd_order o
                WHERE o.club_id=? AND o.sub_mchid=? AND o.pay_channel='WECHAT_ISV_PS'
                  AND o.paid_at>=? AND o.paid_at<?
                """,s.club(),s.sub(),start,end)!=originals.size();
            unknown|=ambiguousAttempt(db,s,start,end);
            unknown|=db.find("""
                SELECT 1 FROM fin_action f JOIN trd_order o USING(club_id,order_id)
                LEFT JOIN wx_app_attempt a USING(club_id,order_id,action_id)
                WHERE f.club_id=? AND f.config_version=? AND f.kind='PAY' AND f.channel='WECHAT_ISV_PS'
                  AND a.action_id IS NULL AND f.state NOT IN ('CLOSED','FAILED')
                  AND ((o.created_at>=? AND o.created_at<?) OR (o.paid_at>=? AND o.paid_at<?))
                LIMIT 1
                """,s.club(),s.version(),start.minusSeconds(899),end,start,end)!=null;
        } else {
            // Local split completion is only a discrepancy signal: it need
            // not be the upstream booking time. Never infer settlement.
            long local=db.number("""
                SELECT COUNT(*) FROM trd_wechat_profit_sharing ps JOIN trd_order o USING(club_id,order_id)
                WHERE ps.club_id=? AND ps.sub_mchid=? AND o.paid_config_version=? AND o.pay_channel='WECHAT_ISV_PS'
                  AND ps.actual_split_cents>0 AND ps.split_completed_at>=? AND ps.split_completed_at<?
                """,s.club(),s.sub(),s.version(),start,end);
            review|=local!=related.stream().filter(e->e.type()==Type.SPLIT_AND_UNFREEZE).count();
        }
        // Non-payment legs may relate to orders paid on earlier days.
        // Page by merchant action digest; never interpolate provider fields in SQL.
        for(int i=0;i<related.size();i+=128) {
            var page=related.subList(i,Math.min(i+128,related.size()));
            var legs=legs(s,page);
            for(var e:page) {
                var leg=legs.get(e.actionNo());
                if(leg==null || !matches(e,leg)) review=true;
                else if(!flag(leg,"confirmed") || !"SUCCESS".equals(leg.get("state"))) unknown=true;
                else if(e.type()==Type.SPLIT_AND_UNFREEZE || e.type()==Type.UNFREEZE) {
                    var completed=(LocalDateTime)leg.get("split_completed_at");
                    if(completed==null) unknown=true;
                    else if(completed.isBefore(start) || !completed.isBefore(end)) review=true;
                }
            }
        }
        if(review) return Problem.CHECK_REQUIRED;
        if(unknown) return Problem.UNKNOWN_STATE;
        if(!trade) return Problem.SHARING_NOT_SETTLED;
        if(refund) return Problem.REFUND_INITIATED;
        if(discount) return Problem.DISCOUNT;
        return Problem.PAYMENT_SLICE_ONLY;
    }

    // The original 900-second payment window and the Shanghai statement
    // day are half-open. A late signed payment can be outside that window.
    // Dispatch retains only the FIRST observed payment; cover each terminal
    // receipt independently, including a conflict after CLOSED_UNPAID.
    static boolean ambiguousAttempt(Db db,Scope s,LocalDateTime start,LocalDateTime end) {
        return db.find("""
            SELECT 1 FROM wx_app_attempt a
            JOIN payment_attempt p USING(club_id,order_id,action_id)
            JOIN fin_action f USING(club_id,order_id,action_id)
            LEFT JOIN wx_app_dispatch d USING(club_id,action_id)
            LEFT JOIN wx_app_resolution r USING(club_id,order_id,action_id)
            LEFT JOIN wx_app_review w USING(club_id,action_id)
            LEFT JOIN wx_app_receipt q ON q.club_id=a.club_id AND q.action_id=a.action_id AND q.outcome<>'PENDING'
            WHERE a.club_id=? AND a.config_version=?
              AND ((a.expires_at_s>? AND a.expires_at_s<?)
                OR (d.observed_paid_at>=? AND d.observed_paid_at<?)
                OR (q.paid_at>=? AND q.paid_at<?) OR (r.paid_at>=? AND r.paid_at<?))
              AND (r.action_id IS NULL OR w.action_id IS NOT NULL OR d.action_id IS NULL
                OR d.state='REVIEW' OR d.conflict_digest IS NOT NULL OR q.action_id IS NULL
                OR BINARY a.app_id<>BINARY ? OR BINARY a.sp_mchid<>BINARY ? OR BINARY a.sub_mchid<>BINARY ?
                OR r.binding<>a.binding OR r.sp_mchid<>a.sp_mchid OR r.sp_mchid<>q.sp_mchid
                OR r.receipt_key<>q.receipt_key OR r.receipt_digest<>q.payload_digest OR r.outcome<>q.outcome
                OR NOT (r.paid_at<=>q.paid_at) OR NOT (r.transaction_id<=>q.transaction_id)
                OR NOT (r.paid_at<=>d.observed_paid_at) OR NOT (r.transaction_id<=>d.transaction_id)
                OR (r.outcome='CLOSED_UNPAID' AND
                    (d.state<>'CLOSED_EVIDENCE' OR f.state<>'CLOSED' OR p.state<>'CLOSED_UNPAID'))
                OR (r.outcome='PAID' AND
                    (d.state<>'PAID_EVIDENCE' OR f.state<>'SUCCESS' OR p.state<>'PAID_CONFIRMED')))
            LIMIT 1
            """,s.club(),s.version(),start.toEpochSecond(ZoneOffset.UTC),end.toEpochSecond(ZoneOffset.UTC)+900,
            start,end,start,end,start,end,s.app(),s.service(),s.sub())!=null;
    }

    private Map<String,Map<String,Object>> legs(Scope s,List<Entry> page) {
        String slots=String.join(",",Collections.nCopies(page.size(),"?"));
        var args=new ArrayList<Object>(List.of(s.app(),s.service(),s.sub(),s.club(),s.version()));
        for(var e:page) args.add(WeChatV3.digest(e.actionNo().getBytes(UTF_8)));
        var rows=db.list("""
            SELECT r.transaction_id,a.attempt_no,LOWER(HEX(a.binding)) attach,a.amount_cents,
              x.kind,x.biz_no,x.parent_no,x.channel_no,x.amount_cents leg_amount,x.state,
              psh.out_order_no,psh.wx_order_id,psh.wx_transaction_id,psh.order_pay_amount_cents,
              psh.actual_split_cents,psh.split_completed_at,l.leg,t.refund_amount_cents,
            """+VALID+"""
               AS confirmed
            """+SOURCE+"""
            JOIN fin_action x ON x.club_id=a.club_id AND x.order_id=a.order_id
              AND x.config_version=a.config_version AND BINARY x.channel=BINARY a.channel
              AND x.cfg_verified=1 AND BINARY x.receiver_ref=BINARY a.sub_mchid AND BINARY x.currency=BINARY 'CNY'
            LEFT JOIN trd_wechat_profit_sharing psh ON psh.club_id=a.club_id AND psh.order_id=a.order_id
              AND BINARY psh.sub_mchid=BINARY a.sub_mchid
            LEFT JOIN refund_leg l ON l.club_id=a.club_id AND l.order_id=a.order_id AND l.action_id=x.action_id
            LEFT JOIN trd_order_refund t ON t.club_id=l.club_id AND t.order_id=l.order_id AND t.refund_id=l.refund_id
            WHERE a.club_id=? AND a.config_version=? AND r.outcome='PAID'
              AND x.kind IN ('SPLIT_AND_UNFREEZE','UNFREEZE','COMMISSION_RETURN','CUSTOMER_REFUND')
              AND SHA2(x.biz_no,256) IN (
            """+slots+") LIMIT 129",args.toArray());
        check(rows.size()<=128,Problem.LIMIT);
        Map<String,Map<String,Object>> byNo=new HashMap<>();
        for(var row:rows) check(byNo.put((String)row.get("biz_no"),row)==null,Problem.UNKNOWN_STATE);
        return byNo;
    }

    private static boolean matches(Entry e,Map<String,Object> row) {
        if(!e.transaction().equals(row.get("transaction_id")) || !e.providerNo().equals(row.get("channel_no"))) return false;
        if(e.type()==Type.CUSTOMER_REFUND) return e.type().name().equals(row.get("kind"))
            && e.type().name().equals(row.get("leg")) && e.merchantOrder().equals(row.get("attempt_no"))
            && e.binding().equals(row.get("attach")) && e.merchantOrder().equals(row.get("parent_no"))
            && e.face()==num(row,"leg_amount") && e.face()==num(row,"refund_amount_cents");
        if(!e.transaction().equals(row.get("wx_transaction_id")) || e.face()!=num(row,"order_pay_amount_cents")
            || e.face()!=num(row,"amount_cents")) return false;
        if(e.type()==Type.COMMISSION_RETURN) return e.type().name().equals(row.get("kind"))
            && e.type().name().equals(row.get("leg")) && row.get("out_order_no").equals(row.get("parent_no"))
            && e.amount()==num(row,"leg_amount");
        if(!e.actionNo().equals(row.get("out_order_no")) || !e.providerNo().equals(row.get("wx_order_id"))
            || !row.get("attempt_no").equals(row.get("parent_no"))) return false;
        // Unfreeze releases the remainder; the local request holds the split
        // amount, not the released amount. Never claim proof of the remainder.
        if(e.type()==Type.UNFREEZE) return Set.of("UNFREEZE","SPLIT_AND_UNFREEZE").contains(row.get("kind"));
        return e.type().name().equals(row.get("kind")) && e.amount()==num(row,"leg_amount")
            && e.amount()==num(row,"actual_split_cents");
    }

    static final String SOURCE="""
        FROM wx_app_attempt a JOIN wx_app_resolution r USING(club_id,order_id,action_id,sp_mchid)
        JOIN wx_app_dispatch d USING(club_id,action_id)
        JOIN trd_order o USING(club_id,order_id)
        JOIN order_contract c USING(club_id,order_id)
        JOIN payment_attempt p USING(club_id,order_id,action_id)
        JOIN fin_action f USING(club_id,order_id,action_id)
        LEFT JOIN wx_app_review w USING(club_id,action_id)
        """;
    static final String EVIDENCE="""
         AND r.binding=a.binding AND w.action_id IS NULL AND r.transaction_id=d.transaction_id
         AND NOT EXISTS (SELECT 1 FROM wx_app_receipt q WHERE q.club_id=a.club_id AND q.action_id=a.action_id
              AND q.outcome<>'PENDING' AND (q.sp_mchid<>r.sp_mchid OR q.receipt_key<>r.receipt_key))
         AND r.paid_at=d.observed_paid_at AND d.state='PAID_EVIDENCE' AND d.conflict_digest IS NULL
         AND BINARY a.channel=BINARY 'WECHAT_ISV_PS' AND BINARY a.currency=BINARY 'CNY'
         AND BINARY c.channel=BINARY a.channel AND c.verified=1 AND c.config_version=a.config_version
         AND BINARY c.client_type=BINARY 'APP_ANDROID' AND BINARY c.receiver_ref=BINARY a.sub_mchid
         AND o.customer_user_id=a.buyer_id AND BINARY o.sub_mchid=BINARY a.sub_mchid
         AND BINARY o.pay_scene=BINARY 'APP' AND BINARY o.pay_channel=BINARY a.channel
         AND o.paid_at=r.paid_at AND o.paid_config_version=a.config_version AND o.pay_amount_cents=a.amount_cents
         AND BINARY o.paid_attempt_no=BINARY a.attempt_no AND BINARY o.channel_trade_no=BINARY r.transaction_id
         AND p.state='PAID_CONFIRMED' AND BINARY p.attempt_no=BINARY a.attempt_no AND p.amount_cents=a.amount_cents
         AND BINARY p.channel=BINARY a.channel AND BINARY f.channel=BINARY a.channel
         AND f.cfg_verified=1 AND f.config_version=a.config_version AND BINARY f.receiver_ref=BINARY a.sub_mchid
         AND BINARY f.kind=BINARY 'PAY' AND BINARY f.currency=BINARY 'CNY' AND f.state='SUCCESS'
         AND f.parent_no IS NULL AND f.amount_cents=a.amount_cents AND BINARY f.biz_no=BINARY a.attempt_no
         AND BINARY f.channel_no=BINARY r.transaction_id
         AND BINARY f.evidence_ref=BINARY CONCAT('WX_APP:',a.sp_mchid,':',r.receipt_key)
        """;
    static final String VALID="""
        (BINARY a.app_id=BINARY ? AND BINARY a.sp_mchid=BINARY ? AND BINARY a.sub_mchid=BINARY ?
        """+EVIDENCE+")";
}
