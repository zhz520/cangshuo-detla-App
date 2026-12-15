package cn.cangshuo.delta;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PromoterCashProjectionTest {
    @Test void refundDayCanBeNegativeWithoutPullingForwardAnEarlierMonthOrAnUnrelatedOrder() {
        // Arithmetic only. The signed day evidence and ownership checks are exercised by PromotionPeriodTest.
        var day=PromoterCashProjection.summarize(Set.of(41L),List.of(
            new WeChatDayAudit.CashEvent(41,"CUSTOMER_REFUND",995),
            new WeChatDayAudit.CashEvent(41,"COMMISSION_RETURN",59),
            new WeChatDayAudit.CashEvent(42,"PAY",1990),
            new WeChatDayAudit.CashEvent(42,"SPLIT_AND_UNFREEZE",119)));
        assertEquals(1,day.orders());
        assertEquals(-995,day.sales());
        assertEquals(-59,day.cash());
        assertNull(PromoterCashProjection.summarize(Set.of(41L),List.of(
            new WeChatDayAudit.CashEvent(41,"PAY",Long.MAX_VALUE),
            new WeChatDayAudit.CashEvent(41,"PAY",1))));
    }
}
