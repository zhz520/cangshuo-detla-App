package cn.cangshuo.delta;

import java.util.*;
import java.util.concurrent.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

@TestPropertySource(properties="delta.jobs.enabled=false")
class MerchantIntakeTest extends HttpSuite {
    @Autowired ApplicationContext context;
    static void runRegisteredCleanup(ApplicationContext context) {
        assertTrue(context.getBeansOfType(ClubJobs.class).isEmpty());
        var bean=context.getBean(MerchantIntakeExpiry.class);
        var scheduled=context.getBean(ScheduledAnnotationBeanPostProcessor.class);
        // Spring 6.2 将 ScheduledMethodRunnable 包在 OutcomeTrackingRunnable 内，描述保留目标方法全名。
        var callback=scheduled.getScheduledTasks().stream().map(task->task.getTask().getRunnable())
            .filter(task->task.toString().equals(bean.getClass().getName()+".purge"))
            .findFirst().orElseThrow(()->new AssertionError("missing intake privacy cleanup callback"));
        callback.run();
    }
    private static final String SWITCH="/merchant-api/v1/promoter/store-entry-switch";
    private static final String ENTRY="/api/v1/club/merchant-entry";
    private static final String SUBMIT="/api/v1/club/merchant-intake";
    private static final String CURRENT="/api/v1/account/merchant-intake";
    private static final String KEY=key().replace("-","")+key().replace("-","");
    @DynamicPropertySource static void accountKey(DynamicPropertyRegistry registry) {
        registry.add("delta.account-key",()->KEY);
    }

    private Map<String,Object> form(User applicant,boolean delegate) {
        var docs=get(applicant,"/api/v1/merchant-agreements");
        var result=new HashMap<String,Object>();
        result.put("companyName","云帆技术服务测试");result.put("settlementName","云帆技术服务测试");
        result.put("clubName","测试店");result.put("licenseType","ENTERPRISE");
        result.put("creditCode","9"+"1".repeat(17));result.put("consent",true);
        result.put("declaredDelegate",delegate);result.put("serviceSha256",docs.at("/0/sha256").asText());
        if(delegate)result.put("mandateSha256",docs.at("/1/sha256").asText());
        return result;
    }
    private void pending(JsonNode row) {
        assertEquals("PENDING_IDENTITY",row.path("state").asText());
        assertFalse(row.has("companyName") || row.has("subject_cipher") || row.has("request_mac") ||
            row.has("promoCode") || row.has("creditCode") || row.has("signed"));
    }

