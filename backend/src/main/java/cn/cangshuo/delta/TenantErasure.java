package cn.cangshuo.delta;

import java.time.LocalDate;
import java.util.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** Explicitly isolated validation, not a live claimant service or permission to alter a ledger. */
final class TenantErasure {
    private TenantErasure() {}

    static boolean isolated(Db db) {
        return db.isolated(true) && db.number("SELECT DATABASE() REGEXP '^delta_[0-9a-f]{32}_test$'")==1;
    }

    private static final String ORDERS="""
        SELECT club_id,order_id FROM trd_order o WHERE customer_user_id=? AND
          (paid_at IS NOT NULL OR paid_attempt_no IS NOT NULL OR order_status<>'CANCELLED'
            OR EXISTS(SELECT 1 FROM payment_attempt a WHERE a.club_id=o.club_id AND a.order_id=o.order_id)
            OR EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=o.club_id AND f.order_id=o.order_id))
        ORDER BY club_id,order_id LIMIT 65 FOR SHARE
        """;

    static String person(Db db,long actor) {
        var row=db.find("""
            SELECT LOWER(HEX(g.person_digest)) person FROM gov_operator g JOIN usr_account u ON u.user_id=g.actor
            WHERE g.actor=? AND g.revoked_at IS NULL AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
              AND u.id_card_hash REGEXP '^[a-f0-9]{64}$' AND g.person_digest=UNHEX(u.id_card_hash)
              AND g.person_digest<>UNHEX(REPEAT('00',32)) FOR SHARE
            """,actor);
        require(row!=null,40302);
        return row.get("person").toString();
    }

    static boolean independent(Db db,long applicant,String... persons) {
        // Closing a global account affects all these stores, not only the one with the receipt.
        var clubs=db.list("""
            SELECT club_id FROM club_member_binding WHERE user_id=?
            UNION SELECT club_id FROM trd_order WHERE customer_user_id=?
            UNION SELECT club_id FROM demo_order WHERE buyer=?
            UNION SELECT club_id FROM chat_participant WHERE user_id=?
            UNION SELECT club_id FROM media_file WHERE owner_user_id=?
            ORDER BY club_id LIMIT 65
            """,applicant,applicant,applicant,applicant,applicant);
        if(clubs.isEmpty() || clubs.size()>64) return false;
        for(var row:clubs) for(String person:persons)
            if(affiliated(db,num(row,"club_id"),person)) return false;
        return true;
    }

    private static boolean affiliated(Db db,long club,String person) {
        // Check the actual verified person, including aliases and the merchant's licensed principal.
        return db.find("""
            SELECT 1 FROM club_tenant t WHERE t.club_id=? AND (
              EXISTS(SELECT 1 FROM usr_account u WHERE u.id_card_hash=? AND (
                t.owner_user_id=u.user_id
                OR EXISTS(SELECT 1 FROM club_staff s WHERE s.club_id=t.club_id AND s.user_id=u.user_id)
                OR EXISTS(SELECT 1 FROM club_player_profile p WHERE p.club_id=t.club_id AND p.user_id=u.user_id)
                OR EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=t.club_id AND b.user_id=u.user_id)
                OR EXISTS(SELECT 1 FROM plat_promoter p WHERE p.promoter_id=t.promoter_id AND p.user_id=u.user_id)))
              OR EXISTS(SELECT 1 FROM gov_decision d JOIN gov_proof p ON p.application_id=d.target_id AND p.stage='LICENSE'
                WHERE d.club_id=t.club_id AND d.operation='OPEN'
                  AND UNHEX(?) IN (p.person_digest,p.principal_digest)))
            FOR SHARE
            """,club,person,person)!=null;
    }

    static String applicant(Db db,long user) {
        var row=db.find("""
            SELECT LOWER(id_card_hash) id_card_hash FROM usr_account WHERE user_id=? AND age_status='ADULT_VERIFIED'
              AND id_card_hash REGEXP '^[a-f0-9]{64}$' AND id_card_hash<>REPEAT('0',64) FOR SHARE
            """,user);
        require(row!=null,40906);
        return row.get("id_card_hash").toString();
    }

