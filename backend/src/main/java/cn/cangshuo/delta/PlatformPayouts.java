package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.YearMonth;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.PlatformMoney.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

/** No bank client: only grounded period reconciliation and recording of separately
 * completed payments. Upload, review and confirmed settlement are distinct events. */
@RestController
@RequestMapping("/platform-api/v1/ops/finance")
class PlatformPayouts {
    private final Db db;
    private final PlatformSession web;
    private final FinanceDocuments documents;
    private final FinanceAudit audit;
    private final PlatformPromotion.Calendar calendar;
    PlatformPayouts(Db db,PlatformSession web,FinanceDocuments documents,FinanceAudit audit,
                    Optional<PlatformPromotion.Calendar> calendar) {
        this.db=db;this.web=web;this.documents=documents;this.audit=audit;
        this.calendar=calendar.orElse(()->YearMonth.from(db.jdbcTime().plusHours(8)));
    }

    // Return fixed-width decimal strings, including a possible negative net.
    private static final String PERIODS="""
        SELECT CAST(l.club_id AS CHAR) clubId,CAST(l.promoter_id AS CHAR) promoterId,l.settle_month period,
          CAST(COUNT(*) AS CHAR) entries,
          CAST(SUM(IF(l.event_type='FEE_SETTLED_EARN',l.commission_delta_cents,0)) AS CHAR) earnedCents,
          CAST(SUM(IF(l.event_type='ONLINE_REFUND_CLAWBACK',-l.commission_delta_cents,0)) AS CHAR) refundCents,
          CAST(SUM(IF(l.event_type='COMPLIANCE_PENALTY_CLAWBACK',-l.commission_delta_cents,0)) AS CHAR) penaltyCents,
          CAST(SUM(IF(l.event_type='PENALTY_RELEASE_ON_REFUND',l.commission_delta_cents,0)) AS CHAR) releaseCents,
          CAST(SUM(l.commission_delta_cents) AS CHAR) netCents
        FROM fin_promoter_commission_ledger l JOIN club_tenant t ON t.club_id=l.club_id
        WHERE t.is_official_demo=0 AND l.settle_month<? AND l.settle_month=(
            SELECT MIN(k.settle_month) FROM fin_promoter_commission_ledger k
            WHERE k.club_id=l.club_id AND k.promoter_id=l.promoter_id AND NOT EXISTS (
                SELECT 1 FROM promo_month m WHERE m.club_id=k.club_id AND m.promoter_id=k.promoter_id
                  AND m.settle_month=k.settle_month))
        """;
    private static final String GROUP=" GROUP BY l.club_id,l.promoter_id,l.settle_month ORDER BY l.settle_month,l.club_id,l.promoter_id";
    record Period(String period,String entries,String earnedCents,String refundCents,String penaltyCents,String releaseCents,String netCents) {}
    record Review(JsonNode approve,String amountCents,String taxCents,String reason,JsonNode checked) {}
    record File(String purpose,FinanceDocuments.Upload image) {
        @Override public String toString(){return "Private document [redacted]";}
    }
    record Payment(String transferRef,String taxRef,String netCents,String reason,JsonNode checked) {
        @Override public String toString(){return "Private settlement [redacted]";}
    }

    private long record(long club,long pid,long target,String op,String period,long gross,long tax,
                        String evidence,String basis,Long prior,String note) {
        long decision=id();
        db.update("""
            INSERT INTO pcf_promotion(decision_id,club_id,promoter_id,actor,actor_revision,target_id,
                operation,settle_month,amount_cents,tax_cents,evidence_digest,basis_digest,prior_decision,reason)
            VALUES(?,?,?,?,?,?,?,?,?,?,UNHEX(?),UNHEX(?),?,?)
            """,decision,club,pid,web.actor(),web.revision(),target,op,period,gross,tax,evidence,basis,prior,note);
        return decision;
    }

