package cn.cangshuo.delta;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/**
 * Commercial Platform Console Operations APIs:
 * User detail, Clubs direct CRUD + invites, Cross-club Products & Categories CRUD,
 * Cross-club Talents CRUD, Customer Service Staff & Mode-Aware Desk,
 * Order Detail + Safe Notes, and DB-driven App Operations Config (Banners / 5 Shortcuts / Notices / Entry Mode).
 */
@RestController
@RequestMapping("/platform-api/v1/ops/manage")
class PlatformOpsManageController {
    private static final String ID_RE="[1-9][0-9]{0,18}";
    private final PlatformSession web;
    private final Db db;
    private final AccountSecrets secrets;
    private final PlatformCatalogMedia media;

    PlatformOpsManageController(PlatformSession web,Db db,AccountSecrets secrets,PlatformCatalogMedia media) {
        this.web=web;this.db=db;this.secrets=secrets;this.media=media;
    }

    private static long pid(String raw) {
        require(raw!=null && raw.matches(ID_RE),40000);
        try { return Long.parseLong(raw); } catch(NumberFormatException e) { throw fail(40000); }
    }

    private static final String SCOPE_ID="0|"+ID_RE;
    static final class WholeCents extends JsonDeserializer<Long> {
        @Override public Long deserialize(JsonParser p,DeserializationContext context) throws IOException {
            if(p.hasToken(JsonToken.VALUE_NUMBER_INT))return p.getLongValue();
            if(p.hasToken(JsonToken.VALUE_STRING) && p.getText().matches(SCOPE_ID))return scope(p.getText());
            return context.reportInputMismatch(Long.class,"integer cents required");
        }
    }
    static final class WholeBps extends JsonDeserializer<Integer> {
        @Override public Integer deserialize(JsonParser p,DeserializationContext context) throws IOException {
            if(p.hasToken(JsonToken.VALUE_NUMBER_INT))return p.getIntValue();
            return context.reportInputMismatch(Integer.class,"integer bps required");
        }
    }
    private static long scope(String raw) {return "0".equals(raw)?0:pid(raw);}

    private void managedBannerImage(long cid,String url) {
        var publicImage=java.util.regex.Pattern.compile("/media/public/([0-9a-f]{64}\\.(?:jpg|png))").matcher(url);
        if(cid<=1 && publicImage.matches()){
            require(db.find("SELECT 1 "+PlatformCatalogMedia.ELIGIBLE+
                " AND f.public_path=? AND f.mime_type IN ('image/jpeg','image/png') LIMIT 1 FOR SHARE",1L,publicImage.group(1))!=null,40400);
            return;
        }
        var localImage=java.util.regex.Pattern.compile("/api/v1/club/media/("+ID_RE+")/("+ID_RE+")").matcher(url);
        require(cid>0 && localImage.matches() && pid(localImage.group(1))==cid,40000);
        media.image(cid,pid(localImage.group(2)));
    }

    private void referenceProduct(long cid,String target) {
        require(cid>0,40000);
        require(db.find("""
            SELECT 1 FROM product WHERE club_id=? AND product_id=? AND on_sale=1 AND archived_at IS NULL FOR SHARE
            """,cid,pid(target))!=null,40400);
    }

    private void referenceNotice(long cid,String target) {
        require(db.find("""
            SELECT 1 FROM plat_global_notice WHERE club_id=? AND notice_id=? AND enabled=1 FOR SHARE
            """,cid,pid(target))!=null,40400);
    }

    private void activeTenant(long cid) {
        require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' FOR SHARE",cid)!=null,40400);
    }

    private void joined(long cid,long uid) {
        require(db.find("""
            SELECT 1 FROM club_member_binding WHERE club_id=? AND user_id=? AND member_status='JOINED' FOR SHARE
            """,cid,uid)!=null,40302);
    }

    private long resolveUser(String account) {
        require(account!=null && !account.isBlank(),40000);
        String term=account.strip();
        Map<String,Object> u=null;
        if(term.matches("1[3-9][0-9]{9}")) {
            require(secrets.configured(),50300);
            u=db.find("SELECT user_id FROM usr_account WHERE phone_hash=? AND account_status='ACTIVE' FOR SHARE",secrets.phoneHash(term));
        } else if(term.matches("[0-9]{7,8}")) {
            u=db.find("SELECT user_id FROM usr_account WHERE boss_short_id=? AND account_status='ACTIVE' FOR SHARE",term);
        } else if(term.matches(ID_RE)) {
            u=db.find("SELECT user_id FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR SHARE",pid(term));
        } else {
            throw fail(40000);
        }
        require(u!=null,40400);
        return num(u,"user_id");
    }

    // ==================== 1. User Detail ====================

    @GetMapping("/users/detail") @PlatformAccess("A1.read")
    Api<?> userDetail(@RequestParam String userId) {
        long uid=pid(userId);
        return web.read("manage.users.detail."+uid,()->{
            var u=db.find("""
                SELECT user_id userId,boss_short_id shortId,account_status status,age_status ageStatus,
                       phone_cipher phoneCipher,phone_hash phoneHash,last_active_club_id lastClubId,
                       COALESCE(catalog_note,'') note,DATE_FORMAT(created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                  FROM usr_account WHERE user_id=?
                """,uid);
            require(u!=null,40400);
            var out=new LinkedHashMap<String,Object>();
            out.put("userId",num(u,"userId"));
            out.put("shortId",u.get("shortId").toString());
            out.put("phone",secrets.maskedPhone(
                u.get("phoneCipher")==null?null:u.get("phoneCipher").toString(),
                u.get("phoneHash")==null?null:u.get("phoneHash").toString()));
            out.put("status",u.get("status").toString());
            out.put("ageStatus",u.get("ageStatus").toString());
            out.put("lastClubId",num(u,"lastClubId"));
            out.put("note",u.get("note").toString());
            out.put("createdAt",u.get("createdAt").toString());
            out.put("clubs",db.list("""
                SELECT b.club_id clubId,t.club_name clubName,b.club_nickname nickname,b.member_status status,
                       b.wealth_level wealthLevel,b.glory_points gloryPoints,
                       DATE_FORMAT(b.joined_at,'%Y-%m-%dT%H:%i:%sZ') joinedAt
                  FROM club_member_binding b JOIN club_tenant t USING(club_id)
                 WHERE b.user_id=? ORDER BY b.joined_at DESC LIMIT 30
                """,uid));
            out.put("staffRoles",db.list("""
                SELECT s.staff_id staffId,s.club_id clubId,t.club_name clubName,s.staff_name staffName,
                       s.staff_status staffStatus,s.work_duty_status dutyStatus,s.is_super_manager isSuperManager
                  FROM club_staff s JOIN club_tenant t USING(club_id)
                 WHERE s.user_id=? ORDER BY s.club_id
                """,uid));
            out.put("talents",db.list("""
                SELECT p.player_profile_id playerId,p.club_id clubId,t.club_name clubName,p.stage_nickname stageNickname,
                       p.game,p.audit_status auditStatus,p.work_duty_status dutyStatus,p.price_cents priceCents
                  FROM club_player_profile p JOIN club_tenant t USING(club_id)
                 WHERE p.user_id=? ORDER BY p.club_id
                """,uid));
            out.put("sessions",db.list("""
                SELECT session_id sessionId,client_type clientType,device_label deviceLabel,login_method loginMethod,
                       DATE_FORMAT(login_at,'%Y-%m-%dT%H:%i:%sZ') loginAt,
                       DATE_FORMAT(expires_at,'%Y-%m-%dT%H:%i:%sZ') expiresAt
                  FROM usr_login_session
                 WHERE user_id=? AND revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3)
                 ORDER BY login_at DESC LIMIT 20
                """,uid));
            out.put("realOrderCount",db.number("SELECT COUNT(*) FROM trd_order WHERE customer_user_id=?",uid));
            out.put("demoOrderCount",db.number("SELECT COUNT(*) FROM demo_order WHERE buyer=?",uid));
            return out;
        });
    }

    // ==================== 2. Clubs Direct CRUD & Invites ====================

    @GetMapping("/clubs") @PlatformAccess("A3.read")
    Api<?> clubs(@RequestParam(defaultValue="") String q,
                 @RequestParam(defaultValue="") String status,
                 @RequestParam(defaultValue="1") int page,
                 @RequestParam(defaultValue="20") int size) {
        require(page>=1 && page<=100000 && size>=1 && size<=100 && q.length()<=64,40000);
        require(status.isEmpty() || Set.of("ACTIVE","INACTIVE","FROZEN","PENDING_AUDIT","CLOSED").contains(status),40000);
        return web.read("manage.clubs",()->{
            var where=new StringBuilder(" WHERE 1=1");
            var args=new ArrayList<Object>();
            if(!q.isBlank()) {
                String term=q.strip();
                where.append(" AND (t.club_name LIKE ? OR t.club_code LIKE ? OR CAST(t.club_id AS CHAR)=?)");
                args.add("%"+term+"%");args.add("%"+term+"%");args.add(term);
            }
            if(!status.isEmpty()) { where.append(" AND t.club_status=?"); args.add(status); }
            long total=db.number("SELECT COUNT(*) FROM club_tenant t"+where,args.toArray());
            var listArgs=new ArrayList<Object>(args);
            listArgs.add(size+1);listArgs.add((page-1)*size);
            var rows=db.list("""
                SELECT t.club_id clubId,t.club_code clubCode,t.club_name clubName,t.club_status status,
                       t.is_official_demo officialDemo,t.wechat_pay_enabled paymentEnabled,
                       t.company_name companyName,t.notice_text noticeText,COALESCE(t.profile_text,'') profileText,
                       COALESCE(ms.hours,'') hours,t.custom_fee_rate_bps customFeeRateBps,
                       t.cs_lock_cooldown_minutes csLockCooldownMinutes,t.cs_max_active_locks csMaxActiveLocks,
                       u.boss_short_id ownerShortId,
                       (SELECT COUNT(*) FROM club_member_binding m WHERE m.club_id=t.club_id AND m.member_status='JOINED') memberCount,
                       (SELECT COUNT(*) FROM club_staff s WHERE s.club_id=t.club_id AND s.staff_status='ACTIVE') staffCount,
                       (SELECT COUNT(*) FROM product p WHERE p.club_id=t.club_id AND p.archived_at IS NULL) productCount,
                       IF(t.is_official_demo=1,
                          (SELECT COUNT(*) FROM demo_talent dt WHERE dt.club_id=1 AND dt.catalog_state<>'ARCHIVED'),
                          (SELECT COUNT(*) FROM club_player_profile pp WHERE pp.club_id=t.club_id)) talentCount,
                       IF(t.is_official_demo=1,
                          (SELECT COUNT(*) FROM demo_order do2 WHERE do2.club_id=1),
                          (SELECT COUNT(*) FROM trd_order o WHERE o.club_id=t.club_id)) orderCount,
                       DATE_FORMAT(t.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                  FROM club_tenant t
                  JOIN usr_account u ON u.user_id=t.owner_user_id
                  LEFT JOIN merchant_storefront ms ON ms.club_id=t.club_id
                """+where+" ORDER BY t.is_official_demo DESC,t.club_id DESC LIMIT ? OFFSET ?",listArgs.toArray());
            boolean hasMore=rows.size()>size;
            if(hasMore) rows.removeLast();
            return Map.of("items",rows,"total",total,"page",page,"hasMore",hasMore);
        });
    }

