package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static org.junit.jupiter.api.Assertions.*;

class OwnerOrderStopTest extends HttpSuite {
    private static final String KEY=sha(key());
    private static final String WRITER=PlatformAdminFixture.secret();
    private static final String ORDER="/api/v1/orders";
    private static final String TICKET="/merchant-api/v1/web/closure-ticket";
    private static final String RUNOFF="/ops/lifecycle/clubs/2/runoff";
    private static final Map<String,Integer> ITEM=Map.of("skuId",2103,"quantity",1);
    private static final String CLONE_ORDER="""
        INSERT INTO trd_order(order_id,club_id,order_no,customer_user_id,order_mode,is_urgent,product_id,sku_id,
            product_snapshot_json,total_amount_cents,pay_amount_cents,sub_mchid,platform_fee_rate_bps,platform_fee_expected_cents)
        SELECT ?,club_id,?,customer_user_id,order_mode,is_urgent,product_id,sku_id,product_snapshot_json,
            total_amount_cents,pay_amount_cents,sub_mchid,platform_fee_rate_bps,platform_fee_expected_cents
        FROM trd_order WHERE club_id=2 AND order_id=?
        """;

    @DynamicPropertySource static void gate(DynamicPropertyRegistry r) {
        r.add("delta.account-key",()->KEY);
        r.add("delta.lifecycle.owner-runoff-isolated-writes",()->false);
    }

