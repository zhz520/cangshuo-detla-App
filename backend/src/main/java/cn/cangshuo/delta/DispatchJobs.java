package cn.cangshuo.delta;

import java.util.Map;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.Db.*;

@Service
class DispatchJobs {
    private final Db db;
    private final BoosterShifts gate;
    DispatchJobs(Db db,BoosterShifts gate){this.db=db;this.gate=gate;}

    // Record first eligible offer per recipient. No provider call; the client rechecks live
    // preferences and eligibility before playing a voice prompt, never this historical row.
    @Transactional
    public int escalateDue(long clubId){
        if(db.find("""
            SELECT 1 FROM trd_order o JOIN club_tenant t USING(club_id)
            WHERE o.club_id=? AND t.is_official_demo=0 AND t.club_status='ACTIVE'
              AND o.order_status='WAIT_GRAB' AND o.paid_at IS NOT NULL LIMIT 1
            """,clubId)==null)return 0;
        int count=0;
        for(var p:db.list("""
            SELECT player_profile_id id FROM club_player_profile
            WHERE club_id=? AND audit_status='APPROVED' AND work_duty_status='ON_DUTY'
            """,clubId)){
            long profile=num(p,"id");
            if(!(gate.announcements(clubId,profile) instanceof Map<?,?> result)
                || !(result.get("offers") instanceof List<?> offers))continue;
            for(Object entry:offers) {
                if(!(entry instanceof Map<?,?> offer) || !(offer.get("voice") instanceof String voice))continue;
                int n=db.update("""
                    INSERT INTO merchant_dispatch_notice(club_id,order_id,player_profile_id,voice_text,strong_reminder)
                    SELECT o.club_id,o.order_id,p.player_profile_id,LEFT(?,512),?
                    FROM trd_order o JOIN club_player_profile p USING(club_id)
                    LEFT JOIN merchant_dispatch_notice x ON x.club_id=o.club_id AND x.order_id=o.order_id
                        AND x.player_profile_id=p.player_profile_id
                    WHERE o.club_id=? AND o.order_id=? AND o.order_status='WAIT_GRAB'
                    AND p.player_profile_id=? AND p.work_duty_status='ON_DUTY' AND p.audit_status='APPROVED'
                    AND x.order_id IS NULL
                    ON DUPLICATE KEY UPDATE strong_reminder=merchant_dispatch_notice.strong_reminder
                    """,voice,truth(offer.get("priority"))||truth(offer.get("highValue")),clubId,offer.get("orderId"),profile);
                count+=n;
            }
        }
        return count;
    }
    private static boolean truth(Object x){return Boolean.TRUE.equals(x) || x instanceof Number n && n.intValue()!=0;}
}
