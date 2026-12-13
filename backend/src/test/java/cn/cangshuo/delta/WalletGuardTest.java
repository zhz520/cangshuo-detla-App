package cn.cangshuo.delta;

import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import static org.junit.jupiter.api.Assertions.*;

class WalletGuardTest extends HttpSuite {
    private static final String B="/api/v1/player/", W=B+"withdraws", M="/merchant-api/v1/withdraws/";
    @Autowired BoosterWallet wallet;

    private User player(String shortId,long uid,long profile,long available) {
        long club=uid==108?3:2;
        User u=login(shortId).booster(club);
        db.update("UPDATE usr_account SET real_name_cipher=?,verified_wechat_cipher=? WHERE user_id=?",
            wallet.seal("identity:"+uid,"测试实名"),wallet.seal("wechat:"+uid,"fixture"+uid),uid);
        call(u,"PUT",B+"payee",Map.of("name","测试实名","account","fixture"+uid),key(),200);
        assertEquals(1,db.update("""
            UPDATE club_player_profile SET withdrawable_cents=?,deposit_required_cents=0
            WHERE club_id=? AND player_profile_id=? AND user_id=?
            """,available,club,profile,uid));
        return u;
    }
    private record Result(String path,String key,int code,JsonNode data) {}
    private Callable<Result> submit(CyclicBarrier start,User u,String path,Object body) {
        return ()->{
            String k=key();
            var req=request(u,path).header("Content-Type","application/json").header("Idempotency-Key",k)
                .timeout(java.time.Duration.ofSeconds(15))
                .POST(body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
            start.await(5,TimeUnit.SECONDS);
            var response=http.send(req,HttpResponse.BodyHandlers.ofString());
            var result=json.readTree(response.body());
            return new Result(path,k,result.path("code").asInt(),result.path("data"));
        };
    }
    private Result race(User u,Object payout,String second,Object other) throws Exception {
        var start=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var attempts=pool.invokeAll(List.of(submit(start,u,W,payout),submit(start,u,second,other)),24,TimeUnit.SECONDS);
            var results=List.of(attempts.getFirst().get(),attempts.getLast().get());
            assertEquals(List.of(200,40906),results.stream().map(Result::code).sorted().toList());
            return results.stream().filter(x->x.code()==200).findFirst().orElseThrow();
        }
    }

