package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

// Financial policies have no implicit side effects on verified payment configurations,
// current authorizations, contracted referral windows or historical ledger postings.
@RestController
@RequestMapping("/platform-api/v1/ops")
class PlatformPolicies {
    private final Db db;
    private final PlatformSession web;
    private final ObjectMapper json;
    private final Optional<SharingAuthorization> health;
    private final InvoiceBasis invoices;
    PlatformPolicies(Db db,PlatformSession web,ObjectMapper json,Optional<SharingAuthorization> health,InvoiceBasis invoices) {
        this.db=db;this.web=web;this.health=health;this.invoices=invoices;
        this.json=json.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }
    private String encoded(Object value) {
        try {return json.writeValueAsString(value);}
        catch(Exception invalid){throw fail(40907);}
    }
    private JsonNode decoded(Object value) {
        try {return json.readTree(value.toString());}
        catch(Exception invalid){throw fail(40907);}
    }
    private static void fields(JsonNode v,String... names) {
        require(v.isObject() && v.size()==names.length && Arrays.stream(names).allMatch(v::has),40000);
    }
    private static Integer integer(JsonNode v,int min,int max,boolean nullable) {
        if(nullable && v.isNull())return null;
        require(v.isIntegralNumber() && v.canConvertToInt() && v.intValue()>=min && v.intValue()<=max,40000);
        return v.intValue();
    }
    private static long idText(JsonNode v) {
        require(v.isTextual() && v.textValue().matches("[1-9][0-9]{0,18}"),40000);
        try {return Long.parseLong(v.textValue());}
        catch(NumberFormatException invalid){throw fail(40000);}
    }
    enum Scope {
        FEE("A4"),LEVEL("A13"),PROMOTER("A14"),INVOICE("A6");
        final String area;
        Scope(String area){this.area=area;}
    }
    record Plan(String digest,Runnable apply) {}
    record Actor(long id,String person) {}
    private Plan plan(Scope scope,long target,JsonNode value,Actor actor) {
        require(db.isolated(true),50300);
        return switch(scope) {
            case FEE -> fee(target,value,actor);
            case LEVEL -> level(target,value,actor);
            case PROMOTER -> promoter(target,value,actor);
            case INVOICE -> invoice(target,value,actor);
        };
    }

