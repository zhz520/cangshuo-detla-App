package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.WeChatBill.*;

/** Rebuild the three sets on the same inspection snapshot. No cached PASS flag. */
final class WeChatDayAudit {
    private final Db db;
    private final long club;
    private final LocalDate day;
    private final LocalDateTime start,end;
    private record Key(long version,String type,String number) {}
    private record Leg(long action,String leg,String account) {}
    record CashEvent(long orderId,String kind,long cents) {}
    private final java.util.function.Consumer<CashEvent> cash;
    private final Map<Key,Map<String,Object>> lines=new HashMap<>();
    private final Map<Leg,Long> postings=new HashMap<>();
    private long anomalies;
    private boolean unknown;

    WeChatDayAudit(Db db,long club,LocalDate day) {
        this(db,club,day,event->{});
    }

    WeChatDayAudit(Db db,long club,LocalDate day,java.util.function.Consumer<CashEvent> cash) {
        this.db=db; this.club=club; this.day=day; this.cash=cash;
        start=day.atStartOfDay().minusHours(8);
        end=start.plusDays(1);
    }
    FinanceAudit.Check check(long internal,long pending) {
        anomalies=internal;
        unknown=pending>0;
        if(!db.isolated(true)) unknown=true;
        else {
            if(db.find("SELECT 1 FROM trd_order o WHERE o.club_id=? AND o.wx_share_after IS NOT NULL AND "+
                WeChatHold.BLOCKED+" LIMIT 1",club)!=null) anomalies++;
            var bills=db.list("SELECT * FROM wx_day_bill WHERE club_id=? AND business_day=?",club,day);
            if(bills.isEmpty()) unknown=true;
            else {
                if(db.find("SELECT 1 FROM wx_bill_conflict WHERE club_id=? AND business_day=? LIMIT 1",club,day)!=null)
                    anomalies++;
                // A manifest belongs to one sub-merchant, not an arbitrary partition of that merchant.
                unknown|=db.find("""
                    SELECT 1 FROM pay_config_version v LEFT JOIN wx_day_bill b
                      ON b.club_id=v.club_id AND b.config_version=v.config_version AND b.business_day=?
                    WHERE v.club_id=? AND v.is_verified=1
                      AND (v.state='ACTIVE' OR EXISTS(SELECT 1 FROM wx_app_attempt a
                           WHERE a.club_id=v.club_id AND a.config_version=v.config_version))
                      AND (b.club_id IS NULL OR BINARY v.receiver_ref<>BINARY b.receiver_ref
                        OR BINARY v.app_ref<>BINARY b.app_id OR EXISTS(SELECT 1 FROM pay_config_version x
                          WHERE x.receiver_ref=v.receiver_ref AND x.is_verified=1
                            AND (x.club_id<>v.club_id OR x.config_version<>v.config_version))) LIMIT 1
                    """,day,club)!=null;
                // Contradictory payments may have no attributable accounting day
                // (e.g. paid long after a trusted close). Never pass a different
                // day's batch while that tenant still has unresolved evidence.
                if(db.find("""
                    SELECT 1 FROM wx_pay_group WHERE club_id=? AND state='REVIEW' LIMIT 1
                    """,club)!=null || db.find("""
                    SELECT 1 FROM wx_app_review WHERE club_id=? LIMIT 1
                    """,club)!=null || db.find("""
                    SELECT 1 FROM wx_settlement_observation WHERE club_id=? GROUP BY action_id
                    HAVING COUNT(DISTINCT result_digest)>1 OR MAX(outcome='CONFLICT')=1 LIMIT 1
                    """,club)!=null) anomalies++;
                for(var b:bills) statement(b);
                compare();
            }
        }
        return new FinanceAudit.Check(1,anomalies>0?"FAIL":unknown?"NOT_VERIFIABLE":"PASS",anomalies,
            anomalies>0?"CHANNEL_OR_LEDGER_MISMATCH":unknown?"CHANNEL_BILL_NOT_VERIFIED":"CHANNEL_THREE_WAY_MATCH");
    }

