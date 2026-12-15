package cn.cangshuo.delta;

import java.security.*;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.OpsController.ReviewKind;

/** A7 can moderate registered commercial assets and voice submissions, not arbitrary files.
 * Approval means moderation passed only; no provider signature, staff identity or publication is forged. */
@RestController
@RequestMapping("/platform-api/v1/ops/publishing")
class WebMediaReview {
    private static final int CHUNK=1024*1024;
    private final PlatformSession web;
    private final Db db;
    private final BoosterCardChecks checks;
    WebMediaReview(PlatformSession web,Db db,BoosterCardChecks checks) {
        this.web=web;this.db=db;this.checks=checks;
    }
    // V049 enforces rejected IDs and digests on every platform display read. Before that
    // boundary is installed, do not expose any platform uploads here, even to an admin.
    // The source, live same-shop placement and type are re-evaluated per chunk and at decision.
    private static final String DISPLAY="""
        OR (m.platform_actor IS NOT NULL AND m.owner_user_id IS NULL AND a.media_id IS NULL AND (
          EXISTS(SELECT 1 FROM demo_talent d
            WHERE d.club_id=m.club_id AND d.club_id=1 AND t.is_official_demo=1 AND d.catalog_state='PUBLISHED'
              AND ((m.mime_type='audio/wav' AND d.voice_id=m.media_id AND d.voice_sec>0)
                OR (m.mime_type IN ('image/jpeg','image/png') AND (m.media_id IN (d.avatar_id,d.cover_id)
                  OR JSON_CONTAINS(d.album,JSON_QUOTE(m.media_url))))))
          OR EXISTS(SELECT 1 FROM club_player_profile p
        """+StoreMapper.PUBLIC_PROFILE_JOINS+" WHERE "+StoreMapper.PUBLIC_PROFILE+"""
            AND p.club_id=m.club_id AND p.club_id<>1 AND t.is_official_demo=0
            AND ((m.mime_type='audio/wav' AND p.voice_media_id=m.media_id AND p.voice_duration_sec>0
                    AND p.live_voice_revision IS NULL)
              OR (m.mime_type IN ('image/jpeg','image/png') AND
                  (p.avatar_media_id=m.media_id OR JSON_CONTAINS(p.catalog_album,JSON_QUOTE(m.media_url))))))
          OR (m.mime_type IN ('image/jpeg','image/png') AND (
             EXISTS(SELECT 1 FROM merchant_storefront f WHERE f.club_id=m.club_id AND f.price_list_media_id=m.media_id)
             OR EXISTS(SELECT 1 FROM club_announcement n WHERE n.club_id=m.club_id AND n.cover_id=m.media_id
                  AND n.published_at<=UTC_TIMESTAMP(3) AND n.withdrawn_at IS NULL AND n.archived_at IS NULL)
             OR EXISTS(SELECT 1 FROM club_banner b WHERE b.club_id=m.club_id AND b.media_id=m.media_id
                  AND b.starts_at<=UTC_TIMESTAMP(3) AND (b.ends_at IS NULL OR b.ends_at>UTC_TIMESTAMP(3))
                  AND b.archived_at IS NULL AND b.product_id IS NULL)
             OR EXISTS(SELECT 1
        """+StoreController.SOURCE+"""
                WHERE p.club_id=m.club_id AND a.approved_at<=UTC_TIMESTAMP(3) AND a.revoked_at IS NULL
                  AND p.on_sale=1 AND sk.on_sale=1 AND c.active=1 AND p.archived_at IS NULL
                  AND (p.cover_media_id=m.media_id OR EXISTS(SELECT 1 FROM club_banner b WHERE b.club_id=p.club_id
                    AND b.product_id=p.product_id AND b.media_id=m.media_id AND b.starts_at<=UTC_TIMESTAMP(3)
                    AND (b.ends_at IS NULL OR b.ends_at>UTC_TIMESTAMP(3)) AND b.archived_at IS NULL))))))
        )
        """;
    private String store() {
        boolean roster=db.number("""
            SELECT COUNT(*) FROM flyway_schema_history WHERE type='SQL' AND success=1 AND version IN ('049','49')
            """)==1;
        return """
        FROM media_file m JOIN club_tenant t ON t.club_id=m.club_id
        LEFT JOIN merchant_media_asset a ON a.club_id=m.club_id AND a.media_id=m.media_id
        WHERE m.club_id=? AND t.club_status='ACTIVE' AND m.scope='STORE' AND m.public_path IS NULL
          AND m.content IS NOT NULL AND m.sha256 IS NOT NULL AND m.bytes_count BETWEEN 1 AND 5242880
          AND NOT EXISTS(SELECT 1 FROM merchant_storefront f WHERE f.club_id=m.club_id AND f.public_license_media_id=m.media_id)
          AND NOT EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=m.club_id AND m.media_id IN (b.avatar_media_id,b.background_id))
          AND ((m.platform_actor IS NULL AND a.media_id IS NOT NULL AND a.archived_at IS NULL
            AND m.mime_type IN ('image/jpeg','image/png')
            AND NOT EXISTS(SELECT 1 FROM club_player_profile p WHERE p.club_id=m.club_id AND m.media_id IN (p.avatar_media_id,p.voice_media_id))
            AND NOT EXISTS(SELECT 1 FROM demo_talent t1 WHERE t1.club_id=m.club_id AND
              (m.media_id IN (t1.avatar_id,t1.cover_id,t1.voice_id) OR JSON_CONTAINS(t1.album,JSON_ARRAY(m.media_id))
                OR JSON_CONTAINS(t1.album,JSON_QUOTE(m.media_url)))))
        """+(roster?DISPLAY:"")+"""
          )
          AND NOT EXISTS(SELECT 1 FROM plat_web_media_review z WHERE z.club_id=m.club_id AND z.allowed=0
              AND z.content_digest=UNHEX(m.sha256))
        """;
    }
    private static final String CARD="""
        FROM player_card_revision r JOIN club_tenant t ON t.club_id=r.club_id
        JOIN club_player_profile p ON p.club_id=r.club_id AND p.player_profile_id=r.player_profile_id AND p.user_id=r.user_id
        WHERE r.club_id=? AND t.club_status='ACTIVE' AND r.voice_bytes IS NOT NULL
          AND ((r.state IN ('WAIT_SCAN','WAIT_OWNER') AND r.expires_at>UTC_TIMESTAMP(3))
            OR (r.state='PUBLISHED' AND p.live_voice_revision=r.revision_no))
          AND NOT EXISTS(SELECT 1 FROM plat_web_media_review z WHERE z.club_id=r.club_id
              AND z.kind='CARD' AND z.item_id=r.player_profile_id AND z.revision_no=r.revision_no AND z.allowed=0)
        """;
    record Verdict(@NotNull @Positive Long clubId,@NotNull ReviewKind kind,@NotNull @Positive Long itemId,
                   @NotNull @Positive Long revision,@NotNull Boolean allow,
                   @NotNull @Pattern(regexp="[a-f0-9]{64}") String snapshot,String currentPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }

