package cn.cangshuo.delta;

import java.net.URI;
import java.net.http.*;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

class WebModerationTest extends HttpSuite {
    private PlatformAdminFixture.Account admin;
    @BeforeEach void loginTestAdmin() throws Exception {
        assertTrue(db.isolated(false));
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
        for(var event:events.required("alerts"))if("OFF_PLATFORM".equals(event.path("category").asText()))
            id=event.path("signalId").asText();
        assertFalse(id.isEmpty());
        String url="context?"+date+"&signalId="+id;
        api(url.replace("clubId="+club,"clubId=998877"),null,null,40400);
        var context=api(url,null,null,200);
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