    record ClubCreate(@NotBlank @Size(max=64) String clubName,
                      @NotBlank @Size(max=32) String ownerAccount,
                      @Size(max=128) String companyName,
                      @Size(max=500) String noticeText,
                      @Size(max=500) String profileText,
                      @Size(max=64) String hours,
                      @Size(max=16) String inviteCode) {}

    @PostMapping("/clubs/create") @PlatformAccess("A3.write")
    Api<?> createClub(@Valid @RequestBody ClubCreate req) {
        // A2 verifies identity, license, delegation and contracts before creating the tenant
        // and establishing owner authority. No direct creation of an active or fake-licensed shop.
        web.requireSuperAdmin();
        throw fail(50300);
    }

    record ClubDelete(@NotBlank @Pattern(regexp=ID_RE) String clubId) {}
    @PostMapping("/clubs/delete") @PlatformAccess("A3.write")
    Api<?> deleteClub(@Valid @RequestBody ClubDelete req) {
        long cid=pid(req.clubId());
        require(cid>1,40302);
        // Terminal close can only come from the existing owner consent and independent runoff flow.
        web.requireSuperAdmin();
        throw fail(40906);
    }

    @GetMapping("/clubs/invites") @PlatformAccess("A3.read")
    Api<?> clubInvites(@RequestParam String clubId) {
        long cid=pid(clubId);
        return web.read("manage.clubs.invites."+cid,()->Map.of("items",db.list("""
            SELECT code_id codeId,club_id clubId,invite_code_display inviteCode,target_role targetRole,
                   channel_label channelLabel,joined_count joinedCount,max_uses maxUses,
                   IF(status=1,'ACTIVE','DISABLED') status,
                   DATE_FORMAT(created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
              FROM club_invite_code WHERE club_id=? ORDER BY created_at DESC LIMIT 50
            """,cid)));
    }

    record InviteSave(@NotBlank @Pattern(regexp=ID_RE) String clubId,
                      @NotBlank @Size(min=2,max=16) String inviteCode,
                      @Size(max=32) String channelLabel,
                      @Min(0) @Max(1000000) Integer maxUses) {}
    @PostMapping("/clubs/invites/save") @PlatformAccess("A3.write")
    Api<?> saveInvite(@Valid @RequestBody InviteSave req) {
        long cid=pid(req.clubId());
        require(cid>1,40302);
        String raw=req.inviteCode().strip();
        String norm=new IdentityController.Invite(raw).code();
        String label=req.channelLabel()==null || req.channelLabel().isBlank()?"平台创建":req.channelLabel().strip();
        return web.superAdminWrite("manage.clubs.invites."+cid,req,()->{
            require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0 AND club_status<>'CLOSED' FOR SHARE",cid)!=null,40400);
            require(db.find("SELECT 1 FROM club_invite_code WHERE invite_code_norm=? FOR SHARE",norm)==null,40907);
            long codeId=id();
            db.update("""
                INSERT INTO club_invite_code(code_id,club_id,invite_code_display,invite_code_norm,target_role,channel_label,max_uses,status,platform_actor)
                VALUES(?,?,?,?,'CUSTOMER',?,?,1,?)
                """,codeId,cid,raw,norm,label,req.maxUses()==null?0:req.maxUses(),web.actor());
            return Map.of("codeId",codeId,"inviteCode",raw);
        });
    }

    record InviteDelete(@NotBlank @Pattern(regexp=ID_RE) String clubId,@NotBlank @Pattern(regexp=ID_RE) String codeId) {}
    @PostMapping("/clubs/invites/delete") @PlatformAccess("A3.write")
    Api<?> deleteInvite(@Valid @RequestBody InviteDelete req) {
        long cid=pid(req.clubId()),codeId=pid(req.codeId());
        return web.superAdminWrite("manage.clubs.invites.del."+codeId,req,()->{
            int n=db.update("UPDATE club_invite_code SET status=0 WHERE club_id=? AND code_id=?",cid,codeId);
            return Map.of("affected",n);
        });
    }

    // ==================== 3. Cross-Club Products & Categories CRUD ====================

    @GetMapping("/categories") @PlatformAccess("A1.read")
    Api<?> categories(@RequestParam(defaultValue="0") long clubId) {
        require(clubId>=0,40000);
        return web.read("manage.categories",()->{
            var args=new ArrayList<Object>();
            String where=" WHERE c.archived_at IS NULL"+(clubId>0?" AND c.club_id=?":"");
            if(clubId>0) args.add(clubId);
            return Map.of("items",db.list("""
                SELECT c.club_id clubId,t.club_name clubName,c.category_id categoryId,c.name,c.sort_order sortOrder,c.active
                  FROM product_category c JOIN club_tenant t USING(club_id)
                """+where+" ORDER BY c.club_id,c.sort_order,c.category_id LIMIT 200",args.toArray()));
        });
    }

    record CategorySave(@NotBlank @Pattern(regexp=ID_RE) String clubId,String categoryId,
                        @NotBlank @Size(max=32) String name,@Min(0) @Max(9999) Integer sortOrder,Boolean active) {}
    @PostMapping("/categories/save") @PlatformAccess("A1.write")
    Api<?> saveCategory(@Valid @RequestBody CategorySave req) {
        long cid=pid(req.clubId());
        boolean edit=req.categoryId()!=null && !req.categoryId().isBlank();
        long catId=edit?pid(req.categoryId()):id();
        String name=req.name().strip();
        int sort=req.sortOrder()==null?0:req.sortOrder();
        boolean active=req.active()==null || req.active();
        return web.superAdminWrite("manage.categories."+cid+(edit?"."+catId:".create"),req,()->{
            require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status<>'CLOSED' FOR SHARE",cid)!=null,40400);
            if(!edit) {
                db.update("INSERT INTO product_category(club_id,category_id,name,sort_order,active) VALUES(?,?,?,?,?)",
                    cid,catId,name,sort,active?1:0);
            } else {
                require(db.update("UPDATE product_category SET name=?,sort_order=?,active=? WHERE club_id=? AND category_id=? AND archived_at IS NULL",
                    name,sort,active?1:0,cid,catId)==1,40400);
            }
            return Map.of("clubId",cid,"categoryId",catId,"name",name);
        });
    }

    record CategoryDelete(@NotBlank @Pattern(regexp=ID_RE) String clubId,@NotBlank @Pattern(regexp=ID_RE) String categoryId) {}
    @PostMapping("/categories/delete") @PlatformAccess("A1.write")
    Api<?> deleteCategory(@Valid @RequestBody CategoryDelete req) {
        long cid=pid(req.clubId()),catId=pid(req.categoryId());
        return web.superAdminWrite("manage.categories.del."+catId,req,()->{
            require(db.number("SELECT COUNT(*) FROM product WHERE club_id=? AND category_id=? AND archived_at IS NULL",cid,catId)==0,40907);
            int n=db.update("UPDATE product_category SET archived_at=UTC_TIMESTAMP(3),active=0 WHERE club_id=? AND category_id=? AND archived_at IS NULL",cid,catId);
            return Map.of("affected",n);
        });
    }

    @GetMapping("/products") @PlatformAccess("A1.read")
    Api<?> products(@RequestParam(defaultValue="0") long clubId,
                    @RequestParam(defaultValue="") String q,
                    @RequestParam(defaultValue="") String platform,
                    @RequestParam(defaultValue="") String onSale,
                    @RequestParam(defaultValue="1") int page,
                    @RequestParam(defaultValue="20") int size) {
        require(page>=1 && page<=100000 && size>=1 && size<=100 && clubId>=0 && q.length()<=64,40000);
        require(platform.isEmpty() || Set.of("PC","MOBILE","ALL","端游","手游","双端").contains(platform),40000);
        require(onSale.isEmpty() || Set.of("0","1").contains(onSale),40000);
        return web.read("manage.products",()->{
            var where=new StringBuilder(" WHERE p.archived_at IS NULL");
            var args=new ArrayList<Object>();
            if(clubId>0) { where.append(" AND p.club_id=?"); args.add(clubId); }
            if(!q.isBlank()) { where.append(" AND (p.title LIKE ? OR p.game LIKE ?)"); args.add("%"+q.strip()+"%"); args.add("%"+q.strip()+"%"); }
            if(!platform.isEmpty()) { where.append(" AND p.platform=?"); args.add(platform); }
            if(!onSale.isEmpty()) { where.append(" AND p.on_sale=?"); args.add(Integer.parseInt(onSale)); }
            long total=db.number("SELECT COUNT(*) FROM product p"+where,args.toArray());
            var listArgs=new ArrayList<Object>(args);
            listArgs.add(size+1);listArgs.add((page-1)*size);
            var rows=db.list("""
                SELECT p.club_id clubId,t.club_name clubName,p.product_id productId,p.category_id categoryId,
                       COALESCE(cat.name,'') categoryName,p.title,p.description,p.game,p.platform,
                       p.is_hot isHot,p.on_sale onSale,p.sort_order sortOrder,p.display_sales displaySales,
                       p.purchase_mode purchaseMode,p.cover_media_id coverMediaId,COALESCE(m.media_url,'') coverUrl,
                       (SELECT s.sku_id FROM product_sku s WHERE s.club_id=p.club_id AND s.product_id=p.product_id ORDER BY s.price_cents ASC,s.sku_id ASC LIMIT 1) skuId,
                       COALESCE((SELECT s.price_cents FROM product_sku s WHERE s.club_id=p.club_id AND s.product_id=p.product_id ORDER BY s.price_cents ASC,s.sku_id ASC LIMIT 1),0) priceCents,
                       COALESCE((SELECT s.name FROM product_sku s WHERE s.club_id=p.club_id AND s.product_id=p.product_id ORDER BY s.price_cents ASC,s.sku_id ASC LIMIT 1),'标准规格') skuName,
                       COALESCE((SELECT s.unit FROM product_sku s WHERE s.club_id=p.club_id AND s.product_id=p.product_id ORDER BY s.price_cents ASC,s.sku_id ASC LIMIT 1),'单') unit,
                       EXISTS(SELECT 1 FROM product_sku s JOIN sku_admission a ON a.club_id=s.club_id AND a.sku_id=s.sku_id
                              WHERE s.club_id=p.club_id AND s.product_id=p.product_id AND a.client_type='APP_ANDROID' AND a.revoked_at IS NULL) androidAdmitted,
                       DATE_FORMAT(p.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                  FROM product p
                  JOIN club_tenant t ON t.club_id=p.club_id
                  LEFT JOIN product_category cat ON cat.club_id=p.club_id AND cat.category_id=p.category_id
                  LEFT JOIN media_file m ON m.club_id=p.club_id AND m.media_id=p.cover_media_id
                """+where+" ORDER BY p.club_id,p.is_hot DESC,p.sort_order ASC,p.product_id DESC LIMIT ? OFFSET ?",listArgs.toArray());
            boolean hasMore=rows.size()>size;
            if(hasMore) rows.removeLast();
            return Map.of("items",rows,"total",total,"page",page,"hasMore",hasMore);
        });
    }

