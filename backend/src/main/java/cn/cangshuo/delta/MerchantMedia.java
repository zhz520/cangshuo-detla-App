package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

// Library membership is an authenticated upload receipt, never just a STORE scope check.
// Immutable media bytes, avatars, evidence, archived listings and historical snapshots stay put.
@RestController
@RequestMapping("/merchant-api/v1")
@Access(value=MERCHANT,permission="catalog.read")
class MerchantMedia {
    private final Db db;
    private final Session s;
    private final Writes writes;
    MerchantMedia(Db db,Session s,Writes writes){this.db=db;this.s=s;this.writes=writes;}

    static void lockEditor(Db db,Session s) {
        require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' FOR UPDATE",s.club())!=null,40302);
        require(db.find("""
            SELECT 1 FROM club_staff f JOIN club_staff_role_rel x USING(club_id,staff_id)
            JOIN club_role r USING(club_id,role_id)
            WHERE f.club_id=? AND f.staff_id=? AND f.user_id=? AND f.staff_status='ACTIVE'
                AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('catalog.write')) LIMIT 1 FOR SHARE
            """,s.club(),s.staff(),s.user())!=null,40302);
    }
    private static final String SOURCE="""
        FROM merchant_media_asset a JOIN media_file f USING(club_id,media_id)
        WHERE a.club_id=? AND a.archived_at IS NULL AND f.scope='STORE'
        AND f.mime_type IN ('image/png','image/jpeg')
        AND NOT EXISTS(SELECT 1 FROM plat_web_media_review v WHERE v.club_id=f.club_id
              AND v.allowed=0 AND v.content_digest=UNHEX(f.sha256))
        """;
    private List<Map<String,Object>> references(long id) {
        return db.list("""
            SELECT 'PRODUCT' kind,product_id refId FROM product
                WHERE club_id=? AND cover_media_id=? AND archived_at IS NULL
            UNION ALL SELECT 'PHOTO',p.product_id FROM product_photo ph JOIN product p USING(club_id,product_id)
                WHERE ph.club_id=? AND ph.media_id=? AND p.archived_at IS NULL
            UNION ALL SELECT 'BANNER',banner_id FROM club_banner
                WHERE club_id=? AND media_id=? AND (ends_at IS NULL OR ends_at>UTC_TIMESTAMP(3))
            UNION ALL SELECT 'NEWS',announcement_id FROM club_announcement
                WHERE club_id=? AND cover_id=? AND withdrawn_at IS NULL
            UNION ALL SELECT 'PRICE_LIST',club_id FROM merchant_storefront
                WHERE club_id=? AND price_list_media_id=?
            UNION ALL SELECT 'MEMBERSHIP_LEVEL',level_no FROM club_membership_level
                WHERE club_id=? AND icon_media_id=?
            ORDER BY kind,refId LIMIT 501
            """,s.club(),id,s.club(),id,s.club(),id,s.club(),id,s.club(),id,s.club(),id);
    }
    private String revision(long media,Object version,List<Map<String,Object>> refs) {
        var text=new StringBuilder().append(s.club()).append(':').append(media).append(':').append(version);
        for(var row:refs)text.append('|').append(row.get("kind")).append(':').append(row.get("refId"));
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
            text.toString().getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    @GetMapping("/media/library")
    @Transactional(isolation=Isolation.REPEATABLE_READ,readOnly=true)
    public Api<?> library(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="30") int limit) {
        require(offset>=0 && offset<=100000 && limit>0 && limit<=50,40000);
        var rows=db.list("""
            SELECT a.media_id mediaId,a.label,a.pinned,a.version,f.mime_type mime,f.bytes_count bytes
            """+SOURCE+" ORDER BY a.pinned DESC,a.media_id DESC LIMIT ? OFFSET ?",s.club(),limit+1,offset);
        boolean more=rows.size()>limit;
        if(more)rows.removeLast();
        for(var row:rows){
            long id=num(row,"mediaId");
            var refs=references(id);
            row.put("revision",revision(id,row.remove("version"),refs));
            row.put("references",refs);
            row.put("truncated",refs.size()>500);
            row.put("url","/merchant-api/v1/media/library/"+id+"/content");
        }
        return ok(Map.of("items",rows,"hasMore",more));
    }
    @GetMapping("/media/library/{id}/content")
    ResponseEntity<?> image(@PathVariable long id) {
        return preview(db.one("SELECT f.mime_type,f.content,f.public_path "+SOURCE+" AND a.media_id=?",s.club(),id));
    }
    @GetMapping("/storefront/price-list")
    ResponseEntity<?> priceList() {
        return preview(db.one("""
            SELECT f.mime_type,f.content,f.public_path FROM merchant_storefront d JOIN media_file f
            ON d.club_id=f.club_id AND d.price_list_media_id=f.media_id
            WHERE d.club_id=? AND f.scope='STORE' AND f.mime_type IN ('image/png','image/jpeg')
            """,s.club()));
    }
    @GetMapping("/membership-levels/{levelNo}/icon")
    ResponseEntity<?> membershipLevelIcon(@PathVariable int levelNo) {
        require(levelNo>=1 && levelNo<=7,40000);
        return preview(db.one("""
            SELECT f.mime_type,f.content,f.public_path FROM club_membership_level lv JOIN media_file f
            ON lv.club_id=f.club_id AND lv.icon_media_id=f.media_id
            WHERE lv.club_id=? AND lv.level_no=? AND f.scope='STORE' AND f.mime_type IN ('image/png','image/jpeg')
            """,s.club(),levelNo));
    }
    private ResponseEntity<?> preview(Map<String,Object> image) {
        if(image.get("public_path")!=null) {
            String path=image.get("public_path").toString();
            require(path.matches("[a-f0-9]{64}[.](jpg|png)"),40400);
            return ResponseEntity.status(302).header("Location","/media/public/"+path).cacheControl(CacheControl.noStore()).build();
        }
        require(image.get("content") instanceof byte[],40400);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.get("mime_type").toString()))
            .header("X-Content-Type-Options","nosniff").cacheControl(CacheControl.noStore()).body(image.get("content"));
    }

    private void verify(long id,String revision) {
        var asset=db.one("SELECT a.version "+SOURCE+" AND a.media_id=? FOR UPDATE",s.club(),id);
        var refs=references(id);
        require(refs.size()<=500 && revision(id,asset.get("version"),refs).equals(revision),40907);
    }
    record Edit(@NotNull @Pattern(regexp="[0-9a-f]{64}") String revision,
                @NotBlank @Size(max=64) String label,@NotNull Boolean pinned) {}
    @PutMapping("/media/library/{id}") @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> edit(@PathVariable long id,@Valid @RequestBody Edit input) {
        return writes.run(List.of(id,input),()->{
            lockEditor(db,s);
            verify(id,input.revision());
            db.update("""
                UPDATE merchant_media_asset SET label=?,pinned=?,version=version+1
                WHERE club_id=? AND media_id=? AND archived_at IS NULL
                """,input.label(),input.pinned(),s.club(),id);
            return Map.of("mediaId",id);
        });
    }

    record Archive(@NotEmpty @Size(max=50) List<@NotNull @Valid Asset> items) {}
    record Asset(@Positive long mediaId,@NotNull @Pattern(regexp="[0-9a-f]{64}") String revision) {}
    @PostMapping("/media/library/archive") @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> archive(@Valid @RequestBody Archive input) {
        return writes.run(input,()->{
            lockEditor(db,s);
            require(input.items().stream().map(Asset::mediaId).distinct().count()==input.items().size(),40000);
            for(var a:input.items().stream().sorted(Comparator.comparingLong(Asset::mediaId)).toList()) {
                verify(a.mediaId(),a.revision());
                require(references(a.mediaId()).isEmpty(),40907);
                db.update("""
                    UPDATE merchant_media_asset SET archived_at=UTC_TIMESTAMP(3),version=version+1
                    WHERE club_id=? AND media_id=? AND archived_at IS NULL
                    """,s.club(),a.mediaId());
            }
            return Map.of("count",input.items().size());
        });
    }

    record Replace(@Positive long replacementId,@NotNull @Pattern(regexp="[0-9a-f]{64}") String revision) {}
    @PostMapping("/media/{id}/replace") @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> replace(@PathVariable long id,@Valid @RequestBody Replace input) {
        require(id!=input.replacementId(),40000);
        return writes.run(List.of(id,input),()->{
            lockEditor(db,s);
            verify(id,input.revision());
            long next=input.replacementId(),club=s.club();
            db.one("SELECT a.version "+SOURCE+" AND a.media_id=? FOR UPDATE",club,next);
            int count=references(id).size();
            require(count>0,40907);
            // A product with the target already in its gallery must not lose a photo or sort order.
            require(db.find("""
                SELECT 1 FROM product_photo x JOIN product_photo y USING(club_id,product_id)
                JOIN product p USING(club_id,product_id)
                WHERE x.club_id=? AND x.media_id=? AND y.media_id=? AND p.archived_at IS NULL LIMIT 1
                """,club,id,next)==null,40907);
            db.update("""
                UPDATE sku_admission a JOIN product_sku sk USING(club_id,sku_id)
                JOIN product p USING(club_id,product_id)
                SET a.revoked_at=UTC_TIMESTAMP(3) WHERE p.club_id=? AND p.archived_at IS NULL AND a.revoked_at IS NULL
                AND (p.cover_media_id=? OR EXISTS(SELECT 1 FROM product_photo ph
                    WHERE ph.club_id=p.club_id AND ph.product_id=p.product_id AND ph.media_id=?))
                """,club,id,id);
            int changed=db.update("""
                UPDATE product SET cover_media_id=? WHERE club_id=? AND cover_media_id=? AND archived_at IS NULL
                """,next,club,id);
            changed+=db.update("""
                UPDATE product_photo ph JOIN product p USING(club_id,product_id)
                SET ph.media_id=? WHERE ph.club_id=? AND ph.media_id=? AND p.archived_at IS NULL
                """,next,club,id);
            changed+=db.update("""
                UPDATE club_banner SET media_id=? WHERE club_id=? AND media_id=? AND (ends_at IS NULL OR ends_at>UTC_TIMESTAMP(3))
                """,next,club,id);
            changed+=db.update("""
                UPDATE club_announcement SET cover_id=? WHERE club_id=? AND cover_id=? AND withdrawn_at IS NULL
                """,next,club,id);
            changed+=db.update("""
                UPDATE merchant_storefront SET price_list_media_id=? WHERE club_id=? AND price_list_media_id=?
                """,next,club,id);
            changed+=db.update("""
                UPDATE club_membership_level SET icon_media_id=? WHERE club_id=? AND icon_media_id=?
                """,next,club,id);
            require(changed==count,40907);
            db.update("UPDATE merchant_media_asset SET version=version+1 WHERE club_id=? AND media_id IN (?,?)",club,id,next);
            db.update("""
                INSERT INTO merchant_audit(club_id,audit_id,staff_id,action,target_id,previous_value,new_value,reason)
                VALUES(?,?,?,'MEDIA_REPOINT',?,?,?,'替换可编辑的门店素材引用')
                """,club,Db.id(),s.staff(),id,id,next);
            return Map.of("count",count,"mediaId",next);
        });
    }
}
