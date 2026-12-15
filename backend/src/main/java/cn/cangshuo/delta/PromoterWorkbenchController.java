package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MEMBER;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

// Read-only Android promoter projection. Neither this view nor a prior
// statement changes entitlements or is a substitute for a signed payout.
@RestController
@RequestMapping("/api/v1/promoter")
@Access(MEMBER)
class PromoterWorkbenchController {
    private final Db db;
    private final Session session;
    private final Gateway gateway;
    private final Tokens tokens;
    private final PromoterCashProjection cash;
    PromoterWorkbenchController(Db db,Session session,Gateway gateway,Tokens tokens,PromoterCashProjection cash) {
        this.db=db;this.session=session;this.gateway=gateway;this.tokens=tokens;this.cash=cash;
    }

    private Map<String,Object> self(HttpServletRequest request) {
        // A seller or an admin cannot substitute their own client audience.
        require(Set.of("APP_ANDROID","APP_IOS","APP_HARMONY").contains(session.client()),40302);
        long user=session.user();
        var auth=tokens.verified(request.getHeader("Authorization"));
        require(auth.userId()==user && db.find("""
            SELECT 1 FROM usr_account u JOIN usr_login_session ls USING(user_id)
            WHERE u.user_id=? AND u.account_status='ACTIVE' AND ls.session_id=?
                AND ls.revoked_at IS NULL AND ls.expires_at>UTC_TIMESTAMP(3) AND ls.client_type=? FOR SHARE
            """,user,auth.sessionId(),session.client())!=null,40100);
        require(gateway.canVisit(user,session.club()),40301);
        var result=db.find("""
            SELECT p.promoter_id pid,p.promo_code_display code,p.pcf_code_live codeEnabled,p.entity_type entityType,l.level_name levelName,
                COALESCE(p.custom_is_lifetime,l.is_lifetime_default) lifetime,
                COALESCE(p.custom_share_of_fee_bps,l.share_of_platform_fee_bps) shareBps
            FROM plat_promoter p JOIN plat_promoter_level l USING(level_id)
            JOIN usr_account u ON u.user_id=p.user_id
            WHERE p.user_id=? AND p.linked_club_id=0 AND p.promoter_status='ACTIVE' AND l.status=1
              AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
              AND u.id_card_hash REGEXP '^[a-fA-F0-9]{64}$' AND u.id_card_hash<>REPEAT('0',64)
              AND ((p.entity_type='NATURAL_PERSON' AND p.settlement_channel='PERSONAL_TAX_WITHHOLD'
                    AND p.tax_id_or_idcard_hash=u.id_card_hash)
                OR (p.entity_type IN ('ENTERPRISE','INDIVIDUAL_BIZ') AND p.settlement_channel='BANK_INVOICE'))
              AND NOT EXISTS(SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=u.user_id)
              AND (EXISTS(
                SELECT 1 FROM pcf_contract k JOIN pcf_admission a USING(promoter_id,subject_digest)
                WHERE k.promoter_id=p.promoter_id AND a.outcome='AWAITING_CONTRACT'
                  AND BINARY p.esign_promoter_contract_id=BINARY LOWER(HEX(k.receipt_digest)) FOR SHARE)
                OR EXISTS(
                SELECT 1 FROM promo_decision d JOIN promo_grant g USING(token_digest)
                JOIN gov_operator op ON op.actor=d.actor
                WHERE d.promoter_id=p.promoter_id AND d.target_id=p.promoter_id AND d.club_id IS NULL
                  AND d.operation='CERTIFY' AND d.amount_cents=0 AND d.tax_cents=0
                  AND d.actor<>p.user_id AND op.person_digest<>UNHEX(u.id_card_hash)
                  AND BINARY p.esign_promoter_contract_id=BINARY LOWER(HEX(d.evidence_digest))
                  AND g.actor=d.actor AND g.operation='CERTIFY' AND g.target_id=d.target_id
                  AND g.promoter_id=d.promoter_id AND g.club_id IS NULL AND g.expires_at>d.decided_at
                  AND g.revoked_at IS NULL AND (op.revoked_at IS NULL OR op.revoked_at>d.decided_at)
                FOR SHARE))
            FOR SHARE
            """,user);
        require(result!=null,40302);
        return result;
    }

