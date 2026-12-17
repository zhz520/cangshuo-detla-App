package cn.cangshuo.delta;

import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

class PlatformConsoleManageTest extends HttpSuite {
    @DynamicPropertySource static void keys(DynamicPropertyRegistry r) {
        r.add("delta.account-key", () -> "11".repeat(32));
    }
    private final PlatformAdminFixture fx=new PlatformAdminFixture(this);

    @Test void superAdminDirectCrudBatchAndAndroidThreeModeUpdates() throws Exception {
        var root=fx.first();
        String token=root.token();

        // 1. Users list + batch freeze/unfreeze without password re-entry
        var users=fx.api(token,"/ops/manage/users?page=1&size=20",null,null,200);
        assertTrue(users.path("items").size()>=3);
        String targetUserId=null;
        for(var u:users.path("items")) {
            if("7281946".equals(u.path("shortId").asText())) { targetUserId=u.path("userId").asText(); break; }
        }
        assertNotNull(targetUserId);
        var frozen=fx.api(token,"/ops/manage/users/batch",
            Map.of("userIds",List.of(targetUserId),"action","FREEZE"),key(),200);
        assertEquals(1,frozen.path("affected").asInt());
        var unfrozen=fx.api(token,"/ops/manage/users/batch",
            Map.of("userIds",List.of(targetUserId),"action","UNFREEZE"),key(),200);
        assertEquals(1,unfrozen.path("affected").asInt());

        // 2. Orders overview
        var orders=fx.api(token,"/ops/manage/orders?page=1&size=10",null,null,200);
        assertTrue(orders.path("items").isArray());

        // 3. Channels (SMS/Push/OAuth/Pay) config + encrypted secret never leaked + batch toggle
        var channels=fx.api(token,"/ops/manage/channels",null,null,200);
        assertEquals(6,channels.path("items").size());
        var savedSms=fx.api(token,"/ops/manage/channels/save",Map.of(
            "channelKey","SMS_ALIYUN","enabled",true,
            "config",Map.of("provider","aliyun","signName","星阁竞技","templateLogin","SMS_10001"),
            "secrets",Map.of("accessKeyId","LTAI5tTestKeyId01","accessKeySecret","SuperSecretTestValue12345"),
            "remark","生产短信配置"),key(),200);
        assertTrue(savedSms.path("enabled").asBoolean());
        assertTrue(savedSms.path("secretConfigured").asBoolean());
        var afterChannels=fx.api(token,"/ops/manage/channels",null,null,200);
        assertFalse(afterChannels.toString().contains("SuperSecretTestValue12345"));
        fx.api(token,"/ops/manage/channels/batch",
            Map.of("channelKeys",List.of("SMS_ALIYUN","PUSH_JPUSH"),"enabled",false),key(),200);

        // 4. App releases (Optional -> Mandatory) + L1 Hot Config + L2 Native Hot Patch
        String sha="a".repeat(64);
        String patchSha="b".repeat(64);
        var rel=fx.api(token,"/ops/manage/releases/save",Map.ofEntries(
            Map.entry("clientType","APP_ANDROID"),Map.entry("versionCode",2),Map.entry("versionName","1.0.1"),
            Map.entry("updateMode","OPTIONAL"),Map.entry("minimumCode",0),Map.entry("rolloutBps",10000),
            Map.entry("downloadUrl","https://club.idcgov.cn/releases/android/app-1.0.1.apk"),
            Map.entry("apkSha256",sha),Map.entry("apkBytes",12345678),
            Map.entry("notes","修复部分机型样式与性能优化"),Map.entry("status","ACTIVE")),key(),200);
        String relId=rel.path("releaseId").asText();

        fx.api(token,"/ops/manage/patches/save",Map.ofEntries(
            Map.entry("clientType","APP_ANDROID"),Map.entry("patchKind","CONFIG"),
            Map.entry("baseVersionCode",0),Map.entry("patchVersion",1),Map.entry("rolloutBps",10000),
            Map.entry("downloadUrl",""),Map.entry("patchSha256",""),Map.entry("patchSignature",""),
            Map.entry("patchBytes",0),Map.entry("configJson",Map.of("showPromoBanner",true,"homeAnnouncement","欢迎体验 1.0")),
            Map.entry("notes","开启活动横幅"),Map.entry("status","ACTIVE")),key(),200);

        fx.api(token,"/ops/manage/patches/save",Map.ofEntries(
            Map.entry("clientType","APP_ANDROID"),Map.entry("patchKind","NATIVE_PATCH"),
            Map.entry("baseVersionCode",1),Map.entry("patchVersion",1),Map.entry("rolloutBps",10000),
            Map.entry("downloadUrl","https://club.idcgov.cn/releases/patches/v1_p1.patch"),
            Map.entry("patchSha256",patchSha),Map.entry("patchSignature",""),
            Map.entry("patchBytes",20480),Map.entry("configJson",Map.of()),
            Map.entry("notes","紧急修复聊天图片闪退"),Map.entry("status","ACTIVE")),key(),200);

        // Verify Android bootstrap sees optional update + L1 hot config + L2 native patch for build 1
        var bootReq=HttpRequest.newBuilder(URI.create(base()+"/api/v1/bootstrap"))
            .header("X-Client-Type","APP_ANDROID").header("X-Workspace-Mode","PLAYER_MODE")
            .header("X-App-Version","1.0.0").header("X-App-Build","1").GET().build();
        var bootRes=http.send(bootReq,HttpResponse.BodyHandlers.ofString());
        assertEquals(200,bootRes.statusCode());
        var bootData=json.readTree(bootRes.body()).path("data");
        assertEquals("OPTIONAL",bootData.path("version").path("updateMode").asText());
        assertEquals(sha,bootData.path("version").path("apkSha256").asText());
        assertFalse(bootData.path("version").path("updateRequired").asBoolean());
        assertEquals(1,bootData.path("hotUpdate").path("config").path("patchVersion").asInt());
        assertEquals(patchSha,bootData.path("hotUpdate").path("patch").path("patchSha256").asText());

        // Switch release to MANDATORY (minimumCode=2) and verify build 1 gets 42600 on normal API & updateRequired=true on bootstrap
        fx.api(token,"/ops/manage/releases/save",Map.ofEntries(
            Map.entry("releaseId",relId),Map.entry("clientType","APP_ANDROID"),Map.entry("versionCode",2),
            Map.entry("versionName","1.0.1"),Map.entry("updateMode","MANDATORY"),Map.entry("minimumCode",2),
            Map.entry("rolloutBps",10000),Map.entry("downloadUrl","https://club.idcgov.cn/releases/android/app-1.0.1.apk"),
            Map.entry("apkSha256",sha),Map.entry("apkBytes",12345678),
            Map.entry("notes","安全升级必须更新"),Map.entry("status","ACTIVE")),key(),200);

        var bootMandatory=http.send(bootReq,HttpResponse.BodyHandlers.ofString());
        assertEquals(200,bootMandatory.statusCode());
        assertTrue(json.readTree(bootMandatory.body()).path("data").path("version").path("updateRequired").asBoolean());
        var blockedReq=HttpRequest.newBuilder(URI.create(base()+"/api/v1/club/home"))
            .header("X-Client-Type","APP_ANDROID").header("X-Workspace-Mode","PLAYER_MODE")
            .header("X-App-Version","1.0.0").header("X-App-Build","1").header("X-Club-Id","1").GET().build();
        var blockedRes=http.send(blockedReq,HttpResponse.BodyHandlers.ofString());
        assertEquals(426,blockedRes.statusCode());
        assertEquals(42600,json.readTree(blockedRes.body()).path("code").asInt());

        // Batch disable release and confirm build 1 unblocked
        fx.api(token,"/ops/manage/releases/batch",Map.of("releaseIds",List.of(relId),"action","DISABLE"),key(),200);
        var unblockedRes=http.send(blockedReq,HttpResponse.BodyHandlers.ofString());
        assertEquals(200,unblockedRes.statusCode());
    }
}
