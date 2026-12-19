package cn.cangshuo.delta;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@Service
class PlatformCatalogMedia {
    private final Db db;
    private final PlatformSession web;
    private final AccountSecrets secrets;
    private final String directory;
    PlatformCatalogMedia(Db db,PlatformSession web,AccountSecrets secrets,@Value("${MEDIA_PUBLIC_DIR:}") String directory) {
        this.db=db; this.web=web; this.secrets=secrets; this.directory=directory;
    }

    // STORE also contains customer and player pictures; never treat a scope or a guessed ID as provenance.
    static final String ELIGIBLE="""
        FROM media_file f WHERE f.club_id=? AND f.scope='STORE'
        AND NOT EXISTS(SELECT 1 FROM merchant_media_asset m WHERE m.club_id=f.club_id AND m.media_id=f.media_id AND m.archived_at IS NOT NULL)
        AND NOT EXISTS(SELECT 1 FROM plat_web_media_review z WHERE z.club_id=f.club_id AND z.allowed=0
            AND ((z.kind='STORE' AND z.item_id=f.media_id) OR z.content_digest=UNHEX(f.sha256))) AND (
          (f.platform_actor IS NOT NULL AND f.mime_type IN ('image/jpeg','image/png','audio/wav')) OR
          (f.mime_type IN ('image/jpeg','image/png') AND (
             EXISTS(SELECT 1 FROM merchant_media_asset m WHERE m.club_id=f.club_id AND m.media_id=f.media_id AND m.archived_at IS NULL)
             OR EXISTS(SELECT 1 FROM product p WHERE p.club_id=f.club_id AND p.cover_media_id=f.media_id AND p.archived_at IS NULL)
             OR EXISTS(SELECT 1 FROM product_photo ph JOIN product p USING(club_id,product_id)
                 WHERE ph.club_id=f.club_id AND ph.media_id=f.media_id AND p.archived_at IS NULL)
             OR EXISTS(SELECT 1 FROM club_banner b WHERE b.club_id=f.club_id AND b.media_id=f.media_id AND b.archived_at IS NULL)
             OR EXISTS(SELECT 1 FROM club_announcement n WHERE n.club_id=f.club_id AND n.cover_id=f.media_id AND n.archived_at IS NULL)
             OR EXISTS(SELECT 1 FROM merchant_storefront d WHERE d.club_id=f.club_id AND d.price_list_media_id=f.media_id))
           AND NOT EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=f.club_id AND f.media_id IN (b.avatar_media_id,b.background_id))
           AND NOT EXISTS(SELECT 1 FROM club_player_profile r WHERE r.club_id=f.club_id AND f.media_id IN (r.avatar_media_id,r.voice_media_id))
           AND NOT EXISTS(SELECT 1 FROM demo_talent t WHERE t.club_id=f.club_id AND f.media_id IN (t.avatar_id,t.cover_id,t.voice_id))))
        """;
    void image(long club,long id) {
        db.one("SELECT 1 "+ELIGIBLE+" AND f.media_id=? AND f.mime_type IN ('image/png','image/jpeg') FOR SHARE",club,id);
    }

