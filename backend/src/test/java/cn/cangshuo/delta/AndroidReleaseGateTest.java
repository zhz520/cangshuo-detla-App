package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import jakarta.servlet.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Import(AndroidReleaseGateTest.VersionRaceConfig.class)
class AndroidReleaseGateTest extends HttpSuite {
    private static final String A="/api/v1/",M="/merchant-api/v1/",OPS="/platform-api/v1/ops/";
    @DynamicPropertySource static void governance(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    private record Admin(String token,GovernanceFixture.Operator op) {}
    record Pause(String key,CountDownLatch entered,CountDownLatch resume) {
        Pause(){this(HttpSuite.key(),new CountDownLatch(1),new CountDownLatch(1));}
    }
    @TestConfiguration(proxyBeanMethods=false)
    static class VersionRaceConfig implements WebMvcConfigurer {
        static final String HEADER="X-Test-Android-Boundary";
        final AtomicReference<Pause> pause=new AtomicReference<>();
        @Bean @Primary SmsGateway challengeOnlySms() {
            return new SmsGateway() {
                @Override public String send(String requestId,String phone,String purpose,String code) {
                    throw new AssertionError("challenge fixture must not send SMS");
                }
                @Override public Result query(String requestId,String phone,String purpose,String bizId,String day) {
                    throw new AssertionError("challenge fixture must not query SMS delivery");
                }
            };
        }
        @Override public void addInterceptors(InterceptorRegistry registry) {
            // Test hook only: run after the genuine Gateway has admitted the request,
            // before any controller transaction or credential mutation begins.
            registry.addInterceptor(new HandlerInterceptor(){
                @Override public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler) throws Exception {
                    var current=pause.get();
                    if(current!=null && current.key().equals(req.getHeader(HEADER)) && pause.compareAndSet(current,null)) {
                        current.entered().countDown();
                        if(!current.resume().await(12,TimeUnit.SECONDS))throw new IllegalStateException("release barrier timeout");
                    }
                    return true;
                }
            }).order(Ordered.LOWEST_PRECEDENCE);
        }
    }
    @Autowired VersionRaceConfig race;
    private JsonNode ops(Admin admin,String path,Object body,String permission,String intent) throws Exception {
        String key=key();
        var b=HttpRequest.newBuilder(URI.create(base()+OPS+path)).header("X-Client-Type","PLATFORM_WEB")
            .header("Authorization","Bearer "+admin.token());
        if(body!=null) {
            b.header("Content-Type","application/json").header("Idempotency-Key",key);
            if(intent!=null)b.header("X-Operator-Proof",GovernanceFixture.sign("operator",admin.op().sub(),
                Map.of("permission",permission,"operation","WEB_APPROVAL","key",sha(key),"intent",intent)));
            b.POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        }
        var r=http.send(b.build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,r.statusCode(),path);
        return json.readTree(r.body()).required("data");
    }
    private JsonNode pending(Admin maker,Admin checker,int prior,int floor) throws Exception {
        var value=Map.of("client","APP_ANDROID","minimumCode",floor,"latestCode",900,"latestName","9.0.0",
            "rolloutBps",0,"notes","本地并发门禁");
        String preview=ops(maker,"versions",Map.of("expected",prior,"value",value),null,null).required("intent").textValue();
        String change=ops(maker,"versions",Map.of("expected",prior,"value",value,"intent",preview),"A10.write",preview)
            .required("id").textValue();
        for(var item:ops(checker,"delivery",null,null,null).required("pending"))
            if(change.equals(item.required("id").textValue()))return item;
        throw new AssertionError("approved-version fixture missing its real signed proposal");
    }
    private JsonNode commit(Admin checker,JsonNode staged) throws Exception {
        String intent=staged.required("approveIntent").textValue();
        return ops(checker,"A10/review",Map.of("id",staged.required("id").textValue(),"accept",true,"intent",intent),
            "A10.approve",intent);
    }
    private void crossesPublication(User actor,String path,Object body,String build,Admin checker,JsonNode staged) throws Exception {
        var halt=new Pause();
        assertTrue(race.pause.compareAndSet(null,halt));
        var request=request(actor,path).header("Content-Type","application/json").header("Idempotency-Key",key())
            .header("X-App-Build",build).header(VersionRaceConfig.HEADER,halt.key())
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        var inflight=http.sendAsync(request.build(),HttpResponse.BodyHandlers.ofString());
        try {
            assertTrue(halt.entered().await(5,TimeUnit.SECONDS),"request must pass the real HTTP gateway before publication");
            assertEquals("ACTIVE",commit(checker,staged).required("state").textValue());
        } finally {
            halt.resume().countDown();
            race.pause.compareAndSet(halt,null);
        }
        var blocked=inflight.get(8,TimeUnit.SECONDS);
        assertEquals(426,blocked.statusCode());
        assertEquals(42600,json.readTree(blocked.body()).required("code").asInt());
    }