    private String database(){return new PlatformAdminFixture(this).database();}
    private Connection writer() throws SQLException {
        return DriverManager.getConnection(LocalMysql.URL.replace("/delta_test?","/"+database()+"?"),"delta_runoff_writer",WRITER);
    }
    private void provision() throws Exception {
        assertTrue(db.isolated(false));
        try(var root=DriverManager.getConnection(LocalMysql.URL,"root",LocalMysql.PASSWORD)) {
            grantFixtureWriter(root,database());
        }
    }
    static String grantFixtureWriter(Connection root,String target) throws Exception {
        assertTrue(target.matches("delta_[a-f0-9]{32}_test"));
        assertEquals(URI.create(LocalMysql.URL.substring(5)).getPort(),URI.create(root.getMetaData().getURL().substring(5)).getPort());
        try(var create=root.prepareStatement("CREATE USER IF NOT EXISTS 'delta_runoff_writer'@'localhost' IDENTIFIED BY ? REQUIRE SSL");
            var grant=root.createStatement()) {
            create.setString(1,WRITER);create.execute();
            grant.execute("GRANT EXECUTE ON PROCEDURE "+target+".lc_owner_stop TO 'delta_runoff_writer'@'localhost'");
        }
        return WRITER;
    }
    private JsonNode merchant(User u,String method,String path,Object body,int code) throws Exception {
        var b=request(u,path).setHeader("X-Client-Type","MERCHANT_WEB").header("Origin",base());
        if(body!=null)b.header("Content-Type","application/json").header("Idempotency-Key",key());
        var r=http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():
            HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(),HttpResponse.BodyHandlers.ofString());
        var parsed=json.readTree(r.body());
        assertEquals(code,parsed.path("code").asInt());
        assertEquals(code==200?200:code/100,r.statusCode());
        return parsed.path("data");
    }
    private record Consent(long ticket,User owner,PlatformAdminFixture.Account admin) {}
    private Consent consent() throws Exception {
        assertEquals(1,db.update("""
            UPDATE club_staff SET is_super_manager=1 WHERE club_id=2 AND staff_id=201 AND user_id=102
                AND staff_status='ACTIVE' AND is_super_manager=0
            """));
        var platform=new PlatformAdminFixture(this);
        var admin=platform.accredit(platform.first());
        var before=platform.api(admin.token(),RUNOFF,null,null,200);
        platform.api(admin.token(),RUNOFF,Map.of("action","START","revision",before.required("revision").asText(),
            "reason","隔离停单验证","currentPassword",admin.password()),key(),200);
        var result=merchant(GUEST.merchant(0),"POST","/merchant-api/v1/auth/password-login",
            Map.of("shortId","3902785","password",LocalMysql.PASSWORD),200);
        var owner=new User(result.required("token").asText(),2,"MERCHANT_MODE");
        return new Consent(accept(owner),owner,admin);
    }
    private long accept(User owner) throws Exception {
        var pending=merchant(owner,"GET",TICKET,null,200);
        var receipt=merchant(owner,"POST",TICKET+"/decision",Map.of("action","ACCEPT","stopNewOrders",true,
            "revision",pending.required("revision").asText(),"currentPassword",LocalMysql.PASSWORD),200);
        assertEquals("PENDING_VERIFIED_OWNER",receipt.required("status").asText());
        return receipt.required("ticketId").asLong();
    }
    private String run(long club,long ticket,String accountKey) throws Exception {
        String port=Integer.toString(URI.create(LocalMysql.URL.substring(5)).getPort());
        String[] args={OfflineOwnerOrderStop.COMMAND,"test",database(),port,Long.toString(club),Long.toString(ticket)};
        byte[] stdin=json.writeValueAsBytes(Map.of("writerPassword",WRITER,"accountKey",accountKey));
        try(var buffer=new ByteArrayOutputStream(); var out=new PrintStream(buffer,false,StandardCharsets.UTF_8)) {
            int code=OfflineOwnerOrderStop.run(args,new ByteArrayInputStream(stdin),out);
            String result=buffer.toString(StandardCharsets.UTF_8).strip().replaceFirst("^OWNER_ORDER_STOP ","");
            assertEquals(OfflineOwnerOrderStop.Outcome.valueOf(result).code,code);
            return result;
        } finally {Arrays.fill(stdin,(byte)0);}
    }
    private void notStopped() {
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_lc_owner_order_stop"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_close_request"));
    }

    @Test @DirtiesContext void verifiedOwnerPauseIsAtomicAndDoesNotStopExistingOrderPayment() throws Exception {
        provision();
        var buyer=login("4893512");
        long existing=post(buyer,ORDER,ITEM).required("orderId").asLong();
        var c=consent();
        post(buyer,ORDER+"/quote",ITEM);
        notStopped();
        var gate=new CountDownLatch(1);
        long inFlightId=Db.id();
        try(var threads=Executors.newVirtualThreadPerTaskExecutor();
            var inFlight=DriverManager.getConnection(LocalMysql.URL.replace("/delta_test?","/"+database()+"?"),"root",LocalMysql.PASSWORD)) {
            inFlight.setAutoCommit(false);
            try(var insert=inFlight.prepareStatement(CLONE_ORDER)) {
                insert.setLong(1,inFlightId);insert.setString(2,"FLIGHT"+inFlightId);insert.setLong(3,existing);
                assertEquals(1,insert.executeUpdate());
            }
            var a=threads.submit(()->{gate.await();return run(2,c.ticket(),KEY);});
            var b=threads.submit(()->{gate.await();return run(2,c.ticket(),KEY);});
            gate.countDown();
            boolean waiting=false;
            for(int i=0;i<60 && !waiting;i++) {
                waiting=db.number("""
                    SELECT COUNT(*) FROM performance_schema.data_lock_waits w
                    JOIN performance_schema.data_locks l ON l.ENGINE=w.ENGINE AND l.ENGINE_LOCK_ID=w.REQUESTING_ENGINE_LOCK_ID
                    JOIN performance_schema.threads t ON t.THREAD_ID=w.REQUESTING_THREAD_ID
                    WHERE t.PROCESSLIST_USER='delta_runoff_writer' AND l.OBJECT_SCHEMA=DATABASE() AND l.OBJECT_NAME='club_tenant'
                    """)>0;
                if(!waiting)Thread.sleep(100);
            }
            assertTrue(waiting,"writer must serialize behind the in-flight order's tenant lock");
            inFlight.commit();
            var results=new ArrayList<>(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS)));
            results.sort(String::compareTo);
            assertEquals(List.of("ALREADY_PAUSED","PAUSED"),results);
        }
        assertEquals("ALREADY_PAUSED",run(2,c.ticket(),KEY));
        assertEquals(1,db.number("SELECT COUNT(*) FROM trd_order WHERE club_id=2 AND order_id=?",inFlightId));
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_lc_owner_order_stop WHERE club_id=2 AND ticket_id=?",c.ticket()));
        assertEquals("NEW_ORDERS_PAUSED",merchant(c.owner(),"GET",TICKET,null,200).required("status").asText());
        call(buyer,"POST",ORDER+"/quote",ITEM,key(),40906);
        call(buyer,"POST",ORDER,ITEM,key(),40906);
        // Bypass only the HTTP quote in this isolated test, to assert the authoritative DB stop.
        var rejected=assertThrows(DataAccessException.class,()->db.update(CLONE_ORDER,Db.id(),"STOPTEST"+existing,existing));
        assertTrue(rejected.getMostSpecificCause().getMessage().contains("store has paused new orders"));
        var attempt=post(buyer,"/api/v1/pay/prepay",Map.of("orderId",existing)).required("paymentAttemptId").asText();
        assertFalse(attempt.isBlank());
        var platform=new PlatformAdminFixture(this);
        var held=platform.api(c.admin().token(),RUNOFF,null,null,200);
        assertTrue(held.required("newOrdersPaused").asBoolean());
        assertFalse(held.required("effectiveWrites").asBoolean());
        platform.api(c.admin().token(),RUNOFF,Map.of("action","CHECK","revision",held.required("revision").asText(),
            "currentPassword",c.admin().password()),key(),50300);
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_close_request"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_lc_runoff"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM club_fee_rebate_ledger WHERE biz_type='CLOSE_EXPIRE'"));
        assertEquals("ACTIVE",db.one("SELECT club_status FROM club_tenant WHERE club_id=2").get("club_status"));
        var ownership=assertThrows(DataAccessException.class,()->db.update("""
            UPDATE club_tenant SET owner_user_id=104,lifecycle_revision=lifecycle_revision+1 WHERE club_id=2
            """));
        assertTrue(ownership.getMostSpecificCause().getMessage().contains("paused shop requires separate owner resolution"));
        assertEquals(102,db.number("SELECT owner_user_id FROM club_tenant WHERE club_id=2"));
    }

    @Test @DirtiesContext void deniesWrongProofTenantTicketAndRevocation() throws Exception {
        provision();
        var c=consent();
        var other=merchant(GUEST.merchant(0),"POST","/merchant-api/v1/auth/password-login",
            Map.of("shortId","5371692","password",LocalMysql.PASSWORD),200);
        merchant(new User(other.required("token").asText(),2,"MERCHANT_MODE"),"GET",TICKET,null,40302);
        assertEquals("DENIED",run(2,c.ticket(),sha(key())));
        assertEquals("INVALID",run(1,c.ticket(),KEY));
        assertEquals("DENIED",run(3,c.ticket(),KEY));
        assertEquals("DENIED",run(2,c.ticket()+1,KEY));
        assertThrows(DataAccessException.class,()->db.update("CALL lc_owner_stop(2,?,TRUE,?)",c.ticket(),new byte[32]));
        assertThrows(DataAccessException.class,()->db.update("INSERT INTO plat_lc_owner_order_stop(club_id,ticket_id) VALUES(2,?)",c.ticket()));
        try(var conn=writer(); var stmt=conn.createStatement()) {
            assertThrows(SQLException.class,()->stmt.executeQuery("SELECT * FROM usr_account"));
            assertThrows(SQLException.class,()->stmt.executeUpdate("UPDATE club_tenant SET club_status='CLOSED' WHERE club_id=2"));
            stmt.execute("SET time_zone='+00:00'");
            conn.setAutoCommit(false);
            stmt.execute("SET timestamp=UNIX_TIMESTAMP()+3600");
            try(var read=conn.prepareStatement("CALL lc_owner_stop(2,?,FALSE,NULL)")) {
                read.setLong(1,c.ticket());
                try(var meta=read.executeQuery()) {
                    assertTrue(meta.next());
                    assertEquals("VERIFY",meta.getString("result"));
                    assertThrows(SQLException.class,()->meta.getBytes("receipt_mac"));
                }
            }
            try(var write=conn.prepareStatement("CALL lc_owner_stop(2,?,TRUE,?)")) {
                write.setLong(1,c.ticket());
                write.setBytes(2,new byte[32]);
                assertEquals("45000",assertThrows(SQLException.class,write::execute).getSQLState());
            }
            conn.rollback();
        }
        assertEquals(1,db.update("UPDATE club_staff SET is_super_manager=0 WHERE club_id=2 AND staff_id=201"));
        assertEquals("DENIED",run(2,c.ticket(),KEY));
        assertEquals(1,db.update("UPDATE club_staff SET is_super_manager=1 WHERE club_id=2 AND staff_id=201"));
        assertEquals(1,db.update("""
            UPDATE usr_login_session s JOIN plat_lc_owner_response r USING(session_id)
            SET s.revoked_at=UTC_TIMESTAMP(3) WHERE r.club_id=2 AND r.ticket_id=?
            """,c.ticket()));
        assertEquals("DENIED",run(2,c.ticket(),KEY));
        notStopped();
        post(login("4893512"),ORDER+"/quote",ITEM);
    }

    @Test @DirtiesContext void expiredConsentCanBeReplacedAndCannotAuthorizeOrdersPause() throws Exception {
        provision();
        var c=consent();
        var platform=new PlatformAdminFixture(this);
        var before=platform.api(c.admin().token(),RUNOFF,null,null,200);
        assertTrue(before.required("platformPending").asBoolean());
        Thread.sleep(61_500L);
        assertEquals("DENIED",run(2,c.ticket(),KEY));
        notStopped();
        assertEquals("EXPIRED",merchant(c.owner(),"GET",TICKET,null,200).required("status").asText());
        var expired=platform.api(c.admin().token(),RUNOFF,null,null,200);
        assertTrue(expired.required("ticketExpired").asBoolean());
        assertFalse(expired.required("platformPending").asBoolean());
        assertFalse(expired.required("ownerRecorded").asBoolean());
        platform.api(c.admin().token(),RUNOFF,Map.of("action","START","revision",before.required("revision").asText(),
            "reason","重新核对旧工单","currentPassword",c.admin().password()),key(),40907);
        var renew=Map.of("action","START","revision",expired.required("revision").asText(),
            "reason","重新核对旧工单","currentPassword",c.admin().password());
        platform.api(c.admin().token(),RUNOFF,renew,key(),200);
        platform.api(c.admin().token(),RUNOFF,renew,key(),40907);
        long replacement=accept(c.owner());
        assertTrue(replacement>c.ticket());
        assertEquals("DENIED",run(2,c.ticket(),KEY));
        assertEquals("PAUSED",run(2,replacement,KEY));
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_lc_owner_order_stop WHERE club_id=2 AND ticket_id=?",replacement));
        assertEquals("NEW_ORDERS_PAUSED",merchant(c.owner(),"GET",TICKET,null,200).required("status").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_close_request"));
    }
}