    // Reference only verified channel material. Never hash customer text or phone as evidence.
    static String snapshot(Db db,long user,long club,long order) {
        require(isolated(db),50300);
        var row=db.find("""
            SELECT DATE_FORMAT(r.paid_at+INTERVAL 8 HOUR,'%Y-%m-%d') business_day,
              LOWER(HEX(a.binding)) binding,LOWER(HEX(r.receipt_digest)) receipt,
              o.order_status,o.pay_amount_cents,o.refunded_online_cents,o.paid_config_version,
              o.channel_trade_no,s.actual_split_cents,s.returned_split_cents,s.rebate_offset_cents,s.returned_rebate_cents
            """+WeChatOriginal.SOURCE+"""
            JOIN trd_wechat_profit_sharing s ON s.club_id=o.club_id AND s.order_id=o.order_id
              AND BINARY s.wx_transaction_id=BINARY o.channel_trade_no AND s.ps_status='SUCCESS'
            WHERE o.club_id=? AND o.order_id=? AND o.customer_user_id=?
              AND o.order_status IN ('COMPLETED','REFUNDED') AND o.settled_status='SETTLED'
              AND o.completed_at IS NOT NULL AND o.refund_pending_cents=0
              AND NOT EXISTS(SELECT 1 FROM trd_order_refund rr WHERE rr.club_id=o.club_id AND rr.order_id=o.order_id
                  AND OCTET_LENGTH(rr.reason_detail)>0)
            """+WeChatOriginal.VALID+" FOR SHARE",club,order,user);
        require(row!=null,40906);
        var actions=db.list("""
            SELECT f.kind,f.action_id,f.amount_cents,f.state,LOWER(HEX(f.request_digest)) instruction,
              LOWER(HEX(z.body_digest)) receipt,DATE_FORMAT(z.observed_at+INTERVAL 8 HOUR,'%Y-%m-%d') business_day
            FROM fin_action f LEFT JOIN wx_settlement_proof z USING(club_id,order_id,action_id)
            WHERE f.club_id=? AND f.order_id=? AND f.kind<>'PAY' ORDER BY f.action_id LIMIT 129 FOR SHARE
            """,club,order);
        require(!actions.isEmpty() && actions.size()<=128,40906);
        var days=new TreeSet<String>(); days.add(row.get("business_day").toString());
        for(var a:actions) {
            require(a.get("receipt")!=null && a.get("business_day")!=null &&
                Set.of("SUCCESS","CLOSED").contains(a.get("state")),40906);
            days.add(a.get("business_day").toString());
        }
        for(String day:days) require("PASS".equals(new FinanceAudit(db).inspect(club,LocalDate.parse(day)).result()),40906);
        var proof=new StringBuilder("TENANT_ERASURE_V1:"+club+":"+order+":"+user);
        for(var field:List.of("business_day","binding","receipt","order_status","pay_amount_cents","refunded_online_cents",
                "paid_config_version","channel_trade_no","actual_split_cents","returned_split_cents",
                "rebate_offset_cents","returned_rebate_cents")) proof.append(':').append(row.get(field));
        for(var a:actions) for(var field:List.of("kind","action_id","amount_cents","state","instruction","receipt","business_day"))
            proof.append(':').append(a.get(field));
        return GovernanceKeys.sha(proof.toString());
    }

    static boolean covered(Db db,long user,long request,byte[] approval) {
        if(!isolated(db)) return false;
        var scope=db.list(ORDERS,user);
        if(scope.isEmpty() || scope.size()>64) return false;
        for(var order:scope) {
            long club=num(order,"club_id"),id=num(order,"order_id");
            var receipt=db.find("""
                SELECT a.operator_user_id reviewer,c.custodian_id,LOWER(HEX(c.order_digest)) snapshot,
                    LOWER(HEX(c.approver_person)) approver,LOWER(HEX(c.custodian_person)) custodian
                FROM plat_tenant_claim_custody c
                JOIN plat_closure_grant a ON a.token_hash=c.approval_hash
                JOIN plat_closure_grant g ON g.token_hash=c.custody_grant_hash
                  AND g.operator_user_id=c.custodian_id AND g.request_id=c.request_id
                  AND g.fixture_user_id=c.user_id AND g.operation='CUSTODY'
                JOIN plat_closure_operator m ON m.operator_user_id=c.custodian_id AND m.revoked_at IS NULL
                JOIN usr_account u ON u.user_id=c.custodian_id AND u.account_status='ACTIVE'
                WHERE c.approval_hash=? AND c.request_id=? AND c.user_id=? AND c.club_id=? AND c.order_id=?
                  AND a.operation='APPROVE' AND a.operator_user_id<>c.custodian_id AND a.revoked_at IS NULL
                  AND g.revoked_at IS NULL AND LEAST(a.expires_at,g.expires_at)>UTC_TIMESTAMP(3)
                  AND NOT EXISTS(SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=c.custodian_id)
                FOR SHARE
                """,approval,request,user,club,id);
            if(receipt==null) return false;
            try {
                String reviewer=person(db,num(receipt,"reviewer")),custodian=person(db,num(receipt,"custodian_id"));
                String buyer=applicant(db,user);
                if(reviewer.equals(custodian) || buyer.equals(reviewer) || buyer.equals(custodian) ||
                    !reviewer.equals(receipt.get("approver")) || !custodian.equals(receipt.get("custodian")) ||
                    !independent(db,user,reviewer,custodian) ||
                    !snapshot(db,user,club,id).equals(receipt.get("snapshot"))) return false;
            } catch(Api.Failure blocked) { return false; }
        }
        return true;
    }
}
