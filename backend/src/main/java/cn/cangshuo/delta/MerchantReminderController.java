package cn.cangshuo.delta;

import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.MerchantReminders.Lane;

@RestController
@RequestMapping("/merchant-api/v1/reminders")
class MerchantReminderController {
    private final Session s;
    private final Writes writes;
    private final MerchantReminders reminders;

    MerchantReminderController(Session s,Writes writes,MerchantReminders reminders) {
        this.s=s;this.writes=writes;this.reminders=reminders;
    }
    private Api<?> unread(Lane lane) {
        return ok(reminders.unread(s.club(),s.staff(),s.user(),lane));
    }
    private Api<?> read(Lane lane,String key) {
        require(key.matches("[0-9a-f]{32}"),40000);
        return writes.run(()->reminders.lockRecipient(s.club(),s.staff(),s.user(),lane),key,
            ()->reminders.read(s.club(),s.staff(),s.user(),lane,key));
    }

    @GetMapping("/dispatch") @Access(value=MERCHANT,permission="dispatch.write")
    Api<?> dispatch() { return unread(Lane.DISPATCH); }
    @GetMapping("/cs") @Access(value=MERCHANT,permission="cs.lock")
    Api<?> customerService() { return unread(Lane.CS); }
    @GetMapping("/finance") @Access(value=MERCHANT,permission="withdraw.approve")
    Api<?> finance() { return unread(Lane.FINANCE); }

    @PostMapping("/dispatch/{key}/read") @Access(value=MERCHANT,permission="dispatch.write",write=true)
    Api<?> readDispatch(@PathVariable String key) { return read(Lane.DISPATCH,key); }
    @PostMapping("/cs/{key}/read") @Access(value=MERCHANT,permission="cs.lock",write=true)
    Api<?> readCustomerService(@PathVariable String key) { return read(Lane.CS,key); }
    @PostMapping("/finance/{key}/read") @Access(value=MERCHANT,permission="withdraw.approve",write=true)
    Api<?> readFinance(@PathVariable String key) { return read(Lane.FINANCE,key); }
}
