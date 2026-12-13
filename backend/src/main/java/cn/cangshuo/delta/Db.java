package cn.cangshuo.delta;

import java.util.*;
import java.security.SecureRandom;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;

@Component
class Db {
    private final JdbcTemplate jdbc;
    private static final SecureRandom RANDOM = new SecureRandom();
    Db(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    static long id() { return RANDOM.nextLong(1, Long.MAX_VALUE); }
    int update(String sql, Object... args) { return jdbc.update(sql,args); }
    List<Map<String,Object>> list(String sql,Object... args) { return jdbc.queryForList(sql,args); }
    Map<String,Object> find(String sql,Object... args) { return list(sql,args).stream().findFirst().orElse(null); }
    Map<String,Object> one(String sql,Object... args) {
        var row=find(sql,args);
        if(row==null) throw fail(40400);
        return row;
    }
    long number(String sql,Object... args) { return jdbc.queryForObject(sql,Long.class,args); }
    java.time.LocalDateTime jdbcTime() { return jdbc.queryForObject("SELECT UTC_TIMESTAMP(3)",java.time.LocalDateTime.class); }
    boolean isolated(boolean transactionRequired) {
        return Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) connection->{
            String catalog=connection.getCatalog();
            String url=connection.getMetaData().getURL();
            return (!transactionRequired || !connection.getAutoCommit())
                && catalog!=null && catalog.matches("[a-zA-Z0-9_]+_(test|dev)") && url!=null
                && url.split("[?]",2)[0].matches("jdbc:mysql://127[.]0[.]0[.]1:[0-9]{1,5}/"+catalog);
        }));
    }
    static long num(Map<String,Object> row,String key) { return ((Number)row.get(key)).longValue(); }
    static boolean flag(Map<String,Object> row,String key) {
        return Boolean.TRUE.equals(row.get(key)) || row.get(key) instanceof Number n && n.longValue()!=0;
    }
}
