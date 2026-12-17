package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** Browser decision provenance is distinct from a channel receipt or a legacy Gov permit. */
@RestController
@RequestMapping("/platform-api/v1/ops/finance")
class PlatformMoney {
    private final Db db;
    private final PlatformSession web;
    private final PlatformPolicies policies;
    private final FinanceAudit audit;
    private final Optional<SharingAuthorization> sharing;
    private final Optional<GovernanceExceptions> verified;

    PlatformMoney(Db db,PlatformSession web,PlatformPolicies policies,FinanceAudit audit,
                  Optional<SharingAuthorization> sharing,Optional<GovernanceExceptions> verified) {
        this.db=db; this.web=web; this.policies=policies; this.audit=audit;
        this.sharing=sharing; this.verified=verified;
    }

    record Confirm<T>(T terms,String currentPassword) {
        Confirm {require(terms!=null,40000);}
        @Override public String toString(){return "Financial confirmation [redacted]";}
    }
    record Fee(JsonNode desiredBps,JsonNode priorBps,JsonNode defaultBps,JsonNode inherit) {}
    static Integer rate(JsonNode node) {
        require(node!=null,40000);
        if(node.isNull())return null;
        require(node.isIntegralNumber() && node.canConvertToInt() && node.intValue()>=0 && node.intValue()<=10000,40000);
        return node.intValue();
    }
    record Run(LocalDate date,Boolean confirmed) {}
    record Ticket(String originalId,String reason) {}
    record Vote(JsonNode approve,String reason) {}

    static long identifier(String raw) {
        require(raw!=null && raw.matches("[1-9][0-9]{0,18}"),40000);
        try{return Long.parseLong(raw);} catch(NumberFormatException e){throw fail(40000);}
    }
    static String reason(String value) {
        require(value!=null && value.strip().length()>=2 && value.equals(value.strip())
            && value.matches("[\\p{L}\\p{N}，。；、（）()：:_. -]{2,240}"),40000);
        return value;
    }
    static LocalDate closedDay(LocalDate date) {
        require(date!=null && date.getYear()>=2000 && !date.isAfter(FinanceReports.yesterday()),40000);
        return date;
    }
    private void tenant(long club,boolean lock) {
        require(club>0 && db.find("SELECT club_id FROM club_tenant WHERE club_id=? AND is_official_demo=0"
            +(lock?" FOR UPDATE":""),club)!=null,40400);
    }

    @PostMapping("/fees/{target}") @PlatformAccess("A4.write")
    Api<?> setFee(@PathVariable long target,@RequestBody Confirm<Fee> input) {
        var fee=input.terms();
        Integer desired=rate(fee.desiredBps()),prior=rate(fee.priorBps()),baseline=rate(fee.defaultBps());
        require(fee.inherit()!=null && fee.inherit().isBoolean() && fee.inherit().booleanValue()==(desired==null),40000);
        return web.confirmedWrite("fee:"+target,fee,input.currentPassword(),
            ()->policies.configureFee(target,desired,prior,baseline));
    }

    @PostMapping("/sharing/{club}") @PlatformAccess("A4.write")
    Api<?> inspect(@PathVariable long club,@RequestBody Confirm<Run> input) {
        var run=input.terms();
        require(Boolean.TRUE.equals(run.confirmed()) && run.date()==null,40000);
        return web.confirmedWrite("sharing:"+club,run,input.currentPassword(),()->{
            tenant(club,true);
            var state=db.one("""
                SELECT wechat_pay_enabled enabled,club_status status,EXISTS(SELECT 1 FROM gov_close_request r
                WHERE r.club_id=t.club_id) closing FROM club_tenant t WHERE t.club_id=?
                """,club);
            if(!"ACTIVE".equals(state.get("status")) || flag(state,"closing"))
                return Map.of("state","STORE_UNAVAILABLE");
            if(sharing.isEmpty() || !db.isolated(true)) {
                // The production provider is not configured. Don't copy a cached green
                // observation, resign an old report or activate payments from this route.
                return Map.of("state",flag(state,"enabled")?"NOT_VERIFIABLE":"PAYMENT_OFF");
            }
            var channel=sharing.orElseThrow();
            channel.inspect(club);
            var result=channel.status(club);
            return Map.of("state",result.get("reason"),"source","SIGNED_SANDBOX");
        });
    }

    @PostMapping("/reconcile/{club}") @PlatformAccess("A5.write")
    Api<?> reconcile(@PathVariable long club,@RequestBody Confirm<Run> input) {
        var run=input.terms();
        var day=closedDay(run.date());
        require(Boolean.TRUE.equals(run.confirmed()),40000);
        return web.confirmedWrite("reconcile:"+club+":"+day,run,input.currentPassword(),()->{
            tenant(club,true);
            audit.save(club,day);
            var rows=db.list("""
                SELECT check_no checkNo,result,anomaly_count anomalies,reason FROM club_finance_check
                WHERE club_id=? AND business_day=? ORDER BY check_no
                """,club,day);
            require(rows.size()==9,40907);
            String state=rows.stream().allMatch(r->"PASS".equals(r.get("result")))?"PASS":
                rows.stream().anyMatch(r->"FAIL".equals(r.get("result")))?"FAIL":"NOT_VERIFIABLE";
            return Map.of("state",state,"businessDay",day,"checks",rows,"channel",rows.getFirst().get("result"));
        });
    }