    record ProductSave(@NotBlank @Pattern(regexp=ID_RE) String clubId,String productId,String categoryId,String skuId,
                       @NotBlank @Size(max=80) String title,@Size(max=400) String description,
                       @Size(max=40) String game,@Size(max=24) String platform,
                       @NotNull @Min(1) @Max(100000000) @JsonDeserialize(using=WholeCents.class) Long priceCents,
                       @Size(max=32) String skuName,@Size(max=12) String unit,
                       Boolean isHot,Boolean onSale,@Min(0) @Max(9999) Integer sortOrder,
                       Boolean approveAndroid,String coverMediaId) {}

    @PostMapping("/products/save") @PlatformAccess("A1.write")
    Api<?> saveProduct(@Valid @RequestBody ProductSave req) {
        long cid=pid(req.clubId());
        boolean edit=req.productId()!=null && !req.productId().isBlank();
        long prodId=edit?pid(req.productId()):id();
        String title=req.title().strip();
        String desc=req.description()==null?"":req.description().strip();
        String game=req.game()==null || req.game().isBlank()?"三角洲行动":req.game().strip();
        String plat=req.platform()==null || req.platform().isBlank()?"端游":req.platform().strip();
        String skuName=req.skuName()==null || req.skuName().isBlank()?"标准规格":req.skuName().strip();
        String unit=req.unit()==null || req.unit().isBlank()?"单":req.unit().strip();
        int hot=Boolean.TRUE.equals(req.isHot())?1:0;
        int sale=req.onSale()==null || req.onSale()?1:0;
        int sort=req.sortOrder()==null?0:req.sortOrder();
        Long coverId=req.coverMediaId()!=null && !req.coverMediaId().isBlank()?pid(req.coverMediaId()):null;
        return web.superAdminWrite("manage.products."+cid+(edit?"."+prodId:".create"),req,()->{
            require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status<>'CLOSED' FOR SHARE",cid)!=null,40400);
            long catId;
            if(req.categoryId()!=null && !req.categoryId().isBlank()) {
                catId=pid(req.categoryId());
                require(db.find("SELECT 1 FROM product_category WHERE club_id=? AND category_id=? AND archived_at IS NULL",cid,catId)!=null,40400);
            } else {
                var existingCat=db.find("SELECT category_id FROM product_category WHERE club_id=? AND archived_at IS NULL ORDER BY sort_order,category_id LIMIT 1",cid);
                if(existingCat!=null) catId=num(existingCat,"category_id");
                else {
                    catId=id();
                    db.update("INSERT INTO product_category(club_id,category_id,name,sort_order,active) VALUES(?,?,'默认分类',0,1)",cid,catId);
                }
            }
            require(edit || coverId!=null,40000);
            if(coverId!=null)media.image(cid,coverId);
            long skuId;
            if(!edit) {
                db.update("""
                    INSERT INTO product(club_id,product_id,category_id,title,description,game,platform,
                                        cover_media_id,sort_order,on_sale,is_hot,purchase_mode)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,'NORMAL')
                    """,cid,prodId,catId,title,desc,game,plat,coverId,sort,sale,hot);
                skuId=id();
                db.update("INSERT INTO product_sku(club_id,product_id,sku_id,name,unit,price_cents,on_sale) VALUES(?,?,?,?,?,?,?)",
                    cid,prodId,skuId,skuName,unit,req.priceCents(),sale);
            } else {
                require(db.update("""
                    UPDATE product SET category_id=?,title=?,description=?,game=?,platform=?,
                                       cover_media_id=COALESCE(?,cover_media_id),sort_order=?,on_sale=?,is_hot=?
                     WHERE club_id=? AND product_id=? AND archived_at IS NULL
                    """,catId,title,desc,game,plat,coverId,sort,sale,hot,cid,prodId)==1,40400);
                var variants=db.list("SELECT sku_id FROM product_sku WHERE club_id=? AND product_id=? ORDER BY sku_id FOR UPDATE",cid,prodId);
                if(!variants.isEmpty()) {
                    boolean explicitSku=req.skuId()!=null && !req.skuId().isBlank();
                    require(explicitSku || variants.size()==1,40907);
                    skuId=explicitSku?pid(req.skuId()):num(variants.getFirst(),"sku_id");
                    require(db.update("UPDATE product_sku SET name=?,unit=?,price_cents=?,on_sale=? WHERE club_id=? AND product_id=? AND sku_id=?",
                        skuName,unit,req.priceCents(),sale,cid,prodId,skuId)==1,40400);
                } else {
                    require(req.skuId()==null || req.skuId().isBlank(),40400);
                    skuId=id();
                    db.update("INSERT INTO product_sku(club_id,product_id,sku_id,name,unit,price_cents,on_sale) VALUES(?,?,?,?,?,?,?)",
                        cid,prodId,skuId,skuName,unit,req.priceCents(),sale);
                }
            }
            if(Boolean.TRUE.equals(req.approveAndroid())) {
                db.update("""
                    INSERT INTO sku_admission(club_id,sku_id,client_type,approved_at,revoked_at)
                    VALUES(?,?,'APP_ANDROID',UTC_TIMESTAMP(3),NULL)
                    ON DUPLICATE KEY UPDATE approved_at=UTC_TIMESTAMP(3),revoked_at=NULL
                    """,cid,skuId);
            } else if(Boolean.FALSE.equals(req.approveAndroid())) {
                db.update("""
                    UPDATE sku_admission SET revoked_at=UTC_TIMESTAMP(3) WHERE club_id=? AND sku_id=?
                      AND client_type='APP_ANDROID' AND revoked_at IS NULL
                    """,cid,skuId);
            }
            return Map.of("clubId",cid,"productId",prodId,"skuId",skuId,"title",title);
        });
    }

    record ProductBatchItem(@NotBlank @Pattern(regexp=ID_RE) String clubId,@NotBlank @Pattern(regexp=ID_RE) String productId) {}
    record ProductBatch(@NotEmpty @Size(max=50) List<@Valid ProductBatchItem> items,@NotBlank String action) {}
    @PostMapping("/products/batch") @PlatformAccess("A1.write")
    Api<?> batchProducts(@Valid @RequestBody ProductBatch req) {
        require(Set.of("ON_SALE","OFF_SALE","SET_HOT","UNSET_HOT","ADMIT_ANDROID").contains(req.action()),40000);
        return web.superAdminWrite("manage.products.batch",req,()->{
            int affected=0;
            for(var it:req.items()) {
                long cid=pid(it.clubId()),prodId=pid(it.productId());
                switch(req.action()) {
                    case "ON_SALE" -> affected+=db.update("UPDATE product SET on_sale=1 WHERE club_id=? AND product_id=? AND archived_at IS NULL",cid,prodId);
                    case "OFF_SALE" -> affected+=db.update("UPDATE product SET on_sale=0 WHERE club_id=? AND product_id=? AND archived_at IS NULL",cid,prodId);
                    case "SET_HOT" -> affected+=db.update("UPDATE product SET is_hot=1 WHERE club_id=? AND product_id=? AND archived_at IS NULL",cid,prodId);
                    case "UNSET_HOT" -> affected+=db.update("UPDATE product SET is_hot=0 WHERE club_id=? AND product_id=? AND archived_at IS NULL",cid,prodId);
                    case "ADMIT_ANDROID" -> {
                        for(var sku:db.list("SELECT sku_id FROM product_sku WHERE club_id=? AND product_id=?",cid,prodId)) {
                            db.update("""
                                INSERT INTO sku_admission(club_id,sku_id,client_type,approved_at,revoked_at)
                                VALUES(?,?,'APP_ANDROID',UTC_TIMESTAMP(3),NULL)
                                ON DUPLICATE KEY UPDATE approved_at=UTC_TIMESTAMP(3),revoked_at=NULL
                                """,cid,num(sku,"sku_id"));
                            affected++;
                        }
                    }
                }
            }
            return Map.of("action",req.action(),"affected",affected);
        });
    }

    record ProductDelete(@NotEmpty @Size(max=50) List<@Valid ProductBatchItem> items) {}
    @PostMapping("/products/delete") @PlatformAccess("A1.write")
    Api<?> deleteProducts(@Valid @RequestBody ProductDelete req) {
        return web.superAdminWrite("manage.products.delete",req,()->{
            int affected=0;
            for(var it:req.items()) {
                long cid=pid(it.clubId()),prodId=pid(it.productId());
                affected+=db.update("UPDATE product SET on_sale=0,archived_at=UTC_TIMESTAMP(3) WHERE club_id=? AND product_id=? AND archived_at IS NULL",cid,prodId);
                db.update("UPDATE product_sku SET on_sale=0 WHERE club_id=? AND product_id=?",cid,prodId);
            }
            return Map.of("affected",affected);
        });
    }

    // ==================== 4. Cross-Club Talents (打手/达人) CRUD ====================