    @GetMapping("/media") @PlatformAccess("A7.read")
    Api<?> media(@RequestParam long clubId,@RequestParam ReviewKind kind,@RequestParam(defaultValue="0") long after) {
        require(clubId>0 && after>=0,40000);
        return web.read("ops.A7."+clubId+"."+kind,()->{
            db.one("SELECT 1 FROM club_tenant WHERE club_id=?",clubId);
            var items=kind==ReviewKind.STORE?db.list("""
                SELECT m.media_id itemId,COALESCE(a.version,1) revision,m.mime_type mime,IF(m.platform_actor IS NULL,'UPLOAD','DISPLAY') stage
                """+store()+" AND m.media_id>? ORDER BY m.media_id LIMIT 51",clubId,after):db.list("""
                SELECT r.player_profile_id itemId,r.revision_no revision,'audio/wav' mime,r.state stage
                """+CARD+" AND r.player_profile_id>? ORDER BY r.player_profile_id,r.revision_no LIMIT 52",clubId,after);
            // Keep the pending revision and the live revision together at a page boundary.
            boolean more=items.size()>50;
            if(more){
                long last=num(items.get(49),"itemId");
                more=items.removeIf(row->num(row,"itemId")>last);
            }
            for(var r:items){
                long id=num(r,"itemId"),rev=num(r,"revision");
                r.put("passed",db.find("""
                    SELECT 1 FROM plat_web_media_review WHERE club_id=? AND kind=? AND item_id=? AND revision_no=? AND allowed=1
                    """,clubId,kind.name(),id,rev)!=null);
                r.put("itemId",Long.toString(id));r.put("revision",Long.toString(rev));
            }
            return Map.of("clubId",Long.toString(clubId),"kind",kind,"items",items,"more",more);
        });
    }

