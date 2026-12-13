package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.security.*;
import java.security.interfaces.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.regex.Pattern;
import static cn.cangshuo.delta.WeChatAppPayments.*;
import static cn.cangshuo.delta.WeChatPartnerFixture.*;
import static cn.cangshuo.delta.WeChatV3.Unconfirmed;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/** All wire traffic is redirected inside the fixture to one ephemeral IPv4 loopback listener. */
class WeChatAppPaymentsTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final long NOW=Instant.parse("2026-01-01T12:00:00Z").getEpochSecond();
    private static final Attempt ORDER=new Attempt(15,41,52,72,3,APP,SP,SUB,"P7009",5490,NOW+840);
    private static final Clock CLOCK=Clock.fixed(Instant.ofEpochSecond(NOW),ZoneOffset.UTC);
    private final AtomicInteger calls=new AtomicInteger();
    private final AtomicReference<Throwable> serverFailure=new AtomicReference<>();
    private final List<String> seen=new ArrayList<>();
    private HttpServer server;
    private WeChatAppPayments payments;
    private volatile WireReply reply;

    private WeChatV3 wire(WeChatV3.Transport transport) {
        return WeChatPartnerFixture.wire(transport,CLOCK);
    }

    private static void verifyPartner(String content,String value) throws Exception {
        var verifier=Signature.getInstance("SHA256withRSA");
        verifier.initVerify(issuer.getPublic());
        verifier.update(content.getBytes(UTF_8));
        assertTrue(verifier.verify(Base64.getDecoder().decode(value)));
    }

    @BeforeEach void start() throws Exception {
        var client=HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).followRedirects(HttpClient.Redirect.NEVER)
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).build();
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v3/",exchange->{
            try(exchange) {
                calls.incrementAndGet();
                String method=exchange.getRequestMethod(), path=exchange.getRequestURI().toASCIIString();
                String body=new String(exchange.getRequestBody().readAllBytes(),UTF_8);
                String auth=exchange.getRequestHeaders().getFirst("Authorization");
                assertTrue(auth.startsWith("WECHATPAY2-SHA256-RSA2048 "));
                var parts=Pattern.compile("([a-z_]+)=\"([^\"]+)\"").matcher(auth);
                Map<String,String> fields=new HashMap<>();
                while(parts.find()) assertNull(fields.put(parts.group(1),parts.group(2)));
                assertEquals("ABC123",fields.get("serial_no"));
                assertEquals(SP,fields.get("mchid"));
                assertEquals(Long.toString(NOW),fields.get("timestamp"));
                verifyPartner(method+"\n"+path+"\n"+NOW+"\n"+fields.get("nonce_str")+"\n"+body+"\n",fields.get("signature"));
                synchronized(seen) { seen.add(method+" "+path+"\n"+body); }
                var current=reply;
                current.headers().forEach((k,v)->exchange.getResponseHeaders().put(k,v));
                exchange.sendResponseHeaders(current.status(),current.body().length==0?-1:current.body().length);
                if(current.body().length>0) exchange.getResponseBody().write(current.body());
            } catch(Throwable t) { serverFailure.set(t); }
        });
        server.start();
        payments=new WeChatAppPayments(wire(request->{
            String relative=request.uri().toASCIIString().substring(WeChatV3.ORIGIN.length());
            assertTrue(request.uri().toASCIIString().startsWith(WeChatV3.ORIGIN+"/v3/"));
            URI local=URI.create("http://127.0.0.1:"+server.getAddress().getPort()+relative);
            HttpRequest call=HttpRequest.newBuilder(local).timeout(Duration.ofSeconds(4))
                .header("Authorization",request.authorization()).header("Content-Type","application/json")
                .method(request.method(),HttpRequest.BodyPublishers.ofByteArray(request.body())).build();
            var result=client.send(call,HttpResponse.BodyHandlers.ofByteArray());
            return new WeChatV3.Response(result.statusCode(),result.headers(),result.body());
        }),APP,NOTIFY);
        httpClient=client;
    }
    private HttpClient httpClient;

    @AfterEach void stop() {
        server.stop(0);
        httpClient.close();
        if(serverFailure.get()!=null) fail(serverFailure.get());
    }

    private String request(int index) {
        synchronized(seen) { return seen.get(index); }
    }
    private static ObjectNode success() {
        var tx=JSON.createObjectNode().put("sp_mchid",SP).put("sp_appid",APP).put("sub_mchid",SUB)
            .put("out_trade_no","P7009").put("transaction_id","420000000000000007").put("trade_type","APP")
            .put("trade_state","SUCCESS").put("success_time","2026-01-01T19:59:58+08:00").put("attach",ORDER.binding());
        tx.putObject("amount").put("total",5490).put("currency","CNY").put("payer_total",5100).put("payer_currency","CNY");
        return tx;
    }

    private static WireReply notice(ObjectNode tx,String aad,boolean validTag) throws Exception {
        return WeChatPartnerFixture.notice(tx,aad,validTag,"3254b047-b0b8-4318-a294-a82e038b1001",NOW);
    }

    @Test void signsExactAppBodyAndLaunchAndUsesOnlyAuthenticatedQuery() throws Exception {
        reply=sign(200,"{ \"prepay_id\" : \"wx1234\" }\n".getBytes(UTF_8),NOW);
        var prepay=payments.prepay(ORDER,"双人服务·第二规格");
        var other=new Attempt(15,42,52,73,3,APP,SP,SUB,"P7010",5490,NOW+840);
        assertThrows(Unconfirmed.class,()->prepay.signFor(other));
        var sdk=prepay.signFor(ORDER);
        assertEquals(SP,sdk.partnerId());
        assertEquals(APP,sdk.appId());
        assertEquals("Sign=WXPay",sdk.packageValue());
        assertEquals("wx1234",sdk.prepayId());
        verifyPartner(APP+"\n"+sdk.timeStamp()+"\n"+sdk.nonceStr()+"\nwx1234\n",sdk.sign());
        assertFalse(sdk.toString().contains("wx1234"));
        String[] lines=request(0).split("\n",2);
        assertEquals("POST /v3/pay/partner/transactions/app",lines[0]);
        var body=JSON.readTree(lines[1]);
        assertEquals(APP,body.path("sp_appid").asText());
        assertEquals(SP,body.path("sp_mchid").asText());
        assertEquals(SUB,body.path("sub_mchid").asText());
        assertEquals("P7009",body.path("out_trade_no").asText());
        assertEquals("双人服务·第二规格",body.path("description").asText());
        assertEquals(ORDER.expiresAt(),OffsetDateTime.parse(body.path("time_expire").asText()).toEpochSecond());
        assertEquals(NOTIFY.toString(),body.path("notify_url").asText());
        assertTrue(body.at("/settle_info/profit_sharing").booleanValue());
        assertEquals(5490,body.at("/amount/total").longValue());
        assertEquals("CNY",body.at("/amount/currency").textValue());
        assertEquals(success().path("attach"),body.path("attach"));
        reply=sign(200,JSON.writeValueAsBytes(success()),NOW);
        var evidence=payments.query(ORDER);
        assertEquals(Outcome.PAID,evidence.outcome());
        assertEquals("420000000000000007",evidence.transactionId());
        assertEquals(NOW-2,evidence.paidAt().getEpochSecond());
        assertNull(evidence.eventId());
        assertEquals("GET /v3/pay/partner/transactions/out-trade-no/P7009?sp_mchid="+SP+"&sub_mchid="+SUB+"\n",request(1));
    }

    @Test void acceptsSignedAeadCallbackOnlyForOriginalContractAndProvidesStableDeduplicationKey() throws Exception {
        WireReply event=notice(success(),"transaction",true);
        Original original=(sp,sub,no)->{
            assertEquals(SP,sp);
            assertEquals(SUB,sub);
            assertEquals("P7009",no);
            return ORDER;
        };
        var evidence=payments.paymentNotice(event.signed(),event.body(),original);
        assertEquals(Outcome.PAID,evidence.outcome());
        assertEquals("3254b047-b0b8-4318-a294-a82e038b1001",evidence.eventId());
        assertEquals(evidence,payments.paymentNotice(event.signed(),event.body(),original));
        assertEquals(64,evidence.bodyDigest().length());
        WireReply eventNoAad=notice(success(),null,true);
        assertEquals(Outcome.PAID,payments.paymentNotice(eventNoAad.signed(),eventNoAad.body(),original).outcome());
        var other=new Attempt(16,41,52,72,3,APP,SP,SUB,"P7009",5490,NOW+840);
        assertThrows(Unconfirmed.class,()->payments.paymentNotice(event.signed(),event.body(),(a,b,c)->other));
        var revised=new Attempt(15,41,52,72,4,APP,SP,SUB,"P7009",5490,NOW+840);
        assertThrows(Unconfirmed.class,()->payments.paymentNotice(event.signed(),event.body(),(a,b,c)->revised));
        assertThrows(Unconfirmed.class,()->payments.paymentNotice(event.signed(),event.body(),(a,b,c)->null));
        assertEquals(0,calls.get());
    }

    @Test void rejectsBeforeAnyUntrustedLookupOrConfirmation() throws Exception {
        WireReply event=notice(success(),"transaction",true);
        Original noLookup=(a,b,c)->{ throw new AssertionError("invalid notice must never route"); };
        byte[] changed=Arrays.copyOf(event.body(),event.body().length+1);
        changed[changed.length-1]=' ';
        assertThrows(Unconfirmed.class,()->payments.paymentNotice(event.signed(),changed,noLookup));
        WireReply failedMac=notice(success(),"transaction",false);
        assertThrows(Unconfirmed.class,()->payments.paymentNotice(failedMac.signed(),failedMac.body(),noLookup));
        for(long ts:List.of(NOW-300,NOW+300)) {
            var stale=sign(200,event.body(),ts);
            assertThrows(Unconfirmed.class,()->payments.paymentNotice(stale.signed(),event.body(),noLookup));
        }
        var badHeader=sign(200,event.body(),NOW);
        badHeader.headers().put("Wechatpay-Serial",List.of("PUB_KEY_ID_999"));
        assertThrows(Unconfirmed.class,()->payments.paymentNotice(badHeader.signed(),event.body(),noLookup));
        badHeader.headers().put("Wechatpay-Serial",List.of(KEY_ID,KEY_ID));
        assertThrows(Unconfirmed.class,()->payments.paymentNotice(badHeader.signed(),event.body(),noLookup));
        var wrongType=notice(success().put("trade_state","NOTPAY"),"transaction",true);
        assertThrows(Unconfirmed.class,()->payments.paymentNotice(wrongType.signed(),wrongType.body(),noLookup));
        assertEquals(0,calls.get());
    }

    @Test void rejectsSignedButInconsistentMoneyIdentityAndTransactionFields() throws Exception {
        var different=success();
        different.withObject("/amount").put("total",5491);
        var decimal=success();
        decimal.withObject("/amount").put("total","5490");
        var nonIntegral=success();
        nonIntegral.withObject("/amount").put("total",java.math.BigDecimal.valueOf(54901,1));
        var foreign=success();
        foreign.withObject("/amount").put("currency","USD");
        for(var tx:List.of(different,decimal,nonIntegral,foreign,success().put("sub_mchid","2000000023"),
            success().put("sp_mchid","1000000010"),success().put("sp_appid","wx111"),success().put("sub_appid","wx222"),
            success().put("out_trade_no","P7010"),success().put("trade_type","JSAPI"),success().put("transaction_id",""),
            success().put("attach","other"),success().put("success_time","2026-01-02T12:00:00Z"),
            success().put("success_time","2026-01-01T11:59:58.200Z"),success().put("success_time","0999-12-30T12:00:00Z"))) {
            var event=notice(tx,"transaction",true);
            assertThrows(Unconfirmed.class,()->payments.paymentNotice(event.signed(),event.body(),(x,y,z)->ORDER));
        }
        reply=sign(200,JSON.writeValueAsBytes(different),NOW);
        assertThrows(Unconfirmed.class,()->payments.query(ORDER));
        assertEquals(1,calls.get());
    }

    @Test void cannotTreatRejectedOrAmbiguousResponseAsPaymentOrResendPost() throws Exception {
        reply=sign(200,"{\"prepay_id\":\"wx1\",\"prepay_id\":\"wx2\"}".getBytes(UTF_8),NOW);
        assertThrows(Unconfirmed.class,()->payments.prepay(ORDER,"服务"));
        reply=sign(200,"{\"prepay_id\":\"wx1\"}".getBytes(UTF_8),NOW);
        reply.headers().clear();
        assertThrows(Unconfirmed.class,()->payments.prepay(ORDER,"服务"));
        reply=sign(200,JSON.writeValueAsBytes(JSON.createObjectNode().put("prepay_id","wx1").put("out_trade_no","other")),NOW);
        assertThrows(Unconfirmed.class,()->payments.prepay(ORDER,"服务"));
        reply=sign(503,"{}".getBytes(UTF_8),NOW);
        assertThrows(Unconfirmed.class,()->payments.prepay(ORDER,"服务"));
        var dropped=new AtomicInteger();
        var offline=new WeChatAppPayments(wire(request->{
            dropped.incrementAndGet();
            throw new IOException("no result");
        }),APP,NOTIFY);
        assertThrows(Unconfirmed.class,()->offline.prepay(ORDER,"服务"));
        assertEquals(1,dropped.get());
        assertEquals(4,calls.get());
        assertThrows(Unconfirmed.class,()->new WeChatAppPayments(wire(req->null),APP,URI.create("http://invalid.test")));
        assertThrows(Unconfirmed.class,()->new WeChatV3(SP,"ABCD",(RSAPrivateKey)issuer.getPrivate(),
            Map.of(KEY_ID,(RSAPublicKey)issuer.getPublic()),API_KEY,CLOCK,req->null));
    }

    @Test void noEarlyClosureOrRetryFromPendingOrAmbiguousTrade() throws Exception {
        assertThrows(Unconfirmed.class,()->payments.closeExpired(ORDER));
        var expired=new Attempt(15,41,52,72,3,APP,SP,SUB,"P7009",5490,NOW);
        assertThrows(Unconfirmed.class,()->payments.prepay(expired,"服务"));
        assertEquals(0,calls.get());
        reply=sign(204,new byte[0],NOW);
        payments.closeExpired(expired);
        assertTrue(request(0).startsWith("POST /v3/pay/partner/transactions/out-trade-no/P7009/close\n"));
        var result=success().put("attach",expired.binding());
        result.remove(List.of("transaction_id","success_time"));
        result.withObject("/amount").put("payer_total",0);
        for(String state:List.of("NOTPAY","USERPAYING","CLOSED","PAYERROR","REFUND","UNRECOGNIZED")) {
            reply=sign(200,JSON.writeValueAsBytes(result.put("trade_state",state)),NOW);
            Outcome expected=switch(state) {
                case "NOTPAY","USERPAYING" -> Outcome.PENDING;
                case "CLOSED" -> Outcome.CLOSED_UNPAID;
                default -> Outcome.MANUAL_REVIEW;
            };
            assertEquals(expected,payments.query(expired).outcome());
        }
        result.put("trade_state","CLOSED");
        result.remove("amount");
        reply=sign(200,JSON.writeValueAsBytes(result),NOW);
        assertEquals(Outcome.MANUAL_REVIEW,payments.query(expired).outcome());
    }

    @Test void unpaidStatusesCarryingAnyPaymentTraceRequireReview() throws Exception {
        for(String state:List.of("CLOSED","NOTPAY","USERPAYING")) {
            var clean=success().put("trade_state",state);
            clean.remove(List.of("transaction_id","success_time"));
            var amountPaid=clean.deepCopy();
            clean.withObject("/amount").remove("payer_total");
            for(var inconsistent:List.of(amountPaid,clean.deepCopy().put("transaction_id","4200001111"),
                clean.deepCopy().put("success_time","2026-01-01T11:59:58Z"))) {
                reply=sign(200,JSON.writeValueAsBytes(inconsistent),NOW);
                assertEquals(Outcome.MANUAL_REVIEW,payments.query(ORDER).outcome());
            }
        }
    }
}
