package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.*;
import java.util.function.LongConsumer;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.*;

@RestController @GovernanceLab
class PlatformGovernance {
    static final String ATTRIBUTE="delta.governance.permit";
    static final String OPEN="/platform-api/v1/governance/intakes/";
    static final String CLOSE="/platform-api/v1/governance/closures/";
    static final String CLUBS="/platform-api/v1/clubs/";
    static final String DRAFT=CLUBS+"{clubId}/payment-config-versions";
    static final String ACTIVATE=DRAFT+"/{version}/activate";
    static final String CHECK_PS=CLUBS+"{clubId}/wechat-ps-check";
    static final String CASE="/platform-api/v1/finance/exceptions";
    private static final Set<String> HEADERS=Set.of("host","authorization","x-client-type","idempotency-key","user-agent",
        "accept","accept-encoding","accept-language","cache-control","pragma","connection","content-length","http2-settings","upgrade");
    private final Db db;
    private final GovernanceKeys keys;
    private final GovernanceOpening opening;
    private final GovernanceSettlement settlement;
    private final GovernanceExceptions corrections;
    private final PaymentGovernance payments;
    PlatformGovernance(Db db,GovernanceKeys keys,GovernanceOpening opening,GovernanceSettlement settlement,
                       GovernanceExceptions corrections,PaymentGovernance payments) {
        this.payments=payments;
        this.db=db; this.keys=keys; this.opening=opening; this.settlement=settlement; this.corrections=corrections;
    }
    record Permit(String subject,String token,Instant expires,String op,long target,long club,String snapshot,String idem,
                  PaymentGovernance.Terms terms) {}
    record Actor(long id,String person) {}
    record Plan(String digest,Long club,Map<String,?> details,Runnable bootstrap,LongConsumer commit) {}

    Permit authenticate(HttpServletRequest r) {return parse(r,false);}
    Permit parse(HttpServletRequest r,boolean console) {
        for(String name:Collections.list(r.getHeaderNames())) require(HEADERS.contains(name.toLowerCase(Locale.ROOT))
            || console && "X-Operator-Proof".equalsIgnoreCase(name),40302);
        require("PLATFORM_WEB".equals(one(r,"X-Client-Type",40302)),40302);
        boolean write="POST".equals(r.getMethod());
        require((write || "GET".equals(r.getMethod())) && r.getQueryString()==null && r.getContentLengthLong()<=0,40000);
        String idem=write?one(r,"Idempotency-Key",40002):null;
        require(write?idem.matches("[A-Za-z0-9_.:-]{1,128}"):r.getHeader("Idempotency-Key")==null,40002);
        String bearer=one(r,"Authorization",40100);
        require(bearer.startsWith("Bearer "),40100);
        String raw=console?one(r,"X-Operator-Proof",40100):bearer.substring(7);
        var c=keys.verified(raw,"operator");
        String uri=PlatformSignedControl.route(c,r,idem,console);
        String op=field(c,"operation","REVIEW|OPEN|REJECT|PROPOSE|RESOLVE|CHECK|CLOSE|PAY_DRAFT|ACTIVATE|PS_CHECK");
        String target=field(c,"target","[1-9][0-9]{0,18}");
        String prefix=switch(op) {
            case "REVIEW","OPEN","REJECT" -> OPEN;
            case "CHECK","CLOSE" -> CLOSE;
            case "PAY_DRAFT","ACTIVATE","PS_CHECK" -> CLUBS;
            default -> CASE+"/";
        };
        String club=field(c,"club",prefix.equals(OPEN)?"0":"[1-9][0-9]{0,18}");
        String path=switch(op) {
            case "PAY_DRAFT" -> CLUBS+club+"/payment-config-versions";
            case "ACTIVATE" -> CLUBS+club+"/payment-config-versions/"+target+"/activate";
            case "PS_CHECK" -> CLUBS+club+"/wechat-ps-check";
            default -> prefix+target+"/"+op.toLowerCase(Locale.ROOT);
        };
        require(path.equals(uri) || (!write && prefix.equals(CASE+"/") && CASE.equals(uri)),40302);
        String snapshot=field(c,"snapshot",write?"[a-f0-9]{64}":"PREVIEW");
        return new Permit(sha(field(c,"sub","[A-Za-z0-9_-]{16,96}")),sha(raw),c.getExpirationTime().toInstant(),
            op,Long.parseLong(target),Long.parseLong(club),snapshot,write?sha(idem):null,
            "PAY_DRAFT".equals(op)?PaymentGovernance.Terms.from(c):null);
    }

