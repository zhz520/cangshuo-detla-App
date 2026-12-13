package cn.cangshuo.delta;

import java.time.LocalDateTime;
import java.util.List;
import static cn.cangshuo.delta.Api.require;
import static cn.cangshuo.delta.Db.num;

/** Gross channel control accounts, not a merchant balance or a payout authorization. */
final class WeChatPosting {
    private WeChatPosting() {}

    record Item(String account,long delta) {}
    static List<Item> pair(String kind,String receiver,long cents) {
        require(cents>0 && receiver.matches("[0-9]{8,12}"),40907);
        String debit,credit;
        switch(kind) {
            case "PAY" -> { debit="WX_FUNDS"; credit="WX_PAYABLE"; }
            case "CUSTOMER_REFUND" -> { debit="WX_PAYABLE"; credit="WX_FUNDS"; }
            case "SPLIT_AND_UNFREEZE" -> { debit="WX_PAYABLE"; credit="WX_COMMISSION"; }
            case "COMMISSION_RETURN" -> { debit="WX_COMMISSION"; credit="WX_PAYABLE"; }
            // A memorandum pair: the residual release is not a second payment.
            case "UNFREEZE" -> { debit="WX_RELEASED"; credit="WX_RELEASE_CONTROL"; }
            default -> throw Api.fail(40907);
        }
        return List.of(new Item(debit+":"+receiver,cents),new Item(credit+":"+receiver,-cents));
    }

    static void payment(Db db,long club,long action) {
        var row=db.one("""
            SELECT f.receiver_ref,o.pay_amount_cents,r.paid_at
            FROM wx_app_resolution r JOIN trd_order o USING(club_id,order_id)
            JOIN fin_action f USING(club_id,order_id,action_id)
            WHERE r.club_id=? AND r.action_id=? AND r.outcome='PAID'
              AND f.kind='PAY' AND f.state='SUCCESS' AND f.channel='WECHAT_ISV_PS'
              AND BINARY f.channel_no=BINARY r.transaction_id AND f.amount_cents=o.pay_amount_cents
              AND BINARY o.channel_trade_no=BINARY r.transaction_id AND o.paid_at=r.paid_at
              AND BINARY f.receiver_ref=BINARY o.sub_mchid AND BINARY f.biz_no=BINARY o.paid_attempt_no
              AND o.paid_config_version=f.config_version FOR UPDATE
            """,club,action);
        append(db,club,action,"PAY",(String)row.get("receiver_ref"),num(row,"pay_amount_cents"),
            (LocalDateTime)row.get("paid_at"));
    }

    static void append(Db db,long club,long action,String leg,String receiver,long amount,LocalDateTime when) {
        for(var entry:pair(leg,receiver,amount))
            post(db,club,action,leg,entry.account(),entry.delta(),when);
    }

    static void post(Db db,long club,long action,String leg,String account,long delta,LocalDateTime at) {
        require(db.isolated(true) && delta!=0,40907);
        // Serialize the first entry too. A missing account has no row to lock.
        db.one("SELECT club_id FROM club_tenant WHERE club_id=? FOR UPDATE",club);
        var last=db.find("""
            SELECT seq,after_cents FROM fin_posting WHERE club_id=? AND account_ref=? ORDER BY seq DESC LIMIT 1 FOR UPDATE
            """,club,account);
        long seq=last==null?1:Math.incrementExact(num(last,"seq")),before=last==null?0:num(last,"after_cents");
        db.update("""
            INSERT INTO fin_posting(club_id,account_ref,seq,action_id,leg,delta_cents,before_cents,after_cents,posted_at)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,club,account,seq,action,leg,delta,before,Math.addExact(before,delta),at);
    }
}
