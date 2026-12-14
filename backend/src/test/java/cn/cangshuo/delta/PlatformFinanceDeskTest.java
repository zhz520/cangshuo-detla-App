package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

final class FinanceWeb {
    static final String ROOT="/platform-api/v1/ops";
    private final HttpSuite suite;
    FinanceWeb(HttpSuite suite){this.suite=suite;}
    JsonNode get(String user,String path,int expected) throws Exception {return call(user,path,null,null,Map.of(),expected);}
    JsonNode post(String user,String path,Object body,String key,int expected) throws Exception {
        return call(user,path,body,key,Map.of(),expected);
    }
    JsonNode call(String user,String path,Object body,String idem,Map<String,String> headers,int expected) throws Exception {
        var req=HttpRequest.newBuilder(URI.create(suite.base()+ROOT+path))
            .header("X-Client-Type","PLATFORM_WEB").header("Authorization","Bearer "+user);
        headers.forEach(req::header);
        if(idem!=null)req.header("Idempotency-Key",idem);
        if(body!=null)req.header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(suite.json.writeValueAsBytes(body)));
        else if(idem!=null)req.POST(HttpRequest.BodyPublishers.noBody());
        var response=suite.http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        var node=suite.json.readTree(response.body());
        assertEquals(expected,node.path("code").asInt(),path+" "+node.path("message"));
        assertEquals(expected==200?200:expected/100,response.statusCode());
        return node.path("data");
    }
}

class PlatformFinanceDeskTest extends HttpSuite {
    private final GovernanceFixture lab=new GovernanceFixture(this);
    private final PlatformFixture admins=new PlatformFixture(this);
    private final FinanceWeb api=new FinanceWeb(this);
    @DynamicPropertySource static void settings(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}

    @Test void namedQueuesDoNotReturnProviderConfigurationAndMissingBillsCannotPass() throws Exception {
        var reader=admins.login(lab.operator().id(),"FINANCE_READER");
        for(String path:List.of("/intakes","/clubs","/clubs/2/payments","/closures","/fees","/ledger?clubId=2",
            "/exceptions?clubId=2","/invoices","/levels","/promoters","/settlements","/fees/proposals",
            "/invoices/proposals","/promoters/proposals","/levels/proposals")) {
            var node=api.get(reader,path,200);
            assertFalse(node.toString().matches(".*(LOCAL-2|local-only|local-app|credential_ref|kms://|_cipher).*"),path);
        }
        var daily=api.get(reader,"/checks?clubId=2",200);
        assertEquals(9,daily.at("/audit/checks").size());
        assertNotEquals("PASS",daily.at("/audit/result").asText());
        assertTrue(api.get(reader,"/clubs",200).at("/items/0/clubId").isTextual());
        api.get(reader,"/fees?page=0",40000);
        api.get(reader,"/checks?clubId=1",40400);
        api.get(reader,"/clubs/2/payments",200);
        api.get(admins.login(lab.operator().id(),"OPERATIONS_READER"),"/clubs",40302);
        api.post(reader,"/levels/0/proposals",Map.of(),key(),40302);
        api.get(login("3902785").token(),"/clubs",40100);
    }

