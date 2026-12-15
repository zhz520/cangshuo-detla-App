package cn.cangshuo.delta;

import java.util.*;
import java.net.URI;
import java.net.http.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.PlatformAdminFixture.secret;

class PlatformAdministrationTest extends HttpSuite {
    private final PlatformAdminFixture fx=new PlatformAdminFixture(this);

    @Test void separateMakerAndCheckerRolesNeverGrantAccessControl() {
        assertTrue(PlatformRole.grants(List.of("FINANCE_MAKER")).contains("A5.write"));
        assertTrue(PlatformRole.grants(List.of("FINANCE_CHECKER")).contains("A5.approve"));
        assertFalse(PlatformRole.webAssignable("SUPER_ADMIN"));
        assertFalse(PlatformRole.webAssignable("ACCESS_CHECKER"));
        assertEquals(49,PlatformRole.grants(List.of("SUPER_ADMIN")).size());
        assertThrows(Api.Failure.class,()->PlatformRole.grants(List.of("SUPER_ADMIN","AUDITOR")));
        assertThrows(Api.Failure.class,()->PlatformRole.grants(List.of("FINANCE_MAKER","BILLING_CHECKER")));
    }

    private CompletableFuture<Integer> rotate(String token,String old,String fresh) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(base()+"/platform-api/v1/auth/change-password"))
            .header("Authorization","Bearer "+token).header("X-Client-Type","PLATFORM_WEB")
            .header("Idempotency-Key",key()).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(
                Map.of("currentPassword",old,"newPassword",fresh)))).build();
        return http.sendAsync(request,HttpResponse.BodyHandlers.discarding()).thenApply(HttpResponse::statusCode);
    }

    @Test void singleOwnerProtectedTemporaryLoginRotationRevocationAndRetirement() throws Exception {
        var root=fx.first();
        String token=root.token(),password=root.password();
        assertEquals(Long.MAX_VALUE,root.actor());
        assertEquals(2L,root.revision());
        fx.offline(true,password,OfflinePlatformAdmin.Outcome.EXISTS);
        assertEquals(1L,db.number("SELECT COUNT(*) FROM plat_web_audit WHERE permission_code='OFFLINE-PROMOTE'"));
        var me=fx.api(token,"/auth/me",null,null,200);
        assertEquals("SUPER_ADMIN",me.required("roles").get(0).asText());
        assertEquals(48,me.required("permissions").size());
        assertThrows(DataAccessException.class,()->db.update("UPDATE plat_web_admin SET enabled=0 WHERE actor=?",root.actor()));
        fx.api(token,"/admins/"+root.actor()+"/access",Map.of("revision","2","roles",List.of("AUDITOR"),
            "enabled",false,"currentPassword",password),key(),40302);

        String name="delegate_fixture",temporary=secret(),next=secret(),reset=secret();
        var body=new LinkedHashMap<String,Object>();
        body.put("username",name);
        body.put("newPassword",temporary);
        body.put("currentPassword",password);
        for(String role:List.of("SUPER_ADMIN","ACCESS_MAKER","ACCESS_CHECKER")){
            body.put("roles",List.of(role));
            fx.api(token,"/admins",body,key(),40302);
        }
        body.put("roles",List.of("AUDITOR"));
        String idempotency=key();
        var created=fx.api(token,"/admins",body,idempotency,200);
        String actor=created.required("actorId").asText(),path="/admins/"+actor;
        fx.api(token,"/admins",body,idempotency,40900);
        body.put("newPassword",secret());
        fx.api(token,"/admins",body,idempotency,40900);
        body.put("newPassword",temporary);
        body.put("currentPassword",secret());
        fx.api(token,"/admins",body,idempotency,40302);
        body.put("currentPassword",password);
        body.put("roles",List.of("OPERATIONS_READER"));
        fx.api(token,"/admins",body,idempotency,40900);
        assertEquals(0L,db.number("SELECT COUNT(*) FROM gov_operator WHERE actor=?",actor));
        assertEquals(0L,db.number("SELECT COUNT(*) FROM usr_account WHERE user_id=?",actor));
        var before=fx.login(name,temporary);
        var restricted=fx.api(before.token(),"/auth/me",null,null,200);
        assertTrue(restricted.required("passwordChangeRequired").booleanValue());
        assertEquals(0,restricted.required("permissions").size());
        fx.api(before.token(),"/audit-logs",null,null,40302);
        fx.api(before.token(),"/auth/finance-enrollment",Map.of("currentPassword",temporary,"newPassword",secret(),
            "enrollmentCode",secret()),key(),40302);
        fx.api(before.token(),"/auth/change-password",Map.of("currentPassword",temporary,"newPassword",temporary),key(),40000);
        var parallel=fx.login(name,temporary);
        var one=rotate(before.token(),temporary,next);
        var two=rotate(parallel.token(),temporary,next);
        var statuses=new ArrayList<>(List.of(one.get(25,TimeUnit.SECONDS),two.get(25,TimeUnit.SECONDS)));
        statuses.sort(Integer::compareTo);
        assertEquals(List.of(200,401),statuses);
        fx.api(parallel.token(),"/auth/me",null,null,40100);
        fx.api(before.token(),"/auth/me",null,null,40100);
        var reader=fx.login(name,next);
        fx.api(reader.token(),"/audit-logs?module=A12&actor="+root.actor()+"&from=1",null,null,200);
        assertFalse(fx.api(reader.token(),"/admins",null,null,200).toString().contains(name));
        fx.api(reader.token(),"/admins",body,key(),40302);
        var stale=Map.of("revision","1","enabled",false,"roles",List.of("AUDITOR"),"currentPassword",password);
        fx.api(token,path+"/access",stale,key(),40907);
        String resetKey=key();
        fx.api(token,path+"/reset",Map.of("revision","2","newPassword",reset,"currentPassword",password),resetKey,200);
        fx.api(token,path+"/reset",Map.of("revision","2","newPassword",secret(),"currentPassword",password),resetKey,40900);
        fx.api(reader.token(),"/auth/me",null,null,40100);
        assertTrue(fx.api(fx.login(name,reset).token(),"/auth/me",null,null,200)
            .required("passwordChangeRequired").booleanValue());
        fx.api(token,path+"/access",Map.of("revision","3","enabled",false,
            "roles",List.of("FINANCE_READER"),"currentPassword",password),key(),200);
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_web_session WHERE actor=? AND revoked_at IS NULL",actor));
        fx.api(token,path+"/retire",Map.of("revision","4","currentPassword",password),key(),200);
        fx.api(token,path+"/reset",Map.of("revision","5","newPassword",secret(),"currentPassword",password),key(),40907);
        fx.api(null,"/auth/login",Map.of("username",name,"password",reset),key(),40100);
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM plat_web_delegation WHERE subject=?",actor));
        for(String sensitive:List.of(password,temporary,next,reset)) {
            assertEquals(0L,db.number("SELECT COUNT(*) FROM plat_web_receipt WHERE INSTR(CAST(result_json AS CHAR),?)>0",sensitive));
            assertEquals(0L,db.number("SELECT COUNT(*) FROM plat_web_audit WHERE INSTR(resource_id,?)>0",sensitive));
        }
    }
}
