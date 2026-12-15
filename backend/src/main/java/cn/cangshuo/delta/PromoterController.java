package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
class PromoterController implements AccountClosureCheck {
    private final Db db;
    private final Session s;
    private final Writes writes;
    private final FinanceAudit audit;
    PromoterController(Db db,Session s,Writes writes,FinanceAudit audit) {
        this.db=db; this.s=s; this.writes=writes; this.audit=audit;
    }

    public boolean blocked(long userId) {
        return db.find("""
            SELECT 1 FROM merchant_promo_request r JOIN plat_promoter p USING(promoter_id)
            WHERE p.user_id=? AND r.state IN ('PENDING_TAX','PENDING_INVOICE','REVIEWED') LIMIT 1
            """,userId)!=null;
    }

    private static final String PLAN="""
        SELECT p.promoter_id promoterId,p.promo_code_display code,p.pcf_code_live codeEnabled,p.linked_club_id linkedClubId,
            p.entity_type entityType,p.promoter_status status,l.level_name levelName,
            COALESCE(p.custom_is_lifetime,l.is_lifetime_default) lifetime,
            COALESCE(p.custom_share_of_fee_bps,l.share_of_platform_fee_bps) shareBps
        FROM plat_promoter p JOIN plat_promoter_level l USING(level_id)
        WHERE p.user_id=? AND p.promoter_status='ACTIVE'
        """;

    @GetMapping("/api/v1/promoter/dashboard") @Access(MEMBER)
    Api<?> dashboard(){return overview(false);}
    @GetMapping("/merchant-api/v1/promoter/dashboard") @Access(value=MERCHANT,permission="promo.manage")
    Api<?> merchantDashboard(){return overview(true);}
    private Api<?> overview(boolean merchant){
        var result=db.one(PLAN,s.user());
        long pid=num(result,"promoterId");
        require(num(result,"linkedClubId") == (merchant ? s.club() : 0L),40302);
        // Only own referral totals. Never expose another tenant's customers, orders or merchant number.
        result.put("clubs",db.list("""
            SELECT t.club_id sourceClubId,t.club_name name,t.promoter_bind_is_lifetime lifetime,
                t.promoter_bind_expire_at expiresAt,COALESCE(b.net,0) earnedCents,COALESCE(b.monthly,0) monthCents,
                COALESCE(b.held,0) heldCents,COALESCE(b.paid,0) settledCents,COALESCE(b.frozen,0) frozenCents,
                COALESCE(b.recovery,0) recoveryCents,IF(t.club_status='ACTIVE',COALESCE(b.payable,0),0) payableCents
            FROM club_tenant t LEFT JOIN promo_balance b USING(club_id,promoter_id)
            WHERE t.promoter_id=? ORDER BY t.club_id
            """,pid));
        result.put("statements",db.list("""
            SELECT m.club_id sourceClubId,t.club_name name,m.settle_month settleMonth,m.earned_cents earnedCents,
                m.refund_cents refundCents,m.penalty_cents penaltyCents,m.release_cents releaseCents,m.net_cents netCents
            FROM promo_month m JOIN club_tenant t USING(club_id,promoter_id)
            WHERE m.promoter_id=? ORDER BY m.settle_month DESC,m.club_id LIMIT 100
            """,pid));
        result.put("requests",db.list("""
            SELECT request_id requestId,club_id sourceClubId,kind,state,amount_cents amountCents,tax_cents taxCents,
                settle_month settleMonth,created_at createdAt
            FROM merchant_promo_request WHERE promoter_id=? ORDER BY created_at DESC LIMIT 100
            """,pid));
        return ok(result);
    }

