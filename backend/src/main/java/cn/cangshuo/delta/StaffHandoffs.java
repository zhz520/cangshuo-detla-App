package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@RequestMapping("/merchant-api/v1/conversations")
class StaffHandoffs {
    private final Db db;
    private final Session session;
    private final SupportChat chat;
    private final Writes writes;
    private final ApplicationEventPublisher events;
    private final Gateway gateway;

    StaffHandoffs(Db db,Session session,SupportChat chat,Writes writes,ApplicationEventPublisher events,Gateway gateway) {
        this.db=db;this.session=session;this.chat=chat;this.writes=writes;this.events=events;this.gateway=gateway;
    }

    record Target(@Positive long staffId) {}
    record Candidate(long staffId,String name) {}
    private record Room(long id,long buyer,long previousUser,String channel) {}

    private Room room(long club,long id,long previous) {
        var row=db.one("""
            SELECT c.customer_id,d.channel FROM chat_conversation c JOIN direct_chat d USING(club_id,conversation_id)
            WHERE c.club_id=? AND c.conversation_id=? AND c.staff_user_id=? AND c.closed_at IS NULL
              AND d.archived_id=0 AND d.channel IN ('PRESALE','AFTERSALE')
            """,club,id,previous);
        return new Room(id,num(row,"customer_id"),previous,row.get("channel").toString());
    }

    // Avoid merging separate support histories or transferring the case to the customer.
    private List<Map<String,Object>> candidates(long club,Room room,long selected,boolean lock,boolean web) {
        return db.list((web?SupportChat.WEB_HANDOFF:SupportChat.ON_DUTY)+"""
            AND f.user_id NOT IN (?,?) AND (?=0 OR f.staff_id=?)
            AND NOT EXISTS(SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=f.user_id)
            AND NOT EXISTS(SELECT 1 FROM direct_chat d WHERE d.club_id=f.club_id
                AND d.first_user_id=LEAST(f.user_id,?) AND d.second_user_id=GREATEST(f.user_id,?)
                AND d.channel=? AND d.archived_id=0)
            ORDER BY f.staff_id
            """+(lock?" LIMIT 1 FOR SHARE":" LIMIT 200"),club,room.previousUser(),room.buyer(),selected,selected,
            room.buyer(),room.buyer(),room.channel());
    }

