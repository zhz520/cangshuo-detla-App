package cn.cangshuo.delta;

import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Db.*;

// A deployment may supply ONE independent, time-bounded scanner. There is no default
// signer, no public pass route, and no fallback verdict on error. The adapter receives
// only this revision of the proposed public card, never KYC, account or payment data.
interface BoosterCardScanner {
    record Submission(long club,long player,long applicant,long revision,String name,String specialty,
                      String bio,byte[] wave,byte[] digest) {
        @Override public String toString(){return "Private card revision";}
    }
    record Decision(boolean pass,long issued,byte[] signature) {}
    Decision review(Submission proposal);
}

@Component
@ConditionalOnProperty(name="delta.jobs.enabled",havingValue="true")
class BoosterCardQueue {
    private final Db db;
    private final BoosterCardChecks checks;
    private final ObjectProvider<BoosterCardScanner> scanners;
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(BoosterCardQueue.class);
    BoosterCardQueue(Db db,BoosterCardChecks checks,ObjectProvider<BoosterCardScanner> scanners) {
        this.db=db;this.checks=checks;this.scanners=scanners;
    }
    private final Map<Long,Long> afterPlayer=new HashMap<>();

    @Bean(defaultCandidate=false)
    static ThreadPoolTaskScheduler profileScanScheduler() {
        var scheduler=new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("profile-scan-");
        return scheduler;
    }

    @Scheduled(fixedDelay=60_000,scheduler="profileScanScheduler")
    void sweep() {
        if(!checks.configured())return;
        var scanner=scanners.getIfUnique();
        if(scanner==null)return;
        long cursor=0;
        while(true) {
            var clubs=db.list("SELECT club_id FROM club_tenant WHERE club_id>? ORDER BY club_id LIMIT 128",cursor);
            for(var club:clubs) {
                cursor=num(club,"club_id");
                try {
                    long next=dispatch(db,checks,scanner,cursor,afterPlayer.getOrDefault(cursor,0L));
                    if(next>0)afterPlayer.put(cursor,next);
                    else afterPlayer.remove(cursor);
                } catch(RuntimeException ex) {
                    log.warn("Profile moderation club {} failed: {}",cursor,ex.getClass().getSimpleName());
                }
            }
            if(clubs.size()<128)return;
        }
    }

    // Never hold a database lock or transaction while waiting for an adapter.
    // The signed response is checked again under lock against the exact revision.
    private static final String ELIGIBLE="""
        FROM player_card_revision a JOIN club_player_profile p USING(club_id,player_profile_id,user_id)
        JOIN usr_account u USING(user_id) JOIN club_tenant t USING(club_id)
        LEFT JOIN club_member_binding b ON b.club_id=p.club_id AND b.user_id=p.user_id
        WHERE a.club_id=? AND a.state='WAIT_SCAN'
          AND a.expires_at>UTC_TIMESTAMP(3) AND t.club_status='ACTIVE' AND t.owner_user_id<>a.user_id
          AND p.audit_status='APPROVED' AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
          AND (b.member_status='JOINED' OR (t.is_official_demo=1 AND b.user_id IS NULL))
        """;
    static long dispatch(Db db,BoosterCardChecks checks,BoosterCardScanner scanner,long club,long after) {
        if(!checks.configured())return 0;
        // At most one open revision per player. Move past unavailable responses
        // and retry them on the next rotation instead of starving later drafts.
        var queue=db.list("SELECT a.player_profile_id,a.revision_no "+ELIGIBLE+
            " AND a.player_profile_id>? ORDER BY a.player_profile_id LIMIT 20",club,after);
        for(var entry:queue) {
            long player=num(entry,"player_profile_id"),revision=num(entry,"revision_no");
            try {
                var row=db.find("SELECT a.user_id,a.stage_name,a.specialty,a.bio,a.voice_bytes,a.content_digest "+
                    ELIGIBLE+" AND a.player_profile_id=? AND a.revision_no=?",club,player,revision);
                if(row==null)continue;
                var submission=new BoosterCardScanner.Submission(club,player,num(row,"user_id"),revision,
                    (String)row.get("stage_name"),(String)row.get("specialty"),(String)row.get("bio"),
                    (byte[])row.get("voice_bytes"),(byte[])row.get("content_digest"));
                var verdict=scanner.review(submission);
                if(verdict!=null)checks.accept(club,player,revision,verdict.pass(),verdict.issued(),verdict.signature());
            } catch(RuntimeException ex) {
                // No raw fields, signing material or provider message in logs.
                log.warn("Profile scan pending for club {}: {}",club,ex.getClass().getSimpleName());
            }
        }
        return queue.size()==20?num(queue.getLast(),"player_profile_id"):0L;
    }
}
