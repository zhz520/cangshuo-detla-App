package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.num;

@RestController
class OperationsAnalytics {
    private final Db db;
    private final PlatformSession web;
    private final Session merchant;

    OperationsAnalytics(Db db,PlatformSession web,Session merchant) {
        this.db=db;this.web=web;this.merchant=merchant;
    }

    private static int days(HttpServletRequest request) {
        require("GET".equals(request.getMethod()),40302);
        var values=request.getParameterValues("days");
        require(request.getParameterMap().size()==1 && values!=null && values.length==1,40000);
        return switch(values[0]) {
            case "7" -> 7;
            case "30" -> 30;
            default -> throw fail(40000);
        };
    }

    // Keep the aggregates in one snapshot. PlatformSession.read rechecks the
    // principal and writes the normal read audit inside this transaction.
    @GetMapping("/platform-api/v1/ops/manage/analytics") @PlatformAccess("A1.read")
    @Transactional(isolation=Isolation.REPEATABLE_READ,timeout=15)
    public Api<?> platform(HttpServletRequest request) {
        int days=days(request);
        return web.read("manage.analytics:"+days,()->report(days,null,web.canReadSplits()));
    }

    @GetMapping("/merchant-api/v1/reports/analytics") @Access(value=Access.Scope.MERCHANT,permission="orders.read")
    @Transactional(isolation=Isolation.REPEATABLE_READ,timeout=15)
    public Api<?> merchant(HttpServletRequest request) {
        require("MERCHANT_WEB".equals(merchant.client()),40302);
        int days=days(request);
        long club=MerchantOperationsController.grant(db,merchant,false,"orders.read");
        return ok(report(days,club,false));
    }

    // A paid timestamp alone is not a receipt. Never silently turn a broken
    // paid-attempt link into an empty day. Refunds do not change gross GMV.
    private static final String PAID="""
        FROM trd_order o JOIN club_tenant t ON t.club_id=o.club_id
        LEFT JOIN payment_attempt a ON a.club_id=o.club_id AND a.order_id=o.order_id
          AND a.attempt_no=o.paid_attempt_no AND BINARY a.attempt_no=BINARY o.paid_attempt_no
          AND a.state='PAID_CONFIRMED' AND a.amount_cents=o.pay_amount_cents
        WHERE t.is_official_demo=0 AND o.paid_attempt_no IS NOT NULL AND o.paid_at>=? AND o.paid_at<=?
        """;

    private Map<String,Object> report(int days,Long club,boolean splits) {
        var now=db.jdbcTime();
        var first=now.plusHours(8).toLocalDate().minusDays(days-1);
        var start=first.atStartOfDay().minusHours(8);
        boolean platform=club==null;
        Object[] args=platform?new Object[]{start,now}:new Object[]{start,now,club};
        String paid=PAID+(platform?"":" AND o.club_id=?");
        var trend=new LinkedHashMap<String,Map<String,Object>>();
        for(int i=0;i<days;i++) {
            String date=first.plusDays(i).toString();
            var day=new LinkedHashMap<String,Object>();
            day.put("date",date);
            day.put("paidOrders",0);
            day.put("gmvCents","0");
            day.put("buyers",0);
            day.put("newUsers",0);
            if(platform) {
                day.put("csLocks",0);
                day.put("csConverted",0);
                if(splits)day.put("splitCents","0");
            }
            trend.put(date,day);
        }
        for(var row:db.list("""
            SELECT DATE(o.paid_at+INTERVAL 8 HOUR) businessDay,COUNT(*) paidOrders,
                   COUNT(a.attempt_no) confirmed,COUNT(DISTINCT o.customer_user_id) buyers,
                   CAST(SUM(o.pay_amount_cents) AS CHAR) gmvCents
            """+paid+" GROUP BY businessDay",args)) {
            require(num(row,"paidOrders")==num(row,"confirmed"),40907);
            var day=trend.get(row.get("businessDay").toString());
            day.put("paidOrders",Math.toIntExact(num(row,"paidOrders")));
            day.put("gmvCents",row.get("gmvCents"));
            day.put("buyers",Math.toIntExact(num(row,"buyers")));
        }
        String users=platform?"""
            SELECT DATE(created_at+INTERVAL 8 HOUR) businessDay,COUNT(*) newUsers
            FROM usr_account WHERE created_at>=? AND created_at<=? GROUP BY businessDay
            """:"""
            SELECT DATE(joined_at+INTERVAL 8 HOUR) businessDay,COUNT(*) newUsers
            FROM club_member_binding WHERE joined_at>=? AND joined_at<=? AND club_id=? GROUP BY businessDay
            """;
        for(var row:db.list(users,args))
            trend.get(row.get("businessDay").toString()).put("newUsers",Math.toIntExact(num(row,"newUsers")));
        if(platform) {
            // A lock is counted once on its opening day even when several orders convert.
            for(var row:db.list("""
                SELECT DATE(l.locked_at+INTERVAL 8 HOUR) businessDay,COUNT(*) csLocks,
                       SUM(l.matched_order_count>0) csConverted
                FROM cs_boss_lock_record l JOIN club_tenant t USING(club_id)
                WHERE t.is_official_demo=0 AND l.locked_at>=? AND l.locked_at<=? GROUP BY businessDay
                """,args)) {
                var day=trend.get(row.get("businessDay").toString());
                day.put("csLocks",Math.toIntExact(num(row,"csLocks")));
                day.put("csConverted",Math.toIntExact(num(row,"csConverted")));
            }
            if(splits)for(var row:db.list("""
                SELECT DATE(p.split_completed_at+INTERVAL 8 HOUR) businessDay,
                       CAST(SUM(p.actual_split_cents) AS CHAR) splitCents
                FROM trd_wechat_profit_sharing p JOIN club_tenant t USING(club_id)
                WHERE t.is_official_demo=0 AND p.ps_status='SUCCESS'
                  AND p.split_completed_at>=? AND p.split_completed_at<=? GROUP BY businessDay
                """,args))
                trend.get(row.get("businessDay").toString()).put("splitCents",row.get("splitCents"));
        }

        // Aggregate by stable IDs, not display names; join only the winning labels.
        String product=platform?"":",o.product_id";
        String labels=platform?"""
            SELECT t.club_name name,r.paidOrders,CAST(r.gmv AS CHAR) gmvCents
            FROM top_ten r JOIN club_tenant t USING(club_id)
            ORDER BY r.gmv DESC,r.paidOrders DESC,r.club_id
            """:"""
            SELECT p.title name,r.paidOrders,CAST(r.gmv AS CHAR) gmvCents
            FROM top_ten r JOIN product p USING(club_id,product_id)
            ORDER BY r.gmv DESC,r.paidOrders DESC,r.product_id
            """;
        var ranking=db.list("WITH top_ten AS (SELECT o.club_id"+product+
            ",COUNT(*) paidOrders,SUM(o.pay_amount_cents) gmv "+paid+
            " AND a.attempt_no IS NOT NULL GROUP BY o.club_id"+product+
            " ORDER BY gmv DESC,paidOrders DESC,o.club_id"+product+" LIMIT 10) "+labels,args);
        for(var row:ranking)row.put("paidOrders",Math.toIntExact(num(row,"paidOrders")));
        return Map.of("days",days,"asOf",now.toInstant(ZoneOffset.UTC).toString(),"trend",trend.values(),"ranking",ranking);
    }
}
