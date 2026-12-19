package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** Platform Console Operations CRUD & Batch Management (Users, Orders, Channels, App Releases & Hot Patches). */
@RestController
@RequestMapping("/platform-api/v1/ops/manage")
class PlatformConsoleController {
    private static final Set<String> CHANNEL_KEYS=Set.of(
        "SMS_ALIYUN","PUSH_JPUSH","OAUTH_WECHAT","OAUTH_QQ","OAUTH_APPLE","PAY_WECHAT_ISV");
    private static final Set<String> CLIENTS=Set.of("APP_ANDROID","APP_IOS","APP_HARMONY");
    private static final String PAYMENT="PAY_WECHAT_ISV";
    private static final Map<String,Set<String>> CHANNEL_CONFIG=Map.of(
        "SMS_ALIYUN",Set.of("provider","signName","templateLogin","templateReset","templateDelete","templateOauthBind"),
        "PUSH_JPUSH",Set.of("provider","appKey","huaweiAppId","xiaomiAppId","oppoAppId","vivoAppId","honorAppId"),
        "OAUTH_WECHAT",Set.of("provider","appId","callbackOrigin"),
        "OAUTH_QQ",Set.of("provider","appId","callbackOrigin"),
        "OAUTH_APPLE",Set.of("provider","servicesId","teamId","keyId","callbackOrigin"),
        PAYMENT,Set.of("provider","spMchid","spAppid","certSerialNo","notifyOrigin"));
    private static final Map<String,String> CHANNEL_PROVIDER=Map.of(
        "SMS_ALIYUN","aliyun","PUSH_JPUSH","jpush","OAUTH_WECHAT","wechat","OAUTH_QQ","qq","OAUTH_APPLE","apple",
        PAYMENT,"WECHAT_ISV_PS");
    private static final Map<String,Set<String>> CHANNEL_SECRETS=Map.of(
        "SMS_ALIYUN",Set.of("accessKeyId","accessKeySecret"),"PUSH_JPUSH",Set.of("masterSecret"),
        "OAUTH_WECHAT",Set.of("appSecret"),"OAUTH_QQ",Set.of("appKey"),"OAUTH_APPLE",Set.of("clientSecret"),
        PAYMENT,Set.of());
    private static final Set<String> RELEASE_MODES=Set.of("OPTIONAL","MANDATORY");
    private static final Set<String> ITEM_STATUSES=Set.of("DRAFT","ACTIVE","DISABLED");
    private static final Set<String> PATCH_KINDS=Set.of("CONFIG","NATIVE_PATCH");

    private final PlatformSession web;
    private final Db db;
    private final AccountSecrets secrets;
    private final Environment env;
    private final ObjectMapper json;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();
    private final SecureRandom random=new SecureRandom();

    PlatformConsoleController(PlatformSession web,Db db,AccountSecrets secrets,Environment env,ObjectMapper json) {
        this.web=web;this.db=db;this.secrets=secrets;this.env=env;this.json=json;
    }

    // ==================== 1. Users Management (CRUD & Batch) ====================

