package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import java.time.*;
import java.util.*;
import java.util.function.LongConsumer;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.*;

// Direct, lab-only, separately issued operator scopes. No app JWT or mark-paid path.
// A second issuer attests the document, tax, risk or receipt bound to the reviewed snapshot.
@RestController @GovernanceLab
class PlatformPromotion {
    static final String ATTRIBUTE="delta.promoter.permit";
    static final String BASE="/platform-api/v1/promotions/";
    private static final Set<String> HEADERS=Set.of("host","authorization","x-client-type","idempotency-key",
        "x-promotion-proof","user-agent","accept","accept-encoding","accept-language","cache-control","pragma",
        "connection","content-length","http2-settings","upgrade");
    private static final String HEX="(?!0{64})[a-f0-9]{64}";
    private final Db db;
    private final GovernanceKeys keys;
    private final FinanceAudit audit;
    private final Calendar calendar;
    interface Calendar {YearMonth current();}
    PlatformPromotion(Db db,GovernanceKeys keys,FinanceAudit audit,Optional<Calendar> calendar) {
        this.db=db; this.keys=keys; this.audit=audit;
        this.calendar=calendar.orElse(()->YearMonth.from(db.jdbcTime().plusHours(8)));
    }

    record Permit(String subject,String token,Instant expires,String op,long target,long club,long pid,
                  String month,long amount,long tax,String snapshot,String idem,String evidence,String proof) {}
    private record Actor(long id,String person) {}
    private record Plan(String hash,Long prior,Map<String,Object> summary,LongConsumer apply) {}

    Permit authenticate(HttpServletRequest r) {return parse(r,false);}
    Permit parse(HttpServletRequest r,boolean console) {
        for(String h:Collections.list(r.getHeaderNames()))require(HEADERS.contains(h.toLowerCase(Locale.ROOT))
            || console && "X-Operator-Proof".equalsIgnoreCase(h),40302);
        require("PLATFORM_WEB".equals(one(r,"X-Client-Type",40302)),40302);
        boolean write="POST".equals(r.getMethod());
        require((write || "GET".equals(r.getMethod())) && r.getQueryString()==null && r.getContentLengthLong()<=0,40000);
        String key=write?one(r,"Idempotency-Key",40002):null;
        require(write?key.matches("[A-Za-z0-9_.:-]{1,128}"):r.getHeader("Idempotency-Key")==null,40002);
        String auth=one(r,"Authorization",40100);
        require(auth.startsWith("Bearer "),40100);
        String raw=console?one(r,"X-Operator-Proof",40100):auth.substring(7);
        var claims=keys.verified(raw,"operator");
        String uri=PlatformSignedControl.route(claims,r,key,console);
        String op=field(claims,"operation","CERTIFY|DECLINE|FREEZE|PENALTY|RELEASE|SEAL|REVIEW|DENY|DENY_LEGACY|PAY");
        String target=field(claims,"target","[1-9][0-9]{0,18}");
        String pid=field(claims,"promoter","[1-9][0-9]{0,18}");
        String club=field(claims,"club","0|[1-9][0-9]{0,18}");
        String month=field(claims,"month","20[0-9]{2}-(0[1-9]|1[0-2])");
        String amount=field(claims,"amount","0|[1-9][0-9]{0,18}"),tax=field(claims,"tax","0|[1-9][0-9]{0,18}");
        String snapshot=field(claims,"snapshot",write?HEX:"PREVIEW");
        require((BASE+target+"/"+op.toLowerCase(Locale.ROOT)).equals(uri),40302);
        String proof=null,evidence=null;
        Instant expires=claims.getExpirationTime().toInstant();
        if(write) {
            String jwt=one(r,"X-Promotion-Proof",40100);
            var signed=keys.verified(jwt,"signature");
            require(pid.equals(signed.getSubject()) && ("PROMOTER_"+op).equals(signed.getClaim("purpose"))
                && target.equals(signed.getClaim("target")) && club.equals(signed.getClaim("club"))
                && month.equals(signed.getClaim("month")) && amount.equals(signed.getClaim("amount"))
                && tax.equals(signed.getClaim("tax")) && snapshot.equals(signed.getClaim("snapshot")),40302);
            require("SUCCESS".equals(signed.getClaim("result")),40302);
            if("PAY".equals(op))require("CNY".equals(signed.getClaim("currency"))
                && Long.toString(Math.subtractExact(Long.parseLong(amount),Long.parseLong(tax)))
                    .equals(signed.getClaim("paidCents")),40302);
            evidence=field(signed,"evidence",HEX);
            proof=sha(jwt);
            if(signed.getExpirationTime().toInstant().isBefore(expires))expires=signed.getExpirationTime().toInstant();
        }
        return new Permit(sha(field(claims,"sub","[A-Za-z0-9_-]{16,96}")),sha(raw),expires,op,
            Long.parseLong(target),Long.parseLong(club),Long.parseLong(pid),month,Long.parseLong(amount),
            Long.parseLong(tax),snapshot,write?sha(key):null,evidence,proof);
    }

