package cn.cangshuo.delta;

import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import java.security.MessageDigest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
class PushDevices {
    private final Db db;
    private final Session s;
    private final Tokens tokens;
    private final HttpServletRequest request;
    private final Writes writes;
    private final AccountSecrets secrets;
    private final PushDelivery delivery;
    private final Gateway gateway;

    PushDevices(Db db,Session s,Tokens tokens,HttpServletRequest request,Writes writes,AccountSecrets secrets,
                PushDelivery delivery,Gateway gateway) {
        this.db=db; this.s=s; this.tokens=tokens; this.request=request; this.writes=writes;
        this.secrets=secrets; this.delivery=delivery; this.gateway=gateway;
    }

    record Registration(@NotNull JsonNode consent,@NotBlank @Size(max=48) String privacyVersion,
                        @NotNull @Pattern(regexp="[a-zA-Z0-9_-]{12,128}") String registrationId) {
        @Override public String toString(){ return "Registration[redacted]"; }
    }
    record Receipt(@NotNull @Pattern(regexp="[1-9][0-9]{0,18}\\.[0-9a-f]{64}") String proof) {
        @Override public String toString(){ return "Receipt[redacted]"; }
    }

    private long session(boolean lock) {
        require("APP_ANDROID".equals(s.client()),40302);
        if(lock) db.one("SELECT user_id FROM usr_account WHERE user_id=? FOR UPDATE",s.user());
        var auth=tokens.verified(request.getHeader("Authorization"));
        require(auth.userId()==s.user() && db.find("""
            SELECT 1 FROM usr_login_session WHERE user_id=? AND session_id=? AND client_type='APP_ANDROID'
            """,s.user(),auth.sessionId())!=null,40100);
        return auth.sessionId();
    }

    @GetMapping("/api/v1/account/push") @Access(ACCOUNT)
    Api<?> status() {
        long sid=session(false);
        var row=db.find("""
            SELECT CAST(d.device_id AS CHAR) deviceId,d.club_id clubId,d.role_scope AS roleScope,d.verified_at IS NOT NULL verified
            FROM push_device d JOIN plat_system_config p ON p.config_key='privacy_version'
            WHERE d.session_id=? AND d.user_id=? AND d.revoked_at IS NULL AND BINARY p.config_value=BINARY d.privacy_version
              AND (d.verified_at IS NOT NULL OR d.created_at>UTC_TIMESTAMP(3)-INTERVAL 90 SECOND)
            """,sid,s.user());
        boolean available=delivery.enabled() && !gateway.maintenance();
        return ok(Map.of("available",available,"route",row!=null?row:Map.of()));
    }

    @PostMapping("/api/v1/push-devices") @Access(value=MEMBER,write=true)
    Api<?> player(@Valid @RequestBody Registration body){return bind("PLAYER",body);}
    @PostMapping("/api/v1/player/push-devices") @Access(value=BOOSTER,write=true)
    Api<?> booster(@Valid @RequestBody Registration body){return bind("BOOSTER",body);}
    @PostMapping("/merchant-api/v1/push-devices") @Access(value=MERCHANT,permission="staff.duty",write=true)
    Api<?> staff(@Valid @RequestBody Registration body){return bind("MERCHANT",body);}

    private Api<?> bind(String role,Registration body) {
        require(body.consent().isBoolean() && body.consent().booleanValue(),40000);
        require(delivery.enabled(),50300);
        long sid=session(false);
        byte[] mac=secrets.mac("push-registration",body.registrationId());
        return writes.run(List.of(sid,role,body.privacyVersion(),mac),()->{
            long club=s.club(),user=s.user();
            require(gateway.canVisit(user,club) && delivery.permitted(club,user,role,body.privacyVersion()),40301);
            var previous=db.find("""
                SELECT 1 FROM push_device WHERE user_id=? AND session_id=? AND club_id=? AND role_scope=?
                 AND BINARY privacy_version=BINARY ? AND registration_mac=? AND revoked_at IS NULL
                 AND (verified_at IS NOT NULL OR created_at>UTC_TIMESTAMP(3)-INTERVAL 90 SECOND)
                """,user,sid,club,role,body.privacyVersion(),mac);
            if(previous!=null)return Map.of("submitted",true);
            require(db.number("SELECT COUNT(*) FROM push_device WHERE user_id=? AND created_at>UTC_TIMESTAMP(3)-INTERVAL 1 HOUR",user)<12,42900);
            revokeSession(sid,0);
            long device=id();
            db.update("""
                INSERT INTO push_device(club_id,device_id,user_id,session_id,role_scope,privacy_version,
                  registration_mac,registration_cipher) VALUES(?,?,?,?,?,?,?,?)
                """,club,device,user,sid,role,body.privacyVersion(),mac,
                secrets.encrypt("push:"+club+":"+device,body.registrationId()));
            delivery.enqueue(club,device,new PushPolicy.Event("verify",device,"1",true));
            return Map.of("submitted",true);
        });
    }

