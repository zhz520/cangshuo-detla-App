package cn.cangshuo.delta;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.security.*;
import java.security.interfaces.*;
import java.time.Clock;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * APIv3 public-key mode. Deliberately not a WeChatIsv bean: obtaining wire
 * evidence is not a settlement, and must never open Trade.quote's live gate.
 */
final class WeChatV3 {
    private static final JsonMapper JSON=JsonMapper.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    static final String ORIGIN="https://api.mch.weixin.qq.com";
    static final int LIMIT=256*1024;
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final byte LF=10;

    /** Production implementation must bound the stream, never redirect, log payloads or auto-retry a POST. */
    interface Transport {
        Response exchange(Request request) throws IOException, InterruptedException;
    }

    record Request(String method,URI uri,String authorization,byte[] body) {
        Request { body=body.clone(); }
        @Override public byte[] body() { return body.clone(); }
        @Override public String toString() { return "WeChat APIv3 request"; }
    }
    record Response(int status,HttpHeaders headers,byte[] body) {
        Response { require(body!=null && body.length<=LIMIT); body=body.clone(); }
        @Override public byte[] body() { return body.clone(); }
        @Override public String toString() { return "WeChat APIv3 response: "+status; }
    }

    // Every fault (including HTTP 4xx or an unsigned response) is non-terminal.
    // A caller that has claimed a POST must query the original number, never resubmit.
    static final class Unconfirmed extends RuntimeException {
        Unconfirmed() { super("WeChat APIv3 result not confirmed"); }
    }
    static void require(boolean condition) { if(!condition) throw new Unconfirmed(); }

    private final String merchant,serial;
    private final RSAPrivateKey signingKey;
    private final Map<String,RSAPublicKey> platformKeys;
    private final SecretKeySpec apiKey;
    private final Clock clock;
    private final Transport transport;

    WeChatV3(String merchant,String serial,RSAPrivateKey signingKey,Map<String,RSAPublicKey> platformKeys,
             byte[] apiKey,Clock clock,Transport transport) {
        require(merchant!=null && merchant.matches("[0-9]{1,32}") && serial!=null && serial.matches("[0-9A-F]{1,64}"));
        require(signingKey!=null && signingKey.getModulus().bitLength()==2048 && apiKey!=null && apiKey.length==32);
        require(platformKeys!=null && !platformKeys.isEmpty());
        this.platformKeys=Map.copyOf(platformKeys);
        this.platformKeys.forEach((id,key)->require(id.matches("PUB_KEY_ID_[0-9]{1,64}") &&
            key.getModulus().bitLength()==2048 && !key.getModulus().equals(signingKey.getModulus())));
        this.merchant=merchant;
        this.serial=serial;
        this.signingKey=signingKey;
        this.apiKey=new SecretKeySpec(apiKey,"AES");
        this.clock=Objects.requireNonNull(clock);
        this.transport=Objects.requireNonNull(transport);
    }

    String merchant() { return merchant; }
    long now() { return clock.instant().getEpochSecond(); }
    static String nonce() {
        byte[] value=new byte[16];
        RANDOM.nextBytes(value);
        return HexFormat.of().formatHex(value);
    }
    static String digest(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch(NoSuchAlgorithmException ex) { throw new Unconfirmed(); }
    }

