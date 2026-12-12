package cn.cangshuo.delta;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DemoTest extends HttpSuite {
    @Test void isolatedTrade() {
        var buyer=login("6942803").at(1);
        var pro=login("2598374").booster(1);
        var a=login("3902785");
        var b=login("5371692");
        String path=DemoController.ORDERS;
        var item=Map.of("skuId",1101,"quantity",1,"expectedCents",990);
        call(a.at(2),"POST",path,item,key(),40203);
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
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(801,1,102,'甲'),(802,1,104,'乙'),(803,1,106,'履约人'),(804,1,105,'购买人')");
        db.update("INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json) VALUES(801,1,'AUDIT','审核',JSON_ARRAY('demo.review','demo.approve','demo.read'),JSON_ARRAY())");
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(1,801,801),(1,802,801),(1,803,801),(1,804,801)");
        try {
            var yes=Map.of("approve",true);
            call(buyer.merchant(1),"POST",review+"/cs-review",yes,key(),40905);
            call(pro.merchant(1),"POST",review+"/cs-review",yes,key(),40905);
            post(a.merchant(1),review+"/cs-review",yes);
            call(buyer.merchant(1),"POST",review+"/approve-online",yes,key(),40905);
            call(pro.merchant(1),"POST",review+"/approve-online",yes,key(),40905);
            call(a.merchant(1),"POST",review+"/approve-online",yes,key(),40905);
            post(b.merchant(1),review+"/approve-online",yes);
            assertEquals("REFUNDED",get(buyer,path+id).get("status").asText());
        } finally {
            db.update("DELETE FROM club_staff_role_rel WHERE club_id=1 AND role_id=801");
            db.update("DELETE FROM club_role WHERE club_id=1 AND role_id=801");
            db.update("DELETE FROM club_staff WHERE club_id=1 AND staff_id IN(801,802,803,804)");
        }
    }
}
