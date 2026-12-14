package cn.cangshuo.delta;

import java.util.*;
import static cn.cangshuo.delta.Api.require;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.WeChatSettlementWire.Action;
import static java.nio.charset.StandardCharsets.UTF_8;

/** All source data comes from the original child. Never route through the currently active merchant. */
final class WeChatOriginal {
    private WeChatOriginal() {}
    static final String SOURCE=WeChatBillCheck.SOURCE+"""
        JOIN wx_pay_member m ON m.club_id=a.club_id AND m.action_id=a.action_id
        JOIN wx_pay_group g ON g.club_id=m.club_id AND g.group_no=m.group_no
        JOIN pay_config_version v ON v.club_id=c.club_id AND v.channel=c.channel AND v.config_version=c.config_version
        JOIN club_tenant t ON t.club_id=a.club_id
        """;
    static final String VALID=WeChatBillCheck.EVIDENCE+"""
        AND t.is_official_demo=0 AND g.state='PAID' AND r.outcome='PAID'
        AND v.state IN ('ACTIVE','RETIRED') AND v.is_verified=1 AND v.operator_id<>v.reviewer_id
        AND BINARY v.receiver_ref=BINARY a.sub_mchid AND BINARY v.app_ref=BINARY a.app_id
        AND g.config_version=a.config_version AND g.sp_mchid=a.sp_mchid AND g.buyer_id=a.buyer_id
        AND EXISTS(SELECT 1 FROM wx_pay_proof z WHERE z.club_id=g.club_id AND z.group_no=g.group_no AND z.outcome='PAID')
        AND NOT EXISTS(SELECT 1 FROM wx_app_attempt prior JOIN wx_app_review late USING(club_id,action_id)
            WHERE prior.club_id=o.club_id AND prior.order_id=o.order_id)
        AND NOT EXISTS(SELECT 1 FROM wx_settlement_observation q
            WHERE q.club_id=a.club_id AND q.order_id=a.order_id GROUP BY q.action_id
            HAVING COUNT(DISTINCT q.result_digest)>1 OR MAX(q.outcome='CONFLICT')=1)
        AND NOT EXISTS(SELECT 1 FROM wx_pay_member other
            LEFT JOIN wx_app_dispatch sibling USING(club_id,action_id)
            LEFT JOIN wx_app_review review USING(club_id,action_id)
            WHERE other.club_id=m.club_id AND other.group_no=m.group_no AND
               (review.action_id IS NOT NULL OR sibling.action_id IS NULL OR sibling.state<>'PAID_EVIDENCE'
                OR sibling.conflict_digest IS NOT NULL))
        """;

    static void parent(Db db,long club,long order) {
        require(db.isolated(true) && db.find("SELECT 1 "+SOURCE+" WHERE a.club_id=? AND a.order_id=? "+
            VALID+" FOR UPDATE",club,order)!=null,40907);
    }

