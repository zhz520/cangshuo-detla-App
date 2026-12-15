package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.stereotype.Service;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** The platform is the actor, the selected shop is the resource. Never create an App or merchant session here. */
@Service
class PlatformCatalogService {
    private final PlatformSession web;
    private final Db db;
    private final PlatformCatalogMedia media;
    private final AccountSecrets secrets;
    PlatformCatalogService(PlatformSession web,Db db,PlatformCatalogMedia media,AccountSecrets secrets) {
        this.web=web; this.db=db; this.media=media; this.secrets=secrets;
    }
    record Command(long club,String kind,Long id,String version,boolean remove,Object value) {}
    enum Client {APP_ANDROID,APP_IOS,APP_HARMONY,H5_WECHAT,H5_BROWSER}
    enum Mode {NORMAL,CONSULT,PAUSED}
    record Sku(@Positive Long id,@NotBlank @Size(max=80) String name,@NotBlank @Size(max=12) String unit,
               @NotNull @Positive @Max(2147483647) Long priceCents,@NotNull Boolean active,
               @NotNull @Size(max=5) List<@NotNull Client> clients) {}
    record Product(@NotBlank @Size(max=100) String title,@NotBlank @Size(max=4000) String description,
                   @NotBlank @Size(max=64) String game,@NotBlank @Size(max=24) String platform,
                   @NotNull @Positive Long categoryId,@NotNull @Positive Long mediaId,@NotNull Integer sortOrder,
                   @NotNull Boolean hot,@NotNull Boolean active,@NotNull Mode mode,@NotNull Boolean serviceReviewed,
                   @NotEmpty @Size(max=100) List<@Valid @NotNull Sku> skus) {}
    record Category(@NotBlank @Size(max=64) String title,@Positive Long parentId,@NotNull Boolean active,
                    @NotNull Integer sortOrder,@NotNull @Size(max=4) List<CatalogAdmin.@NotNull Input> orderFields) {}
    record Banner(@NotBlank @Size(max=80) String title,@NotNull @Positive Long mediaId,@Positive Long productId,
                  @NotNull Boolean active,@NotNull Integer sortOrder) {}
    record News(@NotBlank @Size(max=100) String title,@NotNull @Size(max=256) String summary,
                @NotBlank @Size(max=5000) String body,@Positive Long mediaId,@NotNull Boolean pinned,
                @NotNull Boolean active,@NotNull Integer sortOrder) {}
    record Store(@NotBlank @Size(max=64) String title,@NotNull @Size(max=500) String notice,
                 @NotBlank @Size(max=100) String hours,@Positive Long mediaId) {}
    record Invite(@NotBlank @Size(max=16) String code,@NotBlank @Size(max=64) String title,
                  @NotNull @PositiveOrZero @Max(1000000) Integer maxUses,@NotNull Boolean active) {}