    void checkActor(HttpServletRequest r,Permit p,PlatformSession web) {
        keys.direct(r);
        require(db.find("SELECT actor FROM promo_grant WHERE token_digest=UNHEX(?) FOR UPDATE",p.token())!=null,40302);
        var a=authority(p);
        require(a.id()==web.actor() && a.person().equals(web.person()) && sha(web.key()).equals(p.idem()),40302);
    }
    private Actor authority(Permit p) {
        var grant=db.find("""
            SELECT actor FROM promo_grant g JOIN gov_operator a USING(actor)
            WHERE g.token_digest=UNHEX(?) AND a.subject_digest=UNHEX(?) AND g.target_id=? AND g.operation=?
              AND COALESCE(g.club_id,0)=? AND g.promoter_id=? AND g.revoked_at IS NULL
              AND g.expires_at>UTC_TIMESTAMP(3) FOR SHARE
            """,p.token(),p.subject(),p.target(),p.op(),p.club(),p.pid());
        require(grant!=null && p.expires().isAfter(Instant.now()),40302);
        return operator(db,num(grant,"actor"));
    }

    private static Actor operator(Db db,long id) {
        var actor=db.find("""
            SELECT LOWER(HEX(a.person_digest)) person FROM gov_operator a JOIN usr_account u ON u.user_id=a.actor
            WHERE a.actor=? AND a.revoked_at IS NULL AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
              AND a.person_digest=UNHEX(u.id_card_hash) AND NOT EXISTS(
                SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=a.actor FOR SHARE) FOR SHARE
            """,id);
        require(actor!=null,40302);
        return new Actor(id,actor.get("person").toString());
    }

    private static void independent(Db db,Actor a,long club,Map<String,Object> owner) {
        long home=num(owner,"linked_club_id");
        require(a.id()!=num(owner,"user_id") && !a.person().equals(owner.get("person"))
            && !a.person().equals(owner.get("tax_hash")),40302);
        require(db.find("""
            SELECT 1 FROM club_tenant t WHERE t.club_id IN (?,?) AND (
              EXISTS(SELECT 1 FROM usr_account u WHERE u.user_id=t.owner_user_id AND (u.user_id=? OR u.id_card_hash=?))
              OR EXISTS(SELECT 1 FROM club_staff s JOIN usr_account u USING(user_id)
                  WHERE s.club_id=t.club_id AND (u.user_id=? OR u.id_card_hash=?))
              OR EXISTS(SELECT 1 FROM club_member_binding m JOIN usr_account u USING(user_id)
                  WHERE m.club_id=t.club_id AND (u.user_id=? OR u.id_card_hash=?))
              OR EXISTS(SELECT 1 FROM club_player_profile f JOIN usr_account u USING(user_id)
                  WHERE f.club_id=t.club_id AND (u.user_id=? OR u.id_card_hash=?))
              OR EXISTS(SELECT 1 FROM gov_decision d JOIN gov_proof k ON k.application_id=d.target_id
                  WHERE d.club_id=t.club_id AND d.operation='OPEN' AND k.stage='LICENSE'
                  AND (k.person_digest=UNHEX(?) OR k.principal_digest=UNHEX(?)))
              OR EXISTS(SELECT 1 FROM trd_order o JOIN usr_account u ON o.customer_user_id=u.user_id
                  WHERE o.club_id=t.club_id AND (u.user_id=? OR u.id_card_hash=?)))
            LIMIT 1 FOR SHARE
            """,club,home,a.id(),a.person(),a.id(),a.person(),a.id(),a.person(),
            a.id(),a.person(),a.person(),a.person(),a.id(),a.person())==null,40302);
    }

