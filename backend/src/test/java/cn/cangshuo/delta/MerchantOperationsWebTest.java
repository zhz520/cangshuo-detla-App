package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;

// Exercise both independent Web audiences through the real HTTP gateway. Only an
// App user can enter the isolated payment simulator and confirm the buyer's order.
class MerchantOperationsWebTest extends HttpSuite {
    private static final String M="/merchant-api/v1/",P="/platform-api/v1/ops/payment-change-requests";
    private static final String REQUESTS=M+"payment-change-requests";

    private HttpRequest.Builder merchant(String token,long club,String path) {
        var b=HttpRequest.newBuilder(URI.create(base()+path)).header("X-Client-Type","MERCHANT_WEB")
            .header("X-Workspace-Mode","MERCHANT_MODE").header("X-App-Version","1.0");
        if(token!=null)b.header("Authorization","Bearer "+token);
        if(club!=0)b.header("X-Club-Id",Long.toString(club));
        return b;
    }
    private JsonNode send(HttpRequest.Builder request,Object body,String idem,int code) throws Exception {
        if(body!=null)request.header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        if(idem!=null)request.header("Idempotency-Key",idem);
        var built=request.build();
        var r=http.send(built,HttpResponse.BodyHandlers.ofString());
        var data=json.readTree(r.body());
        assertEquals(code,data.path("code").asInt(),r.uri().getPath()+":"+data.path("message"));
        assertEquals(code==200?200:code/100,r.statusCode());
        return WebFixtureCookies.merchantBody(data.path("data"),built.uri().getPath(),r);
    }
    private JsonNode read(String token,String path,int code) throws Exception {
        return send(merchant(token,2,path),null,null,code);
    }
    private JsonNode postWeb(String token,String path,Object body,String idem,int code) throws Exception {
        return send(merchant(token,2,path),body,idem,code);
    }
    private String web(String id) throws Exception {
        return send(merchant(null,0,M+"auth/password-login"),Map.of("shortId",id,"password",LocalMysql.PASSWORD),
            key(),200).required("token").asText();
    }
    private static Object proxy(String buyer,int amount) {
        return Map.of("bossShortId",buyer,"item",Map.of("skuId","2101","quantity",1,"expectedCents",Integer.toString(amount)));
    }
    private long pay(String owner,User buyer) throws Exception {
        String path=M+"orders/proxy",idem=key();
        var order=postWeb(owner,path,proxy("4893512",1990),idem,200);
        String id=order.required("orderId").textValue();
        assertNotNull(id);
        assertEquals(id,postWeb(owner,path,proxy("4893512",1990),idem,200).required("orderId").textValue());
        postWeb(owner,path,proxy("4893512",1991),idem,40900);
        long oid=Long.parseLong(id);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM trd_order o JOIN order_contract c USING(club_id,order_id)
            WHERE o.club_id=2 AND o.order_id=? AND o.customer_user_id=107 AND o.order_status='WAIT_PAY'
                AND c.client_type='APP_ANDROID' AND o.pay_amount_cents=1990
            """,oid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=2 AND order_id=?",oid));
        var input=Map.of("orderId",oid);
        var other=login("5371692");
        call(other,"POST","/api/v1/pay/prepay",input,key(),40400);
        call(other,"GET","/api/v1/orders/"+oid,null,null,40400);
        call(login("3902785"),"POST","/api/v1/pay/prepay",input,key(),40400);
        send(merchant(owner,2,"/api/v1/pay/prepay").setHeader("X-Workspace-Mode","PLAYER_MODE"),input,key(),40302);
        assertEquals("WAIT_PAY",get(buyer,"/api/v1/orders/"+oid).required("status").asText());
        String attempt=post(buyer,"/api/v1/pay/prepay",input).required("paymentAttemptId").asText();
        var event=Map.of("state","PAID_CONFIRMED","amountCents",1990);
        String result="/api/v1/local/pay/"+attempt+"/confirm";
        call(other,"POST",result,event,key(),40400);
        assertEquals("WAIT_GRAB",post(buyer,result,event).required("orderStatus").asText());
        return oid;
    }

    @Test void androidRecipientOnlyRefundReviewAndLockCohortNeverMultiplyMoney() throws Exception {
        String owner=web("3902785"),peer=web("5371692"),path=M+"orders/proxy";
        var buyer=login("4893512");
        postWeb(peer,path,proxy("4893512",1990),key(),40302);
        postWeb(owner,path,proxy("4893512",1991),key(),40907);
        postWeb(owner,path,proxy("7539264",1990),key(),40400);
        postWeb(owner,path,proxy("3902785",1990),key(),40302);
        db.update("UPDATE sku_admission SET revoked_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND sku_id=2101");
        try {postWeb(owner,path,proxy("4893512",1990),key(),40320);}
        finally {db.update("UPDATE sku_admission SET revoked_at=NULL WHERE club_id=2 AND sku_id=2101");}
        db.update("UPDATE club_payment_sub_merchant SET ps_circuit_broken=1 WHERE club_id=2");
        try {postWeb(owner,path,proxy("4893512",1990),key(),40203);}
        finally {db.update("UPDATE club_payment_sub_merchant SET ps_circuit_broken=0 WHERE club_id=2");}
        for(String id:List.of("4893512","5371692"))
            postWeb(owner,M+"cs-locks",Map.of("bossShortId",id),key(),200);
        postWeb(peer,M+"cs-locks",Map.of("bossShortId","4893512"),key(),40902);
        long first=pay(owner,buyer);
        assertNotEquals(first,pay(owner,buyer));
        // Two purchases by one current member count as one conversion. A club 3
        // binding carrying the same source string must never enter this cohort.
        var joinedAt=db.one("SELECT joined_at FROM club_member_binding WHERE club_id=2 AND user_id=107").get("joined_at");
        db.update("UPDATE club_member_binding SET source_invite_code='潮汐AB8' WHERE (club_id=2 AND user_id IN (104,107)) OR (club_id=3 AND user_id=108)");
        try {
            var channel=only(read(owner,M+"invite-codes",200),"code","潮汐Ab8");
            assertEquals(2,channel.required("currentMembers").asInt());
            assertEquals(1,channel.required("paidMembers").asInt());
            assertEquals(5000,channel.required("conversionBps").asInt());
            db.update("UPDATE club_member_binding SET joined_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND user_id=107");
            assertEquals(0,only(read(owner,M+"invite-codes",200),"code","潮汐Ab8").required("paidMembers").asInt());
        } finally {
            db.update("UPDATE club_member_binding SET joined_at=? WHERE club_id=2 AND user_id=107",joinedAt);
            db.update("UPDATE club_member_binding SET source_invite_code='' WHERE source_invite_code='潮汐AB8' AND user_id IN (104,107,108)");
        }
        assertTrue(only(read(owner,M+"invite-codes",200),"code","潮汐Ab8").required("conversionBps").isNull());
        var grants=db.one("SELECT permissions_json FROM club_role WHERE club_id=2 AND role_id=302").get("permissions_json");
        db.update("UPDATE club_role SET permissions_json=JSON_ARRAY('catalog.read') WHERE club_id=2 AND role_id=302");
        try {
            assertFalse(only(read(peer,M+"invite-codes",200),"code","潮汐Ab8").has("paidMembers"));
        } finally {
            db.update("UPDATE club_role SET permissions_json=? WHERE club_id=2 AND role_id=302",grants);
        }
        long rid=post(buyer,"/api/v1/orders/"+first+"/refunds",Map.of("amountCents",100,"reason","部分退费"))
            .required("refundId").asLong();
        var approve=Map.of("approve",true);
        String refund=M+"refunds/"+rid;
        refundDecision(owner,rid,true,true);
        refundDecision(peer,rid,false,false);
        var nativeRow=only(get(login("3902785").merchant(2),M+"refunds"),"refundId",rid);
        assertFalse(nativeRow.has("canApprove"));
        assertFalse(nativeRow.has("canReject"));
        postWeb(owner,refund+"/cs-review",approve,key(),200);
        refundDecision(owner,rid,false,false);
        refundDecision(peer,rid,true,true);
        postWeb(owner,refund+"/approve-online",approve,key(),40905);
        String nonce=key();
        for(int i=0;i<2;i++)postWeb(peer,refund+"/approve-online",approve,nonce,200);
        var detail=read(owner,M+"orders/"+first,200);
        assertEquals("100",detail.required("returnedCents").asText());
        assertEquals("ONLINE_ORIGINAL",detail.at("/refunds/0/mode").asText());
        assertEquals("CUSTOMER_REFUND",detail.at("/refundLegs/0/leg").asText());
        assertEquals("SUCCESS",detail.at("/refundLegs/0/state").asText());
        assertTrue(detail.path("timeline").toString().contains("REFUND_SUCCEEDED"));
        assertFalse(detail.has("customerUserId"));
        assertTrue(detail.at("/refunds/0/feeReturnCents").isTextual());
        assertFalse(read(peer,M+"orders/"+first,200).at("/refunds/0").has("feeReturnCents"));
        var today=db.jdbcTime().plusHours(8).toLocalDate();
        String when="?from="+today.minusDays(1)+"&to="+today+"&commissionBps=1000";
        String report=M+"reports/cs";
        var stats=read(owner,report+when,200);
        assertTrue(stats.required("canExport").asBoolean());
        var row=stats.at("/items/0");
        assertEquals(2,row.required("orders").asInt());
        assertEquals(2,row.required("lockCount").asInt());
        assertEquals(1,row.required("converted").asInt());
        assertEquals(5000,row.required("conversionBps").asInt());
        assertEquals("3880",row.required("netCents").asText());
        assertEquals("388",row.required("estimatedCommissionCents").asText());
        assertFalse(stats.toString().contains("bossShortId"));
        read(peer,report+when,40302);
        read(owner,report+"?from="+today.minusDays(93)+"&to="+today,40000);
        read(owner,report+"?from="+today+"&to="+today+"&commissionBps=10001",40000);
        String csv=report+".csv"+when;
        db.update("UPDATE club_staff SET staff_name=' =1+1' WHERE club_id=2 AND staff_id=201");
        try {
            var file=http.send(merchant(owner,2,csv).build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,file.statusCode());
            assertTrue(file.body().contains("' =1+1"));
            assertTrue(file.body().contains(",3880,"));
            assertFalse(file.body().contains("4893512"));
        } finally {db.update("UPDATE club_staff SET staff_name='听潮' WHERE club_id=2 AND staff_id=201");}
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,202,301)");
        try {
            assertFalse(read(peer,report+when,200).required("canExport").asBoolean());
            read(peer,csv,40302);
        } finally {db.update("DELETE FROM club_staff_role_rel WHERE club_id=2 AND staff_id=202 AND role_id=301");}
    }

    @Test void boundedOrderSearchAnonymousModerationAndRealMediaUnpublishing() throws Exception {
        String owner=web("3902785"),peer=web("5371692");
        var list=read(owner,M+"orders/search?status=COMPLETED&orderNo=LOCAL-503&playerId=210&productId=211&urgent=false",200);
        assertEquals(1,list.required("items").size());
        assertEquals("503",list.at("/items/0/orderId").textValue());
        assertEquals(0,read(owner,M+"orders/search?orderNo=LOCAL-501",200).required("items").size());
        send(merchant(owner,3,M+"orders/search"),null,null,40301);
        read(owner,M+"orders/search?size=101",40000);
        read(owner,M+"orders/search?status=OTHER",40000);
        read(owner,M+"orders/501",40400);
        assertEquals(3,read(owner,M+"orders/503",200).at("/timeline/items").size());
        read(peer,M+"players/terms",40302);
        assertEquals("210",read(owner,M+"players/terms?playerId=210",200).at("/items/0/playerId").asText());
        read(peer,M+"finance/recovery",40302);
        assertTrue(read(owner,M+"finance/recovery",200).required("items").isArray());
        read(peer,M+"reviews",40302);
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
            SELECT 2,78801,107,'REVIEW',mime_type,content FROM media_file WHERE club_id=2 AND media_id=21
            """);
        db.update("UPDATE player_review SET photos=JSON_ARRAY(78801) WHERE club_id=2 AND order_id=503");
        var reviews=read(owner,M+"reviews?stars=5&playerId=210",200);
        assertEquals(2,reviews.required("items").size());
        String pictured=null,other=null;
        for(var review:reviews.required("items")) {
            for(String property:List.of("customer","customerId","customerUserId","nickname","orderId","photos","mediaId"))
                assertFalse(review.has(property));
            String ref=review.required("reviewRef").asText();
            assertTrue(ref.matches("[0-9a-f]{64}"));
            boolean hasPhoto=review.required("photoCount").asInt()==1;
            assertTrue(review.required("canHide").isBoolean());
            assertEquals(hasPhoto,review.required("canHide").asBoolean());
            if(hasPhoto)pictured=ref;else other=ref;
        }
        assertNotNull(pictured);
        assertNotNull(other);
        String prefix=M+"reviews/"+pictured+"/",image=prefix+"media/0";
        assertEquals(200,http.send(merchant(owner,2,image).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        read(owner,prefix+"media/1",40400);
        read(owner,M+"reviews/503/media/0",40400);
        var body=Map.of("reason","PERSONAL_INFO");
        postWeb(owner,M+"reviews/"+other+"/hide",body,key(),40302);
        postWeb(owner,M+"reviews/503/hide",body,key(),40400);
        postWeb(peer,prefix+"hide",body,key(),40302);
        assertFalse(read(peer,M+"orders/503",200).at("/players/0").has("shareBps"));
        assertTrue(read(owner,M+"orders/503",200).at("/players/0").has("shareBps"));
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,202,303)");
        try {
            var peerList=read(peer,M+"reviews?stars=5",200);
            assertEquals(2,peerList.required("items").size());
            assertFalse(peerList.toString().contains(pictured));
            for(var own:peerList.required("items")) {
                assertTrue(own.required("canHide").isBoolean());
                assertFalse(own.required("canHide").asBoolean());
            }
            read(peer,image,40400);
            postWeb(peer,prefix+"hide",body,key(),40400);
            postWeb(peer,M+"reviews/"+peerList.at("/items/0/reviewRef").asText()+"/hide",body,key(),40302);
        } finally {db.update("DELETE FROM club_staff_role_rel WHERE club_id=2 AND staff_id=202 AND role_id=303");}
        postWeb(owner,prefix+"hide",body,null,40002);
        String k=key();
        var first=postWeb(owner,prefix+"hide",body,k,200);
        assertFalse(first.has("orderId"));
        assertEquals(first,postWeb(owner,prefix+"hide",body,k,200));
        postWeb(owner,prefix+"hide",Map.of("reason","SPAM"),k,40900);
        read(owner,image,40400);
        assertEquals(1,read(owner,M+"reviews?stars=5",200).required("items").size());
        assertEquals(1,db.number("SELECT COUNT(*) FROM merchant_audit WHERE club_id=2 AND action='HIDE_REVIEW' AND target_id=503"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM player_review WHERE club_id=1 AND order_id=501 AND published_at IS NOT NULL"));
    }

    private JsonNode only(JsonNode rows,String idKey,Object id) {
        for(var row:rows)if(row.path(idKey).asText().equals(id.toString()))return row;
        throw new AssertionError("Missing scoped row");
    }

    private boolean hint(String token,String relative,String key,Object id,String field) throws Exception {
        var row=only(read(token,M+relative,200),key,id);
        for(String identity:List.of("userId","buyerUserId","customerUserId","participantUserId","requesterUserId"))
            assertFalse(row.has(identity),identity);
        assertTrue(row.required(field).isBoolean(),field);
        return row.required(field).booleanValue();
    }

    @org.springframework.test.annotation.DirtiesContext(methodMode=org.springframework.test.annotation.DirtiesContext.MethodMode.BEFORE_METHOD)
    @Test void realActorBoundHintsRejectOwnFulfilmentComplaintDepositAndPlayerActions() throws Exception {
        String owner=web("3902785"),peer=web("5371692");
        var appPeer=login("5371692");
        var player=appPeer.booster(2);
        var buyer=login("4893512");
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,202,301),(2,202,303)");
        try {
            assertTrue(hint(owner,"players","playerId",210,"canManage"));
            assertFalse(hint(peer,"players","playerId",210,"canManage"));
            assertFalse(only(get(appPeer.merchant(2),M+"players"),"playerId",210).has("canManage"));
            postWeb(peer,M+"players/210/review",Map.of("action","FREEZE","reason","例行核对"),key(),40302);

            db.update("UPDATE club_player_profile SET deposit_required_cents=500 WHERE club_id=2 AND player_profile_id=210");
            String booster="/api/v1/player/";
            String deposit=post(player,booster+"deposits/pay-prepay",null).required("depositId").asText();
            assertEquals("WAIT_AUDIT",post(player,booster+"deposits/"+deposit+"/refund-apply",null).required("status").asText());
            assertTrue(hint(owner,"deposits","depositNo",deposit,"canReview"));
            assertFalse(hint(peer,"deposits","depositNo",deposit,"canReview"));
            assertFalse(only(get(appPeer.merchant(2),M+"deposits"),"depositNo",deposit).has("canReview"));
            for(boolean approve:List.of(true,false))
                postWeb(peer,M+"deposits/"+deposit+"/review",Map.of("approve",approve),key(),40302);
            assertEquals("REFUNDED",postWeb(owner,M+"deposits/"+deposit+"/review",Map.of("approve",true),key(),200)
                .required("status").asText());
            db.update("UPDATE club_player_profile SET deposit_required_cents=0 WHERE club_id=2 AND player_profile_id=210");
            call(player,"PUT",booster+"duty-status",Map.of("status","ON_DUTY"),key(),200);

            long order=pay(owner,buyer);
            postWeb(owner,M+"orders/"+order+"/assign",Map.of("playerId","210"),key(),200);
            long replacement=post(player,booster+"orders/"+order+"/replace-all",Map.of("reason","转交","retainedBps",3000))
                .required("requestId").asLong();
            assertTrue(hint(owner,"replacements","requestId",replacement,"canReview"));
            assertFalse(hint(owner,"replacements","requestId",replacement,"needsStaleResolution"));
            assertFalse(hint(peer,"replacements","requestId",replacement,"canReview"));
            assertFalse(only(get(appPeer.merchant(2),M+"replacements"),"requestId",replacement).has("canReview"));
            var decision=Map.of("approve",false,"reason","保持当前安排");
            postWeb(peer,M+"replacements/"+replacement+"/review",decision,key(),40302);
            assertEquals("REJECTED",postWeb(owner,M+"replacements/"+replacement+"/review",decision,key(),200).required("status").asText());
            long stalled=post(player,booster+"orders/"+order+"/replace-all",Map.of("reason","转交","retainedBps",3000))
                .required("requestId").asLong();
            // Simulate an older queued request left pending when fulfilment moved on.
            db.update("UPDATE trd_order SET order_status='WAIT_CONFIRM' WHERE club_id=2 AND order_id=?",order);
            assertTrue(hint(owner,"replacements","requestId",stalled,"canReview"));
            assertTrue(hint(owner,"replacements","requestId",stalled,"needsStaleResolution"));
            assertFalse(hint(peer,"replacements","requestId",stalled,"canReview"));
            assertFalse(hint(peer,"replacements","requestId",stalled,"needsStaleResolution"));
            postWeb(peer,M+"replacements/"+stalled+"/review",decision,key(),40302);
            assertEquals("STALE",postWeb(owner,M+"replacements/"+stalled+"/review",decision,key(),200).required("status").asText());
            assertEquals("WAIT_CONFIRM",db.one("SELECT order_status FROM trd_order WHERE club_id=2 AND order_id=?",order).get("order_status"));
            db.update("UPDATE trd_order SET order_status='SERVING' WHERE club_id=2 AND order_id=?",order);

            String ownOrder="/api/v1/orders/"+order;
            post(buyer,ownOrder+"/complaints",Map.of("reason","请核实服务"));
            assertTrue(hint(owner,"complaints","orderId",order,"canResolve"));
            assertFalse(hint(peer,"complaints","orderId",order,"canResolve"));
            assertFalse(only(get(appPeer.merchant(2),M+"complaints"),"orderId",order).has("canResolve"));
            var verdict=Map.of("reason","已沟通");
            postWeb(peer,M+"complaints/"+order+"/resolve",verdict,key(),40302);
            postWeb(owner,M+"complaints/"+order+"/resolve",verdict,key(),200);

            long refund=post(buyer,ownOrder+"/refunds",Map.of("reason","部分退款","amountCents",100))
                .required("refundId").asLong();
            // Peer now holds BOTH review permissions, so only recusal hides the action.
            refundDecision(owner,refund,true,true);
            refundDecision(peer,refund,false,false);
            postWeb(peer,M+"refunds/"+refund+"/cs-review",Map.of("approve",true),key(),40302);
            postWeb(owner,M+"refunds/"+refund+"/cs-review",Map.of("approve",true),key(),200);
            refundDecision(peer,refund,false,false);
            refundDecision(owner,refund,false,false);
        } finally {
            db.update("DELETE FROM club_staff_role_rel WHERE club_id=2 AND staff_id=202 AND role_id IN (301,303)");
        }
    }

    private void refundDecision(String token,long refund,boolean approve,boolean reject) throws Exception {
        var row=only(read(token,M+"refunds",200),"refundId",refund);
        for(String hidden:List.of("canReview","customerUserId","buyerUserId","participantUserId"))
            assertFalse(row.has(hidden));
        assertTrue(row.required("canApprove").isBoolean());
        assertTrue(row.required("canReject").isBoolean());
        assertEquals(approve,row.required("canApprove").booleanValue());
        assertEquals(reject,row.required("canReject").booleanValue());
    }

    @org.springframework.test.annotation.DirtiesContext(methodMode=org.springframework.test.annotation.DirtiesContext.MethodMode.BEFORE_METHOD)
    @Test void refundRejectionRemainsAvailableAfterExpiryAndInitialReviewerRevocation() throws Exception {
        String owner=web("3902785"),peer=web("5371692");
        var buyer=login("4893512");
        long oid=pay(owner,buyer);
        String application="/api/v1/orders/"+oid+"/refunds";
        var request=Map.of("amountCents",100,"reason","已沟通取消部分服务");
        var yes=Map.of("approve",true);
        var no=Map.of("approve",false);
        long expired=post(buyer,application,request).required("refundId").asLong();
        db.update("UPDATE trd_order SET paid_at=UTC_TIMESTAMP(3)-INTERVAL 400 DAY WHERE club_id=2 AND order_id=?",oid);
        refundDecision(owner,expired,false,true);
        refundDecision(peer,expired,false,false);
        String initial=M+"refunds/"+expired+"/cs-review";
        postWeb(owner,initial,yes,key(),40907);
        assertEquals("REJECTED",postWeb(owner,initial,no,key(),200).required("status").asText());
        db.update("UPDATE trd_order SET paid_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND order_id=?",oid);
        long revoked=post(buyer,application,request).required("refundId").asLong();
        postWeb(owner,M+"refunds/"+revoked+"/cs-review",yes,key(),200);
        refundDecision(peer,revoked,true,true);
        long aged=post(buyer,application,request).required("refundId").asLong();
        postWeb(owner,M+"refunds/"+aged+"/cs-review",yes,key(),200);
        db.update("UPDATE trd_order SET paid_at=UTC_TIMESTAMP(3)-INTERVAL 400 DAY WHERE club_id=2 AND order_id=?",oid);
        refundDecision(peer,aged,false,true);
        String outOfWindow=M+"refunds/"+aged+"/approve-online";
        postWeb(peer,outOfWindow,yes,key(),40907);
        assertEquals("REJECTED",postWeb(peer,outOfWindow,no,key(),200).required("status").asText());
        db.update("UPDATE trd_order SET paid_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND order_id=?",oid);
        assertEquals(1,db.update("DELETE FROM club_staff_role_rel WHERE club_id=2 AND staff_id=201 AND role_id=301"));
        try {
            refundDecision(peer,revoked,false,true);
            String terminal=M+"refunds/"+revoked+"/approve-online";
            postWeb(peer,terminal,yes,key(),40302);
            String nonce=key();
            var rejection=postWeb(peer,terminal,no,nonce,200);
            assertEquals("REJECTED",rejection.required("status").asText());
            assertEquals(rejection,postWeb(peer,terminal,no,nonce,200));
            refundDecision(peer,revoked,false,false);
            assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=2 AND order_id=? AND kind='CUSTOMER_REFUND'",oid));
        }finally {
            db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,201,301)");
        }
    }

