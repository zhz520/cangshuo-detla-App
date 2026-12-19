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

    // This class publishes an isolated minimum build of 2. Ordinary test traffic is
    // explicitly eligible; A10 tests still build separate requests with build 1.
    @Override HttpRequest.Builder request(User user,String path) {
        return super.request(user,path).header("X-App-Build","3");
    }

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
        for(String hold:List.of("PLAT_PAUSED","PLAT_BANNED")) {
            db.update("UPDATE usr_account SET account_status=? WHERE user_id=?",hold,uid);
            try {
                fx.api(token,"/ops/manage/users/save",Map.of("userId",targetUserId,"status","ACTIVE"),key(),40907);
                for(String action:List.of("FREEZE","UNFREEZE"))
                    assertEquals(0,fx.api(token,"/ops/manage/users/batch",Map.of("userIds",List.of(targetUserId),
                        "action",action),key(),200).path("affected").asInt());
                assertEquals(hold,db.one("SELECT account_status FROM usr_account WHERE user_id=?",uid).get("account_status"));
            } finally {db.update("UPDATE usr_account SET account_status='ACTIVE' WHERE user_id=?",uid);}
        }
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

    @Test void userProvisioningKeepsPhoneRecoveryA11AndPrivilegedIdentitiesSeparate() throws Exception {
        var root=fx.first();
        String actorToken=root.token(), phone="13800138899", initial=PlatformAdminFixture.secret();
        String reset=PlatformAdminFixture.secret();
        String newPhone="13900139988";
        var auth=GUEST.at(0);
        String route="/api/v1/auth/password-login";
        var draft=Map.of("phone",phone,"password",initial,"status","ACTIVE");
        fx.api(actorToken,"/ops/manage/users/save",draft,key(),40302);
        var invalid=new HashMap<String,Object>(draft);
        invalid.put("currentPassword",PlatformAdminFixture.secret());
        fx.api(actorToken,"/ops/manage/users/save",invalid,key(),40302);
        var create=new HashMap<String,Object>(draft);
        create.put("currentPassword",root.password());
        String once=key();
        var created=fx.api(actorToken,"/ops/manage/users/save",create,once,200);
        assertEquals(created,fx.api(actorToken,"/ops/manage/users/save",create,once,200));
        String uid=created.path("userId").asText(), shortId=created.path("shortId").asText();
        assertTrue(created.path("created").asBoolean());
        assertTrue(uid.matches("[1-9][0-9]{0,18}"));
        call(auth,"POST",route,Map.of("phone",phone,"bossShortId",shortId,"password",initial),null,40000);
        var signed=post(auth,route,Map.of("phone",phone,"password",initial,"deviceName","Fixture phone"));
        var session=new User(signed.path("accessToken").asText(),0,"PLAYER_MODE");
        assertFalse(session.token().isBlank());
        assertEquals(shortId,signed.path("bossShortId").asText());
        assertEquals(0,fx.api(actorToken,"/ops/manage/users?q="+phone,null,null,200).path("items").size());
        var byId=fx.api(actorToken,"/ops/manage/users?q="+uid,null,null,200).path("items").get(0);
        assertEquals(uid,byId.path("userId").asText());
        assertEquals("138****8899",byId.path("phone").asText());
        for(String value:List.of(phone,initial,root.password())) {
            assertEquals(0,db.number(
                "SELECT COUNT(*) FROM plat_web_receipt WHERE CAST(result_json AS CHAR) LIKE ?","%"+value+"%"));
        }

        fx.api(actorToken,"/ops/manage/users/save",Map.of("userId",uid,"phone",newPhone,
            "currentPassword",root.password()),key(),40302);
        fx.api(actorToken,"/ops/manage/users/save",Map.of("userId",uid,"shortId",shortId,
            "currentPassword",root.password()),key(),40302);
        fx.api(actorToken,"/ops/manage/users/save",Map.of("userId",uid,"password",reset),key(),40302);
        String owner=db.one("SELECT owner_user_id FROM club_tenant WHERE club_id=2").get("owner_user_id").toString();
        fx.api(actorToken,"/ops/manage/users/save",Map.of("userId",owner,"password",reset,
            "currentPassword",root.password()),key(),40302);
        fx.api(actorToken,"/ops/manage/users/save",Map.of("userId",uid,"password",reset,
            "currentPassword",root.password()),key(),200);
        call(session,"GET","/api/v1/my-clubs",null,null,40100);
        call(auth,"POST",route,Map.of("phone",phone,"password",initial),null,40100);
        var relogin=post(auth,route,Map.of("phone",phone,"password",reset));
        call(auth,"POST",route,Map.of("phone",newPhone,"password",reset),null,40100);
        var referral=fx.api(actorToken,"/ops/manage/users/delete",Map.of("userIds",List.of(uid,owner)),key(),200);
        assertEquals("REFER_TO_A11",referral.path("action").asText());
        assertEquals(1,referral.path("closureRequired").asInt());
        assertEquals(1,referral.path("protected").asInt());
        assertFalse(referral.has("deleted"));
        assertFalse(referral.has("archived"));
        assertEquals("ACTIVE",db.one("SELECT account_status FROM usr_account WHERE user_id=?",Long.parseLong(uid)).get("account_status"));

        var renewed=new User(relogin.path("accessToken").asText(),0,"PLAYER_MODE");
        var closure=post(renewed,"/api/v1/account/delete-request",Map.of("password",reset));
        assertFalse(closure.path("requestId").asText().isBlank());
        fx.api(actorToken,"/ops/manage/users/save",Map.of("userId",uid,"status","FROZEN"),key(),40907);
        fx.api(actorToken,"/ops/manage/users/save",Map.of("userId",uid,"password",initial,
            "currentPassword",root.password()),key(),40907);
        assertEquals(0,fx.api(actorToken,"/ops/manage/users/batch",Map.of("userIds",List.of(uid),
            "action","FREEZE"),key(),200).path("affected").asInt());
        assertEquals("ACTIVE",db.one("SELECT account_status FROM usr_account WHERE user_id=?",Long.parseLong(uid)).get("account_status"));
    }

    @Test void merchantPhoneAliasUsesTheSameAccountButStillRequiresLiveStaff() throws Exception {
        var row=db.one("SELECT user_id,phone_hash,phone_cipher FROM usr_account WHERE boss_short_id='3902785'");
        long uid=Db.num(row,"user_id");
        String phone="19900000365";
        var fixtureSecrets=new AccountSecrets("11".repeat(32));
        String hash=fixtureSecrets.phoneHash(phone);
        db.update("UPDATE usr_account SET phone_hash=?,phone_cipher=? WHERE user_id=?",
            hash,fixtureSecrets.encrypt("phone:"+hash,phone),uid);
        try {
            var login=Map.of("phone",phone,"password",LocalMysql.PASSWORD);
            String once=key();
            var data=merchantLogin(login,once,200);
            assertFalse(data.path("token").asText().isBlank());
            assertTrue(data.path("clubs").isArray());
            assertFalse(data.has("phone"));
            merchantLogin(login,once,40900);
            merchantLogin(Map.of("phone",phone,"shortId","3902785","password",LocalMysql.PASSWORD),key(),40000);
            merchantLogin(Map.of("phone","19900000364","password",LocalMysql.PASSWORD),key(),40100);
            var app=post(GUEST.at(0),"/api/v1/auth/password-login",login);
            assertEquals("3902785",app.path("bossShortId").asText());
            db.update("UPDATE usr_account SET account_status='FROZEN' WHERE user_id=?",uid);
            merchantLogin(login,key(),40100);
            call(GUEST.at(0),"POST","/api/v1/auth/password-login",login,null,40100);
        } finally {
            db.update("UPDATE usr_account SET account_status='ACTIVE',phone_hash=?,phone_cipher=? WHERE user_id=?",
                row.get("phone_hash"),row.get("phone_cipher"),uid);
        }
    }

    private com.fasterxml.jackson.databind.JsonNode merchantLogin(Object body,String key,int expected) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(base()+"/merchant-api/v1/auth/password-login"))
            .header("X-Client-Type","MERCHANT_WEB").header("X-Workspace-Mode","MERCHANT_MODE")
            .header("X-App-Version","1.0.0").header("Origin",base()).header("Idempotency-Key",key)
            .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        var result=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        var envelope=json.readTree(result.body());
        assertEquals(expected,envelope.path("code").asInt());
        assertEquals(expected==200?200:expected/100,result.statusCode());
        return WebFixtureCookies.merchantBody(envelope.path("data"),"auth/password-login",result);
    }

    @Test void ordinaryClubEditAndUnpaidOrderBatchDoNotTouchMoney() throws Exception {
        String token=fx.first().token();
        fx.api(token,"/ops/manage/clubs/save",Map.of(
            "clubId","1","clubName","Official","noticeText","Fixture"),key(),40302);
        var savedClub=fx.api(token,"/ops/manage/clubs/save",Map.of(
            "clubId","2","clubName","Local fixture club","noticeText","Fixture hours"),key(),200);
        assertEquals("Local fixture club",savedClub.path("clubName").asText());
        assertTrue(savedClub.path("noticeUpdated").asBoolean());
        var nameOnly=fx.api(token,"/ops/manage/clubs/save",Map.of(
            "clubId","2","clubName","Local fixture storefront"),key(),200);
        assertFalse(nameOnly.path("noticeUpdated").asBoolean());
        assertEquals("Fixture hours",db.one("SELECT notice_text FROM club_tenant WHERE club_id=2").get("notice_text"));

        var buyer=login("4893512").at(2);
        long coupon=Db.id(), blockedCoupon=Db.id();
        for(long c:List.of(coupon,blockedCoupon)) {
            db.update("""
                INSERT INTO store_coupon(club_id,coupon_id,title,threshold_cents,discount_cents,expires_at)
                VALUES(2,?,'isolated fixture',1500,100,UTC_TIMESTAMP(3)+INTERVAL 1 DAY)
                """,c);
            post(buyer,"/api/v1/coupons/"+c+"/claim",null);
        }
        var line=Map.of("skuId",2101,"quantity",1,"expectedCents",1990);
        long eligible=post(buyer,"/api/v1/checkout/batch",Map.of("items",List.of(line),
            "couponId",coupon,"expectedCents",1890)).at("/orderIds/0").asLong();
        long occupied=post(buyer,"/api/v1/checkout/batch",Map.of("items",List.of(line),
            "couponId",blockedCoupon,"expectedCents",1890)).at("/orderIds/0").asLong();
        String attempt=post(buyer,"/api/v1/pay/prepay",Map.of("orderId",occupied)).path("paymentAttemptId").asText();
        assertFalse(attempt.isBlank());
        long actions=db.number("SELECT COUNT(*) FROM fin_action");
        var command=Map.of("orderIds",List.of(Long.toString(eligible),Long.toString(occupied)),"action","CANCEL");
        String receipt=key();
        var cancelled=fx.api(token,"/ops/manage/orders/batch",command,receipt,200);
        assertEquals(1,cancelled.path("affected").asInt());
        assertEquals(cancelled,fx.api(token,"/ops/manage/orders/batch",command,receipt,200));
        assertEquals("CANCELLED",db.one("SELECT order_status FROM trd_order WHERE order_id=?",eligible).get("order_status"));
        assertEquals("WAIT_PAY",db.one("SELECT order_status FROM trd_order WHERE order_id=?",occupied).get("order_status"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM coupon_claim WHERE club_id=2 AND coupon_id=? AND order_id IS NULL",coupon));
        assertEquals(occupied,db.number("SELECT order_id FROM coupon_claim WHERE club_id=2 AND coupon_id=?",blockedCoupon));

        post(buyer,"/api/v1/local/pay/"+attempt+"/confirm",Map.of("state","CLOSED_UNPAID","amountCents",1890));
        db.update("UPDATE fin_action SET state='UNKNOWN' WHERE club_id=2 AND order_id=? AND kind='PAY'",occupied);
        assertEquals(0,fx.api(token,"/ops/manage/orders/batch",command,key(),200).path("affected").asInt());
        assertEquals("WAIT_PAY",db.one("SELECT order_status FROM trd_order WHERE order_id=?",occupied).get("order_status"));
        assertEquals(occupied,db.number("SELECT order_id FROM coupon_claim WHERE club_id=2 AND coupon_id=?",blockedCoupon));
        assertEquals(actions,db.number("SELECT COUNT(*) FROM fin_action"));
    }
}
