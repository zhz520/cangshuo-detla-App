package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.annotation.RequestScope;
import org.springframework.web.method.HandlerMethod;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

/** A separate control plane. Never populate App Session or accept App JWTs, even for the same person. */
@Component
@RequestScope
class PlatformSession {
    static final String COOKIE_NAME="delta_plat_sid";
    private static final int IDLE_HOURS=24;
    private static final int ABSOLUTE_DAYS=7;
    private final Db db;
    private final ObjectMapper json;
    private final ObjectProvider<GovernanceKeys> signatures;
    private final String publicOrigin;
    private HttpServletRequest request;
    private HttpServletResponse response;
    private String permission,operation,key,token,resource="request";
    private boolean write;
    private Principal self;
    private Long loginActor;
    private String confirmingPassword; // Lives only for this confirmed mutation, never in a receipt / grant.
    private boolean confirmed;
    private boolean credentialMutation;
    private boolean superAdminDirect;

    PlatformSession(Db db,ObjectMapper json,ObjectProvider<GovernanceKeys> signatures,Environment env) {
        this.db=db;
        this.json=json.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.signatures=signatures;
        this.publicOrigin=env.getProperty("delta.platform.public-origin","").strip();
    }
    record Principal(long actor,long revision,boolean independent,String person,Set<String> roles,Set<String> grants,
                     Instant expires,boolean mustRotate) {
        Map<String,Object> summary() {
            var regular=grants.stream().filter(code->!code.endsWith(".draft")).sorted().toList();
            var drafts=independent && grants.contains("A10.draft")?List.of("A10.draft"):List.of();
            return Map.of("tokenType","PLATFORM_ADMIN_TOKEN","actorId",Long.toString(actor),
                "roles",roles,"independent",independent,"passwordChangeRequired",mustRotate,"permissions",regular,"draftPermissions",drafts,"expiresAt",expires.toString());
        }
    }