    @Test void ownerOnlyCertifiedEntryAndPrivateRevocableApplication() throws Exception {
        var merchant=login("3902785").merchant(2);
        var op=login("5371692").merchant(2);
        var member=login("4893512").at(2);
        var outsider=login("7539264").at(3);
        var on=Map.of("showPromoterJoinInMine",true);
        var off=Map.of("showPromoterJoinInMine",false);
        call(GUEST,"GET",CURRENT,null,null,40100);
        call(GUEST.at(2),"GET",ENTRY,null,null,40100);
        call(outsider.at(2),"GET",ENTRY,null,null,40301);
        call(merchant,"PUT",SWITCH,on,key(),40302);
        assertFalse(get(member,ENTRY).path("showPromoterJoinInMine").asBoolean());
        var request=form(member,true);
        call(member,"POST",SUBMIT,request,key(),40302);
        db.update("""
            INSERT INTO plat_promoter(promoter_id,user_id,linked_club_id,entity_type,entity_name,tax_id_or_idcard_hash,
                level_id,promo_code_display,promo_code_norm,promoter_status)
            VALUES(918,102,2,'ENTERPRISE','潮汐测试',SHA2('TEST02',256),1,'招A18','招A18','ACTIVE')
            """);
        call(merchant,"PUT",SWITCH,on,key(),40302);
        db.update("UPDATE plat_promoter SET esign_promoter_contract_id='test-fixture' WHERE promoter_id=918");
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,202,303)");
        // 相同权限集也不能替店主开放入口。
        call(op,"PUT",SWITCH,on,key(),40302);
        call(merchant,"PUT",SWITCH,Map.of("showPromoterJoinInMine",1),key(),40000);
        call(merchant,"PUT",SWITCH,Map.of("showPromoterJoinInMine","true"),key(),40000);
        String switchKey=key();
        call(merchant,"PUT",SWITCH,on,switchKey,200);
        call(merchant,"PUT",SWITCH,on,switchKey,200);
        call(merchant,"PUT",SWITCH,off,switchKey,40900);
        db.update("UPDATE plat_promoter SET tax_id_or_idcard_hash=SHA2('OLD-ID',256) WHERE promoter_id=918");
        assertFalse(get(member,ENTRY).path("showPromoterJoinInMine").asBoolean());
        call(merchant,"PUT",SWITCH,on,key(),40302);
        db.update("UPDATE plat_promoter SET tax_id_or_idcard_hash=SHA2('TEST02',256) WHERE promoter_id=918");
        assertEquals("招A18",get(member,ENTRY).path("code").asText());
        assertEquals("",get(outsider,ENTRY).path("code").asText());
        assertFalse(get(merchant.at(2),ENTRY).path("showPromoterJoinInMine").asBoolean());
        request.put("promoCode","招a18");
        call(merchant.at(2),"POST",SUBMIT,request,key(),40904);
        call(outsider,"POST",SUBMIT,request,key(),40400);
        var self=new HashMap<>(request);
        self.put("companyName","潮汐测试");self.put("settlementName","潮汐测试");
        call(member,"POST",SUBMIT,self,key(),40904);
        db.update("UPDATE plat_promoter SET promoter_status='SUSPENDED' WHERE promoter_id=918");
        assertFalse(get(member,ENTRY).path("showPromoterJoinInMine").asBoolean());
        call(member,"POST",SUBMIT,request,key(),40400);
        db.update("UPDATE plat_promoter SET promoter_status='ACTIVE' WHERE promoter_id=918");
        String requestKey=key();
        var a=CompletableFuture.supplyAsync(()->call(member,"POST",SUBMIT,request,requestKey,200));
        var b=CompletableFuture.supplyAsync(()->call(member,"POST",SUBMIT,request,requestKey,200));
        var receipt=a.get(15,TimeUnit.SECONDS); pending(receipt);
        assertEquals(receipt,b.get(15,TimeUnit.SECONDS));
        pending(get(member,CURRENT));
        assertEquals("NONE",get(merchant.at(2),CURRENT).path("state").asText());
        assertTrue(get(member,"/api/v1/account/delete-check").path("blockers").toString().contains("relatedBusiness"));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_merchant_intake WHERE pending_user_id=107 AND source_club_id=2
            AND promoter_id=918 AND subject_cipher NOT LIKE '%云帆%' AND mandate_sha256 IS NOT NULL
            """));
        assertEquals(3,db.number("SELECT COUNT(*) FROM club_tenant"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM club_staff WHERE user_id=107"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM api_idempotency WHERE request_key=?",requestKey));
        call(member,"POST",SUBMIT,request,key(),40907);
        request.put("clubName","改名重放");
        call(member,"POST",SUBMIT,request,requestKey,40900);
        call(merchant,"PUT",SWITCH,off,key(),200);
        assertEquals("",get(member,ENTRY).path("code").asText());
        assertTrue(get(member,ENTRY).path("pending").asBoolean());
        String withdraw=CURRENT+"/"+receipt.path("applicationId").asText()+"/withdraw";
        call(op.at(2),"POST",withdraw,Map.of(),key(),40400);
        String wk=key();
        call(member.at(0),"POST",withdraw,Map.of(),wk,200);
        call(member.at(0),"POST",withdraw,Map.of(),wk,200);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_merchant_intake WHERE user_id=107 AND state='WITHDRAWN'
                AND subject_cipher IS NULL AND source_club_id IS NULL AND promoter_id IS NULL
            """));
        assertFalse(get(member,ENTRY).path("pending").asBoolean());
        call(member,"POST",SUBMIT,request,key(),40400);
    }

    @Test void formIsNotSignatureAndExpiryScrubsUnverifiedData() {
        var owner=login("3902785").at(2);
        assertTrue(get(owner,CURRENT).path("available").asBoolean());
        var draft=form(owner,true);
        call(login("8629041").at(1),"POST",SUBMIT,draft,key(),40319);
        call(login("7281946").at(1),"POST",SUBMIT,draft,key(),40318);
        call(owner,"POST",SUBMIT,draft,null,40002);
        draft.put("consent",1);
        call(owner,"POST",SUBMIT,draft,key(),40000);
        draft.put("consent",true);
        draft.put("declaredDelegate",-1);
        call(owner,"POST",SUBMIT,draft,key(),40000);
        draft.put("declaredDelegate",true);
        draft.put("signed",true);
        call(owner,"POST",SUBMIT,draft,key(),40000);
        draft.remove("signed");
        draft.remove("mandateSha256");
        call(owner,"POST",SUBMIT,draft,key(),40000);
        draft.put("mandateSha256","f".repeat(64));
        call(owner,"POST",SUBMIT,draft,key(),40907);
        var direct=form(owner,false);
        direct.put("settlementName","其他主体");
        call(owner,"POST",SUBMIT,direct,key(),40000);
        direct.put("settlementName",direct.get("companyName"));
        direct.put("consent",false);
        call(owner,"POST",SUBMIT,direct,key(),40000);
        direct.put("consent",true);
        String k=key();
        pending(call(owner,"POST",SUBMIT,direct,k,200));
        db.update("""
            UPDATE usr_merchant_intake SET submitted_at=UTC_TIMESTAMP(3)-INTERVAL 2 DAY,
                expires_at=UTC_TIMESTAMP(3)-INTERVAL 1 DAY WHERE pending_user_id=102
            """);
        runRegisteredCleanup(context);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_merchant_intake WHERE user_id=102 AND subject_cipher IS NULL
                AND state='EXPIRED' AND pending_user_id IS NULL
            """));
        assertEquals("EXPIRED",call(owner,"POST",SUBMIT,direct,k,200).path("state").asText());
        assertEquals("NONE",get(owner,CURRENT).path("state").asText());
    }
}

class MerchantIntakeNoKeyTest extends HttpSuite {
    @DynamicPropertySource static void noKey(DynamicPropertyRegistry registry) {
        registry.add("delta.account-key",()->"");
    }
    @Test void missingEncryptionKeyCannotCollectApplicantData() {
        var owner=login("3902785").at(2);
        assertFalse(get(owner,"/api/v1/account/merchant-intake").path("available").asBoolean());
        var docs=get(owner,"/api/v1/merchant-agreements");
        call(owner,"POST","/api/v1/club/merchant-intake",Map.of(
            "clubName","测试店","companyName","本地测试企业","settlementName","本地测试企业",
            "licenseType","ENTERPRISE","creditCode","9"+"1".repeat(17),"consent",true,
            "declaredDelegate",false,"serviceSha256",docs.at("/0/sha256").asText()),key(),50300);
        assertEquals(0,db.number("SELECT COUNT(*) FROM usr_merchant_intake"));
    }
}

@TestPropertySource(properties={"delta.jobs.enabled=false","delta.merchant.intake.enabled=false"})
class MerchantIntakeDisabledTest extends HttpSuite {
    private static final String KEY=key().replace("-","")+key().replace("-","");
    @DynamicPropertySource static void configuredKey(DynamicPropertyRegistry registry) {
        registry.add("delta.account-key",()->KEY);
    }
    @Autowired ApplicationContext context;
    @Autowired AccountSecrets secrets;

    @Test void noImplicitProductionConsentFromJobsOrLooseValues() {
        var env=new MockEnvironment();
        env.setActiveProfiles("prod");
        for(String value:List.of("true","false","1","on")) {
            env.setProperty("delta.jobs.enabled",value);
            assertFalse(MerchantIntakeExpiry.allowNew(env));
        }
        for(String value:List.of("1","on","TRUE","false")) {
            env.setProperty("delta.merchant.intake.enabled",value);
            assertFalse(MerchantIntakeExpiry.allowNew(env));
        }
        env.setProperty("delta.merchant.intake.enabled","true");
        assertTrue(MerchantIntakeExpiry.allowNew(env));
        env.setActiveProfiles("local","prod");
        assertFalse(MerchantIntakeExpiry.allowNew(env));
    }

    private void expired(long id) {
        db.update("""
            INSERT INTO usr_merchant_intake(application_id,user_id,request_key,request_mac,subject_cipher,
              declared_delegate,service_sha256,submitted_at,expires_at)
            VALUES(?,102,?,UNHEX(SHA2('request',256)),?,0,UNHEX(SHA2('service',256)),
              UTC_TIMESTAMP(3)-INTERVAL 2 DAY,UTC_TIMESTAMP(3)-INTERVAL 1 DAY)
            """,id,key(),secrets.encrypt("merchant-intake:102:"+id,"测试企业"));
    }

    private void erased(long id) {
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_merchant_intake WHERE application_id=? AND state='EXPIRED'
                AND pending_user_id IS NULL AND subject_cipher IS NULL AND closed_at IS NOT NULL
            """,id));
    }

    @Test void deletionBlocksPendingThenErasesExpiredDataBeforeAccepting() {
        long uid=Db.id();
        String shortId="93"+new java.security.SecureRandom().nextInt(100000,1000000);
        db.update("INSERT INTO usr_account(user_id,boss_short_id,password_hash) SELECT ?,?,password_hash FROM usr_account WHERE user_id=101",uid,shortId);
        var applicant=login(shortId);
        db.update("""
            INSERT INTO usr_merchant_intake(application_id,user_id,request_key,request_mac,subject_cipher,
              declared_delegate,service_sha256,expires_at)
            VALUES(804,?,?,UNHEX(SHA2('request',256)),?,0,UNHEX(SHA2('service',256)),UTC_TIMESTAMP(3)+INTERVAL 1 DAY)
            """,uid,key(),secrets.encrypt("merchant-intake:"+uid+":804","测试企业"));
        var request=Map.of("password",LocalMysql.PASSWORD);
        String path="/api/v1/account/delete-request";
        call(applicant,"POST",path,request,key(),40906);
        db.update("""
            UPDATE usr_merchant_intake SET submitted_at=UTC_TIMESTAMP(3)-INTERVAL 2 DAY,
                expires_at=UTC_TIMESTAMP(3)-INTERVAL 1 DAY WHERE application_id=804
            """);
        call(applicant,"POST",path,request,key(),200);
        erased(804);
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_delete_request WHERE pending_user_id=?",uid));
    }

    @Test void disableRefusesNewButDoesNotAbandonPreviouslyCollectedData() {
        var owner=login("3902785").at(2);
        assertTrue(secrets.configured());
        var current="/api/v1/account/merchant-intake";
        assertFalse(get(owner,current).path("available").asBoolean());
        var docs=get(owner,"/api/v1/merchant-agreements");
        call(owner,"POST","/api/v1/club/merchant-intake",Map.of(
            "clubName","测试店","companyName","本地测试企业","settlementName","本地测试企业",
            "licenseType","ENTERPRISE","creditCode","9"+"1".repeat(17),"consent",true,
            "declaredDelegate",false,"serviceSha256",docs.at("/0/sha256").asText()),key(),50300);
        assertEquals(0,db.number("SELECT COUNT(*) FROM usr_merchant_intake WHERE user_id=102"));
        expired(801);
        MerchantIntakeTest.runRegisteredCleanup(context);
        erased(801);
        expired(802);
        assertEquals("NONE",get(owner,current).path("state").asText());
        erased(802);
        expired(803);
        assertFalse(get(owner,"/api/v1/account/delete-check").path("blockers").toString().contains("relatedBusiness"));
        erased(803);
    }
}
