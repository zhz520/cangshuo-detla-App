package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import javax.net.ssl.SSLContext;
import java.net.http.*;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import static java.nio.charset.StandardCharsets.UTF_8;
import static cn.cangshuo.delta.Api.*;

@Configuration(proxyBeanMethods=false)
@Profile("prod & !local & !test")
@ConditionalOnProperty(name={"delta.sms.enabled","delta.jobs.enabled"},havingValue="true")
class AliyunSmsConfig {
    @Bean
    SmsGateway aliyunSmsGateway(Environment env,ObjectMapper json) {
        return AliyunSmsGateway.configured(env)
            ? new AliyunSmsGateway(env,json,AliyunSmsGateway.ENDPOINT,Duration.ofSeconds(4)) : null;
    }
}

// 阿里云 Dysmsapi / 2017-05-25。RPC 参数必须进入规范查询串，禁止开启 HTTP 请求日志。
final class AliyunSmsGateway implements SmsGateway {
    static final URI ENDPOINT=URI.create("https://dysmsapi.aliyuncs.com/");
    private static final String ALGORITHM="ACS3-HMAC-SHA256";
    private static final String EMPTY=sha256("");
    private final URI endpoint;
    private final Duration timeout;
    private final ObjectMapper json;
    private final String accessId,accessSecret,token,sign;
    private final Map<String,String> templates;
    private final HttpClient client;

    static boolean configured(Environment env) {
        return "aliyun".equals(env.getProperty("delta.sms.provider"))
            && env.getProperty("delta.account-key","").matches("[a-fA-F0-9]{64}")
            && env.getProperty("delta.sms.access.id","").matches("[A-Za-z0-9_-]{8,128}")
            && env.getProperty("delta.sms.access.secret","").matches("\\S{16,256}")
            && !env.getProperty("delta.sms.sign","").isBlank()
            && List.of("login","reset","delete").stream().allMatch(p->
                env.getProperty("delta.sms.template."+p,"").matches("SMS_[0-9]{1,30}"))
            && safeTransport(System.getProperties()) && safeRuntimeDefaults();
    }

    // JDK 21 把无值 -D 视为开启；重试开关还可由 conf/net.properties 提供。
    static boolean safeTransport(Properties source) {
        for(String key:List.of("jdk.httpclient.enableAllMethodRetry",
                "jdk.internal.httpclient.disableHostnameVerification","jdk.internal.httpclient.debug")) {
            if(!"false".equalsIgnoreCase(source.getProperty(key,"false"))) return false;
        }
        return source.getProperty("jdk.httpclient.HttpClient.log","").isBlank();
    }
    private static boolean safeRuntimeDefaults() {
        var defaults=new Properties();
        try(var input=Files.newInputStream(Path.of(System.getProperty("java.home"),"conf","net.properties"))) {
            defaults.load(input);
            return safeTransport(defaults);
        } catch(IOException | RuntimeException e) { return false; }
    }

