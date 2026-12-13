package cn.cangshuo.delta;

import java.util.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.Api.*;

/** The SDK never determines a payment result. Read only the owner's original order set. */
final class WeChatPayStatus {
    static List<Map<String,Object>> basket(Db db,long club,long buyer,Long oid,Long batch,boolean lock) {
        if(oid!=null) {
            var first=db.one("SELECT batch_id FROM trd_order WHERE club_id=? AND customer_user_id=? AND order_id=?",
                club,buyer,oid);
            if(first.get("batch_id")!=null) batch=num(first,"batch_id");
        }
        var rows=db.list("""
            SELECT o.order_id,o.order_status,o.batch_id,o.pay_amount_cents,
              (o.order_status='WAIT_PAY' AND o.created_at>UTC_TIMESTAMP(3)-INTERVAL 810 SECOND
               AND NOT EXISTS (SELECT 1 FROM payment_attempt p WHERE p.club_id=o.club_id AND p.order_id=o.order_id AND p.occupied=1)
            """+Trade.NO_OPEN_PAY_SQL+"""
              ) available
            FROM trd_order o WHERE o.club_id=? AND o.customer_user_id=? AND
            """+(batch!=null?" o.batch_id=?":" o.order_id=? AND o.batch_id IS NULL")+
            " ORDER BY o.order_id LIMIT 31"+(lock?" FOR UPDATE":""),club,buyer,batch!=null?batch:oid);
        require(!rows.isEmpty() && rows.size()<=30,40400);
        require(oid==null || rows.stream().anyMatch(r->num(r,"order_id")==oid),40907);
        return rows;
    }

    static List<Long> ids(List<Map<String,Object>> rows) {
        return rows.stream().map(r->num(r,"order_id")).toList();
    }

    static Map<String,Object> initial(Db db,long club,long buyer,long order,WeChatIsv route) {
        var rows=basket(db,club,buyer,order,null,false);
        var first=rows.getFirst();
        var result=new LinkedHashMap<String,Object>();
        result.put("orderId",num(first,"order_id"));
        result.put("clubId",club);
        result.put("orderIds",ids(rows));
        result.put("orderStatus",first.get("order_status"));
        result.put("paymentAttemptId",null);
        result.put("amountCents",rows.stream().mapToLong(r->num(r,"pay_amount_cents")).sum());
        if(rows.size()>1) result.put("batchId",num(first,"batch_id"));
        result.put("attemptState","NOT_STARTED");
        result.put("canStartPay",(route instanceof WeChatPayProvider || (route instanceof LocalIsv && rows.size()==1))
            && rows.stream().allMatch(r->flag(r,"available")));
        result.put("localConfirmation",route instanceof LocalIsv);
        result.put("canRetryPay",false);
        result.put("reviewRequired",false);
        result.put("nextPollAfterMs",0);
        return result;
    }

    static Map<String,Object> decorate(Db db,long club,long buyer,Map<String,Object> result,WeChatIsv route) {
        long order=num(result,"orderId");
        result.put("clubId",club);
        result.put("orderIds",List.of(order));
        result.put("reviewRequired",false);
        result.put("canStartPay",false);
        var row=db.find("""
            SELECT g.* FROM wx_pay_group g JOIN wx_pay_member m USING(club_id,group_no)
            JOIN wx_app_attempt a USING(club_id,action_id)
            WHERE g.club_id=? AND g.buyer_id=? AND a.order_id=? AND BINARY a.attempt_no=BINARY ?
            """,club,buyer,order,result.get("paymentAttemptId"));
        if(row==null) return result;
        var children=db.list("""
            SELECT o.order_id,o.order_status,p.state,p.attempt_no,a.amount_cents,
             EXISTS(SELECT 1 FROM wx_app_review r JOIN wx_app_attempt h USING(club_id,action_id)
                    WHERE h.club_id=o.club_id AND h.order_id=o.order_id) held
            FROM wx_pay_member m JOIN wx_app_attempt a USING(club_id,action_id,order_id)
            JOIN payment_attempt p USING(club_id,action_id,order_id) JOIN trd_order o USING(club_id,order_id)
            WHERE m.club_id=? AND m.group_no=? AND o.customer_user_id=? AND a.buyer_id=o.customer_user_id
            ORDER BY o.order_id
            """,club,row.get("group_no"),buyer);
        require(children.size()==num(row,"member_count") && children.stream().mapToLong(c->num(c,"amount_cents")).sum()==num(row,"total_cents"),40907);
        var first=children.getFirst();
        boolean review="REVIEW".equals(row.get("state")) || children.stream().anyMatch(c->flag(c,"held")
            || !c.get("state").equals(first.get("state")));
        result.put("reviewRequired",review);
        result.put("orderId",num(first,"order_id"));
        result.put("orderIds",ids(children));
        result.put("orderStatus",first.get("order_status"));
        result.put("paymentAttemptId",first.get("attempt_no"));
        result.put("amountCents",num(row,"total_cents"));
        result.put("localConfirmation",false);
        result.put("attemptState",review?"PENDING_CONFIRM":first.get("state"));
        if(row.get("batch_id")!=null) result.put("batchId",num(row,"batch_id"));
        result.put("nextPollAfterMs",!review && "PENDING_CONFIRM".equals(first.get("state"))?2000:0);
        result.put("canRetryPay",!review && route instanceof WeChatPayProvider && flag(result,"canRetryPay")
            && "CLOSED_UNPAID".equals(row.get("state")) && basket(db,club,buyer,order,null,false).stream().allMatch(c->flag(c,"available")));
        return result;
    }
}