    @Test void differentKeysFreezeOnceAndSameKeyReplaysOnlyItsOwnAmount() throws Exception {
        // The starting balance covers both requests; only the in-flight guard can reject the second.
        long amount=9_007_199_254_740_993L,balance=2*amount+4;
        var u=player("2598374",106,220,balance);
        var request=Map.of("amountCents",amount,"method","MANUAL");
        assertEquals(1,get(u,B+"earnings").path("minimumWithdrawCents").asLong());
        call(u,"POST",W,Map.of("amountCents",1.5,"method","MANUAL"),key(),40000);
        call(u,"POST",W,Map.of("amountCents",1,"method",1),key(),40000);
        call(u.booster(1),"POST",W,request,key(),40906);
        var winner=race(u,request,W,request);
        long id=winner.data().get("withdrawId").asLong();
        String canonical=B+"withdrawals";
        assertEquals(id,call(u,"POST",canonical,request,winner.key(),200).get("withdrawId").asLong());
        var detail=get(u,canonical+"/"+id);
        assertEquals("PENDING_AUDIT",detail.get("status").asText());
        assertEquals(amount,detail.get("amountCents").asLong());
        assertEquals(id,get(u,W+"/"+detail.get("withdrawNo").asText()).get("withdrawId").asLong());
        assertFalse(detail.has("payee_account_cipher"));
        call(u.booster(1),"GET",canonical+"/"+id,null,null,40400);
        call(login("5371692").booster(2),"GET",canonical+"/"+id,null,null,40400);
        call(u,"POST",W,Map.of("amountCents",1),winner.key(),40900);
        call(u,"POST",W,Map.of("amountCents",1),key(),40906);
        assertEquals(1,db.number("SELECT COUNT(*) FROM fin_player_withdraw WHERE club_id=2 AND player_profile_id=220"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=2 AND kind='WITHDRAW' AND order_id=?",id));
        var ledger=get(u,B+"earnings");
        assertTrue(ledger.get("pendingWithdrawal").asBoolean());
        assertEquals(amount,ledger.get("frozenCents").asLong());
        assertEquals(balance-amount,ledger.get("availableCents").asLong());
        var reviewer=login("3902785").merchant(2);
        post(reviewer,M+id+"/approve",Map.of("approve",false));
        assertEquals(balance,get(u,B+"earnings").get("availableCents").asLong());
        assertFalse(get(u,B+"earnings").get("pendingWithdrawal").asBoolean());
        // A historical pending record remains authoritative even if the balance is inconsistent.
        long old=Db.id();
        db.update("""
            INSERT INTO fin_player_withdraw(withdraw_id,club_id,withdraw_no,player_profile_id,player_user_id,
                apply_amount_cents,payee_channel,payee_real_name_cipher,payee_account_cipher,payout_method,withdraw_status)
            VALUES(?,2,?,220,106,1,'WECHAT','','','AUTO','AUTO_UNKNOWN')
            """,old,"W"+old);
        call(u,"POST",W,Map.of("amountCents",1,"method","MANUAL"),key(),40906);
        assertTrue(get(u,B+"earnings").get("pendingWithdrawal").asBoolean());
        assertEquals(balance,get(u,B+"earnings").get("availableCents").asLong());
    }

    @Test void inheritedDepositAndMinimumApplyBeforeWithdrawalAndRefundIsMutuallyExclusive() throws Exception {
        var u=player("5371692",104,210,5000);
        var request=Map.of("amountCents",299,"method","MANUAL");
        try {
            db.update("UPDATE club_tenant SET minimum_withdraw_cents=299,default_deposit_cents=500 WHERE club_id=2");
            db.update("UPDATE club_player_profile SET deposit_required_cents=-1 WHERE club_id=2 AND player_profile_id=210");
            var ledger=get(u,B+"earnings");
            assertEquals(299,ledger.get("minimumWithdrawCents").asLong());
            assertEquals(500,ledger.get("depositRequiredCents").asLong());
            assertFalse(ledger.get("depositReady").asBoolean());
            call(u,"POST",W,request,key(),40906);
            var deposit=post(u,B+"deposits/pay-prepay",null);
            String refund=B+"deposits/"+deposit.get("depositId").asText()+"/refund-apply";
            assertTrue(get(u,B+"earnings").get("depositReady").asBoolean());
            call(u,"POST",W,Map.of("amountCents",298,"method","MANUAL"),key(),40906);
            var waiting=post(u,refund,null);
            call(u,"POST",W,request,key(),40906);
            post(u,B+"deposits/refunds/"+waiting.get("refundId").asText()+"/cancel",null);
            var winner=race(u,request,refund,null);
            if(winner.path().equals(refund)) {
                assertEquals(0,get(u,B+"earnings").get("frozenCents").asLong());
                post(u,B+"deposits/refunds/"+winner.data().get("refundId").asText()+"/cancel",null);
                post(u,W,request);
            }
            call(u,"POST",refund,null,key(),40906);
            var frozen=get(u,B+"earnings");
            assertEquals(299,frozen.get("frozenCents").asLong());
            assertEquals(4701,frozen.get("availableCents").asLong());
            assertEquals("PAID",frozen.at("/deposit/status").asText());
        } finally {
            db.update("UPDATE club_tenant SET minimum_withdraw_cents=1,default_deposit_cents=0 WHERE club_id=2");
        }
    }

    @Test void inactiveAutoChannelCannotFreezeOrQueueFunds() {
        var u=player("7539264",108,310,500);
        // Separate shop, independently configured. Keep the order channel disabled in this test.
        db.update("UPDATE club_tenant SET wechat_pay_enabled=0 WHERE club_id=3");
        call(u,"POST",W,Map.of("amountCents",1,"method","AUTO"),key(),40203);
        assertFalse(get(u,B+"earnings").get("autoWithdrawalEnabled").asBoolean());
        assertEquals(0,get(u,B+"earnings").get("frozenCents").asLong());
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_player_withdraw WHERE club_id=3"));
    }
}
