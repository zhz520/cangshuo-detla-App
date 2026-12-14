package cn.cangshuo.delta;

import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@RequestMapping("/merchant-api/v1")
class MerchantController {
    private final Session s;
    private final Db db;
    private final Writes writes;
    private final ObjectMapper json;
    private final BoosterWallet wallet;
    private final MerchantRbac rbac;
    private final StaffHandoffs handoffs;
    MerchantController(Session s,Db db,Writes writes,ObjectMapper json,BoosterWallet wallet,MerchantRbac rbac,StaffHandoffs handoffs) {
        this.handoffs=handoffs;
        this.s=s;this.db=db;this.writes=writes;this.json=json;this.wallet=wallet;this.rbac=rbac;
    }
    record Boss(@NotNull @Pattern(regexp="[0-9]{7,8}") String bossShortId) {}
    record Role(@NotBlank @Size(max=64) String name,@NotEmpty Set<@NotBlank String> permissions,
                @Size(max=2) Set<@NotBlank @Pattern(regexp="chat|dispatch") String> pushEvents) {}
    record Grant(@NotEmpty Set<@Positive Long> roleIds) {}
    record Hire(@NotNull @Pattern(regexp="[0-9]{7,8}") String bossShortId,@NotBlank @Size(max=64) String name,
                @NotEmpty Set<@Positive Long> roleIds) {}
    record Policy(@NotNull @Pattern(regexp="ALL_INSTANT|TIERED_PRIORITY") String mode,
        @Min(5) @Max(3600) int escalateSeconds,@PositiveOrZero long highValueCents,boolean urgent,boolean highValue,
        @NotBlank @Size(max=255) String voiceTemplate,@Size(max=20) List<@NotNull @Positive Long> tiers) {}