    private String sign(String prefix,byte[] body) {
        try {
            var signer=Signature.getInstance("SHA256withRSA");
            signer.initSign(signingKey);
            signer.update(prefix.getBytes(UTF_8));
            signer.update(body);
            signer.update(LF);
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch(GeneralSecurityException ex) { throw new Unconfirmed(); }
    }
    String signApp(String app,long time,String nonce,String prepay) {
        return sign(app+"\n"+time+"\n"+nonce+"\n",prepay.getBytes(UTF_8));
    }

    private Request signed(String method,String path,byte[] json) {
        String random=nonce();
        long ts=now();
        String signature=sign(method+"\n"+path+"\n"+ts+"\n"+random+"\n",json);
        String authorization="WECHATPAY2-SHA256-RSA2048 mchid=\""+merchant+"\",nonce_str=\""+random+
            "\",timestamp=\""+ts+"\",serial_no=\""+serial+"\",signature=\""+signature+"\"";
        return new Request(method,URI.create(ORIGIN+path),authorization,json);
    }

    Response exchange(String path,Map<String,Object> body,int expectedStatus) {
        require(path.startsWith("/v3/") && path.matches("[A-Za-z0-9_/?=&-]+"));
        try {
            byte[] json=body==null?new byte[0]:JSON.writeValueAsBytes(body);
            return send(signed(body==null?"GET":"POST",path,json),expectedStatus,false);
        } catch(IOException ex) { throw new Unconfirmed(); }
    }

    Response billManifest(boolean split,String day,String subMerchant) {
        require(day.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && subMerchant.matches("[0-9]{8,12}"));
        String path=(split?"/v3/profitsharing/bills":"/v3/bill/tradebill")
            +"?bill_date="+day+"&sub_mchid="+subMerchant+(split?"":"&bill_type=ALL");
        return send(signed("GET",path,new byte[0]),200,true);
    }

    // Only the two official file paths. No scheme override, extra fields,
    // URL decoding, fragments, secondary origins, ports or redirects.
    Request billRequest(String url) {
        require(url.startsWith(ORIGIN+"/") && url.length()<=2048);
        String path=url.substring(ORIGIN.length());
        require(path.matches("/v3/(billdownload/file|bill/downloadurl)\\?token=[A-Za-z0-9._~+/=-]+"));
        return signed("GET",path,new byte[0]);
    }

    private Response send(Request request,int expectedStatus,boolean acceptBillError) {
        try {
            var reply=transport.exchange(request);
            require(reply!=null && (reply.status()==expectedStatus || (acceptBillError && reply.status()==400)));
            verify(reply.headers(),reply.body);
            return reply;
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new Unconfirmed();
        } catch(IOException ex) { throw new Unconfirmed(); }
    }

    private static String header(HttpHeaders headers,String name) {
        var values=headers.allValues("Wechatpay-"+name);
        require(values.size()==1);
        return values.getFirst();
    }

    private void verify(HttpHeaders headers,byte[] body) {
        require(headers!=null && body!=null && body.length<=LIMIT);
        var key=platformKeys.get(header(headers,"Serial"));
        String ts=header(headers,"Timestamp"),random=header(headers,"Nonce");
        String signature=header(headers,"Signature");
        require(key!=null && ts.matches("[0-9]{10}") && random.matches("[A-Za-z0-9_-]{1,64}") && signature.length()==344);
        if(!headers.allValues("Wechatpay-Signature-Type").isEmpty())
            require("WECHATPAY2-SHA256-RSA2048".equals(header(headers,"Signature-Type")));
        require(Math.abs(now()-Long.parseLong(ts))<300);
        try {
            var verifier=Signature.getInstance("SHA256withRSA");
            verifier.initVerify(key);
            verifier.update((ts+"\n"+random+"\n").getBytes(UTF_8));
            verifier.update(body);
            verifier.update(LF);
            require(verifier.verify(Base64.getDecoder().decode(signature)));
        } catch(IllegalArgumentException | GeneralSecurityException ex) { throw new Unconfirmed(); }
    }

    static JsonNode parse(byte[] bytes) {
        try {
            var value=JSON.readTree(bytes);
            require(value!=null && value.isObject());
            return value;
        } catch(IOException ex) { throw new Unconfirmed(); }
    }
    static String text(JsonNode input,String name) {
        String value=input.path(name).textValue();
        require(value!=null && !value.isBlank());
        return value;
    }

    record Notice(String eventId,String bodyDigest,JsonNode plaintext) {
        @Override public String toString() { return "WeChat APIv3 notice"; }
    }

    Notice authenticate(HttpHeaders headers,byte[] bytes,String expectedEvent,String expectedType) {
        require(bytes!=null && bytes.length<=LIMIT);
        byte[] raw=bytes.clone();
        verify(headers,raw); // No JSON parsing, routing, lookup or decryption before verification.
        var notice=parse(raw);
        String eventId=text(notice,"id");
        require(eventId.matches("[a-zA-Z0-9_-]{1,36}") && expectedEvent.equals(text(notice,"event_type")) &&
            "encrypt-resource".equals(text(notice,"resource_type")));
        var resource=notice.path("resource");
        require("AEAD_AES_256_GCM".equals(text(resource,"algorithm")) && expectedType.equals(text(resource,"original_type")));
        String aad=resource.path("associated_data").textValue();
        byte[] iv=text(resource,"nonce").getBytes(UTF_8);
        require((!resource.has("associated_data") || (aad!=null && aad.length()<=16)) && iv.length==12);
        try {
            var decryptor=Cipher.getInstance("AES/GCM/NoPadding");
            decryptor.init(Cipher.DECRYPT_MODE,apiKey,new GCMParameterSpec(128,iv));
            if(aad!=null) decryptor.updateAAD(aad.getBytes(UTF_8));
            var payload=decryptor.doFinal(Base64.getDecoder().decode(text(resource,"ciphertext")));
            return new Notice(eventId,digest(raw),parse(payload));
        } catch(IllegalArgumentException | GeneralSecurityException ex) { throw new Unconfirmed(); }
    }
}
