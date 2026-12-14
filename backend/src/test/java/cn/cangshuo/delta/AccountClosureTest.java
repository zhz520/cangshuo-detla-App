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
    private final GovernanceFixture governance=new GovernanceFixture(this);
    @Autowired AccountSecrets secrets;
    @Autowired AccountClosureRules rules;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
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
        GovernanceFixture.configure(r);
    }
    record Applicant(long uid,String shortId,String phoneHash,User session,long request) {}
    record Reviewer(long actor,String token) {}
    private interface BeforeConsent { void prepare(Applicant applicant) throws Exception; }
    private Applicant apply(boolean mature) throws Exception { return apply(mature,null); }
    private Applicant apply(boolean mature,BeforeConsent before) throws Exception {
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
        if(before!=null) {
            String verify="/api/v1/account/verification",person=GovernanceKeys.sha(key());
            var intent=get(me,verify);
            var proof=proof(uid,intent,"identity","ADULT",person,person);
            String idem=key();
            for(int i=0;i<2;i++)assertEquals("ADULT_VERIFIED",call(me,"POST",verify,proof,idem,200).path("state").asText());
            post(me.at(2),"/api/v1/my-clubs/join",Map.of("inviteCode","潮汐Ab8"));
            before.prepare(new Applicant(uid,shortId,hash,me.at(2),rid));
        }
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
        assertEquals(0,db.number("SELECT detached_objects FROM plat_erasure_result WHERE request_id=?",a.request()));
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

    private void personalPhoto(User buyer,int color) {
        var image=new java.awt.image.BufferedImage(16,16,java.awt.image.BufferedImage.TYPE_INT_RGB);
        image.setRGB(3,3,color);
        var stream=new java.io.ByteArrayOutputStream();
        try { assertTrue(javax.imageio.ImageIO.write(image,"png",stream)); }
        catch(java.io.IOException failed) { throw new AssertionError(failed); }
        var upload=response(request(buyer,"/api/v1/media?scope=CHAT")
            .header("Content-Type","multipart/form-data; boundary=chat-upload")
            .header("Idempotency-Key",key())
            .POST(HttpRequest.BodyPublishers.concat(
                HttpRequest.BodyPublishers.ofString("--chat-upload\r\nContent-Disposition: form-data; name=\"file\"; filename=\"sample.png\"\r\nContent-Type: image/png\r\n\r\n"),
                HttpRequest.BodyPublishers.ofByteArray(stream.toByteArray()),
                HttpRequest.BodyPublishers.ofString("\r\n--chat-upload--\r\n"))));
        assertEquals(200,upload.path("code").asInt());
        long media=upload.at("/data/mediaId").asLong();
        long room=post(buyer,"/api/v1/conversations",Map.of("bossShortId","4893512")).path("conversationId").asLong();
        post(buyer,"/api/v1/conversations/"+room+"/messages",Map.of("clientMessageId",key(),"mediaId",media));
    }

    @Test void onlyProvenPrivatePhotoCanBeDisposedAndOpaqueFinancialPointersHoldTheWholeRequest() throws Exception {
        var clean=apply(true,actor->personalPhoto(actor.session(),0x239956));
        assertFalse(FixtureErasure.sharedMedia(db,clean.uid()));
        review(clean,grant(clean,"APPROVE"),"/approve",key(),200);
        assertEquals(0,db.number("SELECT COUNT(*) FROM media_file WHERE owner_user_id=?",clean.uid()));
        assertEquals(1,db.number("SELECT detached_objects FROM plat_erasure_result WHERE request_id=?",clean.request()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM chat_message WHERE sender_id=? AND media_id IS NULL AND body='[消息已清除]'",clean.uid()));

        var held=apply(true,actor->personalPhoto(actor.session(),0x238957));
        var permit=grant(held,"APPROVE");
        String photo="SELECT media_id,sha256,bytes_count,SHA2(content,256) digest FROM media_file WHERE owner_user_id=? AND club_id=2";
        var original=db.one(photo,held.uid());
        assertFalse(FixtureErasure.sharedMedia(db,held.uid()));
        var sandbox=new org.springframework.transaction.support.TransactionTemplate(transactions);
        sandbox.executeWithoutResult(tx->{
            tx.setRollbackOnly();
            db.update("""
                INSERT INTO club_announcement(club_id,announcement_id,title,summary,body)
                VALUES(2,?,'fixture','fixture',?)
                """,Db.id(),"/api/v1/club/media/2/"+original.get("media_id"));
            assertTrue(FixtureErasure.sharedMedia(db,held.uid()));
        });
        sandbox.executeWithoutResult(tx->{
            tx.setRollbackOnly();
            db.update("""
                INSERT INTO api_idempotency(club_id,user_id,operation,request_key,request_hash,result_json)
                VALUES(2,107,'AttachmentFixture',?,RANDOM_BYTES(32),JSON_OBJECT('mediaId',?))
                """,key(),original.get("media_id"));
            assertTrue(FixtureErasure.sharedMedia(db,held.uid()));
        });
        assertFalse(FixtureErasure.sharedMedia(db,held.uid()));
        long version=Db.id();
        assertEquals(1,db.update("""
            INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,credential_ref,operator_id,evidence_ref)
            SELECT club_id,channel,?,receiver_ref,app_ref,credential_ref,operator_id,?
            FROM pay_config_version WHERE club_id=2 AND config_version=1
            """,version,"sha256:"+original.get("sha256")));
        assertTrue(review(held,permit,"",null,200).path("blockers").toString().contains("sharedMedia"));
        review(held,permit,"/approve",key(),40906);
        assertEquals(original,db.one(photo,held.uid()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM chat_message WHERE sender_id=? AND media_id=?",held.uid(),original.get("media_id")));
        assertEquals(1,db.number("SELECT COUNT(*) FROM pay_config_version WHERE club_id=2 AND config_version=? AND evidence_ref=?",
            version,"sha256:"+original.get("sha256")));
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_delete_request WHERE user_id=? AND state='PENDING'",held.uid()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_closure_decision WHERE request_id=?",held.request()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_erasure_result WHERE request_id=?",held.request()));
        get(held.session(),"/api/v1/account/security");
    }

    @Test void legacyInvoiceKeyProtectsEvidenceEvenWithoutAnAttachmentFk() throws Exception {
        var a=apply(true);
        long media=Db.id(),posting=Db.id();
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count)
            VALUES(1,?,?,'EVIDENCE','image/png',0x0123,SHA2(0x0123,256),2)
            """,media,a.uid());
        db.update("""
            INSERT INTO fin_promoter_commission_ledger(comm_id,promoter_id,club_id,order_id,event_type,
                platform_net_fee_base_cents,snapshot_share_bps,commission_delta_cents,settle_month,
                invoice_or_voucher_private_key,idempotency_key)
            VALUES(?,91,1,501,'ORDER_SETTLED',100,2000,20,'2026-01',?,?)
            """,posting,Long.toString(media),key());
        String ledger="""
            SELECT club_id,order_id,commission_delta_cents,invoice_or_voucher_private_key
            FROM fin_promoter_commission_ledger WHERE club_id=1 AND comm_id=?
            """;
        var before=db.one(ledger,posting);
        review(a,grant(a,"APPROVE"),"/approve",key(),40906);
        assertEquals(before,db.one(ledger,posting));
        assertEquals(1,db.number("SELECT COUNT(*) FROM media_file WHERE club_id=1 AND media_id=? AND owner_user_id=? AND content=0x0123",media,a.uid()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_account WHERE user_id=? AND account_status='ACTIVE' AND password_hash<>''",a.uid()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_closure_decision WHERE request_id=?",a.request()));
    }

    private Map<String,String> proof(long user,JsonNode intent,String issuer,String result,String person,String principal)
            throws Exception {
        return Map.of("proof",GovernanceFixture.sign(issuer,Long.toString(user),Map.of(
            "intent",intent.path("intent").asText(),"document",intent.path("document").asText(),
            "purpose",intent.path("purpose").asText(),"result",result,"person",person,"principal",principal,
            "evidence",GovernanceKeys.sha(key()))));
    }

    private record Employment(long club,long staff,long application,Map<String,Object> assignment,
                              List<Map<String,Object>> proofs) {}
    private Map<String,Object> assignment(long club,long staff) {
        return db.one("""
            SELECT id,club_id,staff_id,role_id,assigned_by,created_at FROM club_staff_role_rel
            WHERE club_id=? AND staff_id=?
            """,club,staff);
    }
    private List<Map<String,Object>> proofSnapshot(long employee,long application) {
        return db.list("""
            SELECT user_id,stage,result,HEX(person_digest) person,HEX(evidence_digest) evidence,HEX(token_digest) tokenProof
            FROM gov_proof WHERE (user_id=? AND stage='AGE') OR (user_id=102 AND application_id=?)
            ORDER BY user_id,stage
            """,employee,application);
    }

    // Opening a separate no-channel tenant is intentional: a LocalIsv success in store 2 is
    // not a supplier bill and must never be used to authorise closing store 2.
    private Employment retireEmployee(Applicant employee) throws Exception {
        var owner=login("3902785").at(2);
        var docs=get(owner,"/api/v1/merchant-agreements");
        long id=post(owner,"/api/v1/club/merchant-intake",Map.of("companyName","回环验收","settlementName","回环验收",
            "clubName","核验回环店","licenseType","ENTERPRISE","creditCode","9"+"2".repeat(17),
            "consent",true,"declaredDelegate",true,"serviceSha256",docs.at("/0/sha256").asText(),
            "mandateSha256",docs.at("/1/sha256").asText())).path("applicationId").asLong();
        String verify="/api/v1/account/merchant-intake/"+id+"/verification";
        String person=GovernanceKeys.sha(key()),principal=GovernanceKeys.sha(key());
        var mandate=post(owner,verify,proof(102,get(owner,verify),"identity","LICENSE_LIVE",person,principal));
        var service=post(owner,verify,proof(102,mandate,"signature","SEAL_DELEGATE",person,principal));
        post(owner,verify,proof(102,service,"signature","PLATFORM_MERCHANT",person,principal));
        var first=governance.operator(); var last=governance.operator();
        governance.call(governance.issue(first,"REVIEW",id,0),200);
        long club=governance.call(governance.issue(last,"OPEN",id,0),200).path("clubId").asLong();
        var admin=owner.merchant(club);
        String merchant="/merchant-api/v1/",editor=merchant+"rbac/editor",invite="入"+key().substring(0,8);
        post(admin,merchant+"invite-codes",Map.of("code",invite,"target","CUSTOMER","channel","会员","active",true,"maxUses",1));
        post(employee.session().at(club),"/api/v1/my-clubs/join",Map.of("inviteCode",invite));
        String revision=get(admin,editor).get("revision").asText();
        long role=post(admin,merchant+"rbac/roles?revision="+revision,
            Map.of("name","只读岗位","permissions",List.of("staff.read"))).path("roleId").asLong();
        var hire=Map.of("bossShortId",employee.shortId(),"name","本地岗位","roleIds",List.of(role));
        call(admin,"POST",merchant+"staff?revision="+revision,hire,key(),40907);
        long staff=post(admin,merchant+"staff?revision="+get(admin,editor).get("revision").asText(),hire)
            .path("staffId").asLong();
        var employeeView=employee.session().merchant(club);
        assertEquals(staff,get(employeeView,merchant+"me").get("staffId").asLong());
        assertTrue(rules.blockers(employee.uid()).contains("staffRole"));
        var active=new Employment(club,staff,id,assignment(club,staff),proofSnapshot(employee.uid(),id));
        assertEquals(4,active.proofs().size());
        var check=post(admin,merchant+"club/close-apply",Map.of("clubId",club,"stopNewOrders",true));
        assertTrue(check.path("blockers").isEmpty(),check.toString());
        governance.call(governance.issue(first,"CHECK",club,club),200);
        governance.call(governance.issue(last,"CLOSE",club,club),200);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM club_tenant t JOIN club_staff s USING(club_id)
            WHERE t.club_id=? AND t.club_status='CLOSED' AND s.staff_id=? AND s.user_id=?
              AND s.staff_status='INACTIVE' AND s.work_duty_status='OFF_DUTY'
            """,club,staff,employee.uid()));
        call(employeeView,"GET",merchant+"me",null,null,40302);
        assertEquals(active.assignment(),assignment(club,staff));
        return active;
    }

    @Test void paidHistoryRequiresIndependentCustodyAndRetainsTheExactSettlement() throws Exception {
        long[] order={0};
        Employment[] history=new Employment[1];
        String api="/api/v1/";
        var a=apply(true,employee->{
            var buyer=employee.session();
            long id=post(buyer,api+"orders",Map.of("skuId",2101,"quantity",1)).path("orderId").asLong();
            order[0]=id;
            String attempt=post(buyer,api+"pay/prepay",Map.of("orderId",id)).path("paymentAttemptId").asText();
            post(buyer,api+"local/pay/"+attempt+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",1990));
            var pro=login("5371692").booster(2);
            call(pro,"PUT",api+"player/duty-status",Map.of("status","ON_DUTY"),key(),200);
            post(pro,api+"player/hall/orders/"+id+"/grab",null);
            long room=post(buyer,api+"orders/"+id+"/conversation",null).path("conversationId").asLong();
            post(buyer,api+"conversations/"+room+"/messages",Map.of("body","fixture contact","clientMessageId",key()));
            post(pro,api+"player/orders/"+id+"/complete",Map.of("detail","已交付"));
            assertTrue(post(buyer,api+"orders/"+id+"/accept",null).path("settled").asBoolean());
            post(buyer,api+"feedback",Map.of("category","功能建议","content","fixture contact","contact","fixture"));
            db.update("UPDATE trd_order SET service_fields=JSON_OBJECT('NOTE','fixture contact') WHERE club_id=2 AND order_id=?",id);
            history[0]=retireEmployee(employee);
        });
        var review=grant(a,"APPROVE");
        assertTrue(review(a,review,"",null,200).path("blockers").toString().contains("historicalClaims"));
        review(a,review,"/approve",key(),40906);
        String financial="SELECT action_id,kind,amount_cents,state,HEX(request_digest) digest FROM fin_action "+
            "WHERE club_id=2 AND order_id=? ORDER BY action_id";
        var before=db.list(financial,order[0]);
        assertEquals(2,before.size());
        long custodian=Db.id();
        db.update("INSERT INTO usr_account(user_id,boss_short_id) VALUES(?,?)",custodian,Integer.toString(IDS.getAndIncrement()));
        db.update("INSERT INTO plat_closure_operator(operator_user_id,subject_hash) VALUES(?,UNHEX(SHA2(?,256)))",custodian,key());
        assertEquals(1,db.update("""
            INSERT INTO plat_fixture_claim_custody(token_hash,request_id,user_id,club_id,order_id,custodian_id,custody_digest,order_digest)
            SELECT UNHEX(SHA2(?,256)),?,o.customer_user_id,o.club_id,o.order_id,?,RANDOM_BYTES(32),%s
            FROM trd_order o JOIN trd_wechat_profit_sharing s USING(club_id,order_id)
            JOIN payment_attempt p ON p.club_id=o.club_id AND p.order_id=o.order_id AND p.attempt_no=o.paid_attempt_no
            JOIN fin_action f ON f.club_id=p.club_id AND f.action_id=p.action_id
            JOIN fin_action x ON x.club_id=o.club_id AND x.order_id=o.order_id AND x.biz_no=s.out_order_no
            WHERE o.club_id=2 AND o.order_id=?
            """.formatted(FixtureErasure.ORDER_DIGEST),review.token(),a.request(),custodian,order[0]));
        var unrelatedGrant=grant(a,"APPROVE");
        review(a,unrelatedGrant,"/approve",key(),40906);
        db.update("UPDATE plat_closure_operator SET revoked_at=UTC_TIMESTAMP(3) WHERE operator_user_id=?",custodian);
        review(a,review,"/approve",key(),40906);
        db.update("UPDATE plat_closure_operator SET revoked_at=NULL WHERE operator_user_id=?",custodian);
        assertTrue(review(a,review,"",null,200).path("blockers").isEmpty());
        String idem=key();
        review(a,review,"/approve",idem,200);
        review(a,review,"/approve",idem,200);
        assertEquals(before,db.list(financial,order[0]));
        var former=history[0];
        assertEquals(former.assignment(),assignment(former.club(),former.staff()));
        assertEquals(former.proofs(),proofSnapshot(a.uid(),former.application()));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_account u JOIN gov_proof p USING(user_id)
            JOIN club_staff f USING(user_id) WHERE u.user_id=? AND p.stage='AGE' AND f.club_id=?
              AND u.account_status='DELETED' AND UNHEX(u.id_card_hash)=p.person_digest
              AND u.age_status='ADULT_VERIFIED' AND f.staff_name='已注销' AND f.staff_status='INACTIVE'
            """,a.uid(),former.club()));
        call(a.session().merchant(former.club()),"GET","/merchant-api/v1/me",null,null,40100);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM trd_order WHERE club_id=2 AND order_id=? AND customer_user_id=?
              AND pay_amount_cents=1990 AND settled_status='SETTLED' AND service_fields IS NULL
            """,order[0],a.uid()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM usr_feedback WHERE user_id=?",a.uid()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM api_idempotency WHERE user_id=?",a.uid()));
        assertTrue(db.number("SELECT COUNT(*) FROM plat_erased_request WHERE request_id=?",a.request())>0);
        assertEquals(1,db.number("SELECT COUNT(*) FROM chat_message WHERE sender_id=? AND body='[消息已清除]'",a.uid()));
        assertEquals(1,db.number("SELECT paid_orders FROM plat_erasure_result WHERE request_id=?",a.request()));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM plat_erasure_result WHERE request_id=?",a.request()));
    }

    @Test void inactiveStaffMappingWithoutFinalClosureStillBlocksAndIntakeKeysRemainDigests() throws Exception {
        var a=apply(true);
        var permit=grant(a,"APPROVE");
        var sandbox=new org.springframework.transaction.support.TransactionTemplate(transactions);
        sandbox.executeWithoutResult(tx->{
            tx.setRollbackOnly();
            long staff=Db.id();
            db.update("""
                INSERT INTO club_staff(staff_id,club_id,user_id,staff_name,staff_status,work_duty_status)
                VALUES(?,2,?,'fixture','INACTIVE','OFF_DUTY')
                """,staff,a.uid());
            db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,?,302)",staff);
            assertTrue(rules.review(a.uid(),a.request()).contains("identityArchive"));
        });
        String submit=key(),withdraw=key();
        long application=Db.id();
        db.update("""
            INSERT INTO usr_merchant_intake(application_id,user_id,request_key,request_mac,withdraw_key,state,
                declared_delegate,service_sha256,submitted_at,expires_at,closed_at)
            VALUES(?,?,?,RANDOM_BYTES(32),?,'WITHDRAWN',0,RANDOM_BYTES(32),
                UTC_TIMESTAMP(3)-INTERVAL 21 DAY,UTC_TIMESTAMP(3)-INTERVAL 19 DAY,UTC_TIMESTAMP(3)-INTERVAL 20 DAY)
            """,application,a.uid(),submit,withdraw);
        String summary="""
            SELECT HEX(request_key) submitted,HEX(withdraw_key) withdrawn,HEX(request_mac) integrity,
              HEX(service_sha256) serviceDigest,state,submitted_at,closed_at FROM usr_merchant_intake
            WHERE application_id=? AND user_id=? AND request_key=CONCAT(0x00,UNHEX(SHA2(?,256)))
              AND withdraw_key=CONCAT(0x00,UNHEX(SHA2(?,256)))
            """;
        var before=db.one(summary,application,a.uid(),submit,withdraw);
        review(a,permit,"/approve",key(),200);
        assertEquals(before,db.one(summary,application,a.uid(),submit,withdraw));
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
