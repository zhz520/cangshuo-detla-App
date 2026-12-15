package cn.cangshuo.delta;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

@RestController
@RequestMapping("/platform-api/v1/ops/lifecycle")
class PlatformLifecycleRunoff {
    private final Db db;
    private final PlatformSession web;
    private final FinanceAudit audit;
    PlatformLifecycleRunoff(Db db,PlatformSession web,FinanceAudit audit) {
        this.db=db;this.web=web;this.audit=audit;
    }

    @GetMapping("/closures") @PlatformAccess("A3.read")
    Api<?> closures(@RequestParam(defaultValue="1") int page) {
        return web.read("lifecycle:closures:"+page,()->PlatformFinanceDesk.page(db,page,"""
            SELECT CAST(c.club_id AS CHAR) clubId,t.club_name clubName,t.club_status status,c.requested_at requestedAt,
                COALESCE((SELECT MAX(w.issued_at) FROM plat_lc_runoff w WHERE w.club_id=c.club_id AND w.purpose='CHECK'),
                    (SELECT MAX(d.decided_at) FROM gov_decision d WHERE d.club_id=c.club_id AND d.operation='CHECK')) checkedAt,
                COALESCE((SELECT MAX(w.issued_at) FROM plat_lc_runoff w WHERE w.club_id=c.club_id AND w.purpose='CLOSE'),
                    (SELECT MAX(d.decided_at) FROM gov_decision d WHERE d.club_id=c.club_id AND d.operation='CLOSE')) closedAt
            FROM gov_close_request c JOIN club_tenant t USING(club_id)
            ORDER BY c.requested_at DESC,c.club_id
            """));
    }

