package cn.cangshuo.delta;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;

class V057MigrationCompatibilityTest {
    @ParameterizedTest
    @ValueSource(strings={"utf8mb4_general_ci","utf8mb4_0900_ai_ci"})
    void upgradesPopulatedLegacySessionsWithoutRenewingOrReactivatingThem(String collation) throws Exception {
        String name="V057_test_"+UUID.randomUUID().toString().replace("-","");
        String isolated=LocalMysql.URL;
        String url=isolated.replace("/delta_test?","/"+name+"?");
        assertTrue(isolated.startsWith("jdbc:mysql://127.0.0.1:") && !isolated.equals(url));
        try(var admin=DriverManager.getConnection(isolated,"root",LocalMysql.PASSWORD); var ddl=admin.createStatement()) {
            ddl.execute("CREATE DATABASE "+name+" CHARACTER SET utf8mb4 COLLATE "+collation);
            try {
                var old=Flyway.configure().dataSource(url,"root",LocalMysql.PASSWORD).target("56")
                    .validateMigrationNaming(true).cleanDisabled(true).load();
                assertEquals(56,old.migrate().migrationsExecuted);
                try(var col=DriverManager.getConnection(url,"root",LocalMysql.PASSWORD);var sql=col.createStatement()) {
                    try(var user=col.prepareStatement("""
                        INSERT INTO plat_web_admin(actor,username,password_hash,roles_json,identity_source)
                        VALUES(9223372036854775807,?,?,JSON_ARRAY('OPERATIONS_READER'),'INDEPENDENT')
                        """)) {
                        user.setString(1,"isolated_legacy_platform");
                        user.setString(2,new BCryptPasswordEncoder().encode(UUID.randomUUID().toString()));
                        assertEquals(1,user.executeUpdate());
                    }
                    sql.executeUpdate("""
                        INSERT INTO plat_web_session(token_digest,actor,revision,login_key,created_at,expires_at)
                        VALUES
                          (UNHEX(SHA2('fixture-active',256)),9223372036854775807,1,UNHEX(SHA2('login-active',256)),
                              UTC_TIMESTAMP(3)-INTERVAL 10 MINUTE,UTC_TIMESTAMP(3)+INTERVAL 19 MINUTE),
                          (UNHEX(SHA2('fixture-revoked',256)),9223372036854775807,1,UNHEX(SHA2('login-revoked',256)),
                              UTC_TIMESTAMP(3)-INTERVAL 10 MINUTE,UTC_TIMESTAMP(3)+INTERVAL 19 MINUTE)
                        """);
                    assertEquals(1,sql.executeUpdate("UPDATE plat_web_session SET revoked_at=UTC_TIMESTAMP(3) WHERE token_digest=UNHEX(SHA2('fixture-revoked',256))"));
                    try(var account=col.prepareStatement("INSERT INTO usr_account(user_id,boss_short_id,password_hash) VALUES(44,'7314774',?)")) {
                        account.setString(1,new BCryptPasswordEncoder().encode(UUID.randomUUID().toString()));
                        assertEquals(1,account.executeUpdate());
                    }
                    assertEquals(1,sql.executeUpdate("""
                        INSERT INTO usr_login_session(session_id,user_id,client_type,app_version,device_label,login_method,expires_at)
                        VALUES(45,44,'APP_ANDROID','1','legacy fixture','PASSWORD',UTC_TIMESTAMP(3)+INTERVAL 1 HOUR)
                        """));
                }
                var upgrade=Flyway.configure().dataSource(url,"root",LocalMysql.PASSWORD)
                    .validateMigrationNaming(true).cleanDisabled(true).load();
                assertEquals(1,upgrade.migrate().migrationsExecuted);
                upgrade.validate();
                assertEquals(57,upgrade.info().applied().length);
                try(var col=DriverManager.getConnection(url,"root",LocalMysql.PASSWORD);var sql=col.createStatement()) {
                    try(var rows=sql.executeQuery("""
                       SELECT COUNT(*) total,SUM(revoked_at IS NULL) active,
                              SUM(expires_at=absolute_expires_at AND created_at=last_active_at) unchanged
                       FROM plat_web_session
                       """)) {
                        assertTrue(rows.next());
                        assertEquals(2,rows.getInt("total"));assertEquals(1,rows.getInt("active"));
                        assertEquals(2,rows.getInt("unchanged"));
                    }
                    try(var row=sql.executeQuery("""
                        SELECT (expires_at=absolute_expires_at AND login_at=last_active_at AND refresh_token_digest IS NULL) legacy
                         FROM usr_login_session WHERE user_id=44 AND session_id=45
                        """)) {assertTrue(row.next());assertTrue(row.getBoolean("legacy"));}
                    assertThrows(SQLException.class,()->sql.executeUpdate("""
                        UPDATE plat_web_session SET expires_at=expires_at+INTERVAL 1 SECOND
                        WHERE token_digest=UNHEX(SHA2('fixture-active',256))
                        """));
                    assertEquals(1,sql.executeUpdate("UPDATE plat_web_session SET revoked_at=UTC_TIMESTAMP(3) WHERE token_digest=UNHEX(SHA2('fixture-active',256))"));
                    try(var rows=sql.executeQuery("SELECT COUNT(*) FROM plat_web_session WHERE revoked_at IS NULL")) {
                        assertTrue(rows.next());assertEquals(0,rows.getInt(1));
                    }
                }
            } finally {
                ddl.execute("DROP DATABASE "+name);
            }
        }
    }
}
