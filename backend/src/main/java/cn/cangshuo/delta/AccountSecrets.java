package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;

@Component
class AccountSecrets {
    private final byte[] master;
    private final SecureRandom random=new SecureRandom();

    // 独立于 JWT 的稳定密钥；更换前须先离线迁移手机号索引。不使用开发默认值。
    AccountSecrets(@Value("${delta.account-key:}") String hex) {
        if(!hex.isEmpty() && !hex.matches("[0-9a-fA-F]{64}"))
            throw new IllegalArgumentException("Account key must contain 32 hex-encoded bytes");
        master=HexFormat.of().parseHex(hex);
    }
    boolean configured() { return master.length==32; }
    byte[] mac(String label,String value) {
        require(master.length==32,50300);
        try {
            Mac h=Mac.getInstance("HmacSHA256");
            h.init(new SecretKeySpec(master,"HmacSHA256"));
            return h.doFinal((label+":"+value).getBytes(StandardCharsets.UTF_8));
        } catch(GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    String phoneHash(String phone) {
        return HexFormat.of().formatHex(mac("phone",phone));
    }
    String encrypt(String label,String value) {
        byte[] nonce=new byte[12];
        random.nextBytes(nonce);
        try {
            var cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(mac("aes",label),"AES"),new GCMParameterSpec(128,nonce));
            byte[] data=cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(nonce)+"."+Base64.getEncoder().encodeToString(data);
        } catch(GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    String decrypt(String label,String value) throws GeneralSecurityException {
        var encoded=value.split("[.]",2);
        if(encoded.length!=2) throw new GeneralSecurityException();
        var cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(mac("aes",label),"AES"),
            new GCMParameterSpec(128,Base64.getDecoder().decode(encoded[0])));
        return new String(cipher.doFinal(Base64.getDecoder().decode(encoded[1])),StandardCharsets.UTF_8);
    }
    String maskedPhone(String value,String hash) {
        if(value==null) return "";
        if(master.length==0) return "已绑定";
        try {
            String phone=decrypt("phone:"+hash,value);
            return phone.substring(0,3)+"****"+phone.substring(7);
        } catch(GeneralSecurityException | IllegalArgumentException | IndexOutOfBoundsException e) {
            return "已绑定";
        }
    }
}
