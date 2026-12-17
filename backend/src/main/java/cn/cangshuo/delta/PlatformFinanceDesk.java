package cn.cangshuo.delta;

import java.time.LocalDate;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;

// Each projection names the allowed fields. Never return a receiver, key reference,
// human identity digest, uploaded proof, access code, or unredacted account number.
@RestController
@RequestMapping("/platform-api/v1/ops")
class PlatformFinanceDesk {
    private final Db db;
    private final PlatformSession web;
    private final FinanceAudit audit;
    PlatformFinanceDesk(Db db,PlatformSession web,FinanceAudit audit) {
        this.db=db; this.web=web; this.audit=audit;
    }
    static Map<String,Object> page(Db db,int page,String sql,Object... filters) {
        require(page>0 && page<=1000000,40000);
        var args=new ArrayList<>(Arrays.asList(filters));
        args.add((page-1)*30);
        var rows=db.list(sql+" LIMIT 31 OFFSET ?",args.toArray());
        return Map.of("page",page,"hasMore",rows.size()>30,"items",rows.subList(0,Math.min(rows.size(),30)));
    }
    private void tenant(long club) {
        require(club>0 && db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0",club)!=null,40400);
    }

    // A recorded queue entry is not an eligibility check. The detail and mutation
    // revalidate the exact application revision, evidence and independent actors.
    @GetMapping("/intakes") @PlatformAccess("A2.read")
    Api<?> intakes(@RequestParam(defaultValue="1") int page) {
        return web.read("intakes:"+page,()->page(db,page,"""
            SELECT CAST(i.application_id AS CHAR) applicationId,i.submitted_at submittedAt,i.expires_at expiresAt,
              i.declared_delegate delegated,CASE
                WHEN i.state<>'PENDING_IDENTITY' THEN i.state
                WHEN i.expires_at<=UTC_TIMESTAMP(3) THEN 'EXPIRED'
                WHEN k.application_id IS NULL THEN 'PENDING_IDENTITY'
                WHEN i.declared_delegate=1 AND m.application_id IS NULL THEN 'PENDING_MANDATE'
                WHEN s.application_id IS NULL THEN 'PENDING_SERVICE'
                ELSE 'PENDING_REVIEW' END state,
              CASE WHEN i.state='PENDING_IDENTITY' AND i.expires_at>UTC_TIMESTAMP(3)
                AND EXISTS(SELECT 1 FROM plat_lc_screening w WHERE w.application_id=i.application_id
                  AND w.request_mac=i.request_mac AND w.expires_at>UTC_TIMESTAMP(3)
                  AND w.screened_at<=UTC_TIMESTAMP(3)) THEN 'RECORDED' ELSE 'NONE' END webScreening,
              k.result licenseStatus,k.received_at licenseAt,m.result mandateStatus,m.received_at mandateAt,
              s.result serviceStatus,s.received_at serviceAt
            FROM usr_merchant_intake i
            LEFT JOIN gov_proof k ON k.application_id=i.application_id AND k.user_id=i.user_id AND k.stage='LICENSE'
            LEFT JOIN gov_proof s ON s.application_id=i.application_id AND s.user_id=i.user_id AND s.stage='SERVICE'
            LEFT JOIN gov_proof m ON m.application_id=i.application_id AND m.user_id=i.user_id AND m.stage='MANDATE'
            ORDER BY i.submitted_at DESC,i.application_id
            """));
    }
    @GetMapping("/clubs") @PlatformAccess("A3.read")
    Api<?> clubs(@RequestParam(defaultValue="1") int page) {
        return web.read("clubs:"+page,()->page(db,page,"""
            SELECT CAST(t.club_id AS CHAR) clubId,t.club_name clubName,t.club_status status,t.is_official_demo officialDemo,
              t.wechat_pay_enabled paymentEnabled,t.commission_mode channel,m.applyment_status onboarding,
              m.ps_reason lastInspection,m.ps_valid_until validUntil,m.ps_circuit_broken circuitBroken,
              CAST(v.config_version AS CHAR) activeVersion,r.requested_at closingSince
            FROM club_tenant t LEFT JOIN club_payment_sub_merchant m USING(club_id)
            LEFT JOIN pay_config_version v ON v.club_id=t.club_id AND v.state='ACTIVE' AND v.is_verified=1
            LEFT JOIN gov_close_request r ON r.club_id=t.club_id ORDER BY t.club_id
            """));
    }
    @GetMapping("/clubs/{club}/payments") @PlatformAccess("A3.read")
    Api<?> versions(@PathVariable long club,@RequestParam(defaultValue="1") int page) {
        return web.read("payments:"+club+":"+page,()->{
            tenant(club);
            return page(db,page,"""
                SELECT CAST(config_version AS CHAR) version,channel,state,is_verified verified,
                  CONCAT('****',RIGHT(receiver_ref,4)) maskedReceiver,(? AND operator_id=?) ownDraft,
                  reviewer_id IS NOT NULL reviewed
                FROM pay_config_version WHERE club_id=? ORDER BY config_version DESC
                """,web.hasGovernanceIdentity(),web.actor(),club);
        });
    }
    @GetMapping("/closures") @PlatformAccess("A3.read")
    Api<?> closures(@RequestParam(defaultValue="1") int page) {
        return web.read("closures:"+page,()->page(db,page,"""
            SELECT CAST(c.club_id AS CHAR) clubId,t.club_name clubName,t.club_status status,c.requested_at requestedAt,
              (SELECT MAX(d.decided_at) FROM gov_decision d WHERE c.club_id=d.club_id AND d.operation='CHECK') checkedAt,
              (SELECT MAX(d.decided_at) FROM gov_decision d WHERE c.club_id=d.club_id AND d.operation='CLOSE') closedAt
            FROM gov_close_request c JOIN club_tenant t USING(club_id)
            ORDER BY c.requested_at DESC,c.club_id
            """));
    }

    @GetMapping("/fees") @PlatformAccess("A4.read")
    Api<?> fees(@RequestParam(defaultValue="1") int page) {
        return web.read("fees:"+page,()->{
            var rows=new LinkedHashMap<>(page(db,page,"""
                SELECT CAST(t.club_id AS CHAR) clubId,t.club_name clubName,t.custom_fee_rate_bps customBps,
                  t.wechat_pay_enabled paymentEnabled,m.max_profit_sharing_bps ceilingBps,
                  m.last_ps_check_at inspectedAt,m.ps_reason lastInspection,m.ps_circuit_broken circuitBroken,
                  m.ps_valid_until validUntil,m.profit_sharing_authorized lastAuthorized,
                  (SELECT COUNT(*) FROM ps_risk_alert p JOIN trd_order o ON o.club_id=p.club_id AND o.order_id=p.target_id
                     WHERE p.club_id=t.club_id AND p.category='AGING_HOLD' AND o.order_status<>'REFUNDED'
                       AND o.settled_status<>'SETTLED') agingAlerts
                FROM club_tenant t LEFT JOIN club_payment_sub_merchant m USING(club_id)
                WHERE t.is_official_demo=0 ORDER BY t.club_id
                """));
            rows.putAll(db.one("""
                SELECT IF(config_value REGEXP '^[0-9]{1,5}$' AND CAST(config_value AS UNSIGNED)<=10000,
                  CAST(config_value AS UNSIGNED),NULL) defaultBps FROM plat_system_config WHERE config_key='default_fee_bps'
                """));
            return rows;
        });
    }
    private static LocalDate day(LocalDate day) {
        var last=FinanceReports.yesterday();
        require(day==null || day.getYear()>=2000 && !day.isAfter(last),40000);
        return day==null?last:day;
    }
    @GetMapping("/checks") @PlatformAccess("A5.read")
    Api<?> checks(@RequestParam long clubId,@RequestParam(required=false) LocalDate date) {
        var d=day(date);
        return web.read("checks:"+clubId+":"+d,()->{
            tenant(clubId);
            return Map.of("clubId",Long.toString(clubId),"businessDay",d,"audit",audit.inspect(clubId,d),
                "bills",db.list("""
                    SELECT CAST(config_version AS CHAR) version,trade_count trades,sharing_count splits,recorded_at recordedAt
                    FROM wx_day_bill WHERE club_id=? AND business_day=? ORDER BY config_version
                    """,clubId,d));
        });
    }
    @GetMapping("/ledger") @PlatformAccess("A5.read")
    Api<?> ledger(@RequestParam long clubId,@RequestParam(required=false) LocalDate date,
                  @RequestParam(defaultValue="1") int page) {
        var d=day(date); var start=d.atStartOfDay().minusHours(8);
        return web.read("ledger:"+clubId+":"+d+":"+page,()->{
            tenant(clubId);
            return Map.of("businessDay",d,"postings",page(db,page,"""
                SELECT CAST(action_id AS CHAR) actionId,leg,CASE WHEN account_ref REGEXP '^WX_(FUNDS|PAYABLE|COMMISSION|RELEASED|RELEASE_CONTROL):[0-9]+$'
                  THEN SUBSTRING_INDEX(account_ref,':',1) ELSE 'OTHER' END account,
                  CAST(seq AS CHAR) seq,delta_cents deltaCents,before_cents beforeCents,after_cents afterCents,posted_at postedAt
                FROM fin_posting WHERE club_id=? AND posted_at>=? AND posted_at<?
                ORDER BY posted_at DESC,action_id,account_ref,seq
                """,clubId,start,start.plusDays(1)),"rebates",page(db,page,"""
                SELECT CAST(seq AS CHAR) seq,biz_type kind,avail_delta_cents availableCents,
                  reserved_delta_cents reservedCents,created_at postedAt
                FROM club_fee_rebate_ledger WHERE club_id=? AND created_at>=? AND created_at<? ORDER BY seq DESC
                """,clubId,start,start.plusDays(1)));
        });
    }
    @GetMapping("/exceptions") @PlatformAccess("A5.read")
    Api<?> exceptions(@RequestParam long clubId,@RequestParam(defaultValue="1") int page) {
        return web.read("exceptions:"+clubId+":"+page,()->{
            tenant(clubId);
            return Map.of("cases",page(db,page,"""
                SELECT CAST(c.original_id AS CHAR) actionId,c.business_day businessDay,c.finding,
                  CAST(c.posted_cents AS CHAR) postedCents,CAST(c.business_cents AS CHAR) businessCents,
                  CAST(c.bill_cents AS CHAR) billCents,
                  CAST(COALESCE(a.red_id,w.red_id) AS CHAR) redId,CAST(COALESCE(a.blue_id,w.blue_id) AS CHAR) blueId,
                    COALESCE(a.correction_day,w.correction_day) correctionDay,
                  (EXISTS(SELECT 1 FROM gov_decision d WHERE d.operation='PROPOSE'
                    AND d.club_id=c.club_id AND d.target_id=c.original_id)
                   OR EXISTS(SELECT 1 FROM pcf_ticket t WHERE t.club_id=c.club_id AND t.original_id=c.original_id
                    AND t.finding=c.finding AND t.evidence_digest=c.evidence_digest)) proposed
                FROM gov_finance_case c LEFT JOIN gov_adjustment a USING(club_id,original_id)
                  LEFT JOIN pcf_adjustment w USING(club_id,original_id)
                WHERE c.club_id=? ORDER BY c.business_day DESC,c.original_id
                """,clubId),"alerts",page(db,page,"""
                SELECT business_day businessDay,check_no checkNo,result,reason,anomalies,observed_at observedAt
                FROM gov_finance_alert WHERE club_id=? ORDER BY observed_at DESC,business_day,check_no,alert_digest
                """,clubId));
        });
    }

    @GetMapping("/levels") @PlatformAccess("A13.read")
    Api<?> levels(@RequestParam(defaultValue="1") int page) {
        return web.read("levels:"+page,()->page(db,page,"""
            SELECT CAST(level_id AS CHAR) levelId,level_code code,level_name name,
              share_of_platform_fee_bps shareBps,is_lifetime_default lifetime,duration_months_default months,
              status enabled,CAST(pcf_revision AS CHAR) revision,CAST(min_active_clubs AS CHAR) minimum,
              CAST(sort_order AS CHAR) rankOrder FROM plat_promoter_level ORDER BY sort_order,level_id
            """));
    }
    @GetMapping("/promoters") @PlatformAccess("A14.read")
    Api<?> promoters(@RequestParam(defaultValue="1") int page) {
        return web.read("promoters:"+page,()->page(db,page,"""
            SELECT CAST(p.promoter_id AS CHAR) promoterId,p.entity_type entityType,p.promoter_status status,
              CAST(p.level_id AS CHAR) levelId,p.custom_share_of_fee_bps customBps,p.custom_is_lifetime customLifetime,
              COALESCE(p.custom_share_of_fee_bps,l.share_of_platform_fee_bps) effectiveBps,
              COALESCE(p.custom_is_lifetime,l.is_lifetime_default) lifetime,u.age_status='ADULT_VERIFIED' adultVerified,
              p.esign_promoter_contract_id<>'' signedContract,
              IF(p.promoter_status='ACTIVE' AND p.pcf_code_live=1,p.promo_code_display,NULL) promoCode,
              p.pcf_code_live codeLive,CAST(p.pcf_revision AS CHAR) revision,
              (SELECT a.outcome FROM pcf_admission a WHERE a.promoter_id=p.promoter_id) admission,
              (EXISTS(SELECT 1 FROM promo_decision d WHERE d.promoter_id=p.promoter_id AND d.operation='CERTIFY')
               OR EXISTS(SELECT 1 FROM pcf_contract k WHERE k.promoter_id=p.promoter_id
                    AND LOWER(HEX(k.receipt_digest))=p.esign_promoter_contract_id)) certified
            FROM plat_promoter p JOIN usr_account u USING(user_id) JOIN plat_promoter_level l USING(level_id)
            ORDER BY p.created_at DESC,p.promoter_id
            """));
    }
    @GetMapping("/settlements") @PlatformAccess("A15.read")
    Api<?> settlements(@RequestParam(defaultValue="1") int page) {
        return web.read("settlements:"+page,()->Map.of("periodExecutor",PlatformPromotion.periodExecutor(db),
            "months",page(db,page,"""
            SELECT CAST(club_id AS CHAR) clubId,CAST(promoter_id AS CHAR) promoterId,settle_month period,
              earned_cents earnedCents,refund_cents refundCents,penalty_cents penaltyCents,
              release_cents releaseCents,net_cents netCents
            FROM promo_month ORDER BY settle_month DESC,club_id,promoter_id
            """),"claims",page(db,page,"""
            SELECT CAST(r.request_id AS CHAR) requestId,CAST(r.club_id AS CHAR) clubId,
              CAST(r.promoter_id AS CHAR) promoterId,r.settle_month period,r.kind,r.state,
              r.amount_cents amountCents,r.tax_cents taxCents,r.invoice_media_id IS NOT NULL invoiceAttached,
              COALESCE(d.decided_at,w.decided_at) paymentRecordedAt,
              LOWER(HEX(COALESCE(d.evidence_digest,w.evidence_digest))) paymentEvidence,
              EXISTS(SELECT 1 FROM pcf_document f WHERE f.claim_id=r.request_id AND f.purpose='TRANSFER') bankAttached,
              EXISTS(SELECT 1 FROM pcf_document f WHERE f.claim_id=r.request_id AND f.purpose='TAX') taxAttached,
              EXISTS(SELECT 1 FROM pcf_verified v WHERE v.target_id=r.request_id AND v.operation='REVIEW'
                AND v.actor=r.reviewed_by AND v.evidence_digest=UNHEX(r.review_ref)) webReviewed,
              w.decision_id IS NOT NULL offlinePaid,
              m.decision_id IS NOT NULL periodRecorded,r.applicant_user_id<>? distinctApplicant,
              EXISTS(SELECT 1 FROM pcf_live_claim_review v WHERE v.request_id=r.request_id
                AND v.club_id=r.club_id AND v.promoter_id=r.promoter_id) liveWebReview,
              COALESCE(r.reviewed_by=?,FALSE) ownWebReview
            FROM merchant_promo_request r LEFT JOIN promo_month m ON m.club_id=r.club_id AND m.promoter_id=r.promoter_id
              AND m.settle_month=r.settle_month
            LEFT JOIN promo_decision d ON d.target_id=r.request_id
              AND d.promoter_id=r.promoter_id AND d.club_id=r.club_id AND d.operation='PAY'
            LEFT JOIN pcf_verified w ON w.target_id=r.request_id AND w.operation='PAY' AND w.club_id=r.club_id
              AND w.promoter_id=r.promoter_id AND w.settle_month=r.settle_month AND w.amount_cents=r.amount_cents
              AND w.tax_cents=r.tax_cents AND r.state='PAID'
            ORDER BY r.created_at DESC,r.request_id
            """,web.actor(),web.actor())));
    }
}