    // Applies only to current attribution, not to a person's immutable archived claim.
    private static final String LIVE="""
        SELECT t.club_id,t.club_name,t.promoter_bind_is_lifetime lifetime,t.promoter_bind_expire_at expiresAt
        FROM club_tenant t JOIN plat_promoter p ON p.promoter_id=t.promoter_id
        JOIN usr_account u ON u.user_id=p.user_id JOIN usr_account owner ON owner.user_id=t.owner_user_id
        WHERE p.promoter_id=? AND t.club_status='ACTIVE' AND t.is_official_demo=0
          AND t.owner_user_id<>p.user_id AND owner.id_card_hash NOT IN (u.id_card_hash,p.tax_id_or_idcard_hash)
          AND SHA2(UPPER(TRIM(t.unified_credit_code)),256)<>p.tax_id_or_idcard_hash
          AND ((t.promoter_bind_is_lifetime=1 AND t.promoter_bind_expire_at IS NULL)
               OR (t.promoter_bind_is_lifetime=0 AND t.promoter_bind_expire_at>UTC_TIMESTAMP(3)))
          AND NOT EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=t.club_id)
          AND NOT EXISTS(SELECT 1 FROM club_staff f JOIN usr_account a USING(user_id)
            WHERE f.club_id=t.club_id AND f.is_super_manager=1
              AND (f.user_id=u.user_id OR a.id_card_hash IN (u.id_card_hash,p.tax_id_or_idcard_hash)))
          AND NOT EXISTS(SELECT 1 FROM gov_decision d JOIN gov_proof v ON v.application_id=d.target_id
            WHERE d.club_id=t.club_id AND d.operation='OPEN' AND v.stage='LICENSE'
              AND (v.person_digest IN (UNHEX(u.id_card_hash),UNHEX(p.tax_id_or_idcard_hash))
                OR v.principal_digest IN (UNHEX(u.id_card_hash),UNHEX(p.tax_id_or_idcard_hash))))
        """;

    // Audit link is historical: subsequent operator departure or grant expiry
    // cannot rewrite a once-valid decision. Early revocation cannot prove it.
    private static final String VERIFIED="""
        SELECT d.*,op.person_digest person
        FROM promo_decision d JOIN promo_grant g USING(token_digest) JOIN gov_operator op ON op.actor=d.actor
        WHERE d.promoter_id=? AND g.club_id<=>d.club_id AND g.promoter_id=d.promoter_id
          AND g.target_id=d.target_id AND g.operation=d.operation AND g.actor=d.actor
          AND g.expires_at>d.decided_at AND (g.revoked_at IS NULL OR g.revoked_at>d.decided_at)
          AND (op.revoked_at IS NULL OR op.revoked_at>d.decided_at)
        """;

    private static final String SEALED="""
        SELECT m.*,d.decided_at sealedAt
        FROM promo_month m LEFT JOIN decisions d
          ON m.pcf_web=0 AND d.decision_id=m.decision_id AND d.operation='SEAL' AND d.club_id=m.club_id
          AND d.promoter_id=m.promoter_id AND d.target_id=m.promoter_id AND d.settle_month=m.settle_month
          AND d.amount_cents=0 AND d.tax_cents=0
        WHERE m.promoter_id=?
        """;

