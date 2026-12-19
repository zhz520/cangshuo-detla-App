package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@RequestMapping("/platform-api/v1")
class PlatformIdentity {
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final BCryptPasswordEncoder BCRYPT=new BCryptPasswordEncoder(12);
    private static final String UNASSIGNED=BCRYPT.encode(UUID.randomUUID().toString());
    private final Semaphore checks=new Semaphore(4);
    private final Db db;
    private final PlatformSession web;
    PlatformIdentity(Db db,PlatformSession web){this.db=db;this.web=web;}

    record Credentials(String username,String password) {
        @Override public String toString(){return "[REDACTED]";}
    }
    @PostMapping("/auth/login")
    @PlatformAccess("LOGIN")
    public Api<?> login(@RequestBody Credentials input) {
        String name=input.username(),password=input.password();
        require(name!=null && name.matches("[a-z][a-z0-9_.-]{2,63}") && password!=null && password.length()>=12
            && password.getBytes(StandardCharsets.UTF_8).length<=72 && password.indexOf('\0')<0,40100);
        require(checks.tryAcquire(),42900);
        try {
            var account=db.find("SELECT actor,password_hash FROM plat_web_admin WHERE username=?",name);
            String hash=account==null?UNASSIGNED:account.get("password_hash").toString();
            if(account!=null) web.loginAttempt(num(account,"actor"));
            require(BCRYPT.matches(password,hash) && account!=null,40100);
            byte[] bytes=new byte[32];
            RANDOM.nextBytes(bytes);
            return web.open(num(account,"actor"),hash,"paw_"+Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
        } finally {checks.release();}
    }
    @GetMapping("/auth/me")
    @PlatformAccess("SELF")
    public Api<?> me() {return web.touchAndSummary();}

    @PostMapping("/auth/logout")
    @PlatformAccess("LOGOUT")
    public Api<?> logout() {
        var res=web.write("session",web.tokenDigest(),()->{
            require(db.update("""
                UPDATE plat_web_session SET revoked_at=UTC_TIMESTAMP(3)
                WHERE actor=? AND token_digest=UNHEX(?) AND revoked_at IS NULL
                """,web.actor(),web.tokenDigest())==1,40100);
            return Map.of("revoked",true);
        });
        web.clearSessionCookie();
        return res;
    }

    record PasswordChange(String currentPassword,String newPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    @PostMapping("/auth/change-password")
    @PlatformAccess("CHANGE_PASSWORD")
    public Api<?> changePassword(@RequestBody PasswordChange input) {
        return web.credentialWrite("self-password",List.of("rotate",web.revision()),input.currentPassword(),()->{},()->{
            String hash=PlatformPasswords.encode(input.newPassword(),input.currentPassword(),null);
            require(db.update("""
                UPDATE plat_web_admin SET password_hash=?,must_rotate=0,temporary_until=NULL
                WHERE actor=? AND revision=? AND enabled=1 AND retired_at IS NULL AND identity_source='INDEPENDENT'
                """,hash,web.actor(),web.revision())==1,40907);
            PlatformAdministration.revoke(db,web.actor());
            web.clearSessionCookie();
            return Map.of("revoked",true);
        });
    }

    record FinancialEnrollment(String currentPassword,String newPassword,String enrollmentCode) {
        @Override public String toString(){return "[REDACTED]";}
    }

    @PostMapping("/auth/finance-enrollment")
    @PlatformAccess("FINANCE_ENROLLMENT")
    public Api<?> enroll(@RequestBody FinancialEnrollment input) {
        return web.credentialWrite("finance-enrollment",List.of("enroll",web.revision()),
            input.currentPassword(),()->{},()->{
                String code=input.enrollmentCode();
                require(code!=null && code.matches("[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]")
                    && !code.equals(input.currentPassword()) && !code.equals(input.newPassword()),40302);
                String digest=GovernanceKeys.sha("CUSTODY_CODE:v1:"+code);
                require(db.find("""
                    SELECT 1 FROM plat_web_custody_challenge c WHERE c.actor=? AND c.issued_revision=?
                     AND c.issued_at<=UTC_TIMESTAMP(3) AND c.expires_at>UTC_TIMESTAMP(3)
                     AND c.commitment=UNHEX(SHA2(UNHEX(?),256)) FOR UPDATE
                    """,web.actor(),web.revision(),digest)!=null,40302);
                String hash=PlatformPasswords.encode(input.newPassword(),input.currentPassword(),null);
                require(db.update("""
                    UPDATE plat_web_admin SET password_hash=?
                    WHERE actor=? AND revision=? AND enabled=1 AND retired_at IS NULL
                      AND identity_source='INDEPENDENT' AND must_rotate=0
                    """,hash,web.actor(),web.revision())==1,40907);
                require(db.update("""
                    INSERT INTO plat_web_custody_activation(actor,issued_revision,active_revision,response_digest)
                    VALUES(?,?,?,UNHEX(?))
                    """,web.actor(),web.revision(),web.revision()+1,digest)==1,40907);
                PlatformAdministration.revoke(db,web.actor());
                web.clearSessionCookie();
                return Map.of("revoked",true);
            });
    }

    @GetMapping("/roles")
    @PlatformAccess("A12.read")
    public Api<?> roles() {
        return web.read("roles",()->Arrays.stream(PlatformRole.values()).map(role->Map.of(
            "code",role.name(),"permissions",role.permissions,
            "assignable",PlatformRole.webAssignable(role.name()))).toList());
    }
    @GetMapping("/admins")
    @PlatformAccess("A12.read")
    public Api<?> admins(@RequestParam(defaultValue="0") long after,@RequestParam(defaultValue="50") int limit) {
        require(after>=0 && limit>0 && limit<=100,40000);
        return web.read("admins",()->db.list("""
            SELECT a.actor,a.enabled,a.revision,a.roles_json,a.identity_source,
                   IF(?,a.username,NULL) login_name, a.must_rotate,a.retired_at IS NOT NULL retired,
            """+PlatformSession.IDENTITY_LIVE+"""
              identity_live FROM plat_web_admin a
            """+PlatformSession.GOVERNANCE_JOINS+"""
            WHERE a.actor>? ORDER BY a.actor LIMIT ?
            """,web.isSuperAdmin(),after,limit).stream().map(a->{
                var item=new LinkedHashMap<String,Object>();
                item.put("actorId",a.get("actor").toString());
                item.put("revision",a.get("revision").toString());
                item.put("enabled",flag(a,"enabled"));
                item.put("identityLive",flag(a,"identity_live"));
                item.put("independent","INDEPENDENT".equals(a.get("identity_source")));
                item.put("roles",web.roles(a.get("roles_json")));
                item.put("mustRotate",flag(a,"must_rotate"));
                item.put("retired",flag(a,"retired"));
                if(web.isSuperAdmin())item.put("username",a.get("login_name"));
                return item;
            }).toList());
    }
    @GetMapping("/audit-logs")
    @PlatformAccess("A12.read")
    public Api<?> logs(@RequestParam(defaultValue="0") long before,@RequestParam(defaultValue="0") long actor,
            @RequestParam(defaultValue="") String permission,@RequestParam(defaultValue="50") int limit,
            @RequestParam(defaultValue="") String module,@RequestParam(defaultValue="0") long from,
            @RequestParam(defaultValue="0") long until) {
        require(before>=0 && actor>=0 && limit>0 && limit<=100 && permission.matches("[A-Za-z0-9_.-]{0,32}")
            && (module.isEmpty() || module.matches("A([1-9]|1[0-5]|3-B)"))
            && from>=0 && until>=0 && (until==0 || until>from)
            && from<=253402300799L && until<=253402300799L,40000);
        return web.read("audit",()->db.list("""
            SELECT CAST(audit_id AS CHAR) auditId,CAST(actor AS CHAR) actorId,permission_code permission,
                   operation,resource_id resourceId,outcome,LOWER(HEX(evidence_digest)) evidenceDigest,
                   DATE_FORMAT(occurred_at,'%Y-%m-%dT%H:%i:%s.%fZ') occurredAt
            FROM plat_web_audit
            WHERE (?=0 OR audit_id<?) AND (?=0 OR actor=?) AND (?='' OR permission_code=?)
            AND (?='' OR SUBSTRING_INDEX(permission_code,'.',1)=?)
            AND (?=0 OR occurred_at>=TIMESTAMPADD(SECOND,?,'1970-01-01 00:00:00'))
            AND (?=0 OR occurred_at<TIMESTAMPADD(SECOND,?,'1970-01-01 00:00:00'))
            ORDER BY audit_id DESC LIMIT ?
            """,before,before,actor,actor,permission,permission,module,module,from,from,until,until,limit));
    }
}
