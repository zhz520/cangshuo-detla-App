package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static org.junit.jupiter.api.Assertions.*;

/** Per-Spring-context local schema; exercises the real offline entry, login and password change. */
final class PlatformAdminFixture {
    private final HttpSuite suite;
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final Map<String,String> FIRST=new ConcurrentHashMap<>();
    private static final Map<String,String> SUBJECTS=new ConcurrentHashMap<>();
    private static final String NAME="first_fixture";
    PlatformAdminFixture(HttpSuite suite){this.suite=suite;}

    record Account(long actor,long revision,String username,String password,String token) {
        @Override public String toString(){return "[TEST ACCOUNT REDACTED]";}
    }
    static String secret() {
        byte[] bytes=new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    String database(){
        assertTrue(suite.db.isolated(false));
        String name=suite.db.find("SELECT DATABASE() db_name").get("db_name").toString();
        assertTrue(name.matches("delta_[a-z0-9_]{1,40}_test"));
        return name;
    }
    void offline(boolean promote,String password,OfflinePlatformAdmin.Outcome expected) throws Exception {
        String db=database();
        String port=Integer.toString(URI.create(LocalMysql.URL.substring(5)).getPort());
        String[] args={promote?OfflinePlatformAdmin.PROMOTE:OfflinePlatformAdmin.COMMAND,"test",db,port,
            (promote?"PROMOTE":"INIT")+"-FIRST-PLATFORM-ADMIN:test:"+db+":127.0.0.1:"+port};
        byte[] body=suite.json.writeValueAsBytes(Map.of("dbUser","root","dbPassword",LocalMysql.PASSWORD,
            "username",NAME,"password",password));
        try(var buffer=new ByteArrayOutputStream(); var out=new PrintStream(buffer,false,StandardCharsets.UTF_8)) {
            int result=OfflinePlatformAdmin.run(args,new ByteArrayInputStream(body),out);
            assertEquals(expected.code,result);
            assertEquals("PLATFORM_BOOTSTRAP "+expected+System.lineSeparator(),buffer.toString(StandardCharsets.UTF_8));
        } finally {Arrays.fill(body,(byte)0);}
    }
    Account first() throws Exception {
        String db=database();
        synchronized(FIRST) {
            if(!FIRST.containsKey(db)) {
                String password=secret();
                offline(false,password,OfflinePlatformAdmin.Outcome.CREATED);
                offline(true,password,OfflinePlatformAdmin.Outcome.PROMOTED);
                FIRST.put(db,password);
            }
        }
        return login(NAME,FIRST.get(db));
    }
    Account delegate(Account root,String... roles) throws Exception {
        String name="op_"+UUID.randomUUID().toString().replace("-","");
        String temporary=secret(),password=secret();
        api(root.token(),"/admins",Map.of("username",name,"roles",List.of(roles),"currentPassword",root.password(),
            "newPassword",temporary),HttpSuite.key(),200);
        Account created=login(name,temporary);
        api(created.token(),"/auth/change-password",Map.of("currentPassword",temporary,"newPassword",password),
            HttpSuite.key(),200);
        return login(name,password);
    }
    String subject(Account account) {
        return SUBJECTS.computeIfAbsent(database()+":"+account.actor(),ignored->secret());
    }
    void issue(Account account,String subject,String code,OfflinePlatformAdmin.Outcome expected) throws Exception {
        String db=database();
        String port=Integer.toString(URI.create(LocalMysql.URL.substring(5)).getPort());
        String[] args={OfflinePlatformAdmin.CUSTODY,"test",db,port,
            "AUTHORIZE-FINANCE-OPERATOR:test:"+db+":127.0.0.1:"+port};
        byte[] body=suite.json.writeValueAsBytes(Map.of("dbUser","root","dbPassword",LocalMysql.PASSWORD,
            "actor",Long.toString(account.actor()),"revision",Long.toString(account.revision()),
            "subject",subject,"username",account.username(),"enrollmentCode",code));
        try(var buffer=new ByteArrayOutputStream(); var out=new PrintStream(buffer,false,StandardCharsets.UTF_8)) {
            int result=OfflinePlatformAdmin.run(args,new ByteArrayInputStream(body),out);
            assertEquals(expected.code,result);
            assertEquals("PLATFORM_BOOTSTRAP "+expected+System.lineSeparator(),buffer.toString(StandardCharsets.UTF_8));
        } finally {Arrays.fill(body,(byte)0);}
    }
    Account accredit(Account account) throws Exception {
        String code=secret();
        issue(account,subject(account),code,OfflinePlatformAdmin.Outcome.ISSUED);
        return activate(account,code);
    }
    Account activate(Account account,String code) throws Exception {
        String fresh=secret();
        api(account.token(),"/auth/finance-enrollment",Map.of("currentPassword",account.password(),
            "newPassword",fresh,"enrollmentCode",code),HttpSuite.key(),200);
        if(account.actor()==Long.MAX_VALUE)FIRST.put(database(),fresh);
        Account updated=login(account.username(),fresh);
        assertEquals(account.revision()+1,updated.revision());
        assertTrue(api(updated.token(),"/auth/me",null,null,200).required("financiallyAccredited").booleanValue());
        return updated;
    }
    Account login(String username,String password) throws Exception {
        var reply=api(null,"/auth/login",Map.of("username",username,"password",password),HttpSuite.key(),200);
        long actor=Long.parseLong(reply.required("actorId").textValue());
        return new Account(actor,suite.db.number("SELECT revision FROM plat_web_admin WHERE actor=?",actor),
            username,password,reply.required("accessToken").textValue());
    }
    JsonNode api(String token,String path,Object body,String key,int expected) throws Exception {
        assertTrue(suite.db.isolated(false));
        var req=HttpRequest.newBuilder(URI.create(suite.base()+"/platform-api/v1"+path))
            .header("X-Client-Type","PLATFORM_WEB");
        if(token!=null)req.header("Authorization","Bearer "+token);
        if(key!=null)req.header("Idempotency-Key",key);
        if(body!=null)req.header("Content-Type","application/json;charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofByteArray(suite.json.writeValueAsBytes(body)));
        var response=suite.http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        var result=suite.json.readTree(response.body());
        assertEquals(expected,result.path("code").asInt(),path);
        assertEquals(expected==200?200:expected/100,response.statusCode());
        return WebFixtureCookies.platformBody(result.path("data"),path,response);
    }
}
