package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

class BoosterFlowTest extends HttpSuite {
    static final String P="/api/v1/player/";
    @Autowired BoosterTeam team;
    @Autowired BoosterShifts shifts;
    @Autowired TransactionTemplate tx;

    @org.junit.jupiter.api.AfterEach void removeFixtureAvailability() {
        // HTTP writes commit outside this test. Never list another case's fixture as an available teammate.
        db.update("""
            UPDATE club_player_profile SET work_duty_status='OFF_DUTY',next_duty_at=NULL
            WHERE club_id=2 AND user_id BETWEEN 96002 AND 96006 AND player_profile_id=user_id
            """);
    }

    private User person(int uid,boolean approved) {
        String shortId="853"+uid;
        db.update("""
            INSERT INTO usr_account(user_id,boss_short_id,age_status,password_hash,last_active_club_id)
            SELECT ?,?,'ADULT_VERIFIED',password_hash,2 FROM usr_account WHERE user_id=107
            """,uid,shortId);
        db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(2,?,'测试','测试账号')",uid);
        if(!approved)return login(shortId).at(2);
        db.update("INSERT INTO usr_player_global_busy_state(user_id) VALUES(?)",uid);
        db.update("""
            INSERT INTO club_player_profile(player_profile_id,club_id,user_id,stage_nickname,avatar_media_id,
                game,price_cents,level_id,work_duty_status,audit_status)
            VALUES(?,2,?,'排班测试',21,'战场',1990,1,'ON_DUTY','APPROVED')
            """,uid,uid);
        return login(shortId).booster(2);
    }
    @Test void lockedDispatchRevalidatesCurrentClubMembershipDutyAndSession() {
        var listener=person(96006,true);
        String path=P+"announcements/locked";
        var on=get(listener,path);
        assertTrue(on.path("on").asBoolean());
        assertTrue(on.path("remainingMs").asLong()>0);
        db.update("UPDATE usr_account SET last_active_club_id=1 WHERE user_id=96006");
        var stale=get(listener,path);
        assertFalse(stale.path("on").asBoolean());
        assertTrue(stale.path("offers").isEmpty());
        assertFalse(stale.has("remainingMs"));
        db.update("UPDATE usr_account SET last_active_club_id=2 WHERE user_id=96006");
        db.update("UPDATE club_member_binding SET member_status='BLOCKED' WHERE club_id=2 AND user_id=96006");
        assertFalse(get(listener,path).path("on").asBoolean());
        db.update("UPDATE club_member_binding SET member_status='JOINED' WHERE club_id=2 AND user_id=96006");
        db.update("UPDATE club_player_profile SET next_duty_at=UTC_TIMESTAMP(3) WHERE player_profile_id=96006");
        assertFalse(get(listener,path).path("on").asBoolean());
        db.update("UPDATE club_player_profile SET next_duty_at=NULL WHERE player_profile_id=96006");
        assertTrue(get(listener,path).path("on").asBoolean());
        post(listener.at(0),"/api/v1/account/logout",Map.of());
        call(listener,"GET",path,null,null,40100);
    }