    private static final String CLAIMS="""
        SELECT q.request_id requestId,q.club_id clubId,q.kind,q.state,q.settle_month settleMonth,
          q.amount_cents grossCents,q.tax_cents bookedTax,first.decision_id reviewed,paid.decision_id paid,
          paid.decided_at verifiedAt,r.sequenceId rebate
        FROM merchant_promo_request q
        LEFT JOIN sealed m USING(club_id,promoter_id,settle_month)
        LEFT JOIN decisions first ON m.sealedAt IS NOT NULL AND first.operation='REVIEW'
          AND first.club_id=q.club_id AND first.promoter_id=q.promoter_id AND first.target_id=q.request_id
          AND first.settle_month=q.settle_month AND first.amount_cents=q.amount_cents AND first.tax_cents=q.tax_cents
          AND first.actor=q.reviewed_by AND first.actor<>q.applicant_user_id
          AND BINARY LOWER(HEX(first.evidence_digest))=BINARY q.review_ref
        LEFT JOIN decisions paid ON q.state='PAID' AND paid.operation='PAY' AND paid.prior_decision=first.decision_id
          AND paid.club_id=q.club_id AND paid.promoter_id=q.promoter_id AND paid.target_id=q.request_id
          AND paid.settle_month=q.settle_month AND paid.amount_cents=q.amount_cents AND paid.tax_cents=q.tax_cents
          AND paid.actor<>first.actor AND paid.actor<>q.applicant_user_id AND paid.person<>first.person
          AND paid.decided_at>=first.decided_at AND q.kind IN ('BANK_INVOICE','WITHHOLD')
        LEFT JOIN (SELECT club_id,seq sequenceId,idempotency_key,avail_delta_cents FROM club_fee_rebate_ledger
                    WHERE biz_type='PROMO_CONVERSION') r
          ON q.kind='REBATE' AND q.state='CONVERTED' AND first.decision_id IS NOT NULL AND r.club_id=q.rebate_club_id
          AND BINARY r.idempotency_key=BINARY CONCAT('PROMO:',q.request_id) AND r.avail_delta_cents=q.amount_cents
        WHERE q.promoter_id=? AND q.applicant_user_id=?
        """;

    private static String cte(String... entries) {return "WITH "+String.join(", ",entries)+" ";}
    private static final String SCOPE="live AS ("+LIVE+")";
    private static final String EVIDENCE="decisions AS ("+VERIFIED+"), sealed AS ("+SEALED+")";

    private static Long cents(Object number) {
        try{return number==null?null:new BigDecimal(number.toString()).longValueExact();}
        catch(ArithmeticException overflow){throw fail(50300);}
    }

    @GetMapping("/workbench")
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Api<?> workbench(HttpServletRequest request) {
        var result=self(request); long pid=num(result,"pid"); result.remove("pid");
        String month=YearMonth.from(db.jdbcTime().plusHours(8)).toString();
        result.put("month",month);
        result.put("codeEnabled",flag(result,"codeEnabled"));
        var counts=db.one(cte(SCOPE)+"""
            SELECT (SELECT COUNT(*) FROM live) activeSourceClubs,SUM(l.commission_delta_cents) currentEstimateCents
            FROM live JOIN fin_promoter_commission_ledger l USING(club_id)
            WHERE l.promoter_id=? AND l.settle_month=?
            """,pid,pid,month);
        result.put("activeSourceClubs",num(counts,"activeSourceClubs"));
        result.put("currentEstimateCents",cents(counts.get("currentEstimateCents")));
        result.put("estimateState",counts.get("currentEstimateCents")==null?"NO_LEDGER":"LEDGER_ESTIMATE");
        var paid=db.one(cte(EVIDENCE,"claims AS ("+CLAIMS+")")+"""
            SELECT COUNT(*) records,COUNT(paid) verified,
                SUM(IF(paid IS NOT NULL,grossCents-bookedTax,NULL)) net
            FROM claims WHERE state='PAID' AND kind IN ('BANK_INVOICE','WITHHOLD')
            """,pid,pid,pid,session.user());
        long records=num(paid,"records");
        boolean complete=records>0 && records==num(paid,"verified");
        result.put("payoutState",records==0?"NO_PAYOUTS":complete?"VERIFIED":"NOT_VERIFIABLE");
        result.put("verifiedPaidNetCents",complete?cents(paid.get("net")):null);
        return ok(result);
    }

