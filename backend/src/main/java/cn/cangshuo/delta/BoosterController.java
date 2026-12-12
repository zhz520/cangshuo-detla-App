package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@Access(BOOSTER)
@RequestMapping("/api/v1/player")
class BoosterController {
    private final Db db;
    private final Session s;
    private final Writes writes;
    BoosterController(Db db,Session s,Writes writes){this.db=db;this.s=s;this.writes=writes;}
    enum Duty { ON_DUTY,OFF_DUTY }
    record Shift(@NotNull Duty status) {}
    record Update(@NotBlank @Size(max=1000) String detail) {}
    record Withdrawal(@Positive long amountCents) {}

    @GetMapping("/me")
    Api<?> profile() {
        return ok(db.one("""
            SELECT player_profile_id playerId,stage_nickname name,work_duty_status status,withdrawable_cents availableCents,
              frozen_withdraw_cents frozenCents,commission_share_bps shareBps,
              (SELECT COALESCE(SUM(recovery_due_cents),0) FROM player_earning e
                WHERE e.club_id=p.club_id AND e.player_profile_id=p.player_profile_id) recoveryCents
            FROM club_player_profile p WHERE club_id=? AND player_profile_id=?
            """,s.club(),s.player()));
    }
    @PutMapping("/duty-status") @Access(value=BOOSTER,write=true)
    Api<?> duty(@Valid @RequestBody Shift body) {
        return writes.run(body,()->{
            db.update("UPDATE club_player_profile SET work_duty_status=? WHERE club_id=? AND player_profile_id=?",
                body.status().name(),s.club(),s.player());
            return body;
        });
    }
    static final String SUMMARY="""
        SELECT o.order_id orderId,o.order_no orderNo,o.order_status status,o.is_urgent urgent,o.paid_attempt_no IS NOT NULL refundable,
            o.pay_amount_cents-o.refunded_online_cents amountCents,o.paid_at paidAt,
            o.product_snapshot_json->>'$.title' title,o.product_snapshot_json->>'$.name' skuName
        FROM trd_order o
        """;
    @GetMapping("/hall/orders")
    Api<?> hall(){
        return ok(db.list(SUMMARY+"""
            JOIN club_player_profile p USING(club_id)
            WHERE o.club_id=? AND p.player_profile_id=? AND p.work_duty_status='ON_DUTY' AND o.order_status='WAIT_GRAB'
             AND o.customer_user_id<>p.user_id AND o.refund_pending_cents=0
             AND (o.primary_player_profile_id IS NULL OR o.primary_player_profile_id=p.player_profile_id)
            ORDER BY o.is_urgent DESC,o.paid_at LIMIT 100
            """,s.club(),s.player()));
    }
    @GetMapping("/orders")
    Api<?> mine(){
        return ok(db.list(SUMMARY+"""
            JOIN order_player x USING(club_id,order_id) WHERE o.club_id=? AND x.player_profile_id=?
            ORDER BY o.paid_at DESC LIMIT 100
            """,s.club(),s.player()));
    }
    @PostMapping("/hall/orders/{id}/grab") @Access(value=BOOSTER,write=true)
    Api<?> grab(@PathVariable long id) {
        return writes.run(id,()->{
            var o=db.one("SELECT * FROM trd_order WHERE club_id=? AND order_id=? FOR UPDATE",s.club(),id);
            require(num(o,"customer_user_id")!=s.user() && (o.get("primary_player_profile_id")==null ||
                num(o,"primary_player_profile_id")==s.player()),40302);
            require("WAIT_GRAB".equals(o.get("order_status")) && num(o,"refund_pending_cents")==0,40907);
            var player=db.one("SELECT work_duty_status,commission_share_bps FROM club_player_profile WHERE club_id=? AND player_profile_id=? FOR UPDATE",s.club(),s.player());
            require("ON_DUTY".equals(player.get("work_duty_status")),40907);
            db.update("INSERT INTO order_player(club_id,order_id,player_profile_id,share_bps,state) VALUES(?,?,?,?,'SERVING')",
                s.club(),id,s.player(),player.get("commission_share_bps"));
            db.update("UPDATE trd_order SET order_status='SERVING',primary_player_profile_id=? WHERE club_id=? AND order_id=?",s.player(),s.club(),id);
            return Map.of("orderId",id,"status","SERVING");
        });
    }
    @PostMapping("/orders/{id}/progress") @Access(value=BOOSTER,write=true)
    Api<?> progress(@PathVariable long id,@Valid @RequestBody Update body) { return report(id,body,false); }
    @PostMapping("/orders/{id}/complete") @Access(value=BOOSTER,write=true)
    Api<?> complete(@PathVariable long id,@Valid @RequestBody Update body) { return report(id,body,true); }
    private Api<?> report(long id,Update body,boolean finish) {
        return writes.run(List.of(id,body),()->{
            require(db.find("""
                SELECT 1 FROM trd_order o JOIN order_player x USING(club_id,order_id)
                WHERE o.club_id=? AND o.order_id=? AND x.player_profile_id=? AND o.order_status='SERVING' AND x.state='SERVING' FOR UPDATE
                """,s.club(),id,s.player())!=null,40907);
            db.update("INSERT INTO order_progress(club_id,order_id,event_id,actor_id,event_type,detail) VALUES(?,?,?,?,?,?)",
                s.club(),id,id(),s.user(),finish?"COMPLETE":"PROGRESS",body.detail());
            if(finish)db.update("UPDATE trd_order SET order_status='WAIT_CONFIRM' WHERE club_id=? AND order_id=?",s.club(),id);
            return Map.of("status",finish?"WAIT_CONFIRM":"SERVING");
        });
    }
    @GetMapping("/withdraws")
    Api<?> withdrawals(){
        return ok(db.list("""
            SELECT withdraw_id withdrawId,apply_amount_cents amountCents,withdraw_status status,created_at createdAt
            FROM fin_player_withdraw WHERE club_id=? AND player_profile_id=? ORDER BY created_at DESC LIMIT 100
            """,s.club(),s.player()));
    }
    @PostMapping("/withdraws") @Access(value=BOOSTER,write=true)
    Api<?> withdraw(@Valid @RequestBody Withdrawal body){
        return writes.run(body,()->{
            long amount=body.amountCents(),wid=id();
            db.one("SELECT 1 FROM club_player_profile WHERE club_id=? AND player_profile_id=? FOR UPDATE",s.club(),s.player());
            require(db.number("SELECT COALESCE(SUM(recovery_due_cents),0) FROM player_earning WHERE club_id=? AND player_profile_id=?",
                s.club(),s.player())==0,40906);
            require(db.update("""
                UPDATE club_player_profile SET withdrawable_cents=withdrawable_cents-?,frozen_withdraw_cents=frozen_withdraw_cents+?
                WHERE club_id=? AND player_profile_id=? AND withdrawable_cents>=?
                """,amount,amount,s.club(),s.player(),amount)==1,40906);
            db.update("""
                INSERT INTO fin_player_withdraw(withdraw_id,club_id,withdraw_no,player_profile_id,player_user_id,apply_amount_cents,
                    payee_channel,payee_real_name_cipher,payee_account_cipher,payout_method)
                VALUES(?,?,?,?,?,?,'WECHAT','','','AUTO')
                """,wid,s.club(),"W"+wid,s.player(),s.user(),amount);
            return Map.of("withdrawId",wid,"status","PENDING_AUDIT");
        });
    }
}
