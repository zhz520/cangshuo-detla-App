package cn.cangshuo.delta;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.context.annotation.Import({WeChatDayFixture.Observation.class,PlatformInvoiceTest.Period.class})
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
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

    private static byte[] pdfCopy() {
        StringBuilder data=new StringBuilder("%PDF-1.4\n");
        var objects=List.of("<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] >>");
        var offsets=new ArrayList<Integer>();
        for(var object:objects) {
            offsets.add(data.length());
            data.append(offsets.size()).append(" 0 obj\n").append(object).append("\nendobj\n");
        }
        int start=data.length();
        data.append("xref\n0 4\n0000000000 65535 f \n");
        for(int offset:offsets)data.append(String.format(Locale.ROOT,"%010d 00000 n \n",offset));
        data.append("trailer\n<< /Size 4 /Root 1 0 R >>\nstartxref\n").append(start).append("\n%%EOF\n");
        return data.toString().getBytes(StandardCharsets.US_ASCII);
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void approvalIsNotIssuanceAndOnlyVerifiedPrivateCopiesCanBeRead(boolean pdf) throws Exception {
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
        byte[] original=null;
        if(pdf) {
            var enc=Base64.getEncoder();
            original=pdfCopy();
            fields.put("mime","application/pdf");
            var bad=original.clone();
            bad[0]='!';
            fields.put("file",enc.encodeToString(bad));
            api.post(maker.token(),route+"/register",upload,key(),40000);
            byte[] truncated=Arrays.copyOf(original,original.length-7);
            fields.put("file",enc.encodeToString(truncated));
            api.post(maker.token(),route+"/register",upload,key(),40000);
            fields.put("file",enc.encodeToString(new byte[1_048_577]));
            api.post(maker.token(),route+"/register",upload,key(),41300);
            fields.put("mime","image/svg+xml");
            fields.put("file",enc.encodeToString(original));
            api.post(maker.token(),route+"/register",upload,key(),40000);
            fields.put("mime","application/pdf");
            assertEquals(0,db.number("SELECT COUNT(*) FROM pcf_document"));
        }
        var terms=new FinanceDocuments.Upload((String)fields.get("mime"),(String)fields.get("file"),
            (String)fields.get("reference"),(String)fields.get("amountCents"),
            com.fasterxml.jackson.databind.node.BooleanNode.TRUE);
        var candidate=FinanceDocuments.decodeInvoice(terms);
        var originalIntent=new ArrayList<>(List.of(FinanceDocuments.hex(candidate.source()),
            FinanceDocuments.hex(candidate.stored()),GovernanceKeys.sha(terms.reference()),terms.amountCents()));
        if(pdf)originalIntent.add("application/pdf");
        assertEquals(originalIntent,candidate.intent());
        String idem=key();
        var result=api.post(maker.token(),route+"/register",upload,idem,200);
        assertEquals(result,api.post(maker.token(),route+"/register",upload,idem,200));
        var otherFormat=Map.of("mime",pdf?"image/png":"application/pdf",
            "file",pdf?testCopy(0x102033):Base64.getEncoder().encodeToString(pdfCopy()),
            "amountCents",terms.amountCents(),"reference",terms.reference(),"checked",true);
        api.post(maker.token(),route+"/register",
            Map.of("terms",otherFormat,"currentPassword",maker.password()),idem,40900);
        assertEquals("OFFLINE_DOCUMENT_REGISTERED",result.path("state").asText());
        var copy=api.get(reviewer.token(),"/finance/files/"+id,200);
        var bytes=Base64.getDecoder().decode(copy.path("file").asText());
        assertTrue(copy.path("digest").asText().equals(FinanceDocuments.hex(bytes)));
        assertEquals(pdf?"application/pdf":"image/jpeg",copy.path("mime").asText());
        if(pdf) {
            assertNotNull(original);
            assertArrayEquals(original,bytes);
            assertEquals("invoice.pdf",copy.path("filename").asText());
            assertEquals(1,db.number("""
                SELECT COUNT(*) FROM pcf_document WHERE purpose='INVOICE' AND invoice_id=? AND club_id=2
                  AND content_type='application/pdf' AND source_digest=stored_digest AND stored_digest=UNHEX(?)
                """,id,FinanceDocuments.hex(original)));
            api.get(login("7539264").merchant(3).token(),"/finance/files/"+id,40100);
            var outsider=users.delegate(root,"OPERATIONS_READER");
            api.get(outsider.token(),"/finance/files/"+id,40302);
            var get=HttpRequest.newBuilder(URI.create(base()+FinanceWeb.ROOT+"/finance/files/"+id))
                .header("X-Client-Type","PLATFORM_WEB").header("Authorization","Bearer "+reviewer.token()).GET().build();
            var reply=http.send(get,HttpResponse.BodyHandlers.discarding());
            assertEquals(200,reply.statusCode());
            assertTrue(reply.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
            assertEquals("nosniff",reply.headers().firstValue("X-Content-Type-Options").orElse(""));
            assertTrue(reply.headers().firstValue("Content-Disposition").orElse("").startsWith("attachment;"));
            var publicGet=HttpRequest.newBuilder(URI.create(base()+"/media/public/invoice.pdf")).GET().build();
            assertEquals(404,http.send(publicGet,HttpResponse.BodyHandlers.discarding()).statusCode());
        }
        assertEquals("OFFLINE_DOCUMENT_REGISTERED",get(owner,path).at("/items/0/state").asText());
        assertEquals(0,db.number("SELECT total_invoiced_cents FROM club_fee_rebate_account WHERE club_id=2"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM pcf_document"));
        assertThrows(DataAccessException.class,()->db.update("UPDATE pcf_invoice_review SET outcome='REJECTED'"));
    }
}
