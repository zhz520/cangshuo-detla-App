package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;
import static cn.cangshuo.delta.WeChatV3.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** One approved merchant per request, original child transaction only. */
final class WeChatSettlementWire {
    private static final String REFUNDS="/v3/refund/domestic/refunds", SPLITS="/v3/profitsharing/orders",
        RETURNS="/v3/profitsharing/return-orders";
    record Action(long club,long id,long order,long payment,long refund,String kind,String no,String parent,
                  String transaction,String app,String sub,String providerSplit,long total,long amount,
                  long unfreeze,long paidAt,String fingerprint) {
        @Override public String toString() { return "Merchant money action"; }
    }
    record Proof(String state,String provider,String detail,String release,LocalDateTime observed,
                 LocalDateTime completed,String digest,String signature,String nonce) {
        String normalized() {
            return WeChatV3.digest((state+"|"+provider+"|"+detail+"|"+release+"|"+observed+"|"+completed)
                .getBytes(US_ASCII));
        }
        @Override public String toString() { return "Authenticated channel outcome"; }
    }
    private final WeChatV3 wire;
    WeChatSettlementWire(WeChatV3 wire) { this.wire=wire; }

    // An acknowledgement, even a signed 'SUCCESS' POST, never moves money locally.
    Proof submit(Action a) {
        return verified(a,switch(a.kind) {
            case "CUSTOMER_REFUND" -> wire.exchange(REFUNDS,Map.of("sub_mchid",a.sub,"transaction_id",a.transaction,
                "out_refund_no",a.no,"amount",Map.of("total",a.total,"refund",a.amount,"currency","CNY")),200);
            case "COMMISSION_RETURN" -> wire.exchange(RETURNS,Map.of("sub_mchid",a.sub,
                "out_order_no",a.parent,"out_return_no",a.no,"return_mchid",wire.merchant(),
                "amount",a.amount,"description","订单原路退佣"),200);
            case "SPLIT_AND_UNFREEZE" -> wire.exchange(SPLITS,Map.of("sub_mchid",a.sub,"appid",a.app,
                "transaction_id",a.transaction,"out_order_no",a.no,"unfreeze_unsplit",true,"receivers",
                List.of(Map.of("type","MERCHANT_ID","account",wire.merchant(),"amount",a.amount,"description","服务费"))),200);
            case "UNFREEZE" -> wire.exchange(SPLITS+"/unfreeze",Map.of("sub_mchid",a.sub,"transaction_id",a.transaction,
                "out_order_no",a.no,"description","订单剩余资金解冻"),200);
            default -> throw new Unconfirmed();
        });
    }

    private static String id(JsonNode x,String field) {
        String v=text(x,field);
        require(v.matches("[0-9]{1,64}") && !v.matches("0+"));
        return v;
    }
    private static void equals(JsonNode x,String field,Object expected) {
        require(expected!=null && expected.equals(text(x,field)));
    }
    private static void cents(JsonNode x,String field,long value) {
        var v=x.path(field);
        require(v.isIntegralNumber() && v.canConvertToLong() && v.longValue()==value);
    }
    private LocalDateTime when(JsonNode x,String field,long paidAt) {
        String raw=text(x,field);
        require(raw.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}([.][0-9]{1,3})?(Z|[+-][0-9]{2}:[0-9]{2})"));
        try {
            Instant t=OffsetDateTime.parse(raw).toInstant();
            require(t.getEpochSecond()>=paidAt && t.getEpochSecond()<=wire.now());
            return LocalDateTime.ofInstant(t,ZoneOffset.UTC);
        } catch(DateTimeException ex) { throw new Unconfirmed(); }
    }

    // Only successful signature verification reaches verified(). Pending
    // observations are not terminal. A signed mismatch is retained, not retried.
    Proof confirm(Action a) {
        String path=switch(a.kind) {
            case "CUSTOMER_REFUND" -> REFUNDS+"/"+a.no+"?sub_mchid="+a.sub;
            case "COMMISSION_RETURN" -> RETURNS+"/"+a.no+"?sub_mchid="+a.sub+"&out_order_no="+a.parent;
            default -> SPLITS+"/"+a.no+"?sub_mchid="+a.sub+"&transaction_id="+a.transaction;
        };
        return verified(a,wire.exchange(path,null,200));
    }

