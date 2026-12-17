package cn.cangshuo.delta;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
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
    private final AccountSecrets secrets;
    private final boolean isolatedWrites;
    PlatformLifecycleRunoff(Db db,PlatformSession web,FinanceAudit audit,AccountSecrets secrets,
                            @Value("${delta.lifecycle.owner-runoff-isolated-writes:false}") boolean isolatedWrites) {
        this.db=db;this.web=web;this.audit=audit;this.secrets=secrets;this.isolatedWrites=isolatedWrites;
    }
    private boolean effectiveWrites(){return isolatedWrites && db.isolated(true);}

    @GetMapping("/closures") @PlatformAccess("A3.read")
    Api<?> closures(@RequestParam(defaultValue="1") int page) {
        return web.read("lifecycle:closures:"+page,()->PlatformFinanceDesk.page(db,page,"""
            SELECT CAST(t.club_id AS CHAR) clubId,t.club_name clubName,t.club_status status,
                COALESCE(c.requested_at,p.requested_at) requestedAt,
                IF(c.club_id IS NULL,'PLATFORM','OWNER') source,p.requested_at platformRequestedAt,
                CAST(p.actor AS CHAR) platformActor,
                CASE WHEN c.club_id IS NOT NULL THEN 'OWNER_REQUEST_RECORDED'
                    WHEN EXISTS(SELECT 1 FROM plat_lc_owner_order_stop h WHERE h.club_id=t.club_id) THEN 'NEW_ORDERS_PAUSED'
                    WHEN p.ticket_id IS NULL THEN NULL
                    WHEN response.action='DECLINE' THEN 'DECLINED'
                    WHEN p.requested_at NOT BETWEEN UTC_TIMESTAMP(3)-INTERVAL 2 DAY AND UTC_TIMESTAMP(3)
                        OR (response.action='ACCEPT' AND response.decided_at
                            NOT BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE AND UTC_TIMESTAMP(3)) THEN 'EXPIRED'
                    WHEN response.ticket_id IS NOT NULL THEN 'RESPONSE_PENDING_VERIFICATION'
                    ELSE 'PENDING_OWNER' END platformStatus,
                COALESCE((SELECT MAX(w.issued_at) FROM plat_lc_runoff w WHERE w.club_id=c.club_id AND w.purpose='CHECK'),
                    (SELECT MAX(d.decided_at) FROM gov_decision d WHERE d.club_id=c.club_id AND d.operation='CHECK')) checkedAt,
                COALESCE((SELECT MAX(w.issued_at) FROM plat_lc_runoff w WHERE w.club_id=c.club_id AND w.purpose='CLOSE'),
                    (SELECT MAX(d.decided_at) FROM gov_decision d WHERE d.club_id=c.club_id AND d.operation='CLOSE')) closedAt
            FROM club_tenant t LEFT JOIN gov_close_request c USING(club_id)
            LEFT JOIN plat_lc_runoff_ticket p ON p.club_id=t.club_id AND p.ticket_id=(
                SELECT MAX(latest.ticket_id) FROM plat_lc_runoff_ticket latest WHERE latest.club_id=t.club_id)
            LEFT JOIN plat_lc_owner_response response ON response.club_id=p.club_id AND response.ticket_id=p.ticket_id
            WHERE c.club_id IS NOT NULL OR p.club_id IS NOT NULL
            ORDER BY COALESCE(c.requested_at,p.requested_at) DESC,t.club_id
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
    private record Snapshot(String digest,String request,Map<String,Object> state,Map<String,Object> check,boolean platformPending,boolean ownerRecorded,boolean newOrdersPaused,boolean ticketExpired) {}
    private Snapshot snapshot(long club) {
        var tenant=PlatformLifecycleController.shop(db,club);
        require(club>1 && !flag(tenant,"official"),40302);
        require("ACTIVE".equals(tenant.get("status")),40907);
        var state=inspect(club);
        var request=db.find("""
            SELECT LOWER(HEX(key_digest)) digest FROM gov_close_request WHERE club_id=? AND owner_user_id=? FOR SHARE
            """,club,tenant.get("ownerId"));
        require((request!=null)==flag(tenant,"closing"),40907);
        if(request!=null)MerchantOwnerRunoff.verifyReceipt(db,secrets,club);
        String key=request==null?"":request.get("digest").toString();
        var ticket=db.find("""
            SELECT p.ticket_id,CASE WHEN a.action='DECLINE' THEN 'DECLINE'
              WHEN p.requested_at NOT BETWEEN UTC_TIMESTAMP(3)-INTERVAL 2 DAY AND UTC_TIMESTAMP(3)
                OR (a.action='ACCEPT' AND a.decided_at
                    NOT BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE AND UTC_TIMESTAMP(3)) THEN 'EXPIRED'
              ELSE COALESCE(a.action,'PENDING_OWNER') END state
            FROM plat_lc_runoff_ticket p LEFT JOIN plat_lc_owner_response a USING(club_id,ticket_id)
            WHERE p.club_id=? ORDER BY p.ticket_id DESC LIMIT 1 FOR SHARE
            """,club);
        long ticketRevision=ticket==null?0:num(ticket,"ticket_id");
        String ticketStatus=ticket==null?"NONE":ticket.get("state").toString();
        boolean stopped=db.find("SELECT 1 FROM plat_lc_owner_order_stop WHERE club_id=? FOR SHARE",club)!=null;
        var basis=new ArrayList<Object>(List.of("LC-CLOSE",tenant,state,key,ticketRevision,ticketStatus));
        if(stopped)basis.add("NEW_ORDERS_PAUSED");
        String digest=sha(web.encode(basis));
        var check=db.find("""
            SELECT issue_id,actor,actor_revision FROM plat_lc_runoff WHERE club_id=? AND purpose='CHECK'
              AND request_digest=UNHEX(?) AND snapshot_digest=UNHEX(?) AND issued_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY
            ORDER BY issued_at DESC,issue_id DESC LIMIT 1 FOR SHARE
            """,club,key,digest);
        boolean pending=(stopped || Set.of("PENDING_OWNER","ACCEPT").contains(ticketStatus)) && request==null;
        return new Snapshot(digest,key,state,check,pending,
            pending && !stopped && "ACCEPT".equals(ticketStatus)
                && MerchantOwnerRunoff.authenticPendingConsent(db,secrets,club,ticketRevision),stopped,
            !stopped && request==null && "EXPIRED".equals(ticketStatus));
    }
    @GetMapping("/clubs/{club}/runoff") @PlatformAccess("A3.read")
    Api<?> preview(@PathVariable long club) {
        return web.read("runoff:"+club,()->{
            var s=snapshot(club);
            var out=new LinkedHashMap<String,Object>();
            out.put("revision",s.digest());out.put("state",s.state().get("state"));
            out.put("blockers",s.state().get("blockers"));
            out.put("platformPending",s.platformPending());
            out.put("ownerRecorded",s.ownerRecorded());
            out.put("newOrdersPaused",s.newOrdersPaused());
            out.put("ticketExpired",s.ticketExpired());
            out.put("effectiveWrites",effectiveWrites());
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
                @Positive Long checkId,@Size(max=180) String reason,@NotNull String currentPassword) {
        @Override public String toString(){return "[runoff]";}
    }
    @PostMapping("/clubs/{club}/runoff") @PlatformAccess("A3.write")
    Api<?> advance(@PathVariable long club,@Valid @RequestBody Step c) {
        require(!"CLOSE".equals(c.action()) && c.checkId()==null
            && ("START".equals(c.action())?(c.reason()!=null && !c.reason().isBlank()):c.reason()==null),40000);
        return write(club,c);
    }
    @PostMapping("/clubs/{club}/close") @PlatformAccess("A3.approve")
    Api<?> close(@PathVariable long club,@Valid @RequestBody Step c) {
        require("CLOSE".equals(c.action()) && c.checkId()!=null && c.reason()==null,40000);
        return write(club,c);
    }
    private void reauthorizeClose(long club,Step c) {
        // Called before any cached receipt: keep the original independent CHECK, identity, revision
        // and governance role bound to this particular club/request/snapshot after terminal closure.
        var check=db.one("""
            SELECT m.actor,m.actor_revision FROM plat_lc_runoff m JOIN gov_close_request r ON r.club_id=m.club_id
            JOIN club_tenant t ON t.club_id=r.club_id AND t.owner_user_id=r.owner_user_id
            LEFT JOIN plat_lc_runoff f ON f.club_id=m.club_id AND f.purpose='CLOSE'
            WHERE m.club_id=? AND m.issue_id=? AND m.purpose='CHECK' AND m.request_digest=r.key_digest
              AND m.snapshot_digest=UNHEX(?) AND ((t.club_status='ACTIVE' AND f.issue_id IS NULL
                  AND m.issued_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 DAY AND UTC_TIMESTAMP(3))
                OR (t.club_status='CLOSED' AND f.checked_issue=m.issue_id AND f.request_digest=r.key_digest
                  AND f.snapshot_digest=m.snapshot_digest AND f.actor=? AND f.actor_revision=?
                  AND f.idempotency_digest=UNHEX(?) AND m.issued_at BETWEEN f.issued_at-INTERVAL 1 DAY AND f.issued_at))
            FOR SHARE
            """,club,c.checkId(),c.revision(),web.actor(),web.revision(),sha(web.key()));
        MerchantOwnerRunoff.verifyReceipt(db,secrets,club);
        web.requireIndependentReview(num(check,"actor"),num(check,"actor_revision"),"A3.write");
    }
    private Api<?> write(long club,Step c) {
        String reason=Objects.toString(c.reason(),"").strip();
        return web.confirmedWrite("runoff:"+c.action()+":"+club,Arrays.asList(c.action(),c.revision(),c.checkId(),sha(reason)),
            c.currentPassword(),()->{
                web.requireFinancialCustody();
                if(!"START".equals(c.action()))require(effectiveWrites(),50300);
                if("CLOSE".equals(c.action()))reauthorizeClose(club,c);
            },()->{
                var s=snapshot(club);
                require(c.revision().equals(s.digest()),40907);
                String key=s.request();
                if("START".equals(c.action())) {
                    require(key.isEmpty() && !s.platformPending() && !s.newOrdersPaused() && secrets.configured(),40907);
                    OpsSubjects.publicText(reason);
                    require(db.update("""
                        INSERT INTO plat_lc_runoff_ticket(club_id,actor,actor_revision,reason_cipher,requested_at)
                        VALUES(?,?,?,?,UTC_TIMESTAMP(3))
                        """,club,web.actor(),web.revision(),secrets.encrypt("platform-runoff:"+club,reason))==1,40907);
                    return Map.of("clubId",club,"status","PENDING_OWNER");
                }
                require(!key.isEmpty() && "SETTLING".equals(s.state().get("state")),40907);
                require(((List<?>)s.state().get("blockers")).isEmpty(),40906);
                if("CLOSE".equals(c.action())) {
                    var maker=s.check();
                    require(maker!=null && num(maker,"issue_id")==c.checkId(),40907);
                }
                db.update("""
                    INSERT INTO plat_lc_runoff(issue_id,club_id,purpose,actor,actor_revision,request_digest,
                       snapshot_digest,checked_issue,idempotency_digest,issued_at)
                    VALUES(?,?,?,?,?,UNHEX(?),UNHEX(?),?,UNHEX(?),UTC_TIMESTAMP(3))
                    """,id(),club,c.action(),web.actor(),web.revision(),key,s.digest(),c.checkId(),sha(web.key()));
                if("CLOSE".equals(c.action()))GovernanceSettlement.finish(db,club);
                return Map.of("clubId",club,"status","CLOSE".equals(c.action())?"CLOSED":"CHECKED");
            });
    }
}
