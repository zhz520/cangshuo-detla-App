package cn.cangshuo.delta;

import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StoreSearchTest extends HttpSuite {
    private static final String PATH="/api/v1/club/search";
    private Map<String,Object> query(String term) { return Map.of("keyword",term,"page",1,"pageSize",20); }
    private JsonNode search(User user,String term) { return call(user,"POST",PATH,query(term),null,200); }

    @Test void freshScopeNoPrivateMixAndOnlyPublicPreviews() {
        var user=login("3902785");
        var guest=search(GUEST,"峡谷");
        assertEquals(111,guest.at("/products/0/productId").asLong());
        assertEquals(110,guest.at("/players/0/playerId").asLong());
        assertEquals("",guest.get("historyScope").asText());
        var both=search(user," 节奏训练 ");
        assertEquals(211,both.at("/products/0/productId").asLong());
        assertEquals(210,both.at("/players/0/playerId").asLong());
        assertEquals(2,both.get("clubId").asLong());
        var visible=both.at("/players/0");
        assertEquals("晚星",visible.get("name").asText());
        for(String hidden:List.of("bossShortId","userId","prettyId","voiceUrl","bio","album"))
            assertFalse(visible.has(hidden));
        String namespace=both.get("historyScope").asText();
        assertTrue(namespace.matches("[a-f0-9]{64}"));
        assertEquals(namespace,search(login("3902785"),"晚星").get("historyScope").asText());
        assertNotEquals(namespace,search(login("4893512"),"晚星").get("historyScope").asText());
        assertTrue(search(user,"云山").get("players").isEmpty());
        assertTrue(search(user,"山岚").get("products").isEmpty());
        assertTrue(search(user,"%").get("products").isEmpty());
        assertEquals(212,search(user,"端游").at("/products/0/productId").asLong());
        for(var other:List.of(GUEST.at(2),user.at(1),user.at(3)))
            call(other,"POST",PATH,query(""),null,40301);
        call(user.merchant(2),"POST",PATH,query(""),null,40001);
        call(user,"POST",PATH,Map.of("keyword","","page",1,"pageSize",5,"clubId",3),null,40000);
        db.update("UPDATE club_member_binding SET member_status='BLOCKED' WHERE club_id=2 AND user_id=102");
        try { call(user,"POST",PATH,query(""),null,40301); }
        finally { db.update("UPDATE club_member_binding SET member_status='JOINED' WHERE club_id=2 AND user_id=102"); }
    }

    @Test void boundedPagesRespectVisibilityAndPriceInCents() {
        var user=login("4893512");
        var player=login("2598374").at(2);
        assertTrue(search(user,"长风").get("players").isEmpty());
        post(player,"/api/v1/my-clubs/join",Map.of("inviteCode","潮汐Ab8"));
        try {
            var first=post(user,PATH,Map.of("keyword","","page",1,"pageSize",1,"sort","PRICE_ASC"));
            var second=post(user,PATH,Map.of("keyword","","page",2,"pageSize",1,"sort","PRICE_ASC"));
            assertTrue(first.path("moreProducts").asBoolean() && first.path("morePlayers").asBoolean());
            assertFalse(second.path("moreProducts").asBoolean() || second.path("morePlayers").asBoolean());
            assertEquals(211,first.at("/products/0/productId").asLong());
            assertEquals(212,second.at("/products/0/productId").asLong());
            assertEquals(220,second.at("/players/0/playerId").asLong());
            var filtered=post(user,PATH,Map.of("keyword","","page",1,"pageSize",10,
                "platform","端游","minCents",3990,"maxCents",3990));
            assertEquals(1,filtered.get("products").size());
            assertEquals(212,filtered.at("/products/0/productId").asLong());
            assertEquals(2,filtered.get("players").size());
        } finally {
            call(player,"DELETE","/api/v1/my-clubs/2",null,key(),200);
        }
        assertTrue(search(user,"长风").get("players").isEmpty());
        db.update("UPDATE club_player_profile SET audit_status='FROZEN' WHERE club_id=2 AND player_profile_id=210");
        db.update("UPDATE sku_admission SET revoked_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND sku_id=2103");
        try {
            assertTrue(search(user,"晚星").get("players").isEmpty());
            assertTrue(search(user,"复盘").get("products").isEmpty());
        } finally {
            db.update("UPDATE club_player_profile SET audit_status='APPROVED' WHERE club_id=2 AND player_profile_id=210");
            db.update("UPDATE sku_admission SET revoked_at=NULL WHERE club_id=2 AND sku_id=2103");
        }
        for(String term:List.of("A".repeat(65),"界".repeat(54),"a\nb","x\u202Ey","x".repeat(3000)))
            call(user,"POST",PATH,query(term),null,40000);
        for(String field:List.of("page","pageSize","minCents")) {
            var input=new HashMap<>(query(""));
            input.put(field,-1);
            call(user,"POST",PATH,input,null,40000);
        }
        call(user,"POST",PATH,Map.of("keyword","","page",101,"pageSize",1),null,40000);
        call(user,"POST",PATH,Map.of("keyword","","page",1,"pageSize",25),null,40000);
    }

    @Test void removedAndBlockedPeopleCannotBeRediscoveredOrContacted() {
        var buyer=login("3902785");
        String root="/api/v1/club/players",chat="/api/v1/conversations",contactKey=key();
        var contact=Map.of("playerId",210);
        var first=call(buyer,"POST",chat,contact,contactKey,200);
        assertEquals("DIRECT",first.get("channel").asText());
        assertEquals(first,call(buyer,"POST",chat,contact,contactKey,200));
        call(buyer,"PUT","/api/v1/favorites/210",null,key(),200);
        try {
            for(String state:List.of("LEFT","BLOCKED")) {
                db.update("UPDATE club_member_binding SET member_status=? WHERE club_id=2 AND user_id=104",state);
                assertTrue(search(buyer,"晚星").get("players").isEmpty());
                assertTrue(get(buyer,root).isEmpty());
                call(buyer,"GET",root+"/210",null,null,40400);
                call(buyer,"GET","/api/v1/players/210/reviews",null,null,40400);
                assertTrue(get(buyer,"/api/v1/favorites").isEmpty());
                call(buyer,"POST",chat,contact,contactKey,40400);
                call(buyer,"POST",chat,contact,key(),40400);
            }
        } finally {
            db.update("UPDATE club_member_binding SET member_status='JOINED' WHERE club_id=2 AND user_id=104");
            call(buyer,"DELETE","/api/v1/favorites/210",null,key(),200);
        }
        assertEquals(210,get(buyer,root+"/210").path("playerId").asLong());
    }

    @Test void officialFallbackDoesNotTurnDisplayCardsIntoAccounts() {
        var user=login("6942803");
        String path="/api/v1/club/players/110";
        for(String state:List.of("LEFT","BLOCKED")) {
            try {
                db.update("UPDATE club_member_binding SET member_status=? WHERE club_id=1 AND user_id=106",state);
                assertTrue(search(GUEST,"黎明").get("players").isEmpty());
                call(GUEST,"GET",path,null,null,40400);
            } finally {
                db.update("UPDATE club_member_binding SET member_status='JOINED' WHERE club_id=1 AND user_id=106");
            }
        }
        assertEquals("黎明",get(GUEST,path).get("name").asText());
        displayCard(110);
        try {
            assertEquals("展示专属",get(GUEST,path).get("name").asText());
            call(user,"POST","/api/v1/conversations",Map.of("playerId",110),key(),40400);
        } finally {
            db.update("DELETE FROM demo_talent WHERE club_id=1 AND player_id=110");
        }
    }

    private void displayCard(int id) {
        db.update("""
            INSERT INTO demo_talent(club_id,player_id,name,game,group_name,order_count,designation_bps,available)
            VALUES(1,?,'展示专属','峡谷','展示',0,0,1)
            """,id);
    }

    private void review(User buyer,long order,Integer designation,String body) {
        db.update("""
            INSERT INTO demo_order(club_id,order_id,buyer,worker,sku_id,quantity,designation,addons,title,
              sku_name,urgent,amount_cents,status,paid_at)
            VALUES(1,?,105,106,1101,1,?,JSON_ARRAY(),'体验','单局',0,990,'COMPLETED',UTC_TIMESTAMP(3))
            """,order,designation);
        post(buyer,DemoController.ORDERS+"/"+order+"/reviews",Map.of("stars",5,"body",body,"anonymous",true));
    }

    @Test void followAndPublishedReviewsUseTheDisplayedIdentityOnly() {
        var buyer=login("6942803").at(1);
        String follows="/api/v1/favorites",target=follows+"/110",reviews="/api/v1/players/110/reviews";
        long unassigned=Db.id(),designated=Db.id();
        try {
            // Without display cards, the approved worker and the original review are visible.
            review(buyer,unassigned,null,"真人履约");
            assertEquals("真人履约",get(GUEST,reviews).at("/0/body").asText());
            call(buyer,"PUT",target,null,key(),200);
            assertEquals("黎明",get(buyer,follows).at("/0/name").asText());

            displayCard(118);
            call(GUEST,"GET",reviews,null,null,40400);
            call(buyer,"PUT",target,null,key(),40400);
            call(buyer,"DELETE",target,null,key(),200);
            assertTrue(get(buyer,follows).isEmpty());
            assertEquals(1,db.number("SELECT COUNT(*) FROM player_favorite WHERE club_id=1 AND user_id=105 AND player_profile_id=110"));

            // Numerically identical IDs must not mix follows or silently assign a worker review.
            displayCard(110);
            assertTrue(get(GUEST,reviews).isEmpty());
            assertTrue(get(buyer,follows).isEmpty());
            String request=key();
            call(buyer,"PUT",target,null,request,200);
            call(buyer,"PUT",target,null,request,200);
            assertEquals("展示专属",get(buyer,follows).at("/0/name").asText());
            call(buyer,"DELETE",target,null,key(),200);
            assertTrue(get(buyer,follows).isEmpty());
            assertEquals(1,db.number("SELECT COUNT(*) FROM player_favorite WHERE club_id=1 AND user_id=105 AND player_profile_id=110"));
            review(buyer,designated,110,"指定展示");
            var visible=get(GUEST,reviews);
            assertEquals(1,visible.size());
            assertEquals("指定展示",visible.at("/0/body").asText());
            assertEquals(2,get(GUEST,"/api/v1/products/111/reviews").size());
        } finally {
            db.update("DELETE FROM demo_review WHERE club_id=1 AND order_id IN (?,?)",unassigned,designated);
            db.update("DELETE FROM demo_order WHERE club_id=1 AND order_id IN (?,?)",unassigned,designated);
            db.update("DELETE FROM demo_favorite WHERE club_id=1 AND user_id=105 AND player_id=110");
            db.update("DELETE FROM demo_talent WHERE club_id=1 AND player_id IN (110,118)");
            db.update("DELETE FROM player_favorite WHERE club_id=1 AND user_id=105 AND player_profile_id=110");
        }
    }

    @Test void strictJsonRejectsAmbiguousInputs() throws Exception {
        for(String extra:List.of("\"page\":1.5","\"page\":\"1\"","\"minCents\":1.2","\"minCents\":\"1\"",
                "\"page\":1,\"sort\":0","\"page\":1,\"sort\":\"0\"","\"page\":1,\"page\":1","\"page\":1,\"other\":1")) {
            String suffix=extra.startsWith("\"minCents\"")?",\"page\":1":"";
            String text="{\"keyword\":\"\",\"pageSize\":1,"+extra+suffix+"}";
            var req=request(GUEST,PATH).header("Content-Type","application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(text)).build();
            var reply=http.send(req,java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(40000,json.readTree(reply.body()).path("code").asInt());
        }
        call(GUEST,"POST",PATH+"?page=1",query(""),null,40000);
        var plain=request(GUEST,PATH).header("Content-Type","text/plain")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(json.writeValueAsString(query("")))).build();
        assertEquals(400,http.send(plain,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());
    }

    @Test void searchCannotExhaustAuthBudget() throws Exception {
        // One minute boundary may occur; use a dedicated account and no clock manipulation.
        var user=login("5371692");
        var request=request(user,PATH).header("Content-Type","application/json")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(query("峡谷")))).build();
        int successes=0;
        while(successes<=90) {
            var reply=http.send(request,java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals("private, no-store",reply.headers().firstValue("Cache-Control").orElseThrow());
            if(reply.statusCode()==429) {
                assertEquals(42900,json.readTree(reply.body()).get("code").asInt());
                break;
            }
            assertEquals(200,reply.statusCode());
            successes++;
        }
        assertTrue(successes>=45 && successes<=90);
        assertEquals(2,login("5371692").club());
    }
}