    static Action lock(Db db,WeChatAppJournal.Profile profile,Map<String,Object> f,Map<String,Object> o) {
        long club=profile.club(),order=num(o,"order_id"),id=num(f,"action_id"),total=num(o,"pay_amount_cents");
        var source=db.find("""
            SELECT a.app_id,a.action_id,TIMESTAMPDIFF(SECOND,'1970-01-01',r.paid_at) paid
            """+SOURCE+"""
            WHERE a.club_id=? AND a.order_id=? AND a.config_version=?
              AND BINARY a.sp_mchid=BINARY ? AND BINARY v.credential_ref=BINARY ?
            """+VALID+" FOR UPDATE",club,order,profile.version(),profile.spMerchant(),profile.credentialRef());
        require(source!=null && club==num(o,"club_id") && order==num(f,"order_id") && club==num(f,"club_id")
            && profile.version()==num(f,"config_version") && "WECHAT_ISV_PS".equals(f.get("channel"))
            && "CNY".equals(f.get("currency")),40907);
        String kind=(String)f.get("kind"),no=(String)f.get("biz_no"),parent=(String)f.get("parent_no"),
            sub=(String)f.get("receiver_ref"),transaction=(String)o.get("channel_trade_no");
        long amount=num(f,"amount_cents"),refund=0,unfreeze=0;
        require(sub.equals(o.get("sub_mchid")) && sub.matches("[0-9]{8,12}") && !sub.equals(profile.spMerchant())
            && no.matches("[RSC][0-9]{1,19}") && transaction.matches("[0-9]{1,32}") && f.get("channel_no")==null,40907);
        String digest=WeChatV3.digest(new WeChatIsv.Instruction(kind,no,amount,profile.version(),sub,parent)
            .toString().getBytes(UTF_8));
        require(digest.equals(HexFormat.of().formatHex((byte[])f.get("request_digest"))),40907);
        boolean customer=kind.equals("CUSTOMER_REFUND"),back=kind.equals("COMMISSION_RETURN");
        String providerSplit=null;
        if(!back) require(o.get("paid_attempt_no").equals(parent),40907);
        if(customer || back) {
            var r=db.one("""
                SELECT r.* FROM refund_leg l JOIN trd_order_refund r USING(club_id,order_id,refund_id)
                WHERE l.club_id=? AND l.order_id=? AND l.action_id=? AND l.leg=? AND r.refund_mode='ONLINE_ORIGINAL'
                FOR UPDATE
                """,club,order,id,kind);
            refund=num(r,"refund_id");
            require(no.equals((customer?"R":"C")+refund) && amount>0,40907);
            if(customer) {
                require("PROCESSING_ONLINE".equals(r.get("refund_status")) && num(r,"refund_amount_cents")==amount
                    && num(o,"refund_pending_cents")>=amount && (!"PENDING".equals(o.get("settled_status"))
                        || o.get("wx_share_after")!=null && db.find("""
                            SELECT 1 FROM trd_wechat_profit_sharing WHERE club_id=? AND order_id=? FOR UPDATE
                            """,club,order)==null),40907);
                if("READY".equals(f.get("state"))) {
                    reviewer(db,club,order,num(r,"cs_reviewer_staff_id"),"refund.review");
                    reviewer(db,club,order,num(r,"manager_approver_staff_id"),"refund.approve");
                }
            } else {
                require("SUCCEEDED".equals(r.get("refund_status")) && db.find("""
                    SELECT 1 FROM refund_leg l JOIN wx_settlement_proof z USING(club_id,order_id,action_id)
                    WHERE l.club_id=? AND l.order_id=? AND l.refund_id=? AND l.leg='CUSTOMER_REFUND'
                      AND z.outcome='SUCCESS' AND z.payment_id=? AND z.amount_cents=?
                    """,club,order,refund,source.get("action_id"),r.get("refund_amount_cents"))!=null,40907);
            }
        }
        if(!customer) {
            var p=db.one("""
                SELECT * FROM trd_wechat_profit_sharing WHERE club_id=? AND order_id=? FOR UPDATE
                """,club,order);
            long base=num(p,"split_base_pay_cents"),cash=num(p,"actual_split_cents"),rebate=num(p,"rebate_offset_cents");
            require(sub.equals(p.get("sub_mchid")) && transaction.equals(p.get("wx_transaction_id"))
                && num(p,"snapshot_fee_rate_bps")==num(o,"platform_fee_rate_bps")
                && num(p,"planned_split_cents")==Money.fee(base,num(o,"platform_fee_rate_bps")),40907);
            if(back) {
                providerSplit=(String)p.get("wx_order_id");
                require(parent.equals(p.get("out_order_no")) && "SUCCESS".equals(p.get("ps_status"))
                    && providerSplit.matches("[0-9]{1,64}") && num(p,"returned_split_cents")+amount<=cash
                    && db.find("""
                        SELECT 1 FROM wx_settlement_proof WHERE club_id=? AND order_id=? AND payment_id=?
                        AND action_no=? AND provider_no=? AND kind='SPLIT_AND_UNFREEZE' AND outcome='SUCCESS'
                        AND amount_cents=?
                        """,club,order,source.get("action_id"),parent,providerSplit,cash)!=null,40907);
                long reserved=db.number("""
                    SELECT COALESCE(SUM(amount_cents),0) FROM fin_action WHERE club_id=? AND order_id=?
                    AND kind='COMMISSION_RETURN'
                    """,club,order);
                require(reserved==Money.cumulative(base,cash,rebate,base-total+num(o,"refunded_online_cents")).cash(),40907);
            } else {
                require(kind.equals(amount>0?"SPLIT_AND_UNFREEZE":"UNFREEZE") && no.equals("S"+order)
                    && no.equals(p.get("out_order_no")) && "WAIT_SPLIT".equals(p.get("ps_status"))
                    && "PENDING".equals(o.get("settled_status")) && num(o,"refund_pending_cents")==0
                    && base==total-num(o,"refunded_online_cents") && amount+rebate==num(p,"planned_split_cents"),40907);
                if("READY".equals(f.get("state"))) {
                    String conditions=Settlement.UNDISPUTED.replace("AND f.state IN","AND f.action_id<>? AND f.state IN");
                    require(db.find("""
                        SELECT 1 FROM trd_order o WHERE o.club_id=? AND o.order_id=? AND o.order_status='COMPLETED'
                          AND o.wx_share_after<=UTC_TIMESTAMP(3)
                        """+conditions+" FOR UPDATE",club,order,id)!=null,40907);
                }
                unfreeze=base-amount;
            }
        }
        return new Action(club,id,order,num(source,"action_id"),refund,kind,no,parent,transaction,
            (String)source.get("app_id"),sub,providerSplit,total,amount,unfreeze,num(source,"paid"),digest);
    }

    // Bound read hints use this exact same independence predicate as the
    // authoritative transaction; only the writer adds the row lock.
    static final String REVIEWER="""
        SELECT st.user_id FROM club_staff st JOIN club_staff_role_rel sr USING(club_id,staff_id)
        JOIN club_role r USING(club_id,role_id) JOIN usr_account u ON u.user_id=st.user_id
        JOIN trd_order o ON o.club_id=st.club_id AND o.order_id=%s
        WHERE st.club_id=%s AND st.staff_id=%s AND st.staff_status='ACTIVE' AND u.account_status='ACTIVE'
          AND st.user_id<>o.customer_user_id AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE(%s))
          AND NOT EXISTS(SELECT 1 FROM club_player_profile p LEFT JOIN order_player x
            ON x.club_id=p.club_id AND x.player_profile_id=p.player_profile_id AND x.order_id=o.order_id
            WHERE p.club_id=st.club_id AND p.user_id=st.user_id AND (p.player_profile_id=o.primary_player_profile_id
                OR x.state IN ('SERVING','REPLACED','COMPLETED')))
          AND NOT EXISTS(SELECT 1 FROM player_team_member tm WHERE tm.club_id=st.club_id
            AND tm.order_id=o.order_id AND tm.user_id=st.user_id AND tm.status IN ('SERVING','REPLACED','COMPLETED'))
        """;

    static void reviewer(Db db,long club,long order,long staff,String permission) {
        require(db.find(REVIEWER.formatted("?","?","?","?")+" LIMIT 1 FOR SHARE",order,club,staff,permission)!=null,40302);
    }
}
