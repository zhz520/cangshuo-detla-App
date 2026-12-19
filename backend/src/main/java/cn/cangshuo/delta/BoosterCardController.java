package cn.cangshuo.delta;

import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.Access.Scope.*;

@RestController
class BoosterCardController {
    private final Session s;
    private final Db db;
    private final Writes writes;
    private final Gateway gateway;
    private final Tokens tokens;
    private final HttpServletRequest request;
    private final BoosterCardChecks checks;
    private final StoreMapper mapper;
    private final BoosterCardExpiry expiry;
    BoosterCardController(Db db,Session s,Writes writes,Gateway gateway,Tokens tokens,HttpServletRequest request,
                          BoosterCardChecks checks,StoreMapper mapper,BoosterCardExpiry expiry) {
        this.expiry=expiry;
        this.db=db;this.s=s;this.writes=writes;this.gateway=gateway;this.tokens=tokens;this.request=request;
        this.checks=checks;this.mapper=mapper;
    }

    record Draft(@NotNull JsonNode expected,@NotBlank @Size(max=64) String name,
                 @NotNull @Size(max=32) String specialty,@NotNull @Size(max=128) String bio) {}
    record Verdict(@NotBlank @Pattern(regexp="APPROVE|REJECT") String action,
                   @NotBlank @Size(max=160) String reason) {}

    private static final String PROFILE="""
        FROM club_player_profile p JOIN club_tenant t USING(club_id) JOIN usr_account u USING(user_id)
        LEFT JOIN club_member_binding b ON b.club_id=p.club_id AND b.user_id=p.user_id
        WHERE p.club_id=? AND p.player_profile_id=? AND p.audit_status='APPROVED'
          AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED' AND t.club_status='ACTIVE'
          AND (b.member_status='JOINED' OR (t.is_official_demo=1 AND b.user_id IS NULL))
        """;
    private static final String INFO="""
        SELECT p.user_id applicant,t.owner_user_id ownerId,p.stage_nickname name,p.specialty_badge specialty,
               p.honor_slogan bio,p.voice_duration_sec voiceSec,p.live_voice_revision liveVoice,
               CASE WHEN p.live_voice_revision IS NOT NULL
                   THEN CONCAT('/api/v1/club/players/',p.player_profile_id,'/voice/',p.live_voice_revision)
                   ELSE CONCAT('/api/v1/club/media/',p.club_id,'/',p.voice_media_id) END voiceUrl
        """;
    private Map<String,Object> mine(boolean write) {
        // Writes.run already owns this account exclusively; don't upgrade the entire tenant for a draft.
        var data=db.one(INFO+PROFILE+" AND p.user_id=? FOR SHARE",s.club(),s.player(),s.user());
        if(write)require(num(data,"ownerId")!=s.user(),40302);
        return data;
    }
    private void actor() {
        require(db.find("SELECT 1 FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR SHARE",s.user())!=null,40100);
        recheck();
    }
    private void recheck() {
        boolean web="MERCHANT_WEB".equals(s.client());
        var proof=web?MerchantWebAuth.authorization(request):request.getHeader("Authorization");
        require(tokens.verified(proof,web).userId()==s.user(),40100);
    }
    private void owner() {
        require(db.find("""
            SELECT 1 FROM club_tenant WHERE club_id=? AND owner_user_id=? AND club_status='ACTIVE' FOR SHARE
            """,s.club(),s.user())!=null,40302);
        require(db.find("""
            SELECT 1 FROM club_staff st JOIN club_staff_role_rel sr USING(club_id,staff_id)
            JOIN club_role r USING(club_id,role_id)
            WHERE st.club_id=? AND st.staff_id=? AND st.user_id=? AND st.staff_status='ACTIVE'
              AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('players.manage')) LIMIT 1 FOR SHARE
            """,s.club(),s.staff(),s.user())!=null,40302);
        recheck();
    }

    @GetMapping("/api/v1/player/profile") @Access(BOOSTER)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> current() {
        actor();
        var info=mine(false);
        expiry.purgeFor(s.club(),s.player());
        boolean editable=checks.accepts() && num(info,"ownerId")!=s.user();
        info.remove("applicant");info.remove("ownerId");info.remove("liveVoice");
        var history=db.list("""
            SELECT revision_no revision,stage_name name,specialty,bio,voice_sec voiceSec,state,
                   operator_reason reason,created_at createdAt
            FROM player_card_revision WHERE club_id=? AND player_profile_id=? AND user_id=?
            ORDER BY revision_no DESC LIMIT 20
            """,s.club(),s.player(),s.user());
        return ok(Map.of("current",info,"history",history,"editable",editable,
            "machineConfigured",checks.configured(),"reviews",mapper.reviews(s.player())));
    }