    private static final String SHOPS="""
        FROM club_tenant t WHERE t.club_status='ACTIVE'
          AND ((t.club_id=1 AND t.is_official_demo=1) OR (t.club_id<>1 AND t.is_official_demo=0))
        """;
    void authorize(long club,boolean writing) {
        require(club>0,40000);
        // Previously A3-B.read meant only the official demo. Do not widen existing roles to private tenants.
        if(writing || club!=1) web.requireSuperAdmin();
        require(db.find("SELECT 1 "+SHOPS+" AND t.club_id=?"+(writing?" FOR UPDATE":" FOR SHARE"),club)!=null,40400);
        if(writing)require(db.find("SELECT 1 FROM gov_close_request WHERE club_id=? FOR SHARE",club)==null,40906);
    }
    private static final int SIZE=30;
    private static Object result(long club,int page,List<Map<String,Object>> rows) {
        return Map.of("clubId",club,"page",page,"more",rows.size()>SIZE,"items",rows.stream().limit(SIZE).toList());
    }
    Object clubs(int page) {
        boolean all=web.isSuperAdmin();
        return result(0,page,db.list("SELECT t.club_id id,t.club_name title,t.is_official_demo official "+SHOPS+
            " AND (? OR t.club_id=1) ORDER BY t.is_official_demo DESC,t.club_id LIMIT 31 OFFSET ?",all,StoreController.offset(page,SIZE)));
    }
    Object page(long club,String kind,int page) {
        if("assets".equals(kind))web.requireSuperAdmin();
        String sql=switch(kind) {
            case "products" -> """
                SELECT p.product_id id,p.title,p.on_sale active,p.sort_order sortOrder,p.is_hot hot,p.game,
                    EXISTS(SELECT 1 FROM product_sku k JOIN sku_admission a USING(club_id,sku_id)
                      JOIN product_category c ON c.club_id=k.club_id AND c.active=1
                      WHERE c.category_id=p.category_id AND k.club_id=p.club_id AND k.product_id=p.product_id AND k.on_sale=1 AND p.on_sale=1
                        AND a.client_type='APP_ANDROID' AND a.approved_at<=UTC_TIMESTAMP(3) AND a.revoked_at IS NULL) android
                FROM product p WHERE p.club_id=? AND p.archived_at IS NULL ORDER BY p.sort_order,p.product_id
                """;
            case "categories" -> """
                SELECT c.category_id id,c.name title,c.parent_id parentId,r.name parentTitle,c.sort_order sortOrder,c.active
                FROM product_category c LEFT JOIN product_category r ON r.club_id=c.club_id AND r.category_id=c.parent_id
                WHERE c.club_id=? AND c.archived_at IS NULL
                ORDER BY COALESCE(r.sort_order,c.sort_order),COALESCE(c.parent_id,c.category_id),c.parent_id IS NOT NULL,c.sort_order,c.category_id
                """;
            case "banners" -> """
                SELECT banner_id id,title,sort_order sortOrder,media_id mediaId,
                   (starts_at<=UTC_TIMESTAMP(3) AND (ends_at IS NULL OR ends_at>UTC_TIMESTAMP(3))) active
                FROM club_banner WHERE club_id=? AND archived_at IS NULL ORDER BY sort_order,banner_id
                """;
            case "news" -> """
                SELECT announcement_id id,title,sort_order sortOrder,pinned,
                   (published_at IS NOT NULL AND published_at<=UTC_TIMESTAMP(3)
                    AND (withdrawn_at IS NULL OR withdrawn_at>UTC_TIMESTAMP(3))) active
                FROM club_announcement WHERE club_id=? AND archived_at IS NULL
                ORDER BY pinned DESC,sort_order,published_at DESC,announcement_id DESC
                """;
            case "assets" -> """
                SELECT f.media_id id,COALESCE(f.platform_label,NULLIF((SELECT label FROM merchant_media_asset m
                    WHERE m.club_id=f.club_id AND m.media_id=f.media_id),''),'店铺图片') title,
                    f.mime_type mime,f.bytes_count byteCount,f.platform_actor IS NOT NULL platformOwned
                """+PlatformCatalogMedia.ELIGIBLE+" ORDER BY f.created_at DESC,f.media_id DESC";
            case "invites" -> """
                SELECT code_id id,channel_label title,invite_code_display code,status active,joined_count joined,max_uses maxUses,
                    (expires_at IS NOT NULL AND expires_at<=UTC_TIMESTAMP(3)) expired
                FROM club_invite_code WHERE club_id=? AND target_role='CUSTOMER' AND club_id<>1 ORDER BY code_id DESC
                """;
            default -> throw fail(40400);
        };
        return result(club,page,db.list(sql+" LIMIT 31 OFFSET ?",club,StoreController.offset(page,SIZE)));
    }

