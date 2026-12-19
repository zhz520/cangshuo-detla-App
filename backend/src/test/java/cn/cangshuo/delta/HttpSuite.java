package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
// 每个测试类独享真实网关与限流计数；不降低生产阈值，也不绕过登录。
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
abstract class HttpSuite {
    @DynamicPropertySource static void config(DynamicPropertyRegistry registry) { LocalMysql.configure(registry); }
    @LocalServerPort int port;
    @Autowired Db db;
    @Autowired ObjectMapper json;
    final HttpClient http=HttpClient.newHttpClient();
    String base() { return "http://127.0.0.1:"+port; }
    record User(String token,long club,String mode) {
        User at(long id) { return new User(token,id,"PLAYER_MODE"); }
        User merchant(long id) { return new User(token,id,"MERCHANT_MODE"); }
        User booster(long id) { return new User(token,id,"BOOSTER_MODE"); }
    }
    static final User GUEST=new User(null,1,"PLAYER_MODE");
    static String key() { return UUID.randomUUID().toString(); }
    HttpRequest.Builder request(User u,String path) {
        var b=HttpRequest.newBuilder(URI.create(base()+path))
            .header("X-Client-Type","APP_ANDROID").header("X-App-Version","1.0.0").header("X-Workspace-Mode",u.mode);
        if(u.club>0) b.header("X-Club-Id",Long.toString(u.club));
        if(u.token!=null) b.header("Authorization","Bearer "+u.token);
        return b;
    }
    JsonNode call(User u,String method,String path,Object body,String key,int expected) {
        try {
            var b=request(u,path).header("Content-Type","application/json");
            if(key!=null)b.header("Idempotency-Key",key);
            var r=http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():
                HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(),HttpResponse.BodyHandlers.ofString());
            var node=json.readTree(r.body());
            assertEquals(expected,node.path("code").asInt(),method+" "+path+" "+r.statusCode()+" "+node.path("message"));
            assertEquals(expected==200?200:expected/100,r.statusCode());
            return WebFixtureCookies.merchantBody(node.path("data"),path,r);
        } catch(Exception e){throw new AssertionError(path,e);}
    }
    JsonNode get(User u,String path){return call(u,"GET",path,null,null,200);}
    JsonNode post(User u,String path,Object body){return call(u,"POST",path,body,key(),200);}
    User login(String id) {
        var result=post(GUEST.at(0),"/api/v1/auth/password-login",Map.of("bossShortId",id,"password",LocalMysql.PASSWORD));
        assertEquals(id,result.path("bossShortId").asText());
        assertTrue(result.has("identities"));
        return new User(result.get("accessToken").asText(),result.path("lastActiveClubId").asLong(),"PLAYER_MODE");
    }
}
