package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.net.http.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.PlatformAccountClosure.ROOT;
import static org.junit.jupiter.api.Assertions.*;

@Import({WeChatDayFixture.Observation.class,AccountSecurityTest.Inbox.class})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class TenantErasureTest extends WeChatPaySuite {
    @Autowired AccountSecurityTest.Inbox inbox;
    @Autowired AccountSecrets secrets;
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;
    static final KeyPair REVIEW=issuer();
    private static KeyPair issuer() {
        try {
            var gen=KeyPairGenerator.getInstance("RSA"); gen.initialize(2048); return gen.generateKeyPair();
        } catch(GeneralSecurityException fail) { throw new IllegalStateException(fail); }
    }
    @DynamicPropertySource static void settings(DynamicPropertyRegistry r) {
        GovernanceFixture.configure(r);
        r.add("delta.account-closure.enabled",()->"true");
        r.add("delta.account-closure.tenant-isolation",()->"true");
        r.add("delta.account-closure.public-key",()->Base64.getEncoder().encodeToString(REVIEW.getPublic().getEncoded()));
    }

    record Applicant(long id,String shortId,String phoneHash) {}
    record Reviewer(long id,String sub) {}
    private Applicant ordinary() throws Exception {
        // This number and all profile contents are in-memory inputs to the isolated SMS gateway only.
        String phone="19900000366",auth="/api/v1/auth/";
        var challenge=get(GUEST,auth+"challenge");
        post(GUEST,auth+"sms-code",Map.of("phone",phone,"purpose","LOGIN",
            "challengeId",challenge.path("challengeId").asText(),"answer",inbox.answer));
        var login=post(GUEST,auth+"sms-login",Map.of("phone",phone,"code",inbox.code,"deviceName","Local tenant device"));
        String hash=secrets.phoneHash(phone);
        long uid=db.number("SELECT user_id FROM usr_account WHERE phone_hash=?",hash);
        assertTrue(uid>0);
        assertTrue(login.path("identities").isEmpty());
        buyer=new User(login.path("accessToken").asText(),2,"PLAYER_MODE");
        String age="/api/v1/account/verification",person=sha(key());
        var intent=get(buyer,age);
        String proof=GovernanceFixture.sign("identity",Long.toString(uid),Map.of("purpose","AGE","result","ADULT",
            "intent",intent.get("intent").asText(),"document",intent.get("document").asText(),
            "person",person,"principal",person,"evidence",sha(key())));
        assertEquals("ADULT_VERIFIED",post(buyer,age,Map.of("proof",proof)).path("state").asText());
        post(buyer,"/api/v1/my-clubs/join",Map.of("inviteCode","潮汐Ab8"));
        call(buyer,"PUT","/api/v1/profile",Map.of("nickname","Local privacy sample","city","Local city",
            "birthday","2000-02-03","signature","Local profile text"),key(),200);
        call(buyer,"PUT","/api/v1/game-cards",Map.of("game","Local game","nickname","Local game account",
            "tier","Local tier","region","Local region"),key(),200);
        post(buyer,"/api/v1/feedback",Map.of("category","功能建议","content","Local text","contact","Local contact"));
        var room=post(buyer,"/api/v1/conversations",Map.of("bossShortId","4893512")).path("conversationId").asLong();
        post(buyer,"/api/v1/conversations/"+room+"/messages",Map.of("clientMessageId",key(),"body","local contact"));
        call(buyer.at(3),"GET","/api/v1/profile",null,null,40301);
        post(buyer.at(3),"/api/v1/my-clubs/join",Map.of("inviteCode","山岚66"));
        call(buyer.at(3),"PUT","/api/v1/profile",Map.of("nickname","Second tenant private display"),key(),200);
        call(buyer.at(3),"DELETE","/api/v1/my-clubs/3",null,key(),200);
        return new Applicant(uid,login.path("bossShortId").asText(),hash);
    }

    private long request(Applicant a) {
        String path="/api/v1/account/delete-request",phone="19900000366",auth="/api/v1/auth/";
        db.update("UPDATE auth_rate_bucket SET last_at=UTC_TIMESTAMP(3)-INTERVAL 61 SECOND WHERE bucket_id=?",
            secrets.mac("rate","recipient:"+a.phoneHash()));
        var challenge=get(GUEST,auth+"challenge");
        post(buyer,auth+"sms-code",Map.of("phone",phone,"purpose","DELETE",
            "challengeId",challenge.path("challengeId").asText(),"answer",inbox.answer));
        return post(buyer,path,Map.of("code",inbox.code)).path("requestId").asLong();
    }

    private long mature(Applicant a,long recent) {
        // Preserve the real API proof and don't modify the clock or an immutable row.
        // Replace the scenario with an earlier, separate historical submission from the same ordinary test account.
        post(buyer,"/api/v1/account/delete-request/withdraw",Map.of("requestId",recent));
        return new org.springframework.transaction.support.TransactionTemplate(manager).execute(tx->{
            long id=Db.id(), session=Db.id();
            assertTrue(db.isolated(true));
            db.update("""
                INSERT INTO usr_login_session(session_id,user_id,client_type,app_version,device_label,login_method,login_at,expires_at)
                VALUES(?,?,'APP_ANDROID','1','Isolated historical session','SMS',UTC_TIMESTAMP(3)-INTERVAL 385 HOUR,UTC_TIMESTAMP(3)-INTERVAL 383 HOUR)
                """,session,a.id());
            db.update("""
                INSERT INTO usr_delete_request(request_id,user_id,request_key,requested_at,review_after)
                VALUES(?,?,CONCAT(0x00,UNHEX(SHA2(?,256))),UTC_TIMESTAMP(3)-INTERVAL 16 DAY,UTC_TIMESTAMP(3)-INTERVAL 1 DAY)
                """,id,a.id(),key());
            db.update("""
                INSERT INTO usr_delete_consent(request_id,user_id,session_id,proof_method,age_status,account_updated_at,policy_digest,verified_at)
                SELECT r.request_id,r.user_id,?,'SMS',u.age_status,u.updated_at,c.policy_digest,r.requested_at
                FROM usr_delete_request r JOIN usr_account u USING(user_id)
                JOIN usr_delete_consent c USING(user_id) WHERE r.request_id=? AND c.request_id=?
                """,session,id,recent);
            return id;
        });
    }

    private Reviewer actor(int shortId) {
        long id=Db.id(); String sub=key();
        String person=sha(key());
        db.update("""
            INSERT INTO usr_account(user_id,boss_short_id,id_card_hash,age_status) VALUES(?,?,?,'ADULT_VERIFIED')
            """,id,Integer.toString(shortId),person);
        db.update("INSERT INTO gov_operator(actor,subject_digest,person_digest) VALUES(?,UNHEX(?),UNHEX(?))",id,sha(sub),person);
        db.update("INSERT INTO plat_closure_operator(operator_user_id,subject_hash) VALUES(?,UNHEX(?))",id,sha(sub));
        return new Reviewer(id,sub);
    }

    private String permit(Reviewer actor,Applicant a,long request,String operation,Map<String,String> scope) throws Exception {
        var now=Instant.now();
        var claims=new JWTClaimsSet.Builder().issuer("delta-closure-local").audience("delta-account-closure")
            .subject(actor.sub()).jwtID(key()).issueTime(Date.from(now)).notBeforeTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(180))).claim("requestId",Long.toString(request))
            .claim("operation",operation);
        scope.forEach(claims::claim);
        var token=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(new JOSEObjectType("ACCOUNT_CLOSURE_OPERATOR")).build(),claims.build());
        token.sign(new RSASSASigner(REVIEW.getPrivate()));
        String jwt=token.serialize();
        db.update("""
            INSERT INTO plat_closure_grant(token_hash,operator_user_id,request_id,fixture_user_id,operation,expires_at)
            VALUES(UNHEX(?),?,?,?,?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,sha(jwt),actor.id(),request,a.id(),operation);
        return jwt;
    }

    private JsonNode call(String permit,long request,String operation,String idem,int expected) throws Exception {
        var r=HttpRequest.newBuilder(URI.create(base()+ROOT+request+operation))
            .header("X-Client-Type","PLATFORM_WEB").header("Authorization","Bearer "+permit);
        if(idem!=null)r.header("Idempotency-Key",idem).POST(HttpRequest.BodyPublishers.noBody());
        var response=http.send(r.build(),HttpResponse.BodyHandlers.ofString());
        var jsonBody=json.readTree(response.body());
        assertEquals(expected,jsonBody.path("code").asInt(),jsonBody::toString);
        assertEquals(expected==200?200:expected/100,response.statusCode());
        return jsonBody.path("data");
    }

    @Test void ordinaryPrivateTenantErasureRetainsSignedReconciliationAndRemovesContactData() throws Exception {
        var a=ordinary();
        String subject=sha(key());
        db.update("INSERT INTO auth_oauth_binding(provider,subject_mac,user_id) VALUES('qq',UNHEX(?),?)",subject,a.id());
        db.update("""
            INSERT INTO auth_oauth_flow(flow_mac,provider,state_mac,challenge,step,code_mac,subject_mac,expires_at)
            VALUES(RANDOM_BYTES(32),'qq',RANDOM_BYTES(32),RANDOM_BYTES(32),'BIND',RANDOM_BYTES(32),UNHEX(?),
                UTC_TIMESTAMP(3)+INTERVAL 5 MINUTE)
            """,subject);
        var book=new WeChatDayFixture(this,manager,settlement);
        long order=book.completeForClosure(false);
        var before=audit.inspect(2,book.day());
        assertEquals("PASS",before.result(),before.checks().toString());
        assertEquals(9,before.checks().size());
        String ledger="""
            SELECT action_id,kind,config_version,receiver_ref,amount_cents,state,
                HEX(request_digest) instruction,evidence_ref FROM fin_action WHERE club_id=2 AND order_id=? ORDER BY action_id
            """;
        var financial=db.list(ledger,order);
        assertEquals(2,financial.size());
        var approval=actor(93136001);
        var custodian=actor(93136002);
        long recent=request(a);
        call(permit(approval,a,recent,"APPROVE",Map.of()),recent,"/approve",key(),40907);
        long id=mature(a,recent);
        String approve=permit(approval,a,id,"APPROVE",Map.of());
        call(approve,id,"/approve",key(),40906);
        var scope=new HashMap<>(Map.of("clubId","2","orderId",Long.toString(order),"snapshot","PREVIEW","approval",sha(approve)));
        call(permit(approval,a,id,"CUSTODY",scope),id,"/custody",null,40302);
        String ownPerson=(String)db.one("SELECT id_card_hash FROM usr_account WHERE user_id=?",custodian.id()).get("id_card_hash");
        db.update("UPDATE usr_account SET id_card_hash=(SELECT LOWER(HEX(person_digest)) FROM gov_operator WHERE actor=?) WHERE user_id=?",
            approval.id(),custodian.id());
        call(permit(custodian,a,id,"CUSTODY",scope),id,"/custody",null,40302);
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=?",ownPerson,custodian.id());
        long alias=Db.id();
        db.update("INSERT INTO usr_account(user_id,boss_short_id,id_card_hash,age_status) VALUES(?,'93136003',?,'ADULT_VERIFIED')",alias,ownPerson);
        db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(3,?,'','cross tenant alias')",alias);
        call(permit(custodian,a,id,"CUSTODY",scope),id,"/custody",null,40302);
        db.update("DELETE FROM club_member_binding WHERE club_id=3 AND user_id=?",alias);
        var wrong=new HashMap<>(scope); wrong.put("clubId","3");
        call(permit(custodian,a,id,"CUSTODY",wrong),id,"/custody",null,40906);
        var wrongSnapshot=new HashMap<>(scope); wrongSnapshot.put("snapshot",sha(key())); wrongSnapshot.put("evidence",sha(key()));
        call(permit(custodian,a,id,"CUSTODY",wrongSnapshot),id,"/custody",key(),40906);
        var snapshot=call(permit(custodian,a,id,"CUSTODY",scope),id,"/custody",null,200).path("snapshot").asText();
        scope.put("snapshot",snapshot); scope.put("evidence",sha(key()));
        String custody=permit(custodian,a,id,"CUSTODY",scope);
        assertEquals("RETAINED_IN_ISOLATED_CUSTODY",call(custody,id,"/custody",key(),200).path("state").asText());
        String anotherApproval=permit(approval,a,id,"APPROVE",Map.of());
        call(anotherApproval,id,"/approve",key(),40906);
        db.update("UPDATE plat_closure_grant SET revoked_at=UTC_TIMESTAMP(3) WHERE token_hash=UNHEX(?)",sha(custody));
        call(approve,id,"/approve",key(),40906);
        db.update("UPDATE plat_closure_grant SET revoked_at=NULL WHERE token_hash=UNHEX(?)",sha(custody));
        String idem=key();
        assertEquals("APPROVED",call(approve,id,"/approve",idem,200).path("state").asText());
        call(approve,id,"/approve",idem,200);
        call(buyer,"GET","/api/v1/order-archive/2/"+order,null,null,40100);
        call(buyer,"GET","/api/v1/account/security",null,null,40100);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_account WHERE user_id=? AND account_status='DELETED' AND phone_hash=?
              AND phone_cipher='' AND password_hash='' AND real_name_cipher='' AND verified_wechat_cipher=''
            """,a.id(),a.phoneHash()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM usr_login_session WHERE user_id=? AND revoked_at IS NULL",a.id()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_oauth_binding WHERE user_id=?",a.id()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_oauth_flow WHERE subject_mac=UNHEX(?)",subject));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM auth_oauth_retired WHERE deny_mac=UNHEX(SHA2(CONCAT('oauth-retired:',UPPER(?)),256))
            """,subject));
        assertEquals(0,db.number("SELECT COUNT(*) FROM usr_feedback WHERE user_id=?",a.id()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM game_card WHERE user_id=?",a.id()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM api_idempotency WHERE user_id=?",a.id()));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM club_member_binding WHERE club_id=2 AND user_id=? AND member_status='LEFT'
              AND city IS NULL AND birthday IS NULL AND signature IS NULL AND club_nickname='已注销'
            """,a.id()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_member_binding WHERE club_id=3 AND user_id=? AND member_status='LEFT' AND club_nickname='已注销'",a.id()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM chat_message WHERE sender_id=? AND body='[消息已清除]'",a.id()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_fixture_claim_custody WHERE user_id=?",a.id()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_tenant_claim_custody WHERE request_id=? AND user_id=?",id,a.id()));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM plat_tenant_claim_custody WHERE request_id=?",id));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM usr_account WHERE user_id=?",a.id()));
        assertEquals(1,db.number("SELECT paid_orders FROM plat_erasure_result WHERE request_id=?",id));
        assertEquals(financial,db.list(ledger,order));
        assertEquals(before.checks(),audit.inspect(2,book.day()).checks());
    }

    @Test void immutableRefundReasonsRequireProtectedManualDispositionEvenWithAllNineChecks() throws Exception {
        var a=ordinary();
        var book=new WeChatDayFixture(this,manager,settlement);
        long order=book.completeForClosure(true);
        assertEquals("PASS",audit.inspect(2,book.day()).result());
        long id=mature(a,request(a));
        var approval=actor(93136001);
        var custodian=actor(93136002);
        String approve=permit(approval,a,id,"APPROVE",Map.of());
        var scope=Map.of("clubId","2","orderId",Long.toString(order),"approval",sha(approve),"snapshot","PREVIEW");
        call(permit(custodian,a,id,"CUSTODY",scope),id,"/custody",null,40906);
        call(approve,id,"/approve",key(),40906);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM trd_order_refund WHERE club_id=2 AND order_id=? AND reason_detail='partial'
              AND refund_status='SUCCEEDED'
            """,order));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_tenant_claim_custody WHERE request_id=?",id));
        assertEquals("PASS",audit.inspect(2,book.day()).result());
        get(buyer,"/api/v1/account/security");
    }
}
