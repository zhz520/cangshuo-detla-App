package cn.cangshuo.delta;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

// Each case creates an independent database so approved versions cannot leak between tests.
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class OpsControllerTest extends HttpSuite {
    @DynamicPropertySource static void enable(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    private record Admin(String token,GovernanceFixture.Operator op){}
    private Admin maker,checker;
    private static final String ROOT="/platform-api/v1/ops/";
    @BeforeEach void provision() throws Exception {
        var f=new PlatformFixture(this);
        var g=new GovernanceFixture(this);
        var a=g.operator();var b=g.operator();
        maker=new Admin(f.login(a.id(),"OPS_MAKER"),a);
        checker=new Admin(f.login(b.id(),"OPS_CHECKER"),b);
    }
    private JsonNode api(Admin admin,String path,Object input,String key,String permission,String intent,int code) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(base()+ROOT+path))
            .header("Authorization","Bearer "+admin.token()).header("X-Client-Type","PLATFORM_WEB");
        if(input!=null) {
            request.header("Idempotency-Key",key).header("Content-Type","application/json");
            if(intent!=null) request.header("X-Operator-Proof",GovernanceFixture.sign("operator",admin.op().sub(),
                Map.of("permission",permission,"operation","WEB_APPROVAL","key",sha(key),"intent",intent)));
            request.POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(input)));
        }
        var response=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        var result=json.readTree(response.body());
        assertEquals(code,result.path("code").asInt(),path+" "+result.path("message"));
        assertEquals(code==200?200:code/100,response.statusCode());
        return result.path("data");
    }
    private JsonNode read(String page) throws Exception {return api(checker,page,null,null,null,null,200);}
    private JsonNode preview(String path,int expected,Object value,int code) throws Exception {
        return api(maker,path,Map.of("expected",expected,"value",value),key(),null,null,code);
    }
    private JsonNode submit(String area,String path,String page,int expected,Object value) throws Exception {
        var p=preview(path,expected,value,200);
        assertEquals("PREVIEW",p.path("state").asText());
        String intent=p.path("intent").asText();
        var o=Map.of("expected",expected,"value",value,"intent",intent);
        var id=api(maker,path,o,key(),area+".write",intent,200).path("id").asText();
        for(var item:read(page).path("pending"))if(item.path("id").asText().equals(id))return item;
        throw new AssertionError("missing operations request");
    }
    private JsonNode vote(String area,JsonNode item,boolean yes,String idem,int expected) throws Exception {
        var intent=item.path(yes?"approveIntent":"rejectIntent").asText();
        return api(checker,area+"/review",Map.of("id",item.path("id").asText(),"accept",yes,"intent",intent),
            idem,area+".approve",intent,expected);
    }

    @Test void scopedSignedChangesAreNotAnonymousAdminWritesOrReplayableOnOtherSubjects() throws Exception {
        var dashboard=read("dashboard");
        assertEquals("NOT_VERIFIABLE",dashboard.path("hourlyBackup").asText());
        assertTrue(dashboard.has("netCashCents") && dashboard.has("gmvCents"));
        var config=Map.of("enabled",false,"message","例行维护","recoveryAt","");
        var attempt=preview("maintenance",0,config,200).path("intent").asText();
        api(maker,"maintenance",Map.of("expected",0,"value",config,"intent",attempt),key(),null,null,40100);
        api(maker,"maintenance",Map.of("expected",0,"value",Map.of("enabled",true,"message","例行维护","recoveryAt",""),
            "intent",attempt),key(),"A1.write",attempt,40907);
        var item=submit("A1","maintenance","dashboard",0,config);
        var second=submit("A1","maintenance","dashboard",0,config);
        String voteKey=key(),intent=item.path("approveIntent").asText();
        api(maker,"A1/review",Map.of("id",item.path("id").asText(),"accept",true,"intent",intent),key(),
            "A1.approve",intent,40302);
        vote("A1",item,true,voteKey,200);
        vote("A1",item,true,voteKey,200);
        vote("A1",second,true,key(),40907);
        assertEquals("例行维护",get(GUEST,"/api/v1/bootstrap").path("maintenance").path("message").asText());
        assertThrows(DataAccessException.class,()->db.update(
            "UPDATE plat_ops_change SET revision=revision+1 WHERE change_id=?",second.path("id").asLong()));
        assertThrows(DataAccessException.class,()->db.update(
            "DELETE FROM plat_ops_vote WHERE change_id=?",item.path("id").asLong()));
    }

    @Test void acceptedPolicyAffectsOnlyNewMessagesAndKeepsRawMessageAndIdentityOutOfTheDesk() throws Exception {
        var buyer=login("4893512");
        var room=post(buyer,"/api/v1/conversations",Map.of("channel","PRESALE")).path("conversationId").asText();
        String path="/api/v1/conversations/"+room+"/messages";
        var msg=Map.of("body","线 下--交 易","clientMessageId",key());
        String first=key();
        var sent=call(buyer,"POST",path,msg,first,200);
        var word=submit("A9","words","safety",0,Map.of("terms",List.of("线下交易")));
        vote("A9",word,true,key(),200);
        assertEquals(sent,call(buyer,"POST",path,msg,first,200));
        call(buyer,"POST",path,Map.of("body","线 下--交 易","clientMessageId",key()),key(),40302);
        post(buyer,path,Map.of("body","日程安排","clientMessageId",key()));
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=107",sha(key()));
        var person=submit("A9","restrictions","safety",0,
            Map.of("scope","PERSON","bossShortId","4893512","blocked",true,"reason","FRAUD"));
        assertFalse(person.toString().contains("4893512"));
        assertFalse(person.toString().contains("subjectDigest"));
        vote("A9",person,true,key(),200);
        call(buyer,"POST",path,Map.of("body","日程安排","clientMessageId",key()),key(),40302);
        assertFalse(read("safety").toString().contains("日程安排"));
        var revoke=submit("A9","restrictions","safety",1,
            Map.of("scope","PERSON","bossShortId","4893512","blocked",false,"reason","REVOKE","targetRef",person.path("target").asText()));
        vote("A9",revoke,true,key(),200);
        post(buyer,path,Map.of("body","重新发送","clientMessageId",key()));
    }

    @Test void deliveryAndAgreementAreVersionedWithoutExposingAHostOrBypassingDedicatedClosure() throws Exception {
        var v=Map.of("client","APP_ANDROID","latestCode",807,"minimumCode",801,
            "latestName","8.0.7","rolloutBps",10000,"notes","更新说明");
        var r=submit("A10","versions","delivery",0,v);
        vote("A10",r,true,key(),200);
        var policy=get(GUEST,"/api/v1/bootstrap");
        assertEquals(807,policy.path("version").path("latestCode").asInt());
        assertEquals(801,policy.path("version").path("minimumCode").asInt());
        assertFalse(policy.has("shareOrigin"));
        preview("domains",0,Map.of("origins",List.of("https://unowned.invalid")),40302);
        preview("domains",0,Map.of("origins",List.of("http://127.0.0.1")),40302);
        var doc=submit("A11","agreements","agreements",0,Map.of("terms","服务协议文本","privacy","隐私政策文本"));
        vote("A11",doc,true,key(),200);
        var result=get(GUEST,"/api/v1/bootstrap");
        assertEquals(result.path("privacyVersion"),result.path("agreement").path("version"));
        assertEquals("隐私政策文本",result.path("agreement").path("privacy").asText());
        assertEquals("SEPARATE_SIGNED_REVIEW_REQUIRED",read("account-closures").path("execution").asText());
        preview("account-closures",0,Map.of("requestId","99999","referral","REFER_APPROVAL"),40400);
    }

    @Test void assetAndScreenViewsDoNotExposePrivateBodiesAndStaleDemoReviewFails() throws Exception {
        var before=read("demo").path("storefront");
        var changed=Map.of("name","示范店","hours","10:30-16:00","notice","演练");
        var p=submit("A3-B","demo","demo",0,changed);
        db.update("UPDATE club_tenant SET notice_text='运营变更' WHERE club_id=1");
        vote("A3-B",p,true,key(),40907);
        assertEquals(before.path("name"),read("demo").path("storefront").path("name"));
        var approved=submit("A3-B","demo","demo",0,changed);
        vote("A3-B",approved,true,key(),200);
        assertEquals("10:30-16:00",get(GUEST,"/api/v1/club/storefront").path("hours").asText());
        var media=read("media?clubId=1");
        assertEquals("NO_PURPOSE_GRANT",media.path("preview").asText());
        assertFalse(media.toString().contains("owner_user_id"));
        assertFalse(media.toString().contains("voice_bytes"));
        var day=FinanceReports.yesterday();
        LabPrivacyPlan.screen(db,2,day);
        var screen=read("compliance?clubId=2&date="+day);
        assertEquals("NOT_VERIFIABLE",screen.path("provider").asText());
        assertEquals(8,screen.path("observation").path("counts").size());
        assertFalse(screen.toString().contains("sender_id"));
        assertEquals("NO_OBSERVATION",read("compliance?clubId=3").path("source").asText());
    }

    @Test void onlyUnarchivedOfficialBusinessImagesCanBeReusedAsAPriceSheet() throws Exception {
        db.update("""
            UPDATE media_file SET sha256=SHA2(content,256),bytes_count=OCTET_LENGTH(content) WHERE scope='STORE'
            """);
        for(long media:new long[]{12,13,14}) db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count)
            SELECT 1,?,owner_user_id,scope,mime_type,content,sha256,bytes_count FROM media_file WHERE club_id=1 AND media_id=11
            """,media);
        db.update("INSERT INTO merchant_media_asset(club_id,media_id) VALUES(1,12),(1,13),(2,21)");
        db.update("INSERT INTO merchant_media_asset(club_id,media_id,archived_at) VALUES(1,14,UTC_TIMESTAMP(3))");
        db.update("UPDATE club_member_binding SET avatar_media_id=12 WHERE club_id=1 AND user_id=105");
        assertEquals(List.of("13"),read("demo").path("images").findValuesAsText("mediaId"));
        assertEquals(List.of("13"),read("media?clubId=1").path("assets").findValuesAsText("itemId"));
        var value=new HashMap<String,Object>(Map.of("name","体验","hours","09:00-21:00","notice","公告"));
        for(int invalid:new int[]{11,12,14,21}) {
            value.put("priceListId",invalid);
            preview("demo",0,value,40400);
        }
        value.put("priceListId",13);
        var candidate=submit("A3-B","demo","demo",0,value);
        db.update("UPDATE merchant_media_asset SET archived_at=UTC_TIMESTAMP(3) WHERE club_id=1 AND media_id=13");
        vote("A3-B",candidate,true,key(),40400);
        db.update("UPDATE merchant_media_asset SET archived_at=NULL WHERE club_id=1 AND media_id=13");
        vote("A3-B",candidate,true,key(),200);
        assertEquals(13,db.number("SELECT price_list_media_id FROM merchant_storefront WHERE club_id=1"));
        value.remove("priceListId");
        var preserve=submit("A3-B","demo","demo",1,value);
        vote("A3-B",preserve,true,key(),200);
        assertEquals(13,db.number("SELECT price_list_media_id FROM merchant_storefront WHERE club_id=1"));
        value.put("clearPriceList",true);
        var clear=submit("A3-B","demo","demo",2,value);
        vote("A3-B",clear,true,key(),200);
        assertEquals(1,db.number("SELECT price_list_media_id IS NULL FROM merchant_storefront WHERE club_id=1"));
    }

    @Test void maintenanceBlocksNewBusinessWithoutDisablingAccountProtectionOrOperatorRecovery() throws Exception {
        var customer=login("7281946");
        String orders=DemoController.ORDERS;
        var sku=Map.of("skuId",1101,"quantity",1,"expectedCents",990);
        var on=submit("A1","maintenance","dashboard",0,Map.of(
            "enabled",true,"message","排定维护","recoveryAt",""));
        vote("A1",on,true,key(),200);
        assertTrue(get(GUEST,"/api/v1/bootstrap").path("maintenance").path("enabled").asBoolean());
        call(customer,"POST",orders+"/quote",sku,key(),50300);
        get(customer,orders);
        var request=post(customer,"/api/v1/account/delete-request",Map.of("password",LocalMysql.PASSWORD));
        post(customer,"/api/v1/account/delete-request/withdraw",Map.of("requestId",request.path("requestId").asText()));
        var off=submit("A1","maintenance","dashboard",1,Map.of(
            "enabled",false,"message","维护已结束","recoveryAt",""));
        vote("A1",off,true,key(),200);
        assertFalse(get(GUEST,"/api/v1/bootstrap").path("maintenance").path("enabled").asBoolean());
        get(customer,"/api/v1/account/delete-check");
    }

    private Map<String,Object> restriction(String owner,boolean blocked,String ref) {
        var body=new LinkedHashMap<String,Object>();
        body.put("scope","PERSON");body.put("bossShortId",owner);body.put("blocked",blocked);
        body.put("reason",blocked?"FRAUD":"REVOKE");
        if(ref!=null)body.put("targetRef",ref);
        return body;
    }
    private long a9Changes(){return db.number("SELECT COUNT(*) FROM plat_ops_change WHERE area='A9'");}
    private long a9Votes(){return db.number("SELECT COUNT(*) FROM plat_ops_vote WHERE area='A9'");}

    @Test void sameRevisionRestrictionCannotSubstituteAnotherTargetBeforeOrAfterIndependentSigning() throws Exception {
        String hashA=sha(key()),hashB=sha(key());
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=107",hashA);
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=108",hashB);
        var a=submit("A9","restrictions","safety",0,restriction("4893512",true,null));
        var b=submit("A9","restrictions","safety",0,restriction("7539264",true,null));
        String refA=a.path("target").asText(),refB=b.path("target").asText();
        assertNotEquals(refA,refB);
        assertEquals("1",a.path("revision").asText());
        assertEquals(a.path("revision").asText(),b.path("revision").asText());
        vote("A9",a,true,key(),200);
        vote("A9",b,true,key(),200);
        long changes=a9Changes(),votes=a9Votes();
        preview("restrictions",1,restriction("7539264",false,refA),40907);
        preview("restrictions",1,restriction("4893512",false,refB),40907);
        preview("restrictions",1,restriction("4893512",false,null),40907);
        preview("restrictions",0,restriction("4893512",false,null),40907);
        preview("restrictions",0,restriction("4893512",true,refA),40907);
        var wrongScope=restriction("4893512",false,refA);
        wrongScope.put("scope","DEVICE");
        preview("restrictions",1,wrongScope,40907);
        var correct=restriction("4893512",false,refA);
        String intent=preview("restrictions",1,correct,200).path("intent").asText();
        // Even changing the target reference and short ID together cannot reuse A's signed intent for B.
        api(maker,"restrictions",Map.of("expected",1,"value",restriction("7539264",false,refB),"intent",intent),
            key(),"A9.write",intent,40907);
        assertEquals(changes,a9Changes());
        assertEquals(votes,a9Votes());

        var pending=submit("A9","restrictions","safety",1,correct);
        assertEquals(refA,pending.path("target").asText());
        assertFalse(pending.toString().contains("shortProof"));
        assertFalse(pending.toString().contains("subjectDigest"));
        assertEquals(0,db.number("""
            SELECT COUNT(*) FROM plat_ops_change WHERE area='A9' AND JSON_CONTAINS_PATH(body,'one','$.bossShortId')
            """));
        db.update("UPDATE usr_account SET boss_short_id='62104679' WHERE user_id=107");
        vote("A9",pending,true,key(),40907);
        assertEquals(votes,a9Votes());
        db.update("UPDATE usr_account SET boss_short_id='4893512' WHERE user_id=107");
        var chosen=vote("A9",pending,true,key(),200);
        assertEquals("ACTIVE",chosen.path("state").asText());
        assertEquals("2",chosen.path("revision").asText());
        var applied=read("safety").path("active");
        var afterA=applied.findValuesAsText("target").indexOf(refA);
        var afterB=applied.findValuesAsText("target").indexOf(refB);
        assertFalse(applied.get(afterA).path("value").path("blocked").asBoolean());
        assertTrue(applied.get(afterB).path("value").path("blocked").asBoolean());
        assertEquals("1",applied.get(afterB).path("revision").asText());
    }

    @Test void legacyActiveRestrictionRemainsEnforcedButUnboundLegacyPendingAndAmbiguousAliasesFailClosed() throws Exception {
        String hash=sha(key()),fingerprint=sha("PERSON:"+hash),internal="BLOCK:"+fingerprint;
        String ref=internal.substring(0,18);
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=107",hash);
        long active=legacyRule(internal,1,true);
        legacyAccept(internal,1,active);
        var buyer=login("4893512");
        String room=post(buyer,"/api/v1/conversations",Map.of("channel","PRESALE")).path("conversationId").asText();
        call(buyer,"POST","/api/v1/conversations/"+room+"/messages",Map.of("body","日程安排","clientMessageId",key()),key(),40302);
        long pending=legacyRule(internal,2,false);
        JsonNode old=null;
        for(var item:read("safety").path("pending"))if(item.path("id").asLong()==pending)old=item;
        assertNotNull(old);
        long votes=a9Votes();
        vote("A9",old,true,key(),40907);
        assertEquals(votes,a9Votes());
        String correct=preview("restrictions",1,restriction("4893512",false,ref),200).path("state").asText();
        assertEquals("PREVIEW",correct);
        // Simulates a collision in the truncated public alias, while retaining distinct internal subjects.
        String collision=ref+(internal.charAt(18)=='a'?"b":"a").repeat(52);
        long duplicate=legacyRule(collision,1,true);
        legacyAccept(collision,1,duplicate);
        long changes=a9Changes();
        preview("restrictions",1,restriction("4893512",false,ref),40907);
        assertEquals(changes,a9Changes());
        assertEquals(votes+1,a9Votes());
    }

    private long legacyRule(String subject,long revision,boolean blocked) {
        long id=Db.id();
        db.update("""
            INSERT INTO plat_ops_change(change_id,area,subject_key,revision,maker,maker_revision,maker_person,body,digest,proof_digest)
            SELECT ?,'A9',?,?,a.actor,a.revision,g.person_digest,?,UNHEX(?),UNHEX(?)
            FROM plat_web_admin a JOIN gov_operator g USING(actor) WHERE a.actor=?
            """,id,subject,revision,Checkout.json(Map.of("scope","PERSON","alias",subject.substring(6,18),
                "blocked",blocked,"reason",blocked?"FRAUD":"REVOKE","subjectDigest",sha("chat-restriction-subject:107"))),
            sha(key()),sha(key()),maker.op().id());
        return id;
    }
    private void legacyAccept(String subject,long revision,long id) {
        db.update("""
            INSERT INTO plat_ops_vote(change_id,area,subject_key,revision,maker,digest,checker,proof_digest,allowed)
            SELECT change_id,area,subject_key,revision,maker,digest,?,UNHEX(?),1 FROM plat_ops_change
            WHERE change_id=? AND subject_key=? AND revision=?
            """,checker.op().id(),sha(key()),id,subject,revision);
    }
}
