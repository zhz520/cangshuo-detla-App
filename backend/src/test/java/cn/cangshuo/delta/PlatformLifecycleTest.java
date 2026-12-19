package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.PlatformAdminFixture.Account;
import static org.junit.jupiter.api.Assertions.*;

class PlatformLifecycleTest extends HttpSuite {
    @TempDir static Path vault;
    private static final KeyPair provider=issuer();
    private static KeyPair issuer() {
        try{return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();}
        catch(GeneralSecurityException e){throw new AssertionError(e);}
    }
    @DynamicPropertySource static void testKeys(DynamicPropertyRegistry r) {
        String account=sha(key());
        r.add("delta.account-key",()->account);
        r.add("delta.lifecycle.owner-runoff-isolated-writes",()->true);
        r.add("delta.lifecycle.review-vault",()->vault.toString());
        r.add("delta.lifecycle.review-public-key",()->Base64.getEncoder().encodeToString(provider.getPublic().getEncoded()));
    }
    private final PlatformAdminFixture fx=new PlatformAdminFixture(this);
    @Autowired AccountSecrets secrets;
    private static final String BASE="/ops/lifecycle";
    private JsonNode read(Account a,String path) throws Exception {
        return fx.api(a.token(),BASE+path,null,null,200);
    }
    private JsonNode save(Account a,String path,Map<String,?> body,String idem,int code) throws Exception {
        var data=new HashMap<String,Object>(body);
        data.put("currentPassword",a.password());
        return fx.api(a.token(),BASE+path,data,idem,code);
    }

    @Test void maintenanceIsOptimisticImmediateAndDoesNotRevokeSessions() throws Exception {
        var root=fx.first();
        var reader=fx.delegate(root,"OPERATIONS_READER");
        var data=read(root,"/dashboard");
        for(var metric:List.of("users","orders","clubs","gmvCents","netCashCents","netRebateCents","intakeCount"))
            assertTrue(data.hasNonNull(metric));
        assertFalse(data.at("/maintenance/enabled").asBoolean());
        var body=Map.of("enabled",true,"message","暂停下单","recoveryAt","","revision",data.path("revision").asText());
        save(reader,"/maintenance",body,key(),40302);
        var user=login("3902785").at(2);
        String k=key();
        try {
            var first=save(root,"/maintenance",body,k,200);
            assertEquals(first,save(root,"/maintenance",body,k,200));
            save(root,"/maintenance",body,key(),40907);
            var state=get(GUEST.at(0),"/api/v1/bootstrap").path("maintenance");
            assertTrue(state.path("enabled").asBoolean());
            assertEquals("暂停下单",state.path("message").asText());
            assertTrue(get(user,"/api/v1/club/home").has("club"));
            assertEquals(0,db.number("SELECT COUNT(*) FROM plat_web_receipt WHERE result_json LIKE '%currentPassword%'"));
        } finally {
            save(root,"/maintenance",Map.of("enabled",false,"message","系统维护中，请稍后重试","recoveryAt","",
                "revision",read(root,"/dashboard").path("revision").asText()),key(),200);
        }
        assertFalse(get(GUEST.at(0),"/api/v1/bootstrap").at("/maintenance/enabled").asBoolean());
        assertTrue(get(user,"/api/v1/club/home").has("club"));
    }

