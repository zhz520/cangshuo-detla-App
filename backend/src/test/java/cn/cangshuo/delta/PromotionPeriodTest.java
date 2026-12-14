package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.GovernanceFixture.*;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Import({WeChatDayFixture.Observation.class,PromotionPeriodTest.PeriodConfiguration.class})
class PromotionPeriodTest extends WeChatPaySuite {
    @DynamicPropertySource static void gov(DynamicPropertyRegistry r) {GovernanceFixture.configure(r);}
    @TestConfiguration(proxyBeanMethods=false)
    static class PeriodConfiguration {
        @Bean MonthEnd calendarAtTestBoundary() {return new MonthEnd();}
    }
    // Move only the isolated ledger period and close cut-off, not the receipt timestamps, operator TTLs or past ledger.
    static final class MonthEnd implements PlatformPromotion.Calendar {
        YearMonth month=YearMonth.now(WeChatBill.ZONE);
        public YearMonth current() { return month; }
    }
    @Autowired MonthEnd clock;
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;
    final GovernanceFixture ops=new GovernanceFixture(this);
    final String period=YearMonth.now(WeChatBill.ZONE).toString();
    long pid=91;

    record Action(Operator actor,String op,long target,long club,long amount,long tax) {}
    record Grant(String path,String token,String proof,String idem) {}
    private Grant grant(Action a,String digest,long proofAmount) throws Exception {
        return grant(a,digest,proofAmount,"SUCCESS");
    }
    private Grant grant(Action a,String digest,long proofAmount,String outcome) throws Exception {
        var claims=new HashMap<>(Map.of("operation",a.op(),"target",Long.toString(a.target()),"club",Long.toString(a.club()),
            "month",period,"amount",Long.toString(a.amount()),"tax",Long.toString(a.tax()),
            "promoter",Long.toString(pid),"snapshot",digest));
        var token=sign("operator",a.actor().sub(),claims);
        db.update("""
            INSERT INTO promo_grant(token_digest,actor,club_id,promoter_id,operation,target_id,expires_at)
            VALUES(UNHEX(?),?,NULLIF(?,0),?,?,?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,sha(token),a.actor().id(),a.club(),pid,a.op(),a.target());
        String path=PlatformPromotion.BASE+a.target()+"/"+a.op().toLowerCase(Locale.ROOT);
        if(digest.equals("PREVIEW"))return new Grant(path,token,null,null);
        claims.put("purpose","PROMOTER_"+a.op());
        claims.put("result",outcome);
        claims.put("currency","CNY");
        claims.put("paidCents",Long.toString(proofAmount-a.tax()));
        claims.put("amount",Long.toString(proofAmount));
        claims.put("evidence",sha(key()));
        return new Grant(path,token,sign("signature",Long.toString(pid),claims),key());
    }
    private JsonNode call(Grant g,int expected) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(base()+g.path()))
            .header("X-Client-Type","PLATFORM_WEB").header("Authorization","Bearer "+g.token());
        if(g.idem()!=null) {
            request.header("Idempotency-Key",g.idem()).POST(HttpRequest.BodyPublishers.noBody());
            if(g.proof()!=null)request.header("X-Promotion-Proof",g.proof());
        }
        var response=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        var result=json.readTree(response.body());
        assertEquals(expected,result.path("code").asInt(),g.path()+" "+result.path("message"));
        assertEquals(expected==200?200:expected/100,response.statusCode());
        return result.path("data");
    }
    private Grant issue(Action a) throws Exception {
        String digest=call(grant(a,"PREVIEW",0),200).path("snapshot").asText();
        return grant(a,digest,a.amount());
    }

    private void external() {
        String person=sha(key());
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=108",person);
        db.update("""
            UPDATE plat_promoter SET user_id=108,tax_id_or_idcard_hash=?,promoter_status='PENDING_AUDIT',
                settlement_channel='PERSONAL_TAX_WITHHOLD' WHERE promoter_id=91
            """,person);
    }

    @Test void merchantMayConvertOrInvoiceButNeverReceiveBothForTheSameRights() throws Exception {
        var finance=ops.operator();
        var other=ops.operator();
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=108",sha(key()));
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(308,3,108,'promoter')");
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(308,3,'PROMO','promoter',JSON_ARRAY('promo.manage'),JSON_ARRAY())
            """);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(3,308,308)");
        var merchant=login("7539264").merchant(3);
        String path="/merchant-api/v1/promoter/";
        pid=post(merchant,path+"apply",Map.of("code","TIDE023")).path("promoterId").asLong();
        call(issue(new Action(other,"CERTIFY",pid,3,0,0)),200);
        db.update("UPDATE club_tenant SET promoter_id=?,promoter_invite_code='TIDE023' WHERE club_id=2",pid);
        var partnerDay=new WeChatDayFixture(this,manager,settlement);
        long order=partnerDay.complete();
        call(issue(new Action(other,"FREEZE",order,2,2,0)),200);
        call(issue(new Action(finance,"RELEASE",order,2,2,0)),200);
        clock.month=clock.month.plusMonths(1);
        call(issue(new Action(finance,"SEAL",pid,2,0,0)),200);
        var rebate=Map.of("sourceClubId",2,"amountCents",7,"acknowledged",true);
        var request=post(merchant,path+"convert-to-rebate",rebate).path("requestId").asLong();
        String convert=path+"requests/"+request+"/post-rebate";
        call(merchant,"POST",convert,null,key(),40400);
        call(issue(new Action(finance,"REVIEW",request,2,7,0)),200);
        call(merchant,"POST",path+"convert-to-rebate",rebate,key(),40906);
        post(merchant,convert,Map.of());
        call(merchant,"POST",convert,null,key(),40400);
        assertEquals(7,db.number("SELECT available_rebate_cents FROM club_fee_rebate_account WHERE club_id=3"));
        long media=Db.id();
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count)
            VALUES(3,?,108,'EVIDENCE','image/png',0x0123,SHA2(0x0123,256),2)
            """,media);
        var invoice=Map.of("sourceClubId",2,"amountCents",5,"acknowledged",true,"invoiceMediaId",media);
        var bank=post(merchant,path+"surplus-cashout",invoice).path("requestId").asLong();
        call(issue(new Action(finance,"REVIEW",bank,2,5,0)),200);
        assertThrows(DataAccessException.class,()->db.update("UPDATE media_file SET content=0x0188 WHERE media_id=?",media));
        call(issue(new Action(other,"PAY",bank,2,5,0)),200);
        var detail=get(merchant,path+"dashboard");
        assertEquals(12,detail.at("/clubs/0/settledCents").asLong());
        assertEquals(0,detail.at("/clubs/0/payableCents").asLong());
        assertEquals("PASS",audit.inspect(2,partnerDay.day()).result());
        // An apparently balanced deduction with no authorized freeze and sanction is never a PASS.
        db.update("""
            INSERT INTO fin_promoter_commission_ledger(comm_id,promoter_id,club_id,order_id,event_type,
                platform_net_fee_base_cents,snapshot_share_bps,commission_delta_cents,settle_month,idempotency_key)
            VALUES(?,?,2,?,'COMPLIANCE_PENALTY_CLAWBACK',59,2000,-1,?,?)
            """,Db.id(),pid,order,clock.current().toString(),key());
        assertEquals("FAIL",audit.inspect(2,partnerDay.day()).checks().getLast().result());
    }

    @Test void signedPromotionPeriodWithPenaltyMatchesAllNineChecks() throws Exception {
        external();
        assertEquals(0,PromoterController.eligible(170,120,120));
        assertEquals(-60,PromoterController.eligible(60,120,120));
        var risk=ops.operator();
        var finance=ops.operator();
        var other=ops.operator();
        var self=ops.bind(108);
        call(grant(new Action(self,"CERTIFY",pid,0,0,0),"PREVIEW",0),40302);
        call(issue(new Action(other,"CERTIFY",pid,0,0,0)),200);
        var partnerDay=new WeChatDayFixture(this,manager,settlement);
        long order=partnerDay.complete();
        LocalDate day=partnerDay.day();
        var promoter=login("7539264").at(3);
        var claim=Map.of("sourceClubId",2,"amountCents",9,"acknowledged",true);
        String claims="/api/v1/promoter/settlements";
        String dashboard="/api/v1/promoter/dashboard";
        call(promoter,"POST",claims,claim,key(),40906);
        var freeze=new Action(risk,"FREEZE",order,2,3,0);
        call(grant(new Action(risk,"FREEZE",order,3,3,0),"PREVIEW",0),40302);
        call(issue(freeze),200);
        var frozen=audit.inspect(2,day);
        assertEquals(12,frozen.promoEarnedCents());
        assertEquals(12,frozen.promoFrozenCents());
        assertEquals(0,frozen.promoAvailableCents());
        assertEquals(0,frozen.promoPenaltyCents());
        assertEquals("PASS",frozen.result());
        call(grant(new Action(risk,"PENALTY",order,2,3,0),"PREVIEW",0),40302);
        var penalty=new Action(finance,"PENALTY",order,2,3,0);
        String digest=call(grant(penalty,"PREVIEW",0),200).path("snapshot").asText();
        var signed=grant(penalty,digest,3);
        call(new Grant(signed.path(),signed.token(),null,signed.idem()),40100);
        call(grant(penalty,digest,4),40302);
        assertEquals(0,audit.inspect(2,day).promoPenaltyCents());
        assertEquals(call(signed,200),call(signed,200));
        assertEquals(1,db.number("SELECT COUNT(*) FROM promo_decision WHERE operation='PENALTY'"));
        call(grant(penalty,"PREVIEW",0),40907);
        var close=new Action(finance,"SEAL",pid,2,0,0);
        call(grant(close,"PREVIEW",0),40907);
        clock.month=clock.month.plusMonths(1);
        call(issue(close),200);
        var monthly=get(promoter,dashboard).at("/statements/0");
        assertEquals(24,monthly.path("earnedCents").asLong());
        assertEquals(12,monthly.path("refundCents").asLong());
        assertEquals(3,monthly.path("penaltyCents").asLong());
        assertEquals(9,monthly.path("netCents").asLong());
        assertEquals(9,get(promoter,dashboard).at("/clubs/0/payableCents").asLong());
        assertThrows(DataAccessException.class,()->db.update("UPDATE promo_month SET penalty_cents=0 WHERE club_id=2"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM promo_decision WHERE operation='PENALTY'"));
        assertThrows(DataAccessException.class,()->db.update("""
            INSERT INTO fin_promoter_commission_ledger(comm_id,promoter_id,club_id,order_id,event_type,
                platform_net_fee_base_cents,snapshot_share_bps,commission_delta_cents,settle_month,idempotency_key)
            VALUES(?,91,2,?,'COMPLIANCE_PENALTY_CLAWBACK',59,2000,-1,?,?)
            """,Db.id(),order,period,key()));
        String idem=key();
        long request=call(promoter,"POST",claims,claim,idem,200).path("requestId").asLong();
        assertEquals(request,call(promoter,"POST",claims,claim,idem,200).path("requestId").asLong());
        call(promoter,"POST",claims,claim,key(),40906);
        call(grant(new Action(self,"REVIEW",request,2,9,1),"PREVIEW",0),40302);
        call(issue(new Action(finance,"REVIEW",request,2,9,1)),200);
        call(grant(new Action(finance,"PAY",request,2,9,1),"PREVIEW",0),40302);
        var release=new Action(other,"PAY",request,2,9,1);
        var payDigest=call(grant(release,"PREVIEW",0),200).path("snapshot").asText();
        call(grant(release,payDigest,9,"PENDING"),40302);
        call(grant(release,payDigest,9,"FAILED"),40302);
        var pay=grant(release,payDigest,9);
        assertEquals(call(pay,200),call(pay,200));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM merchant_promo_request WHERE club_id=2 AND request_id=?
              AND kind='WITHHOLD' AND state='PAID' AND amount_cents=9 AND tax_cents=1
            """,request));
        assertEquals(0,get(promoter,dashboard).at("/clubs/0/payableCents").asLong());
        assertEquals(9,get(promoter,dashboard).at("/clubs/0/settledCents").asLong());
        var report=audit.inspect(2,day);
        assertEquals(12,report.promoEarnedCents());
        assertEquals(3,report.promoPenaltyCents());
        assertEquals(9,report.promoNetCents());
        assertEquals(9,report.promoPaidCents());
        assertEquals(0,report.promoRecoveryCents());
        assertEquals(0,report.promoFrozenCents());
        assertEquals(9,report.checks().size());
        assertEquals("PASS",report.result(),report.checks().toString());
        assertTrue(report.checks().stream().allMatch(c->c.result().equals("PASS") && c.anomalies()==0));
        audit.save(2,day);
        assertEquals(9,db.number("""
            SELECT COUNT(*) FROM club_finance_check WHERE club_id=2 AND business_day=? AND result='PASS' AND anomaly_count=0
            """,day));
        System.out.println("Isolated promoter "+day+" earned="+report.promoEarnedCents()+" penalty="+report.promoPenaltyCents()
            +" net="+report.promoNetCents()+" paid="+report.promoPaidCents()+" "+report.checks());
        assertEquals("NOT_VERIFIABLE",audit.inspect(2,day.minusDays(1)).checks().getFirst().result());
        assertEquals(WeChatDayBook.Result.CONFLICT,partnerDay.ingest(true));
        assertEquals("FAIL",audit.inspect(2,day).result());

        // The next period's refund returns the remaining 59 cents. Only the 9 already paid
        // are recoverable: 12 commission clawback less 3 released on refund. Never reopen the seal.
        partnerDay.refundRemainder(order);
        var debt=audit.inspect(2,day);
        assertEquals("PASS",debt.checks().getLast().result());
        assertEquals(0,debt.promoEarnedCents());
        assertEquals(0,debt.promoPenaltyCents());
        assertEquals(0,debt.promoNetCents());
        assertEquals(9,debt.promoRecoveryCents());
        assertEquals(9,debt.promoPaidCents());
        assertEquals(9,db.number("SELECT net_cents FROM promo_month WHERE promoter_id=91 AND club_id=2 AND settle_month=?",period));
        assertEquals(-9,db.number("""
            SELECT SUM(commission_delta_cents) FROM fin_promoter_commission_ledger
            WHERE club_id=2 AND promoter_id=91 AND settle_month=?
            """,clock.current().toString()));
        assertEquals(3,db.number("""
            SELECT commission_delta_cents FROM fin_promoter_commission_ledger
            WHERE club_id=2 AND promoter_id=91 AND order_id=? AND event_type='PENALTY_RELEASE_ON_REFUND'
            """,order));
        call(promoter,"POST",claims,claim,key(),40906);
    }
}
