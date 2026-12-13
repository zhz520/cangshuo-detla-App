package cn.cangshuo.delta;

import java.io.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.security.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Signed partner bill intake. No network implementation or Spring bean.
 * The two injected legs must use origin-bound TLS, timeouts, no redirects,
 * no transparent decompression and no logging of URLs, headers or contents.
 */
final class WeChatBill {
    static final int MAX_BYTES=8*1024*1024, MAX_ROWS=20_000;
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
        .withResolverStyle(ResolverStyle.STRICT);
    private static final String TRADE=
        "交易时间,公众账号ID,商户号,特约商户号,设备号,微信订单号,商户订单号,用户标识,交易类型,交易状态,付款银行,货币种类,"
        +"应结订单金额,代金券金额,微信退款单号,商户退款单号,退款金额,充值券退款金额,退款类型,退款状态,商品名称,商户数据包,手续费,费率,订单金额,申请退款金额,费率备注";
    private static final String TRADE_TOTAL="总交易单数,应结订单总金额,退款总金额,充值券退款总金额,手续费总金额,订单总金额,申请退款总金额";
    private static final String SHARING="分账时间,分账发起方,分账方,微信订单号,微信分账/回退单号,分账明细单号,商户分账/回退单号,订单金额,分账接收方,金额,业务类型,处理状态,分账描述,备注";
    private static final String SHARING_TOTAL="总条数,分账成功出资金,分账失败已转回分账方,解冻资金给分账方,分账回退资金";
    enum Kind { TRADE_ALL, SHARING }
    enum Problem { MISSING_BILL, GENERATING, MANIFEST, DATE, FILE, LIMIT, DIGEST, SHAPE, TOTALS,
        DUPLICATE, SCOPE, UNSUPPORTED, EMPTY, SNAPSHOT, UNKNOWN_STATE, DISCOUNT, REFUND_INITIATED,
        SHARING_NOT_SETTLED, CHECK_REQUIRED, PAYMENT_SLICE_ONLY }
    static final class Unavailable extends RuntimeException {
        final Problem reason;
        Unavailable(Problem reason) { super(reason.name()); this.reason=reason; }
    }
    static void check(boolean valid,Problem problem) { if(!valid) throw new Unavailable(problem); }
    interface Files {
        Download open(WeChatV3.Request signed) throws IOException,InterruptedException;
    }
    record Download(int status,URI responseUri,InputStream body) {
        @Override public String toString() { return "WeChat bill stream"; }
    }
    record Scope(long club,long version,String app,String service,String sub) {
        @Override public String toString() { return "WeChat bill subject"; }
    }
    enum Type { PAY, CUSTOMER_REFUND, SPLIT_AND_UNFREEZE, COMMISSION_RETURN, UNFREEZE }
    // Deliberately never retain names, payer IDs, device numbers or free text.
    record Entry(Type type,String transaction,String merchantOrder,String providerNo,String actionNo,
                 String detail,String binding,long time,long amount,long face,long fee,boolean discounted,boolean eligible) {
        @Override public String toString() { return "WeChat bill entry"; }
    }
    record Verified(String manifestSha256,String fileSha256,List<Entry> entries) {
        Verified { entries=List.copyOf(entries); }
        @Override public String toString() { return "WeChat bill: "+entries.size()+" rows"; }
    }