    private void revokeSession(long sid,long device) {
        db.update("""
            UPDATE push_device SET revoked_at=UTC_TIMESTAMP(3),registration_cipher=NULL
            WHERE session_id=? AND user_id=? AND revoked_at IS NULL AND (?=0 OR device_id=?)
            """,sid,s.user(),device,device);
    }

    // 撤销在维护期间也允许；只影响当前已认证的会话，不采信请求中的店或账号，旧设备 ID 重试不能停用新设备。
    record Revocation(@Positive long deviceId) {}
    @PostMapping("/api/v1/account/push/revoke") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> revoke(@Valid @RequestBody Revocation target) {
        revokeSession(session(true),target.deviceId());
        return ok(Map.of("revoked",true));
    }

    @PostMapping("/api/v1/account/push/receipt") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> receipt(@Valid @RequestBody Receipt body) {
        long sid=session(true),id;
        gateway.recheckAndroidMutation();
        try { id=Long.parseLong(body.proof().split("[.]",2)[0]); }
        catch(NumberFormatException e){ throw fail(40000); }
        var row=db.find("""
            SELECT d.club_id,d.user_id,d.device_id,d.session_id,d.role_scope,d.privacy_version,
              d.enrollment_seq,d.registration_mac,d.verified_at,
              q.delivery_id,q.category,q.source_id,q.revision,q.silent,q.state,q.provider_cid
            FROM push_device d JOIN push_delivery q USING(club_id,device_id)
            WHERE d.user_id=? AND d.session_id=? AND d.revoked_at IS NULL AND q.delivery_id=?
              AND q.state IN ('SENDING','RETRY','ACCEPTED','UNKNOWN','RECEIVED') AND q.provider_cid IS NOT NULL
              AND q.created_at>UTC_TIMESTAMP(3)-INTERVAL 5 MINUTE
              AND (q.category<>'verify' OR d.verified_at IS NOT NULL OR d.created_at>UTC_TIMESTAMP(3)-INTERVAL 90 SECOND)
            FOR UPDATE
            """,s.user(),sid,id);
        require(row!=null && MessageDigest.isEqual(
            delivery.proof(row).getBytes(java.nio.charset.StandardCharsets.US_ASCII),
            body.proof().getBytes(java.nio.charset.StandardCharsets.US_ASCII)),40302);
        long club=num(row,"club_id"),device=num(row,"device_id");
        boolean fresh=!"RECEIVED".equals(row.get("state"));
        if(fresh) {
            if("verify".equals(row.get("category"))) {
                require(delivery.enabled() && !gateway.maintenance() && gateway.canVisit(s.user(),club)
                    && delivery.permitted(club,s.user(),row.get("role_scope").toString(),
                        row.get("privacy_version").toString()),40301);
                // 只在新会话证明同一厂商设备归属后退役旧路由。包括旧待验证项，不能拿延迟挑战反抢。
                // 对所有权指纹做全局去重，不修改其他用户的任何会员、权限、偏好或业务记录。
                db.update("""
                    UPDATE push_device SET revoked_at=UTC_TIMESTAMP(3),registration_cipher=NULL
                    WHERE registration_mac=? AND enrollment_seq<? AND revoked_at IS NULL
                    """,row.get("registration_mac"),num(row,"enrollment_seq"));
                try {
                    require(db.update("""
                        UPDATE push_device SET verified_at=UTC_TIMESTAMP(3)
                        WHERE club_id=? AND device_id=? AND user_id=? AND session_id=?
                          AND verified_at IS NULL AND revoked_at IS NULL
                        """,club,device,s.user(),sid)==1,40907);
                } catch(DuplicateKeyException alreadyBound){ throw fail(40907); }
            }
            db.update("""
                UPDATE push_delivery SET state='RECEIVED',lease_id=NULL,received_at=UTC_TIMESTAMP(3)
                WHERE club_id=? AND device_id=? AND delivery_id=?
                """,club,device,id);
        }
        return ok(Map.of("received",true,"banner",fresh && delivery.allowBanner(row)));
    }
}