    private Proof verified(Action a,Response response) {
        String signature=digest(Base64.getDecoder().decode(response.headers().firstValue("Wechatpay-Signature").orElseThrow()));
        String nonce=digest(response.headers().firstValue("Wechatpay-Nonce").orElseThrow().getBytes(US_ASCII));
        try { return parseResult(a,response,signature,nonce); }
        catch(Unconfirmed invalid) {
            return new Proof("CONFLICT",null,null,null,null,null,digest(response.body()),signature,nonce);
        }
    }

    private Proof parseResult(Action a,Response response,String signature,String nonce) {
        var x=parse(response.body());
        String status="SUCCESS",provider,detail=null,release=null;
        LocalDateTime observed=null,done=null;
        if("CUSTOMER_REFUND".equals(a.kind)) {
            if(x.has("sub_mchid")) equals(x,"sub_mchid",a.sub);
            equals(x,"out_trade_no",a.parent);
            equals(x,"transaction_id",a.transaction);
            equals(x,"out_refund_no",a.no);
            equals(x,"channel","ORIGINAL");
            if(x.has("refund_account")) equals(x,"refund_account","REFUND_SOURCE_SUB_MERCHANT");
            provider=id(x,"refund_id");
            var m=x.path("amount");
            equals(m,"currency","CNY");
            for(String field:List.of("total","payer_total","settlement_total")) cents(m,field,a.total);
            for(String field:List.of("refund","payer_refund","settlement_refund")) cents(m,field,a.amount);
            cents(m,"discount_refund",0);
            if(m.has("advance")) cents(m,"advance",0);
            require(!x.has("promotion_detail") || x.path("promotion_detail").isArray() && x.path("promotion_detail").isEmpty());
            observed=when(x,"create_time",a.paidAt);
            status=text(x,"status");
            if("PROCESSING".equals(status)) { require(!x.has("success_time")); return null; }
            if("SUCCESS".equals(status)) done=when(x,"success_time",a.paidAt);
            else require("CLOSED".equals(status) && !x.has("success_time"));
        } else if("COMMISSION_RETURN".equals(a.kind)) {
            equals(x,"sub_mchid",a.sub);
            equals(x,"order_id",a.providerSplit);
            equals(x,"out_order_no",a.parent);
            equals(x,"out_return_no",a.no);
            equals(x,"return_mchid",wire.merchant());
            cents(x,"amount",a.amount);
            provider=id(x,"return_id");
            if("PROCESSING".equals(text(x,"result"))) return null;
            equals(x,"result","SUCCESS");
            observed=when(x,"create_time",a.paidAt);
            done=when(x,"finish_time",a.paidAt);
        } else {
            equals(x,"sub_mchid",a.sub);
            equals(x,"transaction_id",a.transaction);
            equals(x,"out_order_no",a.no);
            provider=id(x,"order_id");
            if("PROCESSING".equals(text(x,"state"))) return null;
            equals(x,"state","FINISHED");
            var receivers=x.path("receivers");
            require(receivers.isArray() && receivers.size()==(a.amount>0?1:0)+(a.unfreeze>0?1:0));
            for(var entry:receivers) {
                equals(entry,"type","MERCHANT_ID");
                equals(entry,"result","SUCCESS");
                boolean cash=wire.merchant().equals(text(entry,"account"));
                if(cash) {
                    require(detail==null && a.amount>0);
                    detail=id(entry,"detail_id");
                } else {
                    equals(entry,"account",a.sub);
                    require(release==null && a.unfreeze>0);
                    release=id(entry,"detail_id");
                }
                cents(entry,"amount",cash?a.amount:a.unfreeze);
                var start=when(entry,"create_time",a.paidAt);
                var end=when(entry,"finish_time",a.paidAt);
                require(!end.isBefore(start) && (done==null || done.withNano(0).equals(end.withNano(0))));
                if(done==null || end.isAfter(done)) done=end;
            }
            require(done!=null && (detail==null || !detail.equals(release)));
            observed=done;
        }
        require(done==null || !done.isBefore(observed));
        return new Proof(status,provider,detail,release,observed,done,digest(response.body()),
            signature,nonce);
    }
}