    private Map<String,Object> prior(Permit p,Actor a,Map<String,Object> owner,String op) {
        var first=db.find("""
            SELECT d.decision_id,d.actor,d.amount_cents,d.tax_cents,LOWER(HEX(d.evidence_digest)) evidence
            FROM promo_decision d JOIN promo_grant g ON g.token_digest=d.token_digest
            WHERE d.club_id=? AND d.promoter_id=? AND d.target_id=? AND d.operation=? AND g.revoked_at IS NULL
              AND d.actor<>? AND d.amount_cents=? AND d.tax_cents=? FOR SHARE
            """,p.club(),p.pid(),p.target(),op,a.id(),p.amount(),p.tax());
        require(first!=null,40302);
        var earlier=operator(db,num(first,"actor"));
        require(!earlier.person().equals(a.person()),40302);
        independent(db,earlier,p.club(),owner);
        return first;
    }

    @GetMapping(BASE+"{target}/{operation}")
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> preview(@RequestAttribute(ATTRIBUTE) Permit p,HttpServletRequest r) {
        keys.direct(r);
        var plan=prepare(p,authority(p));
        authority(p);
        return ok(Map.of("snapshot",plan.hash(),"details",plan.summary()));
    }

    @PostMapping(BASE+"{target}/{operation}")
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> decide(@RequestAttribute(ATTRIBUTE) Permit p,HttpServletRequest r) {
        keys.direct(r);
        require(p.idem()!=null && p.proof()!=null,40002);
        require(db.find("SELECT actor FROM promo_grant WHERE token_digest=UNHEX(?) FOR UPDATE",p.token())!=null,40302);
        var actor=authority(p);
        var existing=db.find("""
            SELECT decision_id,LOWER(HEX(proof_digest)) proof,LOWER(HEX(token_digest)) token
            FROM promo_decision WHERE actor=? AND key_digest=UNHEX(?) FOR UPDATE
            """,actor.id(),p.idem());
        if(existing!=null) {
            require(p.proof().equals(existing.get("proof")) && p.token().equals(existing.get("token")),40900);
            return ok(Map.of("decisionId",Long.toString(num(existing,"decision_id"))));
        }
        var plan=prepare(p,actor);
        require(plan.hash().equals(p.snapshot()),40907);
        long id=id();
        db.update("""
            INSERT INTO promo_decision(decision_id,actor,club_id,promoter_id,target_id,operation,settle_month,
                amount_cents,tax_cents,token_digest,key_digest,snapshot_digest,proof_digest,evidence_digest,prior_decision)
            VALUES(?,?,NULLIF(?,0),?,?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),?)
            """,id,actor.id(),p.club(),p.pid(),p.target(),p.op(),p.month(),p.amount(),p.tax(),
            p.token(),p.idem(),p.snapshot(),p.proof(),p.evidence(),plan.prior());
        plan.apply().accept(id);
        authority(p);
        return ok(Map.of("decisionId",Long.toString(id)));
    }

