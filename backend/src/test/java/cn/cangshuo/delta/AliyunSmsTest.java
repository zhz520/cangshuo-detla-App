package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.*;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@Import(AliyunSmsTest.Fixture.class)
class AliyunSmsTest extends HttpSuite {
    private static final String AUTH="/api/v1/auth/";
    private static final String MASTER=key().replace("-","")+key().replace("-","");
    private static final String ACCESS=key().replace("-","");
    private static final String SECRET=key();
    @DynamicPropertySource static void smsProperties(DynamicPropertyRegistry r) {
        r.add("delta.account-key",()->MASTER);
    }
    @Autowired Fixture fixture;
    @Autowired SmsReceipts receipts;
    @Autowired SmsRetention retention;
    @Autowired SmsGateway gateway;
    @Autowired AccountSecrets secrets;

    static MockEnvironment config() {
        return new MockEnvironment().withProperty("delta.account-key",MASTER)
            .withProperty("delta.jobs.enabled","true").withProperty("delta.sms.enabled","true")
            .withProperty("delta.sms.provider","aliyun").withProperty("delta.sms.access.id",ACCESS)
            .withProperty("delta.sms.access.secret",SECRET).withProperty("delta.sms.sign","验 收")
            .withProperty("delta.sms.template.login","SMS_101")
            .withProperty("delta.sms.template.reset","SMS_102")
            .withProperty("delta.sms.template.delete","SMS_103");
    }

    @TestConfiguration
    static class Fixture implements AutoCloseable {
        final ObjectMapper json=new ObjectMapper();
        final Set<String> nonces=ConcurrentHashMap.newKeySet();
        final AtomicInteger sends=new AtomicInteger(),queries=new AtomicInteger(),invalid=new AtomicInteger();
        volatile String answer,code,id,biz,phone,template,mode;
        volatile CountDownLatch entered,release;
        HttpServer server;

        @Bean @Primary ChallengeRenderer testChallenge() {
            return new ChallengeRenderer(){
                @Override String png(String n) { answer=n; return super.png(n); }
            };
        }
        @Bean @Primary SmsGateway testGateway() throws IOException {
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/",this::receive);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.start();
            return new AliyunSmsGateway(config(),json,URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/"),
                Duration.ofSeconds(2));
        }
        public void close() { if(server!=null) server.stop(0); }

