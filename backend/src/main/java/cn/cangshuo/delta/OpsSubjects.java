package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.OpsController.*;
import static cn.cangshuo.delta.OpsPolicy.parse;

/** Curated data only: no message body, media object, evidence ID, operator identity,
 * provider secret or foreign tenant content is returned to an operations screen. */
@Component
class OpsSubjects {
    // STORE is not a merchant namespace. Even an explicitly registered upload cannot be
    // repurposed here if it doubles as a member's or player's personal media.
    private static final String BUSINESS_IMAGE="""
        FROM merchant_media_asset a JOIN media_file m ON m.club_id=a.club_id AND m.media_id=a.media_id
        JOIN club_tenant t ON t.club_id=a.club_id AND t.club_status='ACTIVE'
        WHERE a.club_id=? AND a.archived_at IS NULL AND m.scope='STORE'
          AND m.mime_type IN ('image/png','image/jpeg') AND m.sha256 IS NOT NULL AND m.bytes_count>0
          AND NOT EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=m.club_id
            AND (b.avatar_media_id=m.media_id OR b.background_id=m.media_id))
          AND NOT EXISTS(SELECT 1 FROM club_player_profile p WHERE p.club_id=m.club_id
            AND (p.avatar_media_id=m.media_id OR p.voice_media_id=m.media_id))
          AND NOT EXISTS(SELECT 1 FROM demo_talent d WHERE d.club_id=m.club_id
            AND (d.avatar_id=m.media_id OR d.cover_id=m.media_id OR d.voice_id=m.media_id))
        """;
    private final Db db;
    private final OpsPolicy policy;
    private final AccountClosureRules rules;
    private final PlatformSession web;
    private final PushDelivery push;

