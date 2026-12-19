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
    private final Db db;
    private final byte[] merchantKey;
    Tokens(@Value("${delta.jwt-key}") String secret,Db db) {
        this.db=db;
        key=secret.getBytes(StandardCharsets.UTF_8);
        if(key.length<32) throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
        try {
            var mac=javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key,"HmacSHA256"));
            merchantKey=mac.doFinal("delta-merchant-web-v1".getBytes(StandardCharsets.US_ASCII));
        } catch(java.security.GeneralSecurityException e) {throw new IllegalStateException(e);}
    }
    String issue(long uid,String shortId,Object identities,long sessionId) {
        var now=Instant.now();
        var claims=new JWTClaimsSet.Builder().issuer("delta-app").subject(Long.toString(uid))
            .jwtID(Long.toString(sessionId)).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(7200)))
            .claim("bossShortId",shortId).claim("identities",identities).build();
        var jwt=new SignedJWT(new JWSHeader(JWSAlgorithm.HS256),claims);
        try { jwt.sign(new MACSigner(key)); } catch(JOSEException e) { throw new IllegalStateException(e); }
        return jwt.serialize();
    }
    String issueMerchant(long uid,long sessionId) {
        var now=Instant.now();
        var claims=new JWTClaimsSet.Builder().issuer("delta-merchant-web").audience("merchant-api")
            .claim("scope","MERCHANT_WEB_TOKEN").subject(Long.toString(uid)).jwtID(Long.toString(sessionId))
            .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(86400))).build();
        var jwt=new SignedJWT(new JWSHeader(JWSAlgorithm.HS256),claims);
        try { jwt.sign(new MACSigner(merchantKey)); } catch(JOSEException e) { throw new IllegalStateException(e); }
        return jwt.serialize();
    }
    long verify(String header) { return verified(header).userId(); }
    record Auth(long userId,long sessionId,String clientType) {}
    Auth verified(String header) {return verified(header,false);}
    Auth verified(String header,boolean web) {
        require(header!=null && header.startsWith("Bearer "),40100);
        try {
            var jwt=SignedJWT.parse(header.substring(7));
            require(JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) && jwt.verify(new MACVerifier(web?merchantKey:key)),40100);
            var c=jwt.getJWTClaimsSet();
            require((web?"delta-merchant-web":"delta-app").equals(c.getIssuer()) && c.getExpirationTime().after(new Date()),40100);
            if(web)require(List.of("merchant-api").equals(c.getAudience())
                && "MERCHANT_WEB_TOKEN".equals(c.getStringClaim("scope")),40100);
            long userId=Long.parseLong(c.getSubject()), sessionId=Long.parseLong(c.getJWTID());
            var session=db.find("""
                SELECT t.client_type FROM usr_login_session t JOIN usr_account u USING(user_id)
                WHERE t.user_id=? AND t.session_id=? AND u.account_status='ACTIVE'
                  AND t.revoked_at IS NULL AND t.expires_at>UTC_TIMESTAMP(3)
                  AND COALESCE(t.absolute_expires_at,t.expires_at)>UTC_TIMESTAMP(3)
                """+(web?" AND t.client_type='MERCHANT_WEB'":" AND t.client_type<>'MERCHANT_WEB'"),userId,sessionId);
            require(session!=null,40100);
            return new Auth(userId,sessionId,session.get("client_type").toString());
        } catch(java.text.ParseException | JOSEException | NumberFormatException | NullPointerException e) {
            throw fail(40100);
        }
    }
}