    private JsonNode requestApi(User user,String client,String verb,String path,Object body,int expected,String... builds) throws Exception {
        var b=request(user,path).setHeader("X-Client-Type",client).setHeader("X-App-Version","99.99.99");
        for(String value:builds)b.header("X-App-Build",value);
        if(!"GET".equals(verb))b.header("Idempotency-Key",key()).header("Content-Type","application/json");
        var r=http.send(b.method(verb,body==null?HttpRequest.BodyPublishers.noBody():
            HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(expected==200?200:expected/100,r.statusCode(),client+" "+verb+" "+path);
        var envelope=json.readTree(r.body());
        assertEquals(expected,envelope.required("code").asInt());
        if(expected==42600) {
            assertEquals("ANDROID_UPDATE_REQUIRED",envelope.required("message").textValue());
            assertTrue(envelope.required("data").isNull());
        }
        return WebFixtureCookies.merchantBody(envelope.required("data"),path,r);
    }
    private JsonNode android(User user,String verb,String path,Object body,int expected,String... builds) throws Exception {
        return requestApi(user,"APP_ANDROID",verb,path,body,expected,builds);
    }
    private User loginAs(String client,String shorts) throws Exception {
        var data=requestApi(GUEST.at(0),client,"POST",A+"auth/password-login",
            Map.of("bossShortId",shorts,"password",LocalMysql.PASSWORD),200);
        return new User(data.required("accessToken").textValue(),data.required("lastActiveClubId").asLong(),"PLAYER_MODE");
    }
    private CompletableFuture<WebSocket> socket(User u,String path,WebSocket.Listener listener,String... builds) {
        var b=http.newWebSocketBuilder().header("Authorization","Bearer "+u.token())
            .header("X-Workspace-Mode",u.mode()).header("X-Club-Id",Long.toString(u.club()))
            .header("X-Client-Type","APP_ANDROID").header("X-App-Version","99.99.99");
        for(String build:builds)b.header("X-App-Build",build);
        return b.buildAsync(URI.create("ws://127.0.0.1:"+port+path),listener);
    }
    private void socketDenied(User actor,String path,String... builds) {
        var error=assertThrows(ExecutionException.class,
            ()->socket(actor,path,new WebSocket.Listener(){},builds).get(5,TimeUnit.SECONDS));
        assertEquals(426,assertInstanceOf(WebSocketHandshakeException.class,error.getCause()).getResponse().statusCode());
    }

    @Test void publishedAndroidMinimumRevokesOldBusinessAccessAndKeepsExplicitRecoveryAndOtherClients() throws Exception {
        var g=new GovernanceFixture(this);
        var f=new PlatformFixture(this);
        var a=g.operator();var b=g.operator();
        var maker=new Admin(f.login(a.id(),"OPS_MAKER"),a);
        var checker=new Admin(f.login(b.id(),"OPS_CHECKER"),b);
        var owner=login("3902785").merchant(2);
        var buyer=login("4893512").at(2);
        var booster=login("5371692").booster(2);
        var ios=loginAs("APP_IOS","4893512");
        var harmony=loginAs("APP_HARMONY","4893512");
        assertEquals("APP_ANDROID",db.one("""
            SELECT client_type FROM usr_login_session WHERE user_id=102 AND client_type='APP_ANDROID'
            """).get("client_type"));
        var closes=new CompletableFuture<String>();
        var legacy=socket(owner,M+"ws/chat",new WebSocket.Listener(){
            @Override public CompletionStage<?> onClose(WebSocket ws,int code,String reason) {
                closes.complete(code+":"+reason);return null;
            }
        }).get(5,TimeUnit.SECONDS);
        try {
            // A pending proposal does not authorize anything; prior requests without build still work.
            var policy=Map.of("client","APP_ANDROID","minimumCode",800,"latestCode",900,"latestName","9.0.0",
                "rolloutBps",0,"notes","本地签名演练");
            var preview=ops(maker,"versions",Map.of("expected",0,"value",policy),null,null).required("intent").textValue();
            ops(maker,"versions",Map.of("expected",0,"value",policy,"intent",preview),"A10.write",preview);
            android(buyer,"GET",A+"my-clubs",null,200);
            var stage=ops(checker,"delivery",null,null,null).path("pending").get(0);
            String intent=stage.required("approveIntent").textValue();
            assertEquals("ACTIVE",ops(checker,"A10/review",Map.of("id",stage.required("id").textValue(),"accept",true,"intent",intent),
                "A10.approve",intent).required("state").textValue());

            var boot=android(buyer,"GET",A+"bootstrap",null,200);
            assertEquals(800,boot.at("/version/minimumCode").asInt());
            assertTrue(boot.at("/version/updateRequired").asBoolean());
            assertFalse(boot.at("/version/eligible").asBoolean());
            assertTrue(boot.required("clubs").isEmpty());
            assertFalse(boot.has("identities"));
            assertFalse(boot.has("externalPromoter"));
            assertEquals(1,boot.required("officialExperienceClubId").asLong());
            assertTrue(boot.required("privacyVersion").isTextual());
            assertTrue(boot.has("maintenance"));
            var validBoot=android(buyer,"GET",A+"bootstrap",null,200,"800");
            assertTrue(validBoot.has("identities"));
            assertFalse(validBoot.at("/version/updateRequired").asBoolean());
            // Same real renderer/MAC/short-lived challenge table as regular SMS login, but no SMS adapter I/O.
            var image=android(GUEST.at(0),"GET",A+"auth/challenge",null,200,"799");
            String challengeId=image.required("challengeId").textValue();
            assertEquals(challengeId,UUID.fromString(challengeId).toString());
            byte[] png=Base64.getDecoder().decode(image.required("imageBase64").textValue());
            assertTrue(png.length>8);
            assertEquals("89504e470d0a1a0a",HexFormat.of().formatHex(png,0,8));
            assertEquals(1,db.number("""
                SELECT COUNT(*) FROM auth_challenge WHERE challenge_id=? AND expires_at>UTC_TIMESTAMP(3)
                """,challengeId));

            android(buyer,"GET",A+"my-clubs",null,42600);
            for(String invalid:List.of("799","0800","+800","8e2","2147483648"))
                android(buyer,"GET",A+"my-clubs",null,42600,invalid);
            android(buyer,"GET",A+"my-clubs",null,42600,"800","800");
            android(buyer,"GET",A+"my-clubs",null,200,"800");
            android(owner,"GET",M+"orders",null,42600);
            android(owner,"GET",M+"orders",null,200,"800");
            android(booster,"GET",A+"player/me",null,42600,"799");
            android(booster,"GET",A+"player/me",null,200,"800");
            long before=db.number("SELECT COUNT(*) FROM chat_conversation");
            android(buyer,"POST",A+"conversations",Map.of("channel","PRESALE"),42600,"799");
            assertEquals(before,db.number("SELECT COUNT(*) FROM chat_conversation"));
            android(GUEST.at(0),"POST",A+"auth/password-login",
                Map.of("bossShortId","4893512","password",LocalMysql.PASSWORD),42600);
            android(GUEST.at(0),"POST",A+"auth/password-login",
                Map.of("bossShortId","4893512","password",LocalMysql.PASSWORD),200,"800");

            requestApi(ios,"APP_IOS","GET",A+"my-clubs",null,200);
            requestApi(harmony,"APP_HARMONY","GET",A+"my-clubs",null,200);
            requestApi(GUEST,"H5_BROWSER","GET",A+"club/storefront",null,200);
            requestApi(buyer,"APP_IOS","GET",A+"my-clubs",null,40100);
            android(ios,"GET",A+"my-clubs",null,40100,"800");
            var web=requestApi(GUEST.merchant(0),"MERCHANT_WEB","POST",M+"auth/password-login",
                Map.of("shortId","3902785","password",LocalMysql.PASSWORD),200);
            requestApi(new User(web.required("token").textValue(),2,"MERCHANT_MODE"),"MERCHANT_WEB","GET",M+"orders",null,200);

            // An already established socket and both Android workspaces see the same floor.
            if(!closes.isDone())legacy.sendText("PING",true);
            assertEquals("1008:ANDROID_UPDATE_REQUIRED",closes.get(5,TimeUnit.SECONDS));
            socketDenied(owner,M+"ws/chat");
            socketDenied(buyer,A+"ws/chat","799");
            var frames=new LinkedBlockingQueue<String>();
            var current=socket(owner,M+"ws/chat",new WebSocket.Listener(){
                @Override public CompletionStage<?> onText(WebSocket ws,CharSequence text,boolean last){
                    frames.add(text.toString());ws.request(1);return null;
                }
            },"800").get(5,TimeUnit.SECONDS);
            try {
                current.sendText("PING",true).join();
                assertEquals("PONG",frames.poll(5,TimeUnit.SECONDS));
            } finally {current.abort();}

            // Archive is a distinct account capability; once updated it still needs no active tenant membership.
            db.update("UPDATE club_member_binding SET member_status='LEFT' WHERE club_id=2 AND user_id=107");
            android(buyer.at(0),"GET",A+"order-archive",null,42600);
            android(buyer.at(0),"GET",A+"order-archive",null,200,"800");
            android(buyer,"POST",A+"account/logout",null,200);
            android(buyer,"GET",A+"my-clubs",null,40100,"800");
        } finally {legacy.abort();}
    }

    @Test void firstAndLaterPublicationFenceRequestsAlreadyAdmittedByTheGateway() throws Exception {
        var g=new GovernanceFixture(this);
        var f=new PlatformFixture(this);
        var a=g.operator();var b=g.operator();
        var maker=new Admin(f.login(a.id(),"OPS_MAKER"),a);
        var checker=new Admin(f.login(b.id(),"OPS_CHECKER"),b);
        var buyer=login("4893512").at(2);
        var channel=Map.of("channel","PRESALE");
        var login=Map.of("bossShortId","4893512","password",LocalMysql.PASSWORD);
        long chats=db.number("SELECT COUNT(*) FROM chat_conversation");
        crossesPublication(buyer,A+"conversations",channel,"799",checker,pending(maker,checker,0,800));
        assertEquals(chats,db.number("SELECT COUNT(*) FROM chat_conversation"));
        android(buyer,"POST",A+"conversations",channel,200,"800");

        long sessions=db.number("SELECT COUNT(*) FROM usr_login_session WHERE user_id=107 AND client_type='APP_ANDROID'");
        crossesPublication(GUEST.at(0),A+"auth/password-login",login,"800",checker,pending(maker,checker,1,850));
        assertEquals(sessions,db.number("SELECT COUNT(*) FROM usr_login_session WHERE user_id=107 AND client_type='APP_ANDROID'"));
        android(GUEST.at(0),"POST",A+"auth/password-login",login,200,"850");
        android(buyer,"POST",A+"account/logout",null,200);
    }
}
