package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@Access(ACCOUNT)
class IdentityController {
    private final Db db;
    private final Tokens tokens;
    private final Session s;
    private final Writes writes;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();
    private final String dummy=passwords.encode(UUID.randomUUID().toString());

    IdentityController(Db db,Tokens tokens,Session s,Writes writes) {
        this.db=db; this.tokens=tokens; this.s=s; this.writes=writes;
    }

    private long official() {
        return db.number("SELECT club_id FROM club_tenant WHERE is_official_demo=1 AND club_status='ACTIVE'");
    }
    private Map<String,Object> memberships(long uid) {
        var clubs=db.list("""
            SELECT t.club_id clubId,t.club_name clubName,t.club_status status,b.club_nickname nickname,l.level_name memberLevel,
             b.is_pinned pinned,b.mute_notifications muteNotifications,b.switch_wealth_stealth wealthStealth,
             b.switch_upgrade_broadcast upgradeBroadcast,b.switch_colored_nickname coloredNickname,
             (t.club_id=u.last_active_club_id) active,
             EXISTS(SELECT 1 FROM club_staff cs WHERE cs.club_id=b.club_id AND cs.user_id=b.user_id AND cs.staff_status='ACTIVE') merchant,
             EXISTS(SELECT 1 FROM club_player_profile p WHERE p.club_id=b.club_id AND p.user_id=b.user_id AND p.audit_status='APPROVED') booster
            FROM club_member_binding b JOIN club_tenant t USING(club_id) JOIN usr_account u USING(user_id)
            JOIN club_membership_level l ON l.club_id=b.club_id AND l.level_no=b.wealth_level
            WHERE b.user_id=? AND b.member_status='JOINED' AND t.is_official_demo=0
            ORDER BY b.is_pinned DESC,b.joined_at DESC,t.club_id
            """,uid);
        var data=new LinkedHashMap<String,Object>();
        data.put("clubs",clubs);
        data.put("officialExperienceClubId",clubs.isEmpty()?official():null);
        data.put("lastActiveClubId",clubs.isEmpty()?data.get("officialExperienceClubId"):
            clubs.stream().filter(c->flag(c,"active")).map(c->c.get("clubId")).findFirst().orElse(null));
        return data;
    }

    @GetMapping("/api/v1/bootstrap") @Access(PUBLIC)
    Api<?> bootstrap() {
        var data=memberships(s.viewer());
        if(s.viewer()>0)data.put("identities",identities(s.viewer()));
        data.put("privacyVersion",db.one("SELECT config_value FROM plat_system_config WHERE config_key='privacy_version'").get("config_value"));
        return ok(data);
    }

    record Login(@NotNull @Pattern(regexp="[0-9]{7,8}") String bossShortId,@NotBlank @Size(max=72) String password) {}
    @PostMapping("/api/v1/auth/password-login") @Access(PUBLIC)
    Api<?> login(@Valid @RequestBody Login input) {
        var user=db.find("SELECT user_id,password_hash FROM usr_account WHERE boss_short_id=? AND account_status='ACTIVE'",input.bossShortId());
        require(input.password().getBytes(StandardCharsets.UTF_8).length<=72 && passwords.matches(input.password(),
            user==null?dummy:user.get("password_hash").toString()) && user!=null,40100);
        long uid=num(user,"user_id");
        var data=memberships(uid);
        var identities=identities(uid);
        data.put("accessToken",tokens.issue(uid,input.bossShortId(),identities));
        data.put("identities",identities);
        data.put("bossShortId",input.bossShortId());
        return ok(data);
    }
    private List<Map<String,Object>> identities(long uid) {
        return db.list("""
            SELECT t.club_id clubId,t.club_name clubName,'MERCHANT_MODE' mode FROM club_staff st JOIN club_tenant t USING(club_id)
            WHERE st.user_id=? AND st.staff_status='ACTIVE' AND t.club_status='ACTIVE'
            UNION ALL SELECT t.club_id,t.club_name,'BOOSTER_MODE' FROM club_player_profile p JOIN club_tenant t USING(club_id)
            JOIN usr_account u USING(user_id) WHERE p.user_id=? AND p.audit_status='APPROVED'
            AND t.club_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
            """,uid,uid);
    }
    @GetMapping("/merchant-api/v1/me") @Access(value=MERCHANT,permission="staff.read")
    Api<?> staff() {
        var row=db.one("SELECT staff_id staffId,club_id clubId,work_duty_status status,staff_name name FROM club_staff WHERE club_id=? AND staff_id=?",
            s.club(),s.staff());
        row.put("permissions",s.permissions());
        return ok(row);
    }

