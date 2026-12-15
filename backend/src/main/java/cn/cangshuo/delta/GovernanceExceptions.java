package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.PlatformGovernance.*;

// The case id is the original external action id. Operators cannot type an amount,
// choose an arbitrary account, manufacture a receipt or mark a channel action paid.
@Component @GovernanceLab
class GovernanceExceptions {
    private final Db db;
    GovernanceExceptions(Db db){this.db=db;}

    private Plan blocked(Permit p,String reason) {
        return new Plan(sha("blocked:"+p.club()+":"+p.target()+":"+reason),p.club(),Map.of("state",reason),
            ()->{throw fail(40906);},ignored->{});
    }
    private Map<String,Object> source(long club,long action) {
        return db.one("""
            SELECT f.kind,f.order_id,f.receiver_ref,f.amount_cents,f.biz_no,f.state,f.config_version,
              o.customer_user_id,LOWER(HEX(f.request_digest)) requestDigest
            FROM fin_action f JOIN trd_order o USING(club_id,order_id)
            JOIN order_contract c USING(club_id,order_id)
            WHERE f.club_id=? AND f.action_id=? AND f.channel='WECHAT_ISV_PS'
              AND f.kind IN ('PAY','CUSTOMER_REFUND','SPLIT_AND_UNFREEZE','COMMISSION_RETURN')
              AND f.config_version=c.config_version AND BINARY f.receiver_ref=BINARY c.receiver_ref
              AND BINARY o.sub_mchid=BINARY c.receiver_ref FOR UPDATE
            """,club,action);
    }
    private record Assessment(String state,LocalDate day,String digest,long prior,long correct,long bill) {
        Assessment(String blocked){this(blocked,null,null,0,0,0);}
        boolean attributable(){return day!=null;}
    }

