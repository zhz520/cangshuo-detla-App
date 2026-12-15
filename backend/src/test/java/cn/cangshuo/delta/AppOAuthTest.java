package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.*;
import java.net.http.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@Import({AccountSecurityTest.Inbox.class,AppOAuthTest.TestChannel.class})
class AppOAuthTest extends HttpSuite {
    static final String ROOT="/api/v1/auth/oauth/", PATH=ROOT+"qq", PHONE="19900048114";
    static final String MASTER=(key()+key()).replace("-","");
    static final String QQ_ID="103000048", SECRET=key().replace("-","");

    @DynamicPropertySource static void settings(DynamicPropertyRegistry r) {
        r.add("delta.account-key",()->MASTER);
        r.add("delta.oauth.returnsredacted",()->"true");
        r.add("delta.oauth.qq.enabled",()->"true");
        r.add("delta.oauth.qq.id",()->QQ_ID);
        r.add("delta.oauth.qq.secret",()->SECRET);
    }
    @TestConfiguration
    static class TestChannel {
        @Bean @Primary OAuthProviderHttp localExchange() {
            return new OAuthProviderHttp() {
                @Override byte[] request(URI uri,String body) {
                    assertEquals("graph.qq.com",uri.getHost());
                    assertEquals("https",uri.getScheme());
                    var query=params(uri);
                    assertNull(body);
                    if("/oauth2.0/token".equals(uri.getPath())) {
                        assertEquals("https://club.idcgov.cn"+PATH+"/callback",query.get("redirect_uri"));
                        assertTrue(SECRET.equals(query.get("client_secret")));
                        assertEquals(QQ_ID,query.get("client_id"));
                        return ("{\"access_token\":\""+query.get("code")+"\"}").getBytes(UTF_8);
                    }
                    assertEquals("/oauth2.0/me",uri.getPath());
                    String token=query.get("access_token");
                    String aud=token.startsWith("mismatch")?"0000000":QQ_ID;
                    return ("{\"client_id\":\""+aud+"\",\"openid\":\""+token.split("-")[0]+"\"}").getBytes(UTF_8);
                }
            };
        }
    }

    @Autowired AccountSecurityTest.Inbox sms;
    @Autowired AccountSecrets secrets;
    record Flow(String id,String state,String verifier) {
        Map<String,Object> body(String action,Object... fields) {
            var map=new HashMap<String,Object>(Map.of("action",action,"flowId",id,"verifier",verifier));
            for(int i=0;i<fields.length;i+=2) map.put((String)fields[i],fields[i+1]);
            return map;
        }
        Map<String,Object> finish(String receipt) { return body("FINISH","receipt",receipt,"deviceName","Android"); }
    }

    static Map<String,String> params(URI uri) {
        var map=new HashMap<String,String>();
        for(String param:uri.getRawQuery().split("&")) {
            String[] pair=param.split("=",2);
            assertNull(map.put(pair[0],URLDecoder.decode(pair[1],UTF_8)));
        }
        return map;
    }