    @GetMapping("/talents") @PlatformAccess("A1.read")
    Api<?> talents(@RequestParam(defaultValue="0") long clubId,
                   @RequestParam(defaultValue="") String q,
                   @RequestParam(defaultValue="") String status,
                   @RequestParam(defaultValue="1") int page,
                   @RequestParam(defaultValue="20") int size) {
        require(page>=1 && page<=100000 && size>=1 && size<=100 && clubId>=0 && q.length()<=64,40000);
        return web.read("manage.talents",()->{
            var sub=new StringBuilder();
            var args=new ArrayList<Object>();
            boolean incDemo=(clubId==0 || clubId==1);
            boolean incPriv=(clubId==0 || clubId>1);
            if(incDemo) {
                sub.append("""
                    SELECT 1 clubId,t.club_name clubName,dt.player_id talentId,0 userId,'' userShortId,
                           dt.name stageNickname,dt.game,dt.group_name groupName,dt.specialty,dt.bio,
                           0 priceCents,dt.designation_bps designationBps,0 commissionShareBps,
                           dt.catalog_state status,IF(dt.available=1,'ON_DUTY','OFF_DUTY') dutyStatus,
                           dt.order_count orderCount,1 isDemo
                      FROM demo_talent dt JOIN club_tenant t ON t.club_id=1
                     WHERE dt.catalog_state<>'ARCHIVED'
                    """);
                if(!q.isBlank()) { sub.append(" AND (dt.name LIKE ? OR dt.game LIKE ?)"); args.add("%"+q.strip()+"%"); args.add("%"+q.strip()+"%"); }
                if(!status.isEmpty()) { sub.append(" AND dt.catalog_state=?"); args.add(status); }
            }
            if(incDemo && incPriv) sub.append(" UNION ALL ");
            if(incPriv) {
                sub.append("""
                    SELECT p.club_id clubId,t.club_name clubName,p.player_profile_id talentId,p.user_id userId,u.boss_short_id userShortId,
                           p.stage_nickname stageNickname,p.game,COALESCE(p.title_badge,'') groupName,
                           COALESCE(p.specialty_badge,'') specialty,COALESCE(p.honor_slogan,'') bio,
                           p.price_cents priceCents,p.designation_bps designationBps,p.commission_share_bps commissionShareBps,
                           p.audit_status status,p.work_duty_status dutyStatus,p.paid_order_count orderCount,0 isDemo
                      FROM club_player_profile p JOIN club_tenant t ON t.club_id=p.club_id JOIN usr_account u ON u.user_id=p.user_id
                     WHERE 1=1
                    """);
                if(clubId>1) { sub.append(" AND p.club_id=?"); args.add(clubId); }
                if(!q.isBlank()) { sub.append(" AND (p.stage_nickname LIKE ? OR u.boss_short_id=?)"); args.add("%"+q.strip()+"%"); args.add(q.strip()); }
                if(!status.isEmpty()) { sub.append(" AND p.audit_status=?"); args.add(status); }
            }
            long total=db.number("SELECT COUNT(*) FROM ("+sub+") x",args.toArray());
            var listArgs=new ArrayList<Object>(args);
            listArgs.add(size+1);listArgs.add((page-1)*size);
            var rows=db.list("SELECT * FROM ("+sub+") x ORDER BY isDemo DESC,clubId ASC,talentId DESC LIMIT ? OFFSET ?",listArgs.toArray());
            boolean hasMore=rows.size()>size;
            if(hasMore) rows.removeLast();
            return Map.of("items",rows,"total",total,"page",page,"hasMore",hasMore);
        });
    }

    record TalentSave(@NotBlank @Pattern(regexp=ID_RE) String clubId,String talentId,String userAccount,
                      @NotBlank @Size(max=40) String stageNickname,@Size(max=40) String game,
                      @Size(max=32) String groupName,@Size(max=64) String specialty,@Size(max=200) String bio,
                      @Min(0) @Max(10000000) @JsonDeserialize(using=WholeCents.class) Long priceCents,
                      @Min(0) @Max(5000) @JsonDeserialize(using=WholeBps.class) Integer designationBps,
                      @Min(0) @Max(9500) @JsonDeserialize(using=WholeBps.class) Integer commissionShareBps,String dutyStatus,String status,String avatarMediaId) {}

