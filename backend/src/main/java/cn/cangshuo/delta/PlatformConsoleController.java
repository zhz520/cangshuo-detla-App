package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.core.env.Environment;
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
    private static final Set<String> RELEASE_MODES=Set.of("OPTIONAL","MANDATORY");
    private static final Set<String> ITEM_STATUSES=Set.of("DRAFT","ACTIVE","DISABLED");
    private static final Set<String> PATCH_KINDS=Set.of("CONFIG","NATIVE_PATCH");

    private final PlatformSession web;
    private final Db db;
    private final AccountSecrets secrets;
    private final Environment env;
    private final ObjectMapper json;

    PlatformConsoleController(PlatformSession web,Db db,AccountSecrets secrets,Environment env,ObjectMapper json) {
        this.web=web;this.db=db;this.secrets=secrets;this.env=env;this.json=json;
    }

    // ==================== 1. Users Management (CRUD & Batch) ====================

    record UserBatch(@NotEmpty @Size(max=50) List<@NotBlank @Pattern(regexp="[1-9][0-9]{0,18}") String> userIds,
                     @NotBlank String action,String ageStatus) {}

    @GetMapping("/users") @PlatformAccess("A1.read")
    Api<?> users(@RequestParam(defaultValue="") String q,
                 @RequestParam(defaultValue="") String status,
                 @RequestParam(defaultValue="") String ageStatus,
                 @RequestParam(defaultValue="1") int page,
                 @RequestParam(defaultValue="20") int size) {
        require(page>=1 && page<=100000 && size>=1 && size<=100,40000);
        require(q.length()<=32,40000);
        require(status.isEmpty() || Set.of("ACTIVE","FROZEN","DELETED").contains(status),40000);
        require(ageStatus.isEmpty() || Set.of("UNKNOWN","MINOR","ADULT_VERIFIED").contains(ageStatus),40000);
        return web.read("manage.users",()->{
            var sql=new StringBuilder("""
                SELECT u.user_id userId,u.boss_short_id shortId,u.account_status status,u.age_status ageStatus,
                       u.phone_cipher phoneCipher,u.phone_hash phoneHash,u.last_active_club_id lastClubId,
                       DATE_FORMAT(u.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt,
                       (SELECT COUNT(*) FROM club_member_binding m WHERE m.user_id=u.user_id AND m.member_status='JOINED') clubCount,
                       (SELECT COUNT(*) FROM usr_login_session s WHERE s.user_id=u.user_id AND s.revoked_at IS NULL AND s.expires_at>UTC_TIMESTAMP(3)) activeSessions,
                       (SELECT GROUP_CONCAT(o.provider ORDER BY o.provider SEPARATOR ',') FROM auth_oauth_binding o WHERE o.user_id=u.user_id) oauthProviders
                  FROM usr_account u WHERE 1=1
                """);
            var args=new ArrayList<Object>();
            if(!q.isBlank()) {
                sql.append(" AND (u.boss_short_id LIKE ? OR CAST(u.user_id AS CHAR)=?)");
                args.add(q.trim()+"%");args.add(q.trim());
            }
            if(!status.isEmpty()) { sql.append(" AND u.account_status=?"); args.add(status); }
            if(!ageStatus.isEmpty()) { sql.append(" AND u.age_status=?"); args.add(ageStatus); }
            sql.append(" ORDER BY u.created_at DESC,u.user_id DESC LIMIT ? OFFSET ?");
            args.add(size+1);args.add((page-1)*size);
            var rows=db.list(sql.toString(),args.toArray());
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
            return Map.of("items",items,"page",page,"hasMore",hasMore);
        });
    }

    @PostMapping("/users/batch") @PlatformAccess("A1.write")
    Api<?> batchUsers(@Valid @RequestBody UserBatch req) {
        require(Set.of("FREEZE","UNFREEZE","REVOKE_SESSIONS","SET_AGE_STATUS").contains(req.action()),40000);
        if("SET_AGE_STATUS".equals(req.action()))
            require(req.ageStatus()!=null && Set.of("UNKNOWN","MINOR","ADULT_VERIFIED").contains(req.ageStatus()),40000);
        var ids=req.userIds().stream().map(Long::parseLong).distinct().toList();
        require(ids.size()==req.userIds().size(),40000);
        return web.superAdminWrite("manage.users.batch",req,()->{
            int affected=0;
            for(long uid:ids) {
                var u=db.find("SELECT account_status FROM usr_account WHERE user_id=? FOR UPDATE",uid);
                if(u==null || "DELETED".equals(u.get("account_status")))continue;
                switch(req.action()) {
                    case "FREEZE" -> {
                        affected+=db.update("UPDATE usr_account SET account_status='FROZEN' WHERE user_id=? AND account_status<>'FROZEN'",uid);
                        db.update("UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL",uid);
                    }
                    case "UNFREEZE" ->
                        affected+=db.update("UPDATE usr_account SET account_status='ACTIVE' WHERE user_id=? AND account_status='FROZEN'",uid);
                    case "REVOKE_SESSIONS" ->
                        affected+=db.update("UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL",uid);
                    case "SET_AGE_STATUS" ->
                        affected+=db.update("UPDATE usr_account SET age_status=? WHERE user_id=?",req.ageStatus(),uid);
                }
            }
            return Map.of("action",req.action(),"requested",ids.size(),"affected",affected);
        });
    }

    // ==================== 2. Global Orders & Refunds Overview ====================

    @GetMapping("/orders") @PlatformAccess("A1.read")
    Api<?> orders(@RequestParam(defaultValue="") String q,
                  @RequestParam(defaultValue="") String status,
                  @RequestParam(defaultValue="0") long clubId,
                  @RequestParam(defaultValue="1") int page,
                  @RequestParam(defaultValue="20") int size) {
        require(page>=1 && page<=100000 && size>=1 && size<=100 && clubId>=0 && q.length()<=32,40000);
        require(status.isEmpty() || Set.of("WAIT_PAY","CANCELLED","WAIT_GRAB","SERVING","WAIT_CONFIRM","COMPLETED","REFUNDED").contains(status),40000);
        return web.read("manage.orders",()->{
            var sql=new StringBuilder("""
                SELECT o.order_id orderId,o.order_no orderNo,o.club_id clubId,c.club_name clubName,
                       u.boss_short_id buyerShortId,o.order_mode orderMode,o.pay_amount_cents payAmountCents,
                       o.refunded_online_cents refundedCents,o.platform_fee_expected_cents feeCents,
                       o.order_status status,o.settled_status settledStatus,
                       DATE_FORMAT(o.created_at,'%Y-%m-%dT%H:%i:%sZ') createdAt
                  FROM trd_order o
                  JOIN club_tenant c ON c.club_id=o.club_id
                  JOIN usr_account u ON u.user_id=o.customer_user_id
                 WHERE 1=1
                """);
            var args=new ArrayList<Object>();
            if(!q.isBlank()) {
                sql.append(" AND (o.order_no LIKE ? OR u.boss_short_id=?)");
                args.add(q.trim()+"%");args.add(q.trim());
            }
            if(!status.isEmpty()) { sql.append(" AND o.order_status=?"); args.add(status); }
            if(clubId>0) { sql.append(" AND o.club_id=?"); args.add(clubId); }
            sql.append(" ORDER BY o.created_at DESC,o.order_id DESC LIMIT ? OFFSET ?");
            args.add(size+1);args.add((page-1)*size);
            var rows=db.list(sql.toString(),args.toArray());
            boolean hasMore=rows.size()>size;
            if(hasMore)rows.removeLast();
            return Map.of("items",rows,"page",page,"hasMore",hasMore);
        });
    }

    // ==================== 3. Clubs Batch Operations ====================

    record ClubBatch(@NotEmpty @Size(max=50) List<@NotBlank @Pattern(regexp="[1-9][0-9]{0,18}") String> clubIds,
                     @NotBlank String action,@Size(max=500) String noticeText) {}

    @PostMapping("/clubs/batch") @PlatformAccess("A3.write")
    Api<?> batchClubs(@Valid @RequestBody ClubBatch req) {
        require(Set.of("PAUSE","RESUME","UPDATE_NOTICE").contains(req.action()),40000);
        if("UPDATE_NOTICE".equals(req.action())) require(req.noticeText()!=null,40000);
        var ids=req.clubIds().stream().map(Long::parseLong).distinct().toList();
        require(ids.size()==req.clubIds().size(),40000);
        return web.superAdminWrite("manage.clubs.batch",req,()->{
            int affected=0;
            for(long cid:ids) {
                var c=db.find("SELECT is_official_demo,club_status FROM club_tenant WHERE club_id=? FOR UPDATE",cid);
                if(c==null || flag(c,"is_official_demo") || "CLOSED".equals(c.get("club_status")))continue;
                switch(req.action()) {
                    case "PAUSE" ->
                        affected+=db.update("UPDATE club_tenant SET club_status='PAUSED' WHERE club_id=? AND club_status='ACTIVE'",cid);
                    case "RESUME" ->
                        affected+=db.update("UPDATE club_tenant SET club_status='ACTIVE' WHERE club_id=? AND club_status='PAUSED'",cid);
                    case "UPDATE_NOTICE" ->
                        affected+=db.update("UPDATE club_tenant SET notice_text=? WHERE club_id=?",req.noticeText().trim(),cid);
                }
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
                item.put("config",OpsPolicy.parse(r.get("configJson"),Map.class));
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
        require(CHANNEL_KEYS.contains(req.channelKey()),40000);
        require(req.config().size()<=16,40000);
        for(var e:req.config().entrySet()) {
            require(e.getKey()!=null && e.getKey().matches("[a-zA-Z0-9_]{1,40}")
                && e.getValue()!=null && e.getValue().length()<=256,40000);
        }
        var safeIntent=Map.of("channelKey",req.channelKey(),"enabled",req.enabled(),
            "config",req.config(),"hasSecrets",req.secrets()!=null && !req.secrets().isEmpty(),
            "remark",req.remark()==null?"":req.remark());
        return web.superAdminWrite("manage.channels."+req.channelKey(),safeIntent,()->{
            var cur=db.find("SELECT secret_configured,secret_cipher FROM plat_channel_setting WHERE channel_key=? FOR UPDATE",req.channelKey());
            require(cur!=null,40400);
            boolean hasSecret=flag(cur,"secret_configured");
            String cipher=cur.get("secret_cipher")==null?null:cur.get("secret_cipher").toString();
            if(req.secrets()!=null && !req.secrets().isEmpty()) {
                var clean=new LinkedHashMap<String,String>();
                for(var e:req.secrets().entrySet()) {
                    require(e.getKey()!=null && e.getKey().matches("[a-zA-Z0-9_]{1,40}")
                        && e.getValue()!=null && e.getValue().length()<=512,40000);
                    if(!e.getValue().isBlank())clean.put(e.getKey(),e.getValue().trim());
                }
                if(!clean.isEmpty()) {
                    require(secrets.configured(),50300);
                    cipher=secrets.encrypt("channel:"+req.channelKey(),encodeJson(clean));
                    hasSecret=true;
                }
            }
            db.update("""
                UPDATE plat_channel_setting
                   SET enabled=?,config_json=?,secret_configured=?,secret_cipher=?,remark=?,updated_by=?
                 WHERE channel_key=?
                """,req.enabled(),encodeJson(req.config()),hasSecret,cipher,
                req.remark()==null?"":req.remark().trim(),web.actor(),req.channelKey());
            return Map.of("channelKey",req.channelKey(),"enabled",req.enabled(),"secretConfigured",hasSecret);
        });
    }

    @PostMapping("/channels/batch") @PlatformAccess("A12.write")
    Api<?> batchChannels(@Valid @RequestBody ChannelBatch req) {
        var keys=req.channelKeys().stream().distinct().toList();
        require(keys.size()==req.channelKeys().size() && CHANNEL_KEYS.containsAll(keys),40000);
        return web.superAdminWrite("manage.channels.batch",req,()->{
            int affected=0;
            for(String k:keys) {
                affected+=db.update("UPDATE plat_channel_setting SET enabled=?,updated_by=? WHERE channel_key=?",
                    req.enabled(),web.actor(),k);
            }
            return Map.of("enabled",req.enabled(),"affected",affected);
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
        int minCode="MANDATORY".equals(req.updateMode())?Math.max(1,req.minimumCode()):0;
        int rollout="MANDATORY".equals(req.updateMode())?10000:req.rolloutBps();
        require(minCode<=req.versionCode(),40000);
        String url=req.downloadUrl()==null?"":req.downloadUrl().trim();
        String sha=req.apkSha256()==null?"":req.apkSha256().trim().toLowerCase(Locale.ROOT);
        if(!url.isEmpty()) require(url.startsWith("https://") && url.length()<=512,40000);
        if(!sha.isEmpty()) require(sha.matches("[0-9a-f]{64}"),40000);
        return web.superAdminWrite("manage.releases.save",req,()->{
            if(AndroidReleaseGate.CLIENT.equals(req.clientType())) AndroidReleaseGate.anchor(db,true);
            long rid=req.releaseId()!=null && req.releaseId().matches("[1-9][0-9]{0,18}")
                ?Long.parseLong(req.releaseId()):id();
            boolean exists=req.releaseId()!=null && db.find("SELECT 1 FROM app_release_package WHERE release_id=? FOR UPDATE",rid)!=null;
            if("ACTIVE".equals(req.status())) {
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
        var ids=req.releaseIds().stream().map(Long::parseLong).distinct().toList();
        require(ids.size()==req.releaseIds().size(),40000);
        if("ACTIVATE".equals(req.action())) require(ids.size()==1,40000);
        return web.superAdminWrite("manage.releases.batch",req,()->{
            AndroidReleaseGate.anchor(db,true);
            int affected=0;
            for(long rid:ids) {
                var row=db.find("SELECT client_type FROM app_release_package WHERE release_id=? FOR UPDATE",rid);
                if(row==null)continue;
                switch(req.action()) {
                    case "ACTIVATE" -> {
                        db.update("UPDATE app_release_package SET status='DISABLED' WHERE client_type=? AND status='ACTIVE'",row.get("client_type"));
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
            String u=req.downloadUrl()==null?"":req.downloadUrl().trim();
            String s=req.patchSha256()==null?"":req.patchSha256().trim().toLowerCase(Locale.ROOT);
            if("ACTIVE".equals(req.status())) {
                require(u.startsWith("https://") && s.matches("[0-9a-f]{64}"),40000);
            }
        }
        String url=req.downloadUrl()==null?"":req.downloadUrl().trim();
        String sha=req.patchSha256()==null?"":req.patchSha256().trim().toLowerCase(Locale.ROOT);
        String sig=req.patchSignature()==null?"":req.patchSignature().trim();
        if(!url.isEmpty()) require(url.startsWith("https://"),40000);
        if(!sha.isEmpty()) require(sha.matches("[0-9a-f]{64}"),40000);
        String cfgJson="CONFIG".equals(req.patchKind())?encodeJson(req.configJson()==null?Map.of():req.configJson()):null;
        return web.superAdminWrite("manage.patches.save",req,()->{
            long pid=req.patchId()!=null && req.patchId().matches("[1-9][0-9]{0,18}")
                ?Long.parseLong(req.patchId()):id();
            boolean exists=req.patchId()!=null && db.find("SELECT 1 FROM app_hot_patch WHERE patch_id=? FOR UPDATE",pid)!=null;
            if("ACTIVE".equals(req.status())) {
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
        var ids=req.patchIds().stream().map(Long::parseLong).distinct().toList();
        require(ids.size()==req.patchIds().size(),40000);
        return web.superAdminWrite("manage.patches.batch",req,()->{
            int affected=0;
            for(long pid:ids) {
                var row=db.find("SELECT client_type,patch_kind,base_version_code FROM app_hot_patch WHERE patch_id=? FOR UPDATE",pid);
                if(row==null)continue;
                switch(req.action()) {
                    case "ACTIVATE" -> {
                        db.update("""
                            UPDATE app_hot_patch SET status='DISABLED'
                             WHERE client_type=? AND patch_kind=? AND base_version_code=? AND status='ACTIVE'
                            """,row.get("client_type"),row.get("patch_kind"),num(row,"base_version_code"));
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

    private String encodeJson(Object value) {
        try { return json.writeValueAsString(value); }
        catch(Exception invalid) { throw fail(40000); }
    }
}
