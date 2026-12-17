package cn.cangshuo.delta;

import java.net.URI;
import java.text.Normalizer;
import java.time.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

/** Public projections contain no ticket, operator or account data. Only accepted changes are effective. */
@Component
class OpsPolicy {
    private static final ObjectMapper JSON=new ObjectMapper();
    private final Db db;
    private final Set<String> origins;
    private final Optional<Health> health;

    // Independent monitors attest availability for pre-verified owned display hosts only.
    // No URL probe, payment callback or redirect can be supplied by an administrator.
    interface Health { Observation last(String origin); }
    record Observation(Instant asOf,boolean healthy) {}

    OpsPolicy(Db db,@Value("${delta.ops.owned-origins:}") String owned,Optional<Health> health) {
        this.db=db; this.health=health;
        var set=new TreeSet<String>();
        if(!owned.isBlank())for(String entry:owned.split(",",-1)) {
            String origin=entry.strip();
            var uri=URI.create(origin);
            if(uri.getHost()==null || !origin.equals("https://"+uri.getHost())
                 || !origin.matches("https://([a-z0-9][a-z0-9-]{0,61}[a-z0-9][.]|[a-z0-9][.])+[a-z]{2,24}")
                 || origin.length()>250 || !set.add(origin))throw new IllegalArgumentException("Invalid owned display origin");
        }
        this.origins=Collections.unmodifiableSet(set);
    }

    String state(String origin) {
        if(!origins.contains(origin) || health.isEmpty())return "NOT_VERIFIABLE";
        try {
            var observation=health.get().last(origin);
            if(observation==null || observation.asOf()==null)return "NOT_VERIFIABLE";
            var now=Instant.now();
            if(observation.asOf().isAfter(now) || observation.asOf().isBefore(now.minusSeconds(120)))return "STALE";
            return observation.healthy()?"HEALTHY":"UNAVAILABLE";
        } catch(RuntimeException unavailable) { return "NOT_VERIFIABLE"; }
    }
    Map<String,String> owned() {
        var result=new LinkedHashMap<String,String>();
        origins.forEach(origin->result.put(origin,state(origin)));
        return result;
    }
    void verifyOrigins(List<String> pool) {
        require(!pool.isEmpty() && pool.size()<=8 && origins.containsAll(pool)
            && new HashSet<>(pool).size()==pool.size(),40302);
        require("HEALTHY".equals(state(pool.getFirst())),50300);
    }
    static <T> T parse(Object body,Class<T> type) {
        try { return JSON.readValue(body.toString(),type); }
        catch(com.fasterxml.jackson.core.JsonProcessingException invalid) { throw fail(50300); }
    }
    static Map<String,Object> active(Db db,String area,String subject,boolean lock) {
        if("A9".equals(area) || "A10".equals(area) || "A11".equals(area) && "AGREEMENT".equals(subject)) {
            var latest=db.find("""
                SELECT body,published revision,change_id,1 web_published FROM plat_web_publication
                WHERE area=? AND subject_key=? AND published IS NOT NULL ORDER BY published DESC LIMIT 1
                """+(lock?" FOR SHARE":""),area,subject);
            if(latest!=null)return latest;
        }
        return db.find("""
            SELECT c.body,v.published revision,v.change_id FROM plat_ops_vote v JOIN plat_ops_change c USING(change_id)
            WHERE v.area=? AND v.subject_key=? AND v.published IS NOT NULL
            ORDER BY v.published DESC LIMIT 1
            """+(lock?" FOR SHARE":""),area,subject);
    }

