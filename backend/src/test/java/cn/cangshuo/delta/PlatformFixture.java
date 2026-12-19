package cn.cangshuo.delta;

import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;

final class PlatformFixture {
    private final HttpSuite suite;
    private final Map<Long,String> credentials=new HashMap<>();
    PlatformFixture(HttpSuite suite){this.suite=suite;}
    String login(long actor,String... roles) throws Exception {
        assertTrue(suite.db.isolated(false));
        String password=HttpSuite.key();
        credentials.put(actor,password);
        suite.db.update("""
            INSERT INTO plat_web_admin(actor,username,password_hash,roles_json)
            VALUES(?,?,?,?)
            """,actor,"user_"+actor,new BCryptPasswordEncoder(10).encode(password),suite.json.writeValueAsString(roles));
        return relogin(actor);
    }
    String relogin(long actor) throws Exception {
        var req=HttpRequest.newBuilder(URI.create(suite.base()+"/platform-api/v1/auth/login"))
            .header("Content-Type","application/json").header("X-Client-Type","PLATFORM_WEB")
            .header("Idempotency-Key",HttpSuite.key()).POST(HttpRequest.BodyPublishers.ofByteArray(
                suite.json.writeValueAsBytes(Map.of("username","user_"+actor,"password",credentials.get(actor)))));
        var reply=suite.http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,reply.statusCode());
        var data=suite.json.readTree(reply.body()).path("data");
        assertEquals("PLATFORM_ADMIN_TOKEN",data.path("tokenType").asText());
        assertEquals(Long.toString(actor),data.path("actorId").textValue());
        return WebFixtureCookies.platformCredential(reply,data);
    }
}
