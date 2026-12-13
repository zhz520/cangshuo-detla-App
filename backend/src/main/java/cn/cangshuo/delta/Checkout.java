package cn.cangshuo.delta;

import java.util.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.TradeController.Item;

@RestController
@RequestMapping("/api/v1")
@Access(MEMBER)
class Checkout {
    private final Session s;
    private final Db db;
    private final Writes writes;
    private final DemoController demo;
    private final Trade trade;
    Checkout(Session s,Db db,Writes writes,DemoController demo,Trade trade) {
        this.s=s;this.db=db;this.writes=writes;this.demo=demo;this.trade=trade;
    }

    private static final ObjectMapper JSON=new ObjectMapper();
    private static final List<String> FIELDS=List.of("REGION","GAME_ID","TIER","NOTE");
    static String json(Object o) {
        if(o==null)return null;
        try{return JSON.writeValueAsString(o);}catch(JsonProcessingException e){throw fail(40000);}
    }
    static List<Long> parseIds(Object data) {
        if(data==null)return List.of();
        try{return Arrays.asList(JSON.readValue(data.toString(),Long[].class));}catch(JsonProcessingException e){throw fail(40000);}
    }
    static List<String> strings(Object data) {
        if(data==null)return List.of();
        try{return Arrays.asList(JSON.readValue(data.toString(),String[].class));}catch(JsonProcessingException e){throw fail(40000);}
    }
    static List<Long> ids(List<Long> selected) {
        if(selected==null)return List.of();
        var sorted=new TreeSet<>(selected);
        require(sorted.size()==selected.size(),40000);
        return List.copyOf(sorted);
    }
    static long unit(Db db,long club,Map<String,Object> p,List<Long> selected) {
        long unit=num(p,"price_cents");
        require(unit>0 && unit<=Integer.MAX_VALUE,40000);
        var remaining=new HashSet<>(ids(selected));
        if(remaining.isEmpty())return unit;
        for(var addon:db.list("""
            SELECT addon_id,price_cents FROM product_addon
            WHERE club_id=? AND product_id=? AND active=1 FOR SHARE
            """,club,p.get("product_id"))) {
            if(remaining.remove(num(addon,"addon_id"))) {
                long price=num(addon,"price_cents");
                require(price>=0 && price<=Integer.MAX_VALUE-unit,40000);
                unit+=price;
            }
        }
        require(remaining.isEmpty(),40320);
        return unit;
    }
    static void consume(Db db,long club,long buyer,Item item) {
        var row=db.find("SELECT quantity,addons FROM cart_item WHERE club_id=? AND user_id=? AND sku_id=? FOR UPDATE",
            club,buyer,item.skuId());
        require(row!=null && num(row,"quantity")==item.quantity() && parseIds(row.get("addons")).equals(ids(item.addonIds())),40907);
        require(db.update("DELETE FROM cart_item WHERE club_id=? AND user_id=? AND sku_id=?",club,buyer,item.skuId())==1,40907);
    }
    static void validateFields(Db db,long club,Item item) {
        var schema=db.one("""
            SELECT c.order_fields FROM product_category c JOIN product p USING(club_id,category_id)
            JOIN product_sku sk USING(club_id,product_id) WHERE sk.club_id=? AND sk.sku_id=? FOR SHARE
            """,club,item.skuId()).get("order_fields");
        var allowed=schema==null?FIELDS:strings(schema);
        var supplied=item.fields()==null?Map.<String,String>of():item.fields();
        require(FIELDS.containsAll(allowed) && allowed.containsAll(supplied.keySet()),40000);
        for(var key:allowed) {
            if("NOTE".equals(key))continue;
            String value=supplied.getOrDefault(key,"");
            require((schema==null || !value.isBlank()) && value.length()<=64,40000);
        }
    }