    static Map<String,Object> webPartner(Db db,long pid) {
        var owner=party(db,pid,false);
        require(db.find("""
            SELECT 1 FROM promo_decision d JOIN promo_grant g USING(token_digest)
            WHERE d.promoter_id=? AND d.operation='CERTIFY' AND d.target_id=d.promoter_id
              AND g.revoked_at IS NULL AND LOWER(HEX(d.evidence_digest))=? FOR SHARE
            """,pid,owner.get("esign_promoter_contract_id"))!=null || db.find("""
            SELECT 1 FROM pcf_contract k JOIN pcf_admission a USING(promoter_id,subject_digest)
            WHERE k.promoter_id=? AND a.outcome='AWAITING_CONTRACT' AND LOWER(HEX(k.receipt_digest))=? FOR SHARE
            """,pid,owner.get("esign_promoter_contract_id"))!=null,40302);
        return owner;
    }
    static Map<String,Object> party(Db db,long pid,boolean admission) {
        var owner=db.find("""
            SELECT p.user_id,p.linked_club_id,p.entity_type,LOWER(p.tax_id_or_idcard_hash) tax_hash,
              LOWER(u.id_card_hash) person,p.settlement_channel,p.esign_promoter_contract_id,p.promoter_status,
              SHA2(p.entity_name,256) entity,p.level_id,p.promo_code_norm,
              COALESCE(p.custom_share_of_fee_bps,l.share_of_platform_fee_bps) bps,
              COALESCE(p.custom_is_lifetime,l.is_lifetime_default) lifetime,l.duration_months_default duration
            FROM plat_promoter p JOIN usr_account u USING(user_id) JOIN plat_promoter_level l USING(level_id)
            LEFT JOIN club_tenant t ON t.club_id=p.linked_club_id
            WHERE p.promoter_id=? AND p.promoter_status=? AND l.status=1 AND u.account_status='ACTIVE'
              AND u.age_status='ADULT_VERIFIED' AND NOT EXISTS(
                SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=p.user_id)
              AND (p.linked_club_id=0 OR (t.club_status='ACTIVE' AND t.is_official_demo=0 AND t.owner_user_id=p.user_id
                AND t.company_name=p.entity_name AND p.entity_type='ENTERPRISE' AND TRIM(t.unified_credit_code)<>''
                AND SHA2(UPPER(TRIM(t.unified_credit_code)),256)=p.tax_id_or_idcard_hash))
            FOR UPDATE
            """,pid,admission?"PENDING_AUDIT":"ACTIVE");
        require(owner!=null && owner.get("person").toString().matches(HEX)
            && owner.get("tax_hash").toString().matches(HEX),40302);
        return owner;
    }

    // A platform review is not a lifetime override: recheck live affiliations at merchant conversion.
    static Map<String,Object> requirePolicyActor(Db db,long pid,long id,String person) {
        var owner=party(db,pid,false);
        independent(db,new Actor(id,person),0,owner);
        require(db.find("""
            SELECT 1 FROM promo_decision d JOIN promo_grant g USING(token_digest)
            WHERE d.promoter_id=? AND d.operation='CERTIFY' AND d.target_id=d.promoter_id
              AND g.revoked_at IS NULL AND LOWER(HEX(d.evidence_digest))=? FOR SHARE
            """,pid,owner.get("esign_promoter_contract_id"))!=null,40302);
        return owner;
    }
    static void recheckRebate(Db db,long club,long pid,long home,long applicant,long reviewer) {
        var owner=party(db,pid,false);
        require(num(owner,"linked_club_id")==home && num(owner,"user_id")==applicant
            && !owner.get("esign_promoter_contract_id").toString().isBlank(),40302);
        independent(db,operator(db,reviewer),club,owner);
        noSelf(db,club,pid,owner);
    }

