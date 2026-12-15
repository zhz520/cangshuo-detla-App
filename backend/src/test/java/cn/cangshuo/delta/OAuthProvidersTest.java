package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.*;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class OAuthProvidersTest {
    private static final String APPLE="https://appleid.apple.com",ID="cn.example.local",NONCE=UUID.randomUUID().toString();
    private static final ObjectMapper JSON=new ObjectMapper();

    @Test void appleOnlyAcceptsCurrentSignedExactAudienceAndNonce() throws Exception {
        var signing=new RSAKeyGenerator(2048).keyUse(KeyUse.SIGNATURE).keyID("local")
            .algorithm(JWSAlgorithm.RS256).generate();
        var other=new RSAKeyGenerator(2048).keyID("local").generate();
        var clientKey=new ECKeyGenerator(Curve.P_256).keyID("local").generate();
        var assertions=new JWTClaimsSet.Builder().audience(APPLE).subject(ID).issuer("TESTONLY")
            .issueTime(new Date()).expirationTime(Date.from(Instant.now().plusSeconds(240))).build();
        var secret=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("local").build(),assertions);
        secret.sign(new ECDSASigner(clientKey));
        var env=new MockEnvironment().withProperty("delta.oauth.apple.enabled","true")
            .withProperty("delta.oauth.apple.id",ID).withProperty("delta.oauth.apple.secret",secret.serialize());
        var responses=new OAuthProviderHttp() {
            @Override byte[] request(URI uri,String body) {
                if(uri.toString().equals(APPLE+"/auth/keys")) {
                    assertNull(body);
                    return new JWKSet(signing.toPublicJWK()).toString().getBytes(UTF_8);
                }
                assertEquals(APPLE+"/auth/token",uri.toString());
                var form=AppOAuthTest.params(URI.create("https://example.invalid/?"+body));
                assertTrue(secret.serialize().equals(form.get("client_secret")));
                assertEquals(ID,form.get("client_id"));
                assertEquals("https://club.idcgov.cn/api/v1/auth/oauth/apple/callback",form.get("redirect_uri"));
                String code=form.get("code");
                try {
                    var token=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("local").build(),
                        new JWTClaimsSet.Builder().issuer(code.equals("issuer")?"wrong":APPLE)
                        .subject("real-validated-subject").audience(code.equals("client")?"wrong":ID)
                        .issueTime(Date.from(Instant.now().minusSeconds(5)))
                        .expirationTime(Date.from(Instant.now().plusSeconds(code.equals("expired")?-1:60)))
                        .claim("nonce",code.equals("nonce")?"wrong":NONCE).build());
                    token.sign(new RSASSASigner(code.equals("forged")?other:signing));
                    return JSON.writeValueAsBytes(Map.of("id_token",token.serialize()));
                } catch(Exception e) { throw new AssertionError(e); }
            }
        };
        var providers=new OAuthProviders(env,JSON,responses);
        assertEquals(50301,assertThrows(Api.Failure.class,()->providers.configured("apple")).code);
        env.setProperty("delta.oauth.returnsredacted","true");
        var apple=providers.configured("apple");
        assertEquals("real-validated-subject",apple.exchange("positive",NONCE));
        for(String code:List.of("expired","forged","nonce","issuer","client"))
            assertEquals(40101,assertThrows(Api.Failure.class,()->apple.exchange(code,NONCE)).code);
    }

    @Test void wechatUsesWebsiteCodeOnlyAndRejectsErrorOrAmbiguousResponses() {
        String id="wx"+"a".repeat(16),secret=UUID.randomUUID().toString().replace("-","");
        var env=new MockEnvironment().withProperty("delta.oauth.returnsredacted","true")
            .withProperty("delta.oauth.wechat.enabled","true").withProperty("delta.oauth.wechat.id",id)
            .withProperty("delta.oauth.wechat.secret",secret);
        var client=new OAuthProviders(env,JSON,new OAuthProviderHttp() {
            @Override byte[] request(URI uri,String body) {
                assertEquals("https://api.weixin.qq.com/sns/oauth2/access_token",uri.toString().split("[?]")[0]);
                assertNull(body);
                var q=AppOAuthTest.params(uri);
                assertTrue(secret.equals(q.get("secret")));
                assertEquals(id,q.get("appid"));
                String result=switch(q.get("code")) {
                    case "error" -> "{\"errcode\":40029,\"openid\":\"other\",\"access_token\":\"unusable\"}";
                    case "ambiguous" -> "{\"openid\":\"A\",\"openid\":\"B\",\"access_token\":\"unusable\"}";
                    default -> "{\"openid\":\"authorized\",\"access_token\":\"external-only\"}";
                };
                return result.getBytes(UTF_8);
            }
        }).configured("wechat");
        String url=client.authorize("123",NONCE);
        assertTrue(url.startsWith("https://open.weixin.qq.com/connect/qrconnect?"));
        assertFalse(url.contains(secret));
        assertEquals("authorized",client.exchange("success",NONCE));
        assertThrows(Api.Failure.class,()->client.exchange("error",NONCE));
        assertThrows(Api.Failure.class,()->client.exchange("ambiguous",NONCE));
    }
}
