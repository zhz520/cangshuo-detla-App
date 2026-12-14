package cn.cangshuo.delta;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** Single-request A11 review in an explicitly isolated database. No issuer or bulk route. */
@RestController
@Profile("local & !prod")
@ConditionalOnProperty(name="delta.account-closure.enabled",havingValue="true")
class PlatformAccountClosure {
    static final String ROOT="/platform-api/v1/account-closures/";
    static final String ATTRIBUTE="delta.closure.permit";
    private final Db db;
    private final AccountClosureRules rules;
    private final RSAPublicKey key;

    PlatformAccountClosure(Db db,AccountClosureRules rules,ServerProperties server,
            @Value("${server.address}") String bind,@Value("${delta.account-closure.public-key}") String encoded,
            @Value("${delta.platform-read.public-key:}") String financeKey) throws GeneralSecurityException {
        this.db=db; this.rules=rules;
        key=(RSAPublicKey)KeyFactory.getInstance("RSA").generatePublic(
            new X509EncodedKeySpec(Base64.getDecoder().decode(encoded)));
        if(!"127.0.0.1".equals(bind) || server.getForwardHeadersStrategy()!=ServerProperties.ForwardHeadersStrategy.NONE
            || key.getModulus().bitLength()<2048 || MessageDigest.isEqual(key.getEncoded(),Base64.getDecoder().decode(financeKey)))
            throw new IllegalStateException("Closure review requires direct loopback and a dedicated key");
    }

