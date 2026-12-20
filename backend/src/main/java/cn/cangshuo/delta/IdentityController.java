package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.transaction.annotation.*;
import org.springframework.dao.DuplicateKeyException;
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
    private final OpsPolicy ops;
    private final Gateway gateway;
    private final HttpServletRequest request;
    private final SmsVerification verification;
    private final AccountSecrets secrets;
    private final java.security.SecureRandom random=new java.security.SecureRandom();
    private final Writes writes;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();
    private final String dummy=passwords.encode(UUID.randomUUID().toString());

    IdentityController(Db db,Tokens tokens,Session s,Writes writes,Gateway gateway,HttpServletRequest request,
                       SmsVerification verification,AccountSecrets secrets,OpsPolicy ops) {
        this.ops=ops;
        this.gateway=gateway; this.request=request; this.verification=verification; this.secrets=secrets;
        this.db=db; this.tokens=tokens; this.s=s; this.writes=writes;
    }

    private Long official() {
        var row=db.find("SELECT club_id FROM club_tenant WHERE is_official_demo=1 AND club_status='ACTIVE' LIMIT 1");
        return row==null?null:num(row,"club_id");
    }
    private Map<String,Object> memberships(long uid) {
        var clubs=db.list("""
            SELECT t.club_id clubId,t.club_name clubName,t.club_status status,b.club_nickname nickname,
             b.wealth_level memberLevelNo,l.level_name memberLevel,li.media_url memberLevelIconUrl,
             b.is_pinned pinned,b.mute_notifications muteNotifications,b.switch_wealth_stealth wealthStealth,
             b.switch_upgrade_broadcast upgradeBroadcast,b.switch_colored_nickname coloredNickname,
             (t.club_id=u.last_active_club_id) active,
             EXISTS(SELECT 1 FROM club_staff cs WHERE cs.club_id=b.club_id AND cs.user_id=b.user_id AND cs.staff_status='ACTIVE') merchant,
             EXISTS(SELECT 1 FROM club_player_profile p WHERE p.club_id=b.club_id AND p.user_id=b.user_id AND p.audit_status='APPROVED') booster
            FROM club_member_binding b JOIN club_tenant t USING(club_id) JOIN usr_account u USING(user_id)
            JOIN club_membership_level l ON l.club_id=b.club_id AND l.level_no=b.wealth_level
            LEFT JOIN media_file li ON li.club_id=l.club_id AND li.media_id=l.icon_media_id AND li.scope='STORE'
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
        long viewer=s.androidRelease().blocked()?0:s.viewer();
        var data=memberships(viewer);
        if(viewer>0) {
            data.put("identities",identities(s.viewer()));
            // A menu capability for this authenticated visitor, never an authorization token.
            data.put("externalPromoter",data.get("lastActiveClubId") instanceof Number club
                && club.longValue()>0 && gateway.canVisit(s.viewer(),club.longValue())
                && db.find("""
                    SELECT 1 FROM plat_promoter p JOIN plat_promoter_level l USING(level_id)
                    WHERE p.user_id=? AND p.linked_club_id=0 AND p.promoter_status='ACTIVE'
                    """,s.viewer())!=null);
        }
        var config=new HashMap<String,String>();
        for(var row:db.list("""
            SELECT config_key,config_value FROM plat_system_config WHERE config_key IN
              ('privacy_version','maintenance_message','maintenance_recovery_at','android_latest_code','android_latest_name',
               'app_entry_mode','invite_gate_title','invite_gate_subtitle','official_demo_enabled',
               'official_demo_card_title','official_demo_card_desc')
            """)) config.put(row.get("config_key").toString(),row.get("config_value").toString());
        data.put("privacyVersion",config.getOrDefault("privacy_version","1"));
        data.put("maintenance",Map.of("enabled",gateway.maintenance(),
            "message",config.getOrDefault("maintenance_message","系统维护中"),
            "recoveryAt",config.getOrDefault("maintenance_recovery_at","")));
        data.put("version",Map.of("latestCode",config.getOrDefault("android_latest_code",""),
            "latestName",config.getOrDefault("android_latest_name","")));
        Long demoId=official();
        var demoCard=new LinkedHashMap<String,Object>();
        if(demoId!=null) {
            var d=db.find("""
                SELECT t.club_id,t.club_name,t.rating_score,COALESCE(ms.hours,'') hours
                  FROM club_tenant t LEFT JOIN merchant_storefront ms USING(club_id)
                 WHERE t.club_id=?
                """,demoId);
            if(d!=null) {
                demoCard.put("clubId",demoId);
                demoCard.put("name",config.getOrDefault("official_demo_card_title",Objects.toString(d.get("club_name"),"官方直营体验空间")));
                demoCard.put("desc",config.getOrDefault("official_demo_card_desc","官方示范价目、9秒声线与完整下单流程体验"));
                demoCard.put("score",Objects.toString(d.get("rating_score"),"5.00"));
                demoCard.put("hours",Objects.toString(d.get("hours"),""));
            }
        }
        var entryConfig=new LinkedHashMap<String,Object>();
        entryConfig.put("entryMode",config.getOrDefault("app_entry_mode","INVITE_FIRST"));
        entryConfig.put("inviteGateTitle",config.getOrDefault("invite_gate_title","欢迎进入专属俱乐部空间"));
        entryConfig.put("inviteGateSubtitle",config.getOrDefault("invite_gate_subtitle","输入俱乐部邀请码直达门店，或先浏览官方直营体验站"));
        entryConfig.put("officialDemoEnabled",!"0".equals(config.getOrDefault("official_demo_enabled","1")));
        entryConfig.put("officialDemoCard",demoCard.isEmpty()?null:demoCard);
        data.put("entryConfig",entryConfig);
        ops.bootstrap(s,data);
        return ok(data);
    }

    record Login(@Pattern(regexp="1[3-9][0-9]{9}") String phone,
                 @Pattern(regexp="[0-9]{7,8}") String bossShortId,
                 @NotBlank @Size(max=72) String password,
                 @Size(max=64) String deviceName) {
        @Override public String toString(){return "[REDACTED]";}
    }
    @PostMapping("/api/v1/auth/password-login") @Access(PUBLIC)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> login(@Valid @RequestBody Login input) {
        boolean byPhone=input.phone()!=null && !input.phone().isBlank();
        boolean byShort=input.bossShortId()!=null && !input.bossShortId().isBlank();
        require(byPhone ^ byShort,40000);
        if(byPhone) require(secrets.configured(),50300);
        String lookup=byPhone?secrets.phoneHash(input.phone()):input.bossShortId();
        String bucket=MerchantWebAuth.aliasBucket(byPhone,lookup);
        Map<String,Object> user=byPhone
            ? db.find("""
                SELECT user_id,boss_short_id,password_hash FROM usr_account
                WHERE phone_hash=? AND account_status='ACTIVE' FOR UPDATE
                """,lookup)
            : db.find("""
                SELECT user_id,boss_short_id,password_hash FROM usr_account
                WHERE boss_short_id=? AND account_status='ACTIVE' FOR UPDATE
                """,lookup);
        Long known=user==null?null:num(user,"user_id");
        MerchantWebAuth.reservePasswordAttempt(bucket,known);
        String hash=user==null?"":Objects.toString(user.get("password_hash"),"");
        boolean matched=input.password().getBytes(StandardCharsets.UTF_8).length<=72 &&
            passwords.matches(input.password(),hash.isEmpty()?dummy:hash) && !hash.isEmpty();
        require(matched,40100);
        gateway.recheckAndroidMutation();
        MerchantWebAuth.clearPasswordAttempts(bucket,known);
        return signedIn(known,user.get("boss_short_id").toString(),"PASSWORD",input.deviceName());
    }

    private String issueRefreshToken() {
        byte[] bytes=new byte[32];
        random.nextBytes(bytes);
        return "drt_"+Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private Api<?> signedIn(long uid,String shortId,String method,String device) {
        String label=device==null || device.isBlank()?s.client():device.strip();
        require(label.codePoints().noneMatch(c->Character.isISOControl(c) || Character.getType(c)==Character.FORMAT),40000);
        long sessionId=id();
        String refresh=issueRefreshToken();
        db.update("""
            INSERT INTO usr_login_session(session_id,user_id,client_type,app_version,device_label,login_method,
                                          expires_at,refresh_token_digest,last_active_at,absolute_expires_at)
            VALUES(?,?,?,?,?,?,UTC_TIMESTAMP(3)+INTERVAL 2 HOUR,UNHEX(?),UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)+INTERVAL 30 DAY)
            """,sessionId,uid,s.client(),request.getHeader("X-App-Version"),label,method,GovernanceKeys.sha(refresh));
        var data=memberships(uid);
        var identities=identities(uid);
        data.put("accessToken",tokens.issue(uid,shortId,identities,sessionId));
        data.put("refreshToken",refresh);
        data.put("expiresIn",7200);
        data.put("refreshExpiresIn",2592000);
        data.put("identities",identities);
        data.put("bossShortId",shortId);
        return ok(data);
    }

    record RefreshReq(@NotBlank @Pattern(regexp="drt_[A-Za-z0-9_-]{43}") String refreshToken) {
        @Override public String toString(){return "[REDACTED]";}
    }
    private record RefreshIdentity(long userId,long sessionId,String shortId) {}
    private RefreshIdentity lockRefresh(String digest) {
        var candidate=db.find("""
            SELECT user_id FROM usr_login_session
            WHERE refresh_token_digest=UNHEX(?) AND client_type=? AND revoked_at IS NULL
              AND absolute_expires_at>UTC_TIMESTAMP(3)
            """,digest,s.client());
        if(candidate==null)return null;
        long uid=num(candidate,"user_id");
        // Match logout, credential rotation and account closure: account first,
        // then the exact refresh row; do not trust the unlocked look-up.
        var owner=db.find("SELECT boss_short_id FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR UPDATE",uid);
        if(owner==null)return null;
        var row=db.find("""
            SELECT session_id FROM usr_login_session
            WHERE user_id=? AND refresh_token_digest=UNHEX(?) AND client_type=? AND revoked_at IS NULL
              AND absolute_expires_at>UTC_TIMESTAMP(3) FOR UPDATE
            """,uid,digest,s.client());
        return row==null?null:new RefreshIdentity(uid,num(row,"session_id"),owner.get("boss_short_id").toString());
    }
    @PostMapping("/api/v1/auth/refresh") @Access(PUBLIC)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> refresh(@Valid @RequestBody RefreshReq input) {
        require(request.getHeader("Authorization")==null,40100);
        String digest=GovernanceKeys.sha(input.refreshToken());
        var original=lockRefresh(digest);
        require(original!=null,40100);
        long sid=original.sessionId(),uid=original.userId();
        gateway.recheckAndroidRefresh(new Tokens.Auth(uid,sid,s.client()));
        String shortId=original.shortId();
        String nextRefresh=issueRefreshToken();
        require(db.update("""
            UPDATE usr_login_session
               SET refresh_token_digest=UNHEX(?),
                   expires_at=LEAST(absolute_expires_at,UTC_TIMESTAMP(3)+INTERVAL 2 HOUR),
                   last_active_at=UTC_TIMESTAMP(3)
             WHERE session_id=? AND user_id=? AND client_type=? AND refresh_token_digest=UNHEX(?)
               AND revoked_at IS NULL AND absolute_expires_at>UTC_TIMESTAMP(3)
            """,GovernanceKeys.sha(nextRefresh),sid,uid,s.client(),digest)==1,40100);
        var remaining=db.one("""
            SELECT GREATEST(1,TIMESTAMPDIFF(SECOND,UTC_TIMESTAMP(3),expires_at)) accessSeconds,
                   GREATEST(1,TIMESTAMPDIFF(SECOND,UTC_TIMESTAMP(3),absolute_expires_at)) refreshSeconds
              FROM usr_login_session WHERE session_id=? AND user_id=?
            """,sid,uid);
        var data=memberships(uid);
        var identities=identities(uid);
        data.put("accessToken",tokens.issue(uid,shortId,identities,sid));
        data.put("refreshToken",nextRefresh);
        data.put("expiresIn",num(remaining,"accessSeconds"));
        data.put("refreshExpiresIn",num(remaining,"refreshSeconds"));
        data.put("identities",identities);
        data.put("bossShortId",shortId);
        return ok(data);
    }
    @PostMapping("/api/v1/auth/refresh/logout") @Access(PUBLIC)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> revokeRefresh(@Valid @RequestBody RefreshReq input) {
        require(request.getHeader("Authorization")==null,40100);
        String digest=GovernanceKeys.sha(input.refreshToken());
        var original=lockRefresh(digest);
        if(original!=null)db.update("""
            UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3),refresh_token_digest=NULL
            WHERE session_id=? AND user_id=? AND client_type=? AND refresh_token_digest=UNHEX(?)
              AND revoked_at IS NULL
            """,original.sessionId(),original.userId(),s.client(),digest);
        return ok(Map.of("revoked",true));
    }

    record SmsRequest(@NotNull @Pattern(regexp="1[3-9][0-9]{9}") String phone,
                      @NotNull @Pattern(regexp="LOGIN|RESET|DELETE") String purpose,
                      @NotNull @Pattern(regexp="[a-f0-9-]{36}") String challengeId,
                      @NotNull @Pattern(regexp="[0-9]{5}") String answer) {}
    @GetMapping("/api/v1/auth/challenge") @Access(PUBLIC)
    Api<?> challenge() { return ok(verification.challenge(request.getRemoteAddr())); }

    @PostMapping("/api/v1/auth/sms-code") @Access(PUBLIC)
    Api<?> smsCode(@Valid @RequestBody SmsRequest input) {
        if("DELETE".equals(input.purpose())) {
            require(db.find("SELECT 1 FROM usr_account WHERE user_id=? AND phone_hash=?",
                s.user(),secrets.phoneHash(input.phone()))!=null,40100);
        }
        verification.send(request.getRemoteAddr(),input.phone(),input.purpose(),input.challengeId(),input.answer(),
            gateway::recheckAndroidMutation);
        return ok(Map.of("retryAfter",60,"validFor",300));
    }

    record SmsLogin(@NotNull @Pattern(regexp="1[3-9][0-9]{9}") String phone,
                    @NotNull @Pattern(regexp="[0-9]{6}") String code,@Size(max=64) String deviceName) {}
    @PostMapping("/api/v1/auth/sms-login") @Access(PUBLIC)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> smsLogin(@Valid @RequestBody SmsLogin input) {
        String hash=secrets.phoneHash(input.phone());
        verification.verify(hash,"LOGIN",input.code());
        var account=phoneOwner(input.phone(),hash);
        return signedIn(account.uid(),account.shortId(),"SMS",input.deviceName());
    }

    Api<?> oauthSession(long uid,String provider,String device) {
        require(Set.of("wechat","qq","apple").contains(provider) && "APP_ANDROID".equals(s.client())
            && s.viewer()==0 && org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive(),40101);
        var active=db.find("""
            SELECT boss_short_id FROM usr_account WHERE user_id=? AND account_status='ACTIVE'
             AND phone_hash IS NOT NULL AND phone_cipher<>'' FOR UPDATE
            """,uid);
        require(active!=null && db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=? FOR SHARE",uid)==null,40101);
        gateway.recheckAndroidMutation();
        return signedIn(uid,active.get("boss_short_id").toString(),"OAUTH_"+provider.toUpperCase(Locale.ROOT),device);
    }

    long oauthPhoneOwner(String phone,String code,String flowId) {
        String hash=secrets.phoneHash(phone);
        verification.verifyBinding(hash,code,flowId);
        return phoneOwner(phone,hash).uid();
    }

    private record PhoneAccount(long uid,String shortId) {}
    private PhoneAccount phoneOwner(String phone,String hash) {
        for(int n=0;n<8;n++) {
            var existing=db.find("SELECT user_id,boss_short_id,account_status FROM usr_account WHERE phone_hash=? FOR UPDATE",hash);
            gateway.recheckAndroidMutation();
            if(existing!=null) {
                require("ACTIVE".equals(existing.get("account_status")),40100);
                return new PhoneAccount(num(existing,"user_id"),existing.get("boss_short_id").toString());
            }
            require(!gateway.maintenance(),50300);
            String shortId=Integer.toString(random.nextInt(1000000,100000000));
            if("1234567890".contains(shortId) || "9876543210".contains(shortId) || shortId.chars().distinct().count()==1) continue;
            long uid=id();
            try {
                db.update("""
                    INSERT INTO usr_account(user_id,boss_short_id,phone_hash,phone_cipher) VALUES(?,?,?,?)
                    """,uid,shortId,hash,secrets.encrypt("phone:"+hash,phone));
            } catch(DuplicateKeyException collision) { continue; }
            return new PhoneAccount(uid,shortId);
        }
        throw fail(50300);
    }

    record ResetPassword(@NotNull @Pattern(regexp="1[3-9][0-9]{9}") String phone,
                         @NotNull @Pattern(regexp="[0-9]{6}") String code,
                         @NotBlank @Size(min=8,max=72) String newPassword) {}
    @PostMapping("/api/v1/auth/reset-password") @Access(PUBLIC)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> resetPassword(@Valid @RequestBody ResetPassword input) {
        require(input.newPassword().getBytes(StandardCharsets.UTF_8).length<=72,40000);
        String hash=secrets.phoneHash(input.phone());
        verification.verify(hash,"RESET",input.code());
        var user=db.find("SELECT user_id,boss_short_id FROM usr_account WHERE phone_hash=? AND account_status='ACTIVE' FOR UPDATE",hash);
        require(user!=null,40100);
        gateway.recheckAndroidMutation();
        long uid=num(user,"user_id");
        db.update("UPDATE usr_account SET password_hash=? WHERE user_id=?",passwords.encode(input.newPassword()),uid);
        db.update("UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL",uid);
        return ok(Map.of("bossShortId",user.get("boss_short_id")));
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