    // Bounded set of aggregate lines. Both the cards and the exported CSV use
    // these exact DECIMAL sums as strings; a page of postings is not a total.
    @GetMapping("/summary/{club}") @PlatformAccess("A5.read")
    Api<?> summary(@PathVariable long club,@RequestParam LocalDate date) {
        var day=closedDay(date); var first=day.atStartOfDay().minusHours(8); var last=first.plusDays(1);
        return web.read("summary:"+club+":"+day,()->{
            tenant(club,false);
            var rows=db.list("""
                SELECT leg,CASE WHEN account_ref REGEXP '^WX_(FUNDS|PAYABLE|COMMISSION|RELEASED|RELEASE_CONTROL):[0-9]+$'
                  THEN SUBSTRING_INDEX(account_ref,':',1) ELSE 'OTHER' END accountType,CAST(COUNT(*) AS CHAR) entryCount,
                  CAST(SUM(IF(delta_cents>0,delta_cents,0)) AS CHAR) positiveCents,
                  CAST(SUM(IF(delta_cents<0,delta_cents,0)) AS CHAR) negativeCents,
                  CAST(SUM(delta_cents) AS CHAR) netCents
                FROM fin_posting WHERE club_id=? AND posted_at>=? AND posted_at<?
                GROUP BY leg,accountType ORDER BY leg,accountType
                """,club,first,last);
            return Map.of("clubId",Long.toString(club),"businessDay",day,"items",rows);
        });
    }

    @GetMapping("/tickets/{club}") @PlatformAccess("A5.read")
    Api<?> list(@PathVariable long club,@RequestParam(defaultValue="1") int page) {
        return web.read("tickets:"+club+":"+page,()->{
            tenant(club,false);
            var result=new LinkedHashMap<>(PlatformFinanceDesk.page(db,page,"""
                SELECT CAST(t.ticket_id AS CHAR) ticketId,CAST(t.original_id AS CHAR) originalId,
                  t.finding,t.reason,t.maker=? ownTicket,t.created_at openedAt,v.reason decisionReason,
                  CAST(c.posted_cents AS CHAR) postedCents,CAST(c.bill_cents AS CHAR) billCents,c.business_day businessDay,
                  CAST(w.red_id AS CHAR) redId,CAST(w.blue_id AS CHAR) blueId,
                  CASE WHEN w.ticket_id IS NOT NULL THEN 'APPLIED'
                    WHEN v.outcome='REJECTED' THEN 'REJECTED'
                    WHEN v.ticket_id IS NOT NULL THEN 'UNCONFIRMED'
                    WHEN t.created_at<=UTC_TIMESTAMP(3)-INTERVAL 24 HOUR THEN 'EXPIRED'
                    WHEN t.maker_revision<>a.revision OR a.enabled<>1 THEN 'STALE'
                    WHEN t.finding='WRONG_CONTROL_AMOUNT' THEN 'PENDING' ELSE 'INVESTIGATE' END state
                FROM pcf_ticket t JOIN plat_web_admin a ON a.actor=t.maker
                LEFT JOIN pcf_verdict v ON v.ticket_id=t.ticket_id
                LEFT JOIN pcf_adjustment w ON w.ticket_id=t.ticket_id
                LEFT JOIN gov_finance_case c ON c.club_id=t.club_id AND c.original_id=t.original_id
                  AND c.evidence_digest=t.evidence_digest
                WHERE t.club_id=? ORDER BY t.created_at DESC,t.ticket_id
                """,web.actor(),club));
            // This names only the executor boundary, never proof readiness, custody or approval authority.
            result.put("correctionExecutor",verified.isPresent() && db.isolated(false)?"ISOLATED_FIXTURE":"UNAVAILABLE");
            return result;
        });
    }

