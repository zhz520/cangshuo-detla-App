package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static org.junit.jupiter.api.Assertions.*;

class PlatformIdentityTest extends HttpSuite {
    @DynamicPropertySource static void keys(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    private final GovernanceFixture gov=new GovernanceFixture(this);
    private final PlatformFixture identity=new PlatformFixture(this);
    private static final String ROOT="/platform-api/v1";

    private JsonNode api(String token,String path,Object body,String key,int expected,String... headers) {
        try {
            var b=HttpRequest.newBuilder(URI.create(base()+ROOT+path)).header("X-Client-Type","PLATFORM_WEB");
            if(token!=null)b.header("Authorization","Bearer "+token);
            if(key!=null)b.header("Idempotency-Key",key);
            if(body!=null)b.header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            for(int i=0;i<headers.length;i+=2)b.header(headers[i],headers[i+1]);
            var result=http.send(b.build(),HttpResponse.BodyHandlers.ofString());
            var node=json.readTree(result.body());
            assertEquals(expected,node.path("code").asInt(),path+" "+result.statusCode()+" "+node.path("message"));
            assertEquals(expected==200?200:expected/100,result.statusCode());
            assertTrue(result.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
            return node.path("data");
        } catch(Exception failure){throw new AssertionError(path,failure);}
    }
    @Test void independentSessionRejectsTokenMixingAndRevokesImmediately() throws Exception {
        long actor=9007199254740993L;
        db.update("INSERT INTO usr_account(user_id,boss_short_id,id_card_hash,age_status) VALUES(?,?,?,'ADULT_VERIFIED')",
            actor,"97411523",sha(key()));
        gov.bind(actor);
        var token=identity.login(actor,"AUDITOR");
        var me=api(token,"/auth/me",null,null,200);
        assertEquals(Long.toString(actor),me.path("actorId").textValue());
        assertFalse(me.has("accessToken"));
        assertEquals("A12.read",me.path("permissions").get(0).asText());
        var app=login("3902785");
        api(app.token(),"/auth/me",null,null,40100);
        call(new User(token,1,"PLAYER_MODE"),"GET","/api/v1/club/home",null,null,40100);
        api(token,"/auth/me",null,null,40302,"X-Club-Id","2");
        api(token,"/auth/me",null,null,40302,"X-Workspace-Mode","MERCHANT_MODE");
        api(token,"/auth/me",null,null,40302,"Origin","https://invalid.example");
        api(token,"/auth/me",null,null,40302,"X-Client-Type","MERCHANT_WEB");
        api(token,"/auth/logout",Map.of(),null,40002);
        api(token,"/auth/logout",Map.of(),key(),200);
        api(token,"/auth/me",null,null,40100);
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_web_session WHERE actor=? AND token_digest=UNHEX(?) AND revoked_at IS NOT NULL",
            actor,sha(token)));
        String again=identity.relogin(actor);
        db.update("UPDATE plat_web_admin SET enabled=0 WHERE actor=?",actor);
        db.update("UPDATE plat_web_admin SET enabled=1 WHERE actor=?",actor);
        api(again,"/auth/me",null,null,40100);
        String renewed=identity.relogin(actor);
        db.update("UPDATE gov_operator SET revoked_at=UTC_TIMESTAMP(3) WHERE actor=?",actor);
        api(renewed,"/auth/me",null,null,40100);
    }

    @Test void noCredentialOrGrantLeakAndImmutableAuditBeyondSixMonths() throws Exception {
        var reader=gov.operator();
        var limited=identity.login(gov.operator().id(),"MODERATION_MAKER");
        var token=identity.login(reader.id(),"AUDITOR");
        api(limited,"/admins",null,null,40302);
        api(limited,"/audit-logs",null,null,40302);
        api(limited,"/roles",null,null,40302);
        assertTrue(api(token,"/roles",null,null,200).isArray());
        var directory=api(token,"/admins",null,null,200);
        assertFalse(directory.toString().contains("user_"));
        assertFalse(directory.toString().contains("password"));
        api(null,"/auth/login",Map.of("username","user_"+reader.id(),"password",key()),key(),40100);
        api(null,"/auth/login",Map.of("username","unknown","password",key()),key(),40100);
        db.update("""
            INSERT INTO plat_web_audit(actor,permission_code,operation,resource_id,outcome,occurred_at)
            VALUES(?,'A12.read','retention','audit','OK',UTC_TIMESTAMP(3)-INTERVAL 7 MONTH)
            """,reader.id());
        var logs=api(token,"/audit-logs?actor="+reader.id(),null,null,200);
        assertTrue(logs.toString().contains("retention"));
        assertTrue(logs.toString().contains("DENIED"));
        assertFalse(logs.toString().contains(token));
        assertFalse(logs.toString().contains("user_"));
        assertThrows(DataAccessException.class,()->db.update("UPDATE plat_web_audit SET outcome='FAILED' WHERE actor=?",reader.id()));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM plat_web_audit WHERE actor=?",reader.id()));
    }

