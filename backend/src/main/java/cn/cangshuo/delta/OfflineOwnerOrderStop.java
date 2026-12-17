package cn.cangshuo.delta;

import com.fasterxml.jackson.core.*;
import java.io.*;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;

/** Isolated validation command. Never starts Web or targets a deployment schema. */
final class OfflineOwnerOrderStop {
    static final String COMMAND="offline-pause-merchant-new-orders";
    private static final String DB_USER="delta_runoff_writer";
    private static final Set<String> IDENTITIES=Set.of(DB_USER+"@localhost",DB_USER+"@127.0.0.1");
    private static final JsonFactory JSON=JsonFactory.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION).build();

    enum Outcome {
        PAUSED(0), ALREADY_PAUSED(0), INVALID(2), DENIED(3), ABORTED(4), VERIFY_STATE(5);
        final int code;
        Outcome(int code){this.code=code;}
    }
    private OfflineOwnerOrderStop() {}

    private record Target(String database,int port,long club,long ticket) {
        static Target parse(String[] args) {
            if(args.length!=6 || !COMMAND.equals(args[0]) || !"test".equals(args[1])
                || !args[2].matches("(?:delta|cangshuo_club)_[a-z0-9_]{1,40}_test"))throw new IllegalArgumentException();
            long port=id(args[3]),club=id(args[4]),ticket=id(args[5]);
            if(port>65535 || port==3306 || club<=1)throw new IllegalArgumentException();
            return new Target(args[2],(int)port,club,ticket);
        }
        private static long id(String value) {
            if(!value.matches("[1-9][0-9]{0,18}"))throw new IllegalArgumentException();
            return Long.parseLong(value);
        }
        String url() {
            return "jdbc:mysql://127.0.0.1:"+port+"/"+database+"?sslMode=REQUIRED"
                +"&allowPublicKeyRetrieval=false&connectTimeout=4000&socketTimeout=15000"
                +"&connectionTimeZone=UTC&useServerPrepStmts=true&profileSQL=false&autoReconnect=false&allowMultiQueries=false";
        }
    }
    private static final class Input implements AutoCloseable {
        char[] dbPassword,accountKey;
        @Override public void close() {
            if(dbPassword!=null)Arrays.fill(dbPassword,'\0');
            if(accountKey!=null)Arrays.fill(accountKey,'\0');
        }
    }
    private static Input input(InputStream in) throws IOException {
        byte[] bytes=in.readNBytes(4097);
        var values=new Input();
        boolean accepted=false;
        try {
            if(bytes.length==0 || bytes.length>4096 || bytes[0]!='{')throw new IllegalArgumentException();
            try(var parser=JSON.createParser(new InputStreamReader(new ByteArrayInputStream(bytes),
                    StandardCharsets.UTF_8.newDecoder()))) {
                if(parser.nextToken()!=JsonToken.START_OBJECT)throw new IllegalArgumentException();
                JsonToken token;
                while((token=parser.nextToken())==JsonToken.FIELD_NAME) {
                    String name=parser.currentName();
                    if(parser.nextToken()!=JsonToken.VALUE_STRING)throw new IllegalArgumentException();
                    if("writerPassword".equals(name))values.dbPassword=copy(parser);
                    else if("accountKey".equals(name))values.accountKey=copy(parser);
                    else throw new IllegalArgumentException();
                }
                if(token!=JsonToken.END_OBJECT || parser.nextToken()!=null)throw new IllegalArgumentException();
            }
            if(values.dbPassword==null || values.dbPassword.length<24 || values.dbPassword.length>128
                || values.accountKey==null || !java.util.regex.Pattern.compile("[a-fA-F0-9]{64}")
                    .matcher(CharBuffer.wrap(values.accountKey)).matches())throw new IllegalArgumentException();
            accepted=true;
            return values;
        } finally {
            Arrays.fill(bytes,(byte)0);
            if(!accepted)values.close();
        }
    }
    private static char[] copy(JsonParser parser) throws IOException {
        char[] text=parser.getTextCharacters();
        return Arrays.copyOfRange(text,parser.getTextOffset(),parser.getTextOffset()+parser.getTextLength());
    }

    static int run(String[] args,InputStream stdin,PrintStream stdout) {
        Outcome outcome;
        try {
            Target target=Target.parse(args);
            try(var input=input(stdin)) { outcome=apply(target,input); }
        } catch(IOException|IllegalArgumentException invalid) { outcome=Outcome.INVALID; }
        catch(RuntimeException failed) { outcome=Outcome.ABORTED; }
        stdout.println("OWNER_ORDER_STOP "+outcome.name());
        return outcome.code;
    }
    private static boolean expectedContext(Connection connection,Target target) throws SQLException {
        try(var st=connection.createStatement(); var rows=st.executeQuery("SELECT CURRENT_USER(),SESSION_USER(),DATABASE(),@@port")) {
            return rows.next() && IDENTITIES.contains(rows.getString(1)) && IDENTITIES.contains(rows.getString(2))
                && target.database().equals(rows.getString(3)) && target.port()==rows.getInt(4);
        }
    }
    private static boolean trustworthyWallClock(Connection connection) throws SQLException {
        try(var session=connection.createStatement()) {
            session.execute("SET time_zone='+00:00'");
            // Refuse a server configured with the legacy option that aliases SYSDATE to NOW.
            session.execute("SET timestamp=1");
            try(var rows=session.executeQuery("SELECT SYSDATE(3)>'2000-01-01' AND UTC_TIMESTAMP(3)<'2000-01-01'")) {
                return rows.next() && rows.getBoolean(1);
            } finally { session.execute("SET timestamp=DEFAULT"); }
        }
    }
    private static Outcome apply(Target target,Input input) {
        boolean commitAttempted=false;
        try(var connection=DriverManager.getConnection(target.url(),DB_USER,new String(input.dbPassword))) {
            if(!expectedContext(connection,target))return Outcome.DENIED;
            if(!trustworthyWallClock(connection))return Outcome.DENIED;
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            byte[] proof=null;
            try {
                try(var read=call(connection,target,false,null); var rows=read.executeQuery()) {
                    if(!rows.next())return Outcome.DENIED;
                    String result=rows.getString("result");
                    if("ALREADY_PAUSED".equals(result))return Outcome.ALREADY_PAUSED;
                    if(!"VERIFY".equals(result))return Outcome.DENIED;
                    var secrets=new AccountSecrets(new String(input.accountKey));
                    proof=MerchantOwnerRunoff.receiptMac(secrets,target.club(),target.ticket(),
                        rows.getLong("owner_user_id"),rows.getLong("staff_id"),rows.getLong("session_id"),
                        rows.getLong("lifecycle_revision"),"ACCEPT",rows.getString("revision_digest"),rows.getString("key_digest"));
                    if(rows.next())return Outcome.DENIED;
                }
                try(var write=call(connection,target,true,proof); var rows=write.executeQuery()) {
                    if(!rows.next() || !"PAUSED".equals(rows.getString("result")) || rows.next())return Outcome.DENIED;
                }
                commitAttempted=true;
                connection.commit();
                return Outcome.PAUSED;
            } finally {
                if(proof!=null)Arrays.fill(proof,(byte)0);
                if(!commitAttempted)connection.rollback();
            }
        } catch(SQLException failed) {
            if(commitAttempted)return Outcome.VERIFY_STATE;
            return "45000".equals(failed.getSQLState()) || failed.getErrorCode()==1045 || failed.getErrorCode()==1370
                ?Outcome.DENIED:Outcome.ABORTED;
        }
    }
    private static PreparedStatement call(Connection connection,Target target,boolean write,byte[] proof) throws SQLException {
        var st=connection.prepareStatement("CALL lc_owner_stop(?,?,?,?)");
        st.setLong(1,target.club());st.setLong(2,target.ticket());st.setBoolean(3,write);
        if(proof==null)st.setNull(4,Types.VARBINARY);else st.setBytes(4,proof);
        return st;
    }
}