    OpsSubjects(Db db,OpsPolicy policy,AccountClosureRules rules,PlatformSession web,PushDelivery push) {
        this.db=db;this.policy=policy;this.rules=rules;this.web=web;this.push=push;
    }
    private String setting(String name) {
        return db.one("SELECT config_value FROM plat_system_config WHERE config_key=?",name).get("config_value").toString();
    }
    private Map<String,Object> maintenance() {
        return Map.of("enabled",!Set.of("0","false").contains(setting("maintenance_enabled").toLowerCase(Locale.ROOT)),
            "message",setting("maintenance_message"),"recoveryAt",setting("maintenance_recovery_at"));
    }
    Map<String,Object> dashboard() {
        // Cash and discounts have separate signed return legs. Never include simulated orders.
        var result=db.one("""
            SELECT UTC_TIMESTAMP(3) asOf,
              (SELECT COUNT(*) FROM club_tenant WHERE club_status='ACTIVE' AND is_official_demo=0) activeClubs,
              (SELECT COALESCE(SUM(o.pay_amount_cents),0) FROM trd_order o JOIN club_tenant t USING(club_id)
                WHERE t.is_official_demo=0 AND o.paid_at IS NOT NULL AND o.paid_attempt_no IS NOT NULL) gmvCents,
              (SELECT COUNT(*) FROM usr_login_session WHERE revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3)) liveSessions,
              (SELECT COUNT(*) FROM chat_conversation WHERE closed_at IS NULL) openChats
            """);
        var amounts=db.one("""
            SELECT COALESCE(SUM(actual_split_cents),0) splitCents,COALESCE(SUM(rebate_offset_cents),0) rebateCents
            FROM trd_wechat_profit_sharing p JOIN club_tenant t USING(club_id)
            WHERE t.is_official_demo=0 AND p.ps_status='SUCCESS'
            """);
        var returns=db.one("""
            SELECT COALESCE(SUM(IF(l.leg='COMMISSION_RETURN',f.amount_cents,0)),0) cashReturned,
                COALESCE(SUM(IF(l.leg='REBATE_RETURN',f.amount_cents,0)),0) rebateReturned
            FROM trd_order_refund r JOIN refund_leg l USING(club_id,order_id,refund_id)
            JOIN fin_action f USING(club_id,order_id,action_id) JOIN club_tenant t USING(club_id)
            WHERE t.is_official_demo=0 AND r.refund_status='SUCCEEDED' AND f.state='SUCCESS'
            """);
        result.put("netCashCents",Math.subtractExact(num(amounts,"splitCents"),num(returns,"cashReturned")));
        result.put("netRebateCents",Math.subtractExact(num(amounts,"rebateCents"),num(returns,"rebateReturned")));
        result.put("maintenance",maintenance());
        result.put("database","RESPONDING");
        result.put("pushAdapter",push.enabled()?"CONFIGURED":"NOT_CONFIGURED");
        result.put("pushLastHour",db.list("""
            SELECT state,COUNT(*) total FROM push_delivery WHERE created_at>=UTC_TIMESTAMP(3)-INTERVAL 1 HOUR GROUP BY state
            """));
        result.put("hourlyBackup","NOT_VERIFIABLE");
        result.put("imHealth","NOT_VERIFIABLE");
        result.put("labReadback",db.list("""
            SELECT through_hour_utc throughHour,verified_hours verifiedHours,result,
                recorded_at<UTC_TIMESTAMP(3)-INTERVAL 25 HOUR stale
            FROM lab_backup_check ORDER BY through_hour_utc DESC LIMIT 1
            """));
        var rt=Runtime.getRuntime();
        result.put("heapUsedBytes",rt.totalMemory()-rt.freeMemory());
        result.put("heapMaxBytes",rt.maxMemory());
        return result;
    }
    private Map<String,Object> descriptor() {
        return db.one("""
            SELECT t.club_name name,t.notice_text notice,COALESCE(d.hours,'') hours,
                d.price_list_media_id IS NOT NULL hasPriceList
            FROM club_tenant t LEFT JOIN merchant_storefront d USING(club_id)
            WHERE t.club_id=1 AND t.is_official_demo=1 AND t.club_status='ACTIVE'
            """);
    }
    Map<String,Object> demo() {
        return Map.of("storefront",descriptor(),"products",db.list("""
             SELECT CAST(product_id AS CHAR) productId,title,on_sale onSale FROM product
             WHERE club_id=1 AND archived_at IS NULL ORDER BY product_id LIMIT 200
             """),"support",db.list("""
             SELECT CAST(s.staff_id AS CHAR) staffId,s.work_duty_status duty
             FROM club_staff s WHERE s.club_id=1 AND s.staff_status='ACTIVE' AND EXISTS(
                SELECT 1 FROM club_staff_role_rel r JOIN club_role x USING(club_id,role_id)
                WHERE r.club_id=s.club_id AND r.staff_id=s.staff_id AND JSON_CONTAINS(x.permissions_json,JSON_QUOTE('cs.lock')))
             ORDER BY s.staff_id LIMIT 100
             """),"images",db.list("""
             SELECT CAST(m.media_id AS CHAR) mediaId,m.mime_type mime
             """+BUSINESS_IMAGE+" ORDER BY m.media_id LIMIT 300",1));
    }
    Map<String,Object> media(long club) {
        db.one("SELECT 1 FROM club_tenant WHERE club_id=?",club);
        return Map.of("clubId",club,"preview","NO_PURPOSE_GRANT","video","NO_VIDEO_SOURCE",
            "cards",db.list("""
                SELECT CAST(player_profile_id AS CHAR) itemId,revision_no revision,state,
                     voice_sec seconds,scan_signature IS NOT NULL signedScan,created_at createdAt
                FROM player_card_revision WHERE club_id=? AND state IN ('WAIT_SCAN','WAIT_OWNER','REJECTED')
                  AND expires_at>UTC_TIMESTAMP(3) ORDER BY created_at DESC LIMIT 100
                """,club),"assets",db.list("""
                SELECT CAST(m.media_id AS CHAR) itemId,m.mime_type mime,m.created_at createdAt
                """+BUSINESS_IMAGE+" ORDER BY m.created_at DESC,m.media_id LIMIT 100",club));
    }
    private Map<String,Object> observations(long club,LocalDate day) {
        var row=db.find("""
            SELECT sampled,ai_state aiState,alert_state alertState,recorded_at recordedAt,risk_counts counts
            FROM lab_chat_screen WHERE club_id=? AND business_day=?
            """,club,day);
        if(row==null)return Map.of();
        var observed=parse(row.remove("counts"),Map.class);
        var counts=new TreeMap<String,Integer>();
        for(String category:List.of("SEXUAL","GAMBLING","OFF_PLATFORM","CHEAT_THEFT","LAUNDERING","THREAT","MINOR_RISK","OTHER_ILLEGAL")) {
            var value=observed.get(category);
            require(value instanceof Integer && (int)value>=0 && (int)value<=num(row,"sampled"),50300);
            counts.put(category,(int)value);
        }
        row.put("counts",counts);
        return row;
    }
    Map<String,Object> screen(long club,LocalDate day) {
        db.one("SELECT 1 FROM club_tenant WHERE club_id=?",club);
        var data=observations(club,day);
        return Map.of("clubId",club,"date",day.toString(),"observation",data,"provider","NOT_VERIFIABLE",
            "mail","NOT_VERIFIABLE","source",data.isEmpty()?"NO_OBSERVATION":"LOCAL_RULE_COUNTS");
    }
    Map<String,Object> delivery() {
        return Map.of("ownedOrigins",policy.owned(),"legacyAndroid",Map.of(
            "latestCode",setting("android_latest_code"),"latestName",setting("android_latest_name")));
    }
    Map<String,Object> agreements() {
        return Map.of("privacyVersion",setting("privacy_version"));
    }
    Map<String,Object> closures(long after) {
        return Map.of("execution","SEPARATE_SIGNED_REVIEW_REQUIRED","pendingRequests",db.list("""
            SELECT CAST(request_id AS CHAR) requestId,requested_at requestedAt,review_after reviewAfter,
                review_after<=UTC_TIMESTAMP(3) mature FROM usr_delete_request
            WHERE state='PENDING' AND request_id>? ORDER BY request_id LIMIT 50
            """,after));
    }

