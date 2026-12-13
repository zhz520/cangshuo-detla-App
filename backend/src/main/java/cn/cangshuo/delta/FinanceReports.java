package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.num;

@RestController
@RequestMapping("/merchant-api/v1/finance")
@Access(value=Access.Scope.MERCHANT,permission="finance.read")
class FinanceController {
    private final Session session;
    private final FinanceReports reports;
    private final FinanceAudit audit;
    private final boolean enabled;
    FinanceController(Session session,FinanceReports reports,FinanceAudit audit,
                      @Value("${delta.jobs.enabled:false}") boolean enabled) {
        this.session=session; this.reports=reports; this.audit=audit; this.enabled=enabled;
    }

    @GetMapping("/daily")
    Api<?> daily(@RequestParam(required=false) LocalDate date) {
        LocalDate last=FinanceReports.yesterday();
        require(date==null || (!date.isAfter(last) && date.getYear()>=2000),40000);
        return ok(reports.read(session.club(),date==null?last:date));
    }

    @GetMapping("/invariants")
    Api<?> inspect() {
        return ok(Map.of("jobsEnabled",enabled,"audit",audit.inspect(session.club())));
    }
}

@Service
class FinanceReports {
    private final Db db;
    FinanceReports(Db db) { this.db=db; }

    static LocalDate yesterday() { return LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1); }

    // Calendar days are UTC+8. Sum events by their own timestamp, so a refund
    // made tomorrow never rewrites today's sales. Demo events have no cash value.
    private Map<String,Object> calculate(long club,LocalDate day) {
        var start=day.atStartOfDay().minusHours(8);
        var end=start.plusDays(1);
        Object[] range={club,start,end};
        var totals=db.one("""
            SELECT COUNT(*) paidOrders,COUNT(DISTINCT customer_user_id) paidCustomers,
                   COALESCE(SUM(pay_amount_cents),0) paidCents
            FROM trd_order WHERE club_id=? AND paid_at>=? AND paid_at<? AND paid_attempt_no IS NOT NULL
            """,range);
        totals.put("newMembers",db.number("""
            SELECT COUNT(*) FROM club_member_binding WHERE club_id=? AND joined_at>=? AND joined_at<?
            """,range));
        totals.put("refundedCents",db.number("""
            SELECT COALESCE(SUM(refund_amount_cents),0) FROM trd_order_refund r
            LEFT JOIN refund_leg l ON l.club_id=r.club_id AND l.order_id=r.order_id AND l.refund_id=r.refund_id
                AND l.leg='CUSTOMER_REFUND'
            LEFT JOIN wx_settlement_proof w ON w.club_id=l.club_id AND w.action_id=l.action_id
            WHERE r.club_id=? AND COALESCE(w.completed_at,r.updated_at)>=?
              AND COALESCE(w.completed_at,r.updated_at)<? AND r.refund_status='SUCCEEDED'
            """,range));
        totals.putAll(db.one("""
            SELECT COALESCE(SUM(actual_split_cents),0) splitCashCents,COALESCE(SUM(rebate_offset_cents),0) rebateCents
            FROM trd_wechat_profit_sharing WHERE club_id=? AND split_completed_at>=? AND split_completed_at<? AND ps_status='SUCCESS'
            """,range));
        totals.putAll(db.one("""
            SELECT COALESCE(SUM(IF(l.leg='COMMISSION_RETURN',f.amount_cents,0)),0) splitReturnCents,
                   COALESCE(SUM(IF(l.leg='REBATE_RETURN',f.amount_cents,0)),0) rebateReturnCents
            FROM trd_order_refund r JOIN refund_leg l USING(club_id,order_id,refund_id)
            JOIN fin_action f USING(club_id,order_id,action_id)
            LEFT JOIN wx_settlement_proof w ON w.club_id=f.club_id AND w.action_id=f.action_id
            WHERE r.club_id=? AND COALESCE(w.completed_at,r.updated_at)>=? AND COALESCE(w.completed_at,r.updated_at)<?
              AND r.refund_status='SUCCEEDED' AND f.state='SUCCESS'
            """,range));
        totals.put("csPerformanceCents",db.number("""
            SELECT COALESCE(SUM(amount_delta_cents),0) FROM cs_performance_ledger
            WHERE club_id=? AND occurred_at>=? AND occurred_at<?
            """,range));
        totals.put("playerEarnedCents",db.number("""
            SELECT COALESCE(SUM(e.earned_cents),0) FROM trd_wechat_profit_sharing p JOIN player_earning e USING(club_id,order_id)
            WHERE p.club_id=? AND p.split_completed_at>=? AND p.split_completed_at<? AND p.ps_status='SUCCESS'
            """,range));
        return totals;
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public void save(long club,LocalDate day) {
        var row=calculate(club,day);
        db.update("""
            INSERT INTO club_daily_report(club_id,business_day,new_members,paid_orders,paid_customers,
              paid_cents,refunded_cents,split_cash_cents,rebate_cents,split_return_cents,rebate_return_cents,
              cs_performance_cents,player_earned_cents,computed_at)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(3)) AS fresh
            ON DUPLICATE KEY UPDATE new_members=fresh.new_members,paid_orders=fresh.paid_orders,
              paid_customers=fresh.paid_customers,paid_cents=fresh.paid_cents,refunded_cents=fresh.refunded_cents,
              split_cash_cents=fresh.split_cash_cents,rebate_cents=fresh.rebate_cents,split_return_cents=fresh.split_return_cents,
              rebate_return_cents=fresh.rebate_return_cents,cs_performance_cents=fresh.cs_performance_cents,
              player_earned_cents=fresh.player_earned_cents,computed_at=fresh.computed_at
            """,club,day,row.get("newMembers"),row.get("paidOrders"),row.get("paidCustomers"),row.get("paidCents"),
            row.get("refundedCents"),row.get("splitCashCents"),row.get("rebateCents"),row.get("splitReturnCents"),
            row.get("rebateReturnCents"),row.get("csPerformanceCents"),row.get("playerEarnedCents"));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> read(long club,LocalDate day) {
        var row=db.find("""
            SELECT new_members newMembers,paid_orders paidOrders,paid_customers paidCustomers,paid_cents paidCents,
                refunded_cents refundedCents,split_cash_cents splitCashCents,rebate_cents rebateCents,
                split_return_cents splitReturnCents,rebate_return_cents rebateReturnCents,
                cs_performance_cents csPerformanceCents,player_earned_cents playerEarnedCents,computed_at computedAt
            FROM club_daily_report WHERE club_id=? AND business_day=?
            """,club,day);
        boolean saved=row!=null;
        if(!saved) row=calculate(club,day);
        row.put("date",day);
        row.put("saved",saved);
        row.put("netPaidCents",Math.subtractExact(num(row,"paidCents"),num(row,"refundedCents")));
        row.put("netCashFeeCents",Math.subtractExact(num(row,"splitCashCents"),num(row,"splitReturnCents")));
        row.put("netRebateCents",Math.subtractExact(num(row,"rebateCents"),num(row,"rebateReturnCents")));
        row.put("checks",db.list("""
            SELECT check_no checkNo,result,anomaly_count anomalies,reason,checked_at checkedAt
            FROM club_finance_check WHERE club_id=? AND business_day=? ORDER BY check_no
            """,club,day));
        return row;
    }
}
