package cn.cangshuo.delta;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductFavoriteTest extends HttpSuite {
    private static final String SAVED="/api/v1/product-favorites";

    @Test void memberScopeReplayAndAccountIsolation() throws Exception {
        var buyer=login("4893512");
        var other=login("3902785");
        var path=SAVED+"/211";
        call(GUEST,"GET",SAVED,null,null,40100);
        call(buyer.merchant(2),"GET",SAVED,null,null,40001);
        call(buyer.at(3),"GET",SAVED,null,null,40301);
        call(buyer.at(3),"PUT",SAVED+"/311",null,key(),40301);
        call(buyer,"PUT",SAVED+"/311",null,key(),40400);
        call(buyer,"PUT",path,null,null,40002);
        var save=key();
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var replies=List.of(save,save,key()).stream()
                .map(k->pool.submit(()->call(buyer,"PUT",path,null,k,200))).toList();
            for(var reply:replies) assertTrue(reply.get().path("saved").asBoolean());
        }
        assertEquals(1,get(buyer,SAVED).size());
        assertTrue(get(other,SAVED).isEmpty());
        assertTrue(get(buyer,"/api/v1/favorites").isEmpty());
        call(buyer,"PUT",SAVED+"/212",null,save,40900);
        call(other,"DELETE",path,null,key(),200);
        assertEquals(211,get(buyer,SAVED).at("/0/productId").asLong());
        var remove=key();
        for(int i=0;i<2;i++) assertFalse(call(buyer,"DELETE",path,null,remove,200).path("saved").asBoolean());
        call(buyer,"PUT",path,null,save,200);
        assertTrue(get(buyer,SAVED).isEmpty(), "A replayed old save must not undo a later removal");
        call(buyer,"PUT",path,null,key(),200);
        call(buyer,"DELETE",path,null,remove,200);
        assertEquals(1,get(buyer,SAVED).size());
        db.update("UPDATE club_member_binding SET member_status='BLOCKED' WHERE club_id=2 AND user_id=107");
        try {
            call(buyer,"GET",SAVED,null,null,40301);
            call(buyer,"PUT",path,null,save,40301);
        } finally {
            db.update("UPDATE club_member_binding SET member_status='JOINED' WHERE club_id=2 AND user_id=107");
            call(buyer,"DELETE",path,null,key(),200);
        }
    }

    @Test void onlyVisibleSkusContributeAndShelfChangesTakeEffect() {
        var user=login("5371692");
        call(user,"PUT",SAVED+"/211",null,key(),200);
        call(user,"PUT",SAVED+"/212",null,key(),200);
        assertEquals(2,get(user,SAVED).size());
        var page=get(user,SAVED+"?pageSize=1&page=1");
        assertEquals(1,page.size());
        assertNotEquals(page.at("/0/productId"),get(user,SAVED+"?pageSize=1&page=2").at("/0/productId"));
        call(user,"GET",SAVED+"?pageSize=101",null,null,40000);
        db.update("UPDATE product SET on_sale=0 WHERE club_id=2 AND product_id=212");
        db.update("UPDATE sku_admission SET revoked_at=UTC_TIMESTAMP(3) WHERE club_id=2 AND sku_id=2101 AND client_type='APP_ANDROID'");
        try {
            var rows=get(user,SAVED);
            assertEquals(1,rows.size());
            assertEquals(5490,rows.at("/0/priceCents").asLong());
            call(user,"PUT",SAVED+"/212",null,key(),40400);
            db.update("UPDATE product_category SET active=0 WHERE club_id=2 AND category_id=21");
            assertTrue(get(user,SAVED).isEmpty());
            call(user,"PUT",SAVED+"/211",null,key(),40400);
            for(long id:List.of(211L,212L)) call(user,"DELETE",SAVED+"/"+id,null,key(),200);
        } finally {
            db.update("UPDATE product_category SET active=1 WHERE club_id=2 AND category_id=21");
            db.update("UPDATE sku_admission SET revoked_at=NULL WHERE club_id=2 AND sku_id=2101 AND client_type='APP_ANDROID'");
            db.update("UPDATE product SET on_sale=1 WHERE club_id=2 AND product_id=212");
        }
        assertTrue(get(user,SAVED).isEmpty());
    }
}
