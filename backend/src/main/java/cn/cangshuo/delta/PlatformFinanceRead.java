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
import static cn.cangshuo.delta.Db.num;

/**
 * Local staging only. No issuer, administrator bootstrap, merchant token fallback,
 * financial writes or resolution API. The only write is a minimal access audit.
 */
@RestController
@Profile("local & !prod")
@ConditionalOnProperty(name="delta.platform-read.enabled",havingValue="true")
class PlatformFinanceRead {
    static final String REPORT="/platform-api/v1/finance/reconciliation-report";
    static final String EXCEPTIONS="/platform-api/v1/finance/exceptions";
    static final String ATTRIBUTE="delta.platform.authenticatedQuery";
    private final Db db;
    private final RSAPublicKey key;

    PlatformFinanceRead(Db db,@Value("${delta.platform-read.public-key}") String encoded,
                        @Value("${server.address}") String bind,ServerProperties server) throws GeneralSecurityException {
        this.db=db;
        key=(RSAPublicKey)KeyFactory.getInstance("RSA").generatePublic(
            new X509EncodedKeySpec(Base64.getDecoder().decode(encoded)));
        if(key.getModulus().bitLength()<2048 || !"127.0.0.1".equals(bind) ||
            server.getForwardHeadersStrategy()!=ServerProperties.ForwardHeadersStrategy.NONE)
            throw new IllegalStateException("Platform reader requires a dedicated key, loopback and server.forward-headers-strategy=none");
    }

    record Query(byte[] subject,byte[] tokenHash,Instant expiry,long club,LocalDate day,String operation) {}
    record Signal(int checkNo,String result,Long anomalies,String code) {}
    record Snapshot(long clubId,LocalDate businessDay,String source,String result,
                    int recordedChecks,String billVerification,List<Signal> checks) {}
    record Candidates(Snapshot snapshot,String scope,Instant observedAt,long pendingActions,long unsettled25Days) {}

    private static String one(HttpServletRequest request,String name) {
        var headers=Collections.list(request.getHeaders(name));
        require(headers.size()==1,"Authorization".equals(name)?40100:40000);
        return headers.getFirst();
    }

