package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.PlatformGovernance.*;

@RestController @GovernanceLab
@RequestMapping("/merchant-api/v1/club")
class GovernanceSettlement {
    private final Db db;
    private final Session session;
    private final Writes writes;
    private final GovernanceKeys keys;
    private final FinanceAudit audit;
    GovernanceSettlement(Db db,Session session,Writes writes,GovernanceKeys keys,FinanceAudit audit) {
        this.db=db; this.session=session; this.writes=writes; this.keys=keys; this.audit=audit;
    }
    record Consent(long clubId,@NotNull @JsonDeserialize(using=IntakeBoolean.class) Boolean stopNewOrders) {}
    private void owner(HttpServletRequest r) {
        require(!"MERCHANT_WEB".equals(session.client()),40302);
        keys.direct(r);
        require(db.find("""
            SELECT 1 FROM club_tenant t JOIN club_staff s USING(club_id)
            JOIN club_staff_role_rel a USING(club_id,staff_id) JOIN club_role x USING(club_id,role_id)
            WHERE t.club_id=? AND t.owner_user_id=? AND t.is_official_demo=0 AND t.club_status='ACTIVE'
              AND s.user_id=t.owner_user_id AND s.staff_id=? AND s.staff_status='ACTIVE'
              AND JSON_CONTAINS(x.permissions_json,JSON_QUOTE('rbac.manage')) FOR UPDATE
            """,session.club(),session.user(),session.staff())!=null,40302);
    }
    @GetMapping("/close-preview") @Access(value=MERCHANT,permission="rbac.manage")
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Api<?> preview(HttpServletRequest request) {
        owner(request);
        return ok(inspect(session.club()));
    }
    @PostMapping("/close-apply") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    Api<?> apply(@Valid @RequestBody Consent body,HttpServletRequest request) {
        require(body.clubId()==session.club() && body.stopNewOrders(),40000);
        return writes.run(body,()->{
            owner(request);
            db.update("INSERT INTO gov_close_request(club_id,owner_user_id,key_digest) VALUES(?,?,UNHEX(?))",
                session.club(),session.user(),sha(session.key()));
            return inspect(session.club());
        });
    }