    record Invite(@NotBlank @Size(max=100) String inviteCode) {
        String code() {
            String v=Normalizer.normalize(inviteCode,Normalizer.Form.NFKC).replaceAll("(?U)\\s+","").replaceFirst("^/s/","");
            require(v.matches("[\\p{IsHan}a-zA-Z0-9]{2,16}"),40000);
            return v.toUpperCase(Locale.ROOT);
        }
    }
    private Map<String,Object> invite(String code,boolean lock) {
        return db.one("""
            SELECT i.club_id clubId,c.club_name clubName,i.code_id codeId,
              (i.max_uses>0 AND i.joined_count>=i.max_uses) exhausted
            FROM club_invite_code i JOIN club_tenant c USING(club_id)
            WHERE i.invite_code_norm=? AND i.target_role='CUSTOMER' AND i.status=1
              AND (i.expires_at IS NULL OR i.expires_at>UTC_TIMESTAMP(3))
              AND c.is_official_demo=0 AND c.club_status='ACTIVE'
            """+(lock?" FOR UPDATE":""),code);
    }
    @PostMapping("/api/v1/clubs/resolve-invite") @Access(PUBLIC)
    Api<?> preview(@Valid @RequestBody Invite input) {
        var row=invite(input.code(),false);
        require(!flag(row,"exhausted"),40400);
        return ok(Map.of("clubId",row.get("clubId"),"clubName",row.get("clubName")));
    }
    @PostMapping("/api/v1/my-clubs/join") @Access(value=ACCOUNT,write=true)
    Api<?> join(@Valid @RequestBody Invite input,@RequestHeader(value="X-Club-Id",required=false) Long target) {
        String code=input.code();
        return writes.run(()->{
            long club=num(invite(code,true),"clubId");
            require(target==null || target==club,40301);
            return club;
        },code,()->{
            long club=s.club(), uid=s.user();
            var old=db.find("SELECT member_status FROM club_member_binding WHERE club_id=? AND user_id=? FOR UPDATE",club,uid);
            require(old==null || !"BLOCKED".equals(old.get("member_status")),40301);
            if(old==null || !"JOINED".equals(old.get("member_status"))) {
                require(db.update("""
                    UPDATE club_invite_code SET joined_count=joined_count+1 WHERE club_id=? AND invite_code_norm=?
                    AND (max_uses=0 OR joined_count<max_uses)
                    """,club,code)==1,40400);
                db.update("""
                    INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname)
                    VALUES(?,?,?,'新会员') ON DUPLICATE KEY UPDATE member_status='JOINED',left_at=NULL,
                    source_invite_code=?,joined_at=UTC_TIMESTAMP(3)
                    """,club,uid,code,code);
            }
            db.update("UPDATE usr_account SET last_active_club_id=? WHERE user_id=?",club,uid);
            return Map.of("clubId",club,"lastActiveClubId",club);
        });
    }
    @GetMapping("/api/v1/my-clubs") @Access(ACCOUNT)
    Api<?> clubs() { return ok(memberships(s.user())); }

