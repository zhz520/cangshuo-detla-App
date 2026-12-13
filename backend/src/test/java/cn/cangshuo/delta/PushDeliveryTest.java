package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@Import(PushDeliveryTest.Fixture.class)
class PushDeliveryTest extends HttpSuite {
    private static final String ACCOUNT="/api/v1/account/push",BIND="/api/v1/push-devices";
    private static final String APP=key().replace("-","").substring(0,24),SECRET=key();
    private static final String MASTER=key().replace("-","")+key().replace("-","");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("delta.account-key",()->MASTER);
    }
    @Autowired Fixture fixture;
    @Autowired PushDelivery delivery;
    @Autowired PushGateway gateway;
    @Autowired AccountSecrets secrets;
    @Autowired PushPolicy policy;

    static MockEnvironment settings() {
        return new MockEnvironment().withProperty("delta.push.provider","jpush")
            .withProperty("delta.push.enabled","true").withProperty("delta.push.dispatch.enabled","true")
            .withProperty("delta.push.app.key",APP).withProperty("delta.push.master.secret",SECRET)
            .withProperty("delta.account-key",MASTER);
    }

    @TestConfiguration
    static class Fixture implements AutoCloseable {
        final ObjectMapper mapper=new ObjectMapper();
        final AtomicInteger cids=new AtomicInteger(),sends=new AtomicInteger(),invalid=new AtomicInteger();
        final Set<String> issued=ConcurrentHashMap.newKeySet();
        HttpServer server;
        volatile JsonNode last;
        volatile boolean unavailable;
        volatile Runnable beforeCid,afterSend;
        @Bean PushGateway localPush() throws IOException {
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/",this::respond);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.start();
            return new JPushGateway(settings(),mapper,URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/"),
                Duration.ofSeconds(3));
        }
        public void close(){if(server!=null)server.stop(0);}
        private void respond(HttpExchange x) throws IOException {
            try(x) {
                String auth="Basic "+Base64.getEncoder().encodeToString((APP+":"+SECRET).getBytes(UTF_8));
                if(!auth.equals(x.getRequestHeaders().getFirst("Authorization"))) {invalid.incrementAndGet();return;}
                byte[] data;
                if(x.getRequestMethod().equals("GET") && x.getRequestURI().toString().equals("/v3/push/cid?count=1&type=push")) {
                    String cid=APP+"-"+UUID.randomUUID();
                    cids.incrementAndGet(); issued.add(cid);
                    if(beforeCid!=null) beforeCid.run();
                    data=mapper.writeValueAsBytes(Map.of("cidlist",List.of(cid)));
                } else if(x.getRequestMethod().equals("POST") && x.getRequestURI().toString().equals("/v3/push")) {
                    JsonNode body=mapper.readTree(x.getRequestBody());
                    if(!issued.contains(body.path("cid").asText()) || body.path("audience").size()!=1
                        || body.path("audience").path("registration_id").size()!=1
                        || !"android".equals(body.at("/platform/0").asText()) || body.at("/options/time_to_live").asInt()!=60)
                        {invalid.incrementAndGet();return;}
                    last=body;
                    sends.incrementAndGet();
                    if(afterSend!=null)afterSend.run();
                    data=mapper.writeValueAsBytes(unavailable?Map.of("error",Map.of("code",500)):Map.of("msg_id",9020234401L));
                } else {invalid.incrementAndGet();return;}
                x.sendResponseHeaders(200,data.length);
                x.getResponseBody().write(data);
            }
        }
    }

    @AfterEach void clean() {
        fixture.unavailable=false;
        fixture.beforeCid=null;
        fixture.afterSend=null;
        db.update("UPDATE push_device SET revoked_at=UTC_TIMESTAMP(3),registration_cipher=NULL WHERE club_id=2 AND revoked_at IS NULL");
        db.update("DELETE FROM usr_push_preference WHERE club_id=2 AND user_id IN (102,104,107)");
        db.update("UPDATE usr_account SET last_active_club_id=2 WHERE user_id=104");
        db.update("UPDATE club_player_profile SET work_duty_status='ON_DUTY' WHERE club_id=2 AND player_profile_id=210");
        db.update("UPDATE club_member_binding SET mute_notifications=0 WHERE club_id=2 AND user_id=104");
        db.update("UPDATE club_role SET push_event_scopes_json=JSON_ARRAY() WHERE club_id=2 AND role_id=301");
        db.update("UPDATE club_staff SET work_duty_status='ON_DUTY' WHERE club_id=2 AND user_id=102");
        db.update("UPDATE plat_system_config SET config_value='1' WHERE config_key='privacy_version'");
        assertEquals(0,fixture.invalid.get());
    }

    private static Map<String,Object> registration(String rid) {
        return Map.of("registrationId",rid,"privacyVersion","1","consent",true);
    }
    private long route(User user){return get(user.at(2),ACCOUNT).path("route").path("deviceId").asLong();}
    private long queue(long device,String kind) {
        return db.number("""
            SELECT MAX(delivery_id) FROM push_delivery WHERE club_id=2 AND device_id=? AND category=?
            """,device,kind);
    }
    private String state(long id) {
        return db.one("SELECT state FROM push_delivery WHERE club_id=2 AND delivery_id=?",id).get("state").toString();
    }
    private long activate(User u) {
        String path=switch(u.mode()) {
            case "MERCHANT_MODE" -> "/merchant-api/v1/push-devices";
            case "BOOSTER_MODE" -> "/api/v1/player/push-devices";
            default -> BIND;
        };
        post(u,path,registration(key()));
        long device=route(u);
        assertTrue(device>0);
        long id=queue(device,"verify");
        delivery.send(2,id);
        assertEquals("ACCEPTED",state(id));
        post(u.at(2),ACCOUNT+"/receipt",Map.of("proof",fixture.last.at("/message/msg_content").asText()));
        assertEquals("RECEIVED",state(id));
        return device;
    }
    private void message(User from,boolean staff) {
        var conversation=post(from,"/api/v1/conversations",staff?Map.of("channel","PRESALE"):Map.of("bossShortId","5371692"));
        post(from,"/api/v1/conversations/"+conversation.path("conversationId").asLong()+"/messages",
            Map.of("body","不能离开本店的私聊内容","clientMessageId",key()));
    }
    private void pref(User u,boolean dnd,String mode) {
        call(u,"PUT","/api/v1/push-preferences",Map.of("enabled",true,"dnd",dnd,"start","00:00","end","00:00",
            "voice",true,"minCents",0,"games",List.of(),"critical",false,"categories",Map.of("chat",mode)),key(),200);
    }

    @Test void missingCredentialsOrWrongTransportNeverEnablesTheProvider() {
        assertTrue(JPushGateway.configured(settings()));
        for(String value:List.of("yes","1","TRUE","", "false")) {
            assertFalse(JPushGateway.configured(settings().withProperty("delta.push.enabled",value)));
            assertFalse(JPushGateway.configured(settings().withProperty("delta.push.dispatch.enabled",value)));
        }
        for(String field:List.of("delta.push.provider","delta.push.app.key","delta.push.master.secret","delta.account-key"))
            assertFalse(JPushGateway.configured(settings().withProperty(field,"")));
        assertThrows(Api.Failure.class,()->new JPushGateway(settings(),json,URI.create("http://127.0.0.1:1/not-allowed/"),Duration.ofMillis(100)));
        assertFalse(new PushDelivery(db,secrets,policy,List.of()).enabled());
        assertThrows(Api.Failure.class,()->gateway.send("not-a-cid",key(),key(),PushGateway.Mode.ALERT));
    }

    @Test void encryptedChallengeRequiresProofFromExactSessionAndNoTenantOrRoleEscalation() {
        var u=login("5371692");
        var other=login("4893512");
        String rid=key(),key=key();
        call(u.at(3),"POST",BIND,registration(rid),key,40301);
        call(other.merchant(2),"POST","/merchant-api/v1/push-devices",registration(rid),key,40302);
        for(Object consent:List.of(false,"true",1))
            call(u,"POST",BIND,Map.of("registrationId",rid,"privacyVersion","1","consent",consent),key,40000);
        call(u,"POST",BIND,Map.of("registrationId",rid,"privacyVersion","0","consent",true),key,40301);
        call(u,"POST",BIND,registration(rid),key,200);
        call(u,"POST",BIND,registration(rid),key,200);
        call(u,"POST",BIND,registration(key()),key,40900);
        long device=route(u),id=queue(device,"verify");
        assertEquals(1,db.number("SELECT COUNT(*) FROM push_delivery WHERE club_id=2 AND device_id=?",device));
        assertFalse(db.one("SELECT registration_cipher FROM push_device WHERE club_id=2 AND device_id=?",device)
            .get("registration_cipher").toString().contains(rid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM api_idempotency WHERE club_id=2 AND request_key=? AND result_json LIKE ?",key,"%"+rid+"%"));
        delivery.send(3,id);
        assertEquals("QUEUED",state(id));
        delivery.send(2,id);
        assertEquals("ACCEPTED",state(id));
        assertFalse(get(u,ACCOUNT).at("/route/verified").asBoolean());
        assertEquals("delta-bind-v1",fixture.last.at("/message/content_type").asText());
        assertFalse(fixture.last.has("notification"));
        assertEquals(rid,fixture.last.at("/audience/registration_id/0").asText());
        String proof=fixture.last.at("/message/msg_content").asText();
        call(other,"POST",ACCOUNT+"/receipt",Map.of("proof",proof),key(),40302);
        call(u,"POST",ACCOUNT+"/receipt",Map.of("proof",proof.substring(0,proof.length()-1)+(proof.endsWith("a")?"b":"a")),key(),40302);
        post(u,ACCOUNT+"/receipt",Map.of("proof",proof));
        post(u,ACCOUNT+"/receipt",Map.of("proof",proof));
        assertEquals("RECEIVED",state(id));
        db.update("UPDATE usr_account SET last_active_club_id=0 WHERE user_id=104");
        db.update("UPDATE usr_account SET last_active_club_id=2 WHERE user_id=104");
        assertEquals(0,route(u));
        assertEquals(0,db.number("SELECT COUNT(*) FROM push_device WHERE club_id=2 AND device_id=? AND registration_cipher IS NOT NULL",device));
    }

    @Test void retriesUseOnePersistedCidConcurrentClaimsAndGenericPayloadOnly() throws Exception {
        var u=login("5371692");
        long device=activate(u);
        message(login("4893512"),false);
        delivery.discover(2);
        delivery.discover(2);
        long id=queue(device,"chat");
        int count=fixture.sends.get(),cids=fixture.cids.get();
        fixture.unavailable=true;
        try(var workers=Executors.newVirtualThreadPerTaskExecutor()) {
            var start=new CountDownLatch(1);
            var tasks=new ArrayList<Future<?>>();
            for(int i=0;i<4;i++)tasks.add(workers.submit(()->{start.await();delivery.send(2,id);return null;}));
            start.countDown();
            for(var result:tasks)result.get(10,TimeUnit.SECONDS);
        }
        assertEquals("RETRY",state(id));
        assertEquals(count+1,fixture.sends.get());
        var payload=fixture.last;
        assertTrue(payload.has("notification"));
        assertFalse(payload.toString().contains("私聊内容"));
        assertFalse(payload.toString().contains("club_id"));
        fixture.unavailable=false;
        db.update("UPDATE push_delivery SET next_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND delivery_id=?",id);
        delivery.send(2,id);
        assertEquals("ACCEPTED",state(id));
        assertEquals(cids+1,fixture.cids.get());
        assertEquals(payload,fixture.last);
        String proof=payload.at("/notification/android/extras/delta_receipt").asText();
        post(u,ACCOUNT+"/receipt",Map.of("proof",proof));
        assertEquals("RECEIVED",state(id));
        delivery.send(2,id);
        assertEquals(count+2,fixture.sends.get());
        post(u,"/api/v1/account/logout",Map.of());
        assertEquals(0,db.number("SELECT COUNT(*) FROM push_device WHERE club_id=2 AND device_id=? AND registration_cipher IS NOT NULL",device));
    }

    @Test void dndBetweenClaimAndSendAndIndependentMuteAndRevocationSuppressReminders() {
        var u=login("5371692");
        long device=activate(u);
        var from=login("4893512");
        message(from,false);
        int count=fixture.sends.get();
        delivery.discover(2);
        long id=queue(device,"chat");
        fixture.beforeCid=()->pref(u,true,"SOUND_VIBRATE");
        delivery.send(2,id);
        assertEquals("SUPPRESSED",state(id));
        fixture.beforeCid=null;
        pref(u,false,"SILENT_BANNER");
        message(from,false);
        delivery.discover(2);
        long next=queue(device,"chat");
        assertTrue(next>id);
        db.update("UPDATE club_member_binding SET mute_notifications=1 WHERE club_id=2 AND user_id=104");
        delivery.send(2,next);
        assertEquals("SUPPRESSED",state(next));
        assertEquals(count,fixture.sends.get());
        db.update("UPDATE club_member_binding SET mute_notifications=0 WHERE club_id=2 AND user_id=104");
        message(from,false);
        delivery.discover(2);
        delivery.send(2,queue(device,"chat"));
        assertEquals("delta-silent-v1",fixture.last.at("/message/content_type").asText());
        assertFalse(fixture.last.has("notification"));
        post(u,"/api/v1/conversations/read-all",Map.of());
        var late=post(u,ACCOUNT+"/receipt",Map.of("proof",fixture.last.at("/message/msg_content").asText()));
        assertTrue(late.path("received").asBoolean());
        assertFalse(late.path("banner").asBoolean());
        post(u,ACCOUNT+"/revoke",Map.of("deviceId",device));
        post(u,ACCOUNT+"/revoke",Map.of("deviceId",device));
        assertEquals(0,route(u));
    }

    @Test void staffMustHaveActualPermissionsEventSubscriptionAndDutyTogether() {
        var staff=login("3902785").merchant(2);
        long device=activate(staff);
        message(login("4893512"),true);
        delivery.discover(2);
        assertEquals(0,db.number("SELECT COUNT(*) FROM push_delivery WHERE club_id=2 AND device_id=? AND category='chat'",device));
        db.update("UPDATE club_role SET push_event_scopes_json=JSON_ARRAY('chat') WHERE club_id=2 AND role_id=301");
        delivery.discover(2);
        long id=queue(device,"chat");
        db.update("UPDATE club_staff SET work_duty_status='OFF_DUTY' WHERE club_id=2 AND user_id=102");
        delivery.send(2,id);
        assertEquals("SUPPRESSED",state(id));
        call(staff,"POST","/merchant-api/v1/rbac/roles",Map.of("name","不可越权","permissions",List.of("staff.duty"),
            "pushEvents",List.of("chat")),key(),40302);
        db.update("UPDATE plat_system_config SET config_value='2' WHERE config_key='privacy_version'");
        delivery.expire(2);
        assertEquals(0,route(staff));
    }

    @Test void boosterTakesOnlyEligibleNewOffersAndMasterSwitchDestroysTheRoute() {
        var booster=login("5371692").booster(2);
        long device=activate(booster);
        long order=Db.id();
        db.update("""
            INSERT INTO trd_order(order_id,club_id,order_no,customer_user_id,order_mode,product_id,sku_id,
              product_snapshot_json,total_amount_cents,pay_amount_cents,platform_fee_rate_bps,order_status,paid_at)
            SELECT ?,2,?,107,'NORMAL',product_id,sku_id,JSON_OBJECT('title','通知测试','name',name),
              price_cents,price_cents,600,'WAIT_GRAB',UTC_TIMESTAMP(3)
            FROM product_sku WHERE club_id=2 AND sku_id=2103
            """,order,"PN"+order);
        var preferences=get(booster,"/api/v1/player/push-preferences").deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)preferences).put("minCents",1000000000);
        call(booster,"PUT","/api/v1/player/push-preferences",preferences,key(),200);
        delivery.discover(2);
        assertEquals(0,db.number("SELECT COUNT(*) FROM push_delivery WHERE club_id=2 AND device_id=? AND category='hall'",device));
        ((com.fasterxml.jackson.databind.node.ObjectNode)preferences).put("minCents",0);
        call(booster,"PUT","/api/v1/player/push-preferences",preferences,key(),200);
        delivery.discover(2);
        long id=queue(device,"hall");
        db.update("UPDATE club_player_profile SET work_duty_status='OFF_DUTY' WHERE club_id=2 AND player_profile_id=210");
        delivery.send(2,id);
        assertEquals("SUPPRESSED",state(id));
        ((com.fasterxml.jackson.databind.node.ObjectNode)preferences).put("enabled",false);
        call(booster,"PUT","/api/v1/player/push-preferences",preferences,key(),200);
        assertEquals(0,route(booster));
    }

    @Test void onlyProvedNewerDeviceCanRetireAnOfflineSessionAndAnOlderChallengeCannotReclaimIt() {
        var old=login("5371692");
        var newer=login("4893512");
        String rid=key();
        post(old,BIND,registration(rid));
        long original=route(old);
        delivery.send(2,queue(original,"verify"));
        String first=fixture.last.at("/message/msg_content").asText();
        post(old,ACCOUNT+"/receipt",Map.of("proof",first));
        var stale=login("3902785");
        post(stale,BIND,registration(rid));
        delivery.send(2,queue(route(stale),"verify"));
        String late=fixture.last.at("/message/msg_content").asText();
        post(newer,BIND,registration(rid));
        assertEquals(original,route(old));
        long replacement=route(newer);
        delivery.send(2,queue(replacement,"verify"));
        String fresh=fixture.last.at("/message/msg_content").asText();
        post(newer,ACCOUNT+"/receipt",Map.of("proof",fresh));
        assertEquals(0,route(old));
        assertEquals(0,route(stale));
        call(stale,"POST",ACCOUNT+"/receipt",Map.of("proof",late),key(),40302);
        call(old,"POST",ACCOUNT+"/receipt",Map.of("proof",first),key(),40302);
        assertEquals(replacement,route(newer));
        assertEquals(1,db.number("SELECT COUNT(*) FROM push_device WHERE club_id=2 AND registration_cipher IS NOT NULL"));
    }

    @Test void failedAttemptsExhaustOneCidAndCleanupDoesNotRequireAnySender() {
        var u=login("5371692");
        post(u,BIND,registration(key()));
        long device=route(u),id=queue(device,"verify");
        fixture.unavailable=true;
        int before=fixture.sends.get(),issued=fixture.cids.get();
        for(int i=0;i<4;i++){
            db.update("UPDATE push_delivery SET next_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND delivery_id=?",id);
            delivery.send(2,id);
        }
        assertEquals(before+3,fixture.sends.get());
        assertEquals(issued+1,fixture.cids.get());
        assertEquals("UNKNOWN",state(id));
        db.update("UPDATE push_device SET created_at=UTC_TIMESTAMP(3)-INTERVAL 100 SECOND WHERE club_id=2 AND device_id=?",device);
        var closed=new PushDelivery(db,secrets,policy,List.of());
        closed.expire(2);
        assertEquals(0,db.number("SELECT COUNT(*) FROM push_device WHERE club_id=2 AND device_id=? AND registration_cipher IS NOT NULL",device));
    }

    @Test void lateOwnerCannotSendAndEarlyReceiptWinsOverTransportCompletion() {
        var u=login("5371692");
        post(u,BIND,registration(key()));
        long id=queue(route(u),"verify");
        int before=fixture.sends.get();
        fixture.beforeCid=()->db.update("""
            UPDATE push_delivery SET lease_id=17,next_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND
             WHERE club_id=2 AND delivery_id=?
            """,id);
        delivery.send(2,id);
        assertEquals(before,fixture.sends.get());
        assertEquals("SENDING",state(id));
        fixture.beforeCid=null;
        fixture.afterSend=()->post(u,ACCOUNT+"/receipt",Map.of("proof",fixture.last.at("/message/msg_content").asText()));
        delivery.send(2,id);
        assertEquals("RECEIVED",state(id));
        assertEquals(before+1,fixture.sends.get());
        assertTrue(get(u,ACCOUNT).at("/route/verified").asBoolean());
    }
}
