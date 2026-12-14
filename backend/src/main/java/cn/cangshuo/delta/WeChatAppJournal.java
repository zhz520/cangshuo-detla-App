package cn.cangshuo.delta;

import java.net.http.HttpHeaders;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.WeChatAppPayments.*;
import static cn.cangshuo.delta.WeChatV3.require;

/**
 * Detached transport journal, not a Spring bean or an HTTP payment endpoint.
 * Owns only wx_app_* rows. No order, posting, payment or settlement write is
 * authorized by a receipt. Only the wire verifier can supply evidence here.
 */
final class WeChatAppJournal {
    record Profile(long club,long version,String spMerchant,String credentialRef) {
        Profile {
            require(club>0 && version>0 && spMerchant!=null && spMerchant.matches("[0-9]{1,32}") &&
                credentialRef!=null && !credentialRef.isBlank());
        }
        @Override public String toString() { return "WeChat credential reference"; }
    }
    enum Stage { READY, SENDING, WAIT_QUERY, QUERYING, PAID_EVIDENCE, CLOSED_EVIDENCE, REVIEW }
    record Update(Stage stage,Launch launch) {}
    private record Lease(Attempt attempt,long revision,Stage stage,String description) {}
    private final Db db;
    private final Profile profile;
    private final WeChatAppPayments payments;
    private final TransactionTemplate tx;
    private final long leaseMicros;

    WeChatAppJournal(Db db,Profile profile,WeChatAppPayments payments,PlatformTransactionManager manager) {
        this(db,profile,payments,manager,Duration.ofSeconds(30));
    }