    private void statement(Map<String,Object> b) {
        var s=new Scope(club,num(b,"config_version"),(String)b.get("app_id"),(String)b.get("sp_mchid"),
            (String)b.get("receiver_ref"));
        unknown|=WeChatBillCheck.ambiguousAttempt(db,s,start,end);
        long trade=0,sharing=0;
        for(var row:db.list("""
            SELECT *,LOWER(HEX(binding)) attach FROM wx_day_bill_line
            WHERE club_id=? AND config_version=? AND business_day=?
            """,club,s.version(),day)) {
            String kind=(String)row.get("kind");
            if("PAY".equals(kind) || "CUSTOMER_REFUND".equals(kind)) trade++; else sharing++;
            // No authority to infer an undocumented acquiring fee or discount from a gross order.
            if(!flag(row,"eligible") || num(row,"fee_cents")!=0) unknown=true;
            lines.put(new Key(s.version(),kind,(String)row.get("action_no")),row);
        }
        if(trade!=num(b,"trade_count") || sharing!=num(b,"sharing_count")) anomalies++;
    }

    private void compare() {
        var payments=db.list("""
            SELECT a.action_id,a.order_id,a.config_version,a.sub_mchid,a.attempt_no,a.amount_cents,LOWER(HEX(a.binding)) attach,
                   r.paid_at,r.transaction_id
            """+WeChatOriginal.SOURCE+"""
            JOIN wx_day_bill b ON b.club_id=a.club_id AND b.config_version=a.config_version AND b.business_day=?
              AND BINARY b.sp_mchid=BINARY a.sp_mchid AND BINARY b.app_id=BINARY a.app_id
              AND BINARY b.receiver_ref=BINARY a.sub_mchid
            WHERE a.club_id=? AND r.paid_at>=? AND r.paid_at<?
            """+WeChatOriginal.VALID,day,club,start,end);
        if(payments.size()!=db.number("""
            SELECT COUNT(*) FROM trd_order WHERE club_id=? AND paid_at>=? AND paid_at<?
            """,club,start,end)) anomalies++;
        for(var p:payments) match(p,"PAY","attempt_no","transaction_id","paid_at",null,
            num(p,"amount_cents"),num(p,"amount_cents"));

        var actions=db.list("""
            SELECT a.config_version,a.sub_mchid,a.attempt_no,LOWER(HEX(a.binding)) attach,r.transaction_id,
              a.amount_cents total,z.*
            """+WeChatOriginal.SOURCE+"""
            JOIN wx_day_bill b ON b.club_id=a.club_id AND b.config_version=a.config_version AND b.business_day=?
              AND BINARY b.sp_mchid=BINARY a.sp_mchid AND BINARY b.app_id=BINARY a.app_id
              AND BINARY b.receiver_ref=BINARY a.sub_mchid
            JOIN wx_settlement_proof z ON z.club_id=a.club_id AND z.order_id=a.order_id AND z.payment_id=a.action_id
            JOIN fin_action x ON x.club_id=z.club_id AND x.order_id=z.order_id AND x.action_id=z.action_id
            LEFT JOIN refund_leg l ON l.club_id=x.club_id AND l.order_id=x.order_id AND l.action_id=x.action_id
            LEFT JOIN trd_order_refund u ON u.club_id=l.club_id AND u.order_id=l.order_id AND u.refund_id=l.refund_id
            LEFT JOIN trd_wechat_profit_sharing h ON h.club_id=a.club_id AND h.order_id=a.order_id
            WHERE a.club_id=? AND z.observed_at>=? AND z.observed_at<?
              AND z.outcome='SUCCESS' AND x.state='SUCCESS' AND BINARY z.kind=BINARY x.kind
              AND BINARY x.channel=BINARY a.channel AND x.config_version=a.config_version
              AND BINARY x.receiver_ref=BINARY a.sub_mchid AND BINARY x.currency=BINARY 'CNY'
              AND BINARY z.provider_no=BINARY x.channel_no AND BINARY z.action_no=BINARY x.biz_no
              AND BINARY z.parent_no=BINARY x.parent_no AND z.amount_cents=x.amount_cents
              AND z.instruction_digest=x.request_digest
              AND BINARY x.evidence_ref=BINARY CONCAT('WX_SETTLEMENT:',LOWER(HEX(z.body_digest)))
              AND ((z.kind='CUSTOMER_REFUND' AND u.refund_status='SUCCEEDED' AND l.leg='CUSTOMER_REFUND'
                    AND BINARY z.parent_no=BINARY a.attempt_no AND u.refund_amount_cents=z.amount_cents
                    AND BINARY u.channel_refund_no=BINARY z.provider_no)
                OR (h.ps_status='SUCCESS' AND BINARY h.wx_transaction_id=BINARY r.transaction_id
                    AND BINARY h.sub_mchid=BINARY a.sub_mchid AND
                   ((z.kind='COMMISSION_RETURN' AND l.leg='COMMISSION_RETURN' AND u.refund_status='SUCCEEDED'
                       AND BINARY z.parent_no=BINARY h.out_order_no)
                    OR (z.kind IN ('SPLIT_AND_UNFREEZE','UNFREEZE') AND BINARY z.parent_no=BINARY a.attempt_no
                       AND BINARY h.out_order_no=BINARY z.action_no AND BINARY h.wx_order_id=BINARY z.provider_no
                       AND h.actual_split_cents=z.amount_cents AND h.split_completed_at=z.completed_at
                       AND h.split_base_pay_cents=z.unfrozen_cents+z.amount_cents))))
            """+WeChatOriginal.VALID,day,club,start,end);
        if(actions.size()!=db.number("""
            SELECT COUNT(*) FROM wx_settlement_proof WHERE club_id=? AND outcome='SUCCESS'
              AND observed_at>=? AND observed_at<?
            """,club,start,end)) anomalies++;
        for(var a:actions) {
            String kind=(String)a.get("kind");
            long amount=num(a,"amount_cents"),face="CUSTOMER_REFUND".equals(kind)?amount:num(a,"total");
            if(amount>0) match(a,kind,"action_no","provider_no","observed_at","detail_no",amount,face);
            if(num(a,"unfrozen_cents")>0) match(a,"UNFREEZE","action_no","provider_no","observed_at",
                "unfreeze_detail",num(a,"unfrozen_cents"),face);
        }
        anomalies+=lines.size();
        ledger();
    }