    @GetMapping("/periods") @PlatformAccess("A15.read")
    Api<?> periods(@RequestParam(defaultValue="1") int page) {
        return web.read("periods:"+page,()->{
            var result=new LinkedHashMap<>(PlatformFinanceDesk.page(db,page,PERIODS+GROUP,calendar.current().toString()));
            result.put("periodExecutor",PlatformPromotion.periodExecutor(db));
            return result;
        });
    }
    @PostMapping("/periods/{club}/{pid}") @PlatformAccess("A15.write")
    Api<?> seal(@PathVariable long club,@PathVariable long pid,@RequestBody Confirm<Period> input) {
        var period=input.terms();
        return web.confirmedWrite("seal:"+club+":"+pid,period,input.currentPassword(),()->{
            web.requireFinancialCustody();
            FinanceRecusal.promoter(db,club,pid,period.period(),web.actor(),web.revision());
        },()->{
            var owner=PlatformPromotion.webPartner(db,pid);
            PlatformPromotion.noSelf(db,club,pid,owner);
            require(db.find("SELECT 1 FROM promo_open_hold WHERE club_id=? AND promoter_id=? LIMIT 1 FOR SHARE",club,pid)==null,40906);
            db.list("SELECT comm_id FROM fin_promoter_commission_ledger WHERE club_id=? AND promoter_id=? FOR UPDATE",club,pid);
            var row=db.one(PERIODS+" AND l.club_id=? AND l.promoter_id=?"+GROUP,calendar.current().toString(),club,pid);
            require(period.equals(new Period((String)row.get("period"),(String)row.get("entries"),(String)row.get("earnedCents"),
                (String)row.get("refundCents"),(String)row.get("penaltyCents"),(String)row.get("releaseCents"),(String)row.get("netCents"))),40907);
            PlatformPromotion.verifyPeriod(db,audit,club,pid,period.period());
            String basis=sha("seal:"+web.encode(new TreeMap<>(row)));
            long decision=record(club,pid,pid,"SEAL",period.period(),0,0,sha(basis+":verified"),basis,null,"已逐日核对签名渠道账证");
            db.update("""
                INSERT INTO promo_month(club_id,promoter_id,settle_month,decision_id,entries,earned_cents,
                    refund_cents,penalty_cents,release_cents,net_cents,pcf_web) VALUES(?,?,?,?,?,?,?,?,?,?,1)
                """,club,pid,period.period(),decision,period.entries(),period.earnedCents(),period.refundCents(),
                period.penaltyCents(),period.releaseCents(),period.netCents());
            PlatformPromotion.verifyPeriod(db,audit,club,pid,period.period());
            return Map.of("state","PERIOD_CLOSED");
        });
    }

    private record Claim(long club,long pid,long id,String month,String kind,long gross,long tax,String basis,long reviewer) {}
    private Claim claim(long request,boolean reviewed,boolean check,long declaredTax) {
        var row=db.one("""
            SELECT r.club_id,r.promoter_id,r.kind,r.state,r.applicant_user_id,r.reviewed_by,r.settle_month,
                r.amount_cents,r.tax_cents,r.rebate_club_id,r.invoice_club_id,r.invoice_media_id,
                SHA2(f.content,256) invoice,m.decision_id
            FROM merchant_promo_request r JOIN promo_month m USING(club_id,promoter_id,settle_month)
            LEFT JOIN media_file f ON f.media_id=r.invoice_media_id AND f.club_id=r.invoice_club_id
              AND f.owner_user_id=r.applicant_user_id AND f.scope='EVIDENCE' AND f.public_path IS NULL
              AND f.mime_type IN ('image/png','image/jpeg')
            WHERE r.request_id=? FOR UPDATE
            """,request);
        long club=num(row,"club_id"),pid=num(row,"promoter_id"),gross=num(row,"amount_cents");
        String month=(String)row.get("settle_month"),kind=(String)row.get("kind");
        require(reviewed?"REVIEWED".equals(row.get("state")):Set.of("PENDING_TAX","PENDING_INVOICE").contains(row.get("state")),40907);
        long tax=reviewed?num(row,"tax_cents"):declaredTax;
        require(tax>=0 && tax<gross && (tax==0 || "WITHHOLD".equals(kind)),40000);
        row.remove("state");row.remove("tax_cents");
        long reviewer=reviewed?num(row,"reviewed_by"):0;
        row.remove("reviewed_by");
        if(check) {
            var owner=PlatformPromotion.webPartner(db,pid);
            require(num(owner,"user_id")==num(row,"applicant_user_id") && num(owner,"linked_club_id")!=club,40302);
            PlatformPromotion.noSelf(db,club,pid,owner);
            boolean personal="NATURAL_PERSON".equals(owner.get("entity_type"));
            long home=num(owner,"linked_club_id");
            switch(kind) {
                case "WITHHOLD" -> require(personal && home==0 && "PERSONAL_TAX_WITHHOLD".equals(owner.get("settlement_channel"))
                    && owner.get("person").equals(owner.get("tax_hash")),40302);
                case "BANK_INVOICE" -> require(!personal && "BANK_INVOICE".equals(owner.get("settlement_channel"))
                    && row.get("invoice")!=null && (home==0 || home==num(row,"invoice_club_id")),40906);
                case "REBATE" -> require(!personal && home!=0 && home==num(row,"rebate_club_id") && !reviewed,40302);
                default -> throw fail(40907);
            }
            require(PromoterController.balance(db,pid,club)>=0,40906);
            PlatformPromotion.verifyPeriod(db,audit,club,pid,month);
            row.put("contract",owner.get("esign_promoter_contract_id"));
            row.put("taxIdentity",owner.get("tax_hash"));
        }
        return new Claim(club,pid,request,month,kind,gross,tax,
            sha("claim:"+request+":"+tax+":"+web.encode(new TreeMap<>(row))),reviewer);
    }