    record Code(@NotBlank @Size(max=32) String code){}
    @PostMapping("/merchant-api/v1/promoter/apply") @Access(value=MERCHANT,permission="promo.manage",write=true)
    Api<?> apply(@Valid @RequestBody Code v){
        return writes.run(v,()->{
            String code=new IdentityController.Invite(v.code()).code();
            long pid=id();
            require(db.update("""
                INSERT INTO plat_promoter(promoter_id,user_id,linked_club_id,entity_type,entity_name,tax_id_or_idcard_hash,
                    level_id,promo_code_display,promo_code_norm,promoter_status)
                SELECT ?,t.owner_user_id,t.club_id,'ENTERPRISE',t.company_name,SHA2(UPPER(TRIM(t.unified_credit_code)),256),
                    l.level_id,?,?,'PENDING_AUDIT' FROM club_tenant t JOIN plat_promoter_level l ON l.status=1
                    JOIN usr_account u ON u.user_id=t.owner_user_id
                WHERE t.owner_user_id=? AND t.club_id=? AND t.is_official_demo=0 AND u.age_status='ADULT_VERIFIED'
                    AND t.unified_credit_code<>'' AND t.club_status='ACTIVE'
                ORDER BY l.min_active_clubs,l.sort_order,l.level_id LIMIT 1
                """,pid,code,code,s.user(),s.club())==1,40302);
            return Map.of("promoterId",pid,"status","PENDING_AUDIT");
        });
    }

    @PostMapping("/merchant-api/v1/promoter/bind") @Access(value=MERCHANT,permission="promo.manage",write=true)
    Api<?> bind(@Valid @RequestBody Code v){
        return writes.run(v,()->{
            String code=new IdentityController.Invite(v.code()).code();
            var p=db.one("""
                SELECT p.promoter_id,COALESCE(p.custom_is_lifetime,l.is_lifetime_default) lifetime,
                    l.duration_months_default months,
                    (t.owner_user_id=p.user_id OR t.club_id=p.linked_club_id OR
                      (a.id_card_hash<>'' AND a.id_card_hash IN (p.tax_id_or_idcard_hash,u.id_card_hash)) OR
                      (t.unified_credit_code<>'' AND SHA2(UPPER(TRIM(t.unified_credit_code)),256)=p.tax_id_or_idcard_hash) OR
                      (p.entity_name<>'' AND p.entity_name IN (t.company_name,t.legal_person_name)) OR
                      EXISTS(SELECT 1 FROM gov_decision d JOIN gov_proof k ON k.application_id=d.target_id
                        WHERE d.club_id=t.club_id AND d.operation='OPEN' AND k.stage='LICENSE' AND
                          (k.person_digest IN (UNHEX(u.id_card_hash),UNHEX(p.tax_id_or_idcard_hash)) OR
                           k.principal_digest IN (UNHEX(u.id_card_hash),UNHEX(p.tax_id_or_idcard_hash)))) OR
                      EXISTS(SELECT 1 FROM club_staff st JOIN usr_account v USING(user_id)
                        WHERE st.club_id=t.club_id AND st.is_super_manager=1 AND st.staff_status='ACTIVE' AND
                          (st.user_id=p.user_id OR (v.id_card_hash<>'' AND v.id_card_hash IN (u.id_card_hash,p.tax_id_or_idcard_hash))))) selfMatch
                FROM club_tenant t JOIN usr_account a ON a.user_id=t.owner_user_id
                JOIN plat_promoter p ON p.promo_code_norm=? AND p.pcf_code_live=1 JOIN usr_account u ON u.user_id=p.user_id
                JOIN plat_promoter_level l ON l.level_id=p.level_id
                WHERE t.club_id=? AND t.owner_user_id=? AND t.is_official_demo=0 AND p.promoter_status='ACTIVE'
                    AND u.account_status='ACTIVE' AND l.status=1 FOR UPDATE
                """,code,s.club(),s.user());
            require(!flag(p,"selfMatch"),40904);
            boolean lifetime=flag(p,"lifetime");
            require(db.update("""
                UPDATE club_tenant SET promoter_id=?,promoter_invite_code=?,promoter_bind_is_lifetime=?,
                    promoter_bind_expire_at=IF(?,NULL,UTC_TIMESTAMP(3)+INTERVAL ? MONTH)
                WHERE club_id=? AND promoter_id=0
                AND NOT EXISTS(SELECT 1 FROM trd_order o WHERE o.club_id=? AND o.paid_at IS NOT NULL)
                """,p.get("promoter_id"),code,lifetime,lifetime,p.get("months"),s.club(),s.club())==1,40907);
            return Map.of("lifetime",lifetime);
        });
    }

