package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.net.http.*;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.PlatformGovernance.*;
import static cn.cangshuo.delta.HttpSuite.key;
import static org.junit.jupiter.api.Assertions.*;

// Ephemeral issuers kept exclusively in the isolated test suite.
final class GovernanceFixture {
    static final Map<String,KeyPair> PAIRS=new HashMap<>();
    static {
        try {
            var generator=KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            for(var use:List.of("operator","identity","signature"))PAIRS.put(use,generator.generateKeyPair());
        } catch(GeneralSecurityException impossible){throw new IllegalStateException(impossible);}
    }
    private static final String KEY=key().replace("-","")+key().replace("-","");
    static void configure(DynamicPropertyRegistry r) {
        r.add("delta.governance.enabled",()->"true");
        r.add("delta.account-key",()->KEY);
        r.add("server.address",()->"127.0.0.1");
        r.add("server.forward-headers-strategy",()->"none");
        PAIRS.forEach((use,pair)->r.add("delta.governance."+use+".public-key",
            ()->Base64.getEncoder().encodeToString(pair.getPublic().getEncoded())));
    }
    private final HttpSuite suite;
    GovernanceFixture(HttpSuite suite){this.suite=suite;}
    static String sign(String use,String subject,Map<String,String> input) throws Exception {
        Instant now=Instant.now();
        var builder=new JWTClaimsSet.Builder().issuer("delta-lab-"+use).audience("delta-governance")
            .subject(subject).jwtID(key()).issueTime(Date.from(now)).notBeforeTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(200)));
        input.forEach(builder::claim);
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(new JOSEObjectType("LAB_"+use.toUpperCase(Locale.ROOT))).build(),builder.build());
        jwt.sign(new RSASSASigner(PAIRS.get(use).getPrivate()));
        return jwt.serialize();
    }
    record Operator(long id,String sub) {}
    Operator operator() {
        long id=Db.id();
        String code="98"+new SecureRandom().nextInt(100000,1000000);
        suite.db.update("INSERT INTO usr_account(user_id,boss_short_id,id_card_hash,age_status) VALUES(?,?,?,'ADULT_VERIFIED')",
            id,code,sha(key()));
        return bind(id);
    }
    Operator bind(long id) {
        String sub=key();
        suite.db.update("""
            INSERT INTO gov_operator(actor,subject_digest,person_digest)
            SELECT user_id,UNHEX(SHA2(?,256)),UNHEX(id_card_hash) FROM usr_account WHERE user_id=?
            """,sub,id);
        return new Operator(id,sub);
    }
    record Grant(String path,String token,String idem) {}
    Grant grant(Operator actor,String action,long target,long club,String digest) throws Exception {
        String path=switch(action){
            case "REVIEW","OPEN","REJECT" -> OPEN;
            case "CHECK","CLOSE" -> CLOSE;
            default -> CASE+"/";
        };
        path+=target+"/"+action.toLowerCase(Locale.ROOT);
        String token=sign("operator",actor.sub(),Map.of("operation",action,"target",Long.toString(target),
            "club",Long.toString(club),"snapshot",digest));
        suite.db.update("""
            INSERT INTO gov_grant(token_digest,actor,club_id,operation,target_id,expires_at)
            VALUES(UNHEX(SHA2(?,256)),?,NULLIF(?,0),?,?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,token,actor.id(),club,action,target);
        return new Grant(path,token,"PREVIEW".equals(digest)?null:key());
    }
    JsonNode call(Grant grant,int expected) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(suite.base()+grant.path()))
            .header("X-Client-Type","PLATFORM_WEB").header("Authorization","Bearer "+grant.token());
        if(grant.idem()!=null)request.header("Idempotency-Key",grant.idem()).POST(HttpRequest.BodyPublishers.noBody());
        var response=suite.http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        var result=suite.json.readTree(response.body());
        assertEquals(expected,result.path("code").asInt(),grant.path()+" "+result.path("message"));
        assertEquals(expected==200?200:expected/100,response.statusCode());
        return result.path("data");
    }
    JsonNode preview(Operator actor,String action,long target,long club) throws Exception {
        return call(grant(actor,action,target,club,"PREVIEW"),200);
    }
    Grant issue(Operator actor,String action,long target,long club) throws Exception {
        return grant(actor,action,target,club,preview(actor,action,target,club).path("snapshot").asText());
    }
}
