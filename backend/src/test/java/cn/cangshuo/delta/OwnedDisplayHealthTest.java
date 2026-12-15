package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class OwnedDisplayHealthTest {
    private static final String A="https://display.invalid", B="https://backup.invalid";
    private void sign(Path file,PrivateKey key,long age,String rows) throws Exception {
        String body="delta-h5-health-v1\n"+(Instant.now().getEpochSecond()-age)+"\n"+rows;
        var signature=Signature.getInstance("Ed25519");
        signature.initSign(key);
        signature.update(body.getBytes(StandardCharsets.US_ASCII));
        Files.writeString(file,HexFormat.of().formatHex(signature.sign())+"\n"+body,StandardCharsets.US_ASCII);
    }
    @Test void onlyFreshIndependentlySignedOwnedDisplayHostsMayBecomePrimary(@TempDir Path dir) throws Exception {
        var monitor=KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var path=dir.resolve("observation");
        var provider=new OwnedDisplayHealth(path.toAbsolutePath().toString(),
            Base64.getEncoder().encodeToString(monitor.getPublic().getEncoded()));
        var policy=new OpsPolicy(null,A+","+B,Optional.of(provider));
        assertEquals("NOT_VERIFIABLE",policy.state(A));
        String rows=A+" HEALTHY\n"+B+" UNAVAILABLE\n";
        sign(path,monitor.getPrivate(),2,rows);
        policy.verifyOrigins(List.of(A,B));
        assertThrows(Api.Failure.class,()->policy.verifyOrigins(List.of(B,A)));
        assertThrows(Api.Failure.class,()->policy.verifyOrigins(List.of(A,"https://unowned.invalid")));
        assertThrows(Api.Failure.class,()->policy.verifyOrigins(List.of(A,A)));
        Files.writeString(path,Files.readString(path).replace("UNAVAILABLE","HEALTHY"));
        assertEquals("NOT_VERIFIABLE",policy.state(B));
        sign(path,monitor.getPrivate(),121,rows);
        assertEquals("STALE",policy.state(A));
        sign(path,monitor.getPrivate(),-300,rows);
        assertEquals("STALE",policy.state(A));
        sign(path,monitor.getPrivate(),1,rows+rows);
        assertEquals("NOT_VERIFIABLE",policy.state(A));
    }
}
