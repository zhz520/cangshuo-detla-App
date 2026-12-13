package cn.cangshuo.delta;

import java.util.*;
import java.net.http.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.annotation.DirtiesContext(
    classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class OrderArchiveTest extends HttpSuite {
    private static final String A="/api/v1/",ARCHIVE=A+"order-archive",M="/merchant-api/v1/";

    private long paid(User buyer) {
        var id=post(buyer,A+"orders",Map.of("skuId",2103,"quantity",1)).get("orderId").asLong();
        var attempt=post(buyer,A+"pay/prepay",Map.of("orderId",id)).get("paymentAttemptId").asText();
        post(buyer,A+"local/pay/"+attempt+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",3990));
        return id;
    }

    private long complete(User buyer) {
        var pro=login("2598374").booster(2);
        long id=paid(buyer);
        call(pro,"PUT",A+"player/duty-status",Map.of("status","ON_DUTY"),key(),200);
        post(pro,A+"player/hall/orders/"+id+"/grab",null);
        post(pro,A+"player/orders/"+id+"/complete",Map.of("detail","交付"));
        post(buyer,A+"orders/"+id+"/accept",null);
        return id;
    }

    private void complain(User buyer,long id) throws Exception {
        var out=new ByteArrayOutputStream();
        out.write(("--boundary\r\nContent-Disposition: form-data; name=\"reason\"\r\n\r\n原单复核\r\n"+
            "--boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"p.png\"\r\nContent-Type: image/png\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
        out.write((byte[])db.one("SELECT content FROM media_file WHERE club_id=2 AND media_id=21").get("content"));
        out.write("\r\n--boundary--\r\n".getBytes(StandardCharsets.UTF_8));
        String retry=key();
        for(int i=0;i<2;i++){
            var response=http.send(request(buyer,A+"orders/"+id+"/complaints?scope=archive").header("Idempotency-Key",retry)
                .header("Content-Type","multipart/form-data; boundary=boundary")
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,response.statusCode(),response.body());
        }
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM order_complaint c JOIN media_file m ON m.club_id=c.club_id AND m.media_id=c.evidence_media_id
              WHERE c.club_id=2 AND c.order_id=? AND c.customer_user_id=107 AND c.state='OPEN'
              AND m.owner_user_id=107 AND m.scope='EVIDENCE' AND m.public_path IS NULL
            """,id));
    }

    @Test void originalBuyerAfterLeavingCanAppealAndRequestOnlyAnOriginalRouteReview() throws Exception {
        User buyer=login("4893512"),manager=login("3902785").merchant(2),finalReviewer=login("5371692").merchant(2);
        long order=complete(buyer);
        String details=ARCHIVE+"/2/"+order,base=A+"orders/"+order;
        String path=base+"/refunds?scope=archive",appeal=base+"/complaints/appeal";
        var input=Map.of("amountCents",100,"reason","部分退费");
        assertFalse(get(buyer,details).get("canApply").asBoolean());
        call(buyer,"POST",path,input,key(),40301);
        call(buyer,"DELETE",A+"my-clubs/2",null,key(),200);
        db.update("UPDATE usr_account SET age_status='MINOR' WHERE user_id=107");
        db.update("UPDATE club_tenant SET wechat_pay_enabled=0 WHERE club_id=2");
        db.update("UPDATE pay_config_version SET state='RETIRED' WHERE club_id=2 AND config_version=1");
        var rows=get(buyer.at(1),ARCHIVE).get("items");
        assertTrue(rows.findValues("orderId").stream().anyMatch(n->n.asLong()==order));
        assertTrue(get(buyer,details).get("canApply").asBoolean());
        call(buyer,"GET",base,null,null,40301);
        call(buyer,"POST",base+"/refunds",input,key(),40301);
        call(buyer.at(3),"GET",details,null,null,40301);
        call(buyer.at(3),"POST",path,input,key(),40400);
        call(manager.at(2),"POST",path,input,key(),40400);
        call(buyer,"POST",path,Map.of("amountCents",1.25,"reason","部分退费"),key(),40000);
        call(buyer,"POST",path,Map.of("amountCents",3991,"reason","全部"),key(),40905);
        complain(buyer,order);
        assertFalse(get(buyer,details).get("canApply").asBoolean());
        call(buyer,"POST",path,input,key(),40907);
        var resolve=M+"complaints/"+order+"/resolve";
        call(manager,"POST",resolve,Map.of("reason","原单","refundCents",1.25),key(),40000);
        call(manager,"POST",resolve,Map.of("reason","原单","refundCents",new java.math.BigInteger("9223372036854775808")),key(),40000);
        call(manager,"POST",resolve,Map.of("reason","原单","refundCents",1),key(),40907);
        assertEquals("OPEN",get(buyer,details).get("complaintState").asText());
        post(manager,resolve,Map.of("reason","已处理"));
        var resolved=get(buyer,details);
        assertTrue(resolved.get("canAppeal").asBoolean());
        assertEquals("NO_REFUND_REQUEST",resolved.get("complaintOutcome").asText());
        assertFalse(resolved.toString().contains("已处理"));
        assertEquals("APPEALED",post(buyer,appeal,null).get("state").asText());
        post(manager,resolve,Map.of("reason","再次核实"));
        call(buyer,"POST",appeal,null,key(),40907);
        String first=key(),second=key();
        var one=submit(buyer,path,input,first);
        var two=submit(buyer,path,input,second);
        var a=json.readTree(one.get(15,java.util.concurrent.TimeUnit.SECONDS).body());
        var b=json.readTree(two.get(15,java.util.concurrent.TimeUnit.SECONDS).body());
        assertEquals(List.of(200,40907),java.util.stream.Stream.of(a,b).map(r->r.path("code").asInt()).sorted().toList());
        boolean won=a.path("code").asInt()==200;
        String retry=won?first:second;
        long rid=(won?a:b).get("data").get("refundId").asLong();
        call(buyer,"POST",path,Map.of("amountCents",101,"reason","部分退费"),retry,40900);
        assertEquals(1,db.number("SELECT COUNT(*) FROM trd_order_refund WHERE club_id=2 AND order_id=?",order));
        assertEquals(rid,call(buyer,"POST",path,input,retry,200).get("refundId").asLong());
        call(buyer,"POST",path,input,key(),40907);
        String progress=A+"my/refunds/"+rid;
        call(manager.at(2),"GET",progress,null,null,40400);
        assertEquals("WAIT_CS_REVIEW",get(buyer,progress).get("status").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM refund_leg WHERE club_id=2 AND refund_id=?",rid));
        post(manager,M+"refunds/"+rid+"/cs-review",Map.of("approve",true));
        assertEquals("WAIT_MANAGER_APPROVE",get(buyer,progress).get("status").asText());
        post(finalReviewer,M+"refunds/"+rid+"/approve-online",Map.of("approve",true));
        assertEquals("SUCCEEDED",get(buyer,progress).get("status").asText());
        assertEquals(100,get(buyer,details).get("refundedCents").asLong());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM fin_action f JOIN trd_order o USING(club_id,order_id)
              WHERE f.club_id=2 AND f.order_id=? AND f.kind='CUSTOMER_REFUND' AND f.amount_cents=100
              AND f.parent_no=o.paid_attempt_no AND f.config_version=o.paid_config_version AND f.receiver_ref=o.sub_mchid
            """,order));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_account u JOIN club_member_binding b USING(user_id)
              WHERE u.user_id=107 AND b.club_id=2 AND b.member_status='LEFT' AND u.last_active_club_id=0
            """));
        call(buyer,"GET",base,null,null,40301);
    }

    private java.util.concurrent.CompletableFuture<HttpResponse<String>> submit(
            User buyer,String path,Object body,String key) throws Exception {
        return http.sendAsync(request(buyer,path).header("Idempotency-Key",key).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(),HttpResponse.BodyHandlers.ofString());
    }

    @Test void aJoinedBuyerWithVerifiedPaymentStillNeedsTwoReviewsAfterAMonetaryVerdict() {
        User buyer=login("4893512"),manager=login("3902785").merchant(2);
        long order=complete(buyer);
        post(buyer,A+"orders/"+order+"/complaints",Map.of("reason","需要复核"));
        String resolve=M+"complaints/"+order+"/resolve";
        var input=Map.of("reason","复核","refundCents",1);
        call(manager,"POST",resolve,Map.of("reason","复核","refundCents",3991),key(),40905);
        var rid=post(manager,resolve,input).get("refundId").asLong();
        assertTrue(rid>0);
        assertEquals("REFUND_REQUESTED",get(buyer,ARCHIVE+"/2/"+order).get("complaintOutcome").asText());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM trd_order_refund WHERE club_id=2 AND order_id=? AND refund_id=?
                AND customer_user_id=107 AND refund_status='WAIT_CS_REVIEW' AND refund_amount_cents=1
            """,order,rid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM refund_leg WHERE club_id=2 AND refund_id=?",rid));
    }

    @Test void aBlockedMinorCanRequestOnlyAnOriginalRouteReviewBeforeSettlement() {
        User buyer=login("4893512"),manager=login("3902785").merchant(2),finalReviewer=login("5371692").merchant(2);
        var pro=login("2598374").booster(2);
        long order=paid(buyer),other=paid(buyer);
        call(pro,"PUT",A+"player/duty-status",Map.of("status","ON_DUTY"),key(),200);
        post(pro,A+"player/hall/orders/"+other+"/grab",null);
        db.update("UPDATE usr_account SET age_status='MINOR' WHERE user_id=107");
        db.update("UPDATE club_member_binding SET member_status='BLOCKED' WHERE club_id=2 AND user_id=107");
        String details=ARCHIVE+"/2/"+order,base=A+"orders/"+order;
        String path=base+"/refunds?scope=archive",otherPath=A+"orders/"+other+"/refunds?scope=archive";
        var input=Map.of("amountCents",3990,"reason","本人原路退费");
        call(buyer,"GET",base,null,null,40301);
        call(buyer,"POST",base+"/refunds",input,key(),40301);
        call(manager.at(2),"POST",path,input,key(),40400);
        call(buyer.at(3),"POST",path,input,key(),40400);
        assertTrue(get(buyer,ARCHIVE+"/2/"+other).get("canApply").asBoolean());
        post(pro,A+"player/orders/"+other+"/complete",Map.of("detail","服务交付"));
        assertTrue(get(buyer,ARCHIVE+"/2/"+other).get("canApply").asBoolean());
        db.update("UPDATE trd_order SET settled_status='PENDING' WHERE club_id=2 AND order_id=?",other);
        call(buyer,"POST",otherPath,input,key(),40907);
        db.update("UPDATE trd_order SET settled_status='UNSETTLED',refunded_online_cents=1 WHERE club_id=2 AND order_id=?",other);
        call(buyer,"POST",otherPath,Map.of("amountCents",1,"reason","原路"),key(),40907);
        db.update("UPDATE trd_order SET refunded_online_cents=0 WHERE club_id=2 AND order_id=?",other);
        assertEquals(1,db.update("""
            INSERT INTO player_earning(club_id,order_id,player_profile_id,rate_bps,earned_cents)
            SELECT club_id,order_id,player_profile_id,share_bps,1 FROM order_player WHERE club_id=2 AND order_id=?
            """,other));
        call(buyer,"POST",otherPath,input,key(),40907);
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order_refund WHERE club_id=2 AND order_id=?",other));

        var item=get(buyer,details);
        assertEquals("WAIT_GRAB",item.get("status").asText());
        assertTrue(item.get("canApply").asBoolean());
        long rid=post(buyer,path,input).get("refundId").asLong();
        String progress=A+"my/refunds/"+rid;
        assertEquals("WAIT_CS_REVIEW",get(buyer,progress).get("status").asText());
        assertFalse(get(buyer,details).get("canApply").asBoolean());
        post(manager,M+"refunds/"+rid+"/cs-review",Map.of("approve",true));
        assertEquals("WAIT_MANAGER_APPROVE",get(buyer,progress).get("status").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM refund_leg WHERE club_id=2 AND refund_id=?",rid));
        post(finalReviewer,M+"refunds/"+rid+"/approve-online",Map.of("approve",true));
        assertEquals("SUCCEEDED",get(buyer,progress).get("status").asText());
        assertEquals("REFUNDED",get(buyer,details).get("status").asText());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM fin_action a JOIN trd_order o USING(club_id,order_id)
            WHERE o.club_id=2 AND o.order_id=? AND a.kind='CUSTOMER_REFUND' AND a.state='SUCCESS'
              AND a.parent_no=o.paid_attempt_no AND a.amount_cents=o.pay_amount_cents
            """,order));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_account u JOIN club_member_binding b USING(user_id)
            WHERE u.user_id=107 AND b.club_id=2 AND b.member_status='BLOCKED' AND u.age_status='MINOR'
            """));
        call(buyer,"GET",base,null,null,40301);
    }

    @Test void unverifiedHistoricalPaymentRemainsIneligibleForRefundAndNotEnumerableByOtherBuyers() {
        var buyer=login("3902785");
        db.update("UPDATE club_member_binding SET member_status='BLOCKED' WHERE club_id=2 AND user_id=102");
        String detail=ARCHIVE+"/2/502";
        call(GUEST,"GET",ARCHIVE,null,null,40100);
        call(login("7539264").at(2),"GET",detail,null,null,40400);
        call(buyer,"GET",ARCHIVE+"?after=503",null,null,40400);
        var item=get(buyer,detail);
        assertEquals(502,item.get("orderId").asLong());
        assertFalse(item.get("canApply").asBoolean());
        assertFalse(item.has("receiver_ref") || item.has("customer_user_id") || item.has("service_fields"));
        call(buyer,"POST",A+"orders/502/refunds?scope=archive",Map.of("amountCents",1,"reason","退费"),key(),40907);
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order_refund WHERE club_id=2 AND order_id=502"));
    }
}