    @PostMapping("/talents/save") @PlatformAccess("A1.write")
    Api<?> saveTalent(@Valid @RequestBody TalentSave req) {
        long cid=pid(req.clubId());
        boolean edit=req.talentId()!=null && !req.talentId().isBlank();
        long tid=edit?pid(req.talentId()):id();
        String nick=req.stageNickname().strip();
        String game=req.game()==null || req.game().isBlank()?"三角洲行动":req.game().strip();
        String group=req.groupName()==null?"":req.groupName().strip();
        String spec=req.specialty()==null?"":req.specialty().strip();
        String bio=req.bio()==null?"":req.bio().strip();
        int desig=req.designationBps()==null?0:req.designationBps();
        int comm=req.commissionShareBps()==null?7500:req.commissionShareBps();
        long price=req.priceCents()==null?0L:req.priceCents();
        require(req.dutyStatus()==null || Set.of("ON_DUTY","OFF_DUTY").contains(req.dutyStatus()),40000);
        String duty=req.dutyStatus()==null?"OFF_DUTY":req.dutyStatus();
        return web.superAdminWrite("manage.talents."+cid+(edit?"."+tid:".create"),req,()->{
            if(cid==1) {
                activeTenant(cid);
                require(req.status()==null || Set.of("PUBLISHED","OFFLINE","FROZEN").contains(req.status()),40000);
                String st=req.status()==null?"OFFLINE":req.status();
                int avail="PUBLISHED".equals(st) && "ON_DUTY".equals(duty)?1:0;
                if(!edit) {
                    db.update("""
                        INSERT INTO demo_talent(club_id,player_id,name,game,group_name,title,bio,specialty,
                                                order_count,designation_bps,available,catalog_state,catalog_revision)
                        VALUES(1,?,?,?,?,?,?,?,0,?,?,?,1)
                        """,tid,nick,game,group,group,bio,spec,desig,avail,st);
                } else {
                    require(db.update("""
                        UPDATE demo_talent SET name=?,game=?,group_name=?,title=?,bio=?,specialty=?,
                                               designation_bps=?,available=?,catalog_state=?,catalog_revision=catalog_revision+1
                         WHERE club_id=1 AND player_id=? AND catalog_state<>'ARCHIVED'
                        """,nick,game,group,group,bio,spec,desig,avail,st,tid)==1,40400);
                }
                return Map.of("clubId",1,"talentId",tid,"stageNickname",nick);
            }
            require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0 AND club_status<>'CLOSED' FOR SHARE",cid)!=null,40400);
            require(spec.length()<=32 && bio.length()<=128,40000);
            require(req.status()==null || Set.of("APPROVED","PENDING","REJECTED","FROZEN","TERMINATED").contains(req.status()),40000);
            String st=req.status()==null?"PENDING":req.status();
            String gatedDuty="APPROVED".equals(st)?duty:"OFF_DUTY";
            Long avatarId=req.avatarMediaId()==null||req.avatarMediaId().isBlank()?null:pid(req.avatarMediaId());
            if(avatarId!=null)media.image(cid,avatarId);
            if(!edit) {
                require(avatarId!=null,40000);
                long uid=resolveUser(req.userAccount());
                joined(cid,uid);
                require(db.find("SELECT 1 FROM club_player_profile WHERE club_id=? AND user_id=?",cid,uid)==null,40907);
                db.update("""
                    INSERT INTO club_player_profile(player_profile_id,club_id,user_id,stage_nickname,avatar_media_id,game,title_badge,
                                                    specialty_badge,honor_slogan,price_cents,designation_bps,commission_share_bps,
                                                    work_duty_status,audit_status)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,tid,cid,uid,nick,avatarId,game,group,spec,bio,price,desig,comm,gatedDuty,st);
            } else {
                require(db.update("""
                    UPDATE club_player_profile
                       SET stage_nickname=?,game=?,title_badge=?,specialty_badge=?,honor_slogan=?,
                           avatar_media_id=COALESCE(?,avatar_media_id),
                           price_cents=?,designation_bps=?,commission_share_bps=?,work_duty_status=?,audit_status=?
                     WHERE club_id=? AND player_profile_id=? AND audit_status<>'TERMINATED'
                    """,nick,game,group,spec,bio,avatarId,price,desig,comm,gatedDuty,st,cid,tid)==1,40400);
            }
            return Map.of("clubId",cid,"talentId",tid,"stageNickname",nick);
        });
    }

    record TalentRef(@NotBlank @Pattern(regexp=ID_RE) String clubId,@NotBlank @Pattern(regexp=ID_RE) String talentId) {}
    record TalentBatch(@NotEmpty @Size(max=50) List<@Valid TalentRef> items,@NotBlank String action) {}
    @PostMapping("/talents/batch") @PlatformAccess("A1.write")
    Api<?> batchTalents(@Valid @RequestBody TalentBatch req) {
        require(Set.of("APPROVE","ONLINE","OFFLINE","FREEZE","UNFREEZE").contains(req.action()),40000);
        return web.superAdminWrite("manage.talents.batch",req,()->{
            int affected=0;
            for(var it:req.items()) {
                long cid=pid(it.clubId()),tid=pid(it.talentId());
                if(cid==1) {
                    affected+=switch(req.action()) {
                        case "APPROVE","UNFREEZE" -> db.update("UPDATE demo_talent SET catalog_state='PUBLISHED',available=1,catalog_revision=catalog_revision+1 WHERE club_id=1 AND player_id=? AND catalog_state<>'ARCHIVED'",tid);
                        case "ONLINE" -> db.update("UPDATE demo_talent SET available=1,catalog_revision=catalog_revision+1 WHERE club_id=1 AND player_id=? AND catalog_state='PUBLISHED'",tid);
                        case "OFFLINE" -> db.update("UPDATE demo_talent SET available=0 WHERE club_id=1 AND player_id=?",tid);
                        case "FREEZE" -> db.update("UPDATE demo_talent SET catalog_state='FROZEN',available=0,catalog_revision=catalog_revision+1 WHERE club_id=1 AND player_id=? AND catalog_state<>'ARCHIVED'",tid);
                        default -> 0;
                    };
                } else {
                    affected+=switch(req.action()) {
                        case "APPROVE","UNFREEZE" -> db.update("UPDATE club_player_profile SET audit_status='APPROVED' WHERE club_id=? AND player_profile_id=? AND audit_status<>'TERMINATED'",cid,tid);
                        case "ONLINE" -> db.update("UPDATE club_player_profile SET work_duty_status='ON_DUTY' WHERE club_id=? AND player_profile_id=? AND audit_status='APPROVED'",cid,tid);
                        case "OFFLINE" -> db.update("UPDATE club_player_profile SET work_duty_status='OFF_DUTY' WHERE club_id=? AND player_profile_id=?",cid,tid);
                        case "FREEZE" -> db.update("UPDATE club_player_profile SET audit_status='FROZEN',work_duty_status='OFF_DUTY' WHERE club_id=? AND player_profile_id=? AND audit_status<>'TERMINATED'",cid,tid);
                        default -> 0;
                    };
                }
            }
            return Map.of("action",req.action(),"affected",affected);
        });
    }

    record TalentDelete(@NotEmpty @Size(max=50) List<@Valid TalentRef> items) {}
    @PostMapping("/talents/delete") @PlatformAccess("A1.write")
    Api<?> deleteTalents(@Valid @RequestBody TalentDelete req) {
        return web.superAdminWrite("manage.talents.delete",req,()->{
            int affected=0;
            for(var it:req.items()) {
                long cid=pid(it.clubId()),tid=pid(it.talentId());
                if(cid==1) {
                    affected+=db.update("UPDATE demo_talent SET catalog_state='ARCHIVED',available=0 WHERE club_id=1 AND player_id=?",tid);
                } else {
                    affected+=db.update("UPDATE club_player_profile SET audit_status='TERMINATED',work_duty_status='OFF_DUTY' WHERE club_id=? AND player_profile_id=?",cid,tid);
                }
            }
            return Map.of("affected",affected);
        });
    }

    // ==================== 5. Customer Service (客服) Accounts & Mode-Aware Desk ====================

    private static final String MANAGED_CS="""
        s.is_super_manager=0
        AND EXISTS (SELECT 1 FROM club_staff_role_rel l JOIN club_role r USING(club_id,role_id)
            WHERE l.club_id=s.club_id AND l.staff_id=s.staff_id AND r.role_code='CS_STAFF' AND r.is_system_preset=1)
        AND NOT EXISTS (SELECT 1 FROM club_staff_role_rel l JOIN club_role r USING(club_id,role_id)
            WHERE l.club_id=s.club_id AND l.staff_id=s.staff_id
              AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('demo.refund.final')))
        """;

    private void managedCs(long cid,long sid) {
        require(db.find("SELECT 1 FROM club_staff s WHERE s.club_id=? AND s.staff_id=? AND "+MANAGED_CS+" FOR UPDATE",
            cid,sid)!=null,40302);
    }

    private void staffDrain(long cid,long sid) {
        require(db.find("""
            SELECT 1 FROM cs_boss_lock_record WHERE club_id=? AND cs_staff_id=?
              AND lock_status='ACTIVE' AND expire_at>UTC_TIMESTAMP(3) LIMIT 1 FOR SHARE
            """,cid,sid)==null,40906);
        require(db.find("""
            SELECT 1 FROM club_staff s JOIN chat_conversation c ON c.club_id=s.club_id AND c.staff_user_id=s.user_id
            JOIN direct_chat d ON d.club_id=c.club_id AND d.conversation_id=c.conversation_id
            WHERE s.club_id=? AND s.staff_id=? AND c.closed_at IS NULL AND d.archived_id=0
              AND d.channel IN ('PRESALE','AFTERSALE') LIMIT 1 FOR SHARE
            """,cid,sid)==null,40906);
    }

    @GetMapping("/cs/staff") @PlatformAccess("A1.read")
    Api<?> csStaff(@RequestParam(defaultValue="ALL") String mode,
                   @RequestParam(defaultValue="0") long clubId,
                   @RequestParam(defaultValue="") String q,
                   @RequestParam(defaultValue="1") int page,
                   @RequestParam(defaultValue="20") int size) {
        require(Set.of("ALL","OFFICIAL_DEMO","PRIVATE_CLUB").contains(mode),40000);
        require(page>=1 && page<=100000 && size>=1 && size<=100 && clubId>=0 && q.length()<=64,40000);
        return web.read("manage.cs.staff",()->{
            var where=new StringBuilder(" WHERE "+MANAGED_CS);
            var args=new ArrayList<Object>();
            if("OFFICIAL_DEMO".equals(mode)) where.append(" AND t.is_official_demo=1");
            else if("PRIVATE_CLUB".equals(mode)) where.append(" AND t.is_official_demo=0");
            if(clubId>0) { where.append(" AND s.club_id=?"); args.add(clubId); }
            if(!q.isBlank()) { where.append(" AND (s.staff_name LIKE ? OR u.boss_short_id=?)"); args.add("%"+q.strip()+"%"); args.add(q.strip()); }
            long total=db.number("SELECT COUNT(*) FROM club_staff s JOIN club_tenant t USING(club_id) JOIN usr_account u USING(user_id)"+where,args.toArray());
            var listArgs=new ArrayList<Object>(args);
            listArgs.add(size+1);listArgs.add((page-1)*size);
            var rows=db.list("""
                SELECT s.staff_id staffId,s.club_id clubId,t.club_name clubName,t.is_official_demo officialDemo,
                       s.user_id userId,u.boss_short_id userShortId,s.staff_name staffName,
                       s.is_super_manager isSuperManager,s.staff_status staffStatus,s.work_duty_status dutyStatus,
                       COALESCE(CAST(s.cs_queue_types_json AS CHAR),'[]') queueTypesJson,
                       DATE_FORMAT(s.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                  FROM club_staff s JOIN club_tenant t USING(club_id) JOIN usr_account u USING(user_id)
                """+where+" ORDER BY t.is_official_demo DESC,s.club_id ASC,s.staff_id DESC LIMIT ? OFFSET ?",listArgs.toArray());
            boolean hasMore=rows.size()>size;
            if(hasMore) rows.removeLast();
            return Map.of("items",rows,"total",total,"page",page,"hasMore",hasMore);
        });
    }

    record CsStaffSave(@NotBlank @Pattern(regexp=ID_RE) String clubId,String staffId,String userAccount,
                       @NotBlank @Size(max=64) String staffName,
                       List<String> queueTypes,String dutyStatus,String staffStatus) {}

    @PostMapping("/cs/staff/save") @PlatformAccess("A1.write")
    Api<?> saveCsStaff(@Valid @RequestBody CsStaffSave req) {
        long cid=pid(req.clubId());
        boolean edit=req.staffId()!=null && !req.staffId().isBlank();
        long initialSid=edit?pid(req.staffId()):id();
        String name=req.staffName().strip();
        require(req.dutyStatus()==null || Set.of("ON_DUTY","OFF_DUTY").contains(req.dutyStatus()),40000);
        require(req.staffStatus()==null || Set.of("ACTIVE","DISABLED").contains(req.staffStatus()),40000);
        String st=req.staffStatus()==null?"ACTIVE":req.staffStatus();
        String duty="ACTIVE".equals(st)&&"ON_DUTY".equals(req.dutyStatus())?"ON_DUTY":"OFF_DUTY";
        var queues=req.queueTypes()==null || req.queueTypes().isEmpty()?List.of("PRE_SALE","AFTER_SALE"):req.queueTypes();
        require(queues.size()<=2 && queues.stream().allMatch(q->q!=null && Set.of("PRE_SALE","AFTER_SALE").contains(q))
            && new HashSet<>(queues).size()==queues.size(),40000);
        String qJson="["+String.join(",",queues.stream().map(q->"\""+q+"\"").toList())+"]";
        return web.superAdminWrite("manage.cs.staff."+cid+(edit?"."+initialSid:".create"),req,()->{
            long sid=initialSid;
            var club=db.find("SELECT is_official_demo,club_status FROM club_tenant WHERE club_id=? FOR SHARE",cid);
            require(club!=null && !"CLOSED".equals(club.get("club_status")),40400);
            boolean isDemo=flag(club,"is_official_demo");
            if(!edit) {
                long uid=resolveUser(req.userAccount());
                if(isDemo) {
                    // Enforce SupportChat isolation: Official Demo CS must not have active private club memberships.
                    require(db.number("""
                        SELECT COUNT(*) FROM club_member_binding b JOIN club_tenant t USING(club_id)
                         WHERE b.user_id=? AND b.member_status='JOINED' AND t.is_official_demo=0
                        """,uid)==0,40907);
                }
                if(isDemo && db.find("SELECT 1 FROM club_member_binding WHERE club_id=? AND user_id=?",cid,uid)==null)
                    db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(?,?,'PLATFORM_CS',?)",cid,uid,name);
                joined(cid,uid);
                require(db.find("SELECT 1 FROM club_staff WHERE club_id=? AND user_id=? FOR UPDATE",cid,uid)==null,40907);
                db.update("""
                    INSERT INTO club_staff(staff_id,club_id,user_id,staff_name,is_super_manager,work_duty_status,cs_queue_types_json,staff_status)
                    VALUES(?,?,?,?,0,?,?,?)
                    """,sid,cid,uid,name,duty,qJson,st);
                String perms=isDemo
                    ?"JSON_ARRAY('cs.lock','demo.read','demo.review','staff.duty')"
                    :"JSON_ARRAY('orders.read','cs.lock','cs.rank','staff.duty')";
                var csRole=db.find("SELECT role_id,(is_system_preset=1 AND JSON_CONTAINS("+perms+
                    ",permissions_json) AND JSON_CONTAINS(permissions_json,JSON_QUOTE('cs.lock'))) approvable "+
                    "FROM club_role WHERE club_id=? AND role_code='CS_STAFF' FOR SHARE",cid);
                long roleId;
                if(csRole!=null) {
                    require(flag(csRole,"approvable"),40302);
                    roleId=num(csRole,"role_id");
                } else {
                    roleId=id();
                    db.update("INSERT INTO club_role(role_id,club_id,role_code,role_name,is_system_preset,permissions_json,push_event_scopes_json) VALUES(?,?,'CS_STAFF','客服专员',1,"+perms+",JSON_ARRAY())",
                        roleId,cid);
                }
                if(db.find("SELECT 1 FROM club_staff_role_rel WHERE club_id=? AND staff_id=? AND role_id=?",cid,sid,roleId)==null) {
                    db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(?,?,?)",cid,sid,roleId);
                }
            } else {
                managedCs(cid,sid);
                if(!"ON_DUTY".equals(duty))staffDrain(cid,sid);
                require(db.update("""
                    UPDATE club_staff SET staff_name=?,cs_queue_types_json=?,work_duty_status=?,staff_status=?
                     WHERE club_id=? AND staff_id=?
                    """,name,qJson,duty,st,cid,sid)==1,40400);
            }
            return Map.of("clubId",cid,"staffId",sid,"staffName",name,"dutyStatus",duty,"staffStatus",st);
        });
    }

    record StaffRef(@NotBlank @Pattern(regexp=ID_RE) String clubId,@NotBlank @Pattern(regexp=ID_RE) String staffId) {}
    record CsStaffBatch(@NotEmpty @Size(max=50) List<@Valid StaffRef> items,@NotBlank String action) {}
    @PostMapping("/cs/staff/batch") @PlatformAccess("A1.write")
    Api<?> batchCsStaff(@Valid @RequestBody CsStaffBatch req) {
        require(Set.of("ON_DUTY","OFF_DUTY","ENABLE","DISABLE").contains(req.action()),40000);
        return web.superAdminWrite("manage.cs.staff.batch",req,()->{
            int affected=0;
            for(var it:req.items()) {
                long cid=pid(it.clubId()),sid=pid(it.staffId());
                managedCs(cid,sid);
                if(Set.of("OFF_DUTY","DISABLE").contains(req.action()))staffDrain(cid,sid);
                affected+=switch(req.action()) {
                    case "ON_DUTY" -> db.update("UPDATE club_staff SET work_duty_status='ON_DUTY' WHERE club_id=? AND staff_id=? AND staff_status='ACTIVE'",cid,sid);
                    case "OFF_DUTY" -> db.update("UPDATE club_staff SET work_duty_status='OFF_DUTY' WHERE club_id=? AND staff_id=?",cid,sid);
                    case "ENABLE" -> db.update("UPDATE club_staff SET staff_status='ACTIVE' WHERE club_id=? AND staff_id=?",cid,sid);
                    case "DISABLE" -> db.update("UPDATE club_staff SET staff_status='DISABLED',work_duty_status='OFF_DUTY' WHERE club_id=? AND staff_id=? AND is_super_manager=0",cid,sid);
                    default -> 0;
                };
            }
            return Map.of("action",req.action(),"affected",affected);
        });
    }

    record CsStaffDelete(@NotEmpty @Size(max=50) List<@Valid StaffRef> items) {}
    @PostMapping("/cs/staff/delete") @PlatformAccess("A1.write")
    Api<?> deleteCsStaff(@Valid @RequestBody CsStaffDelete req) {
        return web.superAdminWrite("manage.cs.staff.delete",req,()->{
            int affected=0;
            for(var it:req.items()) {
                long cid=pid(it.clubId()),sid=pid(it.staffId());
                managedCs(cid,sid);
                staffDrain(cid,sid);
                affected+=db.update("UPDATE club_staff SET staff_status='DISABLED',work_duty_status='OFF_DUTY' WHERE club_id=? AND staff_id=? AND is_super_manager=0",cid,sid);
            }
            return Map.of("affected",affected);
        });
    }

    @GetMapping("/cs/conversations") @PlatformAccess("A1.read")
    Api<?> csConversations(@RequestParam(defaultValue="ALL") String mode,
                           @RequestParam(defaultValue="0") long clubId,
                           @RequestParam(defaultValue="") String status,
                           @RequestParam(defaultValue="1") int page,
                           @RequestParam(defaultValue="20") int size) {
        require(Set.of("ALL","OFFICIAL_DEMO","PRIVATE_CLUB").contains(mode),40000);
        require(status.isEmpty() || Set.of("OPEN","CLOSED").contains(status),40000);
        require(page>=1 && page<=100000 && size>=1 && size<=100 && clubId>=0,40000);
        return web.read("manage.cs.conversations",()->{
            web.requireSuperAdmin();
            var where=new StringBuilder(" WHERE dc.channel IN ('PRESALE','AFTERSALE')");
            var args=new ArrayList<Object>();
            if("OFFICIAL_DEMO".equals(mode)) where.append(" AND t.is_official_demo=1");
            else if("PRIVATE_CLUB".equals(mode)) where.append(" AND t.is_official_demo=0");
            if(clubId>0) { where.append(" AND c.club_id=?"); args.add(clubId); }
            if("OPEN".equals(status)) where.append(" AND c.closed_at IS NULL AND dc.archived_id=0");
            else if("CLOSED".equals(status)) where.append(" AND (c.closed_at IS NOT NULL OR dc.archived_id<>0)");
            String from="""
                FROM chat_conversation c JOIN club_tenant t USING(club_id)
                JOIN direct_chat dc USING(club_id,conversation_id)
                """;
            long total=db.number("SELECT COUNT(*) "+from+where,args.toArray());
            var listArgs=new ArrayList<Object>(args);
            listArgs.add(size+1);listArgs.add((page-1)*size);
            var rows=db.list("""
                SELECT c.club_id clubId,t.club_name clubName,t.is_official_demo officialDemo,
                       c.conversation_id conversationId,c.subject,c.customer_id customerId,
                       COALESCE(cu.boss_short_id,'') customerShortId,c.staff_user_id staffUserId,
                       COALESCE(su.boss_short_id,'') staffShortId,c.rating,
                       dc.channel,
                       COALESCE((SELECT m.body FROM chat_message m WHERE m.club_id=c.club_id AND m.conversation_id=c.conversation_id ORDER BY m.message_id DESC LIMIT 1),'') lastMessage,
                       DATE_FORMAT(c.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt,
                       IF(c.closed_at IS NULL AND dc.archived_id=0,'OPEN','CLOSED') status
                """+from+"""
                  LEFT JOIN usr_account cu ON cu.user_id=c.customer_id
                  LEFT JOIN usr_account su ON su.user_id=c.staff_user_id
                """+where+" ORDER BY c.closed_at IS NOT NULL,c.conversation_id DESC LIMIT ? OFFSET ?",listArgs.toArray());
            boolean hasMore=rows.size()>size;
            if(hasMore) rows.removeLast();
            return Map.of("items",rows,"total",total,"page",page,"hasMore",hasMore);
        });
    }

    @GetMapping("/cs/messages") @PlatformAccess("A1.read")
    Api<?> csMessages(@RequestParam String clubId,@RequestParam String conversationId) {
        long cid=pid(clubId),convId=pid(conversationId);
        return web.read("manage.cs.messages."+convId,()->{
            web.requireSuperAdmin();
            require(db.find("""
                SELECT 1 FROM direct_chat WHERE club_id=? AND conversation_id=? AND channel IN ('PRESALE','AFTERSALE')
                """,cid,convId)!=null,40400);
            return Map.of("items",db.list("""
                SELECT * FROM (
                  SELECT m.message_id messageId,m.sender_id senderId,COALESCE(u.boss_short_id,'') senderShortId,
                         m.body,m.media_id mediaId,m.product_id productId,m.order_id orderId,
                         DATE_FORMAT(m.sent_at,'%Y-%m-%dT%H:%i:%sZ') sentAt
                    FROM chat_message m LEFT JOIN usr_account u ON u.user_id=m.sender_id
                   WHERE m.club_id=? AND m.conversation_id=? ORDER BY m.message_id DESC LIMIT 100
                ) recent ORDER BY recent.messageId
                """,cid,convId));
        });
    }

    record CsReply(@NotBlank @Pattern(regexp=ID_RE) String clubId,
                   @NotBlank @Pattern(regexp=ID_RE) String conversationId,
                   @NotBlank @Size(max=500) String body) {}
    @PostMapping("/cs/reply") @PlatformAccess("A1.write")
    Api<?> csReply(@Valid @RequestBody CsReply req) {
        // Platform principals are not App chat participants. Staff reply under their own identity.
        web.requireSuperAdmin();
        throw fail(50300);
    }

    record CsClose(@NotBlank @Pattern(regexp=ID_RE) String clubId,@NotBlank @Pattern(regexp=ID_RE) String conversationId) {}
    @PostMapping("/cs/close") @PlatformAccess("A1.write")
    Api<?> csClose(@Valid @RequestBody CsClose req) {
        web.requireSuperAdmin();
        throw fail(50300);
    }

    @GetMapping("/cs/locks") @PlatformAccess("A1.read")
    Api<?> csLocks(@RequestParam(defaultValue="0") long clubId,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) {
        require(page>=1 && page<=100000 && size>=1 && size<=100 && clubId>=0,40000);
        return web.read("manage.cs.locks",()->{
            var args=new ArrayList<Object>();
            String where=" WHERE 1=1"+(clubId>0?" AND l.club_id=?":"");
            if(clubId>0) args.add(clubId);
            long total=db.number("SELECT COUNT(*) FROM cs_boss_lock_record l"+where,args.toArray());
            var listArgs=new ArrayList<Object>(args);
            listArgs.add(size+1);listArgs.add((page-1)*size);
            var rows=db.list("""
                SELECT l.lock_id lockId,l.club_id clubId,t.club_name clubName,s.staff_name csName,
                       l.boss_short_id bossShortId,l.lock_source lockSource,l.lock_status status,
                       l.matched_order_count matchedOrders,l.matched_pay_cents matchedPayCents,
                       DATE_FORMAT(l.locked_at,'%Y-%m-%dT%H:%i:%sZ') lockedAt,
                       DATE_FORMAT(l.expire_at,'%Y-%m-%dT%H:%i:%sZ') expireAt
                  FROM cs_boss_lock_record l
                  JOIN club_tenant t ON t.club_id=l.club_id
                  LEFT JOIN club_staff s ON s.club_id=l.club_id AND s.staff_id=l.cs_staff_id
                """+where+" ORDER BY l.locked_at DESC LIMIT ? OFFSET ?",listArgs.toArray());
            boolean hasMore=rows.size()>size;
            if(hasMore) rows.removeLast();
            return Map.of("items",rows,"total",total,"page",page,"hasMore",hasMore);
        });
    }

    // ==================== 6. Order Detail & Safe Platform Notes ====================

    @GetMapping("/orders/detail") @PlatformAccess("A1.read")
    Api<?> orderDetail(@RequestParam String clubId,@RequestParam String orderId,@RequestParam(defaultValue="0") int isDemo) {
        long cid=pid(clubId),oid=pid(orderId);
        require((isDemo==0 || isDemo==1) && (isDemo==1?cid==1:cid>1),40000);
        boolean demo=isDemo==1;
        return web.read("manage.orders.detail."+cid+"."+oid,()->{
            var out=new LinkedHashMap<String,Object>();
            if(demo) {
                var o=db.find("""
                    SELECT d.order_id orderId,CONCAT('DEMO-',d.order_id) orderNo,d.club_id clubId,c.club_name clubName,
                           u.boss_short_id buyerShortId,d.title productTitle,d.sku_name skuName,
                            d.amount_cents+d.coupon_discount_cents totalAmountCents,0 vipDiscountCents,
                            d.coupon_discount_cents couponDiscountCents,d.amount_cents payAmountCents,
                            d.returned_cents refundedCents,0 feeCents,d.status,
                            'DEMO' orderMode,'DEMO' settledStatus,DATE_FORMAT(d.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                      FROM demo_order d JOIN club_tenant c ON c.club_id=d.club_id JOIN usr_account u ON u.user_id=d.buyer
                     WHERE d.club_id=? AND d.order_id=?
                    """,cid,oid);
                require(o!=null,40400);
                out.put("order",o);
                out.put("isDemo",true);
                out.put("refunds",db.list("SELECT refund_id refundId,amount_cents amountCents,status FROM demo_refund WHERE club_id=? AND order_id=?",cid,oid));
                out.put("complaints",db.list("SELECT order_id complaintId,reason,state status FROM demo_complaint WHERE club_id=? AND order_id=?",cid,oid));
            } else {
                var o=db.find("""
                    SELECT o.order_id orderId,o.order_no orderNo,o.club_id clubId,c.club_name clubName,
                           u.boss_short_id buyerShortId,o.order_mode orderMode,
                           COALESCE(JSON_UNQUOTE(JSON_EXTRACT(o.product_snapshot_json,'$.title')),'') productTitle,
                           o.total_amount_cents totalAmountCents,o.vip_discount_cents vipDiscountCents,
                           o.coupon_discount_cents couponDiscountCents,o.pay_amount_cents payAmountCents,
                           o.refunded_online_cents refundedCents,o.platform_fee_expected_cents feeCents,
                           o.order_status status,o.settled_status settledStatus,
                           DATE_FORMAT(o.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                      FROM trd_order o JOIN club_tenant c ON c.club_id=o.club_id JOIN usr_account u ON u.user_id=o.customer_user_id
                     WHERE o.club_id=? AND o.order_id=?
                    """,cid,oid);
                require(o!=null,40400);
                out.put("order",o);
                out.put("isDemo",false);
                out.put("players",db.list("""
                    SELECT op.player_profile_id playerId,p.stage_nickname stageNickname,op.state
                      FROM order_player op JOIN club_player_profile p USING(club_id,player_profile_id)
                     WHERE op.club_id=? AND op.order_id=?
                    """,cid,oid));
                out.put("refunds",db.list("SELECT refund_id refundId,refund_amount_cents amountCents,refund_status status FROM trd_order_refund WHERE club_id=? AND order_id=?",cid,oid));
                out.put("complaints",db.list("SELECT order_id complaintId,reason,state status FROM order_complaint WHERE club_id=? AND order_id=?",cid,oid));
            }
            out.put("notes",db.list("""
                SELECT note_id noteId,tag,content,actor,DATE_FORMAT(created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                  FROM plat_order_note WHERE club_id=? AND order_id=? AND is_demo=? ORDER BY created_at DESC LIMIT 30
                """,cid,oid,demo?1:0));
            return out;
        });
    }

    record OrderNoteReq(@NotBlank @Pattern(regexp=ID_RE) String clubId,
                        @NotBlank @Pattern(regexp=ID_RE) String orderId,
                        boolean isDemo,@NotBlank String tag,@NotBlank @Size(max=500) String content) {}
    @PostMapping("/orders/note") @PlatformAccess("A1.write")
    Api<?> addOrderNote(@Valid @RequestBody OrderNoteReq req) {
        long cid=pid(req.clubId()),oid=pid(req.orderId());
        require(Set.of("REMARK","ESCALATE","DISPUTE","RESOLVED").contains(req.tag()),40000);
        String content=req.content().strip();
        require(!content.isEmpty() && (req.isDemo()?cid==1:cid>1),40000);
        OpsSubjects.publicText(content);
        return web.superAdminWrite("manage.orders.note."+cid+"."+oid,req,()->{
            require(db.find(req.isDemo()
                ?"SELECT 1 FROM demo_order WHERE club_id=? AND order_id=? FOR SHARE"
                :"SELECT 1 FROM trd_order WHERE club_id=? AND order_id=? FOR SHARE",cid,oid)!=null,40400);
            long noteId=id();
            db.update("""
                INSERT INTO plat_order_note(note_id,club_id,order_id,is_demo,tag,content,actor)
                VALUES(?,?,?,?,?,?,?)
                """,noteId,cid,oid,req.isDemo()?1:0,req.tag(),content,web.actor());
            return Map.of("noteId",noteId,"tag",req.tag());
        });
    }

    // ==================== 7. App Global Operations Config (Banners / 5 Shortcuts / Notices / Settings) ====================

    @GetMapping("/app/banners") @PlatformAccess("A10.read")
    Api<?> appBanners(@RequestParam(defaultValue="-1") long clubId) {
        return web.read("manage.app.banners",()->{
            var args=new ArrayList<Object>();
            String where=clubId>=0?" WHERE b.club_id=?":"";
            if(clubId>=0) args.add(clubId);
            return Map.of("items",db.list("""
                SELECT b.banner_id bannerId,b.club_id clubId,
                       IF(b.club_id=0,'全局生效',COALESCE(t.club_name,CAST(b.club_id AS CHAR))) clubName,
                       b.title,b.image_url imageUrl,b.target_type targetType,b.target_value targetValue,
                       b.sort_order sortOrder,b.enabled,DATE_FORMAT(b.updated_at,'%Y-%m-%dT%H:%i:%sZ') updatedAt
                  FROM plat_global_banner b LEFT JOIN club_tenant t ON t.club_id=b.club_id
                """+where+" ORDER BY b.club_id,b.sort_order,b.banner_id DESC LIMIT 100",args.toArray()));
        });
    }

    record BannerSave(String bannerId,@NotBlank @Pattern(regexp=SCOPE_ID) String clubId,@NotBlank @Size(max=80) String title,
                      @NotBlank @Size(max=512) String imageUrl,@NotBlank String targetType,
                      @Size(max=128) String targetValue,@Min(0) @Max(9999) Integer sortOrder,Boolean enabled) {}
    @PostMapping("/app/banners/save") @PlatformAccess("A10.write")
    Api<?> saveAppBanner(@Valid @RequestBody BannerSave req) {
        boolean edit=req.bannerId()!=null && !req.bannerId().isBlank();
        long bid=edit?pid(req.bannerId()):id();
        require(Set.of("NONE","PRODUCT","NOTICE","ROUTE","INVITE").contains(req.targetType()),40000);
        long cid=scope(req.clubId());
        String url=req.imageUrl().strip().replaceFirst("^https://club[.]idcgov[.]cn(?=/media/public/)","");
        OpsSubjects.publicText(req.title());
        int sort=req.sortOrder()==null?0:req.sortOrder();
        int en=req.enabled()==null || req.enabled()?1:0;
        String tv=req.targetValue()==null?"":req.targetValue().strip();
        return web.superAdminWrite("manage.app.banners."+cid+(edit?"."+bid:".create"),req,()->{
            if(cid>0)activeTenant(cid);
            managedBannerImage(cid,url);
            switch(req.targetType()) {
                case "PRODUCT" -> referenceProduct(cid,tv);
                case "NOTICE" -> referenceNotice(cid,tv);
                case "ROUTE" -> require(Set.of("CATEGORY","RANKING","TALENTS","CLUB_HOME").contains(tv),40000);
                case "INVITE" -> require(tv.isEmpty(),40000); // open generic invitation sheet, never disclose invite codes
                default -> require(tv.isEmpty(),40000);
            }
            if(!edit) {
                db.update("""
                    INSERT INTO plat_global_banner(banner_id,club_id,title,image_url,target_type,target_value,sort_order,enabled,updated_by)
                    VALUES(?,?,?,?,?,?,?,?,?)
                    """,bid,cid,req.title().strip(),url,req.targetType(),tv,sort,en,web.actor());
            } else {
                require(db.update("""
                    UPDATE plat_global_banner SET title=?,image_url=?,target_type=?,target_value=?,sort_order=?,enabled=?,updated_by=?
                     WHERE club_id=? AND banner_id=?
                    """,req.title().strip(),url,req.targetType(),tv,sort,en,web.actor(),cid,bid)==1,40400);
            }
            return Map.of("bannerId",bid);
        });
    }

    record IdsReq(@NotEmpty @Size(max=50) List<@NotBlank @Pattern(regexp=ID_RE) String> ids,String action) {}
    @PostMapping("/app/banners/batch") @PlatformAccess("A10.write")
    Api<?> batchAppBanners(@Valid @RequestBody IdsReq req) {
        require(Set.of("ENABLE","DISABLE","DELETE").contains(req.action()),40000);
        return web.superAdminWrite("manage.app.banners.batch",req,()->{
            int n=0;
            for(String s:req.ids()) {
                long bid=pid(s);
                n+=switch(req.action()) {
                    case "ENABLE" -> db.update("UPDATE plat_global_banner SET enabled=1,updated_by=? WHERE banner_id=?",web.actor(),bid);
                    case "DISABLE" -> db.update("UPDATE plat_global_banner SET enabled=0,updated_by=? WHERE banner_id=?",web.actor(),bid);
                    case "DELETE" -> db.update("DELETE FROM plat_global_banner WHERE banner_id=?",bid);
                    default -> 0;
                };
            }
            return Map.of("affected",n);
        });
    }

    @GetMapping("/app/shortcuts") @PlatformAccess("A10.read")
    Api<?> appShortcuts(@RequestParam(defaultValue="0") long clubId) {
        require(clubId>=0,40000);
        return web.read("manage.app.shortcuts",()->{
            var items=db.list("""
                SELECT shortcut_id shortcutId,club_id clubId,slot_no slotNo,title,icon_key iconKey,
                       action_type actionType,action_target actionTarget,sort_order sortOrder,enabled
                  FROM app_home_shortcut WHERE club_id=? ORDER BY sort_order,slot_no
                """,clubId);
            if(items.isEmpty() && clubId>0) {
                items=db.list("""
                    SELECT shortcut_id shortcutId,0 clubId,slot_no slotNo,title,icon_key iconKey,
                           action_type actionType,action_target actionTarget,sort_order sortOrder,enabled
                      FROM app_home_shortcut WHERE club_id=0 ORDER BY sort_order,slot_no
                    """);
            }
            return Map.of("clubId",clubId,"items",items);
        });
    }

    record ShortcutItem(@Min(1) @Max(5) int slotNo,@NotBlank @Size(max=16) String title,
                        @NotBlank @Pattern(regexp="[A-Z0-9_]{2,32}") String iconKey,
                        @NotBlank String actionType,@Size(max=128) String actionTarget,
                        @Min(0) @Max(99) int sortOrder,boolean enabled) {}
    record ShortcutsSave(@NotBlank @Pattern(regexp=SCOPE_ID) String clubId,@NotEmpty @Size(min=1,max=5) List<@NotNull @Valid ShortcutItem> items) {}
    @PostMapping("/app/shortcuts/save") @PlatformAccess("A10.write")
    Api<?> saveAppShortcuts(@Valid @RequestBody ShortcutsSave req) {
        var allowed=Set.of("PRICE_SHEET","CATEGORY","RANKING","PRESALE_CS","AFTERSALE_CS","TALENTS","INVITE","NOTICE","PRODUCT","CLUB_HOME");
        long cid=scope(req.clubId());
        require(req.items().stream().map(ShortcutItem::slotNo).distinct().count()==req.items().size(),40000);
        for(var it:req.items()) require(allowed.contains(it.actionType()),40000);
        return web.superAdminWrite("manage.app.shortcuts."+cid,req,()->{
            if(cid>0)activeTenant(cid);
            for(var it:req.items()) {
                OpsSubjects.publicText(it.title());
                String target=it.actionTarget()==null?"":it.actionTarget().strip();
                if("PRODUCT".equals(it.actionType()))referenceProduct(cid,target);
                else if("NOTICE".equals(it.actionType())&&!target.isEmpty())referenceNotice(cid,target);
                else require(target.isEmpty(),40000);
                db.update("""
                    INSERT INTO app_home_shortcut(shortcut_id,club_id,slot_no,title,icon_key,action_type,action_target,sort_order,enabled,updated_by)
                    VALUES(?,?,?,?,?,?,?,?,?,?)
                    ON DUPLICATE KEY UPDATE title=VALUES(title),icon_key=VALUES(icon_key),action_type=VALUES(action_type),
                                            action_target=VALUES(action_target),sort_order=VALUES(sort_order),
                                            enabled=VALUES(enabled),updated_by=VALUES(updated_by)
                    """,id(),cid,it.slotNo(),it.title().strip(),it.iconKey(),it.actionType(),target,it.sortOrder(),it.enabled()?1:0,web.actor());
            }
            return Map.of("clubId",cid,"saved",req.items().size());
        });
    }

    @GetMapping("/app/notices") @PlatformAccess("A10.read")
    Api<?> appNotices(@RequestParam(defaultValue="-1") long clubId) {
        return web.read("manage.app.notices",()->{
            var args=new ArrayList<Object>();
            String where=clubId>=0?" WHERE n.club_id=?":"";
            if(clubId>=0) args.add(clubId);
            return Map.of("items",db.list("""
                SELECT n.notice_id noticeId,n.club_id clubId,
                       IF(n.club_id=0,'全平台公告',COALESCE(t.club_name,CAST(n.club_id AS CHAR))) clubName,
                       n.display_type displayType,n.title,n.summary,n.body,n.pinned,n.enabled,n.sort_order sortOrder,
                       DATE_FORMAT(n.updated_at,'%Y-%m-%dT%H:%i:%sZ') updatedAt
                  FROM plat_global_notice n LEFT JOIN club_tenant t ON t.club_id=n.club_id
                """+where+" ORDER BY n.pinned DESC,n.sort_order,n.notice_id DESC LIMIT 100",args.toArray()));
        });
    }

    record NoticeSave(String noticeId,@NotBlank @Pattern(regexp=SCOPE_ID) String clubId,@NotBlank String displayType,
                      @NotBlank @Size(max=100) String title,@Size(max=240) String summary,
                      @NotBlank @Size(max=4000) String body,Boolean pinned,Boolean enabled,@Min(0) @Max(9999) Integer sortOrder) {}
    @PostMapping("/app/notices/save") @PlatformAccess("A10.write")
    Api<?> saveAppNotice(@Valid @RequestBody NoticeSave req) {
        boolean edit=req.noticeId()!=null && !req.noticeId().isBlank();
        long nid=edit?pid(req.noticeId()):id();
        require(Set.of("TICKER","POPUP","FEED").contains(req.displayType()),40000);
        int pin=Boolean.TRUE.equals(req.pinned())?1:0;
        int en=req.enabled()==null || req.enabled()?1:0;
        int sort=req.sortOrder()==null?0:req.sortOrder();
        String summary=req.summary()==null?"":req.summary().strip();
        long cid=scope(req.clubId());
        OpsSubjects.publicText(req.title());OpsSubjects.publicText(summary);OpsSubjects.publicText(req.body());
        return web.superAdminWrite("manage.app.notices."+cid+(edit?"."+nid:".create"),req,()->{
            if(cid>0)activeTenant(cid);
            if(!edit) {
                db.update("""
                    INSERT INTO plat_global_notice(notice_id,club_id,display_type,title,summary,body,pinned,enabled,sort_order,updated_by)
                    VALUES(?,?,?,?,?,?,?,?,?,?)
                    """,nid,cid,req.displayType(),req.title().strip(),summary,req.body().strip(),pin,en,sort,web.actor());
            } else {
                require(db.update("""
                    UPDATE plat_global_notice SET display_type=?,title=?,summary=?,body=?,pinned=?,enabled=?,sort_order=?,updated_by=?
                     WHERE club_id=? AND notice_id=?
                    """,req.displayType(),req.title().strip(),summary,req.body().strip(),pin,en,sort,web.actor(),cid,nid)==1,40400);
            }
            return Map.of("noticeId",nid);
        });
    }

    @PostMapping("/app/notices/batch") @PlatformAccess("A10.write")
    Api<?> batchAppNotices(@Valid @RequestBody IdsReq req) {
        require(Set.of("ENABLE","DISABLE","DELETE").contains(req.action()),40000);
        return web.superAdminWrite("manage.app.notices.batch",req,()->{
            int n=0;
            for(String s:req.ids()) {
                long nid=pid(s);
                n+=switch(req.action()) {
                    case "ENABLE" -> db.update("UPDATE plat_global_notice SET enabled=1,updated_by=? WHERE notice_id=?",web.actor(),nid);
                    case "DISABLE" -> db.update("UPDATE plat_global_notice SET enabled=0,updated_by=? WHERE notice_id=?",web.actor(),nid);
                    case "DELETE" -> db.update("DELETE FROM plat_global_notice WHERE notice_id=?",nid);
                    default -> 0;
                };
            }
            return Map.of("affected",n);
        });
    }

    @GetMapping("/app/settings") @PlatformAccess("A10.read")
    Api<?> appSettings() {
        return web.read("manage.app.settings",()->{
            var cfg=new LinkedHashMap<String,String>();
            for(var r:db.list("""
                SELECT config_key,config_value FROM plat_system_config WHERE config_key IN
                  ('app_entry_mode','invite_gate_title','invite_gate_subtitle','official_demo_enabled',
                   'official_demo_card_title','official_demo_card_desc','maintenance_enabled','maintenance_message')
                """)) cfg.put(r.get("config_key").toString(),r.get("config_value").toString());
            var out=new LinkedHashMap<String,Object>();
            out.put("entryMode",cfg.getOrDefault("app_entry_mode","INVITE_FIRST"));
            out.put("inviteGateTitle",cfg.getOrDefault("invite_gate_title","欢迎进入专属俱乐部空间"));
            out.put("inviteGateSubtitle",cfg.getOrDefault("invite_gate_subtitle","输入俱乐部邀请码直达门店，或先浏览官方直营体验站"));
            out.put("officialDemoEnabled",!"0".equals(cfg.getOrDefault("official_demo_enabled","1")));
            out.put("officialDemoCardTitle",cfg.getOrDefault("official_demo_card_title","官方直营体验空间"));
            out.put("officialDemoCardDesc",cfg.getOrDefault("official_demo_card_desc","官方示范价目、9秒声线与完整下单流程体验"));
            out.put("maintenanceEnabled","1".equals(cfg.getOrDefault("maintenance_enabled","0")));
            out.put("maintenanceMessage",cfg.getOrDefault("maintenance_message","系统维护中，请稍后重试"));
            return out;
        });
    }

    record AppSettingsSave(@NotBlank String entryMode,@NotBlank @Size(max=80) String inviteGateTitle,
                           @Size(max=200) String inviteGateSubtitle,boolean officialDemoEnabled,
                           @NotBlank @Size(max=64) String officialDemoCardTitle,
                           @Size(max=200) String officialDemoCardDesc,
                           Boolean maintenanceEnabled,@Size(max=200) String maintenanceMessage) {}
    @PostMapping("/app/settings/save") @PlatformAccess("A10.write")
    Api<?> saveAppSettings(@Valid @RequestBody AppSettingsSave req) {
        require(Set.of("INVITE_FIRST","DIRECT_DEMO").contains(req.entryMode())
            && (!"DIRECT_DEMO".equals(req.entryMode()) || req.officialDemoEnabled()),40000);
        for(String text:List.of(req.inviteGateTitle(),req.officialDemoCardTitle(),
            Objects.toString(req.inviteGateSubtitle(),""),Objects.toString(req.officialDemoCardDesc(),"")))
            OpsSubjects.publicText(text);
        return web.superAdminWrite("manage.app.settings",req,()->{
            // Legacy clients may echo the snapshot, but only the A1 confirmation flow can mutate maintenance.
            if(req.maintenanceEnabled()!=null)require((req.maintenanceEnabled()?"1":"0").equals(
                db.one("SELECT config_value FROM plat_system_config WHERE config_key='maintenance_enabled' FOR SHARE").get("config_value")),40302);
            if(req.maintenanceMessage()!=null)require(req.maintenanceMessage().equals(
                db.one("SELECT config_value FROM plat_system_config WHERE config_key='maintenance_message' FOR SHARE").get("config_value")),40302);
            Map<String,String> updates=Map.of(
                "app_entry_mode",req.entryMode(),
                "invite_gate_title",req.inviteGateTitle().strip(),
                "invite_gate_subtitle",req.inviteGateSubtitle()==null?"":req.inviteGateSubtitle().strip(),
                "official_demo_enabled",req.officialDemoEnabled()?"1":"0",
                "official_demo_card_title",req.officialDemoCardTitle().strip(),
                "official_demo_card_desc",req.officialDemoCardDesc()==null?"":req.officialDemoCardDesc().strip()
            );
            for(var e:updates.entrySet()) {
                db.update("""
                    INSERT INTO plat_system_config(config_key,config_value,value_type,remark,updated_by)
                    VALUES(?,?,'STRING','',?)
                    ON DUPLICATE KEY UPDATE config_value=VALUES(config_value),updated_by=VALUES(updated_by)
                    """,e.getKey(),e.getValue(),web.actor());
            }
            return Map.of("saved",true,"entryMode",req.entryMode());
        });
    }
}