    private void match(Map<String,Object> business,String kind,String number,String provider,String time,
                       String detail,long amount,long face) {
        var e=lines.remove(new Key(num(business,"config_version"),kind,(String)business.get(number)));
        boolean trade="PAY".equals(kind) || "CUSTOMER_REFUND".equals(kind);
        if(e==null || !business.get(provider).equals(e.get("provider_no"))
            || !business.get("transaction_id").equals(e.get("transaction_id"))
            || !((LocalDateTime)business.get(time)).withNano(0).equals(e.get("observed_at"))
            || face!=num(e,"face_cents") || amount!=num(e,"amount_cents")
            || trade && (!business.get("attempt_no").equals(e.get("attempt_no"))
                  || !business.get("attach").equals(e.get("attach")))
            || detail!=null && business.get(detail)!=null && !business.get(detail).equals(e.get("detail_no"))) anomalies++;
        else if(!"UNFREEZE".equals(kind))
            cash.accept(new CashEvent(num(business,"order_id"),kind,amount));
        // Independent control map. Do not validate a posting by calling the writer.
        String receiver=":"+business.get("sub_mchid");
        long action=num(business,"action_id");
        String debit=switch(kind) {
            case "PAY" -> "WX_FUNDS";
            case "CUSTOMER_REFUND","SPLIT_AND_UNFREEZE" -> "WX_PAYABLE";
            case "COMMISSION_RETURN" -> "WX_COMMISSION";
            case "UNFREEZE" -> "WX_RELEASED";
            default -> throw Api.fail(40907);
        };
        String credit=switch(kind) {
            case "PAY","COMMISSION_RETURN" -> "WX_PAYABLE";
            case "CUSTOMER_REFUND" -> "WX_FUNDS";
            case "SPLIT_AND_UNFREEZE" -> "WX_COMMISSION";
            case "UNFREEZE" -> "WX_RELEASE_CONTROL";
            default -> throw Api.fail(40907);
        };
        postings.put(new Leg(action,kind,debit+receiver),amount);
        postings.put(new Leg(action,kind,credit+receiver),-amount);
    }

