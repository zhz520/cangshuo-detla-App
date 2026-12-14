package cn.cangshuo.delta;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;

class StaffHandoffTest extends HttpSuite {
    static final String M="/merchant-api/v1/",A="/api/v1/";
    @Autowired StaffHandoffs handoffs;
    @Autowired BoosterWallet wallet;

    @Test void assignedOnlyTransferThenLossOfAllStaffRightsAndDeferredDuty() {
        var owner=login("3902785").merchant(2);
        var recipient=login("5371692").merchant(2);
        var buyer=login("4893512");
        long room=post(buyer,A+"conversations",Map.of("channel","PRESALE")).get("conversationId").asLong();
        String customer=A+"conversations/"+room,staff=M+"conversations/"+room;
        var lockBody=Map.of("bossShortId","4893512");
        long lock=post(owner,M+"cs-locks",lockBody).path("lockId").asLong();
        String snapshot="SELECT cs_staff_id,locked_at,expire_at FROM cs_boss_lock_record WHERE club_id=2 AND lock_id=?";
        var before=db.one(snapshot,lock);
        post(buyer,customer+"/messages",Map.of("body","咨询","clientMessageId",key()));
        String read=key();
        call(owner,"POST",staff+"/read",Map.of("messageId",1),read,200);
        var targets=get(owner,staff+"/transfer-targets");
        assertEquals(1,targets.size());
        assertEquals(202,targets.at("/0/staffId").asLong());
        call(recipient,"GET",staff+"/transfer-targets",null,null,40400);
        call(owner.merchant(3),"GET",staff+"/transfer-targets",null,null,40302);
        call(owner,"POST",staff+"/transfer",Map.of("staffId",201),key(),40907);
        String transfer=key();
        for(int i=0;i<2;i++) assertTrue(call(owner,"POST",staff+"/transfer",Map.of("staffId",202),transfer,200)
                .path("transferred").asBoolean());
        call(owner,"GET",staff+"/messages",null,null,40400);
        call(owner,"POST",staff+"/read",Map.of("messageId",1),read,40400);
        assertEquals(1,get(recipient,staff+"/messages").size());
        post(recipient,staff+"/messages",Map.of("body","接手","clientMessageId",key()));
        assertEquals(2,get(buyer,customer+"/messages").size());
        assertEquals(before,db.one(snapshot,lock));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM staff_handoff WHERE club_id=2 AND event_kind='TRANSFER' AND conversation_id=?
            AND previous_staff_id=201 AND next_staff_id=202 AND attribution_lock_id=?
            """,room,lock));
        call(recipient,"POST",M+"cs-locks",lockBody,key(),40902);

        // Give the second employee just the additional finance role in this synthetic fixture.
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(98201,2,'CLAIMANT','提现审核',JSON_ARRAY('withdraw.approve'),JSON_ARRAY())
            """);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,202,98201)");
        var player=login("2598374").booster(2);
        db.update("UPDATE usr_account SET real_name_cipher=?,verified_wechat_cipher=? WHERE user_id=106",
            wallet.seal("identity:106","测试实名"),wallet.seal("wechat:106","fixture106"));
        call(player,"PUT",A+"player/payee",Map.of("name","测试实名","account","fixture106"),key(),200);
        db.update("UPDATE club_player_profile SET withdrawable_cents=1 WHERE club_id=2 AND player_profile_id=220");
        long withdrawal=post(player,A+"player/withdrawals",Map.of("amountCents",1,"method","MANUAL")).get("withdrawId").asLong();
        String claim=M+"withdraws/"+withdrawal+"/claim";
        post(recipient,claim,null);
        db.update("""
            INSERT INTO merchant_shift(club_id,staff_id,start_at,end_at)
            VALUES(2,202,UTC_TIMESTAMP(3)+INTERVAL 1 DAY,UTC_TIMESTAMP(3)+INTERVAL 2 DAY)
            """);
        call(owner,"PUT",M+"staff/me/duty-status",Map.of("status","OFF_DUTY"),key(),200);
        call(owner,"POST",M+"staff/201/suspend",null,key(),40302);
        String suspension=key();
        for(int i=0;i<2;i++) {
            var result=call(owner,"POST",M+"staff/202/suspend",null,suspension,200);
            assertEquals("SUSPENDED",result.path("status").asText());
            assertEquals(2,result.path("pending").asInt());
        }
        assertEquals(0,db.number("SELECT COUNT(*) FROM club_staff_role_rel WHERE club_id=2 AND staff_id=202"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM merchant_shift WHERE club_id=2 AND staff_id=202 AND state='CANCELLED'"));
        call(recipient,"GET",staff+"/messages",null,null,40302);
        call(recipient,"POST",claim,null,key(),40302);
        handoffs.dispatch(2);
        assertEquals(0,db.number("SELECT COUNT(*) FROM staff_handoff WHERE club_id=2 AND next_staff_id=201"));
        call(owner,"PUT",M+"staff/me/duty-status",Map.of("status","ON_DUTY"),key(),200);
        handoffs.dispatch(2);
        handoffs.dispatch(2);
        assertEquals(2,get(owner,staff+"/messages").size());
        assertEquals(2,db.number("SELECT COUNT(*) FROM staff_handoff WHERE club_id=2 AND next_staff_id=201"));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM fin_player_withdraw WHERE club_id=2 AND withdraw_id=?
              AND withdraw_status='MANUAL_CLAIMED' AND manual_claim_staff_id=202
            """,withdrawal));
        assertEquals(1,db.number("SELECT frozen_withdraw_cents FROM club_player_profile WHERE club_id=2 AND player_profile_id=220"));
        assertEquals(before,db.one(snapshot,lock));
        call(owner,"POST",claim,null,key(),40907);
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM staff_handoff WHERE club_id=2 AND withdrawal_id=?",withdrawal));
        get(recipient.at(2),A+"conversations");
    }
}
