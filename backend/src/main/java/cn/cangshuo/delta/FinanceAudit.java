package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import org.slf4j.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static cn.cangshuo.delta.Db.num;

// docs/01 §四. Each inspection uses one consistent database snapshot. It is not
// proof of real receipts: until an independently verified channel bill exists
// the channel check can be NOT_VERIFIABLE or FAIL, never PASS.
@Service
class FinanceAudit {
    private static final Logger log=LoggerFactory.getLogger(FinanceAudit.class);
    private final Db db;
    private final Optional<GovernanceExceptions> intake;
    FinanceAudit(Db db) { this(db,Optional.empty()); } // read-only platform snapshot
    @org.springframework.beans.factory.annotation.Autowired
    FinanceAudit(Db db,Optional<GovernanceExceptions> intake) { this.db=db; this.intake=intake; }

    record Check(int checkNo,String result,long anomalies,String reason) {}
    record Report(LocalDateTime checkedAt,String result,List<Check> checks,long pendingActions,long overdueOrders,
                  long promoEarnedCents,long promoPenaltyCents,long promoNetCents,long promoFrozenCents,
                  long promoPaidCents,long promoRecoveryCents,long promoAvailableCents) {}
    private Check check(int no,long errors,String reason) {
        return new Check(no,errors>0?"FAIL":"PASS",errors,reason);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Report inspect(long club) { return inspect(club,FinanceReports.yesterday()); }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Report inspect(long club,LocalDate day) {
        return inspect(club,day,event->{});
    }

    // Observer is only an in-memory projector in an existing consistent transaction;
    // callers must discard the events unless all nine independent controls pass.
    Report inspect(long club,LocalDate day,java.util.function.Consumer<WeChatDayAudit.CashEvent> cash) {
        var now=db.jdbcTime();
        var checks=new ArrayList<Check>();
        long pending=db.number("""
            SELECT COUNT(*) FROM fin_action WHERE club_id=? AND state IN ('READY','SENT','UNKNOWN','DISPUTED')
            """,club);
        long overdue=db.number("""
            SELECT COUNT(*) FROM trd_order WHERE club_id=? AND paid_attempt_no IS NOT NULL
              AND paid_at<=UTC_TIMESTAMP(3)-INTERVAL 25 DAY AND settled_status<>'SETTLED' AND order_status<>'REFUNDED'
            """,club);
        long channel=db.number(CHANNEL,club,club,club)+overdue;
        checks.add(new WeChatDayAudit(db,club,day,cash).check(channel,pending));
        checks.add(check(2,db.number(AUTHORIZATION,club),"PROFIT_SHARING_AUTH"));
        checks.add(check(3,db.number(REBATE,club,club,club),"REBATE_CHAIN_AND_RESERVES"));
        checks.add(check(4,db.number(REFUNDS,club,club),"ORIGINAL_REFUND_AND_QUOTA"));
        checks.add(check(5,db.number(ROUNDING,club,club,club),"SPLIT_REFUND_ROUNDING"));
        checks.add(check(6,db.number(CONTRACT,club),"PAYMENT_CONTRACT"));
        checks.add(check(7,db.number(PREPAID,club),"PHASE_ONE_PREPAID_DISABLED"));
        checks.add(check(8,db.number(WALLET,club,club,club),"PLAYER_WALLET"));

        long cs=db.number(PERFORMANCE,club,club);
        var promo=db.one(PROMOTION,club,club,club,club);
        long errors=cs+num(promo,"errors")+db.number(PROMOTION_PROOFS,club);
        checks.add(check(9,errors,"CS_PERFORMANCE_AND_PROMOTION"));
        String result=checks.stream().anyMatch(c->"FAIL".equals(c.result()))?"FAIL":
            checks.size()==9 && checks.stream().allMatch(c->"PASS".equals(c.result()))?"PASS":"NOT_VERIFIABLE";
        return new Report(now,result,checks,pending,overdue,num(promo,"earned"),num(promo,"penalty"),
            num(promo,"net"),num(promo,"frozen"),num(promo,"paid"),num(promo,"recovery"),num(promo,"available"));
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public void save(long club,LocalDate day) {
        Report audit=inspect(club,day);
        for(Check c:audit.checks()) {
            db.update("""
                INSERT INTO club_finance_check(club_id,business_day,check_no,result,anomaly_count,reason,checked_at)
                VALUES(?,?,?,?,?,?,?) AS fresh ON DUPLICATE KEY UPDATE result=fresh.result,
                    anomaly_count=fresh.anomaly_count,reason=fresh.reason,checked_at=fresh.checked_at
                """,club,day,c.checkNo(),c.result(),c.anomalies(),c.reason(),audit.checkedAt());
            if(!"PASS".equals(c.result())) log.warn("Club {} financial check {}: {} ({}), anomalies={}",
                club,c.checkNo(),c.result(),c.reason(),c.anomalies());
        }
        intake.ifPresent(handler->handler.capture(club,day,audit));
    }

    private static final String CHANNEL="""
        WITH actions AS (
            SELECT order_id,
              SUM(IF(kind='SPLIT_AND_UNFREEZE',amount_cents,0)) cash,
              SUM(IF(kind='COMMISSION_RETURN',amount_cents,0)) cash_back,
              SUM(IF(kind='REBATE_RETURN',amount_cents,0)) rebate_back,
              SUM(kind IN ('SPLIT_AND_UNFREEZE','UNFREEZE')) settled
            FROM fin_action WHERE club_id=? AND state='SUCCESS'
              AND kind IN ('SPLIT_AND_UNFREEZE','UNFREEZE','COMMISSION_RETURN','REBATE_RETURN')
            GROUP BY order_id
        )
        SELECT COUNT(*) + (SELECT COUNT(*) FROM actions x WHERE NOT EXISTS
            (SELECT 1 FROM trd_wechat_profit_sharing p WHERE p.club_id=? AND p.order_id=x.order_id))
        FROM trd_wechat_profit_sharing p LEFT JOIN actions a USING(order_id)
        WHERE p.club_id=? AND (COALESCE(a.settled,0)<>(p.ps_status='SUCCESS')
          OR COALESCE(a.cash,0)<>p.actual_split_cents OR COALESCE(a.cash_back,0)<>p.returned_split_cents
          OR COALESCE(a.rebate_back,0)<>p.returned_rebate_cents)
        """;

    private static final String AUTHORIZATION="""
        SELECT COUNT(*) FROM club_tenant t LEFT JOIN club_payment_sub_merchant m USING(club_id)
        LEFT JOIN plat_system_config d ON d.config_key='default_fee_bps'
        WHERE t.club_id=? AND t.wechat_pay_enabled=1 AND COALESCE(m.ps_circuit_broken,0)=0 AND (
            m.club_id IS NULL OR m.applyment_status<>'ACTIVE' OR m.profit_sharing_authorized<>1
            OR m.last_ps_check_at IS NULL OR m.last_ps_check_at<=UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE
            OR m.last_ps_check_at>UTC_TIMESTAMP(3) OR m.ps_valid_until<=UTC_TIMESTAMP(3)
            OR (m.ps_valid_until IS NULL AND (m.ps_serial<>0 OR EXISTS(
                SELECT 1 FROM ps_activation a WHERE a.club_id=t.club_id)))
            OR EXISTS(SELECT 1 FROM lab_ps_observation r JOIN pay_config_version cfg ON cfg.club_id=r.club_id
                AND cfg.config_version=r.config_version AND cfg.state='ACTIVE'
                WHERE r.club_id=t.club_id AND cfg.channel=m.channel AND r.serial_no>m.ps_serial)
            OR m.max_profit_sharing_bps NOT BETWEEN 1 AND 10000
            OR (t.custom_fee_rate_bps IS NULL AND COALESCE(d.config_value,'') NOT REGEXP '^[0-9]{1,5}$')
            OR m.max_profit_sharing_bps<COALESCE(t.custom_fee_rate_bps,CAST(d.config_value AS UNSIGNED)))
        """;

    private static final String REBATE="""
        WITH chain AS (
            SELECT l.*,ROW_NUMBER() OVER w ordinal_no,LAG(avail_after_cents,1,0) OVER w prev_avail,
                   LAG(reserved_after_cents,1,0) OVER w prev_reserved
            FROM club_fee_rebate_ledger l WHERE club_id=? WINDOW w AS (ORDER BY seq)
        )
        SELECT COUNT(*) FROM club_tenant t LEFT JOIN club_fee_rebate_account a USING(club_id)
        LEFT JOIN chain c ON c.seq=a.version WHERE t.club_id=? AND (
            a.club_id IS NULL OR a.version<>(SELECT COUNT(*) FROM chain)
            OR a.available_rebate_cents<>COALESCE(c.avail_after_cents,0)
            OR a.reserved_rebate_cents<>COALESCE(c.reserved_after_cents,0)
            OR (t.club_status='CLOSED' AND (a.available_rebate_cents<>0 OR a.reserved_rebate_cents<>0))
            OR a.reserved_rebate_cents<>(SELECT COALESCE(SUM(rebate_offset_cents),0) FROM trd_wechat_profit_sharing
                WHERE club_id=? AND ps_status NOT IN ('SUCCESS','FAILED','CLOSED'))
            OR EXISTS(SELECT 1 FROM chain WHERE ordinal_no<>seq OR prev_avail<>avail_before_cents
                    OR prev_reserved<>reserved_before_cents))
        """;

    private static final String REFUNDS="""
        WITH refunds AS (
            SELECT r.order_id,SUM(IF(r.refund_status='SUCCEEDED',r.refund_amount_cents,0)) returned,
              SUM(IF(r.refund_status='PROCESSING_ONLINE',r.refund_amount_cents,0)) pending,
              SUM(r.refund_mode<>'ONLINE_ORIGINAL' OR r.cs_reviewer_staff_id=r.manager_approver_staff_id
                OR r.customer_user_id IN (a.user_id,b.user_id)
                OR (r.refund_status='SUCCEEDED' AND (f.action_id IS NULL OR f.kind<>'CUSTOMER_REFUND'
                  OR f.channel<>'WECHAT_ISV_PS' OR f.state<>'SUCCESS' OR f.amount_cents<>r.refund_amount_cents))) bad
            FROM trd_order_refund r
            LEFT JOIN club_staff a ON a.club_id=r.club_id AND a.staff_id=r.cs_reviewer_staff_id
            LEFT JOIN club_staff b ON b.club_id=r.club_id AND b.staff_id=r.manager_approver_staff_id
            LEFT JOIN refund_leg l ON l.club_id=r.club_id AND l.order_id=r.order_id AND l.refund_id=r.refund_id AND l.leg='CUSTOMER_REFUND'
            LEFT JOIN fin_action f ON f.club_id=l.club_id AND f.order_id=l.order_id AND f.action_id=l.action_id
            WHERE r.club_id=? GROUP BY r.order_id
        )
        SELECT COUNT(*) FROM trd_order o LEFT JOIN refunds r USING(order_id)
        WHERE o.club_id=? AND (o.refunded_online_cents+o.refund_pending_cents>o.pay_amount_cents
            OR o.refunded_online_cents<>COALESCE(r.returned,0) OR o.refund_pending_cents<>COALESCE(r.pending,0) OR r.bad>0)
        """;

    // Exact DECIMAL integer multiplication plus DIV avoids binary floating
    // point and MySQL's scale-limited division at half-cent boundaries.
    private static final String ROUNDING="""
        WITH refunds AS (
            SELECT order_id,SUM(IF(refund_phase='PRE_SPLIT',refund_amount_cents,0)) pre,
                SUM(IF(refund_phase='POST_SPLIT',refund_amount_cents,0)) post,
                SUM(refund_phase IS NULL OR (refund_phase='PRE_SPLIT' AND platform_fee_return_cents<>0)) bad,
                SUM(platform_fee_return_cents) paid_back
            FROM trd_order_refund WHERE club_id=? AND refund_status='SUCCEEDED' GROUP BY order_id
        ), expected AS (
            SELECT p.*,COALESCE(r.pre,0) pre_paid,COALESCE(r.paid_back,0) paid_back,COALESCE(r.bad,0) bad,
              CASE WHEN p.split_base_pay_cents=0 THEN 0 ELSE
                (CAST(p.planned_split_cents AS DECIMAL(30,0))*COALESCE(r.post,0)*2+p.split_base_pay_cents)
                 DIV (2*CAST(p.split_base_pay_cents AS DECIMAL(30,0))) END AS total_back
            FROM trd_wechat_profit_sharing p LEFT JOIN refunds r USING(order_id)
            WHERE p.club_id=? AND p.ps_status='SUCCESS'
        )
        SELECT COUNT(*) FROM expected WHERE bad>0 OR pre_paid+split_base_pay_cents<>order_pay_amount_cents
          OR planned_split_cents<>actual_split_cents+rebate_offset_cents
          OR planned_split_cents<>(CAST(split_base_pay_cents AS DECIMAL(30,0))*snapshot_fee_rate_bps+5000) DIV 10000
          OR total_back<>returned_split_cents+returned_rebate_cents OR total_back<>paid_back
          OR returned_split_cents<>CASE WHEN planned_split_cents=0 THEN 0 ELSE
              (CAST(total_back AS DECIMAL(30,0))*actual_split_cents*2+planned_split_cents)
                 DIV (2*CAST(planned_split_cents AS DECIMAL(30,0))) END
          OR ((planned_split_cents=0 OR split_base_pay_cents=0) AND EXISTS (
            SELECT 1 FROM fin_action f WHERE f.club_id=? AND f.order_id=expected.order_id
            AND f.kind IN ('COMMISSION_RETURN','REBATE_RETURN')))
        """;

    private static final String CONTRACT="""
        SELECT COUNT(*) FROM fin_action f LEFT JOIN pay_config_version c
            ON c.club_id=f.club_id AND c.channel=f.channel AND c.config_version=f.config_version
            AND c.receiver_ref=f.receiver_ref AND c.is_verified=1
        LEFT JOIN order_contract o ON o.club_id=f.club_id AND o.order_id=f.order_id
        LEFT JOIN trd_order t ON t.club_id=f.club_id AND t.order_id=f.order_id
        WHERE f.club_id=? AND (
            (f.channel='INTERNAL' AND f.kind IN ('PAY','CUSTOMER_REFUND','COMMISSION_RETURN','SPLIT_AND_UNFREEZE','UNFREEZE'))
            OR (f.channel<>'INTERNAL' AND (c.club_id IS NULL OR c.state NOT IN ('ACTIVE','RETIRED')
                OR c.reviewer_id IS NULL OR c.operator_id=c.reviewer_id
                OR (f.kind IN ('PAY','CUSTOMER_REFUND','COMMISSION_RETURN','SPLIT_AND_UNFREEZE','UNFREEZE')
                    AND (o.order_id IS NULL OR o.config_version<>f.config_version OR o.receiver_ref<>f.receiver_ref
                      OR t.sub_mchid<>f.receiver_ref OR (f.kind='CUSTOMER_REFUND' AND NOT (f.parent_no<=>t.paid_attempt_no)))))))
        """;

    private static final String PREPAID="""
        SELECT COUNT(*) FROM club_tenant t WHERE t.club_id=? AND (
            t.prepaid_wallet_enabled<>0 OR t.prepaid_pool_current_cents<>0
            OR EXISTS(SELECT 1 FROM club_customer_prepaid_wallet w WHERE w.club_id=t.club_id
                AND (w.balance_cents<>0 OR w.total_recharged_cents<>0 OR w.total_consumed_cents<>0)))
        """;

    private static final String WALLET="""
        WITH withdrawals AS (
            SELECT player_profile_id,
              SUM(IF(withdraw_status NOT IN ('MANUAL_PAID','PAID','SUCCEEDED','REJECTED','FAILED','CANCELLED'),apply_amount_cents,0)) frozen,
              SUM((withdraw_status='MANUAL_PAID' AND (payout_method<>'MANUAL' OR manual_voucher_private_key=''
                  OR EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=w.club_id AND f.kind='WITHDRAW'
                        AND (f.biz_no=w.withdraw_no OR f.order_id=w.withdraw_id)
                        AND f.state NOT IN ('FAILED','CLOSED'))))
                OR (withdraw_status='MANUAL_CLAIMED' AND (payout_method<>'MANUAL' OR manual_claim_staff_id IS NULL
                    OR manual_claimed_at IS NULL OR manual_payee_hint='' OR manual_voucher_private_key<>''
                    OR EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=w.club_id AND f.kind='WITHDRAW'
                        AND (f.biz_no=w.withdraw_no OR f.order_id=w.withdraw_id))))
                OR (withdraw_status='MANUAL_PAID' AND manual_claim_staff_id IS NOT NULL
                    AND (audit_manager_staff_id IS NULL OR audit_manager_staff_id=manual_claim_staff_id))
                OR (withdraw_status IN ('AUTO_PENDING','UNKNOWN','AUTO_UNKNOWN') AND payout_method<>'AUTO')) bad
            FROM fin_player_withdraw w WHERE w.club_id=? GROUP BY player_profile_id
        ), observation AS (
            SELECT e.player_profile_id,SUM(e.earned_cents) pending FROM player_earning e
            JOIN trd_order o USING(club_id,order_id) WHERE e.club_id=? AND o.settled_status='PENDING' GROUP BY e.player_profile_id
        )
        SELECT COUNT(*) FROM club_player_profile p LEFT JOIN withdrawals w USING(player_profile_id)
        LEFT JOIN observation x USING(player_profile_id)
        WHERE p.club_id=? AND (p.frozen_withdraw_cents<>COALESCE(w.frozen,0)
            OR p.pending_settle_cents<>COALESCE(x.pending,0) OR w.bad>0)
        """;

    private static final String PERFORMANCE="""
        SELECT COUNT(*) FROM (
            SELECT order_id,cs_staff_id FROM (
                SELECT order_id,cs_staff_id,amount_delta_cents delta FROM cs_performance_ledger WHERE club_id=?
                UNION ALL
                SELECT order_id,attribution_cs_staff_id,-CAST(pay_amount_cents-refunded_online_cents AS SIGNED)
                FROM trd_order WHERE club_id=? AND paid_at IS NOT NULL AND attribution_cs_staff_id IS NOT NULL
            ) changes_by_order GROUP BY order_id,cs_staff_id HAVING SUM(delta)<>0
        ) mismatches
        """;

    // Rebuild approvals independently of the writer: every executed sanction must have exactly
    // one granted risk freeze, one different finance operator and one matching immutable entry.
    // A missing, detached or mutated approval cannot turn into PASS just because totals balance.
    private static final String PROMOTION_PROOFS="""
        WITH c AS (SELECT CAST(? AS UNSIGNED) cid),
        decisions AS (SELECT d.* FROM promo_decision d JOIN c ON d.club_id=c.cid),
        promo_lines AS (SELECT l.* FROM fin_promoter_commission_ledger l JOIN c ON l.club_id=c.cid),
        sanctions AS (
            SELECT d.decision_id,d.club_id,d.promoter_id,d.target_id,d.amount_cents,d.settle_month
            FROM decisions d JOIN decisions f ON f.decision_id=d.prior_decision
            JOIN promo_grant g ON g.token_digest=d.token_digest AND g.operation='PENALTY' AND g.actor=d.actor
            JOIN promo_grant k ON k.token_digest=f.token_digest AND k.operation='FREEZE' AND k.actor=f.actor
            JOIN gov_operator a ON a.actor=d.actor JOIN gov_operator b ON b.actor=f.actor
            WHERE d.operation='PENALTY' AND f.operation='FREEZE' AND f.promoter_id=d.promoter_id
              AND f.target_id=d.target_id AND f.actor<>d.actor AND a.person_digest<>b.person_digest
              AND f.amount_cents=d.amount_cents AND d.amount_cents>0 AND f.decided_at<=d.decided_at
              AND g.club_id=d.club_id AND k.club_id=d.club_id AND g.target_id=d.target_id AND k.target_id=d.target_id
              AND g.promoter_id=d.promoter_id AND k.promoter_id=d.promoter_id
              AND g.expires_at>d.decided_at AND k.expires_at>f.decided_at
              AND (g.revoked_at IS NULL OR g.revoked_at>d.decided_at)
              AND (k.revoked_at IS NULL OR k.revoked_at>d.decided_at)
        ), period_totals AS (
            SELECT club_id,promoter_id,settle_month,COUNT(*) entries,SUM(commission_delta_cents) net,
              SUM(IF(event_type='FEE_SETTLED_EARN',commission_delta_cents,0)) earned,
              SUM(IF(event_type='ONLINE_REFUND_CLAWBACK',-commission_delta_cents,0)) refunded,
              SUM(IF(event_type='COMPLIANCE_PENALTY_CLAWBACK',-commission_delta_cents,0)) charge,
              SUM(IF(event_type='PENALTY_RELEASE_ON_REFUND',commission_delta_cents,0)) released
            FROM promo_lines GROUP BY club_id,promoter_id,settle_month
        )
        SELECT (SELECT COUNT(*) FROM promo_lines l
            LEFT JOIN sanctions s ON s.decision_id=l.comm_id AND s.promoter_id=l.promoter_id AND s.target_id=l.order_id
              AND s.amount_cents=-l.commission_delta_cents AND s.settle_month=l.settle_month
            LEFT JOIN trd_order_refund r ON r.club_id=l.club_id AND r.order_id=l.order_id AND r.refund_id=l.refund_id
            LEFT JOIN trd_wechat_profit_sharing ps ON ps.club_id=l.club_id AND ps.order_id=l.order_id
            WHERE CASE l.event_type
              WHEN 'COMPLIANCE_PENALTY_CLAWBACK' THEN s.decision_id IS NULL OR l.refund_id<>0
                  OR BINARY l.idempotency_key<>BINARY CONCAT('PENALTY:',l.comm_id)
              WHEN 'FEE_SETTLED_EARN' THEN l.refund_id<>0 OR l.commission_delta_cents<=0
                  OR BINARY l.idempotency_key<>BINARY CONCAT('FEE_SETTLED_EARN:',l.order_id)
                  OR l.platform_net_fee_base_cents<>ps.actual_split_cents
                  OR l.commission_delta_cents<>(CAST(ps.actual_split_cents AS DECIMAL(30,0))*l.snapshot_share_bps+5000) DIV 10000
              WHEN 'ONLINE_REFUND_CLAWBACK' THEN r.refund_id IS NULL OR r.refund_status<>'SUCCEEDED'
                  OR l.commission_delta_cents>=0 OR BINARY l.idempotency_key<>BINARY CONCAT('ONLINE_REFUND_CLAWBACK:',l.refund_id)
              WHEN 'PENALTY_RELEASE_ON_REFUND' THEN r.refund_id IS NULL OR r.refund_status<>'SUCCEEDED'
                  OR l.commission_delta_cents<=0 OR BINARY l.idempotency_key<>BINARY CONCAT('PENALTY_RELEASE_ON_REFUND:',l.refund_id)
              ELSE TRUE END)
          +(SELECT COUNT(*) FROM decisions d WHERE d.operation='PENALTY' AND NOT EXISTS(
              SELECT 1 FROM promo_lines l WHERE l.comm_id=d.decision_id AND l.event_type='COMPLIANCE_PENALTY_CLAWBACK'))
          +(SELECT COUNT(*) FROM promo_month m JOIN c ON m.club_id=c.cid
              LEFT JOIN period_totals t USING(club_id,promoter_id,settle_month)
              LEFT JOIN decisions d ON m.pcf_web=0 AND d.decision_id=m.decision_id AND d.operation='SEAL'
                  AND d.promoter_id=m.promoter_id AND d.settle_month=m.settle_month
              LEFT JOIN pcf_verified w ON w.club_id=m.club_id AND m.pcf_web=1 AND w.decision_id=m.decision_id
                  AND w.operation='SEAL' AND w.promoter_id=m.promoter_id AND w.settle_month=m.settle_month
              WHERE (d.decision_id IS NULL AND w.decision_id IS NULL) OR t.entries IS NULL OR t.entries<>m.entries OR t.net<>m.net_cents
                OR t.earned<>m.earned_cents OR t.refunded<>m.refund_cents OR t.charge<>m.penalty_cents OR t.released<>m.release_cents)
          +(SELECT COUNT(*) FROM merchant_promo_request r JOIN c ON r.club_id=c.cid
              LEFT JOIN decisions v ON v.operation='REVIEW' AND v.target_id=r.request_id AND v.promoter_id=r.promoter_id
                  AND v.amount_cents=r.amount_cents AND v.tax_cents=r.tax_cents AND v.actor=r.reviewed_by
                  AND v.settle_month=r.settle_month AND v.evidence_digest=UNHEX(r.review_ref)
              LEFT JOIN decisions z ON z.operation='PAY' AND z.prior_decision=v.decision_id AND z.actor<>v.actor
                  AND z.amount_cents=r.amount_cents AND z.tax_cents=r.tax_cents AND z.settle_month=r.settle_month
              LEFT JOIN pcf_verified w ON w.club_id=r.club_id AND w.operation='REVIEW'
                  AND w.target_id=r.request_id AND w.promoter_id=r.promoter_id AND w.amount_cents=r.amount_cents
                  AND w.tax_cents=r.tax_cents AND w.actor=r.reviewed_by AND w.actor<>r.applicant_user_id
                  AND w.settle_month=r.settle_month AND w.evidence_digest=UNHEX(r.review_ref)
              LEFT JOIN pcf_verified b ON b.club_id=r.club_id AND b.operation='PAY' AND b.prior_decision=w.decision_id
                  AND b.target_id=r.request_id AND b.promoter_id=r.promoter_id AND b.actor<>r.applicant_user_id
                  AND b.amount_cents=r.amount_cents AND b.tax_cents=r.tax_cents AND b.settle_month=r.settle_month
              WHERE (r.state IN ('REVIEWED','PAID','CONVERTED') AND v.decision_id IS NULL AND w.decision_id IS NULL)
                 OR (r.state='PAID' AND z.decision_id IS NULL AND b.decision_id IS NULL)
                 OR (r.state='CONVERTED' AND NOT EXISTS(SELECT 1 FROM club_fee_rebate_ledger l
                    WHERE l.club_id=r.rebate_club_id AND l.biz_type='PROMO_CONVERSION'
                      AND l.idempotency_key=CONCAT('PROMO:',r.request_id) AND l.avail_delta_cents=r.amount_cents)))
        """;

    // Entitlement comes from the immutable split snapshot, not the promoter's
    // current level. Recovery is scoped by BOTH source club and promoter.
    private static final String PROMOTION="""
        WITH line_items AS (
            SELECT snapshot_promoter_id pid,order_id,snapshot_promo_bps bps,1 snap,
                (CAST(actual_split_cents-returned_split_cents AS DECIMAL(30,0))*snapshot_promo_bps+5000) DIV 10000 expected,
                0 earned,0 charged,0 released,0 net,0 frozen,0 paid
            FROM trd_wechat_profit_sharing WHERE club_id=? AND snapshot_promoter_id IS NOT NULL AND ps_status='SUCCESS'
            UNION ALL
            SELECT promoter_id,order_id,snapshot_share_bps,0,0,
                IF(event_type IN ('FEE_SETTLED_EARN','ONLINE_REFUND_CLAWBACK'),commission_delta_cents,0),
                IF(event_type='COMPLIANCE_PENALTY_CLAWBACK',-commission_delta_cents,0),
                IF(event_type='PENALTY_RELEASE_ON_REFUND',commission_delta_cents,0),
                commission_delta_cents,payout_status='FROZEN_VIOLATION',
                IF(payout_status IN ('PAID','CREDITED_TO_REBATE'),commission_delta_cents,0)
            FROM fin_promoter_commission_ledger WHERE club_id=?
        ), per_order AS (
            SELECT pid,order_id,bps,SUM(snap) snaps,SUM(expected) expected,SUM(earned) earned,SUM(charged) charged,
                SUM(released) released,SUM(net) net,MAX(frozen) frozen,SUM(paid) paid
            FROM line_items GROUP BY pid,order_id,bps
        ), activity AS (
            SELECT pid,earned,charged-released penalty,net,IF(frozen,net,0) frozen,paid,0 held,charged>0 penalized,
                (snaps<>1 OR earned<>expected OR charged<0 OR released<>GREATEST(0,charged-expected)
                    OR net<>expected-LEAST(charged,expected) OR net<0) bad
            FROM per_order
            UNION ALL
            SELECT promoter_id,0,0,0,0,IF(state IN ('CONVERTED','PAID'),amount_cents,0),
                IF(state IN ('PENDING_TAX','REVIEWED','PENDING_INVOICE'),amount_cents,0),0,
                state IN ('CONVERTED','PAID') AND (reviewed_by IS NULL OR reviewed_by=applicant_user_id OR review_ref IS NULL)
            FROM merchant_promo_request WHERE club_id=? AND state<>'REJECTED'
        ), balances AS (
            SELECT pid,SUM(earned) earned,SUM(penalty) penalty,SUM(net) net,
                IF(MAX(h.promoter_id IS NOT NULL) OR SUM(frozen)>0,SUM(net),0) frozen,
                SUM(paid) paid,SUM(held) held,SUM(penalized) penalized,SUM(bad) bad
            FROM activity LEFT JOIN (SELECT DISTINCT promoter_id FROM promo_open_hold WHERE club_id=?) h
              ON h.promoter_id=activity.pid GROUP BY pid
        )
        SELECT COALESCE(SUM(earned),0) earned,COALESCE(SUM(penalty),0) penalty,COALESCE(SUM(net),0) net,
            COALESCE(SUM(frozen),0) frozen,COALESCE(SUM(paid),0) paid,COALESCE(SUM(penalized),0) penalized,
            COALESCE(SUM(GREATEST(0,paid-net)),0) recovery,
            COALESCE(SUM(GREATEST(0,net-frozen-paid-held)),0) available,
            COALESCE(SUM(bad+(held>GREATEST(0,net-paid))),0) errors FROM balances
        """;
}