    static void noSelf(Db db,long club,long pid,Map<String,Object> owner) {
        require(db.find("""
            SELECT t.club_id FROM club_tenant t JOIN usr_account u ON u.user_id=t.owner_user_id
            WHERE t.club_id=? AND t.promoter_id=? AND t.is_official_demo=0 AND t.club_status<>'CLOSED'
              AND u.user_id<>? AND u.id_card_hash NOT IN (?,?) AND SHA2(UPPER(TRIM(t.unified_credit_code)),256)<>?
              AND NOT EXISTS(SELECT 1 FROM club_staff s JOIN usr_account v USING(user_id) WHERE s.club_id=t.club_id
                AND s.is_super_manager=1 AND (v.user_id=? OR v.id_card_hash IN (?,?)))
              AND NOT EXISTS(SELECT 1 FROM gov_decision d JOIN gov_proof k ON k.application_id=d.target_id
                WHERE d.club_id=t.club_id AND d.operation='OPEN' AND k.stage='LICENSE'
                  AND (k.person_digest IN (UNHEX(?),UNHEX(?)) OR k.principal_digest IN (UNHEX(?),UNHEX(?))))
            FOR UPDATE
            """,club,pid,owner.get("user_id"),owner.get("person"),owner.get("tax_hash"),owner.get("tax_hash"),
            owner.get("user_id"),owner.get("person"),owner.get("tax_hash"),owner.get("person"),
            owner.get("tax_hash"),owner.get("person"),owner.get("tax_hash"))!=null,40302);
    }

    private Plan prepare(Permit p,Actor a) {
        if("DENY_LEGACY".equals(p.op()))return denyLegacy(p,a);
        boolean admission=Set.of("CERTIFY","DECLINE").contains(p.op());
        var owner=party(db,p.pid(),admission);
        independent(db,a,p.club(),owner);
        long home=num(owner,"linked_club_id");
        String channel=owner.get("settlement_channel").toString();
        boolean natural="NATURAL_PERSON".equals(owner.get("entity_type"));
        require(natural?home==0 && owner.get("person").equals(owner.get("tax_hash"))
                && "PERSONAL_TAX_WITHHOLD".equals(channel):
            Set.of("ENTERPRISE","INDIVIDUAL_BIZ").contains(owner.get("entity_type")) && "BANK_INVOICE".equals(channel),40907);
        String scope=sha("promotion:v1:"+p.club()+":"+p.pid()+":"+p.op()+":"+p.target()+":"+p.month()+":"
            +p.amount()+":"+p.tax()+":"+new TreeMap<>(owner));
        if(admission) {
            require(p.target()==p.pid() && p.club()==home && p.amount()==0 && p.tax()==0
                && p.month().equals(calendar.current().toString()),40907);
            long rate=num(owner,"bps");
            require(rate>=1500 && rate<=3300,40907);
            boolean admit=p.op().equals("CERTIFY");
            return new Plan(scope,null,Map.of("shareBps",rate,"lifetime",flag(owner,"lifetime")),ignored->
                require(db.update("""
                    UPDATE plat_promoter SET promoter_status=?,esign_promoter_contract_id=?
                    WHERE promoter_id=? AND promoter_status='PENDING_AUDIT'
                    """,admit?"ACTIVE":"REJECTED",admit?p.evidence():"",p.pid())==1,40907));
        }
        require(!owner.get("esign_promoter_contract_id").toString().isBlank() && p.club()!=home,40302);
        noSelf(db,p.club(),p.pid(),owner);
        return switch(p.op()) {
            case "FREEZE","PENALTY","RELEASE" -> risk(p,a,owner,scope);
            case "SEAL" -> seal(p,scope);
            default -> claim(p,a,owner,scope);
        };
    }

