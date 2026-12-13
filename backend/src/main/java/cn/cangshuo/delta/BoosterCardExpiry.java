package cn.cangshuo.delta;

import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.Db.*;

// A retention deadline is not a business job. This bean does not need an enabled
// scanner, a signing key, an active club, a logged-in applicant or a finance tick.
@Component
class BoosterCardExpiry {
    private final Db db;
    private final TransactionTemplate tx;
    BoosterCardExpiry(Db db,PlatformTransactionManager manager) {
        this.db=db;
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    // An external review can stall. Keep this executor separate and do not replace
    // Boot's default taskScheduler used by the other application jobs.
    @Bean(defaultCandidate=false)
    static ThreadPoolTaskScheduler profilePrivacyScheduler() {
        var scheduler=new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("profile-privacy-");
        return scheduler;
    }

    private static final String EXPIRE="""
        UPDATE player_card_revision SET state='EXPIRED',voice_bytes=NULL,decided_at=UTC_TIMESTAMP(3)
        WHERE state IN ('WAIT_SCAN','WAIT_OWNER') AND expires_at<=UTC_TIMESTAMP(3)
          AND club_id=? AND player_profile_id=?
        """;
    void purgeFor(long club,long player) { db.update(EXPIRE,club,player); }

    @Scheduled(fixedDelay=60_000,scheduler="profilePrivacyScheduler")
    void purge() {
        for(String state:new String[]{"WAIT_SCAN","WAIT_OWNER"}) {
            tx.executeWithoutResult(status->{
                // The global retention cursor reads keys only. Scope every write to
                // its exact tenant and revision, and never wait on an in-flight review.
                var due=db.list("""
                    SELECT club_id,player_profile_id,revision_no FROM player_card_revision
                    WHERE state=? AND expires_at<=UTC_TIMESTAMP(3)
                    ORDER BY expires_at,club_id,player_profile_id,revision_no LIMIT 100 FOR UPDATE SKIP LOCKED
                    """,state);
                for(var row:due)
                    db.update(EXPIRE+" AND revision_no=?",num(row,"club_id"),num(row,"player_profile_id"),num(row,"revision_no"));
            });
        }
    }
}
