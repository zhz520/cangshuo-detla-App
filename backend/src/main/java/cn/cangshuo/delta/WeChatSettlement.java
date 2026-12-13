package cn.cangshuo.delta;

import java.time.LocalDateTime;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.Api.require;
import static cn.cangshuo.delta.WeChatSettlementWire.*;

/** Single-claim outbox for original refunds, sharing, unfreeze and returns. */
final class WeChatSettlement {
    private final Db db;
    private final Settlement settlement;
    private final WeChatAppJournal.Profile profile;
    private final WeChatSettlementWire channel;
    private final WeChatV3 wire;
    private final TransactionTemplate tx;

    WeChatSettlement(Db db,Settlement settlement,WeChatAppJournal.Profile profile,WeChatV3 wire,
                     PlatformTransactionManager manager) {
        require(profile.spMerchant().equals(wire.merchant()),40907);
        this.wire=wire; this.db=db; this.settlement=settlement; this.profile=profile; this.channel=new WeChatSettlementWire(wire);
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    private record Claim(Action action,boolean first,LocalDateTime lease) {}
    private Map<String,Object> lock(long action) {
        require(db.isolated(true),40907);
        db.one("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0 FOR UPDATE",profile.club());
        return db.one("""
            SELECT * FROM fin_action WHERE club_id=? AND config_version=? AND action_id=?
              AND kind IN ('CUSTOMER_REFUND','SPLIT_AND_UNFREEZE','UNFREEZE','COMMISSION_RETURN')
              AND channel='WECHAT_ISV_PS' FOR UPDATE
            """,profile.club(),profile.version(),action);
    }
    private Map<String,Object> order(Map<String,Object> f) {
        return db.one("""
            SELECT o.*,c.config_version,c.receiver_ref FROM trd_order o JOIN order_contract c USING(club_id,order_id)
            WHERE o.club_id=? AND o.order_id=? FOR UPDATE
            """,profile.club(),f.get("order_id"));
    }

    private static final String ELIGIBLE=Settlement.NO_DISPUTE+"""
        AND ((o.order_status='COMPLETED' AND o.refunded_online_cents<o.pay_amount_cents)
          OR (o.order_status='REFUNDED' AND o.refunded_online_cents=o.pay_amount_cents))
        AND NOT EXISTS (SELECT 1 FROM trd_wechat_profit_sharing p WHERE p.club_id=o.club_id AND p.order_id=o.order_id)
        AND NOT
        """+WeChatHold.BLOCKED;

    List<Long> mature() {
        return tx.execute(t->{
            require(db.isolated(true),40907);
            return db.list("""
                SELECT o.order_id FROM trd_order o WHERE o.club_id=? AND o.paid_config_version=?
                  AND o.settled_status='PENDING' AND o.wx_share_after<=UTC_TIMESTAMP(3)
                """+ELIGIBLE+" ORDER BY o.wx_share_after,o.order_id LIMIT 64",
                profile.club(),profile.version()).stream().map(r->num(r,"order_id")).toList();
        });
    }

    // Do not reserve a discount or create a split until the observation
    // period has elapsed. Recheck disputes and claim the first POST together.
    void release(long orderId) {
        require(!TransactionSynchronizationManager.isActualTransactionActive(),40907);
        Claim claim=tx.execute(t->{
            require(db.isolated(true),40907);
            long club=profile.club();
            db.one("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0 FOR UPDATE",club);
            var order=order(Map.of("order_id",orderId));
            if(db.find("""
                SELECT 1 FROM trd_order o WHERE o.club_id=? AND o.order_id=? AND o.paid_config_version=?
                  AND o.settled_status='PENDING' AND o.wx_share_after<=UTC_TIMESTAMP(3)
                """+ELIGIBLE+" FOR UPDATE",club,orderId,profile.version())==null) return null;
            WeChatOriginal.parent(db,club,orderId);
            WeChatHold.verifyReceipts(db,club,orderId,num(order,"refunded_online_cents"));
            if("REFUNDED".equals(order.get("order_status"))) {
                // No channel funds remain to split. The merchant still owes innocent workers.
                settlement.releaseEarnings(club,orderId);
                return null;
            }
            return claim(settlement.reserveSplit(club,order));
        });
        send(claim);
    }

    void follow(long id) {
        require(!TransactionSynchronizationManager.isActualTransactionActive(),40907);
        send(tx.execute(t->claim(id)));
    }

    private Claim claim(long id) {
        var f=lock(id);
        boolean first="READY".equals(f.get("state"));
        if(!first && !"UNKNOWN".equals(f.get("state")) && !("SENT".equals(f.get("state"))
            && f.get("next_check_at") instanceof LocalDateTime until && !until.isAfter(db.jdbcTime()))) return null;
        var a=WeChatOriginal.lock(db,profile,f,order(f));
        var now=db.jdbcTime();
        var lease=now.plusSeconds(45);
        if(first && a.kind().equals("CUSTOMER_REFUND")) {
            var providerClock=LocalDateTime.ofEpochSecond(wire.now(),0,java.time.ZoneOffset.UTC);
            if(!inWindow(a.paidAt(),now) || !inWindow(a.paidAt(),providerClock)) {
                require(db.update("""
                    UPDATE fin_action SET state='DISPUTED',next_check_at=NULL,evidence_ref=?
                    WHERE club_id=? AND action_id=? AND state='READY'
                    ""","WX_REFUND_WINDOW:"+a.no(),a.club(),id)==1,40907);
                return null;
            }
        }
        db.update("UPDATE fin_action SET state='SENT',next_check_at=? WHERE club_id=? AND action_id=?",
            lease,a.club(),id);
        return new Claim(a,first,lease);
    }

    // Conservative clock check: leave the entire dispatch lease inside the original year.
    static boolean inWindow(long paidAt,LocalDateTime now) {
        var paid=LocalDateTime.ofEpochSecond(paidAt,0,java.time.ZoneOffset.UTC);
        return !paid.isAfter(now) && paid.isAfter(now.plusSeconds(45).minusYears(1));
    }

    // Recheck the lease immediately before outbound I/O. A suspended sender
    // must not issue a POST once another worker is already querying this id.
    private boolean currentSender(Claim claim) {
        return Boolean.TRUE.equals(tx.execute(t->{
            var a=claim.action();
            var f=lock(a.id());
            var now=db.jdbcTime();
            if(!"SENT".equals(f.get("state")) || !claim.lease().equals(f.get("next_check_at"))
                || !now.isBefore(claim.lease())) return false;
            return !"CUSTOMER_REFUND".equals(a.kind()) || (inWindow(a.paidAt(),now)
                && inWindow(a.paidAt(),LocalDateTime.ofEpochSecond(wire.now(),0,java.time.ZoneOffset.UTC)));
        }));
    }

    private void send(Claim claim) {
        if(claim==null) return;
        if(claim.first()) {
            if(!currentSender(claim)) return; // stay SENT; recovery may query only
            try {
                var reply=channel.submit(claim.action());
                if(reply!=null && !observe(claim.action(),reply,"POST")) return;
            } catch(WeChatV3.Unconfirmed ex) { /* uncertain acceptance: query only */ }
        }
        Proof proof;
        try { proof=channel.confirm(claim.action()); }
        catch(WeChatV3.Unconfirmed ex) { proof=null; }
        if(proof!=null && !observe(claim.action(),proof,"QUERY")) return;
        var observed=proof;
        tx.executeWithoutResult(t->commit(claim,observed));
    }

    // A stale worker cannot move funds, but its signed evidence is still
    // material. Commit it first even when the lease or business state changed.
    private boolean observe(Action a,Proof proof,String source) {
        return Boolean.TRUE.equals(tx.execute(t->{
            var f=lock(a.id());
            if(db.find("""
                SELECT 1 FROM wx_settlement_observation WHERE club_id=? AND action_id=? AND signature_digest=UNHEX(?)
                """,a.club(),a.id(),proof.signature())==null)
                db.update("""
                    INSERT INTO wx_settlement_observation(club_id,order_id,action_id,source_kind,outcome,
                        result_digest,body_digest,signature_digest,nonce_digest)
                    VALUES(?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?))
                    """,a.club(),a.order(),a.id(),source,proof.state(),proof.normalized(),proof.digest(),
                    proof.signature(),proof.nonce());
            if("CONFLICT".equals(proof.state()) || db.find("""
                SELECT 1 FROM wx_settlement_observation WHERE club_id=? AND action_id=?
                  AND (outcome='CONFLICT' OR result_digest<>UNHEX(?)) LIMIT 1
                """,a.club(),a.id(),proof.normalized())!=null) {
                if(Set.of("READY","SENT","UNKNOWN").contains(f.get("state"))) db.update("""
                    UPDATE fin_action SET state='DISPUTED',evidence_ref=?,next_check_at=NULL
                    WHERE club_id=? AND action_id=?
                    ""","WX_CONFLICT:"+proof.digest(),a.club(),a.id());
                return false;
            }
            return true;
        }));
    }

    private void commit(Claim claim,Proof proof) {
        var a=claim.action();
        var f=lock(a.id());
        if(!"SENT".equals(f.get("state")) || !claim.lease().equals(f.get("next_check_at"))
            || !claim.lease().isAfter(db.jdbcTime())) return;
        var o=order(f);
        require(a.equals(WeChatOriginal.lock(db,profile,f,o)),40907);
        // A terminal POST can corroborate a query but cannot substitute
        // for one. Releasing a buyer's reserved quota needs two independent
        // signed queries, never one CLOSED or two replays of the same reply.
        if(proof==null || db.find("""
            SELECT 1 FROM wx_settlement_observation WHERE club_id=? AND action_id=?
              AND source_kind='QUERY' AND signature_digest=UNHEX(?) AND result_digest=UNHEX(?)
            """,a.club(),a.id(),proof.signature(),proof.normalized())==null
            || "CLOSED".equals(proof.state()) && db.number("""
                SELECT COUNT(DISTINCT nonce_digest) FROM wx_settlement_observation
                WHERE club_id=? AND action_id=? AND source_kind='QUERY' AND outcome='CLOSED'
                """,a.club(),a.id())<2) {
            db.update("""
                UPDATE fin_action SET state='UNKNOWN',next_check_at=UTC_TIMESTAMP(3)+INTERVAL 30 SECOND
                  WHERE club_id=? AND action_id=?
                """,a.club(),a.id());
            return;
        }
        db.update("""
            INSERT INTO wx_settlement_proof(club_id,order_id,action_id,payment_id,kind,action_no,parent_no,provider_no,
                amount_cents,outcome,instruction_digest,body_digest,signature_digest,observed_at,completed_at,detail_no,
                unfreeze_detail,unfrozen_cents)
            VALUES(?,?,?,?,?,?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),?,?,?,?,?)
            """,a.club(),a.order(),a.id(),a.payment(),a.kind(),a.no(),a.parent(),proof.provider(),a.amount(),
            proof.state(),a.fingerprint(),proof.digest(),proof.signature(),proof.observed(),proof.completed(),
            proof.detail(),proof.release(),a.unfreeze());
        boolean ok="SUCCESS".equals(proof.state());
        require(db.update("""
            UPDATE fin_action SET state=?,channel_no=?,evidence_ref=?,next_check_at=NULL
            WHERE club_id=? AND action_id=? AND state='SENT' AND next_check_at=? AND next_check_at>UTC_TIMESTAMP(3)
            """,ok?"SUCCESS":"FAILED",proof.provider(),"WX_SETTLEMENT:"+proof.digest(),a.club(),a.id(),claim.lease())==1,40907);
        if(!ok) {
            require("CUSTOMER_REFUND".equals(a.kind()) && db.update("""
                UPDATE trd_order_refund SET refund_status='FAILED',channel_refund_no=?
                WHERE club_id=? AND order_id=? AND refund_id=? AND refund_status='PROCESSING_ONLINE'
                """,proof.provider(),a.club(),a.order(),a.refund())==1,40907);
            return;
        }
        settlement.channelSuccess(o,a.kind(),a.refund(),a.amount(),proof.provider(),proof.completed());
        if(a.amount()>0) WeChatPosting.append(db,a.club(),a.id(),a.kind(),a.sub(),a.amount(),proof.completed());
        if(a.unfreeze()>0) WeChatPosting.append(db,a.club(),a.id(),"UNFREEZE",a.sub(),a.unfreeze(),proof.completed());
    }

    List<Long> due() {
        return tx.execute(t->{
            require(db.isolated(true),40907);
            return db.list("""
                SELECT action_id FROM fin_action WHERE club_id=? AND config_version=? AND channel='WECHAT_ISV_PS'
                  AND kind IN ('CUSTOMER_REFUND','SPLIT_AND_UNFREEZE','UNFREEZE','COMMISSION_RETURN')
                  AND (state='READY' OR (state IN ('SENT','UNKNOWN') AND next_check_at<=UTC_TIMESTAMP(3)))
                ORDER BY next_check_at,action_id LIMIT 64
                """,profile.club(),profile.version()).stream().map(f->num(f,"action_id")).toList();
        });
    }
}