    @GetMapping("/claims/{request}/invoice") @PlatformAccess("A15.read")
    Api<?> invoice(@PathVariable long request) {
        return web.read("claim-invoice:"+request,()->{
            var row=db.one("""
                SELECT f.mime_type,f.content FROM merchant_promo_request r JOIN media_file f
                  ON f.media_id=r.invoice_media_id AND f.club_id=r.invoice_club_id AND f.owner_user_id=r.applicant_user_id
                WHERE r.request_id=? AND r.kind='BANK_INVOICE' AND f.scope='EVIDENCE' AND f.public_path IS NULL
                  AND f.mime_type IN ('image/png','image/jpeg') AND OCTET_LENGTH(f.content)<=1048576
                """,request);
            var image=FinanceDocuments.normalized((byte[])row.get("content"),(String)row.get("mime_type"));
            return Map.of("file",Base64.getEncoder().encodeToString(image),"digest",FinanceDocuments.hex(image),"mime","image/jpeg");
        });
    }
    @PostMapping("/claims/{request}/review") @PlatformAccess("A15.write")
    Api<?> review(@PathVariable long request,@RequestBody Confirm<Review> input) {
        var v=input.terms();
        require(v.approve()!=null && v.approve().isBoolean(),40000);
        boolean approve=v.approve().booleanValue();
        String note=reason(v.reason());
        require(!approve || v.checked()!=null && v.checked().isBoolean() && v.checked().booleanValue(),40000);
        long tax="0".equals(v.taxCents())?0:identifier(v.taxCents());
        return web.confirmedWrite("claim-review:"+request,v,input.currentPassword(),()->{
            if(approve) {
                web.requireFinancialCustody();
                FinanceRecusal.claim(db,request,web.actor(),web.revision());
            }
        },()->{
            var c=claim(request,false,approve,approve?tax:0);
            require(c.gross()==identifier(v.amountCents()),40907);
            String evidence=sha("op:"+web.actor()+":"+c.basis()+":"+approve);
            record(c.club(),c.pid(),request,approve?"REVIEW":"DENY",c.month(),c.gross(),c.tax(),evidence,c.basis(),null,note);
            if(approve) {
                require(db.update("""
                    UPDATE merchant_promo_request SET state='REVIEWED',reviewed_by=?,review_ref=?,tax_cents=?
                    WHERE request_id=? AND state IN ('PENDING_INVOICE','PENDING_TAX')
                    """,web.actor(),evidence,c.tax(),request)==1,40907);
                PlatformPromotion.verifyPeriod(db,audit,c.club(),c.pid(),c.month());
            } else require(db.update("UPDATE merchant_promo_request SET state='REJECTED' WHERE request_id=?",request)==1,40907);
            return Map.of("state",approve?"REVIEWED":"REJECTED");
        });
    }

