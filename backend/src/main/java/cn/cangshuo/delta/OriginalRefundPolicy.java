package cn.cangshuo.delta;

import java.util.Optional;
import org.springframework.stereotype.Component;

// Shared proof for private-store refunds from the archive and complaint verdict.
// The caller holds the original order lock on writes, and checks actor privileges.
@Component
class OriginalRefundPolicy {
    private final Db db;
    private final Gateway gateway;
    private final boolean isolated;
    private final WeChatPayProvider signed;

    OriginalRefundPolicy(Db db,Gateway gateway,Optional<WeChatIsv> channel) {
        this.db=db;this.gateway=gateway;this.isolated=channel.orElse(null) instanceof LocalIsv;
        this.signed=channel.orElse(null) instanceof WeChatPayProvider p?p:null;
    }

    // A sales stop or configuration retirement must not reroute historical
    // refunds. Require a match with the immutable contract, not the latest one.
    private static final String PAID="""
        SELECT 1 FROM trd_order o JOIN order_contract c USING(club_id,order_id)
        JOIN payment_attempt p ON p.club_id=o.club_id AND p.order_id=o.order_id
          AND BINARY p.attempt_no=BINARY o.paid_attempt_no AND p.state='PAID_CONFIRMED'
        JOIN fin_action f ON f.club_id=o.club_id AND f.order_id=o.order_id AND f.action_id=p.action_id
          AND f.kind='PAY' AND f.state='SUCCESS' AND BINARY f.biz_no=BINARY p.attempt_no
          AND f.cfg_verified=1 AND BINARY f.channel_no=BINARY o.channel_trade_no
        JOIN pay_config_version v ON v.club_id=o.club_id AND v.channel=c.channel AND v.config_version=c.config_version
          AND BINARY v.receiver_ref=BINARY c.receiver_ref AND v.is_verified=1 AND v.state IN ('ACTIVE','RETIRED')
        JOIN club_tenant t ON t.club_id=o.club_id AND t.is_official_demo=0 AND t.club_status='ACTIVE'
        WHERE o.club_id=? AND o.order_id=? AND o.customer_user_id=?
          AND o.paid_at<=UTC_TIMESTAMP(3) AND o.paid_at>UTC_TIMESTAMP(3)-INTERVAL 1 YEAR
          AND o.channel_trade_no<>'' AND o.paid_attempt_no<>'' AND c.verified=1 AND f.currency='CNY'
          AND o.pay_channel='WECHAT_ISV_PS' AND p.channel=o.pay_channel AND f.channel=c.channel AND c.channel=p.channel
          AND o.paid_config_version=c.config_version AND f.config_version=c.config_version
          AND BINARY o.sub_mchid=BINARY c.receiver_ref AND BINARY f.receiver_ref=BINARY c.receiver_ref
          AND f.amount_cents=o.pay_amount_cents AND p.amount_cents=o.pay_amount_cents
        """+Settlement.UNDISPUTED;

    // Reconcile previous customer refunds against both their cases and their
    // actual original-channel legs. Do not infer available cash from a counter.
    private static final String RECONCILED="""
          AND o.refunded_online_cents=(
              SELECT COALESCE(SUM(r.refund_amount_cents),0) FROM trd_order_refund r
              WHERE r.club_id=o.club_id AND r.order_id=o.order_id AND r.refund_status='SUCCEEDED')
          AND o.refunded_online_cents=(
              SELECT COALESCE(SUM(a.amount_cents),0) FROM fin_action a
              WHERE a.club_id=o.club_id AND a.order_id=o.order_id AND a.kind='CUSTOMER_REFUND' AND a.state='SUCCESS')
          AND NOT EXISTS (
              SELECT 1 FROM trd_order_refund r
              LEFT JOIN refund_leg l ON l.club_id=r.club_id AND l.order_id=r.order_id AND l.refund_id=r.refund_id
                AND l.leg='CUSTOMER_REFUND'
              LEFT JOIN fin_action a ON a.club_id=r.club_id AND a.order_id=r.order_id AND a.action_id=l.action_id
                AND a.kind='CUSTOMER_REFUND' AND a.state='SUCCESS' AND a.amount_cents=r.refund_amount_cents
                AND a.channel=f.channel AND a.config_version=f.config_version AND a.cfg_verified=1
                AND BINARY a.receiver_ref=BINARY f.receiver_ref AND BINARY a.parent_no=BINARY p.attempt_no
              WHERE r.club_id=o.club_id AND r.order_id=o.order_id AND r.refund_status='SUCCEEDED' AND a.action_id IS NULL)
        """;

