package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.time.*;
import java.time.format.*;
import java.util.*;
import static cn.cangshuo.delta.WeChatAppPayments.*;
import static cn.cangshuo.delta.WeChatV3.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** A pinned partner route. No default credentials, live transport, fallback or auto-registration. */
record WeChatPayProvider(WeChatAppJournal.Profile profile,String app,URI notifyUrl,WeChatV3 wire) implements WeChatIsv {
    WeChatPayProvider {
        require(profile.spMerchant().equals(wire.merchant()));
        new WeChatAppPayments(wire,app,notifyUrl);
    }
    @Override public String toString() { return "Pinned APP payment route"; }
    public Map<String,Object> launch(Instruction payment) { return Map.of(); } // Only after durable reservation.
    public boolean confirmsLocally(Instruction action) { return false; }

    record Group(String number,Long batch,List<Attempt> items,long total,long expires) {
        Group {
            items=List.copyOf(items);
            require(!items.isEmpty() && items.size()<=30 && (batch!=null)==(items.size()>1));
            Attempt first=items.getFirst();
            require(batch==null?number.equals(first.attemptNo()):number.matches("C[0-9]{5,31}"));
            require(total>0 && total<=Integer.MAX_VALUE && total==items.stream().mapToLong(Attempt::amountCents).sum());
            require(expires==items.stream().mapToLong(Attempt::expiresAt).min().orElseThrow());
            long previous=0;
            for(var a:items) {
                require(a.orderId()>previous && a.buyerId()==first.buyerId() && a.clubId()==first.clubId()
                    && a.configVersion()==first.configVersion() && a.appId().equals(first.appId())
                    && a.spMerchant().equals(first.spMerchant()) && a.subMerchant().equals(first.subMerchant()));
                previous=a.orderId();
            }
        }
        Attempt first() { return items.getFirst(); }
        boolean combined() { return batch!=null; }
        @Override public String toString() { return "APP payment group"; }
    }

    private static final String COMBINE="/v3/combine-transactions/";
    private static final String SINGLE="/v3/pay/partner/transactions/";
    private static String queryPath(Group group) {
        var a=group.first();
        return (group.combined()?COMBINE:SINGLE)+"out-trade-no/"+group.number()+
            (group.combined()?"":"?sp_mchid="+a.spMerchant()+"&sub_mchid="+a.subMerchant());
    }

    // The original signed prepay is kept in memory. Only its ownership digest reaches the DB.
    WeChatAppPayments.Prepay prepay(Group group,List<String> titles) {
        var payments=new WeChatAppPayments(wire,app,notifyUrl);
        if(!group.combined()) return payments.prepay(group.first(),titles.getFirst());
        long remaining=group.expires()-wire.now();
        require(remaining>=90 && remaining<=900 && titles.size()==group.items().size());
        List<Object> items=new ArrayList<>();
        for(var a:group.items()) {
            payments.check(a);
            String title=titles.get(items.size());
            require(title!=null && !title.isBlank() && title.codePointCount(0,title.length())<=127
                && title.chars().noneMatch(Character::isISOControl));
            items.add(Map.of("mchid",a.spMerchant(),"sub_mchid",a.subMerchant(),"out_trade_no",a.attemptNo(),
                "description",title,"attach",a.binding(),"settle_info",Map.of("profit_sharing",true),
                "amount",Map.of("total_amount",a.amountCents(),"currency","CNY")));
        }
        String expire=Instant.ofEpochSecond(group.expires()).atOffset(ZoneOffset.ofHours(8))
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        var response=wire.exchange(COMBINE+"app",Map.of("combine_appid",app,"combine_mchid",profile.spMerchant(),
            "combine_out_trade_no",group.number(),"time_expire",expire,"notify_url",notifyUrl.toASCIIString(),
            "sub_orders",items),200);
        return payments.verifiedPrepay(group.first(),response);
    }

    void close(Group group) {
        require(wire.now()>=group.expires());
        if(!group.combined()) {
            new WeChatAppPayments(wire,app,notifyUrl).closeExpired(group.first());
            return;
        }
        var orders=group.items().stream().map(a->Map.of("mchid",a.spMerchant(),"sub_mchid",a.subMerchant(),
            "out_trade_no",a.attemptNo())).toList();
        require(wire.exchange(queryPath(group)+"/close",Map.of("combine_appid",app,"sub_orders",orders),204).body().length==0);
    }

    record Signature(String body,String signature,String nonce,String transcript,long signed) {
        boolean independent(Signature earlier) {
            return signed>=earlier.signed && !signature.equals(earlier.signature)
                && !nonce.equals(earlier.nonce) && !transcript.equals(earlier.transcript);
        }
        // V022 has a global signature uniqueness constraint per action. Keep the
        // two exact envelope signature hashes in wx_pay_proof, and domain-separate
        // their member references by the immutable signed attach of each child.
        String forMember(Group group,Attempt a) {
            return group.combined()?digest(("COMBINE\n"+signature+"\n"+a.binding()).getBytes(UTF_8)):signature;
        }
    }

    private Signature signature(HttpHeaders headers,byte[] body) {
        String nonce=headers.firstValue("Wechatpay-Nonce").orElseThrow();
        String ts=headers.firstValue("Wechatpay-Timestamp").orElseThrow();
        byte[] prefix=(ts+"\n"+nonce+"\n").getBytes(UTF_8);
        byte[] transcript=Arrays.copyOf(prefix,prefix.length+body.length+1);
        System.arraycopy(body,0,transcript,prefix.length,body.length);
        transcript[transcript.length-1]=10;
        return new Signature(digest(body),
            digest(Base64.getDecoder().decode(headers.firstValue("Wechatpay-Signature").orElseThrow())),
            digest(nonce.getBytes(UTF_8)),digest(transcript),Long.parseLong(ts));
    }