    // Never infer that an uninstalled activation module means there are no pending drafts.
    void requireActivationSchema() {
        require(db.find("""
            SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE()
              AND table_name='pcf_activation_review' AND table_type='BASE TABLE'
            """)!=null,50300);
    }
    private Map<String,Object> inspect(long club) {
        requireActivationSchema();
        var state=GovernanceSettlement.inspect(db,audit,club);
        var blocked=new TreeSet<String>();
        for(Object reason:(List<?>)state.get("blockers"))blocked.add(reason.toString());
        if(db.find("""
            SELECT 1 FROM club_customer_prepaid_wallet WHERE club_id=? AND balance_cents<>0 LIMIT 1 FOR SHARE
            """,club)!=null)blocked.add("wallet");
        if(db.find("""
            SELECT 1 FROM pay_config_version v LEFT JOIN plat_lc_payment_draft d USING(club_id,channel,config_version)
            LEFT JOIN pcf_activation_review r USING(club_id,config_version)
            WHERE v.club_id=? AND v.state='DRAFT' AND r.outcome IS NULL
              AND (d.maker IS NULL OR d.created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY) LIMIT 1 FOR SHARE
            """,club)!=null)blocked.add("paymentDraft");
        if(db.find("""
            SELECT 1 FROM merchant_payment_change c LEFT JOIN merchant_payment_change_receipt r USING(club_id,request_id)
            WHERE c.club_id=? AND r.request_id IS NULL LIMIT 1 FOR SHARE
            """,club)!=null)blocked.add("paymentReferral");
        state.put("blockers",List.copyOf(blocked));
        return state;
    }
    void requireIdle(long club) {
        require(((List<?>)inspect(club).get("blockers")).isEmpty(),40906);
    }
    private record Snapshot(String digest,String request,Map<String,Object> state,Map<String,Object> check) {}
    private Snapshot snapshot(long club) {
        var tenant=PlatformLifecycleController.shop(db,club);
        require(club>1 && !flag(tenant,"official"),40302);
        require("ACTIVE".equals(tenant.get("status")),40907);
        var state=inspect(club);
        var request=db.find("""
            SELECT LOWER(HEX(key_digest)) digest FROM gov_close_request WHERE club_id=? AND owner_user_id=? FOR SHARE
            """,club,tenant.get("ownerId"));
        require((request!=null)==flag(tenant,"closing"),40907);
        String key=request==null?"":request.get("digest").toString();
        String digest=sha(web.encode(List.of("LC-CLOSE",tenant,state,key)));
        var check=db.find("""
            SELECT issue_id,actor,actor_revision FROM plat_lc_runoff WHERE club_id=? AND purpose='CHECK'
              AND request_digest=UNHEX(?) AND snapshot_digest=UNHEX(?) AND issued_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY
            ORDER BY issued_at DESC,issue_id DESC LIMIT 1 FOR SHARE
            """,club,key,digest);
        return new Snapshot(digest,key,state,check);
    }
    @GetMapping("/clubs/{club}/runoff") @PlatformAccess("A3.read")
    Api<?> preview(@PathVariable long club) {
        return web.read("runoff:"+club,()->{
            var s=snapshot(club);
            var out=new LinkedHashMap<String,Object>();
            out.put("revision",s.digest());out.put("state",s.state().get("state"));
            out.put("blockers",s.state().get("blockers"));
            out.put("expiringRebateCents",s.state().get("expiringRebateCents"));
            if(s.check()!=null) {
                out.put("checkId",s.check().get("issue_id"));
                out.put("myCheck",web.actor()==num(s.check(),"actor"));
            }
            return out;
        });
    }
    record Step(@NotNull @Pattern(regexp="START|CHECK|CLOSE") String action,
                @NotBlank @Pattern(regexp="[a-f0-9]{64}") String revision,
                @Positive Long checkId,@NotNull String currentPassword) {
        @Override public String toString(){return "[runoff]";}
    }
    @PostMapping("/clubs/{club}/runoff") @PlatformAccess("A3.write")
    Api<?> advance(@PathVariable long club,@Valid @RequestBody Step c) {
        require(!"CLOSE".equals(c.action()) && c.checkId()==null,40000);
        return write(club,c);
    }
    @PostMapping("/clubs/{club}/close") @PlatformAccess("A3.approve")
    Api<?> close(@PathVariable long club,@Valid @RequestBody Step c) {
        require("CLOSE".equals(c.action()) && c.checkId()!=null,40000);
        return write(club,c);
    }
    private Api<?> write(long club,Step c) {
        return web.confirmedWrite("runoff:"+c.action()+":"+club,Arrays.asList(c.action(),c.revision(),c.checkId()),
            c.currentPassword(),web::requireFinancialCustody,()->{
                var s=snapshot(club);
                require(c.revision().equals(s.digest()),40907);
                String key=s.request();
                if("START".equals(c.action())) {
                    require(key.isEmpty(),40907);
                    key=sha("WEB:"+club+":"+web.actor()+":"+web.key());
                    require(db.update("""
                        INSERT INTO gov_close_request(club_id,owner_user_id,key_digest)
                        SELECT club_id,owner_user_id,UNHEX(?) FROM club_tenant
                        WHERE club_id=? AND is_official_demo=0 AND club_status='ACTIVE'
                        """,key,club)==1,40907);
                } else {
                    require(!key.isEmpty() && "SETTLING".equals(s.state().get("state")),40907);
                    require(((List<?>)s.state().get("blockers")).isEmpty(),40906);
                    if("CLOSE".equals(c.action())) {
                        var maker=s.check();
                        require(maker!=null && num(maker,"issue_id")==c.checkId(),40907);
                        web.requireIndependentReview(num(maker,"actor"),num(maker,"actor_revision"),"A3.write");
                    }
                }
                db.update("""
                    INSERT INTO plat_lc_runoff(issue_id,club_id,purpose,actor,actor_revision,request_digest,
                       snapshot_digest,checked_issue) VALUES(?,?,?,?,?,UNHEX(?),UNHEX(?),?)
                    """,id(),club,c.action(),web.actor(),web.revision(),key,s.digest(),c.checkId());
                if("CLOSE".equals(c.action()))GovernanceSettlement.finish(db,club);
                return Map.of("clubId",club,"status",switch(c.action()) {
                    case "CLOSE" -> "CLOSED";
                    case "CHECK" -> "CHECKED";
                    default -> "SETTLING";
                });
            });
    }
}