    static Verified fetch(WeChatV3 wire,Files files,Scope scope,LocalDate day,Kind kind) {
        check(wire!=null && scope!=null && scope.sub()!=null && scope.app()!=null
            && scope.club()>0 && scope.version()>0 && wire.merchant().equals(scope.service())
            && scope.service().matches("[0-9]{8,12}") && scope.sub().matches("[0-9]{8,12}")
            && !scope.sub().equals(scope.service()) && scope.app().matches("wx[A-Za-z0-9]{1,30}"),Problem.SCOPE);
        long started=wire.now();
        LocalDate today=Instant.ofEpochSecond(started).atZone(ZONE).toLocalDate();
        check(day!=null && day.isBefore(today) && !day.isBefore(today.minusMonths(3)),Problem.DATE);
        check(kind!=null,Problem.UNSUPPORTED);
        try {
            var signed=wire.billManifest(kind==Kind.SHARING,day.toString(),scope.sub());
            var document=WeChatV3.parse(signed.body());
            if(signed.status()==400) {
                throw new Unavailable(switch(document.path("code").asText()) {
                    case "NO_STATEMENT_EXIST" -> Problem.MISSING_BILL;
                    case "STATEMENT_CREATING" -> Problem.GENERATING;
                    default -> Problem.MANIFEST;
                });
            }
            check(document.size()==3 && "SHA1".equals(WeChatV3.text(document,"hash_type")),Problem.MANIFEST);
            String hash=WeChatV3.text(document,"hash_value");
            check(hash.matches("[a-fA-F0-9]{40}"),Problem.MANIFEST);
            long ts=Long.parseLong(signed.headers().firstValue("Wechatpay-Timestamp").orElseThrow());
            var request=wire.billRequest(WeChatV3.text(document,"download_url"));
            var reply=files.open(request);
            check(reply!=null && reply.body()!=null,Problem.FILE);
            byte[] bytes;
            try(var stream=reply.body()) {
                check(reply.status()==200 && request.uri().equals(reply.responseUri()),Problem.FILE);
                bytes=stream.readNBytes(MAX_BYTES+1);
            }
            check(bytes.length<=MAX_BYTES,Problem.LIMIT);
            long now=wire.now();
            check(now>=started && now-started<300 && Math.abs(now-ts)<300,Problem.MANIFEST);
            // SHA1 is the digest in this *signed* manifest, never a signature.
            check(MessageDigest.isEqual(MessageDigest.getInstance("SHA-1").digest(bytes),
                HexFormat.of().parseHex(hash)),Problem.DIGEST);
            return new Verified(WeChatV3.digest(signed.body()),WeChatV3.digest(bytes),parse(bytes,scope,day,kind));
        } catch(WeChatV3.Unconfirmed ex) { throw new Unavailable(Problem.MANIFEST); }
        catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new Unavailable(Problem.FILE);
        } catch(CharacterCodingException ex) { throw new Unavailable(Problem.SHAPE); }
        catch(IOException | GeneralSecurityException ex) { throw new Unavailable(Problem.FILE); }
        catch(ArithmeticException | IllegalArgumentException | DateTimeException ex) { throw new Unavailable(Problem.SHAPE); }
    }

    private static List<Entry> parse(byte[] bytes,Scope scope,LocalDate day,Kind kind) throws IOException {
        String content=UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        check(content.indexOf('\r')<0 || !content.replace("\r\n","").contains("\r"),Problem.SHAPE);
        var input=new BufferedReader(new StringReader(content));
        boolean trade=kind==Kind.TRADE_ALL;
        check((trade?TRADE:SHARING).equals(input.readLine()),Problem.UNSUPPORTED);
        long[] totals=new long[trade?7:5];
        List<Entry> entries=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        Map<String,String> owners=new HashMap<>();
        Map<String,Long> shared=new HashMap<>();
        for(;;) {
            String line=input.readLine();
            check(line!=null && line.length()<=8192,Problem.SHAPE);
            if(line.equals(trade?TRADE_TOTAL:SHARING_TOTAL)) break;
            check(entries.size()<MAX_ROWS,Problem.LIMIT);
            String[] f=fields(line,trade?27:14);
            LocalDateTime time=LocalDateTime.parse(f[0],TIME);
            check(day.equals(time.toLocalDate()),Problem.DATE);
            long second=time.atZone(ZONE).toEpochSecond();
            Entry e=trade?trade(f,scope,second,totals):sharing(f,scope,second,totals);
            check(seen.add(e.type()+":provider:"+e.providerNo()) && seen.add(e.type()+":merchant:"+e.actionNo()),Problem.DUPLICATE);
            if(trade) {
                same(owners,"tx:"+e.transaction(),e.merchantOrder()+"|"+e.binding());
                same(owners,"order:"+e.merchantOrder(),e.transaction());
            } else {
                check(seen.add("detail:"+e.detail()),Problem.DUPLICATE);
                same(owners,"tx:"+e.transaction(),Long.toString(e.face()));
                same(owners,"provider:"+e.providerNo(),e.transaction()+"|"+e.actionNo());
                same(owners,"order:"+e.actionNo(),e.providerNo());
                if(e.type()!=Type.COMMISSION_RETURN)
                    check(shared.merge(e.transaction(),e.amount(),Math::addExact)<=e.face(),Problem.TOTALS);
            }
            totals[0]++;
            entries.add(e);
        }
        String[] summary=fields(input.readLine(),totals.length);
        check(input.readLine()==null,Problem.SHAPE);
        check(!entries.isEmpty(),Problem.EMPTY);
        check(summary[0].matches("[0-9]{1,8}([.]0{1,2})?") && new java.math.BigDecimal(summary[0]).longValueExact()==entries.size(),
            Problem.TOTALS);
        for(int i=1;i<totals.length;i++) check(cents(summary[i],trade && i==4)==totals[i],Problem.TOTALS);
        return entries;
    }

    private static void same(Map<String,String> owners,String key,String value) {
        check(owners.computeIfAbsent(key,k->value).equals(value),Problem.SCOPE);
    }

    private static String[] fields(String row,int n) {
        check(row!=null && row.length()<=8192 && row.chars().noneMatch(Character::isISOControl),Problem.SHAPE);
        // APIv3 escapes delimiters in custom data before generating text files.
        String[] cells=row.split(",",n+1);
        check(cells.length==n,Problem.SHAPE);
        for(int i=0;i<n;i++) {
            check(cells[i].startsWith("`"),Problem.SHAPE);
            cells[i]=cells[i].substring(1);
        }
        return cells;
    }

    private static long cents(String value,boolean signed) {
        check(value.matches((signed?"-?":"")+"[0-9]{1,17}([.][0-9]{1,2})?"),Problem.SHAPE);
        return new java.math.BigDecimal(value).movePointRight(2).longValueExact();
    }
    private static String id(String s) {
        check(s.matches("[0-9]{1,64}") && !s.matches("0+"),Problem.SHAPE);
        return s;
    }
    private static String business(String s) {
        check(s.matches("[A-Za-z0-9_:-]{1,64}") && !s.equals("0"),Problem.SHAPE);
        return s;
    }
    private static void add(long[] totals,int index,long cents) {
        totals[index]=Math.addExact(totals[index],cents);
    }

    private static Entry trade(String[] f,Scope scope,long time,long[] totals) {
        check(scope.app().equals(f[1]) && scope.service().equals(f[2]) && scope.sub().equals(f[3]),Problem.SCOPE);
        check(f[8].equals("APP") && f[11].equals("CNY"),Problem.UNSUPPORTED);
        check(f[23].endsWith("%"),Problem.SHAPE);
        long rateBps=cents(f[23].substring(0,f[23].length()-1),false);
        check(rateBps<=10_000,Problem.SHAPE);
        String transaction=id(f[5]),order=business(f[6]);
        long settle=cents(f[12],false),voucher=cents(f[13],false),refund=cents(f[16],false),
            prepaid=cents(f[17],false),fee=cents(f[22],true),face=cents(f[24],false),request=cents(f[25],false);
        add(totals,1,settle); add(totals,2,refund); add(totals,3,prepaid); add(totals,4,fee);
        add(totals,5,face); add(totals,6,request);
        check(f[21].matches("[a-f0-9]{64}"),Problem.SCOPE);
        if(f[9].equals("SUCCESS")) {
            check(face>0 && face>=settle && voucher<=face && voucher>=face-settle && fee>=0 && fee<=settle
                && f[14].equals("0") && f[15].equals("0") && refund==0 && prepaid==0 && request==0
                && f[18].isEmpty() && f[19].isEmpty(),Problem.SHAPE);
            return new Entry(Type.PAY,transaction,order,transaction,order,null,f[21],time,settle,face,fee,
                voucher>0 || face!=settle,true);
        }
        check(f[9].equals("REFUND") && Set.of("ORIGINAL","BALANCE","PLATFORM-ORIGINAL","PLATFORM-BALANCE").contains(f[18])
            && Set.of("SUCCESS","PROCESSING","FAIL","CHANGE").contains(f[19]),Problem.UNSUPPORTED);
        check(face==0 && settle==0 && voucher==0 && request>0 && request>=refund && refund>=prepaid && fee<=0 && fee>=-refund,
            Problem.SHAPE);
        // The bill dates the application, not the refund outcome. Never infer finality here.
        return new Entry(Type.CUSTOMER_REFUND,transaction,order,id(f[14]),business(f[15]),null,f[21],
            time,refund,request,fee,prepaid>0 || request!=refund,"ORIGINAL".equals(f[18]) && "SUCCESS".equals(f[19]));
    }

    private static Entry sharing(String[] f,Scope scope,long time,long[] totals) {
        check(scope.service().equals(f[1]) && scope.sub().equals(f[2]),Problem.SCOPE);
        check(f[11].equals("成功"),Problem.UNSUPPORTED);
        long face=cents(f[7],false),amount=cents(f[9],false);
        check(face>0 && amount>0 && amount<=face,Problem.SHAPE);
        Type type=switch(f[10]) {
            case "分出" -> Type.SPLIT_AND_UNFREEZE;
            case "分账回退" -> Type.COMMISSION_RETURN;
            case "解冻","逾期解冻" -> Type.UNFREEZE;
            default -> throw new Unavailable(Problem.UNSUPPORTED);
        };
        check(f[8].equals(type==Type.UNFREEZE?scope.sub():scope.service()),Problem.SCOPE);
        add(totals,type==Type.SPLIT_AND_UNFREEZE?1:type==Type.UNFREEZE?3:4,amount);
        return new Entry(type,id(f[3]),null,id(f[4]),business(f[6]),id(f[5]),null,time,amount,face,0,false,!"逾期解冻".equals(f[10]));
    }
}
