package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.Signature;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import static cn.cangshuo.delta.WeChatPartnerFixture.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class WeChatPayGroupTest extends WeChatPaySuite {
    static final String PREPAY="/api/v1/pay/prepay",ATTEMPT="/api/v1/pay/attempts/";
    private long create() {
        return post(buyer,"/api/v1/orders",Map.of("skuId",2101,"quantity",1)).path("orderId").asLong();
    }
    private JsonNode basket() {
        for(long sku:List.of(2101L,2102L))
            call(buyer,"PUT","/api/v1/cart/"+sku,Map.of("quantity",1),key(),200);
        return post(buyer,"/api/v1/checkout/batch",Map.of("items",List.of(
            Map.of("skuId",2101,"fromCart",true,"quantity",1,"expectedCents",1990),
            Map.of("skuId",2102,"fromCart",true,"quantity",1,"expectedCents",5490)),"expectedCents",7480));
    }
    private void forceDue(String number) {
        assertEquals(1,db.update("""
            UPDATE wx_pay_group SET state='WAIT_QUERY',next_check_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND
             WHERE club_id=2 AND group_no=?
            """,number));
        payments.recoverDue();
    }

    @Test void authenticatedSingleConsumesLaunchOnceAndConcurrentCallbacksPostOnce() throws Exception {
        long order=create();
        var before=get(buyer,"/api/v1/orders/"+order+"/pay-attempt");
        assertEquals("NOT_STARTED",before.path("attemptState").asText());
        assertTrue(before.path("canStartPay").asBoolean());
        var input=Map.of("orderId",order);
        int sent=partner.postCount.get();
        String request=key();
        var start=call(buyer,"POST",PREPAY,input,request,200);
        var launch=start.get("wxPay");
        assertNotNull(launch);
        assertEquals("Sign=WXPay",launch.path("packageValue").asText());
        assertEquals(APP,launch.path("appId").asText());
        assertEquals(SP,launch.path("partnerId").asText());
        String signed=APP+"\n"+launch.path("timeStamp").asText()+"\n"+launch.path("nonceStr").asText()+"\n"+
            launch.path("prepayId").asText()+"\n";
        var check=Signature.getInstance("SHA256withRSA");
        check.initVerify(issuer.getPublic());
        check.update(signed.getBytes(UTF_8));
        assertTrue(check.verify(Base64.getDecoder().decode(launch.path("sign").asText())));
        assertFalse(start.path("localConfirmation").asBoolean(true));
        String no=start.path("paymentAttemptId").asText();
        assertFalse(call(buyer,"POST",PREPAY,input,request,200).has("wxPay"));
        assertFalse(post(buyer,PREPAY,input).has("wxPay"));
        assertEquals(sent+1,partner.postCount.get());
        assertEquals(0,db.number("SELECT COUNT(*) FROM api_idempotency WHERE request_key=? AND CAST(result_json AS CHAR) LIKE '%prepayId%'",request));
        call(buyer,"POST","/api/v1/local/pay/"+no+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",1990),key(),40907);
        call(login("3902785").at(2),"GET",ATTEMPT+no,null,null,40400);
        var event=event(partner.result);
        byte[] bad=event.body().clone();
        bad[0]^=1;
        assertEquals(400,deliver(new WireReply(200,event.headers(),bad)));
        assertEquals("PENDING_CONFIRM",get(buyer,ATTEMPT+no).path("attemptState").asText());
        try(var workers=Executors.newVirtualThreadPerTaskExecutor()) {
            var a=workers.submit(()->deliver(event));
            var b=workers.submit(()->deliver(event));
            assertEquals(204,a.get(10,TimeUnit.SECONDS));
            assertEquals(204,b.get(10,TimeUnit.SECONDS));
        }
        assertEquals("PAID_CONFIRMED",get(buyer,ATTEMPT+no).path("attemptState").asText());
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_pay_event WHERE group_no=?",no));
        assertEquals(2,db.number("SELECT COUNT(*) FROM fin_posting l JOIN fin_action f USING(club_id,action_id) WHERE f.order_id=?",order));
        assertEquals("PAID_CONFIRMED",call(buyer,"POST",PREPAY,input,request,200).path("attemptState").asText());
    }

    @Test void combinedBindsAllChildrenAndCommitsOneSignedPairAndTwoGrossEntriesEach() {
        var orders=basket();
        long left=orders.at("/orderIds/0").asLong(),right=orders.at("/orderIds/1").asLong();
        long batch=orders.path("batchId").asLong();
        assertEquals(batch,get(buyer,"/api/v1/orders/"+right+"/pay-attempt").path("batchId").asLong());
        call(buyer,"POST",PREPAY,Map.of("orderId",left),key(),40907);
        var response=post(buyer,PREPAY,Map.of("batchId",batch));
        String attempt=response.path("paymentAttemptId").asText();
        assertTrue(response.has("wxPay"));
        assertEquals(7480,response.path("amountCents").asLong());
        assertEquals(2,response.path("orderIds").size());
        var event=event(partner.result);
        int calls=partner.queryCount.get();
        assertEquals(204,deliver(event));
        assertEquals(204,deliver(event));
        assertEquals(calls+2,partner.queryCount.get());
        for(long id:List.of(left,right)) {
            var status=get(buyer,"/api/v1/orders/"+id+"/pay-attempt");
            assertEquals(attempt,status.path("paymentAttemptId").asText());
            assertEquals("PAID_CONFIRMED",status.path("attemptState").asText());
            assertEquals(7480,status.path("amountCents").asLong());
        }
        assertEquals(2,db.number("""
            SELECT COUNT(*) FROM wx_app_resolution r JOIN wx_pay_member m USING(club_id,order_id,action_id)
            JOIN wx_pay_group g USING(club_id,group_no) JOIN wx_pay_proof p USING(club_id,group_no)
            JOIN trd_order o USING(club_id,order_id)
            WHERE g.batch_id=? AND g.state='PAID' AND o.channel_trade_no=r.transaction_id
              AND r.signature_digest<>p.signature_digest AND r.second_signature_digest<>p.second_signature_digest
            """,batch));
        assertEquals(7480,db.number("""
            SELECT SUM(l.delta_cents) FROM fin_posting l JOIN wx_pay_member m USING(club_id,action_id)
            JOIN wx_pay_group g USING(club_id,group_no) WHERE g.batch_id=? AND l.delta_cents>0
            """,batch));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM wx_pay_member WHERE order_id=?",left));
    }

    @Test void incoherentSignedChildDoesNotPartiallyPostOrRelease() {
        var orders=basket();
        long batch=orders.path("batchId").asLong();
        String attempt=post(buyer,PREPAY,Map.of("batchId",batch)).path("paymentAttemptId").asText();
        var wrong=partner.result.deepCopy();
        ((ObjectNode)wrong.at("/sub_orders/1/amount")).put("payer_amount",1);
        assertEquals(204,deliver(event(wrong)));
        assertEquals(204,deliver(event(partner.result)));
        var status=get(buyer,ATTEMPT+attempt);
        assertTrue(status.path("reviewRequired").asBoolean());
        assertFalse(status.path("canRetryPay").asBoolean(true));
        assertEquals(2,db.number("SELECT COUNT(*) FROM trd_order WHERE batch_id=? AND paid_at IS NULL AND order_status='WAIT_PAY'",batch));
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order o JOIN wx_app_resolution r USING(club_id,order_id) WHERE o.batch_id=?",batch));
        call(buyer,"POST",PREPAY,Map.of("batchId",batch),key(),40907);
    }

    @Test void lostSubmitAndUnavailableQueryRecoverByOriginalNumberWithoutResend() {
        long order=create();
        partner.losePost=true;
        int sent=partner.postCount.get();
        var start=post(buyer,PREPAY,Map.of("orderId",order));
        String attempt=start.path("paymentAttemptId").asText();
        assertFalse(start.has("wxPay"));
        partner.offline=true;
        assertEquals(204,deliver(event(partner.result)));
        assertEquals("PENDING_CONFIRM",get(buyer,ATTEMPT+attempt).path("attemptState").asText());
        assertFalse(post(buyer,PREPAY,Map.of("orderId",order)).has("wxPay"));
        partner.offline=false;
        forceDue(attempt);
        assertEquals("PAID_CONFIRMED",get(buyer,ATTEMPT+attempt).path("attemptState").asText());
        assertEquals(sent+1,partner.postCount.get());
    }

    private ObjectNode closed(ObjectNode paid) {
        var closed=paid.deepCopy().put("trade_state","CLOSED");
        closed.remove(List.of("success_time","transaction_id"));
        closed.withObject("/amount").put("payer_total",0);
        return closed;
    }

    private void loseSecondGet(String no,String observed) {
        partner.disconnectAt=partner.queryCount.get()+2;
        forceDue(no);
        assertEquals(partner.disconnectAt,partner.queryCount.get());
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_pay_event WHERE group_no=?",no));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_pay_observation WHERE group_no=? AND outcome=?",no,observed));
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_pay_proof WHERE group_no=?",no));
        assertEquals("PENDING_CONFIRM",get(buyer,ATTEMPT+no).path("attemptState").asText());
    }

    @Test void queryOnlyInterruptedEvidenceCannotBeReversedByASecondRound() {
        for(String mode:List.of("PAID_THEN_CLOSED","CLOSED_THEN_PAID","DIFFERENT_TRANSACTION","CLOSED_THEN_NOTICE")) {
            long order=create();
            String no=post(buyer,PREPAY,Map.of("orderId",order)).path("paymentAttemptId").asText();
            ObjectNode paid=partner.result.deepCopy();
            boolean closedFirst=mode.startsWith("CLOSED");
            partner.result=closedFirst?closed(paid):paid;
            loseSecondGet(no,closedFirst?"CLOSED_UNPAID":"PAID");
            if(mode.equals("CLOSED_THEN_NOTICE")) {
                int checks=partner.queryCount.get();
                assertEquals(204,deliver(event(paid)));
                assertEquals(checks,partner.queryCount.get());
            } else {
                partner.result=switch(mode) {
                    case "PAID_THEN_CLOSED" -> closed(paid);
                    case "DIFFERENT_TRANSACTION" -> paid.deepCopy().put("transaction_id","8"+Db.id());
                    default -> paid;
                };
                forceDue(no);
                assertEquals(2,db.number("SELECT COUNT(*) FROM wx_pay_observation WHERE group_no=?",no));
            }
            var held=get(buyer,ATTEMPT+no);
            assertTrue(held.path("reviewRequired").asBoolean());
            assertFalse(held.path("canRetryPay").asBoolean(true));
            assertEquals(0,db.number("SELECT COUNT(*) FROM wx_pay_proof WHERE group_no=?",no));
            assertEquals(0,db.number("SELECT COUNT(*) FROM fin_posting l JOIN fin_action f USING(club_id,action_id) WHERE f.order_id=?",order));
            assertEquals(1,db.number("SELECT COUNT(*) FROM payment_attempt WHERE attempt_no=? AND occupied=1",no));
            call(buyer,"POST",PREPAY,Map.of("orderId",order),key(),40907);
            call(buyer,"POST","/api/v1/orders/"+order+"/cancel",null,key(),40907);
        }
    }

    @Test void matchingFreshQueriesAfterLostSecondResponsePostExactlyOnce() {
        long order=create();
        String no=post(buyer,PREPAY,Map.of("orderId",order)).path("paymentAttemptId").asText();
        loseSecondGet(no,"PAID");
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM wx_pay_observation WHERE group_no=?",no));
        forceDue(no);
        assertEquals(3,db.number("SELECT COUNT(*) FROM wx_pay_observation WHERE group_no=? AND outcome='PAID'",no));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_pay_proof WHERE group_no=? AND outcome='PAID'",no));
        assertEquals("PAID_CONFIRMED",get(buyer,ATTEMPT+no).path("attemptState").asText());
        assertEquals(2,db.number("SELECT COUNT(*) FROM fin_posting l JOIN fin_action f USING(club_id,action_id) WHERE f.order_id=?",order));
    }

    @Test void revokedSessionDuringPartnerCallKeepsFingerprintButWithholdsLaunch() {
        long order=create();
        partner.afterPrepay=()->db.update("UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=107 AND revoked_at IS NULL");
        call(buyer,"POST",PREPAY,Map.of("orderId",order),key(),40100);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM wx_app_prepay_owner k JOIN payment_attempt p USING(club_id,action_id)
             WHERE p.order_id=? AND p.state='PENDING_CONFIRM'
            """,order));
        int count=partner.postCount.get();
        buyer=login("4893512").at(2);
        assertFalse(post(buyer,PREPAY,Map.of("orderId",order)).has("wxPay"));
        assertEquals(count,partner.postCount.get());
        // Finish this query-only group before other orders use the per-test transport.
        forceDue(partner.result.path("out_trade_no").asText());
    }

    @Test void authenticatedLateCaptureAfterConfirmedCloseCannotReopenOrRetry() {
        long order=create();
        String attempt=post(buyer,PREPAY,Map.of("orderId",order)).path("paymentAttemptId").asText();
        var late=event(partner.result);
        partner.result=closed(partner.result);
        forceDue(attempt);
        assertTrue(get(buyer,ATTEMPT+attempt).path("canRetryPay").asBoolean());
        assertEquals(204,deliver(late));
        var after=get(buyer,ATTEMPT+attempt);
        assertTrue(after.path("reviewRequired").asBoolean());
        assertFalse(after.path("canRetryPay").asBoolean(true));
        call(buyer,"POST",PREPAY,Map.of("orderId",order),key(),40907);
        call(buyer,"POST","/api/v1/orders/"+order+"/cancel",null,key(),40907);
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_resolution WHERE order_id=? AND outcome='CLOSED_UNPAID'",order));
        assertEquals(1,db.number("SELECT COUNT(*) FROM trd_order WHERE order_id=? AND paid_at IS NULL AND order_status='WAIT_PAY'",order));
    }
}
