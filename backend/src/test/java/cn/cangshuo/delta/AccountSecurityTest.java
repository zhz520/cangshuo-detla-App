package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

@Import(AccountSecurityTest.Inbox.class)
class AccountSecurityTest extends HttpSuite {
    private static final String AUTH="/api/v1/auth/",ACCOUNT="/api/v1/account/";
    private static final String PHONE="19900000001";
    private static final String RANDOM_KEY=key().replace("-","")+key().replace("-","");
    @DynamicPropertySource static void accountKey(DynamicPropertyRegistry r) {
        r.add("delta.account-key",()->RANDOM_KEY);
    }
    @TestConfiguration
    static class Inbox {
        volatile String answer,code;
        @Bean @Primary SmsGateway smsStub() {
            return new SmsGateway(){
                public String send(String id,String phone,String purpose,String otp) { code=otp; return id; }
                public Result query(String id,String phone,String purpose,String biz,String day) { return Result.DELIVERED; }
            };
        }
        @Bean @Primary ChallengeRenderer renderStub() {
            return new ChallengeRenderer(){
                @Override String png(String digits) { answer=digits; return super.png(digits); }
            };
        }
    }
    @Autowired Inbox inbox;
    @Autowired AccountSecrets secrets;

    Map<String,String> challenge(String phone,String purpose) {
        var image=get(GUEST,AUTH+"challenge");
        assertTrue(image.path("imageBase64").asText().length()>100);
        return Map.of("phone",phone,"purpose",purpose,"challengeId",image.path("challengeId").asText(),
            "answer",inbox.answer);
    }
    String issue(String phone,String purpose) {
        var body=challenge(phone,purpose);
        var result=post(GUEST,AUTH+"sms-code",body);
        assertEquals(60,result.path("retryAfter").asInt());
        assertFalse(result.has("code"));
        call(GUEST,"POST",AUTH+"sms-code",body,key(),40000);
        return inbox.code;
    }
    private User user(JsonNode result) { return new User(result.path("accessToken").asText(),1,"PLAYER_MODE"); }

    @Test void smsIsPurposeBoundOneTimeRateLimitedAndResetRevokesEveryDevice() {
        String otp=issue(PHONE,"LOGIN");
        call(GUEST,"POST",AUTH+"sms-code",challenge(PHONE,"LOGIN"),key(),42900);
        var login=Map.of("phone",PHONE,"code",otp,"deviceName","Android A");
        call(GUEST,"POST",AUTH+"reset-password",Map.of("phone",PHONE,"code",otp,"newPassword",key()),key(),40100);
        var first=post(GUEST,AUTH+"sms-login",login);
        String shortId=first.path("bossShortId").asText();
        assertTrue(shortId.matches("[0-9]{7,8}"));
        assertTrue(first.path("clubs").isEmpty());
        assertEquals(1,first.path("officialExperienceClubId").asInt());
        call(GUEST,"POST",AUTH+"sms-login",login,key(),40100);
        var me=user(first);
        assertEquals("199****0001",get(me,ACCOUNT+"security").path("phone").asText());
        var hash=secrets.phoneHash(PHONE);
        assertNotEquals(PHONE,db.one("SELECT phone_cipher FROM usr_account WHERE phone_hash=?",hash).get("phone_cipher"));
        db.update("UPDATE auth_rate_bucket SET last_at=UTC_TIMESTAMP(3)-INTERVAL 61 SECOND WHERE bucket_id=?",
            secrets.mac("rate","recipient:"+hash));
        String password=key();
        post(GUEST,AUTH+"reset-password",Map.of("phone",PHONE,"code",issue(PHONE,"RESET"),"newPassword",password));
        call(me,"GET",ACCOUNT+"security",null,null,40100);
        var credentials=Map.of("bossShortId",shortId,"password",password);
        var a=user(post(GUEST,AUTH+"password-login",credentials));
        var b=user(post(GUEST,AUTH+"password-login",credentials));
        var sessions=get(a,ACCOUNT+"security").path("devices");
        assertEquals(3,sessions.size());
        String target=sessions.get(1).path("sessionId").asText();
        call(login("7281946"),"POST",ACCOUNT+"devices/"+target+"/revoke",Map.of(),key(),40400);
        post(a,ACCOUNT+"devices/"+target+"/revoke",Map.of());
        call(b,"GET",ACCOUNT+"security",null,null,40100);
        post(a,ACCOUNT+"password",Map.of("oldPassword",password,"newPassword",key()));
        call(a,"GET",ACCOUNT+"security",null,null,40100);
        call(GUEST,"POST",AUTH+"password-login",credentials,key(),40100);
    }

    @Test void wrongAnswersAndExpiredCodesCannotBeReused() {
        String phone="19900000002";
        var valid=challenge(phone,"LOGIN");
        var wrong=new HashMap<>(valid);
        wrong.put("answer","00000");
        call(GUEST,"POST",AUTH+"sms-code",wrong,key(),40000);
        call(GUEST,"POST",AUTH+"sms-code",valid,key(),40000);
        String otp=issue(phone,"LOGIN");
        for(int i=0;i<5;i++) call(GUEST,"POST",AUTH+"sms-login",
            Map.of("phone",phone,"code","000000".equals(otp)?"123456":"000000"),key(),40100);
        call(GUEST,"POST",AUTH+"sms-login",Map.of("phone",phone,"code",otp),key(),40100);
        String other="19900000003";
        var code=issue(other,"LOGIN");
        db.update("UPDATE auth_sms_code SET expires_at=UTC_TIMESTAMP(3) WHERE phone_hash=?",secrets.phoneHash(other));
        call(GUEST,"POST",AUTH+"sms-login",Map.of("phone",other,"code",code),key(),40100);
    }

