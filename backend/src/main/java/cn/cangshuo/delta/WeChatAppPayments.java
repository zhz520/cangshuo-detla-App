package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Objects;
import static cn.cangshuo.delta.WeChatV3.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** One service-provider-owned Android app. Sub-merchant AppIDs and browser payments are separate contracts. */
final class WeChatAppPayments {
    private static final String BASE="/v3/pay/partner/transactions/";
    private final WeChatV3 wire;
    private final String app;
    private final URI notifyUrl;

    WeChatAppPayments(WeChatV3 wire,String app,URI notifyUrl) {
        require(app!=null && app.matches("wx[A-Za-z0-9]{1,30}"));
        require(notifyUrl!=null && "https".equals(notifyUrl.getScheme()) && notifyUrl.getHost()!=null &&
            notifyUrl.getUserInfo()==null && notifyUrl.getQuery()==null && notifyUrl.getFragment()==null &&
            !notifyUrl.getPath().isBlank() && notifyUrl.toASCIIString().length()<=255);
        this.wire=Objects.requireNonNull(wire);
        this.app=app;
        this.notifyUrl=notifyUrl;
    }

    // Hydrate only from the original immutable order contract, action and payment attempt.
    // Never from current X-Club-Id, an Android request or the cleartext returned by the provider.
    record Attempt(long clubId,long orderId,long buyerId,long actionId,long configVersion,String appId,
                   String spMerchant,String subMerchant,String attemptNo,long amountCents,long expiresAt) {
        Attempt {
            require(clubId>0 && orderId>0 && buyerId>0 && actionId>0 && configVersion>0);
            require(appId!=null && appId.matches("wx[A-Za-z0-9]{1,30}") &&
                spMerchant!=null && spMerchant.matches("[0-9]{1,32}") &&
                subMerchant!=null && subMerchant.matches("[0-9]{1,32}") && !spMerchant.equals(subMerchant));
            require(attemptNo!=null && attemptNo.matches("[A-Za-z0-9_-]{1,32}") &&
                amountCents>0 && amountCents<=Integer.MAX_VALUE && expiresAt>0);
        }
        // Echoed in the authenticated transaction. No raw customer or tenant ID in attach.
        String binding() {
            return digest(("WECHAT_ISV_PS\nAPP\nCNY\n"+clubId+"\n"+orderId+"\n"+buyerId+"\n"+actionId+
                "\n"+configVersion+"\n"+appId+"\n"+spMerchant+"\n"+subMerchant+"\n"+attemptNo+
                "\n"+amountCents+"\n"+expiresAt+"\n").getBytes(UTF_8));
        }
        @Override public String toString() { return "WeChat APP attempt"; }
    }

    record Launch(String appId,String partnerId,String prepayId,String packageValue,String nonceStr,
                  String timeStamp,String sign) {
        @Override public String toString() { return "WeChat APP launch"; }
    }

    void check(Attempt attempt) {
        require(attempt!=null && app.equals(attempt.appId()) && wire.merchant().equals(attempt.spMerchant()));
    }

    // The provider signs prepay_id but does not echo the order. Only a trusted,
    // request-bound transport can produce this object. The journal reserves its
    // non-reversible digest and checks the lease before releasing SDK arguments.
    final class Prepay {
        private final Attempt original;
        private final String id;
        private Prepay(Attempt original,String id) { this.original=original; this.id=id; }
        String fingerprint() { return digest(id.getBytes(UTF_8)); }
        Launch signFor(Attempt owner) {
            require(original.equals(owner));
            long time=wire.now();
            require(time<owner.expiresAt());
            String random=nonce();
            return new Launch(app,wire.merchant(),id,"Sign=WXPay",random,Long.toString(time),
                wire.signApp(app,time,random,id));
        }
        @Override public String toString() { return "WeChat APP prepay response"; }
    }

    Prepay prepay(Attempt attempt,String description) {
        check(attempt);
        long remaining=attempt.expiresAt()-wire.now();
        // The channel will otherwise extend the shortest order to one minute.
        require(remaining>=90 && remaining<=900 && description!=null && !description.isBlank() &&
            description.codePointCount(0,description.length())<=127 && description.chars().noneMatch(Character::isISOControl));
        String expire=Instant.ofEpochSecond(attempt.expiresAt()).atOffset(ZoneOffset.ofHours(8))
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        var response=wire.exchange(BASE+"app",Map.of(
            "sp_appid",app,"sp_mchid",wire.merchant(),"sub_mchid",attempt.subMerchant(),
            "description",description,"out_trade_no",attempt.attemptNo(),"time_expire",expire,
            "notify_url",notifyUrl.toASCIIString(),"attach",attempt.binding(),
            "amount",Map.of("total",attempt.amountCents(),"currency","CNY"),
            "settle_info",Map.of("profit_sharing",true)),200);
        return verifiedPrepay(attempt,response);
    }

