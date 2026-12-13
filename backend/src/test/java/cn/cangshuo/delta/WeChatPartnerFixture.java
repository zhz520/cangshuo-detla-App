package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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

final class WeChatPartnerFixture {
    private static final ObjectMapper JSON=new ObjectMapper();
    static final String KEY_ID="PUB_KEY_ID_000000000123";
    static final String APP="wx1234567890abcd11", SP="1000000011", SUB="2000000022";
    static final URI NOTIFY=URI.create("https://payments.invalid/api/channel/notice");
    static final byte[] API_KEY=new byte[32];
    static KeyPair issuer,platform;

    static {
        try {
            var pair=KeyPairGenerator.getInstance("RSA");
            pair.initialize(2048);
            issuer=pair.generateKeyPair();
            platform=pair.generateKeyPair();
            new SecureRandom().nextBytes(API_KEY);
        } catch(GeneralSecurityException ex) { throw new AssertionError(ex); }
    }

    static WeChatV3 wire(WeChatV3.Transport transport,Clock clock) {
        byte[] key=API_KEY.clone();
        var keys=new HashMap<String,RSAPublicKey>();
        keys.put(KEY_ID,(RSAPublicKey)platform.getPublic());
        var result=new WeChatV3(SP,"ABC123",(RSAPrivateKey)issuer.getPrivate(),keys,key,clock,transport);
        Arrays.fill(key,(byte)0);
        keys.clear();
        return result;
    }

    record WireReply(int status,Map<String,List<String>> headers,byte[] body) {
        HttpHeaders signed() { return HttpHeaders.of(headers,(k,v)->true); }
    }

    static WireReply sign(int status,byte[] bytes,long ts) throws Exception {
        String random="nonce"+UUID.randomUUID().toString().replace("-","").substring(0,20);
        var signer=Signature.getInstance("SHA256withRSA");
        signer.initSign(platform.getPrivate());
        signer.update((ts+"\n"+random+"\n").getBytes(UTF_8));
        signer.update(bytes);
        signer.update((byte)10);
        Map<String,List<String>> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("Wechatpay-Serial",List.of(KEY_ID));
        headers.put("Wechatpay-Timestamp",List.of(String.valueOf(ts)));
        headers.put("Wechatpay-Nonce",List.of(random));
        headers.put("Wechatpay-Signature",List.of(Base64.getEncoder().encodeToString(signer.sign())));
        return new WireReply(status,headers,bytes);
    }

    static WireReply notice(ObjectNode tx,String aad,boolean validTag,String eventId,long ts) throws Exception {
        String iv=UUID.randomUUID().toString().replace("-","").substring(0,12);
        var cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(API_KEY,"AES"),new GCMParameterSpec(128,iv.getBytes(UTF_8)));
        if(aad!=null) cipher.updateAAD(aad.getBytes(UTF_8));
        byte[] bytes=cipher.doFinal(JSON.writeValueAsBytes(tx));
        if(!validTag) bytes[0]^=1;
        var event=JSON.createObjectNode().put("id",eventId)
            .put("event_type","TRANSACTION.SUCCESS").put("resource_type","encrypt-resource");
        var resource=event.putObject("resource").put("nonce",iv).put("original_type","transaction")
            .put("algorithm","AEAD_AES_256_GCM").put("ciphertext",Base64.getEncoder().encodeToString(bytes));
        if(aad!=null) resource.put("associated_data",aad);
        return sign(200,JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(event),ts);
    }
}
