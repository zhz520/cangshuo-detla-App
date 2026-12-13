package cn.cangshuo.delta;

import java.util.*;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlayerExperienceTest extends HttpSuite {
    private static final String API="/api/v1/", CHAT=API+"conversations", MERCHANT="/merchant-api/v1/conversations";

    @Test void batchIsAtomicPricedAndReplaySafe() {
        var buyer=login("6942803").at(1);
        var minor=login("8629041").at(1);
        db.update("INSERT INTO product_category(club_id,category_id,name,order_fields) VALUES(1,911,'对局',JSON_ARRAY('REGION','GAME_ID','NOTE'))");
        db.update("""
            INSERT INTO product(club_id,product_id,category_id,title,description,game,platform,cover_media_id,on_sale)
            VALUES(1,911,911,'测试对局','','峡谷','手游',11,1)
            """);
        db.update("INSERT INTO product_sku(club_id,product_id,sku_id,name,unit,price_cents,on_sale) VALUES(1,911,9111,'A','局',1500,1),(1,911,9112,'B','局',700,1)");
        db.update("INSERT INTO sku_admission(club_id,sku_id,client_type,approved_at) VALUES(1,9111,'APP_ANDROID',UTC_TIMESTAMP(3)),(1,9112,'APP_ANDROID',UTC_TIMESTAMP(3))");
        db.update("INSERT INTO product_addon(club_id,product_id,addon_id,name,price_cents) VALUES(1,911,921,'复盘',100)");
        db.update("INSERT INTO store_coupon(club_id,coupon_id,title,threshold_cents,discount_cents,expires_at) VALUES(1,911,'测试',1400,200,UTC_TIMESTAMP(3)+INTERVAL 1 DAY)");
        var fields=Map.of("REGION","国服","GAME_ID","abc");
        var first=Map.of("quantity",1,"skuId",9111,"fromCart",true,"expectedCents",1600,"fields",fields,"addonIds",List.of(921));
        var second=Map.of("quantity",1,"skuId",9112,"fromCart",true,"expectedCents",700,"fields",fields);
        var basket=Map.of("items",List.of(first,second),"couponId",911,"expectedCents",2100);
        String batch=API+"checkout/batch";
        call(minor,"POST",batch,basket,key(),40319);
        post(buyer,API+"coupons/911/claim",null);
        assertEquals(2100,post(buyer,API+"checkout/quote",basket).get("payAmountCents").asLong());
        for(String mode:List.of("PAUSED","CONSULT")){
            db.update("UPDATE product SET purchase_mode=? WHERE club_id=1 AND product_id=911",mode);
            assertEquals(mode,get(buyer,API+"checkout/9111").get("purchaseMode").asText());
            call(buyer,"PUT",API+"cart/9111",Map.of("quantity",1),key(),40320);
            call(buyer,"POST",batch,basket,key(),40320);
            call(buyer,"POST",DemoController.ORDERS,first,key(),40320);
        }
        db.update("UPDATE product SET purchase_mode='NORMAL' WHERE club_id=1 AND product_id=911");
        call(buyer,"PUT",API+"cart/9111",Map.of("quantity",1,"addonIds",List.of(921)),key(),200);
        call(buyer,"POST",batch,basket,key(),40907);
        assertEquals(1,db.number("SELECT COUNT(*) FROM cart_item WHERE club_id=1 AND sku_id=9111"));
        call(buyer,"PUT",API+"cart/9112",Map.of("quantity",1),key(),200);
        var missing=new HashMap<String,Object>(second);
        missing.remove("fields");
        call(buyer,"POST",batch,Map.of("items",List.of(first,missing),"couponId",911,"expectedCents",2100),key(),40000);
        String k=key();
        var result=call(buyer,"POST",batch,basket,k,200);
        assertEquals(result.get("batchId"),call(buyer,"POST",batch,basket,k,200).get("batchId"));
        assertEquals(2,result.get("orderIds").size());
        assertEquals(0,db.number("SELECT COUNT(*) FROM cart_item WHERE club_id=1 AND sku_id IN (9111,9112)"));
        assertEquals(2,db.number("SELECT COUNT(*) FROM demo_order WHERE club_id=1 AND sku_id IN (9111,9112)"));
        post(buyer,API+"demo/batches/"+result.get("batchId").asText()+"/confirm",null);
        assertEquals(2,db.number("SELECT COUNT(*) FROM demo_order WHERE club_id=1 AND status='WAIT_GRAB' AND batch_id=?",result.get("batchId").asLong()));
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_order WHERE club_id=1 AND sku_id IN (9111,9112)"));
    }

    @Test void orphanPayPreventsCancellationRetryAndCouponRelease() {
        var buyer=login("4893512");
        db.update("INSERT INTO store_coupon(club_id,coupon_id,title,threshold_cents,discount_cents,expires_at) VALUES(2,913,'锁单',1500,100,UTC_TIMESTAMP(3)+INTERVAL 1 DAY)");
        post(buyer,API+"coupons/913/claim",null);
        var line=Map.of("skuId",2101,"quantity",1,"expectedCents",1990);
        var basket=Map.of("items",List.of(line),"couponId",913,"expectedCents",1890);
        long id=post(buyer,API+"checkout/batch",basket).at("/orderIds/0").asLong();
        var reference=Map.of("orderId",id);
        String no=post(buyer,API+"pay/prepay",reference).get("paymentAttemptId").asText();
        post(buyer,API+"local/pay/"+no+"/confirm",Map.of("state","CLOSED_UNPAID","amountCents",1890));
        for(String state:List.of("READY","SENT","UNKNOWN","DISPUTED","SUCCESS")) {
            db.update("UPDATE fin_action SET state=? WHERE club_id=2 AND order_id=? AND kind='PAY'",state,id);
            assertFalse(get(buyer,API+"pay/attempts/"+no).get("canRetryPay").asBoolean());
            call(buyer,"POST",API+"orders/"+id+"/cancel",null,key(),40907);
            call(buyer,"POST",API+"pay/prepay",reference,key(),40907);
            assertEquals(1,db.number("SELECT COUNT(*) FROM payment_attempt WHERE club_id=2 AND order_id=?",id));
            assertEquals(id,db.number("SELECT order_id FROM coupon_claim WHERE club_id=2 AND coupon_id=913"));
        }
        db.update("UPDATE fin_action SET state='CLOSED' WHERE club_id=2 AND order_id=? AND kind='PAY'",id);
        post(buyer,API+"orders/"+id+"/cancel",null);
        assertEquals(1,db.number("SELECT COUNT(*) FROM coupon_claim WHERE club_id=2 AND coupon_id=913 AND order_id IS NULL"));
    }

    @Test void completedReviewIsAnonymousAndEvidenceStaysPrivate() throws Exception {
        var buyer=login("6942803").at(1);
        var pro=login("2598374").booster(1);
        var oid=post(buyer,DemoController.ORDERS,Map.of("skuId",1101,"quantity",1,"expectedCents",990)).get("orderId").asText();
        String path=DemoController.ORDERS+"/"+oid;
        var review=Map.of("stars",4,"body","服务及时","tags",List.of("准时"),"anonymous",true,"mediaIds",List.of(951));
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
            SELECT 1,951,105,'REVIEW',mime_type,content FROM media_file WHERE club_id=1 AND media_id=11
            """);
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
            SELECT 1,952,105,'EVIDENCE',mime_type,content FROM media_file WHERE club_id=1 AND media_id=11
            """);
        call(buyer,"POST",path+"/reviews",review,key(),40907);
        post(buyer,path+"/confirm",null);
        post(pro,DemoController.HALL+"/"+oid+"/grab",null);
        post(pro,DemoController.JOBS+"/"+oid+"/complete",Map.of("detail","交付"));
        post(buyer,path+"/accept",null);
        assertFalse(get(buyer,path).get("progress").isEmpty());
        call(buyer,"POST",path+"/reviews",Map.of("stars",6,"anonymous",true),key(),40000);
        call(buyer,"POST",path+"/reviews",Map.of("stars",5,"anonymous",true,"mediaIds",List.of(952)),key(),40400);
        call(GUEST,"GET",API+"club/media/1/951",null,null,40400);
        post(buyer,path+"/reviews",review);
        call(buyer,"POST",path+"/reviews",review,key(),40907);
        assertEquals("匿名玩家",get(GUEST,API+"products/111/reviews").at("/0/nickname").asText());
        assertEquals(200,http.send(request(GUEST,API+"club/media/1/951").GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        post(buyer,path+"/complaints",Map.of("reason","补交证据","evidenceMediaId",952));
        assertEquals("OPEN",get(buyer,path+"/service").at("/complaint/state").asText());
        call(pro.at(1),"GET",API+"club/media/1/952",null,null,40400);
    }

    @Test void directSupportChannelsAndReadReceiptsAreIndependent() {
        var buyer=login("4893512");
        var cs=login("3902785").merchant(2);
        String id=post(buyer,CHAT,Map.of("channel","PRESALE")).get("conversationId").asText();
        String other=post(buyer,CHAT,Map.of("channel","AFTERSALE")).get("conversationId").asText();
        assertNotEquals(id,other);
        post(buyer,CHAT+"/"+id+"/messages",Map.of("clientMessageId",key(),"productId",211));
        assertEquals(211,get(cs,MERCHANT+"/"+id+"/messages").at("/0/productId").asLong());
        call(buyer,"POST",CHAT+"/"+id+"/messages",Map.of("clientMessageId",key(),"productId",311),key(),40400);
        post(cs,MERCHANT+"/"+id+"/messages",Map.of("clientMessageId",key(),"body","回复"));
        assertEquals(1,get(buyer,CHAT).at("/0/unread").asInt());
        post(buyer,CHAT+"/read-all",null);
        assertEquals(0,get(buyer,CHAT).at("/0/unread").asInt());
        call(buyer,"POST",CHAT+"/"+id+"/rating",Map.of("stars",5),key(),40907);
        post(cs,MERCHANT+"/"+id+"/close",null);
        post(buyer,CHAT+"/"+id+"/rating",Map.of("stars",5));
        call(buyer,"POST",CHAT+"/"+id+"/rating",Map.of("stars",1),key(),40907);
        assertNotEquals(id,post(buyer,CHAT,Map.of("channel","PRESALE")).get("conversationId").asText());
    }
}
