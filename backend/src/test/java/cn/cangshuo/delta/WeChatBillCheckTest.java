package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.WeChatAppJournal.*;
import static cn.cangshuo.delta.WeChatBill.*;
import static cn.cangshuo.delta.WeChatBillCheck.State.*;
import static cn.cangshuo.delta.WeChatBillTest.*;
import static cn.cangshuo.delta.WeChatPartnerFixture.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class WeChatBillCheckTest extends HttpSuite {
    @Autowired PlatformTransactionManager manager;
    private Profile profile;
    private LocalDate day;
    private final AtomicInteger requests=new AtomicInteger();

    private WeChatV3.Response signedPayment(ObjectNode body) {
        try {
            var reply=sign(200,json.writeValueAsBytes(body),Instant.now().getEpochSecond());
            return new WeChatV3.Response(200,reply.signed(),reply.body());
        } catch(Exception ex) { throw new AssertionError(ex); }
    }

    private WeChatBillCheck verifier(Profile subject,String csv) throws Exception {
        var clock=Clock.fixed(day.plusDays(1).atTime(12,0).atZone(ZONE).toInstant(),ZoneOffset.UTC);
        byte[] file=csv.getBytes(UTF_8);
        var reply=sign(200,manifest(file,LINK),clock.instant().getEpochSecond());
        return new WeChatBillCheck(db,subject,wire(request->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals("GET",request.method());
            requests.incrementAndGet();
            return new WeChatV3.Response(200,reply.signed(),reply.body());
        },clock),stream(file),manager);
    }

    private record Paid(User buyer,WeChatAppJournal journal,WeChatAppPayments.Attempt attempt,
                        ObjectNode transaction,WeChatBillCheck check,String row,String csv,String time) {}

    private Paid firstOrder() throws Exception {
        var buyer=login("4893512").at(2);
        db.update("UPDATE club_payment_sub_merchant SET sub_mchid=?,last_ps_check_at=UTC_TIMESTAMP(3) WHERE club_id=2",SUB);
        db.update("UPDATE pay_config_version SET state='RETIRED' WHERE club_id=2 AND state='ACTIVE'");
        long version=db.number("SELECT MAX(config_version)+1 FROM pay_config_version WHERE club_id=2");
        db.update("""
            INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,credential_ref,
                operator_id,reviewer_id,evidence_ref,state,is_verified)
            VALUES(2,'WECHAT_ISV_PS',?,?,?,?,102,104,'test-only','ACTIVE',1)
            """,version,SUB,APP,"isolated-bill");
        profile=new Profile(2,version,SP,"isolated-bill");
        long order=post(buyer,"/api/v1/orders",Map.of("skuId",2101,"quantity",1)).path("orderId").asLong();
        post(buyer,"/api/v1/pay/prepay",Map.of("orderId",order));
        long action=db.number("SELECT action_id FROM payment_attempt WHERE club_id=2 AND order_id=?",order);
        db.update("UPDATE trd_order SET created_at=UTC_TIMESTAMP(3)-INTERVAL 60 SECOND WHERE club_id=2 AND order_id=?",order);
        db.update("UPDATE payment_attempt SET created_at=UTC_TIMESTAMP(3)-INTERVAL 59 SECOND WHERE club_id=2 AND action_id=?",action);
        var payments=new WeChatAppPayments(wire(req->signedPayment(json.createObjectNode().put("prepay_id","wx"+key())),
            Clock.systemUTC()),APP,NOTIFY);
        var journal=new WeChatAppJournal(db,profile,payments,manager);
        var a=journal.prepare(action);
        assertNotNull(journal.advance(action).launch());
        var paid=Instant.ofEpochSecond(a.expiresAt()-880);
        day=paid.atZone(ZONE).toLocalDate();
        String ts=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").format(paid.atZone(ZONE));
        String txid="42"+action;
        var tx=json.createObjectNode().put("sp_appid",APP).put("sp_mchid",SP).put("sub_mchid",SUB)
            .put("out_trade_no",a.attemptNo()).put("attach",a.binding()).put("trade_type","APP")
            .put("trade_state","SUCCESS").put("transaction_id",txid).put("success_time",paid.toString());
        tx.putObject("amount").put("total",1990).put("currency","CNY").put("payer_total",1990).put("payer_currency","CNY");
        var notice=notice(tx,"transaction",true,key(),Instant.now().getEpochSecond());
        assertEquals(Stage.PAID_EVIDENCE,journal.notice(notice.signed(),notice.body()));
        var row=pay(ts,txid,a.attemptNo(),a.binding(),"19.90");
        var csv=trade(row,"19.90");
        var check=verifier(profile,csv);
        for(var wrong:List.of(new Profile(1,version,SP,"isolated-bill"),new Profile(2,version,SP,"other"),
            new Profile(2,version,SUB,"isolated-bill"),new Profile(2,version+1,SP,"isolated-bill"))) {
            var blocked=verifier(wrong,csv).compare(day,Kind.TRADE_ALL);
            assertEquals(Problem.SCOPE,blocked.reason());
            assertNull(blocked.rows());
        }
        assertEquals(Problem.SNAPSHOT,new TransactionTemplate(manager).execute(status->check.compare(day,Kind.TRADE_ALL).reason()));
        assertEquals(0,requests.get());
        assertEquals(REVIEW,check.compare(day,Kind.TRADE_ALL).state());
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_app_resolution WHERE action_id=?",action));
        var resolver=new WeChatAppReconciliation(db,profile,APP,wire(req->signedPayment(tx),Clock.systemUTC()),manager,
            ignored->new WeChatAppReconciliation.Envelope(notice.signed(),notice.body()));
        assertEquals(WeChatAppReconciliation.Result.PAID,resolver.reconcile(action));
        return new Paid(buyer,journal,a,tx,check,row,csv,ts);
    }

    @Test void onlyTheOriginalResolvedContractCanMatchAndNoBillCanSettleOrChangeAReview() throws Exception {
        var first=firstOrder();
        var a=first.attempt();
        var check=first.check();
        var tx=first.transaction();
        var journal=first.journal();
        long action=a.actionId(),order=a.orderId();
        String row=first.row(),csv=first.csv(),ts=first.time(),txid=tx.path("transaction_id").asText();
        db.update("UPDATE pay_config_version SET state='RETIRED' WHERE club_id=2 AND config_version=?",a.configVersion());
        var result=check.compare(day,Kind.TRADE_ALL);
        assertEquals(Problem.PAYMENT_SLICE_ONLY,result.reason());
        assertEquals(PAYMENT_COMPONENT_MATCH,result.state());
        assertEquals(1,result.rows());
        assertEquals(result,check.compare(day,Kind.TRADE_ALL));
        assertFalse(result.toString().contains(a.attemptNo()));
        assertFalse(result.toString().contains(txid));
        assertFalse(result.toString().contains(a.binding()));
        assertEquals(REVIEW,verifier(profile,csv.replace("19.90","19.91")).compare(day,Kind.TRADE_ALL).state());
        assertEquals(REVIEW,verifier(profile,csv.replace(a.binding(),"b".repeat(64))).compare(day,Kind.TRADE_ALL).state());
        assertEquals(REVIEW,verifier(profile,csv.replace(txid,"89009")).compare(day,Kind.TRADE_ALL).state());
        assertEquals(Problem.DISCOUNT,verifier(profile,csv.replace("`19.90,`0,`0,`0,`0","`19.90,`1,`0,`0,`0"))
            .compare(day,Kind.TRADE_ALL).reason());
        var included=String.join("\n",HEADER,row,refund(ts,txid,a.attemptNo(),a.binding()),TOTAL,
            line("2","19.90","1.23","0","0.11","19.90","1.23"));
        assertEquals(REVIEW,verifier(profile,included).compare(day,Kind.TRADE_ALL).state());
        var split=String.join("\n",SPLIT,split(ts,txid,"S"+order,"8101","分出","1.99",SP),SUM,line("1","1.99","0","0","0"));
        assertEquals(REVIEW,verifier(profile,split).compare(day,Kind.SHARING).state());
        // An extra signed terminal event after resolution must block a
        // component match even before a second reconciliation worker runs.
        var late=notice(tx,"transaction",true,key(),Instant.now().getEpochSecond());
        journal.notice(late.signed(),late.body());
        assertEquals(Problem.UNKNOWN_STATE,check.compare(day,Kind.TRADE_ALL).reason());
        var conflict=notice(tx.put("transaction_id","43"+action),"transaction",true,key(),Instant.now().getEpochSecond());
        assertEquals(Stage.REVIEW,journal.notice(conflict.signed(),conflict.body()));
        var unresolved=check.compare(day,Kind.TRADE_ALL);
        assertEquals(NOT_VERIFIABLE,unresolved.state());
        assertEquals(Problem.UNKNOWN_STATE,unresolved.reason());
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_resolution WHERE action_id=?",action));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_app_dispatch WHERE action_id=? AND state='REVIEW'",action));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_posting WHERE action_id=?",action));
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order_refund WHERE order_id=?",order));
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_wechat_profit_sharing WHERE order_id=?",order));
    }

    private WeChatAppPayments.Attempt inFlight(Paid first,int createdOffset) {
        // A different HTTP order and actual payment action. Reconstruct a
        // historical V020 in-flight lease without changing the process clock.
        long order=post(first.buyer(),"/api/v1/orders",Map.of("skuId",2101,"quantity",1)).path("orderId").asLong();
        post(first.buyer(),"/api/v1/pay/prepay",Map.of("orderId",order));
        assertNotEquals(first.attempt().orderId(),order);
        if(createdOffset==0) {
            var anchor=LocalDateTime.ofEpochSecond(first.attempt().expiresAt()-900,0,ZoneOffset.UTC);
            db.update("UPDATE trd_order SET created_at=? WHERE club_id=2 AND order_id=?",anchor,order);
            db.update("UPDATE payment_attempt SET created_at=? WHERE club_id=2 AND order_id=?",anchor.plusSeconds(1),order);
            long action=db.number("SELECT action_id FROM payment_attempt WHERE club_id=2 AND order_id=?",order);
            var attempt=first.journal().prepare(action);
            assertNotNull(first.journal().advance(action).launch());
            db.update("""
                UPDATE wx_app_dispatch SET revision=revision+1,next_check_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND
                WHERE club_id=2 AND action_id=?
                """,action);
            return attempt;
        }
        var midnight=day.atStartOfDay(ZONE).toInstant();
        var origin=LocalDateTime.ofInstant(midnight.plusSeconds(createdOffset),ZoneOffset.UTC);
        db.update("UPDATE trd_order SET created_at=? WHERE club_id=2 AND order_id=?",origin,order);
        db.update("UPDATE payment_attempt SET created_at=? WHERE club_id=2 AND order_id=?",origin.plusSeconds(1),order);
        var p=db.one("""
            SELECT p.action_id,p.attempt_no,p.amount_cents,o.customer_user_id
            FROM payment_attempt p JOIN trd_order o USING(club_id,order_id) WHERE p.club_id=2 AND p.order_id=?
            """,order);
        long action=Db.num(p,"action_id");
        var a=new WeChatAppPayments.Attempt(2,order,Db.num(p,"customer_user_id"),action,profile.version(),
            APP,SP,SUB,(String)p.get("attempt_no"),Db.num(p,"amount_cents"),origin.toEpochSecond(ZoneOffset.UTC)+900);
        db.update("""
            INSERT INTO wx_app_attempt(club_id,action_id,order_id,buyer_id,config_version,app_id,sp_mchid,
              sub_mchid,attempt_no,amount_cents,expires_at_s,binding) VALUES(2,?,?,?,?,?,?,?,?,?,?,UNHEX(?))
            """,action,order,a.buyerId(),profile.version(),APP,SP,SUB,a.attemptNo(),a.amountCents(),a.expiresAt(),a.binding());
        db.update("INSERT INTO wx_app_dispatch(club_id,action_id,state) VALUES(2,?,'READY')",action);
        db.update("""
            UPDATE wx_app_dispatch SET state='SENDING',revision=revision+1,next_check_at=?
            WHERE club_id=2 AND action_id=?
            """,origin.plusSeconds(2),action);
        return a;
    }

    @ParameterizedTest
    @ValueSource(ints={0,-899,-900})
    void omittedClosureAndLatePaymentCannotHideBehindAnotherPaidOrder(int createdOffset) throws Exception {
        var first=firstOrder();
        var check=first.check();
        assertEquals(PAYMENT_COMPONENT_MATCH,check.compare(day,Kind.TRADE_ALL).state());
        var a=inFlight(first,createdOffset);
        long action=a.actionId();
        var midnight=day.atStartOfDay(ZONE).toInstant();
        boolean overlaps=createdOffset>-900;
        assertEquals(overlaps?NOT_VERIFIABLE:PAYMENT_COMPONENT_MATCH,check.compare(day,Kind.TRADE_ALL).state());
        var tx=first.transaction().deepCopy().put("out_trade_no",a.attemptNo()).put("attach",a.binding())
            .put("trade_state","CLOSED");
        tx.remove(List.of("success_time","transaction_id"));
        tx.withObject("/amount").put("payer_total",0);
        var channel=wire(req->{
            assertEquals("GET",req.method());
            return signedPayment(tx);
        },Clock.systemUTC());
        var journal=new WeChatAppJournal(db,profile,new WeChatAppPayments(channel,APP,NOTIFY),manager);
        assertEquals(Stage.CLOSED_EVIDENCE,journal.advance(action).stage());
        var worker=new WeChatAppReconciliation(db,profile,APP,channel,manager,key->null);
        assertEquals(WeChatAppReconciliation.Result.CLOSED_UNPAID,worker.reconcile(action));
        assertEquals(PAYMENT_COMPONENT_MATCH,check.compare(day,Kind.TRADE_ALL).state());

        // Same-day real order, plus two boundary cases with a first
        // contradictory payment on yesterday's side of midnight.
        Instant observed=createdOffset==0?Instant.ofEpochSecond(a.expiresAt()-880):midnight.minusSeconds(1);
        tx.put("trade_state","SUCCESS").put("transaction_id","45"+action).put("success_time",observed.toString());
        tx.withObject("/amount").put("payer_total",1990);
        var late=notice(tx,"transaction",true,key(),Instant.now().getEpochSecond());
        assertEquals(Stage.REVIEW,journal.notice(late.signed(),late.body()));
        assertEquals(overlaps?NOT_VERIFIABLE:PAYMENT_COMPONENT_MATCH,check.compare(day,Kind.TRADE_ALL).state());

        // For the non-overlapping window dispatch still records yesterday.
        // Only the next receipt proves an omitted payment on today's bill.
        tx.put("transaction_id","46"+action).put("success_time",midnight.toString());
        var second=notice(tx,"transaction",true,key(),Instant.now().getEpochSecond());
        assertEquals(Stage.REVIEW,journal.notice(second.signed(),second.body()));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM wx_app_dispatch d JOIN wx_app_resolution r USING(club_id,action_id)
            WHERE d.club_id=2 AND d.action_id=? AND d.state='REVIEW' AND d.observed_paid_at=?
              AND r.outcome='CLOSED_UNPAID' AND r.paid_at IS NULL
            """,action,LocalDateTime.ofInstant(observed,ZoneOffset.UTC)));
        var result=check.compare(day,Kind.TRADE_ALL);
        assertEquals(NOT_VERIFIABLE,result.state());
        assertEquals(Problem.UNKNOWN_STATE,result.reason());
        assertEquals(WeChatAppReconciliation.Result.REVIEW,worker.reconcile(action));
        assertEquals(Problem.UNKNOWN_STATE,check.compare(day,Kind.TRADE_ALL).reason());
        assertEquals(1,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=2 AND action_id=? AND state='CLOSED'",action));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_posting WHERE action_id=?",action));
    }
}