    record Claim(@Positive long sourceClubId,@Positive long amountCents,boolean acknowledged,@Positive Long invoiceMediaId){}
    @PostMapping("/merchant-api/v1/promoter/convert-to-rebate") @Access(value=MERCHANT,permission="promo.manage",write=true)
    Api<?> rebate(@Valid @RequestBody Claim v){return claim(v,true,true);}
    @PostMapping("/merchant-api/v1/promoter/surplus-cashout") @Access(value=MERCHANT,permission="promo.manage",write=true)
    Api<?> invoice(@Valid @RequestBody Claim v){return claim(v,false,true);}
    @PostMapping("/api/v1/promoter/settlements") @Access(value=MEMBER,write=true)
    Api<?> bank(@Valid @RequestBody Claim v){return claim(v,false,false);}

    private Api<?> claim(Claim v,boolean rebate,boolean merchant){
        return writes.run(v,()->{
            require(v.acknowledged(),40000);
            var p=db.one(PLAN+" FOR UPDATE",s.user());
            long pid=num(p,"promoterId");
            require(merchant?num(p,"linkedClubId")==s.club():num(p,"linkedClubId")==0,40302);
            boolean personal="NATURAL_PERSON".equals(p.get("entityType"));
            require(!personal || !merchant,40302);
            boolean invoice=!personal && !rebate;
            require(invoice==(v.invoiceMediaId()!=null),40000);
            if(invoice)db.one("""
                SELECT 1 FROM media_file WHERE club_id=? AND media_id=? AND owner_user_id=?
                  AND scope='EVIDENCE' AND mime_type LIKE 'image/%' AND public_path IS NULL AND content IS NOT NULL FOR UPDATE
                """,s.club(),v.invoiceMediaId(),s.user());
            require(balance(db,pid,v.sourceClubId())>=v.amountCents(),40906);
            long rid=id();
            String state=invoice?"PENDING_INVOICE":"PENDING_TAX";
            String kind=rebate?"REBATE":personal?"WITHHOLD":"BANK_INVOICE";
            String month=(String)db.one("""
                SELECT MAX(settle_month) period_month FROM promo_month WHERE club_id=? AND promoter_id=?
                """,v.sourceClubId(),pid).get("period_month");
            require(month!=null,40906);
            db.update("""
                INSERT INTO merchant_promo_request(request_id,club_id,promoter_id,rebate_club_id,applicant_user_id,
                    kind,amount_cents,state,invoice_club_id,invoice_media_id,settle_month) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                """,rid,v.sourceClubId(),pid,rebate?s.club():null,s.user(),kind,
                v.amountCents(),state,invoice?s.club():null,v.invoiceMediaId(),month);
            return Map.of("requestId",rid,"state",state);
        });
    }
    // Caller holds the promoter row. Claims reserve closed-period entitlements, never an unsealed estimate.
    static long balance(Db db,long pid,long source){
        db.one("SELECT 1 FROM club_tenant WHERE club_id=? AND promoter_id=? AND club_status='ACTIVE' FOR UPDATE",source,pid);
        require(db.find("SELECT 1 FROM promo_open_hold WHERE club_id=? AND promoter_id=? LIMIT 1",source,pid)==null,40906);
        long earned=0,paid=0;
        for(var line:db.list("""
            SELECT commission_delta_cents,payout_status FROM fin_promoter_commission_ledger
            WHERE club_id=? AND promoter_id=? FOR UPDATE
            """,source,pid)){
            require(!"FROZEN_VIOLATION".equals(line.get("payout_status")),40906);
            earned=Math.addExact(earned,num(line,"commission_delta_cents"));
            if(Set.of("PAID","CREDITED_TO_REBATE").contains(line.get("payout_status")))
                paid=Math.addExact(paid,num(line,"commission_delta_cents"));
        }
        long sealed=db.number("""
            SELECT COALESCE(SUM(net_cents),0) FROM promo_month WHERE club_id=? AND promoter_id=?
            """,source,pid);
        return Math.subtractExact(eligible(earned,sealed,paid),db.number("""
            SELECT COALESCE(SUM(amount_cents),0) FROM merchant_promo_request
            WHERE club_id=? AND promoter_id=? AND state<>'REJECTED'
            """,source,pid));
    }

    static long eligible(long earned,long sealed,long paid) {
        return Math.subtractExact(Math.min(earned,sealed),paid);
    }

