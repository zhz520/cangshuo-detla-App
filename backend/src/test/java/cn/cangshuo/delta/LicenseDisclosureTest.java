package cn.cangshuo.delta;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

@Import(LicenseDisclosureTest.Capture.class)
class LicenseDisclosureTest extends HttpSuite {
    private static final String M="/merchant-api/v1/license", C="/api/v1/club/license", A="/api/v1/merchant-agreements";
    private static final String ACCOUNT_KEY=key().replace("-","")+key().replace("-","");
    @DynamicPropertySource static void accountKey(DynamicPropertyRegistry r) {
        r.add("delta.account-key",()->ACCOUNT_KEY);
    }
    @TestConfiguration
    static class Capture {
        volatile String answer;
        @Bean @Primary ChallengeRenderer testImage() {
            return new ChallengeRenderer() {
                @Override String png(String digits){answer=digits;return super.png(digits);}
            };
        }
    }
    @Autowired Capture capture;
    private Map<String,String> issue(User who) {
        var image=post(who,C+"/challenge",Map.of());
        assertTrue(image.path("imageBase64").asText().length()>100);
        assertFalse(image.has("answer"));
        return Map.of("challengeId",image.path("challengeId").asText(),"answer",capture.answer);
    }
    private static byte[] image(int dimension) throws Exception {
        var bitmap=new BufferedImage(dimension,300,BufferedImage.TYPE_INT_RGB);
        var output=new ByteArrayOutputStream();
        assertTrue(ImageIO.write(bitmap,"jpeg",output));
        return output.toByteArray();
    }
    private JsonNode upload(User actor,long revision,String key,byte[] photo,boolean redacted,int expected) throws Exception {
        var body=new ByteArrayOutputStream();
        body.write("--img\r\nContent-Disposition: form-data; name=\"file\"; filename=\"review.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".getBytes());
        body.write(photo);
        body.write("\r\n--img--\r\n".getBytes());
        var request=request(actor,M+"/"+revision+"/publish?redacted="+redacted).header("Idempotency-Key",key)
            .header("Content-Type","multipart/form-data; boundary=img")
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
        var result=http.send(request,HttpResponse.BodyHandlers.ofString());
        JsonNode node=json.readTree(result.body());
        assertEquals(expected,node.path("code").asInt(),node.path("message").asText());
        return node.path("data");
    }

