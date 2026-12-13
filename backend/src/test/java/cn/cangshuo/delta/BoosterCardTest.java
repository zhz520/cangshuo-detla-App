package cn.cangshuo.delta;

import java.io.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

@TestPropertySource(properties={"delta.jobs.enabled=false","delta.profile-review.enabled=true"})
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class BoosterCardTest extends HttpSuite {
    private static final KeyPair keys=generate();
    static KeyPair generate() {
        try { return KeyPairGenerator.getInstance("Ed25519").generateKeyPair(); }
        catch(GeneralSecurityException e) {throw new AssertionError(e);}
    }
    @DynamicPropertySource static void cardKey(DynamicPropertyRegistry config) {
        config.add("delta.profile-review-public-key",()->Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
    }
    @Autowired BoosterCardChecks checks;
    @Autowired org.springframework.context.ApplicationContext context;
    static final String PROFILE="/api/v1/player/profile", REV=PROFILE+"/revisions";
    static final String OWNER="/merchant-api/v1/profile-reviews", VIEW="/api/v1/club/players/210";
    static final String VOICE=VIEW+"/voice/";
    static final Map<String,String> APPROVE=Map.of("action","APPROVE","reason","符合本店规则");

    private byte[] wav() throws Exception {return new ClassPathResource("seeds/intro.wav").getContentAsByteArray();}
    private JsonNode submit(User actor,Object expected,String key,String name,byte[] wav,int expectedCode) throws Exception {
        String boundary="test"+UUID.randomUUID().toString().replace("-","");
        var data=new ByteArrayOutputStream();
        data.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"draft\"; filename=\"draft.json\"\r\nContent-Type: application/json\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
        data.write(json.writeValueAsBytes(Map.of("name",name,"specialty","排位指导","bio","专注沟通","expected",expected)));
        if(wav!=null) {
            data.write(("\r\n--"+boundary+"\r\nContent-Disposition: form-data; name=\"voice\"; filename=\"intro.wav\"\r\nContent-Type: audio/wav\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
            data.write(wav);
        }
        data.write(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8));
        var response=http.send(request(actor,REV).header("Idempotency-Key",key)
            .header("Content-Type","multipart/form-data; boundary="+boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(data.toByteArray())).build(),HttpResponse.BodyHandlers.ofString());
        var node=json.readTree(response.body());
        assertEquals(expectedCode,node.path("code").asInt(),response.body());
        return node.path("data");
    }
    private byte[] sign(long revision,boolean pass,long issued) throws Exception {
        var row=db.one("SELECT * FROM player_card_revision WHERE club_id=2 AND player_profile_id=210 AND revision_no=?",revision);
        var signer=Signature.getInstance("Ed25519");
        signer.initSign(keys.getPrivate());
        signer.update(BoosterCardChecks.signedFields(row,pass,issued));
        return signer.sign();
    }
    private void scan(long rev,boolean pass) throws Exception {
        long issued=db.number("SELECT UNIX_TIMESTAMP()");
        byte[] proof=sign(rev,pass,issued);
        checks.accept(2,210,rev,pass,issued,proof);
        checks.accept(2,210,rev,pass,issued,proof);
        assertThrows(Api.Failure.class,()->checks.accept(2,210,rev,!pass,issued,proof));
    }
    private byte[] audio(User u,String path,int status) throws Exception {
        var response=http.send(request(u,path).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(status,response.statusCode());
        if(status==200) {
            assertEquals("audio/wav",response.headers().firstValue("Content-Type").orElse(""));
            assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        }
        return response.body();
    }
    @Test @org.junit.jupiter.api.Order(1) void ownerReviewOnlyAfterBoundSignatureAndAtomicReplacement() throws Exception {
        var worker=login("5371692").booster(2);
        var reviewer=login("3902785").merchant(2);
        var viewer=login("4893512").at(2);
        var outsider=login("7539264").at(3);
        var before=get(viewer,VIEW);
        var bytes=wav();
        String key=key();
        submit(worker,"0",key(),"版本错误",null,40000);
        submit(worker,0.5,key(),"版本错误",null,40000);
        submit(worker,0,key(),"超出容量",new byte[1_024_001],41300);
        var result=submit(worker,0,key,"新艺名",bytes,200);
        assertEquals("WAIT_SCAN",result.get("state").asText());
        assertEquals(result,submit(worker,0,key,"新艺名",bytes,200));
        submit(worker,0,key,"不同",bytes,40900);
        submit(worker,1,key(),"重复",bytes,40907);
        assertTrue(get(reviewer,OWNER).isEmpty());
        assertEquals(before,get(viewer,VIEW));
        audio(viewer,VOICE+1,404);
        audio(reviewer,OWNER+"/210/1/voice",404);
        call(reviewer,"POST",OWNER+"/210/1",APPROVE,key(),40400);
        long issued=db.number("SELECT UNIX_TIMESTAMP()");
        byte[] signed=sign(1,true,issued);
        assertThrows(Api.Failure.class,()->checks.accept(2,210,1,false,issued,signed));
        signed[8]^=1;
        assertThrows(Api.Failure.class,()->checks.accept(2,210,1,true,issued,signed));
        scan(1,true);
        assertEquals("新艺名",get(reviewer,OWNER).get(0).get("name").asText());
        assertFalse(get(reviewer,OWNER).toString().contains("voice_bytes"));
        audio(worker.merchant(2),OWNER+"/210/1/voice",403);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,202,303)");
        try { call(worker.merchant(2),"POST",OWNER+"/210/1",APPROVE,key(),40302); }
        finally {db.update("DELETE FROM club_staff_role_rel WHERE club_id=2 AND staff_id=202 AND role_id=303");}
        var preview=audio(reviewer,OWNER+"/210/1/voice",200);
        audio(viewer,VOICE+1,404);
        assertEquals(before,get(viewer,VIEW));
        call(reviewer,"POST",OWNER+"/210/1",Map.of("action",0,"reason","格式错误"),key(),40000);
        call(reviewer,"POST",OWNER+"/210/1",Map.of("action","approve","reason","格式错误"),key(),40000);
        assertEquals(before,get(viewer,VIEW));
        String decision=key();
        var approved=call(reviewer,"POST",OWNER+"/210/1",APPROVE,decision,200);
        assertEquals("PUBLISHED",approved.path("state").asText());
        assertEquals(approved,call(reviewer,"POST",OWNER+"/210/1",APPROVE,decision,200));
        assertEquals("新艺名",get(viewer,VIEW).get("name").asText());
        assertEquals(before.get("priceCents"),get(viewer,VIEW).get("priceCents"));
        assertEquals(VOICE+1,get(viewer,VIEW).get("voiceUrl").asText());
        assertArrayEquals(preview,audio(viewer,VOICE+1,200));
        audio(outsider,VOICE+1,404);
        audio(reviewer,OWNER+"/210/1/voice",404);
        submit(worker,1,key(),"再改",null,200);
        scan(2,true);
        post(reviewer,OWNER+"/210/2",APPROVE);
        assertArrayEquals(preview,audio(viewer,VOICE+1,200));
        submit(worker,2,key(),"最终",bytes,200);
        scan(3,true);
        post(reviewer,OWNER+"/210/3",APPROVE);
        audio(viewer,VOICE+1,404);
        assertArrayEquals(preview,audio(viewer,VOICE+3,200));
        assertEquals(0,db.number("SELECT COUNT(*) FROM player_card_revision WHERE revision_no=1 AND voice_bytes IS NOT NULL"));
    }

    @Test @org.junit.jupiter.api.Order(2) void rejectedWithdrawnAndExpiredNoVoiceOrLedgerEffects() throws Exception {
        var worker=login("5371692").booster(2);
        var owner=login("3902785").merchant(2);
        var before=get(worker,PROFILE).path("current");
        long base=0;
        var history=get(worker,PROFILE).path("history");
        if(!history.isEmpty())base=history.get(0).get("revision").asLong();
        var bytes=wav();
        submit(worker,base,key(),"资料",new byte[]{0,1,2},40000);
        submit(worker,base,key(),"资料",bytes,200);
        long rev=base+1;
        scan(rev,false);
        assertTrue(get(owner,OWNER).isEmpty());
        submit(worker,rev,key(),"重录",bytes,200);
        scan(++rev,true);
        post(owner,OWNER+"/210/"+rev,Map.of("action","REJECT","reason","请核对简介"));
        submit(worker,rev,key(),"待撤",bytes,200);
        post(worker,REV+"/"+(++rev)+"/withdraw",Map.of());
        assertEquals(before,get(worker,PROFILE).path("current"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM player_card_revision WHERE state<>'PUBLISHED' AND voice_bytes IS NOT NULL"));
        assertTrue(get(owner,OWNER).isEmpty());
        db.update("""
            INSERT INTO player_card_revision(club_id,player_profile_id,user_id,revision_no,stage_name,specialty,bio,
                voice_bytes,voice_sec,content_digest,created_at,expires_at)
            VALUES(2,210,104,?,'过期','','',?,4,UNHEX(SHA2('expired',256)),UTC_TIMESTAMP()-INTERVAL 2 DAY,UTC_TIMESTAMP()-INTERVAL 1 DAY)
            """,++rev,bytes);
        var live=db.number("SELECT COUNT(*) FROM player_card_revision WHERE state='PUBLISHED' AND voice_bytes IS NOT NULL");
        BoosterCardPrivacyTest.cleanup(context);
        assertEquals(live,db.number("SELECT COUNT(*) FROM player_card_revision WHERE state='PUBLISHED' AND voice_bytes IS NOT NULL"));
        assertEquals("EXPIRED",get(worker,PROFILE).path("history").get(0).path("state").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM player_card_revision WHERE state='EXPIRED' AND voice_bytes IS NOT NULL"));
    }

    @Test @org.junit.jupiter.api.Order(3) void concurrentSubmissionSignedDeliveryWrongTenantAndDurationBounds() throws Exception {
        var worker=login("5371692").booster(2);
        var reviewer=login("3902785").merchant(2);
        long prior=db.number("SELECT COALESCE(MAX(revision_no),0) FROM player_card_revision WHERE club_id=2 AND player_profile_id=210");
        // 8 kHz mono, one sample past the nine-second limit; declared and actual lengths match.
        var wave=java.nio.ByteBuffer.allocate(144046).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        wave.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(144038)
            .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short)1).putShort((short)1)
            .putInt(8000).putInt(16000).putShort((short)2).putShort((short)16)
            .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(144002);
        submit(worker,prior,key(),"超时",wave.array(),40000);
        wave.putInt(4,144036).putInt(40,144000);
        byte[] bytes=Arrays.copyOf(wave.array(),144044);
        String nonce=key();
        try(var executor=Executors.newFixedThreadPool(2)) {
            var start=new CyclicBarrier(2);
            Callable<JsonNode> send=()->{
                start.await(5,TimeUnit.SECONDS);
                return submit(worker,prior,nonce,"并发送审",bytes,200);
            };
            var a=executor.submit(send);
            var b=executor.submit(send);
            assertEquals(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
        }
        assertEquals(1,db.number("SELECT COUNT(*) FROM player_card_revision WHERE club_id=2 AND pending_player=210"));
        long rev=prior+1;
        long issued=db.number("SELECT UNIX_TIMESTAMP()");
        byte[] proof=sign(rev,true,issued);
        BoosterCardScanner scanner=proposal->{
            assertEquals(2,proposal.club());
            assertEquals(210,proposal.player());
            assertEquals(104,proposal.applicant());
            assertEquals(rev,proposal.revision());
            assertEquals("并发送审",proposal.name());
            assertArrayEquals(BoosterCardChecks.digest(proposal.name(),proposal.specialty(),proposal.bio(),proposal.wave()),proposal.digest());
            assertEquals(144044,proposal.wave().length);
            return new BoosterCardScanner.Decision(true,issued,proof);
        };
        BoosterCardQueue.dispatch(db,checks,proposal->{throw new AssertionError("wrong tenant");},3,0);
        BoosterCardQueue.dispatch(db,checks,proposal->new BoosterCardScanner.Decision(true,issued,new byte[64]),2,0);
        assertTrue(get(reviewer,OWNER).isEmpty());
        BoosterCardQueue.dispatch(db,checks,scanner,2,0);
        assertEquals(9,get(reviewer,OWNER).get(0).get("voiceSec").asInt());
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("""
            UPDATE player_card_revision SET bio='未审核' WHERE club_id=2 AND player_profile_id=210 AND revision_no=?
            """,rev));
        post(worker,REV+"/"+rev+"/withdraw",Map.of());
        checks.accept(2,210,rev,true,issued,proof);
        assertTrue(get(reviewer,OWNER).isEmpty());
        call(reviewer,"POST",OWNER+"/210/"+rev,APPROVE,key(),40400);
        assertEquals(0,db.number("SELECT COUNT(*) FROM player_card_revision WHERE club_id=2 AND pending_player=210"));
    }

    @Test @org.junit.jupiter.api.Order(4) void failedOrIneligibleScansDoNotStarveLaterApplicants() {
        for(long id=93000;id<=93021;id++) {
            db.update("""
                INSERT INTO usr_account(user_id,boss_short_id,age_status,password_hash,last_active_club_id)
                SELECT ?,?,'ADULT_VERIFIED',password_hash,2 FROM usr_account WHERE user_id=107
                """,id,"853"+id);
            db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(2,?,'测试','测试账号')",id);
            db.update("INSERT INTO usr_player_global_busy_state(user_id) VALUES(?)",id);
            db.update("""
                INSERT INTO club_player_profile(player_profile_id,club_id,user_id,stage_nickname,avatar_media_id,
                    game,price_cents,level_id,work_duty_status,audit_status)
                VALUES(?,2,?,'排序测试',21,'战场',1990,1,'OFF_DUTY',?)
                """,id,id,id==93000?"FROZEN":"APPROVED");
            db.update("""
                INSERT INTO player_card_revision(club_id,player_profile_id,user_id,revision_no,stage_name,specialty,bio,
                    voice_sec,content_digest,expires_at)
                VALUES(2,?,?,1,'排序测试','','',0,?,UTC_TIMESTAMP(3)+INTERVAL 1 DAY)
                """,id,id,BoosterCardChecks.digest("排序测试","","",null));
        }
        var seen=new ArrayList<Long>();
        BoosterCardScanner unavailable=proposal->{seen.add(proposal.player());return null;};
        long next=BoosterCardQueue.dispatch(db,checks,unavailable,2,0);
        assertEquals(93020,next);
        assertEquals(20,seen.size());
        assertFalse(seen.contains(93000L));
        assertEquals(0,BoosterCardQueue.dispatch(db,checks,unavailable,2,next));
        assertEquals(93021L,seen.getLast());
        assertEquals(22,db.number("SELECT COUNT(*) FROM player_card_revision WHERE club_id=2 AND state='WAIT_SCAN'"));
    }
}
