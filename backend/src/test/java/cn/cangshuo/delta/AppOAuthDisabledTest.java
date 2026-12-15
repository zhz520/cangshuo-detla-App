package cn.cangshuo.delta;

import java.net.*;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AppOAuthDisabledTest extends HttpSuite {
    @Test void allThreeRoutesFailClosedBeforeCreatingAnyFlow() throws Exception {
        for(String provider:new String[]{"wechat","qq","apple"}) {
            String path="/api/v1/auth/oauth/"+provider;
            var req=request(GUEST,path).header("Content-Type","application/json").header("Idempotency-Key",key())
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            var r=http.send(req,HttpResponse.BodyHandlers.ofString());
            assertEquals(503,r.statusCode());
            var body=json.readTree(r.body());
            assertEquals(50301,body.path("code").asInt());
            assertEquals("PROVIDER_NOT_CONFIGURED",body.path("message").asText());
            assertTrue(body.path("data").isNull() || body.path("data").isMissingNode());
        }
        var head=HttpRequest.newBuilder(URI.create(base()+"/api/v1/auth/oauth/qq/callback?state=x&code=x"))
            .method("HEAD",HttpRequest.BodyPublishers.noBody()).build();
        assertNotEquals(200,http.send(head,HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_oauth_flow"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_oauth_binding"));
    }
}
