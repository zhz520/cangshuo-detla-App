package cn.cangshuo.delta;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

// The adapter receives signed decisions from a trusted scanner. No mobile, merchant,
// local-profile or public REST route can create a scan result.
@Service
class BoosterCardChecks {
    private final Db db;
    private final PublicKey key;
    private final boolean accept;
    private final boolean available;

    BoosterCardChecks(Db db,Environment env,@Value("${delta.profile-review-public-key:}") String encoded,
                      @Value("${delta.jobs.enabled:false}") boolean jobs,ObjectProvider<BoosterCardScanner> scanners) {
        this.db=db;
        boolean local=env.acceptsProfiles(Profiles.of("local & !prod"));
        boolean production=env.acceptsProfiles(Profiles.of("prod & !local & !test"));
        boolean enabled="true".equals(env.getProperty("delta.profile-review.enabled",local?"true":"false"));
        PublicKey trusted=null;
        if(!encoded.isBlank()) {
            try {
                trusted=KeyFactory.getInstance("Ed25519").generatePublic(
                    new X509EncodedKeySpec(Base64.getDecoder().decode(encoded)));
            } catch(IllegalArgumentException | GeneralSecurityException invalid) {
                // A bad key disables this feature, not the retention worker.
                enabled=false;
                org.slf4j.LoggerFactory.getLogger(BoosterCardChecks.class)
                    .warn("Profile review disabled: invalid scanner public key");
            }
        }
        key=trusted;
        available=enabled && trusted!=null && (local || (production && jobs && scanners.getIfUnique()!=null));
        accept=enabled && (local || available);
    }
    // Locally, the queue and withdrawal can be tested even without a signing service.
    // Lack of verification NEVER allows owner approval, including in local.
    boolean accepts(){return accept;}
    boolean configured(){return available;}
    static byte[] digest(String name,String specialty,String bio,byte[] voice) {
        try {
            var buffer=new ByteArrayOutputStream();
            try(var output=new DataOutputStream(buffer)) {
                for(String item:List.of(name,specialty,bio)) {
                    byte[] bytes=item.getBytes(StandardCharsets.UTF_8);
                    output.writeInt(bytes.length);
                    output.write(bytes);
                }
                if(voice!=null)output.write(voice);
            }
            return MessageDigest.getInstance("SHA-256").digest(buffer.toByteArray());
        } catch(IOException | GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    static byte[] signedFields(Map<String,Object> row,boolean pass,long issued) {
        String fields=String.join("\n","booster-card-v1",String.valueOf(num(row,"club_id")),
            String.valueOf(num(row,"player_profile_id")),String.valueOf(num(row,"user_id")),
            String.valueOf(num(row,"revision_no")),HexFormat.of().formatHex((byte[])row.get("content_digest")),
            pass?"PASS":"REJECT",String.valueOf(issued));
        return fields.getBytes(StandardCharsets.UTF_8);
    }
    void check(Map<String,Object> row,boolean pass,long issued,byte[] signature) {
        require(MessageDigest.isEqual((byte[])row.get("content_digest"),
            digest((String)row.get("stage_name"),(String)row.get("specialty"),(String)row.get("bio"),
                (byte[])row.get("voice_bytes"))),40907);
        verifySignature(row,pass,issued,signature);
    }
    private void verifySignature(Map<String,Object> row,boolean pass,long issued,byte[] signature) {
        require(available,50300);
        require(signature!=null && signature.length==64,40302);
        try {
            var verifier=Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(signedFields(row,pass,issued));
            require(verifier.verify(signature),40302);
        } catch(GeneralSecurityException invalid){throw fail(40302);}
    }
    @Transactional
    public void accept(long club,long player,long rev,boolean pass,long issued,byte[] signature) {
        var row=db.one("""
            SELECT * FROM player_card_revision WHERE club_id=? AND player_profile_id=? AND revision_no=? FOR UPDATE
            """,club,player,rev);
        if(row.get("scan_signature")!=null) {
            require(signature!=null && issued==num(row,"scan_issued")
                && MessageDigest.isEqual((byte[])row.get("scan_signature"),signature),40907);
            // A duplicate never advances the state, including after withdrawal or supersession.
            // Verify the claimed verdict even after the underlying audio was discarded.
            verifySignature(row,pass,issued,signature);
            return;
        }
        require("WAIT_SCAN".equals(row.get("state")),40907);
        check(row,pass,issued,signature);
        require(db.update("""
            UPDATE player_card_revision SET state=?,scan_signature=?,scan_issued=?,
                operator_reason=IF(?,NULL,'内容机审未通过'),decided_at=IF(?,NULL,UTC_TIMESTAMP(3)),
                voice_bytes=IF(?,voice_bytes,NULL)
            WHERE club_id=? AND player_profile_id=? AND revision_no=? AND state='WAIT_SCAN'
              AND expires_at>UTC_TIMESTAMP(3) AND ? BETWEEN UNIX_TIMESTAMP()-300 AND UNIX_TIMESTAMP()+30
              AND ?>=FLOOR(UNIX_TIMESTAMP(created_at))
            """,pass?"WAIT_OWNER":"REJECTED",signature,issued,pass,pass,pass,club,player,rev,issued,issued)==1,40907);
    }
}
