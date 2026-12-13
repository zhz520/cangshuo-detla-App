package cn.cangshuo.delta;

import java.util.*;
import static cn.cangshuo.delta.Api.require;
import static cn.cangshuo.delta.Db.*;

/** The purchaser's refund and the separate allocation of worker fault never net together. */
final class WeChatHold {
    private WeChatHold() {}

    static void capture(Db db,long club,long order,long base) {
        db.update("""
            INSERT INTO wx_earning_hold(club_id,order_id,player_profile_id,accepted_base_cents,accepted_cents,rate_bps,sole_worker)
            SELECT e.club_id,e.order_id,e.player_profile_id,?,e.earned_cents,e.rate_bps,
              NOT EXISTS(SELECT 1 FROM order_player p WHERE p.club_id=e.club_id AND p.order_id=e.order_id
                         AND p.player_profile_id<>e.player_profile_id)
            FROM player_earning e WHERE e.club_id=? AND e.order_id=?
            """,base,club,order);
    }

    // Also block the audit and release if a historical cut no longer matches the held balance.
    static final String BLOCKED="""
        (EXISTS(SELECT 1 FROM wx_hold_refund f WHERE f.club_id=o.club_id AND f.order_id=o.order_id AND f.basis='REVIEW')
        OR EXISTS(SELECT 1 FROM player_earning e LEFT JOIN wx_earning_hold h USING(club_id,order_id,player_profile_id)
             WHERE e.club_id=o.club_id AND e.order_id=o.order_id AND (h.player_profile_id IS NULL OR h.rate_bps<>e.rate_bps
               OR h.accepted_cents<>e.earned_cents+COALESCE((SELECT SUM(f.charged_cents) FROM wx_hold_refund f
                  WHERE f.club_id=e.club_id AND f.order_id=e.order_id AND f.owner_id=e.player_profile_id),0))))
        """;

    private record Decision(String basis,Long owner,Long initial,Long terminal,long charge) {}
    private static final Decision REVIEW=new Decision("REVIEW",null,null,null,0);
    private static final Decision NONE=new Decision("NO_TEAM_DEBIT",null,null,null,0);

    private static Decision decide(Db db,long club,long order,long refund,long before,long after) {
        if(db.find("SELECT 1 FROM trd_order o WHERE o.club_id=? AND o.order_id=? AND "+BLOCKED,club,order)!=null)
            return REVIEW;
        var workers=db.list("""
            SELECT h.*,e.earned_cents FROM wx_earning_hold h JOIN player_earning e USING(club_id,order_id,player_profile_id)
            WHERE h.club_id=? AND h.order_id=? ORDER BY h.player_profile_id FOR UPDATE
            """,club,order);
        long previous=db.number("""
            SELECT COALESCE(SUM(before_cents-after_cents),0) FROM wx_hold_refund WHERE club_id=? AND order_id=?
            """,club,order);
        for(var w:workers) if(num(w,"accepted_base_cents")!=Math.addExact(before,previous)) return REVIEW;
        var fault=db.find("""
            SELECT a.*,r.cs_reviewer_staff_id,r.manager_approver_staff_id FROM merchant_refund_responsibility a
            JOIN trd_order_refund r USING(club_id,order_id,refund_id)
            WHERE a.club_id=? AND a.order_id=? AND a.refund_id=? AND r.refund_status='SUCCEEDED' FOR UPDATE
            """,club,order,refund);
        long owner;
        Long initial=null,terminal=null;
        if(fault==null) {
            if(workers.size()!=1 || num(workers.getFirst(),"sole_worker")!=1) return NONE;
            owner=num(workers.getFirst(),"player_profile_id");
        } else {
            if(fault.get("confirmed_at")==null) return REVIEW;
            initial=num(fault,"initial_staff_id"); terminal=num(fault,"confirmed_staff_id");
            if(initial.equals(terminal) || initial!=num(fault,"cs_reviewer_staff_id")
                || terminal!=num(fault,"manager_approver_staff_id")) return REVIEW;
            owner=num(fault,"player_profile_id");
        }
        long[] rates=workers.stream().mapToLong(e->num(e,"rate_bps")).toArray();
        long[] prior=Money.shares(before,rates),remaining=Money.shares(after,rates);
        for(int i=0;i<workers.size();i++) {
            var w=workers.get(i);
            if(num(w,"player_profile_id")!=owner) continue;
            // Only THIS receipt's marginal share, never the accumulated unassigned delta.
            long cut=prior[i]-remaining[i];
            if(cut<0 || cut>num(w,"earned_cents") || cut>before-after) return REVIEW;
            return new Decision(fault==null?"SOLE":"ASSIGNED",owner,initial,terminal,cut);
        }
        return REVIEW;
    }

    static void refund(Db db,long club,long order,long refund,long amount,long net) {
        long before=Math.addExact(net,amount);
        var d=decide(db,club,order,refund,before,net);
        db.update("""
            INSERT INTO wx_hold_refund(club_id,order_id,refund_id,basis,owner_id,initial_staff_id,confirmed_staff_id,
                before_cents,after_cents,charged_cents) VALUES(?,?,?,?,?,?,?,?,?,?)
            """,club,order,refund,d.basis,d.owner,d.initial,d.terminal,before,net,d.charge);
        if(d.charge==0) return;
        require(db.update("""
            UPDATE club_player_profile SET pending_settle_cents=pending_settle_cents-?
            WHERE club_id=? AND player_profile_id=? AND pending_settle_cents>=?
            """,d.charge,club,d.owner,d.charge)==1,40907);
        require(db.update("""
            UPDATE player_earning SET earned_cents=earned_cents-?
            WHERE club_id=? AND order_id=? AND player_profile_id=? AND earned_cents>=?
            """,d.charge,club,order,d.owner,d.charge)==1,40907);
    }

    static void verifyReceipts(Db db,long club,long order,long refunded) {
        require(db.number("""
            SELECT COALESCE(SUM(z.amount_cents),0)
            FROM wx_settlement_proof z JOIN refund_leg l USING(club_id,order_id,action_id)
            JOIN trd_order_refund r USING(club_id,order_id,refund_id)
            WHERE z.club_id=? AND z.order_id=? AND z.kind='CUSTOMER_REFUND' AND z.outcome='SUCCESS'
              AND l.leg='CUSTOMER_REFUND' AND r.refund_status='SUCCEEDED' AND r.refund_amount_cents=z.amount_cents
              AND r.channel_refund_no=z.provider_no AND r.refund_phase='PRE_SPLIT'
            """,club,order)==refunded,40907);
    }
}
