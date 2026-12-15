package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.context.*;
import org.springframework.beans.factory.annotation.Autowired;
import static org.junit.jupiter.api.Assertions.*;

class PlatformOperationsDeskTest extends HttpSuite {
    private static final String SECRET=key().replace("-","")+key().replace("-","");
    @DynamicPropertySource static void accountKey(DynamicPropertyRegistry r){r.add("delta.account-key",()->SECRET);}
    @Autowired AccountSecrets secrets;
    private final PlatformAdminFixture fixture=new PlatformAdminFixture(this);
    private PlatformAdminFixture.Account root;
    @BeforeEach void setUp() throws Exception {root=fixture.first();}
    private JsonNode read(String path) throws Exception {
        return fixture.api(root.token(),"/ops/catalog/"+path,null,null,200);
    }
    private JsonNode find(String path,long id) throws Exception {
        for(var item:read(path).required("items"))if(item.required("id").asLong()==id)return item;
        throw new AssertionError("record absent");
    }
    private JsonNode apply(String path,Map<String,Object> body,int status) throws Exception {
        return apply(path,body,key(),status);
    }
    private JsonNode apply(String path,Map<String,Object> body,String requestKey,int status) throws Exception {
        var request=new HashMap<>(body);request.put("currentPassword",root.password());
        return fixture.api(root.token(),"/ops/catalog/"+path,request,requestKey,status);
    }
    private Map<String,Object> receipt(String requestKey) {
        return db.one("""
            SELECT LOWER(HEX(intent_digest)) digest,result_json result FROM plat_web_receipt
            WHERE actor=? AND key_digest=UNHEX(?)
            """,root.actor(),GovernanceKeys.sha(requestKey));
    }
    private void verifySearchReplay(String type,String term,String other,String forbiddenDigest) throws Exception {
        String first=key(),second=key();
        var query=Map.<String,Object>of("type",type,"term",term,"page",1);
        var hit=apply("users/search",query,first,200);
        assertEquals("107",hit.required("items").get(0).required("id").textValue());
        assertEquals(hit,apply("users/search",query,first,200));
        apply("users/search",Map.of("type",type,"term",other,"page",1),first,40900);
        assertEquals(hit,apply("users/search",query,second,200));
        var saved=receipt(first);
        String raw=saved.get("result").toString();
        assertFalse(raw.contains(term));
        assertFalse(raw.contains(forbiddenDigest));
        assertEquals(hit,json.readTree(raw));
        String digest=saved.get("digest").toString();
        assertNotEquals(digest,receipt(second).get("digest"));
        String legacy=GovernanceKeys.sha(json.writeValueAsString(List.of("A3-B.write","PlatformOperationsDesk.search",
            "POST","/platform-api/v1/ops/catalog/users/search","desk.users.search",List.of(type,GovernanceKeys.sha(term),1))));
        assertNotEquals(legacy,digest);
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_web_audit WHERE actor=? AND evidence_digest=UNHEX(?)",root.actor(),legacy));
        assertEquals(2,db.number("""
            SELECT COUNT(*) FROM plat_web_audit WHERE actor=? AND resource_id='desk.users.search'
            AND evidence_digest=UNHEX(?) AND outcome IN ('OK','REPLAY')
            """,root.actor(),digest));
    }
    private void decide(String path,JsonNode row,String action,int code) throws Exception {
        var data=new HashMap<String,Object>();
        data.put("id",row.required("id"));data.put("version",row.required("version"));
        if(row.hasNonNull("profileId"))data.put("profileId",row.required("profileId"));
        data.put("action",action);data.put("reason","VERIFIED");
        apply(path,data,code);
    }
    private void card(long club,JsonNode row,String action,int code) throws Exception {
        apply(club+"/talents",Map.of("id",row.required("id"),"version",row.required("version"),
            "value",Map.of("action",action,"available",true),"reason","VERIFIED"),code);
    }

