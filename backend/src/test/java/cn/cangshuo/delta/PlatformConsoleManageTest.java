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

        long uid=Long.parseLong(targetUserId);
        String originalAge=db.one("SELECT age_status FROM usr_account WHERE user_id=?",uid).get("age_status").toString();
        db.update("UPDATE usr_account SET age_status='MINOR' WHERE user_id=?",uid);
        try {
            fx.api(token,"/ops/manage/users/batch",Map.of("userIds",List.of(targetUserId),
                "action","SET_AGE_STATUS","ageStatus","ADULT_VERIFIED"),key(),40302);
            assertEquals("MINOR",db.one("SELECT age_status FROM usr_account WHERE user_id=?",uid).get("age_status"));
        } finally {db.update("UPDATE usr_account SET age_status=? WHERE user_id=?",originalAge,uid);}
        fx.api(token,"/ops/manage/users/batch",Map.of("userIds",List.of("9999999999999999999"),"action","FREEZE"),key(),40000);
        fx.api(token,"/ops/manage/clubs/batch",Map.of("clubIds",List.of("2"),"action","PAUSE"),key(),40302);
        fx.api(token,"/ops/manage/clubs/batch",Map.of("clubIds",List.of("2"),"action","RESUME"),key(),40302);

        // 2. Orders overview
        var orders=fx.api(token,"/ops/manage/orders?page=1&size=10",null,null,200);
        assertTrue(orders.path("items").isArray());

        // 3. Channels (SMS/Push/OAuth/Pay) config + encrypted secret never leaked + batch toggle
        var channels=fx.api(token,"/ops/manage/channels",null,null,200);
        assertEquals(6,channels.path("items").size());
        String sentinel=PlatformAdminFixture.secret();
        String channelReceipt=key();
        var sms=Map.of("channelKey","SMS_ALIYUN","enabled",true,
            "config",Map.of("provider","aliyun","signName","星阁竞技","templateLogin","SMS_10001"),
            "secrets",Map.of("accessKeyId","test-fixture-key-id","accessKeySecret",sentinel),"remark","本地短信配置");
        var savedSms=fx.api(token,"/ops/manage/channels/save",sms,channelReceipt,200);
        assertTrue(savedSms.path("enabled").asBoolean());
        assertTrue(savedSms.path("secretConfigured").asBoolean());
        assertFalse(savedSms.path("runtimeActivation").asBoolean());
        assertEquals(savedSms,fx.api(token,"/ops/manage/channels/save",sms,channelReceipt,200));
        var different=new HashMap<String,Object>(sms);
        different.put("secrets",Map.of("accessKeyId","test-fixture-key-id","accessKeySecret",PlatformAdminFixture.secret()));
        fx.api(token,"/ops/manage/channels/save",different,channelReceipt,40900);
        fx.api(token,"/ops/manage/channels/save",Map.of("channelKey","SMS_ALIYUN","enabled",false,
            "config",Map.of("accessKeySecret",sentinel)),key(),40000);

        var afterChannels=fx.api(token,"/ops/manage/channels",null,null,200);
        assertFalse(afterChannels.toString().contains(sentinel));
        var stored=db.one("SELECT config_json,secret_cipher FROM plat_channel_setting WHERE channel_key='SMS_ALIYUN'");
        assertFalse(stored.toString().contains(sentinel));
        assertTrue(stored.get("secret_cipher").toString().contains("."));
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_web_receipt WHERE CAST(result_json AS CHAR) LIKE ?","%"+sentinel+"%"));
        assertEquals(0,db.number("""
            SELECT COUNT(*) FROM plat_web_audit WHERE resource_id LIKE ? OR operation LIKE ?
            ""","%"+sentinel+"%","%"+sentinel+"%"));

        fx.api(token,"/ops/manage/channels/save",Map.of("channelKey","PAY_WECHAT_ISV","enabled",false,
            "config",Map.of("provider","WECHAT_ISV_PS"),"secrets",Map.of("apiV3Key",sentinel)),key(),40302);
        fx.api(token,"/ops/manage/channels/batch",Map.of("channelKeys",List.of("PAY_WECHAT_ISV"),"enabled",true),key(),40302);
        assertEquals(0,db.number("SELECT enabled FROM plat_channel_setting WHERE channel_key='PAY_WECHAT_ISV'"));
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
        var missingArtifact=Map.ofEntries(
            Map.entry("clientType","APP_ANDROID"),Map.entry("versionCode",3),Map.entry("versionName","1.0.2"),
            Map.entry("updateMode","MANDATORY"),Map.entry("minimumCode",3),Map.entry("rolloutBps",10000),
            Map.entry("downloadUrl",""),Map.entry("apkSha256",""),Map.entry("apkBytes",0),
            Map.entry("notes","缺少安装包"),Map.entry("status","ACTIVE"));
        fx.api(token,"/ops/manage/releases/save",missingArtifact,key(),40000);
        var invalidDraft=new HashMap<String,Object>(missingArtifact);
        invalidDraft.put("status","DRAFT");
        String invalidId=fx.api(token,"/ops/manage/releases/save",invalidDraft,key(),200).path("releaseId").asText();
        fx.api(token,"/ops/manage/releases/batch",Map.of("releaseIds",List.of(invalidId),"action","ACTIVATE"),key(),40000);
        assertEquals(2,db.number("SELECT version_code FROM app_release_package WHERE client_type='APP_ANDROID' AND status='ACTIVE'"));
        assertFalse(AndroidReleaseGate.validPackage("https://not-our-release.invalid/releases/android/app.apk",sha,123));
        assertFalse(AndroidReleaseGate.validPackage("https://club.idcgov.cn/releases/android/app.apk?redirect=x",sha,123));
        assertFalse(AndroidReleaseGate.validPackage("https://club.idcgov.cn/releases/android/app.apk",sha,AndroidReleaseGate.MAX_APK_BYTES+1));

        fx.api(token,"/ops/manage/patches/save",Map.ofEntries(
            Map.entry("clientType","APP_ANDROID"),Map.entry("patchKind","CONFIG"),
            Map.entry("baseVersionCode",0),Map.entry("patchVersion",1),Map.entry("rolloutBps",10000),
            Map.entry("downloadUrl",""),Map.entry("patchSha256",""),Map.entry("patchSignature",""),
            Map.entry("patchBytes",0),Map.entry("configJson",Map.of("showPromoBanner",true,"homeAnnouncement","欢迎体验 1.0")),
            Map.entry("notes","开启活动横幅"),Map.entry("status","ACTIVE")),key(),200);

        var l2=new HashMap<String,Object>(Map.ofEntries(
            Map.entry("clientType","APP_ANDROID"),Map.entry("patchKind","NATIVE_PATCH"),
            Map.entry("baseVersionCode",1),Map.entry("patchVersion",1),Map.entry("rolloutBps",10000),
            Map.entry("downloadUrl","https://club.idcgov.cn/releases/patches/v1_p1.patch"),
            Map.entry("patchSha256",patchSha),Map.entry("patchSignature",""),
            Map.entry("patchBytes",20480),Map.entry("configJson",Map.of()),
            Map.entry("notes","本地原生补丁草稿"),Map.entry("status","ACTIVE")));
        fx.api(token,"/ops/manage/patches/save",l2,key(),40302);
        l2.put("status","DRAFT");
        String l2id=fx.api(token,"/ops/manage/patches/save",l2,key(),200).path("patchId").asText();
        fx.api(token,"/ops/manage/patches/batch",Map.of("patchIds",List.of(l2id),"action","ACTIVATE"),key(),40302);

        // Optional package and typed L1 are public; unsupported native drafts never reach clients.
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
        assertFalse(bootData.path("hotUpdate").has("patch"));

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

        // Fixture of an already-published A10 policy, independent of the console package table.
        db.update("""
            INSERT INTO plat_web_publication(change_id,area,subject_key,seq,published,actor,actor_revision,body)
            VALUES(?,'A10','APP_ANDROID',1,1,?,?,?)
            """,Db.id(),root.actor(),root.revision(),json.writeValueAsString(Map.of(
                "client","APP_ANDROID","latestCode",3,"latestName","1.0.2","minimumCode",2,"rolloutBps",10000,"notes","A10 fixture")));
        fx.api(token,"/ops/manage/releases/save",Map.ofEntries(
            Map.entry("releaseId",relId),Map.entry("clientType","APP_ANDROID"),Map.entry("versionCode",2),Map.entry("versionName","1.0.1"),
            Map.entry("updateMode","OPTIONAL"),Map.entry("minimumCode",0),Map.entry("rolloutBps",10000),
            Map.entry("downloadUrl","https://club.idcgov.cn/releases/android/app-1.0.1.apk"),
            Map.entry("apkSha256",sha),Map.entry("apkBytes",12345678),
            Map.entry("notes","独立发布不能被普通推荐降级"),Map.entry("status","ACTIVE")),key(),200);
        var unchanged=http.send(bootReq,HttpResponse.BodyHandlers.ofString());
        var policy=json.readTree(unchanged.body()).path("data").path("version");
        assertEquals(2,policy.path("minimumCode").asInt());
        assertEquals(3,policy.path("latestCode").asInt());
        assertTrue(policy.path("updateRequired").asBoolean());
        assertFalse(policy.has("downloadUrl"));
    }

    @Test void userFullCrudPhonePasswordLoginAndClubOrderManage() throws Exception {
        var root=fx.first();
        String token=root.token();
        String phone="13800138899";
        String initialPwd="DeltaPass1234";

        // 1. Create user with phone + password
        var created=fx.api(token,"/ops/manage/users/save",Map.of(
            "phone",phone,"password",initialPwd,"status","ACTIVE"),key(),200);
        String newUid=created.path("userId").asText();
        assertTrue(created.path("created").asBoolean());
        assertFalse(created.path("shortId").asText().isBlank());

        // 2. Login via App API using phone + password (no short ID required)
        var loginRes=post(GUEST.at(0),"/api/v1/auth/password-login",Map.of(
            "phone",phone,"password",initialPwd,"deviceName","TestPhone"));
        assertFalse(loginRes.path("accessToken").asText().isBlank());
        assertEquals(created.path("shortId").asText(),loginRes.path("bossShortId").asText());

        // 3. Search by 11-digit phone & confirm total returned
        var found=fx.api(token,"/ops/manage/users?q="+phone+"&page=1&size=20",null,null,200);
        assertEquals(1,found.path("items").size());
        assertEquals(newUid,found.path("items").get(0).path("userId").asText());
        assertTrue(found.path("total").asLong()>=1);

        // 4. Update user phone + reset password
        String nextPhone="13900139988";
        String nextPwd="NewDeltaPass5678";
        fx.api(token,"/ops/manage/users/save",Map.of(
            "userId",newUid,"phone",nextPhone,"password",nextPwd,"status","ACTIVE"),key(),200);
        call(GUEST.at(0),"POST","/api/v1/auth/password-login",
            Map.of("phone",phone,"password",initialPwd),key(),40100);
        var relogin=post(GUEST.at(0),"/api/v1/auth/password-login",Map.of(
            "phone",nextPhone,"password",nextPwd,"deviceName","TestPhone"));
        assertFalse(relogin.path("accessToken").asText().isBlank());

        // 5. Delete clean user physically & verify login rejected
        var del=fx.api(token,"/ops/manage/users/delete",Map.of("userIds",List.of(newUid)),key(),200);
        assertEquals(1,del.path("deleted").asInt());
        call(GUEST.at(0),"POST","/api/v1/auth/password-login",
            Map.of("phone",nextPhone,"password",nextPwd),key(),40100);

        // 6. Club quick save (private club 2 allowed, official demo 1 rejected; non-financial fields only)
        fx.api(token,"/ops/manage/clubs/save",Map.of(
            "clubId","1","clubName","官方","noticeText","测试"),key(),40302);
        var savedClub=fx.api(token,"/ops/manage/clubs/save",Map.of(
            "clubId","2","clubName","潮汐电竞馆","noticeText","晚间营业至 02:00"),key(),200);
        assertEquals("潮汐电竞馆",savedClub.path("clubName").asText());
        assertTrue(savedClub.path("noticeUpdated").asBoolean());
        var nameOnly=fx.api(token,"/ops/manage/clubs/save",Map.of(
            "clubId","2","clubName","潮汐电竞主馆"),key(),200);
        assertEquals("潮汐电竞主馆",nameOnly.path("clubName").asText());
        assertFalse(nameOnly.path("noticeUpdated").asBoolean());

        // 7. Orders batch cancel endpoint validation
        var cancelNone=fx.api(token,"/ops/manage/orders/batch",
            Map.of("orderIds",List.of("999999999"),"action","CANCEL"),key(),200);
        assertEquals(0,cancelNone.path("affected").asInt());
    }
}
