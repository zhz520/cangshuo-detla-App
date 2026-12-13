package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MerchantChatTest extends HttpSuite {
    private static final String MEMBER="/api/v1/conversations", BASE="/merchant-api/v1/", STAFF=BASE+"conversations";

    private static final class Frames implements WebSocket.Listener,AutoCloseable {
        final BlockingQueue<String> frames=new LinkedBlockingQueue<>();
        final CompletableFuture<Integer> closed=new CompletableFuture<>();
        WebSocket ws;
        public CompletionStage<?> onText(WebSocket socket,CharSequence text,boolean last) {
            frames.add(text.toString());
            socket.request(1);
            return null;
        }
        public CompletionStage<?> onClose(WebSocket socket,int status,String reason) {
            closed.complete(status);
            return null;
        }
        String next() throws Exception {return Objects.requireNonNull(frames.poll(5,TimeUnit.SECONDS));}
        void ping() {ws.sendText("PING",true).join();}
        void denied() throws Exception {
            if(!closed.isDone()) ping();
            assertEquals(1008,closed.get(5,TimeUnit.SECONDS).intValue());
            assertTrue(frames.isEmpty());
        }
        public void close(){ws.abort();}
    }

    private Frames open(User user,Long room) throws Exception {
        var builder=http.newWebSocketBuilder().header("X-Client-Type","APP_ANDROID").header("X-App-Version","1")
            .header("X-Workspace-Mode",user.mode()).header("X-Club-Id",String.valueOf(user.club()))
            .header("Authorization","Bearer "+user.token());
        if(room!=null) builder.header("X-Conversation-Id",room.toString());
        var listener=new Frames();
        listener.ws=builder.buildAsync(URI.create("ws://127.0.0.1:"+port+BASE+"ws/chat"),listener)
            .get(5,TimeUnit.SECONDS);
        listener.ping();
        assertEquals("PONG",listener.next());
        return listener;
    }
    private void refuse(User user,Long room) {
        var err=assertThrows(ExecutionException.class,()->{try(var unexpected=open(user,room)){fail("Unexpected connection");}});
        assertEquals(403,assertInstanceOf(WebSocketHandshakeException.class,err.getCause()).getResponse().statusCode());
    }
    private long start(User buyer,String channel) {
        return post(buyer,MEMBER,Map.of("channel",channel)).get("conversationId").asLong();
    }
    private long unread(User user,long id) {
        for(var row:get(user,STAFF)) if(row.path("conversationId").asLong()==id) return row.path("unread").asLong();
        throw new AssertionError("Missing assigned room");
    }
    @Test void supportCursorsAreScopedAndReadIsMonotonic() throws Exception {
        var buyer=login("4893512");
        var cs=login("3902785").merchant(2);
        var peer=login("5371692").merchant(2);
        long room=start(buyer,"PRESALE"),other=start(buyer,"AFTERSALE");
        var path=STAFF+"/"+room;
        refuse(cs.merchant(3),room);
        refuse(cs.at(2),room);
        refuse(peer,room);
        call(peer,"GET",path+"/messages",null,null,40400);
        call(peer,"POST",path+"/read",Map.of("messageId",1),key(),40400);
        call(cs.merchant(3),"GET",path+"/messages",null,null,40302);
        try(var queue=open(cs,null);var live=open(cs,room)) {
            post(buyer,MEMBER+"/"+other+"/messages",Map.of("body","售后","clientMessageId",key()));
            assertEquals("{\"type\":\"QUEUE\"}",queue.next());
            live.ping();
            assertEquals("PONG",live.next());
            post(buyer,MEMBER+"/"+room+"/messages",Map.of("body","售前","clientMessageId",key()));
            var frame=json.readTree(live.next());
            assertEquals(3,frame.size());
            assertEquals("MESSAGE",frame.get("type").asText());
            assertEquals(room,frame.get("conversationId").asLong());
            assertEquals(1,frame.get("messageId").asLong());
            assertEquals("{\"type\":\"QUEUE\"}",queue.next());
        }
        // 模拟断网期间送达的多页历史，从相同的真实 HTTP 接口读取。
        db.update("""
            INSERT INTO chat_message (club_id,conversation_id,message_id,sender_id,client_message_id,body)
            WITH RECURSIVE n(i) AS (SELECT 2 UNION ALL SELECT i+1 FROM n WHERE i<204)
            SELECT 2,?,i,107,CONCAT('history-',i),CONCAT('消息',i) FROM n
            """,room);
        assertEquals(204,unread(cs,room));
        assertEquals(100,get(cs,path+"/messages?after=1").size());
        assertEquals(102,get(cs,path+"/messages?after=101").get(0).get("messageId").asLong());
        assertEquals(3,get(cs,path+"/messages?after=201").size());
        assertEquals(105,get(cs,path+"/messages?latest=true").get(0).get("messageId").asLong());
        assertEquals(104,get(cs,path+"/messages?before=105").get(99).get("messageId").asLong());
        call(cs,"GET",path+"/messages?before=8&after=2",null,null,40000);
        post(cs,path+"/read",Map.of("messageId",201));
        post(cs,path+"/read",Map.of("messageId",100));
        assertEquals(3,unread(cs,room));
        assertEquals(1,unread(cs,other));
        var payload=Map.of("body","已收到","clientMessageId",key());
        String retry=key();
        assertEquals(205,call(cs,"POST",path+"/messages",payload,retry,200).get("messageId").asLong());
        assertEquals(205,call(cs,"POST",path+"/messages",payload,retry,200).get("messageId").asLong());
        post(cs,path+"/close",null);
        post(cs,STAFF+"/"+other+"/close",null);
        refuse(cs,room);
        call(cs,"GET",path+"/messages",null,null,40400);
        assertEquals("已收到",get(buyer,MEMBER+"/"+room+"/messages?after=204").at("/0/body").asText());
    }

    private static List<JsonNode> together(Callable<JsonNode> left,Callable<JsonNode> right) throws Exception {
        var ready=new CyclicBarrier(2);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var a=pool.submit(()->{ready.await(5,TimeUnit.SECONDS);return left.call();});
            var b=pool.submit(()->{ready.await(5,TimeUnit.SECONDS);return right.call();});
            return List.of(a.get(5,TimeUnit.SECONDS),b.get(5,TimeUnit.SECONDS));
        }
    }

    @Test void simultaneousSupportMessagesAndReceiptsCommitOncePerSide() throws Exception {
        var buyer=login("4893512");
        var cs=login("3902785").merchant(2);
        long room=start(buyer,"PRESALE");
        String personal=MEMBER+"/"+room,staff=STAFF+"/"+room;
        try {
            String a=key(),b=key();
            var question=Map.of("body","请问营业时间","clientMessageId",key());
            var answer=Map.of("body","您好","clientMessageId",key());
            var sent=together(()->call(buyer,"POST",personal+"/messages",question,a,200),
                              ()->call(cs,"POST",staff+"/messages",answer,b,200));
            long first=sent.get(0).get("messageId").asLong(),second=sent.get(1).get("messageId").asLong();
            assertEquals(Set.of(1L,2L),Set.of(first,second));
            var replay=together(()->call(buyer,"POST",personal+"/messages",question,a,200),
                                ()->call(cs,"POST",staff+"/messages",answer,b,200));
            assertEquals(first,replay.get(0).get("messageId").asLong());
            assertEquals(second,replay.get(1).get("messageId").asLong());
            var messages=get(cs,staff+"/messages");
            assertEquals(2,messages.size());
            assertEquals(question.get("body"),messages.get((int)first-1).get("body").asText());
            assertEquals(answer.get("body"),messages.get((int)second-1).get("body").asText());
            assertEquals(1,unread(cs,room));
            var seen=Map.of("messageId",2);
            together(()->post(buyer,personal+"/read",seen),()->post(cs,staff+"/read",seen));
            assertEquals(2,db.number("""
                SELECT COUNT(*) FROM chat_participant WHERE club_id=2 AND conversation_id=? AND last_read_id=2
                """,room));
            // 收到新消息时提交旧可见游标，不能把另一方的新发言也读掉。
            together(()->post(buyer,personal+"/messages",Map.of("body","再问","clientMessageId",key())),
                     ()->post(cs,staff+"/read",seen));
            together(()->post(buyer,personal+"/read",seen),
                     ()->post(cs,staff+"/messages",Map.of("body","再答","clientMessageId",key())));
            assertEquals(1,unread(cs,room));
            assertEquals(4,get(buyer,personal+"/messages").size());
            assertEquals(2,db.number("""
                SELECT COUNT(*) FROM chat_participant WHERE club_id=2 AND conversation_id=? AND last_read_id=2
                """,room));
        } finally {post(buyer,personal+"/close",null);}
    }

    @Test void currentAssignmentProtectsMediaBackfillAndWrites() throws Exception {
        var buyer=login("4893512");
        var cs=login("3902785").merchant(2);
        long id=start(buyer,"PRESALE");
        String path=STAFF+"/"+id;
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count)
            SELECT 2,955,107,'CHAT',mime_type,content,sha256,bytes_count FROM media_file WHERE club_id=2 AND media_id=21
            """);
        post(buyer,MEMBER+"/"+id+"/messages",Map.of("mediaId",955,"clientMessageId",key()));
        String media=BASE+"club/media/2/955";
        var image=http.send(request(cs,media).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,image.statusCode());
        assertTrue(image.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        assertTrue(image.body().length>0);
        String k=key();
        call(cs,"POST",path+"/read",Map.of("messageId",1),k,200);
        for(String status:List.of("LEFT","BLOCKED","INACTIVE")) {
            try(var live=open(cs,id)) {
                if(status.equals("INACTIVE")) db.update("UPDATE usr_account SET account_status='DISABLED' WHERE user_id=107");
                else db.update("UPDATE club_member_binding SET member_status=? WHERE club_id=2 AND user_id=107",status);
                live.denied();
                refuse(cs,id);
                assertTrue(get(cs,STAFF).isEmpty());
                call(cs,"GET",media,null,null,40400);
                call(cs,"GET",path+"/messages",null,null,40400);
                call(cs,"POST",path+"/read",Map.of("messageId",1),k,40400);
                call(cs,"POST",path+"/messages",Map.of("body","回复","clientMessageId",key()),key(),40400);
            } finally {
                db.update("UPDATE usr_account SET account_status='ACTIVE' WHERE user_id=107");
                db.update("UPDATE club_member_binding SET member_status='JOINED' WHERE club_id=2 AND user_id=107");
            }
        }
        try(var live=open(cs,id)) {
            // 隔离夹具模拟指派变化，原接待记录故意仍存在，不能仅凭旧参与记录查看。
            db.update("UPDATE chat_conversation SET staff_user_id=104 WHERE club_id=2 AND conversation_id=?",id);
            live.denied();
            refuse(cs,id);
            call(cs,"GET",media,null,null,40400);
            call(cs,"GET",path+"/messages?after=1",null,null,40400);
            call(cs,"POST",path+"/read",Map.of("messageId",1),k,40400);
            call(cs,"POST",path+"/messages",Map.of("body","回复","clientMessageId",key()),key(),40400);
            assertTrue(get(cs,STAFF).isEmpty());
        } finally {
            db.update("UPDATE chat_conversation SET staff_user_id=102 WHERE club_id=2 AND conversation_id=?",id);
            post(buyer,MEMBER+"/"+id+"/close",null);
        }
    }

    private HttpRequest upload(User cs) {
        byte[] image=(byte[])db.one("SELECT content FROM media_file WHERE club_id=2 AND media_id=21").get("content");
        return request(cs,BASE+"media?scope=CHAT")
            .header("Content-Type","multipart/form-data; boundary=chat-upload")
            .header("Idempotency-Key",key())
            .POST(HttpRequest.BodyPublishers.concat(
                HttpRequest.BodyPublishers.ofString("--chat-upload\r\nContent-Disposition: form-data; name=\"file\"; filename=\"image.png\"\r\nContent-Type: image/png\r\n\r\n"),
                HttpRequest.BodyPublishers.ofByteArray(image),
                HttpRequest.BodyPublishers.ofString("\r\n--chat-upload--\r\n"))).build();
    }

    @Test void assignmentAloneIsNotEnoughAfterDutyRoleOrSessionLoss() throws Exception {
        var buyer=login("4893512");
        var cs=login("3902785").merchant(2);
        long id=start(buyer,"PRESALE");
        String path=STAFF+"/"+id;
        var upload=upload(cs);
        assertEquals(200,http.send(upload,HttpResponse.BodyHandlers.discarding()).statusCode());
        try(var live=open(cs,id)) {
            call(cs,"PUT",BASE+"staff/me/duty-status",Map.of("status","OFF_DUTY"),key(),200);
            assertEquals(40302,json.readTree(http.send(upload,HttpResponse.BodyHandlers.ofString()).body()).path("code").asInt());
            live.denied();
            refuse(cs,id);
            call(cs,"GET",STAFF,null,null,40302);
            call(cs,"GET",path+"/messages",null,null,40302);
            call(cs,"POST",path+"/read",Map.of("messageId",1),key(),40302);
            call(cs,"POST",path+"/close",null,key(),40302);
        } finally {
            call(cs,"PUT",BASE+"staff/me/duty-status",Map.of("status","ON_DUTY"),key(),200);
        }
        try(var live=open(cs,id)) {
            db.update("DELETE FROM club_staff_role_rel WHERE club_id=2 AND staff_id=201 AND role_id IN(301,302)");
            live.denied();
            refuse(cs,null);
            call(cs,"GET",path+"/messages",null,null,40302);
        } finally {
            db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,201,301),(2,201,302)");
        }
        try(var live=open(cs,id)) {
            post(cs.at(2),"/api/v1/account/logout",null);
            live.denied();
            refuse(cs,null);
            call(cs,"GET",path+"/messages",null,null,40100);
        } finally {post(buyer,MEMBER+"/"+id+"/close",null);}
    }

    @Test void officialBuyerWithoutBindingLosesVisibilityOnlyWhenNoLongerEligible() throws Exception {
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name,work_duty_status) VALUES(970,1,105,'体验接待','ON_DUTY')");
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(971,1,'CS_LOCAL','体验接待',JSON_ARRAY('cs.lock'),JSON_ARRAY())
            """);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(1,970,971)");
        var buyer=login("7281946").at(1);
        var cs=login("6942803").merchant(1);
        long id=start(buyer,"AFTERSALE");
        post(buyer,MEMBER+"/"+id+"/messages",Map.of("body","售后","clientMessageId",key()));
        assertEquals(1,unread(cs,id));
        try(var room=open(cs,id)) {
            db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(2,101,'','联调')");
            room.denied();
            assertTrue(get(cs,STAFF).isEmpty());
            call(cs,"GET",STAFF+"/"+id+"/messages",null,null,40400);
        } finally {
            db.update("DELETE FROM club_member_binding WHERE club_id=2 AND user_id=101");
            post(buyer,MEMBER+"/"+id+"/close",null);
        }
    }
}
