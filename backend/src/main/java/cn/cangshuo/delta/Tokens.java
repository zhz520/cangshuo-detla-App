package cn.cangshuo.delta;

import java.util.*;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import com.nimbusds.jwt.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;

@Component
class Tokens {
    private final byte[] key;
    Tokens(@Value("${delta.jwt-key}") String secret) {
        key=secret.getBytes(StandardCharsets.UTF_8);
        if(key.length<32) throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
    }
    String issue(long uid,String shortId,Object identities) {
        var now=Instant.now();
        var claims=new JWTClaimsSet.Builder().issuer("delta-app").subject(Long.toString(uid))
            .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(7200)))
            .claim("bossShortId",shortId).claim("identities",identities).build();
        var jwt=new SignedJWT(new JWSHeader(JWSAlgorithm.HS256),claims);
        try { jwt.sign(new MACSigner(key)); } catch(JOSEException e) { throw new IllegalStateException(e); }
        return jwt.serialize();
    }
    long verify(String header) {
        require(header!=null && header.startsWith("Bearer "),40100);
        try {
            var jwt=SignedJWT.parse(header.substring(7));
            require(JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) && jwt.verify(new MACVerifier(key)),40100);
            var c=jwt.getJWTClaimsSet();
            require("delta-app".equals(c.getIssuer()) && c.getExpirationTime().after(new Date()),40100);
            return Long.parseLong(c.getSubject());
        } catch(Exception e) { throw fail(40100); }
    }
}
