package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.http.*;
import java.security.Signature;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static cn.cangshuo.delta.WeChatPartnerFixture.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/** Independent synthetic partner, no credentials or live sockets. The request
 * must carry a real merchant signature before this fixture creates any order. */
@Import(WeChatPaySuite.PartnerConfiguration.class)
@TestPropertySource(properties="delta.wx-sandbox=true")
abstract class WeChatPaySuite extends HttpSuite {
    static final long version=27001;
    @Autowired Partner partner;
    @Autowired WeChatPayService payments;
    User buyer;
    String paymentAction,paymentTx,paymentAttach;
    long paymentSeconds;

    @TestConfiguration(proxyBeanMethods=false)
    static class PartnerConfiguration {
        @Bean Partner sandboxPartner() { return new Partner(); }
        @Bean @Primary WeChatPayProvider sandboxPayProvider(Partner partner) {
            return new WeChatPayProvider(new WeChatAppJournal.Profile(2,version,SP,"isolated-contract"),
                APP,NOTIFY,wire(partner,Clock.systemUTC()));
        }
    }

    static final class Partner implements WeChatV3.Transport {
        static final ObjectMapper JSON=new ObjectMapper();
        static final Pattern AUTH=Pattern.compile("WECHATPAY2-SHA256-RSA2048 mchid=\""+SP+
            "\",nonce_str=\"([a-f0-9]{32})\",timestamp=\"([0-9]{10})\",serial_no=\"ABC123\",signature=\"([^\"]+)\"");
        volatile ObjectNode result;
        volatile boolean losePost,offline;
        volatile int disconnectAt=-1;
        volatile Runnable afterPrepay;
        final AtomicInteger postCount=new AtomicInteger(),queryCount=new AtomicInteger();

        @Override public WeChatV3.Response exchange(WeChatV3.Request request) throws IOException {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            String path=request.uri().getRawPath();
            String target=path+(request.uri().getRawQuery()==null?"":"?"+request.uri().getRawQuery());
            try {
                var matcher=AUTH.matcher(request.authorization());
                assertTrue(matcher.matches());
                var verifier=Signature.getInstance("SHA256withRSA");
                verifier.initVerify(issuer.getPublic());
                verifier.update((request.method()+"\n"+target+"\n"+matcher.group(2)+"\n"+matcher.group(1)+"\n").getBytes(UTF_8));
                verifier.update(request.body());
                verifier.update((byte)10);
                assertTrue(verifier.verify(Base64.getDecoder().decode(matcher.group(3))));
                if(request.method().equals("POST")) {
                    var order=JSON.readTree(request.body());
                    assertEquals(NOTIFY.toString(),order.path("notify_url").asText());
                    postCount.incrementAndGet();
                    if(path.equals("/v3/combine-transactions/app")) {
                        assertEquals(APP,order.get("combine_appid").asText());
                        assertEquals(SP,order.get("combine_mchid").asText());
                        var combined=JSON.createObjectNode().put("combine_appid",APP).put("combine_mchid",SP)
                            .put("combine_out_trade_no",order.get("combine_out_trade_no").asText())
                            .put("combine_transaction_id","9"+Db.id());
                        var items=combined.putArray("sub_orders");
                        for(var item:order.get("sub_orders")) items.add(line(item,true));
                        result=combined;
                    } else {
                        assertEquals("/v3/pay/partner/transactions/app",path);
                        assertEquals(APP,order.get("sp_appid").asText());
                        result=line(order,false);
                    }
                    if(losePost) throw new IOException("synthetic disconnect after receipt");
                    var response=reply(JSON.createObjectNode().put("prepay_id","wx"+key()));
                    if(afterPrepay!=null) afterPrepay.run();
                    return response;
                }
                assertEquals("GET",request.method());
                if(queryCount.incrementAndGet()==disconnectAt || offline)
                    throw new IOException("synthetic GET not available");
                var snapshot=result.deepCopy();
                if(snapshot.has("sub_orders"))
                    assertEquals("/v3/combine-transactions/out-trade-no/"+snapshot.path("combine_out_trade_no").asText(),target);
                else assertEquals("/v3/pay/partner/transactions/out-trade-no/"+snapshot.path("out_trade_no").asText()
                    +"?sp_mchid="+SP+"&sub_mchid="+SUB,target);
                return reply(snapshot);
            } catch(IOException e) { throw e; }
            catch(Exception e) { throw new AssertionError(e); }
        }

