package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import static java.nio.charset.StandardCharsets.UTF_8;
import static cn.cangshuo.delta.Api.*;

interface PushGateway {
    enum Mode { VERIFY, SILENT, ALERT }
    String cid();
    String send(String cid,String registration,String receipt,Mode mode);
}

@Configuration(proxyBeanMethods=false)
@Profile("prod & !local & !test")
@ConditionalOnProperty(name={"delta.push.enabled","delta.push.dispatch.enabled"},havingValue="true")
class JPushConfiguration {
    @Bean
    PushGateway jpushGateway(Environment env,ObjectMapper json) {
        return JPushGateway.configured(env)
            ? new JPushGateway(env,json,JPushGateway.ENDPOINT,Duration.ofSeconds(4)) : null;
    }
}

// 供应商 CID 是一次投递的幂等键，不是业务订单号。供应商受理不等于手机收到。
final class JPushGateway implements PushGateway {
    static final URI ENDPOINT=URI.create("https://api.jpush.cn/");
    private final URI endpoint;
    private final Duration timeout;
    private final HttpClient client;
    private final ObjectMapper json;
    private final String auth,app;

    static boolean configured(Environment env) {
        return "true".equals(env.getProperty("delta.push.enabled"))
            && "true".equals(env.getProperty("delta.push.dispatch.enabled"))
            && "jpush".equals(env.getProperty("delta.push.provider"))
            && env.getProperty("delta.account-key","").matches("[a-fA-F0-9]{64}")
            && env.getProperty("delta.push.app.key","").matches("[a-fA-F0-9]{24}")
            && env.getProperty("delta.push.master.secret","").matches("[a-zA-Z0-9_-]{16,128}")
            && ProviderHttp.safeTransport(System.getProperties()) && ProviderHttp.safeRuntimeDefaults();
    }

    JPushGateway(Environment env,ObjectMapper json,URI endpoint,Duration timeout) {
        require(configured(env) && (ENDPOINT.equals(endpoint)
            || endpoint.toString().matches("http://127\\.0\\.0\\.1:[0-9]{1,5}/")),50300);
        this.json=json; this.endpoint=endpoint; this.timeout=timeout;
        app=env.getRequiredProperty("delta.push.app.key");
        auth="Basic "+Base64.getEncoder().encodeToString(
            (app+":"+env.getRequiredProperty("delta.push.master.secret")).getBytes(UTF_8));
        client=ProviderHttp.client();
    }

    private boolean validCid(String value) {
        return value!=null && value.startsWith(app+"-") && value.matches(
            "[0-9a-fA-F]{24}-[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    }

    @Override public String cid() {
        var ids=call("v3/push/cid?count=1&type=push",null).path("cidlist");
        require(ids.isArray() && ids.size()==1 && validCid(ids.get(0).textValue()),50300);
        return ids.get(0).textValue();
    }

    @Override public String send(String cid,String registration,String receipt,Mode mode) {
        require(validCid(cid) && registration.matches("[a-zA-Z0-9_-]{12,128}")
            && receipt.matches("[1-9][0-9]{0,18}\\.[0-9a-f]{64}"),50300);
        var body=new LinkedHashMap<String,Object>();
        body.put("cid",cid);
        body.put("platform",List.of("android"));
        body.put("audience",Map.of("registration_id",List.of(registration)));
        body.put("options",Map.of("time_to_live",60));
        // 绑定只发自定义透传挑战，不向未证明归属的设备发可见通知。
        if(mode!=Mode.ALERT) body.put("message",Map.of("msg_content",receipt,
            "content_type",mode==Mode.VERIFY?"delta-bind-v1":"delta-silent-v1"));
        else body.put("notification",Map.of("android",Map.of(
            "alert","有新消息，请打开应用查看","channel_id","delta_alerts",
            "extras",Map.of("delta_receipt",receipt))));
        String id=call("v3/push",body).path("msg_id").asText("");
        require(id.matches("[1-9][0-9]{0,31}"),50300);
        return id;
    }

    private JsonNode call(String path,Object body) {
        try {
            var request=HttpRequest.newBuilder(endpoint.resolve(path)).timeout(timeout)
                .header("Authorization",auth).header("Accept","application/json");
            if(body==null) request.GET();
            else request.header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            var response=ProviderHttp.send(client,request.build(),timeout);
            require(response.statusCode()==200,50300);
            JsonNode data=json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(response.body());
            require(data!=null && data.isObject() && !data.has("error"),50300);
            return data;
        } catch(Exception e) {
            // 禁止将 Authorization、Registration ID、回执或原始异常写入日志。
            throw fail(50300);
        }
    }
}
