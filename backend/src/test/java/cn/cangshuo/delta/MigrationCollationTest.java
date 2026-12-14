package cn.cangshuo.delta;

import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

class MigrationCollationTest {
    // The schema default may differ from V003's explicit pay_config_version collation.
    @ParameterizedTest
    @ValueSource(strings={"utf8mb4_general_ci","utf8mb4_0900_ai_ci"})
    void upgradeV009PreservesChannelAndMatchesEveryTextForeignKey(String collation) {
        String name="delta_"+UUID.randomUUID().toString().replace("-","")+"_test";
        String url=LocalMysql.URL.replace("/delta_test?","/"+name+"?");
        assertNotEquals(LocalMysql.URL,url);
        var admin=new JdbcTemplate(new DriverManagerDataSource(LocalMysql.URL,"root",LocalMysql.PASSWORD));
        assertTrue(new Db(admin).isolated(false));
        admin.execute("CREATE DATABASE "+name+" CHARACTER SET utf8mb4 COLLATE "+collation);
        var source=new DriverManagerDataSource(url,"root",LocalMysql.PASSWORD);
        var jdbc=new JdbcTemplate(source);
        assertTrue(new Db(jdbc).isolated(false));
        var old=Flyway.configure().dataSource(source).cleanDisabled(true).target("9").load();
        assertEquals(9,old.migrate().migrationsExecuted);
        old.validate();
        String tables="SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE'";
        var original=new HashSet<>(jdbc.queryForList(tables,String.class));
        jdbc.update("INSERT INTO usr_account(user_id,boss_short_id) VALUES(102,'3902785')");
        jdbc.update("""
            INSERT INTO club_tenant(club_id,club_code,club_name,license_type,company_name,unified_credit_code,
              license_image_private_key,legal_person_name,owner_user_id,club_status)
            VALUES(2,'TEST','临时店','TEST','本地测试','TEST02','','测试主体',102,'ACTIVE')
            """);
        jdbc.update("""
            INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,credential_ref,
              operator_id,evidence_ref) VALUES(2,'WECHAT_ISV_PS',1,'local','local','local',102,'test')
            """);
        var candidate=Flyway.configure().dataSource(source).cleanDisabled(true).target("36").load();
        assertEquals(27,candidate.migrate().migrationsExecuted);
        candidate.validate();
        assertEquals(36,candidate.info().applied().length);
        assertEquals(collation,jdbc.queryForObject("SELECT @@collation_database",String.class));
        var newTables=new HashSet<>(jdbc.queryForList(tables,String.class));
        newTables.removeAll(original);
        assertEquals(88,newTables.size());
        newTables.removeAll(jdbc.queryForList(tables+" AND table_collation='utf8mb4_0900_ai_ci'",String.class));
        assertTrue(newTables.isEmpty(),newTables::toString);

        var keys=jdbc.queryForList("""
            SELECT k.table_name AS child_table,k.column_name AS child_column,k.referenced_table_name AS parent_table,
                c.character_set_name AS child_charset,p.character_set_name AS parent_charset,
                c.collation_name AS child_collation,p.collation_name AS parent_collation
            FROM information_schema.key_column_usage k
            JOIN information_schema.columns c ON c.table_schema=k.table_schema
                AND c.table_name=k.table_name AND c.column_name=k.column_name
            JOIN information_schema.columns p ON p.table_schema=k.referenced_table_schema
                AND p.table_name=k.referenced_table_name AND p.column_name=k.referenced_column_name
            WHERE k.table_schema=DATABASE() AND (c.character_set_name IS NOT NULL OR p.character_set_name IS NOT NULL)
            """);
        var channels=new HashSet<>();
        for(var key:keys) {
            assertEquals(key.get("parent_charset"),key.get("child_charset"),key::toString);
            assertEquals(key.get("parent_collation"),key.get("child_collation"),key::toString);
            if("pay_config_version".equals(key.get("parent_table")) && "channel".equals(key.get("child_column")))
                channels.add(key.get("child_table"));
        }
        assertTrue(channels.containsAll(Set.of("lab_ps_observation","ps_activation")));
        jdbc.update("""
            INSERT INTO lab_ps_observation(club_id,config_version,serial_no,observed_s,valid_until_s,authorized,ceiling_bps,proof)
            VALUES(2,1,1,0,1,0,0,X'01')
            """);
        assertEquals(1,jdbc.queryForObject("""
            SELECT COUNT(*) FROM lab_ps_observation JOIN pay_config_version USING(club_id,channel,config_version)
            WHERE club_id=2 AND channel='WECHAT_ISV_PS' AND config_version=1
            """,Integer.class));
        System.out.printf("V009→V036: %s, 88 explicit new tables, %d matching text FK pairs%n",collation,keys.size());
    }
}