    Prepay verifiedPrepay(Attempt attempt,WeChatV3.Response response) {
        check(attempt);
        var result=parse(response.body());
        String prepay=text(result,"prepay_id");
        require(result.size()==1 && prepay.matches("[A-Za-z0-9_-]{1,64}"));
        return new Prepay(attempt,prepay);
    }

    private String orderPath(Attempt attempt) { return BASE+"out-trade-no/"+attempt.attemptNo(); }

    // A signed 204 acknowledges a close command, NOT permission for a new payment.
    // A separate signed status query plus the DB gates must confirm an unpaid closure.
    void closeExpired(Attempt attempt) {
        check(attempt);
        require(wire.now()>=attempt.expiresAt());
        var response=wire.exchange(orderPath(attempt)+"/close",
            Map.of("sp_mchid",wire.merchant(),"sub_mchid",attempt.subMerchant()),204);
        require(response.body().length==0);
    }

    enum Outcome { PAID, CLOSED_UNPAID, PENDING, MANUAL_REVIEW }
    record Evidence(Attempt attempt,Outcome outcome,String transactionId,Instant paidAt,
                    String eventId,String bodyDigest) {
        @Override public String toString() { return "WeChat APP evidence: "+outcome; }
    }

    Evidence query(Attempt attempt) {
        check(attempt);
        byte[] body=wire.exchange(orderPath(attempt)+"?sp_mchid="+wire.merchant()+
            "&sub_mchid="+attempt.subMerchant(),null,200).body();
        return match(attempt,parse(body),null,digest(body));
    }

    interface Original {
        Attempt find(String spMerchant,String subMerchant,String attemptNo);
    }

    Evidence paymentNotice(HttpHeaders headers,byte[] body,Original original) {
        var notice=wire.authenticate(headers,body,"TRANSACTION.SUCCESS","transaction");
        JsonNode payload=notice.plaintext();
        require("SUCCESS".equals(text(payload,"trade_state")) && wire.merchant().equals(text(payload,"sp_mchid"))
            && app.equals(text(payload,"sp_appid")) && !payload.has("sub_appid"));
        String merchant=text(payload,"sub_mchid"),number=text(payload,"out_trade_no");
        require(merchant.matches("[0-9]{1,32}") && number.matches("[A-Za-z0-9_-]{1,32}"));
        var attempt=original.find(wire.merchant(),merchant,number);
        check(attempt);
        return match(attempt,payload,notice.eventId(),notice.bodyDigest());
    }

    private Evidence match(Attempt a,JsonNode tx,String eventId,String digest) {
        require(a.spMerchant().equals(text(tx,"sp_mchid")) && a.subMerchant().equals(text(tx,"sub_mchid")) &&
            a.appId().equals(text(tx,"sp_appid")) && !tx.has("sub_appid") && a.attemptNo().equals(text(tx,"out_trade_no")));
        String state=text(tx,"trade_state");
        boolean success="SUCCESS".equals(state);
        if(success || tx.has("trade_type")) require("APP".equals(text(tx,"trade_type")));
        if(success || tx.has("attach")) require(a.binding().equals(text(tx,"attach")));
        boolean paymentTrace=tx.has("transaction_id") || tx.has("success_time");
        if(success || tx.has("amount")) {
            var amount=tx.path("amount");
            var total=amount.path("total");
            require(total.isIntegralNumber() && total.canConvertToLong() && total.longValue()==a.amountCents() &&
                "CNY".equals(text(amount,"currency")));
            if(success || amount.has("payer_currency")) require("CNY".equals(text(amount,"payer_currency")));
            if(success || amount.has("payer_total")) {
                var actual=amount.path("payer_total");
                require(actual.isIntegralNumber() && actual.canConvertToLong() && actual.longValue()>=0);
                if(success) require(actual.longValue()<=a.amountCents());
                if(actual.longValue()>0) paymentTrace=true;
            }
        }
        if(!success) {
            // A purportedly unpaid response cannot also carry payment evidence.
            Outcome result=paymentTrace?Outcome.MANUAL_REVIEW:switch(state) {
                case "NOTPAY","USERPAYING" -> Outcome.PENDING;
                case "CLOSED" -> tx.has("attach") && tx.has("amount") && tx.has("trade_type")
                    ? Outcome.CLOSED_UNPAID : Outcome.MANUAL_REVIEW;
                default -> Outcome.MANUAL_REVIEW;
            };
            return new Evidence(a,result,null,null,eventId,digest);
        }
        String transaction=text(tx,"transaction_id");
        require(transaction.matches("[0-9]{1,32}"));
        try {
            String when=text(tx,"success_time");
            require(when.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(Z|[+-][0-9]{2}:[0-9]{2})"));
            Instant paidAt=OffsetDateTime.parse(when).toInstant();
            require(paidAt.getEpochSecond()>=0 && paidAt.getEpochSecond()<=wire.now()+300);
            return new Evidence(a,Outcome.PAID,transaction,paidAt,eventId,digest);
        } catch(DateTimeParseException ex) { throw new Unconfirmed(); }
    }
}
