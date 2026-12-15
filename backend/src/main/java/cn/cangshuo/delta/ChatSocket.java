package cn.cangshuo.delta;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import com.fasterxml.jackson.databind.ObjectMapper;
import static cn.cangshuo.delta.Api.require;

@Configuration
@EnableWebSocket
class ChatSocket extends TextWebSocketHandler implements WebSocketConfigurer,HandshakeInterceptor,SubProtocolCapable {
    private static final String WEB_PROTOCOL="delta.chat.v1";
    private final MerchantWeb web;
    private final MerchantOrigin origins;
    public List<String> getSubProtocols(){return List.of(WEB_PROTOCOL);}
    private static final String PLAYER="/api/v1/ws/chat", STAFF="/merchant-api/v1/ws/chat";
    private final Set<WebSocketSession> clients=ConcurrentHashMap.newKeySet();
    private final Db db;
    private final Gateway gateway;
    private final AndroidReleaseGate android;
    private final Tokens tokens;
    private final ObjectMapper json;
    private final SupportChat supportChat;
    ChatSocket(Db db,Gateway gateway,Tokens tokens,ObjectMapper json,SupportChat supportChat,MerchantWeb web,
               MerchantOrigin origins,AndroidReleaseGate android){
        this.origins=origins;
        this.web=web;
        this.android=android;
        this.supportChat=supportChat;
        this.db=db;this.gateway=gateway;this.tokens=tokens;this.json=json;
    }
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(this,PLAYER).addInterceptors(this);
        var staff=registry.addHandler(this,STAFF).addInterceptors(this);
        if(!origins.external().isEmpty())staff.setAllowedOrigins(origins.external());
    }
    private record Subscription(long club,long user,boolean merchant,long room) {}
    private static Subscription sub(WebSocketSession socket) {
        return (Subscription)socket.getAttributes().get("sub");
    }
    public boolean beforeHandshake(ServerHttpRequest req,ServerHttpResponse res,WebSocketHandler h,Map<String,Object> state) {
        try {
            var headers=req.getHeaders();
            if(headers.containsKey("Sec-WebSocket-Protocol")) {
                var uri=req.getURI();
                String origin=headers.getOrigin();
                require(STAFF.equals(uri.getRawPath()) && uri.getRawQuery()==null && !headers.containsKey("Authorization")
                    && origin!=null && headers.getOrEmpty("Origin").size()==1
                    && req.getRemoteAddress()!=null && req.getRemoteAddress().getAddress()!=null,40302);
                origins.verify(uri.getScheme(),headers.getFirst("Host"),
                    req.getRemoteAddress().getAddress().getHostAddress(),origin);
                var protocols=new WebSocketHttpHeaders(headers).getSecWebSocketProtocol();
                require(protocols.size()==2 && WEB_PROTOCOL.equals(protocols.getFirst())
                    && protocols.get(1).matches("ticket[.][A-Za-z0-9_-]{43}"),40302);
                var binding=web.redeem(protocols.get(1).substring(7),origin);
                supportChat.webSignal(binding.auth(),binding.club(),binding.room(),0,false,true);
                state.put("sub",new Subscription(binding.club(),binding.auth().userId(),true,binding.room()));
                state.put("merchantWeb",binding.auth());
                return true;
            }
            long club=Long.parseLong(headers.getFirst("X-Club-Id"));
            var auth=tokens.verified(headers.getFirst("Authorization"));
            String version=headers.getFirst("X-App-Version");
            boolean staff=STAFF.equals(req.getURI().getPath());
            require(club>0 && (staff || PLAYER.equals(req.getURI().getPath())),40302);
            require((staff?"MERCHANT_MODE":"PLAYER_MODE").equals(headers.getFirst("X-Workspace-Mode"))
                && "APP_ANDROID".equals(headers.getFirst("X-Client-Type")) && version!=null
                && version.matches("[0-9A-Za-z][0-9A-Za-z._-]{0,31}"),40302);
            String conversation=headers.getFirst("X-Conversation-Id");
            long room=conversation==null?0:Long.parseLong(conversation);
            require(conversation==null || (staff && room>0),40302);
            var sub=new Subscription(club,auth.userId(),staff,room);
            authorize(sub,headers,auth,null);
            state.put("sub",sub);
            return true;
        } catch(Api.Failure denied) {
            res.setStatusCode(denied.code==AndroidReleaseGate.REQUIRED?HttpStatus.UPGRADE_REQUIRED:HttpStatus.FORBIDDEN);
            return false;
        } catch(NumberFormatException invalid) {
            res.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
    }
    private boolean authorize(Subscription s,HttpHeaders headers,Tokens.Auth auth,ChatController.NewMessage event) {
        require(auth.userId()==s.user(),40301);
        require(!android.check(headers.getOrEmpty("X-Client-Type"),headers.getOrEmpty(AndroidReleaseGate.BUILD),
            auth,false).blocked(),AndroidReleaseGate.REQUIRED);
        if(s.merchant()) return supportChat.signal(headers.getFirst("Authorization"),s.club(),s.user(),s.room(),
            event==null?0:event.conversation(),event!=null && event.messageId()==0);
        require(gateway.canVisit(s.user(),s.club()),40301);
        return true;
    }
    public void afterHandshake(ServerHttpRequest req,ServerHttpResponse res,WebSocketHandler h,Exception failure) {}
    public void afterConnectionEstablished(WebSocketSession socket) {clients.add(socket);}
    public void afterConnectionClosed(WebSocketSession socket,CloseStatus status) {clients.remove(socket);}
    private void detach(WebSocketSession socket,Exception failure) {
        clients.remove(socket);
        var reason=failure instanceof Api.Failure denied && denied.code==AndroidReleaseGate.REQUIRED
            ?new CloseStatus(1008,AndroidReleaseGate.REASON):CloseStatus.POLICY_VIOLATION;
        try {socket.close(reason);} catch(Exception ignored) {}
    }
    private boolean refresh(WebSocketSession socket,ChatController.NewMessage event,boolean observe) {
        if(socket.getAttributes().get("merchantWeb") instanceof Tokens.Auth auth) {
            var s=sub(socket);
            return supportChat.webSignal(auth,s.club(),s.room(),event==null?0:event.conversation(),
                event!=null && event.messageId()==0,observe);
        }
        var headers=socket.getHandshakeHeaders();
        return authorize(sub(socket),headers,tokens.verified(headers.getFirst("Authorization")),event);
    }
    // 即便没有新消息，退出登录、下班、撤权和转接也会在下一次心跳断开旧订阅。
    @Scheduled(fixedDelay=15000)
    void expireSessions() {
        for(var socket:clients) {
            try {refresh(socket,null,false);} catch(Exception denied) {detach(socket,denied);}
        }
    }
    protected void handleTextMessage(WebSocketSession socket,TextMessage msg) throws Exception {
        if(!"PING".equals(msg.getPayload())) {socket.close(CloseStatus.BAD_DATA);return;}
        try {send(socket,"PONG",null,true);} catch(Exception denied) {detach(socket,denied);}
    }
    private void send(WebSocketSession socket,String text,ChatController.NewMessage event,boolean observe) throws Exception {
        synchronized(socket) {
            if(refresh(socket,event,observe)) socket.sendMessage(new TextMessage(text));
        }
    }
    // 帧只通知游标，内容由 HTTP 鉴权补拉；队列订阅不下发客户、消息正文或会话编号。
    @TransactionalEventListener
    public void notifyMembers(ChatController.NewMessage event) {
        for(var socket:clients) {
            var s=sub(socket);
            if(s.club()!=event.club()) continue;
            try {
                if(s.merchant()) {
                    if(s.room()==0) {
                        send(socket,"{\"type\":\"QUEUE\"}",event,false);
                        continue;
                    }
                    if(s.room()!=event.conversation()) continue;
                } else if(db.find("""
                    SELECT 1 FROM chat_participant p JOIN chat_conversation c USING(club_id,conversation_id)
                    WHERE p.club_id=? AND p.conversation_id=? AND p.user_id=? AND p.left_at IS NULL
                      AND (c.customer_id IS NULL OR c.customer_id=p.user_id) AND (%s)
                      AND (?=0 OR ?>p.visible_after_id)
                    """.formatted(OrderRooms.VISIBLE),event.club(),event.conversation(),s.user(),event.messageId(),event.messageId())==null) continue;
                Object frame=socket.getAttributes().containsKey("merchantWeb")
                    ?Map.of("type","MESSAGE","conversationId",Long.toString(event.conversation()),"messageId",Long.toString(event.messageId()))
                    :Map.of("type","MESSAGE","conversationId",event.conversation(),"messageId",event.messageId());
                send(socket,json.writeValueAsString(frame),event,false);
            } catch(Exception denied) {detach(socket,denied);}
        }
    }
}