    Map<String,Object> detail(long club,String kind,long id) {
        String sql=switch(kind) {
            case "products" -> """
                SELECT product_id id,category_id categoryId,title,description,game,platform,cover_media_id mediaId,
                   sort_order sortOrder,is_hot hot,on_sale active,purchase_mode mode
                FROM product WHERE club_id=? AND product_id=? AND archived_at IS NULL
                """;
            case "categories" -> """
                SELECT category_id id,name title,parent_id parentId,sort_order sortOrder,active,order_fields orderFields
                FROM product_category WHERE club_id=? AND category_id=? AND archived_at IS NULL
                """;
            case "banners" -> """
                SELECT banner_id id,title,media_id mediaId,product_id productId,sort_order sortOrder,
                    (starts_at<=UTC_TIMESTAMP(3) AND (ends_at IS NULL OR ends_at>UTC_TIMESTAMP(3))) active,
                    starts_at startsAt,ends_at endsAt
                FROM club_banner WHERE club_id=? AND banner_id=? AND archived_at IS NULL
                """;
            case "news" -> """
                SELECT announcement_id id,title,summary,body,pinned,cover_id mediaId,sort_order sortOrder,
                   (published_at IS NOT NULL AND published_at<=UTC_TIMESTAMP(3) AND (withdrawn_at IS NULL OR withdrawn_at>UTC_TIMESTAMP(3))) active,
                   published_at publishedAt,withdrawn_at withdrawnAt
                FROM club_announcement WHERE club_id=? AND announcement_id=? AND archived_at IS NULL
                """;
            case "invites" -> """
                SELECT code_id id,invite_code_display code,channel_label title,max_uses maxUses,joined_count joined,status active,
                    (expires_at IS NOT NULL AND expires_at<=UTC_TIMESTAMP(3)) expired
                FROM club_invite_code WHERE club_id=? AND code_id=? AND target_role='CUSTOMER' AND club_id<>1
                """;
            case "storefront" -> """
                SELECT t.club_id id,t.club_name title,t.notice_text notice,COALESCE(s.hours,'') hours,
                    s.price_list_media_id mediaId,t.company_name subject,COALESCE(d.revision,0) revision,
                    d.watermarked_jpeg IS NOT NULL hasImage,
                """+"("+LicenseDisclosure.VISIBLE+") published,LOWER(SHA2(CONCAT(HEX("+LicenseDisclosure.SUBJECT+"),':',t.owner_user_id),256)) subjectVersion "+
                """
                FROM club_tenant t LEFT JOIN merchant_storefront s USING(club_id)
                LEFT JOIN club_license_disclosure d USING(club_id) WHERE t.club_id=? AND t.club_id=?
                """;
            default -> throw fail(40400);
        };
        var row=db.one(sql,club,id);
        row.put("clubId",club);
        if(kind.equals("storefront"))row.put("verificationReady",secrets.configured());
        if(kind.equals("products")) {
            var skus=db.list("""
                SELECT k.sku_id id,k.name,k.unit,k.price_cents priceCents,k.on_sale active,
                  COALESCE((SELECT GROUP_CONCAT(a.client_type ORDER BY a.client_type)
                    FROM sku_admission a WHERE a.club_id=k.club_id AND a.sku_id=k.sku_id
                      AND a.approved_at<=UTC_TIMESTAMP(3) AND a.revoked_at IS NULL),'') clients
                FROM product_sku k WHERE k.club_id=? AND k.product_id=? ORDER BY k.sku_id
                """,club,id);
            for(var sku:skus) sku.put("clients",sku.get("clients").toString().isEmpty()?List.of():List.of(sku.get("clients").toString().split(",")));
            row.put("skus",skus);
            row.put("addons",db.list("""
                SELECT addon_id id,name,price_cents priceCents FROM product_addon
                WHERE club_id=? AND product_id=? AND active=1 ORDER BY addon_id
                """,club,id));
            row.put("photos",db.list("""
                SELECT media_id id FROM product_photo WHERE club_id=? AND product_id=? ORDER BY sort_order,media_id
                """,club,id));
            row.put("category",db.one("""
                SELECT c.name,c.active,c.order_fields orderFields,p.name parentTitle
                FROM product_category c LEFT JOIN product_category p ON c.club_id=p.club_id AND c.parent_id=p.category_id
                WHERE c.club_id=? AND c.category_id=?
                """,club,row.get("categoryId")));
        }
        row.put("version",GovernanceKeys.sha(web.encode(List.of(kind,row))));
        row.remove("subjectVersion");
        return row;
    }
    void checkVersion(long club,String kind,long id,String expected) {
        require(Objects.equals(detail(club,kind,id).get("version"),expected),40907);
    }
    Object apply(Command cmd) {
        long club=cmd.club(),id=cmd.id()==null?id():cmd.id();
        if(cmd.id()!=null)checkVersion(club,cmd.kind(),id,cmd.version());
        if(cmd.remove()) retire(club,cmd.kind(),id);
        else switch(cmd.value()) {
            case Product p -> product(club,id,cmd.id()==null,p);
            case Category c -> category(club,id,cmd.id()==null,c);
            case News n -> news(club,id,cmd.id()==null,n);
            case Banner b -> banner(club,id,cmd.id()==null,b);
            case Store t -> store(club,t);
            case Invite i -> invite(club,id,cmd.id()==null,i);
            default -> throw fail(40000);
        }
        return Map.of("clubId",club,"id",id,"removed",cmd.remove());
    }

