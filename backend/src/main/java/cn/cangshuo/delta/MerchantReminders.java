package cn.cangshuo.delta;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.Api.*;

// Passive inbox only. No outbound delivery, reassignment, unlock, approval or
// payment. The same live predicates apply to generation, viewing and reading.
@Service
class MerchantReminders {
    private final Db db;
    private final Gateway gateway;
    MerchantReminders(Db db,Gateway gateway) {
        this.db=db;this.gateway=gateway;
    }

    enum Lane { CS, DISPATCH, FINANCE }

    private static final String STAFF="""
        FROM club_staff s JOIN club_tenant t USING(club_id)
        JOIN usr_account u ON u.user_id=s.user_id
        JOIN club_member_binding b ON b.club_id=s.club_id AND b.user_id=s.user_id
        """;
    private static final String ACTIVE="""
        WHERE s.club_id=? AND s.staff_status='ACTIVE' AND s.work_duty_status='ON_DUTY'
          AND t.club_status='ACTIVE' AND t.is_official_demo=0 AND u.account_status='ACTIVE' AND b.member_status='JOINED'
          AND NOT EXISTS (SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=s.user_id)
          AND NOT EXISTS (SELECT 1 FROM merchant_shift h WHERE h.club_id=s.club_id AND h.staff_id=s.staff_id
                          AND h.state='STARTED' AND h.end_at<=UTC_TIMESTAMP(3))
        """;
    private static final String ROLE="""
          AND EXISTS (SELECT 1 FROM club_staff_role_rel x JOIN club_role r USING(club_id,role_id)
                      WHERE x.club_id=s.club_id AND x.staff_id=s.staff_id AND %s)
        """;
    private static String role(Lane lane) {
        return ROLE.formatted(switch(lane) {
            case CS -> "JSON_CONTAINS(r.permissions_json,JSON_QUOTE('cs.lock'))";
            case DISPATCH -> "JSON_CONTAINS(r.permissions_json,JSON_QUOTE('dispatch.write'))";
            case FINANCE -> "JSON_CONTAINS(r.permissions_json,JSON_QUOTE('withdraw.approve'))";
        });
    }

    private enum Event {
        TEAM("g.order_id","g.cycle","""
            JOIN merchant_team_observation g ON g.club_id=s.club_id
            JOIN player_team p ON p.club_id=g.club_id AND p.order_id=g.order_id AND p.trade_id=p.order_id
            JOIN trd_order o ON o.club_id=p.club_id AND o.order_id=p.order_id
            ""","""
              AND p.status='FORMING' AND p.capacity>1 AND p.leader_id IS NOT NULL
              AND g.observed_at<=UTC_TIMESTAMP(3)-INTERVAL 10 MINUTE
              AND o.order_status='SERVING' AND o.paid_at IS NOT NULL AND o.customer_user_id<>s.user_id
              AND (SELECT COUNT(*) FROM player_team_member m WHERE m.club_id=p.club_id AND m.order_id=p.order_id
                    AND m.status IN ('SERVING','ACCEPTED'))<p.capacity
              AND NOT EXISTS (SELECT 1 FROM player_team_member m WHERE m.club_id=p.club_id AND m.order_id=p.order_id
                              AND m.user_id=s.user_id AND m.status IN ('INVITED','ACCEPTED','SERVING','REPLACED'))
            """+Settlement.UNDISPUTED),
        LOCK("l.lock_id","0","""
            JOIN cs_boss_lock_record l ON l.club_id=s.club_id AND l.cs_staff_id=s.staff_id
            JOIN club_member_binding c ON c.club_id=l.club_id AND c.user_id=l.boss_user_id
            JOIN usr_account a ON a.user_id=l.boss_user_id
            ""","""
              AND l.lock_status='ACTIVE' AND l.matched_order_count=0 AND l.matched_pay_cents=0 AND l.expiring_notified=0
              AND l.expire_at>UTC_TIMESTAMP(3) AND l.expire_at<=UTC_TIMESTAMP(3)+INTERVAL 30 MINUTE
              AND c.member_status='JOINED' AND a.account_status='ACTIVE' AND a.user_id<>s.user_id
              AND NOT EXISTS (SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=a.user_id)
              AND NOT EXISTS (SELECT 1 FROM trd_order o WHERE o.club_id=l.club_id AND o.customer_user_id=l.boss_user_id
                              AND o.order_status<>'CANCELLED' AND (o.created_at>=l.locked_at OR o.paid_at>=l.locked_at))
            """),
        WITHDRAWAL("0","TIMESTAMPDIFF(HOUR,'2000-01-01',UTC_TIMESTAMP(3))","","""
              AND EXISTS (SELECT 1 FROM fin_player_withdraw w WHERE w.club_id=s.club_id
                 AND w.withdraw_status='PENDING_AUDIT' AND w.player_user_id<>s.user_id
                 AND w.manual_claim_staff_id IS NULL AND w.audit_manager_staff_id IS NULL
                 AND w.channel_transfer_no='' AND w.manual_voucher_private_key='' AND w.created_at<=%s
                 AND NOT EXISTS (SELECT 1 FROM media_file e WHERE e.club_id=w.club_id
                                 AND e.withdrawal_id=w.withdraw_id AND e.scope='WITHDRAW_EVIDENCE')
                 AND NOT EXISTS (SELECT 1 FROM fin_action f WHERE f.club_id=w.club_id AND f.kind='WITHDRAW'
                                 AND (f.order_id=w.withdraw_id OR f.biz_no=w.withdraw_no)))
            """);