    void bootstrap(Session s,Map<String,Object> data) {
        var doc=active(db,"A11","AGREEMENT",false);
        if(doc!=null) {
            var policy=parse(doc.get("body"),OpsController.Agreement.class);
            require(policy.version().equals(data.get("privacyVersion")),50300);
            data.put("agreement",policy);
            // The consent key changes only on explicit re-sign. Clients can refresh corrected copy
            // without invalidating privacy acknowledgements, push permissions or closure receipts.
            if(doc.containsKey("web_published"))
                data.put("agreementRevision",Db.num(doc,"revision"));
        }
        boolean android=AndroidReleaseGate.CLIENT.equals(s.client());
        // Use the same revision that authorized (or redacted) this bootstrap request.
        var release=android?null:active(db,"A10",s.client(),false);
        var v=android?s.androidRelease().policy():release==null?null:parse(release.get("body"),OpsController.Release.class);
        if(v!=null) {
            // Before consent no advertising identifier or device is read for phased rollout.
            int slot=s.viewer()==0 || android && s.androidRelease().blocked()
                ?10000:Integer.parseInt(sha(s.client()+":"+s.viewer()).substring(0,7),16)%10000;
            boolean eligible=v.rolloutBps()==10000 || slot<v.rolloutBps();
            var versions=new LinkedHashMap<String,Object>();
            versions.put("latestCode",eligible?v.latestCode():v.minimumCode());
            versions.put("latestName",eligible?v.latestName():"");
            versions.put("minimumCode",v.minimumCode());versions.put("eligible",eligible);
            versions.put("notes",eligible?v.notes():"");
            if(android)versions.put("updateRequired",s.androidRelease().blocked());
            if(eligible) {
                var pkg=db.find("""
                    SELECT update_mode,download_url,apk_sha256,apk_bytes
                    FROM app_release_package WHERE client_type=? AND status='ACTIVE' AND version_code=? LIMIT 1
                    """,s.client(),v.latestCode());
                if(pkg!=null) {
                    versions.put("updateMode",pkg.get("update_mode").toString());
                    versions.put("downloadUrl",pkg.get("download_url").toString());
                    versions.put("apkSha256",pkg.get("apk_sha256").toString());
                    versions.put("apkBytes",Db.num(pkg,"apk_bytes"));
                }
            }
            data.put("version",versions);
        }
        // L1 remote hot-config & L2 native hot-patch projection (only emitted when active rows exist).
        if(android) {
            int slot=s.viewer()==0?10000:Integer.parseInt(sha(s.client()+":patch:"+s.viewer()).substring(0,7),16)%10000;
            var hot=new LinkedHashMap<String,Object>();
            var cfg=db.find("""
                SELECT patch_version,rollout_bps,config_json,notes FROM app_hot_patch
                WHERE client_type=? AND patch_kind='CONFIG' AND status='ACTIVE'
                ORDER BY patch_version DESC LIMIT 1
                """,s.client());
            if(cfg!=null && (Db.num(cfg,"rollout_bps")==10000 || slot<Db.num(cfg,"rollout_bps"))) {
                hot.put("config",Map.of(
                    "patchVersion",Math.toIntExact(Db.num(cfg,"patch_version")),
                    "configJson",cfg.get("config_json")==null?Map.of():parse(cfg.get("config_json"),Map.class),
                    "notes",cfg.get("notes").toString()));
            }
            int build=s.androidRelease().clientBuild();
            if(build>0) {
                var patch=db.find("""
                    SELECT base_version_code,patch_version,rollout_bps,download_url,patch_sha256,patch_signature,patch_bytes,notes
                    FROM app_hot_patch
                    WHERE client_type=? AND patch_kind='NATIVE_PATCH' AND status='ACTIVE' AND base_version_code=?
                    ORDER BY patch_version DESC LIMIT 1
                    """,s.client(),build);
                if(patch!=null && (Db.num(patch,"rollout_bps")==10000 || slot<Db.num(patch,"rollout_bps"))) {
                    hot.put("patch",Map.of(
                        "baseVersionCode",Math.toIntExact(Db.num(patch,"base_version_code")),
                        "patchVersion",Math.toIntExact(Db.num(patch,"patch_version")),
                        "downloadUrl",patch.get("download_url").toString(),
                        "patchSha256",patch.get("patch_sha256").toString(),
                        "patchSignature",patch.get("patch_signature").toString(),
                        "patchBytes",Db.num(patch,"patch_bytes"),
                        "notes",patch.get("notes").toString()));
                }
            }
            if(!hot.isEmpty())data.put("hotUpdate",hot);
        }
        var display=active(db,"A10","H5",false);
        if(display!=null) {
            var pool=parse(display.get("body"),OpsController.Domains.class);
            pool.origins().stream().filter(h->"HEALTHY".equals(state(h))).findFirst()
                .ifPresent(origin->data.put("shareOrigin",origin));
        }
    }

