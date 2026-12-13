package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static cn.cangshuo.delta.WeChatAppJournal.*;
import static cn.cangshuo.delta.WeChatAppPayments.Attempt;
import static cn.cangshuo.delta.WeChatPartnerFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/** Uses the local HTTP buyer flow to create the real order + pending attempt.
 * Only wx_app_* may move after that point, no local confirmation endpoint. */
class WeChatAppJournalTest extends HttpSuite {
    @Autowired PlatformTransactionManager manager;
    private Profile profile;
    private User buyer;
    private static final String REF="isolated-fixture";

    @BeforeEach void profile() {
        activate(SUB);
        buyer=login("4893512").at(2);
    }

    private void activate(String subMerchant) {
        db.update("UPDATE club_payment_sub_merchant SET sub_mchid=?,last_ps_check_at=UTC_TIMESTAMP(3) WHERE club_id=2",subMerchant);
        db.update("UPDATE pay_config_version SET state='RETIRED' WHERE club_id=2 AND state='ACTIVE'");
        long version=db.number("SELECT MAX(config_version)+1 FROM pay_config_version WHERE club_id=2");
        db.update("""
            INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,credential_ref,
                operator_id,reviewer_id,evidence_ref,state,is_verified)
            VALUES(2,'WECHAT_ISV_PS',?,?,?,?,102,104,'test-only','ACTIVE',1)
            """,version,subMerchant,APP,REF);
        profile=new Profile(2,version,SP,REF);
    }

    private WeChatAppJournal journal(Profile binding,WeChatV3.Transport transport) {
        var client=new WeChatAppPayments(wire(transport,Clock.systemUTC()),APP,NOTIFY);
        return new WeChatAppJournal(db,binding,client,manager);
    }

    private Attempt prepare(WeChatAppJournal journal) {
        long order=post(buyer,"/api/v1/orders",Map.of("skuId",2101,"quantity",1)).path("orderId").asLong();
        var start=post(buyer,"/api/v1/pay/prepay",Map.of("orderId",order));
        assertTrue(start.path("localConfirmation").asBoolean());
        long action=db.number("SELECT action_id FROM payment_attempt WHERE club_id=2 AND order_id=?",order);
        Attempt attempt=journal.prepare(action);
        assertEquals(order,attempt.orderId());
        assertEquals(1990,attempt.amountCents());
        assertEquals(attempt,journal.prepare(action));
        return attempt;
    }

    private ObjectNode paid(Attempt a,String transaction) {
        var result=json.createObjectNode().put("sp_appid",APP).put("sp_mchid",SP).put("sub_mchid",SUB)
            .put("out_trade_no",a.attemptNo()).put("attach",a.binding()).put("trade_type","APP")
            .put("trade_state","SUCCESS").put("transaction_id",transaction)
            .put("success_time",Instant.ofEpochSecond(a.expiresAt()-899).toString());
        result.putObject("amount").put("total",1990).put("currency","CNY").put("payer_total",1990).put("payer_currency","CNY");
        return result;
    }

    private static WireReply event(ObjectNode body,String id) throws Exception {
        return notice(body,"transaction",true,id,Instant.now().getEpochSecond());
    }

    private WeChatV3.Response response(ObjectNode body) {
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        try {
            var signed=sign(200,json.writeValueAsBytes(body),Instant.now().getEpochSecond());
            return new WeChatV3.Response(200,signed.signed(),signed.body());
        } catch(Exception ex) { throw new AssertionError(ex); }
    }

