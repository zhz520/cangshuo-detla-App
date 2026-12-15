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
    static final String PROMOTE="offline-promote-platform-super-admin";
    static final String CUSTODY="offline-authorize-finance-operator";
    static final int CANDIDATE_VERSION=53;
    private static final int BOOTSTRAP_VERSION=43, MAX_INPUT_BYTES=4096;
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
        CREATED(0), PROMOTED(0), ISSUED(0), INVALID(2), SCHEMA(3), EXISTS(4), DENIED(5), ABORTED(6), VERIFY_STATE(7);
        final int code;
        Outcome(int code){this.code=code;}
    }

    static int run(String[] args,InputStream in,PrintStream out) {
        Outcome result;
        try {
            Target target=Target.parse(args);
            try(Secrets secrets=read(in,target.custody)) {
                if(target.promote || target.custody)demand("root".equals(secrets.dbUser));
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

    private record Target(String database,int port,boolean promote,boolean custody) {
        static Target parse(String[] args) {
            demand(args.length==5 && Set.of(COMMAND,PROMOTE,CUSTODY).contains(args[0]) && args[3].matches("[1-9][0-9]{0,4}"));
            var mode=args[1];
            var db=args[2];
            int port=Integer.parseInt(args[3]);
            demand(port<=65535 && switch(mode) {
                case "prod" -> "cangshuo_club".equals(db) && port==3306;
                case "test" -> DATABASE_TEST.matcher(db).matches() && port!=3306;
                default -> false;
            });
            boolean promote=PROMOTE.equals(args[0]),custody=CUSTODY.equals(args[0]);
            String operation=custody?"AUTHORIZE-FINANCE-OPERATOR":(promote?"PROMOTE":"INIT")+"-FIRST-PLATFORM-ADMIN";
            demand((operation+":"+mode+":"+db+":127.0.0.1:"+port).equals(args[4]));
            return new Target(db,port,promote,custody);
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
        char[] dbPassword,password,subject;
        long actor,revision;
        @Override public void close() {
            if(dbPassword!=null) Arrays.fill(dbPassword,'\0');
            if(password!=null) Arrays.fill(password,'\0');
            if(subject!=null) Arrays.fill(subject,'\0');
        }
    }

    private static Secrets read(InputStream in,boolean custody) throws IOException {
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
                        case "password" -> {demand(!custody); secrets.password=copyText(p);}
                        case "enrollmentCode" -> {demand(custody); secrets.password=copyText(p);}
                        case "subject" -> {demand(custody); secrets.subject=copyText(p);}
                        case "actor" -> {demand(custody); secrets.actor=Long.parseLong(p.getText());}
                        case "revision" -> {demand(custody); secrets.revision=Long.parseLong(p.getText());}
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
            if(custody) {
                demand(secrets.actor>0 && secrets.revision>0 && secrets.subject!=null
                    && PASSWORD.matcher(java.nio.CharBuffer.wrap(secrets.subject)).matches()
                    && java.nio.CharBuffer.wrap(secrets.subject).chars().distinct().count()>=16
                    && !Arrays.equals(secrets.password,secrets.subject));
            }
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
        String hash=target.promote||target.custody?null:new BCryptPasswordEncoder(12,new SecureRandom()).encode(java.nio.CharBuffer.wrap(secrets.password));
        boolean commitAttempted=false;
        try(Connection c=DriverManager.getConnection(target.url(),secrets.dbUser,new String(secrets.dbPassword))) {
            if(!localMaintainer(c,target,secrets.dbUser)) return Outcome.DENIED;
            if(!schemaReady(c,target.promote||target.custody)) return Outcome.SCHEMA;
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            c.setAutoCommit(false);
            try {
                try(var st=c.createStatement(); var lock=st.executeQuery("""
                    SELECT consumed_at FROM plat_web_bootstrap_guard WHERE guard_id=1 FOR UPDATE
                    """)) {
                    if(!lock.next()) return Outcome.SCHEMA;
                    if(target.promote||target.custody) {
                        if(lock.getTimestamp(1)==null)return Outcome.DENIED;
                    } else if(lock.getTimestamp(1)!=null) return Outcome.EXISTS;
                }
                if(target.promote||target.custody) {
                    Outcome result=target.custody?issue(c,secrets):promote(c,secrets);
                    if(result!=Outcome.PROMOTED && result!=Outcome.ISSUED)return result;
                    commitAttempted=true;
                    c.commit();
                    return result;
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

    // Under the same locked bootstrap guard and transaction, with no App or merchant table writes.
    private static Outcome promote(Connection c,Secrets secrets) throws SQLException {
        try(var st=c.createStatement(); var r=st.executeQuery("""
            SELECT actor,username,password_hash,identity_source,revision,enabled,
                JSON_LENGTH(roles_json)=4 AND JSON_CONTAINS(roles_json,
                  JSON_ARRAY('OPERATIONS_READER','FINANCE_READER','AUDITOR','BASIC_ADMIN_DRAFT')) bootstrap_roles,
                roles_json=JSON_ARRAY('SUPER_ADMIN') promoted
            FROM plat_web_admin ORDER BY actor LIMIT 2 FOR UPDATE
            """)) {
            if(!r.next() || r.getLong(1)!=FIRST_ACTOR || !secrets.username.equals(r.getString(2))
                    || !"INDEPENDENT".equals(r.getString(4)) || !r.getBoolean(6))return Outcome.DENIED;
            if(r.getBoolean(8))return Outcome.EXISTS;
            if(r.getLong(5)!=1 || !r.getBoolean(7)
                    || !new BCryptPasswordEncoder(12).matches(java.nio.CharBuffer.wrap(secrets.password),r.getString(3))
                    || r.next())return Outcome.DENIED;
        }
        try(var st=c.prepareStatement("""
            SELECT permission_code,operation,resource_id,outcome FROM plat_web_audit
            WHERE actor=? AND permission_code IN ('OFFLINE-BOOTSTRAP','OFFLINE-PROMOTE') FOR SHARE
            """)) {
            st.setLong(1,FIRST_ACTOR);
            try(var r=st.executeQuery()) {
                if(!r.next() || !"OFFLINE-BOOTSTRAP".equals(r.getString(1))
                    || !"first-platform-admin".equals(r.getString(2)) || !"platform-first-admin".equals(r.getString(3))
                    || !"OK".equals(r.getString(4)) || r.next())return Outcome.DENIED;
            }
        }
        try(var st=c.prepareStatement("""
            INSERT INTO plat_web_audit(actor,permission_code,operation,resource_id,outcome)
            VALUES(?,'OFFLINE-PROMOTE','authorize-first-admin','platform-first-admin','OK')
            """)) {
            st.setLong(1,FIRST_ACTOR);
            one(st.executeUpdate());
        }
        try(var st=c.prepareStatement("""
            UPDATE plat_web_admin SET roles_json=JSON_ARRAY('SUPER_ADMIN')
            WHERE actor=? AND revision=1 AND identity_source='INDEPENDENT' AND enabled=1
            """)) {
            st.setLong(1,FIRST_ACTOR);
            one(st.executeUpdate());
        }
        try(var st=c.prepareStatement("""
            UPDATE plat_web_session SET revoked_at=UTC_TIMESTAMP(3) WHERE actor=? AND revoked_at IS NULL
            """)) {
            st.setLong(1,FIRST_ACTOR);
            st.executeUpdate();
        }
        return Outcome.PROMOTED;
    }
    // The independent custodian supplies an upstream, stable, opaque 256-bit subject and a distinct
    // random 256-bit one-time code, delivered privately to that person, never to their Web provisioner.
    private static Outcome issue(Connection c,Secrets secrets) throws SQLException {
        try(var st=c.prepareStatement("""
            SELECT a.actor FROM plat_web_admin a WHERE a.actor=? AND a.username=? AND a.revision=?
              AND a.identity_source='INDEPENDENT' AND a.enabled=1 AND a.must_rotate=0 AND a.retired_at IS NULL
              AND JSON_OVERLAPS(a.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','FINANCE_CHECKER',
                  'PARTNER_MAKER','PARTNER_CHECKER','BILLING_MAKER','BILLING_CHECKER'))
              AND (a.actor=9223372036854775807 OR EXISTS(SELECT 1 FROM plat_web_delegation d
                   WHERE d.subject=a.actor AND d.controller=9223372036854775807 AND d.action_code='CREATE'))
              AND EXISTS(SELECT 1 FROM plat_web_audit q WHERE q.actor=9223372036854775807
                   AND q.permission_code='OFFLINE-PROMOTE' AND q.operation='authorize-first-admin' AND q.outcome='OK')
            FOR UPDATE
            """)) {
            st.setLong(1,secrets.actor);
            st.setString(2,secrets.username);
            st.setLong(3,secrets.revision);
            try(var r=st.executeQuery()){if(!r.next())return Outcome.DENIED;}
        }
        String subject=GovernanceKeys.sha("CUSTODY_SUBJECT:v1:"+new String(secrets.subject));
        String proof=GovernanceKeys.sha("CUSTODY_CODE:v1:"+new String(secrets.password));
        byte[] commitment;
        try {
            commitment=java.security.MessageDigest.getInstance("SHA-256").digest(HexFormat.of().parseHex(proof));
        } catch(java.security.NoSuchAlgorithmException impossible) {throw new IllegalStateException(impossible);}
        boolean known;
        try(var st=c.prepareStatement("""
            SELECT actor,subject_digest=UNHEX(?) FROM plat_web_custody_subject
            WHERE actor=? OR subject_digest=UNHEX(?) FOR UPDATE
            """)) {
            st.setString(1,subject);
            st.setLong(2,secrets.actor);
            st.setString(3,subject);
            try(var r=st.executeQuery()) {
                known=r.next();
                if(known && (r.getLong(1)!=secrets.actor || !r.getBoolean(2) || r.next()))return Outcome.DENIED;
            }
        }
        if(!known)try(var st=c.prepareStatement("""
            INSERT INTO plat_web_custody_subject(actor,subject_digest) VALUES(?,UNHEX(?))
            """)) {
            st.setLong(1,secrets.actor);
            st.setString(2,subject);
            one(st.executeUpdate());
        }
        try(var st=c.prepareStatement("""
            INSERT INTO plat_web_custody_challenge(actor,issued_revision,commitment,issued_at,expires_at)
            VALUES(?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)+INTERVAL 15 MINUTE)
            """)) {
            st.setLong(1,secrets.actor);
            st.setLong(2,secrets.revision);
            st.setBytes(3,commitment);
            one(st.executeUpdate());
        }
        try(var st=c.prepareStatement("""
            INSERT INTO plat_web_audit(actor,permission_code,operation,resource_id,outcome,evidence_digest)
            VALUES(?,'OFFLINE-FINANCE','issue-custody-challenge',?,'OK',?)
            """)) {
            st.setLong(1,secrets.actor);
            st.setString(2,"revision:"+secrets.revision);
            st.setBytes(3,commitment);
            one(st.executeUpdate());
        }
        return Outcome.ISSUED;
    }

    private static boolean localMaintainer(Connection c,Target target,String dbUser) throws SQLException {
        try(var st=c.createStatement(); var result=st.executeQuery("SELECT DATABASE(), CURRENT_USER()")) {
            return result.next() && target.database.equals(result.getString(1))
                && Set.of(dbUser+"@localhost",dbUser+"@127.0.0.1").contains(result.getString(2));
        }
    }

    private static boolean schemaReady(Connection c,boolean promote) throws SQLException {
        var seen=new BitSet(CANDIDATE_VERSION+1);
        try(var st=c.createStatement(); var history=st.executeQuery("SELECT version,type,success FROM flyway_schema_history")) {
            while(history.next()) {
                if(!history.getBoolean(3)) return false;
                String version=history.getString(1);
                String type=history.getString(2);
                if("SCHEMA".equals(type) && version==null) continue;
                if(!"SQL".equals(type) || version==null || !version.matches("[0-9]{1,3}")) return false;
                int n=Integer.parseInt(version);
                if(n<1 || n>CANDIDATE_VERSION || seen.get(n)) return false;
                seen.set(n);
            }
        }
        return seen.cardinality()==CANDIDATE_VERSION
            || (!promote && seen.cardinality()==BOOTSTRAP_VERSION && seen.nextClearBit(1)==BOOTSTRAP_VERSION+1);
    }

    private static void one(int affected) throws SQLException {
        if(affected!=1) throw new SQLException("invalid bootstrap row count");
    }
}