    void initialize(HttpServletRequest r,HttpServletResponse res,HandlerMethod method,String permission) {
        this.permission=permission;
        this.request=r;
        this.response=res;
        this.operation=method.getBeanType().getSimpleName()+"."+method.getMethod().getName();
        require(r.getRequestURI().startsWith("/platform-api/v1/") && r.getRequestURI().matches("[a-zA-Z0-9._/-]+")
            && "PLATFORM_WEB".equals(GovernanceKeys.one(r,"X-Client-Type",40302))
            && r.getHeader("X-Club-Id")==null && r.getHeader("X-Workspace-Mode")==null,40302);
        // Browser clients use same-origin Vite/Nginx reverse proxy. Never opt in to cross-origin requests.
        if(r.getHeader("Sec-Fetch-Site")!=null)
            require("same-origin".equals(GovernanceKeys.one(r,"Sec-Fetch-Site",40302)),40302);
        if(r.getHeader("Origin")!=null) {
            String origin=GovernanceKeys.one(r,"Origin",40302),host=GovernanceKeys.one(r,"Host",40302);
            boolean configuredHttps=!publicOrigin.isEmpty() && origin.equals(publicOrigin) && ("https://"+host).equals(publicOrigin);
            require(origin.equals(r.getScheme()+"://"+host) || configuredHttps ||
                (origin.equals("https://"+host) && "same-origin".equals(r.getHeader("Sec-Fetch-Site"))),40302);
        }
        write=!"GET".equals(r.getMethod());
        if(write) {
            require(Set.of("POST","PUT","PATCH","DELETE").contains(r.getMethod()),40302);
            key=GovernanceKeys.one(r,"Idempotency-Key",40002);
            require(key.matches("[A-Za-z0-9_.:-]{1,128}"),40002);
        }
        if(Set.of("LOGIN","SELF","LOGOUT","CHANGE_PASSWORD","FINANCE_ENROLLMENT").contains(permission)) {
            require(PlatformIdentity.class.isAssignableFrom(method.getBeanType())
                && write!=permission.equals("SELF"),40302);
            if(permission.equals("LOGIN")) {
                require(r.getHeader("Authorization")==null,40302);
                return;
            }
        } else require((write && "A10.draft".equals(permission))
            || permission.matches("A([1-9]|1[0-5]|3-B)[.]"+(write?"(write|approve)":"read")),40302);
        String rawToken=resolveToken(r);
        require(rawToken!=null && rawToken.matches("paw_[A-Za-z0-9_-]{43}"),40100);
        token=sha(rawToken);
        try {verify(false);}
        catch(Api.Failure denied) {
            // A rejected interceptor does not receive Spring afterCompletion.
            if(self!=null) failed(403);
            throw denied;
        }
    }
    static String cookieValue(HttpServletRequest r,String name) {
        Cookie[] cookies=r.getCookies();
        if(cookies==null) return null;
        String found=null;
        for(Cookie c:cookies) {
            if(name.equals(c.getName())) {
                require(found==null,40100);
                found=c.getValue();
            }
        }
        return found;
    }
    private String resolveToken(HttpServletRequest r) {
        String header=r.getHeader("Authorization");
        String headerToken=null;
        if(header!=null) {
            String bearer=GovernanceKeys.one(r,"Authorization",40100);
            require(bearer.matches("Bearer paw_[A-Za-z0-9_-]{43}"),40100);
            headerToken=bearer.substring(7);
        }
        String cookieToken=cookieValue(r,COOKIE_NAME);
        if(cookieToken!=null && !cookieToken.isEmpty()) {
            require(cookieToken.matches("paw_[A-Za-z0-9_-]{43}"),40100);
            if(headerToken!=null) require(headerToken.equals(cookieToken),40100);
            return cookieToken;
        }
        return headerToken;
    }
    private boolean secureCookie() {
        if(request==null) return false;
        if(request.isSecure() || publicOrigin.startsWith("https://")) return true;
        String origin=request.getHeader("Origin");
        if(origin!=null && origin.startsWith("https://")) return true;
        String proto=request.getHeader("X-Forwarded-Proto");
        return "https".equalsIgnoreCase(proto);
    }
    void setSessionCookie(String raw) {
        if(response==null) return;
        StringBuilder sb=new StringBuilder();
        sb.append(COOKIE_NAME).append('=').append(raw)
          .append("; Path=/platform-api/v1; HttpOnly; SameSite=Strict; Max-Age=").append(ABSOLUTE_DAYS*86400);
        if(secureCookie()) sb.append("; Secure");
        response.addHeader("Set-Cookie",sb.toString());
    }
    void clearSessionCookie() {
        if(response==null) return;
        StringBuilder sb=new StringBuilder();
        sb.append(COOKIE_NAME).append("=; Path=/platform-api/v1; HttpOnly; SameSite=Strict; Max-Age=0");
        if(secureCookie()) sb.append("; Secure");
        response.addHeader("Set-Cookie",sb.toString());
    }
    static final String GOVERNANCE_JOINS="""
        LEFT JOIN gov_operator g ON g.actor=a.legacy_governance_actor
        LEFT JOIN usr_account u ON u.user_id=g.actor
        """;
    static final String IDENTITY_LIVE="""
        a.retired_at IS NULL AND (a.must_rotate=0 OR a.temporary_until>UTC_TIMESTAMP(3))
        AND ((a.identity_source='INDEPENDENT'
          AND EXISTS(SELECT 1 FROM plat_web_bootstrap_guard i WHERE i.guard_id=1 AND i.consumed_at IS NOT NULL)
          AND ((a.actor=9223372036854775807
             AND EXISTS(SELECT 1 FROM plat_web_audit q WHERE q.actor=a.actor AND q.permission_code='OFFLINE-BOOTSTRAP'
                AND q.operation='first-platform-admin' AND q.resource_id='platform-first-admin' AND q.outcome='OK')
             AND (a.roles_json<>JSON_ARRAY('SUPER_ADMIN') OR EXISTS(
                 SELECT 1 FROM plat_web_audit q WHERE q.actor=a.actor AND q.permission_code='OFFLINE-PROMOTE'
                 AND q.operation='authorize-first-admin' AND q.resource_id='platform-first-admin' AND q.outcome='OK')))
            OR (a.actor<>9223372036854775807 AND EXISTS(
                 SELECT 1 FROM plat_web_delegation d WHERE d.subject=a.actor AND d.controller=9223372036854775807
                 AND d.subject_revision=1 AND d.action_code='CREATE'))))
         OR (g.actor IS NOT NULL AND g.revoked_at IS NULL
          AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED' AND g.person_digest=UNHEX(u.id_card_hash)
          AND NOT EXISTS(SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=g.actor)))
        """;
    private static final String LIVE=GOVERNANCE_JOINS+" WHERE a.enabled=1 AND "+IDENTITY_LIVE;
    Set<String> roles(Object encoded) {
        try {
            var roles=new TreeSet<>(Arrays.asList(json.readValue(encoded.toString(),String[].class)));
            PlatformRole.grants(roles);
            return roles;
        } catch(Exception invalid){throw fail(40302);}
    }
    private void verify(boolean locked) {
        var row=db.find("""
            SELECT a.actor,a.revision,a.roles_json,a.must_rotate,a.identity_source,LOWER(HEX(g.person_digest)) person,
                   UNIX_TIMESTAMP(s.expires_at) expires
            FROM plat_web_session s JOIN plat_web_admin a ON a.actor=s.actor AND a.revision=s.revision
            """+LIVE+"""
              AND s.token_digest=UNHEX(?) AND s.revoked_at IS NULL AND s.expires_at>UTC_TIMESTAMP(3)
            """+(locked?(write?" FOR UPDATE":" FOR SHARE"):""),token);
        require(row!=null,40100);
        var roles=roles(row.get("roles_json"));
        boolean independent="INDEPENDENT".equals(row.get("identity_source"));
        if(independent) {
            if(num(row,"actor")==Long.MAX_VALUE)
                require(PlatformRole.independent(roles) || roles.equals(Set.of("SUPER_ADMIN")),40302);
            else require(roles.stream().allMatch(PlatformRole::webAssignable),40302);
        } else require(row.get("person")!=null && !roles.contains("SUPER_ADMIN"),40302);
        boolean rotate=flag(row,"must_rotate");
        var principal=new Principal(num(row,"actor"),num(row,"revision"),independent,
            independent?null:row.get("person").toString(),roles,rotate?Set.of():PlatformRole.grants(roles),
            Instant.ofEpochSecond(num(row,"expires")),rotate);
        if(self!=null)require(self.equals(principal),40100);
        self=principal;
        if(independent)require(request.getHeader("X-Operator-Proof")==null,40302);
        if("FINANCE_ENROLLMENT".equals(permission))require(canEnroll(),40302);
        if(Set.of("LOGIN","SELF","LOGOUT","CHANGE_PASSWORD","FINANCE_ENROLLMENT").contains(permission))return;
        require(self.grants().contains(permission),40302);
        if("A10.draft".equals(permission))require(independent && self.actor()==Long.MAX_VALUE,40302);
    }
    Map<String,Object> active(long actor) {
        require(TransactionSynchronizationManager.isActualTransactionActive(),50300);
        return db.find("""
            SELECT a.actor,a.revision,a.roles_json,a.must_rotate,a.identity_source,LOWER(HEX(g.person_digest)) person
            FROM plat_web_admin a
            """+LIVE+" AND a.actor=? FOR SHARE",actor);
    }
    String recheck(long actor,String expected) {
        var row=active(actor);
        require(row!=null && "LEGACY_GOVERNANCE".equals(row.get("identity_source")) && row.get("person")!=null
            && PlatformRole.grants(roles(row.get("roles_json"))).contains(expected),40302);
        return row.get("person").toString();
    }
    long actor(){ require(self!=null,40100); return self.actor(); }
    long revision(){ return self.revision(); }
    boolean hasGovernanceIdentity(){ return self!=null && !self.independent() && self.person()!=null; }
    boolean canDraftReleaseCopy(){ return self!=null && self.independent() && self.grants().contains("A10.draft"); }
    String person(){ require(hasGovernanceIdentity(),40302); return self.person(); }
    String key(){ require(key!=null,40002); return key; }
    String tokenDigest(){return token;}
    private boolean canEnroll() {
        return self.independent() && !self.mustRotate() && !Collections.disjoint(self.roles(),
            Set.of("SUPER_ADMIN","FINANCE_MAKER","FINANCE_CHECKER","BILLING_MAKER","BILLING_CHECKER",
                "PARTNER_MAKER","PARTNER_CHECKER"));
    }
    private boolean accredited(long actor,long revision) {
        return db.find("""
            SELECT 1 FROM plat_web_custody_activation WHERE actor=? AND active_revision=? FOR SHARE
            """,actor,revision)!=null;
    }
    Map<String,Object> summary(){
        var info=new LinkedHashMap<>(self.summary());
        info.put("financeEnrollmentAllowed",canEnroll());
        info.put("financiallyAccredited",canEnroll() && accredited(actor(),revision()));
        return info;
    }