    // One verifier for detection and both reviewers. Only the human approval path
    // can return a posting plan. The audit scheduler cannot manufacture a permit.
    private Assessment assess(long club,long action,Map<String,Object> f) {
        long order=num(f,"order_id");
        if(!"SUCCESS".equals(f.get("state")) || db.find("""
            SELECT 1 FROM fin_action WHERE club_id=? AND order_id=? AND state IN ('UNKNOWN','DISPUTED','READY','SENT')
            """,club,order)!=null)return new Assessment("WAIT_CHANNEL");
        if(db.find("SELECT 1 FROM fin_action WHERE club_id=? AND adjusts_action_id=?",club,action)!=null)
            return new Assessment("ALREADY_ADJUSTED");
        if(db.find("SELECT 1 "+WeChatOriginal.SOURCE+" WHERE a.club_id=? AND a.order_id=? "+
            WeChatOriginal.VALID+" FOR SHARE",club,order)==null)return new Assessment("BILL_OR_PROOF_REQUIRED");
        var lines=db.list("""
            SELECT l.business_day,l.amount_cents,LOWER(HEX(b.trade_file)) tradeHash,LOWER(HEX(b.sharing_file)) shareHash,
              LOWER(HEX(r.receipt_digest)) receiptHash,LOWER(HEX(s.body_digest)) settlementHash
            FROM fin_action f JOIN trd_order o USING(club_id,order_id)
            JOIN wx_day_bill_line l ON l.club_id=f.club_id AND l.config_version=f.config_version
              AND BINARY l.kind=BINARY f.kind AND BINARY l.action_no=BINARY f.biz_no
              AND BINARY l.provider_no=BINARY f.channel_no AND BINARY l.transaction_id=BINARY o.channel_trade_no
              AND l.amount_cents>0 AND l.eligible=1 AND l.fee_cents=0
            JOIN wx_day_bill b ON b.club_id=l.club_id AND b.config_version=l.config_version
              AND b.business_day=l.business_day AND BINARY b.receiver_ref=BINARY f.receiver_ref
            JOIN wx_app_resolution r ON r.club_id=f.club_id AND r.order_id=f.order_id AND r.outcome='PAID'
              AND BINARY r.transaction_id=BINARY l.transaction_id AND r.paid_at=o.paid_at
            LEFT JOIN wx_settlement_proof s ON s.club_id=f.club_id AND s.order_id=f.order_id AND s.action_id=f.action_id
              AND s.payment_id=r.action_id AND s.outcome='SUCCESS' AND s.amount_cents=f.amount_cents
              AND BINARY s.kind=BINARY f.kind AND BINARY s.action_no=BINARY f.biz_no AND BINARY s.provider_no=BINARY f.channel_no
            WHERE f.club_id=? AND f.action_id=? AND o.paid_config_version=f.config_version
              AND l.business_day=DATE(l.observed_at+INTERVAL 8 HOUR)
              AND NOT EXISTS(SELECT 1 FROM wx_settlement_observation q WHERE q.club_id=f.club_id AND q.order_id=f.order_id
                GROUP BY q.action_id HAVING COUNT(DISTINCT q.result_digest)>1 OR MAX(q.outcome='CONFLICT')=1)
              AND l.observed_at=TIMESTAMPADD(MICROSECOND,-MICROSECOND(COALESCE(s.observed_at,r.paid_at)),COALESCE(s.observed_at,r.paid_at))
              AND l.face_cents=IF(f.kind IN ('PAY','CUSTOMER_REFUND'),l.amount_cents,o.pay_amount_cents)
              AND (f.kind NOT IN ('PAY','CUSTOMER_REFUND') OR
                (BINARY l.attempt_no=BINARY o.paid_attempt_no AND l.binding=r.binding))
              AND (f.kind='PAY' OR (s.instruction_digest=f.request_digest AND BINARY s.parent_no=BINARY f.parent_no
                AND BINARY f.evidence_ref=BINARY CONCAT('WX_SETTLEMENT:',LOWER(HEX(s.body_digest)))))
              AND ((f.kind='PAY' AND r.action_id=f.action_id AND l.binding=r.binding
                    AND BINARY o.paid_attempt_no=BINARY f.biz_no AND o.pay_amount_cents=f.amount_cents)
                OR (f.kind<>'PAY' AND s.action_id IS NOT NULL
                    AND (s.detail_no IS NULL OR BINARY l.detail_no=BINARY s.detail_no)))
              AND NOT EXISTS(SELECT 1 FROM wx_app_review w WHERE w.club_id=f.club_id AND w.action_id=r.action_id)
              AND NOT EXISTS(SELECT 1 FROM wx_bill_conflict k WHERE k.club_id=l.club_id
                AND k.business_day=l.business_day AND k.config_version=l.config_version)
              AND b.trade_count=(SELECT COUNT(*) FROM wx_day_bill_line z WHERE z.club_id=b.club_id
                AND z.config_version=b.config_version AND z.business_day=b.business_day AND z.kind IN ('PAY','CUSTOMER_REFUND'))
              AND b.sharing_count=(SELECT COUNT(*) FROM wx_day_bill_line z WHERE z.club_id=b.club_id
                AND z.config_version=b.config_version AND z.business_day=b.business_day AND z.kind NOT IN ('PAY','CUSTOMER_REFUND'))
            """,club,action);
        if(lines.size()!=1 || db.number("""
            SELECT COUNT(*) FROM wx_day_bill_line WHERE club_id=? AND config_version=? AND kind=? AND action_no=?
            """,club,f.get("config_version"),f.get("kind"),f.get("biz_no"))!=1)return new Assessment("BILL_OR_PROOF_REQUIRED");

        String kind=f.get("kind").toString(),receiver=f.get("receiver_ref").toString();
        long correct=num(f,"amount_cents");
        var expected=WeChatPosting.pair(kind,receiver,correct);
        var postings=db.list("""
            SELECT account_ref,seq,delta_cents FROM fin_posting WHERE club_id=? AND action_id=? AND leg=?
            ORDER BY delta_cents DESC FOR UPDATE
            """,club,action,kind);
        if(postings.size()!=2 || !expected.getFirst().account().equals(postings.getFirst().get("account_ref"))
            || !expected.getLast().account().equals(postings.getLast().get("account_ref")))
            return new Assessment("POSTING_PAIR_REQUIRED");
        long prior=num(postings.getFirst(),"delta_cents");
        if(prior<=0 || num(postings.getLast(),"delta_cents")!=-prior)return new Assessment("UNBALANCED");
        var bill=lines.getFirst();
        long channel=num(bill,"amount_cents");
        if(prior==correct && correct==channel)return new Assessment("ALREADY_MATCHED");
        LocalDate day=LocalDate.parse(bill.get("business_day").toString());
        String digest=sha("control:"+club+":"+action+":"+order+":"+prior+":"+correct+":"+kind+":"+receiver+":"
            +f.get("requestDigest")+":"+new TreeMap<>(bill)+":"+postings);
        return new Assessment(channel==correct?"WRONG_CONTROL_AMOUNT":"CHANNEL_CONFLICT",day,digest,prior,correct,channel);
    }