    private Plan risk(Permit p,Actor actor,Map<String,Object> owner,String scope) {
        require(p.amount()>0 && p.tax()==0 && p.month().equals(calendar.current().toString()),40907);
        var split=db.one("""
            SELECT h.snapshot_promo_bps,h.actual_split_cents,h.returned_split_cents,h.ps_id
            FROM trd_wechat_profit_sharing h JOIN trd_order o USING(club_id,order_id)
            WHERE h.club_id=? AND h.order_id=? AND h.snapshot_promoter_id=? AND h.ps_status='SUCCESS'
              AND o.refund_pending_cents=0 AND NOT EXISTS(SELECT 1 FROM fin_action f
                WHERE f.club_id=o.club_id AND f.order_id=o.order_id AND f.state IN ('READY','SENT','UNKNOWN','DISPUTED'))
            FOR UPDATE
            """,p.club(),p.target(),p.pid());
        long cash=num(split,"actual_split_cents")-num(split,"returned_split_cents"),bps=num(split,"snapshot_promo_bps");
        boolean freeze=p.op().equals("FREEZE"),penalty=p.op().equals("PENALTY");
        var first=freeze?null:prior(p,actor,owner,"FREEZE");
        require(db.find("""
            SELECT 1 FROM promo_decision WHERE club_id=? AND promoter_id=? AND target_id=?
              AND (operation IN ('PENALTY','RELEASE') OR (operation='FREEZE' AND ?)) FOR SHARE
            """,p.club(),p.pid(),p.target(),freeze)==null,40907);
        long earned=Money.fee(cash,bps);
        if(freeze || penalty)require(p.amount()<=earned && db.number("""
            SELECT COALESCE(SUM(commission_delta_cents),0) FROM fin_promoter_commission_ledger
            WHERE club_id=? AND promoter_id=? AND order_id=?
            """,p.club(),p.pid(),p.target())==earned,40906);
        return new Plan(sha(scope+new TreeMap<>(split)+(freeze?"":first.get("evidence"))),
            freeze?null:num(first,"decision_id"),Map.of("earnedCents",earned,"amountCents",p.amount()),id->{
            if(penalty)db.update("""
                INSERT INTO fin_promoter_commission_ledger(comm_id,promoter_id,club_id,order_id,event_type,
                  platform_net_fee_base_cents,snapshot_share_bps,commission_delta_cents,settle_month,idempotency_key)
                VALUES(?,?,?,?,'COMPLIANCE_PENALTY_CLAWBACK',?,?,?,?,?)
                """,id,p.pid(),p.club(),p.target(),cash,bps,-p.amount(),p.month(),"PENALTY:"+id);
        });
    }

    private Plan seal(Permit p,String scope) {
        require(p.target()==p.pid() && p.amount()==0 && p.tax()==0
            && YearMonth.parse(p.month()).isBefore(calendar.current()),40907);
        // A negative period remains a negative period. It is never rewritten into an earlier month.
        var totals=db.one("""
            SELECT COUNT(*) entries,
              COALESCE(SUM(IF(event_type='FEE_SETTLED_EARN',commission_delta_cents,0)),0) earned,
              COALESCE(SUM(IF(event_type='ONLINE_REFUND_CLAWBACK',-commission_delta_cents,0)),0) refunded,
              COALESCE(SUM(IF(event_type='COMPLIANCE_PENALTY_CLAWBACK',-commission_delta_cents,0)),0) penalty,
              COALESCE(SUM(IF(event_type='PENALTY_RELEASE_ON_REFUND',commission_delta_cents,0)),0) released,
              COALESCE(SUM(commission_delta_cents),0) net
            FROM fin_promoter_commission_ledger WHERE club_id=? AND promoter_id=? AND settle_month=?
            """,p.club(),p.pid(),p.month());
        require(num(totals,"entries")>0 && p.month().equals(db.one("""
            SELECT MIN(l.settle_month) pending FROM fin_promoter_commission_ledger l
            LEFT JOIN promo_month m USING(club_id,promoter_id,settle_month)
            WHERE l.club_id=? AND l.promoter_id=? AND m.decision_id IS NULL
            """,p.club(),p.pid()).get("pending")),40907);
        verifyPeriod(db,audit,p.club(),p.pid(),p.month());
        return new Plan(sha(scope+new TreeMap<>(totals)),null,totals,id->
            db.update("""
                INSERT INTO promo_month(club_id,promoter_id,settle_month,decision_id,entries,
                    earned_cents,refund_cents,penalty_cents,release_cents,net_cents)
                VALUES(?,?,?,?,?,?,?,?,?,?)
                """,p.club(),p.pid(),p.month(),id,totals.get("entries"),totals.get("earned"),
                totals.get("refunded"),totals.get("penalty"),totals.get("released"),totals.get("net")));
    }

    // Read-only execution boundary; this does not attest any period, actor or source.
    static String periodExecutor(Db db) {
        return db.isolated(false)?"ISOLATED_FIXTURE":"UNAVAILABLE";
    }

