package cn.cangshuo.delta;

import java.net.URI;
import java.net.http.*;
import java.security.SecureRandom;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

@org.springframework.test.annotation.DirtiesContext(
    classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class WebModerationTest extends HttpSuite {
    // Use only a generated per-process test key. The real feature must remain closed
    // without a configured HMAC key; no legacy signing provider is enabled here.
    private static final String TEST_ACCOUNT_KEY=HexFormat.of().formatHex(new SecureRandom().generateSeed(32));
    @DynamicPropertySource static void accountKey(DynamicPropertyRegistry r) {
        r.add("delta.account-key",()->TEST_ACCOUNT_KEY);
    }
    @Autowired AccountSecrets secrets;
    private PlatformAdminFixture.Account admin;
    @BeforeEach void loginTestAdmin() throws Exception {
        assertTrue(db.isolated(false));
        assertTrue(secrets.configured());
        admin=new PlatformAdminFixture(this).first();
    }

    private JsonNode api(String path,Object body,String idem,int code) throws Exception {
        var req=HttpRequest.newBuilder(URI.create(base()+"/platform-api/v1/ops/publishing/"+path))
            .header("Authorization","Bearer "+admin.token()).header("X-Client-Type","PLATFORM_WEB");
        if(body!=null) {
            var payload=json.valueToTree(body);
            ((com.fasterxml.jackson.databind.node.ObjectNode)payload).put("currentPassword",admin.password());
            req.header("Content-Type","application/json").header("Idempotency-Key",idem)
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(payload)));
        }
        var response=http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        var envelope=json.readTree(response.body());
        assertEquals(code,envelope.required("code").asInt(),path);
        assertFalse(response.body().contains(admin.password()));
        return envelope.path("data");
    }

    @Test void moderationNeedsRegisteredAssetExactScopeAndLivePreview() throws Exception {
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count)
            SELECT 1,?,owner_user_id,scope,mime_type,content,SHA2(content,256),OCTET_LENGTH(content)
            FROM media_file WHERE club_id=1 AND media_id=11
            """,71001);
        String path="preview?clubId=1&kind=STORE&itemId=71001&revision=1&purpose=MODERATION&chunk=0";
        api(path,null,null,40400);
        db.update("INSERT INTO merchant_media_asset(club_id,media_id) VALUES(1,71001)");
        api(path.replace("MODERATION","DOWNLOAD"),null,null,40302);
        api(path.replace("clubId=1","clubId=2"),null,null,40400);
        api(path.replace("revision=1","revision=2"),null,null,40400);
        var media=api("media?clubId=1&kind=STORE",null,null,200);
        assertFalse(media.toString().contains("owner_user_id"));
        assertFalse(media.toString().contains("content"));
        var preview=api(path,null,null,200);
        String stamp=preview.required("snapshot").asText(),idem=key();
        var body=new HashMap<String,Object>(Map.of("clubId",1,"kind","STORE","itemId","71001",
            "revision","1","allow",true,"snapshot",stamp));
        assertEquals("PASSED",api("media",body,idem,200).required("state").asText());
        api("media",body,idem,200);
        body.put("allow",false);
        api("media",body,key(),40907);
        body.put("snapshot",api(path,null,null,200).required("snapshot").asText());
        assertEquals("REMOVED",api("media",body,key(),200).required("state").asText());
        api(path,null,null,40400);
        assertEquals(1,db.number("SELECT COUNT(*) FROM merchant_media_asset WHERE club_id=1 AND media_id=71001 AND archived_at IS NOT NULL"));
        assertEquals(2,db.number("SELECT COUNT(*) FROM plat_web_media_review WHERE club_id=1 AND item_id=71001"));
    }

    @Test void platformDisplayRequiresAnActualLiveCommercialBindingAndNoPrivateOverlap() throws Exception {
        db.update("""
            INSERT INTO media_file(club_id,media_id,platform_actor,platform_label,scope,mime_type,content,sha256,bytes_count,voice_sec)
            SELECT 2,71002,?,'roster','STORE','audio/wav',content,SHA2(content,256),OCTET_LENGTH(content),4
            FROM media_file WHERE club_id=2 AND media_id=22
            """,admin.actor());
        String path="preview?clubId=2&kind=STORE&itemId=71002&revision=1&purpose=MODERATION&chunk=0";
        api(path,null,null,40400); // A platform uploader alone conveys no moderation scope.
        api(path.replace("71002","22"),null,null,40400); // A private profile source remains private.
        db.update("""
            INSERT INTO media_file(club_id,media_id,platform_actor,platform_label,scope,mime_type,content,sha256,bytes_count)
            SELECT 2,71003,?,'image','STORE',mime_type,content,SHA2(content,256),OCTET_LENGTH(content)
            FROM media_file WHERE club_id=1 AND media_id=11
            """,admin.actor());
        db.update("""
            INSERT INTO merchant_storefront(club_id,hours,public_license_media_id,price_list_media_id)
            VALUES(2,'09:00',71003,71003)
            ON DUPLICATE KEY UPDATE public_license_media_id=71003,price_list_media_id=71003
            """);
        String photo=path.replace("71002","71003");
        api(photo,null,null,40400);
        db.update("UPDATE merchant_storefront SET public_license_media_id=NULL WHERE club_id=2");
        db.update("UPDATE club_member_binding SET background_id=71003 WHERE club_id=2 AND user_id=107");
        api(photo,null,null,40400);
        db.update("UPDATE club_member_binding SET background_id=NULL WHERE club_id=2 AND user_id=107");
        if(db.number("SELECT COUNT(*) FROM flyway_schema_history WHERE version IN ('049','49') AND success=1")==0) {
            api(photo,null,null,40400);
            return;
        }
        assertEquals("image/png",api(photo,null,null,200).required("mime").asText());
        db.update("UPDATE merchant_storefront SET price_list_media_id=NULL WHERE club_id=2");
        api(photo,null,null,40400);
        db.update("UPDATE club_player_profile SET voice_media_id=71002 WHERE club_id=2 AND player_profile_id=210");
        api(path.replace("clubId=2","clubId=1"),null,null,40400);
        api(path.replace("MODERATION","DOWNLOAD"),null,null,40302);
        var owner=admin;
        admin=new PlatformAdminFixture(this).delegate(owner,"OPERATIONS_READER");
        try { api(path,null,null,40302); } finally { admin=owner; }
        var clip=api(path,null,null,200);
        assertEquals("audio/wav",clip.required("mime").textValue());
        var viewer=login("4893512");
        String resource="/api/v1/club/media/2/71002";
        assertEquals(200,http.send(request(viewer,resource).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        var body=Map.of("clubId",2,"kind","STORE","itemId","71002","revision","1","allow",false,
            "snapshot",clip.required("snapshot").textValue());
        assertEquals("REMOVED",api("media",body,key(),200).required("state").asText());
        api(path,null,null,40400);
        assertEquals(404,http.send(request(viewer,resource).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM club_player_profile WHERE club_id=2 AND player_profile_id=210 AND audit_status='APPROVED'
              AND voice_media_id IS NULL AND voice_duration_sec=0
            """));
    }


    @Test void afterSaleRetainsLegitimateServiceButNotAnUnrelatedContact() throws Exception {
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=107",sha(key()));
        long duplicate=Db.id();
        db.update("""
            INSERT INTO usr_account(user_id,boss_short_id,age_status,password_hash,id_card_hash,last_active_club_id)
            SELECT ?,'93188157',age_status,password_hash,id_card_hash,2 FROM usr_account WHERE user_id=107
            """,duplicate);
        db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(2,?,'','合成验收')",duplicate);
        var buyer=login("4893512");
        var pendingCustomer=login("93188157");
        String conversations="/api/v1/conversations";
        var afterSale=Map.of("channel","AFTERSALE");
        var item=Map.of("skuId",2103,"quantity",1);
        long paid=post(buyer,"/api/v1/orders",item).required("orderId").asLong();
        long pending=post(pendingCustomer,"/api/v1/orders",item).required("orderId").asLong();
        var attempt=post(buyer,"/api/v1/pay/prepay",Map.of("orderId",paid)).required("paymentAttemptId").asText();
        post(buyer,"/api/v1/local/pay/"+attempt+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",3990));
        long contact=post(pendingCustomer,conversations,afterSale).required("conversationId").asLong();
        String pendingMessages=conversations+"/"+contact+"/messages";
        post(pendingCustomer,pendingMessages,Map.of("body","保存既有会话内容","clientMessageId",key()));
        long staff=Db.num(db.one("SELECT staff_user_id FROM chat_conversation WHERE club_id=2 AND conversation_id=?",contact),"staff_user_id");
        var assigned=login(staff==102?"3902785":"5371692").merchant(2);

        api("restrictions",Map.of("seq",0,"expected",0,"draft",false,"value",Map.of("scope","PERSON",
            "bossShortId","4893512","blocked",true,"reason","HARASSMENT")),key(),200);
        // The settled order is retained for its buyer only. The other account's unpaid
        // reservation and pre-existing customer service room do not establish that case.
        call(pendingCustomer,"POST",conversations,afterSale,key(),40302);
        call(pendingCustomer,"POST",pendingMessages,Map.of("body","一般客服接待","clientMessageId",key()),key(),40302);
        String merchantMessages="/merchant-api/v1/conversations/"+contact+"/messages";
        call(assigned,"POST",merchantMessages,Map.of("body","客服跟进","clientMessageId",key()),key(),40302);
        assertEquals(1,get(pendingCustomer,pendingMessages).size());
        get(pendingCustomer,"/api/v1/orders/"+pending);

        long eligible=post(buyer,conversations,afterSale).required("conversationId").asLong();
        post(buyer,conversations+"/"+eligible+"/messages",Map.of("body","已付订单售后","clientMessageId",key()));
        long bound=Db.num(db.one("SELECT staff_user_id FROM chat_conversation WHERE club_id=2 AND conversation_id=?",eligible),"staff_user_id");
        var reviewer=login(bound==102?"3902785":"5371692").merchant(2);
        post(reviewer,"/merchant-api/v1/conversations/"+eligible+"/messages",
            Map.of("body","继续受理售后","clientMessageId",key()));
        long orderRoom=post(buyer,"/api/v1/orders/"+paid+"/conversation",Map.of()).required("conversationId").asLong();
        post(buyer,conversations+"/"+orderRoom+"/messages",Map.of("body","保留履约沟通","clientMessageId",key()));

        var rule=api("blacklist",null,null,200).required("records").get(0);
        api("restrictions",Map.of("seq",1,"expected",1,"draft",false,"value",Map.of("scope","PERSON",
            "bossShortId","4893512","blocked",false,"reason","REVOKE","targetRef",rule.required("target").asText())),key(),200);
        assertEquals(contact,post(pendingCustomer,conversations,afterSale).required("conversationId").asLong());
        post(pendingCustomer,pendingMessages,Map.of("body","恢复客服会话","clientMessageId",key()));
        post(assigned,merchantMessages,Map.of("body","恢复后台回复","clientMessageId",key()));
    }

    @Test void noChatBodyOrIdentityLeavesReviewAndRestrictionResolvesOnlyTheActualSender() throws Exception {
        var buyer=login("4893512");
        var club=buyer.club();
        long room=post(buyer,"/api/v1/conversations",Map.of("channel","PRESALE")).path("conversationId").asLong();
        var day=FinanceReports.yesterday();
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=107",sha(key()));
        String marker="私下转账 未遮蔽标记 13900000000";
        db.update("""
            INSERT INTO chat_message(club_id,conversation_id,message_id,sender_id,client_message_id,body,sent_at)
            VALUES(?,?,?,107,?,?,?)
            """,club,room,Db.id(),key(),marker,day.atTime(4,12));
        String date="clubId="+club+"&date="+day;
        var args=Map.of("clubId",Long.toString(club),"date",day.toString());
        assertFalse(api("signals?"+date,null,null,200).path("observed").asBoolean());
        api("scan",args,key(),200);
        api("scan",args,key(),200);
        var events=api("signals?"+date,null,null,200);
        String id="";
        for(var event:events.required("alerts"))if("OFF_PLATFORM".equals(event.path("category").asText())) {
            assertEquals("12:12",event.required("localTime").asText());
            id=event.path("signalId").asText();
        }
        assertFalse(id.isEmpty());
        String url="context?"+date+"&signalId="+id;
        api(url.replace("clubId="+club,"clubId=998877"),null,null,40400);
        var context=api(url,null,null,200);
        assertTrue(context.required("context").get(0).has("localTime"));
        for(var item:List.of(events,context)){
            assertFalse(item.toString().contains("未遮蔽标记"));
            assertFalse(item.toString().contains("13900000000"));
            assertFalse(item.toString().contains("4893512"));
            assertFalse(item.toString().contains("sender_id"));
        }
        var order=Map.of("skuId",1101,"quantity",1,"expectedCents",990);
        // A second synthetic account in the official store uses the same verified identity.
        long alias=Db.id();
        db.update("""
            INSERT INTO usr_account(user_id,boss_short_id,age_status,password_hash,id_card_hash,last_active_club_id)
            SELECT ?,'93387215',age_status,password_hash,id_card_hash,1 FROM usr_account WHERE user_id=107
            """,alias);
        db.update("""
            INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname)
            VALUES(1,?,'','联动用例')
            """,alias);
        var demo=login("93387215").at(1);
        String orderKey=key();
        var prior=call(demo,"POST",DemoController.ORDERS,order,orderKey,200);
        var handle=Map.of("clubId",club,"signalId",id,"date",day.toString(),"action","RESTRICTED",
            "snapshot",context.required("snapshot").asText());
        String idem=key();
        api("signals",handle,idem,200);
        api("signals",handle,idem,200);
        api("signals",handle,key(),40907);
        call(buyer,"POST","/api/v1/conversations/"+room+"/messages",
            Map.of("body","验证新消息限制","clientMessageId",key()),key(),40302);
        assertEquals(1,db.number("SELECT COUNT(*) FROM chat_message WHERE club_id=? AND conversation_id=? AND body=?",club,room,marker));
        assertEquals(prior,call(demo,"POST",DemoController.ORDERS,order,orderKey,200));
        call(demo,"POST",DemoController.ORDERS,order,key(),40302);
        get(demo,DemoController.ORDERS);
        var active=api("blacklist",null,null,200).required("records").get(0);
        assertTrue(active.required("extended").asBoolean());
        assertFalse(active.toString().contains("4893512"));
        api("restrictions",Map.of("seq",1,"expected",1,"draft",false,"value",Map.of("scope","PERSON",
            "bossShortId","4893512","blocked",false,"reason","REVOKE","targetRef",active.required("target").textValue())),key(),200);
        post(demo,DemoController.ORDERS,order);
    }
}
