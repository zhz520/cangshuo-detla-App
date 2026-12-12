package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Component
@Profile("local & !prod")
class Seed implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final String password;
    Seed(JdbcTemplate jdbc,@Value("${delta.seed-password}") String password) {
        this.jdbc=jdbc; this.password=password;
    }
    @Override @Transactional
    public void run(ApplicationArguments args) throws Exception {
        var conn=DataSourceUtils.getConnection(Objects.requireNonNull(jdbc.getDataSource()));
        if(!conn.getMetaData().getURL().matches("jdbc:mysql://(localhost|127[.]0[.]0[.]1)(:[0-9]+)?/\\w+_(dev|test)([?].*)?")
            || password.getBytes(StandardCharsets.UTF_8).length<12 || password.getBytes(StandardCharsets.UTF_8).length>72)
            throw new IllegalStateException("Local profile requires isolated local *_test or *_dev schema and SEED_PASSWORD");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM plat_system_config WHERE config_key='local_seed_v1'",Long.class)>0) return;
        if (jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM usr_account)+(SELECT COUNT(*) FROM club_tenant)",Long.class)>0)
            throw new IllegalStateException("Refusing to seed nonempty schema");
        ScriptUtils.executeSqlScript(conn,new org.springframework.core.io.support.EncodedResource(
            new ClassPathResource("seeds/dev.sql"),StandardCharsets.UTF_8));
        var encoder=new BCryptPasswordEncoder();
        for(long uid:jdbc.queryForList("SELECT user_id FROM usr_account",Long.class))
            jdbc.update("UPDATE usr_account SET password_hash=? WHERE user_id=?",encoder.encode(password),uid);
        var voice=new ClassPathResource("seeds/intro.wav").getContentAsByteArray();
        jdbc.update("INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content) VALUES(2,22,104,'STORE','audio/wav',?)",voice);
        jdbc.update("UPDATE club_player_profile SET voice_media_id=22,voice_duration_sec=4 WHERE club_id=2 AND player_profile_id=210");
    }
}