    // Pre-channel observation is not a pending split. Before acceptance no share or
    // earnings may have been allocated. Completed orders need split evidence.
    private static final String ALLOCATION="""
          AND (
            (o.order_status IN ('WAIT_GRAB','SERVING','WAIT_CONFIRM') AND o.settled_status='UNSETTLED'
             AND NOT EXISTS (SELECT 1 FROM trd_wechat_profit_sharing ps WHERE ps.club_id=o.club_id AND ps.order_id=o.order_id)
             AND NOT EXISTS (SELECT 1 FROM player_earning e WHERE e.club_id=o.club_id AND e.order_id=o.order_id)
             AND NOT EXISTS (SELECT 1 FROM fin_action a WHERE a.club_id=o.club_id AND a.order_id=o.order_id
                             AND a.kind IN ('UNFREEZE','SPLIT_AND_UNFREEZE','COMMISSION_RETURN','REBATE_RETURN')))
            OR (o.order_status='COMPLETED' AND o.settled_status='PENDING' AND o.wx_share_after IS NOT NULL
             AND EXISTS (SELECT 1 FROM wx_pay_member m WHERE m.club_id=o.club_id AND m.action_id=f.action_id)
             AND NOT EXISTS (SELECT 1 FROM trd_wechat_profit_sharing ps WHERE ps.club_id=o.club_id AND ps.order_id=o.order_id)
             AND NOT EXISTS (SELECT 1 FROM fin_action a WHERE a.club_id=o.club_id AND a.order_id=o.order_id
                             AND a.kind IN ('UNFREEZE','SPLIT_AND_UNFREEZE','COMMISSION_RETURN','REBATE_RETURN')))
            OR (o.order_status='COMPLETED' AND o.settled_status='SETTLED'
             AND EXISTS (
               SELECT 1 FROM trd_wechat_profit_sharing ps JOIN fin_action a USING(club_id,order_id)
               WHERE ps.club_id=o.club_id AND ps.order_id=o.order_id AND ps.ps_status='SUCCESS'
                 AND BINARY ps.wx_transaction_id=BINARY o.channel_trade_no AND BINARY ps.sub_mchid=BINARY o.sub_mchid
                 AND ps.order_pay_amount_cents=o.pay_amount_cents AND BINARY ps.out_order_no=BINARY a.biz_no
                 AND a.kind=IF(ps.actual_split_cents=0,'UNFREEZE','SPLIT_AND_UNFREEZE') AND a.state='SUCCESS'
                 AND a.amount_cents=ps.actual_split_cents AND BINARY a.parent_no=BINARY p.attempt_no
                 AND a.channel=f.channel AND a.config_version=f.config_version AND a.cfg_verified=1
                 AND BINARY a.receiver_ref=BINARY f.receiver_ref))
          )
        """;

    boolean fromArchive(long club,long order,long buyer,boolean lock) {
        // In-flight purchases are included for BLOCKED buyers only, never LEFT.
        return eligible(club,order,buyer,lock,"""
              AND EXISTS (SELECT 1 FROM club_member_binding b WHERE b.club_id=o.club_id AND b.user_id=o.customer_user_id
                AND (b.member_status='BLOCKED' OR
                    (b.member_status='LEFT' AND b.left_at>=o.paid_at AND o.order_status='COMPLETED')))
            """);
    }

    // A merchant cannot attach money to the verdict for a departed or restricted
    // buyer. The buyer must request a refund separately, under their own account.
    boolean withVerdict(long club,long order,long buyer) {
        return db.find("""
            SELECT 1 FROM club_member_binding
            WHERE club_id=? AND user_id=? AND member_status='JOINED' FOR SHARE
            """,club,buyer)!=null && eligible(club,order,buyer,true,"");
    }

    private boolean eligible(long club,long order,long buyer,boolean lock,String state) {
        if(!isolated) {
            if(signed==null || !db.isolated(true)) return false;
            var profile=signed.profile();
            if(club!=profile.club() || db.find("SELECT 1 "+WeChatOriginal.SOURCE+"""
                WHERE a.club_id=? AND a.order_id=? AND a.buyer_id=? AND a.config_version=?
                  AND BINARY a.sp_mchid=BINARY ? AND BINARY v.credential_ref=BINARY ?
                """+WeChatOriginal.VALID+(lock?" FOR SHARE":""),club,order,buyer,
                profile.version(),profile.spMerchant(),profile.credentialRef())==null) return false;
        }
        return !gateway.maintenance()
            && db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=?",buyer)==null
            && db.find(PAID+RECONCILED+ALLOCATION+state+(lock?" FOR SHARE":""),club,order,buyer)!=null;
    }
}