    record Line(String transaction,Long paid) {}
    record Result(String state,String parent,List<Line> lines,String fingerprint,Signature proof) {
        boolean terminal() { return state.equals("PAID") || state.equals("CLOSED_UNPAID"); }
        @Override public String toString() { return "Authenticated payment "+state; }
    }

    Result query(Group group) {
        var reply=wire.exchange(queryPath(group),null,200);
        var proof=signature(reply.headers(),reply.body());
        try { return inspect(group,parse(reply.body()),proof); }
        catch(Unconfirmed malformed) { return conflict(proof); }
    }

    record Event(String groupNo,String eventId,JsonNode payload,Signature proof) {
        @Override public String toString() { return "Verified APP payment event"; }
    }
    Event authenticate(HttpHeaders headers,byte[] body) {
        var notice=wire.authenticate(headers,body,"TRANSACTION.SUCCESS","transaction");
        var payload=notice.plaintext();
        boolean combined=payload.has("combine_out_trade_no");
        require(profile.spMerchant().equals(text(payload,combined?"combine_mchid":"sp_mchid"))
                && app.equals(text(payload,combined?"combine_appid":"sp_appid")));
        String group=text(payload,combined?"combine_out_trade_no":"out_trade_no");
        require(group.matches("[PC][0-9]{1,31}"));
        return new Event(group,notice.eventId(),payload,signature(headers,body));
    }

    private static Result conflict(Signature proof) {
        return new Result("REVIEW",null,List.of(),proof.body(),proof);
    }

    Result inspect(Group group,JsonNode payload,Signature proof) {
        try {
            boolean combined=group.combined();
            require(profile.spMerchant().equals(text(payload,combined?"combine_mchid":"sp_mchid"))
                && app.equals(text(payload,combined?"combine_appid":"sp_appid"))
                && group.number().equals(text(payload,combined?"combine_out_trade_no":"out_trade_no"))
                && !payload.has("sub_appid") && payload.has("sub_orders")==combined
                && payload.has("combine_out_trade_no")==combined && payload.has("out_trade_no")!=combined);
            Map<String,JsonNode> orders=new HashMap<>();
            if(combined) {
                var children=payload.path("sub_orders");
                require(children.isArray() && children.size()==group.items().size());
                for(var child:children) require(orders.put(text(child,"out_trade_no"),child)==null);
            } else orders.put(group.number(),payload);
            String parent=payload.has("combine_transaction_id")?text(payload,"combine_transaction_id"):null;
            require(parent==null || (combined && parent.matches("[0-9]{1,64}")));
            var lines=new ArrayList<Line>();
            var transactions=new HashSet<String>();
            var material=new StringBuilder(group.number()).append(':').append(parent);
            String state=null;
            for(var a:group.items()) {
                var child=orders.get(a.attemptNo());
                require(child!=null && a.spMerchant().equals(text(child,combined?"mchid":"sp_mchid"))
                    && a.subMerchant().equals(text(child,"sub_mchid")) && !child.has("sub_appid")
                    && "APP".equals(text(child,"trade_type")) && a.binding().equals(text(child,"attach")));
                String current=text(child,"trade_state");
                require(state==null || state.equals(current));
                state=current;
                var amount=child.path("amount");
                var total=amount.path(combined?"total_amount":"total");
                var payer=amount.path(combined?"payer_amount":"payer_total");
                require(total.isIntegralNumber() && total.canConvertToLong() && total.longValue()==a.amountCents()
                    && "CNY".equals(text(amount,"currency")) && (!amount.has("payer_currency")
                    || "CNY".equals(text(amount,"payer_currency"))));
                if(child.has("promotion_detail"))
                    require(child.path("promotion_detail").isArray() && child.path("promotion_detail").isEmpty());
                String transaction=null;
                Long paid=null;
                if(current.equals("SUCCESS")) {
                    require(payer.isIntegralNumber() && payer.canConvertToLong() && payer.longValue()==a.amountCents()
                        && "CNY".equals(text(amount,"payer_currency")));
                    transaction=text(child,"transaction_id");
                    require(transaction.matches("[0-9]{1,32}") && transactions.add(transaction));
                    String time=text(child,"success_time");
                    require(time.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(Z|[+-][0-9]{2}:[0-9]{2})"));
                    paid=OffsetDateTime.parse(time).toEpochSecond();
                    require(paid>=a.expiresAt()-900 && paid<group.expires() && paid<=proof.signed());
                } else {
                    require(Set.of("CLOSED","NOTPAY","USERPAYING").contains(current) && !child.has("transaction_id")
                        && !child.has("success_time") && parent==null && (payer.isMissingNode()
                        || (payer.isIntegralNumber() && payer.canConvertToLong() && payer.longValue()==0)));
                }
                material.append('\n').append(a.binding()).append(':').append(state).append(':').append(transaction).append(':').append(paid);
                lines.add(new Line(transaction,paid));
            }
            String result=switch(state) { case "SUCCESS" -> "PAID"; case "CLOSED" -> "CLOSED_UNPAID"; default -> state; };
            return new Result(result,parent,List.copyOf(lines),digest(material.toString().getBytes(UTF_8)),proof);
        } catch(Unconfirmed | DateTimeParseException invalid) { return conflict(proof); }
    }
}