    private static final String CHECKS="""
        WITH c AS (SELECT CAST(? AS UNSIGNED) id)
        SELECT
          EXISTS(SELECT 1 FROM trd_order o WHERE o.club_id=c.id AND (
            o.order_status NOT IN ('COMPLETED','CANCELLED','REFUNDED') OR o.settled_status='PENDING'
            OR (o.wx_share_after IS NOT NULL AND (o.settled_status<>'SETTLED' OR o.wx_share_after>UTC_TIMESTAMP(3)))
            OR (o.order_status='CANCELLED' AND (o.paid_at IS NOT NULL OR o.paid_attempt_no IS NOT NULL))
            OR (o.order_status='REFUNDED' AND o.refunded_online_cents<>o.pay_amount_cents)
            OR (o.order_status='COMPLETED' AND (o.settled_status<>'SETTLED' OR NOT EXISTS(
              SELECT 1 FROM trd_wechat_profit_sharing s WHERE s.club_id=c.id AND s.order_id=o.order_id AND s.ps_status='SUCCESS')))
            OR (o.order_status<>'CANCELLED' AND (o.paid_at IS NULL OR NOT EXISTS(
              SELECT 1 FROM fin_action f WHERE f.club_id=c.id AND f.order_id=o.order_id AND f.kind='PAY' AND f.state='SUCCESS'))))) orders,
          EXISTS(SELECT 1 FROM trd_order WHERE club_id=c.id AND paid_at>UTC_TIMESTAMP(3)-INTERVAL 1 YEAR
            AND refunded_online_cents<pay_amount_cents) originalRefundWindow,
          (EXISTS(SELECT 1 FROM trd_order_refund WHERE club_id=c.id AND refund_status NOT IN ('SUCCEEDED','REJECTED','FAILED'))
            OR EXISTS(SELECT 1 FROM trd_order WHERE club_id=c.id AND refund_pending_cents>0)
            OR EXISTS(SELECT 1 FROM trd_order_refund r WHERE r.club_id=c.id AND r.refund_status='SUCCEEDED'
              AND NOT EXISTS(SELECT 1 FROM refund_leg l JOIN wx_settlement_proof z USING(club_id,order_id,action_id)
                WHERE l.club_id=c.id AND l.order_id=r.order_id AND l.refund_id=r.refund_id AND l.leg='CUSTOMER_REFUND'
                  AND z.outcome='SUCCESS' AND z.kind='CUSTOMER_REFUND' AND z.amount_cents=r.refund_amount_cents
                  AND BINARY z.provider_no=BINARY r.channel_refund_no))) refunds,
          EXISTS(SELECT 1 FROM trd_wechat_profit_sharing WHERE club_id=c.id AND ps_status<>'SUCCESS') splits,
          (EXISTS(SELECT 1 FROM payment_attempt WHERE club_id=c.id AND state='PENDING_CONFIRM')
            OR EXISTS(SELECT 1 FROM wx_pay_group WHERE club_id=c.id AND state NOT IN ('PAID','CLOSED_UNPAID'))
            OR EXISTS(SELECT 1 FROM wx_app_dispatch d WHERE d.club_id=c.id AND (d.conflict_digest IS NOT NULL
              OR d.state NOT IN ('PAID_EVIDENCE','CLOSED_EVIDENCE') OR NOT EXISTS(
                SELECT 1 FROM wx_app_resolution r WHERE r.club_id=c.id AND r.action_id=d.action_id)))
            OR EXISTS(SELECT 1 FROM wx_app_review WHERE club_id=c.id)
            OR EXISTS(SELECT 1 FROM wx_settlement_observation WHERE club_id=c.id GROUP BY action_id
              HAVING COUNT(DISTINCT result_digest)>1 OR MAX(outcome='CONFLICT')=1)) paymentEvidence,
          EXISTS(SELECT 1 FROM fin_action WHERE club_id=c.id AND state NOT IN ('SUCCESS','CLOSED','FAILED')) outstanding,
          EXISTS(SELECT 1 FROM order_complaint WHERE club_id=c.id AND state<>'CLOSED') complaints,
          EXISTS(SELECT 1 FROM player_replacement WHERE club_id=c.id AND status='PENDING') replacements,
          (EXISTS(SELECT 1 FROM order_player WHERE club_id=c.id AND state IN ('INVITED','SERVING'))
            OR EXISTS(SELECT 1 FROM player_team_member WHERE club_id=c.id AND status IN ('INVITED','ACCEPTED','SERVING'))
            OR EXISTS(SELECT 1 FROM player_team WHERE club_id=c.id AND status<>'RELEASED')
            OR EXISTS(SELECT 1 FROM usr_player_global_busy_state WHERE serving_club_id=c.id AND active_serving_count>0)) assignments,
          (EXISTS(SELECT 1 FROM chat_conversation WHERE club_id=c.id AND staff_user_id IS NOT NULL AND closed_at IS NULL)
            OR EXISTS(SELECT 1 FROM cs_boss_lock_record WHERE club_id=c.id AND lock_status='ACTIVE'
              AND expire_at>UTC_TIMESTAMP(3))) activeSupport,
          EXISTS(SELECT 1 FROM push_delivery WHERE club_id=c.id AND state='SENDING') sending,
          (EXISTS(SELECT 1 FROM club_player_profile WHERE club_id=c.id AND
              (withdrawable_cents>0 OR pending_settle_cents>0 OR frozen_withdraw_cents>0))
            OR EXISTS(SELECT 1 FROM fin_player_withdraw WHERE club_id=c.id
              AND withdraw_status NOT IN ('SUCCEEDED','REJECTED','FAILED','CANCELLED','PAID')
              AND NOT(withdraw_status='MANUAL_PAID' AND payout_method='MANUAL' AND TRIM(manual_voucher_private_key)<>''))) withdrawals,
          (EXISTS(SELECT 1 FROM player_deposit WHERE club_id=c.id AND state NOT IN ('REFUNDED','CLOSED'))
            OR EXISTS(SELECT 1 FROM club_player_profile WHERE club_id=c.id AND deposit_paid_cents>0)) deposits,
          EXISTS(SELECT 1 FROM player_earning WHERE club_id=c.id AND recovery_due_cents>0) recovery,
          (EXISTS(SELECT 1 FROM merchant_promo_request WHERE c.id IN (club_id,rebate_club_id,invoice_club_id)
              AND state IN ('PENDING_INVOICE','PENDING_TAX','REVIEWED'))
            OR EXISTS(SELECT 1 FROM promoter_receivable WHERE club_id=c.id AND recovery_cents>0)
            OR EXISTS(SELECT 1 FROM promo_balance b JOIN plat_promoter p USING(promoter_id)
              WHERE c.id IN (b.club_id,p.linked_club_id) AND (b.net<>b.paid OR b.held>0 OR b.frozen>0))
            OR EXISTS(SELECT 1 FROM promo_open_hold h JOIN plat_promoter p USING(promoter_id)
              WHERE c.id IN (h.club_id,p.linked_club_id))) promotion,
          NOT EXISTS(SELECT 1 FROM club_fee_rebate_account WHERE club_id=c.id AND reserved_rebate_cents=0) reserved,
          EXISTS(SELECT 1 FROM wx_bill_conflict WHERE club_id=c.id) billConflict,
          EXISTS(SELECT 1 FROM gov_finance_case f WHERE f.club_id=c.id AND NOT EXISTS(
            SELECT 1 FROM gov_adjustment a WHERE a.club_id=c.id AND a.original_id=f.original_id) AND NOT EXISTS(
            SELECT 1 FROM pcf_adjustment w JOIN pcf_ticket t USING(ticket_id,club_id,original_id)
              JOIN pcf_verdict v ON v.ticket_id=t.ticket_id AND v.maker=t.maker AND v.checker<>v.maker
              JOIN fin_action r ON r.club_id=w.club_id AND r.action_id=w.red_id AND r.adjusts_action_id=w.original_id
              JOIN fin_action b ON b.club_id=w.club_id AND b.action_id=w.blue_id AND b.adjusts_action_id=w.original_id
            WHERE w.club_id=c.id AND w.original_id=f.original_id AND w.original_day=f.business_day
              AND w.state='APPLIED' AND v.outcome='APPROVED' AND t.evidence_digest=f.evidence_digest
              AND t.finding=f.finding AND f.finding='WRONG_CONTROL_AMOUNT'
              AND r.kind='ADJUST_RED' AND b.kind='ADJUST_BLUE' AND r.state='SUCCESS' AND b.state='SUCCESS'
              AND r.request_digest=t.evidence_digest AND b.request_digest=t.evidence_digest
              AND r.amount_cents=f.posted_cents AND b.amount_cents=f.bill_cents
              AND (SELECT COUNT(*) FROM fin_posting p WHERE p.club_id=w.club_id AND p.action_id IN (w.red_id,w.blue_id))=4)) openDispute,
          EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=c.id AND f.channel='WECHAT_ISV_PS' AND f.state='SUCCESS'
            AND NOT EXISTS(SELECT 1 FROM wx_day_bill_line l
              LEFT JOIN wx_app_resolution r ON r.club_id=f.club_id AND r.action_id=f.action_id AND r.outcome='PAID'
              LEFT JOIN wx_settlement_proof z ON z.club_id=f.club_id AND z.action_id=f.action_id AND z.outcome='SUCCESS'
              WHERE l.club_id=c.id AND l.config_version=f.config_version AND l.eligible=1
                AND l.kind=f.kind AND BINARY l.action_no=BINARY f.biz_no AND BINARY l.provider_no=BINARY f.channel_no
                AND l.business_day=DATE(COALESCE(r.paid_at,z.observed_at)+INTERVAL 8 HOUR)
                AND l.business_day<DATE(UTC_TIMESTAMP(3)+INTERVAL 8 HOUR))) missingBill
        FROM c
        """;