    private Map<String,Object> reviewAuthority(long request) {
        return db.one("""
            SELECT d.actor,d.actor_revision FROM pcf_promotion d JOIN merchant_promo_request r
              ON r.club_id=d.club_id AND r.promoter_id=d.promoter_id AND r.request_id=d.target_id
              AND r.reviewed_by=d.actor AND d.evidence_digest=UNHEX(r.review_ref)
            WHERE d.operation='REVIEW' AND d.target_id=? FOR SHARE
            """,request);
    }
    private Map<String,Object> prior(Claim c) {
        return db.one("""
            SELECT d.decision_id,d.actor_revision FROM pcf_verified d JOIN merchant_promo_request r ON r.request_id=d.target_id
            WHERE d.operation='REVIEW' AND d.target_id=? AND d.actor=? AND d.club_id=? AND d.promoter_id=?
              AND d.amount_cents=? AND d.tax_cents=? AND d.settle_month=? AND d.basis_digest=UNHEX(?)
              AND d.evidence_digest=UNHEX(r.review_ref) FOR SHARE
            """,c.id(),c.reviewer(),c.club(),c.pid(),c.gross(),c.tax(),c.month(),c.basis());
    }
    @PostMapping("/claims/{request}/proof") @PlatformAccess("A15.write")
    Api<?> proof(@PathVariable long request,@RequestBody Confirm<File> input) {
        String purpose=input.terms().purpose();
        require(purpose!=null && Set.of("TRANSFER","TAX").contains(purpose),40000);
        var copy=FinanceDocuments.decode(input.terms().image());
        return web.confirmedWrite("claim-proof:"+request+":"+purpose,List.of(copy.intent(),purpose),input.currentPassword(),()->{
            web.requireFinancialCustody();
            var prior=reviewAuthority(request);
            require(web.actor()==num(prior,"actor") && web.revision()==num(prior,"actor_revision"),40302);
            FinanceRecusal.claim(db,request,web.actor(),web.revision());
        },()->{
            var c=claim(request,true,true,0);
            var old=prior(c);
            require(web.actor()==c.reviewer() && web.revision()==num(old,"actor_revision"),40302);
            documents.retain(purpose,c.club(),request,"TRANSFER".equals(purpose)?c.gross()-c.tax():c.tax(),copy);
            return Map.of("state","DOCUMENT_ATTACHED");
        });
    }
    @GetMapping("/claims/{request}/files/{purpose}") @PlatformAccess("A15.read")
    Api<?> file(@PathVariable long request,@PathVariable String purpose) {
        require(Set.of("TRANSFER","TAX").contains(purpose),40000);
        return web.read("claim-copy:"+request+":"+purpose,()->documents.fetch(request,purpose));
    }

    private String checked(Claim c,String purpose,String ref,long amount) {
        var row=db.one("""
            SELECT content,LOWER(HEX(stored_digest)) digest FROM pcf_document WHERE claim_id=? AND purpose=?
              AND club_id=? AND amount_cents=? AND reference_digest=UNHEX(?) AND registered_by=? FOR SHARE
            """,c.id(),purpose,c.club(),amount,ref,c.reviewer());
        String digest=FinanceDocuments.hex((byte[])row.get("content"));
        require(digest.equals(row.get("digest")),40907);
        return digest;
    }
    static String reference(String input) {
        require(input!=null && input.matches("[A-Z0-9]{8,48}"),40000);
        return sha(input);
    }
    @PostMapping("/claims/{request}/settle") @PlatformAccess("A15.approve")
    Api<?> settle(@PathVariable long request,@RequestBody Confirm<Payment> input) {
        var v=input.terms();
        require(v.checked()!=null && v.checked().isBoolean() && v.checked().booleanValue(),40000);
        String note=reason(v.reason()),bank=reference(v.transferRef()),tax=v.taxRef()==null||v.taxRef().isEmpty()?"":reference(v.taxRef());
        long net=identifier(v.netCents());
        return web.confirmedWrite("offline-settlement:"+request,List.of(bank,tax,net,note),input.currentPassword(),()->{
            var author=reviewAuthority(request);
            long maker=num(author,"actor"),revision=num(author,"actor_revision");
            web.requireIndependentReview(maker,revision,"A15.write");
            FinanceRecusal.claim(db,request,maker,revision);
            FinanceRecusal.claim(db,request,web.actor(),web.revision());
        },()->{
            var c=claim(request,true,true,0);
            var earlier=prior(c);
            require(net==c.gross()-c.tax() && (c.tax()==0)==tax.isEmpty(),40907);
            String transfer=checked(c,"TRANSFER",bank,net);
            String withheld=c.tax()==0?"none":checked(c,"TAX",tax,c.tax());
            String evidence=sha("offline:"+c.basis()+":"+bank+":"+transfer+":"+tax+":"+withheld);
            record(c.club(),c.pid(),request,"PAY",c.month(),c.gross(),c.tax(),evidence,c.basis(),
                num(earlier,"decision_id"),note);
            require(db.update("""
                UPDATE merchant_promo_request SET state='PAID' WHERE request_id=? AND state='REVIEWED'
                """,request)==1,40907);
            PlatformPromotion.verifyPeriod(db,audit,c.club(),c.pid(),c.month());
            return Map.of("state","OFFLINE_SETTLED");
        });
    }
}
