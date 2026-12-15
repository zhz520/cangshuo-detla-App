package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.OfflinePlatformAdmin.Outcome.*;

class OfflinePlatformAdminTest {
    private static final ObjectMapper JSON=new ObjectMapper();

    @Test void exactProfileTargetAndOneBoundedInputOrRefuse() throws Exception {
        var good=command("test","delta_cli_fixture_test",43211);
        good[4]="unconfirmed";
        assertResult(INVALID,good,new byte[0]);
        assertResult(INVALID,command("local","delta_cli_fixture_test",43211),new byte[0]);
        assertResult(INVALID,command("test","cangshuo_club",43211),new byte[0]);
        assertResult(INVALID,command("test","delta_cli_fixture_test",3306),new byte[0]);
        assertResult(INVALID,command("prod","cangshuo_club",43211),new byte[0]);
        assertResult(INVALID,command("prod","other",3306),new byte[0]);
        assertResult(INVALID,command("test","delta_test/?allowMultiQueries=true",43211),new byte[0]);
        var wrongPort=command("test","delta_cli_fixture_test",43211);
        wrongPort[3]="192.0.2.1:43211";
        assertResult(INVALID,wrongPort,new byte[0]);

        byte[] valid=body("root",secret(),"first_admin",secret());
        var target=command("test","delta_cli_fixture_test",43211);
        assertResult(INVALID,target,new byte[4097]);
        assertResult(INVALID,target,new byte[]{'{',(byte)0xff,'}'});
        assertResult(INVALID,target,bytes("\ufeff"+new String(valid,StandardCharsets.UTF_8)));
        assertResult(INVALID,target,bytes("{}"));
        assertResult(INVALID,target,bytes("{\"username\":\"first_admin\",\"username\":\"other\"}"));
        assertResult(INVALID,target,bytes("{\"role\":\"ACCESS_MAKER\"}"));
        assertResult(INVALID,target,bytes(new String(valid,StandardCharsets.UTF_8)+"{}"));
        assertResult(INVALID,target,body("root",secret(),"First_Admin",secret()));
        assertResult(INVALID,target,body("root",secret(),"first_admin","A".repeat(43)));
        assertResult(INVALID,target,body("cangshuo_club",secret(),"first_admin",secret()));
    }

    @Test void missingOrOldSchemaAndUnprivilegedOrWildcardAccountFailClosed() throws Exception {
        var db=Fixture.empty();
        assertResult(SCHEMA,db.args(),body("root",LocalMysql.PASSWORD,"first_admin",secret()));
        db.migrate("42");
        assertResult(SCHEMA,db.args(),body("root",LocalMysql.PASSWORD,"first_admin",secret()));
        assertEquals(0,db.count("plat_web_admin"));
        db.migrate("43");

        var wrongBinding=db.account("%");
        db.grants(wrongBinding);
        assertResult(DENIED,db.args(),body(wrongBinding.name,wrongBinding.password,"first_admin",secret()));
        var maintainer=db.account("localhost");
        db.sql("GRANT SELECT ON "+db.name+".flyway_schema_history TO "+maintainer.sqlUser());
        db.sql("GRANT SELECT ON "+db.name+".plat_web_bootstrap_guard TO "+maintainer.sqlUser());
        assertResult(DENIED,db.args(),body(maintainer.name,maintainer.password,"first_admin",secret()));
        assertTrue(db.pristine());
        db.grants(maintainer);
        assertResult(CREATED,db.args(),body(maintainer.name,maintainer.password,"first_admin",secret()));
    }

