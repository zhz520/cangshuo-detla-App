package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@RequestMapping("/merchant-api/v1")
@Access(value=MERCHANT,permission="catalog.write",write=true)
class CatalogAdmin {
    private final Db db;
    private final Session s;
    private final Writes writes;
    CatalogAdmin(Db db,Session s,Writes writes){this.db=db;this.s=s;this.writes=writes;}

    record Product(@Positive Long productId,@Positive long categoryId,@NotBlank @Size(max=100) String title,
        @NotBlank @Size(max=4000) String description,@NotBlank @Size(max=64) String game,
        @NotBlank @Size(max=24) String platform,@Positive long mediaId,boolean onSale) {}
    record Sku(@Positive Long skuId,@Positive long productId,@NotBlank @Size(max=80) String name,
        @NotBlank @Size(max=12) String unit,@Positive @Max(2147483647) long priceCents,boolean onSale) {}
    record Banner(@Positive Long bannerId,@Positive long productId,@Positive long mediaId,
        @NotBlank @Size(max=80) String title,int sortOrder,boolean active) {}
    record News(@Positive Long announcementId,@NotBlank @Size(max=100) String title,@Size(max=256) @NotNull String summary,
        @NotBlank @Size(max=5000) String body,boolean pinned,boolean published) {}

    @GetMapping("/catalog") @Access(value=MERCHANT,permission="catalog.read")
    Api<?> catalog() {
        return ok(Map.of(
            "categories",db.list("SELECT category_id categoryId,name FROM product_category WHERE club_id=? AND active=1",s.club()),
            "products",db.list("""
                SELECT product_id productId,category_id categoryId,title,description,game,platform,cover_media_id mediaId,on_sale onSale
                FROM product WHERE club_id=? ORDER BY sort_order,product_id
                """,s.club()),
            "skus",db.list("""
                SELECT sk.sku_id skuId,sk.product_id productId,sk.name,sk.unit,sk.price_cents priceCents,sk.on_sale onSale,
                 EXISTS(SELECT 1 FROM sku_admission a WHERE a.club_id=sk.club_id AND a.sku_id=sk.sku_id
                   AND a.client_type=? AND a.revoked_at IS NULL AND a.approved_at<=UTC_TIMESTAMP(3)) approved
                FROM product_sku sk WHERE sk.club_id=?
                """,s.client(),s.club()),
            "banners",db.list("""
                SELECT banner_id bannerId,title,media_id mediaId,product_id productId,sort_order sortOrder,ends_at IS NULL active
                FROM club_banner WHERE club_id=?
                """,s.club()),
            "announcements",db.list("""
                SELECT announcement_id announcementId,title,summary,body,pinned,
                 (published_at IS NOT NULL AND withdrawn_at IS NULL) published
                FROM club_announcement WHERE club_id=?
                """,s.club())));
    }
    private void image(long id) {
        db.one("SELECT 1 FROM media_file WHERE club_id=? AND media_id=? AND scope='STORE' AND mime_type LIKE 'image/%'",s.club(),id);
    }
    private void product(long id) {
        db.one("SELECT 1 FROM product WHERE club_id=? AND product_id=? FOR UPDATE",s.club(),id);
    }
    @PutMapping("/products")
    Api<?> product(@Valid @RequestBody Product v){
        return writes.run(v,()->{
            image(v.mediaId());
            db.one("SELECT 1 FROM product_category WHERE club_id=? AND category_id=? AND active=1",s.club(),v.categoryId());
            long pid=v.productId()==null?id():v.productId();
            if(v.productId()==null)
                db.update("""
                    INSERT INTO product(club_id,product_id,category_id,title,description,game,platform,cover_media_id,on_sale)
                    VALUES(?,?,?,?,?,?,?,?,?)
                    """,s.club(),pid,v.categoryId(),v.title(),v.description(),v.game(),v.platform(),v.mediaId(),v.onSale());
            else {
                product(pid);
                int changed=db.update("""
                    UPDATE product SET category_id=?,title=?,description=?,game=?,platform=?,cover_media_id=?
                    WHERE club_id=? AND product_id=? AND NOT (category_id=? AND BINARY title=? AND BINARY description=?
                      AND BINARY game=? AND BINARY platform=? AND cover_media_id=?)
                    """,v.categoryId(),v.title(),v.description(),v.game(),v.platform(),v.mediaId(),s.club(),pid,
                    v.categoryId(),v.title(),v.description(),v.game(),v.platform(),v.mediaId());
                if(changed>0)db.update("""
                    UPDATE sku_admission a JOIN product_sku sk USING(club_id,sku_id)
                    SET a.revoked_at=UTC_TIMESTAMP(3) WHERE sk.club_id=? AND sk.product_id=?
                    """,s.club(),pid);
                db.update("UPDATE product SET on_sale=? WHERE club_id=? AND product_id=?",v.onSale(),s.club(),pid);
            }
            return Map.of("productId",pid);
        });
    }

