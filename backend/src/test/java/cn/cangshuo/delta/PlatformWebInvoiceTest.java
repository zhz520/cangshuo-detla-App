package cn.cangshuo.delta;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.YearMonth;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.context.annotation.Import({WeChatDayFixture.Observation.class,PlatformInvoiceTest.Period.class})
class PlatformWebInvoiceTest extends WeChatPaySuite {
    @DynamicPropertySource static void settings(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;

    static String testCopy(int rgb) throws Exception {
        var image=new BufferedImage(320,220,BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();
        try {graphics.setColor(new java.awt.Color(rgb)); graphics.fillRect(0,0,320,220);}
        finally {graphics.dispose();}
        var bytes=new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image,"png",bytes));
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    @Test void approvalIsNotIssuanceAndOnlyVerifiedPrivateCopiesCanBeRead() throws Exception {
        var day=new WeChatDayFixture(this,manager,settlement);
        day.complete();
        var users=new PlatformAdminFixture(this);
        var root=users.first();
        var reviewer=users.delegate(root,"FINANCE_CHECKER");
        var maker=users.delegate(root,"FINANCE_MAKER");
        var api=new FinanceWeb(this);
        var owner=login("3902785").merchant(2);
        String path="/merchant-api/v1/invoices";
        var request=call(owner,"POST",path,Map.of("period",YearMonth.from(day.day()).toString()),key(),200);
        var id=request.path("requestId").asText();
        String route="/finance/invoices/"+id;
        var decision=Map.of("approve",true,"discountReviewed",true,"reason","折扣和账期均已核对");
        var approved=api.post(reviewer.token(),route+"/review",
            Map.of("terms",decision,"currentPassword",reviewer.password()),key(),200);
        assertEquals("AWAITING_TAX_PROVIDER",approved.path("state").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM pcf_document"));
        var fields=new HashMap<String,Object>();
        fields.put("amountCents","60");
        fields.put("reference","010000005901");
        fields.put("mime","image/png");
        fields.put("checked",true);
        fields.put("file",testCopy(0x102033));
        var upload=Map.of("terms",fields,"currentPassword",maker.password());
        api.post(maker.token(),route+"/register",upload,key(),40907);
        fields.put("amountCents",request.path("amountCents").asText());
        fields.put("mime","image/jpeg");
        api.post(maker.token(),route+"/register",upload,key(),40000);
        fields.put("mime","image/png");
        var result=api.post(maker.token(),route+"/register",upload,key(),200);
        assertEquals("OFFLINE_DOCUMENT_REGISTERED",result.path("state").asText());
        var copy=api.get(reviewer.token(),"/finance/files/"+id,200);
        var bytes=Base64.getDecoder().decode(copy.path("file").asText());
        assertTrue(copy.path("digest").asText().equals(FinanceDocuments.hex(bytes)));
        assertEquals("image/jpeg",copy.path("mime").asText());
        assertEquals("OFFLINE_DOCUMENT_REGISTERED",get(owner,path).at("/items/0/state").asText());
        assertEquals(0,db.number("SELECT total_invoiced_cents FROM club_fee_rebate_account WHERE club_id=2"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM pcf_document"));
        assertThrows(DataAccessException.class,()->db.update("UPDATE pcf_invoice_review SET outcome='REJECTED'"));
    }
}