    private String proof(GovernanceFixture.Operator op,String mode,String intent,String idem) throws Exception {
        return GovernanceFixture.sign("operator",op.sub(),Map.of("operation","WEB_APPROVAL","permission","A12."+mode,
            "intent",intent,"key",sha(idem)));
    }
    @Test void signedDualRoleChangeCannotSelfGrantOrRaceAndInvalidatesAllOldSessions() throws Exception {
        var maker=gov.operator(); var checker=gov.operator(); var worker=gov.operator();
        String a=identity.login(maker.id(),"ACCESS_MAKER"),b=identity.login(checker.id(),"ACCESS_CHECKER");
        String old=identity.login(worker.id(),"AUDITOR"),second=identity.relogin(worker.id());
        var roles=List.of("BILLING_MAKER");
        String path="/admins/"+worker.id()+"/role-requests",idem=key();
        var body=new PlatformRoleChanges.Change("1",roles,true);
        String intent=PlatformRoleChanges.intent(worker.id(),1,true,roles),signed=proof(maker,"write",intent,idem);
        api(a,path,body,idem,40100);
        api(a,path,new PlatformRoleChanges.Change("1",List.of("ACCESS_CHECKER"),true),idem,40302,"X-Operator-Proof",signed);
        api(a,"/admins/"+maker.id()+"/role-requests",body,idem,40302,"X-Operator-Proof",
            proof(maker,"write",PlatformRoleChanges.intent(maker.id(),1,true,roles),idem));
        api(a,path,body,idem,40302,"X-Operator-Proof",proof(checker,"write",intent,idem));
        long id=api(a,path,body,idem,200,"X-Operator-Proof",signed).path("requestId").asLong();
        assertTrue(id>0);
        assertEquals(id,api(a,path,body,idem,200,"X-Operator-Proof",signed).path("requestId").asLong());
        api(a,path,new PlatformRoleChanges.Change("1",roles,false),idem,40900,"X-Operator-Proof",
            proof(maker,"write",PlatformRoleChanges.intent(worker.id(),1,false,roles),idem));
        api(old,"/admins",null,null,200);
        assertTrue(api(b,"/admin-role-requests",null,null,200).toString().contains(Long.toString(id)));
        String confirm="/admin-role-requests/"+id+"/approve",approvalKey=key();
        String approval=PlatformRoleChanges.approval(id,intent);
        var decision=Map.of("intent",intent);
        api(a,confirm,decision,approvalKey,40302,"X-Operator-Proof",signed);
        api(b,confirm,decision,approvalKey,40302,"X-Operator-Proof",proof(checker,"approve",sha(intent),approvalKey));
        String check=proof(checker,"approve",approval,approvalKey);
        var concurrent=CompletableFuture.supplyAsync(()->api(b,confirm,decision,approvalKey,200,"X-Operator-Proof",check));
        var result=api(b,confirm,decision,approvalKey,200,"X-Operator-Proof",check);
        assertEquals(result,concurrent.join());
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_web_role_approval WHERE request_id=?",id));
        assertEquals(2,db.number("SELECT revision FROM plat_web_admin WHERE actor=?",worker.id()));
        api(old,"/admins",null,null,40100);
        api(second,"/auth/me",null,null,40100);
        var fresh=identity.relogin(worker.id());
        api(fresh,"/admins",null,null,40302);
        assertTrue(api(fresh,"/auth/me",null,null,200).path("permissions").toString().contains("A5.write"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_web_audit WHERE actor=? AND outcome='REPLAY'",checker.id()));
    }

    @Test void makerCredentialRotationInvalidatesPendingGrant() throws Exception {
        var maker=gov.operator(); var checker=gov.operator(); var worker=gov.operator();
        String a=identity.login(maker.id(),"ACCESS_MAKER"),b=identity.login(checker.id(),"ACCESS_CHECKER");
        var token=identity.login(worker.id(),"BILLING_MAKER");
        var roles=List.of("FINANCE_READER");
        String idem=key(),intent=PlatformRoleChanges.intent(worker.id(),1,false,roles);
        String path="/admins/"+worker.id()+"/role-requests";
        var body=new PlatformRoleChanges.Change("1",roles,false);
        long id=api(a,path,body,idem,200,"X-Operator-Proof",proof(maker,"write",intent,idem)).path("requestId").asLong();
        db.update("UPDATE plat_web_admin SET password_hash=password_hash WHERE actor=?",maker.id());
        String key=key();
        api(b,"/admin-role-requests/"+id+"/approve",Map.of("intent",intent),key,40302,"X-Operator-Proof",
            proof(checker,"approve",PlatformRoleChanges.approval(id,intent),key));
        api(token,"/auth/me",null,null,200);
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_web_role_approval WHERE request_id=?",id));
    }
}
