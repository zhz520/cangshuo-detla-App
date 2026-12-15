package cn.cangshuo.delta;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.PlatformMoney.*;

/** Documentary approval, rejection and *sandbox only* activation are disjoint
 * terminal decisions. Reverting or changing terms always requires a new draft. */
@RestController
@RequestMapping("/platform-api/v1/ops/finance/payments")
class PlatformPaymentReview {
    private final Db db;
    private final PlatformSession web;
    private final Optional<PaymentGovernance> lab;

    PlatformPaymentReview(Db db,PlatformSession web,Optional<PaymentGovernance> lab) {
        this.db=db; this.web=web; this.lab=lab;
    }
    record Decision(String action,String scopeDigest,String reason) {}

    @GetMapping("/{club}") @PlatformAccess("A3.read")
    Api<?> list(@PathVariable long club,@RequestParam(defaultValue="1") int page) {
        return web.read("payment-drafts:"+club+":"+page,()->{
            require(club>0 && db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0",club)!=null,40400);
            var list=PlatformFinanceDesk.page(db,page,"""
                SELECT CAST(d.config_version AS CHAR) version,CAST(d.maker AS CHAR) makerId,
                  CONCAT('****',RIGHT(v.receiver_ref,4)) maskedReceiver,CONCAT('wx…',RIGHT(v.app_ref,4)) maskedApp,
                  LOWER(HEX(d.scope_digest)) scopeDigest,LEFT(v.evidence_ref,12) evidencePrefix,
                  DATE_FORMAT(d.created_at+INTERVAL 24 HOUR,'%Y-%m-%d %H:%i UTC') expiresAt,
                  CASE WHEN r.outcome='SANDBOX_ACTIVE' AND v.state='RETIRED' THEN 'RETIRED'
                    WHEN r.decision_id IS NOT NULL THEN r.outcome
                    WHEN d.created_at<=UTC_TIMESTAMP(3)-INTERVAL 24 HOUR THEN 'EXPIRED'
                    WHEN v.state<>'DRAFT' OR a.enabled<>1 OR a.revision<>d.maker_revision OR a.must_rotate=1
                      OR a.retired_at IS NOT NULL OR EXISTS (SELECT 1 FROM pay_config_version n
                        WHERE n.club_id=d.club_id AND n.config_version>d.config_version) THEN 'STALE'
                    ELSE 'PENDING' END state,r.reason
                FROM plat_lc_payment_draft d JOIN pay_config_version v USING(club_id,channel,config_version)
                JOIN plat_web_admin a ON a.actor=d.maker
                LEFT JOIN pcf_activation_review r USING(club_id,config_version)
                WHERE d.club_id=? ORDER BY d.config_version DESC
                """,club);
            var result=new LinkedHashMap<>(list);
            result.put("sandbox",lab.map(PaymentGovernance::webSandbox).orElse(false));
            result.put("clubId",Long.toString(club));
            return result;
        });
    }

    private void authorize(long club,long version) {
        var owner=db.one("""
            SELECT maker,maker_revision FROM plat_lc_payment_draft
            WHERE club_id=? AND config_version=? FOR UPDATE
            """,club,version);
        web.requireIndependentReview(num(owner,"maker"),num(owner,"maker_revision"),"A3.write");
    }

    @PostMapping("/{club}/{version}/review") @PlatformAccess("A3.approve")
    Api<?> review(@PathVariable long club,@PathVariable long version,@RequestBody Confirm<Decision> input) {
        var intent=input.terms();
        require(club>0 && version>0 && intent.scopeDigest()!=null && intent.scopeDigest().matches("[0-9a-f]{64}")
            && intent.action()!=null && Set.of("REVIEWED_INACTIVE","REJECTED","SANDBOX_ACTIVE").contains(intent.action()),40000);
        reason(intent.reason());
        return web.confirmedWrite("payment-review:"+club+":"+version,intent,input.currentPassword(),
            ()->authorize(club,version),()->{
                var scope=db.one("""
                    SELECT t.owner_user_id,t.company_name,t.unified_credit_code,t.wechat_pay_enabled,
                      COALESCE(v.config_version,0) version,
                      COALESCE(t.custom_fee_rate_bps,IF(d.config_value REGEXP '^[0-9]{1,5}$',
                        CAST(d.config_value AS SIGNED),-1)) rate
                    FROM club_tenant t LEFT JOIN plat_system_config d ON d.config_key='default_fee_bps'
                    LEFT JOIN pay_config_version v ON v.club_id=t.club_id AND v.state='ACTIVE' AND v.is_verified=1
                    WHERE t.club_id=? AND t.is_official_demo=0 AND t.club_status='ACTIVE'
                      AND NOT EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=t.club_id) FOR UPDATE
                    """,club);
                var row=db.find("""
                    SELECT d.maker,d.maker_revision,v.app_ref,v.credential_ref,v.receiver_ref,v.evidence_ref
                    FROM plat_lc_payment_draft d JOIN pay_config_version v USING(club_id,channel,config_version)
                    WHERE d.club_id=? AND d.config_version=? AND d.channel='WECHAT_ISV_PS' AND d.scope_digest=UNHEX(?)
                      AND d.created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR AND d.created_at<=UTC_TIMESTAMP(3)
                      AND v.state='DRAFT' AND v.is_verified=0 AND v.reviewer_id IS NULL AND v.operator_id=d.maker
                      AND NOT EXISTS(SELECT 1 FROM pcf_activation_review r WHERE r.club_id=d.club_id
                        AND r.config_version=d.config_version)
                      AND NOT EXISTS(SELECT 1 FROM pay_config_version n WHERE n.club_id=d.club_id
                        AND n.config_version>d.config_version) FOR UPDATE
                    """,club,version,intent.scopeDigest());
                require(row!=null && num(scope,"version")<version,40907);
                var terms=PaymentGovernance.Terms.from(row);
                // An alias is a server-derived, club/version-bound position, not a key
                // or a destination supplied by the browser. No URL is ever dereferenced.
                require(terms.credential().equals("kms://wechat/club-"+club+"-v"+version)
                    && terms.receiver().matches("[1-9][0-9]{7,11}") && terms.app().matches("wx[0-9a-f]{16}")
                    && terms.evidence().matches("(?!0{64})[0-9a-f]{64}"),40907);
                String subject=sha(num(scope,"owner_user_id")+":"+sha((String)scope.get("company_name"))+":"
                    +sha((String)scope.get("unified_credit_code")));
                String current=sha("CONFIG:"+terms.binding(club,version,subject)+":"+num(scope,"version")+":"
                    +num(scope,"rate")+":"+flag(scope,"wechat_pay_enabled"));
                long decision=id();
                if("REJECTED".equals(intent.action())) {
                    // A decline can never move the receiver, even following a fee change.
                    verdict(club,version,decision,row,intent,null);
                    require(db.update("""
                        UPDATE pay_config_version SET state='REJECTED',reviewer_id=?
                        WHERE club_id=? AND config_version=? AND state='DRAFT' AND is_verified=0
                        """,web.actor(),club,version)==1,40907);
                } else {
                    require(num(scope,"rate")>=0 && num(scope,"rate")<=10000 && current.equals(intent.scopeDigest()),40907);
                    require(db.find("SELECT 1 FROM pay_config_version WHERE receiver_ref=? AND is_verified=1 LIMIT 1 FOR SHARE",
                        terms.receiver())==null,40907);
                    if("SANDBOX_ACTIVE".equals(intent.action())) {
                        lab.orElseThrow(()->fail(40203)).activateSandbox(club,version,terms,current,web.actor(),decision,
                            serial->verdict(club,version,decision,row,intent,serial));
                    } else verdict(club,version,decision,row,intent,null);
                }
                return Map.of("state",intent.action(),"version",Long.toString(version));
            });
    }

    private void verdict(long club,long version,long decision,Map<String,Object> row,Decision input,Long observation) {
        require(db.update("""
            INSERT INTO pcf_activation_review(decision_id,club_id,config_version,maker,maker_revision,checker,
                checker_revision,outcome,scope_digest,observation_serial,reason)
            VALUES(?,?,?,?,?,?,?,?,UNHEX(?),?,?)
            """,decision,club,version,num(row,"maker"),num(row,"maker_revision"),web.actor(),web.revision(),
            input.action(),input.scopeDigest(),observation,input.reason())==1,40907);
    }
}
