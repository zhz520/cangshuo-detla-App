package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Access.Scope.*;

@RestController
@Access(value=MEMBER,write=true)
class TradeController {
    private final Trade trade;
    private final Writes writes;
    private final Settlement settlement;
    private final Optional<WeChatPayService> payments;
    TradeController(Trade trade,Writes writes,Settlement settlement,Optional<WeChatPayService> payments) {
        this.payments=payments;
        this.trade=trade; this.writes=writes; this.settlement=settlement;
    }
    record Item(@Positive long skuId,@Min(1) @Max(99) int quantity, @Positive Long playerId, boolean urgent,
                @Positive Long expectedCents,boolean fromCart,
                @Size(max=20) List<@NotNull @Positive Long> addonIds,
                @Size(max=4) Map<String,@NotNull @Size(max=500) String> fields) {
        Item(long skuId,int quantity,Long playerId,boolean urgent,Long expectedCents,boolean fromCart) {
            this(skuId,quantity,playerId,urgent,expectedCents,fromCart,List.of(),Map.of());
        }
    }
    record Prepay(@Positive Long orderId,@Positive Long batchId) {}
    record Refund(@Positive long amountCents,@NotBlank @Size(max=500) String reason) {}
    record Review(@NotNull Boolean approve,@Positive Long responsiblePlayerId,@Size(max=255) String reason) {
        Review(Boolean approve) { this(approve,null,null); }
    }

    @PostMapping("/api/v1/orders/quote") @Access(MEMBER)
    Api<?> quote(@RequestBody @Valid Item item) { return ok(trade.quote(item)); }

    @PostMapping("/api/v1/orders")
    Api<?> create(@RequestBody @Valid Item item) { return writes.run(item,()->trade.create(item)); }

    @PostMapping("/api/v1/pay/prepay")
    Api<?> prepay(@RequestBody @Valid Prepay input) {
        require((input.orderId()==null)!=(input.batchId()==null),40000);
        if(payments.isPresent()) return payments.get().prepay(input);
        require(input.orderId()!=null,40203);
        return writes.run(input,()->trade.prepay(input.orderId()));
    }

    @GetMapping("/api/v1/pay/attempts/{attempt}") @Access(MEMBER)
    Api<?> attempt(@PathVariable String attempt) { return ok(trade.status(attempt,null)); }

    @GetMapping("/api/v1/orders/{id}/pay-attempt") @Access(MEMBER)
    Api<?> latest(@PathVariable long id) { return ok(trade.status(null,id)); }

    @PostMapping("/api/v1/orders/{id}/accept")
    Api<?> accept(@PathVariable long id) { return writes.run(id,()->settlement.settle(id)); }

    @PostMapping("/api/v1/orders/{id}/refunds")
    Api<?> refund(@PathVariable long id,@RequestBody @Valid Refund body) {
        return writes.run(List.of(id,body),()->settlement.apply(id,body));
    }
    @GetMapping("/api/v1/refunds/{id}") @Access(MEMBER)
    Api<?> refundStatus(@PathVariable long id) { return ok(settlement.status(id,true)); }

    @PostMapping("/merchant-api/v1/refunds/{id}/cs-review")
    @Access(value=MERCHANT,permission="refund.review",write=true)
    Api<?> review(@PathVariable long id,@RequestBody @Valid Review body) {
        return writes.run(List.of(id,body),()->settlement.review(id,false,body.approve(),body.responsiblePlayerId(),body.reason()));
    }
    @PostMapping("/merchant-api/v1/refunds/{id}/approve-online")
    @Access(value=MERCHANT,permission="refund.approve",write=true)
    Api<?> approve(@PathVariable long id,@RequestBody @Valid Review body) {
        return writes.run(List.of(id,body),()->settlement.review(id,true,body.approve(),body.responsiblePlayerId(),body.reason()));
    }
}

@RestController
@Profile("local & !prod")
@ConditionalOnProperty(name="delta.local-pay",havingValue="true")
@Access(value=MEMBER,write=true)
class LocalPaymentController {
    private final Trade trade;
    private final Writes writes;
    LocalPaymentController(Trade trade,Writes writes){this.trade=trade;this.writes=writes;}
    enum State { PAID_CONFIRMED,CLOSED_UNPAID,FAILED_PRE_SEND }
    record Event(@NotNull State state,@Positive long amountCents) {}
    @PostMapping("/api/v1/local/pay/{attempt}/confirm")
    Api<?> callback(@PathVariable String attempt,@RequestBody @Valid Event event) {
        return writes.run(List.of(attempt,event),()->trade.confirm(attempt,event.state().name(),event.amountCents()));
    }
}
