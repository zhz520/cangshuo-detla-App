package cn.cangshuo.delta;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

class FinanceJobsTest extends HttpSuite {
    @Autowired OrderTimeouts jobs;
    @Autowired FinanceAudit audit;
    @Autowired FinanceReports reports;

    @Test void poolConservesCentsAndRefundNeverIncreasesAnIndividualShare() {
        long[] previous={0,0,0};
        for(int cents=1;cents<=300;cents++) {
            var shares=Money.shares(cents,1500,2100,2400);
            assertEquals(Money.fee(cents,6000),Arrays.stream(shares).sum());
            for(int i=0;i<shares.length;i++) assertTrue(shares[i]>=previous[i]);
            previous=shares;
        }
        assertArrayEquals(new long[]{1,0},Money.shares(1,5000,5000));
        assertArrayEquals(new long[]{2000,4000},Money.shares(10000,2000,4000));
        assertThrows(Api.Failure.class,()->Money.shares(10000,6000,4001));
    }

    @Test void financeRoutesRequireCurrentTenantGrant() {
        String root="/merchant-api/v1/finance/";
        var owner=login("3902785").merchant(2);
        var result=get(owner,root+"invariants");
        assertEquals(9,result.at("/audit/checks").size());
        assertNotEquals("PASS",result.at("/audit/checks/0/result").asText());
        assertTrue(get(owner,root+"daily").has("netPaidCents"));
        call(login("5371692").merchant(2),"GET",root+"invariants",null,null,40302);
        call(owner.merchant(3),"GET",root+"daily",null,null,40302);
    }

    private long order(boolean attempt) {
        long oid=Db.id();
        db.update("""
            INSERT INTO trd_order(order_id,club_id,order_no,customer_user_id,order_mode,product_id,sku_id,
              product_snapshot_json,total_amount_cents,pay_amount_cents,sub_mchid,platform_fee_rate_bps,created_at)
            VALUES(?,2,?,107,'SELF_DISPATCH',211,2101,JSON_OBJECT(),10000,10000,'LOCAL-2',600,UTC_TIMESTAMP(3)-INTERVAL 2 DAY)
            """,oid,"O"+oid);
        db.update("""
            INSERT INTO order_contract(club_id,order_id,client_type,quantity,config_version,receiver_ref)
            VALUES(2,?,'APP_ANDROID',1,1,'LOCAL-2')
            """,oid);
        if(attempt) {
            long aid=Db.id();
            db.update("""
                INSERT INTO fin_action(action_id,club_id,order_id,kind,biz_no,channel,config_version,receiver_ref,
                    cfg_verified,amount_cents,request_digest,state)
                VALUES(?,2,?,'PAY',?,'WECHAT_ISV_PS',1,'LOCAL-2',1,10000,UNHEX(SHA2('isolated',256)),'UNKNOWN')
                """,aid,oid,"P"+oid);
            db.update("""
                INSERT INTO payment_attempt(club_id,order_id,action_id,attempt_no,amount_cents,state)
                VALUES(2,?,?,?,10000,'PENDING_CONFIRM')
                """,oid,aid,"P"+oid);
        }
        return oid;
    }

    private String status(long oid) {
        return db.one("SELECT order_status FROM trd_order WHERE club_id=2 AND order_id=?",oid).get("order_status").toString();
    }

