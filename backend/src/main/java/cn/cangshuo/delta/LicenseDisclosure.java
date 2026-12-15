package cn.cangshuo.delta;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
class LicenseDisclosure {
    private final Db db;
    private final Session s;
    private final Writes writes;
    private final AccountSecrets secrets;
    private final ChallengeRenderer renderer;
    private final Gateway gateway;
    private final SecureRandom random=new SecureRandom();

    LicenseDisclosure(Db db,Session s,Writes writes,AccountSecrets secrets,ChallengeRenderer renderer,Gateway gateway) {
        this.db=db; this.s=s; this.writes=writes; this.secrets=secrets; this.renderer=renderer;this.gateway=gateway;
    }

    // 只读模板不是有效签章；不代填真实姓名、证件号、微信商户号或已签状态。
    @GetMapping("/api/v1/merchant-agreements") @Access(ACCOUNT)
    Api<?> agreements() throws IOException {
        return ok(List.of(document("service"),document("mandate")));
    }
    static Map<String,String> document(String kind) throws IOException {
        var file=new ClassPathResource("legal-"+kind+"-v3.2.txt");
        String text=file.getContentAsString(StandardCharsets.UTF_8);
        return Map.of("kind",kind,"version","V3.2","body",text,"sha256",
            HexFormat.of().formatHex(digest(text.getBytes(StandardCharsets.UTF_8))));
    }
    private static byte[] digest(byte[] bytes) {
        try {return MessageDigest.getInstance("SHA-256").digest(bytes);}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }

    static final String SUBJECT="UNHEX(SHA2(JSON_ARRAY(t.company_name,t.unified_credit_code,t.license_type),256))";
    static final String VISIBLE="d.watermarked_jpeg IS NOT NULL AND COALESCE(d.changed_by,d.owner_at_publication)=t.owner_user_id AND d.subject_hash="+SUBJECT;
    private static final String SOURCE=" FROM club_tenant t LEFT JOIN club_license_disclosure d USING(club_id) WHERE t.club_id=? AND t.club_status='ACTIVE'";

    @GetMapping("/api/v1/club/license") @Access(STORE)
    Api<?> status() {
        var status=db.one("SELECT t.club_name clubName,t.company_name company,t.unified_credit_code creditCode,"+
            "t.license_type licenseType,("+VISIBLE+") published"+SOURCE,s.club());
        status.put("verificationReady",secrets.configured());
        return ok(status);
    }

    @GetMapping("/merchant-api/v1/license") @Access(value=MERCHANT,permission="catalog.read")
    Api<?> manage() {
        var status=db.one("SELECT (t.owner_user_id=? AND ?) canManage,COALESCE(d.revision,0) revision,"+
            "("+VISIBLE+") published,d.watermarked_jpeg IS NOT NULL hasImage"+SOURCE,
            s.user(),s.permissions().contains("catalog.write"),s.club());
        status.put("verificationReady",secrets.configured());
        status.put("canPublish",secrets.configured() && flag(status,"canManage"));
        return ok(status);
    }