    @GetMapping("/orders") @Access(value=MERCHANT,permission="orders.read")
    Api<?> orders() {
        return ok(db.list(BoosterController.SUMMARY+" WHERE o.club_id=? ORDER BY o.created_at DESC LIMIT 100",s.club()));
    }
    @GetMapping("/refunds") @Access(value=MERCHANT,permission="orders.read")
    Api<?> refunds(){
        var rows=db.list("""
            SELECT r.refund_id refundId,r.order_id orderId,r.refund_status status,r.refund_amount_cents amountCents,
             r.reason_detail reason,r.cs_reviewer_staff_id reviewerId,x.player_profile_id responsiblePlayerId,
             x.reason responsibilityReason,x.confirmed_staff_id confirmedStaffId,p.stage_nickname responsibleName,
             CASE
               WHEN NOT EXISTS(SELECT 1 FROM player_earning e WHERE e.club_id=r.club_id AND e.order_id=r.order_id)
                 THEN 'NONE'
               WHEN (SELECT COUNT(*) FROM order_player op WHERE op.club_id=r.club_id AND op.order_id=r.order_id)=1
                 THEN 'SOLO_AUTO'
               ELSE 'TEAM_CONFIRMED'
             END recoveryRule,
             (SELECT GROUP_CONCAT(CONCAT(ep.stage_nickname,' #',e.player_profile_id) ORDER BY e.player_profile_id SEPARATOR '、')
                FROM player_earning e JOIN club_player_profile ep USING(club_id,player_profile_id)
                WHERE e.club_id=r.club_id AND e.order_id=r.order_id AND e.earned_cents>0) participants
            FROM trd_order_refund r LEFT JOIN merchant_refund_responsibility x USING(club_id,order_id,refund_id)
            LEFT JOIN club_player_profile p ON p.club_id=x.club_id AND p.player_profile_id=x.player_profile_id
            WHERE r.club_id=? ORDER BY r.created_at DESC LIMIT 100
            """,s.club());
        return ok(MerchantReviewHints.apply(db,s,rows,MerchantReviewHints.Kind.REFUND));
    }
    @GetMapping("/withdraws") @Access(value=MERCHANT,permission="withdraw.approve")
    Api<?> withdrawals(){
        return ok(db.list("""
            SELECT w.withdraw_id withdrawId,w.apply_amount_cents amountCents,w.withdraw_status status,
                w.player_profile_id playerId,w.payout_method method,m.media_id evidenceId,
                w.manual_claimed_at claimedAt,w.manual_claim_staff_id claimStaffId,w.manual_payee_hint maskedAccount,
                (SELECT h.next_staff_id FROM staff_handoff h WHERE h.club_id=w.club_id
                   AND h.withdrawal_id=w.withdraw_id AND h.event_kind='CLAIM_REVIEW'
                   ORDER BY h.sequence_id DESC LIMIT 1) reviewStaffId,
                (w.withdraw_status='MANUAL_CLAIMED' AND w.manual_claim_staff_id=? AND m.media_id IS NULL) canUpload,
                (m.media_id IS NOT NULL AND m.owner_user_id<>? AND m.owner_user_id<>w.player_user_id) canVerify
            FROM fin_player_withdraw w LEFT JOIN media_file m ON m.club_id=w.club_id
                AND w.payout_method='MANUAL' AND w.withdraw_status IN ('PENDING_AUDIT','MANUAL_CLAIMED')
                AND m.media_id=(SELECT MAX(f.media_id) FROM media_file f WHERE f.club_id=w.club_id
                    AND f.withdrawal_id=w.withdraw_id AND f.scope='WITHDRAW_EVIDENCE' AND f.public_path IS NULL)
            WHERE w.club_id=? AND w.player_user_id<>?
            ORDER BY (w.withdraw_status='MANUAL_CLAIMED') DESC,(w.withdraw_status='PENDING_AUDIT') DESC,
                w.created_at DESC,w.withdraw_id DESC LIMIT 100
            """,s.staff(),s.user(),s.club(),s.user()));
    }
    @PostMapping("/withdraws/{id}/approve") @Access(value=MERCHANT,permission="withdraw.approve",write=true)
    Api<?> approve(@PathVariable long id,@Valid @RequestBody TradeController.Review body) {
        return writes.run(List.of(id,body),()->{
            var w=db.one("SELECT * FROM fin_player_withdraw WHERE club_id=? AND withdraw_id=? FOR UPDATE",s.club(),id);
            require(num(w,"player_user_id")!=s.user(),40302);
            require("PENDING_AUDIT".equals(w.get("withdraw_status")) && (!body.approve() || "AUTO".equals(w.get("payout_method"))),40907);
            require(db.find("""
                SELECT 1 FROM fin_action WHERE club_id=? AND kind='WITHDRAW'
                AND (biz_no=? OR order_id=?) LIMIT 1 FOR UPDATE
                """,s.club(),w.get("withdraw_no"),id)==null,40907);
            require(db.find("""
                SELECT 1 FROM media_file WHERE club_id=? AND withdrawal_id=? AND scope='WITHDRAW_EVIDENCE' LIMIT 1
                """,s.club(),id)==null,40907);
            String status=body.approve()?"AUTO_PENDING":"REJECTED";
            long amount=num(w,"apply_amount_cents");
            if(!body.approve()) {
                require(db.update("""
                    UPDATE club_player_profile SET frozen_withdraw_cents=frozen_withdraw_cents-?,withdrawable_cents=withdrawable_cents+?
                    WHERE club_id=? AND player_profile_id=? AND frozen_withdraw_cents>=?
                    """,amount,amount,s.club(),w.get("player_profile_id"),amount)==1,40906);
            } else {
                wallet.authorizePayout(w);
                require(db.update("""
                    INSERT INTO fin_action(action_id,club_id,order_id,kind,biz_no,channel,config_version,receiver_ref,cfg_verified,
                        amount_cents,request_digest,state)
                    SELECT ?,club_id,?,'WITHDRAW',?,channel,config_version,receiver_ref,1,?,UNHEX(SHA2(?,256)),'READY'
                    FROM pay_config_version WHERE club_id=? AND state='ACTIVE' AND is_verified=1
                    """,id(),id,w.get("withdraw_no"),amount,id+":"+amount,s.club())==1,40203);
            }
            db.update("UPDATE fin_player_withdraw SET withdraw_status=?,audit_manager_staff_id=? WHERE club_id=? AND withdraw_id=?",
                status,s.staff(),s.club(),id);
            return Map.of("withdrawId",id,"status",status);
        });
    }
    @PutMapping("/staff/me/duty-status") @Access(value=MERCHANT,permission="staff.duty",write=true)
    Api<?> duty(@Valid @RequestBody BoosterController.Shift body) {
        return writes.run(body,()->{
            db.update("UPDATE club_staff SET work_duty_status=? WHERE club_id=? AND staff_id=?",body.status().name(),s.club(),s.staff());
            return body;
        });
    }

