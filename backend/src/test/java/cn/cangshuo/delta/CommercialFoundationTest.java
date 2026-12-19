package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

class CommercialFoundationTest extends HttpSuite {
    @DynamicPropertySource static void keys(DynamicPropertyRegistry r) {
        GovernanceFixture.configure(r);
        r.add("delta.account-key", () -> "11".repeat(32));
    }

    private final PlatformAdminFixture fx = new PlatformAdminFixture(this);

    private HttpResponse<String> rawPlatform(String method, String path, Object body, String cookie, String key) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(base() + "/platform-api/v1" + path))
            .header("X-Client-Type", "PLATFORM_WEB")
            .header("Sec-Fetch-Site", "same-origin");
        if (cookie != null) b.header("Cookie", cookie);
        if (key != null) b.header("Idempotency-Key", key);
        if ("POST".equals(method)) {
            b.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body == null ? Map.of() : body)));
        } else {
            b.GET();
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void persistentAdminCookieSessionAndroidRefreshAndFullCommercialCrud() throws Exception {
        // 1. Admin HttpOnly Cookie login, cookie-only /auth/me sliding restore, and logout cookie clear
        var root = fx.first();
        String token = root.token();
        String superPwd = root.password();

        var loginRes = rawPlatform("POST", "/auth/login", Map.of("username", root.username(), "password", superPwd), null, key());
        assertEquals(200, loginRes.statusCode());
        var setCookie = loginRes.headers().allValues("Set-Cookie").stream()
            .filter(c -> c.startsWith(PlatformSession.COOKIE_NAME + "=")).findFirst().orElse("");
        assertTrue(setCookie.contains("HttpOnly") && setCookie.contains("SameSite=Strict"), setCookie);
        String cookiePair = setCookie.split(";", 2)[0];

        // Cookie-only /auth/me succeeds without Authorization header (fixes F5 logout!)
        var meRes = rawPlatform("GET", "/auth/me", null, cookiePair, null);
        assertEquals(200, meRes.statusCode(), meRes.body());
        assertEquals("9223372036854775807", json.readTree(meRes.body()).path("data").path("actorId").asText());

        // Logout revokes DB session and clears cookie
        var outRes = rawPlatform("POST", "/auth/logout", Map.of(), cookiePair, key());
        assertEquals(200, outRes.statusCode());
        assertTrue(outRes.headers().allValues("Set-Cookie").stream().anyMatch(c -> c.contains("Max-Age=0")));
        assertEquals(401, rawPlatform("GET", "/auth/me", null, cookiePair, null).statusCode());

        // 2. Android 30-day rotating refresh token flow
        String phone = "13900138800", pwd = "UserPass#2026";
        var createdUser = fx.api(token, "/ops/manage/users/save",
            Map.of("phone", phone, "password", pwd, "status", "ACTIVE", "currentPassword", superPwd), key(), 200);
        String uid = createdUser.path("userId").asText();

        var appLogin = call(GUEST.at(0), "POST", "/api/v1/auth/password-login",
            Map.of("phone", phone, "password", pwd), key(), 200);
        String rt1 = appLogin.path("refreshToken").asText();
        assertTrue(rt1.startsWith("drt_"), "refreshToken issued");
        assertEquals(7200, appLogin.path("expiresIn").asInt());
        assertEquals(2592000, appLogin.path("refreshExpiresIn").asInt());

        var refreshed = call(GUEST.at(0), "POST", "/api/v1/auth/refresh", Map.of("refreshToken", rt1), key(), 200);
        String rt2 = refreshed.path("refreshToken").asText();
        assertNotEquals(rt1, rt2);
        // Old refresh token is single-use and immediately rejected
        call(GUEST.at(0), "POST", "/api/v1/auth/refresh", Map.of("refreshToken", rt1), key(), 40100);

        // 3. Direct Club Creation + Invites + Cross-Club Products + Talents + CS Staff + App Config
        var newClub = fx.api(token, "/ops/manage/clubs/create", Map.of(
            "clubName", "星河电竞俱乐部", "ownerAccount", phone, "noticeText", "欢迎光临", "inviteCode", "星河88"
        ), key(), 200);
        String clubId = newClub.path("clubId").asText();
        assertTrue(Long.parseLong(clubId) > 1);

        var clubsList = fx.api(token, "/ops/manage/clubs?q=星河", null, null, 200);
        assertTrue(clubsList.path("total").asInt() >= 1);

        var prod = fx.api(token, "/ops/manage/products/save", Map.of(
            "clubId", clubId, "title", "三角洲护航单", "priceCents", 9800,
            "platform", "端游", "isHot", true, "onSale", true, "approveAndroid", true
        ), key(), 200);
        assertEquals("三角洲护航单", prod.path("title").asText());
        var prodsList = fx.api(token, "/ops/manage/products?clubId=" + clubId, null, null, 200);
        assertEquals(1, prodsList.path("total").asInt());

        var demoTalent = fx.api(token, "/ops/manage/talents/save", Map.of(
            "clubId", "1", "stageNickname", "官方测试达人", "game", "三角洲行动", "groupName", "王牌", "dutyStatus", "ON_DUTY"
        ), key(), 200);
        assertEquals("官方测试达人", demoTalent.path("stageNickname").asText());

        // Official Demo CS staff (must use a clean user not joined to private clubs)
        var csUser = fx.api(token, "/ops/manage/users/save",
            Map.of("phone", "13900138801", "password", pwd, "status", "ACTIVE", "currentPassword", superPwd), key(), 200);
        var csStaff = fx.api(token, "/ops/manage/cs/staff/save", Map.of(
            "clubId", "1", "userAccount", csUser.path("userId").asText(), "staffName", "官方客服小星",
            "queueTypes", List.of("PRE_SALE", "AFTER_SALE"), "dutyStatus", "ON_DUTY"
        ), key(), 200);
        assertEquals("官方客服小星", csStaff.path("staffName").asText());

        // App Global Config: Shortcuts, Banner, Notice, Entry Mode -> verify reflected in /bootstrap and /club/home
        fx.api(token, "/ops/manage/app/shortcuts/save", Map.of(
            "clubId", 0,
            "items", List.of(
                Map.of("slotNo", 1, "title", "严选价目", "iconKey", "PRICE", "actionType", "PRICE_SHEET", "actionTarget", "", "sortOrder", 1, "enabled", true),
                Map.of("slotNo", 2, "title", "快速下单", "iconKey", "ORDER", "actionType", "CATEGORY", "actionTarget", "", "sortOrder", 2, "enabled", true)
            )
        ), key(), 200);
        fx.api(token, "/ops/manage/app/banners/save", Map.of(
            "clubId", 0, "title", "全站活动图", "imageUrl", "https://club.idcgov.cn/media/public/" + "a".repeat(64) + ".jpg",
            "targetType", "NONE", "sortOrder", 1, "enabled", true
        ), key(), 200);
        fx.api(token, "/ops/manage/app/notices/save", Map.of(
            "clubId", 0, "displayType", "TICKER", "title", "平台欢迎公告", "body", "祝各位老板游戏愉快", "pinned", true, "enabled", true
        ), key(), 200);
        fx.api(token, "/ops/manage/app/settings/save", Map.of(
            "entryMode", "INVITE_FIRST", "inviteGateTitle", "请输入俱乐部邀请码",
            "inviteGateSubtitle", "暂无邀请码可先进入官方体验站", "officialDemoEnabled", true,
            "officialDemoCardTitle", "官方直营演示站", "officialDemoCardDesc", "体验完整流程",
            "maintenanceEnabled", false, "maintenanceMessage", "维护中"
        ), key(), 200);

        var boot = call(GUEST.at(0), "GET", "/api/v1/bootstrap", null, null, 200);
        assertEquals("INVITE_FIRST", boot.path("entryConfig").path("entryMode").asText());
        assertEquals("官方直营演示站", boot.path("entryConfig").path("officialDemoCard").path("name").asText());

        var home = call(GUEST.at(1), "GET", "/api/v1/club/home", null, null, 200);
        assertEquals("严选价目", home.path("shortcuts").get(0).path("title").asText());
        assertTrue(home.path("banners").toString().contains("全站活动图"));
        assertTrue(home.path("announcements").toString().contains("平台欢迎公告"));

        // User detail check
        var detail = fx.api(token, "/ops/manage/users/detail?userId=" + uid, null, null, 200);
        assertEquals(uid, detail.path("userId").asText());
        assertTrue(detail.path("clubs").size() >= 1);
    }
}