    // 地址不从配置或请求读取。仅测试可注入回环端点。
    AliyunSmsGateway(Environment env,ObjectMapper json,URI endpoint,Duration timeout) {
        require(configured(env) && (ENDPOINT.equals(endpoint)
            || endpoint.toString().matches("http://127\\.0\\.0\\.1:[0-9]{1,5}/")),50300);
        this.json=json; this.endpoint=endpoint; this.timeout=timeout;
        accessId=env.getRequiredProperty("delta.sms.access.id");
        accessSecret=env.getRequiredProperty("delta.sms.access.secret");
        token=env.getProperty("delta.sms.access.token","");
        sign=env.getRequiredProperty("delta.sms.sign");
        templates=Map.of("LOGIN",env.getRequiredProperty("delta.sms.template.login"),
            "RESET",env.getRequiredProperty("delta.sms.template.reset"),
            "DELETE",env.getRequiredProperty("delta.sms.template.delete"));
        try {
            var tls=SSLContext.getInstance("TLS");
            tls.init(null,null,null);
            var settings=tls.getDefaultSSLParameters();
            settings.setEndpointIdentificationAlgorithm("HTTPS");
            client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .sslContext(tls).sslParameters(settings)
                .version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY).build();
        } catch(GeneralSecurityException unavailable) { throw fail(50300); }
    }

    @Override public String send(String requestId,String phone,String purpose,String code) {
        require(requestId.matches("[a-f0-9]{32}") && phone.matches("1[3-9][0-9]{9}")
            && templates.containsKey(purpose) && code.matches("[0-9]{6}"),50300);
        var response=call("SendSms",Map.of("PhoneNumbers",phone,"OutId",requestId,
            "TemplateCode",templates.get(purpose),"SignName",sign,"TemplateParam","{\"code\":\""+code+"\"}"));
        String result=response.path("Code").textValue();
        require(result!=null && !result.isBlank(),50300);
        if(!"OK".equals(result)) return "";
        String biz=response.path("BizId").textValue();
        require(biz!=null && biz.matches("[a-zA-Z0-9.^_-]{1,128}"),50300);
        return biz;
    }

    @Override public Result query(String id,String phone,String purpose,String biz,String day) {
        var args=new TreeMap<>(Map.of("PhoneNumber",phone,"SendDate",day,"CurrentPage","1","PageSize","50"));
        if(biz!=null) args.put("BizId",biz);
        var response=call("QuerySendDetails",args);
        require("OK".equals(response.path("Code").textValue()),50300);
        var rows=response.path("SmsSendDetailDTOs").path("SmsSendDetailDTO");
        if(!rows.isArray()) return Result.WAITING;
        Result result=Result.WAITING;
        boolean matched=false;
        for(var row:rows) {
            if(!id.equals(row.path("OutId").textValue())) continue;
            if(matched || !phone.equals(row.path("PhoneNum").textValue())
                || !templates.get(purpose).equals(row.path("TemplateCode").textValue())) return Result.WAITING;
            matched=true;
            result=switch(row.path("SendStatus").asText()) {
                case "3" -> "DELIVERED".equals(row.path("ErrCode").textValue()) ? Result.DELIVERED : Result.WAITING;
                case "2" -> Result.FAILED;
                default -> Result.WAITING;
            };
        }
        return result;
    }

    private JsonNode call(String action,Map<String,String> arguments) {
        CompletableFuture<HttpResponse<byte[]>> call=null;
        try {
            var query=new TreeMap<>(arguments).entrySet().stream()
                .map(e->e.getKey()+"="+encode(e.getValue())).collect(Collectors.joining("&"));
            var headers=new TreeMap<String,String>();
            headers.put("host",endpoint.getRawAuthority());
            headers.put("x-acs-action",action);
            headers.put("x-acs-content-sha256",EMPTY);
            headers.put("x-acs-date",Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
            headers.put("x-acs-signature-nonce",UUID.randomUUID().toString().replace("-",""));
            headers.put("x-acs-version","2017-05-25");
            if(!token.isBlank()) headers.put("x-acs-security-token",token);
            String names=String.join(";",headers.keySet());
            var canonical=new StringBuilder("POST\n/\n").append(query).append('\n');
            headers.forEach((name,value)->canonical.append(name).append(':').append(value).append('\n'));
            canonical.append('\n').append(names).append('\n').append(EMPTY);
            var mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(accessSecret.getBytes(UTF_8),"HmacSHA256"));
            byte[] signature=mac.doFinal((ALGORITHM+"\n"+sha256(canonical.toString())).getBytes(UTF_8));
            var request=HttpRequest.newBuilder(URI.create(endpoint+"?"+query)).timeout(timeout)
                .POST(HttpRequest.BodyPublishers.noBody()).header("Accept","application/json")
                .header("Authorization",ALGORITHM+" Credential="+accessId+",SignedHeaders="+names+
                    ",Signature="+HexFormat.of().formatHex(signature));
            headers.remove("host"); // JDK 根据 URI 自动发送 Host
            headers.forEach(request::header);
            require(safeTransport(System.getProperties()),50300);
            call=client.sendAsync(request.build(),ignored->new LimitedBody());
            var response=call.get(timeout.toMillis(),TimeUnit.MILLISECONDS);
            require(response.statusCode()==200,50300);
            JsonNode body=json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(response.body());
            require(body!=null && body.isObject() && !body.path("RequestId").asText("").isBlank(),50300);
            return body;
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw fail(50300);
        } catch(Exception e) {
            // 绝不透传底层异常、URI、原始回执或 Content 字段。
            throw fail(50300);
        } finally {
            if(call!=null && !call.isDone()) call.cancel(true);
        }
    }

    // 同时限制分块和定长响应；超过 256 KiB 立即取消，不能先完整缓存后判断。
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> bytes=HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private int remaining=256*1024;

        public CompletionStage<byte[]> getBody() { return bytes.getBody(); }
        public void onSubscribe(Flow.Subscription sub) { subscription=sub; bytes.onSubscribe(sub); }
        public void onNext(List<ByteBuffer> chunks) {
            if(remaining<0) return;
            for(ByteBuffer chunk:chunks) {
                remaining-=chunk.remaining();
                if(remaining<0) {
                    subscription.cancel();
                    bytes.onError(new IOException("Oversized SMS response"));
                    return;
                }
            }
            bytes.onNext(chunks);
        }
        public void onError(Throwable error) { if(remaining>=0) bytes.onError(error); }
        public void onComplete() { if(remaining>=0) bytes.onComplete(); }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value,UTF_8).replace("+","%20").replace("*","%2A").replace("%7E","~");
    }
    private static String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8))); }
        catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