        final String source,cycle,joins,predicate;
        Event(String source,String cycle,String joins,String predicate) {
            this.source=source;this.cycle=cycle;this.joins=joins;this.predicate=predicate;
        }

        String live(boolean inbox) {
            return this==WITHDRAWAL?predicate.formatted(inbox?"n.created_at":"UTC_TIMESTAMP(3)"):predicate;
        }
        String recipients() {
            return switch(this) {
                case TEAM -> ROLE.formatted("JSON_OVERLAPS(r.permissions_json,JSON_ARRAY('dispatch.write','cs.lock'))");
                case LOCK -> role(Lane.CS);
                case WITHDRAWAL -> role(Lane.FINANCE);
            };
        }
        String inbox(Lane lane) {
            return STAFF+joins+"""
                JOIN merchant_reminder n ON n.club_id=s.club_id AND n.staff_id=s.staff_id AND n.recipient_user_id=s.user_id
                   AND n.event_type='%s' AND n.source_id=%s AND n.event_cycle=%s
                """.formatted(name(),source,cycle)+ACTIVE+role(lane)+live(true)
                +" AND s.staff_id=? AND s.user_id=? AND n.read_at IS NULL";
        }
    }

    private void emit(long club,Event event) {
        db.update("""
            INSERT INTO merchant_reminder(club_id,staff_id,recipient_user_id,event_type,source_id,event_cycle,notice_key,created_at)
            SELECT s.club_id,s.staff_id,s.user_id,'%s',%s,%s,RANDOM_BYTES(16),UTC_TIMESTAMP(3)
            """.formatted(event.name(),event.source,event.cycle)+STAFF+event.joins+ACTIVE+event.recipients()+event.live(false)
            +" ON DUPLICATE KEY UPDATE notice_key=merchant_reminder.notice_key",club);
    }

    @Transactional
    public void teams(long club) {
        if(gateway.maintenance())return;
        db.update("""
            INSERT INTO merchant_team_observation(club_id,order_id,observed_at)
            SELECT p.club_id,p.order_id,UTC_TIMESTAMP(3) FROM player_team p JOIN club_tenant t USING(club_id)
            WHERE p.club_id=? AND p.trade_id=p.order_id AND p.status='FORMING' AND t.is_official_demo=0 AND t.club_status='ACTIVE'
            ON DUPLICATE KEY UPDATE cycle=merchant_team_observation.cycle
            """,club);
        emit(club,Event.TEAM);
    }