    // Check each contributing business day against signed bills, original order and independent postings.
    // Recheck before paying: a conflicting late receipt defeats a historical PASS.
    static void verifyPeriod(Db db,FinanceAudit audit,long club,long pid,String month) {
        require(db.isolated(true),50300);
        require(db.find("""
            SELECT 1 FROM fin_promoter_commission_ledger l
            WHERE l.club_id=? AND l.promoter_id=? AND l.settle_month<=?
              AND NOT EXISTS(SELECT 1 FROM wx_settlement_proof z WHERE z.club_id=l.club_id
                AND z.order_id=l.order_id AND z.outcome='SUCCESS' AND z.kind='SPLIT_AND_UNFREEZE')
            LIMIT 1
            """,club,pid,month)==null,40906);
        var days=db.list("""
            WITH orders_in_scope AS (
                SELECT DISTINCT club_id,order_id FROM fin_promoter_commission_ledger
                WHERE club_id=? AND promoter_id=? AND settle_month<=?
            )
            SELECT DATE(o.paid_at+INTERVAL 8 HOUR) business_day FROM orders_in_scope l
            JOIN trd_order o USING(club_id,order_id)
            UNION
            SELECT DATE(z.observed_at+INTERVAL 8 HOUR) FROM orders_in_scope l
            JOIN wx_settlement_proof z USING(club_id,order_id) WHERE z.outcome='SUCCESS'
            """,club,pid,month);
        require(!days.isEmpty(),40906);
        for(var row:days) {
            require(row.get("business_day")!=null,40906);
            var report=audit.inspect(club,LocalDate.parse(row.get("business_day").toString()));
            require("PASS".equals(report.result()),40906);
        }
    }

    // A pre-V035 pending reservation has no certified month. Archive it without
    // backdating, refunding or paying it, even if its promoter lost current eligibility.
    private Plan denyLegacy(Permit p,Actor a) {
        require(p.club()>0 && p.amount()>0 && p.tax()==0,40000);
        var r=db.one("""
            SELECT r.request_id,r.club_id,r.promoter_id,r.applicant_user_id,r.kind,r.state,r.amount_cents,
              r.rebate_club_id,r.invoice_club_id,r.invoice_media_id,r.reviewed_by,r.review_ref,r.tax_cents,r.created_at,
              p.linked_club_id,p.user_id,LOWER(p.tax_id_or_idcard_hash) tax_hash,LOWER(u.id_card_hash) person,
              LOWER(v.id_card_hash) applicant_person,LOWER(w.id_card_hash) prior_reviewer_person
            FROM merchant_promo_request r JOIN plat_promoter p USING(promoter_id) JOIN usr_account u ON u.user_id=p.user_id
            JOIN usr_account v ON v.user_id=r.applicant_user_id LEFT JOIN usr_account w ON w.user_id=r.reviewed_by
            WHERE r.club_id=? AND r.promoter_id=? AND r.request_id=? AND r.amount_cents=? AND r.settle_month IS NULL
              AND DATE_FORMAT(r.created_at+INTERVAL 8 HOUR,'%Y-%m')=? AND r.tax_cents=0
              AND r.state IN ('PENDING_TAX','PENDING_INVOICE','REVIEWED') FOR UPDATE
            """,p.club(),p.pid(),p.target(),p.amount(),p.month());
        require(a.id()!=num(r,"applicant_user_id") && !a.person().equals(r.get("applicant_person"))
            && !a.person().equals(r.get("prior_reviewer_person"))
            && (r.get("reviewed_by")==null || a.id()!=num(r,"reviewed_by")),40302);
        independent(db,a,p.club(),r);
        if(r.get("rebate_club_id")!=null)independent(db,a,num(r,"rebate_club_id"),r);
        if(r.get("invoice_club_id")!=null)independent(db,a,num(r,"invoice_club_id"),r);
        // Length-prefix the stored snapshot fields; legacy review refs were not constrained to hex.
        var snapshotFields=new StringBuilder("promotion:deny-legacy:v1:"+p.month()+":");
        new TreeMap<>(r).forEach((key,value)->{
            if(value==null)snapshotFields.append("-:");
            else {
                String encoded=value.toString();
                snapshotFields.append(encoded.length()).append(':').append(encoded);
            }
        });
        String snapshot=sha(snapshotFields.toString());
        return new Plan(snapshot,null,Map.of("kind",r.get("kind"),"grossCents",p.amount(),"legacy",true),ignored->
            require(db.update("""
                UPDATE merchant_promo_request SET state='REJECTED'
                WHERE club_id=? AND promoter_id=? AND request_id=? AND settle_month IS NULL AND state=?
                """,p.club(),p.pid(),p.target(),r.get("state"))==1,40907));
    }

