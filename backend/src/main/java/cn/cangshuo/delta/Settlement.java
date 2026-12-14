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
    private final PlatformPromotion.Calendar periods;
    Settlement(Session s,Db db,Trade trade,Optional<PlatformPromotion.Calendar> periods){
        this.s=s; this.db=db; this.trade=trade;
        this.periods=periods.orElse(()->java.time.YearMonth.from(db.jdbcTime().plusHours(8)));
    }

    private void discount(long club,long oid,long rid,String kind,long availableDelta,long reservedDelta) {
        var wallet=db.one("SELECT * FROM club_fee_rebate_account WHERE club_id=? FOR UPDATE",club);
        long available=num(wallet,"available_rebate_cents"), reserved=num(wallet,"reserved_rebate_cents");
        long after=Math.addExact(available,availableDelta), held=Math.addExact(reserved,reservedDelta);
        require(after>=0 && held>=0,40907);
        long used= Math.subtractExact(num(wallet,"total_rebate_used_cents"),availableDelta+reservedDelta);
        db.update("""
            INSERT INTO club_fee_rebate_ledger(club_id,seq,ledger_id,biz_type,ref_order_id,ref_refund_id,idempotency_key,
              avail_delta_cents,avail_before_cents,avail_after_cents,reserved_delta_cents,reserved_before_cents,reserved_after_cents)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,club,num(wallet,"version")+1,id(),kind,oid,rid,kind+":"+oid+":"+rid,
            availableDelta,available,after,reservedDelta,reserved,held);
        db.update("""
            UPDATE club_fee_rebate_account SET available_rebate_cents=?,reserved_rebate_cents=?,
            total_rebate_used_cents=?,version=version+1 WHERE club_id=?
            """,after,held,used,club);
    }

    // 只有本地隔离适配器可同步确认。真实网络动作必须待验签通知或查单，不能把受理当成到账。
    private boolean confirmed(long club,long aid) {
        return db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=? AND action_id=? AND state='SUCCESS'",club,aid)==1;
    }

    // Both manual and timed acceptance re-check this under the order lock.
    // A completed partial refund is not an open dispute: settle the net base.
    static final String NO_DISPUTE="""
          AND o.refund_pending_cents=0
          AND NOT EXISTS (SELECT 1 FROM trd_order_refund r WHERE r.club_id=o.club_id AND r.order_id=o.order_id
                          AND r.refund_status IN ('WAIT_CS_REVIEW','WAIT_MANAGER_APPROVE','PROCESSING_ONLINE'))
          AND NOT EXISTS (SELECT 1 FROM order_complaint c WHERE c.club_id=o.club_id AND c.order_id=o.order_id AND c.state<>'CLOSED')
          AND NOT EXISTS (SELECT 1 FROM player_replacement r WHERE r.club_id=o.club_id AND r.pending_order=o.order_id)
          AND NOT EXISTS (SELECT 1 FROM fin_action f WHERE f.club_id=o.club_id AND f.order_id=o.order_id
                          AND f.state IN ('READY','SENT','UNKNOWN','DISPUTED'))
        """;

    static final String UNDISPUTED=NO_DISPUTE+" AND o.refunded_online_cents<o.pay_amount_cents ";

    @Transactional
    public Map<String,Object> settle(long oid) {
        return settleLocked(s.club(),trade.order(oid,true));
    }

    // Both callers hold the tenant order row in their own transaction. No request
    // state is used below; only the isolated adapter can confirm synchronously.
    Map<String,Object> settleLocked(long club,Map<String,Object> o) {
        long oid=num(o,"order_id");
        require(num(o,"club_id")==club && o.get("paid_attempt_no")!=null,40907);
        require("WAIT_CONFIRM".equals(o.get("order_status")) && o.get("paid_at")!=null &&
            "UNSETTLED".equals(o.get("settled_status")) && num(o,"refund_pending_cents")==0,40907);
        require(db.find("SELECT 1 FROM trd_order o WHERE o.club_id=? AND o.order_id=? "+UNDISPUTED,club,oid)!=null,40907);
        var team=db.find("SELECT pool_bps,status FROM player_team WHERE club_id=? AND order_id=? AND trade_id=order_id FOR UPDATE",club,oid);
        var assignments=db.list("""
            SELECT player_profile_id,share_bps FROM order_player WHERE club_id=? AND order_id=?
              AND state IN ('SERVING','REPLACED') AND share_bps>0 ORDER BY player_profile_id FOR UPDATE
            """,club,oid);
        long[] rates=assignments.stream().mapToLong(a->num(a,"share_bps")).toArray();
        if(team!=null) require("ACTIVE".equals(team.get("status")) && Arrays.stream(rates).sum()==num(team,"pool_bps"),40907);
        long paid=num(o,"pay_amount_cents"),base=paid-num(o,"refunded_online_cents");
        long[] shares=Money.shares(base,rates);
        boolean local=trade.channel() instanceof LocalIsv;
        java.time.LocalDateTime releaseAt=null;
        if(!local) {
            WeChatOriginal.parent(db,club,oid);
            var policy=db.one("SELECT settle_hold_days FROM club_tenant WHERE club_id=? FOR SHARE",club);
            require(policy.get("settle_hold_days")!=null,40907);
            long days=num(policy,"settle_hold_days");
            long seconds=observation.seconds(days);
            require(days>=1 && days<=24 && seconds>0 && seconds<=days*86400,40907);
            releaseAt=db.jdbcTime().plusSeconds(seconds);
        }
        boolean done=local && confirmed(club,reserveSplit(club,o));
        for(int i=0;i<assignments.size();i++) {
            long player=num(assignments.get(i),"player_profile_id");
            db.update("INSERT INTO player_earning(club_id,order_id,player_profile_id,rate_bps,earned_cents) VALUES(?,?,?,?,?)",
                club,oid,player,rates[i],shares[i]);
            db.update("""
                UPDATE club_player_profile SET withdrawable_cents=withdrawable_cents+?,
                  pending_settle_cents=pending_settle_cents+?,paid_order_count=paid_order_count+1
                WHERE club_id=? AND player_profile_id=?
                """,done?offsetDebt(club,player,oid,shares[i]):0,done?0:shares[i],club,player);
        }
        if(!local) WeChatHold.capture(db,club,oid,base);
        db.update("UPDATE order_player SET state='COMPLETED' WHERE club_id=? AND order_id=? AND state='SERVING'",club,oid);
        releaseTeam(club,oid);
        db.update("""
            UPDATE trd_order SET order_status='COMPLETED',completed_at=UTC_TIMESTAMP(3),settled_status=?,wx_share_after=?
            WHERE club_id=? AND order_id=?
            """,done?"SETTLED":"PENDING",releaseAt,club,oid);
        return Map.of("orderId",oid,"orderStatus","COMPLETED","settled",done);
    }

    // The observation interval is independent of the auto-accept deadline.
    // Tests may compress time only on an isolated local partner route.
    interface Observation { long seconds(long days); }
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private Observation observation=days->Math.multiplyExact(days,86400L);

    long reserveSplit(long club,Map<String,Object> o) {
        long oid=num(o,"order_id"),paid=num(o,"pay_amount_cents"),base=paid-num(o,"refunded_online_cents");
        long rate=num(o,"platform_fee_rate_bps"),fee=Money.fee(base,rate);
        long rebate=Math.min(fee,db.number("SELECT available_rebate_cents FROM club_fee_rebate_account WHERE club_id=? FOR UPDATE",club));
        long cash=fee-rebate;
        String no="S"+oid;
        if(rebate>0) discount(club,oid,0,"SPLIT_RESERVE",-rebate,rebate);
        long aid=trade.splitAction(club,o,cash);
        boolean done=confirmed(club,aid);
        db.update("""
            INSERT INTO trd_wechat_profit_sharing(ps_id,club_id,order_id,order_no,sub_mchid,wx_transaction_id,out_order_no,
            order_pay_amount_cents,split_base_pay_cents,snapshot_fee_rate_bps,planned_split_cents,rebate_offset_cents,
            actual_split_cents,ps_status,freeze_expire_at,split_completed_at)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,DATE_ADD(?,INTERVAL 30 DAY),?)
            """,id(),club,oid,o.get("order_no"),o.get("sub_mchid"),o.get("channel_trade_no"),no,paid,base,rate,
            fee,rebate,done?cash:0,done?"SUCCESS":"WAIT_SPLIT",o.get("paid_at"),done?db.jdbcTime():null);
        if(done) {
            if(rebate>0) discount(club,oid,0,"SPLIT_CONFIRM_USE",0,-rebate);
            promotion(club,oid,0,cash);
        }
        return aid;
    }

    private void releaseTeam(long club,long oid) {
        if(db.update("""
            UPDATE player_team SET status='RELEASED' WHERE club_id=? AND trade_id=? AND status<>'RELEASED'
            """,club,oid)==0) return;
        db.update("""
            UPDATE player_team_member SET status=IF(status='SERVING','COMPLETED','CANCELLED')
            WHERE club_id=? AND order_id=? AND status IN ('SERVING','INVITED','ACCEPTED')
            """,club,oid);
        db.update("""
            UPDATE player_replacement SET status='STALE' WHERE club_id=? AND order_id=? AND status='PENDING'
            """,club,oid);
    }

    private void refundWindow(long order) {
        require(db.find("""
            SELECT 1 FROM trd_order WHERE club_id=? AND order_id=? AND paid_at<=UTC_TIMESTAMP(3)
              AND paid_at>UTC_TIMESTAMP(3)-INTERVAL 1 YEAR FOR SHARE
            """,s.club(),order)!=null,40907);
    }

    Object apply(long oid,TradeController.Refund body) {
        var o=trade.order(oid,true);
        require(o.get("paid_at")!=null && o.get("paid_attempt_no")!=null,40907);
        refundWindow(oid);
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

    Object review(long rid,boolean terminal,boolean approve,Long responsiblePlayerId,String reason) {
        require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' FOR UPDATE",s.club())!=null,40302);
        var refund=db.one("SELECT * FROM trd_order_refund WHERE club_id=? AND refund_id=? FOR UPDATE",s.club(),rid);
        require(num(refund,"customer_user_id")!=s.user(),40302);
        long oid=num(refund,"order_id");
        var o=trade.order(oid,false);
        if(approve) refundWindow(oid);
        WeChatOriginal.reviewer(db,s.club(),oid,s.staff(),terminal?"refund.approve":"refund.review");
        if(terminal && approve && refund.get("cs_reviewer_staff_id")!=null)
            WeChatOriginal.reviewer(db,s.club(),oid,num(refund,"cs_reviewer_staff_id"),"refund.review");
        if(!terminal) {
            require("WAIT_CS_REVIEW".equals(refund.get("refund_status")),40907);
            MerchantResponsibility.review(db,s,oid,rid,false,approve,responsiblePlayerId,reason);
            db.update("UPDATE trd_order_refund SET cs_reviewer_staff_id=?,refund_status=? WHERE club_id=? AND refund_id=?",
                s.staff(),approve?"WAIT_MANAGER_APPROVE":"REJECTED",s.club(),rid);
        } else {
            require("WAIT_MANAGER_APPROVE".equals(refund.get("refund_status")),40907);
            require(num(refund,"cs_reviewer_staff_id")!=s.staff(),40905);
            if(approve && "PENDING".equals(o.get("settled_status")))
                require(o.get("wx_share_after")!=null && db.find("""
                    SELECT 1 FROM trd_wechat_profit_sharing WHERE club_id=? AND order_id=? FOR UPDATE
                    """,s.club(),oid)==null,40907);
            MerchantResponsibility.review(db,s,oid,rid,true,approve,responsiblePlayerId,reason);
            // 触发器在同一行锁下占额，超额整笔回滚。严禁绕过该状态迁移直接发退款。
            db.update("UPDATE trd_order_refund SET manager_approver_staff_id=?,refund_status=? WHERE club_id=? AND refund_id=?",
                s.staff(),approve?"PROCESSING_ONLINE":"REJECTED",s.club(),rid);
            if(approve) {
                long amount=num(refund,"refund_amount_cents");
                if(!(trade.channel() instanceof LocalIsv)) WeChatOriginal.parent(db,s.club(),oid);
                long aid=leg(o,rid,"CUSTOMER_REFUND",amount,o.get("paid_attempt_no").toString());
                if(confirmed(s.club(),aid)) customerPaid(o,rid,amount,"CUSTOMER_REFUND:"+rid);
            }
        }
        return status(rid,false);
    }

    private long leg(Map<String,Object> order,long rid,String kind,long amount,String parent) {
        long club=num(order,"club_id");
        boolean internal="REBATE_RETURN".equals(kind);
        String no=internal || trade.channel() instanceof LocalIsv?kind+":"+rid:
            ("CUSTOMER_REFUND".equals(kind)?"R":"C")+rid;
        long aid=trade.actionForClub(club,order,kind,no,parent,amount,internal);
        db.update("INSERT INTO refund_leg(club_id,order_id,refund_id,leg,action_id) VALUES(?,?,?,?,?)",
            club,order.get("order_id"),rid,kind,aid);
        return aid;
    }

    // Called only after a verified terminal lookup, within the same transaction
    // as the proof, original instruction and order locks. No request session.
    void channelSuccess(Map<String,Object> o,String kind,long rid,long amount,String provider,
                        java.time.LocalDateTime completed) {
        long club=num(o,"club_id"),oid=num(o,"order_id");
        if("CUSTOMER_REFUND".equals(kind)) {
            customerPaid(o,rid,amount,provider);
            return;
        }
        var ps=db.one("SELECT * FROM trd_wechat_profit_sharing WHERE club_id=? AND order_id=? FOR UPDATE",club,oid);
        if("COMMISSION_RETURN".equals(kind)) {
            long net=num(ps,"actual_split_cents")-num(ps,"returned_split_cents")-amount;
            require(net>=0 && "SUCCESS".equals(ps.get("ps_status")),40907);
            db.update("""
                UPDATE trd_wechat_profit_sharing SET returned_split_cents=returned_split_cents+?
                WHERE club_id=? AND order_id=?
                """,amount,club,oid);
            promotion(club,oid,rid,net);
            return;
        }
        require("UNFREEZE".equals(kind) || "SPLIT_AND_UNFREEZE".equals(kind),40907);
        long rebate=num(ps,"rebate_offset_cents");
        require("PENDING".equals(o.get("settled_status")) && "WAIT_SPLIT".equals(ps.get("ps_status"))
            && amount+rebate==num(ps,"planned_split_cents"),40907);
        db.update("""
            UPDATE trd_wechat_profit_sharing SET actual_split_cents=?,ps_status='SUCCESS',wx_order_id=?,split_completed_at=?
            WHERE club_id=? AND order_id=?
            """,amount,provider,completed,club,oid);
        if(rebate>0) discount(club,oid,0,"SPLIT_CONFIRM_USE",0,-rebate);
        promotion(club,oid,0,amount);
        releaseEarnings(club,oid);
    }

    void releaseEarnings(long club,long oid) {
        for(var e:db.list("""
            SELECT player_profile_id,earned_cents FROM player_earning
            WHERE club_id=? AND order_id=? ORDER BY player_profile_id FOR UPDATE
            """,club,oid)) {
            long player=num(e,"player_profile_id"),gross=num(e,"earned_cents");
            long available=offsetDebt(club,player,oid,gross);
            require(db.update("""
                UPDATE club_player_profile SET withdrawable_cents=withdrawable_cents+?,
                  pending_settle_cents=pending_settle_cents-?
                WHERE club_id=? AND player_profile_id=? AND pending_settle_cents>=?
                """,available,gross,club,player,gross)==1,40907);
        }
        require(db.update("""
            UPDATE trd_order SET settled_status='SETTLED'
            WHERE club_id=? AND order_id=? AND settled_status='PENDING'
            """,club,oid)==1,40907);
    }

    private void customerPaid(Map<String,Object> o,long rid,long amount,String provider) {
        long club=num(o,"club_id");
        long oid=num(o,"order_id"),net=num(o,"pay_amount_cents")-num(o,"refunded_online_cents")-amount;
        var ps=db.find("SELECT * FROM trd_wechat_profit_sharing WHERE club_id=? AND order_id=? FOR UPDATE",club,oid);
        long returned=0;
        if(ps!=null) {
            long base=num(ps,"split_base_pay_cents"),cash=num(ps,"actual_split_cents");
            var target=Money.cumulative(base,cash,num(ps,"rebate_offset_cents"),base-net);
            long prior=db.number("""
                SELECT COALESCE(SUM(f.amount_cents),0) FROM fin_action f JOIN refund_leg l USING(club_id,order_id,action_id)
                WHERE f.club_id=? AND f.order_id=? AND l.leg='COMMISSION_RETURN'
                """,club,oid);
            long cashDelta=target.cash()-prior,discountDelta=target.discount()-num(ps,"returned_rebate_cents");
            require(cashDelta>=0 && discountDelta>=0 && "SUCCESS".equals(ps.get("ps_status")),40907);
            long actual=0;
            String parent=ps.get("out_order_no").toString();
            if(cashDelta>0 && confirmed(club,leg(o,rid,"COMMISSION_RETURN",cashDelta,parent))) actual=cashDelta;
            if(discountDelta>0) {
                leg(o,rid,"REBATE_RETURN",discountDelta,parent);
                discount(club,oid,rid,"ONLINE_REFUND_RETURN",discountDelta,0);
            }
            db.update("""
                UPDATE trd_wechat_profit_sharing SET returned_split_cents=returned_split_cents+?,
                returned_rebate_cents=returned_rebate_cents+? WHERE club_id=? AND order_id=?
                """,actual,discountDelta,club,oid);
            // The refund row is terminal and immutable. Record the target now, not the later receipt.
            returned=cashDelta+discountDelta;
            if(actual>0) promotion(club,oid,rid,cash-num(ps,"returned_split_cents")-actual);
        }
        db.update("""
            UPDATE trd_order_refund SET refund_status='SUCCEEDED',platform_fee_return_cents=?,channel_refund_no=?,refund_phase=?
            WHERE club_id=? AND refund_id=?
            """,returned,provider,ps==null?"PRE_SPLIT":"POST_SPLIT",club,rid);
        if(net==0) {
            releaseTeam(club,oid);
            db.update("UPDATE order_player SET state='REPLACED' WHERE club_id=? AND order_id=? AND state='SERVING'",club,oid);
            db.update("UPDATE trd_order SET order_status='REFUNDED' WHERE club_id=? AND order_id=?",club,oid);
        }
        if(ps!=null) recover(club,oid,rid,amount,net);
        else if("PENDING".equals(o.get("settled_status"))) WeChatHold.refund(db,club,oid,rid,amount,net);
        if(o.get("attribution_cs_staff_id")!=null) {
            Object lock=o.get("attribution_lock_id");
            db.update("""
                INSERT INTO cs_performance_ledger(perf_id,club_id,cs_staff_id,order_id,refund_id,lock_id,event_type,
                    amount_delta_cents,idempotency_key) VALUES(?,?,?,?,?,?,'REFUND_DEDUCT',?,?)
                """,id(),club,o.get("attribution_cs_staff_id"),oid,rid,lock==null?0L:lock,-amount,oid+":"+rid);
            if(lock!=null) db.update("UPDATE cs_boss_lock_record SET matched_pay_cents=matched_pay_cents-? WHERE club_id=? AND lock_id=?",
                amount,club,o.get("attribution_lock_id"));
        }
    }

    // Release no money for a team refund without matching, independent approval.
    // Only THIS refund's share delta is attributed. A later decision must not
    // retroactively charge someone for earlier unassigned or unrelated refunds.
    private void recover(long club,long oid,long rid,long amount,long net) {
        var earnings=db.list("""
            SELECT player_profile_id,rate_bps FROM player_earning WHERE club_id=? AND order_id=? ORDER BY player_profile_id
            """,club,oid);
        if(earnings.isEmpty()) return;
        long liable;
        if(earnings.size()==1 && db.find("""
            SELECT 1 FROM order_player WHERE club_id=? AND order_id=? AND player_profile_id<>? LIMIT 1
            """,club,oid,earnings.getFirst().get("player_profile_id"))==null) {
            liable=num(earnings.getFirst(),"player_profile_id");
        } else {
            var approval=db.find("""
                SELECT e.player_profile_id FROM merchant_refund_responsibility e
                JOIN trd_order_refund r USING(club_id,order_id,refund_id)
                WHERE e.club_id=? AND e.order_id=? AND e.refund_id=? AND r.refund_status='SUCCEEDED'
                  AND e.initial_staff_id=r.cs_reviewer_staff_id AND e.confirmed_staff_id=r.manager_approver_staff_id
                  AND e.initial_staff_id<>e.confirmed_staff_id AND e.confirmed_at IS NOT NULL
                """,club,oid,rid);
            if(approval==null) return;
            liable=num(approval,"player_profile_id");
        }
        long[] rates=earnings.stream().mapToLong(e->num(e,"rate_bps")).toArray();
        long[] prior=Money.shares(Math.addExact(net,amount),rates),remaining=Money.shares(net,rates);
        for(int i=0;i<earnings.size();i++) {
            if(num(earnings.get(i),"player_profile_id")!=liable) continue;
            long due=prior[i]-remaining[i];
            if(due==0) return;
            long available=db.number("""
                SELECT withdrawable_cents FROM club_player_profile WHERE club_id=? AND player_profile_id=? FOR UPDATE
                """,club,liable);
            long recovered=Math.min(available,due);
            db.update("""
                UPDATE club_player_profile SET withdrawable_cents=withdrawable_cents-?
                WHERE club_id=? AND player_profile_id=?
                """,recovered,club,liable);
            db.update("""
                UPDATE player_earning SET recovered_cents=recovered_cents+?,recovery_due_cents=recovery_due_cents+?
                WHERE club_id=? AND order_id=? AND player_profile_id=?
                """,recovered,due-recovered,club,oid,liable);
            db.update("""
                INSERT INTO player_recovery_posting(posting_id,club_id,order_id,player_profile_id,refund_id,charged_cents,recovered_cents)
                VALUES(?,?,?,?,?,?,?)
                """,id(),club,oid,liable,rid,due,recovered);
            return;
        }
    }

    private long offsetDebt(long club,long player,long source,long credit) {
        if(credit==0) return 0;
        db.one("SELECT 1 FROM club_player_profile WHERE club_id=? AND player_profile_id=? FOR UPDATE",club,player);
        for(var entry:db.list("""
            SELECT order_id,recovery_due_cents FROM player_earning
            WHERE club_id=? AND player_profile_id=? AND recovery_due_cents>0 AND order_id<>?
            ORDER BY order_id FOR UPDATE
            """,club,player,source)) {
            long oid=num(entry,"order_id"),offset=Math.min(credit,num(entry,"recovery_due_cents"));
            db.update("""
                UPDATE player_earning SET recovery_due_cents=recovery_due_cents-?,recovered_cents=recovered_cents+?
                WHERE club_id=? AND order_id=? AND player_profile_id=?
                """,offset,offset,club,oid,player);
            db.update("""
                INSERT INTO player_recovery_posting(posting_id,club_id,order_id,player_profile_id,source_order_id,charged_cents,recovered_cents)
                VALUES(?,?,?,?,?,0,?)
                """,id(),club,oid,player,source,offset);
            credit-=offset;
            if(credit==0) break;
        }
        return credit;
    }

    private void promotion(long club,long oid,long rid,long netCash) {
        if(rid==0) {
            var promoter=db.find("""
                SELECT p.promoter_id,COALESCE(p.custom_share_of_fee_bps,l.share_of_platform_fee_bps) rate
                FROM club_tenant t JOIN plat_promoter p USING(promoter_id) JOIN plat_promoter_level l USING(level_id)
                WHERE t.club_id=? AND p.promoter_status='ACTIVE' AND p.user_id<>t.owner_user_id AND p.linked_club_id<>t.club_id
                AND (t.promoter_bind_is_lifetime=1 OR t.promoter_bind_expire_at>UTC_TIMESTAMP(3))
                """,club);
            if(promoter==null || netCash==0) return;
            long rate=num(promoter,"rate");
            db.update("""
                UPDATE trd_wechat_profit_sharing SET snapshot_promoter_id=?,snapshot_promo_bps=?
                WHERE club_id=? AND order_id=?
                """,promoter.get("promoter_id"),rate,club,oid);
            recordPromotion(club,oid,0,num(promoter,"promoter_id"),rate,netCash,"FEE_SETTLED_EARN",Money.fee(netCash,rate));
            return;
        }
        var prior=db.find("""
            SELECT promoter_id,snapshot_share_bps,
              SUM(IF(event_type IN ('FEE_SETTLED_EARN','ONLINE_REFUND_CLAWBACK'),commission_delta_cents,0)) earned,
              SUM(IF(event_type IN ('COMPLIANCE_PENALTY_CLAWBACK','PENALTY_RELEASE_ON_REFUND'),-commission_delta_cents,0)) penalty
            FROM fin_promoter_commission_ledger WHERE club_id=? AND order_id=? GROUP BY promoter_id,snapshot_share_bps
            """,club,oid);
        if(prior==null) return;
        long rate=num(prior,"snapshot_share_bps"),pid=num(prior,"promoter_id"),target=Money.fee(netCash,rate);
        long release=Math.max(0,num(prior,"penalty")-target);
        recordPromotion(club,oid,rid,pid,rate,netCash,"ONLINE_REFUND_CLAWBACK",target-num(prior,"earned"));
        if(release>0) recordPromotion(club,oid,rid,pid,rate,release,"PENALTY_RELEASE_ON_REFUND",release);
    }
    private void recordPromotion(long club,long oid,long rid,long pid,long rate,long base,String event,long delta) {
        if(delta==0)return;
        db.update("""
            INSERT INTO fin_promoter_commission_ledger(comm_id,promoter_id,club_id,order_id,refund_id,event_type,
                platform_net_fee_base_cents,snapshot_share_bps,commission_delta_cents,settle_month,idempotency_key)
            VALUES(?,?,?,?,?,?,?,?,?,?,?)
            """,id(),pid,club,oid,rid,event,base,rate,delta,periods.current().toString(),event+":"+(rid==0?oid:rid));
    }
}