    // A merchant can never set REVIEWED. Only a platform tax review with independent evidence
    // unlocks the last step; no public mark-paid or review shortcut exists.
    @PostMapping("/merchant-api/v1/promoter/requests/{id}/post-rebate")
    @Access(value=MERCHANT,permission="promo.manage",write=true)
    Api<?> post(@PathVariable long id){
        return writes.run(id,()->{
            var p=db.one(PLAN+" FOR UPDATE",s.user());
            require(num(p,"linkedClubId")==s.club(),40302);
            var r=db.one("""
                SELECT * FROM merchant_promo_request WHERE request_id=? AND promoter_id=? AND rebate_club_id=?
                  AND kind='REBATE' AND state='REVIEWED' AND settle_month IS NOT NULL
                  AND reviewed_by<>applicant_user_id AND review_ref<>'' FOR UPDATE
                """,id,p.get("promoterId"),s.club());
            long pid=num(p,"promoterId"),source=num(r,"club_id");
            require(balance(db,pid,source)>=0,40906);
            var online=db.find("""
                SELECT m.roles_json FROM pcf_verified d JOIN plat_web_admin m ON m.actor=d.actor
                WHERE d.operation='REVIEW' AND d.target_id=? AND d.actor=? AND d.evidence_digest=UNHEX(?)
                  AND d.club_id=? AND d.promoter_id=? AND d.amount_cents=? AND d.tax_cents=0
                  AND d.settle_month=? AND m.revision=d.actor_revision AND m.enabled=1
                  AND (JSON_CONTAINS(m.roles_json,JSON_QUOTE('SUPER_ADMIN'))
                    OR JSON_CONTAINS(m.roles_json,JSON_QUOTE('FINANCE_MAKER'))
                    OR JSON_CONTAINS(m.roles_json,JSON_QUOTE('PARTNER_MAKER'))) FOR SHARE
                """,id,r.get("reviewed_by"),r.get("review_ref"),source,pid,r.get("amount_cents"),r.get("settle_month"));
            if(online!=null) {
                var party=PlatformPromotion.webPartner(db,pid);
                require(num(party,"linked_club_id")==s.club() && num(party,"user_id")==s.user(),40302);
                PlatformPromotion.noSelf(db,source,pid,party);
            } else {
                require(db.find("""
                SELECT 1 FROM promo_decision d JOIN promo_grant g USING(token_digest) JOIN gov_operator a ON a.actor=d.actor
                WHERE d.club_id=? AND d.promoter_id=? AND d.target_id=? AND d.operation='REVIEW'
                  AND d.actor=? AND d.amount_cents=? AND d.evidence_digest=UNHEX(?)
                  AND g.revoked_at IS NULL AND a.revoked_at IS NULL FOR SHARE
                """,source,pid,id,r.get("reviewed_by"),r.get("amount_cents"),r.get("review_ref"))!=null,40906);
                PlatformPromotion.recheckRebate(db,source,pid,s.club(),s.user(),num(r,"reviewed_by"));
            }
            PlatformPromotion.verifyPeriod(db,audit,source,pid,(String)r.get("settle_month"));
            var account=db.one("SELECT * FROM club_fee_rebate_account WHERE club_id=? FOR UPDATE",s.club());
            long amount=num(r,"amount_cents"),before=num(account,"available_rebate_cents");
            long held=num(account,"reserved_rebate_cents"),after=Math.addExact(before,amount);
            db.update("""
                INSERT INTO club_fee_rebate_ledger(club_id,seq,ledger_id,biz_type,idempotency_key,
                    avail_delta_cents,avail_before_cents,avail_after_cents,reserved_delta_cents,reserved_before_cents,reserved_after_cents)
                VALUES(?,?,?,'PROMO_CONVERSION',?,?,?,?,0,?,?)
                """,s.club(),num(account,"version")+1,id(),"PROMO:"+id,amount,before,after,held,held);
            db.update("""
                UPDATE club_fee_rebate_account SET available_rebate_cents=?,total_rebate_credited_cents=total_rebate_credited_cents+?,
                version=version+1 WHERE club_id=?
                """,after,amount,s.club());
            require(db.update("""
                UPDATE merchant_promo_request SET state='CONVERTED' WHERE request_id=? AND rebate_club_id=? AND state='REVIEWED'
                """,id,s.club())==1,40907);
            return Map.of("requestId",id,"state","CONVERTED");
        });
    }
}