    // FinanceAudit.save calls this in the same database transaction, both before
    // a channel file arrives and when the later recheck runs. No synthetic totals.
    void capture(long club,LocalDate day,FinanceAudit.Report audit) {
        if(!db.isolated(true) || "PASS".equals(audit.result()))return;
        var files=db.list("""
            SELECT config_version,HEX(trade_file) tradeHash,HEX(sharing_file) shareHash
            FROM wx_day_bill WHERE club_id=? AND business_day=? ORDER BY config_version
            """,club,day);
        for(var check:audit.checks()) {
            if("PASS".equals(check.result()))continue;
            String key=sha("audit:"+club+":"+day+":"+check+":"+files);
            db.update("""
                INSERT INTO gov_finance_alert(club_id,business_day,check_no,alert_digest,result,reason,anomalies,observed_at)
                SELECT ?,?,?,UNHEX(?),?,?,?,? FROM DUAL WHERE NOT EXISTS(
                  SELECT 1 FROM gov_finance_alert WHERE club_id=? AND business_day=? AND check_no=? AND alert_digest=UNHEX(?))
                """,club,day,check.checkNo(),key,check.result(),check.reason(),check.anomalies(),audit.checkedAt(),
                club,day,check.checkNo(),key);
            if(check.checkNo()!=1 || files.isEmpty() || !"FAIL".equals(check.result()))continue;
            var candidates=db.list("""
                SELECT DISTINCT f.action_id FROM fin_action f
                JOIN wx_day_bill_line l ON l.club_id=f.club_id AND l.config_version=f.config_version
                  AND BINARY f.biz_no=BINARY l.action_no AND BINARY l.kind=BINARY f.kind
                JOIN fin_posting p ON p.club_id=f.club_id AND p.action_id=f.action_id AND p.leg=f.kind
                JOIN trd_order o ON o.club_id=f.club_id AND o.order_id=f.order_id
                JOIN order_contract c ON c.club_id=o.club_id AND c.order_id=o.order_id
                  AND f.config_version=c.config_version AND BINARY f.receiver_ref=BINARY c.receiver_ref
                  AND BINARY o.sub_mchid=BINARY c.receiver_ref
                WHERE f.club_id=? AND l.business_day=? AND f.state='SUCCESS' AND f.channel='WECHAT_ISV_PS'
                  AND f.kind IN ('PAY','CUSTOMER_REFUND','SPLIT_AND_UNFREEZE','COMMISSION_RETURN')
                  AND p.delta_cents>0 AND (p.delta_cents<>l.amount_cents OR f.amount_cents<>l.amount_cents)
                  AND l.eligible=1 AND l.fee_cents=0
                  AND NOT EXISTS(SELECT 1 FROM gov_finance_case t WHERE t.club_id=f.club_id AND t.original_id=f.action_id)
                ORDER BY f.action_id
                """,club,day);
            for(var row:candidates) {
                long action=num(row,"action_id");
                var f=source(club,action);
                var difference=assess(club,action,f);
                if(!day.equals(difference.day()))continue;
                db.update("""
                    INSERT INTO gov_finance_case(club_id,original_id,config_version,business_day,alert_digest,
                      account_digest,evidence_digest,finding,posted_cents,business_cents,bill_cents)
                    SELECT ?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),?,?,?,? FROM DUAL WHERE NOT EXISTS(
                      SELECT 1 FROM gov_finance_case WHERE club_id=? AND original_id=?)
                    """,club,action,f.get("config_version"),day,key,sha(f.get("kind")+":"+f.get("receiver_ref")),
                    difference.digest(),difference.state(),difference.prior(),difference.correct(),difference.bill(),club,action);
            }
        }
    }