    public void locks(long club) { if(!gateway.maintenance())emit(club,Event.LOCK); }
    public void withdrawals(long club) { if(!gateway.maintenance())emit(club,Event.WITHDRAWAL); }

    // This is an ephemeral inbox, not a financial or authorization audit.
    // Never purge unread, recent or still-deduplicating reminders. Require
    // positive expiry evidence; retain unknown states and all source rows.
    int purgeRead(long club) {
        if(gateway.maintenance())return 0;
        return db.update("""
            DELETE FROM merchant_reminder
            WHERE club_id=? AND read_at IS NOT NULL AND read_at<UTC_TIMESTAMP(3)-INTERVAL 90 DAY
              AND created_at<UTC_TIMESTAMP(3)-INTERVAL 90 DAY
              AND (
                (event_type='WITHDRAWAL' AND event_cycle<TIMESTAMPDIFF(HOUR,'2000-01-01',UTC_TIMESTAMP(3)))
                OR (event_type='LOCK' AND EXISTS (
                    SELECT 1 FROM cs_boss_lock_record l WHERE l.club_id=merchant_reminder.club_id
                        AND l.lock_id=merchant_reminder.source_id AND l.expire_at<=UTC_TIMESTAMP(3)))
                OR (event_type='TEAM' AND EXISTS (
                    SELECT 1 FROM merchant_team_observation g JOIN player_team p USING(club_id,order_id)
                    WHERE g.club_id=merchant_reminder.club_id AND g.order_id=merchant_reminder.source_id
                      AND (g.cycle>merchant_reminder.event_cycle OR
                          (g.cycle=merchant_reminder.event_cycle AND p.status IN ('ACTIVE','REASSIGN','RELEASED')))))
              )
            ORDER BY read_at,staff_id,recipient_user_id,event_type,source_id,event_cycle LIMIT 250
            """,club);
    }

    // The queue is never an authorization cache. A changed role, expired
    // shift, settled case or newly matched customer hides the notice at once.
    private static List<Event> events(Lane lane) {
        return switch(lane) {
            case DISPATCH -> List.of(Event.TEAM);
            case CS -> List.of(Event.TEAM,Event.LOCK);
            case FINANCE -> List.of(Event.WITHDRAWAL);
        };
    }

    List<Map<String,Object>> unread(long club,long staff,long user,Lane lane) {
        if(gateway.maintenance())return List.of();
        List<Map<String,Object>> rows=new ArrayList<>();
        for(var event:events(lane)) {
            rows.addAll(db.list("""
                SELECT LOWER(HEX(n.notice_key)) noticeKey,n.event_type category,n.created_at+INTERVAL 8 HOUR createdAt
                """+event.inbox(lane)+" ORDER BY n.created_at DESC,n.notice_key LIMIT 30",club,staff,user));
        }
        return rows;
    }

    long lockRecipient(long club,long staff,long user,Lane lane) {
        require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' FOR UPDATE",club)!=null,40302);
        require(db.find("SELECT s.staff_id "+STAFF+ACTIVE+role(lane)
            +" AND s.staff_id=? AND s.user_id=? FOR UPDATE",club,staff,user)!=null,40302);
        return club;
    }

    Object read(long club,long staff,long user,Lane lane,String key) {
        for(var e:events(lane)) {
            if(db.find("SELECT 1 "+e.inbox(lane)+" AND n.notice_key=UNHEX(?) FOR UPDATE",club,staff,user,key)==null) continue;
            require(db.update("""
                UPDATE merchant_reminder SET read_at=UTC_TIMESTAMP(3)
                  WHERE club_id=? AND staff_id=? AND recipient_user_id=? AND notice_key=UNHEX(?) AND read_at IS NULL
                """,club,staff,user,key)==1,40907);
            return Map.of("read",true);
        }
        throw fail(40400);
    }
}
