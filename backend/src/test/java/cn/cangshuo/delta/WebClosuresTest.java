package cn.cangshuo.delta;

import java.net.URI;
import java.net.http.*;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;

class WebClosuresTest extends HttpSuite {
    private PlatformAdminFixture.Account admin;

    @BeforeEach void setup() throws Exception {
        assertTrue(db.isolated(false));
        admin=new PlatformAdminFixture(this).first();
    }
    private long applicant(String shortId,long user) {
        // Generate a historical application only in HttpSuite's disposable database.
        long sid=Db.id(),id=Db.id();
        db.update("""
            INSERT INTO usr_account(user_id,boss_short_id,password_hash,created_at,updated_at)
            SELECT ?,?,password_hash,UTC_TIMESTAMP(3)-INTERVAL 17 DAY,UTC_TIMESTAMP(3)-INTERVAL 17 DAY
            FROM usr_account WHERE user_id=101
            """,user,shortId);
        db.update("""
            INSERT INTO usr_login_session(session_id,user_id,client_type,app_version,device_label,login_method,
                login_at,expires_at,revoked_at)
            VALUES(?,?,'APP_ANDROID','1','fixture','PASSWORD',UTC_TIMESTAMP(3)-INTERVAL 385 HOUR,
                UTC_TIMESTAMP(3)-INTERVAL 383 HOUR,UTC_TIMESTAMP(3)-INTERVAL 383 HOUR)
            """,sid,user);
        db.update("""
            INSERT INTO usr_delete_request(request_id,user_id,request_key,requested_at,review_after)
            VALUES(?,?,?,UTC_TIMESTAMP(3)-INTERVAL 16 DAY,UTC_TIMESTAMP(3)-INTERVAL 1 DAY)
            """,id,user,key());
        db.update("""
            INSERT INTO usr_delete_consent(request_id,user_id,session_id,proof_method,age_status,account_updated_at,
                policy_digest,verified_at)
            SELECT r.request_id,r.user_id,?,'PASSWORD',u.age_status,u.updated_at,UNHEX(SHA2(p.config_value,256)),r.requested_at
            FROM usr_delete_request r JOIN usr_account u USING(user_id)
            JOIN plat_system_config p ON p.config_key='privacy_version' WHERE r.request_id=?
            """,sid,id);
        return id;
    }
    private JsonNode api(long id,String action,String snapshot,String idem,int expected) throws Exception {
        var req=HttpRequest.newBuilder(URI.create(base()+"/platform-api/v1/ops/publishing/"+
            (action==null?"precheck?requestId="+id:"closures")))
            .header("Authorization","Bearer "+admin.token()).header("X-Client-Type","PLATFORM_WEB");
        if(action!=null) {
            var v=json.createObjectNode().put("requestId",Long.toString(id)).put("action",action)
                .put("snapshot",snapshot).put("currentPassword",admin.password());
            if("EXECUTE".equals(action))v.put("confirmRequest",Long.toString(id));
            req.header("Content-Type","application/json").header("Idempotency-Key",idem)
               .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(v)));
        }
        var r=http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        assertFalse(r.body().contains(admin.password()));
        var result=json.readTree(r.body());
        assertEquals(expected,result.path("code").asInt());
        assertFalse(result.path("data").has("userId"));
        return result.path("data");
    }
    private String snapshot(long id) throws Exception {
        return api(id,null,null,null,200).required("snapshot").textValue();
    }
    @Test void reviewNeverErasesAndCannotBeReusedAfterConsentChangeOrWithdrawal() throws Exception {
        long one=Db.id(),two=Db.id();
        var a=applicant("94967101",one);var b=applicant("94967102",two);
        String original=snapshot(a),idem=key();
        api(b,"APPROVE",original,key(),40907);
        api(a,"EXECUTE",original,key(),40907);
        assertEquals("CLEARED",api(a,"APPROVE",original,idem,200).path("state").asText());
        assertEquals("CLEARED",api(a,"APPROVE",original,idem,200).path("state").asText());
        assertEquals("ACTIVE",db.one("SELECT account_status FROM usr_account WHERE user_id=?",one).get("account_status"));
        String clear=snapshot(a);
        api(a,"EXECUTE",original,key(),40907);
        db.update("UPDATE usr_account SET updated_at=UTC_TIMESTAMP(3) WHERE user_id=?",one);
        api(a,"EXECUTE",clear,key(),40907);
        api(a,"EXECUTE",snapshot(a),key(),40906);
        assertEquals("REJECTED",api(a,"REJECT",snapshot(a),key(),200).path("state").asText());
        assertEquals("ACTIVE",db.one("SELECT account_status FROM usr_account WHERE user_id=?",one).get("account_status"));
        String first=snapshot(b);
        db.update("UPDATE usr_delete_request SET state='WITHDRAWN',closed_at=UTC_TIMESTAMP(3) WHERE request_id=?",b);
        api(b,"APPROVE",first,key(),40907);
        long lastUser=Db.id();
        var c=applicant("94967103",lastUser);
        boolean oauth=db.number("""
            SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='auth_oauth_binding'
            """)==1;
        assertEquals(oauth?1L:0L,db.number("""
            SELECT COUNT(*) FROM flyway_schema_history WHERE type='SQL' AND success=1 AND version IN ('048','48')
            """));
        if(oauth) {
            db.update("INSERT INTO auth_oauth_binding(provider,subject_mac,user_id) VALUES('qq',RANDOM_BYTES(32),?)",lastUser);
            db.update("""
                INSERT INTO auth_oauth_flow(flow_mac,provider,state_mac,challenge,step,code_mac,subject_mac,receipt_mac,expires_at)
                SELECT RANDOM_BYTES(32),provider,RANDOM_BYTES(32),RANDOM_BYTES(32),'RECEIPT',RANDOM_BYTES(32),
                  subject_mac,RANDOM_BYTES(32),UTC_TIMESTAMP(3)+INTERVAL 2 MINUTE
                FROM auth_oauth_binding WHERE user_id=?
                """,lastUser);
        }
        api(c,"APPROVE",snapshot(c),key(),200);
        String finalStamp=snapshot(c),execute=key();
        assertEquals("ERASED",api(c,"EXECUTE",finalStamp,execute,200).path("state").asText());
        assertEquals("ERASED",api(c,"EXECUTE",finalStamp,execute,200).path("state").asText());
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_web_erasure_result WHERE request_id=?",c));
        if(oauth) {
            assertEquals(0,db.number("SELECT COUNT(*) FROM auth_oauth_binding WHERE user_id=?",lastUser));
            assertEquals(1,db.number("SELECT COUNT(*) FROM auth_oauth_flow WHERE step='USED' AND receipt_mac IS NULL AND subject_mac IS NULL"));
            assertEquals(1,db.number("SELECT COUNT(*) FROM auth_oauth_retired WHERE OCTET_LENGTH(deny_mac)=32"));
            assertEquals(1,db.number("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='auth_oauth_retired'"));
        }
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM plat_web_closure_clearance WHERE request_id=?",c));
    }
}