    private record Evidence(byte[] bytes,String mime,String hash,String stamp,String stage,boolean passed) {}
    private Evidence evidence(long club,ReviewKind kind,long item,long rev) {
        boolean card=kind==ReviewKind.CARD;
        var r=card?db.one("""
            SELECT r.*,'audio/wav' mime,r.state stage,r.voice_bytes material
            """+CARD+" AND r.player_profile_id=? AND r.revision_no=? FOR SHARE",club,item,rev)
            :db.one("""
            SELECT m.content material,m.mime_type mime,m.bytes_count,m.sha256,IF(m.platform_actor IS NULL,'UPLOAD','DISPLAY') stage
            """+store()+" AND m.media_id=? AND COALESCE(a.version,1)=? FOR SHARE",club,item,rev);
        String mime=r.get("mime").toString(),stage=r.get("stage").toString();
        byte[] bytes=(byte[])r.get("material");
        require(bytes!=null && bytes.length>0 &&
            bytes.length<=("audio/wav".equals(mime)?1_000_000:MediaController.MAX_IMAGE_BYTES),40907);
        String hash;
        try {hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException impossible){throw fail(50300);}
        if(card){
            require(MessageDigest.isEqual((byte[])r.get("content_digest"),BoosterCardChecks.digest(
                (String)r.get("stage_name"),(String)r.get("specialty"),(String)r.get("bio"),bytes)),40907);
            if(!"WAIT_SCAN".equals(stage))checks.check(r,true,num(r,"scan_issued"),(byte[])r.get("scan_signature"));
        } else require(hash.equals(r.get("sha256")) && bytes.length==num(r,"bytes_count"),40907);
        boolean passed=db.find("""
            SELECT 1 FROM plat_web_media_review WHERE club_id=? AND kind=? AND item_id=? AND revision_no=? AND allowed=1 FOR SHARE
            """,club,kind.name(),item,rev)!=null;
        String stamp=sha(web.encode(List.of("MODERATION",web.tokenDigest(),web.revision(),club,kind,item,rev,hash,stage,passed)));
        return new Evidence(bytes,mime,hash,stamp,stage,passed);
    }
    @GetMapping("/preview") @PlatformAccess("A7.read")
    Api<?> preview(@RequestParam long clubId,@RequestParam ReviewKind kind,@RequestParam long itemId,
                   @RequestParam long revision,@RequestParam String purpose,@RequestParam int chunk) {
        require("MODERATION".equals(purpose),40302);
        require(clubId>0 && itemId>0 && revision>0 && chunk>=0 && chunk<5,40000);
        return web.read("ops.A7.MODERATION."+clubId+"."+kind+"."+itemId+"."+revision+"."+chunk,()->{
            web.requireSuperAdmin();
            var e=evidence(clubId,kind,itemId,revision);
            int start=chunk*CHUNK,total=e.bytes().length;
            require(start<total,40000);
            return Map.of("mime",e.mime(),"bytes",total,"chunk",chunk,"digest",e.hash(),"snapshot",e.stamp(),
                "data",Base64.getEncoder().encodeToString(Arrays.copyOfRange(e.bytes(),start,Math.min(start+CHUNK,total))));
        });
    }
    @PostMapping("/media") @PlatformAccess("A7.write")
    Api<?> decide(@Valid @RequestBody Verdict v) {
        long club=v.clubId(),id=v.itemId(),rev=v.revision();
        return web.confirmedWrite("ops.A7."+club+"."+v.kind()+"."+id+"."+rev,
            List.of(club,v.kind(),id,rev,v.allow(),v.snapshot()),v.currentPassword(),web::requireSuperAdmin,()->{
                db.one("SELECT 1 FROM club_tenant WHERE club_id=? FOR UPDATE",club);
                var e=evidence(club,v.kind(),id,rev);
                require(e.stamp().equals(v.snapshot()) && (!v.allow() || !e.passed() && !"WAIT_SCAN".equals(e.stage())),40907);
                db.update("""
                    INSERT INTO plat_web_media_review(club_id,kind,item_id,revision_no,allowed,content_digest,actor)
                    VALUES(?,?,?,?,?,UNHEX(?),?)
                    """,club,v.kind().name(),id,rev,v.allow(),e.hash(),web.actor());
                if(!v.allow()){
                    if(v.kind()==ReviewKind.STORE)removeStore(club,id);
                    else if("PUBLISHED".equals(e.stage())) {
                        require(db.update("""
                            UPDATE club_player_profile SET live_voice_revision=NULL,voice_duration_sec=0,version=version+1
                            WHERE club_id=? AND player_profile_id=? AND live_voice_revision=?
                            """,club,id,rev)==1,40907);
                        require(db.update("""
                            UPDATE player_card_revision SET voice_bytes=NULL
                            WHERE club_id=? AND player_profile_id=? AND revision_no=? AND state='PUBLISHED'
                            """,club,id,rev)==1,40907);
                    }else require(db.update("""
                        UPDATE player_card_revision SET state='REJECTED',voice_bytes=NULL,decided_at=UTC_TIMESTAMP(3)
                        WHERE club_id=? AND player_profile_id=? AND revision_no=? AND state IN ('WAIT_SCAN','WAIT_OWNER')
                        """,club,id,rev)==1,40907);
                }
                return Map.of("state",v.allow()?"PASSED":"REMOVED");
            });
    }

