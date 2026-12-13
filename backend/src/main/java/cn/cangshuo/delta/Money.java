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
    // Sort by immutable player id before calling. Round the pool once, then divide the
    // remaining cents/weight together. Each share is monotone even on partial refunds.
    static long[] shares(long cents,long... rates) {
        long weight=0;
        for(long rate:rates) {
            require(rate>=0 && rate<=10000-weight,40907);
            weight+=rate;
        }
        long remaining=fee(cents,weight);
        long[] amounts=new long[rates.length];
        for(int i=0;i<rates.length && weight>0;i++) {
            amounts[i]=ratio(remaining,rates[i],weight);
            remaining-=amounts[i];
            weight-=rates[i];
        }
        return amounts;
    }
    record Return(long cash,long discount) {}
    static Return cumulative(long base,long cash,long discount,long refundedAfterSplit) {
        long fee=Math.addExact(cash,discount);
        if(base==0 || fee==0) return new Return(0,0);
        long total=ratio(fee,refundedAfterSplit,base);
        long returned=ratio(total,cash,fee);
        return new Return(returned,total-returned);
    }
}
