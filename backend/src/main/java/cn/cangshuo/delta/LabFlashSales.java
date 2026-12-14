package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

// Not a production SKU approval. Explicit local lab with the same gateway, admission,
// price, consent, age and payment checks as normal orders. No channel adapter swap.
@RestController
@Profile("local & !prod")
@ConditionalOnProperty(name={"delta.lab-jobs.enabled","delta.local-pay"},havingValue="true")
class LabFlashSales {
    private final Db db;
    private final Session s;
    private final Writes writes;
    private final Trade trade;
    private final HttpServletRequest request;
    private final LabChecks checks;
    LabFlashSales(Db db,Session s,Writes writes,Trade trade,HttpServletRequest request,LabChecks checks,
                  WeChatIsv channel,@Value("${server.address}") String bind,ServerProperties server) {
        this.db=db; this.s=s; this.writes=writes; this.trade=trade; this.request=request; this.checks=checks;
        if(!(channel instanceof LocalIsv) || !"127.0.0.1".equals(bind)
            || server.getForwardHeadersStrategy()!=ServerProperties.ForwardHeadersStrategy.NONE)
            throw new IllegalStateException("Lab sales require direct loopback, no proxy and LocalIsv");
    }

    private long direct(boolean writing) {
        require("127.0.0.1".equals(request.getLocalAddr()) && "127.0.0.1".equals(request.getRemoteAddr())
            && ("127.0.0.1:"+request.getLocalPort()).equals(request.getHeader("Host")),40302);
        for(String name:Collections.list(request.getHeaderNames())) {
            String header=name.toLowerCase(Locale.ROOT);
            require(!header.equals("forwarded") && !header.startsWith("x-forwarded-") && !header.equals("x-real-ip"),40302);
        }
        checks.guard(writing);
        return s.club();
    }

    private long lockedOwner() {
        long club=direct(true);
        require(db.find("""
            SELECT 1 FROM club_tenant WHERE club_id=? AND owner_user_id=? AND is_official_demo=0
              AND club_status='ACTIVE' AND license_type='TEST' FOR UPDATE
            """,club,s.user())!=null,40302);
        require(db.find("""
            SELECT r.role_id FROM club_staff t JOIN club_staff_role_rel j USING(club_id,staff_id)
            JOIN club_role r USING(club_id,role_id)
            WHERE t.club_id=? AND t.staff_id=? AND t.user_id=? AND t.staff_status='ACTIVE'
              AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('catalog.write'))
            ORDER BY r.role_id LIMIT 1 FOR SHARE
            """,club,s.staff(),s.user())!=null,40302);
        return club;
    }

    record Plan(@Positive long skuId,@Positive long saleCents,@Min(1) @Max(10000) int capacity,
                @Positive long opensEpochMs,@Positive long closesEpochMs) {}
    @PostMapping("/merchant-api/v1/lab/flash-sales")
    @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> plan(@Valid @RequestBody Plan p) {
        return writes.run(this::lockedOwner,p,()->{
            var now=db.jdbcTime();
            var start=LocalDateTime.ofInstant(Instant.ofEpochMilli(p.opensEpochMs()),ZoneOffset.UTC);
            var end=LocalDateTime.ofInstant(Instant.ofEpochMilli(p.closesEpochMs()),ZoneOffset.UTC);
            require(!start.isBefore(now.minusMinutes(2)) && start.isBefore(end)
                && end.isAfter(now) && end.isBefore(now.plusDays(31)),40000);
            var sku=db.find("SELECT sk.price_cents "+StoreController.ADMITTED+
                " AND sk.sku_id=? AND p.purchase_mode='NORMAL' AND p.archived_at IS NULL FOR SHARE",
                s.club(),s.client(),p.skuId());
            require(sku!=null,40320);
            long original=num(sku,"price_cents");
            require(original<=Integer.MAX_VALUE && p.saleCents()<original,40000);
            require(db.find("""
                SELECT 1 FROM lab_flash_sale WHERE club_id=? AND sku_id=? AND opens_at<? AND closes_at>?
                LIMIT 1 FOR UPDATE
                """,s.club(),p.skuId(),end,start)==null,40907);
            long event=id();
            db.update("""
                INSERT INTO lab_flash_sale(club_id,sale_id,sku_id,creator_staff_id,original_cents,sale_cents,
                  opens_at,closes_at,capacity,available) VALUES(?,?,?,?,?,?,?,?,?,?)
                """,s.club(),event,p.skuId(),s.staff(),original,p.saleCents(),start,end,p.capacity(),p.capacity());
            return Map.of("saleId",event);
        });
    }

