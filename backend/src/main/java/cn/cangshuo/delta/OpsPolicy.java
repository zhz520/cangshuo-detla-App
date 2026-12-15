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
            data.put("version",versions);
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
        if(db.find("""
            SELECT 1 FROM plat_web_publication WHERE area='A9' AND subject_key LIKE 'BLOCK:%'
            AND published IS NOT NULL LIMIT 1 FOR SHARE
            """)==null)return;
        for(String key:subjects(db,user)) {
            var entry=active(db,"A9","BLOCK:"+key,true);
            if(entry!=null && entry.containsKey("web_published"))
                require(!parse(entry.get("body"),OpsController.Restriction.class).blocked(),40302);
        }
    }
    private static boolean protectedConversation(Db db,long club,long conversation) {
        return db.find("""
            SELECT 1 FROM direct_chat WHERE club_id=? AND conversation_id=? AND channel='AFTERSALE'
            AND archived_id=0 LIMIT 1 FOR SHARE
            """,club,conversation)!=null || db.find("""
            SELECT 1 FROM order_chat WHERE club_id=? AND conversation_id=? LIMIT 1 FOR SHARE
            """,club,conversation)!=null;
    }
    static void assertSend(Db db,Session s,long conversation,String text,int extras) {
        // New-message transaction only. No change to history, appeals, system events or retries.
        var policy=active(db,"A9","WORDS",true);
        if(policy!=null && extras==0) {
            var canonical=normalize(text);
            require(parse(policy.get("body"),OpsController.Words.class).terms().stream()
                .noneMatch(canonical::contains),40302);
        }
        if(db.find("SELECT 1 FROM plat_ops_vote WHERE area='A9' AND subject_key LIKE 'BLOCK:%' AND allowed=1 LIMIT 1 FOR SHARE")==null
            && db.find("SELECT 1 FROM plat_web_publication WHERE area='A9' AND subject_key LIKE 'BLOCK:%' AND published IS NOT NULL LIMIT 1 FOR SHARE")==null)
            return;
        for(String key:subjects(db,s.user())) {
            var entry=active(db,"A9","BLOCK:"+key,true);
            if(entry!=null && parse(entry.get("body"),OpsController.Restriction.class).blocked())
                require(entry.containsKey("web_published") && protectedConversation(db,s.club(),conversation),40302);
        }
    }
}