    // All competing operations take the affected tenant(s) in primary-key order.
    private void noConflict(long club,Actor a) {
        require(db.find("""
            SELECT 1 FROM club_tenant t WHERE t.club_id=? AND (
              EXISTS(SELECT 1 FROM usr_account u WHERE u.user_id=t.owner_user_id AND (u.user_id=? OR u.id_card_hash=?))
              OR EXISTS(SELECT 1 FROM club_staff s JOIN usr_account u USING(user_id)
                WHERE s.club_id=t.club_id AND (u.user_id=? OR u.id_card_hash=?))
              OR EXISTS(SELECT 1 FROM club_member_binding m JOIN usr_account u USING(user_id)
                WHERE m.club_id=t.club_id AND (u.user_id=? OR u.id_card_hash=?))
              OR EXISTS(SELECT 1 FROM club_player_profile p JOIN usr_account u USING(user_id)
                WHERE p.club_id=t.club_id AND (u.user_id=? OR u.id_card_hash=?))
              OR EXISTS(SELECT 1 FROM gov_decision d JOIN gov_proof k ON k.application_id=d.target_id
                WHERE d.club_id=t.club_id AND d.operation='OPEN' AND k.stage='LICENSE'
                AND (k.person_digest=UNHEX(?) OR k.principal_digest=UNHEX(?)))
              OR EXISTS(SELECT 1 FROM plat_promoter p JOIN usr_account u USING(user_id)
                WHERE p.promoter_id=t.promoter_id AND (u.user_id=? OR u.id_card_hash=? OR p.tax_id_or_idcard_hash=?)))
            FOR SHARE
            """,club,a.id(),a.person(),a.id(),a.person(),a.id(),a.person(),a.id(),a.person(),
            a.person(),a.person(),a.id(),a.person(),a.person())==null,40302);
    }
    // The normal Web form acts on the displayed version, never on a stale fallback
    // or on a previously inherited rate that has since been overridden.
    Object configureFee(long target,Integer desired,Integer expected,Integer global) {
        require(target>=0 && global!=null && global>=0 && global<=10000,40000);
        require(target==0 ? desired!=null && global.equals(expected) : true,40000);
        var fields=json.createObjectNode().put("feeBps",desired);
        var plan=fee(target,fields,new Actor(web.actor(),web.hasGovernanceIdentity()?web.person():null));
        var prior=db.one("SELECT config_value FROM plat_system_config WHERE config_key='default_fee_bps' FOR UPDATE");
        require(Integer.parseInt(prior.get("config_value").toString())==global,40907);
        if(target!=0) {
            var old=db.one("SELECT custom_fee_rate_bps FROM club_tenant WHERE club_id=? FOR UPDATE",target);
            require(old.get("custom_fee_rate_bps")==null?expected==null:
                expected!=null && num(old,"custom_fee_rate_bps")==expected,40907);
        }
        require(!Objects.equals(expected,desired),40907);
        plan.apply().run();
        return Map.of("state","APPLIED","targetId",Long.toString(target),"inherited",desired==null,
            "effectiveBps",desired==null?global:desired);
    }
    private Plan fee(long target,JsonNode v,Actor actor) {
        fields(v,"feeBps");
        var desired=integer(v.get("feeBps"),0,10000,target>0);
        var baseline=db.one("""
            SELECT config_value,updated_at FROM plat_system_config
            WHERE config_key='default_fee_bps' AND config_value REGEXP '^[0-9]{1,5}$' FOR UPDATE
            """);
        int fallback=Integer.parseInt(baseline.get("config_value").toString());
        require(fallback<=10000,40907);
        var clubs=db.list("""
            SELECT club_id,owner_user_id,promoter_id,custom_fee_rate_bps,wechat_pay_enabled,club_status,updated_at,
              EXISTS(SELECT 1 FROM gov_close_request c WHERE c.club_id=t.club_id) closing
            FROM club_tenant t WHERE is_official_demo=0 AND club_status='ACTIVE'
              AND ((?=0 AND custom_fee_rate_bps IS NULL) OR club_id=?) ORDER BY club_id FOR UPDATE
            """,target,target);
        require(target==0 || clubs.size()==1,40400);
        for(var club:clubs) {
            long id=num(club,"club_id");
            noConflict(id,actor);
            require(!flag(club,"closing"),40906);
            if(flag(club,"wechat_pay_enabled")) {
                var ps=health.orElseThrow(()->fail(40203));
                var scope=ps.scope(id);
                // A masked status/ceiling alone is not evidence. Verify the current
                // independently signed observation for this exact activated profile.
                require("HEALTHY".equals(ps.status(id).get("reason")),40203);
                var row=db.find("""
                    SELECT v.receiver_ref,v.app_ref,v.credential_ref,v.evidence_ref,m.ps_serial,m.ps_observed_at
                    FROM pay_config_version v JOIN ps_activation a USING(club_id,config_version,receiver_ref)
                    JOIN club_payment_sub_merchant m ON m.club_id=v.club_id AND m.sub_mchid=v.receiver_ref
                    WHERE v.club_id=? AND v.config_version=? AND v.state='ACTIVE' AND v.is_verified=1
                      AND m.ps_valid_until>UTC_TIMESTAMP(3) AND m.ps_serial>0 FOR SHARE
                    """,id,scope.version());
                require(row!=null,40203);
                String binding=PaymentGovernance.Terms.from(row).binding(id,scope.version(),scope.subject());
                var proof=ps.report(scope,scope.version(),binding,num(row,"ps_serial"),
                    (java.time.LocalDateTime)row.get("ps_observed_at"));
                require(proof.good() && proof.serial()==num(row,"ps_serial") &&
                    proof.ceiling()>=(desired==null?fallback:desired),40203);
                club.put("binding",binding);
                club.put("serial",proof.serial());
            }
        }
        return new Plan(sha(encoded(List.of(baseline,clubs))),()->{
            if(target==0)db.update("""
                UPDATE plat_system_config SET config_value=?,updated_by=? WHERE config_key='default_fee_bps'
                """,desired.toString(),web.actor());
            else db.update("UPDATE club_tenant SET custom_fee_rate_bps=? WHERE club_id=?",desired,target);
            db.update("""
                INSERT INTO club_fee_rate_audit(club_id,old_fee_rate_bps,new_fee_rate_bps,
                  old_commission_mode,new_commission_mode,change_reason,operator_admin_id)
                VALUES(?,?,?,'WECHAT_ISV_PS','WECHAT_ISV_PS',?,?)
                """,target,target==0?Integer.valueOf(fallback):clubs.getFirst().get("custom_fee_rate_bps"),
                desired,(actor.person()==null?"WEB_CONFIG:":"WEB_REVIEW:")+sha(web.key()),web.actor());
        });
    }
    void applyPartner(long target,JsonNode terms,boolean level) {
        require(!web.hasGovernanceIdentity(),40302);
        var actor=new Actor(web.actor(),null);
        var plan=level?level(target,terms,actor):promoter(target,terms,actor);
        plan.apply().run();
    }
    private Plan level(long target,JsonNode v,Actor actor) {
        fields(v,"code","name","shareBps","lifetime","months");
        require(v.get("code").isTextual() && v.get("code").asText().matches("[A-Z][A-Z0-9_]{1,31}")
            && v.get("name").isTextual() && v.get("name").asText().matches("[\\p{L}\\p{N}_ -]{1,64}")
            && !v.get("name").asText().isBlank() && v.get("lifetime").isBoolean(),40000);
        var code=v.get("code").asText(); var name=v.get("name").asText();
        var bps=integer(v.get("shareBps"),1500,3300,false);
        var months=integer(v.get("months"),1,120,false);
        var lifetime=v.get("lifetime").booleanValue();
        var old=db.find("SELECT * FROM plat_promoter_level WHERE level_id=? FOR UPDATE",target);
        var affected=db.list("""
            SELECT promoter_id,promoter_status,custom_is_lifetime,custom_share_of_fee_bps,updated_at
            FROM plat_promoter WHERE level_id=? ORDER BY promoter_id FOR UPDATE
            """,target);
        if(old==null) {
            require(affected.isEmpty() && db.find("SELECT 1 FROM plat_promoter_level WHERE level_code=? FOR UPDATE",code)==null,40907);
            return new Plan(sha("new:"+target+":"+code),()->db.update("""
                INSERT INTO plat_promoter_level(level_id,level_code,level_name,share_of_platform_fee_bps,
                    is_lifetime_default,duration_months_default) VALUES(?,?,?,?,?,?)
                """,target,code,name,bps,lifetime,months));
        }
        require(code.equals(old.get("level_code")) && flag(old,"status"),40907);
        var extensions=new ArrayList<Runnable>();
        for(var member:affected) {
            long pid=num(member,"promoter_id");
            if("ACTIVE".equals(member.get("promoter_status"))) {
                boolean effective=member.get("custom_is_lifetime")==null?lifetime:flag(member,"custom_is_lifetime");
                member.put("affiliations",eligible(pid,actor,effective,extensions));
            }
            else require(!"PENDING_AUDIT".equals(member.get("promoter_status")),40907);
        }
        return new Plan(sha(encoded(List.of(old,affected))),()->{
            db.update("""
                UPDATE plat_promoter_level SET level_name=?,share_of_platform_fee_bps=?,
                  is_lifetime_default=?,duration_months_default=? WHERE level_id=?
                """,name,bps,lifetime,months,target);
            extensions.forEach(Runnable::run);
        });
    }
    private Object eligible(long pid,Actor actor,boolean lifetime,List<Runnable> extensions) {
        var promoter=actor.person()==null?PlatformPromotion.webPartner(db,pid):
            PlatformPromotion.requirePolicyActor(db,pid,actor.id(),actor.person());
        var affiliations=db.list("""
            SELECT t.club_id,t.owner_user_id,t.club_status,t.is_official_demo,t.promoter_bind_is_lifetime,
              t.promoter_bind_expire_at,t.promoter_invite_code,t.updated_at,t.promoter_bind_expire_at>UTC_TIMESTAMP(3) live,
              EXISTS(SELECT 1 FROM gov_close_request c WHERE c.club_id=t.club_id) closing,
              u.id_card_hash ownerPerson,u.age_status,u.account_status FROM club_tenant t
            JOIN usr_account u ON u.user_id=t.owner_user_id WHERE t.promoter_id=? ORDER BY t.club_id FOR UPDATE
            """,pid);
        for(var c:affiliations) {
            var club=num(c,"club_id");
            noConflict(club,actor);
            require(db.find(UNRESOLVED,club)==null,40906);
            require(db.find("""
                SELECT 1 FROM merchant_promo_request WHERE promoter_id=? AND club_id=?
                  AND state IN ('PENDING_INVOICE','PENDING_TAX','REVIEWED') LIMIT 1 FOR SHARE
                """,pid,club)==null,40906);
            // No revival of expired or transferred links, withdrawal of vested
            // rights, or change to a completed split or a sealed period.
            if(!lifetime || flag(c,"promoter_bind_is_lifetime") || !flag(c,"live")
                || !"ACTIVE".equals(c.get("club_status")) || flag(c,"closing") || flag(c,"is_official_demo"))continue;
            PlatformPromotion.noSelf(db,club,pid,promoter);
            require("ACTIVE".equals(c.get("account_status")) && "ADULT_VERIFIED".equals(c.get("age_status"))
                && c.get("ownerPerson").toString().matches("(?i)(?!0{64})[a-f0-9]{64}")
                && c.get("promoter_invite_code").toString().toUpperCase(Locale.ROOT).equals(promoter.get("promo_code_norm"))
                && db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=? FOR SHARE",c.get("owner_user_id"))==null,40907);
            extensions.add(()->require(db.update("""
                UPDATE club_tenant SET promoter_bind_is_lifetime=1,promoter_bind_expire_at=NULL
                WHERE club_id=? AND promoter_id=? AND promoter_bind_is_lifetime=0
                  AND promoter_bind_expire_at>UTC_TIMESTAMP(3) AND club_status='ACTIVE' AND is_official_demo=0
                """,club,pid)==1,40907));
        }
        return List.of(promoter,affiliations);
    }
    // An unpaid cancellation remains UNSETTLED by design. A label cannot release
    // a pending pay attempt, late receipt, customer refund or split reservation.
    private static final String UNRESOLVED="""
        SELECT 1 FROM trd_order o WHERE o.club_id=? AND (
          o.refund_pending_cents<>0 OR o.settled_status='PENDING'
          OR EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=o.club_id AND f.order_id=o.order_id
            AND f.state NOT IN ('SUCCESS','FAILED','CLOSED'))
          OR EXISTS(SELECT 1 FROM payment_attempt a WHERE a.club_id=o.club_id AND a.order_id=o.order_id
            AND a.state='PENDING_CONFIRM')
          OR EXISTS(SELECT 1 FROM trd_order_refund r WHERE r.club_id=o.club_id AND r.order_id=o.order_id
            AND r.refund_status NOT IN ('SUCCEEDED','REJECTED','FAILED'))
          OR EXISTS(SELECT 1 FROM trd_wechat_profit_sharing s WHERE s.club_id=o.club_id AND s.order_id=o.order_id
            AND s.ps_status<>'SUCCESS')
          OR NOT (
            (o.order_status='COMPLETED' AND o.settled_status='SETTLED' AND o.paid_at IS NOT NULL)
            OR (o.order_status='REFUNDED' AND o.refunded_online_cents=o.pay_amount_cents AND o.paid_at IS NOT NULL)
            OR (o.order_status='CANCELLED' AND o.refunded_online_cents=0 AND o.paid_config_version IS NULL
              AND o.wx_share_after IS NULL AND o.settled_status='UNSETTLED'
              AND NOT EXISTS(SELECT 1 FROM payment_attempt p WHERE p.club_id=o.club_id AND p.order_id=o.order_id
                AND p.occupied=1)
              AND NOT EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=o.club_id AND f.order_id=o.order_id
                AND f.kind<>'PAY')
              AND NOT EXISTS(SELECT 1 FROM trd_wechat_profit_sharing s WHERE s.club_id=o.club_id AND s.order_id=o.order_id)
            """+Trade.NO_OPEN_PAY_SQL+"""
            )
          )
        ) LIMIT 1 FOR SHARE
        """;
    private Plan promoter(long target,JsonNode v,Actor actor) {
        fields(v,"levelId","customBps","customLifetime");
        long levelId=idText(v.get("levelId"));
        var bps=integer(v.get("customBps"),1500,3300,true);
        var lifetime=v.get("customLifetime");
        require(lifetime.isNull() || lifetime.isBoolean(),40000);
        var row=db.one("""
            SELECT p.level_id,p.custom_share_of_fee_bps,p.custom_is_lifetime,p.updated_at,l.level_id newLevel,
              l.share_of_platform_fee_bps,l.is_lifetime_default,l.duration_months_default,l.updated_at levelUpdated
            FROM plat_promoter p JOIN plat_promoter_level l ON l.level_id=? AND l.status=1
            WHERE p.promoter_id=? AND p.promoter_status='ACTIVE' FOR UPDATE
            """,levelId,target);
        require(num(row,"share_of_platform_fee_bps")>=1500 && num(row,"share_of_platform_fee_bps")<=3300,40907);
        var extensions=new ArrayList<Runnable>();
        boolean effective=lifetime.isNull()?flag(row,"is_lifetime_default"):lifetime.booleanValue();
        row.put("affiliations",eligible(target,actor,effective,extensions));
        return new Plan(sha(encoded(row)),()->{
            db.update("""
                UPDATE plat_promoter SET level_id=?,custom_share_of_fee_bps=?,custom_is_lifetime=?
                WHERE promoter_id=? AND promoter_status='ACTIVE'
                """,levelId,bps,lifetime.isNull()?null:lifetime.booleanValue(),target);
            extensions.forEach(Runnable::run);
        });
    }
    private Plan invoice(long target,JsonNode v,Actor actor) {
        require(db.find("SELECT 1 FROM pcf_invoice_review WHERE request_id=? FOR SHARE",target)==null,40907);
        fields(v,"discountReviewed");
        require(v.get("discountReviewed").isBoolean() && v.get("discountReviewed").booleanValue(),40000);
        var row=db.one("""
            SELECT i.club_id,i.submitted_by,i.period,i.gross_cents,i.discount_cents,i.amount_cents,
              LOWER(HEX(i.basis_digest)) digest FROM ops_invoice_request i WHERE i.request_id=? FOR UPDATE
            """,target);
        long club=num(row,"club_id");
        noConflict(club,actor);
        var basis=invoices.quote(club,num(row,"submitted_by"),row.get("period").toString());
        require(basis.digest().equals(row.get("digest")) && basis.amount()==num(row,"amount_cents")
            && basis.gross()==num(row,"gross_cents") && basis.discount()==num(row,"discount_cents"),40906);
        invoices.unaccepted(club,row.get("period").toString());
        // The decision authorizes tax processing only. Never mark an invoice issued,
        // increase total_invoiced_cents, or invent a voucher path.
        return new Plan(basis.digest(),()->{});
    }

    private Api<?> propose(Scope scope,long target,JsonNode terms) {
        require(target>=0 && (target>0 || scope==Scope.FEE || scope==Scope.LEVEL),40000);
        return web.write("propose:"+scope+":"+target,List.of(scope.name(),target,terms),()->{
            long subject=scope==Scope.LEVEL && target==0?id():target;
            if(scope==Scope.LEVEL)require((target==0)==(db.find(
                "SELECT 1 FROM plat_promoter_level WHERE level_id=? FOR UPDATE",subject)==null),40907);
            var pending=plan(scope,subject,terms,new Actor(web.actor(),web.person()));
            long proposal=id();
            db.update("""
                INSERT INTO ops_proposal(proposal_id,scope,target_id,maker,maker_revision,prior_digest,terms)
                VALUES(?,?,?,?,?,UNHEX(?),?)
                """,proposal,scope.name(),subject,web.actor(),web.revision(),pending.digest(),encoded(terms));
            return Map.of("proposalId",Long.toString(proposal),"targetId",Long.toString(subject),"state","PENDING");
        });
    }
    private Api<?> review(Scope scope,long id,JsonNode answer) {
        fields(answer,"approve");
        require(answer.get("approve").isBoolean() && id>0,40000);
        boolean approve=answer.get("approve").booleanValue();
        return web.write("review:"+scope+":"+id,List.of(scope.name(),id,approve),()->{
            var row=db.one("""
                SELECT maker,maker_revision,target_id,terms,LOWER(HEX(prior_digest)) priorDigest,
                  created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR fresh
                FROM ops_proposal WHERE proposal_id=? AND scope=? FOR UPDATE
                """,id,scope.name());
            long maker=num(row,"maker"),subject=num(row,"target_id");
            require(maker!=web.actor(),40302);
            String person=web.recheck(maker,scope.area+".write");
            require(!person.equals(web.person()) && db.find("""
                SELECT 1 FROM plat_web_admin WHERE actor=? AND revision=? AND enabled=1 FOR SHARE
                """,maker,row.get("maker_revision"))!=null,40302);
            require(flag(row,"fresh") && db.find("SELECT 1 FROM ops_review WHERE proposal_id=? FOR UPDATE",id)==null,40907);
            var terms=decoded(row.get("terms"));
            var current=plan(scope,subject,terms,new Actor(web.actor(),web.person()));
            require(current.digest().equals(row.get("priorDigest"))
                && plan(scope,subject,terms,new Actor(maker,person)).digest().equals(current.digest()),40907);
            String decision=approve?"APPROVED":"REJECTED";
            db.update("INSERT INTO ops_review(proposal_id,maker,checker,decision) VALUES(?,?,?,?)",
                id,maker,web.actor(),decision);
            if(approve)current.apply().run();
            return Map.of("proposalId",Long.toString(id),"targetId",Long.toString(subject),
                "state",approve && scope==Scope.INVOICE?"AWAITING_TAX_PROVIDER":decision);
        });
    }
    private Api<?> proposals(Scope scope,int page) {
        return web.read("proposals:"+scope+":"+page,()->{
            var rows=PlatformFinanceDesk.page(db,page,"""
                SELECT CAST(p.proposal_id AS CHAR) proposalId,CAST(p.target_id AS CHAR) targetId,
                  p.created_at createdAt,(? AND p.maker=?) ownProposal,p.terms,
                  CASE WHEN r.decision='APPROVED' AND p.scope='INVOICE' THEN 'AWAITING_TAX_PROVIDER'
                    WHEN r.decision IS NOT NULL THEN r.decision
                    WHEN p.created_at<=UTC_TIMESTAMP(3)-INTERVAL 24 HOUR THEN 'EXPIRED' ELSE 'PENDING' END state,
                  r.decided_at decidedAt
                FROM ops_proposal p LEFT JOIN ops_review r USING(proposal_id)
                WHERE p.scope=? ORDER BY p.created_at DESC,p.proposal_id
                """,web.hasGovernanceIdentity(),web.actor(),scope.name());
            for(var item:(List<?>)rows.get("items")) {
                @SuppressWarnings("unchecked") var row=(Map<String,Object>)item;
                row.put("terms",decoded(row.get("terms")));
            }
            return rows;
        });
    }
    @GetMapping("/invoices") @PlatformAccess("A6.read")
    Api<?> queue(@RequestParam(defaultValue="1") int page) {
        return web.read("invoices:"+page,()->PlatformFinanceDesk.page(db,page,InvoiceBasis.QUEUE+
            " ORDER BY i.submitted_at DESC,i.request_id"));
    }

    @GetMapping("/fees/proposals") @PlatformAccess("A4.read")
    Api<?> fees(@RequestParam(defaultValue="1") int page) {return proposals(Scope.FEE,page);}
    @PostMapping("/fees/{target}/proposals") @PlatformAccess("A4.write")
    Api<?> feesChange(@PathVariable long target,@RequestBody JsonNode terms) {return propose(Scope.FEE,target,terms);}
    @PostMapping("/fees/proposals/{proposal}/review") @PlatformAccess("A4.approve")
    Api<?> feesReview(@PathVariable long proposal,@RequestBody JsonNode answer) {return review(Scope.FEE,proposal,answer);}

    @GetMapping("/levels/proposals") @PlatformAccess("A13.read")
    Api<?> levels(@RequestParam(defaultValue="1") int page) {return proposals(Scope.LEVEL,page);}
    @PostMapping("/levels/{target}/proposals") @PlatformAccess("A13.write")
    Api<?> levelsChange(@PathVariable long target,@RequestBody JsonNode terms) {return propose(Scope.LEVEL,target,terms);}
    @PostMapping("/levels/proposals/{proposal}/review") @PlatformAccess("A13.approve")
    Api<?> levelsReview(@PathVariable long proposal,@RequestBody JsonNode answer) {return review(Scope.LEVEL,proposal,answer);}

    @GetMapping("/promoters/proposals") @PlatformAccess("A14.read")
    Api<?> promoters(@RequestParam(defaultValue="1") int page) {return proposals(Scope.PROMOTER,page);}
    @PostMapping("/promoters/{target}/proposals") @PlatformAccess("A14.write")
    Api<?> promotersChange(@PathVariable long target,@RequestBody JsonNode terms) {return propose(Scope.PROMOTER,target,terms);}
    @PostMapping("/promoters/proposals/{proposal}/review") @PlatformAccess("A14.approve")
    Api<?> promotersReview(@PathVariable long proposal,@RequestBody JsonNode answer) {return review(Scope.PROMOTER,proposal,answer);}

    @GetMapping("/invoices/proposals") @PlatformAccess("A6.read")
    Api<?> invoices(@RequestParam(defaultValue="1") int page) {return proposals(Scope.INVOICE,page);}
    @PostMapping("/invoices/{target}/proposals") @PlatformAccess("A6.write")
    Api<?> invoicesChange(@PathVariable long target,@RequestBody JsonNode terms) {return propose(Scope.INVOICE,target,terms);}
    @PostMapping("/invoices/proposals/{proposal}/review") @PlatformAccess("A6.approve")
    Api<?> invoicesReview(@PathVariable long proposal,@RequestBody JsonNode answer) {return review(Scope.INVOICE,proposal,answer);}
}