    // A manual report may have no channel evidence. It can be investigated or rejected
    // but can never be silently promoted into a request to move accounting entries.
    @PostMapping("/tickets/{club}") @PlatformAccess("A5.write")
    Api<?> report(@PathVariable long club,@RequestBody Confirm<Ticket> input) {
        var terms=input.terms();
        long original=identifier(terms.originalId());
        String note=reason(terms.reason());
        return web.confirmedWrite("case:"+club+":"+original,terms,input.currentPassword(),()->{
            tenant(club,true);
            if(db.find("""
                SELECT 1 FROM gov_finance_case WHERE club_id=? AND original_id=?
                  AND finding='WRONG_CONTROL_AMOUNT' FOR SHARE
                """,club,original)!=null) {
                web.requireFinancialCustody();
                FinanceRecusal.correction(db,club,original,web.actor(),web.revision());
            }
        },()->{
            checkSource(club,original);
            var data=db.find("""
                SELECT finding,LOWER(HEX(evidence_digest)) evidence FROM gov_finance_case
                WHERE club_id=? AND original_id=? FOR SHARE
                """,club,original);
            String evidence=data==null?null:(String)data.get("evidence");
            String finding=data==null?"INVESTIGATE":(String)data.get("finding");
            require(db.find("""
                SELECT 1 FROM pcf_ticket t JOIN plat_web_admin a ON a.actor=t.maker
                WHERE t.club_id=? AND t.original_id=? AND t.finding=? AND t.created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR
                  AND t.maker_revision=a.revision AND a.enabled=1
                  AND NOT EXISTS(SELECT 1 FROM pcf_verdict v WHERE v.ticket_id=t.ticket_id) FOR UPDATE
                """,club,original,finding)==null,40907);
            long ticket=id();
            boolean correction="WRONG_CONTROL_AMOUNT".equals(finding);
            if(correction) {
                verified.orElseThrow(()->fail(50300)).verifyWeb(club,original,evidence,ticket,false);
            }
            db.update("""
                INSERT INTO pcf_ticket(ticket_id,club_id,original_id,maker,maker_revision,reason,finding,evidence_digest)
                VALUES(?,?,?,?,?,?,?,UNHEX(?))
                """,ticket,club,original,web.actor(),web.revision(),note,finding,evidence);
            return Map.of("state",correction?"PENDING":"INVESTIGATE","ticketId",Long.toString(ticket));
        });
    }

    private void checkSource(long club,long original) {
        db.one("""
            SELECT 1 FROM fin_action f JOIN trd_order o USING(club_id,order_id)
            WHERE f.club_id=? AND f.action_id=? AND f.adjusts_action_id IS NULL AND f.channel='WECHAT_ISV_PS'
              AND NOT EXISTS(SELECT 1 FROM fin_action z WHERE z.club_id=f.club_id AND z.adjusts_action_id=f.action_id)
            FOR UPDATE
            """,club,original);
    }
    @PostMapping("/tickets/{club}/{ticket}/review") @PlatformAccess("A5.approve")
    Api<?> review(@PathVariable long club,@PathVariable long ticket,@RequestBody Confirm<Vote> input) {
        var terms=input.terms();
        require(terms.approve()!=null && terms.approve().isBoolean(),40000);
        boolean approve=terms.approve().booleanValue();
        String note=reason(terms.reason());
        return web.confirmedWrite("correction:"+club+":"+ticket,terms,input.currentPassword(),()->{
            tenant(club,true);
            // Immutable provenance also survives terminal states. Never replay a financial
            // receipt after either human lost the mandate, even with the original key.
            var author=db.one("""
                SELECT original_id,maker,maker_revision,finding,
                    created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR AND created_at<=UTC_TIMESTAMP(3) live
                FROM pcf_ticket WHERE club_id=? AND ticket_id=? FOR SHARE
                """,club,ticket);
            long maker=num(author,"maker"),revision=num(author,"maker_revision");
            if("WRONG_CONTROL_AMOUNT".equals(author.get("finding"))) {
                require(flag(author,"live"),40907);
                web.requireIndependentReview(maker,revision,"A5.write");
                long original=num(author,"original_id");
                FinanceRecusal.correction(db,club,original,maker,revision);
                FinanceRecusal.correction(db,club,original,web.actor(),web.revision());
            } else {
                require(!approve,40906);
                require(web.actor()!=maker,40302); // close a non-posting inquiry only
            }
        },()->{
            var row=db.one("""
                SELECT t.original_id,t.maker,t.maker_revision,t.finding,LOWER(HEX(t.evidence_digest)) evidence
                FROM pcf_ticket t WHERE t.club_id=? AND t.ticket_id=?
                  AND t.created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR
                  AND NOT EXISTS(SELECT 1 FROM pcf_verdict v WHERE v.ticket_id=t.ticket_id)
                FOR UPDATE
                """,club,ticket);
            long maker=num(row,"maker"),original=num(row,"original_id");
            if(approve) {
                require("WRONG_CONTROL_AMOUNT".equals(row.get("finding")),40906);
                checkSource(club,original);
            }
            db.update("""
                INSERT INTO pcf_verdict(ticket_id,maker,checker,checker_revision,outcome,reason) VALUES(?,?,?,?,?,?)
                """,ticket,maker,web.actor(),web.revision(),approve?"APPROVED":"REJECTED",note);
            if(approve) {
                verified.orElseThrow(()->fail(50300)).verifyWeb(club,original,(String)row.get("evidence"),ticket,true);
                var settled=db.one("SELECT original_day FROM pcf_adjustment WHERE club_id=? AND ticket_id=? AND state='APPLIED'",
                    club,ticket);
                audit.save(club,LocalDate.parse(settled.get("original_day").toString()));
            }
            return Map.of("state",approve?"APPLIED":"REJECTED","ticketId",Long.toString(ticket));
        });
    }
}
