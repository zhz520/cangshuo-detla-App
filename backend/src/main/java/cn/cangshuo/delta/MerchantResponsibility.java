package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** Runs inside the same transaction as the original-channel refund review. */
final class MerchantResponsibility {
    private MerchantResponsibility(){}
    static void review(Db db,Session s,long oid,long rid,boolean terminal,boolean approve,Long player,String reason){
        // No explicit agreement means no team debit, not a reason to delay the customer.
        if(!approve || player==null)return;
        require(s.permissions().contains(terminal?"refund.approve":"refund.review"),40302);
        var refund=db.one("""
            SELECT customer_user_id,cs_reviewer_staff_id FROM trd_order_refund
            WHERE club_id=? AND order_id=? AND refund_id=? FOR UPDATE
            """,s.club(),oid,rid);
        require(num(refund,"customer_user_id")!=s.user(),40302);
        require(db.find("""
            SELECT 1 FROM player_earning e JOIN club_player_profile p USING(club_id,player_profile_id)
            WHERE e.club_id=? AND e.order_id=? AND p.user_id=? LIMIT 1 FOR SHARE
            """,s.club(),oid,s.user())==null,40302);
        db.one("""
            SELECT 1 FROM player_earning e JOIN order_player op USING(club_id,order_id,player_profile_id)
            WHERE e.club_id=? AND e.order_id=? AND e.player_profile_id=? AND e.earned_cents>0 FOR UPDATE
            """,s.club(),oid,player);
        if(!terminal){
            require(reason!=null && !reason.isBlank() && reason.length()<=255,40000);
            db.update("""
                INSERT INTO merchant_refund_responsibility(club_id,order_id,refund_id,player_profile_id,initial_staff_id,reason)
                VALUES(?,?,?,?,?,?)
                """,s.club(),oid,rid,player,s.staff(),reason.strip());
        }else{
            require(refund.get("cs_reviewer_staff_id")!=null && num(refund,"cs_reviewer_staff_id")!=s.staff(),40905);
            require(db.update("""
                UPDATE merchant_refund_responsibility SET confirmed_staff_id=?,confirmed_at=UTC_TIMESTAMP(3)
                WHERE club_id=? AND order_id=? AND refund_id=? AND player_profile_id=?
                    AND initial_staff_id=? AND confirmed_staff_id IS NULL
                """,s.staff(),s.club(),oid,rid,player,refund.get("cs_reviewer_staff_id"))==1,40907);
        }
    }
}
