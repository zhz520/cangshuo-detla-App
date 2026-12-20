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
        String target="MERCHANT_WEB".equals(s.client())?"APP_ANDROID":s.client();
        return ok(Map.of(
            "targetClient",target,
            "addons",db.list("""
                SELECT a.product_id productId,a.addon_id addonId,a.name,a.price_cents priceCents,a.active
                FROM product_addon a JOIN product p USING(club_id,product_id)
                WHERE a.club_id=? AND p.archived_at IS NULL ORDER BY a.product_id,a.addon_id
                """,s.club()),
            "categories",db.list("SELECT category_id categoryId,name,order_fields orderFields FROM product_category WHERE club_id=? AND active=1",s.club()),
            "products",db.list("""
                SELECT product_id productId,category_id categoryId,title,description,game,platform,cover_media_id mediaId,on_sale onSale,purchase_mode purchaseMode
                FROM product WHERE club_id=? AND archived_at IS NULL ORDER BY sort_order,product_id
                """,s.club()),
            "skus",db.list("""
                SELECT sk.sku_id skuId,sk.product_id productId,sk.name,sk.unit,sk.price_cents priceCents,sk.on_sale onSale,
                 EXISTS(SELECT 1 FROM sku_admission a WHERE a.club_id=sk.club_id AND a.sku_id=sk.sku_id
                   AND a.client_type=? AND a.revoked_at IS NULL AND a.approved_at<=UTC_TIMESTAMP(3)) approved
                FROM product_sku sk JOIN product p USING(club_id,product_id) WHERE sk.club_id=? AND p.archived_at IS NULL
                """,target,s.club()),
            "banners",db.list("""
                SELECT banner_id bannerId,title,media_id mediaId,product_id productId,sort_order sortOrder,ends_at IS NULL active
                FROM club_banner WHERE club_id=? AND archived_at IS NULL
                """,s.club()),
            "announcements",db.list("""
                SELECT announcement_id announcementId,title,summary,body,pinned,
                 (published_at IS NOT NULL AND withdrawn_at IS NULL) published
                FROM club_announcement WHERE club_id=? AND archived_at IS NULL
                """,s.club())));
    }
    private void image(long id) {
        PlatformCatalogMedia.permitted(db,s.club(),id);
        db.one("""
            SELECT 1 FROM media_file f WHERE f.club_id=? AND f.media_id=? AND f.scope='STORE'
              AND f.mime_type IN ('image/png','image/jpeg') AND (
                EXISTS(SELECT 1 FROM merchant_media_asset m WHERE m.club_id=f.club_id AND m.media_id=f.media_id
                    AND m.archived_at IS NULL)
                OR EXISTS(SELECT 1 FROM product p WHERE p.club_id=f.club_id AND p.cover_media_id=f.media_id
                    AND p.archived_at IS NULL)
                OR EXISTS(SELECT 1 FROM club_banner b WHERE b.club_id=f.club_id AND b.media_id=f.media_id AND b.ends_at IS NULL)
                OR EXISTS(SELECT 1 FROM merchant_storefront d WHERE d.club_id=f.club_id AND d.price_list_media_id=f.media_id)
                OR EXISTS(SELECT 1 FROM club_membership_level lv WHERE lv.club_id=f.club_id AND lv.icon_media_id=f.media_id)
              ) FOR SHARE
            """,s.club(),id);
    }
    // Keep all catalog/reference editors (including the native app) in the same lock order.
    private Api<?> edit(Object input,java.util.function.Supplier<Object> action) {
        return writes.run(input,()->{
            MerchantMedia.lockEditor(db,s);
            return action.get();
        });
    }
    private void product(long id) {
        db.one("SELECT 1 FROM product WHERE club_id=? AND product_id=? AND archived_at IS NULL FOR UPDATE",s.club(),id);
    }
    @PutMapping("/products")
    Api<?> product(@Valid @RequestBody Product v){
        return edit(v,()->{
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
        return edit(v,()->{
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

    record Addon(@Positive Long addonId,@Positive long productId,@NotBlank @Size(max=64) String name,
                 @Positive @Max(2147483647) long priceCents,@NotNull Boolean active) {}
    @PutMapping("/addons")
    Api<?> addon(@Valid @RequestBody Addon body) {
        return edit(body,()->{
            product(body.productId());
            long id=body.addonId()==null?Db.id():body.addonId();
            if(body.addonId()==null)db.update("""
                INSERT INTO product_addon(club_id,product_id,addon_id,name,price_cents,active) VALUES(?,?,?,?,?,?)
                """,s.club(),body.productId(),id,body.name(),body.priceCents(),body.active());
            else require(db.update("""
                UPDATE product_addon SET name=?,price_cents=?,active=? WHERE club_id=? AND product_id=? AND addon_id=?
                """,body.name(),body.priceCents(),body.active(),s.club(),body.productId(),id)==1,40400);
            db.update("""
                UPDATE sku_admission a JOIN product_sku sk USING(club_id,sku_id) SET a.revoked_at=UTC_TIMESTAMP(3)
                WHERE sk.club_id=? AND sk.product_id=? AND a.revoked_at IS NULL
                """,s.club(),body.productId());
            return Map.of("addonId",id);
        });
    }

    @PutMapping("/banners")
    Api<?> banner(@Valid @RequestBody Banner v){
        return edit(v,()->{
            image(v.mediaId()); product(v.productId());
            long bid=v.bannerId()==null?id():v.bannerId();
            var end=v.active()?null:db.jdbcTime();
            if(v.bannerId()==null)db.update("""
                INSERT INTO club_banner(club_id,banner_id,title,media_id,product_id,sort_order,ends_at) VALUES(?,?,?,?,?,?,?)
                """,s.club(),bid,v.title(),v.mediaId(),v.productId(),v.sortOrder(),end);
            else require(db.update("""
                UPDATE club_banner SET title=?,media_id=?,product_id=?,sort_order=?,ends_at=? WHERE club_id=? AND banner_id=? AND archived_at IS NULL
                """,v.title(),v.mediaId(),v.productId(),v.sortOrder(),end,s.club(),bid)==1,40400);
            return Map.of("bannerId",bid);
        });
    }
    @PutMapping("/announcements")
    Api<?> news(@Valid @RequestBody News v){
        return edit(v,()->{
            long nid=v.announcementId()==null?id():v.announcementId();
            var published=v.published()?db.jdbcTime():null;
            if(v.announcementId()==null)db.update("""
                INSERT INTO club_announcement(club_id,announcement_id,title,summary,body,pinned,published_at) VALUES(?,?,?,?,?,?,?)
                """,s.club(),nid,v.title(),v.summary(),v.body(),v.pinned(),published);
            else require(db.update("""
                UPDATE club_announcement SET title=?,summary=?,body=?,pinned=?,published_at=?,withdrawn_at=?
                WHERE club_id=? AND announcement_id=? AND archived_at IS NULL
                """,v.title(),v.summary(),v.body(),v.pinned(),published,v.published()?null:db.jdbcTime(),s.club(),nid)==1,40400);
            return Map.of("announcementId",nid);
        });
    }

    enum Input { REGION, GAME_ID, TIER, NOTE }
    record Category(@Positive Long categoryId,@NotBlank @Size(max=64) String name,
                    @NotNull @Size(max=4) List<@NotNull Input> orderFields) {}

    @PutMapping("/categories")
    Api<?> category(@Valid @RequestBody Category body) {
        require(body.orderFields().stream().distinct().count()==body.orderFields().size(),40000);
        String fields=body.orderFields().stream().map(x->"\""+x.name()+"\"")
            .collect(java.util.stream.Collectors.joining(",","[","]"));
        return edit(body,()->{
            long cid=body.categoryId()==null?id():body.categoryId();
            if(body.categoryId()==null) db.update("""
                INSERT INTO product_category(club_id,category_id,name,order_fields) VALUES(?,?,?,?)
                """,s.club(),cid,body.name(),fields);
            else {
                db.one("SELECT 1 FROM product_category WHERE club_id=? AND category_id=? AND archived_at IS NULL FOR UPDATE",s.club(),cid);
                db.update("UPDATE product_category SET name=?,order_fields=? WHERE club_id=? AND category_id=?",
                    body.name(),fields,s.club(),cid);
                PlatformCatalogService.revokeCategory(db,s.club(),cid);
            }
            return Map.of("categoryId",cid);
        });
    }

    enum Operation { ON, OFF, CATEGORY, PRICE, COPY, DELETE, NORMAL, CONSULT, PAUSED }
    record Batch(@NotEmpty @Size(max=50) List<@NotNull @Positive Long> productIds,@NotNull Operation operation,
                 @Positive Long categoryId,@Positive @Max(2147483647) Long priceCents) {}

    @PostMapping("/products/batch")
    Api<?> batch(@Valid @RequestBody Batch body) {
        return edit(body,()->{
            var products=new TreeSet<>(body.productIds());
            require(products.size()==body.productIds().size(),40000);
            if("MERCHANT_WEB".equals(s.client()))require(
                (body.operation()==Operation.PRICE)==(body.priceCents()!=null)
                && (body.operation()==Operation.CATEGORY)==(body.categoryId()!=null),40000);
            if(body.operation()==Operation.CATEGORY) db.one("""
                SELECT 1 FROM product_category WHERE club_id=? AND category_id=? AND active=1 FOR SHARE
                """,s.club(),body.categoryId());
            if(body.operation()==Operation.PRICE) require(body.priceCents()!=null,40000);
            var copies=new ArrayList<Long>();
            for(long pid:products) {
                product(pid);
                switch(body.operation()) {
                    case COPY -> copies.add(copyProduct(pid));
                    case ON,OFF -> db.update("UPDATE product SET on_sale=? WHERE club_id=? AND product_id=?",
                        body.operation()==Operation.ON,s.club(),pid);
                    case DELETE -> {
                        db.update("UPDATE product SET on_sale=0,archived_at=UTC_TIMESTAMP(3) WHERE club_id=? AND product_id=?",s.club(),pid);
                        db.update("UPDATE club_banner SET ends_at=UTC_TIMESTAMP(3) WHERE club_id=? AND product_id=?",s.club(),pid);
                    }
                    case CATEGORY -> db.update("UPDATE product SET category_id=? WHERE club_id=? AND product_id=?",
                        body.categoryId(),s.club(),pid);
                    case PRICE -> db.update("UPDATE product_sku SET price_cents=? WHERE club_id=? AND product_id=?",
                        body.priceCents(),s.club(),pid);
                    case NORMAL,CONSULT,PAUSED -> db.update("UPDATE product SET purchase_mode=? WHERE club_id=? AND product_id=?",
                        body.operation().name(),s.club(),pid);
                }
                if(Set.of(Operation.CATEGORY,Operation.PRICE,Operation.DELETE).contains(body.operation()))
                    db.update("""
                        UPDATE sku_admission a JOIN product_sku sk USING(club_id,sku_id) SET a.revoked_at=UTC_TIMESTAMP(3)
                        WHERE sk.club_id=? AND sk.product_id=? AND a.revoked_at IS NULL
                        """,s.club(),pid);
            }
            return Map.of("count",products.size(),"copies",copies);
        });
    }

    // Copies are new drafts. Never copy platform admissions from another SKU.
    private long copyProduct(long pid) {
        long target=id();
        db.update("""
            INSERT INTO product(club_id,product_id,category_id,title,description,game,platform,cover_media_id,on_sale,purchase_mode)
            SELECT club_id,?,category_id,CONCAT(LEFT(title,96),' ·副本'),description,game,platform,cover_media_id,0,purchase_mode
            FROM product WHERE club_id=? AND product_id=?
            """,target,s.club(),pid);
        for(var sku:db.list("SELECT sku_id FROM product_sku WHERE club_id=? AND product_id=? FOR SHARE",s.club(),pid))
            db.update("""
                INSERT INTO product_sku(club_id,product_id,sku_id,name,unit,price_cents,on_sale)
                SELECT club_id,?,?,name,unit,price_cents,on_sale FROM product_sku WHERE club_id=? AND sku_id=?
                """,target,id(),s.club(),sku.get("sku_id"));
        db.update("""
            INSERT INTO product_photo(club_id,product_id,media_id,sort_order)
            SELECT club_id,?,media_id,sort_order FROM product_photo WHERE club_id=? AND product_id=?
            """,target,s.club(),pid);
        db.update("""
            INSERT INTO product_addon(club_id,product_id,addon_id,name,price_cents,active)
            SELECT club_id,?,addon_id,name,price_cents,active FROM product_addon WHERE club_id=? AND product_id=?
            """,target,s.club(),pid);
        return target;
    }

    record Decor(@NotBlank @Size(max=64) String name,@NotBlank @Size(max=100) String hours,
                 @NotNull @Size(max=500) String notice,@Positive Long licenseId,@Positive Long priceListId) {}
    @GetMapping("/storefront") @Access(value=MERCHANT,permission="catalog.read")
    Api<?> storefront() {
        var data=db.one("""
            SELECT t.club_name name,t.notice_text notice,COALESCE(d.hours,'') hours,d.public_license_media_id licenseId,
                d.price_list_media_id priceListId,p.media_url priceListUrl FROM club_tenant t
            LEFT JOIN merchant_storefront d USING(club_id)
            LEFT JOIN media_file p ON p.club_id=t.club_id AND p.media_id=d.price_list_media_id AND p.scope='STORE'
            WHERE t.club_id=?
            """,s.club());
        if("MERCHANT_WEB".equals(s.client())) {
            data.remove("licenseId");
            if(data.get("priceListId")!=null)data.put("priceListUrl","/merchant-api/v1/storefront/price-list");
        }
        return ok(data);
    }
    @PutMapping("/storefront")
    Api<?> storefront(@Valid @RequestBody Decor v) {
        return edit(v,()->{
            boolean web="MERCHANT_WEB".equals(s.client());
            if(web)require(v.licenseId()==null,40000);
            if(v.licenseId()!=null)db.one("""
                SELECT 1 FROM media_file f
                WHERE f.club_id=? AND f.media_id=? AND f.scope='EVIDENCE' AND f.public_path IS NULL
                    AND f.content IS NOT NULL AND f.mime_type IN ('image/png','image/jpeg')
                    AND (f.owner_user_id=? OR EXISTS(SELECT 1 FROM merchant_storefront d
                        WHERE d.club_id=f.club_id AND d.public_license_media_id=f.media_id)) FOR SHARE
                """,s.club(),v.licenseId(),s.user());
            if(v.priceListId()!=null)image(v.priceListId());
            db.update("UPDATE club_tenant SET club_name=?,notice_text=? WHERE club_id=?",v.name(),v.notice(),s.club());
            db.update("""
                INSERT INTO merchant_storefront(club_id,hours,public_license_media_id,price_list_media_id) VALUES(?,?,?,?) AS n
                ON DUPLICATE KEY UPDATE hours=n.hours,public_license_media_id=IF(?,merchant_storefront.public_license_media_id,n.public_license_media_id),
                    price_list_media_id=n.price_list_media_id
                """,s.club(),v.hours(),v.licenseId(),v.priceListId(),web);
            return v;
        });
    }

    private record TierDefault(int levelNo,String levelName,long minPoints,String englishTag,String emblemName,
                               String discountLabel,String monthlyCoupon) {}
    private static final List<TierDefault> DEFAULT_TIERS=List.of(
        new TierDefault(1,"骑士",1,"BRONZE KNIGHT","青铜星盾徽","9.8 折","¥10"),
        new TierDefault(2,"男爵",800,"STERLING BARON","白银双剑徽","9.6 折","¥25"),
        new TierDefault(3,"子爵",2000,"GOLDEN VISCOUNT","流金桂冠徽","9.5 折","¥50"),
        new TierDefault(4,"伯爵",3000,"EMERALD EARL","翡翠金翼盾","9.3 折","¥88"),
        new TierDefault(5,"侯爵",6000,"SAPPHIRE MARQUIS","苍穹蓝钻翼","9.1 折","¥128"),
        new TierDefault(6,"公爵",12000,"AMETHYST DUKE","紫晶星皇冕","8.9 折","¥188"),
        new TierDefault(7,"帝皇",25000,"OBSIDIAN SOVEREIGN","黑金红宝龙冕","8.5 折","¥388")
    );
    record MembershipLevel(@NotBlank @Size(max=32) String levelName,@Min(1) @Max(1000000000L) long minPoints,
                           @NotNull @Size(max=48) String englishTag,@NotNull @Size(max=48) String emblemName,
                           @NotNull @Size(max=24) String discountLabel,@NotNull @Size(max=24) String monthlyCoupon,
                           @Positive Long iconMediaId) {}

    @GetMapping("/membership-levels") @Access(value=MERCHANT,permission="catalog.read")
    Api<?> membershipLevels() {
        var existing=new HashMap<Integer,Map<String,Object>>();
        for(var row:db.list("""
            SELECT l.level_no levelNo,l.level_name levelName,l.min_points minPoints,
                   l.english_tag englishTag,l.emblem_name emblemName,
                   l.discount_label discountLabel,l.monthly_coupon monthlyCoupon,
                   l.icon_media_id iconMediaId,f.media_url iconUrl
              FROM club_membership_level l
              LEFT JOIN media_file f ON f.club_id=l.club_id AND f.media_id=l.icon_media_id AND f.scope='STORE'
             WHERE l.club_id=? AND l.level_no BETWEEN 1 AND 7 ORDER BY l.level_no
            """,s.club())) {
            existing.put((int)num(row,"levelNo"),row);
        }
        boolean web="MERCHANT_WEB".equals(s.client());
        var out=new ArrayList<Map<String,Object>>(7);
        for(var d:DEFAULT_TIERS) {
            var stored=existing.get(d.levelNo());
            var item=new LinkedHashMap<String,Object>();
            item.put("levelNo",d.levelNo());
            item.put("levelName",stored==null?d.levelName():stored.get("levelName"));
            item.put("minPoints",stored==null?d.minPoints():num(stored,"minPoints"));
            item.put("englishTag",stored==null || Objects.toString(stored.get("englishTag"),"").isBlank()?d.englishTag():stored.get("englishTag"));
            item.put("emblemName",stored==null || Objects.toString(stored.get("emblemName"),"").isBlank()?d.emblemName():stored.get("emblemName"));
            item.put("discountLabel",stored==null || Objects.toString(stored.get("discountLabel"),"").isBlank()?d.discountLabel():stored.get("discountLabel"));
            item.put("monthlyCoupon",stored==null || Objects.toString(stored.get("monthlyCoupon"),"").isBlank()?d.monthlyCoupon():stored.get("monthlyCoupon"));
            Object iconId=stored==null?null:stored.get("iconMediaId");
            item.put("iconMediaId",iconId);
            item.put("iconUrl",iconId==null?null:(web?"/merchant-api/v1/membership-levels/"+d.levelNo()+"/icon":stored.get("iconUrl")));
            out.add(item);
        }
        return ok(out);
    }

    @PutMapping("/membership-levels/{levelNo}")
    Api<?> updateMembershipLevel(@PathVariable int levelNo,@Valid @RequestBody MembershipLevel v) {
        require(levelNo>=1 && levelNo<=7,40000);
        return edit(List.of(levelNo,v),()->{
            if(v.iconMediaId()!=null) image(v.iconMediaId());
            require(db.find("""
                SELECT 1 FROM club_membership_level WHERE club_id=? AND min_points=? AND level_no<>? LIMIT 1 FOR SHARE
                """,s.club(),v.minPoints(),levelNo)==null,40900);
            db.update("""
                INSERT INTO club_membership_level
                  (club_id,level_no,level_name,min_points,english_tag,emblem_name,discount_label,monthly_coupon,icon_media_id)
                VALUES(?,?,?,?,?,?,?,?,?)
                ON DUPLICATE KEY UPDATE
                  level_name=VALUES(level_name),min_points=VALUES(min_points),
                  english_tag=VALUES(english_tag),emblem_name=VALUES(emblem_name),
                  discount_label=VALUES(discount_label),monthly_coupon=VALUES(monthly_coupon),
                  icon_media_id=VALUES(icon_media_id)
                """,s.club(),levelNo,v.levelName().strip(),v.minPoints(),v.englishTag().strip(),
                v.emblemName().strip(),v.discountLabel().strip(),v.monthlyCoupon().strip(),v.iconMediaId());
            return Map.of("levelNo",levelNo,"iconMediaId",v.iconMediaId()==null?0L:v.iconMediaId());
        });
    }
}

@RestController
class PublicStorefront {
    private final Session s;
    private final Db db;
    PublicStorefront(Session s,Db db){this.s=s;this.db=db;}
    @GetMapping("/api/v1/club/storefront") @Access(STORE)
    Api<?> storefront(){
        return ok(db.one("""
            SELECT t.club_name name,t.notice_text notice,COALESCE(d.hours,'') hours,
                p.media_url priceListUrl
            FROM club_tenant t LEFT JOIN merchant_storefront d USING(club_id)
            LEFT JOIN media_file p ON p.club_id=t.club_id AND p.media_id=d.price_list_media_id AND p.scope='STORE'
            WHERE t.club_id=? AND t.club_status='ACTIVE'
            """,s.club()));
    }
}
