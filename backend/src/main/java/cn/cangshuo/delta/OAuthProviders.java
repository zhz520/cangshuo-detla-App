package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jwt.SignedJWT;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Website authorization on the system browser. Never accept a client-supplied identity or token. */
@Component
class OAuthProviders {
    private static final String APPLE="https://appleid.apple.com";
    private final Environment env;
    private final ObjectReader json;
    private final OAuthProviderHttp transport;

    OAuthProviders(Environment env,ObjectMapper json,OAuthProviderHttp transport) {
        this.env=env; this.transport=transport;
        this.json=json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    }

    final class Client {
        final String provider;
        private final String id,secret,redirect;

        private Client(String provider,String id,String secret) {
            this.provider=provider; this.id=id; this.secret=secret;
            redirect="https://club.idcgov.cn/api/v1/auth/oauth/"+provider+"/callback";
        }

        String namespace() { return provider+":"+id; }

        String authorize(String state,String nonce) {
            return switch(provider) {
                case "wechat" -> "https://open.weixin.qq.com/connect/qrconnect?"+form(Map.of(
                    "appid",id,"redirect_uri",redirect,"response_type","code","scope","snsapi_login","state",state))
                    +"#wechat_redirect";
                case "qq" -> "https://graph.qq.com/oauth2.0/authorize?"+form(Map.of(
                    "client_id",id,"redirect_uri",redirect,"response_type","code","scope","get_user_info",
                    "state",state,"display","mobile"));
                case "apple" -> APPLE+"/auth/authorize?"+form(Map.of("client_id",id,"redirect_uri",redirect,
                    "response_type","code","response_mode","form_post","state",state,"nonce",nonce));
                default -> throw fail(40400);
            };
        }

        String exchange(String code,String nonce) {
            try {
                return switch(provider) {
                    case "wechat" -> {
                        var token=read("https://api.weixin.qq.com/sns/oauth2/access_token?"+form(Map.of(
                            "appid",id,"secret",secret,"grant_type","authorization_code","code",code)),null);
                        field(token,"access_token");
                        yield field(token,"openid");
                    }
                    case "qq" -> {
                        var token=read("https://graph.qq.com/oauth2.0/token?"+form(Map.of("grant_type","authorization_code",
                            "client_id",id,"client_secret",secret,"code",code,"redirect_uri",redirect,"fmt","json")),null);
                        var me=read("https://graph.qq.com/oauth2.0/me?"+form(Map.of(
                            "access_token",field(token,"access_token"),"fmt","json")),null);
                        require(id.equals(me.path("client_id").asText()),40101);
                        yield field(me,"openid");
                    }
                    case "apple" -> {
                        var token=read(APPLE+"/auth/token",form(Map.of("grant_type","authorization_code",
                            "client_id",id,"client_secret",secret,"code",code,"redirect_uri",redirect)));
                        yield appleSubject(field(token,"id_token"),nonce);
                    }
                    default -> throw fail(40400);
                };
            } catch(Exception invalid) {
                // Provider exceptions can include a request URI or a response body.
                throw fail(40101);
            }
        }

        private String appleSubject(String token,String nonce) throws Exception {
            var jwt=SignedJWT.parse(token);
            var header=jwt.getHeader();
            require(JWSAlgorithm.RS256.equals(header.getAlgorithm()) && header.getKeyID()!=null
                && header.getCriticalParams()==null && header.getJWK()==null && header.getJWKURL()==null,40101);
            var keys=JWKSet.parse(read(APPLE+"/auth/keys",null).toString());
            var key=keys.getKeyByKeyId(header.getKeyID());
            require(key instanceof RSAKey && !key.isPrivate() && KeyUse.SIGNATURE.equals(key.getKeyUse())
                && JWSAlgorithm.RS256.equals(key.getAlgorithm())
                && jwt.verify(new RSASSAVerifier((RSAKey)key)),40101);
            var c=jwt.getJWTClaimsSet();
            var now=Instant.now();
            require(APPLE.equals(c.getIssuer()) && List.of(id).equals(c.getAudience())
                && nonce.equals(c.getStringClaim("nonce")) && c.getSubject()!=null && !c.getSubject().isBlank()
                && c.getExpirationTime()!=null && c.getExpirationTime().toInstant().isAfter(now)
                && c.getIssueTime()!=null && !c.getIssueTime().toInstant().isAfter(now.plusSeconds(30))
                && c.getIssueTime().toInstant().isAfter(now.minusSeconds(330))
                && (c.getNotBeforeTime()==null || !c.getNotBeforeTime().toInstant().isAfter(now)),40101);
            return c.getSubject();
        }
    }

    Client configured(String provider) {
        String key="delta.oauth."+provider+".";
        String id=env.getProperty(key+"id",""),secret=env.getProperty(key+"secret","");
        // Keep closed until access/error logs and upstream telemetry omit return URL parameters.
        require("true".equals(env.getProperty("delta.oauth.returnsredacted"))
            && "true".equals(env.getProperty(key+"enabled"))
            && ProviderHttp.safeTransport(System.getProperties()) && ProviderHttp.safeRuntimeDefaults()
            && switch(provider) {
                case "wechat" -> id.matches("wx[0-9a-fA-F]{16}") && secret.matches("[0-9a-zA-Z]{32}");
                case "qq" -> id.matches("[0-9]{5,20}") && secret.matches("[a-zA-Z0-9_-]{12,128}");
                case "apple" -> id.matches("[a-zA-Z0-9.-]{3,180}") && validAppleClientSecret(id,secret);
                default -> false;
            },50301);
        return new Client(provider,id,secret);
    }

    // An externally issued, expiring ES256 client_secret, never the Apple .p8 in the APK.
    // Its authenticity is checked by Apple's token endpoint; it is NOT a user identity token.
    private static boolean validAppleClientSecret(String id,String secret) {
        try {
            var jwt=SignedJWT.parse(secret);
            var c=jwt.getJWTClaimsSet();
            var now=Instant.now();
            return JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm()) && jwt.getHeader().getKeyID()!=null
                && id.equals(c.getSubject()) && List.of(APPLE).equals(c.getAudience())
                && c.getIssuer()!=null && !c.getIssuer().isBlank() && !c.getIssueTime().toInstant().isAfter(now)
                && c.getExpirationTime().toInstant().isAfter(now)
                && c.getExpirationTime().toInstant().isBefore(c.getIssueTime().toInstant().plusSeconds(15777001));
        } catch(Exception invalid) { return false; }
    }

    private static String field(JsonNode node,String name) {
        String value=node.path(name).textValue();
        require(value!=null && !value.isBlank() && value.length()<=16384,40101);
        return value;
    }

    private JsonNode read(String uri,String body) throws Exception {
        var content=transport.request(URI.create(uri),body);
        JsonNode value=json.readTree(content);
        require(value!=null && value.isObject() && !value.has("error") && !value.has("errcode"),40101);
        return value;
    }

    private static String form(Map<String,String> params) {
        return params.entrySet().stream().map(e->e.getKey()+"="+URLEncoder.encode(e.getValue(),UTF_8))
            .collect(Collectors.joining("&"));
    }
}

@Component
class OAuthProviderHttp {
    private final HttpClient http=ProviderHttp.client();
    byte[] request(URI endpoint,String body) {
        var timeout=Duration.ofSeconds(5);
        var request=HttpRequest.newBuilder(endpoint).timeout(timeout).header("Accept","application/json");
        if(body!=null)request.header("Content-Type","application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(body));
        var result=ProviderHttp.send(http,request.build(),timeout);
        require(result.statusCode()==200,40101);
        return result.body();
    }
}
