package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static org.junit.jupiter.api.Assertions.*;

/** No isolated effective-write opt-in: merchant and operator can record, not stop incoming trade. */
class MerchantOwnerRunoffPendingTest extends HttpSuite {
    @DynamicPropertySource static void gate(DynamicPropertyRegistry r) {
        String secret=sha(key());
        r.add("delta.account-key",()->secret);
        r.add("delta.lifecycle.owner-runoff-isolated-writes",()->false);
    }
    private JsonNode merchant(User u,String method,String path,Object body,String idem,int status) throws Exception {
        assertTrue(db.isolated(false));
        var request=request(u,"/merchant-api/v1/"+path).setHeader("X-Client-Type","MERCHANT_WEB")
            .header("Origin",base()).header("Content-Type","application/json");
        if(idem!=null)request.header("Idempotency-Key",idem);
        var response=http.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():
            HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(),HttpResponse.BodyHandlers.ofString());
        var result=json.readTree(response.body());
        assertEquals(status,result.path("code").asInt(),method+" "+path+" "+result.path("message"));
        assertEquals(status==200?200:status/100,response.statusCode());
        return WebFixtureCookies.merchantBody(result.path("data"),path,response);
    }
    @Test void actualOwnerConsentRecordsButDoesNotStopQuoteWithoutTrustedWriter() throws Exception {
        assertTrue(db.isolated(false));
        var platform=new PlatformAdminFixture(this);
        var actor=platform.accredit(platform.first());
        String platformPath="/ops/lifecycle/clubs/2/runoff",ownerPath="web/closure-ticket";
        var before=platform.api(actor.token(),platformPath,null,null,200);
        assertFalse(before.required("effectiveWrites").asBoolean());
        platform.api(actor.token(),platformPath,Map.of("action","START","revision",before.required("revision").asText(),
            "reason","隔离清偿受理","currentPassword",actor.password()),key(),200);
        var login=merchant(GUEST.merchant(0),"POST","auth/password-login",
            Map.of("shortId","3902785","password",LocalMysql.PASSWORD),key(),200);
        var owner=new User(login.required("token").asText(),2,"MERCHANT_MODE");
        var buyer=login("4893512");
        String quote="/api/v1/orders/quote";
        var item=Map.of("skuId",2103,"quantity",1);
        assertNotNull(post(buyer,quote,item));

        // The seed owner has rbac.manage but lacks the verified shop manager flag.
        merchant(owner,"GET",ownerPath,null,null,40302);
        String ownerFlag="""
            UPDATE club_staff SET is_super_manager=?
            WHERE club_id=2 AND staff_id=201 AND user_id=102 AND staff_status='ACTIVE' AND is_super_manager=?
              AND EXISTS(SELECT 1 FROM club_tenant WHERE club_id=2 AND owner_user_id=102
                         AND club_status='ACTIVE' AND is_official_demo=0)
            """;
        assertEquals(1,db.update(ownerFlag,1,0));
        try {
            var pending=merchant(owner,"GET",ownerPath,null,null,200);
            assertEquals("PENDING_OWNER",pending.required("status").asText());
            var approve=Map.of("action","ACCEPT","stopNewOrders",true,
                "revision",pending.required("revision").asText(),"currentPassword",LocalMysql.PASSWORD);
            String idem=key();
            var consent=merchant(owner,"POST",ownerPath+"/decision",approve,idem,200);
            assertEquals("PENDING_VERIFIED_OWNER",consent.required("status").asText());
            assertEquals(consent,merchant(owner,"POST",ownerPath+"/decision",approve,idem,200));
            assertEquals("PENDING_VERIFIED_OWNER",merchant(owner,"GET",ownerPath,null,null,200).required("status").asText());
            assertNotNull(post(buyer,quote,item));
            assertEquals(0,db.number("SELECT COUNT(*) FROM gov_close_request WHERE club_id=2"));
            long ticket=consent.required("ticketId").asLong();
            assertThrows(DataAccessException.class,()->db.update("""
                INSERT INTO gov_close_request(club_id,owner_user_id,key_digest,request_source,owner_ticket_id)
                VALUES(2,102,UNHEX(?),'OWNER_WEB',?)
                """,sha(key()),ticket));
            assertEquals(0,db.number("SELECT COUNT(*) FROM plat_lc_runoff WHERE club_id=2"));
            var held=platform.api(actor.token(),platformPath,null,null,200);
            assertEquals("ACTIVE",held.required("state").asText());
            assertTrue(held.required("ownerRecorded").asBoolean());
            platform.api(actor.token(),platformPath,Map.of("action","CHECK","revision",held.required("revision").asText(),
                "currentPassword",actor.password()),key(),50300);
            assertEquals(0,db.number("SELECT COUNT(*) FROM club_fee_rebate_ledger WHERE club_id=2 AND biz_type='CLOSE_EXPIRE'"));
        } finally {
            assertEquals(1,db.update(ownerFlag,0,1));
        }
        merchant(owner,"GET",ownerPath,null,null,40302);
    }
}
