package cn.cangshuo.delta;

import java.util.Map;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DemoServiceTest extends HttpSuite {
    @Test void privateEvidenceAndComplaintClosureDoNotCreateRealLedgerEntries() throws Exception {
        db.update("""
            INSERT INTO usr_account(user_id,boss_short_id,age_status,password_hash,last_active_club_id)
            SELECT 97201,'85597201','ADULT_VERIFIED',password_hash,1 FROM usr_account WHERE user_id=107
            """);
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(97201,1,97201,'体验审核')");
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(97201,1,'DEMO_CASE','体验售后',JSON_ARRAY('demo.read','demo.approve'),JSON_ARRAY())
            """);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(1,97201,97201)");
        var merchant=login("85597201").merchant(1);
        db.update("""
            INSERT INTO usr_account(user_id,boss_short_id,age_status,password_hash,last_active_club_id)
            SELECT 97203,'85597203','ADULT_VERIFIED',password_hash,1 FROM usr_account WHERE user_id=107
            """);
        db.update("INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(1,97203,'','独立终审')");
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(97203,1,97203,'独立终审')");
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(97203,1,'FINAL_ONLY','独立终审',JSON_ARRAY('demo.refund.final'),JSON_ARRAY())
            """);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(1,97203,97203)");
        var officer=login("85597203").merchant(1);
        assertTrue(get(officer,DemoController.REVIEWS).isEmpty());
        var buyer=login("6942803").at(1);
        var pro=login("2598374").booster(1);
        var oid=post(buyer,DemoController.ORDERS,Map.of("skuId",1101,"quantity",1,"expectedCents",990)).get("orderId").asLong();
        String order=DemoController.ORDERS+"/"+oid,job=DemoController.JOBS+"/"+oid;
        post(buyer,order+"/confirm",null);
        post(pro,DemoController.HALL+"/"+oid+"/grab",null);
        var rid=post(buyer,order+"/replace",Map.of("reason","需要调整服务时间")).get("requestId").asLong();
        call(pro,"POST",job+"/complete",Map.of("detail","等待仲裁"),key(),40907);
        call(officer,"GET","/merchant-api/v1/demo/replacements",null,null,40302);
        call(officer,"POST","/merchant-api/v1/demo/replacements/"+rid+"/review",Map.of("approve",true,"reason","换人"),key(),40302);
        post(merchant,"/merchant-api/v1/demo/replacements/"+rid+"/review",Map.of("approve",false,"reason","已沟通，继续服务"));
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
            SELECT 1,97202,105,'EVIDENCE',mime_type,content FROM media_file WHERE club_id=1 AND media_id=11
            """);
        post(pro,job+"/complete",Map.of("detail","交付"));
        post(buyer,order+"/complaints",Map.of("reason","复核进度","evidenceMediaId",97202));
        call(buyer,"POST",order+"/accept",null,key(),40907);
        String path="/merchant-api/v1/demo/complaints/"+oid;
        assertEquals("OPEN",get(buyer,order+"/service").at("/complaint/state").asText());
        call(GUEST,"GET","/api/v1/club/media/1/97202",null,null,40400);
        call(officer.at(1),"GET","/api/v1/club/media/1/97202",null,null,40400);
        call(officer,"GET","/merchant-api/v1/demo/complaints",null,null,40302);
        call(officer,"GET",path+"/evidence",null,null,40302);
        call(officer,"POST",path+"/resolve",Map.of("reason","请求处理"),key(),40302);
        assertEquals(200,http.send(request(merchant,path+"/evidence").GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        post(merchant,path+"/resolve",Map.of("reason","核对图文进度，双方同意验收"));
        assertEquals("CLOSED",get(buyer,order+"/service").at("/complaint/state").asText());
        assertEquals("COMPLETED",post(buyer,order+"/accept",null).get("status").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=1 AND order_id=?",oid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order WHERE club_id=1 AND order_id=?",oid));
    }
}