        private static ObjectNode line(JsonNode in,boolean combined) {
            String merchant=combined?"mchid":"sp_mchid";
            assertEquals(SP,in.get(merchant).asText());
            assertEquals(SUB,in.get("sub_mchid").asText());
            assertTrue(in.at("/settle_info/profit_sharing").asBoolean());
            String key=combined?"total_amount":"total";
            long cents=in.get("amount").get(key).asLong();
            assertTrue(cents>0);
            assertEquals("CNY",in.at("/amount/currency").asText());
            var node=JSON.createObjectNode().put(merchant,SP).put("sub_mchid",SUB)
                .put("out_trade_no",in.path("out_trade_no").asText()).put("trade_type","APP")
                .put("transaction_id","4"+Db.id()).put("trade_state","SUCCESS")
                .put("attach",in.get("attach").asText()).put("success_time",Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());
            if(!combined) node.put("sp_appid",APP);
            node.putObject("amount").put(key,cents).put("currency","CNY")
                .put(combined?"payer_amount":"payer_total",cents).put("payer_currency","CNY");
            return node;
        }
        private static WeChatV3.Response reply(ObjectNode node) throws Exception {
            var signed=sign(200,JSON.writeValueAsBytes(node),Instant.now().getEpochSecond());
            return new WeChatV3.Response(200,signed.signed(),signed.body());
        }
    }

    @BeforeEach void configurePayRoute() {
        buyer=login("4893512").at(2);
        partner.offline=false;
        partner.disconnectAt=-1;
        partner.afterPrepay=null;
        partner.losePost=false;
        db.update("UPDATE club_payment_sub_merchant SET sub_mchid=?,last_ps_check_at=UTC_TIMESTAMP(3) WHERE club_id=2",SUB);
        if(db.find("SELECT 1 FROM pay_config_version WHERE club_id=2 AND config_version=?",version)==null) {
            db.update("UPDATE pay_config_version SET state='RETIRED' WHERE club_id=2 AND state='ACTIVE'");
            db.update("""
                INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,credential_ref,
                    operator_id,reviewer_id,evidence_ref,state,is_verified)
                VALUES(2,'WECHAT_ISV_PS',?,?,?,?,102,104,'test-only','ACTIVE',1)
                """,version,SUB,APP,"isolated-contract");
        }
    }

    WireReply event(ObjectNode payload) {
        try { return notice(payload,"transaction",true,key(),Instant.now().getEpochSecond()); }
        catch(Exception e) { throw new AssertionError(e); }
    }

    int deliver(WireReply event) {
        try {
            var b=HttpRequest.newBuilder(java.net.URI.create(base()+NOTIFY.getPath())).header("Content-Type","application/json");
            event.headers().forEach((name,values)->values.forEach(v->b.header(name,v)));
            return http.send(b.POST(HttpRequest.BodyPublishers.ofByteArray(event.body())).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch(Exception e) { throw new AssertionError(e); }
    }

    long paidOrder() {
        long order=post(buyer,"/api/v1/orders",Map.of("skuId",2101,"quantity",1)).path("orderId").asLong();
        var start=post(buyer,"/api/v1/pay/prepay",Map.of("orderId",order));
        assertEquals(APP,start.at("/wxPay/appId").asText());
        var tx=partner.result.deepCopy();
        paymentAction=tx.path("out_trade_no").asText();
        paymentTx=tx.path("transaction_id").asText();
        paymentAttach=tx.path("attach").asText();
        paymentSeconds=Instant.parse(tx.path("success_time").asText()).getEpochSecond();
        assertEquals(204,deliver(event(tx)));
        assertEquals("PAID_CONFIRMED",get(buyer,"/api/v1/pay/attempts/"+paymentAction).path("attemptState").asText());
        return order;
    }
}