    OpsWorkflow.Plan block(Block b) {
        require(b.blocked()!=(b.reason()==Reason.REVOKE),40000);
        var target=db.one("SELECT user_id FROM usr_account WHERE boss_short_id=? AND account_status='ACTIVE'",b.bossShortId());
        long uid=num(target,"user_id");
        var ids=b.scope()==Scope.PERSON?db.list("""
            SELECT LOWER(SHA2(CONCAT('PERSON:',LOWER(id_card_hash)),256)) fingerprint FROM usr_account
            WHERE user_id=? AND age_status='ADULT_VERIFIED' AND id_card_hash REGEXP '^[0-9a-fA-F]{64}$'
              AND id_card_hash<>REPEAT('0',64)
            """,uid):db.list("""
            SELECT DISTINCT LOWER(SHA2(CONCAT('DEVICE:',HEX(registration_mac)),256)) fingerprint FROM push_device
            WHERE user_id=? AND verified_at IS NOT NULL AND revoked_at IS NULL
            """,uid);
        require(ids.size()==1,40907);
        String fp=ids.getFirst().get("fingerprint").toString();
        return new OpsWorkflow.Plan("BLOCK:"+fp,new Restriction(b.scope(),fp.substring(0,12),b.blocked(),b.reason(),
            GovernanceKeys.sha("chat-restriction-subject:"+uid)));
    }