    private Flow start() throws Exception {
        String verifier=(key()+key()).replace("-","").substring(0,43);
        String challenge=Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(UTF_8)));
        JsonNode result=post(GUEST,PATH,Map.of("action","START","challenge",challenge));
        assertFalse(result.toString().contains(SECRET));
        var uri=URI.create(result.get("authorizationUrl").asText());
        assertEquals("/oauth2.0/authorize",uri.getPath());
        var auth=params(uri);
        assertEquals("code",auth.get("response_type"));
        assertEquals(QQ_ID,auth.get("client_id"));
        assertFalse(auth.containsValue(verifier));
        return new Flow(result.get("flowId").asText(),auth.get("state"),verifier);
    }

    private String callback(Flow flow,String code,int status) throws Exception {
        var req=HttpRequest.newBuilder(URI.create(base()+PATH+"/callback?state="+flow.state()+"&code="+code)).build();
        var response=http.send(req,HttpResponse.BodyHandlers.ofString(UTF_8));
        assertEquals(status,response.statusCode());
        assertTrue(response.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        assertFalse(response.body().contains("accessToken") || response.body().contains(code));
        if(status!=200)return "";
        assertEquals("no-referrer",response.headers().firstValue("Referrer-Policy").orElseThrow());
        var m=Pattern.compile("<h1>([0-9]{8})</h1>").matcher(response.body());
        assertTrue(m.find());
        return m.group(1);
    }

    private String send(Flow flow,String phone) {
        var challenge=get(GUEST,"/api/v1/auth/challenge");
        var result=post(GUEST,PATH,flow.body("SEND","phone",phone,"challengeId",
            challenge.get("challengeId").asText(),"answer",sms.answer));
        assertFalse(result.has("code"));
        return sms.code;
    }

    @Test void bindingIsExplicitScopedSingleUseAndLoginRemainsSubjectToWithdrawalAndSuspension() throws Exception {
        Flow flow=start();
        String auth="personA-"+key(),receipt=callback(flow,auth,200);
        callback(flow,auth,401);
        callback(start(),auth,401);
        var wrong=flow.finish(receipt);
        wrong.put("verifier","X".repeat(43));
        call(GUEST,"POST",PATH,wrong,key(),40101);
        var bind=post(GUEST,PATH,flow.finish(receipt));
        assertEquals("PHONE_BINDING_REQUIRED",bind.path("status").asText());
        assertFalse(bind.has("accessToken"));
        call(GUEST,"POST",PATH,flow.finish(receipt),key(),40101);
        String otp=send(flow,PHONE);
        call(GUEST,"POST","/api/v1/auth/sms-login",Map.of("phone",PHONE,"code",otp),key(),40100);
        var input=flow.body("BIND","phone",PHONE,"code",otp,"deviceName","Android","confirm",false);
        call(GUEST,"POST",PATH,input,key(),40000);
        input.put("confirm",true);
        var account=post(GUEST,PATH,input);
        assertTrue(account.hasNonNull("accessToken"));
        call(GUEST,"POST",PATH,input,key(),40101);
        long uid=db.number("SELECT user_id FROM usr_account WHERE phone_hash=?",secrets.phoneHash(PHONE));
        assertEquals(1,db.number("SELECT COUNT(*) FROM auth_oauth_binding WHERE user_id=?",uid));
        Flow login=start();
        var finish=login.finish(callback(login,"personA-"+key(),200));
        var future=CompletableFuture.supplyAsync(()->tryFinish(finish));
        int second=tryFinish(finish);
        assertEquals(Set.of(200,40101),new HashSet<>(List.of(second,future.get(8,TimeUnit.SECONDS))));
        assertEquals(2,db.number("SELECT COUNT(*) FROM usr_login_session WHERE user_id=? AND login_method='OAUTH_QQ'",uid));

        Flow stop=start();
        var again=stop.finish(callback(stop,"personA-"+key(),200));
        db.update("UPDATE usr_account SET account_status='FROZEN' WHERE user_id=?",uid);
        call(GUEST,"POST",PATH,again,key(),40101);
        db.update("UPDATE usr_account SET account_status='ACTIVE' WHERE user_id=?",uid);
        db.update("""
            INSERT INTO usr_delete_request(request_id,user_id,request_key,review_after)
            VALUES(?,?,?,UTC_TIMESTAMP(3)+INTERVAL 15 DAY)
            """,Db.id(),uid,key());
        call(GUEST,"POST",PATH,again,key(),40101);
        assertEquals(2,db.number("SELECT COUNT(*) FROM usr_login_session WHERE user_id=?",uid));
    }

    private int tryFinish(Map<String,Object> data) {
        try {
            var req=request(GUEST,PATH).header("Content-Type","application/json").header("Idempotency-Key",key())
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(data))).build();
            var r=http.send(req,HttpResponse.BodyHandlers.ofString());
            return json.readTree(r.body()).get("code").asInt();
        } catch(Exception e) { throw new AssertionError(e); }
    }

    @Test void wrongAudienceReplayAndRetiredIdentitiesAreIndistinguishable() throws Exception {
        Flow a=start();
        callback(a,"mismatch-"+key(),401);
        callback(a,"allowed-"+key(),401);
        db.update("INSERT INTO auth_oauth_retired(deny_mac) VALUES(UNHEX(SHA2(CONCAT('oauth-retired:',HEX(?)),256)))",
            secrets.mac("oauth-sub","qq:"+QQ_ID+":retired"));
        callback(start(),"retired-"+key(),401);
        Flow b=start();
        String receipt=callback(b,"limit-"+key(),200);
        for(int n=0;n<5;n++)call(GUEST,"POST",PATH,b.finish("00000000".equals(receipt)?"00000001":"00000000"),key(),40101);
        call(GUEST,"POST",PATH,b.finish(receipt),key(),40101);
    }
}
