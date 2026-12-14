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
    public Api<?> me() {return web.read("session",web::summary);}

    @PostMapping("/auth/logout")
    @PlatformAccess("LOGOUT")
    public Api<?> logout() {
        return web.write("session",web.tokenDigest(),()->{
            require(db.update("""
                UPDATE plat_web_session SET revoked_at=UTC_TIMESTAMP(3)
                WHERE actor=? AND token_digest=UNHEX(?) AND revoked_at IS NULL
                """,web.actor(),web.tokenDigest())==1,40100);
            return Map.of("revoked",true);
        });
    }

    @GetMapping("/roles")
    @PlatformAccess("A12.read")
    public Api<?> roles() {
        return web.read("roles",()->Arrays.stream(PlatformRole.values()).map(role->Map.of(
            "code",role.name(),"permissions",role.permissions,
            "assignable",!role.name().startsWith("ACCESS_"))).toList());
    }
    @GetMapping("/admins")
    @PlatformAccess("A12.read")
    public Api<?> admins(@RequestParam(defaultValue="0") long after,@RequestParam(defaultValue="50") int limit) {
        require(after>=0 && limit>0 && limit<=100,40000);
        return web.read("admins",()->db.list("""
            SELECT a.actor,a.enabled,a.revision,a.roles_json,
              (g.revoked_at IS NULL AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
                AND g.person_digest=UNHEX(u.id_card_hash)
                AND NOT EXISTS(SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=a.actor)) identity_live
            FROM plat_web_admin a JOIN gov_operator g USING(actor) JOIN usr_account u ON u.user_id=a.actor
            WHERE a.actor>? ORDER BY a.actor LIMIT ?
            """,after,limit).stream().map(a->Map.of("actorId",a.get("actor").toString(),
                "enabled",flag(a,"enabled"),"identityLive",flag(a,"identity_live"),
                "revision",a.get("revision").toString(),"roles",web.roles(a.get("roles_json")))).toList());
    }
    @GetMapping("/audit-logs")
    @PlatformAccess("A12.read")
    public Api<?> logs(@RequestParam(defaultValue="0") long before,@RequestParam(defaultValue="0") long actor,
            @RequestParam(defaultValue="") String permission,@RequestParam(defaultValue="50") int limit) {
        require(before>=0 && actor>=0 && limit>0 && limit<=100 && permission.matches("[A-Za-z0-9.-]{0,32}"),40000);
        return web.read("audit",()->db.list("""
            SELECT CAST(audit_id AS CHAR) auditId,CAST(actor AS CHAR) actorId,permission_code permission,
                   operation,resource_id resourceId,outcome,LOWER(HEX(evidence_digest)) evidenceDigest,
                   DATE_FORMAT(occurred_at,'%Y-%m-%dT%H:%i:%s.%fZ') occurredAt
            FROM plat_web_audit
            WHERE (?=0 OR audit_id<?) AND (?=0 OR actor=?) AND (?='' OR permission_code=?)
            ORDER BY audit_id DESC LIMIT ?
            """,before,before,actor,actor,permission,permission,limit));
    }
}