    private void removeStore(long club,long id) {
        db.update("""
            UPDATE merchant_media_asset SET archived_at=UTC_TIMESTAMP(3),version=version+1
            WHERE club_id=? AND media_id=? AND archived_at IS NULL
            """,club,id);
        db.update("""
            UPDATE product p SET on_sale=0 WHERE p.club_id=? AND p.archived_at IS NULL AND
              (p.cover_media_id=? OR EXISTS(SELECT 1 FROM product_photo ph
                WHERE ph.club_id=p.club_id AND ph.product_id=p.product_id AND ph.media_id=?))
            """,club,id,id);
        db.update("""
            UPDATE club_banner SET ends_at=UTC_TIMESTAMP(3) WHERE club_id=? AND media_id=?
              AND (ends_at IS NULL OR ends_at>UTC_TIMESTAMP(3))
            """,club,id);
        db.update("""
            UPDATE club_announcement SET withdrawn_at=UTC_TIMESTAMP(3) WHERE club_id=? AND cover_id=? AND withdrawn_at IS NULL
            """,club,id);
        db.update("UPDATE merchant_storefront SET price_list_media_id=NULL WHERE club_id=? AND price_list_media_id=?",club,id);
        // Never change duty, qualifications or ongoing orders to withdraw a recording.
        db.update("""
            UPDATE club_player_profile SET voice_media_id=NULL,voice_duration_sec=0,version=version+1
            WHERE club_id=? AND voice_media_id=? AND live_voice_revision IS NULL
            """,club,id);
        db.update("UPDATE demo_talent SET voice_id=NULL,voice_sec=0 WHERE club_id=? AND voice_id=?",club,id);
    }
}
