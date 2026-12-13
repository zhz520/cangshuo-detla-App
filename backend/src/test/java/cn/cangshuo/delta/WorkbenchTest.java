package cn.cangshuo.delta;

import java.net.URI;
import java.net.http.WebSocket;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkbenchTest extends HttpSuite {
    @org.springframework.beans.factory.annotation.Autowired BoosterWallet wallet;
    static final String M="/merchant-api/v1/", A="/api/v1/", B=A+"player/";
    long paid(User buyer,int sku,int cents){
        long id=post(buyer,A+"orders",Map.of("skuId",sku,"quantity",1)).get("orderId").asLong();
        var attempt=post(buyer,A+"pay/prepay",Map.of("orderId",id)).get("paymentAttemptId").asText();
        call(buyer,"POST",A+"orders/"+id+"/cancel",null,key(),40907);
        post(buyer,A+"local/pay/"+attempt+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",cents));
        return id;
    }

    @Test void locksServingSettlementAndWithdraw() throws Exception {
        User buyer=login("4893512"),cs=login("3902785").merchant(2),other=login("5371692").merchant(2);
        User pro=login("2598374").booster(2),official=login("6942803");
        // Eligible for the prioritized queue even if catalogAndRealTimeGrants ran first.
        db.update("UPDATE club_player_profile SET level_id=1 WHERE club_id=2 AND player_profile_id=220");
        var target=Map.of("bossShortId","4893512");
        String locks=M+"cs-locks";
        assertEquals("4893512",get(cs,locks+"/lookup-boss?bossShortId=4893512").get("bossShortId").asText());
        call(cs,"GET",locks+"/lookup-boss?bossShortId=7539264",null,null,40400);
        var k=key();
        long first=call(cs,"POST",locks,target,k,200).get("lockId").asLong();
        assertEquals(first,call(cs,"POST",locks,target,k,200).get("lockId").asLong());
        assertEquals(300,db.number("SELECT TIMESTAMPDIFF(MINUTE,locked_at,expire_at) FROM cs_boss_lock_record WHERE lock_id=?",first));
        call(other,"POST",locks,target,key(),40902);
        db.update("UPDATE cs_boss_lock_record SET locked_at=UTC_TIMESTAMP(3)-INTERVAL 6 HOUR WHERE lock_id=?",first);
        call(cs,"POST",locks,target,key(),40903);
        post(other,locks,target);
        long oid=paid(buyer,2103,3990);
        assertEquals(3990,get(other,locks+"/my-active").at("/0/netCents").asLong());
        assertEquals(3990,get(cs,M+"rankings/cs-performance").at("/0/netCents").asLong());
        long outside=post(official.at(1),DemoController.ORDERS,Map.of("skuId",1101,"quantity",1,"expectedCents",990)).get("orderId").asLong();
        post(official.at(1),DemoController.ORDERS+"/"+outside+"/confirm",Map.of());
        var grab=B+"hall/orders/"+oid+"/grab";
        call(pro,"POST",grab,null,key(),40907);
        call(pro,"PUT",B+"duty-status",Map.of("status","ON_DUTY"),key(),200);
        assertTrue(get(pro,B+"hall/orders").toString().contains(Long.toString(oid)));
        post(pro,grab,null);
        call(other.booster(2),"POST",grab,null,key(),40302);
        call(pro.booster(1),"POST",DemoController.HALL+"/"+outside+"/grab",Map.of(),key(),40901);
        String path=B+"orders/"+oid;
        var update=Map.of("detail","复盘第一局");
        call(other.booster(2),"POST",path+"/progress",update,key(),40907);
        post(pro,path+"/progress",update);
        post(pro,path+"/complete",update);
        assertEquals(2,get(buyer,A+"orders/"+oid).path("progress").size());
        call(other.at(2),"GET",A+"orders/"+oid,null,null,40400);
        post(buyer,A+"orders/"+oid+"/accept",null);
        post(pro.booster(1),DemoController.HALL+"/"+outside+"/grab",Map.of());
        post(pro.booster(1),DemoController.JOBS+"/"+outside+"/complete",Map.of("detail","演示已交付"));
        post(official.at(1),DemoController.ORDERS+"/"+outside+"/accept",Map.of());
        assertEquals(0,db.number("SELECT active_serving_count FROM usr_player_global_busy_state WHERE user_id=106"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM order_player WHERE club_id=2 AND state='SERVING' AND player_profile_id=220"));
        assertEquals(Money.fee(3990,7500),get(pro,B+"me").get("availableCents").asLong());
        call(pro,"POST",B+"withdraws",Map.of("amountCents",4000),key(),40906);
        call(pro,"POST",B+"withdraws",Map.of("amountCents",990),key(),40318);
        // Only this isolated fixture stands in for a trusted KYC / same-name provider response.
        db.update("UPDATE usr_account SET real_name_cipher=?,verified_wechat_cipher=? WHERE user_id=106",
            wallet.seal("identity:106","测试实名"),wallet.seal("wechat:106","fixture106"));
        call(pro,"PUT",B+"payee",Map.of("name","非本人","account","fixture106"),key(),40318);
        call(pro,"PUT",B+"payee",Map.of("name","测试实名","account","fixture107"),key(),40318);
        call(pro,"PUT",B+"payee",Map.of("name","测试实名","account","fixture106"),key(),200);
        long wid=post(pro,B+"withdraws",Map.of("amountCents",990)).get("withdrawId").asLong();
        var approve=M+"withdraws/"+wid+"/approve";
        post(cs,approve,Map.of("approve",true));
        call(cs,"POST",approve,Map.of("approve",false),key(),40907);
        assertEquals(990,get(pro,B+"me").get("frozenCents").asLong());
        long rid=post(buyer,A+"orders/"+oid+"/refunds",Map.of("amountCents",1000,"reason","部分退款")).get("refundId").asLong();
        post(cs,M+"refunds/"+rid+"/cs-review",Map.of("approve",true));
        post(other,M+"refunds/"+rid+"/approve-online",Map.of("approve",true));
        assertEquals(2990,get(cs,M+"rankings/cs-performance").at("/0/netCents").asLong());
        assertEquals(Money.fee(2990,7500)-990,get(pro,B+"me").get("availableCents").asLong());
        call(pro,"PUT",B+"duty-status",Map.of("status","OFF_DUTY"),key(),200);
        db.update("UPDATE cs_boss_lock_record SET lock_status='EXPIRED',locked_at=UTC_TIMESTAMP(3)-INTERVAL 7 HOUR WHERE boss_user_id=107");
    }

    @Test void catalogAndRealTimeGrants(){
        var admin=login("3902785").merchant(2);
        var staff=login("5371692").merchant(2);
        call(staff,"GET",M+"staff",null,null,40302);
        long role=post(admin,M+"rbac/roles",Map.of("name","只读","permissions",List.of("staff.read"))).get("roleId").asLong();
        call(admin,"PUT",M+"staff/201/roles",Map.of("roleIds",List.of(role)),key(),40302);
        call(admin,"PUT",M+"staff/202/roles",Map.of("roleIds",List.of(role)),key(),200);
        try {call(staff,"GET",M+"catalog",null,null,40302);}
        finally { call(admin,"PUT",M+"staff/202/roles",Map.of("roleIds",List.of(302)),key(),200); }
        assertTrue(get(staff,M+"catalog").path("products").size()>=2);
        var policy=Map.of("mode","TIERED_PRIORITY","highValueCents",6000,"escalateSeconds",20,"urgent",true,
            "highValue",true,"voiceTemplate","加急订单","tiers",List.of(1,2));
        call(admin,"PUT",M+"dispatch-push-policy",policy,key(),200);
        assertEquals(6000,get(admin,M+"dispatch-push-policy").get("highValueCents").asLong());
        var p=Map.of("categoryId",21,"title","双排","description","战术","game","战场","platform","端游","mediaId",21,"onSale",true);
        long pid=call(staff,"PUT",M+"products",p,key(),200).get("productId").asLong();
        long sku=call(staff,"PUT",M+"skus",Map.of("productId",pid,"name","测试","unit","局","priceCents",800,"onSale",true),key(),200)
            .get("skuId").asLong();
        call(admin.at(2),"POST",A+"orders/quote",Map.of("skuId",sku,"quantity",1),key(),40320);
        call(staff,"PUT",M+"banners",Map.of("productId",pid,"mediaId",31,"title","跨店","active",true),key(),40400);
        call(staff,"PUT",M+"banners",Map.of("productId",pid,"mediaId",21,"title","双排","active",true),key(),200);
        call(staff,"PUT",M+"announcements",Map.of("title","预告","summary","赛事","body","周三","published",false),key(),200);
    }

    @Test void chatPrivacyAndMemberData() throws Exception {
        User u=login("4893512"), peer=login("5371692"), outsider=login("3902785");
        call(u.at(3),"GET",A+"profile",null,null,40301);
        call(u,"PUT",A+"profile",Map.of("nickname","匿名会员","wealthStealth",true),key(),200);
        assertTrue(get(u,A+"profile").has("memberLevel"));
        call(u,"PUT",A+"game-cards",Map.of("game","战场","nickname","夜航","tier","黄金"),key(),200);
        assertEquals(1,get(u,A+"game-cards").size());
        var prefs=get(u,A+"push-preferences");
        call(u,"PUT",A+"push-preferences",prefs,key(),200);
        assertEquals("23:00",get(u,A+"push-preferences").get("start").asText());
        call(u,"PUT",A+"favorites/210",null,key(),200);
        assertEquals(1,get(u,A+"favorites").size());
        call(u,"PUT",A+"cart/3101",Map.of("quantity",2),key(),40320);
        call(u,"PUT",A+"cart/2101",Map.of("quantity",2),key(),200);
        assertEquals(2,get(u,A+"cart").at("/0/quantity").asInt());
        assertTrue(get(peer,A+"cart").isEmpty());
        call(u,"DELETE",A+"cart/2101",null,key(),200);
        call(u,"PUT",A+"cart/2101",Map.of("quantity",2),key(),200);
        call(u,"POST",A+"orders",Map.of("quantity",2,"skuId",2101,"fromCart",true,"expectedCents",1),key(),40907);
        assertEquals(1,get(u,A+"cart").size());
        long oid=post(u,A+"orders",Map.of("quantity",2,"skuId",2101,"fromCart",true,"expectedCents",3980)).get("orderId").asLong();
        assertTrue(get(u,A+"cart").isEmpty());
        post(u,A+"orders/"+oid+"/cancel",null);
        assertEquals("CANCELLED",get(u,A+"orders/"+oid).get("status").asText());
        long cid=post(u,A+"conversations",Map.of("playerId",210)).get("conversationId").asLong();
        String path=A+"conversations/"+cid+"/messages";
        call(outsider,"GET",path,null,null,40400);
        var msg=Map.of("body","在吗","clientMessageId",key());
        call(outsider,"POST",path,msg,key(),40400);
        var ready=new CompletableFuture<Void>();
        var frame=new CompletableFuture<String>();
        var ws=http.newWebSocketBuilder().header("Authorization","Bearer "+peer.token()).header("X-Club-Id","2")
            .header("X-Workspace-Mode",peer.mode()).header("X-Client-Type","APP_ANDROID").header("X-App-Version","1")
            .buildAsync(URI.create("ws://127.0.0.1:"+port+A+"ws/chat"),new WebSocket.Listener(){
                public CompletionStage<?> onText(WebSocket socket,CharSequence text,boolean last){
                    if ("PONG".contentEquals(text)) ready.complete(null);
                    else frame.complete(text.toString());
                    socket.request(1);
                    return null;
                }
            }).get(5,TimeUnit.SECONDS);
        try {
            ws.sendText("PING",true).get(5,TimeUnit.SECONDS);
            ready.get(5,TimeUnit.SECONDS);
            post(u,path,msg);
            assertEquals(cid,json.readTree(frame.get(5,TimeUnit.SECONDS)).get("conversationId").asLong());
            assertEquals("在吗",get(peer,path).at("/0/body").asText());
            assertEquals(cid,get(peer,A+"conversations").at("/0/conversationId").asLong());
        } finally {ws.abort();}
    }
}
