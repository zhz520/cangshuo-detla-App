package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.MerchantOperationsController.grant;

// Read-only lab indicators. Not the native signed governance protocol and not a
// claim that a payment provider is online or that closing the store is allowed.
@RestController @GovernanceLab
@RequestMapping("/merchant-api/v1/web")
class MerchantLocalSignals {
    private final Db db;
    private final Session s;
    private final SharingAuthorization health;
    private final GovernanceSettlement settlement;
    private final boolean local;

    MerchantLocalSignals(Db db,Session s,SharingAuthorization health,GovernanceSettlement settlement,
                         Optional<WeChatIsv> provider) {
        this.db=db;this.s=s;this.health=health;this.settlement=settlement;
        this.local=provider.orElse(null) instanceof LocalIsv;
    }

    private void web(HttpServletRequest request) {
        require(local && db.isolated(true),50300);
        require("MERCHANT_WEB".equals(s.client()) && "127.0.0.1".equals(request.getRemoteAddr())
            && "127.0.0.1".equals(request.getLocalAddr()),40302);
        String host=GovernanceKeys.one(request,"Host",40302);
        require(host.matches("(127[.]0[.]0[.]1|localhost):[1-9][0-9]{0,4}")
            && Integer.parseInt(host.substring(host.indexOf(':')+1))<=65535,40302);
        if(request.getHeader("Origin")!=null)
            require(("http://"+host).equals(GovernanceKeys.one(request,"Origin",40302)),40302);
        for(String name:Collections.list(request.getHeaderNames())) {
            String h=name.toLowerCase(Locale.ROOT);
            require(!h.contains("forwarded") && !h.equals("via") && !h.equals("x-real-ip"),40302);
        }
    }

    @GetMapping("/closure-preview") @Access(value=MERCHANT,permission="rbac.manage")
    @Transactional(isolation=Isolation.REPEATABLE_READ,timeout=12)
    public Api<?> closure(HttpServletRequest request) {
        web(request);
        return ok(settlement.webPreview(grant(db,s,true,"rbac.manage")));
    }

    @GetMapping("/payment-health") @Access(value=MERCHANT,permission="finance.read")
    @Transactional(isolation=Isolation.REPEATABLE_READ,timeout=8)
    public Api<?> payment(HttpServletRequest request) {
        web(request);
        // scope() takes the tenant write lock. Acquire it first so concurrent
        // owner reads cannot deadlock while upgrading their shared role checks.
        require(db.find("""
            SELECT club_id FROM club_tenant WHERE club_id=? AND owner_user_id=?
              AND is_official_demo=0 AND club_status='ACTIVE' FOR UPDATE
            """,s.club(),s.user())!=null,40302);
        long club=grant(db,s,true,"rbac.manage","finance.read");
        // Legacy local fixtures can have a healthy switch but no signed observation.
        // Never turn that into positive proof for this Web projection.
        var scope=health.scope(club);
        var unknown=Map.of("status","UNKNOWN");
        if(!scope.enabled() || scope.closing() || scope.version()==0)return ok(unknown);
        var row=db.find("""
            SELECT v.receiver_ref,v.app_ref,v.credential_ref,v.evidence_ref,m.ps_serial,m.max_profit_sharing_bps,
              TIMESTAMPDIFF(SECOND,'1970-01-01',m.ps_observed_at) observed,
              TIMESTAMPDIFF(SECOND,'1970-01-01',m.ps_valid_until) expires
            FROM pay_config_version v JOIN club_payment_sub_merchant m USING(club_id,channel)
            WHERE v.club_id=? AND v.config_version=? AND v.state='ACTIVE' AND v.is_verified=1
              AND v.channel='WECHAT_ISV_PS' AND BINARY v.receiver_ref=BINARY m.sub_mchid
              AND m.applyment_status='ACTIVE' AND m.profit_sharing_authorized=1 AND m.ps_circuit_broken=0
              AND m.ps_serial>0 AND m.ps_observed_at IS NOT NULL AND m.ps_valid_until>UTC_TIMESTAMP(3)
              AND m.last_ps_check_at BETWEEN m.ps_observed_at AND UTC_TIMESTAMP(3) FOR SHARE
            """,club,scope.version());
        if(row==null)return ok(unknown);
        var binding=PaymentGovernance.Terms.from(row).binding(club,scope.version(),scope.subject());
        long serial=num(row,"ps_serial");
        var observed=LocalDateTime.ofEpochSecond(num(row,"observed"),0,ZoneOffset.UTC);
        var proof=health.report(scope,scope.version(),binding,serial,observed);
        if(!proof.good() || serial!=proof.serial() || !proof.observed().equals(observed)
            || proof.expires().toEpochSecond(ZoneOffset.UTC)!=num(row,"expires") || proof.ceiling()!=num(row,"max_profit_sharing_bps"))
            return ok(unknown);
        return ok(Map.of("status","LOCAL_OBSERVED","maxSharingBps",proof.ceiling(),"observedAt",proof.observed()));
    }
}