    void checkActor(HttpServletRequest r,Permit p,PlatformSession web) {
        keys.direct(r);
        require(db.find("SELECT token_digest FROM gov_grant WHERE token_digest=UNHEX(?) FOR UPDATE",p.token())!=null,40302);
        var a=authority(p);
        require(a.id()==web.actor() && a.person().equals(web.person()) && sha(web.key()).equals(p.idem()),40302);
    }
    private Actor authority(Permit p) {
        var grant=db.find("""
            SELECT a.actor,u.id_card_hash FROM gov_operator a JOIN gov_grant g USING(actor)
            JOIN usr_account u ON u.user_id=a.actor
            WHERE g.token_digest=UNHEX(?) AND a.subject_digest=UNHEX(?) AND g.target_id=? AND g.operation=?
              AND COALESCE(g.club_id,0)=? AND g.revoked_at IS NULL AND g.expires_at>UTC_TIMESTAMP(3)
              AND a.revoked_at IS NULL AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
              AND a.person_digest=UNHEX(u.id_card_hash)
              AND NOT EXISTS(SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=a.actor)
            FOR SHARE
            """,p.token(),p.subject(),p.target(),p.op(),p.club());
        require(grant!=null && p.expires().isAfter(Instant.now()),40302);
        return new Actor(num(grant,"actor"),grant.get("id_card_hash").toString().toLowerCase(Locale.ROOT));
    }
    private Plan plan(Actor a,Permit p) {
        if(p.club()>0) {
            require(db.find("""
                SELECT 1 FROM club_tenant t JOIN usr_account u ON u.user_id=t.owner_user_id
                WHERE t.club_id=? AND t.club_status='ACTIVE' AND t.is_official_demo=0
                  AND u.user_id<>? AND u.id_card_hash<>?
                  AND NOT EXISTS(SELECT 1 FROM gov_decision d JOIN gov_proof k ON k.application_id=d.target_id
                    WHERE d.club_id=t.club_id AND d.operation='OPEN' AND k.stage='LICENSE'
                      AND (k.person_digest=UNHEX(?) OR k.principal_digest=UNHEX(?)) FOR SHARE)
                  AND NOT EXISTS(SELECT 1 FROM club_staff st JOIN usr_account x USING(user_id)
                    WHERE st.club_id=t.club_id AND (st.user_id=? OR x.id_card_hash=?) FOR SHARE)
                  AND NOT EXISTS(SELECT 1 FROM club_player_profile pf JOIN usr_account x USING(user_id)
                    WHERE pf.club_id=t.club_id AND (pf.user_id=? OR x.id_card_hash=?) FOR SHARE)
                  AND NOT EXISTS(SELECT 1 FROM plat_promoter y JOIN usr_account x USING(user_id)
                    WHERE y.promoter_id=t.promoter_id AND (y.user_id=? OR x.id_card_hash=? OR y.tax_id_or_idcard_hash=?) FOR SHARE)
                FOR UPDATE
                """,p.club(),a.id(),a.person(),a.person(),a.person(),a.id(),a.person(),
                a.id(),a.person(),a.id(),a.person(),a.person())!=null,40302);
        }
        return switch(p.op()) {
            case "REVIEW","OPEN","REJECT" -> opening.prepare(a,p);
            case "CHECK","CLOSE" -> settlement.prepare(p);
            case "PAY_DRAFT","ACTIVATE","PS_CHECK" -> payments.prepare(a,p);
            default -> corrections.prepare(a,p);
        };
    }