    private static final Set<String> DIRECT=Set.of("host","authorization","x-client-type","idempotency-key","user-agent",
        "accept","accept-encoding","accept-language","cache-control","pragma","connection","content-length","http2-settings","upgrade");
    record Custody(long club,long order,String approval,String snapshot,String evidence) {}
    record Permit(byte[] subject,byte[] tokenHash,Instant expires,long requestId,String operation,byte[] keyDigest,Custody custody) {}
    private static String one(HttpServletRequest request,String name,int code) {
        var values=Collections.list(request.getHeaders(name));
        require(values.size()==1,code);
        return values.getFirst();
    }
    private static byte[] digest(String value) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    }

    Permit authenticate(HttpServletRequest req) {
        require("127.0.0.1".equals(req.getRemoteAddr()) && "127.0.0.1".equals(req.getLocalAddr()),40302);
        String host=one(req,"Host",40302);
        require(host.equals("127.0.0.1") || host.equals("127.0.0.1:"+req.getLocalPort()),40302);
        for(String name:Collections.list(req.getHeaderNames()))
            require(DIRECT.contains(name.toLowerCase(Locale.ROOT)),40302);
        require("PLATFORM_WEB".equals(one(req,"X-Client-Type",40302)),40302);
        boolean write="POST".equals(req.getMethod());
        require((write || "GET".equals(req.getMethod())) && req.getQueryString()==null && req.getContentLengthLong()<=0,40000);
        String idem=write?one(req,"Idempotency-Key",40002):null;
        require(write?idem.matches("[A-Za-z0-9_.:-]{1,128}"):req.getHeader("Idempotency-Key")==null,40002);
        String bearer=one(req,"Authorization",40100);
        require(bearer.startsWith("Bearer ") && bearer.length()<=4096,40100);
        String raw=bearer.substring(7);
        try {
            var jwt=SignedJWT.parse(raw);
            var h=jwt.getHeader();
            require(h.getIncludedParams().equals(Set.of("alg","typ")) && JWSAlgorithm.RS256.equals(h.getAlgorithm())
                && h.getType()!=null && "ACCOUNT_CLOSURE_OPERATOR".equals(h.getType().getType())
                && jwt.verify(new RSASSAVerifier(key)),40100);
            var c=jwt.getJWTClaimsSet();
            require("delta-closure-local".equals(c.getIssuer()) && List.of("delta-account-closure").equals(c.getAudience())
                && c.getSubject().matches("[A-Za-z0-9_-]{16,96}") && c.getJWTID().matches("[A-Za-z0-9_-]{16,96}"),40100);
            Instant now=Instant.now(), issued=c.getIssueTime().toInstant(), expires=c.getExpirationTime().toInstant();
            require(!issued.isAfter(now) && !c.getNotBeforeTime().toInstant().isAfter(now)
                && expires.isAfter(now) && !expires.isAfter(issued.plusSeconds(300)),40100);
            String operation=c.getStringClaim("operation"), id=c.getStringClaim("requestId");
            require(Set.of("APPROVE","REJECT","CUSTODY").contains(operation) && id.matches("[1-9][0-9]{0,18}"),40100);
            String path=ROOT+id+(write?"/"+operation.toLowerCase(Locale.ROOT):"");
            Custody custody=null;
            if("CUSTODY".equals(operation)) {
                path=ROOT+id+"/custody";
                String hex="(?!0{64})[a-f0-9]{64}";
                long club=Long.parseLong(GovernanceKeys.field(c,"clubId","[1-9][0-9]{0,18}"));
                long order=Long.parseLong(GovernanceKeys.field(c,"orderId","[1-9][0-9]{0,18}"));
                custody=new Custody(club,order,GovernanceKeys.field(c,"approval",hex),
                    GovernanceKeys.field(c,"snapshot",write?hex:"PREVIEW"),
                    write?GovernanceKeys.field(c,"evidence",hex):null);
            }
            require(req.getRequestURI().equals(path),40302);
            return new Permit(digest(c.getSubject()),digest(raw),expires,Long.parseLong(id),operation,write?digest(idem):null,custody);
        } catch(Api.Failure denied) {throw denied;}
        catch(Exception badToken) {throw fail(40100);}
    }

    private record Review(long operator,long user,String state,Object after,boolean mature,boolean active) {}
    private Map<String,Object> authority(Permit p) {
        var grant=db.find("""
            SELECT g.operator_user_id,g.fixture_user_id FROM plat_closure_grant g
            JOIN plat_closure_operator a USING(operator_user_id)
            WHERE g.token_hash=? AND a.subject_hash=? AND g.request_id=? AND g.operation=?
              AND g.revoked_at IS NULL AND a.revoked_at IS NULL AND g.expires_at>UTC_TIMESTAMP(3)
            FOR SHARE
            """,p.tokenHash(),p.subject(),p.requestId(),p.operation());
        require(grant!=null && p.expires().isAfter(Instant.now()),40302);
        return grant;
    }
    private Review lock(Permit p) {
        require(db.isolated(true),50300);
        var grant=authority(p);
        long actor=num(grant,"operator_user_id"), user=num(grant,"fixture_user_id");
        require(actor!=user,40302);
        // Same user lock as withdrawal, login, proxy-order and store writes. Always order the two identities.
        var accounts=db.list("""
            SELECT user_id,account_status FROM usr_account WHERE user_id IN (?,?) ORDER BY user_id FOR UPDATE
            """,actor,user);
        require(accounts.size()==2 && accounts.stream().anyMatch(a->num(a,"user_id")==actor
            && "ACTIVE".equals(a.get("account_status"))),40302);
        require(db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=? FOR SHARE",actor)==null,40302);
        var request=db.one("""
            SELECT state,DATE_FORMAT(review_after,'%Y-%m-%dT%H:%i:%sZ') reviewAfter,
              review_after<=UTC_TIMESTAMP(3) mature FROM usr_delete_request
            WHERE request_id=? AND user_id=? FOR UPDATE
            """,p.requestId(),user);
        authority(p);
        return new Review(actor,user,request.get("state").toString(),request.get("reviewAfter"),flag(request,"mature"),
            accounts.stream().anyMatch(a->num(a,"user_id")==user && "ACTIVE".equals(a.get("account_status"))));
    }

    @GetMapping(ROOT+"{id}")
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> preview(@RequestAttribute(ATTRIBUTE) Permit p) {
        require(p.keyDigest()==null,40302);
        var r=lock(p);
        require("PENDING".equals(r.state()),40907);
        var blockers=rules.review(r.user(),p.requestId(),p.tokenHash());
        authority(p);
        return ok(Map.of("state",r.state(),"reviewAfter",r.after(),"mature",r.mature(),"blockers",blockers));
    }

    @RequestMapping(path=ROOT+"{id}/custody",method={RequestMethod.GET,RequestMethod.POST})
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> custody(@RequestAttribute(ATTRIBUTE) Permit p) {
        require(rules.tenantMode() && TenantErasure.isolated(db),50300);
        require(p.custody()!=null,40302);
        var r=lock(p);
        require("PENDING".equals(r.state()) && r.mature() && r.active(),40907);
        require(rules.review(r.user(),p.requestId()).stream().allMatch("historicalClaims"::equals),40906);
        var claim=p.custody();
        var approval=db.find("""
            SELECT a.operator_user_id actor FROM plat_closure_grant a
            JOIN plat_closure_operator x USING(operator_user_id)
            JOIN usr_account u ON u.user_id=a.operator_user_id
            WHERE a.token_hash=UNHEX(?) AND a.operation='APPROVE' AND a.request_id=? AND a.fixture_user_id=?
              AND a.expires_at>UTC_TIMESTAMP(3) AND a.revoked_at IS NULL AND x.revoked_at IS NULL
              AND u.account_status='ACTIVE' AND NOT EXISTS(
                SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=a.operator_user_id)
            FOR SHARE
            """,claim.approval(),p.requestId(),r.user());
        require(approval!=null && num(approval,"actor")!=r.operator(),40302);
        String reviewer=TenantErasure.person(db,num(approval,"actor")),custodian=TenantErasure.person(db,r.operator());
        String buyer=TenantErasure.applicant(db,r.user());
        require(!reviewer.equals(custodian) && !buyer.equals(reviewer) && !buyer.equals(custodian) &&
            TenantErasure.independent(db,r.user(),reviewer,custodian),40302);
        String snapshot=TenantErasure.snapshot(db,r.user(),claim.club(),claim.order());
        authority(p);
        if(p.keyDigest()==null) return ok(Map.of("snapshot",snapshot));
        require(snapshot.equals(claim.snapshot()),40906);
        var prior=db.find("""
            SELECT custody_grant_hash,custody_digest FROM plat_tenant_claim_custody
            WHERE approval_hash=UNHEX(?) AND club_id=? AND order_id=? FOR SHARE
            """,claim.approval(),claim.club(),claim.order());
        if(prior!=null) require(Arrays.equals(p.tokenHash(),(byte[])prior.get("custody_grant_hash")) &&
            claim.evidence().equals(HexFormat.of().formatHex((byte[])prior.get("custody_digest"))),40900);
        else db.update("""
            INSERT INTO plat_tenant_claim_custody(approval_hash,custody_grant_hash,request_id,user_id,
                club_id,order_id,custodian_id,custody_digest,order_digest,approver_person,custodian_person)
            VALUES(UNHEX(?),?,?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?))
            """,claim.approval(),p.tokenHash(),p.requestId(),r.user(),claim.club(),claim.order(),
                r.operator(),claim.evidence(),snapshot,reviewer,custodian);
        return ok(Map.of("state","RETAINED_IN_ISOLATED_CUSTODY"));
    }

    @PostMapping({ROOT+"{id}/approve",ROOT+"{id}/reject"})
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> decide(@RequestAttribute(ATTRIBUTE) Permit p) {
        require(p.keyDigest()!=null,40002);
        var r=lock(p);
        boolean approve="APPROVE".equals(p.operation());
        String next=approve?"APPROVED":"REJECTED";
        var previous=db.find("""
            SELECT request_id,outcome FROM plat_closure_decision WHERE operator_user_id=? AND key_digest=? FOR SHARE
            """,r.operator(),p.keyDigest());
        if(previous!=null) {
            require(num(previous,"request_id")==p.requestId() && next.equals(previous.get("outcome"))
                && next.equals(r.state()),40900);
            authority(p);
            return ok(Map.of("state",next));
        }
        require(r.mature() && r.active() && "PENDING".equals(r.state()),40907);
        if(approve) require(rules.review(r.user(),p.requestId(),p.tokenHash()).isEmpty(),40906);
        authority(p);
        db.update("""
            INSERT INTO plat_closure_decision(request_id,operator_user_id,key_digest,outcome,decided_at)
            VALUES(?,?,?,?,UTC_TIMESTAMP(3))
            """,p.requestId(),r.operator(),p.keyDigest(),next);
        require(db.update("""
            UPDATE usr_delete_request SET state=?,closed_at=(SELECT decided_at FROM plat_closure_decision WHERE request_id=?)
            WHERE request_id=? AND user_id=? AND state='PENDING' AND review_after<=UTC_TIMESTAMP(3)
            """,next,p.requestId(),p.requestId(),r.user())==1,40907);
        if(approve) {
            close(r.user());
            FixtureErasure.apply(db,r.user(),p.requestId(),p.tokenHash());
        }
        // Failure here must roll back the whole decision, including V019 route revocation.
        authority(p);
        return ok(Map.of("state",next));
    }

    private void close(long user) {
        // Keep the keyed phone index so SMS cannot recreate a fresh identity and evade age/risk restrictions.
        // V001 pairs NULL phone_hash with NULL phone_cipher. No reversible phone material survives here.
        require(db.update("""
            UPDATE usr_account SET account_status='DELETED',password_hash='',phone_cipher=IF(phone_hash IS NULL,NULL,''),
              verified_wechat_cipher='',real_name_cipher='',last_active_club_id=0
            WHERE user_id=? AND account_status='ACTIVE'
            """,user)==1,40907);
        db.update("""
            UPDATE usr_login_session SET revoked_at=COALESCE(revoked_at,UTC_TIMESTAMP(3)),device_label='',app_version=''
            WHERE user_id=?
            """,user);
        db.update("""
            UPDATE auth_sms_code c JOIN usr_account u USING(phone_hash)
            SET c.attempts_left=0,c.expires_at=UTC_TIMESTAMP(3) WHERE u.user_id=?
            """,user);
        db.update("""
            UPDATE club_member_binding SET club_nickname='已注销',avatar_media_id=NULL,background_id=NULL,
              gender=NULL,birthday=NULL,city=NULL,signature=NULL,show_games=0,mute_notifications=1,
              switch_wealth_stealth=1,switch_upgrade_broadcast=0,switch_colored_nickname=0,is_pinned=0,
              left_at=IF(member_status='JOINED',UTC_TIMESTAMP(3),left_at),
              member_status=IF(member_status='JOINED','LEFT',member_status)
            WHERE user_id=?
            """,user);
        db.update("DELETE FROM game_card WHERE user_id=?",user);
    }
}