    static String normalize(String value) {
        return Normalizer.normalize(value,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
            .replaceAll("[^\\p{IsHan}a-z0-9]","");
    }
    // Only an already verified provider registration, never a supplied device name.
    static List<String> subjects(Db db,long user) {
        return db.list("""
            SELECT LOWER(SHA2(CONCAT('PERSON:',LOWER(id_card_hash)),256)) fingerprint FROM usr_account
             WHERE user_id=? AND age_status='ADULT_VERIFIED' AND id_card_hash REGEXP '^[0-9a-fA-F]{64}$'
               AND id_card_hash<>REPEAT('0',64)
            UNION
            SELECT LOWER(SHA2(CONCAT('DEVICE:',HEX(registration_mac)),256)) fingerprint FROM push_device
             WHERE user_id=? AND verified_at IS NOT NULL AND revoked_at IS NULL
            """,user,user).stream().map(m->m.get("fingerprint").toString()).toList();
    }
    // Only new Web restrictions apply beyond chat. The buyer (including when an agent
    // places the order) is checked inside the business transaction after idempotent replay.
    static void assertNewBusiness(Db db,long user) {
        require(db.find("SELECT 1 FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR SHARE",user)!=null,40302);

        require(!hasWebRestrictions(db) || !webRestricted(db,user),40302);
    }
    private static boolean hasWebRestrictions(Db db) {
        return db.find("""
            SELECT 1 FROM plat_web_publication WHERE area='A9' AND subject_key LIKE 'BLOCK:%'
            AND published IS NOT NULL LIMIT 1 FOR SHARE
            """)!=null;
    }
    private static boolean webRestricted(Db db,long user) {
        for(String key:subjects(db,user)) {
            var entry=active(db,"A9","BLOCK:"+key,true);
            if(entry!=null && entry.containsKey("web_published") && parse(entry.get("body"),OpsController.Restriction.class).blocked())
                return true;
        }
        return false;
    }
    static void assertAfterSaleOpen(Db db,long club,long buyer) {
        if(hasWebRestrictions(db) && webRestricted(db,buyer))require(afterSaleCase(db,club,buyer),40302);
    }
    // A channel label is not authorization. Do not accept an order ID or a
    // claim of payment supplied by the caller. Match a server-held case to the buyer AND store.
    private static boolean afterSaleCase(Db db,long club,long buyer) {
        var tenant=db.one("SELECT is_official_demo FROM club_tenant WHERE club_id=? FOR SHARE",club);
        return db.find(Db.flag(tenant,"is_official_demo")?"""
            SELECT 1 FROM demo_order o WHERE o.club_id=? AND o.buyer=? AND o.channel='DEMO_SIMULATED'
            AND (o.paid_at IS NOT NULL OR EXISTS(
                SELECT 1 FROM demo_complaint c WHERE c.club_id=o.club_id AND c.order_id=o.order_id
                  AND c.customer_user_id=o.buyer AND c.state IN ('OPEN','APPEALED') FOR SHARE)
              OR EXISTS(SELECT 1 FROM demo_refund r WHERE r.club_id=o.club_id AND r.order_id=o.order_id
                  AND r.status IN ('PENDING_FIRST','PENDING_FINAL','RETURNED') FOR SHARE))
            LIMIT 1 FOR SHARE
            """:"""
            SELECT 1 FROM trd_order o WHERE o.club_id=? AND o.customer_user_id=?
            AND (o.paid_at IS NOT NULL OR EXISTS(
                SELECT 1 FROM order_complaint c WHERE c.club_id=o.club_id AND c.order_id=o.order_id
                  AND c.customer_user_id=o.customer_user_id AND c.state IN ('OPEN','APPEALED') FOR SHARE)
              OR EXISTS(SELECT 1 FROM trd_order_refund r WHERE r.club_id=o.club_id AND r.order_id=o.order_id
                  AND r.customer_user_id=o.customer_user_id AND r.refund_status NOT IN ('REJECTED','FAILED') FOR SHARE))
            LIMIT 1 FOR SHARE
            """,club,buyer)!=null;
    }
    private static long afterSaleBuyer(Db db,long club,long conversation,long sender) {
        // ChatController has already authorized the actual participant/assigned staff.
        // Resolve the customer from the same live room, never from a staff sender or order card.
        return Db.num(db.one("""
            SELECT c.customer_id FROM chat_conversation c JOIN direct_chat d USING(club_id,conversation_id)
            WHERE c.club_id=? AND c.conversation_id=? AND d.channel='AFTERSALE' AND d.archived_id=0
              AND c.closed_at IS NULL AND ? IN (c.customer_id,c.staff_user_id)
              AND d.first_user_id=LEAST(c.customer_id,c.staff_user_id)
              AND d.second_user_id=GREATEST(c.customer_id,c.staff_user_id)
            FOR SHARE
            """,club,conversation,sender),"customer_id");
    }
    static void assertSend(Db db,Session s,long conversation,boolean afterSale,String text,int extras) {
        // New-message transaction only. No change to history, appeals, system events or retries.
        var policy=active(db,"A9","WORDS",true);
        if(policy!=null && extras==0) {
            var canonical=normalize(text);
            require(parse(policy.get("body"),OpsController.Words.class).terms().stream()
                .noneMatch(canonical::contains),40302);
        }

        boolean hasWeb=hasWebRestrictions(db);
        if(!hasWeb && db.find("SELECT 1 FROM plat_ops_vote WHERE area='A9' AND subject_key LIKE 'BLOCK:%' AND allowed=1 LIMIT 1 FOR SHARE")==null)
            return;
        boolean restricted=false;
        for(String key:subjects(db,s.user())) {
            var entry=active(db,"A9","BLOCK:"+key,true);
            if(entry!=null && parse(entry.get("body"),OpsController.Restriction.class).blocked()) {
                // Keep existing V039 message policy, even for a protected room.
                require(entry.containsKey("web_published"),40302);
                restricted=true;
            }
        }
        if(afterSale && hasWeb) {
            long buyer=afterSaleBuyer(db,s.club(),conversation,s.user());
            if(restricted || buyer!=s.user() && webRestricted(db,buyer))require(afterSaleCase(db,s.club(),buyer),40302);
        } else if(restricted)require(db.find("""
            SELECT 1 FROM order_chat WHERE club_id=? AND conversation_id=? FOR SHARE
            """,s.club(),conversation)!=null,40302);
    }
}