    @Test void logoNeedsTheSameClubAndIsOnlyReleasedWhilePublished() throws Exception {
        var root=fx.first();
        var image=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(128,128,BufferedImage.TYPE_INT_RGB),"png",image);
        var upload=fx.api(root.token(),"/ops/catalog/1/assets",Map.of("mime","image/png","label","门店标识",
            "base64",Base64.getEncoder().encodeToString(image.toByteArray()),"currentPassword",root.password()),key(),200);
        String logo=upload.required("id").asText();
        var path="/clubs/1";
        var original=read(root,path);
        var foreign=read(root,"/clubs/2");
        save(root,"/clubs/2/profile",Map.of("revision",foreign.required("revision").asText(),
            "name","禁止跨店","profile","不应发布","logoId",logo),key(),40400);
        assertEquals(foreign.required("revision"),read(root,"/clubs/2").required("revision"));
        assertFalse(PlatformCatalogMedia.released(db,1,Long.parseLong(logo),"APP_ANDROID"));
        save(root,path+"/profile",Map.of("revision",original.required("revision").asText(),
            "name","体验空间","profile","简介","logoId",logo),key(),200);
        var shop=get(GUEST,"/api/v1/club/home").required("club");
        assertEquals("简介",shop.required("profileText").asText());
        assertEquals("/api/v1/club/media/1/"+logo,shop.required("logoUrl").asText());
        assertFalse(shop.has("logoMediaId"));
        assertTrue(PlatformCatalogMedia.released(db,1,Long.parseLong(logo),"APP_ANDROID"));
        save(root,path+"/profile",Map.of("revision",read(root,path).required("revision").asText(),
            "name",original.required("name").asText(),"profile",original.required("profile").asText()),key(),200);
        assertFalse(PlatformCatalogMedia.released(db,1,Long.parseLong(logo),"APP_ANDROID"));
    }

    private long apply(User owner) {
        var docs=get(owner,"/api/v1/merchant-agreements");
        return post(owner,"/api/v1/club/merchant-intake",Map.of("companyName","隔离测试主体","settlementName","隔离测试主体",
            "clubName","入驻审查测试","licenseType","ENTERPRISE","creditCode","9"+"3".repeat(17),
            "consent",true,"declaredDelegate",false,"serviceSha256",docs.at("/0/sha256").asText()))
            .required("applicationId").asLong();
    }
    private String attest(long application) throws Exception {
        assertTrue(db.isolated(false));
        String person=sha(key()),license=sha(key()),agreement=sha(key());
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=102",person);
        for(boolean identity:List.of(true,false)) {
            db.update("""
                INSERT INTO gov_proof(user_id,application_id,entity_id,stage,result,key_digest,intent_digest,
                    person_digest,principal_digest,evidence_digest,token_digest,nonce_digest)
                VALUES(102,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?))
                """,application,application,identity?"LICENSE":"SERVICE",identity?"LICENSE_LIVE":"PLATFORM_MERCHANT",
                sha(key()),sha(key()),person,person,identity?license:agreement,sha(key()),sha(key()));
        }
        var row=db.one("SELECT subject_cipher,LOWER(HEX(request_mac)) mac FROM usr_merchant_intake WHERE application_id=?",application);
        String raw=secrets.decrypt("merchant-intake:102:"+application,row.get("subject_cipher").toString());
        String context=sha(String.join(":",Long.toString(application),"102",row.get("mac").toString(),
            sha(raw),license,agreement,"",person,person));
        var bytes=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(320,240,BufferedImage.TYPE_INT_RGB),"png",bytes);
        String copy=Base64.getEncoder().encodeToString(bytes.toByteArray());
        long end=Instant.now().plusSeconds(600).getEpochSecond();
        String message="LC_INTRUST_V1:"+context+":"+end+":0:image/png:"+sha(copy);
        var signature=Signature.getInstance("Ed25519");
        signature.initSign(provider.getPrivate());
        signature.update(message.getBytes(StandardCharsets.US_ASCII));
        var packet=Map.of("image",copy,"deadline",end,"mime","image/png","transferClub",0,
            "signature",Base64.getEncoder().encodeToString(signature.sign()));
        Files.writeString(vault.resolve(application+".sealed"),secrets.encrypt("intake-review:"+application,
            json.writeValueAsString(packet)),StandardOpenOption.CREATE_NEW);
        return person;
    }
    JsonNode ownerWeb(User u,String method,String path,Map<String,?> body,String idem,int code) throws Exception {
        assertTrue(db.isolated(false));
        var req=request(u,"/merchant-api/v1/"+path).setHeader("X-Client-Type","MERCHANT_WEB")
            .header("Origin",base()).header("Content-Type","application/json");
        if(idem!=null)req.header("Idempotency-Key",idem);
        var response=http.send(req.method(method,body==null?HttpRequest.BodyPublishers.noBody():
            HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(),HttpResponse.BodyHandlers.ofString());
        var result=json.readTree(response.body());
        assertEquals(code,result.path("code").asInt(),method+" "+path+" "+result.path("message"));
        return WebFixtureCookies.merchantBody(result.path("data"),path,response);
    }
    private User merchant(String id,long club) throws Exception {
        var login=ownerWeb(GUEST.merchant(0),"POST","auth/password-login",
            Map.of("shortId",id,"password",LocalMysql.PASSWORD),key(),200);
        return new User(login.required("token").asText(),club,"MERCHANT_MODE");
    }
    private JsonNode queue(PlatformAdminFixture.Account actor,long application) throws Exception {
        var rows=fx.api(actor.token(),"/ops/intakes",null,null,200).required("items");
        for(var row:rows)if(Long.toString(application).equals(row.required("applicationId").asText()))return row;
        throw new AssertionError("Application missing from its local queue");
    }

    @Test void genuineReviewIsBoundToEvidenceAndFreshRunoffNeedsSeparateWebCustodians() throws Exception {
        var root=fx.first();
        var reader=fx.delegate(root,"FINANCE_READER");
        var owner=login("3902785").at(2);
        long first=apply(owner);
        String path="/intakes/"+first;
        fx.api(reader.token(),BASE+path,null,null,40302);
        var pending=read(root,path);
        assertFalse(pending.required("verified").asBoolean());
        assertEquals("PENDING",pending.required("evidenceReadiness").asText());
        assertEquals("NONE",queue(root,first).required("webScreening").asText());
        String unverified=pending.path("revision").asText();
        save(root,path+"/decision",Map.of("action","OPEN","revision",unverified,"reason",""),key(),50300);
        save(root,path+"/decision",Map.of("action","REJECT","revision",unverified,"reason","材料未齐"),key(),200);
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_merchant_intake WHERE application_id=? AND state='REJECTED' AND subject_cipher IS NULL",first));
        long second=apply(owner);
        path="/intakes/"+second;
        String applicant=attest(second);
        var maker=fx.accredit(fx.delegate(root,"FINANCE_MAKER"));
        var checker=fx.accredit(fx.delegate(root,"FINANCE_CHECKER"));
        var fresh=read(root,path);
        assertTrue(fresh.required("verified").asBoolean());
        assertEquals("VERIFIED",fresh.required("evidenceReadiness").asText());
        assertTrue(read(root,path+"/evidence").path("image").asText().startsWith("/9j/"));
        long expired=Db.id();
        assertEquals(1,db.update("""
            INSERT INTO plat_lc_screening(screening_id,application_id,request_mac,purpose,actor,actor_revision,
                snapshot_digest,evidence_digest,expires_at,screened_at)
            SELECT ?,application_id,request_mac,'OPEN',?,?,UNHEX(?),UNHEX(?),
                UTC_TIMESTAMP(3)-INTERVAL 1 SECOND,UTC_TIMESTAMP(3)-INTERVAL 2 SECOND
            FROM usr_merchant_intake WHERE application_id=?
            """,expired,maker.actor(),maker.revision(),fresh.path("revision").asText(),sha(key()),second));
        assertEquals("PENDING_REVIEW",queue(checker,second).required("state").asText());
        assertEquals("NONE",queue(checker,second).required("webScreening").asText());
        assertFalse(read(checker,path).has("screeningId"));
        var intent=Map.of("action","OPEN","revision",fresh.path("revision").asText(),"reason","");
        var screened=save(maker,path+"/decision",intent,key(),200);
        assertEquals("PENDING_FINAL",screened.path("status").asText());
        assertTrue(screened.required("screeningId").isTextual());
        var current=read(checker,path);
        assertEquals(screened.required("screeningId"),current.required("screeningId"));
        assertFalse(current.required("myScreening").asBoolean());
        assertTrue(read(maker,path).required("myScreening").asBoolean());
        var listed=queue(checker,second);
        assertEquals("PENDING_REVIEW",listed.required("state").asText());
        assertEquals("RECORDED",listed.required("webScreening").asText());
        for(String name:List.of("screeningId","actor","snapshotDigest","evidenceDigest","licenseEvidence",
            "mandateEvidence","serviceEvidence","serviceDocument","mandateDocument","applicant","verified"))
            assertFalse(listed.has(name),name);
        assertEquals(1,db.number("SELECT COUNT(*) FROM usr_merchant_intake WHERE application_id=? AND state='PENDING_IDENTITY'",second));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_lc_review WHERE application_id=?",second));
        assertThrows(DataAccessException.class,()->db.update("UPDATE usr_merchant_intake SET state='OPENED' WHERE application_id=?",second));
        var finalIntent=new HashMap<String,Object>(intent);
        finalIntent.put("screeningId",screened.path("screeningId").asText());
        save(maker,path+"/finalize",finalIntent,key(),40302);
        save(checker,path+"/finalize",finalIntent,key(),40302); // independent identities absent
        String ref=sha("LC_PERSON_V1:"+applicant);
        // Separate platform and App ids can still represent the same verified beneficial person.
        var conflicted=fx.accredit(fx.delegate(root,"FINANCE_CHECKER"));
        db.update("""
            INSERT INTO plat_lc_person_subject(person_ref,subject_digest)
            SELECT UNHEX(?),subject_digest FROM plat_web_custody_subject WHERE actor=?
            """,ref,conflicted.actor());
        save(conflicted,path+"/finalize",finalIntent,key(),40302);
        var file=vault.resolve(second+".sealed");
        var withheld=vault.resolve(second+".sealed.qa-withheld");
        Files.move(file,withheld,StandardCopyOption.ATOMIC_MOVE);
        try {
            var awaiting=read(checker,path);
            assertEquals("PENDING",awaiting.required("evidenceReadiness").asText());
            assertFalse(awaiting.has("screeningId"));
            assertEquals("RECORDED",queue(checker,second).required("webScreening").asText());
            save(checker,path+"/finalize",finalIntent,key(),40907);
            Files.writeString(file,"invalid-fixture",StandardOpenOption.CREATE_NEW);
            var unusable=read(checker,path);
            assertEquals("UNUSABLE",unusable.required("evidenceReadiness").asText());
            assertFalse(unusable.has("screeningId"));
            assertFalse(unusable.has("evidenceDigest"));
            save(checker,path+"/finalize",finalIntent,key(),40907);
        } finally {
            Files.deleteIfExists(file);
            Files.move(withheld,file,StandardCopyOption.ATOMIC_MOVE);
        }
        String idem=key();
        var opened=save(checker,path+"/finalize",finalIntent,idem,200);
        assertEquals(opened,save(checker,path+"/finalize",finalIntent,idem,200));
        assertTrue(opened.required("clubId").isTextual());
        assertEquals("NONE",queue(checker,second).required("webScreening").asText());
        long club=opened.path("clubId").asLong();
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM club_tenant WHERE club_id=? AND owner_user_id=102 AND wechat_pay_enabled=0
              AND is_official_demo=0 AND club_status='ACTIVE'
            """,club));
        assertEquals(0,db.number("SELECT COUNT(*) FROM pay_config_version WHERE club_id=?",club));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM plat_lc_review WHERE application_id=?",second));
        String shop="/clubs/"+club;
        String rev=read(root,shop).required("revision").asText();
        save(root,shop+"/profile",Map.of("name","新名称","profile","介绍","revision",rev),key(),200);
        save(root,shop+"/status",Map.of("action","FREEZE","revision",rev),key(),40907);
        save(root,"/clubs/1/status",Map.of("action","FREEZE","revision",rev),key(),40302);
        for(var action:List.of("FREEZE","UNFREEZE","DISABLE","ENABLE"))
            save(root,shop+"/status",Map.of("action",action,"revision",read(root,shop).required("revision").asText()),key(),200);
        save(root,shop+"/payments",Map.of("receiver","12345678","app","wx"+"1".repeat(16),"evidence",sha(key()),"previousVersion","0"),key(),40302);
        var clear=read(maker,shop+"/runoff");
        assertTrue(clear.required("blockers").isEmpty());
        var ticket=save(maker,shop+"/runoff",Map.of("action","START","revision",clear.path("revision").asText(),
            "reason","平台受理隔离测试"),key(),200);
        assertEquals("PENDING_OWNER",ticket.path("status").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_close_request WHERE club_id=?",club));
        assertTrue(read(maker,shop+"/runoff").path("platformPending").asBoolean());
        assertEquals("ACTIVE",read(maker,shop+"/runoff").path("state").asText());
        save(maker,shop+"/runoff",Map.of("action","CHECK","revision",clear.path("revision").asText()),key(),40907);
        var webOwner=merchant("3902785",club);
        var wrongOwner=merchant("5371692",club);
        String ownerPath="web/closure-ticket";
        ownerWeb(wrongOwner,"GET",ownerPath,null,null,40301);
        ownerWeb(webOwner.merchant(3),"GET",ownerPath,null,null,40301);
        var pendingOwner=ownerWeb(webOwner,"GET",ownerPath,null,null,200);
        assertEquals("PENDING_OWNER",pendingOwner.path("status").asText());
        var decline=Map.of("action","DECLINE","stopNewOrders",false,"revision",pendingOwner.path("revision").asText(),
            "currentPassword",LocalMysql.PASSWORD);
        String declineKey=key();
        var declined=ownerWeb(webOwner,"POST",ownerPath+"/decision",decline,declineKey,200);
        assertEquals(declined,ownerWeb(webOwner,"POST",ownerPath+"/decision",decline,declineKey,200));
        assertEquals("DECLINED",declined.path("status").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_close_request WHERE club_id=?",club));
        var declinedBefore=read(maker,shop+"/runoff");
        save(maker,shop+"/runoff",Map.of("action","START","revision",declinedBefore.path("revision").asText(),
            "reason","隔离复核后续清偿"),key(),200);
        var pendingAgain=ownerWeb(webOwner,"GET",ownerPath,null,null,200);
        assertNotEquals(pendingOwner.path("ticketId"),pendingAgain.path("ticketId"));
        ownerWeb(webOwner,"POST",ownerPath+"/decision",decline,key(),40907);
        var accept=new HashMap<String,Object>();
        accept.put("action","ACCEPT");accept.put("stopNewOrders",true);accept.put("revision",pendingAgain.path("revision").asText());
        accept.put("currentPassword","wrong");
        ownerWeb(webOwner,"POST",ownerPath+"/decision",accept,key(),40100);
        accept.put("currentPassword",LocalMysql.PASSWORD);
        String ownerKey=key();
        var accepted=ownerWeb(webOwner,"POST",ownerPath+"/decision",accept,ownerKey,200);
        assertEquals("SETTLING",accepted.path("status").asText());
        assertEquals(accepted,ownerWeb(webOwner,"POST",ownerPath+"/decision",accept,ownerKey,200));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM gov_close_request WHERE club_id=? AND owner_user_id=102 AND request_source='OWNER_WEB'
            """,club));
        ownerWeb(webOwner,"POST","auth/logout",Map.of(),key(),200);
        ownerWeb(webOwner,"POST",ownerPath+"/decision",accept,ownerKey,40100);
        var settling=read(maker,shop+"/runoff");
        save(maker,shop+"/runoff",Map.of("action","CHECK","revision",settling.path("revision").asText()),key(),200);
        var check=read(checker,shop+"/runoff");
        var close=Map.of("action","CLOSE","revision",check.path("revision").asText(),"checkId",check.required("checkId").asText());
        save(maker,shop+"/close",close,key(),40302);
        String closeKey=key();
        var closed=save(checker,shop+"/close",close,closeKey,200);
        assertEquals(closed,save(checker,shop+"/close",close,closeKey,200));
        fx.api(maker.token(),"/auth/change-password",Map.of("currentPassword",maker.password(),
            "newPassword",PlatformAdminFixture.secret()),key(),200);
        save(checker,shop+"/close",close,closeKey,40302); // old CHECK author revision no longer qualifies
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_tenant WHERE club_id=? AND club_status='CLOSED'",club));
        assertThrows(DataAccessException.class,()->db.update("UPDATE club_staff SET staff_status='ACTIVE' WHERE club_id=?",club));
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_operator"));
    }
}