    private Map<String,Object> inspect(long club) {return inspect(db,audit,club);}

    static Map<String,Object> inspect(Db db,FinanceAudit audit,long club) {
        var entries=db.one(CHECKS,club);
        var blockers=new ArrayList<String>();
        entries.forEach((key,value)->{if(flag(entries,key))blockers.add(key);});
        var state=db.one("""
            SELECT t.club_id clubId,IF(r.club_id IS NULL,'ACTIVE','SETTLING') state,
              COALESCE(a.available_rebate_cents,0) expiringRebateCents,COALESCE(a.version,0) rebateVersion,
              (SELECT COUNT(*) FROM fin_action f WHERE f.club_id=t.club_id) actions,
              (SELECT COUNT(*) FROM fin_posting f WHERE f.club_id=t.club_id) postings,
              (SELECT COUNT(*) FROM trd_order o WHERE o.club_id=t.club_id) orderCount,
              (EXISTS(SELECT 1 FROM pay_config_version p WHERE p.club_id=t.club_id AND p.is_verified=1)
                OR EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=t.club_id AND f.channel<>'INTERNAL')
                OR t.wechat_pay_enabled=1) hasChannel
            FROM club_tenant t LEFT JOIN gov_close_request r ON r.club_id=t.club_id AND r.owner_user_id=t.owner_user_id
            LEFT JOIN club_fee_rebate_account a ON a.club_id=t.club_id WHERE t.club_id=? AND t.is_official_demo=0
            """,club);
        var days=db.list("SELECT DISTINCT business_day FROM wx_day_bill WHERE club_id=? ORDER BY business_day",club);
        boolean needsBill=flag(state,"hasChannel") || !days.isEmpty();
        if(days.isEmpty() && needsBill)blockers.add("missingBill");
        FinanceAudit.Report report=audit.inspect(club);
        for(var check:report.checks())if(!"PASS".equals(check.result()) && (check.checkNo()!=1 || check.anomalies()>0))
            blockers.add(check.reason());
        if(report.promoAvailableCents()>0 || report.promoFrozenCents()>0 || report.promoRecoveryCents()>0)blockers.add("promotion");
        for(var row:days) {
            LocalDate day=LocalDate.parse(row.get("business_day").toString());
            if(!"PASS".equals(audit.inspect(club,day).result())) { blockers.add("reconciliation"); break; }
        }
        state.put("billDays",days.size());
        state.put("blockers",blockers.stream().distinct().sorted().toList());
        return state;
    }

