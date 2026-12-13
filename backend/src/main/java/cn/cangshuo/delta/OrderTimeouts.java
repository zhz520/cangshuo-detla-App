package cn.cangshuo.delta;

import java.util.*;
import java.util.function.Consumer;
import org.slf4j.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.Api.require;

@Service
class OrderTimeouts {
    private static final Logger log=LoggerFactory.getLogger(OrderTimeouts.class);
    private final Db db;
    private final Settlement settlement;
    private final BoosterTeam teams;
    private final boolean isolated;
    private final TransactionTemplate tx;

    OrderTimeouts(Db db,Settlement settlement,BoosterTeam teams,Optional<WeChatIsv> channel,
                  PlatformTransactionManager manager) {
        this.db=db; this.settlement=settlement; this.teams=teams;
        this.isolated=channel.orElse(null) instanceof LocalIsv;
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    int expireLocks(long club) {
        return db.update("""
            UPDATE cs_boss_lock_record l JOIN club_tenant t USING(club_id)
            SET l.lock_status='EXPIRED',l.cooldown_until=IF(l.matched_order_count=0,
                TIMESTAMPADD(MINUTE,t.cs_lock_cooldown_minutes,l.expire_at),NULL)
            WHERE l.club_id=? AND l.lock_status='ACTIVE' AND l.expire_at<=UTC_TIMESTAMP(3)
            """,club);
    }

    // The adapter is not a proof of non-payment. An unresolved payment attempt
    // OR instruction stays pending until the channel confirms closure.
    private static final String UNPAID="""
        FROM trd_order o WHERE o.club_id=? AND o.order_status='WAIT_PAY'
          AND o.created_at<=UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE
          AND NOT EXISTS (SELECT 1 FROM payment_attempt p WHERE p.club_id=o.club_id AND p.order_id=o.order_id AND p.occupied=1)
        """+Trade.NO_OPEN_PAY_SQL;
    private static final String DEMO_UNPAID="""
        FROM demo_order o WHERE o.club_id=? AND o.channel='DEMO_SIMULATED' AND o.status='WAIT_PAY'
          AND o.paid_at IS NULL AND o.created_at<=UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE
          AND EXISTS (SELECT 1 FROM club_tenant WHERE club_id=o.club_id AND is_official_demo=1)
        """;

    void cancelDue(long club) {
        candidates(club,false,UNPAID,order->{
            long oid=num(order,"order_id");
            if(db.find("SELECT 1 FROM payment_attempt WHERE club_id=? AND order_id=? AND occupied=1 FOR UPDATE",club,oid)!=null) return;
            int changed=db.update("""
                UPDATE trd_order o SET order_status='CANCELLED'
                WHERE o.club_id=? AND o.order_id=? AND o.order_status='WAIT_PAY'
                  AND o.created_at<=UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE
                  AND NOT EXISTS (SELECT 1 FROM payment_attempt p WHERE p.club_id=o.club_id
                                  AND p.order_id=o.order_id AND p.occupied=1)
                """+Trade.NO_OPEN_PAY_SQL,club,oid);
            if(changed==1) Trade.releaseCoupon(db,club,oid,false);
        });
        if(club==1) candidates(club,true,DEMO_UNPAID,order->{
            long oid=num(order,"order_id");
            demoTransition(club,oid,"CANCELLED");
            Trade.releaseCoupon(db,club,oid,true);
        });
    }

    private static final String READY_TEAM="""
          AND NOT EXISTS (SELECT 1 FROM player_replacement r WHERE r.club_id=o.club_id AND r.pending_order=o.order_id)
          AND NOT EXISTS (SELECT 1 FROM player_team t WHERE t.club_id=o.club_id AND t.order_id=o.order_id AND t.status<>'ACTIVE')
        """;
    private static final String ACCEPT="""
        FROM trd_order o WHERE o.club_id=? AND o.order_status='WAIT_CONFIRM' AND o.settled_status='UNSETTLED'
          AND o.paid_at IS NOT NULL AND o.settle_eligible_at<=UTC_TIMESTAMP(3)
          AND o.settle_eligible_at>=(SELECT MAX(created_at) FROM order_progress e WHERE e.club_id=o.club_id
                                   AND e.order_id=o.order_id AND e.event_type='COMPLETE')
          AND EXISTS (SELECT 1 FROM order_player x WHERE x.club_id=o.club_id AND x.order_id=o.order_id AND x.state='SERVING')
          AND EXISTS (SELECT 1 FROM club_tenant WHERE club_id=o.club_id AND club_status='ACTIVE' AND is_official_demo=0)
        """+Settlement.UNDISPUTED;
    private static final String DEMO_ACCEPT="""
        FROM demo_order o WHERE o.club_id=? AND o.channel='DEMO_SIMULATED' AND o.status='WAIT_ACCEPT'
          AND o.paid_at IS NOT NULL AND o.worker IS NOT NULL AND o.reserved_cents=0 AND o.returned_cents=0
          AND (SELECT MAX(created_at) FROM demo_event e WHERE e.club_id=o.club_id AND e.order_id=o.order_id
               AND e.event_type='WAIT_ACCEPT')<=UTC_TIMESTAMP(3)-INTERVAL 24 HOUR
          AND NOT EXISTS (SELECT 1 FROM demo_complaint c WHERE c.club_id=o.club_id AND c.order_id=o.order_id AND c.state<>'CLOSED')
          AND NOT EXISTS (SELECT 1 FROM demo_refund r WHERE r.club_id=o.club_id AND r.order_id=o.order_id AND r.status<>'REJECTED')
          AND EXISTS (SELECT 1 FROM club_tenant WHERE club_id=o.club_id AND club_status='ACTIVE' AND is_official_demo=1)
        """+READY_TEAM;

    void acceptDue(long club) {
        // Never manufacture a real settlement or assume a contractual timeout.
        if(isolated) candidates(club,false,ACCEPT,order->{
            long oid=num(order,"order_id");
            var contract=db.find("""
                SELECT c.config_version,c.receiver_ref FROM order_contract c
                JOIN payment_attempt p USING(club_id,order_id) JOIN fin_action f USING(club_id,order_id,action_id)
                WHERE c.club_id=? AND c.order_id=? AND p.attempt_no=? AND p.state='PAID_CONFIRMED'
                  AND f.kind='PAY' AND f.state='SUCCESS' AND f.amount_cents=? AND f.config_version=c.config_version
                  AND f.receiver_ref=c.receiver_ref AND f.channel_no=? FOR UPDATE
                """,club,oid,order.get("paid_attempt_no"),order.get("pay_amount_cents"),order.get("channel_trade_no"));
            if(contract==null) return;
            order.putAll(contract);
            settlement.settleLocked(club,order);
            db.update("INSERT INTO order_progress(club_id,order_id,event_id,actor_id,event_type,detail) VALUES(?,?,?,0,'AUTO_ACCEPT','')",
                club,oid,id());
        });
        if(club==1) candidates(club,true,DEMO_ACCEPT,order->{
            long oid=num(order,"order_id");
            teams.releaseDemo(club,oid);
            require(db.update("""
                UPDATE usr_player_global_busy_state SET serving_club_id=IF(active_serving_count=1,0,serving_club_id),
                    active_serving_count=active_serving_count-1,version=version+1
                WHERE user_id=? AND serving_club_id=? AND active_serving_count>0
                """,order.get("worker"),club)==1,40901);
            demoTransition(club,oid,"COMPLETED");
        });
    }

    private void demoTransition(long club,long oid,String status) {
        db.update("UPDATE demo_order SET status=? WHERE club_id=? AND order_id=?",status,club,oid);
        db.update("INSERT INTO demo_event(club_id,order_id,actor,event_type,detail) VALUES(?,?,0,?,'')",
            club,oid,"AUTO_"+status);
    }

    // Bounded scans. Re-check every predicate after acquiring the same order
    // lock as interactive writers. Failures roll back that order only.
    private void candidates(long club,boolean demo,String predicate,Consumer<Map<String,Object>> work) {
        var ids=db.list("SELECT o.order_id "+predicate+" ORDER BY o.created_at,o.order_id LIMIT 100",club);
        for(var entry:ids) {
            long oid=num(entry,"order_id");
            try {
                tx.executeWithoutResult(ignored->{
                    var locked=db.find("SELECT * FROM "+(demo?"demo_order":"trd_order")
                        +" WHERE club_id=? AND order_id=? FOR UPDATE SKIP LOCKED",club,oid);
                    if(locked!=null && db.find("SELECT 1 "+predicate+" AND o.order_id=?",club,oid)!=null) work.accept(locked);
                });
            } catch(RuntimeException ex) {
                log.error("Order timeout club {} order {} rolled back: {}",club,oid,ex.getClass().getSimpleName());
            }
        }
    }
}