    private static void publicText(String value) {
        require(value.codePoints().noneMatch(cp->cp=='<' || cp=='>' || Character.getType(cp)==Character.FORMAT
            || Character.isISOControl(cp) && cp!='\n'),40000);
    }
    private String mediaEvidence(Media m,long maker,long checker) {
        var item=m.kind()==ReviewKind.CARD?db.one("""
            SELECT user_id subject,state,HEX(content_digest) digest,HEX(scan_signature) proof
            FROM player_card_revision WHERE club_id=? AND player_profile_id=? AND revision_no=?
              AND state IN ('WAIT_SCAN','WAIT_OWNER','REJECTED') AND expires_at>UTC_TIMESTAMP(3)
            """,m.clubId(),m.itemId(),m.revision()):db.one("""
            SELECT m.owner_user_id subject,m.mime_type mime,m.sha256 digest
            """+BUSINESS_IMAGE+" AND m.media_id=? AND ?=0",m.clubId(),m.itemId(),m.revision());
        distinct(num(item,"subject"),maker,checker);
        return web.encode(item);
    }
    private void distinct(long user,long maker,long checker) {
        require(user!=maker && user!=checker && db.find("""
            SELECT 1 FROM usr_account u JOIN gov_operator g ON g.person_digest=UNHEX(u.id_card_hash)
             WHERE u.user_id=? AND g.actor IN (?,?)
            """,user,maker,checker)==null,40302);
    }
    private String closureEvidence(Closure c,long maker,long checker) {
        var row=db.one("""
            SELECT r.user_id,HEX(a.policy_digest) consent,r.review_after FROM usr_delete_request r
            JOIN usr_delete_consent a USING(request_id,user_id)
            WHERE r.request_id=? AND r.state='PENDING' AND r.review_after<=UTC_TIMESTAMP(3)
            """,c.requestId());
        long user=num(row,"user_id");
        distinct(user,maker,checker);
        var blockers=rules.review(user,c.requestId());
        if(c.referral()==Referral.REFER_APPROVAL)require(blockers.isEmpty(),40906);
        return web.encode(List.of(row,blockers.stream().sorted().toList()));
    }
    // Called both when the maker signs and under the checker's serializable transaction.
    // The digest covers any other writer (e.g. a concurrent official merchant edit).
    String verify(String key,String body,long maker,long checker) {
        switch(key) {
            case "MAINTENANCE" -> {
                var value=parse(body,Maintenance.class);
                publicText(value.message());
                if(!value.recoveryAt().isEmpty()) {
                    try {require(value.enabled() && Instant.parse(value.recoveryAt()).isAfter(Instant.now()),40000);}
                    catch(DateTimeException invalid){throw fail(40000);}
                }
                return web.encode(maintenance());
            }
            case "DEMO" -> {
                var value=parse(body,Demo.class);
                publicText(value.name());publicText(value.notice());publicText(value.hours());
                require(value.priceListId()==null || !Boolean.TRUE.equals(value.clearPriceList()),40000);
                String image="";
                if(value.priceListId()!=null)image=web.encode(db.one("""
                    SELECT m.sha256 digest,a.version
                    """+BUSINESS_IMAGE+" AND m.media_id=?",1,value.priceListId()));
                var map=descriptor();
                map.put("legacyMediaId",db.list("SELECT price_list_media_id mediaId FROM merchant_storefront WHERE club_id=1"));
                return web.encode(List.of(map,image));
            }
            case "APP_ANDROID","APP_IOS","APP_HARMONY" -> {
                var v=parse(body,Release.class);
                publicText(v.notes());
                require(v.client().name().equals(key) && v.minimumCode()<=v.latestCode(),40000);
                var previous=OpsPolicy.active(db,"A10",key,true);
                if(previous!=null) {
                    var old=parse(previous.get("body"),Release.class);
                    require(v.latestCode()>=old.latestCode() && v.minimumCode()>=old.minimumCode()
                       && (v.latestCode()>old.latestCode() || v.latestName().equals(old.latestName())),40907);
                } else if("APP_ANDROID".equals(key))require(v.latestCode()>=Integer.parseInt(setting("android_latest_code")),40907);
                return "APP_ANDROID".equals(key)?setting("android_latest_code"):key;
            }
            case "H5" -> {
                policy.verifyOrigins(parse(body,Domains.class).origins());
                return "OWNED_DISPLAY_ORIGINS";
            }
            case "AGREEMENT" -> {
                var agreement=parse(body,Agreement.class);
                publicText(agreement.terms());publicText(agreement.privacy());
                var version=setting("privacy_version");
                require(!agreement.version().equals(version),40907);
                return version;
            }
            case "WORDS" -> {return "NEW_CHAT_MESSAGES";}
            default -> {
                if(key.startsWith("BLOCK:")) {
                    var rule=parse(body,Restriction.class);
                    String fp=key.substring(6);
                    require(!OpsPolicy.subjects(db,maker).contains(fp) && !OpsPolicy.subjects(db,checker).contains(fp),40302);
                    var existing=OpsPolicy.active(db,"A9",key,true);
                    require(existing==null?rule.blocked():parse(existing.get("body"),Restriction.class).blocked()!=rule.blocked(),40907);
                    if(rule.blocked()) {
                        String subject=rule.subjectDigest();
                        var linked=rule.scope()==Scope.PERSON?db.find("""
                            SELECT 1 FROM usr_account WHERE account_status='ACTIVE' AND age_status='ADULT_VERIFIED'
                              AND SHA2(CONCAT('chat-restriction-subject:',user_id),256)=?
                              AND SHA2(CONCAT('PERSON:',LOWER(id_card_hash)),256)=? LIMIT 1
                            """,subject,fp):db.find("""
                            SELECT 1 FROM push_device WHERE verified_at IS NOT NULL AND revoked_at IS NULL
                              AND SHA2(CONCAT('chat-restriction-subject:',user_id),256)=?
                              AND SHA2(CONCAT('DEVICE:',HEX(registration_mac)),256)=? LIMIT 1
                            """,subject,fp);
                        require(linked!=null,40907);
                    }
                    return "NEW_CHAT_MESSAGES";
                }
                if(key.startsWith("MEDIA:"))return mediaEvidence(parse(body,Media.class),maker,checker);
                if(key.startsWith("SCREEN:")) {
                    var s=parse(body,Screen.class);
                    try {
                        var day=LocalDate.parse(s.date());
                        require(day.getYear()>=2000 && !day.isAfter(FinanceReports.yesterday()),40000);
                        var obs=observations(s.clubId(),day);
                        require("REVIEW_PENDING".equals(obs.get("alertState")),40907);
                        return web.encode(obs);
                    } catch(DateTimeException invalid){throw fail(40000);}
                }
                if(key.startsWith("CLOSURE:"))return closureEvidence(parse(body,Closure.class),maker,checker);
                throw fail(40000);
            }
        }
    }
    private void config(String key,String value,long actor) {
        db.update("UPDATE plat_system_config SET config_value=?,updated_by=? WHERE config_key=?",value,actor,key);
        require(value.equals(setting(key)),40907);
    }
    String apply(String key,String body,long actor) {
        switch(key) {
            case "MAINTENANCE" -> {
                var m=parse(body,Maintenance.class);
                config("maintenance_message",m.message(),actor);
                config("maintenance_recovery_at",m.recoveryAt(),actor);
                config("maintenance_enabled",m.enabled()?"1":"0",actor);
            }
            case "DEMO" -> {
                var d=parse(body,Demo.class);
                db.update("""
                    UPDATE club_tenant SET club_name=?,notice_text=? WHERE club_id=1 AND is_official_demo=1 AND club_status='ACTIVE'
                    """,d.name(),d.notice());
                db.update("""
                    INSERT INTO merchant_storefront(club_id,hours,price_list_media_id) VALUES(1,?,?) AS updated
                     ON DUPLICATE KEY UPDATE hours=updated.hours,
                        price_list_media_id=IF(? OR updated.price_list_media_id IS NOT NULL,
                            updated.price_list_media_id,merchant_storefront.price_list_media_id)
                    """,d.hours(),d.priceListId(),Boolean.TRUE.equals(d.clearPriceList()));
            }
            case "AGREEMENT" -> config("privacy_version",parse(body,Agreement.class).version(),actor);
            default -> {
                // A7/A8 record a human triage decision only. Never forge a moderation signature.
                if(key.startsWith("MEDIA:") || key.startsWith("SCREEN:"))return "TRIAGED";
                // The signed closure operator, mature consent, full hold and custody checks remain independent.
                if(key.startsWith("CLOSURE:"))return "SEPARATE_SIGNED_REVIEW_REQUIRED";
            }
        }
        return "ACTIVE";
    }
}
