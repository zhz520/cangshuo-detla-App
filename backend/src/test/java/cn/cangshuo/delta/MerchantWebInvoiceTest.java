package cn.cangshuo.delta;

import java.net.http.HttpRequest;
import java.time.YearMonth;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import static org.junit.jupiter.api.Assertions.*;

@Import({WeChatDayFixture.Observation.class,PlatformInvoiceTest.Period.class})
class MerchantWebInvoiceTest extends WeChatPaySuite {
    @DynamicPropertySource static void settings(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;

    private static final String LOGIN="/merchant-api/v1/auth/password-login";
    private static final String REQUESTS="/merchant-api/v1/web/invoices";

    @Override HttpRequest.Builder request(User user,String path) {
        var b=super.request(user,path);
        if(path.equals(LOGIN)||path.equals(REQUESTS))b.setHeader("X-Client-Type","MERCHANT_WEB").header("Origin",base());
        return b;
    }

    @Test void theWebOwnerSubmitsOnceAgainstTheReconciledNetAmount() throws Exception {
        var day=new WeChatDayFixture(this,manager,settlement);
        day.complete();
        var result=post(GUEST.merchant(0),LOGIN,Map.of("shortId","3902785","password",LocalMysql.PASSWORD));
        var owner=new User(result.get("token").asText(),2,"MERCHANT_MODE");
        var body=Map.of("period",YearMonth.from(day.day()).toString());
        String idem=key();
        var receipt=call(owner,"POST",REQUESTS,body,idem,200);
        assertEquals("59",receipt.get("amountCents").textValue());
        assertEquals("PENDING",receipt.get("state").textValue());
        assertEquals(receipt,call(owner,"POST",REQUESTS,body,idem,200));
        call(owner,"POST",REQUESTS,Map.of("period","2024-01"),idem,40900);
        call(owner,"POST",REQUESTS,body,key(),40907);
        var rows=get(owner,REQUESTS).get("items");
        assertEquals(1,rows.size());
        assertEquals(receipt.get("requestId"),rows.at("/0/requestId"));
        assertEquals("PENDING",rows.at("/0/state").textValue());
        assertEquals(0,db.number("SELECT total_invoiced_cents FROM club_fee_rebate_account WHERE club_id=2"));
    }
}
