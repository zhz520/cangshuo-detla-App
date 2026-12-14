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
        var r=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        var data=json.readTree(r.body());
        assertEquals(code,data.path("code").asInt(),r.uri().getPath()+":"+data.path("message"));
        assertEquals(code==200?200:code/100,r.statusCode());
        return data.path("data");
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
        long rid=post(buyer,"/api/v1/orders/"+first+"/refunds",Map.of("amountCents",100,"reason","部分退费"))
            .required("refundId").asLong();
        var approve=Map.of("approve",true);
        String refund=M+"refunds/"+rid;
        postWeb(owner,refund+"/cs-review",approve,key(),200);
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
            if(review.required("photoCount").asInt()==1)pictured=ref;else other=ref;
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
