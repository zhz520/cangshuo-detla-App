package cn.cangshuo.delta;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;

class DemoTest extends HttpSuite {
    @Test void isolatedTrade() {
        for(long uid:List.of(97501L,97502L,97503L,97504L,97505L)) {
            db.update("""
                INSERT INTO usr_account(user_id,boss_short_id,age_status,password_hash,last_active_club_id)
                SELECT ?,?,'ADULT_VERIFIED',password_hash,1 FROM usr_account WHERE user_id=107
                """,uid,"855"+uid);
            db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(1,?,'',?)",uid,"体验"+uid);
            db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(?,1,?,'模拟审核')",uid,uid);
        }
        var buyer=login("85597501").at(1);
        var pro=login("2598374").booster(1);
        var a=login("85597502").merchant(1);
        var b=login("85597503").merchant(1);
        String path=DemoController.ORDERS;
        var item=Map.of("skuId",1101,"quantity",1,"expectedCents",990);
        call(login("3902785").at(2),"POST",path,item,key(),40203);
        call(login("8629041").at(1),"POST",path,item,key(),40319);
        assertEquals("DEMO_SIMULATED",post(buyer,path+"/quote",item).path("channel").asText());
        String k=key();
        var order=call(buyer,"POST",path,item,k,200);
        String id="/"+order.path("orderId").asText();
        assertEquals(order.path("orderId"),call(buyer,"POST",path,item,k,200).path("orderId"));
        post(buyer,path+id+"/confirm",Map.of());
        post(pro,DemoController.HALL+id+"/grab",Map.of());
        post(pro,DemoController.JOBS+id+"/complete",Map.of("detail","交付"));
        post(buyer,path+id+"/accept",Map.of());
        assertEquals(0,db.number("SELECT active_serving_count FROM usr_player_global_busy_state WHERE user_id=106"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order WHERE club_id=1 AND order_id=?",order.get("orderId").asLong()));
        var input=Map.of("amountCents",990,"reason","体验");
        var refund=post(buyer,path+id+"/refunds",input);
        call(buyer,"POST",path+id+"/refunds",input,key(),40905);
        String review=DemoController.REVIEWS+"/"+refund.path("refundId").asText();
        String first=review+"/cs-review",last=review+"/approve-online";
        long oid=order.get("orderId").asLong();
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(803,1,106,'履约人')");
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json) VALUES
            (801,1,'AUDIT','审核',JSON_ARRAY('demo.review','demo.approve','demo.read'),JSON_ARRAY()),
            (802,1,'FINAL_ONLY','独立终审',JSON_ARRAY('demo.refund.final'),JSON_ARRAY())
            """);
        db.update("""
            INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES
            (1,97501,801),(1,97502,801),(1,97503,802),(1,803,801),(1,97504,802),(1,97505,802)
            """);
        var yes=Map.of("approve",true);
        assertTrue(get(b,DemoController.REVIEWS).isEmpty());
        call(b,"POST",first,yes,key(),40302);
        call(b,"POST",last,yes,key(),40905);
        call(buyer.merchant(1),"POST",first,yes,key(),40905);
        call(pro.merchant(1),"POST",first,yes,key(),40905);
        assertEquals(1,get(a,DemoController.REVIEWS).get(0).get("canReview").asInt());
        post(a,first,yes);
        assertEquals(0,get(a,DemoController.REVIEWS).get(0).get("canReview").asInt());
        call(a,"POST",last,yes,key(),40302);
        db.update("UPDATE club_staff_role_rel SET role_id=801 WHERE club_id=1 AND staff_id=97503");
        call(b,"POST",last,yes,key(),40302);
        db.update("UPDATE club_staff_role_rel SET role_id=802 WHERE club_id=1 AND role_id=801");
        call(pro.merchant(1),"POST",last,yes,key(),40302);
        db.update("UPDATE club_player_profile SET work_duty_status='OFF_DUTY' WHERE club_id=1 AND user_id=106");
        call(pro.merchant(1),"POST",last,yes,key(),40302);
        // Retire the seed user's other-store player authorization in this isolated schema only.
        db.update("UPDATE club_player_profile SET audit_status='PENDING' WHERE club_id=2 AND user_id=106");
        db.update("""
            INSERT INTO club_player_profile(player_profile_id,club_id,user_id,stage_nickname,avatar_media_id,game,price_cents,audit_status)
            VALUES(97504,1,97504,'原履约',11,'峡谷',990,'APPROVED')
            """);
        db.update("""
            INSERT INTO player_team(club_id,order_id,demo_id,pool_bps,capacity,status)
            VALUES(1,?,?,6000,1,'RELEASED')
            """,oid,oid);
        db.update("""
            INSERT INTO player_team_member(club_id,order_id,player_profile_id,user_id,share_bps,status)
            VALUES(1,?,97504,97504,0,'REPLACED')
            """,oid);
        db.update("INSERT INTO demo_event(club_id,order_id,actor,event_type,detail) VALUES(1,?,97505,'SERVING','')",oid);
        for(var conflict:List.of(buyer.merchant(1),pro.merchant(1),a,login("85597504").merchant(1),login("85597505").merchant(1))){
            assertTrue(get(conflict,DemoController.REVIEWS).isEmpty());
            call(conflict,"POST",last,yes,key(),40905);
            call(conflict,"POST",last,Map.of("approve",false),key(),40905);
        }
        call(b.merchant(2),"POST",last,yes,key(),40302);
        call(b,"POST",last.replace("/demo/","/"),yes,key(),40302);
        call(b,"GET","/merchant-api/v1/refunds",null,null,40302);
        db.update("UPDATE club_staff SET is_super_manager=1 WHERE club_id=1 AND staff_id=97503");
        call(b,"POST",last,yes,key(),40302);
        db.update("UPDATE club_staff SET is_super_manager=0,work_duty_status='ON_DUTY' WHERE club_id=1 AND staff_id=97503");
        call(b,"GET",DemoController.REVIEWS,null,null,40302);
        call(b,"POST",last,yes,key(),40302);
        db.update("UPDATE club_staff SET work_duty_status='OFF_DUTY' WHERE club_id=1 AND staff_id=97503");
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(1,97503,801)");
        call(b,"GET",DemoController.REVIEWS,null,null,40302);
        call(b,"POST",last,yes,key(),40302);
        call(b,"GET","/merchant-api/v1/demo/complaints",null,null,40302);
        db.update("DELETE FROM club_staff_role_rel WHERE club_id=1 AND staff_id=97503 AND role_id=801");
        db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(2,97503,'','临时会员')");
        call(b,"POST",last,yes,key(),40302);
        db.update("UPDATE club_member_binding SET member_status='LEFT' WHERE club_id=2 AND user_id=97503");
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(805,2,97503,'私域财务')");
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(805,2,'FIN_CLONE','私域财务',JSON_ARRAY('finance.read','refund.approve'),JSON_ARRAY())
            """);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,805,805)");
        call(b,"GET",DemoController.REVIEWS,null,null,40302);
        call(b,"POST",last,yes,key(),40302);
        db.update("DELETE FROM club_member_binding WHERE club_id=2 AND user_id=97503");
        db.update("UPDATE club_staff SET staff_status='active' WHERE club_id=2 AND staff_id=805");
        call(b,"GET",DemoController.REVIEWS,null,null,40302);
        call(b,"POST",last,yes,key(),40302);
        db.update("UPDATE club_staff SET staff_status='INACTIVE' WHERE club_id=2 AND staff_id=805");
        assertThrows(DataAccessException.class,()->db.update("UPDATE club_tenant SET owner_user_id=97503 WHERE club_id=2"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM club_tenant WHERE club_id=2 AND owner_user_id=102"));
        db.update("""
            INSERT INTO club_player_profile(player_profile_id,club_id,user_id,stage_nickname,avatar_media_id,game,price_cents,audit_status)
            VALUES(97503,2,97503,'私域达人',21,'峡谷',990,'APPROVED')
            """);
        call(b,"GET",DemoController.REVIEWS,null,null,40302);
        call(b,"POST",last,yes,key(),40302);
        db.update("UPDATE club_player_profile SET audit_status='PENDING' WHERE club_id=2 AND user_id=97503");
        var queue=get(b,DemoController.REVIEWS);
        assertEquals(1,queue.size());
        var row=queue.get(0);
        assertEquals(refund.get("refundId"),row.get("refundId"));
        assertEquals(1,row.get("canReview").asInt());
        assertEquals(990,row.get("amountCents").asInt());
        assertFalse(row.has("reason") || row.has("evidenceMediaId") || row.has("buyer") || row.has("worker"));
        String same=key();
        var result=call(b,"POST",last,yes,same,200);
        assertEquals("RETURNED",result.get("refundStatus").asText());
        assertEquals(result,call(b,"POST",last,yes,same,200));
        assertTrue(get(b,DemoController.REVIEWS).isEmpty());
        call(b,"POST",last,yes,key(),40905);
        db.update("UPDATE club_staff SET staff_status='ACTIVE' WHERE club_id=2 AND staff_id=805");
        call(b,"POST",last,yes,same,40302);
        db.update("UPDATE club_staff SET staff_status='INACTIVE' WHERE club_id=2 AND staff_id=805");
        db.update("UPDATE club_player_profile SET audit_status='APPROVED' WHERE club_id=2 AND user_id=97503");
        call(b,"POST",last,yes,same,40302);
        db.update("UPDATE club_player_profile SET audit_status='PENDING' WHERE club_id=2 AND user_id=97503");
        db.update("UPDATE club_staff SET work_duty_status='ON_DUTY' WHERE club_id=1 AND staff_id=97503");
        call(b,"POST",last,yes,same,40302);
        db.update("DELETE FROM club_staff_role_rel WHERE club_id=1 AND staff_id=97503");
        call(b,"POST",last,yes,same,40302);
        assertEquals("REFUNDED",get(buyer,path+id).get("status").asText());
        assertEquals(1,db.number("SELECT COUNT(*) FROM demo_refund WHERE club_id=1 AND order_id=? AND first_uid=97502 AND final_uid=97503 AND status='RETURNED'",oid));
        assertEquals(1,db.number("SELECT COUNT(*) FROM demo_event WHERE club_id=1 AND order_id=? AND event_type='RETURNED'",oid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order WHERE club_id=1 AND order_id=?",oid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=1 AND order_id=?",oid));
    }
}
