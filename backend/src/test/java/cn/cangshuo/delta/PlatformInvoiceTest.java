package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import static org.junit.jupiter.api.Assertions.*;

@Import({WeChatDayFixture.Observation.class,PlatformInvoiceTest.Period.class})
class PlatformInvoiceTest extends WeChatPaySuite {
    @DynamicPropertySource static void settings(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;
    @TestConfiguration(proxyBeanMethods=false)
    static class Period {
        // Only move the month-close boundary; preserve signed UTC proof times.
        @Bean InvoiceBasis.Today close(){return ()->LocalDate.now(WeChatBill.ZONE).plusMonths(1);}
    }

    @Test void billBackedNetInvoiceNeedsIndependentReviewButNeverClaimsIssuance() throws Exception {
        var day=new WeChatDayFixture(this,manager,settlement);
        day.complete();
        var lab=new GovernanceFixture(this);
        var admins=new PlatformFixture(this);
        var api=new FinanceWeb(this);
        String maker=admins.login(lab.operator().id(),"BILLING_MAKER");
        String checker=admins.login(lab.operator().id(),"BILLING_CHECKER");
        var owner=login("3902785").merchant(2);
        String path="/merchant-api/v1/invoices",idem=key();
        var body=Map.of("period",YearMonth.from(day.day()).toString());
        var request=call(owner,"POST",path,body,idem,200);
        assertEquals("59",request.get("amountCents").asText());
        assertEquals(request,call(owner,"POST",path,body,idem,200));
        call(owner,"POST",path,body,key(),40907);
        var propose="/invoices/"+request.get("requestId").asText()+"/proposals";
        var first=api.post(maker,propose,Map.of("discountReviewed",true),key(),200);
        String review="/invoices/proposals/"+first.get("proposalId").asText()+"/review";
        api.post(maker,review,Map.of("approve",true),key(),40302);
        var result=api.post(checker,review,Map.of("approve",true),key(),200);
        assertEquals("AWAITING_TAX_PROVIDER",result.get("state").asText());
        assertEquals("AWAITING_TAX_PROVIDER",get(owner,path).at("/items/0/state").asText());
        assertEquals(0,db.number("SELECT total_invoiced_cents FROM club_fee_rebate_account WHERE club_id=2"));
        api.post(maker,propose,Map.of("discountReviewed",true),key(),40907);
    }
}
