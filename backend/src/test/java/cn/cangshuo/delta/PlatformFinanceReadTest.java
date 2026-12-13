package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.*;
import java.io.*;
import java.net.Socket;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.PlatformFinanceRead.*;

class PlatformFinanceReadTest extends HttpSuite {
    static final KeyPair KEYS=keypair();
    private static KeyPair keypair() {
        try {
            var gen=KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch(GeneralSecurityException e) {throw new IllegalStateException(e);}
    }
    @DynamicPropertySource static void financeSettings(DynamicPropertyRegistry r) {
        r.add("delta.platform-read.enabled",()->"true");
        r.add("delta.platform-read.public-key",()->Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded()));
        r.add("server.address",()->"127.0.0.1");
        r.add("server.forward-headers-strategy",()->"none");
    }

    record Reader(long id,String token) {}
    private Reader admit(String operation) throws Exception {
        long id=Db.id();
        String subject=key();
        Instant now=Instant.now();
        var claims=new JWTClaimsSet.Builder().issuer("delta-platform-local").audience("delta-finance-read")
            .subject(subject).jwtID(key()).issueTime(Date.from(now)).notBeforeTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(180))).build();
        var token=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(new JOSEObjectType("PLATFORM_ADMIN_TOKEN")).build(),claims);
        token.sign(new RSASSASigner(KEYS.getPrivate()));
        String raw=token.serialize();
        db.update("INSERT INTO plat_finance_reader(reader_id,subject_hash) VALUES(?,UNHEX(SHA2(?,256)))",id,subject);
        db.update("""
            INSERT INTO plat_finance_session(session_hash,reader_id,expires_at)
            VALUES(UNHEX(SHA2(?,256)),?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,raw,id);
        db.update("""
            INSERT INTO plat_finance_scope(reader_id,club_id,operation,expires_at)
            VALUES(?,2,?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,id,operation);
        return new Reader(id,raw);
    }
    private JsonNode read(String raw,long club,String path,int code) throws Exception {
        var b=HttpRequest.newBuilder(URI.create(base()+path))
            .header("X-Club-Id",Long.toString(club)).header("X-Client-Type","PLATFORM_WEB");
        if(raw!=null)b.header("Authorization","Bearer "+raw);
        var response=http.send(b.GET().build(),HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        var body=json.readTree(response.body());
        assertEquals(code==200?200:code/100,response.statusCode(),path);
        assertEquals(code,body.path("code").asInt(),path);
        assertTrue(response.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        return body.path("data");
    }
    private String path(String route,int club,LocalDate day) {
        return route+"?clubId="+club+"&day="+day;
    }

    @Test void noControllerWhenDisabledOrInProduction() {
        var context=new ApplicationContextRunner().withUserConfiguration(PlatformFinanceRead.class);
        context.withPropertyValues("spring.profiles.active=local").run(c->{
            assertNull(c.getStartupFailure());
            assertTrue(c.getBeansOfType(PlatformFinanceRead.class).isEmpty());
        });
        context.withPropertyValues("spring.profiles.active=local,prod","delta.platform-read.enabled=true").run(c->{
            assertNull(c.getStartupFailure());
            assertTrue(c.getBeansOfType(PlatformFinanceRead.class).isEmpty());
        });
    }

    @Test void forwardingMustBeExplicitlyDisabled() {
        var server=new ServerProperties();
        String key=Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded());
        assertThrows(IllegalStateException.class,()->new PlatformFinanceRead(db,key,"127.0.0.1",server));
        for(var strategy:ServerProperties.ForwardHeadersStrategy.values()) {
            if(strategy==ServerProperties.ForwardHeadersStrategy.NONE) continue;
            server.setForwardHeadersStrategy(strategy);
            assertThrows(IllegalStateException.class,()->new PlatformFinanceRead(db,key,"127.0.0.1",server));
        }
    }

    // The connection is always to this isolated server. Only the HTTP headers vary.
    private int directStatus(Reader reader,String host,String extra) throws IOException {
        try(var socket=new Socket("127.0.0.1",port)) {
            socket.setSoTimeout(5000);
            String request="GET "+path(REPORT,2,FinanceReports.yesterday())+" HTTP/1.1\r\nHost: "+host+
                "\r\nConnection: close\r\nX-Club-Id: 2\r\nX-Client-Type: PLATFORM_WEB\r\nAuthorization: Bearer "+
                reader.token()+"\r\n"+extra+"\r\n";
            socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            var reply=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.US_ASCII));
            return Integer.parseInt(reply.readLine().split(" ")[1]);
        }
    }

    @Test void onlyNumericDirectLoopbackWithActualOrOmittedPort() throws Exception {
        var r=admit("REPORT");
        String local="127.0.0.1";
        assertEquals(200,directStatus(r,local,""));
        assertEquals(200,directStatus(r,local+":"+port,""));
        for(String host:List.of("localhost","[::1]","127.0.0.2","127.0.0.1:"+(port==80?81:80),"other.invalid"))
            assertEquals(403,directStatus(r,host,""),host);
        for(String alias:List.of("Forwarded","X-Forwarded-For","X-Real-IP","X-Forwarded-Host",
                "X-Forwarded-Port","X-Forwarded-Proto","Via","True-Client-IP","X-Original-Host"))
            assertEquals(403,directStatus(r,local,alias+": 127.0.0.1\r\n"),alias);
        assertEquals(2,db.number("SELECT COUNT(*) FROM plat_finance_read_audit WHERE reader_id=?",r.id()));
    }

    @Test void separateIdentityPerTenantAndOperationExpiresAndRevokes() throws Exception {
        Reader r=admit("REPORT");
        LocalDate day=FinanceReports.yesterday().minusDays(14);
        String query=path(REPORT,2,day);
        read(null,2,query,40100);
        read(login("3902785").token(),2,query,40100);
        read(r.token(),2,path(EXCEPTIONS,2,day),40302);
        read(r.token(),3,path(REPORT,3,day),40302);
        read(r.token(),3,query,40301);
        read(r.token(),2,query+"&clubId=2",40000);
        read(r.token(),2,path(REPORT,2,FinanceReports.yesterday().plusDays(1)),40000);
        read(r.token(),2,query,200);
        db.update("UPDATE plat_finance_scope SET revoked_at=UTC_TIMESTAMP(3) WHERE reader_id=?",r.id());
        read(r.token(),2,query,40302);
        db.update("UPDATE plat_finance_session SET revoked_at=UTC_TIMESTAMP(3) WHERE reader_id=?",r.id());
        read(r.token(),2,query,40100);
        var expired=admit("REPORT");
        db.update("UPDATE plat_finance_session SET expires_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND WHERE reader_id=?",expired.id());
        read(expired.token(),2,query,40302);
        var dormant=admit("REPORT");
        db.update("UPDATE plat_finance_reader SET revoked_at=UTC_TIMESTAMP(3) WHERE reader_id=?",dormant.id());
        read(dormant.token(),2,query,40100);
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_finance_read_audit WHERE reader_id=? AND outcome='ALLOWED'",r.id()));
        assertEquals(3,db.number("SELECT COUNT(*) FROM plat_finance_read_audit WHERE reader_id=? AND outcome='DENIED' AND club_id IS NULL",r.id()));
        assertThrows(DataAccessException.class,()->db.update("UPDATE plat_finance_read_audit SET recorded_at=UTC_TIMESTAMP(3) WHERE reader_id=?",r.id()));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM plat_finance_read_audit WHERE reader_id=?",r.id()));
    }

    @Test void snapshotNeverConvertsMissingOrUnverifiedChannelDataToPass() throws Exception {
        var r=admit("REPORT");
        var day=FinanceReports.yesterday().minusDays(8);
        String query=path(REPORT,2,day);
        db.update("INSERT INTO club_finance_check VALUES(3,?,1,'FAIL',99,'PRIVATE_REASON',UTC_TIMESTAMP(3))",day);
        var missing=read(r.token(),2,query,200);
        assertEquals(0,missing.path("recordedChecks").asInt(-1));
        assertEquals(9,missing.path("checks").size());
        for(var signal:missing.path("checks")) {
            assertEquals("NOT_VERIFIABLE",signal.path("result").asText());
            assertTrue(signal.path("anomalies").isNull());
        }
        for(int n=1;n<=9;n++) {
            db.update("INSERT INTO club_finance_check VALUES(2,?,?,'PASS',0,'PRIVATE_REASON',UTC_TIMESTAMP(3))",day,n);
            if(n==8)assertEquals("SNAPSHOT_MISSING",read(r.token(),2,query,200).at("/checks/8/code").asText());
        }
        var nine=read(r.token(),2,query,200);
        assertEquals("NOT_VERIFIABLE",nine.path("result").asText());
        assertEquals("NOT_VERIFIABLE",nine.at("/checks/0/result").asText());
        assertEquals("PASS",nine.at("/checks/1/result").asText());
        assertFalse(nine.toString().contains("PRIVATE_REASON"));
        db.update("UPDATE club_finance_check SET result='FAIL',anomaly_count=2 WHERE club_id=2 AND business_day=? AND check_no=4",day);
        var exceptions=admit("EXCEPTIONS");
        var report=read(exceptions.token(),2,path(EXCEPTIONS,2,day),200);
        assertEquals("CURRENT_SIGNALS_ONLY",report.path("scope").asText());
        assertEquals("FAIL",report.at("/snapshot/result").asText());
        assertEquals(2,report.at("/snapshot/checks").size());
        assertEquals(2,report.at("/snapshot/checks/1/anomalies").asLong());
        assertEquals(9,db.number("SELECT COUNT(*) FROM club_finance_check WHERE business_day=? AND club_id=2",day));
        assertEquals(0,db.number("SELECT COUNT(*) FROM club_daily_report WHERE business_day=? AND club_id=2",day));
    }

    // This deliberate contract violation must not leak into unrelated snapshot checks.
    @DirtiesContext(methodMode=DirtiesContext.MethodMode.AFTER_METHOD)
    @Test void pendingAndAgingAreCurrentSignalsNotCasesOrPostings() throws Exception {
        var r=admit("EXCEPTIONS");
        long oid=Db.id(), aid=Db.id();
        db.update("""
            INSERT INTO trd_order(order_id,club_id,order_no,customer_user_id,order_mode,product_id,sku_id,
              product_snapshot_json,total_amount_cents,pay_amount_cents,sub_mchid,platform_fee_rate_bps,created_at)
            VALUES(?,2,?,107,'SELF_DISPATCH',211,2101,JSON_OBJECT(),10000,10000,'LOCAL-2',600,UTC_TIMESTAMP(3)-INTERVAL 30 DAY)
            """,oid,"O"+oid);
        db.update("""
            INSERT INTO fin_action(action_id,club_id,order_id,kind,biz_no,channel,config_version,receiver_ref,cfg_verified,
              amount_cents,request_digest,state)
            VALUES(?,2,?,'PAY',?,'WECHAT_ISV_PS',1,'LOCAL-2',1,10000,UNHEX(SHA2('isolated',256)),'UNKNOWN')
            """,aid,oid,"P"+oid);
        var day=FinanceReports.yesterday().minusDays(21);
        var query=path(EXCEPTIONS,2,day);
        var current=read(r.token(),2,query,200);
        assertEquals(1,current.path("pendingActions").asLong());
        assertEquals(0,current.path("unsettled25Days").asLong(-1));
        assertEquals("UNKNOWN",db.one("SELECT state FROM fin_action WHERE action_id=?",aid).get("state"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_posting WHERE action_id=?",aid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM payment_attempt WHERE action_id=?",aid));

        // A saved all-green snapshot cannot mask the actual missing contract.
        for(int n=1;n<=9;n++) db.update("""
            INSERT INTO club_finance_check VALUES(2,?,?,'PASS',0,'PRIVATE_REASON',UTC_TIMESTAMP(3))
            """,day,n);
        var snapshot=read(r.token(),2,query,200).path("snapshot");
        assertEquals("FAIL",snapshot.path("result").asText());
        assertEquals("NOT_VERIFIABLE",snapshot.at("/checks/0/result").asText());
        assertEquals(6,snapshot.at("/checks/1/checkNo").asInt());
        assertEquals("FAIL",snapshot.at("/checks/1/result").asText());
        assertEquals(1,snapshot.at("/checks/1/anomalies").asLong());
    }
}