    private Plan claim(Permit p,Actor a,Map<String,Object> owner,String scope) {
        require(p.amount()>0 && p.tax()<p.amount(),40000);
        var r=db.one("""
            SELECT r.applicant_user_id,r.kind,r.state,r.reviewed_by,r.review_ref,r.tax_cents,r.rebate_club_id,
                r.invoice_club_id,r.invoice_media_id,SHA2(m.content,256) invoice
            FROM merchant_promo_request r LEFT JOIN media_file m
              ON m.club_id=r.invoice_club_id AND m.media_id=r.invoice_media_id AND m.owner_user_id=r.applicant_user_id
                AND m.scope='EVIDENCE' AND m.mime_type LIKE 'image/%' AND m.public_path IS NULL
            JOIN promo_month x ON x.club_id=r.club_id AND x.promoter_id=r.promoter_id AND x.settle_month=r.settle_month
            WHERE r.club_id=? AND r.promoter_id=? AND r.request_id=? AND r.amount_cents=? AND r.settle_month=?
              AND r.applicant_user_id=? AND r.state IN ('PENDING_TAX','PENDING_INVOICE','REVIEWED') FOR UPDATE
            """,p.club(),p.pid(),p.target(),p.amount(),p.month(),owner.get("user_id"));
        boolean pay="PAY".equals(p.op()),deny="DENY".equals(p.op());
        boolean bank="BANK_INVOICE".equals(r.get("kind")),rebate="REBATE".equals(r.get("kind"));
        boolean reviewed="REVIEWED".equals(r.get("state"));
        require(deny?p.tax()==0:pay==reviewed,40907);
        Long previous=null;
        if(!deny) {
            require((bank || rebate)?p.tax()==0 && !"NATURAL_PERSON".equals(owner.get("entity_type")):
                "NATURAL_PERSON".equals(owner.get("entity_type")),40907);
            long home=num(owner,"linked_club_id");
            if(rebate)require(home!=0 && home==num(r,"rebate_club_id") && !pay,40302);
            if(bank)require(r.get("invoice")!=null && (home==0 || home==num(r,"invoice_club_id")),40906);
            if(pay) {
                var first=prior(p,a,owner,"REVIEW");
                require(num(first,"actor")==num(r,"reviewed_by") && p.tax()==num(r,"tax_cents")
                    && first.get("evidence").equals(r.get("review_ref")),40302);
                previous=num(first,"decision_id");
            }
            require(PromoterController.balance(db,p.pid(),p.club())>=0,40906);
            verifyPeriod(db,audit,p.club(),p.pid(),p.month());
        }
        return new Plan(sha(scope+new TreeMap<>(r)),previous,
            Map.of("kind",r.get("kind"),"grossCents",p.amount(),"taxCents",p.tax(),"netCents",p.amount()-p.tax()),id->{
                if(deny || pay)require(db.update("""
                    UPDATE merchant_promo_request SET state=? WHERE request_id=? AND club_id=? AND state=?
                    """,deny?"REJECTED":"PAID",p.target(),p.club(),r.get("state"))==1,40907);
                else require(db.update("""
                    UPDATE merchant_promo_request SET state='REVIEWED',reviewed_by=?,review_ref=?,tax_cents=?
                    WHERE request_id=? AND club_id=? AND state=?
                    """,a.id(),p.evidence(),p.tax(),p.target(),p.club(),r.get("state"))==1,40907);
            });
    }
}