    @Test void phoneSearchAndNotesLeaveNoSensitiveReceiptAndBansRevokeSessions() throws Exception {
        String phone="1390000"+(1000+new java.security.SecureRandom().nextInt(9000));
        String digest=secrets.phoneHash(phone);
        db.update("UPDATE usr_account SET phone_hash=?,phone_cipher=? WHERE user_id=107",digest,secrets.encrypt("phone:"+digest,phone));
        var oldSession=login("4893512");
        verifySearchReplay("PHONE",phone,phone.endsWith("0")?phone.substring(0,10)+"1":phone.substring(0,10)+"0",digest);
        String nickname="合成昵称-"+key();
        db.update("UPDATE club_member_binding SET club_nickname=? WHERE club_id=2 AND user_id=107",nickname);
        verifySearchReplay("NICKNAME",nickname,nickname+"-other",GovernanceKeys.sha(nickname));
        var profile=read("users/107");
        assertFalse(profile.toString().contains(phone));assertFalse(profile.toString().contains(digest));
        assertTrue(profile.required("phone").textValue().contains("****"));
        apply("users/change",Map.of("id","107","version",profile.required("version"),"action","NOTE",
            "note","已确认店内昵称","reason","VERIFIED"),200);
        decide("users/change",profile,"BAN",40907);
        decide("users/change",read("users/107"),"BAN",200);
        assertEquals("PLAT_BANNED",read("users/107").required("status").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM usr_login_session WHERE user_id=107 AND revoked_at IS NULL"));
        decide("users/change",read("users/107"),"RESTORE",200);
        assertNotNull(oldSession.token());
        assertEquals(0,db.number("SELECT COUNT(*) FROM usr_login_session WHERE user_id=107 AND revoked_at IS NULL"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_account WHERE user_id=107 AND account_status='ACTIVE'"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM trd_order WHERE club_id=2 AND order_id=503 AND customer_user_id=107"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_member_binding WHERE club_id=2 AND user_id=107"));
        decide("users/change",read("users/102"),"BAN",40906);
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_web_receipt WHERE LOCATE(?,result_json)>0 OR LOCATE('已确认店内昵称',result_json)>0",phone));
        var reader=fixture.delegate(root,"OPERATIONS_READER");
        fixture.api(reader.token(),"/ops/catalog/users/107",null,null,40302);
    }
    @Test void ordersAndModerationAreTenantExactAndNeverAlterFundsOrReviewContent() throws Exception {
        var order=read("2/orders/503");
        assertEquals(2,order.required("clubId").asInt());
        assertEquals(1,read("orders?ref=LOCAL-503").required("items").size());
        fixture.api(root.token(),"/ops/catalog/3/orders/503",null,null,40400);
        var review=find("2/reviews",503);
        var before=db.one("SELECT body,published_at FROM player_review WHERE club_id=2 AND order_id=503 AND player_profile_id=210");
        decide("3/reviews",review,"HIDE",40400);
        decide("2/reviews",review,"HIDE",200);
        decide("2/reviews",review,"HIDE",40907);
        var hidden=find("2/reviews",503);
        assertEquals("HIDDEN",hidden.required("status").asText());
        decide("2/reviews",hidden,"RESTORE",200);
        assertEquals(before,db.one("SELECT body,published_at FROM player_review WHERE club_id=2 AND order_id=503 AND player_profile_id=210"));
        db.update("INSERT INTO order_complaint(club_id,order_id,customer_user_id,reason) VALUES(2,503,107,'服务纠纷')");
        var buyer=login("4893512").at(2);
        var open=find("2/complaints",503);
        decide("users/change",read("users/107"),"PAUSE",40906);
        assertEquals("OPEN",get(buyer,"/api/v1/orders/503/service").path("complaint").path("state").asText());
        decide("2/complaints",open,"CLOSE",40907);
        decide("2/complaints",open,"CLAIM",200);
        decide("2/complaints",open,"RELEASE",40907);
        db.update("UPDATE order_complaint SET state='APPEALED' WHERE club_id=2 AND order_id=503 AND customer_user_id=107");
        decide("users/change",read("users/107"),"BAN",40906);
        assertEquals("APPEALED",get(buyer,"/api/v1/orders/503/service").path("complaint").path("state").asText());
        assertEquals("ACTIVE",read("users/107").path("status").asText());
        decide("2/complaints",find("2/complaints",503),"CLOSE",200);
        assertEquals("CLOSED",find("2/complaints",503).required("status").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order_refund WHERE club_id=2 AND order_id=503"));
        var after=read("2/orders/503");
        for(String col:List.of("amountCents","pendingCents","returnedCents","status"))assertEquals(order.get(col),after.get(col));
    }
    @Test void officialDisplayCardNeverCreatesPlayerIdentityAndRejectedAssetsCannotReappear() throws Exception {
        long count=db.number("SELECT COUNT(*) FROM club_player_profile");
        String b64=Base64.getEncoder().encodeToString((byte[])db.one("SELECT content FROM media_file WHERE club_id=1 AND media_id=11").get("content"));
        var upload=Map.<String,Object>of("label","体验头像","mime","image/png","base64",b64);
        String media=apply("1/assets",upload,200).required("id").textValue();
        var intent=Map.<String,Object>of("reason","VERIFIED","value",Map.of("action","SAVE","name","实测名片",
            "game","训练","groupName","体验组","title","实战","bio","本店展示","specialty","教学","avatarId",media,"album",List.of(media)));
        apply("2/talents",intent,40000);
        long id=apply("1/talents",intent,200).required("id").asLong();
        var draft=find("1/talents",id);
        assertEquals("OFFLINE",draft.required("status").asText());
        call(GUEST,"GET","/api/v1/club/players/"+id,null,null,40400);
        card(1,draft,"PUBLISH",200);
        assertEquals("实测名片",get(GUEST,"/api/v1/club/players/"+id).required("name").asText());
        card(1,draft,"FREEZE",40907);
        card(1,find("1/talents",id),"FREEZE",200);
        call(GUEST,"GET","/api/v1/club/players/"+id,null,null,40400);
        db.update("""
            INSERT INTO plat_web_media_review(club_id,kind,item_id,revision_no,allowed,content_digest,actor)
            SELECT club_id,'STORE',media_id,1,0,UNHEX(sha256),? FROM media_file WHERE club_id=1 AND media_id=?
            """,root.actor(),media);
        card(1,find("1/talents",id),"PUBLISH",40400);
        apply("1/assets",upload,40302);
        fixture.api(root.token(),"/ops/catalog/1/assets/"+media,null,null,40400);
        card(1,find("1/talents",id),"ARCHIVE",200);
        assertEquals(count,db.number("SELECT COUNT(*) FROM club_player_profile"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM demo_talent WHERE player_id=? AND catalog_state='ARCHIVED'",id));
    }
}
