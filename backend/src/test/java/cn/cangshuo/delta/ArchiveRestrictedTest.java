package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.HttpSuite.key;

// Use a separate real local schema, without the local payment adapter.
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@DirtiesContext
class ArchiveRestrictedTest {
    @DynamicPropertySource static void config(DynamicPropertyRegistry registry) {
        LocalMysql.configure(registry);
        registry.add("delta.local-pay",()->"false");
    }
    @LocalServerPort int port;
    @Autowired Db db;
    @Autowired ObjectMapper json;
    @Autowired Optional<LocalIsv> local;
    private static final String ARCHIVE="/api/v1/order-archive/2/",ORDER="/api/v1/orders/";
    private static final String RESOLVE="/merchant-api/v1/complaints/503/resolve";

    private void complaint(HttpSuite client,HttpSuite.User buyer,long order,String key,String text,int expected) throws Exception {
        String form="--test\r\nContent-Disposition: form-data; name=\"reason\"\r\n\r\n"+text+"\r\n--test--\r\n";
        var request=client.request(buyer,ORDER+order+"/complaints?scope=archive").header("Idempotency-Key",key)
            .header("Content-Type","multipart/form-data; boundary=test")
            .POST(HttpRequest.BodyPublishers.ofString(form)).build();
        var response=client.http.send(request,HttpResponse.BodyHandlers.ofString());
        assertEquals(expected,json.readTree(response.body()).path("code").asInt());
    }

    @Test void paidRestrictedOrdersRetainNonMonetaryReviewWithoutAnyPaymentAdapter() throws Exception {
        assertTrue(local.isEmpty());
        var client=new HttpSuite(){};
        client.port=port;client.db=db;client.json=json;
        var buyer=client.login("4893512").at(2);
        var manager=client.login("3902785").merchant(2);
        db.update("UPDATE club_member_binding SET member_status='BLOCKED' WHERE club_id=2 AND user_id=107");
        db.update("""
            UPDATE trd_order SET order_status='SERVING',settled_status='UNSETTLED',completed_at=NULL,
                paid_at=UTC_TIMESTAMP(3)-INTERVAL 13 MONTH WHERE club_id=2 AND order_id=503
            """);
        var detail=client.get(buyer,ARCHIVE+503);
        assertEquals("SERVING",detail.get("status").asText());
        assertFalse(detail.get("canApply").asBoolean());
        assertTrue(detail.get("canComplain").asBoolean());
        client.call(buyer,"GET",ORDER+503,null,null,40301);
        client.call(buyer,"POST",ORDER+"503/refunds?scope=archive",Map.of("amountCents",1,"reason","原路退"),key(),40907);
        complaint(client,manager.at(2),503,key(),"异人",40400);
        complaint(client,buyer.at(3),503,key(),"异店",40400);
        String attempt=key();
        complaint(client,buyer,503,attempt,"原单服务",200);
        complaint(client,buyer,503,attempt,"不同材料",40900);
        complaint(client,buyer,503,key(),"原单服务",40907);
        client.call(manager,"POST",RESOLVE,Map.of("reason","复核","refundCents",1),key(),40907);
        assertEquals("OPEN",client.get(buyer,ARCHIVE+503).get("complaintState").asText());
        client.post(manager,RESOLVE,Map.of("reason","复核"));
        assertTrue(client.get(buyer,ARCHIVE+503).get("canAppeal").asBoolean());
        client.call(manager.at(2),"POST",ORDER+"503/complaints/appeal",null,key(),40400);
        client.post(buyer,ORDER+"503/complaints/appeal",null);
        client.post(manager,RESOLVE,Map.of("reason","再次复核"));
        assertFalse(client.get(buyer,ARCHIVE+503).get("canAppeal").asBoolean());

        db.update("UPDATE club_member_binding SET member_status='BLOCKED' WHERE club_id=2 AND user_id=102");
        db.update("""
            UPDATE trd_order SET order_status='REFUNDED',refunded_online_cents=pay_amount_cents
            WHERE club_id=2 AND order_id=502
            """);
        var original=manager.at(2);
        var refunded=client.get(original,ARCHIVE+502);
        assertTrue(refunded.get("canComplain").asBoolean());
        assertFalse(refunded.get("canApply").asBoolean());
        db.update("UPDATE club_tenant SET club_status='SUSPENDED' WHERE club_id=2");
        assertFalse(client.get(original,ARCHIVE+502).get("canComplain").asBoolean());
        complaint(client,original,502,key(),"原单争议",40907);
        db.update("UPDATE club_tenant SET club_status='ACTIVE' WHERE club_id=2");
        complaint(client,original,502,key(),"原单争议",200);
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order_refund WHERE club_id=2 AND order_id IN (502,503)"));
    }
}