    @GetMapping(value={OPEN+"{id}/{operation}",CLOSE+"{id}/{operation}",CASE,CASE+"/{id}/{operation}",DRAFT,ACTIVATE,CHECK_PS},
        params={"!clubId","!day"})
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> preview(@RequestAttribute(ATTRIBUTE) Permit permit,HttpServletRequest r) {
        keys.direct(r);
        var actor=authority(permit);
        var plan=plan(actor,permit);
        authority(permit);
        return ok(Map.of("operation",permit.op(),"targetId",Long.toString(permit.target()),
            "snapshot",plan.digest(),"details",plan.details()));
    }
    private void independent(Actor actor,Permit p,String snapshot) {
        String first=switch(p.op()) {
            case "OPEN","REJECT" -> "REVIEW";
            case "CLOSE" -> "CHECK";
            case "RESOLVE" -> "PROPOSE";
            case "ACTIVATE" -> "PAY_DRAFT";
            default -> null;
        };
        if(first==null)return;
        var row=db.find("""
            SELECT a.actor,LOWER(HEX(a.person_digest)) person FROM gov_decision d JOIN gov_operator a USING(actor)
            JOIN usr_account u ON u.user_id=a.actor
            WHERE d.target_id=? AND d.operation=? AND d.evidence_digest=UNHEX(?) AND COALESCE(d.club_id,0)=?
              AND a.revoked_at IS NULL AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
              AND a.person_digest=UNHEX(u.id_card_hash)
              AND NOT EXISTS(SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=a.actor)
            FOR SHARE
            """,p.target(),first,snapshot,p.club());
        require(row!=null && num(row,"actor")!=actor.id() && !actor.person().equals(row.get("person")),40302);
        // The reviewer may have become a participant since the first decision. Re-evaluate
        // the same rules in this SERIALIZABLE transaction, never executing the prior plan.
        var previous=new Actor(num(row,"actor"),row.get("person").toString());
        require(plan(previous,p).digest().equals(snapshot),40907);
    }

    @PostMapping({OPEN+"{id}/{operation}",CLOSE+"{id}/{operation}",CASE+"/{id}/{operation}",DRAFT,ACTIVATE,CHECK_PS})
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> decide(@RequestAttribute(ATTRIBUTE) Permit permit,HttpServletRequest r) {
        keys.direct(r);
        require(permit.idem()!=null,40002);
        require(db.find("SELECT token_digest FROM gov_grant WHERE token_digest=UNHEX(?) FOR UPDATE",permit.token())!=null,40302);
        var a=authority(permit);
        var prior=db.find("""
            SELECT operation,target_id,club_id,decision_id,LOWER(HEX(evidence_digest)) snapshot
            FROM gov_decision WHERE actor=? AND key_digest=UNHEX(?) FOR SHARE
            """,a.id(),permit.idem());
        if(prior!=null) {
            require(permit.op().equals(prior.get("operation")) && permit.target()==num(prior,"target_id")
                && permit.snapshot().equals(prior.get("snapshot"))
                && (permit.club()==0 || permit.club()==num(prior,"club_id")),40900);
            if(permit.terms()!=null) payments.checkReplay(permit);
            authority(permit);
            return ok(result(permit,num(prior,"decision_id"),asLong(prior.get("club_id"))));
        }
        var plan=plan(a,permit);
        require(plan.digest().equals(permit.snapshot()),40907);
        independent(a,permit,plan.digest());
        long decision=id();
        plan.bootstrap().run();
        db.update("""
            INSERT INTO gov_decision(decision_id,target_id,operation,actor,club_id,token_digest,key_digest,evidence_digest)
            VALUES(?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?))
            """,decision,permit.target(),permit.op(),a.id(),plan.club(),permit.token(),permit.idem(),plan.digest());
        plan.commit().accept(decision);
        authority(permit);
        return ok(result(permit,decision,plan.club()));
    }
    private Long asLong(Object id) {return id==null?null:((Number)id).longValue();}
    private Map<String,String> result(Permit p,long decision,Long club) {
        return Map.of("decisionId",Long.toString(decision),"operation",p.op(),"clubId",Objects.toString(club,""));
    }
}
