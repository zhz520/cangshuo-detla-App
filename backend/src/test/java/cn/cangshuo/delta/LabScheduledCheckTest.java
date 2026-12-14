package cn.cangshuo.delta;

import java.io.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.GZIPOutputStream;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import static org.junit.jupiter.api.Assertions.*;

@TestPropertySource(properties={"delta.lab-jobs.enabled=true","delta.jobs.enabled=false",
    "server.address=127.0.0.1","server.forward-headers-strategy=none"})
class LabScheduledCheckTest extends HttpSuite {
    @Autowired LabChecks jobs;
    @Autowired OrderTimeouts timeouts;
    private static final String PLAN="/merchant-api/v1/lab/flash-sales",LIST="/api/v1/lab/flash-sales";
    private String buy(long event) { return LIST+"/"+event+"/orders"; }
    private Map<String,Long> plan(long sku,long stock) {
        long now=db.jdbcTime().toInstant(ZoneOffset.UTC).toEpochMilli();
        return Map.of("skuId",sku,"capacity",stock,"opensEpochMs",now-10000,"closesEpochMs",now+600000,"saleCents",1234L);
    }
    private long available(long event) {
        return db.number("SELECT available FROM lab_flash_sale WHERE club_id=2 AND sale_id=?",event);
    }

    @Test void eligibleCheckoutOnlyAndSealedRelease() {
        var owner=login("3902785").merchant(2);
        var operator=login("5371692");
        var customer=login("4893512");
        var plan=plan(2101,1);
        call(operator.merchant(2),"POST",PLAN,plan,key(),40302);
        long event=post(owner,PLAN,plan).get("saleId").asLong();
        call(owner,"POST",PLAN,plan,key(),40907);
        jobs.sync();
        assertEquals("OPEN",db.one("SELECT phase FROM lab_flash_sale WHERE sale_id=?",event).get("phase"));
        assertTrue(get(customer,LIST).size()>0);
        assertTrue(get(login("7539264"),LIST).isEmpty());
        var path=buy(event);
        var body=Map.of("skuId",2101,"expectedCents",1234);
        call(customer.at(3),"POST",path,body,key(),40301);
        call(customer,"POST",path,Map.of("skuId",2101,"expectedCents",1234,"couponId",1),key(),40000);
        call(customer,"POST",path,Map.of("skuId",2101,"expectedCents",1233),key(),40907);
        db.update("UPDATE usr_account SET age_status='MINOR' WHERE user_id=107");
        try { call(customer,"POST",path,body,key(),40319); }
        finally { db.update("UPDATE usr_account SET age_status='ADULT_VERIFIED' WHERE user_id=107"); }
        db.update("UPDATE club_payment_sub_merchant SET ps_circuit_broken=1 WHERE club_id=2");
        try { call(customer,"POST",path,body,key(),40203); }
        finally { db.update("UPDATE club_payment_sub_merchant SET ps_circuit_broken=0 WHERE club_id=2"); }
        assertEquals(1,available(event));
        String idempotency=key();
        long oid=call(customer,"POST",path,body,idempotency,200).get("orderId").asLong();
        assertEquals(oid,call(customer,"POST",path,body,idempotency,200).get("orderId").asLong());
        assertEquals(0,available(event));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM trd_order WHERE order_id=? AND total_amount_cents=1990 AND pay_amount_cents=1234
              AND platform_fee_expected_cents=? AND vip_discount_cents=0 AND primary_player_profile_id IS NULL
              AND NOT EXISTS (SELECT 1 FROM coupon_claim WHERE order_id=?)
            """,oid,Money.fee(1234,600),oid));
        var pay=post(customer,"/api/v1/pay/prepay",Map.of("orderId",oid));
        assertEquals(1234,pay.get("amountCents").asLong());
        String attempt=pay.get("paymentAttemptId").asText();
        db.update("UPDATE trd_order SET created_at=UTC_TIMESTAMP(3)-INTERVAL 16 MINUTE WHERE order_id=?",oid);
        timeouts.cancelDue(2);
        jobs.reconcile();
        assertEquals(0,available(event));
        post(customer,"/api/v1/local/pay/"+attempt+"/confirm",Map.of("state","CLOSED_UNPAID","amountCents",1234));
        timeouts.cancelDue(2);
        jobs.reconcile();
        jobs.reconcile();
        assertEquals(1,available(event));
        call(customer,"POST",path,body,key(),40907);
        post(operator,"/api/v1/lab/flash-sales/"+event+"/orders",body);
        assertEquals(0,available(event));
        assertEquals(1,db.number("SELECT COUNT(*) FROM lab_flash_release WHERE club_id=2 AND order_id=?",oid));
    }

    @Test void lastUnitRaceAndUnknownPaymentNeverReturns() throws Exception {
        var c1=login("4893512");
        var c2=login("5371692");
        long event=post(login("3902785").merchant(2),PLAN,plan(2102,1)).get("saleId").asLong();
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var start=new CountDownLatch(1);
            var results=new ArrayList<Future<Integer>>();
            for(var user:List.of(c1,c2)) results.add(pool.submit(()->{
                var req=request(user,buy(event)).header("Idempotency-Key",key()).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(Map.of("skuId",2102,"expectedCents",1234)))).build();
                start.await();
                return json.readTree(http.send(req,HttpResponse.BodyHandlers.ofString()).body()).get("code").asInt();
            }));
            start.countDown();
            assertEquals(Set.of(200,40907),Set.of(results.get(0).get(),results.get(1).get()));
        }
        var hold=db.one("SELECT buyer_id,order_id FROM lab_flash_hold WHERE club_id=2 AND sale_id=?",event);
        long oid=Db.num(hold,"order_id");
        post(Db.num(hold,"buyer_id")==107?c1:c2,"/api/v1/pay/prepay",Map.of("orderId",oid));
        db.update("UPDATE fin_action SET state='UNKNOWN' WHERE club_id=2 AND order_id=?",oid);
        db.update("UPDATE trd_order SET order_status='CANCELLED' WHERE club_id=2 AND order_id=?",oid);
        jobs.reconcile();
        assertEquals(0,available(event));
        assertEquals(0,db.number("SELECT COUNT(*) FROM lab_flash_release WHERE club_id=2 AND order_id=?",oid));
        db.update("UPDATE lab_flash_sale SET available=1 WHERE club_id=2 AND sale_id=?",event);
        jobs.reconcile();
        assertEquals("BLOCKED",db.one("SELECT stock_check FROM lab_flash_sale WHERE sale_id=?",event).get("stock_check"));
    }

    @Test void closedBoundaryCannotBeReopenedByLateTick() {
        long event=post(login("3902785").merchant(2),PLAN,plan(2103,2)).get("saleId").asLong();
        db.update("UPDATE lab_flash_sale SET closes_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND sale_id=?",event);
        call(login("4893512"),"POST",buy(event),Map.of("skuId",2103,"expectedCents",1234),key(),40907);
        jobs.sync();
        assertEquals("ENDED",db.one("SELECT phase FROM lab_flash_sale WHERE sale_id=?",event).get("phase"));
        assertEquals(2,available(event));
    }

    @Test void priorShanghaiDayOnlyAndNoTranscriptOrFalseAiClaim() throws Exception {
        long conversation=Db.id();
        db.update("INSERT INTO chat_conversation(club_id,conversation_id,subject) VALUES(2,?,'test')",conversation);
        db.update("INSERT INTO chat_participant(club_id,conversation_id,user_id) VALUES(2,?,107)",conversation);
        var first=db.jdbcTime().plusHours(8).toLocalDate().minusDays(1).atStartOfDay().minusHours(8);
        var times=List.of(first.minusSeconds(1),first,first.plusHours(1),first.plusDays(1));
        for(int i=0;i<times.size();i++) db.update("""
            INSERT INTO chat_message(club_id,conversation_id,message_id,sender_id,client_message_id,body,sent_at)
            VALUES(2,?,?,107,?,?,?)
            """,conversation,i+1,key(),i==2?"[消息已清除]":"SYNTHETIC 禁止私-单、外挂、下注、洗钱、色情、暴力人身威胁、未成年、非法交易",times.get(i));
        jobs.screen();
        jobs.screen();
        var row=db.one("SELECT * FROM lab_chat_screen WHERE club_id=2");
        assertEquals(1,Db.num(row,"sampled"));
        assertEquals("NOT_VERIFIABLE",row.get("ai_state"));
        assertEquals("REVIEW_PENDING",row.get("alert_state"));
        assertFalse(row.toString().contains("SYNTHETIC"));
        var counts=json.readTree(row.get("risk_counts").toString());
        assertEquals(8,counts.size());
        counts.forEach(v->assertEquals(1,v.asInt()));
        assertEquals(0,db.number("SELECT sampled FROM lab_chat_screen WHERE club_id=3"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM lab_chat_screen WHERE club_id=2"));
    }

    @Test void previewNeverDeletesSharedReferencedOrRetainedMedia() {
        long first=81000001;
        for(int i=0;i<6;i++) {
            byte[] fixture=("lab-asset-"+(i==1?0:i)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            db.update("""
                INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count,created_at)
                VALUES(2,?,107,?,'image/png',?,SHA2(?,256),?,UTC_TIMESTAMP(3)-INTERVAL 91 DAY)
                """,first+i,i==2?"EVIDENCE":"STORE",fixture,fixture,fixture.length);
        }
        db.update("INSERT INTO product_photo(club_id,product_id,media_id) VALUES(2,211,?)",first+3);
        db.update("""
            INSERT INTO api_idempotency(club_id,user_id,operation,request_key,request_hash,result_json)
            VALUES(2,107,'media',?,UNHEX(SHA2('fixture',256)),JSON_OBJECT('mediaId',?))
            """,key(),first+4);
        jobs.storage();
        jobs.storage();
        assertEquals(1,db.number("SELECT candidate_count FROM lab_media_plan WHERE club_id=2"));
        assertEquals(6,db.number("SELECT COUNT(*) FROM media_file WHERE club_id=2 AND media_id BETWEEN ? AND ?",first,first+5));
        assertEquals("NOT_VERIFIABLE",db.one("SELECT result FROM lab_backup_check").get("result"));
    }

    @Test void encryptedReadbackBindsSlotsAndAuthenticatesBeforeHash(@TempDir Path temp) throws Exception {
        var key=KeyGenerator.getInstance("AES").generateKey();
        var last=LocalDateTime.of(2026,2,10,20,0);
        var source=new LabBackupReadback.Source() {
            public SecretKey key() { return key; }
            Path file(LocalDateTime slot) { return temp.resolve(slot.toEpochSecond(ZoneOffset.UTC)+".fixture"); }
            public InputStream sealed(LocalDateTime slot) throws IOException { return Files.newInputStream(file(slot)); }
        };
        for(int i=0;i<24;i++) {
            var slot=last.minusHours(i);
            byte[] example=("test-only:"+i).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            var data=new ByteArrayOutputStream();
            data.write(MessageDigest.getInstance("SHA-256").digest(example));
            try(var gzip=new GZIPOutputStream(data)) { gzip.write(example); }
            var encrypt=Cipher.getInstance("AES/GCM/NoPadding");
            encrypt.init(Cipher.ENCRYPT_MODE,key);
            encrypt.updateAAD(LabBackupReadback.header(slot));
            try(var out=Files.newOutputStream(source.file(slot),StandardOpenOption.CREATE_NEW)) {
                out.write(encrypt.getIV()); out.write(encrypt.doFinal(data.toByteArray()));
            }
        }
        assertEquals(new LabBackupReadback.Result(24,"LAB_READBACK_OK"),LabBackupReadback.check(source,last));
        byte[] tampered=Files.readAllBytes(source.file(last));
        Files.write(source.file(last.minusHours(1)),tampered);
        tampered[20]^=1;
        Files.write(source.file(last),tampered);
        assertEquals(new LabBackupReadback.Result(22,"INCOMPLETE"),LabBackupReadback.check(source,last));
    }
}
