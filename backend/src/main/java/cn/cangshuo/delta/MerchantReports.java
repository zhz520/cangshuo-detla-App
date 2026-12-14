package cn.cangshuo.delta;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

// Cohort: paid in [from,to] Shanghai days. Successful refund incidence is as of this snapshot.
// Cash-flow day rows instead follow each event's settlement date, using the existing finance engine.
@RestController
@RequestMapping("/merchant-api/v1/reports")
@Access(value=Access.Scope.MERCHANT,permission="finance.read")
class MerchantReports {
    private final Session s;
    private final Db db;
    private final FinanceReports finance;
    MerchantReports(Session s,Db db,FinanceReports finance){this.s=s;this.db=db;this.finance=finance;}
    private record Range(LocalDate from,LocalDate to) {
        LocalDateTime start(){return from.atStartOfDay().minusHours(8);}
        LocalDateTime end(){return to.plusDays(1).atStartOfDay().minusHours(8);}
        Range previous(){return new Range(from.minusDays(ChronoUnit.DAYS.between(from,to)+1),from.minusDays(1));}
    }
    private static Range range(LocalDate from,LocalDate to) {
        require(from.getYear()>=2000 && !to.isAfter(FinanceReports.yesterday()) && !to.isBefore(from)
            && ChronoUnit.DAYS.between(from,to)<31,40000);
        return new Range(from,to);
    }
    private static final String PAID="""
        FROM trd_order o WHERE o.club_id=? AND o.paid_attempt_no IS NOT NULL AND o.paid_at>=? AND o.paid_at<?
        """;
    private static Integer rate(long used,long total) {
        return total==0?null:Math.toIntExact(Math.multiplyExact(used,10000)/total);
    }
    private Map<String,Object> cohort(Range range) {
        var totals=db.one("""
            SELECT COUNT(*) paidOrders,COUNT(DISTINCT o.customer_user_id) paidCustomers,
                COUNT(DISTINCT IF(EXISTS(SELECT 1 FROM trd_order prior WHERE prior.club_id=o.club_id
                    AND prior.customer_user_id=o.customer_user_id AND prior.paid_attempt_no IS NOT NULL
                    AND prior.paid_at<?),o.customer_user_id,NULL)) returningCustomers,
                COALESCE(SUM(o.pay_amount_cents),0) paidCents,
                COALESCE(SUM(o.coupon_discount_cents),0) couponCents,
                COUNT(IF(o.coupon_discount_cents>0,1,NULL)) couponOrders,
                COUNT(IF(o.refunded_online_cents>0,1,NULL)) refundedOrders,
                COALESCE(SUM(o.refunded_online_cents),0) cohortRefundedCents
            """+PAID,range.start(),s.club(),range.start(),range.end());
        totals.put("from",range.from());totals.put("to",range.to());
        long orders=num(totals,"paidOrders"),customers=num(totals,"paidCustomers");
        totals.put("newPayingCustomers",customers-num(totals,"returningCustomers"));
        totals.put("returningBps",rate(num(totals,"returningCustomers"),customers));
        totals.put("refundBps",rate(num(totals,"refundedOrders"),orders));
        totals.put("averageCents",orders==0?null:num(totals,"paidCents")/orders);
        return totals;
    }
    private List<Map<String,Object>> daily(Range r) {
        var result=new ArrayList<Map<String,Object>>();
        for(LocalDate date=r.from();!date.isAfter(r.to());date=date.plusDays(1)){
            var data=finance.read(s.club(),date);
            var daily=new LinkedHashMap<String,Object>();
            for(String k:List.of("date","newMembers","paidOrders","paidCustomers","paidCents","refundedCents",
                "netPaidCents","netCashFeeCents","netRebateCents","playerEarnedCents","saved"))
                daily.put(k,data.get(k));
            daily.put("cashMarginCents",Math.subtractExact(Math.subtractExact(num(data,"netPaidCents"),
                num(data,"netCashFeeCents")),num(data,"playerEarnedCents")));
            result.add(daily);
        }
        return result;
    }
    private List<Map<String,Object>> byProduct(Range r,int offset,int size) {
        var rows=db.list("""
            SELECT o.product_id productId,COUNT(*) paidOrders,COUNT(IF(o.refunded_online_cents>0,1,NULL)) refundedOrders,
                SUM(o.pay_amount_cents) paidCents,SUM(o.refunded_online_cents) cohortRefundedCents
            """+PAID+" GROUP BY o.product_id ORDER BY paidOrders DESC,o.product_id LIMIT ? OFFSET ?",
            s.club(),r.start(),r.end(),size,offset);
        for(var row:rows)row.put("refundBps",rate(num(row,"refundedOrders"),num(row,"paidOrders")));
        return rows;
    }
    private List<Map<String,Object>> reasons(Range r) {
        return db.list("""
            SELECT CASE r.reason_category WHEN 'COMPLAINT' THEN 'COMPLAINT' WHEN 'PLAYER_REQUEST' THEN 'PLAYER_REQUEST'
                ELSE 'OTHER' END kind,COUNT(*) refunds,SUM(r.refund_amount_cents) amountCents
            FROM trd_order_refund r JOIN trd_order o USING(club_id,order_id)
            WHERE r.club_id=? AND r.refund_status='SUCCEEDED' AND o.paid_attempt_no IS NOT NULL
                AND o.paid_at>=? AND o.paid_at<? GROUP BY kind ORDER BY kind
            """,s.club(),r.start(),r.end());
    }

