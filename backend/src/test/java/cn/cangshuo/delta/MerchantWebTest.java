package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MerchantWebTest extends HttpSuite {
    static final String M="/merchant-api/v1/";
    HttpRequest.Builder web(User user,String path) {
        return request(user,M+path).setHeader("X-Client-Type","MERCHANT_WEB").header("Origin",base());
    }
    JsonNode send(User user,String method,String path,Object body,String key,int expected) throws Exception {
        var b=web(user,path).header("Content-Type","application/json");
        if(key!=null)b.header("Idempotency-Key",key);
        var r=http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():
            HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(),HttpResponse.BodyHandlers.ofString());
        var node=json.readTree(r.body());
        assertEquals(expected,node.path("code").asInt(),method+" "+path+" "+r.statusCode()+" "+node.path("message"));
        assertEquals(expected==200?200:expected/100,r.statusCode());
        return WebFixtureCookies.merchantBody(node.path("data"),path,r);
    }
    User staff(String shortId) throws Exception {
        var result=send(GUEST.merchant(0),"POST","auth/password-login",
            Map.of("shortId",shortId,"password",LocalMysql.PASSWORD),key(),200);
        assertFalse(result.has("identities"));
        assertTrue(result.at("/clubs/0/clubId").isTextual());
        return new User(result.get("token").asText(),2,"MERCHANT_MODE");
    }
    @Test void webScopeAndLiveGrants() throws Exception {
        var owner=staff("3902785");
        var app=login("3902785").merchant(2);
        var peer=staff("5371692");
        send(GUEST.merchant(0),"POST","auth/password-login",
            Map.of("shortId","4893512","password",LocalMysql.PASSWORD),key(),40100);
        var login=Map.of("shortId","3902785","password",LocalMysql.PASSWORD);
        send(GUEST.merchant(0),"POST","auth/password-login",login,null,40002);
        String once=key();
        send(GUEST.merchant(0),"POST","auth/password-login",login,once,200);
        send(GUEST.merchant(0),"POST","auth/password-login",login,once,40900);
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_login_session WHERE merchant_login_key=UNHEX(SHA2(?,256))",once));
        send(app,"GET","web/me",null,null,40100);
        call(owner,"GET",M+"orders",null,null,40100);
        call(owner.at(2),"GET","/api/v1/my-clubs",null,null,40100);
        send(owner.merchant(0),"GET","web/me",null,null,40000);
        send(owner.merchant(3),"GET","web/me",null,null,40301);
        send(peer,"GET","finance",null,null,40302);
        call(app,"GET",M+"web/invoices",null,null,40302);
        send(owner.merchant(3),"GET","web/invoices",null,null,40301);
        send(peer,"GET","web/invoices",null,null,40302);
        send(owner,"GET","web/invoices?page=0",null,null,40000);
        send(owner,"POST","web/invoices",Map.of("period","2024-01","amountCents","1"),key(),40000);
        send(owner,"POST","web/invoices",Map.of("period","2024-01"),key(),40906);
        var profile=send(owner,"GET","web/me",null,null,200);
        assertEquals("201",profile.get("staffId").textValue());
        assertTrue(profile.get("permissions").toString().contains("finance.read"));
        assertEquals(403,http.send(web(owner,"web/me").setHeader("Origin","http://127.0.0.1:1").GET().build(),
            HttpResponse.BodyHandlers.discarding()).statusCode());
        long rid=9007199254740993L;
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(?,2,'WEB_LEDGER','财务',JSON_ARRAY('finance.read'),JSON_ARRAY())
            """,rid);
        try {
            send(owner,"PUT","staff/202/roles",Map.of("roleIds",List.of(rid)),key(),40000);
            send(owner,"PUT","staff/202/roles",Map.of("roleIds",List.of(Long.toString(rid),"302")),key(),200);
            var multi=send(peer,"GET","web/me",null,null,200).get("permissions").toString();
            assertTrue(multi.contains("finance.read") && multi.contains("cs.lock"));
            send(peer,"GET","finance",null,null,200);
            assertTrue(send(peer,"GET","web/invoices",null,null,200).get("items").isEmpty());
            send(peer,"POST","web/invoices",Map.of("period","2024-01"),key(),40302);
            send(owner,"PUT","staff/202/roles",Map.of("roleIds",List.of(Long.toString(rid))),key(),200);
            assertEquals("[\"finance.read\"]",send(peer,"GET","web/me",null,null,200).get("permissions").toString());
            send(peer,"GET","me",null,null,40302);
        } finally {
            send(owner,"PUT","staff/202/roles",Map.of("roleIds",List.of("302")),key(),200);
        }
        send(peer,"GET","finance",null,null,40302);
        send(peer,"GET","web/invoices",null,null,40302);
        send(owner,"POST","auth/logout",Map.of(),key(),200);
        send(owner,"GET","web/me",null,null,40100);
        get(app,M+"orders");
    }

    private String upload(User actor) throws Exception {
        String boundary="asset-"+key();
        var bytes=new java.io.ByteArrayOutputStream();
        bytes.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"catalog.png\"\r\n"+
            "Content-Type: image/png\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        bytes.write((byte[])db.one("SELECT content FROM media_file WHERE club_id=2 AND media_id=21").get("content"));
        bytes.write(("\r\n--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        var res=http.send(web(actor,"media").header("Content-Type","multipart/form-data; boundary="+boundary)
            .header("Idempotency-Key",key()).POST(HttpRequest.BodyPublishers.ofByteArray(bytes.toByteArray())).build(),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(200,res.statusCode());
        return json.readTree(res.body()).at("/data/mediaId").textValue();
    }
    private JsonNode asset(User actor,String id) throws Exception {
        for(var row:send(actor,"GET","media/library",null,null,200).get("items"))
            if(id.equals(row.get("mediaId").asText()))return row;
        throw new AssertionError("Missing asset");
    }
    @Test void onlyMerchantUploadsCanBeInspectedAndRepointingPreservesOldBytes() throws Exception {
        var owner=staff("3902785");
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
            SELECT 2,92511,107,'STORE','image/png',content FROM media_file WHERE club_id=2 AND media_id=21
            """);
        db.update("UPDATE club_member_binding SET avatar_media_id=92511 WHERE club_id=2 AND user_id=107");
        for(int id:List.of(92511,22,31))send(owner,"GET","media/library/"+id+"/content",null,null,40400);
        assertEquals(0,send(owner,"GET","media/library",null,null,200).path("items").size());
        var first=upload(owner);
        var second=upload(owner);
        var stale=asset(owner,first).get("revision").textValue();
        send(owner,"PUT","storefront",Map.of("name","训练馆","hours","09:00-18:00","notice","","priceListId","92511"),key(),40400);
        send(owner,"PUT","storefront",Map.of("name","训练馆","hours","09:00-18:00","notice","","priceListId",first),key(),200);
        var product=send(owner,"PUT","products",Map.of("categoryId","21","title","商品","game","游戏",
            "description","说明","platform","手游","mediaId",first,"onSale",false),key(),200);
        assertTrue(product.path("productId").isTextual());
        String replace="media/"+first+"/replace";
        send(owner,"POST",replace,Map.of("replacementId",second,"revision",stale),key(),40907);
        var before=asset(owner,first);
        assertEquals(2,before.path("references").size());
        var rev=before.get("revision").asText();
        send(owner,"POST",replace,Map.of("replacementId","92511","revision",rev),key(),40400);
        send(owner,"POST","media/library/archive",Map.of("items",List.of(Map.of("mediaId",first,"revision",rev))),key(),40907);
        var k=key();
        var update=Map.of("replacementId",second,"revision",rev);
        assertEquals(2,send(owner,"POST",replace,update,k,200).path("count").asInt());
        assertEquals(2,send(owner,"POST",replace,update,k,200).path("count").asInt());
        assertEquals(0,asset(owner,first).path("references").size());
        assertEquals(2,asset(owner,second).path("references").size());
        assertEquals(2,db.number("SELECT COUNT(*) FROM media_file WHERE club_id=2 AND media_id IN (?,?) AND content IS NOT NULL",
            Long.parseLong(first),Long.parseLong(second)));
        var updated=send(owner,"GET","storefront",null,null,200);
        assertEquals(second,updated.path("priceListId").asText());
        assertFalse(updated.has("licenseId"));
        assertEquals(200,http.send(web(owner,"storefront/price-list").GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        var customer=get(login("4893512"),"/api/v1/club/storefront");
        assertEquals("09:00-18:00",customer.path("hours").asText());
        assertTrue(customer.path("priceListUrl").asText().endsWith("/"+second));
    }

    @Test void fiveCatalogActionsAreAtomicAndCopiesAreNewDrafts() throws Exception {
        var owner=staff("3902785");
        var selection=Map.of("operation","COPY","productIds",List.of("211"));
        String k=key(),batch="products/batch";
        Callable<String> submit=()->send(owner,"POST",batch,selection,k,200).at("/copies/0").textValue();
        var pool=Executors.newFixedThreadPool(2);
        String id;
        try {
            var first=pool.submit(submit);
            var again=pool.submit(submit);
            id=first.get(10,TimeUnit.SECONDS);
            assertNotNull(id);assertEquals(id,again.get(10,TimeUnit.SECONDS));
        } finally {pool.shutdownNow();}
        send(owner,"POST",batch,Map.of("operation","OFF","productIds",List.of(id)),k,40900);
        send(owner,"POST",batch,Map.of("operation","ON","productIds",List.of(id,id)),key(),40000);
        send(owner,"POST",batch,Map.of("operation","CATEGORY","productIds",List.of(id),"categoryId","22"),key(),200);
        send(owner,"POST",batch,Map.of("operation","PRICE","productIds",List.of(id),"priceCents","199"),key(),200);
        send(owner,"POST",batch,Map.of("operation","PRICE","productIds",List.of(id),"priceCents","001"),key(),40000);
        var addon=send(owner,"PUT","addons",Map.of("productId",id,"name","录屏","priceCents","99","active",true),key(),200);
        assertTrue(addon.get("addonId").isTextual());
        assertTrue(send(owner,"GET","catalog",null,null,200).path("addons").toString().contains(addon.get("addonId").asText()));
        for(String op:List.of("ON","OFF","DELETE"))
            send(owner,"POST",batch,Map.of("operation",op,"productIds",List.of(id)),key(),200);
        assertEquals(1,db.number("SELECT COUNT(*) FROM product WHERE club_id=2 AND product_id=? AND archived_at IS NOT NULL",Long.parseLong(id)));
        assertEquals(2,db.number("SELECT COUNT(*) FROM product_sku WHERE club_id=2 AND product_id=? AND price_cents=199",Long.parseLong(id)));
        send(owner,"POST",batch,selection,k,200);
    }
    @Test void reportsAreClosedDayOnlyNoPiiAndCsvFormulaSafe() throws Exception {
        var owner=staff("3902785");
        var staff=staff("5371692");
        var yesterday=FinanceReports.yesterday();
        String path="reports/operations",dates="?from="+yesterday.minusDays(1)+"&to="+yesterday;
        send(staff,"GET",path+dates,null,null,40302);
        send(staff,"GET",path+".csv"+dates,null,null,40302);
        send(owner,"GET",path+"?from="+yesterday.minusDays(31)+"&to="+yesterday,null,null,40000);
        var result=send(owner,"GET",path+dates,null,null,200);
        assertEquals(2,result.get("daily").size());
        assertTrue(result.at("/current/paidCents").isTextual());
        assertFalse(result.toString().contains("bossShortId"));
        var response=http.send(web(owner,path+".csv"+dates).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());
        assertTrue(response.headers().firstValue("content-type").orElseThrow().startsWith("text/csv"));
        assertEquals(5,response.body().lines().count());
        var raw=MerchantCsv.download("probe",List.of("项目","分"),
            List.of(List.of(" \t\u200b＝2+2,\n\"备注\"",12L),List.of("9007199254740993",-6L)));
        var csv=new String(Objects.requireNonNull(raw.getBody()),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("\r\n\"'   ＝2+2, \"\"备注\"\"\",12\r\n"));
        assertTrue(csv.endsWith("\"'9007199254740993\",-6\r\n"));
    }

    @Test void supportProductCardUsesAndroidAdmissionNotTheMerchantAudience() throws Exception {
        var owner=staff("3902785");
        var unattended=staff("5371692");
        var nativeOwner=login("3902785").merchant(2);
        var buyer=login("4893512").at(2);
        var room=post(buyer,"/api/v1/conversations",Map.of("channel","PRESALE")).required("conversationId").asLong();
        String path="conversations/"+room+"/messages";
        var selected=Map.of("clientMessageId",key(),"productId","211");
        assertEquals(0,db.number("SELECT COUNT(*) FROM sku_admission WHERE club_id=2 AND client_type='MERCHANT_WEB'"));
        send(unattended,"POST",path,selected,key(),40400);
        send(owner,"POST",path,Map.of("clientMessageId",key(),"productId","311"),key(),40400);
        String nonce=key();
        var sent=send(owner,"POST",path,selected,nonce,200);
        assertEquals(sent,send(owner,"POST",path,selected,nonce,200));
        db.update("UPDATE sku_admission SET revoked_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND sku_id=2103 AND client_type='APP_ANDROID'");
        try {
            db.update("""
                INSERT INTO sku_admission(club_id,sku_id,client_type,approved_at)
                VALUES(2,2103,'H5_BROWSER',UTC_TIMESTAMP(3))
                """);
            send(owner,"POST",path,Map.of("clientMessageId",key(),"productId","212"),key(),40400);
            call(nativeOwner,"POST",M+path,Map.of("clientMessageId",key(),"productId",212),key(),40400);
            post(nativeOwner,M+path,Map.of("clientMessageId",key(),"productId",211));
            var received=get(buyer,"/api/v1/"+path);
            assertEquals(2,received.size());
            assertEquals(sent.required("messageId").asLong(),received.get(0).required("messageId").asLong());
            for(var card:received) {
                assertEquals(211,card.required("productId").asLong());
                assertEquals("[商品] 潮汐进阶陪练",card.required("body").asText());
            }
        } finally {
            db.update("DELETE FROM sku_admission WHERE club_id=2 AND sku_id=2103 AND client_type='H5_BROWSER'");
            db.update("UPDATE sku_admission SET revoked_at=NULL WHERE club_id=2 AND sku_id=2103 AND client_type='APP_ANDROID'");
            post(buyer,"/api/v1/conversations/"+room+"/close",Map.of());
        }
    }


    private WebSocket socket(String ticket,WebSocket.Listener listener) throws Exception {
        return http.newWebSocketBuilder().header("Origin",base()).subprotocols("delta.chat.v1","ticket."+ticket)
            .buildAsync(URI.create("ws://127.0.0.1:"+port+M+"ws/chat"),listener).get(5,TimeUnit.SECONDS);
    }
    @Test void ephemeralSocketReplaysAreDeniedAndLogoutIsLive() throws Exception {
        var owner=staff("3902785");
        var peer=staff("5371692");
        var buyer=login("4893512");
        var room=post(buyer,"/api/v1/conversations",Map.of("channel","AFTERSALE")).get("conversationId").asText();
        var wanted=Map.of("conversationId",room);
        String k=key();
        send(peer,"POST","ws/ticket",wanted,key(),40302);
        String ticket=send(owner,"POST","ws/ticket",wanted,k,200).get("ticket").asText();
        assertEquals(0,db.number("SELECT COUNT(*) FROM api_idempotency WHERE request_key=?",k));
        var frames=new LinkedBlockingQueue<String>();
        var closed=new CompletableFuture<Integer>();
        var listener=new WebSocket.Listener(){
            public CompletionStage<?> onText(WebSocket socket,CharSequence text,boolean last){
                frames.add(text.toString());socket.request(1);return null;
            }
            public CompletionStage<?> onClose(WebSocket socket,int code,String reason){closed.complete(code);return null;}
        };
        var socket=socket(ticket,listener);
        try {
            assertEquals("delta.chat.v1",socket.getSubprotocol());
            socket.sendText("PING",true).join();
            assertEquals("PONG",frames.poll(5,TimeUnit.SECONDS));
            var denied=assertThrows(ExecutionException.class,()->socket(ticket,listener));
            assertEquals(403,assertInstanceOf(WebSocketHandshakeException.class,denied.getCause()).getResponse().statusCode());
            send(owner,"POST","ws/ticket",wanted,k,40900);
            post(buyer,"/api/v1/conversations/"+room+"/messages",Map.of("body","售后","clientMessageId",key()));
            var frame=json.readTree(frames.poll(5,TimeUnit.SECONDS));
            assertEquals(room,frame.get("conversationId").textValue());
            assertFalse(frame.has("body"));
            send(owner,"GET","conversations/"+room+"/messages?after=0",null,null,200);
            send(owner,"POST","auth/logout",Map.of(),key(),200);
            if(!closed.isDone())socket.sendText("PING",true).join();
            assertEquals(1008,closed.get(5,TimeUnit.SECONDS).intValue());
        } finally {socket.abort();}
    }
}
