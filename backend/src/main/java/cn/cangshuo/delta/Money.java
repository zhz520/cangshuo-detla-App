package cn.cangshuo.delta;

import java.math.BigInteger;
import static cn.cangshuo.delta.Api.*;

final class Money {
    private Money() {}
    static long ratio(long amount,long weight,long base) {
        require(amount>=0 && weight>=0 && base>0 && weight<=base,40000);
        return BigInteger.valueOf(amount).multiply(BigInteger.valueOf(weight))
            .add(BigInteger.valueOf(base/2)).divide(BigInteger.valueOf(base)).longValueExact();
    }
    static long fee(long cents,long bps) { return ratio(cents,bps,10000); }
    record Return(long cash,long discount) {}
    static Return cumulative(long base,long cash,long discount,long refundedAfterSplit) {
        long fee=Math.addExact(cash,discount);
        if(base==0 || fee==0) return new Return(0,0);
        long total=ratio(fee,refundedAfterSplit,base);
        long returned=ratio(total,cash,fee);
        return new Return(returned,total-returned);
    }
}