    @Test void concurrentProvisioningConsumesSingletonExactlyOnce() throws Exception {
        var db=Fixture.empty();
        db.migrate("42");
        db.legacyActor();
        db.migrate("43");
        String one=secret(),two=secret();
        byte[] a=body("root",LocalMysql.PASSWORD,"first_admin",one);
        byte[] b=body("root",LocalMysql.PASSWORD,"second_admin",two);
        var aResult=CompletableFuture.supplyAsync(()->run(db.args(),a));
        var bResult=CompletableFuture.supplyAsync(()->run(db.args(),b));
        Set<Integer> codes=Set.of(aResult.get(20,TimeUnit.SECONDS).code,bResult.get(20,TimeUnit.SECONDS).code);
        assertEquals(Set.of(CREATED.code,EXISTS.code),codes);
        assertEquals(1,db.count("plat_web_admin"));
        assertEquals(1,db.count("plat_web_audit"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_web_bootstrap_guard WHERE consumed_at IS NOT NULL"));
        assertEquals(1,db.count("usr_account"));
        assertEquals(1,db.count("gov_operator"));
        try(var c=db.connect(); var s=c.createStatement(); var r=s.executeQuery("""
                SELECT actor,identity_source,username,password_hash,JSON_LENGTH(roles_json),
                    JSON_CONTAINS(roles_json,JSON_ARRAY('OPERATIONS_READER','FINANCE_READER','AUDITOR','BASIC_ADMIN_DRAFT'))
                FROM plat_web_admin
                """)) {
            assertTrue(r.next());
            assertEquals(Long.MAX_VALUE,r.getLong(1));
            assertEquals("INDEPENDENT",r.getString(2));
            String hash=r.getString(4);
            assertTrue(hash.startsWith("$2a$12$"));
            assertTrue(new BCryptPasswordEncoder(12).matches(r.getString(3).equals("first_admin")?one:two,hash));
            assertEquals(4,r.getInt(5));
            assertTrue(r.getBoolean(6));
            assertFalse(r.next());
        }
        assertResult(EXISTS,db.args(),body("root",LocalMysql.PASSWORD,"third_admin",secret()));
        assertThrows(SQLException.class,()->db.sql("UPDATE plat_web_bootstrap_guard SET consumed_at=NULL WHERE guard_id=1"));
    }

    @Test void disabledLegacyAdministratorStillPreventsFirstBootstrap() throws Exception {
        var db=Fixture.empty();
        db.migrate("42");
        db.legacyActor();
        db.sql("""
            INSERT INTO plat_web_admin(actor,username,password_hash,roles_json,enabled)
            VALUES(42,'old_admin',REPEAT('x',60),JSON_ARRAY('AUDITOR'),0)
            """);
        db.migrate("43");
        assertResult(EXISTS,db.args(),body("root",LocalMysql.PASSWORD,"first_admin",secret()));
        assertEquals(1,db.count("plat_web_admin"));
        assertEquals(0,db.count("plat_web_audit"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_web_bootstrap_guard WHERE consumed_at IS NOT NULL"));
    }

    @Test void failureAfterInsertDoesNotCommitHalfAProvisionAndRetryWorks() throws Exception {
        var db=Fixture.empty();
        db.migrate("43");
        db.sql("""
            CREATE TRIGGER fixture_reject_audit BEFORE INSERT ON plat_web_audit FOR EACH ROW
              SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='test failure after admin insert'
            """);
        var proposed=body("root",LocalMysql.PASSWORD,"first_admin",secret());
        assertResult(ABORTED,db.args(),proposed);
        assertTrue(db.pristine());
        db.sql("DROP TRIGGER fixture_reject_audit");
        assertResult(CREATED,db.args(),proposed);
        assertResult(EXISTS,db.args(),proposed);
        assertEquals(1,db.count("plat_web_audit"));
    }

    @Test void v043OwnerUpgradePreservesCredentialAndAuthorizesExactlyOnce() throws Exception {
        var fixture=Fixture.empty();
        fixture.migrate("43");
        String password=secret();
        byte[] body=body("root",LocalMysql.PASSWORD,"first_admin",password);
        assertResult(CREATED,fixture.args(),body);
        String[] promotion=fixture.args();
        promotion[0]=OfflinePlatformAdmin.PROMOTE;
        promotion[4]=promotion[4].replace("INIT-FIRST","PROMOTE-FIRST");
        assertResult(SCHEMA,promotion,body);
        String fingerprint=fixture.ownerCredentialFingerprint();
        fixture.migrate(Integer.toString(OfflinePlatformAdmin.CANDIDATE_VERSION));
        assertEquals(1,fixture.number("""
            SELECT COUNT(*) FROM plat_web_admin WHERE actor=9223372036854775807 AND enabled=1 AND revision=1
              AND identity_source='INDEPENDENT' AND legacy_governance_actor IS NULL AND JSON_LENGTH(roles_json)=4
              AND JSON_CONTAINS(roles_json,JSON_ARRAY('OPERATIONS_READER','FINANCE_READER','AUDITOR','BASIC_ADMIN_DRAFT'))
            """));
        // A runtime-like account may append ordinary audit events but cannot issue authority
        // even though its grants would otherwise permit INSERT and role UPDATE.
        var runtime=fixture.account("localhost");
        fixture.sql("GRANT INSERT ON "+fixture.name+".plat_web_audit TO "+runtime.sqlUser());
        fixture.sql("GRANT SELECT, UPDATE(roles_json) ON "+fixture.name+".plat_web_admin TO "+runtime.sqlUser());
        fixture.sql("GRANT INSERT ON "+fixture.name+".plat_web_custody_subject TO "+runtime.sqlUser());
        try(var c=DriverManager.getConnection(fixture.url,runtime.name,runtime.password); var st=c.createStatement()) {
            assertEquals(1,st.executeUpdate("""
                INSERT INTO plat_web_audit(actor,permission_code,operation,resource_id,outcome)
                VALUES(9223372036854775807,'A12.read','view','admins','OK')
                """));
            assertEquals("45000",assertThrows(SQLException.class,()->st.executeUpdate("""
                INSERT INTO plat_web_audit(actor,permission_code,operation,resource_id,outcome)
                VALUES(9223372036854775807,'OFFLINE-PROMOTE','authorize-first-admin','platform-first-admin','OK')
                """)).getSQLState());
            assertEquals("45000",assertThrows(SQLException.class,()->st.executeUpdate("""
                UPDATE plat_web_admin SET roles_json=JSON_ARRAY('SUPER_ADMIN') WHERE actor=9223372036854775807
                """)).getSQLState());
            assertEquals("45000",assertThrows(SQLException.class,()->st.executeUpdate("""
                INSERT INTO plat_web_custody_subject(actor,subject_digest)
                VALUES(9223372036854775807,UNHEX(SHA2(UUID(),256)))
                """)).getSQLState());
        }
        assertResult(DENIED,promotion,body("root",LocalMysql.PASSWORD,"other_admin",password));
        assertResult(DENIED,promotion,body("root",LocalMysql.PASSWORD,"first_admin",secret()));
        assertThrows(SQLException.class,()->fixture.sql("UPDATE plat_web_admin SET roles_json=JSON_ARRAY('SUPER_ADMIN')"));
        assertResult(PROMOTED,promotion,body);
        assertResult(EXISTS,promotion,body);
        assertTrue(fingerprint.equals(fixture.ownerCredentialFingerprint()));
        assertEquals(1,fixture.number("""
            SELECT COUNT(*) FROM plat_web_admin WHERE actor=9223372036854775807 AND revision=2
               AND identity_source='INDEPENDENT' AND roles_json=JSON_ARRAY('SUPER_ADMIN') AND enabled=1
            """));
        assertEquals(1,fixture.number("SELECT COUNT(*) FROM plat_web_audit WHERE permission_code='OFFLINE-PROMOTE'"));
        assertEquals(0,fixture.count("gov_operator"));
        assertEquals(0,fixture.count("usr_account"));
    }

    private record Reply(int code,String output) {}
    private static Reply run(String[] args,byte[] content) {
        var buffer=new ByteArrayOutputStream();
        try(var out=new PrintStream(buffer,false,StandardCharsets.UTF_8)) {
            int code=OfflinePlatformAdmin.run(args,new ByteArrayInputStream(content),out);
            return new Reply(code,buffer.toString(StandardCharsets.UTF_8));
        }
    }

    private static void assertResult(OfflinePlatformAdmin.Outcome expected,String[] args,byte[] content) {
        assertEquals(new Reply(expected.code,"PLATFORM_BOOTSTRAP "+expected+System.lineSeparator()),run(args,content));
    }

    private static String[] command(String profile,String db,int port) {
        return new String[]{OfflinePlatformAdmin.COMMAND,profile,db,Integer.toString(port),
            "INIT-FIRST-PLATFORM-ADMIN:"+profile+":"+db+":127.0.0.1:"+port};
    }

    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static byte[] body(String user,String dbPass,String username,String password) throws Exception {
        return JSON.writeValueAsBytes(Map.of("dbUser",user,"dbPassword",dbPass,"username",username,"password",password));
    }
    private static String secret() {
        byte[] value=new byte[32];
        new SecureRandom().nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    private record Account(String name,String host,String password) {
        String sqlUser(){return "'"+name+"'@'"+host+"'";}
    }

    private record Fixture(String name,String url,int port) {
        static Fixture empty() throws SQLException {
            String db="delta_cli_"+UUID.randomUUID().toString().replace("-","")+"_test";
            int port=URI.create(LocalMysql.URL.substring(5)).getPort();
            var fixture=new Fixture(db,LocalMysql.URL.replace("/delta_test?","/"+db+"?"),port);
            try(var c=DriverManager.getConnection(LocalMysql.URL,"root",LocalMysql.PASSWORD);
                var st=c.createStatement()) {
                st.execute("CREATE DATABASE "+db+" CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci");
            }
            return fixture;
        }
        String[] args(){return command("test",name,port);}
        java.sql.Connection connect() throws SQLException {return DriverManager.getConnection(url,"root",LocalMysql.PASSWORD);}
        void sql(String sql) throws SQLException {
            try(var c=connect(); var st=c.createStatement()){st.execute(sql);}
        }
        int number(String query) throws SQLException {
            try(var c=connect(); var st=c.createStatement(); var rs=st.executeQuery(query)) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
        int count(String table) throws SQLException {return number("SELECT COUNT(*) FROM "+table);}
        String ownerCredentialFingerprint() throws SQLException {
            try(var c=connect(); var st=c.createStatement();var rs=st.executeQuery("""
                SELECT SHA2(CONCAT(username,':',password_hash),256)
                FROM plat_web_admin WHERE actor=9223372036854775807
                """)) {
                assertTrue(rs.next());
                return rs.getString(1);
            }
        }
        boolean pristine() throws SQLException {
            return count("plat_web_admin")==0 && count("plat_web_audit")==0
                && number("SELECT COUNT(*) FROM plat_web_bootstrap_guard WHERE consumed_at IS NULL")==1;
        }
        void migrate(String version) {
            var f=Flyway.configure().dataSource(url,"root",LocalMysql.PASSWORD).validateMigrationNaming(true)
                .target(MigrationVersion.fromVersion(version)).load();
            f.migrate();
            f.validate();
        }
        void legacyActor() throws SQLException {
            sql("""
                INSERT INTO usr_account(user_id,boss_short_id,age_status,id_card_hash)
                VALUES(42,'9000042','ADULT_VERIFIED',SHA2('fixture-person',256))
                """);
            sql("""
                INSERT INTO gov_operator(actor,subject_digest,person_digest)
                VALUES(42,UNHEX(SHA2('fixture-subject',256)),UNHEX(SHA2('fixture-person',256)))
                """);
        }
        Account account(String host) throws SQLException {
            String user="cli_"+UUID.randomUUID().toString().substring(0,8);
            var acc=new Account(user,host,secret());
            sql("CREATE USER "+acc.sqlUser()+" IDENTIFIED BY '"+acc.password+"'");
            return acc;
        }
        void grants(Account a) throws SQLException {
            sql("GRANT SELECT ON "+name+".flyway_schema_history TO "+a.sqlUser());
            sql("GRANT SELECT, UPDATE(consumed_at) ON "+name+".plat_web_bootstrap_guard TO "+a.sqlUser());
            sql("GRANT SELECT, INSERT(actor,username,password_hash,roles_json,identity_source) ON "+name+
                ".plat_web_admin TO "+a.sqlUser());
            sql("GRANT INSERT(actor,permission_code,operation,resource_id,outcome) ON "+name+".plat_web_audit TO "+a.sqlUser());
        }
    }
}
