package cn.cangshuo.delta;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadFeature;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Explicit offline entrypoint. Does not create an application context, migrate or listen. */
final class OfflinePlatformAdmin {
    static final String COMMAND="offline-first-platform-admin";
    private static final int VERSION=43, MAX_INPUT_BYTES=4096;
    private static final long FIRST_ACTOR=Long.MAX_VALUE;
    private static final String ROLES="""
        ["OPERATIONS_READER","FINANCE_READER","AUDITOR","BASIC_ADMIN_DRAFT"]
        """.strip();
    private static final Pattern DATABASE_TEST=Pattern.compile("(?:delta|cangshuo_club)_[a-z0-9_]{1,40}_test");
    private static final Pattern DB_USER=Pattern.compile("[a-z][a-z0-9_]{0,31}");
    private static final Pattern USERNAME=Pattern.compile("[a-z][a-z0-9_.-]{2,63}");
    private static final Pattern PASSWORD=Pattern.compile("[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]");
    private static final JsonFactory JSON=JsonFactory.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION).build();

    private OfflinePlatformAdmin() {}

    enum Outcome {
        CREATED(0), INVALID(2), SCHEMA(3), EXISTS(4), DENIED(5), ABORTED(6), VERIFY_STATE(7);
        final int code;
        Outcome(int code){this.code=code;}
    }

    static int run(String[] args,InputStream in,PrintStream out) {
        Outcome result;
        try {
            Target target=Target.parse(args);
            try(Secrets secrets=read(in)) {
                result=initialize(target,secrets);
            }
        } catch(IllegalArgumentException | IOException rejected) {
            result=Outcome.INVALID;
        } catch(RuntimeException failure) {
            result=Outcome.ABORTED;
        }
        out.println("PLATFORM_BOOTSTRAP "+result.name());
        return result.code;
    }

    private record Target(String database,int port) {
        static Target parse(String[] args) {
            demand(args.length==5 && COMMAND.equals(args[0]) && args[3].matches("[1-9][0-9]{0,4}"));
            var mode=args[1];
            var db=args[2];
            int port=Integer.parseInt(args[3]);
            demand(port<=65535 && switch(mode) {
                case "prod" -> "cangshuo_club".equals(db) && port==3306;
                case "test" -> DATABASE_TEST.matcher(db).matches() && port!=3306;
                default -> false;
            });
            demand(("INIT-FIRST-PLATFORM-ADMIN:"+mode+":"+db+":127.0.0.1:"+port).equals(args[4]));
            return new Target(db,port);
        }
        String url() {
            // Never accept a full driver URL, hostname, arbitrary URL parameters or failover hosts.
            return "jdbc:mysql://127.0.0.1:"+port+"/"+database+
                "?sslMode=REQUIRED&allowPublicKeyRetrieval=false&connectTimeout=4000&socketTimeout=15000"+
                "&connectionTimeZone=UTC&useServerPrepStmts=true&profileSQL=false&autoReconnect=false";
        }
    }

    private static final class Secrets implements AutoCloseable {
        String dbUser,username;
        char[] dbPassword,password;
        @Override public void close() {
            if(dbPassword!=null) Arrays.fill(dbPassword,'\0');
            if(password!=null) Arrays.fill(password,'\0');
        }
    }

    private static Secrets read(InputStream in) throws IOException {
        byte[] bytes=in.readNBytes(MAX_INPUT_BYTES+1);
        var secrets=new Secrets();
        boolean accepted=false;
        try {
            demand(bytes.length>0 && bytes.length<=MAX_INPUT_BYTES && bytes[0]=='{');
            try(var p=JSON.createParser(new InputStreamReader(new ByteArrayInputStream(bytes),
                                                              StandardCharsets.UTF_8.newDecoder()))) {
                demand(p.nextToken()==JsonToken.START_OBJECT);
                while(p.nextToken()==JsonToken.FIELD_NAME) {
                    String key=p.currentName();
                    demand(p.nextToken()==JsonToken.VALUE_STRING);
                    switch(key) {
                        case "dbUser" -> secrets.dbUser=p.getText();
                        case "username" -> secrets.username=p.getText();
                        case "dbPassword" -> secrets.dbPassword=copyText(p);
                        case "password" -> secrets.password=copyText(p);
                        default -> demand(false);
                    }
                }
                demand(p.currentToken()==JsonToken.END_OBJECT && p.nextToken()==null);
            }
            demand(secrets.dbUser!=null && DB_USER.matcher(secrets.dbUser).matches() &&
                   !"cangshuo_club".equals(secrets.dbUser));
            demand(secrets.username!=null && USERNAME.matcher(secrets.username).matches());
            demand(secrets.dbPassword!=null && secrets.dbPassword.length>0 && secrets.dbPassword.length<=256);
            for(char c:secrets.dbPassword) demand(!Character.isISOControl(c));
            demand(secrets.password!=null && PASSWORD.matcher(java.nio.CharBuffer.wrap(secrets.password)).matches());
            // Input is generated with a CSPRNG in the trusted operator wrapper; format alone isn't entropy.
            long distinct=java.nio.CharBuffer.wrap(secrets.password).chars().distinct().count();
            demand(distinct>=16);
            accepted=true;
            return secrets;
        } finally {
            if(!accepted) secrets.close();
            Arrays.fill(bytes,(byte)0);
        }
    }

    private static char[] copyText(com.fasterxml.jackson.core.JsonParser p) throws IOException {
        char[] text=p.getTextCharacters();
        return Arrays.copyOfRange(text,p.getTextOffset(),p.getTextOffset()+p.getTextLength());
    }

    private static void demand(boolean condition) {
        if(!condition) throw new IllegalArgumentException("invalid offline bootstrap input");
    }

    private static Outcome initialize(Target target,Secrets secrets) {
        String hash=new BCryptPasswordEncoder(12,new SecureRandom()).encode(java.nio.CharBuffer.wrap(secrets.password));
        boolean commitAttempted=false;
        try(Connection c=DriverManager.getConnection(target.url(),secrets.dbUser,new String(secrets.dbPassword))) {
            if(!localMaintainer(c,target,secrets.dbUser)) return Outcome.DENIED;
            if(!schemaReady(c)) return Outcome.SCHEMA;
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            c.setAutoCommit(false);
            try {
                try(var st=c.createStatement(); var lock=st.executeQuery("""
                    SELECT consumed_at FROM plat_web_bootstrap_guard WHERE guard_id=1 FOR UPDATE
                    """)) {
                    if(!lock.next()) return Outcome.SCHEMA;
                    if(lock.getTimestamp(1)!=null) return Outcome.EXISTS;
                }
                try(var st=c.createStatement(); var admins=st.executeQuery("""
                    SELECT actor FROM plat_web_admin ORDER BY actor LIMIT 1 FOR SHARE
                    """)) {
                    if(admins.next()) return Outcome.EXISTS;
                }
                try(var st=c.prepareStatement("""
                    INSERT INTO plat_web_admin(actor,username,password_hash,roles_json,identity_source)
                    VALUES(?,?,?,?,'INDEPENDENT')
                    """)) {
                    st.setLong(1,FIRST_ACTOR);
                    st.setString(2,secrets.username);
                    st.setString(3,hash);
                    st.setString(4,ROLES);
                    one(st.executeUpdate());
                }
                try(var st=c.prepareStatement("""
                    INSERT INTO plat_web_audit(actor,permission_code,operation,resource_id,outcome)
                    VALUES(?,'OFFLINE-BOOTSTRAP','first-platform-admin','platform-first-admin','OK')
                    """)) {
                    st.setLong(1,FIRST_ACTOR);
                    one(st.executeUpdate());
                }
                try(var st=c.createStatement()) {
                    one(st.executeUpdate("""
                        UPDATE plat_web_bootstrap_guard SET consumed_at=UTC_TIMESTAMP(3)
                        WHERE guard_id=1 AND consumed_at IS NULL
                        """));
                }
                commitAttempted=true;
                c.commit();
                return Outcome.CREATED;
            } finally {
                if(!commitAttempted) c.rollback();
            }
        } catch(SQLException failed) {
            if(commitAttempted) return Outcome.VERIFY_STATE;
            return switch(failed.getErrorCode()) {
                case 1044,1045,1142,1143,1227 -> Outcome.DENIED;
                case 1054,1146 -> Outcome.SCHEMA;
                default -> Outcome.ABORTED;
            };
        } catch(RuntimeException failed) {
            return commitAttempted?Outcome.VERIFY_STATE:Outcome.ABORTED;
        }
    }

    private static boolean localMaintainer(Connection c,Target target,String dbUser) throws SQLException {
        try(var st=c.createStatement(); var result=st.executeQuery("SELECT DATABASE(), CURRENT_USER()")) {
            return result.next() && target.database.equals(result.getString(1))
                && Set.of(dbUser+"@localhost",dbUser+"@127.0.0.1").contains(result.getString(2));
        }
    }

    private static boolean schemaReady(Connection c) throws SQLException {
        var seen=new BitSet(VERSION+1);
        try(var st=c.createStatement(); var history=st.executeQuery("SELECT version,type,success FROM flyway_schema_history")) {
            while(history.next()) {
                if(!history.getBoolean(3)) return false;
                String version=history.getString(1);
                String type=history.getString(2);
                if("SCHEMA".equals(type) && version==null) continue;
                if(!"SQL".equals(type) || version==null || !version.matches("[0-9]{1,3}")) return false;
                int n=Integer.parseInt(version);
                if(n<1 || n>VERSION || seen.get(n)) return false;
                seen.set(n);
            }
        }
        return seen.cardinality()==VERSION;
    }

    private static void one(int affected) throws SQLException {
        if(affected!=1) throw new SQLException("invalid bootstrap row count");
    }
}