    private void retire(long club,String kind,long id) {
        switch(kind) {
            case "products" -> {
                db.update("UPDATE product SET on_sale=0,archived_at=UTC_TIMESTAMP(3) WHERE club_id=? AND product_id=?",club,id);
                db.update("UPDATE club_banner SET ends_at=UTC_TIMESTAMP(3) WHERE club_id=? AND product_id=? AND archived_at IS NULL",club,id);
                db.update("UPDATE club_announcement SET cta=NULL,cta_product_id=NULL WHERE club_id=? AND cta_product_id=?",club,id);
                revokeProduct(club,id);
            }
            case "categories" -> {
                require(db.find("SELECT 1 FROM product_category WHERE club_id=? AND parent_id=? AND archived_at IS NULL LIMIT 1",club,id)==null
                    && db.find("SELECT 1 FROM product WHERE club_id=? AND category_id=? AND archived_at IS NULL LIMIT 1",club,id)==null,40906);
                db.update("UPDATE product_category SET active=0,archived_at=UTC_TIMESTAMP(3) WHERE club_id=? AND category_id=?",club,id);
            }
            case "banners" -> db.update("""
                UPDATE club_banner SET ends_at=UTC_TIMESTAMP(3),archived_at=UTC_TIMESTAMP(3)
                WHERE club_id=? AND banner_id=?
                """,club,id);
            case "news" -> db.update("""
                UPDATE club_announcement SET withdrawn_at=UTC_TIMESTAMP(3),archived_at=UTC_TIMESTAMP(3)
                WHERE club_id=? AND announcement_id=?
                """,club,id);
            case "invites" -> db.update("UPDATE club_invite_code SET status=0 WHERE club_id=? AND code_id=? AND target_role='CUSTOMER'",club,id);
            default -> throw fail(40000);
        }
    }
    static void revokeCategory(Db db,long club,long id) {
        db.update("""
            UPDATE sku_admission a JOIN product_sku sk USING(club_id,sku_id)
            JOIN product p USING(club_id,product_id) JOIN product_category c USING(club_id,category_id)
            SET a.revoked_at=UTC_TIMESTAMP(3) WHERE a.club_id=? AND (c.category_id=? OR c.parent_id=?) AND a.revoked_at IS NULL
            """,club,id,id);
    }
    private void revokeProduct(long club,long id) {
        db.update("""
            UPDATE sku_admission a JOIN product_sku sk USING(club_id,sku_id)
            SET a.revoked_at=UTC_TIMESTAMP(3) WHERE a.club_id=? AND sk.product_id=? AND a.revoked_at IS NULL
            """,club,id);
    }
    private void product(long club,long pid,boolean creating,Product p) {
        media.image(club,p.mediaId());
        db.one("""
            SELECT 1 FROM product_category c LEFT JOIN product_category r ON c.club_id=r.club_id AND c.parent_id=r.category_id
            WHERE c.club_id=? AND c.category_id=? AND c.archived_at IS NULL
              AND (?=0 OR (c.active=1 AND (c.parent_id IS NULL OR r.active=1))) FOR SHARE
            """,club,p.categoryId(),p.active());
        var old=new HashSet<Long>();
        if(!creating)for(var k:db.list("SELECT sku_id FROM product_sku WHERE club_id=? AND product_id=? FOR UPDATE",club,pid))
            old.add(num(k,"sku_id"));
        boolean approved=false;
        for(var k:p.skus()) {
            if(k.id()!=null)require(old.remove(k.id()),40400);
            require(k.clients().stream().distinct().count()==k.clients().size(),40000);
            if(!k.clients().isEmpty()) {
                require(k.active() && p.active() && p.serviceReviewed(),40000);
                approved=true;
            }
            if(k.active() && p.active())require(!k.clients().isEmpty(),40000);
        }
        // Existing SKU ids must all be accounted for; retire by taking off shelf, never repurpose an order FK.
        require(old.isEmpty() && p.active()==approved,40000);
        if(creating)db.update("""
            INSERT INTO product(club_id,product_id,category_id,title,description,game,platform,cover_media_id,
                 sort_order,is_hot,on_sale,purchase_mode) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
            """,club,pid,p.categoryId(),p.title(),p.description(),p.game(),p.platform(),p.mediaId(),
            p.sortOrder(),p.hot(),p.active(),p.mode().name());
        else {
            db.update("""
                UPDATE product SET category_id=?,title=?,description=?,game=?,platform=?,cover_media_id=?,
                    sort_order=?,is_hot=?,on_sale=?,purchase_mode=? WHERE club_id=? AND product_id=? AND archived_at IS NULL
                """,p.categoryId(),p.title(),p.description(),p.game(),p.platform(),p.mediaId(),
                p.sortOrder(),p.hot(),p.active(),p.mode().name(),club,pid);
            revokeProduct(club,pid);
        }
        for(var k:p.skus()) {
            long sid=k.id()==null?id():k.id();
            if(k.id()==null)db.update("""
                INSERT INTO product_sku(club_id,product_id,sku_id,name,unit,price_cents,on_sale) VALUES(?,?,?,?,?,?,?)
                """,club,pid,sid,k.name(),k.unit(),k.priceCents(),k.active());
            else db.update("""
                UPDATE product_sku SET name=?,unit=?,price_cents=?,on_sale=? WHERE club_id=? AND product_id=? AND sku_id=?
                """,k.name(),k.unit(),k.priceCents(),k.active(),club,pid,sid);
            for(Client client:k.clients())db.update("""
                INSERT INTO sku_admission(club_id,sku_id,client_type,approved_at)
                    VALUES(?,?,?,UTC_TIMESTAMP(3)) AS n
                ON DUPLICATE KEY UPDATE approved_at=n.approved_at,revoked_at=NULL
                """,club,sid,client.name());
        }
    }
    private void category(long club,long id,boolean creating,Category c) {
        require(c.orderFields().stream().distinct().count()==c.orderFields().size(),40000);
        if(c.parentId()!=null) {
            require(c.parentId()!=id && db.find("""
                SELECT 1 FROM product_category WHERE club_id=? AND category_id=? AND parent_id IS NULL
                    AND archived_at IS NULL AND (?=0 OR active=1) FOR SHARE
                """,club,c.parentId(),c.active())!=null,40907);
            require(db.find("SELECT 1 FROM product_category WHERE club_id=? AND parent_id=? AND archived_at IS NULL LIMIT 1",club,id)==null,40906);
        }
        String fields=web.encode(c.orderFields());
        if(creating)db.update("""
            INSERT INTO product_category(club_id,category_id,name,parent_id,sort_order,active,order_fields)
            VALUES(?,?,?,?,?,?,?)
            """,club,id,c.title(),c.parentId(),c.sortOrder(),c.active(),fields);
        else {
            var current=db.one("""
                SELECT 1 AS found,NOT(BINARY name=? AND parent_id<=>? AND COALESCE(order_fields,JSON_ARRAY())=CAST(? AS JSON)) changed
                FROM product_category WHERE club_id=? AND category_id=? FOR UPDATE
                """,c.title(),c.parentId(),fields,club,id);
            if(flag(current,"changed"))revokeCategory(db,club,id);
            db.update("""
                UPDATE product_category SET name=?,parent_id=?,sort_order=?,active=?,order_fields=?
                WHERE club_id=? AND category_id=?
                """,c.title(),c.parentId(),c.sortOrder(),c.active(),fields,club,id);
            if(!c.active())db.update("UPDATE product_category SET active=0 WHERE club_id=? AND parent_id=?",club,id);
        }
    }
    private void banner(long club,long id,boolean creating,Banner b) {
        media.image(club,b.mediaId());
        if(b.productId()!=null) {
            db.one("SELECT 1 FROM product WHERE club_id=? AND product_id=? AND archived_at IS NULL FOR SHARE",club,b.productId());
            if(b.active())require(db.find("SELECT 1 "+StoreController.ADMITTED+" AND p.product_id=? LIMIT 1 FOR SHARE",
                club,"APP_ANDROID",b.productId())!=null,40907);
        }
        var end=b.active()?null:db.jdbcTime();
        if(creating)db.update("""
            INSERT INTO club_banner(club_id,banner_id,title,media_id,product_id,sort_order,ends_at)
            VALUES(?,?,?,?,?,?,?)
            """,club,id,b.title(),b.mediaId(),b.productId(),b.sortOrder(),end);
        else db.update("""
            UPDATE club_banner SET title=?,media_id=?,product_id=?,sort_order=?,starts_at=UTC_TIMESTAMP(3),ends_at=?
            WHERE club_id=? AND banner_id=? AND archived_at IS NULL
            """,b.title(),b.mediaId(),b.productId(),b.sortOrder(),end,club,id);
    }
    private void news(long club,long id,boolean creating,News n) {
        if(n.mediaId()!=null)media.image(club,n.mediaId());
        var now=db.jdbcTime();
        if(creating)db.update("""
            INSERT INTO club_announcement(club_id,announcement_id,title,summary,body,pinned,cover_id,sort_order,published_at)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,club,id,n.title(),n.summary(),n.body(),n.pinned(),n.mediaId(),n.sortOrder(),n.active()?now:null);
        else db.update("""
            UPDATE club_announcement SET title=?,summary=?,body=?,pinned=?,cover_id=?,sort_order=?,
                published_at=IF(?,IF(withdrawn_at IS NULL AND published_at<=UTC_TIMESTAMP(3),published_at,?),published_at),
                withdrawn_at=? WHERE club_id=? AND announcement_id=? AND archived_at IS NULL
            """,n.title(),n.summary(),n.body(),n.pinned(),n.mediaId(),n.sortOrder(),n.active(),now,n.active()?null:now,club,id);
    }
    private void store(long club,Store t) {
        if(t.mediaId()!=null)media.image(club,t.mediaId());
        db.update("UPDATE club_tenant SET club_name=?,notice_text=? WHERE club_id=?",t.title(),t.notice(),club);
        db.update("""
            INSERT INTO merchant_storefront(club_id,hours,price_list_media_id) VALUES(?,?,?) AS n
            ON DUPLICATE KEY UPDATE hours=n.hours,price_list_media_id=n.price_list_media_id
            """,club,t.hours(),t.mediaId());
    }
    private void invite(long club,long id,boolean creating,Invite i) {
        require(club!=1,40302);
        String norm=new IdentityController.Invite(i.code()).code();
        require(i.code().matches("[\\p{IsHan}a-zA-Z0-9]{2,16}"),40000);
        if(creating)db.update("""
            INSERT INTO club_invite_code(code_id,club_id,invite_code_display,invite_code_norm,target_role,
                channel_label,max_uses,status,platform_actor) VALUES(?,?,?,?,'CUSTOMER',?,?,?,?)
            """,id,club,i.code(),norm,i.title(),i.maxUses(),i.active(),web.actor());
        else {
            var before=db.one("""
                SELECT invite_code_norm,joined_count,expires_at IS NOT NULL AND expires_at<=UTC_TIMESTAMP(3) expired
                FROM club_invite_code WHERE club_id=? AND code_id=? AND target_role='CUSTOMER' FOR UPDATE
                """,club,id);
            // Never reassign a previously distributed code: old links must not resolve to another shop.
            require(norm.equals(before.get("invite_code_norm"))
                && (i.maxUses()==0 || i.maxUses()>=num(before,"joined_count"))
                && (!i.active() || !flag(before,"expired")),40907);
            db.update("""
                UPDATE club_invite_code SET channel_label=?,max_uses=?,status=?
                WHERE club_id=? AND code_id=? AND target_role='CUSTOMER'
                """,i.title(),i.maxUses(),i.active(),club,id);
        }
    }
}