    @GetMapping("/referred-clubs")
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Api<?> referred(HttpServletRequest request,@RequestParam(defaultValue="0") long after,
                           @RequestParam(defaultValue="30") int limit) {
        require(after>=0 && limit>0 && limit<=50,40000);
        long pid=num(self(request),"pid");
        var items=db.list(cte(SCOPE)+"""
            SELECT CAST(t.club_id AS CHAR) sourceClubId,t.club_name name,t.lifetime,t.expiresAt,
              (SELECT MAX(d.decided_at) FROM gov_decision d
               JOIN gov_grant g USING(token_digest) JOIN usr_merchant_intake i ON i.application_id=d.target_id
               JOIN club_tenant c ON c.club_id=t.club_id AND c.owner_user_id=i.user_id
               WHERE d.club_id=t.club_id AND d.operation='OPEN' AND i.state='OPENED'
                 AND g.actor=d.actor AND g.operation='OPEN' AND g.target_id=d.target_id AND g.club_id IS NULL
                 AND g.expires_at>d.decided_at AND (g.revoked_at IS NULL OR g.revoked_at>d.decided_at)) openedAt
            FROM live t WHERE t.club_id>? ORDER BY t.club_id LIMIT ?
            """,pid,after,limit+1);
        boolean more=items.size()>limit;
        if(more)items.removeLast();
        for(var row:items) {
            // Current-month order/cash contribution has no complete original-day proof here.
            row.put("effectiveSalesCents",null); row.put("netCashContributionCents",null);
            row.put("verificationState","NOT_VERIFIABLE");
            row.put("proofRequirement","ORIGINAL_PAYMENT_AND_RECONCILED_DAILY_BILLS");
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("items",items);result.put("hasMore",more);
        result.put("nextAfter",more?items.getLast().get("sourceClubId"):null);
        return ok(result);
    }

    @GetMapping("/referred-clubs/{sourceClubId}/verified-cash")
    @Transactional(isolation=Isolation.REPEATABLE_READ,timeout=8)
    public Api<?> verifiedCash(HttpServletRequest request,@PathVariable long sourceClubId,@RequestParam LocalDate date) {
        require(sourceClubId>0,40000);
        long pid=num(self(request),"pid");
        require(db.find(LIVE+" AND t.club_id=? FOR SHARE",pid,sourceClubId)!=null,40400);
        var projection=cash.read(sourceClubId,pid,date);
        // Hold the live attribution row during verification and reject even a clock
        // boundary that expires it while the financial read is in progress.
        require(db.find(LIVE+" AND t.club_id=? FOR SHARE",pid,sourceClubId)!=null,40400);
        return ok(projection);
    }

    private static int offset(int page,int limit) {
        require(page>=1 && page<=10000 && limit>=1 && limit<=50,40000);
        return (page-1)*limit;
    }
    private static Map<String,Object> paged(List<Map<String,Object>> rows,int page,int limit) {
        boolean next=rows.size()>limit;
        if(next)rows.removeLast();
        return Map.of("items",rows,"page",page,"hasMore",next);
    }

    @GetMapping("/settlement-history")
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Api<?> history(HttpServletRequest request,@RequestParam(defaultValue="1") int statementPage,
                          @RequestParam(defaultValue="1") int requestPage,@RequestParam(defaultValue="30") int limit) {
        int statementOffset=offset(statementPage,limit),requestOffset=offset(requestPage,limit);
        long pid=num(self(request),"pid");
        var statements=db.list(cte(EVIDENCE,SCOPE)+"""
            SELECT CAST(m.decision_id AS CHAR) statementId,CAST(live.club_id AS CHAR) sourceClubId,live.club_name name,
              m.settle_month settleMonth,m.sealedAt,
              IF(m.sealedAt IS NULL,NULL,m.earned_cents) earnedCents,
              IF(m.sealedAt IS NULL,NULL,m.refund_cents) refundCents,
              IF(m.sealedAt IS NULL,NULL,m.penalty_cents) penaltyCents,
              IF(m.sealedAt IS NULL,NULL,m.release_cents) releaseCents,
              IF(m.sealedAt IS NULL,NULL,m.net_cents) netCents,
              IF(m.sealedAt IS NULL,'NOT_VERIFIABLE','SIGNED_SEAL') verificationState
            FROM sealed m LEFT JOIN live USING(club_id)
            ORDER BY m.settle_month DESC,m.club_id LIMIT ? OFFSET ?
            """,pid,pid,pid,limit+1,statementOffset);
        var requests=db.list(cte(EVIDENCE,SCOPE,"claims AS ("+CLAIMS+")")+"""
            SELECT CAST(c.requestId AS CHAR) requestId,CAST(live.club_id AS CHAR) sourceClubId,live.club_name name,
              c.kind,c.state,c.settleMonth,c.grossCents,IF(c.reviewed IS NULL,NULL,c.bookedTax) taxCents,
              IF(c.paid IS NULL,NULL,c.grossCents-c.bookedTax) paidNetCents,c.verifiedAt,
              CASE
                WHEN c.paid IS NOT NULL THEN 'PAY_VERIFIED'
                WHEN c.rebate IS NOT NULL THEN 'REBATE_POSTED'
                WHEN c.state='REVIEWED' AND c.reviewed IS NOT NULL THEN 'REVIEW_VERIFIED'
                WHEN c.state='REJECTED' THEN 'REJECTED'
                WHEN c.state IN ('PENDING_TAX','PENDING_INVOICE') AND c.settleMonth IS NOT NULL THEN 'PENDING'
                ELSE 'NOT_VERIFIABLE' END verificationState
            FROM claims c LEFT JOIN live ON live.club_id=c.clubId
            ORDER BY c.settleMonth DESC,c.requestId DESC LIMIT ? OFFSET ?
            """,pid,pid,pid,pid,session.user(),limit+1,requestOffset);
        // Do not pass browser-reviewed evidence off as SIGNED_SEAL or a live bank transfer.
        for(var entry:statements) {
            if(!"NOT_VERIFIABLE".equals(entry.get("verificationState")))continue;
            var web=db.find("""
                SELECT 'WEB_VERIFIED_SEAL' state,d.decided_at sealedAt,CAST(m.earned_cents AS CHAR) earnedCents,
                    CAST(m.refund_cents AS CHAR) refundCents,CAST(m.penalty_cents AS CHAR) penaltyCents,
                    CAST(m.release_cents AS CHAR) releaseCents,CAST(m.net_cents AS CHAR) netCents
                FROM promo_month m JOIN pcf_verified d ON d.decision_id=m.pcf_web_id AND d.operation='SEAL'
                  AND d.club_id=m.club_id AND d.promoter_id=m.promoter_id AND m.settle_month=d.settle_month
                WHERE m.promoter_id=? AND m.decision_id=?
                """,pid,entry.get("statementId"));
            if(web!=null) {
                for(String key:List.of("sealedAt","verifiedAt"))if(web.get(key) instanceof java.time.LocalDateTime at)
                    web.put(key,at.toInstant(java.time.ZoneOffset.UTC).toString());
                entry.put("webVerification",web);
            }
        }
        for(var entry:requests) {
            if(!"NOT_VERIFIABLE".equals(entry.get("verificationState")))continue;
            var web=db.find("""
                SELECT IF(q.state='PAID','WEB_OFFLINE_SETTLED','WEB_REVIEWED') state,
                    CAST(q.tax_cents AS CHAR) taxCents,
                    IF(q.state='PAID',CAST(q.amount_cents-q.tax_cents AS CHAR),NULL) paidNetCents,z.decided_at verifiedAt
                FROM merchant_promo_request q JOIN pcf_verified v ON v.operation='REVIEW' AND v.target_id=q.request_id
                  AND v.club_id=q.club_id AND v.promoter_id=q.promoter_id AND v.settle_month=q.settle_month
                  AND v.actor=q.reviewed_by AND v.evidence_digest=UNHEX(q.review_ref)
                  AND v.amount_cents=q.amount_cents AND v.tax_cents=q.tax_cents
                LEFT JOIN pcf_verified z ON z.operation='PAY' AND z.prior_decision=v.decision_id AND z.target_id=q.request_id
                WHERE q.request_id=? AND q.promoter_id=? AND q.applicant_user_id=?
                  AND q.kind IN ('BANK_INVOICE','WITHHOLD')
                  AND (q.state='REVIEWED' OR (q.state='PAID' AND z.decision_id IS NOT NULL))
                """,entry.get("requestId"),pid,session.user());
            if(web!=null) {
                for(String key:List.of("sealedAt","verifiedAt"))if(web.get(key) instanceof java.time.LocalDateTime at)
                    web.put(key,at.toInstant(java.time.ZoneOffset.UTC).toString());
                entry.put("webVerification",web);
            }
        }
        return ok(Map.of("statements",paged(statements,statementPage,limit),"requests",paged(requests,requestPage,limit)));
    }
}