    WeChatAppJournal(Db db,Profile profile,WeChatAppPayments payments,PlatformTransactionManager manager,Duration ttl) {
        require(ttl.toMillis()>=1 && ttl.compareTo(Duration.ofSeconds(30))<=0);
        leaseMicros=ttl.toMillis()*1000;
        this.db=db;
        this.profile=profile;
        this.payments=payments;
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    // Original version is immutable. A retired configuration remains valid
    // for previously initiated payments, never for creating a new one.
    private static final String ORIGINAL="""
        SELECT p.club_id,p.order_id,p.action_id,p.attempt_no,p.amount_cents,o.customer_user_id,
               c.config_version,c.receiver_ref,v.app_ref,
               TIMESTAMPDIFF(SECOND,'1970-01-01 00:00:00',o.created_at)+900 expires_at_s,
               JSON_UNQUOTE(JSON_EXTRACT(o.product_snapshot_json,'$.title')) description,
               (o.order_status='WAIT_PAY' AND o.paid_at IS NULL AND o.channel_trade_no='' AND o.paid_attempt_no IS NULL
                 AND u.age_status<>'MINOR' AND p.state='PENDING_CONFIRM' AND f.state IN ('READY','SENT','UNKNOWN')
                 AND f.channel_no IS NULL) actionable
        FROM payment_attempt p JOIN trd_order o USING(club_id,order_id)
        JOIN order_contract c USING(club_id,order_id)
        JOIN fin_action f USING(club_id,order_id,action_id)
        JOIN pay_config_version v ON v.club_id=c.club_id AND v.channel=c.channel AND v.config_version=c.config_version
        JOIN usr_account u ON u.user_id=o.customer_user_id
        JOIN club_tenant t ON t.club_id=o.club_id
        WHERE p.club_id=? AND p.action_id=? AND c.config_version=? AND BINARY v.credential_ref=BINARY ?
          AND t.is_official_demo=0 AND c.client_type='APP_ANDROID' AND o.pay_scene='APP'
          AND c.channel='WECHAT_ISV_PS' AND o.pay_channel=c.channel AND p.channel=c.channel
          AND f.channel=c.channel AND f.config_version=c.config_version AND f.cfg_verified=1 AND f.kind='PAY'
          AND f.currency='CNY' AND f.amount_cents=o.pay_amount_cents AND p.amount_cents=f.amount_cents
          AND BINARY p.attempt_no=BINARY f.biz_no AND BINARY f.receiver_ref=BINARY c.receiver_ref
          AND BINARY o.sub_mchid=BINARY c.receiver_ref AND BINARY v.receiver_ref=BINARY c.receiver_ref
          AND v.is_verified=1 AND v.state IN ('ACTIVE','RETIRED') AND v.operator_id<>v.reviewer_id
        """;
    private static final String NEW_PAYMENT="""
          AND v.state='ACTIVE' AND t.club_status='ACTIVE' AND t.wechat_pay_enabled=1 AND f.state='READY'
          AND u.account_status='ACTIVE' AND o.created_at>UTC_TIMESTAMP(3)-INTERVAL 810 SECOND
          AND EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=p.club_id
              AND b.user_id=o.customer_user_id AND b.member_status='JOINED' FOR SHARE)
          AND EXISTS(SELECT 1 FROM club_payment_sub_merchant m
              WHERE m.club_id=p.club_id AND m.channel=p.channel AND BINARY m.sub_mchid=BINARY c.receiver_ref
              AND m.applyment_status='ACTIVE' AND m.profit_sharing_authorized=1 AND m.ps_circuit_broken=0
              AND m.max_profit_sharing_bps>=o.platform_fee_rate_bps
              AND m.last_ps_check_at>UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE AND m.last_ps_check_at<=UTC_TIMESTAMP(3)
              AND (m.ps_valid_until>UTC_TIMESTAMP(3) OR (m.ps_valid_until IS NULL AND m.ps_serial=0
                  AND NOT EXISTS(SELECT 1 FROM ps_activation a WHERE a.club_id=t.club_id FOR SHARE)))
              AND m.max_profit_sharing_bps BETWEEN 1 AND 10000
              AND m.max_profit_sharing_bps>=COALESCE(t.custom_fee_rate_bps,(SELECT CAST(config_value AS UNSIGNED)
                  FROM plat_system_config WHERE config_key='default_fee_bps' AND config_value REGEXP '^[0-9]{1,5}$' FOR SHARE))
              AND NOT EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=t.club_id FOR SHARE)
              AND NOT EXISTS(SELECT 1 FROM lab_ps_observation r WHERE r.club_id=t.club_id
                  AND r.config_version=v.config_version AND r.serial_no>m.ps_serial FOR SHARE) FOR SHARE)
          AND EXISTS(SELECT 1 FROM sku_admission a JOIN product_sku k USING(club_id,sku_id)
              JOIN product pr USING(club_id,product_id) JOIN product_category pc USING(club_id,category_id)
              WHERE a.club_id=p.club_id AND a.sku_id=o.sku_id AND a.client_type=c.client_type
              AND a.approved_at<=UTC_TIMESTAMP(3) AND a.revoked_at IS NULL AND k.on_sale=1
              AND pr.on_sale=1 AND pr.purchase_mode='NORMAL' AND pc.active=1 FOR SHARE)
          AND NOT EXISTS(SELECT 1 FROM fin_action x WHERE x.club_id=p.club_id AND x.order_id=p.order_id
              AND x.kind='PAY' AND x.action_id<>p.action_id AND x.state NOT IN ('CLOSED','FAILED') FOR SHARE)
        """;

    private Map<String,Object> source(long action,boolean fresh) {
        return db.find(ORIGINAL+(fresh?NEW_PAYMENT:"")+" FOR UPDATE",
            profile.club(),action,profile.version(),profile.credentialRef());
    }

    private Attempt from(Map<String,Object> row) {
        var a=new Attempt(num(row,"club_id"),num(row,"order_id"),num(row,"customer_user_id"),
            num(row,"action_id"),num(row,"config_version"),(String)row.get("app_ref"),profile.spMerchant(),
            (String)row.get("receiver_ref"),(String)row.get("attempt_no"),num(row,"amount_cents"),num(row,"expires_at_s"));
        payments.check(a);
        return a;
    }

    Attempt prepare(long action) {
        return tx.execute(status->{
            var row=source(action,true);
            require(row!=null && flag(row,"actionable"));
            var a=from(row);
            var existing=snapshot(action);
            if(existing!=null) {
                require(a.equals(existing));
                return existing;
            }
            db.update("""
                INSERT INTO wx_app_attempt(club_id,action_id,order_id,buyer_id,config_version,app_id,sp_mchid,
                  sub_mchid,attempt_no,amount_cents,expires_at_s,binding) VALUES(?,?,?,?,?,?,?,?,?,?,?,UNHEX(?))
                """,a.clubId(),action,a.orderId(),a.buyerId(),a.configVersion(),a.appId(),a.spMerchant(),
                a.subMerchant(),a.attemptNo(),a.amountCents(),a.expiresAt(),a.binding());
            db.update("INSERT INTO wx_app_dispatch(club_id,action_id,state) VALUES(?,?,'READY')",a.clubId(),action);
            return a;
        });
    }

    String ready(Attempt a) {
        var row=source(a.actionId(),true);
        require(row!=null && flag(row,"actionable") && a.equals(from(row)));
        return (String)row.get("description");
    }

    Attempt snapshot(long action) {
        var row=db.find("""
            SELECT club_id,order_id,buyer_id customer_user_id,action_id,config_version,app_id app_ref,
              sub_mchid receiver_ref,attempt_no,amount_cents,expires_at_s,LOWER(HEX(binding)) digest
            FROM wx_app_attempt a WHERE club_id=? AND action_id=? AND config_version=? AND sp_mchid=?
              AND EXISTS(SELECT 1 FROM pay_config_version v WHERE v.club_id=a.club_id AND v.channel=a.channel
                AND v.config_version=a.config_version AND BINARY v.credential_ref=BINARY ? AND v.state IN ('ACTIVE','RETIRED'))
            """,profile.club(),action,profile.version(),profile.spMerchant(),profile.credentialRef());
        if(row==null) return null;
        var a=from(row);
        require(a.binding().equals(row.get("digest")));
        return a;
    }

    private Map<String,Object> lock(long action) {
        return db.one("""
            SELECT state,revision,transaction_id,TIMESTAMPDIFF(SECOND,'1970-01-01 00:00:00',observed_paid_at) observed_paid_s,
                (next_check_at IS NULL OR next_check_at<=UTC_TIMESTAMP(3)) due
            FROM wx_app_dispatch WHERE club_id=? AND action_id=? FOR UPDATE
            """,profile.club(),action);
    }

    private void detached(long action) {
        require(db.find("SELECT 1 FROM wx_pay_member WHERE club_id=? AND action_id=?",
            profile.club(),action)==null);
    }

    private Lease claim(long action) {
        detached(action);
        var a=snapshot(action);
        require(a!=null);
        var state=lock(action);
        var stage=Stage.valueOf((String)state.get("state"));
        if(!flag(state,"due") || stage==Stage.PAID_EVIDENCE || stage==Stage.CLOSED_EVIDENCE || stage==Stage.REVIEW)
            return new Lease(a,0,stage,null);
        // Only READY can claim the original POST. Even a crash before writing
        // the socket becomes query-only once a SENDING lease has been granted.
        boolean fresh=stage==Stage.READY;
        var row=source(action,fresh);
        if(row==null || !flag(row,"actionable") || !a.equals(from(row))) {
            review(action,null);
            return new Lease(a,0,Stage.REVIEW,null);
        }
        Stage next=fresh?Stage.SENDING:Stage.QUERYING;
        db.update("""
            UPDATE wx_app_dispatch SET state=?,revision=revision+1,next_check_at=TIMESTAMPADD(MICROSECOND,?,UTC_TIMESTAMP(3))
            WHERE club_id=? AND action_id=?
            """,next.name(),leaseMicros,profile.club(),action);
        return new Lease(a,num(state,"revision")+1,next,(String)row.get("description"));
    }

    Update advance(long action) {
        require(!TransactionSynchronizationManager.isActualTransactionActive());
        Lease lease=tx.execute(status->claim(action));
        if(lease.revision()==0) return new Update(lease.stage(),null);
        if(lease.stage()==Stage.SENDING) {
            WeChatAppPayments.Prepay prepay;
            try { prepay=payments.prepay(lease.attempt(),lease.description()); }
            catch(WeChatV3.Unconfirmed unknown) { prepay=null; }
            return waitForQuery(lease,prepay);
        }
        Evidence result;
        try { result=payments.query(lease.attempt()); }
        catch(WeChatV3.Unconfirmed unknown) { return waitForQuery(lease,null); }
        return new Update(tx.execute(status->record(result,lease.revision())),null);
    }

    private Update waitForQuery(Lease lease,WeChatAppPayments.Prepay prepay) {
        return tx.execute(status->{
            long action=lease.attempt().actionId();
            var row=lock(action);
            if(prepay!=null) {
                // Even if the receipt won the race or this worker expired, the
                // authenticated ID must never be usable by another attempt.
                try {
                    db.update("""
                        INSERT INTO wx_app_prepay_owner(prepay_digest,club_id,action_id) VALUES(UNHEX(?),?,?)
                        """,prepay.fingerprint(),profile.club(),action);
                } catch(DuplicateKeyException alreadyOwned) {
                    return new Update(review(action,prepay.fingerprint()),null);
                }
            }
            if(num(row,"revision")!=lease.revision())
                return new Update(Stage.valueOf((String)row.get("state")),null);
            if(prepay==null || flag(row,"due")) {
                defer(action);
                return new Update(Stage.WAIT_QUERY,null);
            }
            var original=source(action,true);
            if(original==null || !flag(original,"actionable") || !lease.attempt().equals(from(original)))
                return new Update(review(action,null),null);
            Launch launch;
            try { launch=prepay.signFor(lease.attempt()); }
            catch(WeChatV3.Unconfirmed unknown) { return new Update(review(action,null),null); }
            // Re-read database time AFTER any lock, credential or signing delay.
            // A timed-out worker without a successor also loses release authority.
            int claimed=db.update("""
                UPDATE wx_app_dispatch SET state='WAIT_QUERY',revision=revision+1,
                    next_check_at=UTC_TIMESTAMP(3)+INTERVAL 30 SECOND
                WHERE club_id=? AND action_id=? AND state='SENDING' AND revision=? AND next_check_at>UTC_TIMESTAMP(3)
                  AND UTC_TIMESTAMP(3)<TIMESTAMPADD(SECOND,?,'1970-01-01 00:00:00')
                """,profile.club(),action,lease.revision(),lease.attempt().expiresAt());
            if(claimed==1) return new Update(Stage.WAIT_QUERY,launch);
            defer(action);
            return new Update(Stage.WAIT_QUERY,null);
        });
    }

    private void defer(long action) {
        db.update("""
            UPDATE wx_app_dispatch SET state='WAIT_QUERY',revision=revision+1,next_check_at=UTC_TIMESTAMP(3)+INTERVAL 30 SECOND
            WHERE club_id=? AND action_id=?
            """,profile.club(),action);
    }

    private Stage review(long action,String digest) {
        db.update("""
            UPDATE wx_app_dispatch SET state='REVIEW',revision=revision+1,next_check_at=NULL,
              conflict_digest=COALESCE(conflict_digest,UNHEX(?)) WHERE club_id=? AND action_id=?
            """,digest,profile.club(),action);
        return Stage.REVIEW;
    }

    private static LocalDateTime utc(Evidence evidence) {
        return evidence.paidAt()==null?null:LocalDateTime.ofInstant(evidence.paidAt(),ZoneOffset.UTC);
    }

    // A real provider transaction on a time-conflicted or otherwise held order
    // still belongs to that order. Preserve the first ownership even in REVIEW.
    private Stage conflict(Evidence evidence) {
        var a=evidence.attempt();
        if(evidence.transactionId()!=null) {
            try {
                db.update("""
                    UPDATE wx_app_dispatch SET state='REVIEW',revision=revision+1,next_check_at=NULL,
                      conflict_digest=COALESCE(conflict_digest,UNHEX(?)),
                      transaction_id=COALESCE(transaction_id,?),observed_paid_at=COALESCE(observed_paid_at,?)
                    WHERE club_id=? AND action_id=?
                    """,evidence.bodyDigest(),evidence.transactionId(),utc(evidence),a.clubId(),a.actionId());
                return Stage.REVIEW;
            } catch(DuplicateKeyException otherOwner) {
                // Do not reassign another action's transaction.
            }
        }
        return review(a.actionId(),evidence.bodyDigest());
    }

    Stage notice(HttpHeaders headers,byte[] body) {
        require(!TransactionSynchronizationManager.isActualTransactionActive());
        var evidence=payments.paymentNotice(headers,body,(sp,sub,no)->{
            var match=db.find("""
                SELECT action_id FROM wx_app_attempt WHERE club_id=? AND sp_mchid=? AND config_version=?
                AND BINARY sub_mchid=BINARY ? AND BINARY attempt_no=BINARY ?
                """,profile.club(),sp,profile.version(),sub,no);
            return match==null?null:snapshot(num(match,"action_id"));
        });
        return tx.execute(status->record(evidence,0));
    }

    private Stage record(Evidence evidence,long queryRevision) {
        var a=evidence.attempt();
        long action=a.actionId();
        detached(action);
        var row=lock(action);
        var stage=Stage.valueOf((String)row.get("state"));
        boolean stale=queryRevision!=0 && queryRevision!=num(row,"revision");
        String digest=evidence.bodyDigest();
        String receipt=evidence.eventId()!=null?"N:"+evidence.eventId():"Q:"+digest;
        try {
            db.update("""
                INSERT INTO wx_app_receipt(club_id,action_id,sp_mchid,receipt_key,payload_digest,outcome,transaction_id,paid_at)
                VALUES(?,?,?,?,UNHEX(?),?,?,?)
                """,a.clubId(),action,a.spMerchant(),receipt,digest,evidence.outcome().name(),evidence.transactionId(),
                utc(evidence));
        } catch(DuplicateKeyException duplicate) {
            var matched=db.find("""
                SELECT 1 FROM wx_app_receipt WHERE club_id=? AND action_id=? AND sp_mchid=? AND receipt_key=?
                    AND payload_digest=UNHEX(?) FOR SHARE
                """,a.clubId(),action,a.spMerchant(),receipt,digest);
            if(matched==null) return conflict(evidence);
            if(!stale && stage==Stage.QUERYING && evidence.outcome()==Outcome.PENDING) {
                defer(action);
                return Stage.WAIT_QUERY;
            }
            return stage;
        }
        if(stale && evidence.outcome()==Outcome.PENDING) return stage;
        if(stage==Stage.REVIEW || stage==Stage.READY || evidence.outcome()==Outcome.MANUAL_REVIEW)
            return conflict(evidence);
        if(stage==Stage.PAID_EVIDENCE) {
            return evidence.outcome()==Outcome.PAID && evidence.transactionId().equals(row.get("transaction_id"))
                && evidence.paidAt().getEpochSecond()==num(row,"observed_paid_s") ? stage : conflict(evidence);
        }
        if(stage==Stage.CLOSED_EVIDENCE)
            return evidence.outcome()==Outcome.CLOSED_UNPAID?stage:conflict(evidence);
        var original=source(action,false);
        if(original==null || !a.equals(from(original)) || !flag(original,"actionable"))
            return conflict(evidence);
        if(evidence.outcome()==Outcome.PENDING) {
            defer(action);
            return Stage.WAIT_QUERY;
        }
        boolean paid=evidence.outcome()==Outcome.PAID;
        if(paid && (evidence.paidAt().getEpochSecond()>=a.expiresAt() ||
            evidence.paidAt().getEpochSecond()<a.expiresAt()-900))
            return conflict(evidence);
        var next=paid?Stage.PAID_EVIDENCE:Stage.CLOSED_EVIDENCE;
        try {
            db.update("""
                UPDATE wx_app_dispatch SET state=?,revision=revision+1,next_check_at=NULL,transaction_id=?,observed_paid_at=?
                WHERE club_id=? AND action_id=?
                """,next.name(),evidence.transactionId(),utc(evidence),a.clubId(),action);
            return next;
        } catch(DuplicateKeyException belongsToDifferentAttempt) {
            return review(action,digest);
        }
    }
}
