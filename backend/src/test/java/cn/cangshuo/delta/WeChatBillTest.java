package cn.cangshuo.delta;

import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static cn.cangshuo.delta.WeChatBill.*;
import static cn.cangshuo.delta.WeChatPartnerFixture.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class WeChatBillTest {
    static final String HEADER="交易时间,公众账号ID,商户号,特约商户号,设备号,微信订单号,商户订单号,用户标识,交易类型,交易状态,付款银行,货币种类,"
        +"应结订单金额,代金券金额,微信退款单号,商户退款单号,退款金额,充值券退款金额,退款类型,退款状态,商品名称,商户数据包,手续费,费率,订单金额,申请退款金额,费率备注";
    static final String TOTAL="总交易单数,应结订单总金额,退款总金额,充值券退款总金额,手续费总金额,订单总金额,申请退款总金额";
    static final String SPLIT="分账时间,分账发起方,分账方,微信订单号,微信分账/回退单号,分账明细单号,商户分账/回退单号,订单金额,分账接收方,金额,业务类型,处理状态,分账描述,备注";
    static final String SUM="总条数,分账成功出资金,分账失败已转回分账方,解冻资金给分账方,分账回退资金";
    static final String LINK=WeChatV3.ORIGIN+"/v3/bill/downloadurl?token=opaque_local";
    static final String AT="2026-04-01 00:00:00",TX="420000123456780000",BIND="a".repeat(64);
    private static final LocalDate DAY=LocalDate.parse("2026-04-01");
    private static final Clock CLOCK=Clock.fixed(Instant.parse("2026-04-02T04:00:00Z"),ZoneOffset.UTC);
    private static final long NOW=CLOCK.instant().getEpochSecond();
    private static final Scope SCOPE=new Scope(2,3,APP,SP,SUB);

    static String line(String... cells) { return "`"+String.join(",`",cells); }
    static String pay(String ts,String tx,String action,String bind,String amount) {
        return line(ts,APP,SP,SUB,"",tx,action,"payer","APP","SUCCESS","bank","CNY",amount,"0","0","0",
            "0","0","","","private",bind,"0.12","0.60%",amount,"0","");
    }
    static String trade(String row,String amount) {
        return String.join("\r\n",HEADER,row,TOTAL,line("1",amount,"0","0","0.12",amount,"0"))+"\r\n";
    }
    static String refund(String ts,String tx,String action,String bind) {
        return line(ts,APP,SP,SUB,"",tx,action,"payer","APP","REFUND","bank","CNY","0","0","51009","R12",
            "1.23","0","ORIGINAL","SUCCESS","private",bind,"-0.01","0.60%","0","1.23","");
    }
    static String split(String ts,String tx,String order,String detail,String type,String amount,String receiver) {
        return line(ts,SP,SUB,tx,"51001",detail,order,"19.90",receiver,amount,type,"成功","说明","");
    }
    static byte[] manifest(byte[] bytes,String url) throws Exception {
        var sha1=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        return ("{ \"hash_value\":\""+sha1+"\",\"hash_type\":\"SHA1\",\"download_url\":\""+url+"\" }").getBytes(UTF_8);
    }
    static WeChatV3 signed(WireReply reply,Clock clock) {
        return wire(request->new WeChatV3.Response(reply.status(),reply.signed(),reply.body()),clock);
    }
    static WeChatBill.Files stream(byte[] bytes) {
        return request->new Download(200,request.uri(),new ByteArrayInputStream(bytes));
    }
    private final String row=pay(AT,TX,"P91",BIND,"19.90");
    private final String valid=trade(row,"19.90");

    private Verified read(String csv,Kind kind) throws Exception {
        var bytes=csv.getBytes(UTF_8);
        return fetch(signed(sign(200,manifest(bytes,LINK),NOW),CLOCK),stream(bytes),SCOPE,DAY,kind);
    }
    private void rejects(String csv,Problem reason) {
        assertEquals(reason,assertThrows(Unavailable.class,()->read(csv,Kind.TRADE_ALL)).reason);
    }
    private void denied(WireReply manifest,Files files,Problem reason) {
        var bad=assertThrows(Unavailable.class,()->fetch(signed(manifest,CLOCK),files,SCOPE,DAY,Kind.TRADE_ALL));
        assertEquals(reason,bad.reason);
        assertFalse(bad.toString().contains("opaque"));
    }

    @Test void bothRequestsAreSignedBeforeAnyLoopbackIOAndNoRedirectIsFollowed() throws Exception {
        byte[] bytes=valid.getBytes(UTF_8),manifest=manifest(bytes,LINK);
        WireReply response=sign(200,manifest,NOW);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var calls=new AtomicInteger();
        server.createContext("/v3/",exchange->{
            try(exchange) {
                int call=calls.incrementAndGet();
                byte[] body=call==1?manifest:bytes;
                if(call==1) response.headers().forEach((k,v)->exchange.getResponseHeaders().put(k,v));
                exchange.sendResponseHeaders(200,body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try(var client=HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).followRedirects(HttpClient.Redirect.NEVER).build()) {
            var wire=wire(req->{
                var call=local(server,req,"/v3/bill/tradebill?bill_date=2026-04-01&sub_mchid="+SUB+"&bill_type=ALL");
                var r=client.send(call,HttpResponse.BodyHandlers.ofByteArray());
                return new WeChatV3.Response(r.statusCode(),r.headers(),r.body());
            },CLOCK);
            var verified=fetch(wire,req->{
                var r=client.send(local(server,req,"/v3/bill/downloadurl?token=opaque_local"),HttpResponse.BodyHandlers.ofInputStream());
                return new Download(r.statusCode(),req.uri(),r.body());
            },SCOPE,DAY,Kind.TRADE_ALL);
            assertEquals(2,calls.get());
            assertEquals(WeChatV3.digest(manifest),verified.manifestSha256());
            assertEquals(WeChatV3.digest(bytes),verified.fileSha256());
            var entry=verified.entries().getFirst();
            assertEquals(1990,entry.amount());
            assertEquals(12,entry.fee());
            assertEquals(Instant.parse("2026-03-31T16:00:00Z").getEpochSecond(),entry.time());
            assertFalse((entry.toString()+verified+SCOPE).contains(TX));
        } finally { server.stop(0); }
    }

    private HttpRequest local(HttpServer server,WeChatV3.Request request,String path) {
        assertEquals("GET",request.method());
        assertTrue(request.uri().toASCIIString().equals(WeChatV3.ORIGIN+path));
        assertEquals(0,request.body().length);
        var matcher=Pattern.compile("([a-z_]+)=\"([^\"]+)\"").matcher(request.authorization());
        var fields=new HashMap<String,String>();
        while(matcher.find()) assertNull(fields.put(matcher.group(1),matcher.group(2)));
        assertTrue(SP.equals(fields.get("mchid")));
        assertEquals(String.valueOf(NOW),fields.get("timestamp"));
        try {
            var verifier=Signature.getInstance("SHA256withRSA");
            verifier.initVerify(issuer.getPublic());
            verifier.update(("GET\n"+path+"\n"+NOW+"\n"+fields.get("nonce_str")+"\n\n").getBytes(UTF_8));
            assertTrue(verifier.verify(Base64.getDecoder().decode(fields.get("signature"))));
        } catch(GeneralSecurityException ex) { throw new AssertionError(ex); }
        var local=URI.create("http://127.0.0.1:"+server.getAddress().getPort()+path);
        return HttpRequest.newBuilder(local).timeout(Duration.ofSeconds(3))
            .header("Authorization",request.authorization()).GET().build();
    }

    @Test void signatureAndEndpointAreMandatoryBeforeReadingEvenSignedErrorBodies() throws Exception {
        Files never=request->{ throw new AssertionError("unexpected download"); };
        var bytes=valid.getBytes(UTF_8);
        for(String bad:List.of("http://api.mch.weixin.qq.com/v3/bill/downloadurl?token=a",
            LINK+"&other=a",LINK+"#anchor",LINK.replace(".com/",".com.invalid/"),LINK.replace(".com/",".com@invalid/"),
            LINK.replace("downloadurl","../not"),LINK.replace(".com/",".com:443/"),LINK.replace("opaque","%0A")))
            denied(sign(200,manifest(bytes,bad),NOW),never,Problem.MANIFEST);
        denied(sign(400,"{\"code\":\"NO_STATEMENT_EXIST\"}".getBytes(UTF_8),NOW),never,Problem.MISSING_BILL);
        var error=sign(400,"{\"code\":\"STATEMENT_CREATING\"}".getBytes(UTF_8),NOW);
        denied(error,never,Problem.GENERATING);
        error.body()[0]=' ';
        denied(error,never,Problem.MANIFEST);
        var signed=sign(200,manifest(bytes,LINK),NOW);
        signed.body()[1]='\t';
        denied(signed,never,Problem.MANIFEST);
        denied(sign(200,manifest(bytes,LINK),NOW-300),never,Problem.MANIFEST);
    }

    @Test void signedManifestDoesNotAuthorizeRedirectHashMismatchOrOversize() throws Exception {
        var bytes=valid.getBytes(UTF_8);
        var reply=sign(200,manifest(bytes,LINK),NOW);
        denied(reply,r->new Download(302,r.uri(),new ByteArrayInputStream(bytes)),Problem.FILE);
        denied(reply,r->new Download(200,URI.create(LINK+"x"),new ByteArrayInputStream(bytes)),Problem.FILE);
        denied(reply,stream(valid.replace("19.90","19.91").getBytes(UTF_8)),Problem.DIGEST);
        denied(reply,stream(new byte[MAX_BYTES+1]),Problem.LIMIT);
    }

    @Test void timeRangeVersionEncodingAndUnprovenScopeFailClosed() throws Exception {
        var never=wire(req->{ throw new AssertionError("unexpected request"); },CLOCK);
        for(var day:List.of(DAY.plusDays(1),DAY.minusMonths(3))) {
            assertEquals(Problem.DATE,assertThrows(Unavailable.class,()->fetch(never,null,SCOPE,day,Kind.TRADE_ALL)).reason);
        }
        var wrong=new Scope(2,3,APP,SUB,SP);
        assertEquals(Problem.SCOPE,assertThrows(Unavailable.class,()->fetch(never,null,wrong,DAY,Kind.TRADE_ALL)).reason);
        byte[] bytes=valid.getBytes(UTF_8);
        var raw=new String(manifest(bytes,LINK),UTF_8);
        for(var changed:List.of(raw.replace("SHA1","SHA256"),raw.replace("{","{\"version\":1,"),
            raw.replace("{","{\"hash_type\":\"SHA1\",")))
            denied(sign(200,changed.getBytes(UTF_8),NOW),stream(bytes),Problem.MANIFEST);
        bytes[1]=(byte)0xff;
        denied(sign(200,manifest(bytes,LINK),NOW),stream(bytes),Problem.SHAPE);
    }

    @Test void exactSubjectDateTotalsAndShapeBeforeComparison() {
        rejects(valid.replace(APP,"wx1234"),Problem.SCOPE);
        rejects(valid.replace(SUB,SP),Problem.SCOPE);
        rejects(valid.replace(AT,"2026-04-02 00:00:00"),Problem.DATE);
        rejects(valid.replace("0.12","0.123"),Problem.SHAPE);
        rejects(valid.replace("19.90","1e2"),Problem.SHAPE);
        rejects(valid.replace("0.60%","0.605%"),Problem.SHAPE);
        rejects(valid.replace("0.60%","101%"),Problem.SHAPE);
        rejects(valid.replace("19.90","99999999999999999.99"),Problem.SHAPE);
        rejects(valid.replace(HEADER,HEADER+",未知"),Problem.UNSUPPORTED);
        rejects(valid.replace("private","a,b"),Problem.SHAPE);
        rejects(valid.replace("`bank","bank"),Problem.SHAPE);
        rejects(valid.replace(row,row+"\n"+row),Problem.DUPLICATE);
        rejects(valid.replace(row,row.replace("19.90","19.91")),Problem.TOTALS);
        rejects(valid.replace(row,row.replace("0.12","0.13")),Problem.TOTALS);
        rejects(valid+"\n",Problem.SHAPE);
        rejects(String.join("\n",HEADER,TOTAL,line("0","0","0","0","0","0","0")),Problem.EMPTY);
    }

    @Test void refundSharesPaymentTransactionButNotFinalityAndSplitUsesOwnSummaryAndReceiver() throws Exception {
        String both=String.join("\n",HEADER,row,refund(AT,TX,"P91",BIND),TOTAL,line("2","19.90","1.23","0","0.11","19.90","1.23"));
        assertEquals(Type.CUSTOMER_REFUND,read(both,Kind.TRADE_ALL).entries().getLast().type());
        rejects(both.replace("`P91,`payer,`APP,`REFUND","`P92,`payer,`APP,`REFUND"),Problem.SCOPE);
        String csv=String.join("\n",SPLIT,split(AT,TX,"S19","8101","分出","1.99",SP),
            split(AT,TX,"S19","8102","解冻","17.91",SUB),SUM,line("2","1.99","0","17.91","0"));
        var bytes=csv.getBytes(UTF_8);
        var response=sign(200,manifest(bytes,LINK.replace("bill/downloadurl","billdownload/file")),NOW);
        var verified=fetch(wire(req->{
            assertTrue(req.uri().toString().equals(WeChatV3.ORIGIN+"/v3/profitsharing/bills?bill_date=2026-04-01&sub_mchid="+SUB));
            return new WeChatV3.Response(200,response.signed(),response.body());
        },CLOCK),stream(bytes),SCOPE,DAY,Kind.SHARING);
        assertEquals(2,verified.entries().size());
        assertEquals(Problem.SCOPE,assertThrows(Unavailable.class,
            ()->read(csv.replace("8102,`S19","8102,`S20"),Kind.SHARING)).reason);
        assertEquals(Problem.TOTALS,assertThrows(Unavailable.class,
            ()->read(csv.replace("17.91","17.92"),Kind.SHARING)).reason);
        assertEquals(Problem.SCOPE,assertThrows(Unavailable.class,
            ()->read(csv.replace("`"+SP+",`1.99","`"+SUB+",`1.99"),Kind.SHARING)).reason);
        assertEquals(Problem.DUPLICATE,assertThrows(Unavailable.class,
            ()->read(csv.replace("8102","8101"),Kind.SHARING)).reason);
        assertEquals(Problem.TOTALS,assertThrows(Unavailable.class,
            ()->read(csv.replace("`2,`1.99","`2,`1.98"),Kind.SHARING)).reason);
    }
}
