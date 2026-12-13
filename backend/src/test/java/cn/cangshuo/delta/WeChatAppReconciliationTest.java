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
import static cn.cangshuo.delta.WeChatAppReconciliation.Result.*;
import static cn.cangshuo.delta.WeChatPartnerFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class WeChatAppReconciliationTest extends HttpSuite {
    @Autowired PlatformTransactionManager manager;
    @Autowired OrderTimeouts timeouts;
    @Autowired Trade trade;
    private User buyer;
    private Profile profile;
    private WeChatAppJournal journal;
    private ObjectNode check;
    private WireReply originalNotice;
    private final AtomicInteger calls=new AtomicInteger();

    @BeforeEach void configure() {
        buyer=login("4893512").at(2);
        db.update("UPDATE club_payment_sub_merchant SET sub_mchid=?,last_ps_check_at=UTC_TIMESTAMP(3) WHERE club_id=2",SUB);
        db.update("UPDATE pay_config_version SET state='RETIRED' WHERE club_id=2 AND state='ACTIVE'");
        long version=db.number("SELECT MAX(config_version)+1 FROM pay_config_version WHERE club_id=2");
        db.update("""
            INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,credential_ref,
                operator_id,reviewer_id,evidence_ref,state,is_verified)
            VALUES(2,'WECHAT_ISV_PS',?,?,?,?,102,104,'test-only','ACTIVE',1)
            """,version,SUB,APP,"isolated-contract");
        profile=new Profile(2,version,SP,"isolated-contract");
        var payments=new WeChatAppPayments(wire(req->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            if(req.method().equals("POST")) return response(json.createObjectNode().put("prepay_id","wx"+key()));
            return response(check);
        },Clock.systemUTC()),APP,NOTIFY);
        journal=new WeChatAppJournal(db,profile,payments,manager);
    }

    private WeChatV3.Response response(ObjectNode body) {
        return response(body,Instant.now().getEpochSecond());
    }

    private WeChatV3.Response response(ObjectNode body,long timestamp) {
        try {
            var signed=sign(200,json.writeValueAsBytes(body),timestamp);
            return new WeChatV3.Response(200,signed.signed(),signed.body());
        } catch(Exception ex) { throw new AssertionError(ex); }
    }

    private WeChatAppReconciliation worker(WeChatV3.Transport transport) {
        return new WeChatAppReconciliation(db,profile,APP,wire(request->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals("GET",request.method());
            calls.incrementAndGet();
            return transport.exchange(request);
        },Clock.systemUTC()),manager,key->originalNotice==null?null:
            new WeChatAppReconciliation.Envelope(originalNotice.signed(),originalNotice.body()));
    }

    private WeChatAppReconciliation worker() { return worker(request->response(check)); }

    private Attempt prepare() { return prepare(60); }

    private Attempt prepare(int age) {
        long order=post(buyer,"/api/v1/orders",Map.of("skuId",2101,"quantity",1)).path("orderId").asLong();
        post(buyer,"/api/v1/pay/prepay",Map.of("orderId",order));
        long action=db.number("SELECT action_id FROM payment_attempt WHERE club_id=2 AND order_id=?",order);
        db.update("UPDATE trd_order SET created_at=UTC_TIMESTAMP(3)-INTERVAL ? SECOND WHERE club_id=2 AND order_id=?",age,order);
        db.update("UPDATE payment_attempt SET created_at=UTC_TIMESTAMP(3)-INTERVAL ? SECOND WHERE club_id=2 AND action_id=?",age-1,action);
        Attempt a=journal.prepare(action);
        assertNotNull(journal.advance(action).launch());
        return a;
    }

    private ObjectNode paid(Attempt a) {
        var tx=json.createObjectNode().put("sp_appid",APP).put("sp_mchid",SP).put("sub_mchid",SUB)
            .put("out_trade_no",a.attemptNo()).put("attach",a.binding()).put("trade_type","APP")
            .put("trade_state","SUCCESS").put("transaction_id","42"+a.actionId())
            .put("success_time",Instant.ofEpochSecond(a.expiresAt()-880).toString());
        tx.putObject("amount").put("total",1990).put("currency","CNY").put("payer_total",1990).put("payer_currency","CNY");
        return tx;
    }

    private WireReply event(ObjectNode tx) throws Exception {
        originalNotice=notice(tx,"transaction",true,key(),Instant.now().getEpochSecond());
        return originalNotice;
    }

    private Attempt payment() throws Exception {
        var a=prepare();
        check=paid(a);
        var first=event(check);
        assertEquals(Stage.PAID_EVIDENCE,journal.notice(first.signed(),first.body()));
        return a;
    }

    private void close(Attempt a) throws Exception {
        check=paid(a).put("trade_state","CLOSED");
        check.remove(List.of("success_time","transaction_id"));
        check.withObject("/amount").put("payer_total",0);
        db.update("""
            UPDATE wx_app_dispatch SET revision=revision+1,next_check_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND
            WHERE club_id=2 AND action_id=?
            """,a.actionId());
        assertEquals(Stage.CLOSED_EVIDENCE,journal.advance(a.actionId()).stage());
    }

    private void noEffects(Attempt a) {
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM trd_order o JOIN payment_attempt p USING(club_id,order_id)
            JOIN fin_action f USING(club_id,order_id,action_id)
            WHERE o.club_id=2 AND o.order_id=? AND o.order_status='WAIT_PAY' AND o.channel_trade_no=''
              AND p.state='PENDING_CONFIRM' AND f.state='READY' AND f.channel_no IS NULL AND p.occupied=1
            """,a.orderId()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_app_resolution WHERE action_id=?",a.actionId()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_posting WHERE action_id=?",a.actionId()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM cs_performance_ledger WHERE order_id=?",a.orderId()));
    }

    private void denyLocal(Attempt a) {
        var status=get(buyer,"/api/v1/pay/attempts/"+a.attemptNo());
        assertFalse(status.path("localConfirmation").asBoolean(true));
        assertFalse(status.path("canRetryPay").asBoolean(true));
        for(String state:List.of("PAID_CONFIRMED","CLOSED_UNPAID","FAILED_PRE_SEND"))
            call(buyer,"POST","/api/v1/local/pay/"+a.attemptNo()+"/confirm",
                Map.of("state",state,"amountCents",a.amountCents()),key(),40907);
    }

    @Test void concurrentVerifiedPaymentCommitsOnlyOnceAtOriginalTimeOnOriginalContract() throws Exception {
        var a=payment();
        denyLocal(a);
        call(buyer,"POST","/api/v1/orders/"+a.orderId()+"/cancel",Map.of(),key(),40907);
        LocalDateTime paid=LocalDateTime.ofEpochSecond(a.expiresAt()-880,0,ZoneOffset.UTC);
        long lock=Db.id();
        db.update("""
            INSERT INTO cs_boss_lock_record(lock_id,club_id,cs_staff_id,boss_user_id,boss_short_id,locked_at,
              cooldown_until,lock_status) VALUES(?,2,201,107,'4893512',?,UTC_TIMESTAMP(3)+INTERVAL 1 HOUR,'EXPIRED')
            """,lock,paid.minusHours(5).plusSeconds(1));
        db.update("UPDATE pay_config_version SET state='RETIRED' WHERE club_id=2 AND config_version=?",a.configVersion());
        var both=new CountDownLatch(2);
        var reconcile=worker(req->{
            both.countDown();
            assertTrue(both.await(5,TimeUnit.SECONDS));
            return response(check);
        });
        try(var tasks=Executors.newVirtualThreadPerTaskExecutor()) {
            var x=tasks.submit(()->reconcile.reconcile(a.actionId()));
            var y=tasks.submit(()->reconcile.reconcile(a.actionId()));
            assertEquals(PAID,x.get(10,TimeUnit.SECONDS));
            assertEquals(PAID,y.get(10,TimeUnit.SECONDS));
        }
        assertEquals(PAID,reconcile.reconcile(a.actionId()));
        assertEquals(4,calls.get());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM wx_app_resolution y JOIN wx_app_receipt r USING(club_id,action_id,sp_mchid,receipt_key)
            JOIN payment_attempt p USING(club_id,action_id) JOIN trd_order o ON o.club_id=y.club_id AND o.order_id=y.order_id
            JOIN fin_action f ON f.club_id=y.club_id AND f.action_id=y.action_id
            WHERE y.action_id=? AND y.receipt_digest=r.payload_digest AND y.transaction_id=o.channel_trade_no
              AND y.notice_signature_digest IS NOT NULL AND y.signature_digest<>y.second_signature_digest
              AND y.nonce_digest<>y.second_nonce_digest AND y.transcript_digest<>y.second_transcript_digest
              AND o.channel_trade_no=? AND o.order_status='WAIT_GRAB' AND o.paid_attempt_no=p.attempt_no
              AND o.paid_at=? AND o.paid_config_version=? AND p.state='PAID_CONFIRMED' AND p.occupied=1
              AND f.state='SUCCESS' AND f.channel_no=y.transaction_id AND f.evidence_ref=CONCAT('WX_APP:',y.sp_mchid,':',r.receipt_key)
              AND o.attribution_lock_id=? AND o.attribution_cs_staff_id=201
            """,a.actionId(),"42"+a.actionId(),paid,a.configVersion(),lock));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM cs_boss_lock_record l JOIN cs_performance_ledger c USING(club_id,lock_id)
              WHERE l.lock_id=? AND l.matched_order_count=1 AND l.matched_pay_cents=1990 AND l.cooldown_until IS NULL
              AND c.order_id=? AND c.amount_delta_cents=1990 AND c.occurred_at=?
            """,lock,a.orderId(),paid));
        assertThrows(DataAccessException.class,()->db.update("UPDATE wx_app_resolution SET receipt_key='x' WHERE action_id=?",a.actionId()));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM wx_app_resolution WHERE action_id=?",a.actionId()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_posting WHERE action_id=?",a.actionId()));
        denyLocal(a);
        var conflict=event(paid(a).put("transaction_id","43"+a.actionId()));
        assertEquals(Stage.REVIEW,journal.notice(conflict.signed(),conflict.body()));
        assertEquals(REVIEW,reconcile.reconcile(a.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_review WHERE action_id=?",a.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_resolution WHERE action_id=? AND outcome='PAID'",a.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM cs_performance_ledger WHERE order_id=?",a.orderId()));
    }

    @Test void closedRequiresTwoChecksAndLatePaymentPreventsCancellationOrSubstitution() throws Exception {
        var a=prepare();
        close(a);
        assertEquals(CLOSED_UNPAID,worker().reconcile(a.actionId()));
        assertEquals(CLOSED_UNPAID,worker().reconcile(a.actionId()));
        assertEquals(2,calls.get());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM payment_attempt p JOIN fin_action f USING(club_id,order_id,action_id)
            WHERE p.action_id=? AND p.state='CLOSED_UNPAID' AND p.occupied IS NULL AND f.state='CLOSED' AND f.channel_no IS NULL
            """,a.actionId()));
        denyLocal(a);
        call(buyer,"POST","/api/v1/pay/prepay",Map.of("orderId",a.orderId()),key(),40907);
        var late=event(paid(a));
        assertEquals(Stage.REVIEW,journal.notice(late.signed(),late.body()));
        call(buyer,"POST","/api/v1/orders/"+a.orderId()+"/cancel",Map.of(),key(),40907);
        assertEquals(REVIEW,worker().reconcile(a.actionId()));
        db.update("UPDATE trd_order SET created_at=UTC_TIMESTAMP(3)-INTERVAL 16 MINUTE WHERE order_id=?",a.orderId());
        timeouts.cancelDue(2);
        assertEquals(1,db.number("SELECT COUNT(*) FROM trd_order WHERE order_id=? AND order_status='WAIT_PAY'",a.orderId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM payment_attempt WHERE order_id=?",a.orderId()));
    }

    @Test void uncontestedClosedOrderCanBeCancelledAndCannotBeRestored() throws Exception {
        var a=prepare();
        close(a);
        assertEquals(CLOSED_UNPAID,worker().reconcile(a.actionId()));
        post(buyer,"/api/v1/orders/"+a.orderId()+"/cancel",Map.of());
        var late=event(paid(a));
        assertEquals(Stage.REVIEW,journal.notice(late.signed(),late.body()));
        assertEquals(REVIEW,worker().reconcile(a.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM trd_order WHERE order_id=? AND order_status='CANCELLED' AND paid_at IS NULL",a.orderId()));
    }

    @Test void pendingOrUnsignedCheckNeverReleasesTheAttempt() throws Exception {
        var a=prepare();
        var reconcile=worker(req->{throw new IOException("isolated transport unavailable");});
        assertEquals(PENDING,reconcile.reconcile(a.actionId()));
        assertEquals(0,calls.get());
        var first=event(paid(a));
        assertEquals(Stage.PAID_EVIDENCE,journal.notice(first.signed(),first.body()));
        assertEquals(PENDING,reconcile.reconcile(a.actionId()));
        assertEquals(PENDING,worker(req->{
            var bytes=response(paid(a));
            return new WeChatV3.Response(200,bytes.headers(),new byte[]{0});
        }).reconcile(a.actionId()));
        noEffects(a);
        db.update("UPDATE trd_order SET created_at=UTC_TIMESTAMP(3)-INTERVAL 16 MINUTE WHERE order_id=?",a.orderId());
        timeouts.cancelDue(2);
        noEffects(a);
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_app_review WHERE action_id=?",a.actionId()));
    }

    @Test void mismatchedMoneyTimeOrOwnerStaysOnImmutableHold() throws Exception {
        for(String wrong:List.of("total","payer_total","sub_mchid","transaction_id","success_time","attach")) {
            var a=payment();
            switch(wrong) {
                case "total","payer_total" -> check.withObject("/amount").put(wrong,1989);
                case "success_time" -> check.put(wrong,Instant.ofEpochSecond(a.expiresAt()-881).toString());
                default -> check.put(wrong,"999999999");
            }
            assertEquals(REVIEW,worker().reconcile(a.actionId()));
            check=paid(a);
            assertEquals(REVIEW,worker().reconcile(a.actionId()));
            assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_review WHERE action_id=? AND reason='SIGNED_MISMATCH'",a.actionId()));
            assertThrows(DataAccessException.class,()->db.update("DELETE FROM wx_app_review WHERE action_id=?",a.actionId()));
            assertThrows(DataAccessException.class,()->db.update("UPDATE wx_app_review SET reason='CONFLICT' WHERE action_id=?",a.actionId()));
            noEffects(a);
        }
    }

    @Test void profileMismatchDoesNotQueryOrCreateHoldsAndOriginalOrEligibilityChangesCannotApply() throws Exception {
        var a=payment();
        for(var alternate:List.of(new Profile(3,profile.version(),SP,profile.credentialRef()),
            new Profile(2,profile.version()+1,SP,profile.credentialRef()),new Profile(2,profile.version(),SP,"another-key"))) {
            var target=new WeChatAppReconciliation(db,alternate,APP,wire(req->{
                throw new AssertionError("no query for another profile");
            },Clock.systemUTC()),manager);
            assertThrows(WeChatV3.Unconfirmed.class,()->target.reconcile(a.actionId()));
        }
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_app_review WHERE action_id=?",a.actionId()));
        db.update("UPDATE club_member_binding SET member_status='BLOCKED' WHERE club_id=2 AND user_id=107");
        try { assertEquals(REVIEW,worker().reconcile(a.actionId())); }
        finally { db.update("UPDATE club_member_binding SET member_status='JOINED' WHERE club_id=2 AND user_id=107"); }
        assertEquals(REVIEW,worker().reconcile(a.actionId()));
        noEffects(a);

        var b=payment();
        db.update("UPDATE fin_action SET request_digest=UNHEX(SHA2('wrong',256)) WHERE action_id=?",b.actionId());
        assertEquals(REVIEW,worker().reconcile(b.actionId()));
        noEffects(b);
        var c=payment();
        db.update("UPDATE usr_account SET age_status='MINOR' WHERE user_id=107");
        try { assertEquals(REVIEW,worker().reconcile(c.actionId())); }
        finally { db.update("UPDATE usr_account SET age_status='ADULT_VERIFIED' WHERE user_id=107"); }
        noEffects(c);
    }

    @Test void missingOriginalReceiptOrOutOfWindowSignedSuccessNeverAuthorizesApplication() throws Exception {
        var a=prepare();
        db.update("""
            UPDATE wx_app_dispatch SET state='PAID_EVIDENCE',transaction_id=?,observed_paid_at=UTC_TIMESTAMP(),
              next_check_at=NULL,revision=revision+1 WHERE action_id=?
            ""","42"+a.actionId(),a.actionId());
        assertEquals(REVIEW,worker().reconcile(a.actionId()));
        noEffects(a);
        var b=prepare(720);
        var outside=event(paid(b).put("success_time",Instant.ofEpochSecond(b.expiresAt()).toString()));
        assertEquals(Stage.REVIEW,journal.notice(outside.signed(),outside.body()));
        assertEquals(REVIEW,worker().reconcile(b.actionId()));
        noEffects(b);
        assertEquals(0,calls.get());
    }

    @Test void sameSignedClosedReplyWithPositiveClockSkewCannotReleaseOrCancel() throws Exception {
        var a=prepare();
        close(a);
        var replay=response(check,Instant.now().getEpochSecond()+120);
        assertEquals(REVIEW,worker(req->replay).reconcile(a.actionId()));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM wx_app_review WHERE action_id=? AND reason='SIGNATURE_REPLAY'
              AND JSON_EXTRACT(proofs,'$.first.signatureDigest')=JSON_EXTRACT(proofs,'$.second.signatureDigest')
              AND JSON_EXTRACT(proofs,'$.first.nonceDigest')=JSON_EXTRACT(proofs,'$.second.nonceDigest')
            """,a.actionId()));
        assertEquals(REVIEW,worker().reconcile(a.actionId()));
        call(buyer,"POST","/api/v1/orders/"+a.orderId()+"/cancel",Map.of(),key(),40907);
        db.update("UPDATE trd_order SET created_at=UTC_TIMESTAMP(3)-INTERVAL 16 MINUTE WHERE order_id=?",a.orderId());
        timeouts.cancelDue(2);
        noEffects(a);
    }

    @Test void differentSignaturesMayShareABodyAndClockSecondButCannotRunBackwards() throws Exception {
        var a=prepare();
        close(a);
        long skew=Instant.now().getEpochSecond()+150;
        assertEquals(CLOSED_UNPAID,worker(req->response(check,skew)).reconcile(a.actionId()));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM wx_app_resolution WHERE action_id=? AND query_digest=second_query_digest
              AND query_digest=receipt_digest AND query_signed_s=second_signed_s AND notice_signature_digest IS NULL
              AND signature_digest<>second_signature_digest AND nonce_digest<>second_nonce_digest
              AND transcript_digest<>second_transcript_digest
            """,a.actionId()));
        var b=prepare();
        close(b);
        var index=new AtomicInteger();
        assertEquals(REVIEW,worker(req->response(check,skew-index.getAndIncrement())).reconcile(b.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_review WHERE action_id=? AND reason='SIGNATURE_REORDER'",b.actionId()));
        noEffects(b);
    }

    @Test void originalDiscountCannotBeErasedByLaterFullAmountOrMissingNotice() throws Exception {
        var a=prepare();
        var discounted=paid(a);
        discounted.withObject("/amount").put("payer_total",1989);
        var first=event(discounted);
        assertEquals(Stage.PAID_EVIDENCE,journal.notice(first.signed(),first.body()));
        check=paid(a);
        originalNotice=null;
        assertEquals(PENDING,worker().reconcile(a.actionId()));
        originalNotice=first;
        assertEquals(REVIEW,worker().reconcile(a.actionId()));
        assertEquals(0,calls.get());
        noEffects(a);
        var b=prepare();
        check=paid(b);
        check.withObject("/amount").put("payer_total",1989);
        db.update("""
            UPDATE wx_app_dispatch SET revision=revision+1,next_check_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND
            WHERE club_id=2 AND action_id=?
            """,b.actionId());
        assertEquals(Stage.PAID_EVIDENCE,journal.advance(b.actionId()).stage());
        check=paid(b);
        assertEquals(REVIEW,worker().reconcile(b.actionId()));
        assertEquals(2,calls.get());
        noEffects(b);
    }

    @Test void conflictingSecondSignedQueryAfterConcurrentCommitPreservesTheResolutionAndAddsReview() throws Exception {
        var a=payment();
        var inside=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var count=new AtomicInteger();
        var late=worker(req->{
            if(count.incrementAndGet()==1) return response(check);
            inside.countDown();
            assertTrue(release.await(10,TimeUnit.SECONDS));
            return response(paid(a).put("transaction_id","41"+a.actionId()));
        });
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var job=pool.submit(()->late.reconcile(a.actionId()));
            try {
                assertTrue(inside.await(5,TimeUnit.SECONDS));
                assertEquals(PAID,worker().reconcile(a.actionId()));
            } finally { release.countDown(); }
            assertEquals(REVIEW,job.get(10,TimeUnit.SECONDS));
        }
        assertEquals(REVIEW,worker().reconcile(a.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_review WHERE action_id=? AND reason='SIGNED_MISMATCH'",a.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_resolution WHERE action_id=? AND transaction_id=?",a.actionId(),"42"+a.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM fin_action WHERE order_id=? AND state='SUCCESS' AND channel_no=?",a.orderId(),"42"+a.actionId()));
    }

    private void discountedDuplicate(Attempt a) throws Exception {
        var saved=originalNotice;
        var changed=paid(a);
        changed.withObject("/amount").put("payer_total",1989);
        var another=event(changed);
        // Same signed time and transaction, different event ID and payer total.
        assertEquals(Stage.PAID_EVIDENCE,journal.notice(another.signed(),another.body()));
        originalNotice=saved;
    }

    @Test void differentTerminalReceiptsBeforeDuringAndAfterResolutionCannotHideADiscount() throws Exception {
        var before=payment();
        discountedDuplicate(before);
        assertEquals(REVIEW,worker().reconcile(before.actionId()));
        assertEquals(0,calls.get());
        noEffects(before);

        var during=payment();
        var index=new AtomicInteger();
        var concurrent=worker(req->{
            if(index.incrementAndGet()==2) {
                try { discountedDuplicate(during); }
                catch(Exception unexpected) { throw new AssertionError(unexpected); }
            }
            return response(check);
        });
        assertEquals(REVIEW,concurrent.reconcile(during.actionId()));
        noEffects(during);

        var after=payment();
        assertEquals(PAID,worker().reconcile(after.actionId()));
        discountedDuplicate(after);
        assertEquals(REVIEW,worker().reconcile(after.actionId()));
        assertEquals(REVIEW,worker().reconcile(after.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_resolution WHERE action_id=? AND outcome='PAID'",after.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM fin_action WHERE order_id=? AND state='SUCCESS' AND channel_no=?",after.orderId(),"42"+after.actionId()));
        for(var item:List.of(before,during,after)) {
            assertEquals(2,db.number("SELECT COUNT(*) FROM wx_app_receipt WHERE action_id=? AND outcome='PAID'",item.actionId()));
            assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_review WHERE action_id=? AND reason='MULTIPLE_TERMINALS'",item.actionId()));
        }
    }

    @Test void rejectedFinalOrderUpdateRollsBackTheWholeDecisionBeforeRetry() throws Exception {
        var a=payment();
        assertTrue(db.isolated(false));
        db.update("""
            CREATE TRIGGER reject_final_order_test BEFORE UPDATE ON trd_order FOR EACH ROW
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='FORCED_FINAL_CAS_FAILURE'
            """);
        try {
            assertThrows(DataAccessException.class,()->worker().reconcile(a.actionId()));
            noEffects(a);
        } finally { db.update("DROP TRIGGER reject_final_order_test"); }
        assertEquals(PAID,worker().reconcile(a.actionId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_resolution WHERE action_id=?",a.actionId()));
    }

    @Test void localSettlementAndRefundCannotConvertAuthenticatedEvidenceIntoMoney() throws Exception {
        var a=payment();
        assertEquals(PAID,worker().reconcile(a.actionId()));
        var order=db.one("""
            SELECT o.*,c.config_version,c.receiver_ref FROM trd_order o JOIN order_contract c USING(club_id,order_id)
            WHERE o.club_id=2 AND o.order_id=?
            """,a.orderId());
        assertEquals(40907,assertThrows(Api.Failure.class,()->trade.splitAction(2,order,100)).code);
        long rid=post(buyer,"/api/v1/orders/"+a.orderId()+"/refunds",Map.of("reason","售后","amountCents",100)).path("refundId").asLong();
        String path="/merchant-api/v1/refunds/"+rid;
        post(login("3902785").merchant(2),path+"/cs-review",Map.of("approve",true));
        call(login("5371692").merchant(2),"POST",path+"/approve-online",Map.of("approve",true),key(),40907);
        assertEquals(1,db.number("SELECT COUNT(*) FROM trd_order_refund WHERE refund_id=? AND refund_status='WAIT_MANAGER_APPROVE'",rid));
        assertEquals(1,db.number("SELECT COUNT(*) FROM trd_order WHERE order_id=? AND refund_pending_cents=0 AND refunded_online_cents=0",a.orderId()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM fin_action WHERE order_id=?",a.orderId()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_posting WHERE action_id=?",a.actionId()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_wechat_profit_sharing WHERE order_id=?",a.orderId()));
    }
}
