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
    private final BoosterShifts shifts;
    private final BoosterTeam team;
    private final BoosterWallet wallet;
    private final int acceptHours;
    BoosterController(Db db,Session s,Writes writes,BoosterShifts shifts,BoosterTeam team,BoosterWallet wallet,
        Optional<LocalIsv> local,@org.springframework.beans.factory.annotation.Value("${delta.auto-accept-hours:}") String hours){
        acceptHours=hours.isBlank()?(local.isPresent()?24:0):Integer.parseInt(hours);
        if(acceptHours<0 || acceptHours>720)throw new IllegalArgumentException("delta.auto-accept-hours");
        this.db=db;this.s=s;this.writes=writes;this.shifts=shifts;this.team=team;this.wallet=wallet;
    }
    enum Duty { ON_DUTY,OFF_DUTY }
    record Shift(@NotNull Duty status) {}
    record Update(@NotBlank @Size(max=1000) String detail,@Positive Long mediaId) {}
    record Withdrawal(@NotNull com.fasterxml.jackson.databind.JsonNode amountCents,
                      @Pattern(regexp="AUTO|MANUAL") String method) {}
    record Payee(@NotBlank @Size(max=40) String name,@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{6,64}") String account) {}
    record Invite(@Positive long playerId,@Min(1) @Max(9999) int shareBps,@Min(2) @Max(5) int size) {}
    record Replacement(@Positive Long targetId,@Min(0) @Max(9999) int retainedBps,@NotBlank @Size(max=500) String reason) {}

    @GetMapping("/me")
    Api<?> profile() {
        return ok(db.one("""
            SELECT player_profile_id playerId,stage_nickname name,IF(next_duty_at<=UTC_TIMESTAMP(3),'OFF_DUTY',work_duty_status) status,withdrawable_cents availableCents,
              frozen_withdraw_cents frozenCents,commission_share_bps shareBps,
              (SELECT COALESCE(SUM(recovery_due_cents),0) FROM player_earning e
                WHERE e.club_id=p.club_id AND e.player_profile_id=p.player_profile_id) recoveryCents
            FROM club_player_profile p WHERE club_id=? AND player_profile_id=?
            """,s.club(),s.player()));
    }
    @PutMapping("/duty-status") @Access(value=BOOSTER,write=true)
    Api<?> duty(@Valid @RequestBody Shift body) {
        return writes.run(body,()->{
            // Recompute the next boundary before applying a manual override to an enabled calendar.
            var plan=shifts.schedule(s.club(),s.player());
            if(plan.enabled())shifts.save(s.club(),s.player(),plan);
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
    Api<?> hall(){return ok(shifts.hall(s.club(),s.player(),false));}
    @GetMapping("/announcements")
    Api<?> announcements(){return ok(shifts.announcements(s.club(),s.player()));}
    @GetMapping("/announcements/locked")
    Api<?> lockedAnnouncements(){return ok(shifts.lockedAnnouncements(s.club(),s.player()));}
    @GetMapping("/schedule")
    Api<?> schedule(){return ok(shifts.schedule(s.club(),s.player()));}
    @PutMapping("/schedule") @Access(value=BOOSTER,write=true)
    Api<?> schedule(@Valid @RequestBody BoosterShifts.Schedule plan){
        return writes.run(plan,()->shifts.save(s.club(),s.player(),plan));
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
        return writes.run(id,()->team.grab(s.club(),id,s.player(),s.user()));
    }
    @GetMapping("/orders/{id}/team")
    Api<?> team(@PathVariable long id){return ok(team.detail(s.club(),id,s.player()));}
    @GetMapping("/invitations")
    Api<?> invitations(){return ok(team.invitations(s.club(),s.player()));}
    @PostMapping("/orders/{id}/teammates") @Access(value=BOOSTER,write=true)
    Api<?> invite(@PathVariable long id,@Valid @RequestBody Invite body){
        return writes.run(List.of(id,body),()->team.invite(s.club(),id,s.player(),body.playerId(),body.shareBps(),body.size()));
    }
    @PostMapping("/orders/{id}/teammates/{target}/{step:accept|decline|withdraw}") @Access(value=BOOSTER,write=true)
    Api<?> respond(@PathVariable long id,@PathVariable long target,@PathVariable String step){
        return writes.run(List.of(id,target,step),()->team.respond(s.club(),id,s.player(),target,step));
    }
    @PostMapping("/orders/{id}/team/{step:start|disband}") @Access(value=BOOSTER,write=true)
    Api<?> start(@PathVariable long id,@PathVariable String step){
        return writes.run(List.of(id,step),()->"start".equals(step)?team.start(s.club(),id,s.player()):team.disband(s.club(),id,s.player()));
    }
    @PostMapping("/orders/{id}/{kind:replace-self|replace-all}") @Access(value=BOOSTER,write=true)
    Api<?> replace(@PathVariable long id,@PathVariable String kind,@Valid @RequestBody Replacement body){
        return writes.run(List.of(id,kind,body),()->team.replace(s.club(),id,s.player(),s.user(),
            "replace-all".equals(kind),body.targetId(),body.retainedBps(),body.reason()));
    }
    @PostMapping("/orders/{id}/progress") @Access(value=BOOSTER,write=true)
    Api<?> progress(@PathVariable long id,@Valid @RequestBody Update body) { return report(id,body,false); }
    @PostMapping("/orders/{id}/complete") @Access(value=BOOSTER,write=true)
    Api<?> complete(@PathVariable long id,@Valid @RequestBody Update body) { return report(id,body,true); }
    private Api<?> report(long id,Update body,boolean finish) {
        return writes.run(List.of(id,body),()->{
            require(db.find("""
                SELECT 1 FROM trd_order o JOIN order_player x USING(club_id,order_id)
                WHERE o.club_id=? AND o.order_id=? AND x.player_profile_id=? AND o.order_status='SERVING' AND x.state='SERVING'
                 AND o.refund_pending_cents=0 AND (?=0 OR o.primary_player_profile_id=x.player_profile_id) FOR UPDATE
                """,s.club(),id,s.player(),finish?1:0)!=null,40907);
            team.assertReady(s.club(),id);
            MediaController.requireImage(db,s.club(),s.user(),body.mediaId(),"EVIDENCE");
            db.update("INSERT INTO order_progress(club_id,order_id,event_id,actor_id,event_type,detail,media_id) VALUES(?,?,?,?,?,?,?)",
                s.club(),id,id(),s.user(),finish?"COMPLETE":"PROGRESS",body.detail(),body.mediaId());
            if(finish)db.update("""
                UPDATE trd_order SET order_status='WAIT_CONFIRM',
                  settle_eligible_at=IF(?=0,NULL,TIMESTAMPADD(HOUR,?,UTC_TIMESTAMP(3)))
                WHERE club_id=? AND order_id=?
                """,acceptHours,acceptHours,s.club(),id);
            return Map.of("status",finish?"WAIT_CONFIRM":"SERVING");
        });
    }
    @GetMapping("/earnings")
    Api<?> earnings(){return ok(wallet.ledger());}
    @PutMapping("/payee") @Access(value=BOOSTER,write=true)
    Api<?> bind(@Valid @RequestBody Payee body){
        return writes.run(body,()->wallet.bind(body.name().strip(),body.account()));
    }
    @GetMapping({"/withdraws","/withdrawals"})
    Api<?> withdrawals(){return ok(wallet.withdrawals());}
    @GetMapping({"/withdraws/{id}","/withdrawals/{id}"})
    Api<?> withdrawal(@PathVariable String id){return ok(wallet.withdrawal(id));}
    @GetMapping({"/withdraws/{id}/voucher","/withdrawals/{id}/voucher"})
    Api<?> voucher(@PathVariable long id){return ok(wallet.voucher(id));}
    @PostMapping({"/withdraws","/withdrawals"}) @Access(value=BOOSTER,write=true)
    Api<?> withdraw(@Valid @RequestBody Withdrawal body){
        // Do not allow Jackson's default decimal-to-long truncation on a payout request.
        var cents=body.amountCents();
        require(cents.isIntegralNumber() && cents.canConvertToLong() && cents.longValue()>0,40000);
        return writes.run(body,()->wallet.withdraw(cents.longValue(),"MANUAL".equals(body.method())));
    }
    @GetMapping("/deposits/{no}")
    Api<?> deposit(@PathVariable String no){return ok(wallet.deposit(no));}
    @PostMapping("/deposits/pay-prepay") @Access(value=BOOSTER,write=true)
    Api<?> payDeposit(){return writes.run("deposit",wallet::pay);}
    @PostMapping("/deposits/{no}/refund-apply") @Access(value=BOOSTER,write=true)
    Api<?> refundDeposit(@PathVariable String no){return writes.run(no,()->wallet.refund(no));}
    @PostMapping("/deposits/refunds/{refundId}/cancel") @Access(value=BOOSTER,write=true)
    Api<?> cancelDeposit(@PathVariable String refundId){return writes.run(refundId,()->wallet.cancel(refundId));}
}