    private long uploadValidApplicationImage(User applicant,String format) throws Exception {
        var body=new java.io.ByteArrayOutputStream();
        var image=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB);
        image.setRGB(1,1,0x122334);
        String boundary="proof-"+key();
        body.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"proof."+format+"\"\r\n"
            +"Content-Type: image/"+format+"\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertTrue(javax.imageio.ImageIO.write(image,format,body));
        body.write(("\r\n--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        var response=http.send(request(applicant,"/api/v1/media?scope=EVIDENCE")
            .header("Idempotency-Key",key()).header("Content-Type","multipart/form-data; boundary="+boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());
        var result=json.readTree(response.body());
        assertEquals(200,result.required("code").asInt());
        return result.at("/data/mediaId").asLong();
    }

    @org.springframework.test.annotation.DirtiesContext(methodMode=org.springframework.test.annotation.DirtiesContext.MethodMode.BEFORE_METHOD)
    @Test void approvalWriterRequiresRegisteredPrivateApplicantPngOrJpegButCanRejectMalformedProof() throws Exception {
        String owner=web("3902785");
        var applicant=login("5371692").at(2);
        long proof=uploadValidApplicationImage(applicant,"png"),jpeg=uploadValidApplicationImage(applicant,"jpeg");
        db.update("""
            INSERT INTO club_invite_code(code_id,club_id,invite_code_display,invite_code_norm,target_role,max_uses,created_by)
            VALUES(97801,2,'例行复核','REVIEWFIX97801','BOOSTER',1,102)
            """);
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count)
            SELECT 2,97801,104,'STORE',mime_type,content,sha256,bytes_count FROM media_file WHERE club_id=2 AND media_id=?
            UNION ALL SELECT 2,97802,104,'EVIDENCE','audio/wav',content,sha256,bytes_count FROM media_file WHERE club_id=2 AND media_id=?
            UNION ALL SELECT 2,97803,104,'EVIDENCE',mime_type,X'',SHA2(X'',256),0 FROM media_file WHERE club_id=2 AND media_id=?
            UNION ALL SELECT 2,97804,104,'EVIDENCE',mime_type,content,REPEAT('0',64),bytes_count FROM media_file WHERE club_id=2 AND media_id=?
            UNION ALL SELECT 2,97805,107,'EVIDENCE',mime_type,content,sha256,bytes_count FROM media_file WHERE club_id=2 AND media_id=?
            """,proof,proof,proof,proof,proof);
        db.update("UPDATE club_player_profile SET audit_status='PENDING',work_duty_status='OFF_DUTY' WHERE club_id=2 AND player_profile_id=210");
        db.update("""
            INSERT INTO player_application(club_id,player_profile_id,user_id,code_id,rank_label,proof_media_id,commit_hash)
            VALUES(2,210,104,97801,'复核',?,SHA2('local review fixture',256))
            """,proof);
        assertTrue(hint(owner,"players","playerId",210,"canApproveApplication"));
        String path=M+"players/210/review";
        var approve=Map.of("action","APPROVE","reason","入驻证据审查");
        var reject=Map.of("action","REJECT","reason","凭据不符合要求");
        for(long invalid:List.of(97801L,97802L,97803L,97804L,97805L)){
            db.update("UPDATE player_application SET proof_media_id=? WHERE club_id=2 AND player_profile_id=210",invalid);
            if(invalid!=97804L)assertFalse(hint(owner,"players","playerId",210,"canApproveApplication"));
            postWeb(owner,path,approve,key(),40400);
            assertEquals("PENDING",db.one("SELECT audit_status FROM club_player_profile WHERE club_id=2 AND player_profile_id=210").get("audit_status"));
        }
        var appOwner=login("3902785").merchant(2);
        db.update("UPDATE player_application SET proof_media_id=97804 WHERE club_id=2 AND player_profile_id=210");
        call(appOwner,"POST",path,approve,key(),40400);
        assertEquals(0,db.number("SELECT COUNT(*) FROM merchant_audit WHERE club_id=2 AND action='PLAYER_APPROVE' AND target_id=210"));
        db.update("UPDATE player_application SET proof_media_id=97801 WHERE club_id=2 AND player_profile_id=210");
        assertTrue(hint(owner,"players","playerId",210,"canManage"));
        assertEquals("REJECTED",postWeb(owner,path,reject,key(),200).required("status").asText());
        assertFalse(hint(owner,"players","playerId",210,"canManage"));

        // The isolated fixture next models a pending application with the real upload.
        for(long genuine:List.of(proof,jpeg)){
            db.update("UPDATE club_player_profile SET audit_status='PENDING' WHERE club_id=2 AND player_profile_id=210");
            db.update("UPDATE player_application SET proof_media_id=? WHERE club_id=2 AND player_profile_id=210",genuine);
            assertTrue(hint(owner,"players","playerId",210,"canApproveApplication"));
            String nonce=key();
            var accepted=postWeb(owner,path,approve,nonce,200);
            assertEquals("APPROVED",accepted.required("status").asText());
            assertEquals(accepted,postWeb(owner,path,approve,nonce,200));
        }
        assertEquals(2,db.number("SELECT COUNT(*) FROM merchant_audit WHERE club_id=2 AND action='PLAYER_APPROVE' AND target_id=210"));
    }

    // A fresh schema prevents a current active lock from a different use case
    // masking this historical boundary test. Each repeat is 48h later (>5h+24h).
    @org.springframework.test.annotation.DirtiesContext(methodMode=org.springframework.test.annotation.DirtiesContext.MethodMode.BEFORE_METHOD)
    @Test void shanghaiBoundariesDoNotDoubleCountExpiredWindowsOrInventConversions() throws Exception {
        String owner=web("3902785");
        db.update("""
            INSERT INTO cs_boss_lock_record(lock_id,club_id,cs_staff_id,boss_user_id,boss_short_id,locked_at,lock_status)
            VALUES (77801,2,201,104,'5371692','2024-01-01 15:59:59.999','EXPIRED'),
                   (77802,2,201,107,'4893512','2024-01-01 16:00:00.000','EXPIRED'),
                   (77803,2,201,104,'5371692','2024-01-03 15:59:59.999','EXPIRED'),
                   (77804,2,201,107,'4893512','2024-01-03 16:00:00.000','EXPIRED')
            """);
        var row=read(owner,M+"reports/cs?from=2024-01-02&to=2024-01-03",200).at("/items/0");
        assertEquals(2,row.required("lockCount").asInt());
        assertEquals(0,row.required("converted").asInt());
        assertEquals(0,row.required("conversionBps").asInt());
        assertEquals("0",row.required("netCents").asText());
        assertFalse(row.has("bossShortId"));
    }

    @Test void supportContextCannotOutliveAssignmentOrDuty() throws Exception {
        String owner=web("3902785"),peer=web("5371692");
        long room=post(login("4893512"),"/api/v1/conversations",Map.of("channel","PRESALE")).required("conversationId").asLong();
        String path=M+"conversations/"+room+"/context";
        var info=read(owner,path,200);
        assertEquals("4893512",info.required("bossShortId").asText());
        assertTrue(info.path("membership").isNull() || info.path("membership").isMissingNode());
        assertFalse(info.has("buyer"));
        assertTrue(info.required("orders").isArray());
        read(peer,path,40400);
        db.update("UPDATE club_staff SET work_duty_status='OFF_DUTY' WHERE club_id=2 AND staff_id=201");
        try {read(owner,path,40302);}
        finally {db.update("UPDATE club_staff SET work_duty_status='ON_DUTY' WHERE club_id=2 AND staff_id=201");}
        postWeb(owner,M+"conversations/"+room+"/close",Map.of(),key(),200);
        read(owner,path,40400);
    }

    private HttpRequest.Builder platform(String token,String path) {
        return HttpRequest.newBuilder(URI.create(base()+path)).header("X-Client-Type","PLATFORM_WEB")
            .header("Authorization","Bearer "+token);
    }
    @Test void referralIsNotConfigurationAndOnlyOneIndependentImmutableReceiptSurvives() throws Exception {
        String owner=web("3902785"),peer=web("5371692");
        var referral=Map.of("category","SETTLEMENT","reasonCode","BANK_CHANGED");
        long configs=db.number("SELECT COUNT(*) FROM pay_config_version WHERE club_id=2");
        postWeb(owner,REQUESTS,Map.of("category","SUBJECT","reasonCode","BANK_CHANGED"),key(),40000);
        postWeb(owner,REQUESTS,Map.of("category","SETTLEMENT","reasonCode","BANK_CHANGED","receiver","unused"),key(),40000);
        postWeb(peer,REQUESTS,referral,key(),40302);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,202,303)");
        try {postWeb(peer,REQUESTS,referral,key(),40302);}
        finally {db.update("DELETE FROM club_staff_role_rel WHERE club_id=2 AND staff_id=202 AND role_id=303");}
        String k=key();
        var ticket=postWeb(owner,REQUESTS,referral,k,200);
        assertEquals(ticket,postWeb(owner,REQUESTS,referral,k,200));
        postWeb(owner,REQUESTS,referral,key(),40907);
        String id=ticket.required("requestId").textValue();
        var grant=new GovernanceFixture(this);
        var admin=new PlatformFixture(this);
        String maker=admin.login(grant.operator().id(),"FINANCE_MAKER");
        String checker=admin.login(grant.operator().id(),"FINANCE_CHECKER");
        String inbox=P+"?clubId=2",receipt=P+"/"+id+"/receipt?clubId=";
        assertEquals(id,send(platform(maker,inbox),null,null,200).at("/items/0/requestId").asText());
        var result=Map.of("outcome","REFERRED");
        send(platform(checker,receipt+"2"),result,key(),40302);
        send(platform(maker,receipt+"3"),result,key(),40400);
        send(platform(maker,receipt+"2"),Map.of("outcome","ACTIVATE"),key(),40000);
        String claim=key();
        var response=send(platform(maker,receipt+"2"),result,claim,200);
        assertEquals(response,send(platform(maker,receipt+"2"),result,claim,200));
        send(platform(maker,receipt+"2"),Map.of("outcome","DECLINED"),claim,40900);
        send(platform(maker,receipt+"2"),result,key(),40907);
        assertEquals(0,send(platform(maker,inbox),null,null,200).required("items").size());
        assertEquals("REFERRED",read(owner,REQUESTS,200).at("/items/0/status").asText());
        assertEquals(configs,db.number("SELECT COUNT(*) FROM pay_config_version WHERE club_id=2"));
        assertThrows(DataAccessException.class,()->db.update("UPDATE merchant_payment_change SET category='SUBJECT' WHERE club_id=2"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM merchant_payment_change_receipt WHERE club_id=2"));
    }
}