    @Test void commitmentRequiresAdultAndOwnPrivateEvidence() throws Exception {
        var applicant=person(96001,false);
        db.update("""
            INSERT INTO club_invite_code(club_id,invite_code_display,invite_code_norm,target_role,max_uses,created_by)
            VALUES(2,'达人Test','达人TEST','BOOSTER',1,102)
            """);
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,voice_sec)
            VALUES(2,96001,96001,'STORE','image/png',X'01',NULL),(2,96002,96001,'STORE','audio/wav',X'02',9),
                  (2,96003,96001,'EVIDENCE','image/jpeg',X'03',NULL),(2,96004,107,'EVIDENCE','image/jpeg',X'04',NULL)
            """);
        String path=P+"applications";
        Map<String,Object> b=new HashMap<>(Map.of("code","达人tESt","name","青云","game","战场","rank","大师",
            "avatarId",96001,"voiceId",96002,"proofId",96004,"signedPledge",get(applicant,path).get("pledge").asText()));
        call(applicant,"POST",path,b,key(),40400);
        b.put("proofId",96003);
        db.update("UPDATE usr_account SET age_status='MINOR' WHERE user_id=96001");
        call(applicant,"POST",path,b,key(),40319);
        db.update("UPDATE usr_account SET age_status='ADULT_VERIFIED' WHERE user_id=96001");
        String key=key();
        var result=call(applicant,"POST",path,b,key,200);
        assertEquals(result,call(applicant,"POST",path,b,key,200));
        assertEquals(1,db.number("SELECT joined_count FROM club_invite_code WHERE invite_code_norm='达人TEST'"));
        String signed=db.one("SELECT signed_text FROM player_pledge WHERE club_id=2 AND user_id=96001").get("signed_text").toString();
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(signed.getBytes(StandardCharsets.UTF_8))),
            result.get("commitHash").asText());
        call(applicant.booster(2),"GET",P+"me",null,null,40301);
    }
    @Test void shiftsAndTeamRelayDoNotDoubleCountShares(){
        var head=person(96002,true);
        var ally=person(96003,true);
        var next=person(96004,true);
        long order=Db.id();
        db.update("""
            INSERT INTO trd_order(order_id,club_id,order_no,customer_user_id,order_mode,product_id,sku_id,
              product_snapshot_json,total_amount_cents,pay_amount_cents,platform_fee_rate_bps,order_status,paid_at)
            SELECT ?,2,?,107,'NORMAL',product_id,sku_id,JSON_OBJECT('title','协同单','name',name),
              price_cents,price_cents,600,'WAIT_GRAB',UTC_TIMESTAMP(3)-INTERVAL 10 MINUTE
            FROM product_sku WHERE club_id=2 AND sku_id=2103
            """,order,"CT"+order);
        var buyer=login("4893512");
        String open="/api/v1/orders/"+order+"/conversation";
        long room=post(buyer,open,null).path("conversationId").asLong();
        assertTrue(room>0);
        String chat="/api/v1/conversations/"+room;
        call(head.at(2),"POST",open,null,key(),40400);
        assertTrue(get(head,P+"announcements").toString().contains(Long.toString(order)));
        var locked=get(head,P+"announcements/locked");
        assertTrue(locked.path("on").asBoolean());
        var brief=java.util.stream.StreamSupport.stream(locked.path("offers").spliterator(),false)
            .filter(item->item.path("orderId").asLong()==order).findFirst().orElseThrow();
        assertTrue(brief.path("permitted").asBoolean());
        assertEquals(Set.of("orderId","permitted","assigned"),brief.properties().stream()
            .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()));
        call(head,"PUT",P+"duty-status",Map.of("status","OFF_DUTY"),key(),200);
        assertTrue(get(head,P+"announcements").get("offers").isEmpty());
        call(head,"PUT",P+"duty-status",Map.of("status","ON_DUTY"),key(),200);
        post(head,P+"hall/orders/"+order+"/grab",null);
        String path=P+"orders/"+order+"/";
        var invite=Map.of("playerId",96003,"shareBps",2500,"size",2);
        call(head,"POST",path+"teammates",Map.of("playerId",96003,"shareBps",7500,"size",2),key(),40000);
        post(head,path+"teammates",invite);
        call(head,"POST",path+"team/start",null,key(),40907);
        call(next,"GET",path+"team",null,null,40400);
        post(ally,path+"teammates/96003/decline",null);
        post(head,path+"teammates",invite);
        post(head,path+"teammates/96003/withdraw",null);
        call(ally,"POST",path+"teammates/96003/accept",null,key(),40907);
        post(head,path+"teammates",invite);
        post(ally,path+"teammates/96003/accept",null);
        call(ally.at(2),"GET",chat,null,null,40400);
        post(head,path+"team/start",null);
        String priorKey=key();
        var prior=Map.of("clientMessageId",key(),"body","协同开始");
        assertEquals(room,post(ally.at(2),open,null).path("conversationId").asLong());
        call(ally.at(2),"POST",chat+"/messages",prior,priorKey,200);
        long image=Db.id();
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
            SELECT 2,?,107,'CHAT',mime_type,content FROM media_file WHERE club_id=2 AND media_id=21
            """,image);
        post(buyer,chat+"/messages",Map.of("clientMessageId",key(),"mediaId",image));
        assertEquals(2,get(head.at(2),chat+"/messages").size());
        long request=post(ally,path+"replace-self",Map.of("reason","申请接力","retainedBps",4000,"targetId",96004)).get("requestId").asLong();
        call(head,"POST",path+"complete",Map.of("detail","待审核"),key(),40907);
        assertThrows(Api.Failure.class,()->tx.execute(s->team.review(2,request,96003,true,"不可自审")));
        assertThrows(Api.Failure.class,()->tx.execute(s->team.review(2,request,96004,false,"接力人不可审核")));
        tx.execute(s->team.review(2,request,102,true,"同意接力"));
        call(ally.at(2),"GET",chat+"/messages",null,null,40400);
        call(ally.at(2),"POST",chat+"/messages",prior,priorKey,40400);
        call(ally.at(2),"GET","/api/v1/club/media/2/"+image,null,null,40400);
        call(next.at(2),"GET","/api/v1/club/media/2/"+image,null,null,40400);
        assertTrue(get(next.at(2),chat+"/messages").isEmpty());
        assertEquals(room,post(next.at(2),open,null).path("conversationId").asLong());
        post(next.at(2),chat+"/messages",Map.of("body","接力","clientMessageId",key()));
        assertEquals(1,get(next.at(2),chat+"/messages").size());
        assertEquals(3,get(buyer,chat+"/messages").size());
        assertEquals(7500,db.number("SELECT SUM(share_bps) FROM order_player WHERE club_id=2 AND order_id=?",order));
        assertEquals(1000,db.number("SELECT share_bps FROM order_player WHERE club_id=2 AND order_id=? AND state='REPLACED'",order));
        assertEquals(0,db.number("SELECT active_serving_count FROM usr_player_global_busy_state WHERE user_id=96003"));
        assertEquals(1,db.number("SELECT active_serving_count FROM usr_player_global_busy_state WHERE user_id=96004"));
        call(ally,"POST",path+"progress",Map.of("detail","旧达人"),key(),40907);
        post(next,path+"progress",Map.of("detail","已接力"));
        long replace=post(head,path+"replace-all",Map.of("reason","重新指派","retainedBps",2000)).get("requestId").asLong();
        assertThrows(Api.Failure.class,()->tx.execute(s->team.review(2,replace,96003,true,"已被接替的成员不可审核")));
        tx.execute(s->team.review(2,replace,102,true,"同意复派"));
        assertEquals(0,db.number("SELECT SUM(active_serving_count) FROM usr_player_global_busy_state WHERE user_id IN (96002,96003,96004)"));
        call(next.at(2),"GET",chat,null,null,40400);
        db.update("UPDATE trd_order SET order_status='CANCELLED' WHERE club_id=2 AND order_id=?",order);
        assertTrue(get(buyer,chat).path("closed").asBoolean());
        call(buyer,"POST",chat+"/messages",prior,key(),40907);
        assertEquals(3,get(buyer,chat+"/messages").size());
    }
    @Test void weeklyPlanUsesStartDayForOvernightShift() {
        var plan=new BoosterShifts.Schedule(true,Set.of(1),"22:00","02:00");
        var start=LocalDateTime.of(2026,12,14,14,0);
        assertFalse(BoosterShifts.slot(plan,start.minusSeconds(1)).on());
        assertTrue(BoosterShifts.slot(plan,start).on());
        assertEquals(start.plusHours(4),BoosterShifts.slot(plan,start.plusHours(3)).nextUtc());
        assertFalse(BoosterShifts.slot(plan,start.plusHours(4)).on());
        assertTrue(BoosterShifts.quiet("01:00","23:00","08:00"));
        var user=person(96005,true);
        call(user,"PUT",P+"schedule",plan,key(),200);
        assertEquals("22:00",get(user,P+"schedule").get("start").asText());
        db.update("UPDATE club_player_profile SET next_duty_at=UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE WHERE player_profile_id=96005");
        assertFalse(get(user,P+"announcements").get("on").asBoolean());
        shifts.applyDue(2);
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_player_profile WHERE player_profile_id=96005 AND next_duty_at>UTC_TIMESTAMP(3)"));
        db.update("UPDATE club_player_profile SET deposit_required_cents=500 WHERE player_profile_id=96005");
        var deposit=post(user,P+"deposits/pay-prepay",null);
        assertEquals(500,deposit.get("amountCents").asLong());
        var refund=post(user,P+"deposits/"+deposit.get("depositId").asText()+"/refund-apply",null);
        assertEquals("WAIT_AUDIT",refund.get("status").asText());
        String cancel=P+"deposits/refunds/"+refund.get("refundId").asText()+"/cancel";
        post(user,cancel,null);
        call(user,"POST",cancel,null,key(),40907);
    }
}
