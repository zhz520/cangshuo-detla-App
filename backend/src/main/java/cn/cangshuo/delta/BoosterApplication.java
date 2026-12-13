package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MEMBER;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@Access(MEMBER)
@RequestMapping("/api/v1/player/applications")
class BoosterApplication {
    private final Db db;
    private final Session s;
    private final Writes writes;
    BoosterApplication(Db db,Session s,Writes writes){this.db=db;this.s=s;this.writes=writes;}
    static final String PLEDGE="本人已满18周岁，承诺本人实名入驻、独立履约，所提交资料真实有效，不转借账号、不私下收款。";
    record Application(@NotBlank @Size(max=100) String code,
        @NotBlank @Size(max=64) String name,@NotBlank @Size(max=64) String game,
        @NotBlank @Size(max=64) String rank,@Positive long avatarId,@Positive long voiceId,
        @Positive long proofId,@NotBlank @Size(max=128) String signedPledge) {}

    @GetMapping
    Api<?> current() {
        var row=db.find("""
            SELECT p.audit_status status,p.stage_nickname name,p.game,a.rank_label rankLabel,
                   a.commit_hash commitHash,a.created_at createdAt
            FROM club_player_profile p LEFT JOIN player_application a USING(club_id,player_profile_id,user_id)
            WHERE p.club_id=? AND p.user_id=?
            """,s.club(),s.user());
        if(row==null)row=new HashMap<>();
        row.put("pledge",PLEDGE);
        row.put("ageStatus",db.one("SELECT age_status FROM usr_account WHERE user_id=?",s.user()).get("age_status"));
        return ok(row);
    }
    @PostMapping @Access(value=MEMBER,write=true)
    Api<?> submit(@Valid @RequestBody Application body) {
        return writes.run(body,()->{
            long club=s.club(),user=s.user();
            var age=db.one("SELECT age_status FROM usr_account WHERE user_id=?",user).get("age_status");
            require(!"MINOR".equals(age),40319);
            require("ADULT_VERIFIED".equals(age),40318);
            require(PLEDGE.equals(body.signedPledge()),40000);
            var code=db.one("""
                SELECT code_id FROM club_invite_code WHERE club_id=? AND invite_code_norm=? AND target_role='BOOSTER'
                  AND status=1 AND (expires_at IS NULL OR expires_at>UTC_TIMESTAMP(3))
                  AND (max_uses=0 OR joined_count<max_uses) FOR UPDATE
                """,club,new IdentityController.Invite(body.code()).code());
            var profile=db.find("SELECT player_profile_id,audit_status FROM club_player_profile WHERE club_id=? AND user_id=? FOR UPDATE",club,user);
            require(profile==null || "REJECTED".equals(profile.get("audit_status")),40907);
            db.one("SELECT 1 FROM media_file WHERE club_id=? AND owner_user_id=? AND media_id=? AND scope='STORE' AND mime_type IN ('image/png','image/jpeg')",
                club,user,body.avatarId());
            MediaController.requireImage(db,club,user,body.proofId(),"EVIDENCE");
            var voice=db.one("""
                SELECT voice_sec FROM media_file WHERE club_id=? AND owner_user_id=? AND media_id=? AND scope='STORE'
                 AND mime_type='audio/wav' AND voice_sec BETWEEN 1 AND 9
                """,club,user,body.voiceId());
            long pid=profile==null?id():num(profile,"player_profile_id");
            String evidence="v1|"+club+"|"+user+"|"+pid+"|"+code.get("code_id")+"|"+body.proofId()+"|"+body.voiceId()
                +"|"+db.jdbcTime()+"Z|"+PLEDGE;
            String digest;
            try { digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(evidence.getBytes(StandardCharsets.UTF_8))); }
            catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
            db.update("INSERT INTO player_pledge(club_id,user_id,commit_hash,signed_text) VALUES(?,?,?,?)",club,user,digest,evidence);
            db.update("""
                INSERT INTO usr_player_global_busy_state(user_id,compliance_commit_hash) VALUES(?,?)
                ON DUPLICATE KEY UPDATE compliance_commit_hash=?
                """,user,digest,digest);
            if(profile==null)db.update("""
                INSERT INTO club_player_profile(player_profile_id,club_id,user_id,stage_nickname,game,avatar_media_id,
                    voice_media_id,voice_duration_sec,price_cents,cert_tags_json)
                VALUES(?,?,?,?,?,?,?,?,0,JSON_ARRAY(?))
                """,pid,club,user,body.name().strip(),body.game().strip(),body.avatarId(),body.voiceId(),voice.get("voice_sec"),body.rank().strip());
            else db.update("""
                UPDATE club_player_profile SET audit_status='PENDING',work_duty_status='OFF_DUTY',stage_nickname=?,game=?,
                    avatar_media_id=?,voice_media_id=?,voice_duration_sec=?,cert_tags_json=JSON_ARRAY(?)
                WHERE club_id=? AND player_profile_id=?
                """,body.name().strip(),body.game().strip(),body.avatarId(),body.voiceId(),voice.get("voice_sec"),body.rank().strip(),club,pid);
            db.update("""
                INSERT INTO player_application(club_id,player_profile_id,user_id,code_id,rank_label,proof_media_id,commit_hash)
                VALUES(?,?,?,?,?,?,?) AS n ON DUPLICATE KEY UPDATE code_id=n.code_id,rank_label=n.rank_label,
                    proof_media_id=n.proof_media_id,commit_hash=n.commit_hash,created_at=UTC_TIMESTAMP(3)
                """,club,pid,user,code.get("code_id"),body.rank().strip(),body.proofId(),digest);
            db.update("UPDATE club_invite_code SET joined_count=joined_count+1 WHERE club_id=? AND code_id=?",club,code.get("code_id"));
            return Map.of("playerId",pid,"status","PENDING","commitHash",digest);
        });
    }
}