    private void unchanged(Attempt a) {
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM trd_order o JOIN payment_attempt p USING(club_id,order_id)
            JOIN fin_action f USING(club_id,order_id,action_id)
            WHERE o.club_id=2 AND o.order_id=? AND o.order_status='WAIT_PAY' AND o.channel_trade_no=''
              AND p.state='PENDING_CONFIRM' AND f.state='READY' AND f.channel_no IS NULL AND p.occupied=1
            """,a.orderId()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_posting WHERE club_id=2 AND action_id=?",a.actionId()));
        assertFalse(get(buyer,"/api/v1/pay/attempts/"+a.attemptNo()).path("canRetryPay").asBoolean());
    }

    @Test void inFlightCallbackSupersedesPostAndPreservesSingleImmutableEvidence() throws Exception {
        var sent=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var count=new AtomicInteger();
        var journal=journal(profile,request->{
            count.incrementAndGet();
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals("POST",request.method());
            sent.countDown();
            assertTrue(release.await(8,TimeUnit.SECONDS));
            return response(json.createObjectNode().put("prepay_id","wx"+key()));
        });
        var a=prepare(journal);
        var event=event(paid(a,"42000011111"),key());
        try(var workers=Executors.newVirtualThreadPerTaskExecutor()) {
            var first=workers.submit(()->journal.advance(a.actionId()));
            try {
                assertTrue(sent.await(5,TimeUnit.SECONDS));
                assertEquals(Stage.SENDING,journal.advance(a.actionId()).stage());
                var dup=workers.submit(()->journal.notice(event.signed(),event.body()));
                assertEquals(Stage.PAID_EVIDENCE,journal.notice(event.signed(),event.body()));
                assertEquals(Stage.PAID_EVIDENCE,dup.get(5,TimeUnit.SECONDS));
            } finally { release.countDown(); }
            var last=first.get();
            assertNull(last.launch());
            assertEquals(Stage.PAID_EVIDENCE,last.stage());
        }
        assertEquals(1,count.get());
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_receipt WHERE club_id=2 AND action_id=?",a.actionId()));
        assertThrows(DataAccessException.class,()->db.update(
            "UPDATE wx_app_attempt SET buyer_id=1 WHERE club_id=2 AND action_id=?",a.actionId()));
        assertThrows(DataAccessException.class,()->db.update(
            "DELETE FROM wx_app_receipt WHERE club_id=2 AND action_id=?",a.actionId()));
        assertThrows(DataAccessException.class,()->db.update(
            "UPDATE wx_app_dispatch SET revision=revision+1,state='READY' WHERE club_id=2 AND action_id=?",a.actionId()));
        unchanged(a);
    }

    @Test void interruptedPostAndExpiredLeaseAreQueryOnlyEvenWithRetiredConfig() {
        var posts=new AtomicInteger();
        var queries=new AtomicInteger();
        var pending=new java.util.concurrent.atomic.AtomicReference<Attempt>();
        var journal=journal(profile,request->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            if(request.method().equals("POST")) {
                posts.incrementAndGet();
                throw new IOException("no reply");
            }
            assertEquals("GET",request.method());
            queries.incrementAndGet();
            return response(paid(pending.get(),"4200002222"+queries.get()));
        });
        var a=prepare(journal);
        var interrupted=prepare(journal);
        assertEquals(Stage.WAIT_QUERY,journal.advance(a.actionId()).stage());
        assertEquals(Stage.WAIT_QUERY,journal.advance(a.actionId()).stage());
        db.update("""
            UPDATE wx_app_dispatch SET state='SENDING',revision=revision+1,next_check_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND
            WHERE club_id=2 AND action_id=?
            """,interrupted.actionId());
        db.update("""
            UPDATE wx_app_dispatch SET revision=revision+1,next_check_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND
            WHERE club_id=2 AND action_id=?
            """,a.actionId());
        db.update("UPDATE pay_config_version SET state='RETIRED' WHERE club_id=2 AND config_version=?",profile.version());
        for(var original:List.of(a,interrupted)) {
            pending.set(original);
            assertEquals(Stage.PAID_EVIDENCE,journal.advance(original.actionId()).stage());
            unchanged(original);
        }
        assertEquals(1,posts.get());
        assertEquals(2,queries.get());
    }

    @Test void duplicateProviderTransactionAndConflictingNoticeNeverCreateASecondOwner() throws Exception {
        var journal=journal(profile,request->response(json.createObjectNode().put("prepay_id","wx"+key())));
        var a=prepare(journal);
        var b=prepare(journal);
        for(var order:List.of(a,b)) assertNotNull(journal.advance(order.actionId()).launch());
        String id=key();
        var payment=event(paid(a,"42000033333"),id);
        assertEquals(Stage.PAID_EVIDENCE,journal.notice(payment.signed(),payment.body()));
        var duplicate=event(paid(b,"42000033333"),key());
        assertEquals(Stage.REVIEW,journal.notice(duplicate.signed(),duplicate.body()));
        var changed=event(paid(a,"42000044444"),id);
        assertEquals(Stage.REVIEW,journal.notice(changed.signed(),changed.body()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_dispatch WHERE transaction_id='42000033333'"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_app_dispatch WHERE transaction_id='42000044444'"));
        assertEquals(2,db.number("SELECT COUNT(*) FROM wx_app_dispatch WHERE action_id IN (?,?) AND conflict_digest IS NOT NULL",
            a.actionId(),b.actionId()));
        unchanged(a);
        unchanged(b);
    }

    @Test void rechecksBeforeClaimAndRejectsCrossProfileOrAlteredEvidence() throws Exception {
        var journal=journal(profile,request->{ throw new AssertionError("must not send"); });
        var a=prepare(journal);
        var event=event(paid(a,"42000055555"),key());
        for(var binding:List.of(new Profile(3,profile.version(),SP,REF),new Profile(2,profile.version()+1,SP,REF),
            new Profile(2,profile.version(),"1000000099",REF),new Profile(2,profile.version(),SP,"different-reference"))) {
            var wrong=journal(binding,req->null);
            assertThrows(WeChatV3.Unconfirmed.class,()->wrong.notice(event.signed(),event.body()));
        }
        var altered=event.body().clone();
        altered[2]^=1;
        assertThrows(WeChatV3.Unconfirmed.class,()->journal.notice(event.signed(),altered));
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_app_receipt WHERE action_id=?",a.actionId()));
        db.update("UPDATE club_payment_sub_merchant SET ps_circuit_broken=1 WHERE club_id=2");
        try { assertEquals(Stage.REVIEW,journal.advance(a.actionId()).stage()); }
        finally { db.update("UPDATE club_payment_sub_merchant SET ps_circuit_broken=0 WHERE club_id=2"); }
        unchanged(a);
    }

    @Test void heldPaymentStillOwnsItsTransactionAndDistinctSignedTimesCannotOverwriteHistory() throws Exception {
        var journal=journal(profile,request->response(json.createObjectNode().put("prepay_id","wx"+key())));
        var held=prepare(journal);
        var second=prepare(journal);
        var third=prepare(journal);
        for(var order:List.of(held,second,third)) assertNotNull(journal.advance(order.actionId()).launch());
        var invalidTime=paid(held,"42000066666").put("success_time",Instant.ofEpochSecond(held.expiresAt()-901).toString());
        var first=event(invalidTime,key());
        assertEquals(Stage.REVIEW,journal.notice(first.signed(),first.body()));
        var attemptedReuse=event(paid(second,"42000066666"),key());
        assertEquals(Stage.REVIEW,journal.notice(attemptedReuse.signed(),attemptedReuse.body()));
        assertEquals(held.actionId(),db.number("SELECT action_id FROM wx_app_dispatch WHERE transaction_id='42000066666'"));
        var one=event(paid(third,"42000077777"),key());
        var two=event(paid(third,"42000077777"),key());
        assertEquals(Stage.PAID_EVIDENCE,journal.notice(one.signed(),one.body()));
        assertEquals(Stage.PAID_EVIDENCE,journal.notice(two.signed(),two.body()));
        var movedTime=paid(third,"42000077777").put("success_time",Instant.ofEpochSecond(third.expiresAt()-880).toString());
        var three=event(movedTime,key());
        assertEquals(Stage.REVIEW,journal.notice(three.signed(),three.body()));
        for(var order:List.of(held,second,third)) unchanged(order);
    }

    @Test void aNewMinorFlagOrRevokedAdmissionBlocksDispatchWithoutCallingAnyTransport() {
        var journal=journal(profile,request->{throw new AssertionError("ineligible");});
        var age=prepare(journal);
        var sku=prepare(journal);
        var originalAge=db.one("SELECT age_status FROM usr_account WHERE user_id=?",age.buyerId()).get("age_status");
        db.update("UPDATE usr_account SET age_status='MINOR' WHERE user_id=?",age.buyerId());
        try { assertEquals(Stage.REVIEW,journal.advance(age.actionId()).stage()); }
        finally { db.update("UPDATE usr_account SET age_status=? WHERE user_id=?",originalAge,age.buyerId()); }
        db.update("UPDATE sku_admission SET revoked_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND sku_id=2101");
        try { assertEquals(Stage.REVIEW,journal.advance(sku.actionId()).stage()); }
        finally { db.update("UPDATE sku_admission SET revoked_at=NULL WHERE club_id=2 AND sku_id=2101"); }
        unchanged(age);
        unchanged(sku);
    }

    @Test void oneSignedPrepayNeverLaunchesAnotherMerchantOrder() {
        var signed=response(json.createObjectNode().put("prepay_id","wxOriginalOnly"));
        var first=journal(profile,request->signed);
        var a=prepare(first);
        assertEquals("wxOriginalOnly",first.advance(a.actionId()).launch().prepayId());
        assertNull(first.advance(a.actionId()).launch());
        activate("2000000099");
        var second=journal(profile,request->signed);
        var b=prepare(second);
        assertNotEquals(a.subMerchant(),b.subMerchant());
        assertNotEquals(a.attemptNo(),b.attemptNo());
        var rejected=second.advance(b.actionId());
        assertEquals(Stage.REVIEW,rejected.stage());
        assertNull(rejected.launch());
        assertEquals(a.actionId(),db.number("""
            SELECT action_id FROM wx_app_prepay_owner WHERE prepay_digest=UNHEX(SHA2('wxOriginalOnly',256))
            """));
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_app_prepay_owner WHERE action_id=?",b.actionId()));
        assertThrows(DataAccessException.class,()->db.update(
            "UPDATE wx_app_prepay_owner SET prepay_digest=UNHEX(SHA2('other',256)) WHERE action_id=?",a.actionId()));
        assertThrows(DataAccessException.class,()->db.update(
            "DELETE FROM wx_app_prepay_owner WHERE action_id=?",a.actionId()));
        unchanged(a);
        unchanged(b);
    }

    @Test void expiredLeaseCannotLaunchEvenWithoutASuccessorAndStillReservesItsDigest() {
        var signed=response(json.createObjectNode().put("prepay_id","wxStaleOnly"));
        var sent=new AtomicInteger();
        var action=new java.util.concurrent.atomic.AtomicLong();
        var gateway=new WeChatAppPayments(wire(req->{
            sent.incrementAndGet();
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(db.number("""
                SELECT COUNT(*) FROM wx_app_dispatch WHERE club_id=2 AND action_id=? AND state='SENDING'
                    AND revision=1 AND next_check_at<=UTC_TIMESTAMP(3)
                """,action.get())==0) {
                assertTrue(System.nanoTime()<deadline);
                Thread.sleep(8);
            }
            return signed;
        },Clock.systemUTC()),APP,NOTIFY);
        var journal=new WeChatAppJournal(db,profile,gateway,manager,Duration.ofMillis(40));
        var a=prepare(journal);
        action.set(a.actionId());
        var expired=journal.advance(a.actionId());
        assertEquals(Stage.WAIT_QUERY,expired.stage());
        assertNull(expired.launch());
        assertNull(journal.advance(a.actionId()).launch());
        assertEquals(1,sent.get());
        var other=journal(profile,request->signed);
        var second=prepare(other);
        var replay=other.advance(second.actionId());
        assertNull(replay.launch());
        assertEquals(Stage.REVIEW,replay.stage());
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_prepay_owner WHERE action_id=?",a.actionId()));
        unchanged(a);
        unchanged(second);
    }
}