    // Only fixed blocker identifiers may be exposed to the Web owner. New
    // audit reasons must not disappear, nor leak internal IDs or raw strings.
    Map<String,Object> webPreview(long club) {
        var state=inspect(club);
        var safe=Set.of("orders","originalRefundWindow","refunds","splits","paymentEvidence","outstanding",
            "complaints","replacements","assignments","activeSupport","sending","withdrawals","deposits","recovery",
            "promotion","reserved","billConflict","openDispute","missingBill","reconciliation");
        var reasons=((List<?>)state.get("blockers")).stream()
            .map(reason->safe.contains(reason)?(String)reason:"financialAudit").distinct().sorted().toList();
        return Map.of("state",state.get("state"),"blockers",reasons);
    }

    Plan prepare(Permit p) {
        long club=p.club();
        var state=inspect(club);
        require("SETTLING".equals(state.get("state")),40907);
        return new Plan(sha("closure:"+club+":"+new TreeMap<>(state)),club,state,()->{
            require(((List<?>)state.get("blockers")).isEmpty(),40906);
        },decision->{if("CLOSE".equals(p.op()))finish(db,club);});
    }
    static void finish(Db db,long club) {
        // Only after all channel claims have run off, including the original-refund window.
        db.update("UPDATE pay_config_version SET state='RETIRED' WHERE club_id=? AND state='ACTIVE'",club);
        require(db.update("""
            UPDATE club_tenant SET club_status='CLOSED',wechat_pay_enabled=0,show_promoter_join_in_mine=0
            WHERE club_id=? AND club_status='ACTIVE' AND is_official_demo=0
            """,club)==1,40907);
        require(db.find("""
            SELECT 1 FROM club_fee_rebate_account WHERE club_id=? AND available_rebate_cents=0 AND reserved_rebate_cents=0
            """,club)!=null,40906);
        db.update("""
            UPDATE club_member_binding SET member_status='LEFT',left_at=UTC_TIMESTAMP(3)
            WHERE club_id=? AND member_status='JOINED'
            """,club);
        db.update("""
            UPDATE usr_account u SET last_active_club_id=COALESCE((
              SELECT b.club_id FROM club_member_binding b JOIN club_tenant t USING(club_id)
              WHERE b.user_id=u.user_id AND b.member_status='JOINED' AND t.is_official_demo=0
                AND t.club_status='ACTIVE' ORDER BY b.is_pinned DESC,b.joined_at DESC,b.club_id LIMIT 1),0)
            WHERE u.last_active_club_id=? AND u.account_status='ACTIVE'
            """,club);
        // Role assignments remain history. Gateway requires both ACTIVE tenant and
        // ACTIVE staff; V030 prevents reactivating either side after a reviewed CLOSE.
        db.update("""
            UPDATE club_staff SET staff_status='INACTIVE',work_duty_status='OFF_DUTY',auto_duty_schedule_json=NULL
            WHERE club_id=?
            """,club);
        db.update("""
            UPDATE merchant_shift SET state=IF(state='PLANNED','CANCELLED','FINISHED')
            WHERE club_id=? AND state IN ('PLANNED','STARTED')
            """,club);
        db.update("""
            UPDATE cs_boss_lock_record l JOIN club_tenant t USING(club_id)
            SET l.lock_status='EXPIRED',l.cooldown_until=IF(l.matched_order_count=0,
                TIMESTAMPADD(MINUTE,t.cs_lock_cooldown_minutes,l.expire_at),NULL)
            WHERE l.club_id=? AND l.lock_status='ACTIVE' AND l.expire_at<=UTC_TIMESTAMP(3)
            """,club);
        db.update("""
            UPDATE push_device SET revoked_at=UTC_TIMESTAMP(3),registration_cipher=NULL
            WHERE club_id=? AND revoked_at IS NULL
            """,club);
        db.update("UPDATE push_delivery SET state='SUPPRESSED' WHERE club_id=? AND state IN ('QUEUED','RETRY')",club);
        db.update("""
            UPDATE club_player_profile SET audit_status=IF(audit_status='REJECTED','REJECTED','TERMINATED'),
              work_duty_status='OFF_DUTY',auto_duty_schedule_json=NULL,next_duty_at=NULL
            WHERE club_id=?
            """,club);
    }
}