    @GetMapping("/{id}/transfer-targets") @Access(value=MERCHANT,permission="cs.lock")
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=4)
    public Api<?> targets(@PathVariable long id) {
        long club=session.club(),user=session.user();
        chat.lockStaff(club,user);
        require(SupportChat.assigned(db,club,user,id,false,false),40400);
        var room=room(club,id,user);
        return ok(candidates(club,room,0,false,chat.verifiedWeb(club,user)).stream()
            .map(row->new Candidate(num(row,"staff_id"),row.get("staff_name").toString())).distinct().toList());
    }

    @PostMapping("/{id}/transfer") @Access(value=MERCHANT,permission="cs.lock",write=true)
    Api<?> transfer(@PathVariable long id,@Valid @RequestBody Target body) {
        long club=session.club(),user=session.user();
        return writes.run(()->{
            chat.lockStaff(club,user);
            return club;
        },List.of(id,body),()->{
            require(SupportChat.assigned(db,club,user,id,false,true),40400);
            require(move(club,session.staff(),session.staff(),room(club,id,user),body.staffId(),chat.verifiedWeb(club,user)),40907);
            // The old handler can safely retry the same key but receives no room details.
            return Map.of("transferred",true);
        });
    }

    private void audit(long club,String kind,long actor,long old,Long next,Long room,Long withdrawal,Object lock) {
        db.update("""
            INSERT INTO staff_handoff(club_id,event_kind,actor_id,previous_staff_id,next_staff_id,
                                     conversation_id,withdrawal_id,attribution_lock_id)
            VALUES(?,?,?,?,?,?,?,?)
            """,club,kind,actor,old,next,room,withdrawal,lock);
    }

    private boolean move(long club,long actor,long old,Room room,long selected,boolean web) {
        var candidates=candidates(club,room,selected,true,web);
        if(candidates.isEmpty()) return false;
        var next=candidates.getFirst();
        long user=num(next,"user_id"),id=room.id();
        // Reception is not cs.adjust. Never renew, steal or retarget the original 5 h attribution.
        var lock=db.find("""
            SELECT lock_id FROM cs_boss_lock_record
            WHERE club_id=? AND active_mutex_key=? AND expire_at>UTC_TIMESTAMP(3) FOR SHARE
            """,club,room.buyer());
        require(db.update("""
            UPDATE direct_chat SET first_user_id=?,second_user_id=?
            WHERE club_id=? AND conversation_id=? AND archived_id=0 AND channel=?
            """,Math.min(room.buyer(),user),Math.max(room.buyer(),user),club,id,room.channel())==1,40907);
        require(db.update("""
            UPDATE chat_participant SET left_at=UTC_TIMESTAMP(3)
            WHERE club_id=? AND conversation_id=? AND user_id=? AND left_at IS NULL
            """,club,id,room.previousUser())==1,40907);
        db.update("""
            INSERT INTO chat_participant(club_id,conversation_id,user_id) VALUES(?,?,?)
            ON DUPLICATE KEY UPDATE left_at=NULL
            """,club,id,user);
        require(db.update("""
            UPDATE chat_conversation SET staff_user_id=? WHERE club_id=? AND conversation_id=?
              AND staff_user_id=? AND closed_at IS NULL
            """,user,club,id,room.previousUser())==1,40907);
        audit(club,selected==0?"SUPPORT":"TRANSFER",actor,old,num(next,"staff_id"),id,null,
            lock==null?null:lock.get("lock_id"));
        events.publishEvent(new ChatController.NewMessage(club,id,0));
        return true;
    }

    // Historical claimant ownership is immutable (V015). Transfer the duty of investigating a
    // frozen case, never the ability to send money, upload another person's proof or claim again.
    private boolean assignClaim(long club,long old,long actor,long withdrawal,long payee,boolean initial) {
        var next=db.find("""
            SELECT f.staff_id FROM club_staff f JOIN usr_account u USING(user_id)
            JOIN club_member_binding b ON b.club_id=f.club_id AND b.user_id=f.user_id
            JOIN club_staff_role_rel x ON x.club_id=f.club_id AND x.staff_id=f.staff_id
            JOIN club_role r ON r.club_id=x.club_id AND r.role_id=x.role_id
            WHERE f.club_id=? AND f.staff_status='ACTIVE' AND f.staff_id<>? AND f.user_id<>?
              AND u.account_status='ACTIVE' AND b.member_status='JOINED' AND f.work_duty_status='ON_DUTY'
              AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('withdraw.approve'))
            ORDER BY f.staff_id LIMIT 1 FOR SHARE
            """,club,old,payee);
        if(next!=null || initial) audit(club,"CLAIM_REVIEW",actor,old,next==null?null:num(next,"staff_id"),null,withdrawal,null);
        return next!=null;
    }

    // Called after actor, protected-owner and permission-subset checks under the target's
    // account lock and tenant lock. No successor can inherit an RBAC grant.
    Object revoke(long club,long actor,long staff,String state) {
        var target=db.one("SELECT user_id FROM club_staff WHERE club_id=? AND staff_id=? FOR UPDATE",club,staff);
        long user=num(target,"user_id");
        require(db.update("""
            UPDATE club_staff SET staff_status=?,work_duty_status='OFF_DUTY',auto_duty_schedule_json=NULL,cs_queue_types_json=NULL
            WHERE club_id=? AND staff_id=? AND staff_status='ACTIVE'
            """,state,club,staff)==1,40400);
        db.update("DELETE FROM club_staff_role_rel WHERE club_id=? AND staff_id=?",club,staff);
        db.update("""
            UPDATE merchant_shift SET state='CANCELLED'
            WHERE club_id=? AND staff_id=? AND state IN ('PLANNED','STARTED')
            """,club,staff);
        db.update("""
            UPDATE push_device SET registration_cipher=NULL,revoked_at=UTC_TIMESTAMP(3)
            WHERE club_id=? AND user_id=? AND role_scope='MERCHANT' AND revoked_at IS NULL
            """,club,user);
        audit(club,state,actor,staff,null,null,null,null);
        int moved=0,pending=0;
        for(var row:db.list("""
            SELECT conversation_id FROM chat_conversation
            WHERE club_id=? AND staff_user_id=? AND closed_at IS NULL ORDER BY conversation_id FOR UPDATE
            """,club,user)) {
            long id=num(row,"conversation_id");
            if(SupportChat.assigned(db,club,user,id,false,true) && move(club,actor,staff,room(club,id,user),0,false)) moved++;
            else { audit(club,"SUPPORT",actor,staff,null,id,null,null); pending++; }
        }
        for(var row:db.list("""
            SELECT withdraw_id,player_user_id FROM fin_player_withdraw
            WHERE club_id=? AND manual_claim_staff_id=? AND withdraw_status='MANUAL_CLAIMED' FOR UPDATE
            """,club,staff)) {
            if(assignClaim(club,staff,actor,num(row,"withdraw_id"),num(row,"player_user_id"),true)) moved++;
            else pending++;
        }
        return Map.of("staffId",staff,"status",state,"transferred",moved,"pending",pending);
    }

    // No eligible successor must not leave a departing employee active. Retry on the next shift.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void dispatch(long club) {
        if(gateway.maintenance())return;
        if(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' FOR UPDATE",club)==null)return;
        for(var task:db.list("""
            SELECT h.actor_id,h.previous_staff_id,f.user_id,h.conversation_id
            FROM staff_handoff h JOIN club_staff f ON f.club_id=h.club_id AND f.staff_id=h.previous_staff_id
            JOIN chat_conversation c ON c.club_id=h.club_id AND c.conversation_id=h.conversation_id
            WHERE h.club_id=? AND h.event_kind='SUPPORT' AND h.next_staff_id IS NULL
              AND f.staff_status<>'ACTIVE' AND c.closed_at IS NULL AND c.staff_user_id=f.user_id
            ORDER BY h.sequence_id FOR UPDATE
            """,club)) {
            long user=num(task,"user_id"),id=num(task,"conversation_id");
            if(SupportChat.assigned(db,club,user,id,false,true))
                move(club,num(task,"actor_id"),num(task,"previous_staff_id"),room(club,id,user),0,false);
        }
        for(var task:db.list("""
            SELECT h.actor_id,h.previous_staff_id,h.withdrawal_id,w.player_user_id
            FROM staff_handoff h JOIN fin_player_withdraw w ON w.club_id=h.club_id AND w.withdraw_id=h.withdrawal_id
            WHERE h.club_id=? AND h.event_kind='CLAIM_REVIEW' AND w.withdraw_status='MANUAL_CLAIMED'
              AND NOT EXISTS (SELECT 1 FROM staff_handoff later WHERE later.club_id=h.club_id
                AND later.withdrawal_id=h.withdrawal_id AND later.sequence_id>h.sequence_id)
              AND NOT EXISTS (SELECT 1 FROM club_staff s JOIN club_staff_role_rel sr USING(club_id,staff_id)
                JOIN club_role r USING(club_id,role_id) WHERE s.club_id=h.club_id AND s.staff_id=h.next_staff_id
                AND s.staff_status='ACTIVE' AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('withdraw.approve')))
            ORDER BY h.sequence_id FOR UPDATE
            """,club))
            assignClaim(club,num(task,"previous_staff_id"),num(task,"actor_id"),num(task,"withdrawal_id"),
                num(task,"player_user_id"),false);
    }
}
