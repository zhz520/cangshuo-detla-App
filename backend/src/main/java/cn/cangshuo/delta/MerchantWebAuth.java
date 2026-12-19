package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@RequestMapping("/merchant-api/v1/auth")
class MerchantWebAuth {
    static final String VERIFIED=MerchantWebAuth.class.getName()+".verified";
    static final String AUTH_ATTR=MerchantWebAuth.class.getName()+".auth";
    static final String COOKIE_NAME="delta_merch_sid";
    private static final int IDLE_SECONDS=86400;
    private static final int ABSOLUTE_DAYS=7;
    private static final int MAX_ATTEMPT_BUCKETS=16384;
    private static final long ATTEMPT_WINDOW=300_000_000_000L;
    private static final Map<String,Attempt> ATTEMPTS=new HashMap<>();
    private static long lastPruned=System.nanoTime();
    private record Attempt(long startedAt,int count) {}
    private final Db db;
    private final Session session;
    private final Tokens tokens;
    private final AccountSecrets secrets;
    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();
    private final String dummy=passwords.encode(UUID.randomUUID().toString());
    MerchantWebAuth(Db db,Tokens tokens,AccountSecrets secrets,HttpServletRequest request,HttpServletResponse response,Session session) {
        this.session=session;
        this.db=db;this.tokens=tokens;this.secrets=secrets;this.request=request;this.response=response;
    }