    @GetMapping("/api/v1/lab/flash-sales") @Access(MEMBER)
    Api<?> list() {
        long club=direct(false);
        return ok(db.list("""
            SELECT f.sale_id saleId,f.sku_id skuId,f.sale_cents saleCents,f.available,
              UNIX_TIMESTAMP(f.opens_at)*1000 opensEpochMs,UNIX_TIMESTAMP(f.closes_at)*1000 closesEpochMs,
              IF(f.opens_at<=UTC_TIMESTAMP(3),'OPEN','UPCOMING') phase
            """+StoreController.SOURCE+" JOIN lab_flash_sale f USING(club_id,sku_id) "+StoreController.FILTER+"""
               AND p.purchase_mode='NORMAL' AND p.archived_at IS NULL AND sk.price_cents=f.original_cents
               AND f.closes_at>UTC_TIMESTAMP(3) AND f.stock_check<>'BLOCKED'
               AND EXISTS (SELECT 1 FROM club_tenant WHERE club_id=f.club_id AND license_type='TEST'
                           AND club_status='ACTIVE' AND is_official_demo=0)
            ORDER BY f.opens_at,f.sale_id LIMIT 100
            """,club,s.client()));
    }

    // No facility to pass a coupon, designation, add-on, quantity, basket or different account.
    record Purchase(@Positive long skuId,@Positive long expectedCents,
                    @Size(max=4) Map<String,@NotNull @Size(max=500) String> fields) {}
    @PostMapping("/api/v1/lab/flash-sales/{sale}/orders") @Access(value=MEMBER,write=true)
    Api<?> buy(@PathVariable long sale,@Valid @RequestBody Purchase p) {
        return writes.run(()->{
            long club=direct(true);
            require(db.find("""
                SELECT 1 FROM club_tenant t JOIN club_member_binding b USING(club_id)
                WHERE t.club_id=? AND t.is_official_demo=0 AND t.license_type='TEST' AND t.club_status='ACTIVE'
                  AND b.user_id=? AND b.member_status='JOINED' FOR SHARE
                """,club,s.user())!=null,40301);
            return club;
        },List.of(sale,p),()->{
            long club=s.club();
            var item=new TradeController.Item(p.skuId(),1,null,false,null,false,List.of(),p.fields());
            var quote=trade.quote(item);
            var event=db.find("""
                SELECT capacity,available FROM lab_flash_sale WHERE club_id=? AND sale_id=? AND sku_id=?
                  AND sale_cents=? AND original_cents=? AND stock_check<>'BLOCKED' FOR UPDATE
                """,club,sale,p.skuId(),p.expectedCents(),quote.payAmountCents());
            require(event!=null && checks.balanced(club,sale,event),40907);
            require(db.find("""
                SELECT 1 FROM lab_flash_hold WHERE club_id=? AND sale_id=? AND buyer_id=?
                """,club,sale,s.user())==null,40907);
            // Same contract as a single discounted checkout: original price survives prepay re-quote;
            // the discount slot carries only the flash delta. No coupon_claim, no loyalty discount.
            var order=trade.createLine(s.user(),item,quote,null,quote.payAmountCents()-p.expectedCents());
            require(db.update("""
                UPDATE lab_flash_sale SET available=available-1,phase='OPEN'
                WHERE club_id=? AND sale_id=? AND available>0 AND opens_at<=UTC_TIMESTAMP(3)
                  AND closes_at>UTC_TIMESTAMP(3) AND phase<>'ENDED' AND stock_check<>'BLOCKED'
                """,club,sale)==1,40907);
            db.update("""
                INSERT INTO lab_flash_hold(club_id,sale_id,order_id,buyer_id,sale_cents)
                VALUES(?,?,?,?,?)
                """,club,sale,num(order,"orderId"),s.user(),p.expectedCents());
            return order;
        });
    }
}
