package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.PlatformMoney.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

@RestController
@RequestMapping("/platform-api/v1/ops/finance")
class PlatformPartners {
    private final Db db;
    private final PlatformSession web;
    private final PlatformPolicies policies;
    // A provider can only return a verified, final contract receipt matching the exact
    // subject. A network fetch or signature supplied by a browser is never accepted.
    interface Agreements { Optional<String> confirmedDigest(long promoterId,String subject); }
    private final Optional<Agreements> contracts;

    PlatformPartners(Db db,PlatformSession web,PlatformPolicies policies,Optional<Agreements> contracts) {
        this.db=db; this.web=web; this.policies=policies; this.contracts=contracts;
    }
    record Level(String revision,String task,JsonNode rules,JsonNode minimum,JsonNode rankOrder) {}
    record Partner(String revision,String task,JsonNode rules,String reason,String code) {}
    private static int small(JsonNode n) {
        require(n!=null && n.isIntegralNumber() && n.canConvertToInt() && n.intValue()>=0 && n.intValue()<=999999,40000);
        return n.intValue();
    }
    private static void version(Map<String,Object> current,String revision) {
        require(current!=null && num(current,"pcf_revision")==identifier(revision),40907);
    }

    @PostMapping("/levels/{target}") @PlatformAccess("A13.write")
    Api<?> levels(@PathVariable long target,@RequestBody Confirm<Level> input) {
        var v=input.terms();
        require(v.task()!=null && target>=0,40000);
        return web.confirmedWrite("level:"+target,v,input.currentPassword(),()->{
            long level=target==0?id():target;
            var current=db.find("SELECT pcf_revision,status FROM plat_promoter_level WHERE level_id=? FOR UPDATE",level);
            if(target==0)require(current==null && "CREATE".equals(v.task()) && "0".equals(v.revision()),40907);
            else {version(current,v.revision());require(!"CREATE".equals(v.task()),40907);}
            switch(v.task()) {
                case "CREATE","EDIT" -> {
                    require(v.rules()!=null,40000);
                    int minimum=small(v.minimum()),sort=small(v.rankOrder());
                    policies.applyPartner(level,v.rules(),true);
                    db.update("UPDATE plat_promoter_level SET min_active_clubs=?,sort_order=? WHERE level_id=?",minimum,sort,level);
                }
                case "ENABLE" -> {
                    require(!flag(current,"status"),40907);
                    db.update("UPDATE plat_promoter_level SET status=1 WHERE level_id=?",level);
                }
                case "DISABLE","DELETE" -> {
                    require(db.find("SELECT 1 FROM plat_promoter WHERE level_id=? LIMIT 1 FOR UPDATE",level)==null,40906);
                    require(db.find("""
                        SELECT 1 FROM plat_promoter_level WHERE level_id<>? AND status=1
                          AND min_active_clubs=0 LIMIT 1 FOR UPDATE
                        """,level)!=null,40906);
                    if("DELETE".equals(v.task())) {
                        require(!flag(current,"status") && db.find("""
                            SELECT 1 FROM ops_proposal WHERE scope='LEVEL' AND target_id=?
                            """,level)==null,40907);
                        db.update("DELETE FROM plat_promoter_level WHERE level_id=?",level);
                    } else {
                        require(flag(current,"status"),40907);
                        db.update("UPDATE plat_promoter_level SET status=0 WHERE level_id=?",level);
                    }
                }
                default -> throw fail(40000);
            }
            return Map.of("levelId",Long.toString(level),"state","APPLIED");
        });
    }
    @PostMapping("/partners/{pid}") @PlatformAccess("A14.write")
    Api<?> partner(@PathVariable long pid,@RequestBody Confirm<Partner> input) {
        var v=input.terms();
        require(pid>0 && v.task()!=null,40000);
        return web.confirmedWrite("partner:"+pid,v,input.currentPassword(),()->{
            var current=db.find("""
                SELECT pcf_revision,pcf_code_live,promo_code_norm FROM plat_promoter
                WHERE promoter_id=? AND promoter_status='ACTIVE' FOR UPDATE
                """,pid);
            version(current,v.revision());
            switch(v.task()) {
                case "POLICY" -> {
                    require(v.rules()!=null,40000);
                    policies.applyPartner(pid,v.rules(),false);
                }
                case "ISSUE" -> {
                    PlatformPromotion.webPartner(db,pid);
                    String code=v.code()==null || v.code().isBlank()?(String)current.get("promo_code_norm"):
                        new IdentityController.Invite(v.code()).code();
                    var earlier=current.get("promo_code_norm");
                    if(!code.equals(earlier)) {
                        // Immutable referral attribution still references the old code.
                        require(db.find("SELECT 1 FROM club_tenant WHERE promoter_id=? LIMIT 1 FOR UPDATE",pid)==null,40906);
                        require(db.find("SELECT 1 FROM club_invite_code WHERE invite_code_norm=? LIMIT 1 FOR SHARE",code)==null,40907);
                    } else require(!flag(current,"pcf_code_live"),40907);
                    db.update("""
                        UPDATE plat_promoter SET promo_code_display=?,promo_code_norm=?,pcf_code_live=1
                        WHERE promoter_id=?
                        """,code,code,pid);
                }
                case "PAUSE" -> {
                    require(flag(current,"pcf_code_live"),40907);
                    db.update("UPDATE plat_promoter SET pcf_code_live=0 WHERE promoter_id=?",pid);
                }
                default -> throw fail(40000);
            }
            return Map.of("state","APPLIED");
        });
    }
    @PostMapping("/admissions/{pid}") @PlatformAccess("A14.approve")
    Api<?> admission(@PathVariable long pid,@RequestBody Confirm<Partner> input) {
        var v=input.terms();
        require(v.task()!=null && Set.of("ACCEPT","DECLINE","VERIFY").contains(v.task()),40000);
        return web.confirmedWrite("admission:"+pid,v,input.currentPassword(),()->{
            var current=db.find("""
                SELECT pcf_revision FROM plat_promoter WHERE promoter_id=? AND promoter_status='PENDING_AUDIT' FOR UPDATE
                """,pid);
            version(current,v.revision());
            boolean reject="DECLINE".equals(v.task());
            var owner=reject?null:PlatformPromotion.party(db,pid,true);
            String subject=sha("partner-contract:v1:"+pid+":"+(reject?"declined":web.encode(new TreeMap<>(owner))));
            if(!"VERIFY".equals(v.task())) {
                db.update("""
                    INSERT INTO pcf_admission(promoter_id,actor,actor_revision,subject_digest,reason,outcome)
                    VALUES(?,?,?,UNHEX(?),?,?)
                    """,pid,web.actor(),web.revision(),subject,reason(v.reason()),reject?"REJECTED":"AWAITING_CONTRACT");
                if(reject) {
                    db.update("UPDATE plat_promoter SET promoter_status='REJECTED',pcf_code_live=0 WHERE promoter_id=?",pid);
                    return Map.of("state","REJECTED");
                }
            }
            require(db.find("""
                SELECT 1 FROM pcf_admission a JOIN plat_web_admin m ON m.actor=a.actor AND m.enabled=1 AND m.revision=a.actor_revision
                WHERE a.promoter_id=? AND a.subject_digest=UNHEX(?) AND a.outcome='AWAITING_CONTRACT' FOR SHARE
                """,pid,subject)!=null,40907);
            boolean natural="NATURAL_PERSON".equals(owner.get("entity_type"));
            require(num(owner,"bps")>=1500 && num(owner,"bps")<=3300,40907);
            require(natural ? num(owner,"linked_club_id")==0 && owner.get("person").equals(owner.get("tax_hash"))
                && "PERSONAL_TAX_WITHHOLD".equals(owner.get("settlement_channel")) :
                Set.of("ENTERPRISE","INDIVIDUAL_BIZ").contains(owner.get("entity_type"))
                && "BANK_INVOICE".equals(owner.get("settlement_channel")),40907);
            var contract=contracts.flatMap(provider->provider.confirmedDigest(pid,subject));
            if(contract.isEmpty())return Map.of("state","AWAITING_CONTRACT");
            String document=contract.orElseThrow();
            require(document.matches("(?!0{64})[a-f0-9]{64}"),40907);
            db.update("INSERT INTO pcf_contract(promoter_id,subject_digest,receipt_digest) VALUES(?,UNHEX(?),UNHEX(?))",
                pid,subject,document);
            require(db.update("""
                UPDATE plat_promoter SET promoter_status='ACTIVE',esign_promoter_contract_id=?,pcf_code_live=0
                WHERE promoter_id=? AND promoter_status='PENDING_AUDIT'
                """,document,pid)==1,40907);
            return Map.of("state","ACTIVE");
        });
    }
}
