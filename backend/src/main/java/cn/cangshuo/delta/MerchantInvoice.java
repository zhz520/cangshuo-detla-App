package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

@RestController @Profile("local & !prod")
@RequestMapping("/merchant-api/v1/invoices")
class MerchantInvoice {
    private final Db db;
    private final InvoiceApplications applications;
    MerchantInvoice(Db db,InvoiceApplications applications) {
        this.db=db;this.applications=applications;
    }
    @GetMapping @Access(value=MERCHANT,permission="finance.read")
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> list(@RequestParam(defaultValue="1") int page) {
        require(db.isolated(true),50300);
        return applications.list(page);
    }
    @PostMapping @Access(value=MERCHANT,permission="finance.read",write=true)
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> apply(@RequestBody JsonNode body) {
        require(db.isolated(true),50300);
        return applications.apply(body);
    }
}

@Service
class InvoiceApplications {
    private final Db db;
    private final Session s;
    private final Writes writes;
    private final InvoiceBasis invoices;
    InvoiceApplications(Db db,Session s,Writes writes,InvoiceBasis invoices) {
        this.db=db;this.s=s;this.writes=writes;this.invoices=invoices;
    }
    Api<?> list(int page) {
        return ok(PlatformFinanceDesk.page(db,page,InvoiceBasis.QUEUE+
            " WHERE i.club_id=? ORDER BY i.submitted_at DESC,i.request_id",s.club()));
    }
    Api<?> apply(JsonNode body) {
        require(body.isObject() && body.size()==1 && body.path("period").isTextual(),40000);
        var period=body.get("period").textValue();
        return writes.run(()->{
            require(db.find("""
                SELECT 1 FROM club_tenant t JOIN club_staff f USING(club_id)
                JOIN club_staff_role_rel g USING(club_id,staff_id) JOIN club_role r USING(club_id,role_id)
                WHERE t.club_id=? AND t.owner_user_id=? AND f.user_id=t.owner_user_id AND f.staff_id=?
                  AND t.club_status='ACTIVE' AND t.is_official_demo=0 AND f.staff_status='ACTIVE'
                  AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('finance.read')) FOR UPDATE
                """,s.club(),s.user(),s.staff())!=null,40302);
            return s.club();
        },body,()->{
            var basis=invoices.quote(s.club(),s.user(),period);
            invoices.unaccepted(s.club(),period);
            // A changed digest cannot open another request while the original is still pending.
            var existing=db.list(InvoiceBasis.QUEUE+" WHERE i.club_id=? AND i.period=? FOR UPDATE",s.club(),period);
            require(existing.stream().allMatch(row->"REJECTED".equals(row.get("state"))),40907);
            require(db.find("""
                SELECT 1 FROM ops_invoice_request WHERE club_id=? AND period=? AND basis_digest=UNHEX(?) FOR UPDATE
                """,s.club(),period,basis.digest())==null,40907);
            long request=id();
            db.update("""
                INSERT INTO ops_invoice_request(request_id,club_id,submitted_by,period,gross_cents,discount_cents,
                    amount_cents,basis_digest) VALUES(?,?,?,?,?,?,?,UNHEX(?))
                """,request,s.club(),s.user(),period,basis.gross(),basis.discount(),basis.amount(),basis.digest());
            return Map.of("requestId",Long.toString(request),"period",period,"amountCents",Long.toString(basis.amount()),
                "discountCents",Long.toString(basis.discount()),"state","PENDING");
        });
    }
}

