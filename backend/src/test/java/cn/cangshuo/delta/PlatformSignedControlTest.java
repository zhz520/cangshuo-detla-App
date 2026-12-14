package cn.cangshuo.delta;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.GovernanceFixture.*;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class PlatformSignedControlTest extends HttpSuite {
    @DynamicPropertySource static void settings(DynamicPropertyRegistry r) {
        GovernanceFixture.configure(r);
        PlatformFinanceReadTest.financeSettings(r);
    }
    private final GovernanceFixture lab=new GovernanceFixture(this);
    private final PlatformFixture admins=new PlatformFixture(this);
    private final FinanceWeb api=new FinanceWeb(this);
    private String grant(Operator maker,Map<String,String> c,boolean promotion) throws Exception {
        String token=sign("operator",maker.sub(),c);
        if(promotion)db.update("""
            INSERT INTO promo_grant(token_digest,actor,club_id,promoter_id,operation,target_id,expires_at)
            VALUES(UNHEX(?),?,NULL,91,'CERTIFY',91,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,sha(token),maker.id());
        else db.update("""
            INSERT INTO gov_grant(token_digest,actor,club_id,operation,target_id,expires_at)
            VALUES(UNHEX(?),?,2,?,?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,sha(token),maker.id(),c.get("operation"),c.get("target"));
        return token;
    }
    private String signed(Operator op,String path,String key,Map<String,String> values,boolean promo) throws Exception {
        var c=new HashMap<>(values);
        c.put("webPath",FinanceWeb.ROOT+path);c.put("webMethod","POST");c.put("webKey",sha(key));
        return grant(op,c,promo);
    }
    private String preview(Operator op,String path,Map<String,String> claims,boolean promo) throws Exception {
        var g=new Grant("/platform-api/v1"+path,grant(op,claims,promo),null);
        return lab.call(g,200).get("snapshot").asText();
    }
    @Test void paymentDraftRequiresDirectOperatorAndCannotActivateWithoutProvider() throws Exception {
        var maker=lab.operator();var checker=lab.operator();
        var author=admins.login(maker.id(),"FINANCE_MAKER");
        var other=admins.login(lab.operator().id(),"FINANCE_MAKER");
        var finance=admins.login(checker.id(),"FINANCE_CHECKER");
        var c=new HashMap<>(PaymentGovernanceTest.TERMS);
        c.putAll(Map.of("operation","PAY_DRAFT","target","2","club","2","snapshot","PREVIEW"));
        String path="/clubs/2/payment-config-versions",key=key();
        c.put("snapshot",preview(maker,path,c,false));
        String proof=signed(maker,path,key,c,false);
        var headers=Map.of("X-Operator-Proof",proof);
        api.call(author,path,null,key,Map.of(),40100);
        api.call(other,path,null,key,headers,40302);
        api.call(author,path,null,key(),headers,40302);
        api.call(author,path.replace("/2/","/3/"),null,key,headers,40302);
        api.call(author,path,null,key,Map.of("X-Operator-Proof",proof,"Origin",base()),40302);
        api.call(author,path,null,key,Map.of("X-Operator-Proof",proof,"X-Forwarded-For","127.0.0.1"),40302);
        lab.call(new Grant("/platform-api/v1"+path,proof,key),40302);
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_decision"));
        var result=api.call(author,path,null,key,headers,200);
        assertEquals(result,api.call(author,path,null,key,headers,200));
        var rows=api.get(author,"/clubs/2/payments",200);
        assertFalse(rows.toString().contains(c.get("credential")));
        assertFalse(rows.toString().contains(c.get("receiver")));
        assertEquals(1,db.number("SELECT COUNT(*) FROM gov_decision WHERE operation='PAY_DRAFT'"));
        var confirm=new HashMap<>(Map.of("operation","ACTIVATE","target","2","club","2","snapshot","PREVIEW"));
        String activate=path+"/2/activate",idem=key();
        confirm.put("snapshot",preview(checker,activate,confirm,false));
        var finalProof=Map.of("X-Operator-Proof",signed(checker,activate,idem,confirm,false));
        api.call(author,activate,null,idem,finalProof,40302);
        api.call(finance,activate,null,idem,finalProof,40203);
        assertEquals(1,db.number("SELECT config_version FROM pay_config_version WHERE club_id=2 AND state='ACTIVE'"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_decision WHERE operation='ACTIVATE'"));
        db.update("UPDATE gov_grant SET revoked_at=UTC_TIMESTAMP(3) WHERE token_digest=UNHEX(?)",sha(proof));
        api.call(author,path,null,key,headers,40302);
        api.call(finance,activate,null,idem,finalProof,40302);
        db.update("UPDATE gov_grant SET revoked_at=NULL WHERE token_digest=UNHEX(?)",sha(proof));
        db.update("UPDATE plat_web_admin SET roles_json=JSON_ARRAY('FINANCE_READER') WHERE actor=?",maker.id());
        api.call(finance,activate,null,idem,finalProof,40302);
        db.update("UPDATE plat_web_admin SET roles_json=JSON_ARRAY('FINANCE_MAKER') WHERE actor=?",maker.id());
        api.call(finance,activate,null,idem,finalProof,40302);
    }

    @Test void promoterRequiresExactIndependentReceiptAndOnlyThenAllowsDualPolicyApproval() throws Exception {
        String identity=sha(key());
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=108",identity);
        db.update("""
            UPDATE plat_promoter SET user_id=108,tax_id_or_idcard_hash=?,promoter_status='PENDING_AUDIT',
              settlement_channel='PERSONAL_TAX_WITHHOLD' WHERE promoter_id=91
            """,identity);
        var op=lab.operator();
        String checker=admins.login(op.id(),"PARTNER_CHECKER");
        String maker=admins.login(lab.operator().id(),"PARTNER_MAKER");
        String path="/promotions/91/certify",idem=key();
        var c=new HashMap<>(Map.of("operation","CERTIFY","target","91","club","0","snapshot","PREVIEW",
            "month",YearMonth.now(WeChatBill.ZONE).toString(),"amount","0","tax","0","promoter","91"));
        c.put("snapshot",preview(op,path,c,true));
        var token=signed(op,path,idem,c,true);
        var headers=new HashMap<>(Map.of("X-Operator-Proof",token));
        api.call(checker,path,null,idem,headers,40100);
        c.putAll(Map.of("purpose","PROMOTER_CERTIFY","result","SUCCESS","evidence",sha(key())));
        headers.put("X-Promotion-Proof",sign("signature","92",c));
        api.call(checker,path,null,idem,headers,40302);
        headers.put("X-Promotion-Proof",sign("signature","91",c));
        var receipt=api.call(checker,path,null,idem,headers,200);
        assertEquals(receipt,api.call(checker,path,null,idem,headers,200));
        assertEquals(1,db.number("SELECT COUNT(*) FROM promo_decision WHERE operation='CERTIFY'"));
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=102",sha(key()));
        db.update("""
            UPDATE club_tenant SET promoter_invite_code='LOCAL91',promoter_bind_is_lifetime=0,
              promoter_bind_expire_at=UTC_TIMESTAMP(3)+INTERVAL 2 MONTH WHERE club_id=2
            """);
        db.update("""
            INSERT INTO club_tenant(club_id,club_code,club_name,license_type,company_name,unified_credit_code,
              license_image_private_key,legal_person_name,owner_user_id,promoter_id,promoter_invite_code,
              promoter_bind_expire_at,club_status)
            VALUES(4,'EXP','已到期','TEST','已到期','TEST04','','主体',106,91,'LOCAL91',
              UTC_TIMESTAMP(3)-INTERVAL 1 DAY,'ACTIVE')
            """);
        var buyer=login("4893512").at(2);
        var item=Map.of("skuId",2101,"quantity",1);
        long order=post(buyer,"/api/v1/orders",item).get("orderId").asLong();
        var policy=Map.of("levelId","1","customBps",2650,"customLifetime",true);
        api.post(maker,"/promoters/91/proposals",policy,key(),40906);
        post(buyer,"/api/v1/orders/"+order+"/cancel",Map.of());
        var stale=api.post(maker,"/promoters/91/proposals",policy,key(),200);
        db.update("UPDATE club_tenant SET promoter_bind_expire_at=UTC_TIMESTAMP(3)+INTERVAL 1 MONTH WHERE club_id=2");
        api.post(checker,"/promoters/proposals/"+stale.get("proposalId").asText()+"/review",Map.of("approve",true),key(),40907);
        var req=api.post(maker,"/promoters/91/proposals",policy,key(),200);
        db.update("UPDATE trd_order SET refund_pending_cents=1 WHERE club_id=2 AND order_id=?",order);
        api.post(checker,"/promoters/proposals/"+req.get("proposalId").asText()+"/review",Map.of("approve",true),key(),40906);
        db.update("UPDATE trd_order SET refund_pending_cents=0 WHERE club_id=2 AND order_id=?",order);
        api.post(checker,"/promoters/proposals/"+req.get("proposalId").asText()+"/review",Map.of("approve",true),key(),200);
        assertEquals(2650,db.number("SELECT custom_share_of_fee_bps FROM plat_promoter WHERE promoter_id=91"));
        assertEquals(1,db.number("SELECT promoter_bind_is_lifetime FROM club_tenant WHERE club_id=2 AND promoter_bind_expire_at IS NULL"));
        assertEquals(0,db.number("SELECT promoter_bind_is_lifetime FROM club_tenant WHERE club_id=4"));
        var change=api.post(maker,"/promoters/91/proposals",
            Map.of("levelId","1","customBps",2650,"customLifetime",false),key(),200);
        api.post(checker,"/promoters/proposals/"+change.get("proposalId").asText()+"/review",Map.of("approve",true),key(),200);
        assertEquals(1,db.number("SELECT promoter_bind_is_lifetime FROM club_tenant WHERE club_id=2"));
        var level=Map.of("code","START","name","标准","shareBps",2300,"lifetime",false,"months",12);
        api.post(maker,"/levels/1/proposals",level,key(),200);
        long inFlight=post(buyer,"/api/v1/orders",item).get("orderId").asLong();
        post(buyer,"/api/v1/pay/prepay",Map.of("orderId",inFlight));
        db.update("UPDATE fin_action SET state='UNKNOWN' WHERE order_id=? AND kind='PAY'",inFlight);
        db.update("UPDATE trd_order SET order_status='CANCELLED' WHERE club_id=2 AND order_id=?",inFlight);
        api.post(maker,"/promoters/91/proposals",policy,key(),40906);
        api.post(maker,"/levels/1/proposals",level,key(),40906);
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_posting"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM promo_decision WHERE operation='PAY'"));
    }

    @Test void aNativeGrantCannotBeRebrandedAsAWebMakerReceipt() throws Exception {
        var who=lab.operator();
        var admin=admins.login(who.id(),"FINANCE_MAKER");
        var c=new HashMap<>(PaymentGovernanceTest.TERMS);
        c.putAll(Map.of("operation","PAY_DRAFT","target","2","club","2","snapshot","PREVIEW"));
        String path="/clubs/2/payment-config-versions",idem=key();
        c.put("snapshot",preview(who,path,c,false));
        lab.call(new Grant("/platform-api/v1"+path,grant(who,c,false),idem),200);
        api.call(admin,path,null,idem,Map.of("X-Operator-Proof",signed(who,path,idem,c,false)),40900);
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_web_receipt WHERE actor=?",who.id()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM gov_decision WHERE operation='PAY_DRAFT'"));
    }
    @Test void combinedLocalProfilesStillRouteExceptionReaderByExactQuery() throws Exception {
        var req=HttpRequest.newBuilder(URI.create(base()+PlatformFinanceRead.EXCEPTIONS+"?clubId=2&day=2024-02-01"))
            .header("X-Client-Type","PLATFORM_WEB").header("X-Club-Id","2").header("Authorization","Bearer invalid");
        var response=http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(40100,json.readTree(response.body()).get("code").asInt());
        var actor=lab.operator();
        var preview=lab.grant(actor,"PROPOSE",99,2,"PREVIEW");
        lab.call(new Grant(PlatformGovernance.CASE,preview.token(),null),40400);
    }
}