    private void ledger() {
        // Coverage also runs backwards: neither an unproved success nor a broken
        // sequence may disappear by filtering to the matched bill population.
        anomalies+=db.number("""
            WITH chain AS (
              SELECT p.*,ROW_NUMBER() OVER w ordinal_no,LAG(after_cents,1,0) OVER w prior
              FROM fin_posting p WHERE p.club_id=? WINDOW w AS (PARTITION BY account_ref ORDER BY seq)
            )
            SELECT COUNT(*) FROM chain WHERE seq<>ordinal_no OR prior<>before_cents
            """,club);
        unknown|=db.find("""
            SELECT 1 FROM fin_action f
            LEFT JOIN wx_app_resolution r ON r.club_id=f.club_id AND r.action_id=f.action_id AND r.outcome='PAID'
            LEFT JOIN wx_settlement_proof s ON s.club_id=f.club_id AND s.action_id=f.action_id AND s.outcome='SUCCESS'
            WHERE f.club_id=? AND f.channel='WECHAT_ISV_PS' AND f.state='SUCCESS' AND
             ((f.kind='PAY' AND r.action_id IS NULL) OR (f.kind<>'PAY' AND s.action_id IS NULL))
            LIMIT 1
            """,club)!=null;
        for(var p:db.list("""
            SELECT f.action_id,p.leg,p.account_ref,SUM(p.delta_cents) effective,
                   SUM(x.adjusts_action_id IS NULL) sourceRows,
                   SUM(x.state<>'SUCCESS' OR x.order_id<>f.order_id
                     OR (x.adjusts_action_id IS NOT NULL AND
                        (x.channel<>'INTERNAL' OR BINARY x.parent_no<>BINARY f.biz_no OR p.leg<>f.kind))
                     OR (x.adjusts_action_id IS NULL AND
                        p.posted_at<>COALESCE(r.paid_at,s.completed_at))) bad
            FROM fin_posting p JOIN fin_action x USING(club_id,action_id)
            JOIN fin_action f ON f.club_id=x.club_id AND f.action_id=COALESCE(x.adjusts_action_id,x.action_id)
            LEFT JOIN wx_app_resolution r ON r.club_id=f.club_id AND r.action_id=f.action_id AND r.outcome='PAID'
            LEFT JOIN wx_settlement_proof s ON s.club_id=f.club_id AND s.action_id=f.action_id AND s.outcome='SUCCESS'
            WHERE p.club_id=? AND ((COALESCE(r.paid_at,s.observed_at)>=? AND COALESCE(r.paid_at,s.observed_at)<?)
                OR (r.action_id IS NULL AND s.action_id IS NULL))
            GROUP BY f.action_id,p.leg,p.account_ref
            """,club,start,end)) {
            var key=new Leg(num(p,"action_id"),(String)p.get("leg"),(String)p.get("account_ref"));
            var expected=postings.remove(key);
            if(expected==null || num(p,"bad")!=0 || num(p,"sourceRows")!=1
                || ((java.math.BigDecimal)p.get("effective")).compareTo(java.math.BigDecimal.valueOf(expected))!=0) anomalies++;
        }
        anomalies+=postings.size();
    }
}
