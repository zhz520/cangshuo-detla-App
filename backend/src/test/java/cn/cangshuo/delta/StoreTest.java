package cn.cangshuo.delta;

import java.io.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StoreTest extends HttpSuite {
    static final String HOME="/api/v1/club/home", JOIN="/api/v1/my-clubs/join";
    @Test void visitorAndTenantCatalog() throws Exception {
        assertEquals(1,get(GUEST,"/api/v1/bootstrap").path("officialExperienceClubId").asLong());
        assertEquals(990,get(GUEST,HOME).at("/products/0/priceCents").asLong());
        call(GUEST.at(2),"GET",HOME,null,null,40301);
        call(new User("invalid",1,"PLAYER_MODE"),"GET",HOME,null,null,40100);
        call(GUEST.at(0),"GET",HOME,null,null,40000);
        var u=login("3902785");
        assertEquals(2,u.club());
        var home=get(u,HOME);
        assertEquals(2,home.at("/club/clubId").asLong());
        assertEquals(2,home.path("categories").size());
        assertEquals(1,home.path("announcements").size());
        assertFalse(home.path("banners").isEmpty());
        var r=http.send(request(u,home.at("/banners/0/imageUrl").asText()).build(),HttpResponse.BodyHandlers.ofByteArray());
        assertNotNull(javax.imageio.ImageIO.read(new ByteArrayInputStream(r.body())));
        String c="/api/v1/club/";
        assertEquals(212,get(u,c+"products?sort=PRICE_DESC&pageSize=1").at("/items/0/productId").asLong());
        assertEquals(1,get(u,c+"products?categoryId=22&keyword=复盘").path("items").size());
        assertEquals(2,get(u,c+"products/211").path("skus").size());
        assertEquals(3,get(u,c+"price-sheet").size());
        assertEquals(21,get(u,c+"announcements/21").get("announcementId").asLong());
        assertEquals(1,get(u,c+"players?status=IDLE").size());
        var player=get(u,c+"players/210");
        assertEquals(7,get(u,"/api/v1/profile").path("tiers").size());
        assertEquals(2,get(u,c+"announcements/21").path("paragraphs").size());
        var visitor=login("6942803");
        var offer=Map.of("skuId",1101,"quantity",2);
        call(visitor,"POST","/api/v1/orders/quote",offer,key(),40203);
        assertEquals(1980,post(visitor,DemoController.ORDERS+"/quote",offer).path("payAmountCents").asLong());
        db.update("UPDATE club_player_profile SET designation_bps=500 WHERE club_id=2 AND player_profile_id=210");
        try {
            assertEquals(4180,post(login("4893512"),"/api/v1/orders/quote",
                Map.of("skuId",2101,"quantity",2,"playerId",210)).path("payAmountCents").asLong());
        } finally {
            db.update("UPDATE club_player_profile SET designation_bps=0 WHERE club_id=2 AND player_profile_id=210");
        }
        assertEquals(500,get(GUEST,c+"players/110").path("designationBps").asInt());
        assertEquals(2,player.get("reviews").size());
        assertEquals("audio/wav",http.send(request(u,player.get("voiceUrl").asText()).build(),
            HttpResponse.BodyHandlers.discarding()).headers().firstValue("content-type").orElseThrow());
        var board=get(u,c+"rankings?type=BOSS");
        assertFalse(board.get("items").toString().contains("匿名会员"));
        assertEquals(1990,board.at("/me/score").asLong());
        var rated=get(u,c+"rankings?period=MONTH&subType=RATING_POPULARITY");
        assertEquals("POSITIVE_REVIEWS",rated.path("unit").asText());
        assertEquals(2,rated.at("/items/0/score").asLong());
        var weekly=get(GUEST,c+"rankings?period=WEEK");
        assertEquals("ORDERS",weekly.path("unit").asText());
        assertTrue(weekly.path("me").isNull());
        for(String path:List.of("players/310","announcements/31","media/2/31","products/311"))
            call(u,"GET",c+path,null,null,40400);
        call(u.at(1),"GET",HOME,null,null,40301);
        call(u.at(3),"GET",HOME,null,null,40301);
    }

    @Test void concurrentInviteSwitchLeave() throws Exception {
        var u=login("7281946").at(0);
        var code=Map.of("inviteCode"," /s/ 潮汐 ａ B 8 ");
        assertEquals(2,post(u,"/api/v1/clubs/resolve-invite",code).path("clubId").asLong());
        call(u,"POST",JOIN,code,null,40002);
        long before=db.number("SELECT joined_count FROM club_invite_code WHERE club_id=2 AND invite_code_norm='潮汐AB8'");
        String key=key();
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks=List.of(key,key,key()).stream().map(k->executor.submit(()->call(u,"POST",JOIN,code,k,200))).toList();
            for(var t:tasks) assertEquals(2,t.get().path("lastActiveClubId").asLong());
        }
        assertEquals(before+1,db.number("SELECT joined_count FROM club_invite_code WHERE club_id=2 AND invite_code_norm='潮汐AB8'"));
        assertTrue(get(u,"/api/v1/bootstrap").get("officialExperienceClubId").isNull());
        post(u,JOIN,Map.of("inviteCode","山岚66"));
        call(u.at(2),"GET",HOME,null,null,40301);
        String pref="/api/v1/my-clubs/2/preferences";
        call(u.at(2),"PATCH",pref,Map.of("activate",true,"pinned",true),key,200);
        call(u.at(2),"PATCH",pref,Map.of("pinned",false),key,40900);
        assertEquals(2,get(u,"/api/v1/my-clubs").path("lastActiveClubId").asLong());
        assertTrue(get(u.at(2),"/api/v1/my-clubs/2/leave-check").get("canLeave").asBoolean());
        for(long club:List.of(2L,3L)) call(u.at(club),"DELETE","/api/v1/my-clubs/"+club,null,key(),200);
        assertEquals(1,get(u,"/api/v1/bootstrap").path("lastActiveClubId").asLong());
    }

    @Test void liveStaffAndPrivateMedia() throws Exception {
        var staff=login("3902785").merchant(2);
        String path="/merchant-api/v1/me";
        var perms=get(staff,path).get("permissions").toString();
        assertTrue(perms.contains("catalog.read") && perms.contains("staff.read"));
        call(staff.at(2),"GET",path,null,null,40001);
        call(staff.merchant(3),"GET",path,null,null,40302);
        db.update("UPDATE club_staff SET staff_status='INACTIVE' WHERE staff_id=201");
        try { call(staff,"GET",path,null,null,40302); }
        finally { db.update("UPDATE club_staff SET staff_status='ACTIVE' WHERE staff_id=201"); }
        var user=staff.at(2);
        var out=new ByteArrayOutputStream();
        out.write("--boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"p.png\"\r\nContent-Type: image/png\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        out.write((byte[])db.one("SELECT content FROM media_file WHERE club_id=2 AND media_id=21").get("content"));
        out.write("\r\n--boundary--\r\n".getBytes(StandardCharsets.UTF_8));
        var res=http.send(request(user,"/api/v1/media").header("Idempotency-Key",key())
            .header("Content-Type","multipart/form-data; boundary=boundary")
            .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,res.statusCode(),res.body());
        var url=json.readTree(res.body()).at("/data/url").asText();
        assertEquals(200,http.send(request(user,url).build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        call(login("5371692"),"GET",url,null,null,40400);
    }
}
