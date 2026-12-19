package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.http.HttpResponse;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

// Only HTTP test fixtures adapt a real Secure cookie to an old bearer fixture.
final class WebFixtureCookies {
    private WebFixtureCookies() {}
    static String platformCredential(HttpResponse<?> response,JsonNode data) {
        assertFalse(data.has("accessToken"),"Web login body must never expose a credential");
        return credential(response.headers().allValues("Set-Cookie"),PlatformSession.COOKIE_NAME);
    }
    static JsonNode platformBody(JsonNode data,String path,HttpResponse<?> response) {
        if(response.statusCode()!=200 || !"/auth/login".equals(path))return data;
        return ((ObjectNode)data.deepCopy()).put("accessToken",platformCredential(response,data));
    }
    static JsonNode merchantBody(JsonNode data,String path,HttpResponse<?> response) {
        return merchantBody(data,path,response.statusCode(),response.headers().allValues("Set-Cookie"));
    }
    static JsonNode merchantBody(JsonNode data,String path,int status,List<String> setCookies) {
        if(status!=200 || !List.of("auth/password-login","/merchant-api/v1/auth/password-login").contains(path))return data;
        assertFalse(data.has("token"),"Web login body must never expose a credential");
        return ((ObjectNode)data.deepCopy()).put("token",credential(setCookies,MerchantWebAuth.COOKIE_NAME));
    }
    static String credential(List<String> setCookies,String name) {
        String prefix=name+"=";
        var matches=setCookies.stream().filter(c->c.startsWith(prefix)).toList();
        assertEquals(1,matches.size(),"expected exactly one host-only web session cookie");
        String header=matches.getFirst();
        var bits=List.of(header.split(";\\s*"));
        assertTrue(bits.contains("HttpOnly") && bits.contains("Secure") && bits.contains("SameSite=Strict")
            && bits.stream().noneMatch(x->x.regionMatches(true,0,"Domain=",0,7)),"required web cookie scope is missing");
        String value=bits.getFirst().substring(prefix.length());
        assertFalse(value.isBlank(),"session cookie credential required");
        return value;
    }
}