    private void member(long club,boolean lock) {
        require(db.find("""
            SELECT 1 FROM club_member_binding b JOIN club_tenant t USING(club_id)
            WHERE b.club_id=? AND b.user_id=? AND b.member_status='JOINED' AND t.is_official_demo=0
            """+(lock?" FOR UPDATE":""),club,s.user())!=null,40301);
    }
    record Preferences(Boolean activate, Boolean pinned, Boolean muteNotifications, Boolean upgradeBroadcast,
                       Boolean wealthStealth, Boolean coloredNickname) {}
    @PatchMapping("/api/v1/my-clubs/{club}/preferences") @Access(value=ACCOUNT,write=true)
    Api<?> preferences(@PathVariable long club,@RequestHeader("X-Club-Id") long header,@RequestBody Preferences p) {
        require(club==header,40301);
        return writes.run(()->club,p,()->{
            member(club,true);
            db.update("""
                UPDATE club_member_binding SET is_pinned=COALESCE(?,is_pinned),
                 mute_notifications=COALESCE(?,mute_notifications),switch_upgrade_broadcast=COALESCE(?,switch_upgrade_broadcast),
                 switch_wealth_stealth=COALESCE(?,switch_wealth_stealth),switch_colored_nickname=COALESCE(?,switch_colored_nickname)
                WHERE club_id=? AND user_id=?
                """,p.pinned(),p.muteNotifications(),p.upgradeBroadcast(),p.wealthStealth(),p.coloredNickname(),club,s.user());
            if(Boolean.TRUE.equals(p.activate())) {
                require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE'",club)!=null,40301);
                db.update("UPDATE usr_account SET last_active_club_id=? WHERE user_id=?",club,s.user());
            }
            return Map.of("clubId",club);
        });
    }
    private List<String> blockers(long club) {
        long uid=s.user();
        var row=db.one("""
            SELECT EXISTS(SELECT 1 FROM trd_order o WHERE o.club_id=? AND
              (o.customer_user_id=? OR EXISTS(SELECT 1 FROM club_player_profile p WHERE p.club_id=o.club_id AND p.user_id=?
                 AND (p.player_profile_id=o.primary_player_profile_id OR EXISTS(
                   SELECT 1 FROM order_player x WHERE x.club_id=o.club_id AND x.order_id=o.order_id
                   AND x.player_profile_id=p.player_profile_id AND x.state='SERVING'))))
              AND o.order_status NOT IN ('COMPLETED','REFUNDED','CANCELLED')) openOrder,
              (EXISTS(SELECT 1 FROM trd_order_refund WHERE club_id=? AND customer_user_id=?
                 AND refund_status NOT IN ('SUCCEEDED','REJECTED','FAILED'))
               OR EXISTS(SELECT 1 FROM order_complaint WHERE club_id=? AND customer_user_id=? AND state<>'CLOSED')) afterSales,
              EXISTS(SELECT 1 FROM club_player_profile p WHERE p.club_id=? AND p.user_id=? AND
                 (p.withdrawable_cents>0 OR p.pending_settle_cents>0 OR p.frozen_withdraw_cents>0 OR p.deposit_paid_cents>0
                  OR EXISTS(SELECT 1 FROM player_deposit d WHERE d.club_id=p.club_id AND d.player_profile_id=p.player_profile_id
                    AND d.state NOT IN ('CLOSED','REFUNDED')))) playerFunds,
              EXISTS(SELECT 1 FROM club_customer_prepaid_wallet WHERE club_id=? AND user_id=? AND balance_cents>0) wallet
            """,club,uid,uid,club,uid,club,uid,club,uid,club,uid);
        return row.keySet().stream().filter(k->flag(row,k)).toList();
    }
    @GetMapping("/api/v1/my-clubs/{club}/leave-check")
    Api<?> check(@PathVariable long club,@RequestHeader("X-Club-Id") long header) {
        require(club==header,40301);
        member(club,false);
        var list=blockers(club);
        return ok(Map.of("canLeave",list.isEmpty(),"blockers",list));
    }
    @DeleteMapping("/api/v1/my-clubs/{club}") @Access(value=ACCOUNT,write=true)
    Api<?> leave(@PathVariable long club,@RequestHeader("X-Club-Id") long header) {
        require(header==club,40301);
        return writes.run(()->club,club,()->{
            member(club,true);
            require(blockers(club).isEmpty(),40906);
            db.update("UPDATE club_member_binding SET member_status='LEFT',left_at=UTC_TIMESTAMP(3) WHERE club_id=? AND user_id=?",club,s.user());
            db.update("""
                UPDATE usr_account SET last_active_club_id=COALESCE((SELECT b.club_id FROM club_member_binding b
                JOIN club_tenant t USING(club_id) WHERE b.user_id=? AND b.member_status='JOINED' AND t.is_official_demo=0
                AND t.club_status='ACTIVE' ORDER BY b.is_pinned DESC,b.joined_at DESC,b.club_id LIMIT 1),0)
                WHERE user_id=? AND last_active_club_id=?
                """,s.user(),s.user(),club);
            return Map.of("leftClubId",club);
        });
    }
}