    static void permitted(Db db,long club,long id) {
        require(db.find("""
            SELECT 1 FROM media_file f JOIN plat_web_media_review z ON z.club_id=f.club_id
              AND z.allowed=0 AND ((z.kind='STORE' AND z.item_id=f.media_id) OR z.content_digest=UNHEX(f.sha256))
            WHERE f.club_id=? AND f.media_id=? LIMIT 1
            """,club,id)==null,40400);
    }
    // Draft uploads are never written to a public directory. The App may fetch only live references.
    static boolean released(Db db,long club,long id,String client) {
        return db.find("""
            SELECT 1 FROM demo_talent WHERE club_id=? AND club_id=1 AND catalog_state='PUBLISHED'
              AND (? IN (avatar_id,cover_id,voice_id) OR JSON_CONTAINS(album,JSON_QUOTE(CONCAT('/api/v1/club/media/1/',?))))
            UNION ALL SELECT 1 FROM club_player_profile p
            """+StoreMapper.PUBLIC_PROFILE_JOINS+" WHERE "+StoreMapper.PUBLIC_PROFILE+"""
              AND p.club_id=? AND p.club_id<>1 AND (? IN (p.avatar_media_id,p.voice_media_id)
                OR JSON_CONTAINS(p.catalog_album,JSON_QUOTE(CONCAT('/api/v1/club/media/',p.club_id,'/',?))))
            UNION ALL SELECT 1 FROM club_tenant t JOIN media_file f ON f.club_id=t.club_id AND f.media_id=t.logo_media_id
              WHERE t.club_id=? AND t.club_status='ACTIVE' AND t.logo_media_id=? AND f.scope='STORE'
                AND f.mime_type IN ('image/jpeg','image/png') AND f.platform_actor IS NOT NULL
            UNION ALL SELECT 1 FROM merchant_storefront WHERE club_id=? AND price_list_media_id=?
            UNION ALL SELECT 1 FROM club_announcement WHERE club_id=? AND cover_id=?
              AND published_at<=UTC_TIMESTAMP(3) AND (withdrawn_at IS NULL OR withdrawn_at>UTC_TIMESTAMP(3))
            UNION ALL SELECT 1 FROM club_banner b WHERE b.club_id=? AND b.media_id=? AND b.starts_at<=UTC_TIMESTAMP(3)
              AND (b.ends_at IS NULL OR b.ends_at>UTC_TIMESTAMP(3)) AND (b.product_id IS NULL OR EXISTS(SELECT 1
            """+StoreController.ADMITTED+"""
              AND p.product_id=b.product_id))
            UNION ALL SELECT 1 FROM plat_global_banner g JOIN media_file f
                ON f.club_id=g.club_id AND f.media_id=?
                JOIN club_tenant t ON t.club_id=g.club_id AND t.club_status='ACTIVE'
              WHERE g.club_id=? AND g.club_id>0 AND g.enabled=1 AND f.scope='STORE'
                AND f.platform_actor IS NOT NULL AND f.mime_type IN ('image/jpeg','image/png')
                AND g.image_url=CONCAT('/api/v1/club/media/',g.club_id,'/',f.media_id)
                AND (g.starts_at IS NULL OR g.starts_at<=UTC_TIMESTAMP(3))
                AND (g.ends_at IS NULL OR g.ends_at>UTC_TIMESTAMP(3))
                AND (g.target_type<>'PRODUCT' OR EXISTS(SELECT 1
            """+StoreController.ADMITTED+"""
              AND p.product_id=CAST(g.target_value AS UNSIGNED)))
            UNION ALL SELECT 1
            """+StoreController.ADMITTED+" AND p.cover_media_id=? LIMIT 1",
                club,id,id,club,id,id,club,id,club,id,club,id,club,id,club,client,id,club,club,client,club,client,id)!=null;
    }

    private static String digest(byte[] bytes) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private byte[] decode(long club,String base64) {
        // Account and shop rows are locked before counting. Prevent parallel upload / transcoding bursts.
        require(db.number("""
            SELECT COUNT(*) FROM plat_web_audit WHERE actor=? AND operation IN
            ('PlatformCatalogController.assets','PlatformCatalogController.disclosure')
              AND occurred_at>UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE
            """,web.actor())<20,42900);
        require(db.number("""
            SELECT COUNT(*) FROM media_file WHERE club_id=? AND platform_actor IS NOT NULL
              AND created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY
            """,club)<1000,42900);
        require(base64!=null && !base64.isBlank() && base64.length()<=900000,40000);
        var bytes=Base64.getDecoder().decode(base64);
        require(bytes.length>0 && bytes.length<=655360,41300);
        return bytes;
    }
    Object upload(long club,PlatformCatalogController.Upload input) {
        byte[] bytes=decode(club,input.base64());
        var asset=MediaController.validate(new ByteArrayInputStream(bytes),input.mime());
        require(asset.bytes().length<=MediaController.MAX_IMAGE_BYTES,41300);
        require(db.find("""
            SELECT 1 FROM plat_web_media_review WHERE club_id=? AND allowed=0
              AND content_digest=UNHEX(?) LIMIT 1 FOR SHARE
            """,club,digest(asset.bytes()))==null,40302);
        long id=id();
        db.update("""
            INSERT INTO media_file(club_id,media_id,platform_actor,platform_label,scope,mime_type,
               content,sha256,bytes_count,voice_sec) VALUES(?,?,?,?,'STORE',?,?,?,?,?)
            """,club,id,web.actor(),input.label().strip(),asset.mime(),asset.bytes(),digest(asset.bytes()),asset.bytes().length,asset.voiceSec());
        return Map.of("id",id,"clubId",club,"mime",asset.mime());
    }

