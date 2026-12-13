package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.PlatformAccountClosure.ROOT;

class AccountClosureTest extends HttpSuite {
    private static final String SELF="/api/v1/account/delete-request";
    private static final AtomicInteger IDS=new AtomicInteger(93104000);
    private static final KeyPair KEYS=keys();
    private static final String PUBLIC=Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded());
    private static final String SECRET=key().replace("-","")+key().replace("-","");
    @Autowired AccountSecrets secrets;
    @Autowired AccountClosureRules rules;
    private static KeyPair keys() {
        try {
            var gen=KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch(GeneralSecurityException invalid) { throw new IllegalStateException(invalid); }
    }
    @DynamicPropertySource static void closureSettings(DynamicPropertyRegistry r) {
        r.add("delta.account-closure.enabled",()->"true");
        r.add("delta.account-closure.public-key",()->PUBLIC);
        r.add("delta.account-key",()->SECRET);
        r.add("server.address",()->"127.0.0.1");
        r.add("server.forward-headers-strategy",()->"none");
    }
    record Applicant(long uid,String shortId,String phoneHash,User session,long request) {}
    record Reviewer(long actor,String token) {}
    private Applicant apply(boolean mature) {
        assertTrue(db.isolated(false));
        String shortId=Integer.toString(IDS.getAndIncrement());
        String hash=secrets.phoneHash("199"+shortId);
        long uid=Db.id(),rid=Db.id();
        db.update("""
            INSERT INTO usr_account(user_id,boss_short_id,password_hash,phone_hash,phone_cipher,verified_wechat_cipher,
                real_name_cipher,created_at,updated_at)
            SELECT ?,?,password_hash,?,?,'fixture','fixture',UTC_TIMESTAMP(3)-INTERVAL 17 DAY,UTC_TIMESTAMP(3)-INTERVAL 17 DAY
            FROM usr_account WHERE user_id=101
            """,uid,shortId,hash,secrets.encrypt("phone:"+hash,"199"+shortId));
        var me=login(shortId);
        if(!mature) rid=post(me,SELF,Map.of("password",LocalMysql.PASSWORD)).path("requestId").asLong();
        else {
            // Historical fixtures only. Never adjust the server clock or shorten a submitted cooling period.
            long sid=Db.id();
            db.update("""
                INSERT INTO usr_login_session(session_id,user_id,client_type,app_version,device_label,login_method,
                    login_at,expires_at,revoked_at)
                VALUES(?,?,'APP_ANDROID','1','fixture','PASSWORD',UTC_TIMESTAMP(3)-INTERVAL 385 HOUR,
                    UTC_TIMESTAMP(3)-INTERVAL 383 HOUR,UTC_TIMESTAMP(3)-INTERVAL 383 HOUR)
                """,sid,uid);
            db.update("""
                INSERT INTO usr_delete_request(request_id,user_id,request_key,requested_at,review_after)
                VALUES(?,?,?,UTC_TIMESTAMP(3)-INTERVAL 16 DAY,UTC_TIMESTAMP(3)-INTERVAL 1 DAY)
                """,rid,uid,key());
            db.update("""
                INSERT INTO usr_delete_consent(request_id,user_id,session_id,proof_method,age_status,account_updated_at,
                    policy_digest,verified_at)
                SELECT r.request_id,r.user_id,?,'PASSWORD',u.age_status,u.updated_at,UNHEX(SHA2(p.config_value,256)),r.requested_at
                FROM usr_delete_request r JOIN usr_account u USING(user_id)
                JOIN plat_system_config p ON p.config_key='privacy_version' WHERE r.request_id=?
                """,sid,rid);
        }
        return new Applicant(uid,shortId,hash,me,rid);
    }
    private Reviewer grant(Applicant a,String operation) throws Exception {
        long actor=Db.id();
        String subject=key();
        var now=Instant.now();
        var claims=new JWTClaimsSet.Builder().issuer("delta-closure-local").audience("delta-account-closure")
            .subject(subject).jwtID(key()).issueTime(Date.from(now)).notBeforeTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(180))).claim("requestId",Long.toString(a.request()))
            .claim("operation",operation).build();
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(new JOSEObjectType("ACCOUNT_CLOSURE_OPERATOR")).build(),claims);
        jwt.sign(new RSASSASigner(KEYS.getPrivate()));
        String token=jwt.serialize();
        db.update("INSERT INTO usr_account(user_id,boss_short_id) VALUES(?,?)",actor,Integer.toString(IDS.getAndIncrement()));
        db.update("INSERT INTO plat_closure_operator(operator_user_id,subject_hash) VALUES(?,UNHEX(SHA2(?,256)))",actor,subject);
        db.update("""
            INSERT INTO plat_closure_grant(token_hash,operator_user_id,request_id,fixture_user_id,operation,expires_at)
            VALUES(UNHEX(SHA2(?,256)),?,?,?,?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,token,actor,a.request(),a.uid(),operation);
        return new Reviewer(actor,token);
    }
    private JsonNode exchange(String token,long id,String suffix,String idem,boolean proxy) {
        var req=HttpRequest.newBuilder(URI.create(base()+ROOT+id+suffix)).header("X-Client-Type","PLATFORM_WEB");
        if(token!=null)req.header("Authorization","Bearer "+token);
        if(proxy)req.header("Forwarded","for=127.0.0.1");
        if(idem!=null)req.header("Idempotency-Key",idem);
        if(!suffix.isEmpty())req.POST(HttpRequest.BodyPublishers.noBody());
        return response(req);
    }
    private JsonNode response(HttpRequest.Builder req) {
        try {
            var r=http.send(req.build(),HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            var body=json.readTree(r.body());
            int code=body.path("code").asInt();
            assertEquals(code==200?200:code/100,r.statusCode());
            assertTrue(r.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
            return body;
        } catch(Exception error) {throw new AssertionError(error);}
    }
    private JsonNode review(Applicant a,Reviewer r,String suffix,String idem,int expected) {
        var body=exchange(r.token(),a.request(),suffix,idem,false);
        assertEquals(expected,body.path("code").asInt(),body::toString);
        return body.path("data");
    }

    @Test void explicitIsolatedGateAndIndependentKey() {
        var ctx=new ApplicationContextRunner().withUserConfiguration(PlatformAccountClosure.class);
        ctx.withPropertyValues("spring.profiles.active=local").run(c->assertTrue(c.getBeansOfType(PlatformAccountClosure.class).isEmpty()));
        ctx.withPropertyValues("spring.profiles.active=local,prod","delta.account-closure.enabled=true")
            .run(c->assertTrue(c.getBeansOfType(PlatformAccountClosure.class).isEmpty()));
        var server=new ServerProperties();
        assertThrows(IllegalStateException.class,()->new PlatformAccountClosure(db,rules,server,"127.0.0.1",PUBLIC,""));
        server.setForwardHeadersStrategy(ServerProperties.ForwardHeadersStrategy.NONE);
        assertThrows(IllegalStateException.class,()->new PlatformAccountClosure(db,rules,server,"0.0.0.0",PUBLIC,""));
        assertThrows(IllegalStateException.class,()->new PlatformAccountClosure(db,rules,server,"127.0.0.1",PUBLIC,PUBLIC));
    }

    @Test void authenticatedSubmissionIsImmutableAndMayBeWithdrawn() throws Exception {
        var a=apply(false);
        var r=grant(a,"APPROVE");
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_delete_request JOIN usr_delete_consent USING(request_id,user_id) WHERE request_id=?
            AND proof_method='PASSWORD' AND requested_at=verified_at AND review_after=requested_at+INTERVAL 15 DAY
            """,a.request()));
        var preview=review(a,r,"",null,200);
        assertFalse(preview.path("mature").asBoolean(true));
        assertTrue(preview.path("blockers").isEmpty());
        review(a,r,"/approve",key(),40907);
        assertThrows(DataAccessException.class,()->db.update("""
            UPDATE usr_delete_request SET requested_at=requested_at-INTERVAL 16 DAY,review_after=review_after-INTERVAL 16 DAY
            WHERE request_id=?
            """,a.request()));
        assertThrows(DataAccessException.class,()->db.update("UPDATE usr_delete_consent SET proof_method='SMS' WHERE request_id=?",a.request()));
        post(a.session(),SELF+"/withdraw",Map.of("requestId",a.request()));
        review(a,r,"/approve",key(),40907);
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_delete_request WHERE request_id=? AND state='WITHDRAWN'",a.request()));
        get(a.session(),"/api/v1/account/security");
    }

    @Test void permitCannotCrossIdentitiesRequestsOrActionsAndRejectionCannotClose() throws Exception {
        var a=apply(true);
        var r=grant(a,"REJECT");
        for(String token:List.of(a.session().token(),login("3902785").token()))
            assertEquals(40100,exchange(token,a.request(),"/reject",key(),false).path("code").asInt());
        assertEquals(40302,exchange(r.token(),a.request(),"/reject",key(),true).path("code").asInt());
        assertEquals(40302,exchange(r.token(),Db.id(),"/reject",key(),false).path("code").asInt());
        review(a,r,"/approve",key(),40302);
        review(a,r,"/reject",null,40002);
        var expired=grant(a,"APPROVE");
        db.update("UPDATE plat_closure_grant SET expires_at=UTC_TIMESTAMP(3) WHERE operator_user_id=?",expired.actor());
        review(a,expired,"/approve",key(),40302);
        var other=grant(a,"APPROVE");
        db.update("UPDATE plat_closure_grant SET revoked_at=UTC_TIMESTAMP(3) WHERE operator_user_id=?",other.actor());
        review(a,other,"/approve",key(),40302);
        db.update("INSERT INTO plat_closure_operator(operator_user_id,subject_hash) VALUES(?,UNHEX(SHA2(?,256)))",a.uid(),key());
        assertThrows(DataAccessException.class,()->db.update("""
            INSERT INTO plat_closure_grant(token_hash,operator_user_id,request_id,fixture_user_id,operation,expires_at)
            VALUES(UNHEX(SHA2(?,256)),?,?,?,'APPROVE',UTC_TIMESTAMP(3)+INTERVAL 1 MINUTE)
            """,key(),a.uid(),a.request(),a.uid()));
        assertEquals("REJECTED",review(a,r,"/reject",key(),200).path("state").asText());
        get(a.session(),"/api/v1/account/security");
        var status=get(a.session(),"/api/v1/account/delete-check");
        assertTrue(status.path("canApply").asBoolean());
        assertEquals("REJECTED",status.path("lastState").asText());
    }

    @Test void postSubmissionFormerClubBalanceDemoDisputeAndSharedAssetsHoldTheTicket() throws Exception {
        var a=apply(true);
        var r=grant(a,"APPROVE");
        db.update("""
            INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname,member_status)
            VALUES(3,?,'fixture','private','LEFT')
            """,a.uid());
        db.update("INSERT INTO club_customer_prepaid_wallet(club_id,user_id,balance_cents) VALUES(3,?,1)",a.uid());
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
            VALUES(3,?,?,'STORE','image/png',0x0123)
            """,Db.id(),a.uid());
        long order=Db.id();
        db.update("""
            INSERT INTO demo_order(club_id,order_id,buyer,sku_id,quantity,addons,title,sku_name,urgent,amount_cents,status)
            VALUES(1,?,?,1101,1,JSON_ARRAY(),'demo','demo',0,990,'COMPLETED')
            """,order,a.uid());
        db.update("INSERT INTO demo_complaint(club_id,order_id,customer_user_id,reason) VALUES(1,?,?,'fixture')",order,a.uid());
        var reasons=review(a,r,"",null,200).path("blockers");
        for(String code:List.of("wallet","demoOrder","sharedMedia"))assertTrue(reasons.toString().contains(code));
        review(a,r,"/approve",key(),40906);
        assertEquals(reasons,get(a.session(),"/api/v1/account/delete-check").path("blockers"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_closure_decision WHERE request_id=?",a.request()));
        assertEquals(1,db.number("SELECT balance_cents FROM club_customer_prepaid_wallet WHERE club_id=3 AND user_id=?",a.uid()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM media_file WHERE owner_user_id=? AND content=0x0123",a.uid()));
    }

    @Test void protectedOrderAndChangedIdentityPreserveHistoryAndBlockApproval() throws Exception {
        var a=apply(true);
        var r=grant(a,"APPROVE");
        long order=Db.id();
        db.update("""
            INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname)
            VALUES(2,?,'fixture','private')
            """,a.uid());
        db.update("""
            INSERT INTO trd_order(order_id,club_id,order_no,customer_user_id,order_mode,product_id,sku_id,
                product_snapshot_json,total_amount_cents,pay_amount_cents,sub_mchid,platform_fee_rate_bps,
                order_status,settled_status,created_at,paid_at)
            VALUES(?,2,?,?,'SELF_DISPATCH',211,2101,JSON_OBJECT(),10000,10000,'LOCAL-2',600,
                'COMPLETED','SETTLED',UTC_TIMESTAMP(3)-INTERVAL 21 DAY,UTC_TIMESTAMP(3)-INTERVAL 20 DAY)
            """,order,"O"+order,a.uid());
        db.update("UPDATE usr_account SET age_status='MINOR' WHERE user_id=?",a.uid());
        var holds=review(a,r,"",null,200).path("blockers").toString();
        assertTrue(holds.contains("consentChanged") && holds.contains("historicalClaims"));
        review(a,r,"/approve",key(),40906);
        get(a.session(),"/api/v1/account/security");
        assertEquals(10000,db.number("SELECT pay_amount_cents FROM trd_order WHERE club_id=2 AND order_id=?",order));
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_delete_request WHERE pending_user_id=?",a.uid()));
    }

    @Test void approvedOnceRevokesAllTokensAndDoesNotRewriteRecords() throws Exception {
        var a=apply(true);
        var r=grant(a,"APPROVE");
        var second=login(a.shortId());
        long sid=db.number("SELECT session_id FROM usr_login_session WHERE revoked_at IS NULL AND user_id=? LIMIT 1",a.uid());
        db.update("""
            INSERT INTO push_device(club_id,device_id,user_id,session_id,role_scope,privacy_version,registration_mac,registration_cipher)
            VALUES(1,?,?,?,'PLAYER','1',UNHEX(SHA2(?,256)),'fixture')
            """,Db.id(),a.uid(),sid,key());
        db.update("""
            INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname,glory_points,signature)
            VALUES(2,?,'fixture','private',4321,'private')
            """,a.uid());
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
            VALUES(2,?,?,'EVIDENCE','image/png',0x1234)
            """,Db.id(),a.uid());
        String idem=key();
        var concurrent=CompletableFuture.supplyAsync(()->review(a,r,"/approve",idem,200));
        assertEquals("APPROVED",review(a,r,"/approve",idem,200).path("state").asText());
        assertEquals("APPROVED",concurrent.get(15,TimeUnit.SECONDS).path("state").asText());
        review(a,r,"/approve",key(),40907);
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_closure_decision WHERE request_id=?",a.request()));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_account WHERE user_id=? AND account_status='DELETED' AND password_hash=''
            AND phone_hash=? AND phone_cipher='' AND verified_wechat_cipher='' AND real_name_cipher=''
            """,a.uid(),a.phoneHash()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM usr_login_session WHERE user_id=? AND revoked_at IS NULL",a.uid()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM push_device WHERE user_id=? AND registration_cipher IS NOT NULL",a.uid()));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM club_member_binding WHERE user_id=? AND member_status='LEFT'
              AND club_nickname='已注销' AND signature IS NULL AND glory_points=4321
            """,a.uid()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM media_file WHERE owner_user_id=? AND content=0x1234",a.uid()));
        assertThrows(DataAccessException.class,()->db.update("UPDATE usr_account SET account_status='ACTIVE' WHERE user_id=?",a.uid()));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM plat_closure_decision WHERE request_id=?",a.request()));
        for(var u:List.of(a.session(),second))call(u,"GET","/api/v1/account/security",null,null,40100);
        call(GUEST,"POST","/api/v1/auth/password-login",Map.of("bossShortId",a.shortId(),"password",LocalMysql.PASSWORD),key(),40100);
        String otp="912034";
        db.update("""
            INSERT INTO auth_sms_code(phone_hash,purpose,code_mac,attempts_left,expires_at)
            VALUES(?,'LOGIN',?,5,UTC_TIMESTAMP(3)+INTERVAL 5 MINUTE)
            """,a.phoneHash(),secrets.mac("sms",a.phoneHash()+":LOGIN:"+otp));
        call(GUEST,"POST","/api/v1/auth/sms-login",Map.of("phone","199"+a.shortId(),"code",otp),key(),40100);
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_account WHERE phone_hash=?",a.phoneHash()));
    }

    @Test void withdrawOrDecideButNeverBoth() throws Exception {
        var a=apply(true);
        var r=grant(a,"APPROVE");
        var approval=CompletableFuture.supplyAsync(()->exchange(r.token(),a.request(),"/approve",key(),false).path("code").asInt());
        var me=request(a.session(),SELF+"/withdraw").header("Idempotency-Key",key()).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(Map.of("requestId",a.request()))));
        int withdrawal=response(me).path("code").asInt();
        int decision=approval.get(15,TimeUnit.SECONDS);
        assertTrue((withdrawal==200 && decision==40907) || (decision==200 && withdrawal==40100));
        assertEquals(decision==200?1:0,db.number("SELECT COUNT(*) FROM plat_closure_decision WHERE request_id=?",a.request()));
        assertEquals(decision==200?"APPROVED":"WITHDRAWN",db.one("SELECT state FROM usr_delete_request WHERE request_id=?",a.request()).get("state"));
    }

    @Test void lateFailureRollsBackAuditTombstoneAndSessionTogether() throws Exception {
        var a=apply(true);
        var r=grant(a,"APPROVE");
        db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(2,?,'fixture','private')",a.uid());
        db.update("CREATE TRIGGER fixture_failure BEFORE UPDATE ON club_member_binding FOR EACH ROW BEGIN IF OLD.user_id="+a.uid()
            +" THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 fixture failure'; END IF; END");
        review(a,r,"/approve",key(),40907);
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_delete_request WHERE pending_user_id=?",a.uid()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_closure_decision WHERE request_id=?",a.request()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_account WHERE user_id=? AND account_status='ACTIVE' AND password_hash<>''",a.uid()));
        get(a.session(),"/api/v1/account/security");
    }
}