    @Test void separatePeopleRecheckVersionsAndNoMerchantOrUnsignedChannelBypass() throws Exception {
        var operator=lab.operator();
        String maker=admins.login(operator.id(),"FINANCE_MAKER");
        String checker=admins.login(lab.operator().id(),"FINANCE_CHECKER");
        String target="/fees/3/proposals";
        api.post(maker,target,Map.of("feeBps",800),key(),40203);
        db.update("UPDATE club_tenant SET wechat_pay_enabled=0 WHERE club_id=3");
        api.post(maker,target,Map.of("feeBps",650.5),key(),40000);
        api.post(maker,target,Map.of("feeBps",650,"receiver","fake"),key(),40000);
        api.post(maker,target,Map.of("feeBps",650),null,40002);
        String key=key();
        var approval=Map.of("approve",true);
        var request=api.post(maker,target,Map.of("feeBps",650),key,200);
        assertEquals(request,api.post(maker,target,Map.of("feeBps",650),key,200));
        api.post(maker,target,Map.of("feeBps",651),key,40900);
        String path="/fees/proposals/"+request.get("proposalId").asText()+"/review";
        api.post(maker,path,approval,key(),40302);
        assertThrows(DataAccessException.class,()->db.update("""
            INSERT INTO ops_review(proposal_id,maker,checker,decision) VALUES(?,?,?,'APPROVED')
            """,request.get("proposalId").asLong(),operator.id(),operator.id()));
        var old=api.post(maker,target,Map.of("feeBps",701),key(),200);
        assertNull(db.one("SELECT custom_fee_rate_bps FROM club_tenant WHERE club_id=3").get("custom_fee_rate_bps"));
        String idem=key();
        var answer=api.post(checker,path,approval,idem,200);
        assertEquals("APPROVED",answer.get("state").asText());
        assertEquals(answer,api.post(checker,path,approval,idem,200));
        api.post(checker,path,approval,key(),40907);
        api.post(checker,"/fees/proposals/"+old.get("proposalId").asText()+"/review",approval,key(),40907);
        assertEquals(650,db.number("SELECT custom_fee_rate_bps FROM club_tenant WHERE club_id=3"));
        assertEquals(0,db.number("SELECT wechat_pay_enabled FROM club_tenant WHERE club_id=3"));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM club_fee_rate_audit WHERE club_id=3 AND old_fee_rate_bps IS NULL AND new_fee_rate_bps=650
            """));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM club_fee_rate_audit WHERE club_id=3"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM ops_review WHERE proposal_id=?",
            request.get("proposalId").asLong()));
        assertThrows(DataAccessException.class,()->db.update("UPDATE ops_proposal SET maker_revision=2 WHERE proposal_id=?",
            request.get("proposalId").asLong()));
        var next=api.post(maker,target,Map.of("feeBps",660),key(),200);
        db.update("UPDATE gov_operator SET revoked_at=UTC_TIMESTAMP(3) WHERE actor=?",operator.id());
        api.post(checker,"/fees/proposals/"+next.get("proposalId").asText()+"/review",approval,key(),40302);
        assertEquals(650,db.number("SELECT custom_fee_rate_bps FROM club_tenant WHERE club_id=3"));
    }

    @Test void levelCreationDoesNotRetroactivelyAssignOrCertifyAnUnsignedPromoter() throws Exception {
        String maker=admins.login(lab.operator().id(),"PARTNER_MAKER");
        String checker=admins.login(lab.operator().id(),"PARTNER_CHECKER");
        String levels="/levels/0/proposals";
        var data=Map.of("code","STRATEGIC","name","战略合作伙伴","shareBps",3000,"lifetime",true,"months",12);
        var invalid=new HashMap<String,Object>(data); invalid.put("shareBps",3301);
        api.post(maker,levels,invalid,key(),40000);
        var p=api.post(maker,levels,data,key(),200);
        var path="/levels/proposals/"+p.get("proposalId").asText()+"/review";
        var id=p.get("targetId").asText();
        api.post(checker,path,Map.of("approve",true),key(),200);
        assertEquals(3000,db.number("SELECT share_of_platform_fee_bps FROM plat_promoter_level WHERE level_id=?",id));
        assertEquals(1,db.number("SELECT level_id FROM plat_promoter WHERE promoter_id=91"));
        api.post(maker,"/promoters/91/proposals",Map.of("levelId",id,"customBps",2600,"customLifetime",true),key(),40302);
        assertEquals(0,db.number("SELECT COUNT(*) FROM promo_decision"));
    }

    @Test void ownerCannotChooseAnInvoiceAmountOrInvoiceAnUnverifiedMonth() {
        var owner=login("3902785").merchant(2);
        String path="/merchant-api/v1/invoices";
        assertTrue(get(owner,path).get("items").isEmpty());
        call(owner,"POST",path,Map.of("period","2024-01","amountCents","1"),key(),40000);
        call(owner,"POST",path,Map.of("period","2024-13"),key(),40000);
        call(owner,"POST",path,Map.of("period","2024-01"),key(),40906);
        call(login("5371692").merchant(2),"POST",path,Map.of("period","2024-01"),key(),40302);
        assertEquals(0,db.number("SELECT COUNT(*) FROM ops_invoice_request"));
    }
}
