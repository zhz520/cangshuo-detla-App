package cn.cangshuo.delta;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.*;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.annotation.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Profile("local & !prod")
@ConditionalOnProperty(name="delta.governance.enabled",havingValue="true")
@interface GovernanceLab {}

// Only the provider can attest to a completed ceremony. There is no runtime issuer.
interface IdentityProvider {
    GovernanceKeys.Receipt verifyIdentity(String token,GovernanceKeys.Intent expected);
}
interface ContractProvider {
    GovernanceKeys.Receipt verifySignatures(String token,GovernanceKeys.Intent expected);
}

@Component @GovernanceLab
class GovernanceKeys implements IdentityProvider,ContractProvider {
    record Intent(long user,String purpose,String digest,String document) {}
    record Receipt(String result,String person,String principal,String evidence,String nonce,Instant expires) {}
    private final Map<String,RSAPublicKey> keys=new HashMap<>();
    private final Db db;

    GovernanceKeys(Db db,Environment env,ServerProperties server) throws GeneralSecurityException {
        this.db=db;
        if(!"127.0.0.1".equals(env.getProperty("server.address"))
            || server.getForwardHeadersStrategy()!=ServerProperties.ForwardHeadersStrategy.NONE)
            throw new IllegalStateException("Governance lab requires direct loopback");
        Set<java.math.BigInteger> moduli=new HashSet<>();
        for(String use:List.of("identity","signature","operator","platform-read","account-closure","ps-authority")) {
            boolean own=Set.of("identity","signature","operator").contains(use);
            String encoded=env.getProperty("delta."+(own?"governance.":"")+use+".public-key","");
            if(!own && encoded.isEmpty())continue;
            var key=(RSAPublicKey)KeyFactory.getInstance("RSA").generatePublic(
                new X509EncodedKeySpec(Base64.getDecoder().decode(encoded)));
            if(key.getModulus().bitLength()<2048 || !moduli.add(key.getModulus()))
                throw new IllegalStateException("Dedicated governance verification keys required");
            if(own || "ps-authority".equals(use))keys.put(use,key);
        }
    }
    boolean signedObservation(String message,byte[] proof) {
        var key=keys.get("ps-authority");
        if(key==null)return false;
        try {
            var check=Signature.getInstance("SHA256withRSA");
            check.initVerify(key);
            check.update(message.getBytes(StandardCharsets.UTF_8));
            return check.verify(proof);
        } catch(GeneralSecurityException invalid){return false;}
    }
    static String sha(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch(GeneralSecurityException impossible){throw new IllegalStateException(impossible);}
    }
    static String one(HttpServletRequest request,String name,int code) {
        var values=Collections.list(request.getHeaders(name));
        require(values.size()==1,code);
        return values.getFirst();
    }
    void direct(HttpServletRequest r) {
        require(db.isolated(true),50300);
        require("127.0.0.1".equals(r.getRemoteAddr()) && "127.0.0.1".equals(r.getLocalAddr())
            && ("127.0.0.1:"+r.getLocalPort()).equals(one(r,"Host",40302)),40302);
        for(String name:Collections.list(r.getHeaderNames())) {
            String h=name.toLowerCase(Locale.ROOT);
            require(!h.contains("forwarded") && !h.equals("via") && !h.equals("x-real-ip") && !h.equals("origin"),40302);
        }
    }
    JWTClaimsSet verified(String raw,String use) {
        require(raw!=null && raw.length()<=4096,40100);
        try {
            var jwt=SignedJWT.parse(raw);
            var h=jwt.getHeader();
            require(h.getIncludedParams().equals(Set.of("alg","typ")) && JWSAlgorithm.RS256.equals(h.getAlgorithm())
                && ("LAB_"+use.toUpperCase(Locale.ROOT)).equals(h.getType().getType())
                && jwt.verify(new RSASSAVerifier(keys.get(use))),40100);
            var c=jwt.getJWTClaimsSet();
            require(("delta-lab-"+use).equals(c.getIssuer()) && List.of("delta-governance").equals(c.getAudience())
                && c.getJWTID().matches("[A-Za-z0-9_-]{16,96}"),40100);
            Instant now=Instant.now(),start=c.getIssueTime().toInstant(),expires=c.getExpirationTime().toInstant();
            require(!start.isAfter(now) && !c.getNotBeforeTime().toInstant().isAfter(now)
                && expires.isAfter(now) && !expires.isAfter(start.plusSeconds(300)),40100);
            return c;
        } catch(Api.Failure denied){throw denied;}
        catch(Exception bad){throw fail(40100);}
    }
    static String field(JWTClaimsSet c,String name,String pattern) {
        Object v=c.getClaim(name);
        require(v instanceof String value && value.matches(pattern),40100);
        return v.toString();
    }
    private Receipt receipt(JWTClaimsSet c,Intent expected,String result) {
        require(Long.toString(expected.user()).equals(c.getSubject()) && expected.purpose().equals(c.getClaim("purpose"))
            && expected.digest().equals(c.getClaim("intent")) && expected.document().equals(c.getClaim("document")),40302);
        String hex="(?!0{64})[a-f0-9]{64}";
        return new Receipt(field(c,"result",result),field(c,"person",hex),field(c,"principal",hex),
            field(c,"evidence",hex),sha(c.getJWTID()),c.getExpirationTime().toInstant());
    }
    public Receipt verifyIdentity(String token,Intent expected) {
        return receipt(verified(token,"identity"),expected,switch(expected.purpose()) {
            case "AGE" -> "ADULT|MINOR";
            case "LICENSE" -> "LICENSE_LIVE";
            default -> throw fail(40907);
        });
    }
    public Receipt verifySignatures(String token,Intent expected) {
        return receipt(verified(token,"signature"),expected,switch(expected.purpose()) {
            case "MANDATE" -> "SEAL_DELEGATE";
            case "SERVICE" -> "PLATFORM_MERCHANT";
            default -> throw fail(40907);
        });
    }
}