    Object preview(long club,long id) {
        web.requireSuperAdmin();
        var item=db.one("SELECT f.content,f.sha256,f.public_path,f.mime_type,f.bytes_count "+ELIGIBLE+" AND f.media_id=?",club,id);
        try {
            byte[] bytes=(byte[])item.get("content");
            if(item.get("public_path")!=null) {
                String name=item.get("public_path").toString();
                require(club==1 && !directory.isBlank() && name.matches("[0-9a-f]{64}[.](jpg|png)"),40400);
                Path path=Path.of(directory).resolve(name);
                require(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)
                    && Files.size(path)<=MediaController.MAX_IMAGE_BYTES,40400);
                try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)) {
                    bytes=in.readNBytes(MediaController.MAX_IMAGE_BYTES+1);
                }
            }
            require(bytes!=null && bytes.length>0 && bytes.length<=MediaController.MAX_IMAGE_BYTES
                && (item.get("bytes_count")==null || bytes.length==num(item,"bytes_count"))
                && ((item.get("sha256")==null && item.get("public_path")==null) || digest(bytes).equals(item.get("sha256"))),40907);
            String mime=item.get("mime_type").toString();
            if(!"audio/wav".equals(mime)) {
                var image=MediaController.validate(new ByteArrayInputStream(bytes),mime);
                try(var stream=new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(image.bytes()))) {
                    var readers=ImageIO.getImageReaders(stream);
                    require(readers.hasNext(),40000);
                    var reader=readers.next();
                    java.awt.image.BufferedImage src;
                    try {reader.setInput(stream);src=reader.read(0);}
                    finally {reader.dispose();}
                    int w=src.getWidth(),h=src.getHeight();
                    double scale=Math.min(1.0,640.0/Math.max(w,h));
                    var thumb=new java.awt.image.BufferedImage(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)),
                        java.awt.image.BufferedImage.TYPE_INT_RGB);
                    var g=thumb.createGraphics();
                    try {g.drawImage(src,0,0,thumb.getWidth(),thumb.getHeight(),java.awt.Color.WHITE,null);}
                    finally {g.dispose();}
                    try(var out=new ByteArrayOutputStream()) {
                        try(var encoded=new javax.imageio.stream.MemoryCacheImageOutputStream(out)) {
                            require(ImageIO.write(thumb,"jpeg",encoded),50300);
                        }
                        bytes=out.toByteArray(); mime="image/jpeg";
                    }
                }
            }
            require(bytes.length<=1024*1024,41300);
            return Map.of("id",id,"clubId",club,"mime",mime,"base64",Base64.getEncoder().encodeToString(bytes));
        } catch(IOException ex){throw fail(50300);}
    }

    Object disclose(long club,PlatformCatalogController.Disclosure input) {
        var shop=db.one("SELECT t.owner_user_id,"+LicenseDisclosure.SUBJECT+" fingerprint FROM club_tenant t WHERE t.club_id=? FOR UPDATE",club);
        var before=db.find("SELECT revision,watermarked_jpeg IS NOT NULL hasImage FROM club_license_disclosure WHERE club_id=? FOR UPDATE",club);
        require((before==null?0:num(before,"revision"))==input.revision(),40907);
        byte[] copy=null;
        if(input.withdraw()) {
            require(input.base64()==null && input.mime()==null && before!=null && flag(before,"hasImage"),40907);
        } else {
            require(input.redacted() && input.mime()!=null,40000);
            require(secrets.configured(),50300);
            copy=LicenseImage.render(decode(club,input.base64()),input.mime(),club);
        }
        db.update("""
            INSERT INTO club_license_disclosure(club_id,revision,platform_actor,owner_at_publication,subject_hash,watermarked_jpeg)
            VALUES(?,?,?,?,?,?) AS n ON DUPLICATE KEY UPDATE revision=n.revision,changed_by=NULL,
                platform_actor=n.platform_actor,owner_at_publication=n.owner_at_publication,subject_hash=n.subject_hash,
                watermarked_jpeg=n.watermarked_jpeg,changed_at=UTC_TIMESTAMP(3)
            """,club,input.revision()+1,web.actor(),shop.get("owner_user_id"),shop.get("fingerprint"),copy);
        return Map.of("id",club,"clubId",club,"published",copy!=null,"revision",input.revision()+1);
    }
}
