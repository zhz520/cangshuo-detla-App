package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final ConcurrentHashMap<String,Deque<Long>> FAILS=new ConcurrentHashMap<>();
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

    static void checkBruteForce(String bucket) {
        long now=System.currentTimeMillis(),cutoff=now-300_000L;
        var q=FAILS.computeIfAbsent(bucket,k->new ArrayDeque<>());
        synchronized(q) {
            while(!q.isEmpty() && q.peekFirst()<cutoff) q.pollFirst();
            require(q.size()<8,42900);
        }
    }
    static void recordFailure(String bucket) {
        long now=System.currentTimeMillis(),cutoff=now-300_000L;
        var q=FAILS.computeIfAbsent(bucket,k->new ArrayDeque<>());
        synchronized(q) {
            while(!q.isEmpty() && q.peekFirst()<cutoff) q.pollFirst();
            q.addLast(now);
        }
    }
    static void clearFailures(String bucket) { FAILS.remove(bucket); }

    private boolean secureCookie() {
        if(request.isSecure()) return true;
        String origin=request.getHeader("Origin");
        if(origin!=null && origin.startsWith("https://")) return true;
        return "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
    }
    private void setSessionCookie(String jwt) {
        StringBuilder sb=new StringBuilder();
        sb.append(COOKIE_NAME).append('=').append(jwt)
          .append("; Path=/merchant-api/v1; HttpOnly; SameSite=Strict; Max-Age=").append(ABSOLUTE_DAYS*86400);
        if(secureCookie()) sb.append("; Secure");
        response.addHeader("Set-Cookie",sb.toString());
    }
    private void clearSessionCookie() {
        StringBuilder sb=new StringBuilder();
        sb.append(COOKIE_NAME).append("=; Path=/merchant-api/v1; HttpOnly; SameSite=Strict; Max-Age=0");
        if(secureCookie()) sb.append("; Secure");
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
        String bucket="m:"+(byPhone?body.phone():body.shortId());
        checkBruteForce(bucket);
        var user=byPhone
            ? db.find("""
                SELECT user_id,password_hash FROM usr_account WHERE phone_hash=? AND account_status='ACTIVE' FOR UPDATE
                """,secrets.phoneHash(body.phone()))
            : db.find("""
                SELECT user_id,password_hash FROM usr_account WHERE boss_short_id=? AND account_status='ACTIVE' FOR UPDATE
                """,body.shortId());
        String hash=user==null?"":Objects.toString(user.get("password_hash"),"");
        boolean matched=body.password().getBytes(StandardCharsets.UTF_8).length<=72 &&
            passwords.matches(body.password(),hash.isEmpty()?dummy:hash) && !hash.isEmpty();
        if(!matched) {
            recordFailure(bucket);
            throw fail(40100);
        }
        clearFailures(bucket);
        long uid=num(user,"user_id");
        var clubs=activeClubs(uid);
        require(!clubs.isEmpty(),40100);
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
        return ok(Map.of("token",jwt,"expiresIn",IDLE_SECONDS,"clubs",clubs));
    }

    @GetMapping("/session") @Access(ACCOUNT)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> restoreSession() {
        var auth=(Tokens.Auth)request.getAttribute(AUTH_ATTR);
        require(auth!=null,40100);
        var clubs=activeClubs(auth.userId());
        require(!clubs.isEmpty(),40100);
        db.update("""
            UPDATE usr_login_session
               SET expires_at=LEAST(COALESCE(absolute_expires_at,UTC_TIMESTAMP(3)+INTERVAL 24 HOUR),
                                    UTC_TIMESTAMP(3)+INTERVAL 24 HOUR),
                   last_active_at=UTC_TIMESTAMP(3)
             WHERE session_id=? AND user_id=? AND client_type='MERCHANT_WEB' AND revoked_at IS NULL
               AND expires_at>UTC_TIMESTAMP(3)
            """,auth.sessionId(),auth.userId());
        String jwt=tokens.issueMerchant(auth.userId(),auth.sessionId());
        setSessionCookie(jwt);
        return ok(Map.of("expiresIn",IDLE_SECONDS,"clubs",clubs));
    }

    record PasswordChange(@NotBlank @Size(max=72) String currentPassword,
                          @NotBlank @Size(min=8,max=72) String newPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    @PostMapping("/change-password") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> changePassword(@Valid @RequestBody PasswordChange body) {
        var auth=(Tokens.Auth)request.getAttribute(AUTH_ATTR);
        require(auth!=null,40100);
        int len=body.newPassword().getBytes(StandardCharsets.UTF_8).length;
        require(len>=8 && len<=72 && !body.newPassword().equals(body.currentPassword()),40000);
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
        var auth=(Tokens.Auth)request.getAttribute(AUTH_ATTR);
        if(auth==null) auth=tokens.verified(request.getHeader("Authorization"),true);
        db.one("SELECT 1 FROM usr_account WHERE user_id=? FOR UPDATE",auth.userId());
        db.update("""
            UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3)
            WHERE session_id=? AND user_id=? AND client_type='MERCHANT_WEB' AND revoked_at IS NULL
            """,auth.sessionId(),auth.userId());
        clearSessionCookie();
        return ok(Map.of("revoked",true));
    }
}
