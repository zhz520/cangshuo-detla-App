package cn.cangshuo.delta;

import java.net.http.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class V057SessionContractTest extends HttpSuite {
    private static final String LOGIN="/merchant-api/v1/auth/password-login";
    private static final String RESTORE="/merchant-api/v1/auth/session";
    private static final String LOGOUT="/merchant-api/v1/auth/logout";
    private static final String APP="/api/v1/auth/";

    private HttpResponse<String> merchant(String method,String path,Object body,String cookie,long club) throws Exception {
        var b=request(GUEST.merchant(club),path).setHeader("X-Client-Type","MERCHANT_WEB")
            .header("Sec-Fetch-Site","same-origin").header("Origin",base());
        if(cookie!=null)b.header("Cookie",cookie);
        if(body!=null)b.header("Idempotency-Key",key()).header("Content-Type","application/json");
        return http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():
            HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(),HttpResponse.BodyHandlers.ofString());
    }
    private int code(HttpResponse<String> res) throws Exception {return json.readTree(res.body()).required("code").intValue();}

    @Test void merchantCookieOnlyRestoreAndAuthorizedWritesKeepServerSideRevocation() throws Exception {
        var login=merchant("POST",LOGIN,Map.of("shortId","3902785","password",LocalMysql.PASSWORD),null,0);
        assertEquals(200,code(login));
        assertFalse(json.readTree(login.body()).required("data").has("token"));
        String value=WebFixtureCookies.credential(login.headers().allValues("Set-Cookie"),MerchantWebAuth.COOKIE_NAME);
        String cookie=MerchantWebAuth.COOKIE_NAME+"="+value;
        var reset=merchant("GET",RESTORE,null,cookie,0);
        assertEquals(200,code(reset));
        assertFalse(json.readTree(reset.body()).required("data").has("token"));
        assertEquals(200,code(merchant("GET","/merchant-api/v1/web/me",null,cookie,2)));
        assertEquals(200,code(merchant("GET","/merchant-api/v1/profile-reviews",null,cookie,2)));
        var ticket=merchant("POST","/merchant-api/v1/ws/ticket",Map.of(),cookie,2);
        assertEquals(200,code(ticket));
        assertTrue(json.readTree(ticket.body()).at("/data/ticket").asText().matches("[A-Za-z0-9_-]{43}"));
        assertEquals(40906,code(merchant("POST","/merchant-api/v1/web/invoices",Map.of("period","2024-01"),cookie,2)));
        var signout=merchant("POST",LOGOUT,Map.of(),cookie,0);
        assertEquals(200,code(signout));
        assertTrue(signout.headers().allValues("Set-Cookie").stream().anyMatch(c->c.contains("Max-Age=0") && c.contains("Secure")));
        assertEquals(40100,code(merchant("GET",RESTORE,null,cookie,0)));
        assertEquals(40100,code(merchant("POST","/merchant-api/v1/ws/ticket",Map.of(),cookie,2)));
    }

    private int refreshCode(String route,String client,String refresh) throws Exception {
        var req=request(GUEST.at(0),APP+route).setHeader("X-Client-Type",client)
            .header("Content-Type","application/json").header("Idempotency-Key",key())
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(Map.of("refreshToken",refresh))));
        return code(http.send(req.build(),HttpResponse.BodyHandlers.ofString()));
    }
    @Test void mobileRefreshIsBoundToOriginalClientAndLogoutRevokesExpiredAccessSession() throws Exception {
        var signed=post(GUEST.at(0),APP+"password-login",Map.of("bossShortId","3902785","password",LocalMysql.PASSWORD));
        String refresh=signed.required("refreshToken").textValue();
        assertNotNull(refresh);
        assertEquals(40100,refreshCode("refresh","H5_BROWSER",refresh));
        var newLogin=post(GUEST.at(0),APP+"refresh",Map.of("refreshToken",refresh));
        String next=newLogin.required("refreshToken").textValue();
        assertNotEquals(refresh,next);
        assertEquals(1,db.update("""
            UPDATE usr_login_session SET expires_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND
            WHERE refresh_token_digest=UNHEX(?)
            """,GovernanceKeys.sha(next)));
        assertEquals(200,refreshCode("refresh/logout","APP_ANDROID",next));
        assertEquals(200,refreshCode("refresh/logout","APP_ANDROID",next));
        assertEquals(40100,refreshCode("refresh","APP_ANDROID",next));
        assertEquals(0,db.number("SELECT COUNT(*) FROM usr_login_session WHERE refresh_token_digest=UNHEX(?)",GovernanceKeys.sha(next)));
    }
}