        private static String digest(String value) throws Exception {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
        }
        private void verify(HttpExchange e,String query) throws Exception {
            Headers h=e.getRequestHeaders();
            String nonce=h.getFirst("x-acs-signature-nonce");
            String date=h.getFirst("x-acs-date");
            if(!e.getRequestMethod().equals("POST") || !"/".equals(e.getRequestURI().getPath())
                || !nonces.add(nonce) || e.getRequestBody().read()!=-1
                || Duration.between(Instant.parse(date),Instant.now()).abs().toSeconds()>60
                || !digest("").equals(h.getFirst("x-acs-content-sha256"))
                || !"2017-05-25".equals(h.getFirst("x-acs-version"))) throw new IOException();
            String names="host;x-acs-action;x-acs-content-sha256;x-acs-date;x-acs-signature-nonce;x-acs-version";
            StringBuilder canonical=new StringBuilder("POST\n/\n"+query+"\n");
            for(String name:names.split(";")) canonical.append(name+":"+h.getFirst(name)+"\n");
            String signed=digest(canonical+"\n"+names+"\n"+digest(""));
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(UTF_8),"HmacSHA256"));
            String signature=HexFormat.of().formatHex(mac.doFinal(("ACS3-HMAC-SHA256\n"+signed).getBytes(UTF_8)));
            if(!("ACS3-HMAC-SHA256 Credential="+ACCESS+",SignedHeaders="+names+",Signature="+signature)
                .equals(h.getFirst("Authorization"))) throw new IOException();
        }

        private void receive(HttpExchange e) throws IOException {
            try(e) {
                String current=mode;
                byte[] body;
                try {
                    String raw=e.getRequestURI().getRawQuery();
                    verify(e,raw);
                    var args=new LinkedHashMap<String,String>();
                    for(String entry:raw.split("&")) {
                        var pair=entry.split("=",2);
                        args.put(pair[0],URLDecoder.decode(pair[1],UTF_8));
                    }
                    if(!new ArrayList<>(args.keySet()).equals(args.keySet().stream().sorted().toList()))
                        throw new IOException();
                    var reply=new HashMap<String,Object>();
                    reply.put("RequestId",key());
                    reply.put("Code","OK");
                    switch(e.getRequestHeaders().getFirst("x-acs-action")) {
                        case "SendSms" -> {
                            if(!raw.contains("%20") || !args.get("SignName").equals("验 收")) throw new IOException();
                            phone=args.get("PhoneNumbers"); id=args.get("OutId"); biz="b^"+id;
                            template=args.get("TemplateCode");
                            code=json.readTree(args.get("TemplateParam")).get("code").textValue();
                            if(!code.matches("[0-9]{6}") || !id.matches("[a-f0-9]{32}")) throw new IOException();
                            sends.incrementAndGet();
                            if(current.equals("BLOCK")) {
                                entered.countDown();
                                if(!release.await(4,TimeUnit.SECONDS)) throw new IOException();
                            }
                            if(current.equals("TIMEOUT")) Thread.sleep(2600);
                            if(current.equals("REJECT")) reply.put("Code","isv.BUSINESS_LIMIT_CONTROL");
                            if(!current.equals("MISSING")) reply.put("BizId",biz);
                        }
                        case "QuerySendDetails" -> {
                            if(!phone.equals(args.get("PhoneNumber")) || !args.get("SendDate").matches("[0-9]{8}")
                                || args.containsKey("BizId") && !biz.equals(args.get("BizId"))) throw new IOException();
                            queries.incrementAndGet();
                            boolean failure=current.equals("FAILED");
                            var row=Map.of("PhoneNum",phone,"OutId",current.equals("STALE")?"other":id,
                                "TemplateCode",template,"SendStatus",failure?2:3,"ErrCode",failure?"FAIL":"DELIVERED");
                            reply.put("SmsSendDetailDTOs",Map.of("SmsSendDetailDTO",List.of(row)));
                        }
                        default -> throw new IOException();
                    }
                    if(current.equals("HUGE")) reply.put("padding","x".repeat(300000));
                    body=json.writeValueAsBytes(reply);
                } catch(Exception invalidRequest) {
                    invalid.incrementAndGet();
                    e.sendResponseHeaders(400,-1);
                    return;
                }
                e.sendResponseHeaders(200,current.equals("HUGE")?0:body.length);
                e.getResponseBody().write(body);
            }
        }
    }

    private static boolean configured(MockEnvironment env,String... profiles) {
        env.setActiveProfiles(profiles);
        try(var ctx=new AnnotationConfigApplicationContext()) {
            ctx.setEnvironment(env);
            ctx.registerBean(ObjectMapper.class,()->new ObjectMapper());
            ctx.register(AliyunSmsConfig.class);
            ctx.refresh();
            return ctx.getBeanProvider(SmsGateway.class).getIfAvailable()!=null;
        }
    }
    @Test void onlyCompleteExplicitProductionConfigurationCreatesTheProvider() {
        assertFalse(configured(new MockEnvironment(),"prod"));
        assertFalse(configured(config(),"local","prod"));
        assertFalse(configured(config(),"test","prod"));
        assertFalse(configured(config().withProperty("delta.jobs.enabled","false"),"prod"));
        assertFalse(configured(config().withProperty("delta.sms.enabled","false"),"prod"));
        assertFalse(configured(config().withProperty("delta.sms.access.secret",""),"prod"));
        assertFalse(configured(config().withProperty("delta.sms.template.delete",""),"prod"));
        assertFalse(configured(config().withProperty("delta.sms.provider","other"),"prod"));
        assertTrue(configured(config(),"prod")); // 仅创建，不向外发送
    }

    @Test void networkFlagsRejectImplicitTrueAndTransportLogging() {
        for(String key:List.of("jdk.httpclient.enableAllMethodRetry",
                "jdk.internal.httpclient.disableHostnameVerification","jdk.internal.httpclient.debug")) {
            var properties=new Properties();
            assertTrue(AliyunSmsGateway.safeTransport(properties));
            for(String value:List.of("","true","TrUe","1")) {
                properties.setProperty(key,value);
                assertFalse(AliyunSmsGateway.safeTransport(properties));
            }
            properties.setProperty(key,"false");
            assertTrue(AliyunSmsGateway.safeTransport(properties));
        }
        var logs=new Properties();
        logs.setProperty("jdk.httpclient.HttpClient.log","requests,headers");
        assertFalse(AliyunSmsGateway.safeTransport(logs));
    }

    @Test void oversizedChunkedReplyCannotActivateAnOtp() {
        fixture.mode="HUGE";
        call(GUEST,"POST",AUTH+"sms-code",requestCode("19900000219","LOGIN"),key(),50300);
        assertEquals(1,fixture.sends.get());
        assertEquals("UNKNOWN",state());
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_sms_code WHERE issue_id=?",fixture.id));
    }

    @BeforeEach void reset() {
        fixture.mode="NORMAL";
        fixture.sends.set(0); fixture.queries.set(0);
        db.update("UPDATE auth_sms_delivery SET next_check_at=UTC_TIMESTAMP(3)+INTERVAL 6 MINUTE WHERE next_check_at IS NOT NULL");
    }
    @AfterEach void signaturesChecked() { assertEquals(0,fixture.invalid.get()); }
    private Map<String,String> requestCode(String number,String purpose) {
        String challenge=get(GUEST,AUTH+"challenge").get("challengeId").textValue();
        return Map.of("phone",number,"purpose",purpose,"challengeId",challenge,"answer",fixture.answer);
    }
    private void due() {
        db.update("UPDATE auth_sms_delivery SET next_check_at=UTC_TIMESTAMP(3) WHERE issue_id=? AND next_check_at IS NOT NULL",fixture.id);
        receipts.reconcile(gateway);
    }
    private String state() {
        return db.one("SELECT state FROM auth_sms_delivery WHERE issue_id=?",fixture.id).get("state").toString();
    }
    @Test void signedSubmissionConsumesOneChallengeOutsideTheTransactionAndReceiptIsIdempotent() throws Exception {
        fixture.mode="BLOCK";
        fixture.entered=new CountDownLatch(1); fixture.release=new CountDownLatch(1);
        var body=requestCode("19900000211","LOGIN");
        var send=CompletableFuture.supplyAsync(()->post(GUEST,AUTH+"sms-code",body));
        try {
            assertTrue(fixture.entered.await(4,TimeUnit.SECONDS));
            assertEquals("SUBMITTING",state());
            assertEquals(0,db.number("SELECT attempts_left FROM auth_sms_code WHERE issue_id=?",fixture.id));
            call(GUEST,"POST",AUTH+"sms-code",body,key(),40000);
            call(GUEST,"POST",AUTH+"sms-login",Map.of("phone",fixture.phone,"code",fixture.code),key(),40100);
        } finally { fixture.release.countDown(); }
        assertEquals(60,send.get(5,TimeUnit.SECONDS).path("retryAfter").asInt());
        assertEquals("SMS_101",fixture.template);
        assertEquals(1,fixture.sends.get());
        assertEquals("ACCEPTED",state());
        assertEquals(5,db.number("SELECT attempts_left FROM auth_sms_code WHERE issue_id=?",fixture.id));
        String cipher=db.one("SELECT phone_cipher FROM auth_sms_delivery WHERE issue_id=?",fixture.id).get("phone_cipher").toString();
        assertFalse(cipher.contains(fixture.phone));
        fixture.mode="NORMAL";
        due(); due();
        assertEquals(1,fixture.queries.get());
        assertEquals("DELIVERED",state());
        assertEquals(0,db.number("SELECT COUNT(phone_cipher) FROM auth_sms_delivery WHERE issue_id=?",fixture.id));
        var login=Map.of("phone",fixture.phone,"code",fixture.code);
        post(GUEST,AUTH+"sms-login",login);
        call(GUEST,"POST",AUTH+"sms-login",login,key(),40100);
    }

    @Test void timeoutsNeverRepeatTheSubmissionOrReactivateCodesAfterLateDelivery() {
        fixture.mode="TIMEOUT";
        var body=requestCode("19900000212","RESET");
        call(GUEST,"POST",AUTH+"sms-code",body,key(),50300);
        assertEquals("SMS_102",fixture.template);
        assertEquals("UNKNOWN",state());
        call(GUEST,"POST",AUTH+"sms-code",body,key(),40000);
        fixture.mode="STALE"; due();
        assertEquals("UNKNOWN",state());
        fixture.mode="NORMAL"; due();
        assertEquals("DELIVERED",state());
        assertEquals(1,fixture.sends.get());
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_sms_code WHERE issue_id=?",fixture.id));
    }

    @Test void failuresExpireOnlyTheirOwnCodeAndDiscardPersonalData() {
        fixture.mode="REJECT";
        call(GUEST,"POST",AUTH+"sms-code",requestCode("19900000213","LOGIN"),key(),50300);
        assertEquals("FAILED",state());
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_sms_code WHERE issue_id=?",fixture.id));
        call(GUEST,"POST",AUTH+"sms-code",requestCode(fixture.phone,"LOGIN"),key(),42900);
        fixture.mode="MISSING";
        call(GUEST,"POST",AUTH+"sms-code",requestCode("19900000214","LOGIN"),key(),50300);
        assertEquals("UNKNOWN",state());
        db.update("UPDATE auth_sms_delivery SET issued_at=UTC_TIMESTAMP(3)-INTERVAL 31 MINUTE WHERE issue_id=?",fixture.id);
        due();
        assertEquals(0,fixture.queries.get());
        retention.purge();
        assertEquals("EXPIRED",state());
        assertEquals(0,db.number("SELECT COUNT(phone_cipher) FROM auth_sms_delivery WHERE issue_id=?",fixture.id));
        fixture.mode="NORMAL";
        post(GUEST,AUTH+"sms-code",requestCode("19900000215","LOGIN"));
        String old=fixture.id;
        db.update("UPDATE auth_rate_bucket SET last_at=UTC_TIMESTAMP(3)-INTERVAL 61 SECOND WHERE bucket_id=?",
            secrets.mac("rate","recipient:"+secrets.phoneHash(fixture.phone)));
        post(GUEST,AUTH+"sms-code",requestCode(fixture.phone,"LOGIN"));
        String latest=fixture.id;
        fixture.id=old; fixture.biz="b^"+old; fixture.mode="FAILED";
        due();
        assertEquals("FAILED",state());
        assertEquals(5,db.number("SELECT attempts_left FROM auth_sms_code WHERE issue_id=?",latest));
        fixture.id=latest; fixture.biz="b^"+latest;
        due();
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_sms_code WHERE issue_id=?",latest));
    }
}