    @Test void ownerOnlyNoArchivedMediaSingleUseBoundChallengeAndRevocation() throws Exception {
        var owner=login("3902785").merchant(2);
        var ops=login("5371692").merchant(2);
        var visitor=login("4893512").at(2);
        var other=login("7539264").at(3);
        assertTrue(get(owner,M).path("canPublish").asInt()==1);
        assertEquals(0,get(ops,M).path("canPublish").asInt());
        assertFalse(get(visitor,C).has("imageBase64"));
        call(visitor,"POST",C+"/challenge",Map.of(),key(),40400);
        call(GUEST.at(2),"GET",C,null,null,40301);
        call(visitor.at(3),"GET",C,null,null,40301);
        String uploadKey=key();
        byte[] jpeg=image(600);
        long mediaBefore=db.number("SELECT COUNT(*) FROM media_file");
        upload(ops,0,key(),jpeg,true,40302);
        upload(owner,0,key(),jpeg,false,40000);
        upload(owner,0,key(),image(48),true,40000);
        upload(owner,0,key(),(byte[])db.one("SELECT content FROM media_file WHERE club_id=2 AND media_id=21").get("content"),true,40000);
        assertEquals(1,upload(owner,0,uploadKey,jpeg,true,200).path("revision").asInt());
        assertEquals(1,upload(owner,0,uploadKey,jpeg,true,200).path("revision").asInt());
        upload(owner,0,uploadKey,image(500),true,40900);
        upload(owner,0,key(),jpeg,true,40907);
        assertEquals(mediaBefore,db.number("SELECT COUNT(*) FROM media_file"));
        assertEquals(1,get(visitor,C).path("published").asInt());
        var bad=issue(visitor);
        call(visitor,"POST",C+"/view",Map.of("challengeId",bad.get("challengeId"),"answer","00000"),key(),40000);
        call(visitor,"POST",C+"/view",bad,key(),40000);
        var expired=issue(visitor);
        db.update("UPDATE club_license_challenge SET expires_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND challenge_id=?",expired.get("challengeId"));
        call(visitor,"POST",C+"/view",expired,key(),40000);
        var bound=issue(visitor);
        call(other,"POST",C+"/view",bound,key(),40000);
        call(owner.at(2),"POST",C+"/view",bound,key(),40000);
        var valid=issue(visitor);
        var req=request(visitor,C+"/view").header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(valid))).build();
        var first=http.sendAsync(req,HttpResponse.BodyHandlers.ofString());
        var second=http.sendAsync(req,HttpResponse.BodyHandlers.ofString());
        var responses=List.of(first.get(10,TimeUnit.SECONDS),second.get(10,TimeUnit.SECONDS));
        assertEquals(List.of(200,400),responses.stream().map(HttpResponse::statusCode).sorted().toList());
        var success=responses.stream().filter(r->r.statusCode()==200).findFirst().orElseThrow();
        assertTrue(success.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        var data=json.readTree(success.body()).path("data");
        assertEquals("image/jpeg",data.path("mime").asText());
        byte[] watermarked=Base64.getDecoder().decode(data.path("imageBase64").asText());
        assertFalse(Arrays.equals(jpeg,watermarked));
        assertTrue(ImageIO.read(new java.io.ByteArrayInputStream(watermarked)).getWidth()==600);
        var beforeReplace=issue(visitor);
        upload(owner,1,key(),image(500),true,200);
        call(visitor,"POST",C+"/view",beforeReplace,key(),40400);
        var beforeRevoke=issue(visitor);
        call(ops,"POST",M+"/2/revoke",Map.of(),key(),40302);
        call(owner,"POST",M+"/1/revoke",Map.of(),key(),40907);
        post(owner,M+"/2/revoke",Map.of());
        call(visitor,"POST",C+"/view",beforeRevoke,key(),40400);
        assertEquals(0,get(visitor,C).path("published").asInt());
        assertEquals(0,db.number("SELECT COUNT(*) FROM club_license_disclosure WHERE watermarked_jpeg IS NOT NULL"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM api_idempotency WHERE result_json LIKE '%imageBase64%'"));
    }

    @Test void templatesRemainUnsignedAndMatchTheTwoApprovedSourceBlocks() throws Exception {
        call(GUEST,"GET",A,null,null,40100);
        var docs=get(login("3902785"),A);
        assertEquals(2,docs.size());
        var path=Path.of("../docs/02_俱乐部入驻授权委托书与服务协议标准文本.md");
        var source=Files.readString(path).replace("\r\n","\n");
        var blocks=Pattern.compile("(?s)```text\n(.*?)\n```").matcher(source);
        for(int i:List.of(1,0)){
            assertTrue(blocks.find());
            String text=docs.get(i).get("body").asText();
            assertEquals(blocks.group(1)+"\n",text);
            assertEquals("V3.2",docs.get(i).get("version").asText());
            assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8))),docs.get(i).get("sha256").asText());
            assertFalse(docs.get(i).has("signed"));
        }
    }
}

class LicenseKeyUnavailableTest extends HttpSuite {
    @DynamicPropertySource static void noKey(DynamicPropertyRegistry registry) {
        registry.add("delta.account-key",()->"");
    }
    @Test void missingKeyBlocksNewCopiesButNotWithdrawal() throws Exception {
        var owner=login("3902785").merchant(2);
        String merchant="/merchant-api/v1/license",player="/api/v1/club/license";
        assertFalse(get(owner,merchant).path("canPublish").asBoolean());
        assertFalse(get(owner.at(2),player).path("verificationReady").asBoolean());
        var content="--file\r\nContent-Disposition: form-data; name=\"file\"; filename=\"review.jpg\"\r\n"+
            "Content-Type: image/jpeg\r\n\r\nabc\r\n--file--\r\n";
        var request=request(owner,merchant+"/0/publish?redacted=true").header("Idempotency-Key",key())
            .header("Content-Type","multipart/form-data; boundary=file").POST(HttpRequest.BodyPublishers.ofString(content)).build();
        var response=http.send(request,HttpResponse.BodyHandlers.ofString());
        assertEquals(50300,json.readTree(response.body()).path("code").asInt());
        assertEquals(0,db.number("SELECT COUNT(*) FROM club_license_disclosure"));
        db.update("""
            INSERT INTO club_license_disclosure(club_id,revision,changed_by,subject_hash,watermarked_jpeg)
            SELECT club_id,1,owner_user_id,UNHEX(SHA2(JSON_ARRAY(company_name,unified_credit_code,license_type),256)),X'0102'
            FROM club_tenant WHERE club_id=2
            """);
        call(owner.at(2),"POST",player+"/challenge",Map.of(),key(),50300);
        post(owner,merchant+"/1/revoke",Map.of());
        assertEquals(0,db.number("SELECT COUNT(*) FROM club_license_disclosure WHERE watermarked_jpeg IS NOT NULL"));
    }
}