    @PutMapping("/skus")
    Api<?> sku(@Valid @RequestBody Sku v){
        return writes.run(v,()->{
            product(v.productId());
            long sid=v.skuId()==null?id():v.skuId();
            if(v.skuId()==null)db.update("""
                INSERT INTO product_sku(club_id,product_id,sku_id,name,unit,price_cents,on_sale) VALUES(?,?,?,?,?,?,?)
                """,s.club(),v.productId(),sid,v.name(),v.unit(),v.priceCents(),v.onSale());
            else {
                var before=db.one("SELECT name,unit,price_cents FROM product_sku WHERE club_id=? AND product_id=? AND sku_id=? FOR UPDATE",
                    s.club(),v.productId(),sid);
                if(!v.name().equals(before.get("name")) || !v.unit().equals(before.get("unit")) || v.priceCents()!=num(before,"price_cents"))
                    db.update("UPDATE sku_admission SET revoked_at=UTC_TIMESTAMP(3) WHERE club_id=? AND sku_id=?",s.club(),sid);
                db.update("UPDATE product_sku SET name=?,unit=?,price_cents=?,on_sale=? WHERE club_id=? AND sku_id=?",
                    v.name(),v.unit(),v.priceCents(),v.onSale(),s.club(),sid);
            }
            return Map.of("skuId",sid);
        });
    }

    @PutMapping("/banners")
    Api<?> banner(@Valid @RequestBody Banner v){
        return writes.run(v,()->{
            image(v.mediaId()); product(v.productId());
            long bid=v.bannerId()==null?id():v.bannerId();
            var end=v.active()?null:db.jdbcTime();
            if(v.bannerId()==null)db.update("""
                INSERT INTO club_banner(club_id,banner_id,title,media_id,product_id,sort_order,ends_at) VALUES(?,?,?,?,?,?,?)
                """,s.club(),bid,v.title(),v.mediaId(),v.productId(),v.sortOrder(),end);
            else require(db.update("""
                UPDATE club_banner SET title=?,media_id=?,product_id=?,sort_order=?,ends_at=? WHERE club_id=? AND banner_id=?
                """,v.title(),v.mediaId(),v.productId(),v.sortOrder(),end,s.club(),bid)==1,40400);
            return Map.of("bannerId",bid);
        });
    }
    @PutMapping("/announcements")
    Api<?> news(@Valid @RequestBody News v){
        return writes.run(v,()->{
            long nid=v.announcementId()==null?id():v.announcementId();
            var published=v.published()?db.jdbcTime():null;
            if(v.announcementId()==null)db.update("""
                INSERT INTO club_announcement(club_id,announcement_id,title,summary,body,pinned,published_at) VALUES(?,?,?,?,?,?,?)
                """,s.club(),nid,v.title(),v.summary(),v.body(),v.pinned(),published);
            else require(db.update("""
                UPDATE club_announcement SET title=?,summary=?,body=?,pinned=?,published_at=?,withdrawn_at=?
                WHERE club_id=? AND announcement_id=?
                """,v.title(),v.summary(),v.body(),v.pinned(),published,v.published()?null:db.jdbcTime(),s.club(),nid)==1,40400);
            return Map.of("announcementId",nid);
        });
    }
}