    private static byte[] hash(String value) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    }

    // A closed header set also rejects unrecognised proxy aliases. Host only narrows
    // the loopback socket check; it never establishes identity, origin or access.
    private static final Set<String> DIRECT_HEADERS=Set.of(
        "host","authorization","x-client-type","x-club-id","user-agent","accept","accept-encoding",
        "accept-language","cache-control","pragma","connection","content-length","http2-settings","upgrade");

    // Called only for this exact mapped controller. No role, identity or delegation from headers.
    Query authenticate(HttpServletRequest req) {
        require("GET".equals(req.getMethod()) && "127.0.0.1".equals(req.getRemoteAddr()) &&
            "127.0.0.1".equals(req.getLocalAddr()),40302);
        String host=one(req,"Host");
        require("127.0.0.1".equals(host) || ("127.0.0.1:"+req.getLocalPort()).equals(host),40302);
        for(String name:Collections.list(req.getHeaderNames()))
            require(DIRECT_HEADERS.contains(name.toLowerCase(Locale.ROOT)),40302);
        String operation=switch(req.getRequestURI()) {
            case REPORT -> "REPORT";
            case EXCEPTIONS -> "EXCEPTIONS";
            default -> throw fail(40400);
        };
        require("PLATFORM_WEB".equals(one(req,"X-Client-Type")) && req.getHeader("X-Workspace-Mode")==null,40302);
        require(req.getParameterMap().keySet().equals(Set.of("clubId","day")) &&
            req.getParameterValues("clubId").length==1 && req.getParameterValues("day").length==1,40000);
        String club=one(req,"X-Club-Id");
        require(club.matches("[1-9][0-9]{0,18}") && club.equals(req.getParameter("clubId")),40301);
        long id=Long.parseLong(club);
        LocalDate day;
        try {day=LocalDate.parse(req.getParameter("day"));}
        catch(DateTimeException invalid) {throw fail(40000);}
        require(day.getYear()>=2000 && !day.isAfter(FinanceReports.yesterday()),40000);
        String bearer=one(req,"Authorization");
        require(bearer.startsWith("Bearer ") && bearer.length()<=4096,40100);
        String raw=bearer.substring(7);
        try {
            var jwt=SignedJWT.parse(raw);
            var h=jwt.getHeader();
            require(h.getIncludedParams().equals(Set.of("alg","typ")) && JWSAlgorithm.RS256.equals(h.getAlgorithm())
                && h.getType()!=null && "PLATFORM_ADMIN_TOKEN".equals(h.getType().getType())
                && jwt.verify(new RSASSAVerifier(key)),40100);
            var c=jwt.getJWTClaimsSet();
            require("delta-platform-local".equals(c.getIssuer()) && List.of("delta-finance-read").equals(c.getAudience())
                && c.getSubject()!=null && c.getSubject().matches("[a-zA-Z0-9_-]{16,96}")
                && c.getJWTID()!=null && c.getJWTID().matches("[a-zA-Z0-9_-]{16,96}"),40100);
            var now=Instant.now();
            Instant issued=c.getIssueTime().toInstant(),expiry=c.getExpirationTime().toInstant();
            require(!issued.isAfter(now) && !c.getNotBeforeTime().toInstant().isAfter(now)
                && expiry.isAfter(now) && !expiry.isAfter(issued.plusSeconds(300)),40100);
            return new Query(hash(c.getSubject()),hash(raw),expiry,id,day,operation);
        } catch(Exception invalid) {throw fail(40100);}
    }

    @GetMapping({REPORT,EXCEPTIONS})
    @Transactional(isolation=Isolation.REPEATABLE_READ,noRollbackFor=Api.Failure.class)
    public Api<?> read(@RequestAttribute(ATTRIBUTE) Query q) {
        // Lock identity, session and the single tenant capability through the read and audit.
        var actor=db.find("SELECT reader_id FROM plat_finance_reader WHERE subject_hash=? AND revoked_at IS NULL FOR SHARE",q.subject());
        require(actor!=null,40100);
        long reader=num(actor,"reader_id");
        require(db.find("""
            SELECT 1 FROM plat_finance_session WHERE session_hash=? AND reader_id=? AND revoked_at IS NULL FOR SHARE
            """,q.tokenHash(),reader)!=null,40100);
        var grant=db.find("""
            SELECT 1 FROM plat_finance_scope g JOIN club_tenant t USING(club_id)
            WHERE g.reader_id=? AND g.club_id=? AND g.operation=? AND g.revoked_at IS NULL AND t.is_official_demo=0 FOR SHARE
            """,reader,q.club(),q.operation());
        if(grant==null || !current(q,reader)) {
            audit(reader,q,false);
            throw fail(40302);
        }
        var value=project(q);
        // A second DB-time check also covers lock waits and slow scans.
        if(!current(q,reader)) {
            audit(reader,q,false);
            throw fail(40302);
        }
        audit(reader,q,true);
        return ok(value);
    }
    private boolean current(Query q,long reader) {
        return q.expiry().isAfter(Instant.now()) && db.find("""
            SELECT 1 FROM plat_finance_session s JOIN plat_finance_scope g USING(reader_id)
            WHERE s.reader_id=? AND s.session_hash=? AND g.club_id=? AND g.operation=?
              AND s.revoked_at IS NULL AND g.revoked_at IS NULL
              AND s.expires_at>UTC_TIMESTAMP(3) AND g.expires_at>UTC_TIMESTAMP(3) FOR SHARE
            """,reader,q.tokenHash(),q.club(),q.operation())!=null;
    }
    private void audit(long reader,Query q,boolean allowed) {
        db.update("""
            INSERT INTO plat_finance_read_audit(reader_id,club_id,business_day,operation,outcome,recorded_at)
            VALUES(?,?,?,?,?,UTC_TIMESTAMP(3))
            """,reader,allowed?q.club():null,allowed?q.day():null,q.operation(),allowed?"ALLOWED":"DENIED");
    }

    // club_finance_check is one overwriteable snapshot per tenant/day, NOT a signed receiver bill.
    // Return fixed codes only. Missing records are not zeroes. No implicit run of FinanceAudit.save.
    private static final List<String> CODES=List.of("BILL_UNVERIFIED","AUTHORIZATION","REBATE","REFUNDS",
        "ROUNDING","PAYMENT_CONTRACT","PREPAID","WALLET","PERFORMANCE_PROMOTION");
    private Object project(Query q) {
        var saved=db.list("""
            SELECT check_no,result,anomaly_count FROM club_finance_check
            WHERE club_id=? AND business_day=? ORDER BY check_no
            """,q.club(),q.day());
        List<Signal> signals=new ArrayList<>();
        boolean failed=false,complete=saved.size()==9;
        var verified=complete && saved.stream().allMatch(row->"PASS".equals(row.get("result")) && num(row,"anomaly_count")==0)
            ?new FinanceAudit(db).inspect(q.club(),q.day()):null;
        for(int i=1,at=0;i<=9;i++) {
            if(at>=saved.size() || num(saved.get(at),"check_no")!=i) {
                signals.add(new Signal(i,"NOT_VERIFIABLE",null,"SNAPSHOT_MISSING"));
                continue;
            }
            var row=saved.get(at++);
            long count=num(row,"anomaly_count");
            String result=row.get("result").toString();
            if(count!=0 || "FAIL".equals(result)) {
                failed=true;
                result="FAIL";
            } else if(verified!=null) {
                var current=verified.checks().get(i-1);
                count=current.anomalies();
                result=current.result();
                failed|="FAIL".equals(result);
            } else if(i==1 || !"PASS".equals(result)) result="NOT_VERIFIABLE";
            if(!"PASS".equals(result) || "REPORT".equals(q.operation()))
                signals.add(new Signal(i,result,count,i==1 && "PASS".equals(result)?"CHANNEL_MATCH":CODES.get(i-1)));
        }
        boolean matched=verified!=null && "PASS".equals(verified.result());
        Snapshot snapshot=new Snapshot(q.club(),q.day(),"TENANT_SNAPSHOT",failed?"FAIL":matched?"PASS":"NOT_VERIFIABLE",
            saved.size(),matched?"CHANNEL_THREE_WAY_MATCH":"NO_VERIFIED_CHANNEL_BILL",signals);
        if("REPORT".equals(q.operation())) return snapshot;
        var now=db.jdbcTime();
        long pending=db.number("""
            SELECT COUNT(*) FROM fin_action WHERE club_id=? AND state IN ('READY','SENT','UNKNOWN','DISPUTED')
            """,q.club());
        long overdue=db.number("""
            SELECT COUNT(*) FROM trd_order WHERE club_id=? AND paid_attempt_no IS NOT NULL
            AND paid_at<=? AND settled_status<>'SETTLED' AND order_status<>'REFUNDED'
            """,q.club(),now.minusDays(25));
        return new Candidates(snapshot,"CURRENT_SIGNALS_ONLY",now.toInstant(ZoneOffset.UTC),pending,overdue);
    }
}
