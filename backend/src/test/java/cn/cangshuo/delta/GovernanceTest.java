package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import static cn.cangshuo.delta.GovernanceFixture.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static org.junit.jupiter.api.Assertions.*;

class GovernanceTest extends HttpSuite {
    @DynamicPropertySource static void configLab(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    private final GovernanceFixture lab=new GovernanceFixture(this);
    private static final String VERIFY="/api/v1/account/verification";
    private static final String APPLY="/merchant-api/v1/club/close-apply";
    private static final String PREVIEW="/merchant-api/v1/club/close-preview";

    @Test void disabledOrMixedProfileCannotStartLab() {
        var builder=new ApplicationContextRunner().withUserConfiguration(GovernanceKeys.class,
            GovernanceIntake.class,PlatformGovernance.class,GovernanceSettlement.class);
        for(String profile:List.of("prod","local,prod","local")) {
            builder.withPropertyValues("spring.profiles.active="+profile,"delta.governance.enabled="+!profile.equals("local"))
                .run(c->{assertNull(c.getStartupFailure());assertTrue(c.getBeansOfType(PlatformGovernance.class).isEmpty());
                    assertTrue(c.getBeansOfType(IdentityProvider.class).isEmpty());});
        }
    }

    private Map<String,String> proof(String issuer,long user,JsonNode pending,String result,String person,String principal) throws Exception {
        return Map.of("proof",sign(issuer,Long.toString(user),Map.of(
            "intent",pending.path("intent").asText(),"document",pending.path("document").asText(),
            "purpose",pending.path("purpose").asText(),"result",result,
            "person",person,"principal",principal,"evidence",sha(key()))));
    }
    @Test void ageRequiresIndependentBoundProofAndCannotPromoteAKnownMinor() throws Exception {
        var account=login("7281946");
        var status=get(account,VERIFY);
        var person=sha(key());
        assertEquals("AGE",status.path("purpose").asText());
        call(account,"POST",VERIFY,proof("identity",102,status,"ADULT",person,person),key(),40302);
        call(account,"POST",VERIFY,proof("signature",101,status,"ADULT",person,person),key(),40100);
        var verified=proof("identity",101,status,"MINOR",person,person);
        String k=key();
        assertEquals("MINOR",call(account,"POST",VERIFY,verified,k,200).path("state").asText());
        call(account,"POST",VERIFY,verified,k,200);
        call(account,"POST",VERIFY,proof("identity",101,status,"ADULT",person,person),key(),40907);
        assertEquals(1,db.number("SELECT COUNT(*) FROM gov_proof WHERE user_id=101"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM gov_proof WHERE user_id=101"));
    }
    private long submit(User owner,boolean delegate) {
        var docs=get(owner,"/api/v1/merchant-agreements");
        var form=new HashMap<String,Object>(Map.of("companyName","核验技术测试","settlementName","核验技术测试",
            "clubName","核验回环店","licenseType","ENTERPRISE","creditCode","9"+"2".repeat(17),
            "consent",true,"declaredDelegate",delegate,"serviceSha256",docs.at("/0/sha256").asText()));
        if(delegate)form.put("mandateSha256",docs.at("/1/sha256").asText());
        return post(owner,"/api/v1/club/merchant-intake",form).path("applicationId").asLong();
    }

    @Test void verifiedDelegateNeedsBothSignaturesIndependentApprovalAndSettledClosure() throws Exception {
        var owner=login("3902785").at(2);
        long id=submit(owner,true);
        String proofPath="/api/v1/account/merchant-intake/"+id+"/verification";
        String person=sha(key()),principal=sha(key());
        var first=lab.operator(); var last=lab.operator();
        var license=get(owner,proofPath);
        call(login("4893512"),"GET",proofPath,null,null,40400);
        assertEquals("LICENSE",license.path("purpose").asText());
        call(owner,"POST",proofPath,proof("identity",102,license,"LICENSE_LIVE",person,person),key(),40302);
        var mandate=post(owner,proofPath,proof("identity",102,license,"LICENSE_LIVE",person,principal));
        assertEquals("MANDATE",mandate.path("purpose").asText());
        lab.call(lab.grant(first,"REVIEW",id,0,"PREVIEW"),40400);
        call(owner,"POST",proofPath,proof("signature",102,mandate,"SEAL_DELEGATE",person,sha(key())),key(),40302);
        var service=post(owner,proofPath,proof("signature",102,mandate,"SEAL_DELEGATE",person,principal));
        assertEquals("SERVICE",service.path("purpose").asText());
        var signed=post(owner,proofPath,proof("signature",102,service,"PLATFORM_MERCHANT",person,principal));
        assertEquals("PENDING_REVIEW",signed.path("state").asText());
        assertEquals("PENDING_REVIEW",get(owner,"/api/v1/account/merchant-intake").path("verificationStage").asText());
        var conflicted=lab.bind(102);
        lab.call(lab.grant(conflicted,"REVIEW",id,0,"PREVIEW"),40302);
        lab.call(lab.issue(last,"OPEN",id,0),40302);
        var review=lab.issue(first,"REVIEW",id,0);
        lab.call(new Grant(review.path().replace("/review","/open"),review.token(),review.idem()),40302);
        assertEquals(lab.call(review,200),lab.call(review,200));
        assertEquals("PENDING_FINAL",get(owner,proofPath).path("state").asText());
        lab.call(lab.issue(first,"OPEN",id,0),40302);
        var revoke=lab.issue(last,"OPEN",id,0);
        db.update("UPDATE gov_grant SET revoked_at=UTC_TIMESTAMP(3) WHERE token_digest=UNHEX(SHA2(?,256))",revoke.token());
        lab.call(revoke,40302);
        var release=lab.issue(last,"OPEN",id,0);
        long club;
        try(var exec=Executors.newVirtualThreadPerTaskExecutor()){
            var x=exec.submit(()->lab.call(release,200));
            var y=exec.submit(()->lab.call(release,200));
            var receipt=x.get(12,TimeUnit.SECONDS);
            assertEquals(receipt,y.get(12,TimeUnit.SECONDS));
            club=receipt.path("clubId").asLong();
        }
        assertEquals("OPENED",get(owner,proofPath).path("state").asText());
        assertEquals("OPENED",get(owner,"/api/v1/account/merchant-intake").path("lastDecision").asText());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM club_tenant t JOIN club_staff s USING(club_id)
            WHERE t.club_id=? AND t.club_status='ACTIVE' AND t.owner_user_id=102 AND s.user_id=102
              AND t.is_official_demo=0 AND t.wechat_pay_enabled=0 AND t.is_legal_person_operated=0
              AND t.esign_service_contract_id<>'' AND t.esign_poa_contract_id<>''
            """,club));
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_merchant_intake WHERE application_id=? AND subject_cipher IS NULL",id));
        assertEquals(0,db.number("SELECT COUNT(*) FROM pay_config_version WHERE club_id=?",club));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_merchant_intake WHERE application_id=? AND OCTET_LENGTH(request_key)=33
              AND LEFT(request_key,1)=0x00
            """,id));
        assertThrows(DataAccessException.class,()->db.update("""
            UPDATE usr_merchant_intake SET request_key='changed' WHERE application_id=?
            """,id));
        var merchant=owner.merchant(club);
        assertTrue(get(merchant,"/merchant-api/v1/me").has("staffId"));
        call(merchant,"POST",APPLY,Map.of("clubId",2,"stopNewOrders",true),key(),40000);
        call(merchant,"POST",APPLY,Map.of("clubId",club,"stopNewOrders",false),key(),40000);
        assertTrue(get(merchant,"/merchant-api/v1/finance").path("canInitiateClosure").asBoolean());
        assertEquals("ACTIVE",get(merchant,PREVIEW).path("state").asText());
        assertEquals(club,get(merchant,PREVIEW).path("clubId").asLong());
        db.update("""
            INSERT INTO club_fee_rebate_ledger(club_id,seq,ledger_id,biz_type,idempotency_key,
              avail_delta_cents,avail_before_cents,avail_after_cents,reserved_before_cents,reserved_after_cents)
            VALUES(?,1,?,'PROMO_CREDIT',?,87,0,87,0,0)
            """,club,Db.id(),key());
        db.update("UPDATE club_fee_rebate_account SET version=1,available_rebate_cents=87,total_rebate_credited_cents=87 WHERE club_id=?",club);
        var intent=Map.of("clubId",club,"stopNewOrders",true);
        var idem=key();
        long staff=db.number("SELECT staff_id FROM club_staff WHERE club_id=? AND user_id=102",club);
        db.update("""
            INSERT INTO merchant_shift(club_id,staff_id,start_at,end_at) VALUES(?,?,UTC_TIMESTAMP(3)+INTERVAL 1 DAY,
              UTC_TIMESTAMP(3)+INTERVAL 2 DAY)
            """,club,staff);
        var closing=call(merchant,"POST",APPLY,intent,idem,200);
        assertEquals(closing,call(merchant,"POST",APPLY,intent,idem,200));
        assertEquals("SETTLING",closing.path("state").asText());
        assertTrue(closing.path("blockers").isEmpty(),closing.toString());
        lab.call(lab.issue(first,"CHECK",club,club),200);
        lab.call(lab.issue(first,"CLOSE",club,club),40302);
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_tenant WHERE club_id=? AND club_status='ACTIVE'",club));
        lab.call(lab.issue(last,"CLOSE",club,club),200);
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_tenant WHERE club_id=? AND club_status='CLOSED'",club));
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_fee_rebate_ledger WHERE club_id=? AND biz_type='CLOSE_EXPIRE' AND avail_delta_cents=-87",club));
        call(merchant,"GET",PREVIEW,null,null,40302);
        call(merchant,"GET","/merchant-api/v1/me",null,null,40302);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM club_staff s JOIN club_staff_role_rel r USING(club_id,staff_id)
            JOIN merchant_shift h USING(club_id,staff_id)
            WHERE s.club_id=? AND s.staff_id=? AND s.staff_status='INACTIVE' AND s.work_duty_status='OFF_DUTY'
              AND h.state='CANCELLED'
            """,club,staff));
        assertThrows(DataAccessException.class,()->db.update("UPDATE club_staff SET staff_status='ACTIVE' WHERE staff_id=?",staff));
        assertThrows(DataAccessException.class,()->db.update("UPDATE club_tenant SET club_status='ACTIVE' WHERE club_id=?",club));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM club_staff_role_rel WHERE club_id=?",club));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM gov_decision WHERE operation='CLOSE' AND target_id=?",club));
    }
}

class GovernanceRunoffTest extends HttpSuite {
    @DynamicPropertySource static void configLab(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    @Test void stopSalesButKeepOriginalOrderResolutionOpenUntilClaimsAndFundsAreClear() throws Exception {
        var owner=login("3902785").merchant(2);
        var buyer=login("4893512").at(2);
        var other=login("5371692").merchant(2);
        String apply="/merchant-api/v1/club/close-apply";
        var consent=Map.of("clubId",2,"stopNewOrders",true);
        call(other,"POST",apply,consent,key(),40302);
        String orders="/api/v1/orders";
        var product=Map.of("skuId",2101,"quantity",1);
        long order=post(buyer,orders,product).path("orderId").asLong();
        var pay=post(buyer,"/api/v1/pay/prepay",Map.of("orderId",order)).path("paymentAttemptId").asText();
        post(buyer,"/api/v1/local/pay/"+pay+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",1990));
        var state=post(owner,apply,consent);
        assertTrue(state.path("blockers").toString().contains("orders"),state.toString());
        call(buyer,"POST",orders,product,key(),40203);
        var refund=post(buyer,orders+"/"+order+"/refunds",Map.of("amountCents",200,"reason","售后"));
        assertTrue(refund.path("refundId").asLong()>0);
        db.update("""
            INSERT INTO trd_wechat_profit_sharing(ps_id,club_id,order_id,order_no,sub_mchid,wx_transaction_id,
              out_order_no,order_pay_amount_cents,split_base_pay_cents,snapshot_fee_rate_bps,planned_split_cents,freeze_expire_at)
            SELECT ?,club_id,order_id,order_no,sub_mchid,channel_trade_no,?,pay_amount_cents,pay_amount_cents,
              platform_fee_rate_bps,platform_fee_expected_cents,DATE_ADD(paid_at,INTERVAL 30 DAY) FROM trd_order WHERE club_id=2 AND order_id=?
            """,Db.id(),key(),order);
        db.update("UPDATE club_player_profile SET deposit_paid_cents=200,withdrawable_cents=100 WHERE club_id=2 AND player_profile_id=210");
        var preview=get(owner,"/merchant-api/v1/club/close-preview");
        for(var blocker:List.of("orders","refunds","splits","withdrawals","deposits","missingBill","originalRefundWindow"))
            assertTrue(preview.path("blockers").toString().contains(blocker),preview.toString());
        var lab=new GovernanceFixture(this);
        var operator=lab.operator();
        lab.call(lab.issue(operator,"CHECK",2,2),40906);
        long action=db.number("SELECT action_id FROM payment_attempt WHERE club_id=2 AND order_id=?",order);
        lab.call(lab.issue(operator,"PROPOSE",action,2),40906);
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_decision WHERE club_id=2"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_tenant WHERE club_id=2 AND club_status='ACTIVE' AND wechat_pay_enabled=1"));
    }
}

class GovernanceCloseControlTest extends HttpSuite {
    @DynamicPropertySource static void configLab(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    private final GovernanceFixture lab=new GovernanceFixture(this);
    private static final String PREVIEW="/merchant-api/v1/club/close-preview";

    // Brand-new isolated tenant with no order, channel configuration or financial history.
    private User cleanStore() {
        long club=Db.id(),staff=Db.id();
        db.update("""
            INSERT INTO club_tenant(club_id,club_code,club_name,license_type,company_name,unified_credit_code,
              license_image_private_key,legal_person_name,owner_user_id,club_status)
            VALUES(?,?,'清偿回归店','ENTERPRISE','合成店','TEST','','',102,'ACTIVE')
            """,club,"C"+club);
        db.update("INSERT INTO club_fee_rebate_account(club_id) VALUES(?)",club);
        db.update("INSERT INTO club_membership_level(club_id,level_no,level_name,min_points) VALUES(?,0,'会员',0)",club);
        db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(?,102,'','店主')",club);
        db.update("INSERT INTO club_staff(club_id,staff_id,user_id,staff_name) VALUES(?,?,102,'店主')",club,staff);
        db.update("""
            INSERT INTO club_role(club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(?,'OWNER','店主',JSON_ARRAY('rbac.manage'),JSON_ARRAY())
            """,club);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) SELECT club_id,?,role_id FROM club_role WHERE club_id=?",staff,club);
        var owner=login("3902785").merchant(club);
        var state=post(owner,"/merchant-api/v1/club/close-apply",Map.of("clubId",club,"stopNewOrders",true));
        assertTrue(state.path("blockers").isEmpty(),state.toString());
        return owner;
    }

    @Test void eitherPrepaidComponentAloneStopsFinalClosureWithoutResettingFunds() throws Exception {
        for(boolean wallet:List.of(true,false)) {
            var owner=cleanStore();
            long club=owner.club();
            var first=lab.operator(); var last=lab.operator();
            lab.call(lab.issue(first,"CHECK",club,club),200);
            var decision=lab.issue(last,"CLOSE",club,club);
            if(wallet)db.update("INSERT INTO club_customer_prepaid_wallet(club_id,user_id,balance_cents) VALUES(?,102,1)",club);
            else db.update("UPDATE club_tenant SET prepaid_pool_current_cents=1 WHERE club_id=?",club);
            var state=get(owner,PREVIEW);
            assertEquals("[\"PHASE_ONE_PREPAID_DISABLED\"]",state.path("blockers").toString());
            lab.call(decision,40907);
            lab.call(lab.issue(first,"CHECK",club,club),40906);
            assertEquals(1,db.number("""
                SELECT t.prepaid_pool_current_cents+COALESCE(w.balance_cents,0) FROM club_tenant t
                LEFT JOIN club_customer_prepaid_wallet w ON w.club_id=t.club_id AND w.user_id=102
                WHERE t.club_id=? AND t.club_status='ACTIVE'
                """,club));
            assertEquals(0,db.number("SELECT COUNT(*) FROM gov_decision WHERE target_id=? AND operation='CLOSE'",club));
        }
    }

    @Test void initialReviewerHiredAfterCheckCannotAuthorizeClosure() throws Exception {
        long club=cleanStore().club();
        var first=lab.operator(); var last=lab.operator();
        lab.call(lab.issue(first,"CHECK",club,club),200);
        var close=lab.issue(last,"CLOSE",club,club);
        db.update("INSERT INTO club_staff(club_id,staff_id,user_id,staff_name) VALUES(?,?,?,'新员工')",club,Db.id(),first.id());
        lab.call(close,40302);
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_decision WHERE target_id=? AND operation='CLOSE'",club));
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_tenant WHERE club_id=? AND club_status='ACTIVE'",club));
    }
}
