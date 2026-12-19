package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OperationsAnalyticsTest extends HttpSuite {
    private static final String PLATFORM="/ops/manage/analytics";
    private static final String MERCHANT="/merchant-api/v1/reports/analytics";
    private final PlatformAdminFixture fx=new PlatformAdminFixture(this);

    private String staff(String id) throws Exception {
        var login=request(GUEST.merchant(0),"/merchant-api/v1/auth/password-login")
            .setHeader("X-Client-Type","MERCHANT_WEB").header("Origin",base())
            .header("Idempotency-Key",key()).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(
                Map.of("shortId",id,"password",LocalMysql.PASSWORD))));
        var response=http.send(login.build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());
        return WebFixtureCookies.credential(response.headers().allValues("Set-Cookie"),MerchantWebAuth.COOKIE_NAME);
    }

    private JsonNode merchant(String token,int club,String query,int code) throws Exception {
        var req=request(GUEST.merchant(club),MERCHANT+query).setHeader("X-Client-Type","MERCHANT_WEB")
            .header("Origin",base());
        if(token!=null)req.header("Cookie",MerchantWebAuth.COOKIE_NAME+"="+token);
        var response=http.send(req.GET().build(),HttpResponse.BodyHandlers.ofString());
        var node=json.readTree(response.body());
        assertEquals(code,node.path("code").asInt(),query);
        assertEquals(code==200?200:code/100,response.statusCode());
        if(code!=200)assertTrue(node.path("data").isNull() || node.path("data").isMissingNode());
        return node.path("data");
    }

    @Test void exactDaysAndLiveWebPermissions() throws Exception {
        var root=fx.first();
        var finance=fx.delegate(root,"FINANCE_READER");
        String peer=staff("5371692");
        String seven="?days=7";
        fx.api(null,PLATFORM+seven,null,null,40100);
        fx.api(finance.token(),PLATFORM+seven,null,null,40302);
        merchant(null,2,seven,40100);
        merchant(peer,3,seven,40301);
        call(login("5371692").merchant(2),"GET",MERCHANT+seven,null,null,40302);
        call(new User(peer,2,"MERCHANT_MODE"),"GET",MERCHANT+seven,null,null,40100);
        for(String query:List.of("","?days=","?days=0","?days=8","?days=31","?days=07",
                "?days=7.0","?days=7&days=30","?days=7&clubId=3")) {
            fx.api(root.token(),PLATFORM+query,null,null,40000);
            merchant(peer,2,query,40000);
        }
        merchant(peer,2,seven,200);
        var grants=db.one("SELECT permissions_json perms FROM club_role WHERE club_id=2 AND role_id=302").get("perms");
        try {
            db.update("UPDATE club_role SET permissions_json=JSON_ARRAY('finance.read') WHERE club_id=2 AND role_id=302");
            merchant(peer,2,seven,40302);
        } finally {
            db.update("UPDATE club_role SET permissions_json=? WHERE club_id=2 AND role_id=302",grants);
        }
    }

    // Actual FK-bound action + attempt in this HttpSuite's disposable MySQL schema.
    private long paid(int club,int buyer,int product,int sku,long cents,LocalDateTime at) {
        long order=Db.id(),action=Db.id();
        String attempt="P"+order;
        db.update("""
            INSERT INTO trd_order(order_id,club_id,order_no,customer_user_id,order_mode,product_id,sku_id,
                product_snapshot_json,total_amount_cents,pay_amount_cents,sub_mchid,platform_fee_rate_bps)
            VALUES(?,?,?,?,'SELF_DISPATCH',?,?,JSON_OBJECT(),?,?,?,600)
            """,order,club,"O"+order,buyer,product,sku,cents,cents,"LOCAL-"+club);
        db.update("""
            INSERT INTO fin_action(action_id,club_id,order_id,kind,biz_no,channel,config_version,receiver_ref,
                cfg_verified,amount_cents,request_digest,state)
            VALUES(?,?,?,'PAY',?,'WECHAT_ISV_PS',1,?,1,?,UNHEX(SHA2(?,256)),'UNKNOWN')
            """,action,club,order,attempt,"LOCAL-"+club,cents,attempt);
        db.update("""
            INSERT INTO payment_attempt(club_id,order_id,action_id,attempt_no,amount_cents,state)
            VALUES(?,?,?,?,?,'PENDING_CONFIRM')
            """,club,order,action,attempt,cents);
        db.update("UPDATE payment_attempt SET state='PAID_CONFIRMED' WHERE club_id=? AND order_id=?",club,order);
        db.update("UPDATE fin_action SET state='SUCCESS',channel_no=? WHERE club_id=? AND action_id=?",
            "LOCAL"+attempt,club,action);
        db.update("""
            UPDATE trd_order SET paid_at=?,paid_attempt_no=?,paid_config_version=1,channel_trade_no=?,
                order_status='WAIT_GRAB' WHERE club_id=? AND order_id=?
            """,at,attempt,"LOCAL"+attempt,club,order);
        return order;
    }

    private static void calendar(JsonNode data,int days,LocalDate today) {
        assertTrue(data.required("days").isInt());
        assertEquals(days,data.get("days").intValue());
        assertEquals(today,Instant.parse(data.required("asOf").textValue()).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate());
        assertEquals(days,data.required("trend").size());
        for(int i=0;i<days;i++) {
            var day=data.get("trend").get(i);
            assertEquals(today.minusDays(days-1-i).toString(),day.required("date").textValue());
            for(String field:List.of("paidOrders","buyers","newUsers"))assertTrue(day.required(field).isInt());
            assertTrue(day.required("gmvCents").textValue().matches("0|[1-9][0-9]*"));
        }
    }

    @Test void shanghaiCalendarConfirmedGrossAmountsRankAndOptionalFinance() throws Exception {
        var root=fx.first();
        var ops=fx.delegate(root,"OPERATIONS_READER");
        String owner=staff("3902785");
        LocalDate today=db.jdbcTime().plusHours(8).toLocalDate();
        var start=today.minusDays(6).atStartOfDay().minusHours(8);
        var lastMillis=start.plusDays(1).minusNanos(1_000_000);
        long huge=9007199254740993L;
        long refunded=paid(2,107,211,2101,huge,start);
        db.update("UPDATE trd_order SET order_status='REFUNDED',refunded_online_cents=? WHERE order_id=?",huge,refunded);
        paid(2,107,211,2102,7,lastMillis);
        long split=paid(2,102,212,2103,1000,start.plusDays(1));
        paid(3,108,311,3101,500,start);
        paid(1,105,111,1101,9999,start);
        paid(2,107,211,2101,13,start.minusNanos(1_000_000));
        paid(2,107,211,2101,19,start.minusDays(23));
        paid(2,107,211,2101,23,start.minusDays(23).minusNanos(1_000_000));
        paid(2,107,211,2101,31,start.plusDays(7));
        db.update("UPDATE usr_account SET created_at=? WHERE user_id IN (102,108)",start);
        db.update("UPDATE club_member_binding SET joined_at=? WHERE user_id IN (107,108)",lastMillis);
        db.update("""
            INSERT INTO cs_boss_lock_record(lock_id,club_id,cs_staff_id,boss_user_id,boss_short_id,locked_at,
                lock_status,matched_order_count) VALUES(?,2,201,107,'4893512',?,'EXPIRED',2),
                (?,2,201,102,'3902785',?,'EXPIRED',0)
            """,Db.id(),start,Db.id(),start);
        db.update("""
            INSERT INTO trd_wechat_profit_sharing(ps_id,club_id,order_id,order_no,sub_mchid,wx_transaction_id,
                out_order_no,order_pay_amount_cents,split_base_pay_cents,snapshot_fee_rate_bps,planned_split_cents,
                actual_split_cents,rebate_offset_cents,ps_status,freeze_expire_at,split_completed_at)
            SELECT ?,club_id,order_id,order_no,sub_mchid,channel_trade_no,?,1000,1000,600,60,50,10,'SUCCESS',
                paid_at+INTERVAL 30 DAY,? FROM trd_order WHERE order_id=?
            """,Db.id(),key(),start.plusDays(2),split);

        var store=merchant(owner,2,"?days=7",200);
        calendar(store,7,today);
        assertEquals(2,store.at("/trend/0/paidOrders").intValue());
        assertEquals(1,store.at("/trend/0/buyers").intValue());
        assertEquals(1,store.at("/trend/0/newUsers").intValue());
        assertEquals("9007199254741000",store.at("/trend/0/gmvCents").textValue());
        assertEquals("1000",store.at("/trend/1/gmvCents").textValue());
        assertEquals("0",store.at("/trend/6/gmvCents").textValue());
        assertFalse(store.at("/trend/0").has("splitCents"));
        assertFalse(store.at("/trend/0").has("csLocks"));
        assertEquals(2,store.required("ranking").size());
        assertEquals("潮汐进阶陪练",store.at("/ranking/0/name").textValue());
        assertEquals("9007199254741000",store.at("/ranking/0/gmvCents").textValue());
        assertEquals(2,store.at("/ranking/0/paidOrders").intValue());
        var month=merchant(owner,2,"?days=30",200);
        calendar(month,30,today);
        assertEquals("19",month.at("/trend/0/gmvCents").textValue());
        assertEquals("13",month.at("/trend/22/gmvCents").textValue());

        var platform=fx.api(ops.token(),PLATFORM+"?days=7",null,null,200);
        calendar(platform,7,today);
        assertEquals(3,platform.at("/trend/0/paidOrders").intValue());
        assertEquals(2,platform.at("/trend/0/buyers").intValue());
        assertEquals(2,platform.at("/trend/0/newUsers").intValue());
        assertEquals("9007199254741500",platform.at("/trend/0/gmvCents").textValue());
        assertEquals(2,platform.at("/trend/0/csLocks").intValue());
        assertEquals(1,platform.at("/trend/0/csConverted").intValue());
        for(var day:platform.required("trend"))assertFalse(day.has("splitCents"));
        assertEquals(2,platform.required("ranking").size());
        assertEquals("潮汐电竞",platform.at("/ranking/0/name").textValue());
        assertEquals("9007199254742000",platform.at("/ranking/0/gmvCents").textValue());
        assertEquals(3,platform.at("/ranking/0/paidOrders").intValue());
        var all=fx.api(root.token(),PLATFORM+"?days=30",null,null,200);
        calendar(all,30,today);
        assertEquals("0",all.at("/trend/24/splitCents").textValue());
        assertEquals("50",all.at("/trend/25/splitCents").textValue());

        for(int i=1;i<=10;i++) {
            db.update("""
                INSERT INTO product(club_id,product_id,category_id,title,description,game,platform,cover_media_id)
                VALUES(2,?,21,?,'','战场','手游',21)
                """,400+i,"训练"+i);
            db.update("INSERT INTO product_sku(club_id,product_id,sku_id,name,unit,price_cents) VALUES(2,?,?,'单局','局',?)",
                400+i,4000+i,i);
            paid(2,107,400+i,4000+i,i,start);
        }
        var top=merchant(owner,2,"?days=7",200).required("ranking");
        assertEquals(10,top.size());
        assertEquals("训练10",top.get(2).required("name").textValue());
        assertEquals("训练3",top.get(9).required("name").textValue());
        try {
            db.update("UPDATE trd_order SET paid_attempt_no='missing' WHERE order_id=?",split);
            merchant(owner,2,"?days=7",40907);
            fx.api(root.token(),PLATFORM+"?days=7",null,null,40907);
        } finally {
            db.update("UPDATE trd_order SET paid_attempt_no=? WHERE order_id=?","P"+split,split);
        }
    }
}
