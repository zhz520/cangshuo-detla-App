package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** One closed accounting day, never a whole-club/month estimate. */
@Service
class PromoterCashProjection {
    interface DayBoundary { LocalDate today(); }
    private static final int MAX_BILL_LINES=400, MAX_OWN_ORDERS=64, MAX_DAYS=3;
    private final Db db;
    private final FinanceAudit audit;
    private final Optional<DayBoundary> boundary;
    private final Semaphore inspections=new Semaphore(2);

    PromoterCashProjection(Db db,FinanceAudit audit,Optional<DayBoundary> boundary) {
        this.db=db;this.audit=audit;this.boundary=boundary;
    }

    LocalDate today() {
        var override=db.isolated(true)?boundary.map(DayBoundary::today).orElse(null):null;
        return override!=null?override:db.jdbcTime().plusHours(8).toLocalDate();
    }

    private record Order(long id,LocalDate payDay,LocalDate splitDay) {}
    record Amounts(int orders,long sales,long cash) {}

    Map<String,Object> read(long club,long promoter,LocalDate date) {
        var today=today();
        require(date!=null && date.isBefore(today) && !date.isBefore(today.minusDays(31)),40000);
        Amounts amounts=null;
        // The installed channel verifier is presently isolated-only. Missing external evidence is not zero.
        if(db.isolated(true)) {
            require(inspections.tryAcquire(),42900);
            try{amounts=inspect(club,promoter,date,today);}
            finally{inspections.release();}
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("sourceClubId",Long.toString(club));
        result.put("businessDate",date.toString());
        result.put("zone","Asia/Shanghai");
        result.put("scope","VERIFIED_PROMOTER_ORDER_SUBSET");
        result.put("evidenceState",amounts==null?"NOT_VERIFIABLE":"VERIFIED");
        result.put("verifiedOrderCount",amounts==null?null:amounts.orders());
        result.put("effectiveSalesCents",amounts==null?null:Long.toString(amounts.sales()));
        result.put("netCashContributionCents",amounts==null?null:Long.toString(amounts.cash()));
        return result;
    }

    private boolean bounded(long club,LocalDate day) {
        var h=db.one("""
            SELECT COUNT(*) bill_part_count,COALESCE(SUM(trade_count+sharing_count),0) bill_line_count
            FROM wx_day_bill WHERE club_id=? AND business_day=?
            """,club,day);
        if(num(h,"bill_part_count")<1 || num(h,"bill_part_count")>8 || num(h,"bill_line_count")>MAX_BILL_LINES)return false;
        long count=db.number("""
            SELECT COUNT(*) FROM (
              SELECT 1 FROM wx_day_bill_line WHERE club_id=? AND business_day=? LIMIT 401
            ) bounded_lines
            """,club,day);
        return count==num(h,"bill_line_count");
    }

    private List<WeChatDayAudit.CashEvent> verified(long club,LocalDate day) {
        if(!bounded(club,day))return null;
        var events=new ArrayList<WeChatDayAudit.CashEvent>();
        var report=audit.inspect(club,day,events::add);
        if(!"PASS".equals(report.result()) || report.checks().size()!=9 ||
            !report.checks().stream().allMatch(r->r.checkNo()>=1 && r.checkNo()<=9 && "PASS".equals(r.result()) && r.anomalies()==0) ||
            report.checks().stream().map(FinanceAudit.Check::checkNo).distinct().count()!=9)return null;
        return events;
    }

    private Amounts inspect(long club,long promoter,LocalDate date,LocalDate today) {
        var checked=verified(club,date);
        if(checked==null || checked.isEmpty())return null;
        var seen=checked.stream().map(WeChatDayAudit.CashEvent::orderId).distinct().sorted().toList();
        String ids=String.join(",",Collections.nCopies(seen.size(),"?"));
        var scope=new ArrayList<Object>();
        scope.add(club);scope.add(promoter);scope.addAll(seen);
        var owned=db.list("""
            SELECT order_id FROM trd_wechat_profit_sharing WHERE club_id=? AND snapshot_promoter_id=? AND order_id IN (
            """+ids+") ORDER BY order_id LIMIT 65",scope.toArray());
        if(owned.isEmpty()||owned.size()>MAX_OWN_ORDERS)return null;
        var args=new ArrayList<Object>();
        args.add(club);args.add(promoter);
        owned.forEach(r->args.add(num(r,"order_id")));
        String ownIds=String.join(",",Collections.nCopies(owned.size(),"?"));
        // Only the immutable order and its own original payment/split references enter the result.
        // The independent day verifier below must still recognize both parent events.
        var parents=db.list("""
            SELECT a.order_id,DATE(r.paid_at+INTERVAL 8 HOUR) payDay,DATE(z.observed_at+INTERVAL 8 HOUR) splitDay
            """+WeChatOriginal.SOURCE+"""
            JOIN trd_wechat_profit_sharing h ON h.club_id=a.club_id AND h.order_id=a.order_id
            JOIN wx_settlement_proof z ON z.club_id=a.club_id AND z.order_id=a.order_id AND z.payment_id=a.action_id
             AND z.kind='SPLIT_AND_UNFREEZE' AND z.outcome='SUCCESS' AND z.amount_cents=h.actual_split_cents
            JOIN fin_promoter_commission_ledger l ON l.club_id=a.club_id AND l.order_id=a.order_id
             AND l.promoter_id=h.snapshot_promoter_id AND l.snapshot_share_bps=h.snapshot_promo_bps
             AND l.event_type='FEE_SETTLED_EARN' AND l.refund_id=0 AND l.commission_delta_cents>0
             AND BINARY l.idempotency_key=BINARY CONCAT('FEE_SETTLED_EARN:',a.order_id)
            WHERE a.club_id=? AND h.snapshot_promoter_id=? AND h.ps_status='SUCCESS' AND a.order_id IN (
            """+ownIds+") "+WeChatOriginal.VALID,args.toArray());
        if(parents.size()!=owned.size())return null;
        var orders=new TreeMap<Long,Order>();
        for(var parent:parents){
            long order=num(parent,"order_id");
            if(parent.get("payDay")==null || parent.get("splitDay")==null)return null;
            var pay=LocalDate.parse(parent.get("payDay").toString());
            var split=LocalDate.parse(parent.get("splitDay").toString());
            if(pay.isAfter(split)||!pay.isBefore(today)||!split.isBefore(today) ||
                orders.put(order,new Order(order,pay,split))!=null)return null;
        }
        var required=new TreeSet<LocalDate>();
        required.add(date);
        orders.values().forEach(o->{required.add(o.payDay());required.add(o.splitDay());});
        if(required.size()>MAX_DAYS)return null;
        var byDay=new HashMap<LocalDate,List<WeChatDayAudit.CashEvent>>();
        byDay.put(date,checked);
        for(var day:required)if(!day.equals(date)){
            var parent=verified(club,day);
            if(parent==null)return null;
            byDay.put(day,parent);
        }
        for(var o:orders.values()){
            if(byDay.get(o.payDay()).stream().noneMatch(e->e.orderId()==o.id()&&"PAY".equals(e.kind()))
                || byDay.get(o.splitDay()).stream().noneMatch(e->e.orderId()==o.id()&&"SPLIT_AND_UNFREEZE".equals(e.kind())))
                return null;
        }
        return summarize(orders.navigableKeySet(),checked);
    }

    // All events handed here have already passed the requested-day channel/ledger
    // check and the parent-day evidence check. Only their own business day is summed.
    static Amounts summarize(Set<Long> orders,List<WeChatDayAudit.CashEvent> checked) {
        long sales=0,cash=0;
        try {
            for(var e:checked)if(orders.contains(e.orderId())){
                switch(e.kind()){
                    case "PAY" -> sales=Math.addExact(sales,e.cents());
                    case "CUSTOMER_REFUND" -> sales=Math.subtractExact(sales,e.cents());
                    case "SPLIT_AND_UNFREEZE" -> cash=Math.addExact(cash,e.cents());
                    case "COMMISSION_RETURN" -> cash=Math.subtractExact(cash,e.cents());
                    default -> throw new IllegalStateException("Unrecognized cash event");
                }
            }
        }catch(ArithmeticException overflow){return null;}
        return new Amounts(orders.size(),sales,cash);
    }
}