    @Test void cancellationRechecksFormerClubsBlocksWritesAndOnlyApplicantCanWithdraw() throws Exception {
        long uid=Db.id();
        String id="91"+new java.security.SecureRandom().nextInt(100000,1000000);
        db.update("INSERT INTO usr_account(user_id,boss_short_id,password_hash) SELECT ?,?,password_hash FROM usr_account WHERE user_id=101",uid,id);
        var me=login(id);
        assertTrue(get(me,ACCOUNT+"delete-check").path("canApply").asBoolean());
        db.update("""
            INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname,member_status)
            VALUES(3,?,'test','test','LEFT')
            """,uid);
        db.update("INSERT INTO club_customer_prepaid_wallet(club_id,user_id,balance_cents) VALUES(3,?,1)",uid);
        var body=Map.of("password",LocalMysql.PASSWORD);
        call(me,"POST",ACCOUNT+"delete-request",body,key(),40906);
        assertTrue(get(me,ACCOUNT+"delete-check").path("blockers").toString().contains("wallet"));
        db.update("UPDATE club_customer_prepaid_wallet SET balance_cents=0 WHERE user_id=?",uid);
        String idem=key();
        var one=CompletableFuture.supplyAsync(()->call(me,"POST",ACCOUNT+"delete-request",body,idem,200));
        var two=call(me,"POST",ACCOUNT+"delete-request",body,idem,200);
        assertEquals(one.get(10,TimeUnit.SECONDS).path("requestId"),two.path("requestId"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_delete_request WHERE pending_user_id=?",uid));
        call(me,"DELETE","/api/v1/cart/1",null,key(),40907);
        var target=Map.of("requestId",two.path("requestId").asLong());
        call(login("7281946"),"POST",ACCOUNT+"delete-request/withdraw",target,key(),40907);
        post(me,ACCOUNT+"delete-request/withdraw",target);
        assertTrue(get(me,ACCOUNT+"delete-check").path("canApply").asBoolean());
        call(me,"DELETE","/api/v1/cart/1",null,key(),200);
        String feedbackKey=key();
        var feedback=Map.of("category","功能建议","content","测试建议","contact","test");
        var result=call(me,"POST","/api/v1/feedback",feedback,feedbackKey,200);
        assertEquals(result,call(me,"POST","/api/v1/feedback",feedback,feedbackKey,200));
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_feedback WHERE user_id=?",uid));
        post(me,ACCOUNT+"logout",Map.of());
        call(me,"GET",ACCOUNT+"security",null,null,40100);
    }

    @Test void frozenProfileBlocksAndManualPaymentRequiresAVoucher() {
        long uid=Db.id(), player=Db.id(), withdrawal=Db.id();
        String id="92"+new java.security.SecureRandom().nextInt(100000,1000000);
        db.update("INSERT INTO usr_account(user_id,boss_short_id,password_hash) SELECT ?,?,password_hash FROM usr_account WHERE user_id=101",uid,id);
        db.update("""
            INSERT INTO club_player_profile(player_profile_id,club_id,user_id,stage_nickname,avatar_media_id,game,price_cents,audit_status)
            VALUES(?,2,?,'账号预检',21,'测试',100,'FROZEN')
            """,player,uid);
        var me=login(id);
        assertTrue(get(me,ACCOUNT+"delete-check").path("blockers").toString().contains("playerRole"));
        db.update("UPDATE club_player_profile SET audit_status='REJECTED' WHERE player_profile_id=?",player);
        db.update("""
            INSERT INTO fin_player_withdraw(withdraw_id,club_id,withdraw_no,player_profile_id,player_user_id,apply_amount_cents,
                payee_channel,payee_real_name_cipher,payee_account_cipher,payout_method,withdraw_status)
            VALUES(?,2,?,?,?,1,'TEST','test','test','MANUAL','MANUAL_PAID')
            """,withdrawal,Long.toString(withdrawal),player,uid);
        assertTrue(get(me,ACCOUNT+"delete-check").path("blockers").toString().contains("withdrawal"));
        db.update("UPDATE fin_player_withdraw SET manual_voucher_private_key='test-only' WHERE withdraw_id=?",withdrawal);
        assertTrue(get(me,ACCOUNT+"delete-check").path("canApply").asBoolean());
    }

    @Test void maintenanceKeepsOrderQueriesOpenAndBlocksMutations() {
        var me=login("7281946");
        db.update("UPDATE plat_system_config SET config_value='1' WHERE config_key='maintenance_enabled'");
        try {
            var config=get(me,"/api/v1/bootstrap");
            assertTrue(config.path("maintenance").path("enabled").asBoolean());
            assertTrue(config.path("version").path("latestCode").asInt()>0);
            get(me,"/api/v1/demo/orders");
            call(me,"DELETE","/api/v1/cart/1",null,key(),50300);
        } finally { db.update("UPDATE plat_system_config SET config_value='0' WHERE config_key='maintenance_enabled'"); }
    }
}
