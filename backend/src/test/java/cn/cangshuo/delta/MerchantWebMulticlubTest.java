package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MerchantWebMulticlubTest extends HttpSuite {
    private static final String A="/api/v1/",M="/merchant-api/v1/";
    private HttpRequest.Builder web(User u,String suffix) {
        return request(u,M+suffix).setHeader("X-Client-Type","MERCHANT_WEB").header("Origin",base());
    }
    private JsonNode desk(User u,String method,String suffix,Object payload,int expected) throws Exception {
        var request=web(u,suffix);
        if(!"GET".equals(method))request.header("Content-Type","application/json").header("Idempotency-Key",key());
        var result=http.send(request.method(method,payload==null?HttpRequest.BodyPublishers.noBody():
            HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(payload))).build(),HttpResponse.BodyHandlers.ofString());
        var node=json.readTree(result.body());
        assertEquals(expected,node.path("code").asInt(),method+" "+suffix+" "+node.path("message"));
        assertEquals(expected==200?200:expected/100,result.statusCode());
        return WebFixtureCookies.merchantBody(node.path("data"),suffix,result);
    }
    private User signIn(String shortId,long club) throws Exception {
        var user=desk(GUEST.merchant(0),"POST","auth/password-login",
            Map.of("shortId",shortId,"password",LocalMysql.PASSWORD),200);
        return new User(user.required("token").textValue(),club,"MERCHANT_MODE");
    }
    private Set<String> targets(User u,String path) throws Exception {
        var ids=new HashSet<String>();
        for(var item:desk(u,"GET",path+"/transfer-targets",null,200)) ids.add(item.required("staffId").textValue());
        return ids;
    }
    private static Map<String,String> text(String message) {return Map.of("clientMessageId",key(),"body",message);}

    @Test void explicitSecondStoreDeskAllowsAssignedConversationButNeverChangesAndroidOrOtherStore() throws Exception {
        db.update("""
            INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname)
            VALUES(3,102,'','测试双店甲'),(3,104,'','测试双店乙'),(3,107,'','测试顾客')
            """);
        db.update("UPDATE usr_account SET last_active_club_id=3 WHERE user_id=107");
        db.update("""
            INSERT INTO club_staff(club_id,staff_id,user_id,staff_name,work_duty_status)
            VALUES(3,93101,102,'双店甲','ON_DUTY'),(3,93102,104,'双店乙','ON_DUTY'),(3,93103,108,'原客服','ON_DUTY')
            """);
        db.update("""
            INSERT INTO club_role(club_id,role_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(3,93101,'SUPPORT_TEST','本店客服',JSON_ARRAY('cs.lock','staff.duty'),JSON_ARRAY())
            """);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(3,93101,93101),(3,93102,93101),(3,93103,93101)");
        var nativePeer=login("3902785");
        var nativeSource=login("7539264").merchant(3);
        var buyer=login("4893512").at(3);
        var peer=signIn("3902785",3);
        var absent=signIn("5371692",2);
        var source=signIn("7539264",3);
        long room=post(buyer,A+"conversations",Map.of("channel","PRESALE")).required("conversationId").asLong();
        String path="conversations/"+room;
        assertEquals(108,db.number("SELECT staff_user_id FROM chat_conversation WHERE club_id=3 AND conversation_id=?",room));

        desk(peer.merchant(1),"GET","conversations",null,40301);
        desk(nativePeer.merchant(3),"GET","conversations",null,40100);
        desk(peer.merchant(2),"GET","conversations",null,200);
        desk(absent,"GET","conversations",null,200);
        assertTrue(targets(source,path).isEmpty());
        desk(source,"POST",path+"/transfer",Map.of("staffId","93101"),40907);
        call(nativePeer.merchant(3),"GET",M+path+"/messages",null,null,40302);

        // The second store is explicitly selected on this verified Web request; it must not rewrite the App store.
        assertTrue(desk(peer,"GET","conversations",null,200).isEmpty());
        assertEquals(Set.of("93101"),targets(source,path));
        assertTrue(get(nativeSource,M+path+"/transfer-targets").isEmpty());
        long newRoom=post(buyer,A+"conversations",Map.of("channel","AFTERSALE")).required("conversationId").asLong();
        assertEquals(108,db.number("SELECT staff_user_id FROM chat_conversation WHERE club_id=3 AND conversation_id=?",newRoom));

        long lock=desk(source,"POST","cs-locks",Map.of("bossShortId","4893512"),200).required("lockId").asLong();
        String lockState="SELECT cs_staff_id,locked_at,expire_at FROM cs_boss_lock_record WHERE club_id=3 AND lock_id=?";
        var snapshot=db.one(lockState,lock);
        desk(source,"POST",path+"/transfer",Map.of("staffId","93102"),40907);
        var formerClosed=new CompletableFuture<Integer>();
        String formerTicket=desk(source,"POST","ws/ticket",Map.of("conversationId",Long.toString(room)),200).required("ticket").textValue();
        var formerSocket=http.newWebSocketBuilder().header("Origin",base()).subprotocols("delta.chat.v1","ticket."+formerTicket)
            .buildAsync(URI.create("ws://127.0.0.1:"+port+M+"ws/chat"),new WebSocket.Listener(){
                @Override public CompletionStage<?> onClose(WebSocket socket,int status,String reason){
                    formerClosed.complete(status);return null;
                }
            }).get(5,TimeUnit.SECONDS);
        try {
            assertTrue(desk(source,"POST",path+"/transfer",Map.of("staffId","93101"),200).required("transferred").asBoolean());
            assertEquals(1008,formerClosed.get(5,TimeUnit.SECONDS).intValue());
        } finally {formerSocket.abort();}
        assertEquals(snapshot,db.one(lockState,lock));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM staff_handoff WHERE club_id=3 AND conversation_id=? AND next_staff_id=93101
              AND previous_staff_id=93103 AND attribution_lock_id=?
            """,room,lock));
        desk(source,"GET",path+"/messages",null,40400);
        desk(source,"POST","ws/ticket",Map.of("conversationId",Long.toString(room)),40302);
        desk(peer.merchant(2),"GET",path+"/messages",null,40400);

        var presale=Map.of("channel","PRESALE");
        String openPresales="""
            SELECT COUNT(*) FROM chat_conversation c JOIN direct_chat d USING(club_id,conversation_id)
            WHERE c.club_id=3 AND c.customer_id=107 AND d.channel='PRESALE' AND c.closed_at IS NULL AND d.archived_id=0
            """;
        assertEquals(room,post(buyer,A+"conversations",presale).required("conversationId").asLong());
        assertEquals(1,db.number(openPresales));

        // Live session alone (and a live desk in another store) cannot revive an expired same-store observation.
        db.update("UPDATE merchant_web_chat_presence SET observed_at=UTC_TIMESTAMP(3)-INTERVAL 61 SECOND WHERE club_id=3");
        call(buyer,"POST",A+"conversations",presale,key(),50300);
        assertEquals(1,db.number(openPresales));
        call(buyer,"POST",A+path+"/messages",text("已过期"),key(),50300);
        String ticket=desk(peer,"POST","ws/ticket",Map.of("conversationId",Long.toString(room)),200).required("ticket").textValue();
        var frames=new LinkedBlockingQueue<String>();
        var listener=new WebSocket.Listener(){
            @Override public CompletionStage<?> onText(WebSocket socket,CharSequence part,boolean last){
                frames.add(part.toString());socket.request(1);return null;
            }
        };
        var socket=http.newWebSocketBuilder().header("Origin",base()).subprotocols("delta.chat.v1","ticket."+ticket)
            .buildAsync(URI.create("ws://127.0.0.1:"+port+M+"ws/chat"),listener).get(5,TimeUnit.SECONDS);
        try {
            assertEquals("delta.chat.v1",socket.getSubprotocol());
            db.update("UPDATE merchant_web_chat_presence SET observed_at=UTC_TIMESTAMP(3)-INTERVAL 61 SECOND WHERE club_id=3");
            socket.sendText("PING",true).join();
            assertEquals("PONG",frames.poll(5,TimeUnit.SECONDS));
            var pool=Executors.newFixedThreadPool(2);
            try {
                var client=pool.submit(()->post(buyer,A+path+"/messages",text("安卓顾客回复")));
                var staff=pool.submit(()->desk(peer,"POST",path+"/messages",text("二店网页接待"),200));
                assertTrue(client.get(10,TimeUnit.SECONDS).required("messageId").asLong()>0);
                assertTrue(staff.get(10,TimeUnit.SECONDS).required("messageId").isTextual());
            } finally {pool.shutdownNow();}
            var messages=desk(peer,"GET",path+"/messages?after=0",null,200);
            assertEquals(2,messages.size());
            assertEquals(2,get(buyer,A+path+"/messages").size());
            assertEquals(2,db.number("SELECT last_active_club_id FROM usr_account WHERE user_id=102"));
            get(nativePeer.merchant(2),M+"conversations");
            call(nativePeer.at(3),"GET",A+"conversations",null,null,40301);

            db.update("""
                INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
                SELECT 3,93100,107,'CHAT','image/png',content FROM media_file WHERE club_id=3 AND media_id=31
                """);
            post(buyer,A+path+"/messages",Map.of("clientMessageId",key(),"mediaId",93100));
            var media=http.send(web(peer,"club/media/3/93100").GET().build(),HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200,media.statusCode());
            assertTrue(media.body().length>0);
            assertEquals(404,http.send(web(source,"club/media/3/93100").GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
            desk(peer,"PUT","staff/me/duty-status",Map.of("status","OFF_DUTY"),200);
            desk(peer,"GET",path+"/messages",null,40302);
            call(buyer,"POST",A+path+"/messages",text("离岗后"),key(),50300);
            desk(peer,"PUT","staff/me/duty-status",Map.of("status","ON_DUTY"),200);
            desk(peer,"POST","auth/logout",null,200);
            desk(peer,"GET",path+"/messages",null,40100);
            call(buyer,"POST",A+path+"/messages",text("登出后"),key(),50300);
        } finally {socket.abort();}

        var fresh=signIn("3902785",3);
        call(buyer,"POST",A+path+"/messages",text("新会话未选店"),key(),50300);
        desk(fresh,"GET",path+"/messages",null,200);
        db.update("DELETE FROM club_staff_role_rel WHERE club_id=3 AND staff_id=93101 AND role_id=93101");
        desk(fresh,"GET",path+"/messages",null,40301);
        call(buyer,"POST",A+path+"/messages",text("撤权后"),key(),50300);
        assertEquals(2,db.number("SELECT last_active_club_id FROM usr_account WHERE user_id=102"));
        assertEquals(snapshot,db.one(lockState,lock));

        // Pre-existing duplicate histories are not silently merged or used to bypass a revoked custodian.
        db.update("""
            INSERT INTO chat_conversation(club_id,conversation_id,subject,customer_id,staff_user_id)
            VALUES(3,93150,'历史售前',107,108)
            """);
        db.update("""
            INSERT INTO direct_chat(club_id,first_user_id,second_user_id,conversation_id,channel)
            VALUES(3,107,108,93150,'PRESALE')
            """);
        db.update("INSERT INTO chat_participant(club_id,conversation_id,user_id) VALUES(3,93150,107),(3,93150,108)");
        call(buyer,"POST",A+"conversations",presale,key(),40907);
        assertEquals(2,db.number(openPresales));
    }
}