    @GetMapping("/operations")
    @Transactional(isolation=Isolation.REPEATABLE_READ,readOnly=true,timeout=15)
    public Api<?> operations(@RequestParam LocalDate from,@RequestParam LocalDate to,
        @RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit) {
        require(offset>=0 && offset<=100000 && limit>=1 && limit<=100,40000);
        var r=range(from,to);
        var products=byProduct(r,offset,limit+1);
        boolean hasMore=products.size()>limit;
        if(hasMore)products.removeLast();
        return ok(Map.of("current",cohort(r),"previous",cohort(r.previous()),"daily",daily(r),
            "products",products,"hasMore",hasMore,"refundReasons",reasons(r),"timeZone","Asia/Shanghai"));
    }
    @GetMapping("/operations.csv")
    @Transactional(isolation=Isolation.REPEATABLE_READ,readOnly=true,timeout=15)
    public ResponseEntity<byte[]> export(@RequestParam LocalDate from,@RequestParam LocalDate to) {
        var r=range(from,to);
        var header=List.of("类型","起日","止日","商品编号","实付单数","实付分","支付人数","首次支付人数",
            "老客人数","优惠核销订单","优惠核销分","发生退款订单","退款率bps","支付队列已退分",
            "当日退款分","当日净分账服务费分","当日达人分成分","当日现金口径毛利分");
        var columns=List.of("paidOrders","paidCents","paidCustomers","newPayingCustomers","returningCustomers","couponOrders",
            "couponCents","refundedOrders","refundBps","cohortRefundedCents","refundedCents","netCashFeeCents",
            "playerEarnedCents","cashMarginCents");
        var rows=new ArrayList<List<Object>>();
        for(var period:List.of(r,r.previous())) {
            var item=cohort(period);
            var row=new ArrayList<Object>(List.of(period.equals(r)?"本期":"上期",period.from(),period.to(),""));
            for(String k:columns)row.add(item.get(k));
            rows.add(row);
        }
        for(var item:daily(r)) {
            var row=new ArrayList<Object>(List.of("事件日",item.get("date"),item.get("date"),""));
            for(String k:columns)row.add(item.get(k));
            rows.add(row);
        }
        var products=byProduct(r,0,5001);
        require(products.size()<=5000,41300);
        for(var item:products) {
            var row=new ArrayList<Object>(List.of("商品",from,to,item.get("productId").toString()));
            for(String k:columns)row.add(item.get(k));
            rows.add(row);
        }
        return MerchantCsv.download("operations-"+from+"-"+to,header,rows);
    }
}