    record UserBatch(@NotEmpty @Size(max=50) List<@NotBlank @Pattern(regexp="[1-9][0-9]{0,18}") String> userIds,
                     @NotBlank String action,String ageStatus) {}
    record UserSave(String userId,
                    @Pattern(regexp="1[3-9][0-9]{9}") String phone,
                    @Pattern(regexp="[0-9]{7,8}") String shortId,
                    @Size(max=72) String password,
                    String status,
                    @Size(max=128) String currentPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    record UserDelete(@NotEmpty @Size(max=50) List<@NotBlank @Pattern(regexp="[1-9][0-9]{0,18}") String> userIds) {}

    @GetMapping("/users") @PlatformAccess("A1.read")
    Api<?> users(@RequestParam(defaultValue="") String q,
                 @RequestParam(defaultValue="") String status,
                 @RequestParam(defaultValue="") String ageStatus,
                 @RequestParam(defaultValue="0") long clubId,
                 @RequestParam(defaultValue="1") int page,
                 @RequestParam(defaultValue="20") int size) {
        require(page>=1 && page<=100000 && size>=1 && size<=100 && clubId>=0,40000);
        require(q.matches("[0-9]{0,19}"),40000);
        require(status.isEmpty() || Set.of("ACTIVE","FROZEN","PLAT_PAUSED","PLAT_BANNED","DELETED").contains(status),40000);
        require(ageStatus.isEmpty() || Set.of("UNKNOWN","MINOR","ADULT_VERIFIED").contains(ageStatus),40000);
        return web.read("manage.users",()->{
            var where=new StringBuilder(" WHERE 1=1");
            var args=new ArrayList<Object>();
            if(!q.isBlank()) {
                // Public proxy access logs may include the URI. Real phone search stays in the
                // authenticated catalog POST body; this legacy GET matches only numeric IDs.
                where.append(" AND (u.boss_short_id LIKE ? OR CAST(u.user_id AS CHAR)=?)");
                args.add(q+"%");args.add(q);
            }
            if(!status.isEmpty()) { where.append(" AND u.account_status=?"); args.add(status); }
            if(!ageStatus.isEmpty()) { where.append(" AND u.age_status=?"); args.add(ageStatus); }
            if(clubId>0) {
                where.append(" AND EXISTS(SELECT 1 FROM club_member_binding mb WHERE mb.user_id=u.user_id AND mb.club_id=? AND mb.member_status='JOINED')");
                args.add(clubId);
            }
            long total=db.number("SELECT COUNT(*) FROM usr_account u"+where,args.toArray());
            var sql=new StringBuilder("""
                SELECT u.user_id userId,u.boss_short_id shortId,u.account_status status,u.age_status ageStatus,
                       u.phone_cipher phoneCipher,u.phone_hash phoneHash,u.last_active_club_id lastClubId,
                       DATE_FORMAT(u.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt,
                       (SELECT COUNT(*) FROM club_member_binding m WHERE m.user_id=u.user_id AND m.member_status='JOINED') clubCount,
                       (SELECT COUNT(*) FROM usr_login_session s WHERE s.user_id=u.user_id AND s.revoked_at IS NULL AND s.expires_at>UTC_TIMESTAMP(3)) activeSessions,
                       (SELECT GROUP_CONCAT(o.provider ORDER BY o.provider SEPARATOR ',') FROM auth_oauth_binding o WHERE o.user_id=u.user_id) oauthProviders
                  FROM usr_account u
                """).append(where).append(" ORDER BY u.created_at DESC,u.user_id DESC LIMIT ? OFFSET ?");
            var listArgs=new ArrayList<Object>(args);
            listArgs.add(size+1);listArgs.add((page-1)*size);
            var rows=db.list(sql.toString(),listArgs.toArray());
            boolean hasMore=rows.size()>size;
            if(hasMore)rows.removeLast();
            var items=new ArrayList<Map<String,Object>>();
            for(var r:rows) {
                String masked=secrets.maskedPhone(
                    r.get("phoneCipher")==null?null:r.get("phoneCipher").toString(),
                    r.get("phoneHash")==null?null:r.get("phoneHash").toString());
                var item=new LinkedHashMap<String,Object>();
                item.put("userId",num(r,"userId"));
                item.put("shortId",r.get("shortId").toString());
                item.put("phone",masked);
                item.put("status",r.get("status").toString());
                item.put("ageStatus",r.get("ageStatus").toString());
                item.put("lastClubId",num(r,"lastClubId"));
                item.put("clubCount",num(r,"clubCount"));
                item.put("activeSessions",num(r,"activeSessions"));
                item.put("oauthProviders",r.get("oauthProviders")==null?"":r.get("oauthProviders").toString());
                item.put("createdAt",r.get("createdAt").toString());
                items.add(item);
            }
            return Map.of("items",items,"total",total,"page",page,"hasMore",hasMore);
        });
    }

    @PostMapping("/users/save") @PlatformAccess("A1.write")
    Api<?> saveUser(@Valid @RequestBody UserSave req) {
        web.requireSuperAdmin();
        boolean editing=req.userId()!=null;
        long targetId=editing?identifier(req.userId()):0L;
        require(req.status()==null || Set.of("ACTIVE","FROZEN").contains(req.status()),40000);
        boolean hasPassword=req.password()!=null;
        boolean hasPhone=req.phone()!=null;
        boolean credential=!editing || hasPassword;
        if(editing) {
            // Initial provisioning is not authority to change a real account's recovery factor.
            require(!hasPhone && req.shortId()==null,40302);
            require(hasPassword || req.status()!=null,40000);
        } else require(hasPhone && hasPassword,40000);
        if(credential) {
            require(req.currentPassword()!=null && !req.currentPassword().isBlank(),40302);
            require(secrets.configured(),50300);
            int len=req.password().getBytes(StandardCharsets.UTF_8).length;
            require(!req.password().isBlank() && len>=8 && len<=72
                && StandardCharsets.UTF_8.newEncoder().canEncode(req.password())
                && req.password().chars().noneMatch(Character::isISOControl)
                && !req.password().equals(req.currentPassword()),40000);
        } else require(req.currentPassword()==null,40000);

        // Only keyed digests bind sensitive input to the receipt. Never keep the operator
        // confirmation, a clear login identifier or either password in the intent or result.
        String phoneMac=hasPhone?HexFormat.of().formatHex(secrets.mac("user-intent-phone",req.phone())):"";
        String passMac=hasPassword?HexFormat.of().formatHex(secrets.mac("user-intent-pass",req.password())):"";
        var safeIntent=Map.of("editing",editing,"userId",Long.toString(targetId),
            "shortId",Objects.toString(req.shortId(),""),"status",Objects.toString(req.status(),""),
            "phoneMac",phoneMac,"passMac",passMac);
        java.util.function.Supplier<Object> work=()->{
            if(!editing) {
                String phoneHash=secrets.phoneHash(req.phone());
                require(db.find("SELECT 1 FROM usr_account WHERE phone_hash=? FOR SHARE",phoneHash)==null,40907);
                String shortId=req.shortId()!=null?req.shortId():generateShortId();
                require(db.find("SELECT 1 FROM usr_account WHERE boss_short_id=? FOR SHARE",shortId)==null,40907);
                long uid=id();
                String nextStatus=Objects.toString(req.status(),"ACTIVE");
                db.update("""
                    INSERT INTO usr_account(user_id,boss_short_id,phone_cipher,phone_hash,password_hash,age_status,account_status)
                    VALUES(?,?,?,?,?,'UNKNOWN',?)
                    """,uid,shortId,secrets.encrypt("phone:"+phoneHash,req.phone()),phoneHash,passwords.encode(req.password()),nextStatus);
                return Map.of("userId",uid,"shortId",shortId,"status",nextStatus,"created",true);
            }
            var cur=db.find("""
                SELECT boss_short_id,account_status,age_status,id_card_hash,real_name_cipher,verified_wechat_cipher
                FROM usr_account WHERE user_id=? FOR UPDATE
                """,targetId);
            require(cur!=null,40400);
            String oldStatus=cur.get("account_status").toString();
            require(Set.of("ACTIVE","FROZEN").contains(oldStatus) && !closurePending(targetId),40907);
            String nextStatus=Objects.toString(req.status(),oldStatus);
            if(hasPassword) {
                require("UNKNOWN".equals(cur.get("age_status")) && "".equals(cur.get("id_card_hash"))
                    && "".equals(cur.get("real_name_cipher")) && "".equals(cur.get("verified_wechat_cipher"))
                    && !protectedIdentity(targetId),40302);
                // A password reset is not a way to restore a suspended account.
                require(oldStatus.equals(nextStatus),40907);
                db.update("UPDATE usr_account SET password_hash=? WHERE user_id=?",passwords.encode(req.password()),targetId);
            }
            if(!oldStatus.equals(nextStatus))
                db.update("UPDATE usr_account SET account_status=? WHERE user_id=?",nextStatus,targetId);
            if(hasPassword || "FROZEN".equals(nextStatus)) revokeSessions(targetId);
            return Map.of("userId",targetId,"shortId",cur.get("boss_short_id").toString(),"status",nextStatus,"created",false);
        };
        String resource=editing?"manage.users."+targetId:"manage.users.create";
        return credential?web.confirmedWrite(resource,safeIntent,req.currentPassword(),web::requireSuperAdmin,work)
            :web.superAdminWrite(resource,safeIntent,work);
    }

    // Account locks are already held by callers. SERIALIZABLE shared locks keep identity
    // assignment and A11 request creation from racing a credential decision.
    private boolean protectedIdentity(long uid) {
        return db.find("SELECT 1 FROM club_tenant WHERE owner_user_id=? LIMIT 1 FOR SHARE",uid)!=null
            || db.find("SELECT 1 FROM club_staff WHERE user_id=? LIMIT 1 FOR SHARE",uid)!=null
            || db.find("SELECT 1 FROM club_player_profile WHERE user_id=? LIMIT 1 FOR SHARE",uid)!=null
            || db.find("SELECT 1 FROM gov_operator WHERE actor=? FOR SHARE",uid)!=null
            || db.find("SELECT 1 FROM plat_closure_operator WHERE operator_user_id=? FOR SHARE",uid)!=null
            || db.find("SELECT 1 FROM plat_web_admin WHERE legacy_governance_actor=? FOR SHARE",uid)!=null
            || db.find("SELECT 1 FROM auth_oauth_binding WHERE user_id=? LIMIT 1 FOR SHARE",uid)!=null
            || db.find("SELECT 1 FROM usr_merchant_intake WHERE user_id=? LIMIT 1 FOR SHARE",uid)!=null;
    }

    private boolean closurePending(long uid) {
        return db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=? FOR SHARE",uid)!=null;
    }

    private void revokeSessions(long uid) {
        db.update("UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL",uid);
    }

    @PostMapping("/users/delete") @PlatformAccess("A1.write")
    Api<?> deleteUsers(@Valid @RequestBody UserDelete req) {
        var ids=req.userIds().stream().map(PlatformConsoleController::identifier).distinct().sorted().toList();
        require(ids.size()==req.userIds().size(),40000);
        // This is a referral, not a lifecycle transition. A11 owns consent, disposition,
        // historical evidence, phone tombstones and retired OAuth subjects.
        return web.superAdminWrite("manage.users.closure-referral",Map.of("userIds",ids),()->{
            int closureRequired=0,alreadyClosed=0,protectedCount=0,missing=0;
            for(long uid:ids) {
                var u=db.find("SELECT account_status FROM usr_account WHERE user_id=? FOR SHARE",uid);
                if(u==null) missing++;
                else if("DELETED".equals(u.get("account_status"))) alreadyClosed++;
                else if(protectedIdentity(uid)) protectedCount++;
                else closureRequired++;
            }
            return Map.of("action","REFER_TO_A11","requested",ids.size(),"closureRequired",closureRequired,
                "alreadyClosed",alreadyClosed,"protected",protectedCount,"missing",missing);
        });
    }

    private String generateShortId() {
        for(int i=0;i<40;i++) {
            String candidate=String.valueOf(1_000_000+random.nextInt(9_000_000));
            if("1234567890".contains(candidate) || "9876543210".contains(candidate)
                || candidate.chars().distinct().count()==1) continue;
            if(db.find("SELECT 1 FROM usr_account WHERE boss_short_id=?",candidate)==null) return candidate;
        }
        throw fail(50300);
    }

    @PostMapping("/users/batch") @PlatformAccess("A1.write")
    Api<?> batchUsers(@Valid @RequestBody UserBatch req) {
        // Age and identity evidence remain exclusively under GovernanceIntake.
        require(!"SET_AGE_STATUS".equals(req.action()),40302);
        require(Set.of("FREEZE","UNFREEZE","REVOKE_SESSIONS").contains(req.action()) && req.ageStatus()==null,40000);
        var ids=req.userIds().stream().map(PlatformConsoleController::identifier).distinct().sorted().toList();
        require(ids.size()==req.userIds().size(),40000);
        return web.superAdminWrite("manage.users.batch",req,()->{
            int affected=0;
            for(long uid:ids) {
                var u=db.find("SELECT account_status FROM usr_account WHERE user_id=? FOR UPDATE",uid);
                if(u==null || "DELETED".equals(u.get("account_status")) || closurePending(uid))continue;
                switch(req.action()) {
                    // A3-B PAUSE/BAN are separate, versioned holds. Never replace them with
                    // a generic FROZEN state that this A1 endpoint could subsequently lift.
                    case "FREEZE" -> {
                        boolean guarded=db.number("SELECT COUNT(*) FROM club_tenant WHERE owner_user_id=? AND club_status<>'CLOSED'",uid)>0
                            || db.number("SELECT COUNT(*) FROM usr_player_global_busy_state WHERE user_id=? AND active_serving_count>0",uid)>0
                            || db.number("SELECT COUNT(*) FROM gov_operator WHERE actor=? AND revoked_at IS NULL",uid)>0;
                        if(!guarded) {
                            int changed=db.update("UPDATE usr_account SET account_status='FROZEN' WHERE user_id=? AND account_status='ACTIVE'",uid);
                            if(changed==1) revokeSessions(uid);
                            affected+=changed;
                        }
                    }
                    case "UNFREEZE" ->
                        affected+=db.update("UPDATE usr_account SET account_status='ACTIVE' WHERE user_id=? AND account_status='FROZEN'",uid);
                    case "REVOKE_SESSIONS" ->
                        affected+=db.update("UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL",uid);
                }
            }
            return Map.of("action",req.action(),"requested",ids.size(),"affected",affected);
        });
    }

    // ==================== 2. Global Orders & Refunds Overview ====================

    record OrderBatch(@NotEmpty @Size(max=50) List<@NotBlank @Pattern(regexp="[1-9][0-9]{0,18}") String> orderIds,
                      @NotBlank String action) {}

    @GetMapping("/orders") @PlatformAccess("A1.read")
    Api<?> orders(@RequestParam(defaultValue="") String q,
                  @RequestParam(defaultValue="") String status,
                  @RequestParam(defaultValue="0") long clubId,
                  @RequestParam(defaultValue="REAL") String source,
                  @RequestParam(defaultValue="1") int page,
                  @RequestParam(defaultValue="20") int size) {
        require(page>=1 && page<=100000 && size>=1 && size<=100 && clubId>=0 && q.matches("[A-Za-z0-9_-]{0,32}"),40000);
        require(Set.of("REAL","DEMO","ALL").contains(source),40000);
        require(status.isEmpty() || Set.of("WAIT_PAY","CANCELLED","WAIT_GRAB","SERVING","WAIT_CONFIRM","WAIT_ACCEPT","COMPLETED","REFUNDED").contains(status),40000);
        return web.read("manage.orders",()->{
            if("REAL".equals(source)) {
                var where=new StringBuilder("""
                      FROM trd_order o
                      JOIN club_tenant c ON c.club_id=o.club_id
                      JOIN usr_account u ON u.user_id=o.customer_user_id
                     WHERE 1=1
                    """);
                var args=new ArrayList<Object>();
                if(!q.isBlank()) {
                    where.append(" AND (o.order_no LIKE ? ESCAPE '!' OR u.boss_short_id=?)");
                    args.add(q.replace("_","!_")+"%");args.add(q);
                }
                if(!status.isEmpty()) { where.append(" AND o.order_status=?"); args.add(status); }
                if(clubId>0) { where.append(" AND o.club_id=?"); args.add(clubId); }
                long total=db.number("SELECT COUNT(*) "+where,args.toArray());
                var sql=new StringBuilder("""
                    SELECT o.order_id orderId,o.order_no orderNo,o.club_id clubId,c.club_name clubName,
                           u.boss_short_id buyerShortId,o.order_mode orderMode,0 isDemo,
                           COALESCE(JSON_UNQUOTE(JSON_EXTRACT(o.product_snapshot_json,'$.title')),
                                    JSON_UNQUOTE(JSON_EXTRACT(o.product_snapshot_json,'$.productName')),'') productTitle,
                           o.total_amount_cents totalAmountCents,o.vip_discount_cents vipDiscountCents,
                           o.coupon_discount_cents couponDiscountCents,o.pay_amount_cents payAmountCents,
                           o.refunded_online_cents refundedCents,o.platform_fee_expected_cents feeCents,
                           o.order_status status,o.settled_status settledStatus,
                           DATE_FORMAT(o.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                    """).append(where).append(" ORDER BY o.created_at DESC,o.order_id DESC LIMIT ? OFFSET ?");
                var listArgs=new ArrayList<Object>(args);
                listArgs.add(size+1);listArgs.add((page-1)*size);
                var rows=db.list(sql.toString(),listArgs.toArray());
                boolean hasMore=rows.size()>size;
                if(hasMore)rows.removeLast();
                return Map.of("items",rows,"total",total,"page",page,"hasMore",hasMore);
            }
            var sub=new StringBuilder();
            var args=new ArrayList<Object>();
            if("ALL".equals(source)) {
                sub.append("""
                    SELECT o.order_id orderId,o.order_no orderNo,o.club_id clubId,c.club_name clubName,
                           u.boss_short_id buyerShortId,o.order_mode orderMode,0 isDemo,
                           COALESCE(JSON_UNQUOTE(JSON_EXTRACT(o.product_snapshot_json,'$.title')),
                                    JSON_UNQUOTE(JSON_EXTRACT(o.product_snapshot_json,'$.productName')),'') productTitle,
                           o.total_amount_cents totalAmountCents,o.vip_discount_cents vipDiscountCents,
                           o.coupon_discount_cents couponDiscountCents,o.pay_amount_cents payAmountCents,
                           o.refunded_online_cents refundedCents,o.platform_fee_expected_cents feeCents,
                           o.order_status status,o.settled_status settledStatus,o.created_at sortAt,
                           DATE_FORMAT(o.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                      FROM trd_order o JOIN club_tenant c ON c.club_id=o.club_id JOIN usr_account u ON u.user_id=o.customer_user_id
                     WHERE 1=1
                    """);
                if(!q.isBlank()) { sub.append(" AND (o.order_no LIKE ? ESCAPE '!' OR u.boss_short_id=?)"); args.add(q.replace("_","!_")+"%"); args.add(q); }
                if(!status.isEmpty()) { sub.append(" AND o.order_status=?"); args.add(status); }
                if(clubId>0) { sub.append(" AND o.club_id=?"); args.add(clubId); }
                sub.append(" UNION ALL ");
            }
            sub.append("""
                SELECT d.order_id orderId,CONCAT('DEMO-',d.order_id) orderNo,d.club_id clubId,c.club_name clubName,
                       u.boss_short_id buyerShortId,'DEMO' orderMode,1 isDemo,
                       d.title productTitle,d.amount_cents totalAmountCents,0 vipDiscountCents,
                       d.coupon_discount_cents couponDiscountCents,d.amount_cents payAmountCents,
                       d.returned_cents refundedCents,0 feeCents,d.status status,'DEMO' settledStatus,d.created_at sortAt,
                       DATE_FORMAT(d.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                  FROM demo_order d JOIN club_tenant c ON c.club_id=d.club_id JOIN usr_account u ON u.user_id=d.buyer
                 WHERE 1=1
                """);
            if(!q.isBlank()) { sub.append(" AND (CONCAT('DEMO-',d.order_id) LIKE ? ESCAPE '!' OR u.boss_short_id=?)"); args.add(q.replace("_","!_")+"%"); args.add(q); }
            if(!status.isEmpty()) { sub.append(" AND d.status=?"); args.add(status); }
            if(clubId>0) { sub.append(" AND d.club_id=?"); args.add(clubId); }
            long total=db.number("SELECT COUNT(*) FROM ("+sub+") t",args.toArray());
            var listArgs=new ArrayList<Object>(args);
            listArgs.add(size+1);listArgs.add((page-1)*size);
            var rows=db.list("""
                SELECT orderId,orderNo,clubId,clubName,buyerShortId,orderMode,isDemo,productTitle,
                       totalAmountCents,vipDiscountCents,couponDiscountCents,payAmountCents,
                       refundedCents,feeCents,status,settledStatus,createdAt
                  FROM ("""+sub+") t ORDER BY sortAt DESC,orderId DESC LIMIT ? OFFSET ?",listArgs.toArray());
            boolean hasMore=rows.size()>size;
            if(hasMore)rows.removeLast();
            return Map.of("items",rows,"total",total,"page",page,"hasMore",hasMore);
        });
    }

    @PostMapping("/orders/batch") @PlatformAccess("A1.write")
    Api<?> batchOrders(@Valid @RequestBody OrderBatch req) {
        require(Set.of("CANCEL","CANCEL_DEMO","DELETE_DEMO").contains(req.action()),40000);
        var ids=req.orderIds().stream().map(PlatformConsoleController::identifier).distinct().sorted().toList();
        require(ids.size()==req.orderIds().size(),40000);
        return web.superAdminWrite("manage.orders.batch",req,()->{
            int affected=0;
            for(long oid:ids) {
                if("CANCEL_DEMO".equals(req.action())) {
                    int changed=db.update("""
                        UPDATE demo_order SET status='CANCELLED'
                         WHERE club_id=1 AND order_id=? AND status='WAIT_PAY' AND paid_at IS NULL
                        """,oid);
                    if(changed==1) { Trade.releaseCoupon(db,1L,oid,true); affected++; }
                    continue;
                }
                if("DELETE_DEMO".equals(req.action())) {
                    var d=db.find("SELECT status FROM demo_order WHERE club_id=1 AND order_id=? FOR UPDATE",oid);
                    if(d!=null && Set.of("WAIT_PAY","CANCELLED","COMPLETED","REFUNDED").contains(d.get("status"))) {
                        db.update("DELETE FROM demo_event WHERE club_id=1 AND order_id=?",oid);
                        db.update("DELETE FROM demo_complaint WHERE club_id=1 AND order_id=?",oid);
                        db.update("DELETE FROM demo_refund WHERE club_id=1 AND order_id=?",oid);
                        db.update("DELETE FROM plat_order_note WHERE club_id=1 AND order_id=? AND is_demo=1",oid);
                        affected+=db.update("DELETE FROM demo_order WHERE club_id=1 AND order_id=?",oid);
                    }
                    continue;
                }
                var o=db.find("SELECT club_id FROM trd_order WHERE order_id=? FOR UPDATE",oid);
                if(o==null)continue;
                long clubId=num(o,"club_id");
                if(db.find("SELECT 1 FROM payment_attempt WHERE club_id=? AND order_id=? AND occupied=1 FOR UPDATE",clubId,oid)!=null)continue;
                int changed=db.update("""
                    UPDATE trd_order o SET order_status='CANCELLED'
                     WHERE o.club_id=? AND o.order_id=? AND o.order_status='WAIT_PAY'
                       AND o.paid_at IS NULL AND o.paid_attempt_no IS NULL AND o.paid_config_version IS NULL
                       AND NOT EXISTS (SELECT 1 FROM payment_attempt p WHERE p.club_id=o.club_id
                                       AND p.order_id=o.order_id AND p.occupied=1)
                    """+Trade.NO_OPEN_PAY_SQL,clubId,oid);
                if(changed==1) {
                    Trade.releaseCoupon(db,clubId,oid,false);
                    affected++;
                }
            }
            return Map.of("action",req.action(),"requested",ids.size(),"affected",affected);
        });
    }

    // ==================== 3. Clubs Quick Edit & Batch Operations ====================

    record ClubSave(@NotBlank @Pattern(regexp="[1-9][0-9]{0,18}") String clubId,
                    @NotBlank @Size(max=64) String clubName,
                    @Size(max=500) String noticeText) {}
    record ClubBatch(@NotEmpty @Size(max=50) List<@NotBlank @Pattern(regexp="[1-9][0-9]{0,18}") String> clubIds,
                     @NotBlank String action,@Size(max=500) String noticeText) {}

    @PostMapping("/clubs/save") @PlatformAccess("A3.write")
    Api<?> saveClub(@Valid @RequestBody ClubSave req) {
        long cid=identifier(req.clubId());
        String name=req.clubName().strip();
        require(!name.isEmpty() && name.length()<=64 && !name.contains("\n"),40000);
        OpsSubjects.publicText(name);
        String notice=req.noticeText()==null?null:req.noticeText().strip();
        if(notice!=null) OpsSubjects.publicText(notice);
        return web.superAdminWrite("manage.clubs."+cid,req,()->{
            var c=db.find("SELECT is_official_demo,club_status FROM club_tenant WHERE club_id=? FOR UPDATE",cid);
            require(c!=null,40400);
            require(!flag(c,"is_official_demo"),40302);
            require(!"CLOSED".equals(c.get("club_status")),40907);
            if(notice!=null) {
                db.update("""
                    UPDATE club_tenant SET club_name=?,notice_text=?,lifecycle_revision=lifecycle_revision+1
                     WHERE club_id=?
                    """,name,notice,cid);
            } else {
                db.update("""
                    UPDATE club_tenant SET club_name=?,lifecycle_revision=lifecycle_revision+1
                     WHERE club_id=?
                    """,name,cid);
            }
            return Map.of("clubId",cid,"clubName",name,"noticeUpdated",notice!=null);
        });
    }

    @PostMapping("/clubs/batch") @PlatformAccess("A3.write")
    Api<?> batchClubs(@Valid @RequestBody ClubBatch req) {
        // Whole-store lifecycle suspension must not bypass the V055 trusted-writer boundary.
        require(!Set.of("PAUSE","RESUME").contains(req.action()),40302);
        require("UPDATE_NOTICE".equals(req.action()) && req.noticeText()!=null,40000);
        var ids=req.clubIds().stream().map(PlatformConsoleController::identifier).distinct().sorted().toList();
        require(ids.size()==req.clubIds().size(),40000);
        return web.superAdminWrite("manage.clubs.batch",req,()->{
            int affected=0;
            for(long cid:ids) {
                var c=db.find("SELECT is_official_demo,club_status FROM club_tenant WHERE club_id=? FOR UPDATE",cid);
                if(c==null || flag(c,"is_official_demo") || "CLOSED".equals(c.get("club_status")))continue;
                affected+=db.update("UPDATE club_tenant SET notice_text=? WHERE club_id=?",req.noticeText().trim(),cid);
            }
            return Map.of("action",req.action(),"requested",ids.size(),"affected",affected);
        });
    }

    // ==================== 4. External Channels (SMS / Push / OAuth / Pay) ====================

    record ChannelSave(@NotBlank String channelKey,@NotNull Boolean enabled,
                       @NotNull Map<String,String> config,Map<String,String> secrets,
                       @Size(max=255) String remark) {
        @Override public String toString(){return "[REDACTED]";}
    }
    record ChannelBatch(@NotEmpty @Size(max=10) List<@NotBlank String> channelKeys,@NotNull Boolean enabled) {}

    private boolean envReady(String key) {
        return switch(key) {
            case "SMS_ALIYUN" -> AliyunSmsGateway.configured(env);
            case "PUSH_JPUSH" -> !env.getProperty("delta.push.jpush.app-key","").isBlank();
            case "OAUTH_WECHAT" -> Boolean.parseBoolean(env.getProperty("delta.oauth.wechat.enabled","false"))
                && !env.getProperty("delta.oauth.wechat.id","").isBlank();
            case "OAUTH_QQ" -> Boolean.parseBoolean(env.getProperty("delta.oauth.qq.enabled","false"))
                && !env.getProperty("delta.oauth.qq.id","").isBlank();
            case "OAUTH_APPLE" -> Boolean.parseBoolean(env.getProperty("delta.oauth.apple.enabled","false"))
                && !env.getProperty("delta.oauth.apple.id","").isBlank();
            case "PAY_WECHAT_ISV" -> !env.getProperty("delta.wechat.sp-mchid","").isBlank();
            default -> false;
        };
    }

    @GetMapping("/channels") @PlatformAccess("A12.read")
    Api<?> channels() {
        return web.read("manage.channels",()->{
            var rows=db.list("""
                SELECT channel_key channelKey,display_name displayName,category,enabled,config_json configJson,
                       secret_configured secretConfigured,remark,
                       DATE_FORMAT(updated_at,'%Y-%m-%dT%H:%i:%sZ') updatedAt
                  FROM plat_channel_setting ORDER BY FIELD(category,'SMS','PUSH','OAUTH','PAYMENT'),channel_key
                """);
            var items=new ArrayList<Map<String,Object>>();
            for(var r:rows) {
                String k=r.get("channelKey").toString();
                var item=new LinkedHashMap<String,Object>();
                item.put("channelKey",k);
                item.put("displayName",r.get("displayName").toString());
                item.put("category",r.get("category").toString());
                item.put("enabled",flag(r,"enabled"));
                item.put("secretConfigured",flag(r,"secretConfigured"));
                item.put("envReady",envReady(k));
                item.put("config",publicConfig(k,OpsPolicy.parse(r.get("configJson"),Map.class),false));
                item.put("runtimeActivation",false);
                item.put("remark",r.get("remark").toString());
                item.put("updatedAt",r.get("updatedAt").toString());
                items.add(item);
            }
            var smsLogs=db.list("""
                SELECT issue_id issueId,purpose,state,COALESCE(biz_id,'') bizId,check_seq checkSeq,
                       DATE_FORMAT(issued_at,'%Y-%m-%dT%H:%i:%sZ') issuedAt
                  FROM auth_sms_delivery ORDER BY issued_at DESC LIMIT 20
                """);
            var pushLogs=db.list("""
                SELECT delivery_id deliveryId,club_id clubId,category,state,attempts,
                       DATE_FORMAT(created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                  FROM push_delivery ORDER BY delivery_id DESC LIMIT 20
                """);
            var oauthStats=db.list("""
                SELECT provider,COUNT(*) total FROM auth_oauth_binding GROUP BY provider ORDER BY provider
                """);
            long activePushDevices=db.number("SELECT COUNT(*) FROM push_device WHERE revoked_at IS NULL AND verified_at IS NOT NULL");
            return Map.of("items",items,"smsLogs",smsLogs,"pushLogs",pushLogs,
                "oauthStats",oauthStats,"activePushDevices",activePushDevices,"accountKeyReady",secrets.configured());
        });
    }

    @PostMapping("/channels/save") @PlatformAccess("A12.write")
    Api<?> saveChannel(@Valid @RequestBody ChannelSave req) {
        String channel=req.channelKey();
        require(CHANNEL_KEYS.contains(channel),40000);
        require(!PAYMENT.equals(channel) || !req.enabled() && (req.secrets()==null || req.secrets().isEmpty()),40302);
        var config=publicConfig(channel,req.config(),true);
        var clean=new TreeMap<String,String>();
        if(req.secrets()!=null && !req.secrets().isEmpty()) {
            var keys=CHANNEL_SECRETS.get(channel);
            require(!keys.isEmpty() && req.secrets().keySet().equals(keys),40000);
            for(var e:req.secrets().entrySet()) {
                String value=e.getValue();
                require(value!=null && !value.isBlank() && value.length()<=512,40000);
                clean.put(e.getKey(),value.strip());
            }
        }
        String remark=req.remark()==null?"":req.remark().strip();
        // Do not echo or persist the same secret through an otherwise public field.
        require(clean.values().stream().noneMatch(v->remark.contains(v) || config.containsValue(v)),40000);
        String secretJson=clean.isEmpty()?null:encodeJson(clean);
        String commitment=secretJson==null?"":HexFormat.of().formatHex(secrets.mac("channel-intent:"+channel,secretJson));
        var safeIntent=Map.of("channelKey",channel,"enabled",req.enabled(),"config",config,
            "secretCommitment",commitment,"remark",remark);
        return web.superAdminWrite("manage.channels."+channel,safeIntent,()->{
            var cur=db.find("SELECT secret_configured,secret_cipher FROM plat_channel_setting WHERE channel_key=? FOR UPDATE",channel);
            require(cur!=null,40400);
            boolean hasSecret=flag(cur,"secret_configured");
            String cipher=cur.get("secret_cipher")==null?null:cur.get("secret_cipher").toString();
            if(secretJson!=null) {
                cipher=secrets.encrypt("channel:"+channel,secretJson);
                hasSecret=true;
            }
            db.update("""
                UPDATE plat_channel_setting
                   SET enabled=?,config_json=?,secret_configured=?,secret_cipher=?,remark=?,updated_by=?
                 WHERE channel_key=?
                """,req.enabled(),encodeJson(config),hasSecret,cipher,remark,web.actor(),channel);
            return Map.of("channelKey",channel,"enabled",req.enabled(),"secretConfigured",hasSecret,"runtimeActivation",false);
        });
    }

    @PostMapping("/channels/batch") @PlatformAccess("A12.write")
    Api<?> batchChannels(@Valid @RequestBody ChannelBatch req) {
        var keys=req.channelKeys().stream().distinct().sorted().toList();
        require(keys.size()==req.channelKeys().size() && CHANNEL_KEYS.containsAll(keys),40000);
        require(!req.enabled() || !keys.contains(PAYMENT),40302);
        return web.superAdminWrite("manage.channels.batch",req,()->{
            int affected=0;
            for(String k:keys) {
                affected+=db.update("UPDATE plat_channel_setting SET enabled=?,updated_by=? WHERE channel_key=?",
                    req.enabled(),web.actor(),k);
            }
            return Map.of("enabled",req.enabled(),"affected",affected,"runtimeActivation",false);
        });
    }

    // ==================== 5. App Releases (Optional + Mandatory) CRUD & Batch ====================

    record ReleaseSave(String releaseId,@NotBlank String clientType,@NotNull @Min(1) Integer versionCode,
                       @NotBlank @Pattern(regexp="[0-9][0-9A-Za-z._-]{0,30}") String versionName,
                       @NotBlank String updateMode,@NotNull @Min(0) Integer minimumCode,
                       @NotNull @Min(0) @Max(10000) Integer rolloutBps,
                       @Size(max=512) String downloadUrl,@Size(max=64) String apkSha256,
                       @NotNull @Min(0) Long apkBytes,@NotBlank @Size(max=600) String notes,
                       @NotBlank String status) {}
    record ReleaseBatch(@NotEmpty @Size(max=50) List<@NotBlank @Pattern(regexp="[1-9][0-9]{0,18}") String> releaseIds,
                        @NotBlank String action) {}

    @GetMapping("/releases") @PlatformAccess("A10.read")
    Api<?> releases(@RequestParam(defaultValue="") String clientType) {
        require(clientType.isEmpty() || CLIENTS.contains(clientType),40000);
        return web.read("manage.releases",()->{
            var sql=new StringBuilder("""
                SELECT release_id releaseId,client_type clientType,version_code versionCode,version_name versionName,
                       update_mode updateMode,minimum_code minimumCode,rollout_bps rolloutBps,
                       download_url downloadUrl,apk_sha256 apkSha256,apk_bytes apkBytes,notes,status,
                       DATE_FORMAT(updated_at,'%Y-%m-%dT%H:%i:%sZ') updatedAt
                  FROM app_release_package
                """);
            var args=new ArrayList<Object>();
            if(!clientType.isEmpty()) { sql.append(" WHERE client_type=?"); args.add(clientType); }
            sql.append(" ORDER BY client_type,version_code DESC LIMIT 100");
            return Map.of("items",db.list(sql.toString(),args.toArray()));
        });
    }

    @PostMapping("/releases/save") @PlatformAccess("A10.write")
    Api<?> saveRelease(@Valid @RequestBody ReleaseSave req) {
        require(CLIENTS.contains(req.clientType()) && RELEASE_MODES.contains(req.updateMode())
            && ITEM_STATUSES.contains(req.status()),40000);
        int minCode=req.minimumCode(), rollout=req.rolloutBps();
        require("MANDATORY".equals(req.updateMode())
            ? minCode>=1 && minCode<=req.versionCode() && rollout==10000 : minCode==0,40000);
        String url=req.downloadUrl()==null?"":req.downloadUrl().trim();
        String sha=req.apkSha256()==null?"":req.apkSha256().trim().toLowerCase(Locale.ROOT);
        if(!url.isEmpty()) require(url.startsWith("https://") && url.length()<=512,40000);
        if(!sha.isEmpty()) require(sha.matches("[0-9a-f]{64}"),40000);
        return web.superAdminWrite("manage.releases.save",req,()->{
            if(AndroidReleaseGate.CLIENT.equals(req.clientType())) AndroidReleaseGate.anchor(db,true);
            boolean exists=req.releaseId()!=null;
            long rid=exists?identifier(req.releaseId()):id();
            if(exists) require(db.find("SELECT 1 FROM app_release_package WHERE release_id=? AND client_type=? FOR UPDATE",
                rid,req.clientType())!=null,40400);
            if("ACTIVE".equals(req.status())) {
                allowRelease(req.clientType(),req.updateMode(),url,sha,req.apkBytes());
                db.update("UPDATE app_release_package SET status='DISABLED' WHERE client_type=? AND status='ACTIVE' AND release_id<>?",
                    req.clientType(),rid);
            }
            if(exists) {
                db.update("""
                    UPDATE app_release_package
                       SET version_code=?,version_name=?,update_mode=?,minimum_code=?,rollout_bps=?,
                           download_url=?,apk_sha256=?,apk_bytes=?,notes=?,status=?
                     WHERE release_id=? AND client_type=?
                    """,req.versionCode(),req.versionName().trim(),req.updateMode(),minCode,rollout,
                    url,sha,req.apkBytes(),req.notes().trim(),req.status(),rid,req.clientType());
            } else {
                db.update("""
                    INSERT INTO app_release_package(release_id,client_type,version_code,version_name,update_mode,
                        minimum_code,rollout_bps,download_url,apk_sha256,apk_bytes,notes,status,created_by)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,rid,req.clientType(),req.versionCode(),req.versionName().trim(),req.updateMode(),
                    minCode,rollout,url,sha,req.apkBytes(),req.notes().trim(),req.status(),web.actor());
            }
            return Map.of("releaseId",rid,"status",req.status());
        });
    }

    @PostMapping("/releases/batch") @PlatformAccess("A10.write")
    Api<?> batchReleases(@Valid @RequestBody ReleaseBatch req) {
        require(Set.of("ACTIVATE","DISABLE","DELETE").contains(req.action()),40000);
        var ids=req.releaseIds().stream().map(PlatformConsoleController::identifier).distinct().sorted().toList();
        require(ids.size()==req.releaseIds().size(),40000);
        if("ACTIVATE".equals(req.action())) require(ids.size()==1,40000);
        return web.superAdminWrite("manage.releases.batch",req,()->{
            AndroidReleaseGate.anchor(db,true);
            int affected=0;
            for(long rid:ids) {
                var row=db.find("""
                    SELECT client_type, update_mode, download_url, apk_sha256, apk_bytes
                      FROM app_release_package WHERE release_id=? FOR UPDATE
                    """,rid);
                if(row==null) {
                    require(!"ACTIVATE".equals(req.action()),40400);
                    continue;
                }
                switch(req.action()) {
                    case "ACTIVATE" -> {
                        allowRelease(row.get("client_type").toString(),row.get("update_mode").toString(),
                            row.get("download_url").toString(),row.get("apk_sha256").toString(),num(row,"apk_bytes"));
                        db.update("UPDATE app_release_package SET status='DISABLED' WHERE client_type=? AND status='ACTIVE' AND release_id<>?",
                            row.get("client_type"),rid);
                        affected+=db.update("UPDATE app_release_package SET status='ACTIVE' WHERE release_id=?",rid);
                    }
                    case "DISABLE" ->
                        affected+=db.update("UPDATE app_release_package SET status='DISABLED' WHERE release_id=?",rid);
                    case "DELETE" ->
                        affected+=db.update("DELETE FROM app_release_package WHERE release_id=?",rid);
                }
            }
            return Map.of("action",req.action(),"affected",affected);
        });
    }

    // ==================== 6. Hot Updates (L1 Config + L2 Native Patch) CRUD & Batch ====================

    record PatchSave(String patchId,@NotBlank String clientType,@NotBlank String patchKind,
                     @NotNull @Min(0) Integer baseVersionCode,@NotNull @Min(1) Integer patchVersion,
                     @NotNull @Min(0) @Max(10000) Integer rolloutBps,
                     @Size(max=512) String downloadUrl,@Size(max=64) String patchSha256,
                     @Size(max=512) String patchSignature,@NotNull @Min(0) Long patchBytes,
                     Map<String,Object> configJson,@NotBlank @Size(max=600) String notes,
                     @NotBlank String status) {}
    record PatchBatch(@NotEmpty @Size(max=50) List<@NotBlank @Pattern(regexp="[1-9][0-9]{0,18}") String> patchIds,
                      @NotBlank String action) {}

    @GetMapping("/patches") @PlatformAccess("A10.read")
    Api<?> patches(@RequestParam(defaultValue="") String patchKind) {
        require(patchKind.isEmpty() || PATCH_KINDS.contains(patchKind),40000);
        return web.read("manage.patches",()->{
            var sql=new StringBuilder("""
                SELECT patch_id patchId,client_type clientType,patch_kind patchKind,base_version_code baseVersionCode,
                       patch_version patchVersion,rollout_bps rolloutBps,download_url downloadUrl,
                       patch_sha256 patchSha256,patch_signature patchSignature,patch_bytes patchBytes,
                       config_json configJson,notes,status,
                       DATE_FORMAT(updated_at,'%Y-%m-%dT%H:%i:%sZ') updatedAt
                  FROM app_hot_patch
                """);
            var args=new ArrayList<Object>();
            if(!patchKind.isEmpty()) { sql.append(" WHERE patch_kind=?"); args.add(patchKind); }
            sql.append(" ORDER BY patch_kind,base_version_code DESC,patch_version DESC LIMIT 100");
            var rows=db.list(sql.toString(),args.toArray());
            var items=new ArrayList<Map<String,Object>>();
            for(var r:rows) {
                var item=new LinkedHashMap<String,Object>(r);
                item.put("configJson",r.get("configJson")==null?Map.of():OpsPolicy.parse(r.get("configJson"),Map.class));
                items.add(item);
            }
            return Map.of("items",items);
        });
    }

    @PostMapping("/patches/save") @PlatformAccess("A10.write")
    Api<?> savePatch(@Valid @RequestBody PatchSave req) {
        require(CLIENTS.contains(req.clientType()) && PATCH_KINDS.contains(req.patchKind())
            && ITEM_STATUSES.contains(req.status()),40000);
        int base="NATIVE_PATCH".equals(req.patchKind())?req.baseVersionCode():0;
        if("NATIVE_PATCH".equals(req.patchKind())) {
            require(base>=1,40000);
            // There is no trusted native patch verification/application contract.
            require(!"ACTIVE".equals(req.status()),40302);
        }
        String url=req.downloadUrl()==null?"":req.downloadUrl().trim();
        String sha=req.patchSha256()==null?"":req.patchSha256().trim().toLowerCase(Locale.ROOT);
        String sig=req.patchSignature()==null?"":req.patchSignature().trim();
        if(!url.isEmpty()) require(url.startsWith("https://"),40000);
        if(!sha.isEmpty()) require(sha.matches("[0-9a-f]{64}"),40000);
        boolean config="CONFIG".equals(req.patchKind());
        if(config) require(url.isEmpty() && sha.isEmpty() && sig.isEmpty() && req.patchBytes()==0,40000);
        String cfgJson=config?encodeJson(hotConfig(req.configJson()==null?Map.of():req.configJson(),true)):null;
        return web.superAdminWrite("manage.patches.save",req,()->{
            AndroidReleaseGate.anchor(db,true);
            boolean exists=req.patchId()!=null;
            long pid=exists?identifier(req.patchId()):id();
            if(exists) require(db.find("""
                SELECT 1 FROM app_hot_patch WHERE patch_id=? AND client_type=? AND patch_kind=? FOR UPDATE
                """,pid,req.clientType(),req.patchKind())!=null,40400);
            if("ACTIVE".equals(req.status())) {
                require(AndroidReleaseGate.CLIENT.equals(req.clientType()),40302);
                db.update("""
                    UPDATE app_hot_patch SET status='DISABLED'
                     WHERE client_type=? AND patch_kind=? AND base_version_code=? AND status='ACTIVE' AND patch_id<>?
                    """,req.clientType(),req.patchKind(),base,pid);
            }
            if(exists) {
                db.update("""
                    UPDATE app_hot_patch
                       SET base_version_code=?,patch_version=?,rollout_bps=?,download_url=?,patch_sha256=?,
                           patch_signature=?,patch_bytes=?,config_json=?,notes=?,status=?
                     WHERE patch_id=? AND client_type=? AND patch_kind=?
                    """,base,req.patchVersion(),req.rolloutBps(),url,sha,sig,req.patchBytes(),cfgJson,
                    req.notes().trim(),req.status(),pid,req.clientType(),req.patchKind());
            } else {
                db.update("""
                    INSERT INTO app_hot_patch(patch_id,client_type,patch_kind,base_version_code,patch_version,
                        rollout_bps,download_url,patch_sha256,patch_signature,patch_bytes,config_json,notes,status,created_by)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,pid,req.clientType(),req.patchKind(),base,req.patchVersion(),req.rolloutBps(),
                    url,sha,sig,req.patchBytes(),cfgJson,req.notes().trim(),req.status(),web.actor());
            }
            return Map.of("patchId",pid,"status",req.status());
        });
    }

    @PostMapping("/patches/batch") @PlatformAccess("A10.write")
    Api<?> batchPatches(@Valid @RequestBody PatchBatch req) {
        require(Set.of("ACTIVATE","DISABLE","DELETE").contains(req.action()),40000);
        var ids=req.patchIds().stream().map(PlatformConsoleController::identifier).distinct().sorted().toList();
        require(ids.size()==req.patchIds().size(),40000);
        return web.superAdminWrite("manage.patches.batch",req,()->{
            AndroidReleaseGate.anchor(db,true);
            int affected=0;
            for(long pid:ids) {
                var row=db.find("""
                    SELECT client_type,patch_kind,base_version_code,config_json
                    FROM app_hot_patch WHERE patch_id=? FOR UPDATE
                    """,pid);
                if(row==null) {
                    require(!"ACTIVATE".equals(req.action()),40400);
                    continue;
                }
                switch(req.action()) {
                    case "ACTIVATE" -> {
                        require("CONFIG".equals(row.get("patch_kind")) && AndroidReleaseGate.CLIENT.equals(row.get("client_type")),40302);
                        require(row.get("config_json")!=null,40000);
                        hotConfig(OpsPolicy.parse(row.get("config_json"),Map.class),true);
                        db.update("""
                            UPDATE app_hot_patch SET status='DISABLED'
                             WHERE client_type=? AND patch_kind=? AND base_version_code=? AND status='ACTIVE' AND patch_id<>?
                            """,row.get("client_type"),row.get("patch_kind"),num(row,"base_version_code"),pid);
                        affected+=db.update("UPDATE app_hot_patch SET status='ACTIVE' WHERE patch_id=?",pid);
                    }
                    case "DISABLE" ->
                        affected+=db.update("UPDATE app_hot_patch SET status='DISABLED' WHERE patch_id=?",pid);
                    case "DELETE" ->
                        affected+=db.update("DELETE FROM app_hot_patch WHERE patch_id=?",pid);
                }
            }
            return Map.of("action",req.action(),"affected",affected);
        });
    }

    private void allowRelease(String client,String mode,String url,String sha,long bytes) {
        require(AndroidReleaseGate.CLIENT.equals(client),40302);
        require(AndroidReleaseGate.validPackage(url,sha,bytes),40000);
        // An actual mandatory production publication continues through independent A10 authorization.
        require(!"MANDATORY".equals(mode) || db.isolated(true),40302);
    }

    private static long identifier(String value) {
        require(value!=null && value.matches("[1-9][0-9]{0,18}"),40000);
        try {return Long.parseLong(value);}
        catch(NumberFormatException invalid){throw fail(40000);}
    }

    private static Map<String,String> publicConfig(String channel,Map<?,?> input,boolean strict) {
        var allow=CHANNEL_CONFIG.getOrDefault(channel,Set.of());
        var values=new TreeMap<String,String>();
        for(var e:input.entrySet()) {
            if(e.getKey() instanceof String key && allow.contains(key) && e.getValue() instanceof String val
                && validPublicField(channel,key,val)) values.put(key,val);
            else require(!strict,40000);
        }
        return values;
    }

    private static boolean validPublicField(String channel,String key,String value) {
        if("provider".equals(key)) return value.equals(CHANNEL_PROVIDER.get(channel));
        if(Set.of("callbackOrigin","notifyOrigin").contains(key))
            return value.isEmpty() || "https://club.idcgov.cn".equals(value);
        if("signName".equals(key)) return value.matches("[\\p{L}\\p{N}._ ()（）-]{0,32}");
        return value.matches("[A-Za-z0-9._-]{0,128}");
    }

    static Map<String,Object> hotConfig(Map<?,?> input,boolean strict) {
        var data=new TreeMap<String,Object>();
        for(var e:input.entrySet()) {
            if("showPromoBanner".equals(e.getKey()) && e.getValue() instanceof Boolean flag)
                data.put("showPromoBanner",flag);
            else if("homeAnnouncement".equals(e.getKey()) && e.getValue() instanceof String value && value.length()<=140
                && !value.matches("(?is).*[\\x00-\\x1F<>].*")) data.put("homeAnnouncement",value);
            else require(!strict,40000);
        }
        return data;
    }

    private String encodeJson(Object value) {
        try { return json.writeValueAsString(value); }
        catch(Exception invalid) { throw fail(40000); }
    }
}
