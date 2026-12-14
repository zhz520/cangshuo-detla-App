package cn.cangshuo.delta;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.LongConsumer;
import org.slf4j.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.Api.require;
import static cn.cangshuo.delta.Db.*;

@Component
@Profile("local & !prod")
@ConditionalOnProperty(name="delta.lab-jobs.enabled",havingValue="true")
class LabChecks {
    private static final Logger log=LoggerFactory.getLogger(LabChecks.class);
    private final Db db;
    private final TransactionTemplate tx;
    private final Optional<LabBackupReadback.Source> backup;
    LabChecks(Db db,PlatformTransactionManager manager,Optional<LabBackupReadback.Source> backup) {
        this.db=db; this.backup=backup;
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    void guard(boolean inTransaction) {
        require(db.isolated(inTransaction) && db.find("""
            SELECT 1 FROM plat_system_config WHERE config_key='local_seed_v1' AND config_value='1'
            """)!=null,50300);
    }

    private void each(boolean saleOnly,LongConsumer job) {
        guard(false);
        long cursor=0;
        while(true) {
            var clubs=db.list("""
                SELECT t.club_id FROM club_tenant t WHERE t.license_type='TEST' AND t.club_id>?
                """+(saleOnly?" AND EXISTS(SELECT 1 FROM lab_flash_sale f WHERE f.club_id=t.club_id)":"")+
                " ORDER BY t.club_id LIMIT 100",cursor);
            for(var row:clubs) {
                cursor=num(row,"club_id");
                try { job.accept(cursor); }
                catch(RuntimeException ex) { log.error("Local check failed for club {}: {}",cursor,ex.getClass().getSimpleName()); }
            }
            if(clubs.size()<100) return;
        }
    }

    void sync() {
        each(true,club->db.update("""
            UPDATE lab_flash_sale SET phase=IF(closes_at<=UTC_TIMESTAMP(3),'ENDED','OPEN')
            WHERE club_id=? AND ((phase='UPCOMING' AND opens_at<=UTC_TIMESTAMP(3))
                              OR (phase='OPEN' AND closes_at<=UTC_TIMESTAMP(3)))
            """,club));
    }

    // Cancelled releases never rely on elapsed time, a provider name, or absence of a receipt.
    // Require no attempt at all, or every local pre-send/closed attempt matched to its sealed
    // instruction. A channel journal, orphan instruction, dispute or in-flight evidence blocks.
    private static final String UNPAID="""
        AND o.order_status='CANCELLED' AND o.refunded_online_cents=0 AND o.refund_pending_cents=0
        AND NOT EXISTS (SELECT 1 FROM wx_app_attempt x WHERE x.club_id=o.club_id AND x.order_id=o.order_id)
        AND NOT EXISTS (
          SELECT 1 FROM payment_attempt a JOIN fin_action f USING(club_id,order_id,action_id)
          WHERE a.club_id=o.club_id AND a.order_id=o.order_id
           AND (a.state NOT IN ('CLOSED_UNPAID','FAILED_PRE_SEND') OR f.kind<>'PAY' OR f.state<>'CLOSED'
             OR f.biz_no<>a.attempt_no OR f.channel_no IS NOT NULL))
        AND NOT EXISTS (
          SELECT 1 FROM fin_action f LEFT JOIN payment_attempt a USING(club_id,order_id,action_id)
          WHERE f.club_id=o.club_id AND f.order_id=o.order_id AND a.action_id IS NULL)
        """+Trade.NO_OPEN_PAY_SQL;

    boolean balanced(long club,long sale,Map<String,Object> event) {
        long unreleased=db.number("""
            SELECT COUNT(*) FROM lab_flash_hold h LEFT JOIN lab_flash_release r USING(club_id,order_id)
            WHERE h.club_id=? AND h.sale_id=? AND r.order_id IS NULL
            """,club,sale);
        return num(event,"available")+unreleased==num(event,"capacity");
    }

    void reconcile() {
        each(true,club->{
            long cursor=0;
            while(true) {
                var sales=db.list("""
                    SELECT sale_id FROM lab_flash_sale WHERE club_id=? AND sale_id>? AND stock_check<>'BLOCKED'
                    ORDER BY sale_id LIMIT 100
                    """,club,cursor);
                for(var row:sales) {
                    cursor=num(row,"sale_id");
                    long sale=cursor;
                    tx.executeWithoutResult(ignore->reconcileLocked(club,sale));
                }
                if(sales.size()<100) return;
            }
        });
    }

    private void reconcileLocked(long club,long sale) {
        guard(true);
        var event=db.find("""
            SELECT capacity,available FROM lab_flash_sale WHERE club_id=? AND sale_id=?
              AND stock_check<>'BLOCKED' FOR UPDATE SKIP LOCKED
            """,club,sale);
        if(event==null) return;
        if(!balanced(club,sale,event)) {
            db.update("""
                UPDATE lab_flash_sale SET stock_check='BLOCKED',checked_at=UTC_TIMESTAMP(3)
                WHERE club_id=? AND sale_id=?
                """,club,sale);
            return;
        }
        var cancelled=db.list("""
            SELECT h.order_id FROM lab_flash_hold h JOIN trd_order o USING(club_id,order_id)
            LEFT JOIN lab_flash_release r USING(club_id,order_id)
            WHERE h.club_id=? AND h.sale_id=? AND r.order_id IS NULL
            """+UNPAID+" ORDER BY h.order_id LIMIT 100",club,sale);
        int returned=0;
        for(var candidate:cancelled) {
            long order=num(candidate,"order_id");
            if(db.find("SELECT 1 FROM trd_order WHERE club_id=? AND order_id=? FOR UPDATE SKIP LOCKED",club,order)==null)
                continue;
            if(db.find("SELECT 1 FROM trd_order o WHERE o.club_id=? AND o.order_id=? "+UNPAID,club,order)==null)
                continue;
            returned+=db.update("INSERT INTO lab_flash_release(club_id,order_id) VALUES(?,?)",club,order);
        }
        db.update("""
            UPDATE lab_flash_sale SET available=available+?,stock_check='BALANCED',checked_at=UTC_TIMESTAMP(3)
            WHERE club_id=? AND sale_id=?
            """,returned,club,sale);
    }

    void screen() {
        guard(false);
        var yesterday=db.jdbcTime().plusHours(8).toLocalDate().minusDays(1);
        each(false,club->tx.executeWithoutResult(ignore->{
            guard(true);
            LabPrivacyPlan.screen(db,club,yesterday);
        }));
    }

    void storage() {
        guard(false);
        var now=db.jdbcTime();
        var through=now.truncatedTo(ChronoUnit.HOURS).minusHours(1);
        var day=now.plusHours(8).toLocalDate();
        try {
            if(db.find("SELECT 1 FROM lab_backup_check WHERE through_hour_utc=?",through)==null) {
                var readback=LabBackupReadback.check(backup.orElse(null),through);
                db.update("""
                    INSERT INTO lab_backup_check(through_hour_utc,verified_hours,result) VALUES(?,?,?)
                    ON DUPLICATE KEY UPDATE through_hour_utc=through_hour_utc
                    """,through,readback.hours(),readback.status());
            }
        } catch(RuntimeException ex) {
            log.error("Local backup observation failed: {}",ex.getClass().getSimpleName());
        }
        each(false,club->tx.executeWithoutResult(ignore->{
            guard(true);
            LabPrivacyPlan.preview(db,club,day);
        }));
    }
}

@Component
@Profile("local & !prod")
@ConditionalOnProperty(name={"delta.lab-jobs.enabled","delta.jobs.enabled"},havingValue="true")
class LabJobClock {
    private final LabChecks checks;
    LabJobClock(LabChecks checks) { this.checks=checks; }
    @Scheduled(fixedRate=1000) void sync() { checks.sync(); }
    @Scheduled(fixedDelay=60000) void inventory() { checks.reconcile(); }
    @Scheduled(cron="0 0 2 * * *",zone="Asia/Shanghai") void screen() { checks.screen(); }
    @Scheduled(cron="0 10 4 * * *",zone="Asia/Shanghai") void storage() { checks.storage(); }
}