    static String aliasBucket(boolean phone,String lookup) {
        return "alias:"+GovernanceKeys.sha((phone?"phone:":"short:")+lookup);
    }
    private static boolean elapsed(Attempt a,long now) {
        return a==null || now-a.startedAt()>=ATTEMPT_WINDOW;
    }
    // Reserve before bcrypt, with one budget per stable account as well as per
    // submitted alias. App and merchant share it; no phone or raw ID is kept.
    static synchronized void reservePasswordAttempt(String alias,Long uid) {
        long now=System.nanoTime();
        if(now-lastPruned>=60_000_000_000L || ATTEMPTS.size()>=MAX_ATTEMPT_BUCKETS) {
            ATTEMPTS.entrySet().removeIf(x->elapsed(x.getValue(),now));
            lastPruned=now;
        }
        String subject=uid==null?null:"user:"+GovernanceKeys.sha(Long.toString(uid));
        var names=subject==null?List.of(alias):List.of(alias,subject);
        require(ATTEMPTS.size()+names.stream().filter(s->!ATTEMPTS.containsKey(s)).count()<=MAX_ATTEMPT_BUCKETS,42900);
        for(String n:names) {
            Attempt a=ATTEMPTS.get(n);
            require(elapsed(a,now) || a.count()<8,42900);
        }
        for(String n:names) {
            Attempt a=ATTEMPTS.get(n);
            ATTEMPTS.put(n,elapsed(a,now)?new Attempt(now,1):new Attempt(a.startedAt(),a.count()+1));
        }
    }
    static synchronized void clearPasswordAttempts(String alias,long uid) {
        ATTEMPTS.remove(alias);
        ATTEMPTS.remove("user:"+GovernanceKeys.sha(Long.toString(uid)));
    }
    static String authorization(HttpServletRequest r) {
        var headers=Collections.list(r.getHeaders("Authorization"));
        require(headers.size()<=1,40100);
        String header=headers.isEmpty()?null:headers.getFirst();
        String cookie=PlatformSession.cookieValue(r,COOKIE_NAME);
        if(cookie==null)return header;
        require(cookie.length()<=4096 && cookie.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+"),40100);
        String bearer="Bearer "+cookie;
        require(header==null || bearer.equals(header),40100);
        return bearer;
    }
    private Tokens.Auth lockedActor() {
        var auth=(Tokens.Auth)request.getAttribute(AUTH_ATTR);
        require(auth!=null,40100);
        require(db.find("SELECT 1 FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR UPDATE",
            auth.userId())!=null,40100);
        require(db.find("""
            SELECT 1 FROM usr_login_session
            WHERE user_id=? AND session_id=? AND client_type='MERCHANT_WEB' AND revoked_at IS NULL
              AND expires_at>UTC_TIMESTAMP(3)
              AND COALESCE(absolute_expires_at,expires_at)>UTC_TIMESTAMP(3) FOR UPDATE
            """,auth.userId(),auth.sessionId())!=null,40100);
        return auth;
    }
    private void setSessionCookie(String jwt) {
        StringBuilder sb=new StringBuilder();
        sb.append(COOKIE_NAME).append('=').append(jwt)
          .append("; Path=/merchant-api/v1; HttpOnly; SameSite=Strict; Max-Age=").append(ABSOLUTE_DAYS*86400).append("; Secure");
        response.addHeader("Set-Cookie",sb.toString());
    }
    private void clearSessionCookie() {
        StringBuilder sb=new StringBuilder();
        sb.append(COOKIE_NAME).append("=; Path=/merchant-api/v1; HttpOnly; SameSite=Strict; Max-Age=0; Secure");
        response.addHeader("Set-Cookie",sb.toString());
    }
    private List<Map<String,Object>> activeClubs(long uid) {
        return db.list("""
            SELECT f.club_id clubId,t.club_name clubName FROM club_staff f JOIN club_tenant t USING(club_id)
            WHERE f.user_id=? AND f.staff_status='ACTIVE' AND t.club_status='ACTIVE'
            AND EXISTS(SELECT 1 FROM club_staff_role_rel sr JOIN club_role r USING(club_id,role_id)
                WHERE sr.club_id=f.club_id AND sr.staff_id=f.staff_id AND JSON_LENGTH(r.permissions_json)>0)
            ORDER BY f.club_id
            """,uid);
    }

    // Vite/nginx preserve Host. Do not trust client-provided forwarding headers.
    static void checkHeaders(HttpServletRequest request,MerchantOrigin origins) {
        for(String name:List.of("Authorization","Origin","X-Client-Type","X-Workspace-Mode","X-App-Version",
            "X-Club-Id","Idempotency-Key"))
            require(Collections.list(request.getHeaders(name)).size()<=1,40000);
        String origin=request.getHeader("Origin");
        origins.verify(request.getScheme(),request.getHeader("Host"),request.getRemoteAddr(),origin);
        String site=request.getHeader("Sec-Fetch-Site");
        require(site==null || "same-origin".equals(site) || "none".equals(site),40302);
    }

    // This is the employee's own universal account (mobile phone or 7-8 digit short ID).
    record Login(@Pattern(regexp="1[3-9][0-9]{9}") String phone,
                 @Pattern(regexp="[0-9]{7,8}") String shortId,
                 @NotBlank @Size(max=72) String password,
                 @Size(max=64) String deviceName) {
        @Override public String toString(){return "[REDACTED]";}
    }
    @PostMapping("/password-login") @Access(value=PUBLIC,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> login(@Valid @RequestBody Login body) {
        boolean byPhone=body.phone()!=null && !body.phone().isBlank();
        boolean byShort=body.shortId()!=null && !body.shortId().isBlank();
        require(byPhone ^ byShort,40000);
        if(byPhone) require(secrets.configured(),50300);
        String lookup=byPhone?secrets.phoneHash(body.phone()):body.shortId();
        String bucket=aliasBucket(byPhone,lookup);
        var user=byPhone
            ? db.find("""
                SELECT user_id,password_hash FROM usr_account WHERE phone_hash=? AND account_status='ACTIVE' FOR UPDATE
                """,lookup)
            : db.find("""
                SELECT user_id,password_hash FROM usr_account WHERE boss_short_id=? AND account_status='ACTIVE' FOR UPDATE
                """,lookup);
        Long known=user==null?null:num(user,"user_id");
        reservePasswordAttempt(bucket,known);
        String hash=user==null?"":Objects.toString(user.get("password_hash"),"");
        boolean matched=body.password().getBytes(StandardCharsets.UTF_8).length<=72 &&
            passwords.matches(body.password(),hash.isEmpty()?dummy:hash) && !hash.isEmpty();
        require(matched,40100);
        long uid=known;
        var clubs=activeClubs(uid);
        require(!clubs.isEmpty(),40100);
        clearPasswordAttempts(bucket,uid);
        String label=body.deviceName()==null || body.deviceName().isBlank()?"商家网页":body.deviceName().strip();
        require(label.codePoints().noneMatch(c->Character.isISOControl(c) || Character.getType(c)==Character.FORMAT),40000);
        // The employee row above serialises concurrent sign-ins and reserves the key even after logout.
        String key=session.key();
        require(db.find("""
            SELECT 1 FROM usr_login_session WHERE user_id=? AND merchant_login_key=UNHEX(SHA2(?,256)) FOR UPDATE
            """,uid,key)==null,40900);
        long sid=id();
        db.update("""
            INSERT INTO usr_login_session(session_id,user_id,client_type,app_version,device_label,login_method,
                                          expires_at,last_active_at,absolute_expires_at,merchant_login_key)
            VALUES(?,?,'MERCHANT_WEB',?,?,'PASSWORD',UTC_TIMESTAMP(3)+INTERVAL 24 HOUR,
                   UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)+INTERVAL 7 DAY,UNHEX(SHA2(?,256)))
            """,sid,uid,request.getHeader("X-App-Version"),label,key);
        String jwt=tokens.issueMerchant(uid,sid);
        setSessionCookie(jwt);
        return ok(Map.of("expiresIn",IDLE_SECONDS,"clubs",clubs));
    }

    @GetMapping("/session") @Access(ACCOUNT)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> restoreSession() {
        var auth=lockedActor();
        var clubs=activeClubs(auth.userId());
        require(!clubs.isEmpty(),40100);
        db.update("""
            UPDATE usr_login_session
               SET expires_at=LEAST(absolute_expires_at,UTC_TIMESTAMP(3)+INTERVAL 24 HOUR),
                   last_active_at=UTC_TIMESTAMP(3)
             WHERE session_id=? AND user_id=? AND client_type='MERCHANT_WEB' AND revoked_at IS NULL
               AND expires_at>UTC_TIMESTAMP(3) AND absolute_expires_at>UTC_TIMESTAMP(3)
               AND expires_at<LEAST(absolute_expires_at,UTC_TIMESTAMP(3)+INTERVAL 23 HOUR)
            """,auth.sessionId(),auth.userId());
        long remaining=db.number("""
            SELECT GREATEST(1,TIMESTAMPDIFF(SECOND,UTC_TIMESTAMP(3),expires_at))
            FROM usr_login_session WHERE session_id=? AND user_id=?
            """,auth.sessionId(),auth.userId());
        setSessionCookie(tokens.issueMerchant(auth.userId(),auth.sessionId()));
        return ok(Map.of("expiresIn",remaining,"clubs",clubs));
    }

    record PasswordChange(@NotBlank @Size(max=72) String currentPassword,
                          @NotBlank @Size(min=8,max=72) String newPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    @PostMapping("/change-password") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> changePassword(@Valid @RequestBody PasswordChange body) {
        var auth=lockedActor();
        require(!activeClubs(auth.userId()).isEmpty(),40100);
        int len=body.newPassword().getBytes(StandardCharsets.UTF_8).length;
        require(len>=8 && len<=72 && body.currentPassword().getBytes(StandardCharsets.UTF_8).length<=72
            && !body.newPassword().equals(body.currentPassword()),40000);
        var u=db.find("SELECT password_hash FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR UPDATE",auth.userId());
        String hash=u==null?"":Objects.toString(u.get("password_hash"),"");
        require(!hash.isEmpty() && passwords.matches(body.currentPassword(),hash),40100);
        db.update("UPDATE usr_account SET password_hash=? WHERE user_id=?",passwords.encode(body.newPassword()),auth.userId());
        db.update("UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL",auth.userId());
        clearSessionCookie();
        return ok(Map.of("changed",true));
    }

    @PostMapping("/logout") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> logout() {
        var auth=lockedActor();
        db.update("""
            UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3)
            WHERE session_id=? AND user_id=? AND client_type='MERCHANT_WEB' AND revoked_at IS NULL
            """,auth.sessionId(),auth.userId());
        clearSessionCookie();
        return ok(Map.of("revoked",true));
    }
}
