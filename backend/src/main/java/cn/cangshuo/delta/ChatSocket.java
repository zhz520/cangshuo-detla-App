package cn.cangshuo.delta;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.*;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import com.fasterxml.jackson.databind.ObjectMapper;

@Configuration
@EnableWebSocket
class ChatSocket extends TextWebSocketHandler implements WebSocketConfigurer,HandshakeInterceptor {
    private final Set<WebSocketSession> clients=ConcurrentHashMap.newKeySet();
    private final Db db;
    private final Gateway gateway;
    private final Tokens tokens;
    private final ObjectMapper json;
    ChatSocket(Db db,Gateway gateway,Tokens tokens,ObjectMapper json){
        this.db=db;this.gateway=gateway;this.tokens=tokens;this.json=json;
    }
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(this,"/api/v1/ws/chat").addInterceptors(this);
    }
    public boolean beforeHandshake(ServerHttpRequest req,ServerHttpResponse res,WebSocketHandler h,Map<String,Object> state) {
        try {
            var headers=req.getHeaders();
            long club=Long.parseLong(headers.getFirst("X-Club-Id"));
            long uid=tokens.verify(headers.getFirst("Authorization"));
            if(gateway.canVisit(uid,club) && "PLAYER_MODE".equals(headers.getFirst("X-Workspace-Mode"))
                && "APP_ANDROID".equals(headers.getFirst("X-Client-Type")) && headers.getFirst("X-App-Version")!=null){
                state.put("club",club); state.put("user",uid); return true;
            }
        } catch(Api.Failure | NumberFormatException ignored) {}
        res.setStatusCode(org.springframework.http.HttpStatus.FORBIDDEN);
        return false;
    }
    public void afterHandshake(ServerHttpRequest req,ServerHttpResponse res,WebSocketHandler h,Exception failure) {}
    public void afterConnectionEstablished(WebSocketSession socket) {clients.add(socket);}
    public void afterConnectionClosed(WebSocketSession socket,CloseStatus status) {clients.remove(socket);}
    protected void handleTextMessage(WebSocketSession socket,TextMessage msg) throws Exception {
        if("PING".equals(msg.getPayload())) send(socket,"PONG");
        else socket.close(CloseStatus.BAD_DATA);
    }
    private void send(WebSocketSession socket,String text) throws Exception {
        long uid=tokens.verify(socket.getHandshakeHeaders().getFirst("Authorization"));
        long club=(long)socket.getAttributes().get("club");
        if(!gateway.canVisit(uid,club)){socket.close(CloseStatus.POLICY_VIOLATION);return;}
        synchronized(socket){socket.sendMessage(new TextMessage(text));}
    }
    // 帧只通知游标，内容由 HTTP 鉴权补拉，断线不丢消息。
    @TransactionalEventListener
    public void notifyMembers(ChatController.NewMessage event) {
        for(var socket:clients){
            if(!Objects.equals(socket.getAttributes().get("club"),event.club())) continue;
            try {
                if(db.find("""
                        SELECT 1 FROM chat_participant p JOIN chat_conversation c USING(club_id,conversation_id)
                        WHERE p.club_id=? AND p.conversation_id=? AND p.user_id=? AND p.left_at IS NULL
                          AND (c.customer_id IS NULL OR c.customer_id=p.user_id)
                        """,
                        event.club(),event.conversation(),socket.getAttributes().get("user"))!=null)
                    send(socket,json.writeValueAsString(Map.of("type","MESSAGE","conversationId",event.conversation(),"messageId",event.messageId())));
            } catch(Exception e){
                clients.remove(socket);
                try { socket.close(CloseStatus.POLICY_VIOLATION); }catch(Exception ignored){}
            }
        }
    }
}
