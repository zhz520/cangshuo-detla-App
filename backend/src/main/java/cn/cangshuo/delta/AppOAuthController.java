package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.security.*;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/**
 * The browser never receives an application session. Only the initiating device can
 * redeem the short receipt, using its S256 verifier. No provider secret is in the APK.
 */
@RestController
class AppOAuthController {
    private final Db db;
    private final Session session;
    private final AccountSecrets secrets;
    private final OAuthProviders providers;
    private final IdentityController identity;
    private final Gateway gateway;
    private final SmsVerification sms;
    private final TransactionTemplate tx;
    private final SecureRandom random=new SecureRandom();

    AppOAuthController(Db db,Session session,AccountSecrets secrets,OAuthProviders providers,
        IdentityController identity,Gateway gateway,SmsVerification sms,PlatformTransactionManager manager) {
        this.db=db; this.session=session; this.secrets=secrets; this.providers=providers;
        this.identity=identity; this.gateway=gateway; this.sms=sms;
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @PostMapping(value="/api/v1/auth/oauth/{provider:wechat|qq|apple}",consumes="application/json")
    @Access(value=Access.Scope.PUBLIC,write=true)
    Api<?> action(@PathVariable String provider,@RequestBody JsonNode data,HttpServletRequest request) {
        require("APP_ANDROID".equals(session.client()) && session.viewer()==0
            && request.getHeader("Authorization")==null,40101);
        var client=providers.configured(provider);
        require(secrets.configured(),50301);
        require(request.getQueryString()==null && data.isObject(),40000);
        String action=field(data,"action","START|FINISH|SEND|BIND");
        if(action.equals("START")) {
            exact(data,"action","challenge");
            byte[] challenge=decode(field(data,"challenge",KEY));
            String flowId=encode(entropy(32)),state=HexFormat.of().formatHex(entropy(16));
            db.update("DELETE FROM auth_oauth_flow WHERE expires_at<=UTC_TIMESTAMP(3) LIMIT 100");
            tx.executeWithoutResult(status->{
                gateway.recheckAndroidMutation();
                db.update("""
                    INSERT INTO auth_oauth_flow(flow_mac,provider,state_mac,challenge,step,expires_at)
                    VALUES(?,?,?,?,'START',UTC_TIMESTAMP(3)+INTERVAL 5 MINUTE)
                    """,flowKey(client,flowId),provider,stateKey(client,state),challenge);
            });
            return ok(Map.of("flowId",flowId,"authorizationUrl",client.authorize(state,nonce(client,state)),
                "expiresIn",300,"provider",provider));
        }

        String flowId=field(data,"flowId",KEY);
        byte[] key=flowKey(client,flowId),challenge=s256(field(data,"verifier",KEY));
        if(action.equals("FINISH")) {
            exact(data,"action","flowId","verifier","receipt","deviceName");
            String receipt=field(data,"receipt","[0-9]{8}"),device=device(data);
            var result=tx.execute(status->{
                var flow=locked(key,challenge,"RECEIPT");
                if(!MessageDigest.isEqual((byte[])flow.get("receipt_mac"),receiptKey(key,receipt))) {
                    // Commit this attempt even when the response is a denial.
                    db.update("UPDATE auth_oauth_flow SET attempts_left=attempts_left-1 WHERE flow_mac=?",key);
                    return null;
                }
                var binding=db.find("""
                    SELECT user_id FROM auth_oauth_binding WHERE provider=? AND subject_mac=? FOR UPDATE
                    """,provider,flow.get("subject_mac"));
                if(binding==null) {
                    rejectRetired((byte[])flow.get("subject_mac"));
                    gateway.recheckAndroidMutation();
                    require(db.update("""
                        UPDATE auth_oauth_flow SET step='BIND',receipt_mac=NULL,expires_at=UTC_TIMESTAMP(3)+INTERVAL 5 MINUTE
                         WHERE flow_mac=? AND expires_at>UTC_TIMESTAMP(3)
                        """,key)==1,40101);
                    return ok(Map.of("status","PHONE_BINDING_REQUIRED","expiresIn",300));
                }
                return grant(key,Db.num(binding,"user_id"),provider,device);
            });
            require(result!=null,40101);
            return result;
        }

        String phone=field(data,"phone","1[3-9][0-9]{9}");
        if(action.equals("SEND")) {
            exact(data,"action","flowId","verifier","phone","challengeId","answer");
            String image=field(data,"challengeId","[a-f0-9-]{36}"),answer=field(data,"answer","[0-9]{5}");
            sms.sendBinding(request.getRemoteAddr(),phone,image,answer,()->{
                locked(key,challenge,"BIND");
                checkBindingAllowed();
                gateway.recheckAndroidMutation();
            },flowId);
            return ok(Map.of("retryAfter",60,"validFor",300));
        }

        exact(data,"action","flowId","verifier","phone","code","confirm","deviceName");
        require(data.path("confirm").isBoolean() && data.get("confirm").booleanValue(),40000);
        String code=field(data,"code","[0-9]{6}"),device=device(data);
        return tx.execute(status->{
            var flow=locked(key,challenge,"BIND");
            long uid=identity.oauthPhoneOwner(phone,code,flowId);
            checkBindingAllowed();
            try {
                db.update("INSERT INTO auth_oauth_binding(provider,subject_mac,user_id) VALUES(?,?,?)",
                    provider,flow.get("subject_mac"),uid);
            } catch(DuplicateKeyException conflict) { throw fail(40908); }
            rejectRetired((byte[])flow.get("subject_mac"));
            return grant(key,uid,provider,device);
        });
    }

    private Api<?> grant(byte[] key,long uid,String provider,String device) {
        var sessionResult=identity.oauthSession(uid,provider,device);
        require(db.update("""
            UPDATE auth_oauth_flow SET step='USED',subject_mac=NULL,receipt_mac=NULL
             WHERE flow_mac=? AND expires_at>UTC_TIMESTAMP(3)
            """,key)==1,40101);
        return sessionResult;
    }

    private Map<String,Object> locked(byte[] key,byte[] challenge,String step) {
        var flow=db.find("""
            SELECT subject_mac,receipt_mac FROM auth_oauth_flow
             WHERE flow_mac=? AND challenge=? AND step=? AND expires_at>UTC_TIMESTAMP(3)
               AND attempts_left>0 FOR UPDATE
            """,key,challenge,step);
        require(flow!=null,40101);
        return flow;
    }

    private void rejectRetired(byte[] subject) {
        require(db.find("""
            SELECT 1 FROM auth_oauth_retired WHERE deny_mac=UNHEX(SHA2(CONCAT('oauth-retired:',HEX(?)),256))
            """,subject)==null,40101);
    }

    private void checkBindingAllowed() {
        require(db.find("""
            SELECT 1 FROM plat_system_config WHERE config_key='maintenance_enabled'
             AND LOWER(config_value) IN ('0','false') FOR SHARE
            """)!=null,50300);
    }

    // Provider code is claimed before external I/O. Failure requires a new flow, never automatic retry.
    String receive(String provider,String state,String code) {
        var client=providers.configured(provider);
        require(secrets.configured(),50301);
        require(state!=null && state.matches("[0-9a-f]{32}") && code!=null
            && code.matches("[a-zA-Z0-9._~-]{1,2048}"),40101);
        byte[] mac=stateKey(client,state);
        var flow=tx.execute(status->{
            var row=db.find("""
                SELECT flow_mac FROM auth_oauth_flow WHERE state_mac=? AND provider=?
                 AND step='START' AND expires_at>UTC_TIMESTAMP(3) FOR UPDATE
                """,mac,provider);
            require(row!=null,40101);
            try {
                db.update("UPDATE auth_oauth_flow SET step='EXCHANGE',code_mac=? WHERE state_mac=?",
                    secrets.mac("oauth-code",client.namespace()+":"+code),mac);
            } catch(DuplicateKeyException replay) { throw fail(40101); }
            return (byte[])row.get("flow_mac");
        });
        String subject=client.exchange(code,nonce(client,state));
        require(subject.matches("[A-Za-z0-9._~-]{1,255}"),40101);
        byte[] subjectMac=secrets.mac("oauth-sub",client.namespace()+":"+subject);
        rejectRetired(subjectMac);
        String receipt=String.format(Locale.ROOT,"%08d",random.nextInt(100000000));
        require(db.update("""
            UPDATE auth_oauth_flow SET step='RECEIPT',subject_mac=?,receipt_mac=?
             WHERE flow_mac=? AND step='EXCHANGE' AND expires_at>UTC_TIMESTAMP(3)
            """,subjectMac,receiptKey(flow,receipt),flow)==1,40101);
        return receipt;
    }

    private byte[] stateKey(OAuthProviders.Client client,String state) {
        return secrets.mac("oauth-state",client.namespace()+":"+state);
    }
    private String nonce(OAuthProviders.Client client,String state) {
        return encode(secrets.mac("oauth-nonce",client.namespace()+":"+state));
    }
    private byte[] flowKey(OAuthProviders.Client client,String id) {
        return secrets.mac("oauth-flow",client.namespace()+":"+id);
    }
    private byte[] receiptKey(byte[] flow,String receipt) {
        return secrets.mac("oauth-receipt",encode(flow)+":"+receipt);
    }

    private static final String KEY="[a-zA-Z0-9_-]{43}";
    private byte[] entropy(int length) {
        byte[] bytes=new byte[length]; random.nextBytes(bytes); return bytes;
    }
    private static String encode(byte[] bytes) { return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    private static byte[] decode(String value) {
        byte[] result=Base64.getUrlDecoder().decode(value);
        require(result.length==32 && encode(result).equals(value),40000);
        return result;
    }
    private static byte[] s256(String value) {
        try { return MessageDigest.getInstance("SHA-256").digest(value.getBytes(US_ASCII)); }
        catch(NoSuchAlgorithmException unavailable) { throw fail(50300); }
    }

    private static String device(JsonNode data) { return field(data,"deviceName",".{1,64}"); }
    private static String field(JsonNode data,String key,String pattern) {
        String value=data.path(key).textValue();
        require(value!=null && value.matches(pattern),40000);
        return value;
    }
    private static void exact(JsonNode data,String... keys) {
        require(data.size()==keys.length && Arrays.stream(keys).allMatch(data::hasNonNull),40000);
    }
}