    private Map<String,Object> boss(String shortId,boolean lock) {
        require(shortId.matches("[0-9]{7,8}"),40000);
        var target=db.one("""
            SELECT b.user_id uid,u.boss_short_id bossShortId,b.club_nickname nickname,
              CONCAT('/api/v1/club/media/',b.club_id,'/',b.avatar_media_id) avatarUrl
            FROM club_member_binding b JOIN usr_account u USING(user_id) WHERE b.club_id=? AND u.boss_short_id=?
            AND b.member_status='JOINED' AND u.account_status='ACTIVE'
            """+(lock?" FOR UPDATE":""),s.club(),shortId);
        require(db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=?",num(target,"uid"))==null,40907);
        return target;
    }
    @GetMapping("/cs-locks/lookup-boss") @Access(value=MERCHANT,permission="cs.lock")
    Api<?> lookupBoss(@RequestParam String bossShortId) {
        var row=boss(bossShortId,false);
        row.put("cooldownSeconds",db.number("""
            SELECT GREATEST(0,COALESCE(TIMESTAMPDIFF(SECOND,UTC_TIMESTAMP(3),MAX(CASE
              WHEN x.lock_status='ACTIVE' AND x.expire_at<=UTC_TIMESTAMP(3) AND x.matched_order_count=0
                THEN x.expire_at+INTERVAL t.cs_lock_cooldown_minutes MINUTE ELSE x.cooldown_until END)),0))
            FROM cs_boss_lock_record x JOIN club_tenant t USING(club_id)
            WHERE x.club_id=? AND x.boss_user_id=? AND x.cs_staff_id=?
            """,s.club(),row.remove("uid"),s.staff()));
        return ok(row);
    }
    @PostMapping("/cs-locks") @Access(value=MERCHANT,permission="cs.lock",write=true)
    Api<?> lockBoss(@Valid @RequestBody Boss body) {
        return writes.run(body,()->{
            var staff=db.one("""
                SELECT st.work_duty_status,t.cs_max_active_locks,t.cs_lock_cooldown_minutes FROM club_staff st JOIN club_tenant t USING(club_id)
                WHERE st.club_id=? AND st.staff_id=? AND st.staff_status='ACTIVE' FOR UPDATE
                """,s.club(),s.staff());
            require("ON_DUTY".equals(staff.get("work_duty_status")),40302);
            long uid=num(boss(body.bossShortId(),true),"uid");
            require(uid!=s.user(),40302);
            var now=db.jdbcTime();
            db.update("""
                UPDATE cs_boss_lock_record SET lock_status='EXPIRED',
                    cooldown_until=IF(matched_order_count=0,expire_at+INTERVAL ? MINUTE,NULL)
                WHERE club_id=? AND boss_user_id=? AND lock_status='ACTIVE' AND expire_at<=?
                """,staff.get("cs_lock_cooldown_minutes"),s.club(),uid,now);
            var prior=db.find("SELECT * FROM cs_boss_lock_record WHERE club_id=? AND boss_user_id=? AND lock_status='ACTIVE' FOR UPDATE",s.club(),uid);
            require(prior==null,40902);
            require(db.find("""
                SELECT 1 FROM cs_boss_lock_record WHERE club_id=? AND boss_user_id=? AND cs_staff_id=?
                AND cooldown_until>? LIMIT 1 FOR UPDATE
                """,s.club(),uid,s.staff(),now)==null,40903);
            require(db.number("SELECT COUNT(*) FROM cs_boss_lock_record WHERE club_id=? AND cs_staff_id=? AND lock_status='ACTIVE' AND expire_at>?",
                s.club(),s.staff(),now)<num(staff,"cs_max_active_locks"),40907);
            long lid=id();
            db.update("""
                INSERT INTO cs_boss_lock_record(lock_id,club_id,cs_staff_id,boss_user_id,boss_short_id,locked_at)
                VALUES(?,?,?,?,?,?)
                """,lid,s.club(),s.staff(),uid,body.bossShortId(),now);
            return Map.of("lockId",lid,"lockedAt",now,"expireAt",now.plusHours(5),"durationMinutes",300);
        });
    }
    @GetMapping("/cs-locks/my-active") @Access(value=MERCHANT,permission="cs.lock")
    Api<?> active() {
        return ok(db.list("""
            SELECT lock_id lockId,boss_short_id bossShortId,expire_at expireAt,matched_order_count orders,
              matched_pay_cents netCents,GREATEST(TIMESTAMPDIFF(SECOND,UTC_TIMESTAMP(3),expire_at),0) remainingSeconds
            FROM cs_boss_lock_record WHERE club_id=? AND cs_staff_id=? AND lock_status='ACTIVE' AND expire_at>UTC_TIMESTAMP(3)
            ORDER BY expire_at
            """,s.club(),s.staff()));
    }
    @GetMapping("/rankings/cs-performance") @Access(value=MERCHANT,permission="cs.rank")
    Api<?> performance(@RequestParam(defaultValue="ALL") StoreController.Period period) {
        String during=switch(period) {
            case ALL->"";
            case DAY->" AND DATE(occurred_at+INTERVAL 8 HOUR)=DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR)";
            case WEEK->" AND YEARWEEK(occurred_at+INTERVAL 8 HOUR,3)=YEARWEEK(UTC_TIMESTAMP()+INTERVAL 8 HOUR,3)";
            case MONTH->" AND EXTRACT(YEAR_MONTH FROM occurred_at+INTERVAL 8 HOUR)=EXTRACT(YEAR_MONTH FROM UTC_TIMESTAMP()+INTERVAL 8 HOUR)";
        };
        return ok(db.list("""
            SELECT st.staff_id staffId,st.staff_name name,SUM(l.amount_delta_cents) netCents,
              SUM(CASE WHEN l.event_type IN ('ORDER_PAID','ADJUST_IN') THEN 1 WHEN l.event_type='ADJUST_OUT' THEN -1 ELSE 0 END) orders FROM cs_performance_ledger l JOIN club_staff st
              ON st.club_id=l.club_id AND st.staff_id=l.cs_staff_id WHERE l.club_id=?
            """+during+" GROUP BY st.staff_id,st.staff_name ORDER BY netCents DESC,st.staff_id",s.club()));
    }

    @GetMapping("/dispatch-push-policy") @Access(value=MERCHANT,permission="dispatch.write")
    Api<?> policy(){
        return ok(db.one("""
            SELECT dispatch_mode mode,ungrabbed_escalate_sec escalateSeconds,high_value_threshold_cents highValueCents,
              urgent_remind_enabled urgent,high_value_remind_enabled highValue,voice_template voiceTemplate,tiers_json tiers
            FROM club_dispatch_push_policy WHERE club_id=?
            """,s.club()));
    }
    @PutMapping("/dispatch-push-policy") @Access(value=MERCHANT,permission="dispatch.write",write=true)
    Api<?> policy(@Valid @RequestBody Policy body) throws Exception {
        require(body.tiers()==null || body.tiers().stream().distinct().count()==body.tiers().size(),40000);
        String tiers=json.writeValueAsString(body.tiers()==null?List.of():body.tiers());
        require(!body.mode().equals("TIERED_PRIORITY") || body.tiers()!=null && !body.tiers().isEmpty(),40000);
        return writes.run(body,()->{
            db.update("""
                INSERT INTO club_dispatch_push_policy(club_id,dispatch_mode,ungrabbed_escalate_sec,high_value_threshold_cents,
                    urgent_remind_enabled,high_value_remind_enabled,voice_template,tiers_json,updated_by)
                VALUES(?,?,?,?,?,?,?,?,?) AS n ON DUPLICATE KEY UPDATE dispatch_mode=n.dispatch_mode,
                    ungrabbed_escalate_sec=n.ungrabbed_escalate_sec,high_value_threshold_cents=n.high_value_threshold_cents,
                    urgent_remind_enabled=n.urgent_remind_enabled,high_value_remind_enabled=n.high_value_remind_enabled,
                    voice_template=n.voice_template,tiers_json=n.tiers_json,updated_by=n.updated_by
                """,s.club(),body.mode(),body.escalateSeconds(),body.highValueCents(),body.urgent(),body.highValue(),
                body.voiceTemplate(),tiers,s.staff());
            return body;
        });
    }

    @GetMapping("/rbac/grants") @Access(value=MERCHANT,permission="staff.read")
    Api<?> grants(){return ok(Map.of("staffId",s.staff(),"permissions",new TreeSet<>(s.permissions())));}

    @GetMapping("/rbac/editor") @Access(value=MERCHANT,permission="rbac.manage")
    Api<?> editor(){return ok(rbac.editor());}

    @GetMapping("/rbac/roles") @Access(value=MERCHANT,permission="rbac.manage")
    Api<?> roles() {
        return ok(db.list("SELECT role_id roleId,role_name name,permissions_json permissions,push_event_scopes_json pushEvents FROM club_role WHERE club_id=?",s.club()));
    }
    @PostMapping("/rbac/roles") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    Api<?> createRole(@RequestBody @Valid Role body,@RequestParam(required=false) String revision)throws Exception {
        return role(null,body,revision);
    }
    @PutMapping("/rbac/roles/{id}") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    Api<?> editRole(@PathVariable long id,@RequestBody @Valid Role body,@RequestParam(required=false) String revision)throws Exception {
        return role(id,body,revision);
    }
    private Set<String> grantsOf(Object permissions){
        try { return new TreeSet<>(Arrays.asList(json.readValue(permissions.toString(),String[].class))); }
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
    }
    // All RBAC mutations lock the tenant first, then actor roles, then the target.
    // The gateway snapshot alone can go stale while a concurrent revocation commits.
    private Set<String> lockGrants(String revision){
        db.one("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' FOR UPDATE",s.club());
        var roles=db.list("""
            SELECT r.permissions_json FROM club_staff st JOIN club_staff_role_rel sr USING(club_id,staff_id)
            JOIN club_role r USING(club_id,role_id) WHERE st.club_id=? AND st.user_id=? AND st.staff_id=?
              AND st.staff_status='ACTIVE' ORDER BY r.role_id FOR UPDATE
            """,s.club(),s.user(),s.staff());
        Set<String> held=new TreeSet<>();
        for(var role:roles)held.addAll(grantsOf(role.get("permissions_json")));
        require(held.contains("rbac.manage"),40302);
        // Older clients do not send a revision. M5-5 sends it on every mutation. Verify
        // only after locking this club and rechecking live grants, not on idempotent replay.
        if(revision!=null) {
            var view=rbac.editor();
            require(view.revision().equals(revision),40907);
            held.retainAll(view.grantable());
        }
        return held;
    }
    private Object versioned(Object input,String revision) {
        return revision==null?input:List.of(input,revision);
    }
    private Api<?> role(Long roleId,Role body,String revision)throws Exception {
        String permissions=json.writeValueAsString(new TreeSet<>(body.permissions()));
        Set<String> scopes=body.pushEvents()==null?Set.of():new TreeSet<>(body.pushEvents());
        require(MerchantRbac.validEvents(scopes,body.permissions()),40302);
        String events=json.writeValueAsString(scopes);
        var input=List.of(roleId==null?0:roleId,body.name(),permissions,body.pushEvents()==null?"keep":events);
        return writes.run(versioned(input,revision),()->{
            var held=lockGrants(revision);
            require(held.containsAll(body.permissions()),40302);
            long id=roleId==null?id():roleId;
            if(roleId==null) db.update("""
                INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json,created_by)
                VALUES(?,?,?,?,?,?,?)
                """,id,s.club(),"CUSTOM_"+id,body.name(),permissions,events,s.staff());
            else {
                var previous=db.one("SELECT permissions_json FROM club_role WHERE club_id=? AND role_id=? FOR UPDATE",s.club(),id);
                require(held.containsAll(grantsOf(previous.get("permissions_json"))),40302);
                require(db.find("""
                    SELECT 1 FROM club_staff_role_rel sr JOIN club_staff st USING(club_id,staff_id)
                    JOIN club_tenant t USING(club_id) WHERE sr.club_id=? AND sr.role_id=?
                    AND (sr.staff_id=? OR st.user_id=t.owner_user_id) LIMIT 1 FOR UPDATE
                    """,s.club(),id,s.staff())==null,40302);
                require(db.update("UPDATE club_role SET role_name=?,permissions_json=?,"+
                    "push_event_scopes_json=COALESCE(?,push_event_scopes_json) WHERE club_id=? AND role_id=? AND is_system_preset=0 AND role_code<>'OWNER'",
                    body.name(),permissions,body.pushEvents()==null?null:events,s.club(),id)==1,40400);
            }
            return Map.of("roleId",id);
        });
    }
    @GetMapping("/staff") @Access(value=MERCHANT,permission="rbac.manage")
    Api<?> staff(){return ok(db.list("""
        SELECT st.staff_id staffId,st.staff_name name,st.staff_status status,st.work_duty_status dutyStatus,
          GROUP_CONCAT(sr.role_id ORDER BY sr.role_id) roleIds FROM club_staff st LEFT JOIN club_staff_role_rel sr USING(club_id,staff_id)
        WHERE st.club_id=? GROUP BY st.staff_id ORDER BY st.staff_id
        """,s.club()));}
    private void protectOwner(long staff) {
        db.one("""
            SELECT st.staff_id FROM club_staff st JOIN club_tenant t USING(club_id)
            WHERE st.club_id=? AND st.staff_id=? AND st.user_id<>t.owner_user_id AND st.staff_status='ACTIVE' FOR UPDATE
            """,s.club(),staff);
    }
    private void checkTarget(long staff,Set<String> held){
        protectOwner(staff);
        for(var role:db.list("""
            SELECT r.permissions_json FROM club_staff_role_rel sr JOIN club_role r USING(club_id,role_id)
            WHERE sr.club_id=? AND sr.staff_id=? ORDER BY r.role_id FOR UPDATE
            """,s.club(),staff))require(held.containsAll(grantsOf(role.get("permissions_json"))),40302);
    }
    private void assign(long staff,Set<Long> roles,Set<String> held) {
        require(staff!=s.staff(),40302);
        checkTarget(staff,held);
        db.update("DELETE FROM club_staff_role_rel WHERE club_id=? AND staff_id=?",s.club(),staff);
        for(long role:new TreeSet<>(roles)) {
            var r=db.one("SELECT permissions_json,role_code='OWNER' owner_role FROM club_role WHERE club_id=? AND role_id=? FOR SHARE",s.club(),role);
            require(!flag(r,"owner_role") && held.containsAll(grantsOf(r.get("permissions_json"))),40302);
            db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id,assigned_by) VALUES(?,?,?,?)",s.club(),staff,role,s.staff());
        }
    }
    @PostMapping("/staff") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    Api<?> addStaff(@Valid @RequestBody Hire body,@RequestParam(required=false) String revision){
        return writes.run(versioned(body,revision),()->{
            var held=lockGrants(revision);
            long uid=num(boss(body.bossShortId(),true),"uid"),staff=id();
            require(uid!=s.user(),40302);
            db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name,created_by) VALUES(?,?,?,?,?)",
                staff,s.club(),uid,body.name(),s.staff());
            assign(staff,body.roleIds(),held);
            return Map.of("staffId",staff);
        });
    }
    @PutMapping("/staff/{id}/roles") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    Api<?> roles(@PathVariable long id,@Valid @RequestBody Grant grant,@RequestParam(required=false) String revision){
        return writes.run(versioned(List.of(id,new TreeSet<>(grant.roleIds())),revision),()->{
            assign(id,grant.roleIds(),lockGrants(revision));
            return Map.of("staffId",id);
        });
    }
    @DeleteMapping("/staff/{id}") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    Api<?> remove(@PathVariable long id,@RequestParam(required=false) String revision) {
        return endDuty(id,revision,"INACTIVE");
    }
    @PostMapping("/staff/{id}/suspend") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    Api<?> suspend(@PathVariable long id,@RequestParam(required=false) String revision) {
        return endDuty(id,revision,"SUSPENDED");
    }
    private Api<?> endDuty(long id,String revision,String state) {
        return writes.run(()->{
            require(id!=s.staff(),40302);
            // Writes locks the acting account before checking access. Wait for any earlier work
            // by the departing user, then block new transactions until revocation commits.
            var staff=db.one("SELECT user_id FROM club_staff WHERE club_id=? AND staff_id=?",s.club(),id);
            db.one("SELECT 1 FROM usr_account WHERE user_id=? FOR UPDATE",staff.get("user_id"));
            return s.club();
        },versioned(id,revision),()->{
            checkTarget(id,lockGrants(revision));
            return handoffs.revoke(s.club(),s.staff(),id,state);
        });
    }
}
