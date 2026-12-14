package cn.cangshuo.delta;

import java.math.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.MerchantOperationsController.*;

@RestController
@RequestMapping("/merchant-api/v1")
class MerchantCsReports {
    private final Session s;
    private final Db db;
    private final SupportChat chat;
    MerchantCsReports(Session s,Db db,SupportChat chat){this.s=s;this.db=db;this.chat=chat;}

    @GetMapping("/conversations/{id}/context") @Access(value=MERCHANT,permission="cs.lock")
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=5)
    public Api<?> context(@PathVariable long id) {
        chat.lockStaff(s.club(),s.user());
        require(SupportChat.assigned(db,s.club(),s.user(),id,false,false),40400);
        // No caller-supplied buyer ID. Both current participants are still locked.
        var result=db.one("""
            SELECT c.customer_id buyer,u.boss_short_id bossShortId,b.club_nickname nickname,
              IF(b.switch_wealth_stealth=0,l.level_name,NULL) membership
            FROM chat_conversation c JOIN usr_account u ON u.user_id=c.customer_id
            LEFT JOIN club_member_binding b ON b.club_id=c.club_id AND b.user_id=c.customer_id AND b.member_status='JOINED'
            LEFT JOIN club_membership_level l ON l.club_id=b.club_id AND l.level_no=b.wealth_level
            WHERE c.club_id=? AND c.conversation_id=? AND c.staff_user_id=? AND c.closed_at IS NULL
            """,s.club(),id,s.user());
        Object buyer=result.remove("buyer");
        if(s.permissions().contains("orders.read") && db.find("""
            SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0
            """,s.club())!=null) {
            grant(db,s,false,"orders.read");
            result.put("orders",db.list("""
                SELECT order_id orderId,order_no orderNo,order_status status,created_at createdAt
                FROM trd_order WHERE club_id=? AND customer_user_id=? ORDER BY created_at DESC,order_id DESC LIMIT 5
                """,s.club(),buyer));
        }
        return ok(result);
    }

    // Shanghai inclusive local dates -> half-open UTC. Aggregate ledgers and lock
    // cohorts separately: one customer can buy many times during a single lock.
    // Refunds/overrides hit the actual posting period, never the older closed period.
    private List<Map<String,Object>> metrics(LocalDate from,LocalDate to,int commissionBps,int limit,int offset) {
        require(commissionBps>=0 && commissionBps<=10000,40000);
        var period=Period.of(db,from,to);
        var rows=db.list("""
            WITH postings AS (
                SELECT cs_staff_id,SUM(amount_delta_cents) netCents,SUM(event_type='ORDER_PAID') orders,
                  SUM(CASE event_type WHEN 'ADJUST_IN' THEN 1 WHEN 'ADJUST_OUT' THEN -1 ELSE 0 END) adjustments
                FROM cs_performance_ledger WHERE club_id=? AND occurred_at>=? AND occurred_at<?
                GROUP BY cs_staff_id
            ), windows5h AS (
                SELECT cs_staff_id,COUNT(*) lockCount,SUM(matched_order_count>0) converted
                FROM cs_boss_lock_record WHERE club_id=? AND locked_at>=? AND locked_at<?
                GROUP BY cs_staff_id
            )
            SELECT st.staff_id staffId,st.staff_name name,COALESCE(p.netCents,0) netCents,
                COALESCE(p.orders,0) orders,COALESCE(p.adjustments,0) adjustments,
                COALESCE(w.lockCount,0) lockCount,COALESCE(w.converted,0) converted
            FROM club_staff st LEFT JOIN postings p ON p.cs_staff_id=st.staff_id
            LEFT JOIN windows5h w ON w.cs_staff_id=st.staff_id
            WHERE st.club_id=? AND (p.cs_staff_id IS NOT NULL OR w.cs_staff_id IS NOT NULL)
            ORDER BY netCents DESC,orders DESC,staffId LIMIT ? OFFSET ?
            """,s.club(),period.start(),period.end(),s.club(),period.start(),period.end(),s.club(),limit,offset);
        for(var row:rows) {
            long locks=num(row,"lockCount");
            row.put("conversionBps",locks==0?null:Money.ratio(10000,num(row,"converted"),locks));
            // Informational estimate only. Preserve negative refunds and avoid overflow on SUM(BIGINT).
            var cents=new BigDecimal(row.get("netCents").toString()).toBigIntegerExact();
            var fee=cents.abs().multiply(BigInteger.valueOf(commissionBps)).add(BigInteger.valueOf(5000))
                .divide(BigInteger.valueOf(10000));
            row.put("netCents",cents.toString());
            row.put("estimatedCommissionCents",(cents.signum()<0?fee.negate():fee).toString());
        }
        return rows;
    }

    @GetMapping("/reports/cs") @Access(value=MERCHANT,permission="cs.rank")
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=10)
    public Api<?> report(@RequestParam LocalDate from,@RequestParam LocalDate to,
                         @RequestParam(defaultValue="0") int commissionBps,@RequestParam(defaultValue="1") int page,
                         @RequestParam(defaultValue="30") int size) {
        grant(db,s,false,"cs.rank");
        var rows=metrics(from,to,commissionBps,size+1,offset(page,size));
        var result=new LinkedHashMap<>(page(rows,page,size));
        result.put("canExport",db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND owner_user_id=?",s.club(),s.user())!=null);
        result.put("commissionBps",commissionBps);
        return ok(result);
    }

    @GetMapping("/reports/cs.csv") @Access(value=MERCHANT,permission="cs.rank")
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=15)
    public ResponseEntity<byte[]> export(@RequestParam LocalDate from,@RequestParam LocalDate to,
                                         @RequestParam int commissionBps) {
        grant(db,s,true,"cs.rank");
        var rows=metrics(from,to,commissionBps,10001,0);
        require(rows.size()<=10000,40000);
        return MerchantCsv.download("cs-performance",List.of("起始日(上海)","截止日(上海)","员工ID","员工",
            "净业绩(分)","支付单数","归属调整单数","锁客次数","5小时成交锁","转化率(bps)","提成比例(bps)","估算提成(分)"),
            rows.stream().map(r->List.of(from.toString(),to.toString(),r.get("staffId").toString(),r.get("name"),
                new BigInteger(r.get("netCents").toString()),r.get("orders"),r.get("adjustments"),r.get("lockCount"),
                r.get("converted"),Objects.requireNonNullElse(r.get("conversionBps"),""),commissionBps,
                new BigInteger(r.get("estimatedCommissionCents").toString()))).toList());
    }
}