    @Test @Transactional void onlyConfirmedNonPaymentsExpireAndReturnTheirCoupon() {
        long oid=order(false),unknown=order(true),coupon=Db.id();
        db.update("""
            INSERT INTO store_coupon(club_id,coupon_id,title,threshold_cents,discount_cents,expires_at)
            VALUES(2,?,'test',100,5,UTC_TIMESTAMP()+INTERVAL 1 DAY)
            """,coupon);
        db.update("INSERT INTO coupon_claim(club_id,coupon_id,user_id,order_id) VALUES(2,?,107,?)",coupon,oid);
        jobs.cancelDue(3);
        assertEquals("WAIT_PAY",status(oid));
        jobs.cancelDue(2);
        jobs.cancelDue(2);
        assertEquals("CANCELLED",status(oid));
        assertEquals("WAIT_PAY",status(unknown));
        assertEquals(1,db.number("SELECT COUNT(*) FROM coupon_claim WHERE club_id=2 AND coupon_id=? AND order_id IS NULL",coupon));
        db.update("UPDATE payment_attempt SET state='CLOSED_UNPAID' WHERE club_id=2 AND order_id=?",unknown);
        jobs.cancelDue(2);
        assertEquals("WAIT_PAY",status(unknown));
        db.update("UPDATE fin_action SET state='CLOSED' WHERE club_id=2 AND order_id=?",unknown);
        jobs.cancelDue(2);
        assertEquals("CANCELLED",status(unknown));

        long lock=Db.id();
        db.update("""
            INSERT INTO cs_boss_lock_record(lock_id,club_id,cs_staff_id,boss_user_id,boss_short_id,locked_at)
            VALUES(?,2,201,104,?,UTC_TIMESTAMP(3)-INTERVAL 6 HOUR)
            """,lock,db.one("SELECT boss_short_id FROM usr_account WHERE user_id=104").get("boss_short_id"));
        jobs.expireLocks(2);
        assertEquals(0,jobs.expireLocks(2));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM cs_boss_lock_record l JOIN club_tenant t USING(club_id)
            WHERE club_id=2 AND lock_id=? AND lock_status='EXPIRED'
              AND cooldown_until=TIMESTAMPADD(MINUTE,t.cs_lock_cooldown_minutes,expire_at)
            """,lock));
    }

    @Autowired org.springframework.web.context.WebApplicationContext web;

    // Exercise the actual MVC routes, Gateway, Writes and MySQL transaction.
    // In-process dispatch lets the entire payout/refund fixture roll back.
    private com.fasterxml.jackson.databind.JsonNode submit(org.springframework.test.web.servlet.MockMvc mvc,
            User user,String path,Object body) throws Exception {
        return submit(mvc,user,path,body,200);
    }

    private com.fasterxml.jackson.databind.JsonNode submit(org.springframework.test.web.servlet.MockMvc mvc,
            User user,String path,Object body,int expected) throws Exception {
        var request=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
            .header("X-Client-Type","APP_ANDROID").header("X-App-Version","1.0.0")
            .header("X-Workspace-Mode",user.mode()).header("X-Club-Id",user.club())
            .header("Authorization","Bearer "+user.token()).header("Idempotency-Key",key())
            .contentType("application/json").content(json.writeValueAsBytes(body));
        var response=json.readTree(mvc.perform(request).andReturn().getResponse().getContentAsByteArray());
        assertEquals(expected,response.path("code").asInt(),path+": "+response.path("message"));
        return response.path("data");
    }

    private long serving(boolean team) {
        long oid=order(true);
        db.update("UPDATE payment_attempt SET state='PAID_CONFIRMED' WHERE club_id=2 AND order_id=?",oid);
        db.update("UPDATE fin_action SET state='SUCCESS',channel_no=? WHERE club_id=2 AND order_id=?","LOCAL"+oid,oid);
        db.update("""
            UPDATE trd_order SET paid_attempt_no=?,paid_at=UTC_TIMESTAMP(3)-INTERVAL 2 DAY,paid_config_version=1,
              channel_trade_no=?,order_status='SERVING',primary_player_profile_id=210
            WHERE club_id=2 AND order_id=?
            ""","P"+oid,"LOCAL"+oid,oid);
        if(team) {
            db.update("""
                INSERT INTO player_team(club_id,order_id,trade_id,leader_id,pool_bps,capacity,status)
                VALUES(2,?,?,210,6000,1,'ACTIVE')
                """,oid,oid);
            db.update("""
                INSERT INTO order_player(club_id,order_id,player_profile_id,share_bps,state)
                VALUES(2,?,220,2000,'REPLACED')
                """,oid);
        }
        db.update("""
            INSERT INTO order_player(club_id,order_id,player_profile_id,share_bps,state)
            VALUES(2,?,210,?,'SERVING')
            """,oid,team?4000:6000);
        return oid;
    }

    private long paidOut(long cents) {
        long wid=Db.id();
        db.update("""
            INSERT INTO fin_player_withdraw(withdraw_id,club_id,withdraw_no,player_profile_id,player_user_id,apply_amount_cents,
              payee_channel,payee_real_name_cipher,payee_account_cipher,payout_method,manual_voucher_private_key,withdraw_status)
            VALUES(?,2,?,210,104,?,'WECHAT','','','MANUAL',?,'MANUAL_PAID')
            """,wid,"W"+wid,cents,key());
        return wid;
    }

    @Test @Transactional void manualVoucherCannotHideUnknownAutoPayout() {
        long wid=paidOut(4000);
        long before=audit.inspect(2).checks().get(7).anomalies();
        db.update("""
            INSERT INTO fin_action(action_id,club_id,order_id,kind,biz_no,channel,config_version,receiver_ref,
                cfg_verified,amount_cents,request_digest,state)
            VALUES(?,2,?,'WITHDRAW',?,'WECHAT_ISV_PS',1,'LOCAL-2',1,4000,UNHEX(SHA2('unknown',256)),'UNKNOWN')
            """,Db.id(),wid,"W"+wid);
        assertEquals(before+1,audit.inspect(2).checks().get(7).anomalies());
    }

    @Test @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    void localAutoAcceptHonorsDisputesAndPaysFixedTeamPoolOnlyOnce() throws Exception {
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(web).build();
        var player=login("5371692").booster(2);
        long oid=serving(true);
        submit(mvc,player,"/api/v1/player/orders/"+oid+"/complete",Map.of("detail","done"));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM trd_order WHERE club_id=2 AND order_id=? AND order_status='WAIT_CONFIRM'
              AND settle_eligible_at BETWEEN UTC_TIMESTAMP(3)+INTERVAL 23 HOUR AND UTC_TIMESTAMP(3)+INTERVAL 25 HOUR
            """,oid));
        jobs.acceptDue(2);
        assertEquals("WAIT_CONFIRM",status(oid));
        // Advance only the fixture's clock after observing the real stamped deadline.
        db.update("UPDATE order_progress SET created_at=created_at-INTERVAL 25 HOUR WHERE club_id=2 AND order_id=?",oid);
        db.update("UPDATE trd_order SET settle_eligible_at=settle_eligible_at-INTERVAL 25 HOUR WHERE club_id=2 AND order_id=?",oid);
        db.update("INSERT INTO order_complaint(club_id,order_id,customer_user_id,reason) VALUES(2,?,107,'case')",oid);
        jobs.acceptDue(2);
        assertEquals("WAIT_CONFIRM",status(oid));
        db.update("UPDATE order_complaint SET state='CLOSED' WHERE club_id=2 AND order_id=?",oid);
        jobs.acceptDue(2);
        jobs.acceptDue(2);
        assertEquals("COMPLETED",status(oid));
        assertEquals(1,db.number("SELECT COUNT(*) FROM trd_wechat_profit_sharing WHERE club_id=2 AND order_id=?",oid));
        assertEquals(2000,db.number("SELECT earned_cents FROM player_earning WHERE club_id=2 AND order_id=? AND player_profile_id=220",oid));
        assertEquals(6000,db.number("SELECT SUM(earned_cents) FROM player_earning WHERE club_id=2 AND order_id=?",oid));
        var before=audit.inspect(2);
        db.update("UPDATE trd_wechat_profit_sharing SET returned_split_cents=1 WHERE club_id=2 AND order_id=?",oid);
        var after=audit.inspect(2);
        assertTrue(after.checks().get(0).anomalies()>before.checks().get(0).anomalies());
        assertTrue(after.checks().get(4).anomalies()>before.checks().get(4).anomalies());
    }

    @Test @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    void teamRefundNeedsTwoMatchingReviewersAndOffsetsOnlyTheResponsiblePlayer() throws Exception {
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(web).build();
        var player=login("5371692").booster(2);
        var buyer=login("4893512").at(2);
        var cs=login("3902785").merchant(2);
        var finance=login("6942803").merchant(2);
        long staff=Db.id();
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(?,2,105,'reviewer')",staff);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,?,302)",staff);
        db.update("UPDATE club_player_profile SET withdrawable_cents=0 WHERE club_id=2 AND player_profile_id IN (210,220)");
        String orders="/api/v1/orders/",reviews="/merchant-api/v1/refunds/";
        long oid=serving(true);
        submit(mvc,player,"/api/v1/player/orders/"+oid+"/complete",Map.of("detail","finished"));
        submit(mvc,buyer,orders+oid+"/accept",Map.of());
        assertEquals(2000,available(220));
        assertEquals(4000,available(210));
        paidOut(4000);
        db.update("UPDATE club_player_profile SET withdrawable_cents=withdrawable_cents-4000 WHERE club_id=2 AND player_profile_id=210");

        long rid=submit(mvc,buyer,orders+oid+"/refunds",Map.of("amountCents",10000,"reason","case")).path("refundId").asLong();
        var evidence=Map.of("approve",true,"responsiblePlayerId",210,"reason","confirmed failure by second participant");
        submit(mvc,cs,reviews+rid+"/cs-review",evidence);
        submit(mvc,finance,reviews+rid+"/approve-online",evidence);
        assertEquals("REFUNDED",status(oid));
        assertEquals(2000,available(220));
        assertEquals(0,db.number("""
            SELECT recovered_cents+recovery_due_cents FROM player_earning
            WHERE club_id=2 AND order_id=? AND player_profile_id=220
            """,oid));
        assertEquals(4000,db.number("SELECT recovery_due_cents FROM player_earning WHERE club_id=2 AND order_id=? AND player_profile_id=210",oid));

        // A debt blocks withdrawals, not lawful work. Verify the guard with a
        // positive available balance, then earn the offset through the real hall.
        db.update("UPDATE club_player_profile SET withdrawable_cents=1 WHERE club_id=2 AND player_profile_id=210");
        submit(mvc,player,"/api/v1/player/withdraws",Map.of("amountCents",1),40906);
        db.update("""
            UPDATE club_player_profile SET withdrawable_cents=0,commission_share_bps=6000,designation_bps=0,
              work_duty_status='ON_DUTY',next_duty_at=NULL WHERE club_id=2 AND player_profile_id=210
            """);
        db.update("UPDATE product_sku SET price_cents=10000 WHERE club_id=2 AND sku_id=2101");
        long next=submit(mvc,buyer,"/api/v1/orders",Map.of("skuId",2101,"quantity",1,"playerId",210,"expectedCents",10000))
            .path("orderId").asLong();
        String attempt=submit(mvc,buyer,"/api/v1/pay/prepay",Map.of("orderId",next)).path("paymentAttemptId").asText();
        submit(mvc,buyer,"/api/v1/local/pay/"+attempt+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",10000));
        submit(mvc,player,"/api/v1/player/hall/orders/"+next+"/grab",Map.of());
        submit(mvc,player,"/api/v1/player/orders/"+next+"/complete",Map.of("detail","next"));
        submit(mvc,buyer,orders+next+"/accept",Map.of());
        assertEquals(2000,available(210));
        assertEquals(0,db.number("SELECT recovery_due_cents FROM player_earning WHERE club_id=2 AND order_id=? AND player_profile_id=210",oid));
        assertEquals(4000,db.number("""
            SELECT recovered_cents FROM player_recovery_posting WHERE club_id=2 AND order_id=? AND source_order_id=?
              AND player_profile_id=210
            """,oid,next));

        // Missing confirmation must neither block the buyer nor debit any participant.
        long disputed=serving(true);
        submit(mvc,player,"/api/v1/player/orders/"+disputed+"/complete",Map.of("detail","next team"));
        submit(mvc,buyer,orders+disputed+"/accept",Map.of());
        long request=submit(mvc,buyer,orders+disputed+"/refunds",Map.of("amountCents",10000,"reason","case")).path("refundId").asLong();
        submit(mvc,cs,reviews+request+"/cs-review",evidence);
        submit(mvc,finance,reviews+request+"/approve-online",Map.of("approve",true));
        assertEquals("REFUNDED",status(disputed));
        assertEquals(0,db.number("SELECT COUNT(*) FROM player_recovery_posting WHERE club_id=2 AND order_id=?",disputed));
        assertEquals(6000,available(210));
        assertEquals(4000,available(220));
    }

    @Test @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    void activeAndReplacedProvidersCannotApproveOrRejectUnnamedRefunds() throws Exception {
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(web).build();
        var buyer=login("4893512").at(2);
        var cs=login("3902785").merchant(2);
        var current=login("5371692").merchant(2);
        var replaced=login("2598374").merchant(2);
        long staff=Db.id();
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(?,2,106,'prior')",staff);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,202,301),(2,?,301)",staff);
        long oid=serving(true);
        long rid=submit(mvc,buyer,"/api/v1/orders/"+oid+"/refunds",
            Map.of("amountCents",1000,"reason","case")).path("refundId").asLong();
        String path="/merchant-api/v1/refunds/"+rid;
        for(String stage:List.of("/cs-review","/approve-online")) {
            for(var actor:List.of(current,replaced)) for(boolean approve:List.of(true,false))
                submit(mvc,actor,path+stage,Map.of("approve",approve),40302);
            if(stage.equals("/cs-review")) submit(mvc,cs,path+stage,Map.of("approve",true));
        }
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM trd_order_refund WHERE club_id=2 AND refund_id=?
              AND refund_status='WAIT_MANAGER_APPROVE' AND manager_approver_staff_id IS NULL
            """,rid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM refund_leg WHERE club_id=2 AND refund_id=?",rid));
    }

    private long available(long pid) {
        return db.number("SELECT withdrawable_cents FROM club_player_profile WHERE club_id=2 AND player_profile_id=?",pid);
    }

    @Test @Transactional void demoTimeoutIsNonFinancialAndReleasesExactlyOneBusyLock() {
        long id=Db.id();
        db.update("""
            INSERT INTO demo_order(club_id,order_id,buyer,worker,sku_id,quantity,addons,title,sku_name,urgent,
                amount_cents,status,created_at,paid_at)
            VALUES(1,?,105,106,1101,1,JSON_ARRAY(),'demo','demo',0,990,'WAIT_ACCEPT',
                UTC_TIMESTAMP(3)-INTERVAL 3 DAY,UTC_TIMESTAMP(3)-INTERVAL 3 DAY)
            """,id);
        db.update("""
            INSERT INTO demo_event(club_id,order_id,actor,event_type,detail,created_at)
            VALUES(1,?,106,'WAIT_ACCEPT','',UTC_TIMESTAMP(3)-INTERVAL 2 DAY)
            """,id);
        db.update("UPDATE usr_player_global_busy_state SET serving_club_id=1,active_serving_count=2 WHERE user_id=106");
        jobs.acceptDue(1);
        jobs.acceptDue(1);
        assertEquals(1,db.number("SELECT COUNT(*) FROM demo_order WHERE club_id=1 AND order_id=? AND status='COMPLETED'",id));
        assertEquals(1,db.number("SELECT active_serving_count FROM usr_player_global_busy_state WHERE user_id=106"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=1 AND order_id=?",id));
    }

    @Test @Transactional void repeatableDailySnapshotsAndAuditFailClosed() {
        var day=FinanceReports.yesterday();
        long oid=order(false);
        var start=day.atStartOfDay().minusHours(8);
        db.update("UPDATE trd_order SET paid_at=?,paid_attempt_no=?,order_status='WAIT_GRAB' WHERE club_id=2 AND order_id=?",
            start,"P"+oid,oid);
        var initial=reports.read(2,day);
        reports.save(2,day);
        reports.save(2,day);
        var stored=reports.read(2,day);
        assertEquals(Db.num(initial,"paidCents"),Db.num(stored,"paidCents"));
        assertTrue(Db.num(stored,"paidCents")>=10000);
        assertEquals(true,stored.get("saved"));
        assertEquals(false,reports.read(3,day).get("saved"));
        var before=audit.inspect(2);
        assertEquals(9,before.checks().size());
        assertEquals("NOT_VERIFIABLE",before.checks().getFirst().result());
        db.update("UPDATE club_payment_sub_merchant SET profit_sharing_authorized=0 WHERE club_id=2");
        db.update("UPDATE club_fee_rebate_account SET reserved_rebate_cents=reserved_rebate_cents+1 WHERE club_id=2");
        db.update("UPDATE trd_order SET refunded_online_cents=1,attribution_cs_staff_id=201 WHERE club_id=2 AND order_id=?",oid);
        db.update("UPDATE club_tenant SET prepaid_pool_current_cents=1 WHERE club_id=2");
        db.update("UPDATE club_player_profile SET frozen_withdraw_cents=frozen_withdraw_cents+1 WHERE club_id=2 AND player_profile_id=210");
        db.update("""
            INSERT INTO fin_action(action_id,club_id,order_id,kind,biz_no,channel,config_version,receiver_ref,
                cfg_verified,amount_cents,request_digest,state)
            VALUES(?,2,?,'PAY',?,'WECHAT_ISV_PS',1,'LOCAL-2',1,1,UNHEX(SHA2('test',256)),'UNKNOWN')
            """,Db.id(),Db.id(),key());
        var after=audit.inspect(2);
        for(int no:List.of(2,3,4,6,7,8,9)) assertEquals("FAIL",after.checks().get(no-1).result(),"check "+no);
        audit.save(2,day);
        audit.save(2,day);
        assertEquals(9,db.number("SELECT COUNT(*) FROM club_finance_check WHERE club_id=2 AND business_day=?",day));
        assertEquals(0,db.number("SELECT COUNT(*) FROM club_finance_check WHERE club_id=3 AND business_day=?",day));
    }
}