    @PostMapping(value="/api/v1/player/profile/revisions",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @Access(value=BOOSTER,write=true)
    Api<?> submit(@Valid @RequestPart("draft") Draft draft,@RequestPart(value="voice",required=false) MultipartFile file) {
        require(checks.accepts(),50300);
        require(draft.expected().isIntegralNumber() && draft.expected().canConvertToLong()
            && draft.expected().longValue()>=0,40000);
        require(request.getContentLengthLong()<=1_024_000,41300);
        try {
            var parts=request.getParts();
            require(parts.size()==(file==null?1:2)
                && parts.stream().filter(p->p.getName().equals("draft") && p.getSize()<=4096).count()==1
                && parts.stream().filter(p->p.getName().equals("voice")).count()==(file==null?0:1),40000);
        } catch(java.io.IOException | jakarta.servlet.ServletException invalid) {throw fail(40000);}
        String name=draft.name().strip(),specialty=draft.specialty().strip(),bio=draft.bio().strip();
        require(!name.isEmpty() && (name+specialty+bio).codePoints().noneMatch(Character::isISOControl),40000);
        if(file!=null)require("audio/wav".equals(file.getContentType()) && file.getSize()<=1_000_000,40000);
        var clip=file==null?null:MediaController.validate(file);
        if(clip!=null)require(clip.voiceSec()!=null && clip.voiceSec()>=1 && clip.voiceSec()<=9
            && clip.bytes().length>=46 && clip.bytes().length<=864044,40000);
        byte[] voice=clip==null?null:clip.bytes();
        byte[] digest=BoosterCardChecks.digest(name,specialty,bio,voice);
        return writes.run(List.of(draft.expected(),digest),()->{
            var old=mine(true);
            require(!name.equals(old.get("name")) || !specialty.equals(old.get("specialty"))
                || !bio.equals(old.get("bio")) || clip!=null,40000);
            long club=s.club(),player=s.player();
            expiry.purgeFor(club,player);
            long last=db.number("""
                SELECT COALESCE(MAX(revision_no),0) FROM player_card_revision WHERE club_id=? AND player_profile_id=?
                """,club,player);
            require(draft.expected().longValue()==last,40907);
            require(db.find("SELECT 1 FROM player_card_revision WHERE club_id=? AND pending_player=?",club,player)==null,40907);
            require(db.number("""
                SELECT COUNT(*) FROM player_card_revision WHERE club_id=? AND player_profile_id=?
                  AND created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY
                """,club,player)<20,42900);
            db.update("""
                INSERT INTO player_card_revision(club_id,player_profile_id,user_id,revision_no,stage_name,specialty,bio,
                    voice_bytes,voice_sec,content_digest,expires_at)
                VALUES(?,?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(3)+INTERVAL 24 HOUR)
                """,club,player,s.user(),last+1,name,specialty,bio,voice,clip==null?0:clip.voiceSec(),digest);
            return Map.of("revision",last+1,"state","WAIT_SCAN");
        });
    }

    @PostMapping("/api/v1/player/profile/revisions/{rev}/withdraw") @Access(value=BOOSTER,write=true)
    Api<?> withdraw(@PathVariable long rev) {
        return writes.run(rev,()->{
            db.one("SELECT 1 FROM club_player_profile WHERE club_id=? AND player_profile_id=? AND user_id=? FOR UPDATE",
                s.club(),s.player(),s.user());
            require(db.update("""
                UPDATE player_card_revision SET state=IF(expires_at<=UTC_TIMESTAMP(3),'EXPIRED','WITHDRAWN'),
                    voice_bytes=NULL,decided_at=UTC_TIMESTAMP(3)
                WHERE club_id=? AND player_profile_id=? AND user_id=? AND revision_no=?
                  AND state IN ('WAIT_SCAN','WAIT_OWNER')
                """,s.club(),s.player(),s.user(),rev)==1,40907);
            return db.one("""
                SELECT revision_no revision,state FROM player_card_revision
                WHERE club_id=? AND player_profile_id=? AND user_id=? AND revision_no=?
                """,s.club(),s.player(),s.user(),rev);
        });
    }

    @GetMapping("/merchant-api/v1/profile-reviews") @Access(value=MERCHANT,permission="players.manage")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> pending() {
        actor();owner();
        if(!checks.configured())return ok(List.of());
        return ok(db.list("""
            SELECT a.player_profile_id playerId,a.revision_no revision,p.stage_nickname oldName,a.stage_name name,
                   a.specialty,a.bio,a.voice_sec voiceSec,a.created_at createdAt
            FROM player_card_revision a JOIN club_player_profile p USING(club_id,player_profile_id,user_id)
            JOIN usr_account u USING(user_id) JOIN club_tenant t USING(club_id)
            LEFT JOIN club_member_binding b ON b.club_id=p.club_id AND b.user_id=p.user_id
            WHERE a.club_id=? AND a.user_id<>? AND a.state='WAIT_OWNER' AND a.expires_at>UTC_TIMESTAMP(3)
              AND p.audit_status='APPROVED' AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
              AND (b.member_status='JOINED' OR (t.is_official_demo=1 AND b.user_id IS NULL))
            ORDER BY a.created_at,a.player_profile_id LIMIT 100
            """,s.club(),s.user()));
    }

    private Map<String,Object> candidate(long player,long rev,boolean write) {
        var row=db.one("""
            SELECT * FROM player_card_revision WHERE club_id=? AND player_profile_id=? AND revision_no=?
                AND user_id<>? AND state='WAIT_OWNER' AND expires_at>UTC_TIMESTAMP(3)
            """+(write?" FOR UPDATE":" FOR SHARE"),s.club(),player,rev,s.user());
        checks.check(row,true,num(row,"scan_issued"),(byte[])row.get("scan_signature"));
        return row;
    }
    @GetMapping("/merchant-api/v1/profile-reviews/{player}/{rev}/voice")
    @Access(value=MERCHANT,permission="players.manage")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ResponseEntity<byte[]> preview(@PathVariable long player,@PathVariable long rev) {
        actor();owner();
        db.one(INFO+PROFILE+" AND p.user_id<>? FOR SHARE",s.club(),player,s.user());
        byte[] voice=(byte[])candidate(player,rev,false).get("voice_bytes");
        recheck();
        return audio(voice);
    }

    @PostMapping("/merchant-api/v1/profile-reviews/{player}/{rev}") @Access(value=MERCHANT,permission="players.manage",write=true)
    Api<?> decide(@PathVariable long player,@PathVariable long rev,@Valid @RequestBody Verdict decision) {
        return writes.run(()->{
            // Match the order account -> tenant -> profile when racing withdrawal or staff revocation.
            var subject=db.one("SELECT user_id FROM club_player_profile WHERE club_id=? AND player_profile_id=?",s.club(),player);
            require(num(subject,"user_id")!=s.user(),40302);
            db.one("SELECT 1 FROM usr_account WHERE user_id=? FOR SHARE",num(subject,"user_id"));
            owner();
            return s.club();
        },List.of(player,rev,decision),()->{
            // Upgrade the single profile, not every joined account, binding, tenant and role.
            db.one("SELECT 1 FROM club_player_profile WHERE club_id=? AND player_profile_id=? FOR UPDATE",s.club(),player);
            var current=db.one(INFO+PROFILE+" AND p.user_id<>? FOR SHARE",s.club(),player,s.user());
            var row=candidate(player,rev,true);
            require(num(current,"applicant")==num(row,"user_id"),40302);
            boolean approve=decision.action().equals("APPROVE");
            String status=approve?"PUBLISHED":"REJECTED";
            require(db.update("""
                UPDATE player_card_revision SET state=?,operator_staff_id=?,operator_reason=?,decided_at=UTC_TIMESTAMP(3),
                    voice_bytes=IF(?,voice_bytes,NULL)
                WHERE club_id=? AND player_profile_id=? AND revision_no=? AND state='WAIT_OWNER' AND expires_at>UTC_TIMESTAMP(3)
                """,status,s.staff(),decision.reason().strip(),approve,s.club(),player,rev)==1,40907);
            if(approve) {
                boolean replace=row.get("voice_bytes")!=null;
                require(db.update("""
                    UPDATE club_player_profile SET stage_nickname=?,specialty_badge=?,honor_slogan=?,
                        voice_duration_sec=IF(?,?,voice_duration_sec),voice_media_id=IF(?,NULL,voice_media_id),
                        live_voice_revision=IF(?,?,live_voice_revision),version=version+1
                    WHERE club_id=? AND player_profile_id=? AND user_id=? AND audit_status='APPROVED'
                    """,row.get("stage_name"),row.get("specialty"),row.get("bio"),replace,row.get("voice_sec"),replace,
                    replace,rev,s.club(),player,row.get("user_id"))==1,40907);
                if(replace && current.get("liveVoice")!=null)
                    db.update("""
                        UPDATE player_card_revision SET voice_bytes=NULL WHERE club_id=? AND player_profile_id=?
                          AND revision_no=? AND state='PUBLISHED' AND voice_bytes IS NOT NULL
                        """,s.club(),player,current.get("liveVoice"));
            }
            return Map.of("state",status,"revision",rev);
        });
    }
    @GetMapping("/api/v1/club/players/{player}/voice/{rev}") @Access(STORE)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ResponseEntity<byte[]> published(@PathVariable long player,@PathVariable long rev) {
        if(s.viewer()>0)actor();
        db.one(INFO+PROFILE+" AND p.live_voice_revision=? FOR SHARE",s.club(),player,rev);
        var row=db.one("""
            SELECT voice_bytes FROM player_card_revision WHERE club_id=? AND player_profile_id=?
                AND revision_no=? AND state='PUBLISHED' AND voice_bytes IS NOT NULL FOR SHARE
            """,s.club(),player,rev);
        if(s.viewer()>0)recheck();
        require(gateway.canVisit(s.viewer(),s.club()),40301);
        return audio((byte[])row.get("voice_bytes"));
    }
    private static ResponseEntity<byte[]> audio(byte[] voice) {
        require(voice!=null,40400);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/wav"))
            .header("Cache-Control","private, no-store").header("X-Content-Type-Options","nosniff").body(voice);
    }
}