    @GetMapping("/checkout/{sku}") @Access(STORE)
    Api<?> options(@PathVariable long sku) {
        var row=db.one("SELECT p.game,p.purchase_mode purchaseMode,c.order_fields "+StoreController.ADMITTED+
            " AND sk.sku_id=?",s.club(),s.client(),sku);
        Object schema=row.remove("order_fields");
        row.put("fields",schema==null?FIELDS:strings(schema));
        row.put("required",schema!=null);
        return ok(row);
    }
    @GetMapping("/coupons")
    Api<?> coupons() {
        return ok(db.list("""
            SELECT c.coupon_id couponId,c.title,c.threshold_cents thresholdCents,c.discount_cents discountCents,
              c.expires_at expiresAt,q.user_id IS NOT NULL claimed
            FROM store_coupon c LEFT JOIN coupon_claim q ON q.club_id=c.club_id AND q.coupon_id=c.coupon_id AND q.user_id=?
            WHERE c.club_id=? AND c.active=1 AND c.expires_at>UTC_TIMESTAMP(3) AND q.order_id IS NULL AND q.demo_order_id IS NULL
            ORDER BY c.expires_at LIMIT 100
            """,s.user(),s.club()));
    }
    @PostMapping("/coupons/{id}/claim") @Access(value=MEMBER,write=true)
    Api<?> claim(@PathVariable long id) {
        return writes.run(id,()->{
            db.one("SELECT 1 FROM store_coupon WHERE club_id=? AND coupon_id=? AND active=1 AND expires_at>UTC_TIMESTAMP(3) FOR SHARE",
                s.club(),id);
            db.update("INSERT INTO coupon_claim(club_id,coupon_id,user_id) VALUES(?,?,?)",s.club(),id,s.user());
            return Map.of("couponId",id);
        });
    }
    record Basket(@NotEmpty @Size(max=30) List<@NotNull @Valid Item> items,@Positive Long couponId,@Positive Long expectedCents) {}
    @PostMapping("/checkout/quote")
    Api<?> quote(@RequestBody @Valid Basket basket){return ok(checkout(basket,false));}
    @PostMapping("/checkout/batch") @Access(value=MEMBER,write=true)
    Api<?> create(@RequestBody @Valid Basket basket){return writes.run(basket,()->checkout(basket,true));}

    private Object checkout(Basket basket,boolean create) {
        boolean simulated=flag(db.one("SELECT is_official_demo FROM club_tenant WHERE club_id=? FOR SHARE",s.club()),"is_official_demo");
        if(simulated)demo.official();
        var prices=new LinkedHashMap<Long,Long>();
        var quotes=new ArrayList<Object>();
        long largest=0,chosen=0,gross=0,discount=0;
        for(Item line:basket.items()) {
            require(!prices.containsKey(line.skuId()) && (basket.items().size()==1 || line.fromCart()),40000);
            Object quote=simulated?demo.price(line):trade.quote(line);
            quotes.add(quote);
            long amount=quote instanceof DemoController.Quote d?d.payAmountCents():((Trade.Quote)quote).payAmountCents();
            prices.put(line.skuId(),amount);
            if(amount>largest){largest=amount;chosen=line.skuId();}
            gross=Math.addExact(gross,amount);
            if(create) require(line.expectedCents()!=null && line.expectedCents()==amount,40907);
        }
        if(basket.couponId()!=null) {
            var coupon=db.find("""
                SELECT c.discount_cents FROM store_coupon c JOIN coupon_claim q USING(club_id,coupon_id)
                WHERE c.club_id=? AND c.coupon_id=? AND q.user_id=? AND c.active=1 AND c.expires_at>UTC_TIMESTAMP(3)
                AND c.threshold_cents<=? AND q.order_id IS NULL AND q.demo_order_id IS NULL FOR UPDATE
                """,s.club(),basket.couponId(),s.user(),largest);
            require(coupon!=null,40907);
            discount=num(coupon,"discount_cents");
        }
        long net=gross-discount;
        String channel=simulated?DemoController.CHANNEL:"WECHAT_ISV_PS";
        if(!create)return Map.of("prices",prices,"payAmountCents",net,"discountCents",discount,"channel",channel);
        require(basket.expectedCents()!=null && basket.expectedCents()==net,40907);
        long batch=id();
        var orders=new ArrayList<Long>();
        for(int index=0;index<basket.items().size();index++){
            Item item=basket.items().get(index);
            long off=item.skuId()==chosen?discount:0;
            var row=simulated?demo.createLine(item,(DemoController.Quote)quotes.get(index),batch,off)
                :trade.createLine(s.user(),item,(Trade.Quote)quotes.get(index),batch,off);
            long order=num(row,"orderId");
            orders.add(order);
            if(off>0)require(db.update("UPDATE coupon_claim SET "+(simulated?"demo_order_id":"order_id")+
                "=? WHERE club_id=? AND coupon_id=? AND user_id=? AND order_id IS NULL AND demo_order_id IS NULL",
                order,s.club(),basket.couponId(),s.user())==1,40907);
        }
        return Map.of("batchId",batch,"orderIds",orders,"payAmountCents",net,"channel",channel);
    }
}
