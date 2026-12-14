package cn.cangshuo.delta;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

// Synthetic fixture contract only. No deployed filesystem/remote client, restore connection,
// application credentials or mutable SQL path. Bytes are authenticated, never executed.
final class LabBackupReadback {
    interface Source {
        SecretKey key();
        InputStream sealed(LocalDateTime hourUtc) throws IOException;
    }
    record Result(int hours,String status) {}
    static byte[] header(LocalDateTime slot) {
        return ("delta-lab-v1|secondary-fixture|"+slot.toInstant(ZoneOffset.UTC)).getBytes(StandardCharsets.US_ASCII);
    }
    static Result check(Source source,LocalDateTime lastClosedHour) {
        if(source==null) return new Result(0,"NOT_VERIFIABLE");
        Set<String> nonces=new HashSet<>();
        int good=0;
        for(int i=0;i<24;i++) {
            var slot=lastClosedHour.minusHours(i);
            try(var stream=source.sealed(slot)) {
                if(stream==null) continue;
                byte[] nonce=stream.readNBytes(12);
                byte[] data=stream.readNBytes(1_048_577);
                if(nonce.length!=12 || data.length>1_048_576 || data.length<48) continue;
                var cipher=Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE,source.key(),new GCMParameterSpec(128,nonce));
                cipher.updateAAD(header(slot));
                byte[] authenticated=cipher.doFinal(data);
                if(authenticated.length<=32) continue;
                byte[] expected=Arrays.copyOf(authenticated,32);
                try(var gzip=new GZIPInputStream(new ByteArrayInputStream(authenticated,32,authenticated.length-32))) {
                    byte[] payload=gzip.readNBytes(1_048_577);
                    if(payload.length==0 || payload.length>1_048_576 ||
                        !MessageDigest.isEqual(expected,MessageDigest.getInstance("SHA-256").digest(payload))) continue;
                }
                if(!nonces.add(HexFormat.of().formatHex(nonce))) return new Result(0,"INCOMPLETE");
                good++;
            } catch(IOException | GeneralSecurityException | RuntimeException invalid) {
                // Missing fixture, wrong slot/key, truncated data, or bad tag: never count as healthy.
            }
        }
        return new Result(good,good==24?"LAB_READBACK_OK":"INCOMPLETE");
    }
}
