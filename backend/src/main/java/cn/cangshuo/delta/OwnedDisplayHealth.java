package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Read-only input from an independent display-origin monitor. No DNS, HTTP, private
 * signing key or arbitrary URI is available to an operator. Maximum age is enforced
 * separately by OpsPolicy for both publication and App projection.
 *
 * US-ASCII/LF file: 128 lower-case hex characters of an Ed25519 signature and LF,
 * then the exact signed bytes "delta-h5-health-v1" LF, epoch seconds LF, followed
 * by one to 64 lines: HTTPS origin SPACE HEALTHY|UNAVAILABLE LF. No extra fields.
 */
@Component
@ConditionalOnProperty(name="delta.ops.health-file")
final class OwnedDisplayHealth implements OpsPolicy.Health {
    private static final int LIMIT=24*1024;
    private final Path file;
    private final PublicKey key;
    OwnedDisplayHealth(@Value("${delta.ops.health-file}") String source,
                       @Value("${delta.ops.health-public-key:}") String encodedKey) {
        Path path=null;PublicKey verified=null;
        try {
            if(!source.isBlank() && !source.startsWith("\\") && !source.startsWith("//")) {
                path=Path.of(source);
                if(path.isAbsolute() && path.normalize().equals(path)){
                    var spec=new X509EncodedKeySpec(Base64.getDecoder().decode(encodedKey));
                    verified=KeyFactory.getInstance("Ed25519").generatePublic(spec);
                }
            }
        }catch(RuntimeException | GeneralSecurityException invalid){verified=null;}
        file=path;key=verified;
    }
    @Override public OpsPolicy.Observation last(String origin) {
        try {
            if(key==null || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))return null;
            byte[] bytes;
            try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes(LIMIT+1);}
            if(bytes.length<=129 || bytes.length>LIMIT || bytes[128]!='\n' || bytes[bytes.length-1]!='\n')return null;
            var hex=new String(bytes,0,128,StandardCharsets.US_ASCII);
            if(!hex.matches("[0-9a-f]{128}"))return null;
            var verifier=Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(bytes,129,bytes.length-129);
            if(!verifier.verify(HexFormat.of().parseHex(hex)))return null;
            var rows=new String(bytes,129,bytes.length-129,StandardCharsets.US_ASCII).split("\n",-1);
            if(rows.length<4 || rows.length>67 || !"delta-h5-health-v1".equals(rows[0])
                    || !rows[1].matches("[1-9][0-9]{9}"))return null;
            var stamp=Instant.ofEpochSecond(Long.parseLong(rows[1]));
            var seen=new HashSet<String>();
            OpsPolicy.Observation result=null;
            for(int i=2;i<rows.length-1;i++){
                var fields=rows[i].split(" ",-1);
                if(fields.length!=2 || fields[0].length()>250 || !fields[0].matches("https://[a-z0-9.-]+")
                        || !Set.of("HEALTHY","UNAVAILABLE").contains(fields[1]) || !seen.add(fields[0]))return null;
                if(origin.equals(fields[0]))result=new OpsPolicy.Observation(stamp,"HEALTHY".equals(fields[1]));
            }
            return result;
        }catch(java.io.IOException | GeneralSecurityException | RuntimeException invalid){return null;}
    }
}