    @PostMapping("/merchant-api/v1/license/{expected}/publish")
    @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> publish(@PathVariable long expected,@RequestParam boolean redacted,@RequestPart MultipartFile file) throws IOException {
        require(expected>=0 && redacted,40000);
        require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND owner_user_id=? AND club_status='ACTIVE'",
            s.club(),s.user())!=null,40302);
        require(secrets.configured(),50300);
        require(file.getSize()>0 && file.getSize()<=2_097_152,41300);
        byte[] input=file.getBytes();
        String mime=Objects.toString(file.getContentType(),"");
        return writes.run(List.of(expected,mime,digest(input)),()->{
            byte[] image=LicenseImage.render(input,mime,s.club());
            return replace(expected,image);
        });
    }

    @PostMapping("/merchant-api/v1/license/{expected}/revoke")
    @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> revoke(@PathVariable long expected) {
        require(expected>0,40000);
        return writes.run(expected,()->replace(expected,null));
    }
    private Object replace(long expected,byte[] image) {
        var owner=db.find("SELECT "+SUBJECT+" fingerprint FROM club_tenant t "+
            "WHERE t.club_id=? AND t.owner_user_id=? AND t.club_status='ACTIVE' FOR UPDATE",s.club(),s.user());
        require(owner!=null,40302);
        var previous=db.find("SELECT revision,watermarked_jpeg IS NOT NULL hasImage FROM club_license_disclosure WHERE club_id=? FOR UPDATE",s.club());
        require((previous==null?0:num(previous,"revision"))==expected,40907);
        require(image!=null || previous!=null && flag(previous,"hasImage"),40907);
        db.update("""
            INSERT INTO club_license_disclosure(club_id,revision,changed_by,subject_hash,watermarked_jpeg) VALUES(?,?,?,?,?) AS new_row
            ON DUPLICATE KEY UPDATE revision=new_row.revision,changed_by=new_row.changed_by,platform_actor=NULL,owner_at_publication=NULL,subject_hash=new_row.subject_hash,
                changed_at=UTC_TIMESTAMP(3),watermarked_jpeg=new_row.watermarked_jpeg
            """,s.club(),expected+1,s.user(),owner.get("fingerprint"),image);
        return Map.of("revision",expected+1,"published",image!=null);
    }

    // 与登录验证码只共用图像绘制器和限频表；不同表、不同 MAC 域，不能混用。
    @PostMapping("/api/v1/club/license/challenge") @Access(STORE)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> challenge(HttpServletRequest request) {
        gateway.recheckAndroidMutation();
        var current=db.one("SELECT d.revision"+SOURCE+" AND "+VISIBLE+" FOR SHARE",s.club());
        long revision=num(current,"revision");
        byte[] bucket=secrets.mac("license-rate",request.getRemoteAddr());
        db.update("""
            INSERT INTO auth_rate_bucket VALUES(?,1,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            ON DUPLICATE KEY UPDATE
              attempts=IF(window_at<=UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE,1,attempts+1),
              window_at=IF(window_at<=UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE,UTC_TIMESTAMP(3),window_at),
              last_at=UTC_TIMESTAMP(3)
            """,bucket);
        require(db.number("SELECT attempts FROM auth_rate_bucket WHERE bucket_id=?",bucket)<=12,42900);
        db.update("DELETE FROM club_license_challenge WHERE club_id=? AND expires_at<=UTC_TIMESTAMP(3) LIMIT 50",s.club());
        db.update("DELETE FROM auth_rate_bucket WHERE last_at<UTC_TIMESTAMP(3)-INTERVAL 1 DAY LIMIT 50");
        String id=UUID.randomUUID().toString(),answer=Integer.toString(random.nextInt(10000,100000));
        db.update("INSERT INTO club_license_challenge VALUES(?,?,?,?,UTC_TIMESTAMP(3)+INTERVAL 2 MINUTE)",
            s.club(),id,revision,mac(request,id,revision,answer));
        return ok(Map.of("challengeId",id,"imageBase64",renderer.png(answer)));
    }
    private byte[] mac(HttpServletRequest request,String id,long revision,String answer) {
        return secrets.mac("license-view",s.club()+":"+s.viewer()+":"+revision+":"+id+":"+answer+":"+
            request.getRemoteAddr()+":"+Objects.toString(request.getHeader("Authorization"),""));
    }
    record Answer(@NotNull @Pattern(regexp="[a-f0-9-]{36}") String challengeId,
                  @NotNull @Pattern(regexp="[0-9]{5}") String answer) {}

    @PostMapping("/api/v1/club/license/view") @Access(STORE)
    @Transactional(isolation=Isolation.READ_COMMITTED,noRollbackFor=Api.Failure.class)
    public Api<?> view(@Valid @RequestBody Answer v,HttpServletRequest request) {
        gateway.recheckAndroidMutation();
        var challenge=db.find("""
            SELECT answer_mac,revision FROM club_license_challenge WHERE club_id=? AND challenge_id=?
            AND expires_at>UTC_TIMESTAMP(3) FOR UPDATE
            """,s.club(),v.challengeId());
        require(challenge!=null,40000);
        db.update("DELETE FROM club_license_challenge WHERE club_id=? AND challenge_id=?",s.club(),v.challengeId());
        long revision=num(challenge,"revision");
        require(MessageDigest.isEqual((byte[])challenge.get("answer_mac"),mac(request,v.challengeId(),revision,v.answer())),40000);
        var row=db.one("SELECT d.watermarked_jpeg"+SOURCE+" AND d.revision=? AND "+VISIBLE+" FOR SHARE",s.club(),revision);
        return ok(Map.of("imageBase64",row.get("watermarked_jpeg"),"mime","image/jpeg"));
    }
}