// Each split belongs to its UTC+8 completion month once. Subsequent returns reduce
// that same basis. Approval merely clears the application for external tax work.
@Service
class InvoiceBasis {
    static final String QUEUE="""
        SELECT CAST(i.request_id AS CHAR) requestId,CAST(i.club_id AS CHAR) clubId,i.period,
          CAST(i.gross_cents AS CHAR) grossCents,CAST(i.discount_cents AS CHAR) discountCents,
          CAST(i.amount_cents AS CHAR) amountCents,i.submitted_at submittedAt,
          CASE WHEN EXISTS(SELECT 1 FROM pcf_document d
                 WHERE d.invoice_id=i.request_id AND d.club_id=i.club_id AND d.purpose='INVOICE')
            THEN 'OFFLINE_DOCUMENT_REGISTERED'
            WHEN EXISTS(SELECT 1 FROM pcf_invoice_review w WHERE w.request_id=i.request_id AND w.outcome='APPROVED')
            THEN 'AWAITING_TAX_PROVIDER'
            WHEN EXISTS(SELECT 1 FROM pcf_invoice_review w WHERE w.request_id=i.request_id AND w.outcome='REJECTED')
            THEN 'REJECTED'
            WHEN EXISTS(SELECT 1 FROM ops_proposal p JOIN ops_review r USING(proposal_id)
                 WHERE p.scope='INVOICE' AND p.target_id=i.request_id AND r.decision='APPROVED')
            THEN 'AWAITING_TAX_PROVIDER'
            WHEN EXISTS(SELECT 1 FROM ops_proposal p LEFT JOIN ops_review r USING(proposal_id)
                 WHERE p.scope='INVOICE' AND p.target_id=i.request_id AND r.proposal_id IS NULL
                   AND p.created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR) THEN 'PENDING_FINAL'
            WHEN EXISTS(SELECT 1 FROM ops_proposal p JOIN ops_review r USING(proposal_id)
                 WHERE p.scope='INVOICE' AND p.target_id=i.request_id AND r.decision='REJECTED')
            THEN 'REJECTED' ELSE 'PENDING' END state
        FROM ops_invoice_request i
        """;
    private final Db db;
    private final FinanceAudit audit;
    interface Today {LocalDate date();}
    private final Today today;
    InvoiceBasis(Db db,FinanceAudit audit,Optional<Today> today){
        this.db=db;this.audit=audit;this.today=today.orElse(()->LocalDate.now(ZoneId.of("Asia/Shanghai")));
    }
    record Basis(long gross,long discount,long amount,String digest) {}
    void unaccepted(long club,String period) {
        require(db.find("""
            SELECT 1 FROM pcf_invoice_review WHERE club_id=? AND accepted_period=? FOR UPDATE
            """,club,period)==null,40907);
        require(db.find("""
            SELECT 1 FROM ops_invoice_request i JOIN ops_proposal p ON p.scope='INVOICE' AND p.target_id=i.request_id
            JOIN ops_review r ON r.proposal_id=p.proposal_id AND r.decision='APPROVED'
            WHERE i.club_id=? AND i.period=? FOR UPDATE
            """,club,period)==null,40907);
    }
    Basis quote(long club,long owner,String period) {
        require(period!=null && period.matches("20[0-9]{2}-(0[1-9]|1[0-2])"),40000);
        var month=YearMonth.parse(period);
        require(month.isBefore(YearMonth.from(today.date())),40000);
        var start=month.atDay(1).atStartOfDay().minusHours(8);
        var end=month.plusMonths(1).atDay(1).atStartOfDay().minusHours(8);
        var subject=db.find("""
            SELECT SHA2(company_name,256) company,SHA2(unified_credit_code,256) credit FROM club_tenant t
            WHERE club_id=? AND owner_user_id=? AND is_official_demo=0 AND club_status='ACTIVE'
              AND NOT EXISTS(SELECT 1 FROM gov_close_request WHERE club_id=t.club_id) FOR UPDATE
            """,club,owner);
        require(subject!=null,40906);
        var splits=db.list("""
            SELECT p.order_id,p.actual_split_cents,p.returned_split_cents,p.rebate_offset_cents,p.returned_rebate_cents,
              p.ps_status,DATE(o.paid_at+INTERVAL 8 HOUR) paidDay,
              EXISTS(SELECT 1 FROM wx_settlement_proof z WHERE z.club_id=p.club_id AND z.order_id=p.order_id
                AND z.kind IN ('SPLIT_AND_UNFREEZE','UNFREEZE') AND z.amount_cents=p.actual_split_cents
                AND z.outcome='SUCCESS') verified
            FROM trd_wechat_profit_sharing p JOIN trd_order o USING(club_id,order_id)
            WHERE p.club_id=? AND p.split_completed_at>=? AND p.split_completed_at<? ORDER BY p.order_id FOR SHARE
            """,club,start,end);
        require(!splits.isEmpty(),40906);
        long cash=0,discount=0;
        String hash=sha("invoice:v1:"+club+":"+owner+":"+period+":"+new TreeMap<>(subject));
        var days=new TreeSet<LocalDate>();
        for(var s:splits) {
            require("SUCCESS".equals(s.get("ps_status")) && flag(s,"verified") && s.get("paidDay")!=null,40906);
            days.add(LocalDate.parse(s.get("paidDay").toString()));
            long paid=num(s,"actual_split_cents")-num(s,"returned_split_cents");
            long offset=num(s,"rebate_offset_cents")-num(s,"returned_rebate_cents");
            require(paid>=0 && offset>=0,40906);
            cash=Math.addExact(cash,paid);
            discount=Math.addExact(discount,offset);
            hash=sha(hash+":"+new TreeMap<>(s));
        }
        require(cash>0,40906);
        var proofs=db.list("""
            SELECT z.action_id,LOWER(HEX(z.signature_digest)) digest,DATE(z.observed_at+INTERVAL 8 HOUR) observedDay
            FROM wx_settlement_proof z JOIN trd_wechat_profit_sharing p USING(club_id,order_id)
            WHERE p.club_id=? AND p.split_completed_at>=? AND p.split_completed_at<? AND z.outcome='SUCCESS'
            ORDER BY z.action_id
            """,club,start,end);
        for(var z:proofs) {
            days.add(LocalDate.parse(z.get("observedDay").toString()));
            hash=sha(hash+":"+z.get("digest"));
        }
        for(var day:days) {
            require(day.isBefore(today.date()),40906);
            var report=audit.inspect(club,day);
            require("PASS".equals(report.result()) && report.checks().size()==9 && report.pendingActions()==0,40906);
        }
        return new Basis(Math.addExact(cash,discount),discount,cash,hash);
    }
}