    Plan prepare(Actor actor,Permit p) {
        long club=p.club(),action=p.target();
        var f=source(club,action);
        require(num(f,"customer_user_id")!=actor.id() && db.find("""
            SELECT 1 FROM usr_account WHERE user_id=? AND id_card_hash=?
            """,f.get("customer_user_id"),actor.person())==null,40302);
        var check=assess(club,action,f);
        if(!check.attributable())return blocked(p,check.state());
        LocalDate day=check.day();
        String digest=check.digest(),kind=f.get("kind").toString();
        long prior=check.prior(),correct=check.correct();
        if(db.find("""
            SELECT 1 FROM gov_finance_case t JOIN gov_finance_alert a USING(club_id,business_day,check_no,alert_digest)
            WHERE t.club_id=? AND t.original_id=? AND t.business_day=? AND t.evidence_digest=UNHEX(?)
              AND a.result='FAIL' AND t.posted_cents=? AND t.business_cents=? AND t.bill_cents=? AND t.finding=? FOR SHARE
            """,club,action,day,digest,prior,correct,check.bill(),check.state())==null)return blocked(p,"AUDIT_REQUIRED");
        if(check.bill()!=correct)return new Plan(digest,club,Map.of("state","CHANNEL_CONFLICT","originalDay",day.toString(),
            "postedCents",prior,"businessCents",correct,"billCents",check.bill(),"kind",kind),
            ()->{throw fail(40906);},ignored->{});
        return new Plan(digest,club,Map.of("state","WRONG_CONTROL_AMOUNT","originalDay",day.toString(),
            "postedCents",prior,"verifiedCents",correct,"kind",kind),()->{},decision->{
            if(!"RESOLVE".equals(p.op()))return;
            correct(club,action,decision,f,check,false);
        });
    }
    // Web reviewers never create a gov_operator/decision. The only allowed arithmetic
    // is still derived from a sealed, signed channel event and its original postings.
    void verifyWeb(long club,long action,String evidence,long ticket,boolean apply) {
        var f=source(club,action);
        var check=assess(club,action,f);
        require("WRONG_CONTROL_AMOUNT".equals(check.state()) && check.digest().equals(evidence)
            && db.find("""
                SELECT 1 FROM gov_finance_case t JOIN gov_finance_alert a USING(club_id,business_day,check_no,alert_digest)
                WHERE t.club_id=? AND t.original_id=? AND t.business_day=? AND t.evidence_digest=UNHEX(?)
                  AND a.result='FAIL' AND t.posted_cents=? AND t.business_cents=? AND t.bill_cents=?
                  AND t.finding='WRONG_CONTROL_AMOUNT' FOR SHARE
                """,club,action,check.day(),evidence,check.prior(),check.correct(),check.bill())!=null,40906);
        if(apply)correct(club,action,ticket,f,check,true);
    }
    private void correct(long club,long action,long decision,Map<String,Object> f,Assessment check,boolean web) {
        var day=check.day();
        var before=new WeChatDayAudit(db,club,day).check(0,0);
        require(before.anomalies()>=2 && !"NOT_VERIFIABLE".equals(before.result()),40906);
        var now=db.jdbcTime();
        String proof=(web?"pcf:":"gov:")+decision;
        long red=adjust(club,action,proof,f,check.digest(),"ADJUST_RED",check.prior(),now);
        long blue=adjust(club,action,proof,f,check.digest(),"ADJUST_BLUE",check.correct(),now);
        db.update(web?"""
                INSERT INTO pcf_adjustment(club_id,original_id,ticket_id,red_id,blue_id,original_day,correction_day)
                VALUES(?,?,?,?,?,?,?)
                """:"""
                INSERT INTO gov_adjustment(club_id,original_id,decision_id,red_id,blue_id,original_day,correction_day)
                VALUES(?,?,?,?,?,?,?)
                """,club,action,decision,red,blue,day,now.plusHours(8).toLocalDate());
        var after=new WeChatDayAudit(db,club,day).check(0,0);
        require(after.anomalies()==before.anomalies()-2 && !"NOT_VERIFIABLE".equals(after.result()),40906);
    }
    private long adjust(long club,long action,String proof,Map<String,Object> original,String digest,String kind,
                        long amount,LocalDateTime now) {
        long id=id();
        boolean reverse=kind.equals("ADJUST_RED");
        String leg=original.get("kind").toString();
        db.update("""
            INSERT INTO fin_action(action_id,club_id,order_id,kind,biz_no,parent_no,channel,amount_cents,request_digest,
              state,evidence_ref,adjusts_action_id)
            VALUES(?,?,?,?,?,?,'INTERNAL',?,UNHEX(?),'SUCCESS',?,?)
            """,id,club,original.get("order_id"),kind,kind+":"+action,original.get("biz_no"),
            amount,digest,proof,action);
        for(var entry:WeChatPosting.pair(leg,original.get("receiver_ref").toString(),amount))
            WeChatPosting.post(db,club,id,leg,entry.account(),reverse?-entry.delta():entry.delta(),now);
        return id;
    }
}
