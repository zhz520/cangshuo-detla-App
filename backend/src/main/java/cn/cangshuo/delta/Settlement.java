package cn.cangshuo.delta;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@Service
class Settlement {
    private final Session s;
    private final Db db;
    private final Trade trade;
    Settlement(Session s,Db db,Trade trade){ this.s=s; this.db=db; this.trade=trade; }

    private void discount(long oid,long rid,String kind,long availableDelta,long reservedDelta) {
        var wallet=db.one("SELECT * FROM club_fee_rebate_account WHERE club_id=? FOR UPDATE",s.club());
        long available=num(wallet,"available_rebate_cents"), reserved=num(wallet,"reserved_rebate_cents");
        long after=Math.addExact(available,availableDelta), held=Math.addExact(reserved,reservedDelta);
        require(after>=0 && held>=0,40907);
        long used= Math.subtractExact(num(wallet,"total_rebate_used_cents"),availableDelta+reservedDelta);
        db.update("""
            INSERT INTO club_fee_rebate_ledger(club_id,seq,ledger_id,biz_type,ref_order_id,ref_refund_id,idempotency_key,
              avail_delta_cents,avail_before_cents,avail_after_cents,reserved_delta_cents,reserved_before_cents,reserved_after_cents)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,s.club(),num(wallet,"version")+1,id(),kind,oid,rid,kind+":"+oid+":"+rid,
            availableDelta,available,after,reservedDelta,reserved,held);
        db.update("""
            UPDATE club_fee_rebate_account SET available_rebate_cents=?,reserved_rebate_cents=?,
            total_rebate_used_cents=?,version=version+1 WHERE club_id=?
            """,after,held,used,s.club());
    }

    // 只有本地隔离适配器可同步确认。真实网络动作必须待验签通知或查单，不能把受理当成到账。
    private boolean confirmed(long aid) {
        return db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=? AND action_id=? AND state='SUCCESS'",s.club(),aid)==1;
    }

    @Transactional
    public Map<String,Object> settle(long oid) {
        var o=trade.order(oid,true);
        require("WAIT_CONFIRM".equals(o.get("order_status")) && o.get("paid_at")!=null &&
            "UNSETTLED".equals(o.get("settled_status")) && num(o,"refund_pending_cents")==0,40907);
        long paid=num(o,"pay_amount_cents"),base=paid-num(o,"refunded_online_cents");
        long rate=num(o,"platform_fee_rate_bps"),fee=Money.fee(base,rate);
        long rebate=Math.min(fee,db.number("SELECT available_rebate_cents FROM club_fee_rebate_account WHERE club_id=? FOR UPDATE",s.club()));
        long cash=fee-rebate;
        String no="S"+oid;
        if(rebate>0) discount(oid,0,"SPLIT_RESERVE",-rebate,rebate);
        long aid=trade.action(o,cash==0?"UNFREEZE":"SPLIT_AND_UNFREEZE",no,o.get("paid_attempt_no").toString(),cash,false);
        boolean done=confirmed(aid);
        db.update("""
            INSERT INTO trd_wechat_profit_sharing(ps_id,club_id,order_id,order_no,sub_mchid,wx_transaction_id,out_order_no,
            order_pay_amount_cents,split_base_pay_cents,snapshot_fee_rate_bps,planned_split_cents,rebate_offset_cents,
            actual_split_cents,ps_status,freeze_expire_at,split_completed_at)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,DATE_ADD(?,INTERVAL 30 DAY),?)
            """,id(),s.club(),oid,o.get("order_no"),o.get("sub_mchid"),o.get("channel_trade_no"),no,paid,base,rate,
            fee,rebate,done?cash:0,done?"SUCCESS":"WAIT_SPLIT",o.get("paid_at"),done?db.jdbcTime():null);
        if(done) {
            if(rebate>0) discount(oid,0,"SPLIT_CONFIRM_USE",0,-rebate);
            promotion(oid,0,cash);
            for(var assignment:db.list("""
                 SELECT player_profile_id,share_bps FROM order_player WHERE club_id=? AND order_id=? AND state='SERVING' FOR UPDATE
                 """,s.club(),oid)) {
                long player=num(assignment,"player_profile_id"),rateBps=num(assignment,"share_bps");
                long earned=Money.fee(base,rateBps);
                db.update("INSERT INTO player_earning(club_id,order_id,player_profile_id,rate_bps,earned_cents) VALUES(?,?,?,?,?)",
                    s.club(),oid,player,rateBps,earned);
                db.update("""
                    UPDATE club_player_profile SET withdrawable_cents=withdrawable_cents+?,paid_order_count=paid_order_count+1
                    WHERE club_id=? AND player_profile_id=?
                    """,earned,s.club(),player);
            }
            db.update("UPDATE order_player SET state='COMPLETED' WHERE club_id=? AND order_id=? AND state='SERVING'",s.club(),oid);
        }
        db.update("""
            UPDATE trd_order SET order_status='COMPLETED',completed_at=UTC_TIMESTAMP(3),settled_status=?
            WHERE club_id=? AND order_id=?
            """,done?"SETTLED":"PENDING",s.club(),oid);
        return Map.of("orderId",oid,"orderStatus","COMPLETED","settled",done);
    }

    Object apply(long oid,TradeController.Refund body) {
        var o=trade.order(oid,true);
        require(o.get("paid_at")!=null && o.get("paid_attempt_no")!=null,40907);
        require(body.amountCents()<=num(o,"pay_amount_cents")-num(o,"refunded_online_cents")-num(o,"refund_pending_cents"),40905);
        long rid=id();
        db.update("""
            INSERT INTO trd_order_refund(refund_id,club_id,refund_no,order_id,customer_user_id,refund_amount_cents,reason_category,reason_detail)
            VALUES(?,?,?,?,?,?,'PLAYER_REQUEST',?)
            """,rid,s.club(),"R"+rid,oid,s.user(),body.amountCents(),body.reason());
        return status(rid,true);
    }

    Object status(long rid,boolean buyer) {
        var data=db.one("""
            SELECT refund_id refundId,order_id orderId,refund_amount_cents amountCents,refund_status status,
                platform_fee_return_cents returnedFeeCents FROM trd_order_refund
            WHERE club_id=? AND refund_id=? AND (?=0 OR customer_user_id=?)
            """,s.club(),rid,buyer?1:0,s.viewer());
        data.put("legs",db.list("""
            SELECT l.leg,f.biz_no businessNo,f.state,f.amount_cents amountCents FROM refund_leg l
            JOIN fin_action f USING(club_id,order_id,action_id) WHERE l.club_id=? AND l.refund_id=? ORDER BY l.leg
            """,s.club(),rid));
        return data;
    }

    Object review(long rid,boolean terminal,boolean approve) {
        var refund=db.one("SELECT * FROM trd_order_refund WHERE club_id=? AND refund_id=? FOR UPDATE",s.club(),rid);
        require(num(refund,"customer_user_id")!=s.user(),40302);
        if(!terminal) {
            require("WAIT_CS_REVIEW".equals(refund.get("refund_status")),40907);
            db.update("UPDATE trd_order_refund SET cs_reviewer_staff_id=?,refund_status=? WHERE club_id=? AND refund_id=?",
                s.staff(),approve?"WAIT_MANAGER_APPROVE":"REJECTED",s.club(),rid);
        } else {
            require("WAIT_MANAGER_APPROVE".equals(refund.get("refund_status")),40907);
            require(num(refund,"cs_reviewer_staff_id")!=s.staff(),40905);
            long oid=num(refund,"order_id");
            var o=trade.order(oid,false);
            require(!"PENDING".equals(o.get("settled_status")),40907);
            // 触发器在同一行锁下占额，超额整笔回滚。严禁绕过该状态迁移直接发退款。
            db.update("UPDATE trd_order_refund SET manager_approver_staff_id=?,refund_status=? WHERE club_id=? AND refund_id=?",
                s.staff(),approve?"PROCESSING_ONLINE":"REJECTED",s.club(),rid);
            if(approve) {
                long amount=num(refund,"refund_amount_cents");
                long aid=leg(o,rid,"CUSTOMER_REFUND",amount,o.get("paid_attempt_no").toString());
                if(confirmed(aid)) customerPaid(o,rid,amount);
            }
        }
        return status(rid,false);
    }

    private long leg(Map<String,Object> order,long rid,String kind,long amount,String parent) {
        long aid=trade.action(order,kind,kind+":"+rid,parent,amount,"REBATE_RETURN".equals(kind));
        db.update("INSERT INTO refund_leg(club_id,order_id,refund_id,leg,action_id) VALUES(?,?,?,?,?)",
            s.club(),order.get("order_id"),rid,kind,aid);
        return aid;
    }

    private void customerPaid(Map<String,Object> o,long rid,long amount) {
        long oid=num(o,"order_id"),net=num(o,"pay_amount_cents")-num(o,"refunded_online_cents")-amount;
        var ps=db.find("SELECT * FROM trd_wechat_profit_sharing WHERE club_id=? AND order_id=? FOR UPDATE",s.club(),oid);
        long returned=0;
        if(ps!=null) {
            long base=num(ps,"split_base_pay_cents"),cash=num(ps,"actual_split_cents");
            var target=Money.cumulative(base,cash,num(ps,"rebate_offset_cents"),base-net);
            long prior=db.number("""
                SELECT COALESCE(SUM(f.amount_cents),0) FROM fin_action f JOIN refund_leg l USING(club_id,order_id,action_id)
                WHERE f.club_id=? AND f.order_id=? AND l.leg='COMMISSION_RETURN'
                """,s.club(),oid);
            long cashDelta=target.cash()-prior,discountDelta=target.discount()-num(ps,"returned_rebate_cents");
            long actual=0;
            String parent=ps.get("out_order_no").toString();
            if(cashDelta>0 && confirmed(leg(o,rid,"COMMISSION_RETURN",cashDelta,parent))) actual=cashDelta;
            if(discountDelta>0) {
                leg(o,rid,"REBATE_RETURN",discountDelta,parent);
                discount(oid,rid,"ONLINE_REFUND_RETURN",discountDelta,0);
            }
            db.update("""
                UPDATE trd_wechat_profit_sharing SET returned_split_cents=returned_split_cents+?,
                returned_rebate_cents=returned_rebate_cents+? WHERE club_id=? AND order_id=?
                """,actual,discountDelta,s.club(),oid);
            returned=actual+discountDelta;
            if(actual>0) promotion(oid,rid,cash-num(ps,"returned_split_cents")-actual);
        }
        db.update("""
            UPDATE trd_order_refund SET refund_status='SUCCEEDED',platform_fee_return_cents=?,channel_refund_no=?
            WHERE club_id=? AND refund_id=?
            """,returned,"CUSTOMER_REFUND:"+rid,s.club(),rid);
        if(net==0) {
            db.update("UPDATE order_player SET state='REPLACED' WHERE club_id=? AND order_id=? AND state='SERVING'",s.club(),oid);
            db.update("UPDATE trd_order SET order_status='REFUNDED' WHERE club_id=? AND order_id=?",s.club(),oid);
        }
        for(var e:db.list("SELECT * FROM player_earning WHERE club_id=? AND order_id=? FOR UPDATE",s.club(),oid)) {
            long player=num(e,"player_profile_id");
            long due=num(e,"earned_cents")-Money.fee(net,num(e,"rate_bps"))-num(e,"recovered_cents");
            long available=db.number("SELECT withdrawable_cents FROM club_player_profile WHERE club_id=? AND player_profile_id=? FOR UPDATE",
                s.club(),player);
            long recovery=Math.min(available,due);
            db.update("UPDATE club_player_profile SET withdrawable_cents=withdrawable_cents-? WHERE club_id=? AND player_profile_id=?",
                recovery,s.club(),player);
            db.update("""
                UPDATE player_earning SET recovered_cents=recovered_cents+?,recovery_due_cents=?
                WHERE club_id=? AND order_id=? AND player_profile_id=?
                """,recovery,due-recovery,s.club(),oid,player);
        }
        if(o.get("attribution_cs_staff_id")!=null) {
            trade.performance(oid,o.get("attribution_cs_staff_id"),o.get("attribution_lock_id"),-amount,rid);
            db.update("UPDATE cs_boss_lock_record SET matched_pay_cents=matched_pay_cents-? WHERE club_id=? AND lock_id=?",
                amount,s.club(),o.get("attribution_lock_id"));
        }
    }

    private void promotion(long oid,long rid,long netCash) {
        if(rid==0) {
            var promoter=db.find("""
                SELECT p.promoter_id,COALESCE(p.custom_share_of_fee_bps,l.share_of_platform_fee_bps) rate
                FROM club_tenant t JOIN plat_promoter p USING(promoter_id) JOIN plat_promoter_level l USING(level_id)
                WHERE t.club_id=? AND p.promoter_status='ACTIVE' AND p.user_id<>t.owner_user_id AND p.linked_club_id<>t.club_id
                AND (t.promoter_bind_is_lifetime=1 OR t.promoter_bind_expire_at>UTC_TIMESTAMP(3))
                """,s.club());
            if(promoter==null || netCash==0) return;
            long rate=num(promoter,"rate");
            recordPromotion(oid,0,num(promoter,"promoter_id"),rate,netCash,"FEE_SETTLED_EARN",Money.fee(netCash,rate));
            return;
        }
        var prior=db.find("""
            SELECT promoter_id,snapshot_share_bps,
              SUM(IF(event_type IN ('FEE_SETTLED_EARN','ONLINE_REFUND_CLAWBACK'),commission_delta_cents,0)) earned,
              SUM(IF(event_type IN ('COMPLIANCE_PENALTY_CLAWBACK','PENALTY_RELEASE_ON_REFUND'),-commission_delta_cents,0)) penalty
            FROM fin_promoter_commission_ledger WHERE club_id=? AND order_id=? GROUP BY promoter_id,snapshot_share_bps
            """,s.club(),oid);
        if(prior==null) return;
        long rate=num(prior,"snapshot_share_bps"),pid=num(prior,"promoter_id"),target=Money.fee(netCash,rate);
        long release=Math.max(0,num(prior,"penalty")-target);
        recordPromotion(oid,rid,pid,rate,netCash,"ONLINE_REFUND_CLAWBACK",target-num(prior,"earned"));
        if(release>0) recordPromotion(oid,rid,pid,rate,release,"PENALTY_RELEASE_ON_REFUND",release);
    }
    private void recordPromotion(long oid,long rid,long pid,long rate,long base,String event,long delta) {
        if(delta==0)return;
        db.update("""
            INSERT INTO fin_promoter_commission_ledger(comm_id,promoter_id,club_id,order_id,refund_id,event_type,
                platform_net_fee_base_cents,snapshot_share_bps,commission_delta_cents,settle_month,idempotency_key)
            VALUES(?,?,?,?,?,?,?,?,?,DATE_FORMAT(UTC_TIMESTAMP()+INTERVAL 8 HOUR,'%Y-%m'),?)
            """,id(),pid,s.club(),oid,rid,event,base,rate,delta,event+":"+(rid==0?oid:rid));
    }
}
