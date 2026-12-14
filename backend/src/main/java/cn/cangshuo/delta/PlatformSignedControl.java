package cn.cangshuo.delta;

import com.nimbusds.jwt.JWTClaimsSet;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.GovernanceKeys.*;

// Only the isolated, direct approval client can call these routes. There is no
// signing service in the web app. Origin/proxy checks, legacy grants and provider
// proofs are required in addition to the current platform session's live RBAC.
@RestController @GovernanceLab
@RequestMapping("/platform-api/v1/ops")
class PlatformSignedControl {
    private final PlatformGovernance governance;
    private final PlatformPromotion promotion;
    private final PlatformSession web;
    private final Db db;
    PlatformSignedControl(PlatformGovernance governance,PlatformPromotion promotion,PlatformSession web,Db db) {
        this.db=db;
        this.governance=governance;this.promotion=promotion;this.web=web;
    }
    static String route(JWTClaimsSet claims,HttpServletRequest request,String idem,boolean console) {
        String uri=request.getRequestURI();
        if(!console) {
            require(Collections.disjoint(claims.getClaims().keySet(),Set.of("webPath","webKey","webMethod")),40302);
            return uri;
        }
        require("POST".equals(request.getMethod()) && "POST".equals(claims.getClaim("webMethod"))
            && uri.startsWith("/platform-api/v1/ops/") && uri.equals(claims.getClaim("webPath"))
            && idem!=null && sha(idem).equals(claims.getClaim("webKey")),40302);
        return "/platform-api/v1/"+uri.substring("/platform-api/v1/ops/".length());
    }
    // Persist only a non-secret revision beside the immutable decision ID. A legacy
    // grant cannot be substituted for an earlier authenticated web maker.
    private Object receipt(Api<?> result) {
        var row=(Map<?,?>)result.data();
        return Map.of("decisionId",row.get("decisionId"),"authorizationRevision",Long.toString(web.revision()));
    }
    private void prior(Map<String,Object> decision,String permission) {
        require(decision!=null,40302);
        long actor=Db.num(decision,"actor");
        require(actor!=web.actor() && !web.recheck(actor,permission).equals(web.person()),40302);
        require(db.find("""
            SELECT 1 FROM plat_web_receipt r JOIN plat_web_admin a USING(actor)
            WHERE r.actor=? AND r.key_digest=? AND r.result_json->>'$.decisionId'=?
              AND r.result_json->>'$.authorizationRevision'=CAST(a.revision AS CHAR) AND a.enabled=1 FOR SHARE
            """,actor,decision.get("key_digest"),decision.get("decision_id").toString())!=null,40302);
    }
    private void previous(PlatformGovernance.Permit p) {
        String first=switch(p.op()) {
            case "OPEN","REJECT" -> "REVIEW";
            case "ACTIVATE" -> "PAY_DRAFT";
            case "CLOSE" -> "CHECK";
            case "RESOLVE" -> "PROPOSE";
            default -> null;
        };
        if(first==null)return;
        prior(db.find("""
            SELECT d.actor,d.key_digest,d.decision_id FROM gov_decision d JOIN gov_grant g USING(token_digest)
            WHERE d.target_id=? AND COALESCE(d.club_id,0)=? AND d.operation=? AND d.evidence_digest=UNHEX(?)
              AND g.actor=d.actor AND g.target_id=d.target_id AND g.operation=d.operation
              AND (g.club_id<=>d.club_id) AND g.revoked_at IS NULL FOR SHARE
            """,p.target(),p.club(),first,p.snapshot()),switch(first) {
                case "REVIEW" -> "A2.write";
                case "PROPOSE" -> "A5.write";
                default -> "A3.write";
            });
    }
    private void previous(PlatformPromotion.Permit p) {
        String first=switch(p.op()) {
            case "PENALTY","RELEASE" -> "FREEZE";
            case "PAY" -> "REVIEW";
            default -> null;
        };
        if(first==null)return;
        prior(db.find("""
            SELECT d.actor,d.key_digest,d.decision_id FROM promo_decision d JOIN promo_grant g USING(token_digest)
            WHERE d.target_id=? AND d.club_id=? AND d.promoter_id=? AND d.operation=?
              AND d.amount_cents=? AND d.tax_cents=? AND g.actor=d.actor AND g.target_id=d.target_id
              AND g.operation=d.operation AND g.promoter_id=d.promoter_id AND g.club_id=d.club_id
              AND g.revoked_at IS NULL FOR SHARE
            """,p.target(),p.club(),p.pid(),first,p.amount(),p.tax()),"A15.write");
    }
    private Object governed(PlatformGovernance.Permit p,HttpServletRequest r) {
        var result=governance.decide(p,r);
        // Native callers can retry a decision with a freshly signed grant.
        // The bridge must never relabel that native receipt as a web maker.
        require(db.find("""
            SELECT 1 FROM gov_decision WHERE decision_id=? AND actor=?
              AND token_digest=UNHEX(?) AND key_digest=UNHEX(?) FOR SHARE
            """,((Map<?,?>)result.data()).get("decisionId"),web.actor(),p.token(),p.idem())!=null,40900);
        return receipt(result);
    }
    private Api<?> decide(HttpServletRequest r) {
        var permit=governance.parse(r,true);
        return web.write(r.getRequestURI(),List.of(r.getRequestURI(),permit.token()),
            ()->{governance.checkActor(r,permit,web);previous(permit);},()->governed(permit,r));
    }
    @PostMapping("/governance/intakes/{target}/review") @PlatformAccess("A2.write")
    Api<?> review(HttpServletRequest r) {return decide(r);}
    @PostMapping({"/governance/intakes/{target}/open","/governance/intakes/{target}/reject"}) @PlatformAccess("A2.approve")
    Api<?> finalDecision(HttpServletRequest r) {return decide(r);}
    @PostMapping({"/clubs/{club}/payment-config-versions","/governance/closures/{club}/check"}) @PlatformAccess("A3.write")
    Api<?> changes(HttpServletRequest r) {return decide(r);}
    @PostMapping({"/clubs/{club}/payment-config-versions/{version}/activate","/governance/closures/{club}/close"})
    @PlatformAccess("A3.approve")
    Api<?> activate(HttpServletRequest r) {return decide(r);}
    @PostMapping("/clubs/{club}/wechat-ps-check") @PlatformAccess("A4.write")
    Api<?> inspect(HttpServletRequest r) {return decide(r);}
    @PostMapping("/finance/exceptions/{target}/propose") @PlatformAccess("A5.write")
    Api<?> propose(HttpServletRequest r) {return decide(r);}
    @PostMapping("/finance/exceptions/{target}/resolve") @PlatformAccess("A5.approve")
    Api<?> resolve(HttpServletRequest r) {return decide(r);}

    private Api<?> promote(HttpServletRequest r) {
        var permit=promotion.parse(r,true);
        return web.write(r.getRequestURI(),List.of(r.getRequestURI(),permit.token(),permit.proof()),
            ()->{promotion.checkActor(r,permit,web);previous(permit);},()->receipt(promotion.decide(permit,r)));
    }
    @PostMapping({"/promotions/{target}/certify","/promotions/{target}/decline"}) @PlatformAccess("A14.approve")
    Api<?> certification(HttpServletRequest r) {return promote(r);}
    @PostMapping({"/promotions/{target}/freeze","/promotions/{target}/seal","/promotions/{target}/review"})
    @PlatformAccess("A15.write")
    Api<?> settlement(HttpServletRequest r) {return promote(r);}
    @PostMapping({"/promotions/{target}/penalty","/promotions/{target}/release","/promotions/{target}/pay",
        "/promotions/{target}/deny","/promotions/{target}/deny_legacy"})
    @PlatformAccess("A15.approve")
    Api<?> payment(HttpServletRequest r) {return promote(r);}
}
