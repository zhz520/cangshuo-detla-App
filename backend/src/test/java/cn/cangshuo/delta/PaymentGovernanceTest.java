package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import static cn.cangshuo.delta.GovernanceFixture.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class PaymentGovernanceTest extends HttpSuite {
    private static final String ORDERS="/api/v1/orders", CHANNELS="/merchant-api/v1/payment-channels";
    private static final String CONFIG="/platform-api/v1/clubs/2/payment-config-versions";
    private static final Map<String,Integer> ITEM=Map.of("skuId",2101,"quantity",1);
    static final Map<String,String> TERMS=Map.of("receiver","1800123499","app","wx"+"a".repeat(16),
        "channel","WECHAT_ISV_PS","credential","kms://wechat/seed-b","evidence",sha(key()));
    private static final KeyPair AUTH;
    static {
        try {
            var generator=KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            AUTH=generator.generateKeyPair();
        } catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    @DynamicPropertySource static void configLab(DynamicPropertyRegistry r) {
        GovernanceFixture.configure(r);
        r.add("delta.ps-authority.public-key",()->Base64.getEncoder().encodeToString(AUTH.getPublic().getEncoded()));
    }
    private final GovernanceFixture lab=new GovernanceFixture(this);
    @Autowired SharingAuthorization health;
    @Autowired OrderTimeouts timeouts;
    @Autowired WechatPsHealthAndExpireJob disabledJob;

    private Grant grant(Operator who,String operation,long version,String digest) throws Exception {
        String path=switch(operation) {
            case "PAY_DRAFT" -> CONFIG;
            case "ACTIVATE" -> CONFIG+"/"+version+"/activate";
            case "PS_CHECK" -> "/platform-api/v1/clubs/2/wechat-ps-check";
            default -> throw new AssertionError();
        };
        var claims=new HashMap<>(Map.of("operation",operation,"target",Long.toString(version),
            "club","2","snapshot",digest));
        if("PAY_DRAFT".equals(operation))claims.putAll(TERMS);
        String token=sign("operator",who.sub(),claims);
        db.update("""
            INSERT INTO gov_grant(token_digest,actor,club_id,operation,target_id,expires_at)
            VALUES(UNHEX(SHA2(?,256)),?,2,?,?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,token,who.id(),operation,version);
        return new Grant(path,token,"PREVIEW".equals(digest)?null:key());
    }
    private Grant issue(Operator who,String op,long target) throws Exception {
        var preview=lab.call(grant(who,op,target,"PREVIEW"),200);
        return grant(who,op,target,preview.path("snapshot").asText());
    }

    private void signed(long version,long serial,long enabled,long ceiling,int age,int lifetime,boolean wrong) throws Exception {
        var row=db.one("""
            SELECT v.*,t.owner_user_id,t.company_name,t.unified_credit_code
            FROM pay_config_version v JOIN club_tenant t USING(club_id)
            WHERE v.club_id=2 AND v.config_version=?
            """,version);
        var subject=sha(row.get("owner_user_id")+":"+sha((String)row.get("company_name"))+":"+sha((String)row.get("unified_credit_code")));
        var binding=PaymentGovernance.Terms.from(row).binding(wrong?3:2,version,subject);
        long at=db.jdbcTime().toEpochSecond(ZoneOffset.UTC)-age;
        var signer=Signature.getInstance("SHA256withRSA");
        signer.initSign(AUTH.getPrivate());
        signer.update(SharingAuthorization.message(binding,serial,at,at+lifetime,enabled,ceiling).getBytes(UTF_8));
        db.update("""
            INSERT INTO lab_ps_observation(club_id,config_version,serial_no,observed_s,valid_until_s,authorized,ceiling_bps,proof)
            VALUES(2,?,?,?,?,?,?,?)
            """,version,serial,at,at+lifetime,enabled,ceiling,signer.sign());
    }
    private long paid(User buyer) {
        var order=post(buyer,ORDERS,ITEM).path("orderId").asLong();
        String attempt=post(buyer,"/api/v1/pay/prepay",Map.of("orderId",order)).path("paymentAttemptId").asText();
        post(buyer,"/api/v1/local/pay/"+attempt+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",1990));
        return order;
    }

    private JsonNode merchantRequest(String token,String path,Object body,int expected,String... headers) throws Exception {
        var req=request(new User(token,token==null?0:2,"MERCHANT_MODE"),"/merchant-api/v1/"+path)
            .setHeader("X-Client-Type","MERCHANT_WEB");
        if(body!=null)req.header("Content-Type","application/json").header("Idempotency-Key",key())
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        for(int i=0;i<headers.length;i+=2)req.header(headers[i],headers[i+1]);
        var result=http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        var jsonBody=json.readTree(result.body());
        assertEquals(expected,jsonBody.path("code").asInt(),path);
        assertEquals(expected==200?200:expected/100,result.statusCode());
        return WebFixtureCookies.merchantBody(jsonBody.path("data"),path,result);
    }
    private String employee(String id) throws Exception {
        return merchantRequest(null,"auth/password-login",Map.of("shortId",id,"password",LocalMysql.PASSWORD),200)
            .required("token").asText();
    }

    @Test void webOwnerReadsOnlyVerifiedLocalSignalsAndCannotUseNativeClosure() throws Exception {
        String owner=employee("3902785"),peer=employee("5371692");
        var nativeOwner=login("3902785").merchant(2);
        String channel="web/payment-health",preview="web/closure-preview";
        assertTrue(get(nativeOwner,CHANNELS).has("maskedReceiver"));
        assertTrue(get(nativeOwner,"/merchant-api/v1/finance").required("canInitiateClosure").asBoolean());
        assertFalse(merchantRequest(owner,"finance",null,200).required("canInitiateClosure").asBoolean());
        assertTrue(get(nativeOwner,"/merchant-api/v1/club/close-preview").has("postings"));
        for(String path:List.of("payment-channels","club/close-preview")) {
            merchantRequest(owner,path,null,40302);
            merchantRequest(owner,path,null,40302,"Origin",base());
        }
        var close=Map.of("clubId","2","stopNewOrders",true);
        merchantRequest(owner,"club/close-apply",close,40302);
        merchantRequest(owner,"club/close-apply",close,40302,"Origin",base());
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES (2,202,301),(2,202,303)");
        for(String path:List.of(channel,preview)) {
            call(nativeOwner,"GET","/merchant-api/v1/"+path,null,null,40302);
            merchantRequest(peer,path,null,40302);
            merchantRequest(owner,path,null,40302,"X-Forwarded-Host","127.0.0.1");
            merchantRequest(owner,path,null,40302,"Origin","http://localhost:1");
        }
        var result=merchantRequest(owner,preview,null,200,"Origin",base());
        assertEquals(2,result.size());
        assertEquals("ACTIVE",result.required("state").asText());
        assertTrue(result.required("blockers").toString().contains("missingBill"));
        assertEquals("UNKNOWN",merchantRequest(owner,channel,null,200).required("status").asText());
        signed(1,1,1,900,0,900,false);
        health.inspect(2);
        var verified=merchantRequest(owner,channel,null,200,"Origin",base());
        assertEquals(3,verified.size());
        assertEquals("LOCAL_OBSERVED",verified.required("status").asText());
        assertEquals(900,verified.required("maxSharingBps").asInt());
        assertFalse(verified.required("observedAt").asText().isBlank());
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var first=pool.submit(()->merchantRequest(owner,channel,null,200));
            var second=pool.submit(()->merchantRequest(owner,channel,null,200));
            assertEquals(verified,first.get(12,TimeUnit.SECONDS));
            assertEquals(verified,second.get(12,TimeUnit.SECONDS));
        }
        signed(1,2,1,900,0,900,true); // a newer report for a different merchant cannot be ignored
        var pending=merchantRequest(owner,channel,null,200);
        assertEquals("UNKNOWN",pending.required("status").asText());
        assertEquals(1,pending.size());
        assertEquals(1,db.number("SELECT ps_serial FROM club_payment_sub_merchant WHERE club_id=2"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_close_request WHERE club_id=2"));
    }

    @Test void webActivationRequiresTwoMandatesAndTheExactSignedSandboxObservation() throws Exception {
        var fx=new PlatformAdminFixture(this);
        var root=fx.first();
        var maker=fx.accredit(fx.delegate(root,"FINANCE_MAKER"));
        var checker=fx.accredit(fx.delegate(root,"FINANCE_CHECKER"));
        var unbound=fx.delegate(root,"FINANCE_CHECKER");
        var api=new FinanceWeb(this);
        String queue="/finance/payments/2",path=queue+"/2/review";
        String draft="/lifecycle/clubs/2/payments";
        var candidate=PlatformPaymentNoAuthorityTest.proposal(maker,1);
        String submitKey=key();
        var created=api.post(maker.token(),draft,candidate,submitKey,200);
        assertEquals(created,api.post(maker.token(),draft,candidate,submitKey,200));
        assertEquals("DRAFT",created.path("status").asText());
        var inbox=api.get(checker.token(),queue+"?page=1",200);
        assertTrue(inbox.path("sandbox").asBoolean());
        assertFalse(inbox.toString().contains("kms://"));
        assertFalse(inbox.toString().contains(TERMS.get("receiver")));
        assertFalse(inbox.toString().contains(TERMS.get("app")));
        assertFalse(inbox.toString().contains(TERMS.get("evidence")));
        String snapshot=inbox.at("/items/0/scopeDigest").asText();
        String action="SANDBOX_ACTIVE";
        api.post(maker.token(),path,PlatformPaymentNoAuthorityTest.vote(maker,snapshot,action),key(),40302);
        api.post(unbound.token(),path,PlatformPaymentNoAuthorityTest.vote(unbound,snapshot,action),key(),40302);
        api.post(checker.token(),path,PlatformPaymentNoAuthorityTest.vote(checker,sha(key()),action),key(),40907);
        var body=PlatformPaymentNoAuthorityTest.vote(checker,snapshot,action);
        api.post(checker.token(),path,body,key(),40203); // no observation
        signed(2,1,1,900,0,900,true);
        api.post(checker.token(),path,body,key(),40203); // unrelated tenant
        signed(2,2,1,599,0,900,false);
        api.post(checker.token(),path,body,key(),40203); // below effective rate
        signed(2,3,1,900,1200,900,false);
        api.post(checker.token(),path,body,key(),40203); // expired
        assertEquals(0,db.number("SELECT COUNT(*) FROM pcf_activation_review"));
        assertEquals(1,db.number("SELECT config_version FROM pay_config_version WHERE club_id=2 AND state='ACTIVE'"));
        signed(2,4,1,900,0,900,false);
        String idem=key();
        var accepted=api.post(checker.token(),path,body,idem,200);
        assertEquals(action,accepted.path("state").asText());
        assertEquals(accepted,api.post(checker.token(),path,body,idem,200));
        api.post(checker.token(),path,body,key(),40907);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM pay_config_version v JOIN ps_activation a USING(club_id,config_version,channel)
            JOIN pcf_activation_review r ON r.decision_id=a.pcf_web_id
            WHERE v.club_id=2 AND v.config_version=2 AND v.state='ACTIVE' AND v.is_verified=1
              AND r.outcome='SANDBOX_ACTIVE' AND r.observation_serial=4 AND r.checker=v.reviewer_id
              AND r.maker=v.operator_id AND r.maker<>r.checker AND a.pcf_direct_id IS NULL
            """));
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_decision WHERE operation='ACTIVATE'"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=2 AND config_version=2"));
        assertEquals(1,db.update("UPDATE plat_web_admin SET enabled=0 WHERE actor=?",maker.actor()));
        api.post(checker.token(),path,body,idem,40302);
    }

    @Test void independentActivationCannotRerouteAnOldQueryOrRefund() throws Exception {
        var buyer=login("4893512").at(2);
        var owner=login("3902785").merchant(2);
        var manager=login("5371692").merchant(2);
        long old=paid(buyer);
        var before=post(buyer,ORDERS,ITEM).path("orderId").asLong();
        var maker=lab.operator();var checker=lab.operator();
        var draft=issue(maker,"PAY_DRAFT",2);
        call(owner,"POST",CONFIG,Map.of(),key(),40302);
        lab.call(new Grant(draft.path().replace("/2/","/3/"),draft.token(),draft.idem()),40302);
        assertEquals(lab.call(draft,200),lab.call(draft,200));
        assertThrows(DataAccessException.class,()->db.update("""
            UPDATE pay_config_version SET state='ACTIVE',is_verified=1,reviewer_id=? WHERE club_id=2 AND config_version=2
            """,checker.id()));
        assertThrows(DataAccessException.class,()->db.update("UPDATE pay_config_version SET app_ref='changed' WHERE club_id=2 AND config_version=2"));
        lab.call(issue(maker,"ACTIVATE",2),40302);
        var activation=issue(checker,"ACTIVATE",2);
        lab.call(activation,40907); // a buyer still has a current WAIT_PAY contract
        db.update("UPDATE trd_order SET created_at=UTC_TIMESTAMP(3)-INTERVAL 16 MINUTE WHERE order_id=?",before);
        timeouts.cancelDue(2);
        lab.call(activation,40203); // no provider attestation yet
        signed(2,1,1,900,0,900,true);
        lab.call(activation,40203); // signed for another tenant
        assertEquals(1,db.number("SELECT config_version FROM pay_config_version WHERE club_id=2 AND state='ACTIVE'"));
        signed(2,2,1,900,0,900,false);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var a=pool.submit(()->lab.call(activation,200));
            var b=pool.submit(()->lab.call(activation,200));
            assertEquals(a.get(12,TimeUnit.SECONDS),b.get(12,TimeUnit.SECONDS));
        }
        assertEquals(2,db.number("SELECT COUNT(*) FROM gov_decision WHERE club_id=2 AND target_id=2"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM pay_config_version WHERE club_id=2 AND config_version=1 AND state='RETIRED'"));
        assertThrows(DataAccessException.class,()->db.update("""
            UPDATE pay_config_version SET state='RETIRED',evidence_ref='mutated' WHERE club_id=2 AND config_version=2
            """));
        lab.call(grant(checker,"ACTIVATE",2,"PREVIEW"),40907);
        call(buyer,"POST","/api/v1/pay/prepay",Map.of("orderId",before),key(),40907);
        var quote=post(buyer,ORDERS+"/quote",ITEM);
        assertFalse(quote.has("receiver"));
        assertEquals(2,quote.path("configVersion").asLong());
        long current=paid(buyer);
        assertEquals(1,db.number("SELECT COUNT(*) FROM fin_action WHERE order_id=? AND kind='PAY' AND receiver_ref=? AND config_version=2",
            current,TERMS.get("receiver")));
        var status=get(owner,CHANNELS);
        assertEquals("****3499",status.path("maskedReceiver").asText());
        assertFalse(status.toString().contains(TERMS.get("receiver")));
        assertFalse(status.toString().contains(TERMS.get("credential")));
        call(manager,"GET",CHANNELS,null,null,40302);
        signed(2,3,0,900,0,900,false);
        lab.call(issue(checker,"PS_CHECK",Db.id()),200);
        call(buyer,"POST",ORDERS,ITEM,key(),40203);
        assertEquals("PAID_CONFIRMED",get(buyer,ORDERS+"/"+old+"/pay-attempt").path("attemptState").asText());
        long refund=post(buyer,ORDERS+"/"+old+"/refunds",Map.of("amountCents",1990,"reason","原路退")).path("refundId").asLong();
        String path="/merchant-api/v1/refunds/"+refund;
        post(owner,path+"/cs-review",Map.of("approve",true));
        post(manager,path+"/approve-online",Map.of("approve",true));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM fin_action WHERE club_id=2 AND order_id=? AND kind='CUSTOMER_REFUND'
              AND state='SUCCESS' AND config_version=1 AND receiver_ref='LOCAL-2'
            """,old));
    }

    @Test void affiliationAndRevocationAreRecheckedWhileApproving() throws Exception {
        var maker=lab.operator();var checker=lab.operator();
        var prepare=issue(maker,"PAY_DRAFT",2);
        lab.call(prepare,200);
        signed(2,1,1,900,0,900,false);
        var activation=issue(checker,"ACTIVATE",2);
        db.update("""
            INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname)
            VALUES(2,?,'','关联方')
            """,maker.id());
        lab.call(activation,40302);
        db.update("UPDATE gov_grant SET revoked_at=UTC_TIMESTAMP(3) WHERE token_digest=UNHEX(SHA2(?,256))",prepare.token());
        lab.call(activation,40302);
        assertEquals(0,db.number("SELECT COUNT(*) FROM ps_activation"));
        assertEquals(1,db.number("SELECT config_version FROM pay_config_version WHERE club_id=2 AND state='ACTIVE'"));
    }

    @Test void quarterHourPollingGuardsExpiryInvalidLimitsStaleProofAndRecovery() throws Exception {
        var buyer=login("4893512").at(2);
        var owner=login("3902785").merchant(2);
        var job=new WechatPsHealthAndExpireJob(db,health,true);
        assertEquals("0 */15 * * * *",WechatPsHealthAndExpireJob.class.getDeclaredMethod("poll")
            .getAnnotation(Scheduled.class).cron());
        disabledJob.poll();
        assertEquals(0,db.number("SELECT COUNT(*) FROM ps_risk_alert"));
        db.update("UPDATE club_payment_sub_merchant SET last_ps_check_at=UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE WHERE club_id=2");
        call(buyer,"POST",ORDERS,ITEM,key(),40203);
        job.poll();
        assertEquals("NO_PROOF",get(owner,CHANNELS).path("reason").asText());
        signed(1,1,1,600,0,900,false);
        job.poll();
        long order=post(buyer,ORDERS,ITEM).path("orderId").asLong();
        signed(1,2,1,599,0,900,false);
        assertEquals("CHECK_PENDING",get(owner,CHANNELS).path("reason").asText());
        call(buyer,"POST","/api/v1/pay/prepay",Map.of("orderId",order),key(),40203);
        job.poll();
        assertEquals("BELOW_FEE",get(owner,CHANNELS).path("reason").asText());
        signed(1,3,1,10001,0,900,false);
        job.poll();
        assertEquals("INVALID_RATE",get(owner,CHANNELS).path("reason").asText());
        signed(1,4,0,1000,0,900,false);
        job.poll();
        assertEquals("DISABLED",get(owner,CHANNELS).path("reason").asText());
        signed(1,5,1,1000,180,900,false);
        job.poll();
        assertEquals("STALE_PROOF",get(owner,CHANNELS).path("reason").asText());
        signed(1,6,1,1000,0,-1,false);
        job.poll();
        assertEquals("EXPIRED",get(owner,CHANNELS).path("reason").asText());
        signed(1,7,1,1000,0,900,true);
        job.poll();
        assertEquals("INVALID_PROOF",get(owner,CHANNELS).path("reason").asText());
        call(buyer,"POST",ORDERS+"/quote",ITEM,key(),40203);
        assertEquals(2,db.number("SELECT COUNT(*) FROM ps_risk_alert WHERE club_id=2 AND category='AUTHORIZATION'"));
        signed(1,8,1,1000,-3600,900,false);
        job.poll();
        assertEquals(8,db.number("SELECT ps_serial FROM club_payment_sub_merchant WHERE club_id=2"));
        assertEquals("STALE_PROOF",get(owner,CHANNELS).path("reason").asText());
        signed(1,9,1,1000,0,900,false);
        job.poll();
        assertEquals("HEALTHY",get(owner,CHANNELS).path("reason").asText());
        assertTrue(post(buyer,ORDERS,ITEM).path("orderId").asLong()>0);
        assertEquals(0,db.number("SELECT COUNT(*) FROM ps_risk_alert WHERE club_id=1"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM lab_ps_observation WHERE club_id=2 AND serial_no=8"));
    }

    @Test void nearTwentyFiveDayHoldAlertsOwnerAndPlatformIndependentlyOfAuthorization() throws Exception {
        var buyer=login("4893512").at(2);
        var owner=login("3902785").merchant(2);
        long order=paid(buyer);
        db.update("UPDATE trd_order SET paid_at=UTC_TIMESTAMP(3)-INTERVAL 25 DAY+INTERVAL 10 MINUTE WHERE order_id=?",order);
        signed(1,1,1,800,0,900,false);
        health.inspect(2);
        health.inspect(2);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM ps_risk_alert WHERE club_id=2 AND target_id=? AND owner_user_id=102 AND category='AGING_HOLD'
            """,order));
        var signal=get(owner,CHANNELS);
        assertEquals("HEALTHY",signal.path("reason").asText());
        assertEquals(order,signal.at("/agingOrders/0/orderId").asLong());
        var platform=lab.call(grant(lab.operator(),"PS_CHECK",Db.id(),"PREVIEW"),200);
        assertEquals(order,platform.at("/details/agingOrders/0/orderId").asLong());
        assertTrue(post(buyer,ORDERS,ITEM).path("orderId").asLong()>0);
    }
}

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class PaymentPinnedProfileTest extends WeChatPaySuite {
    @DynamicPropertySource static void configLab(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    @Autowired org.springframework.transaction.PlatformTransactionManager manager;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;

    @Test void localRotationCannotOrphanTheSignedRouteOrInvalidateEarlierReconciliation() throws Exception {
        var day=new WeChatDayFixture(this,manager,settlement);
        day.complete();
        assertEquals("PASS",audit.inspect(2,day.day()).result());
        var admin=new GovernanceFixture(this);
        var operator=admin.operator();
        var claims=new HashMap<>(PaymentGovernanceTest.TERMS);
        claims.putAll(Map.of("operation","PAY_DRAFT","target",Long.toString(version+1),"club","2","snapshot","PREVIEW"));
        var token=GovernanceFixture.sign("operator",operator.sub(),claims);
        db.update("""
            INSERT INTO gov_grant(token_digest,actor,club_id,operation,target_id,expires_at)
            VALUES(UNHEX(SHA2(?,256)),?,2,'PAY_DRAFT',?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,token,operator.id(),version+1);
        admin.call(new Grant("/platform-api/v1/clubs/2/payment-config-versions",token,null),40907);
        assertEquals(version,db.number("SELECT config_version FROM pay_config_version WHERE club_id=2 AND state='ACTIVE'"));
        assertEquals("PASS",audit.inspect(2,day.day()).result());
    }
}

// Deliberately no GovernanceLab provider: a documentary review alone must never
// switch the receiver, add an observation or enable live sales.
class PlatformPaymentNoAuthorityTest extends HttpSuite {
    @DynamicPropertySource static void noLab(DynamicPropertyRegistry r) {
        r.add("delta.governance.enabled",()->"false");
    }
    static Object proposal(PlatformAdminFixture.Account maker,long previous) {
        var t=PaymentGovernanceTest.TERMS;
        return Map.of("previousVersion",Long.toString(previous),"receiver",t.get("receiver"),"app",t.get("app"),
            "evidence",t.get("evidence"),"currentPassword",maker.password());
    }
    static Object vote(PlatformAdminFixture.Account actor,String scope,String action) {
        return Map.of("terms",Map.of("action",action,"scopeDigest",scope,"reason","已核对收款版本与申请"),
            "currentPassword",actor.password());
    }

    @Test void documentaryApprovalIsTerminalAndNeverAuthorizesAReceiver() throws Exception {
        var fx=new PlatformAdminFixture(this);
        var root=fx.first();
        var maker=fx.accredit(fx.delegate(root,"FINANCE_MAKER"));
        var checker=fx.accredit(fx.delegate(root,"FINANCE_CHECKER"));
        var api=new FinanceWeb(this);
        String queue="/finance/payments/2",draft="/lifecycle/clubs/2/payments";
        db.update("UPDATE club_tenant SET wechat_pay_enabled=0 WHERE club_id=2");
        api.post(maker.token(),draft,proposal(maker,1),key(),200);
        var inbox=api.get(checker.token(),queue,200);
        assertFalse(inbox.required("sandbox").booleanValue());
        String digest=inbox.at("/items/0/scopeDigest").asText(),path=queue+"/2/review";
        api.post(checker.token(),path,vote(checker,digest,"SANDBOX_ACTIVE"),key(),40203);
        var review=vote(checker,digest,"REVIEWED_INACTIVE");
        assertEquals("REVIEWED_INACTIVE",api.post(checker.token(),path,review,key(),200).path("state").asText());
        assertEquals("REVIEWED_INACTIVE",api.get(checker.token(),queue,200).at("/items/0/state").asText());
        api.post(checker.token(),path,vote(checker,digest,"SANDBOX_ACTIVE"),key(),40907);
        assertThrows(DataAccessException.class,()->db.update("""
            UPDATE pay_config_version SET reviewer_id=?,is_verified=1,state='ACTIVE' WHERE club_id=2 AND config_version=2
            """,checker.actor()));
        assertThrows(DataAccessException.class,()->db.update("""
            INSERT INTO ps_activation(receiver_ref,club_id,config_version,decision_id,pcf_web)
            SELECT ?,club_id,config_version,decision_id,1 FROM pcf_activation_review WHERE club_id=2 AND config_version=2
            """,PaymentGovernanceTest.TERMS.get("receiver")));
        api.post(maker.token(),draft,proposal(maker,2),key(),200);
        var newer=api.get(checker.token(),queue,200);
        String next=newer.at("/items/0/scopeDigest").asText();
        assertNotEquals(digest,next);
        db.update("UPDATE club_tenant SET custom_fee_rate_bps=599 WHERE club_id=2");
        api.post(checker.token(),queue+"/3/review",vote(checker,next,"REVIEWED_INACTIVE"),key(),40907);
        api.post(checker.token(),queue+"/3/review",vote(checker,next,"REJECTED"),key(),200);
        assertEquals(1,db.number("SELECT COUNT(*) FROM pay_config_version WHERE club_id=2 AND config_version=3 AND state='REJECTED'"));
        assertEquals(1,db.number("SELECT config_version FROM pay_config_version WHERE club_id=2 AND state='ACTIVE'"));
        assertEquals(0,db.number("SELECT wechat_pay_enabled FROM club_tenant WHERE club_id=2"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM ps_activation WHERE club_id=2"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM lab_ps_observation WHERE club_id=2"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM pcf_activation_review WHERE club_id=2"));

        // Historical fixture: the immutable review window cannot be extended by a new request key.
        assertTrue(db.isolated(false));
        String old=sha(key());
        db.update("""
            INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,
                credential_ref,evidence_ref,operator_id)
            SELECT club_id,channel,4,receiver_ref,app_ref,'kms://wechat/club-2-v4',evidence_ref,operator_id
            FROM pay_config_version WHERE club_id=2 AND config_version=3
            """);
        db.update("""
            INSERT INTO plat_lc_payment_draft(club_id,config_version,maker,maker_revision,scope_digest,created_at)
            VALUES(2,4,?,?,UNHEX(?),UTC_TIMESTAMP(3)-INTERVAL 25 HOUR)
            """,maker.actor(),maker.revision(),old);
        assertEquals("EXPIRED",api.get(checker.token(),queue,200).at("/items/0/state").asText());
        api.post(checker.token(),queue+"/4/review",vote(checker,old,"REJECTED"),key(),40907);
        assertEquals(0,db.number("SELECT COUNT(*) FROM pcf_activation_review WHERE club_id=2 AND config_version=4"));
    }
}
