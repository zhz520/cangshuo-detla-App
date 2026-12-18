package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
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
    private final Db db;
    private final Session session;
    private final Tokens tokens;
    private final AccountSecrets secrets;
    private final HttpServletRequest request;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();
    private final String dummy=passwords.encode(UUID.randomUUID().toString());
    MerchantWebAuth(Db db,Tokens tokens,AccountSecrets secrets,HttpServletRequest request,Session session) {
        this.session=session;
        this.db=db;this.tokens=tokens;this.secrets=secrets;this.request=request;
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
        var user=byPhone
            ? db.find("""
                SELECT user_id,password_hash FROM usr_account WHERE phone_hash=? AND account_status='ACTIVE' FOR UPDATE
                """,secrets.phoneHash(body.phone()))
            : db.find("""
                SELECT user_id,password_hash FROM usr_account WHERE boss_short_id=? AND account_status='ACTIVE' FOR UPDATE
                """,body.shortId());
        String hash=user==null?"":Objects.toString(user.get("password_hash"),"");
        require(body.password().getBytes(StandardCharsets.UTF_8).length<=72 &&
            passwords.matches(body.password(),hash.isEmpty()?dummy:hash) && !hash.isEmpty(),40100);
        long uid=num(user,"user_id");
        var clubs=db.list("""
            SELECT f.club_id clubId,t.club_name clubName FROM club_staff f JOIN club_tenant t USING(club_id)
            WHERE f.user_id=? AND f.staff_status='ACTIVE' AND t.club_status='ACTIVE'
            AND EXISTS(SELECT 1 FROM club_staff_role_rel sr JOIN club_role r USING(club_id,role_id)
                WHERE sr.club_id=f.club_id AND sr.staff_id=f.staff_id AND JSON_LENGTH(r.permissions_json)>0)
            ORDER BY f.club_id
            """,uid);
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
            INSERT INTO usr_login_session(session_id,user_id,client_type,app_version,device_label,login_method,expires_at,merchant_login_key)
            VALUES(?,?,'MERCHANT_WEB',?,?,'PASSWORD',UTC_TIMESTAMP(3)+INTERVAL 2 HOUR,UNHEX(SHA2(?,256)))
            """,sid,uid,request.getHeader("X-App-Version"),label,key);
        return ok(Map.of("token",tokens.issueMerchant(uid,sid),"expiresIn",7200,"clubs",clubs));
    }

    @PostMapping("/logout") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> logout() {
        var auth=tokens.verified(request.getHeader("Authorization"),true);
        db.one("SELECT 1 FROM usr_account WHERE user_id=? FOR UPDATE",auth.userId());
        db.update("""
            UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3)
            WHERE session_id=? AND user_id=? AND client_type='MERCHANT_WEB' AND revoked_at IS NULL
            """,auth.sessionId(),auth.userId());
        return ok(Map.of("revoked",true));
    }
}