    // Lab-only dedicated operator signatures cannot be replaced by a platform session or an App token.
    String proof(String intent) {
        require(hasGovernanceIdentity(),40302);
        var keys=signatures.getIfAvailable();
        require(keys!=null && db.isolated(true) && request.getRemoteAddr().equals("127.0.0.1")
            && request.getLocalAddr().equals("127.0.0.1"),50300);
        String raw=GovernanceKeys.one(request,"X-Operator-Proof",40100);
        var claims=keys.verified(raw,"operator");
        String subject=GovernanceKeys.field(claims,"sub","[A-Za-z0-9_-]{16,96}");
        require("WEB_APPROVAL".equals(claims.getClaim("operation")) && permission.equals(claims.getClaim("permission"))
            && intent.matches("[a-f0-9]{64}") && intent.equals(claims.getClaim("intent"))
            && sha(key()).equals(claims.getClaim("key"))
            && db.find("SELECT 1 FROM gov_operator WHERE actor=? AND subject_digest=UNHEX(?) AND revoked_at IS NULL FOR SHARE",
                actor(),sha(subject))!=null,40302);
        return sha(raw);
    }

    void loginAttempt(long actor) {
        loginActor=actor;
        require(db.number("""
            SELECT COUNT(*) FROM plat_web_audit
            WHERE actor=? AND permission_code='LOGIN' AND outcome='DENIED'
              AND occurred_at>=UTC_TIMESTAMP(3)-INTERVAL 5 MINUTE
            """,actor)<8,40100);
    }

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> open(long actor,String hash,String raw) {
        require("LOGIN".equals(permission) && Objects.equals(loginActor,actor),40100);
        var current=db.find("SELECT password_hash FROM plat_web_admin WHERE actor=? FOR UPDATE",actor);
        require(current!=null && hash.equals(current.get("password_hash")) && active(actor)!=null,40100);
        String loginKey=sha(key());
        // Issuance is at most once. Never persist a reusable token in an idempotency receipt.
        require(db.find("SELECT 1 FROM plat_web_session WHERE actor=? AND login_key=UNHEX(?)",actor,loginKey)==null,40900);
        token=sha(raw);
        db.update("""
            INSERT INTO plat_web_session(token_digest,actor,revision,login_key,expires_at,last_active_at,absolute_expires_at)
            SELECT UNHEX(?),actor,revision,UNHEX(?),UTC_TIMESTAMP(3)+INTERVAL 24 HOUR,
                   UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)+INTERVAL 7 DAY
            FROM plat_web_admin WHERE actor=?
            """,token,loginKey,actor);
        verify(true);
        setSessionCookie(raw);
        var result=new LinkedHashMap<>(summary());
        result.put("accessToken",raw);
        audit(actor,"session","OK",null);
        return ok(result);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> touchAndSummary() {
        begin("session",false);
        // Slide idle TTL forward (at most once per hour) up to absolute_expires_at.
        int slid=db.update("""
            UPDATE plat_web_session
               SET expires_at=LEAST(absolute_expires_at,UTC_TIMESTAMP(3)+INTERVAL 24 HOUR),
                   last_active_at=UTC_TIMESTAMP(3)
             WHERE actor=? AND token_digest=UNHEX(?) AND revoked_at IS NULL
               AND expires_at>UTC_TIMESTAMP(3)
               AND expires_at<LEAST(absolute_expires_at,UTC_TIMESTAMP(3)+INTERVAL 23 HOUR)
            """,actor(),tokenDigest());
        if(slid==1) {
            self=null;
            verify(false);
        }
        var data=project(summary());
        audit(actor(),"session","OK",null);
        return ok(data);
    }
    void audit(Long actor,String target,String outcome,String evidence) {
        db.update("""
            INSERT INTO plat_web_audit(actor,permission_code,operation,resource_id,outcome,evidence_digest)
            VALUES(?,?,?,?,?,UNHEX(?))
            """,actor,permission,operation,target,outcome,evidence);
    }
    void failed(int status) {
        if(status>=400) audit(self==null?loginActor:Long.valueOf(self.actor()),resource,status<500?"DENIED":"FAILED",null);
    }
    private void begin(String target,boolean writing) {
        require(write==writing && target!=null && target.matches("[A-Za-z0-9_.:/-]{1,128}"),40000);
        resource=target;
        // Lock the principal before its session index. Otherwise two simultaneous credential rotations
        // can each hold a different session while waiting for the same actor and its revocations.
        require(db.find("SELECT 1 FROM plat_web_admin WHERE actor=?"+(writing?" FOR UPDATE":" FOR SHARE"),actor())!=null,40100);
        verify(true);
    }
    private void finish() {
        if(!Set.of("LOGOUT","CHANGE_PASSWORD","FINANCE_ENROLLMENT").contains(permission)) verify(true);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> read(String target,Supplier<Object> work) {
        begin(target,false);
        var data=project(work.get());
        finish();
        audit(actor(),target,"OK",null);
        return ok(data);
    }
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> write(String target,Object input,Supplier<Object> work) {
        return write(target,input,()->{},work);
    }
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> write(String target,Object input,Runnable reauthorize,Supplier<Object> work) {
        begin(target,true);
        // Independent users must never enter the historical signed path with an inferred gov identity.
        if(self.independent() && !superAdminDirect && !Set.of("LOGOUT","A10.draft").contains(permission))
            require(confirmingPassword!=null,40302);
        require(input!=null,40000);
        String intent=sha(encode(List.of(permission,operation,request.getMethod(),request.getRequestURI(),target,input)));
        if(confirmingPassword!=null) {
            // A fresh password check for every effect, *including* retries. A grant is never issued.
            require(self.independent() && !confirmed,40302);
            require(request.getHeader("X-Operator-Proof")==null,40302);
            resource="step-up";
            require(db.number("""
                SELECT COUNT(*) FROM plat_web_audit WHERE actor=? AND resource_id='step-up'
                   AND outcome='DENIED' AND occurred_at>=UTC_TIMESTAMP(3)-INTERVAL 5 MINUTE
                """,actor())<8,42900);
            PlatformPasswords.confirm(confirmingPassword,passwordHash(actor()));
            confirmed=true;
            resource=target;
            intent=sha(encode(List.of(actor(),revision(),tokenDigest(),sha(key()),intent)));
        }
        // Even a replay is subject to the current permission and any operation-specific authority.
        reauthorize.run();
        var prior=db.find("""
            SELECT LOWER(HEX(intent_digest)) intent,result_json FROM plat_web_receipt
            WHERE actor=? AND key_digest=UNHEX(?) FOR UPDATE
            """,actor(),sha(key()));
        if(prior!=null) {
            // The credential is deliberately excluded from the intent. A repeat cannot truthfully
            // assert which password took effect, even if all non-secret input matches.
            require(!credentialMutation && intent.equals(prior.get("intent")),40900);
            finish();
            audit(actor(),target,"REPLAY",intent);
            try {return ok(json.readTree(prior.get("result_json").toString()));}
            catch(Exception invalid){throw fail(40907);}
        }
        var data=project(work.get());
        finish();
        db.update("""
            INSERT INTO plat_web_receipt(actor,key_digest,intent_digest,result_json)
            VALUES(?,UNHEX(?),UNHEX(?),?)
            """,actor(),sha(key()),intent,encode(data));
        audit(actor(),target,"OK",intent);
        return ok(data);
    }
    boolean isSuperAdmin() {
        return self!=null && self.independent() && self.actor()==Long.MAX_VALUE && !self.mustRotate()
            && self.roles().equals(Set.of("SUPER_ADMIN"));
    }
    void requireSuperAdmin(){require(isSuperAdmin(),40302);}

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> superAdminWrite(String target,Object safeIntent,Supplier<Object> work) {
        require(write && confirmingPassword==null && !superAdminDirect,40302);
        require(TransactionSynchronizationManager.isActualTransactionActive(),50300);
        superAdminDirect=true;
        try {return write(target,safeIntent,this::requireSuperAdmin,work);}
        finally {superAdminDirect=false;}
    }

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> confirmedWrite(String target,Object safeIntent,String currentPassword,Supplier<Object> work) {
        return confirmedWrite(target,safeIntent,currentPassword,()->{},work);
    }
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> confirmedWrite(String target,Object safeIntent,String currentPassword,Runnable reauthorize,Supplier<Object> work) {
        require(write && currentPassword!=null && confirmingPassword==null,40302);
        require(TransactionSynchronizationManager.isActualTransactionActive(),50300);
        confirmingPassword=currentPassword;
        try {return write(target,safeIntent,reauthorize,work);}
        finally {confirmingPassword=null; confirmed=false;}
    }

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> credentialWrite(String target,Object safeIntent,String currentPassword,
                                  Runnable reauthorize,Supplier<Object> work) {
        credentialMutation=true;
        try {return confirmedWrite(target,safeIntent,currentPassword,reauthorize,work);}
        finally {credentialMutation=false;}
    }
    private String passwordHash(long actor) {
        var row=db.find("SELECT password_hash FROM plat_web_admin WHERE actor=? FOR SHARE",actor);
        require(row!=null,40302);
        return row.get("password_hash").toString();
    }
    void requireFinancialCustody() {
        require(confirmed && canEnroll() && accredited(actor(),revision()),40302);
    }
    void requireIndependentReview(long maker,long makerRevision,String makerPermission) {
        requireFinancialCustody();
        require(confirmed && self.independent() && maker>0 && maker!=actor() && makerRevision>0
            && permission.endsWith(".approve") && permission.replace(".approve",".write").equals(makerPermission),40302);
        var author=active(maker);
        require(author!=null && num(author,"revision")==makerRevision && !flag(author,"must_rotate")
            && "INDEPENDENT".equals(author.get("identity_source"))
            && PlatformRole.grants(roles(author.get("roles_json"))).contains(makerPermission),40302);
        require(accredited(maker,makerRevision) && db.find("""
            SELECT 1 FROM plat_web_custody_subject m JOIN plat_web_custody_subject c ON m.subject_digest<>c.subject_digest
            WHERE m.actor=? AND c.actor=? FOR SHARE
            """,maker,actor())!=null,40302);
        // An independent custodian has verified distinct subjects for both account revisions.
        // Controllers never review their own delegates (or vice versa), even after enable / password / role changes.
        require(db.find("""
            SELECT 1 FROM plat_web_delegation WHERE action_code IN ('CREATE','RESET')
              AND ((subject=? AND controller=?) OR (subject=? AND controller=?)) LIMIT 1 FOR SHARE
            """,actor(),maker,maker,actor())==null,40302);
        PlatformPasswords.distinct(confirmingPassword,passwordHash(maker));
    }
    String encode(Object input) {
        try {return json.writeValueAsString(input);}
        catch(Exception invalid){throw fail(40000);}
    }
    // Keep 63-bit identifiers and cents exact through JS and through JSON receipt replay; no global mapper changes.
    private JsonNode project(Object data) {return exact(json.valueToTree(data),"");}
    private JsonNode exact(JsonNode node,String field) {
        if(node instanceof ObjectNode object) {
            for(var name:object.properties()) name.setValue(exact(name.getValue(),name.getKey()));
        } else if(node instanceof ArrayNode array) {
            for(int i=0;i<array.size();i++) array.set(i,exact(array.get(i),field));
        } else if(node.isLong() || node.isBigInteger() || node.isBigDecimal()) {
            BigDecimal number=node.decimalValue();
            if(field.toLowerCase(Locale.ROOT).endsWith("bps") && number.scale()<=0 && node.canConvertToInt())
                return IntNode.valueOf(number.intValueExact());
            return TextNode.valueOf(number.toPlainString());
        }
        return node;
    }
}
