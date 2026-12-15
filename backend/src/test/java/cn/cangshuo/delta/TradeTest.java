package cn.cangshuo.delta;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;

class TradeTest extends HttpSuite {
    static final String ORDERS="/api/v1/orders", PREPAY="/api/v1/pay/prepay", PAY="/api/v1/local/pay/";
    User buyer,cs,manager;
    @BeforeEach void accounts(){
        buyer=login("4893512"); cs=login("3902785").merchant(2); manager=login("5371692").merchant(2);
    }
    Map<String,Integer> item(int sku){return Map.of("skuId",sku,"quantity",1);}
    String attempt(long oid) {
        return post(buyer,PREPAY,Map.of("orderId",oid)).get("paymentAttemptId").asText();
    }
    long paid(int amount) {
        db.update("UPDATE product_sku SET price_cents=? WHERE club_id=2 AND sku_id=2103",amount);
        try {
            long oid=post(buyer,ORDERS,item(2103)).get("orderId").asLong();
            var pay=attempt(oid);
            var event=Map.of("state","PAID_CONFIRMED","amountCents",amount);
            assertEquals("WAIT_GRAB",post(buyer,PAY+pay+"/confirm",event).path("orderStatus").asText());
            post(buyer,PAY+pay+"/confirm",event);
            return oid;
        } finally { db.update("UPDATE product_sku SET price_cents=3990 WHERE club_id=2 AND sku_id=2103"); }
    }
    long review(long oid,long amount) {
        long rid=post(buyer,ORDERS+"/"+oid+"/refunds",Map.of("reason","售后","amountCents",amount)).get("refundId").asLong();
        post(cs,"/merchant-api/v1/refunds/"+rid+"/cs-review",Map.of("approve",true));
        return rid;
    }
    String approve(long rid){return "/merchant-api/v1/refunds/"+rid+"/approve-online";}
    void refund(long oid,long amount) { post(manager,approve(review(oid,amount)),Map.of("approve",true)); }
    void complete(long oid) {
        db.update("UPDATE trd_order SET order_status='WAIT_CONFIRM' WHERE club_id=2 AND order_id=?",oid);
        assertTrue(post(buyer,ORDERS+"/"+oid+"/accept",Map.of()).get("settled").asBoolean());
    }
    @Test void safetyAndRetry() throws Exception {
        var minor=login("8629041");
        for(String p:List.of(ORDERS+"/quote",ORDERS)) call(minor,"POST",p,item(1101),key(),40319);
        call(buyer,"POST",ORDERS,item(3101),key(),40320);
        db.update("UPDATE sku_admission SET revoked_at=UTC_TIMESTAMP() WHERE club_id=2 AND sku_id=2101");
        try { call(buyer,"POST",ORDERS+"/quote",item(2101),key(),40320); }
        finally { db.update("UPDATE sku_admission SET revoked_at=NULL WHERE club_id=2 AND sku_id=2101"); }
        db.update("UPDATE club_payment_sub_merchant SET ps_circuit_broken=1 WHERE club_id=2");
        try { call(buyer,"POST",ORDERS+"/quote",item(2101),key(),40203); }
        finally { db.update("UPDATE club_payment_sub_merchant SET ps_circuit_broken=0 WHERE club_id=2"); }
        String idem=key();
        call(buyer,"POST",ORDERS,item(2101),null,40002);
        long oid=call(buyer,"POST",ORDERS,item(2101),idem,200).get("orderId").asLong();
        assertEquals(oid,call(buyer,"POST",ORDERS,item(2101),idem,200).get("orderId").asLong());
        call(buyer,"POST",ORDERS,item(2102),idem,40900);
        assertThrows(DataAccessException.class,()->db.update("UPDATE order_contract SET config_version=3 WHERE order_id=?",oid));
        String first;
        try(var exec=Executors.newVirtualThreadPerTaskExecutor()){
            var a=exec.submit(()->attempt(oid));
            var b=exec.submit(()->attempt(oid));
            first=a.get();
            assertEquals(first,b.get());
        }
        String path="/api/v1/pay/attempts/"+first;
        call(cs.at(2),"GET",path,null,null,40400);
        call(buyer,"POST",PAY+first+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",1),key(),40907);
        assertFalse(get(buyer,path).get("canRetryPay").asBoolean());
        post(buyer,PAY+first+"/confirm",Map.of("state","CLOSED_UNPAID","amountCents",1990));
        assertTrue(get(buyer,path).get("canRetryPay").asBoolean());
        String next=attempt(oid);
        assertNotEquals(first,next);
        assertFalse(get(buyer,path).get("canRetryPay").asBoolean());
        post(buyer,PAY+next+"/confirm",Map.of("state","FAILED_PRE_SEND","amountCents",1990));
        db.update("UPDATE trd_order SET order_status='CANCELLED' WHERE order_id=?",oid);
        assertFalse(get(buyer,ORDERS+"/"+oid+"/pay-attempt").get("canRetryPay").asBoolean());
        call(buyer,"POST",PREPAY,Map.of("orderId",oid),key(),40907);
    }
    @Test void quotaAndMixedRefund() {
        long oid=paid(10000);
        long a=review(oid,5000),b=review(oid,6000);
        var decision=Map.of("approve",true);
        call(cs,"POST",approve(a),decision,key(),40905);
        String k=key();
        for(int i=0;i<2;i++) call(manager,"POST",approve(a),decision,k,200);
        call(manager,"POST",approve(b),decision,key(),40905);
        assertEquals(0,db.number("SELECT refund_pending_cents FROM trd_order WHERE order_id=?",oid));
        assertEquals(5000,db.number("SELECT refunded_online_cents FROM trd_order WHERE order_id=?",oid));
        db.update("UPDATE trd_order SET order_status='WAIT_CONFIRM' WHERE club_id=2 AND order_id=?",oid);
        call(buyer,"POST",ORDERS+"/"+oid+"/accept",Map.of(),key(),40907);
        post(manager,approve(b),Map.of("approve",false));
        complete(oid);
        refund(oid,2500);
        var ps=db.one("SELECT * FROM trd_wechat_profit_sharing WHERE order_id=?",oid);
        assertEquals(5000,Db.num(ps,"split_base_pay_cents"));
        assertEquals(300,Db.num(ps,"actual_split_cents"));
        assertEquals(150,Db.num(ps,"returned_split_cents"));
        assertEquals(0,Db.num(ps,"returned_rebate_cents"));
        assertEquals(30,db.number("SELECT SUM(commission_delta_cents) FROM fin_promoter_commission_ledger WHERE order_id=?",oid));
    }
    @Test void cashDiscountAndRounding() {
        for(int amount:List.of(1,16)) {
            long oid=paid(amount);
            complete(oid);
            if(amount==16) refund(oid,8);
            refund(oid,amount==16?8:1);
            assertEquals(amount==1?0:1,db.number("SELECT COUNT(*) FROM refund_leg WHERE leg='COMMISSION_RETURN' AND order_id=?",oid));
        }
        for(int credit:List.of(200,600)) {
            db.update("UPDATE club_fee_rebate_account SET available_rebate_cents=?,total_rebate_credited_cents=? WHERE club_id=2",credit,credit);
            try {
                long oid=paid(10000);
                complete(oid);
                assertEquals(0,db.number("SELECT available_rebate_cents+reserved_rebate_cents FROM club_fee_rebate_account WHERE club_id=2"));
                assertEquals(1,db.number("SELECT COUNT(*) FROM fin_action WHERE order_id=? AND kind=?",oid,credit==600?"UNFREEZE":"SPLIT_AND_UNFREEZE"));
                refund(oid,5000);
                assertEquals(credit/2,db.number("SELECT available_rebate_cents FROM club_fee_rebate_account WHERE club_id=2"));
                refund(oid,5000);
                assertEquals(credit,db.number("SELECT available_rebate_cents FROM club_fee_rebate_account WHERE club_id=2"));
                assertEquals(600-credit,db.number("SELECT returned_split_cents FROM trd_wechat_profit_sharing WHERE order_id=?",oid));
                assertThrows(DataAccessException.class,()->db.update("UPDATE club_fee_rebate_ledger SET remark='X' WHERE ref_order_id=?",oid));
            } finally { db.update("UPDATE club_fee_rebate_account SET available_rebate_cents=0,total_rebate_credited_cents=0 WHERE club_id=2"); }
        }
        assertEquals(Long.MAX_VALUE,Money.fee(Long.MAX_VALUE,10000));
        assertEquals(new Money.Return(0,0),Money.cumulative(0,0,0,0));
    }

    @Test void lockedRateClawbackAndClosing() {
        long oid=paid(10000);
        db.update("UPDATE club_tenant SET custom_fee_rate_bps=700 WHERE club_id=2");
        try { complete(oid); }
        finally { db.update("UPDATE club_tenant SET custom_fee_rate_bps=NULL WHERE club_id=2"); }
        assertEquals(600,db.number("SELECT actual_split_cents FROM trd_wechat_profit_sharing WHERE order_id=?",oid));
        db.update("""
            INSERT INTO fin_promoter_commission_ledger(comm_id,promoter_id,club_id,order_id,event_type,
              platform_net_fee_base_cents,snapshot_share_bps,commission_delta_cents,settle_month,idempotency_key)
            VALUES(?,91,2,?,'COMPLIANCE_PENALTY_CLAWBACK',600,2000,-20,'2026-01',?)
            """,Db.id(),oid,key());
        refund(oid,10000);
        assertEquals(0,db.number("SELECT SUM(commission_delta_cents) FROM fin_promoter_commission_ledger WHERE order_id=?",oid));
        assertEquals(20,db.number("SELECT commission_delta_cents FROM fin_promoter_commission_ledger WHERE order_id=? AND event_type='PENALTY_RELEASE_ON_REFUND'",oid));
        db.update("UPDATE club_fee_rebate_account SET available_rebate_cents=100,total_rebate_credited_cents=100 WHERE club_id=3");
        try {
            assertThrows(DataAccessException.class,()->db.update("UPDATE club_tenant SET club_status='CLOSED' WHERE club_id=3"));
            assertEquals(1,db.number("SELECT COUNT(*) FROM club_tenant WHERE club_id=3 AND club_status='ACTIVE'"));
            assertEquals(100,db.number("SELECT available_rebate_cents FROM club_fee_rebate_account WHERE club_id=3"));
            assertEquals(0,db.number("SELECT COUNT(*) FROM club_fee_rebate_ledger WHERE club_id=3 AND biz_type='CLOSE_EXPIRE'"));
        } finally {
            db.update("UPDATE club_fee_rebate_account SET available_rebate_cents=0,total_rebate_credited_cents=0 WHERE club_id=3");
        }
    }

    @Test void inFlightReservation() {
        long oid=paid(10000), a=review(oid,7000), b=review(oid,5000);
        db.update("UPDATE trd_order_refund SET manager_approver_staff_id=202,refund_status='PROCESSING_ONLINE' WHERE refund_id=?",a);
        call(manager,"POST",approve(b),Map.of("approve",true),key(),40905);
        assertEquals(7000,db.number("SELECT refund_pending_cents FROM trd_order WHERE order_id=?",oid));
        db.update("UPDATE trd_order_refund SET refund_status='FAILED' WHERE refund_id=?",a);
        post(manager,approve(b),Map.of("approve",true));
        assertEquals(0,db.number("SELECT refund_pending_cents FROM trd_order WHERE order_id=?",oid));
    }
}
