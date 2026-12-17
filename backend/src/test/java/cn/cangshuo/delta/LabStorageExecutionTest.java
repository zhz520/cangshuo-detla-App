package cn.cangshuo.delta;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import static org.junit.jupiter.api.Assertions.*;

class LabStorageExecutionTest extends HttpSuite {
    @Autowired PlatformTransactionManager transactions;

    private Path fixture(Path root,long id,String unique,int age) throws Exception {
        // Only the fixture writes into this separately allocated root; use valid PNG bytes.
        var image=new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_RGB);
        image.setRGB(0,0,unique.hashCode()&0xFFFFFF);
        var body=new java.io.ByteArrayOutputStream();
        assertTrue(javax.imageio.ImageIO.write(image,"png",body));
        byte[] bytes=body.toByteArray();
        var hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        var file=root.resolve(hash+".png");
        Files.write(file,bytes,StandardOpenOption.CREATE_NEW);
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,public_path,sha256,bytes_count,created_at)
            VALUES (1,?,105,'STORE','image/png',?,?,?,UTC_TIMESTAMP(3)-INTERVAL ? DAY)
            """,id,file.getFileName().toString(),hash,bytes.length,age);
        return file;
    }

    @Test void physicalSweepDeletesOnlyExpiredOrphanAndRollsBackOnSqlFailure(@TempDir Path temp) throws Exception {
        var clean=new LabMediaCleanup(db,transactions,temp);
        var root=clean.directory();
        long orphan=9911035801L,photo=9911035802L,duplicate=9911035803L,implicit=9911035804L;
        long fresh=9911035805L,held=9911035806L,bad=9911035807L;
        var a=fixture(root,orphan,"expired",91);
        var b=fixture(root,photo,"product-photo",91);
        var c=fixture(root,duplicate,"across-club-duplicates",91);
        var d=fixture(root,implicit,"implicit-hash",91);
        var e=fixture(root,fresh,"fresh",1);
        var f=fixture(root,held,"sql-hold",91);
        var g=fixture(root,bad,"invalid-bytes",91);
        Files.write(g,new byte[]{1},StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING);
        db.update("INSERT INTO product_photo(club_id,product_id,media_id) VALUES(1,111,?)",photo);
        var copy=Files.readAllBytes(c);
        db.update("""
            INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count)
            VALUES (2,?,107,'EVIDENCE','image/png',?,SHA2(?,256),?)
            """,duplicate,copy,copy,copy.length);
        db.update("UPDATE club_announcement SET highlights=JSON_ARRAY(?) WHERE club_id=1 AND announcement_id=11",
            d.getFileName().toString());

        // One transaction failure after quarantine must restore the exact original.
        db.update("""
            CREATE TRIGGER lab_forced_keep BEFORE DELETE ON media_file FOR EACH ROW
            BEGIN IF OLD.media_id=9911035806 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='lab hold'; END IF; END
            """);
        try {
            assertThrows(DataAccessException.class,()->clean.deleteExpired(held));
            assertTrue(Files.isRegularFile(f));
            assertEquals(f.getFileName().toString(),LabMediaCleanup.digest(f)+".png");
        } finally { db.update("DROP TRIGGER lab_forced_keep"); }

        // Two workers, one physical deletion and no metadata loss for the loser.
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var start=new CountDownLatch(1);
            var one=pool.submit(()->{ start.await(); return clean.deleteExpired(orphan); });
            var two=pool.submit(()->{ start.await(); return clean.deleteExpired(orphan); });
            start.countDown();
            assertEquals(Set.of(true,false),Set.of(one.get(15,TimeUnit.SECONDS),two.get(15,TimeUnit.SECONDS)));
        }
        assertFalse(Files.exists(a));
        assertEquals(0,db.number("SELECT COUNT(*) FROM media_file WHERE club_id=1 AND media_id=?",orphan));
        assertFalse(clean.deleteExpired(orphan));
        for(long id:List.of(photo,duplicate,implicit,fresh,bad)) assertFalse(clean.deleteExpired(id));
        for(Path file:List.of(b,c,d,e,f,g)) assertTrue(Files.isRegularFile(file));
        assertEquals(6,db.number("SELECT COUNT(*) FROM media_file WHERE club_id=1 AND media_id BETWEEN ? AND ?",photo,bad));
        assertEquals(1,db.number("SELECT COUNT(*) FROM product_photo WHERE club_id=1 AND media_id=?",photo));
        assertEquals(1,db.number("SELECT COUNT(*) FROM media_file WHERE club_id=2 AND media_id=?",duplicate));
        try(var contents=Files.list(root)) {
            assertFalse(contents.anyMatch(p->p.getFileName().toString().startsWith(".quarantine-")));
        }

        // A replaced directory at the same path cannot use the prior owner's capability.
        var moved=root.resolveSibling("fixture-original");
        Files.move(root,moved,StandardCopyOption.ATOMIC_MOVE);
        Files.createDirectory(root);
        try {
            assertThrows(java.io.UncheckedIOException.class,()->clean.deleteExpired(held));
            assertFalse(Files.exists(root.resolve(f.getFileName())));
            assertTrue(Files.isRegularFile(moved.resolve(f.getFileName())));
        } finally {
            Files.delete(root);
            Files.move(moved,root,StandardCopyOption.ATOMIC_MOVE);
        }
        System.out.println("LOCAL MEDIA expired file+row deleted once; shared, referenced and fresh retained; rollback restored");
    }


    @Test void noMediaForeignKeyDoesNotMakeSignedCustodyBytesDisposable(@TempDir Path temp) throws Exception {
        long asset=9911035808L;
        var clean=new LabMediaCleanup(db,transactions,temp);
        var file=fixture(clean.directory(),asset,"retained-custody-proof",91);
        // The real order relation is in another tenant. The media reference exists solely
        // as the exact evidence hash on two independently scoped custody grants.
        long order=post(login("4893512"),"/api/v1/orders",Map.of("skuId",2101,"quantity",1)).path("orderId").asLong();
        for(long person:List.of(105L,106L,107L))
            db.update("UPDATE usr_account SET id_card_hash=SHA2(?,256) WHERE user_id=?","isolated-custody-"+person,person);
        db.update("""
            INSERT INTO gov_operator(actor,subject_digest,person_digest)
            SELECT user_id,UNHEX(SHA2(CONCAT('isolated-ops-',user_id),256)),UNHEX(id_card_hash)
            FROM usr_account WHERE user_id IN (105,106)
            """);
        db.update("INSERT INTO plat_closure_operator(operator_user_id,subject_hash) SELECT actor,subject_digest FROM gov_operator");
        long request=Db.id();
        db.update("""
            INSERT INTO usr_delete_request(request_id,user_id,request_key,requested_at,review_after)
            VALUES (?,107,?,UTC_TIMESTAMP(3)-INTERVAL 16 DAY,UTC_TIMESTAMP(3)-INTERVAL 1 DAY)
            """,request,key());
        var approval=key();
        var custody=key();
        db.update("""
            INSERT INTO plat_closure_grant(token_hash,operator_user_id,request_id,fixture_user_id,operation,expires_at)
            VALUES (UNHEX(SHA2(?,256)),105,?,107,'APPROVE',UTC_TIMESTAMP(3)+INTERVAL 2 MINUTE),
                   (UNHEX(SHA2(?,256)),106,?,107,'CUSTODY',UTC_TIMESTAMP(3)+INTERVAL 2 MINUTE)
            """,approval,request,custody,request);
        var sha=LabMediaCleanup.digest(file);
        assertEquals(1,db.update("""
            INSERT INTO plat_tenant_claim_custody(approval_hash,custody_grant_hash,request_id,user_id,
                club_id,order_id,custodian_id,custody_digest,order_digest,approver_person,custodian_person)
            SELECT UNHEX(SHA2(?,256)),UNHEX(SHA2(?,256)),?,107,2,?,106,UNHEX(?),RANDOM_BYTES(32),a.person_digest,b.person_digest
            FROM gov_operator a JOIN gov_operator b ON a.actor=105 AND b.actor=106
            """,approval,custody,request,order,sha));
        assertFalse(clean.deleteExpired(asset));
        assertEquals(sha,LabMediaCleanup.digest(file));
        assertEquals(1,db.number("SELECT COUNT(*) FROM media_file WHERE club_id=1 AND media_id=?",asset));
    }

    @Test void nativeMysqlDumpPersistsAndRestoresAnotherOwnedSchema(@TempDir Path temp) throws Exception {
        assertTrue(db.isolated(false));
        assertEquals("8.4.4",db.one("SELECT @@version version").get("version"));
        var source=(String)db.one("SELECT DATABASE() catalog").get("catalog");
        assertTrue(ownedSchema(source));
        var target="delta_"+UUID.randomUUID().toString().replace("-","")+"_test";
        var local=URI.create(LocalMysql.URL.substring(5));
        assertEquals("127.0.0.1",local.getHost());
        assertEquals("/delta_test",local.getPath());
        assertTrue(local.getPort()>0);
        int port=local.getPort();
        int versionCount=Math.toIntExact(db.number("SELECT COUNT(*) FROM flyway_schema_history WHERE success=1"));
        assertTrue(versionCount>=35);
        db.update("CREATE PROCEDURE lab_backup_probe(IN n INT) SELECT n+41");
        try {
            var sourceDump=dump(temp,port,source,"before.sql");
            var sealed=LabMediaCleanup.digest(sourceDump);
            assertTrue(Files.size(sourceDump)>10000);
            var plain=Files.readString(sourceDump,StandardCharsets.UTF_8);
            assertFalse(hasRoutingCommand(plain));
            assertTrue(plain.contains("lab_backup_probe"));
            assertTrue(plain.contains("lc_owner_stop"));
            assertTrue(plain.contains("TRIGGER"));
            // No external dump is accepted. Occasional qualified view definitions belong to this schema.
            var restoreFile=temp.resolve("restore.sql");
            String restore=rename(plain,source,target);
            assertFalse(hasRoutingCommand(restore));
            Files.writeString(restoreFile,restore,StandardOpenOption.CREATE_NEW);
            assertEquals(sealed,LabMediaCleanup.digest(sourceDump));
            db.update("CREATE DATABASE "+target+" CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
            try {
                client(port,target,false,restoreFile,null);
                var targetUrl=LocalMysql.URL.replace("/delta_test?","/"+target+"?");
                assertEquals(0,Flyway.configure().dataSource(targetUrl,"root",LocalMysql.PASSWORD).load().info().pending().length);
                Flyway.configure().dataSource(targetUrl,"root",LocalMysql.PASSWORD).load().validate();
                try(var c=DriverManager.getConnection(targetUrl,"root",LocalMysql.PASSWORD);var st=c.createStatement()) {
                    for(String tbl:List.of("usr_account","club_tenant","media_file","flyway_schema_history")) {
                        try(var rows=st.executeQuery("SELECT COUNT(*) FROM "+tbl)) {
                            assertTrue(rows.next());
                            assertEquals(db.number("SELECT COUNT(*) FROM "+tbl),rows.getLong(1));
                        }
                    }
                    verifyRestoredOrderStop(c,target,targetUrl);
                    try(var rows=st.executeQuery("CALL lab_backup_probe(1)")) {
                        assertTrue(rows.next());
                        assertEquals(42,rows.getInt(1));
                    }
                }
                var check=dump(temp,port,target,"after.sql");
                var reference=rename(plain,source,"delta_normalized_test");
                var replay=rename(Files.readString(check,StandardCharsets.UTF_8),target,"delta_normalized_test");
                assertTrue(Arrays.equals(hash(reference),hash(replay)),"Normalized restored data or schema changed");
                System.out.println("LOCAL MYSQL native dump/readback: "+Files.size(sourceDump)+" bytes (SHA-256 "+
                    sealed+"), "+versionCount+" Flyway versions; distinct schema hashes match");
            } finally {
                db.update("DROP DATABASE "+target);
            }
        } finally {
            db.update("DROP PROCEDURE lab_backup_probe");
        }
    }

    private void verifyRestoredOrderStop(Connection root,String target,String targetUrl) throws Exception {
        try(var st=root.createStatement(); var proc=st.executeQuery("""
            SELECT DEFINER,SECURITY_TYPE,ROUTINE_DEFINITION FROM information_schema.routines
            WHERE ROUTINE_SCHEMA=DATABASE() AND ROUTINE_NAME='lc_owner_stop' AND ROUTINE_TYPE='PROCEDURE'
            """)) {
            assertTrue(proc.next());
            assertEquals("root@localhost",proc.getString("DEFINER"));
            assertEquals("DEFINER",proc.getString("SECURITY_TYPE"));
            assertTrue(proc.getString("ROUTINE_DEFINITION").contains("SYSDATE(3)"));
            assertFalse(proc.next());
        }
        assertEquals(0,db.number("""
            SELECT COUNT(*) FROM mysql.procs_priv WHERE Db=? AND User='delta_runoff_writer' AND Routine_name='lc_owner_stop'
            """,target));
        String password=OwnerOrderStopTest.grantFixtureWriter(root,target);
        try(var writer=DriverManager.getConnection(targetUrl,"delta_runoff_writer",password);var st=writer.createStatement()) {
            try(var grants=st.executeQuery("SHOW GRANTS")) {
                boolean exact=false;
                while(grants.next()) {
                    var grant=grants.getString(1);
                    assertTrue(grant.startsWith("GRANT USAGE ON *.* TO ")
                        || grant.replace("`","").matches("GRANT EXECUTE ON PROCEDURE delta_[a-f0-9]{32}_test[.]lc_owner_stop TO .*"));
                    if(grant.contains(target))exact=true;
                }
                assertTrue(exact);
            }
            assertThrows(SQLException.class,()->st.executeQuery("SELECT * FROM usr_account"));
            assertThrows(SQLException.class,()->st.executeUpdate("UPDATE club_tenant SET club_status='CLOSED' WHERE club_id=2"));
            st.execute("SET time_zone='+00:00'");
            writer.setAutoCommit(false);
            assertEquals("45000",assertThrows(SQLException.class,()->st.execute("CALL lc_owner_stop(2,1,FALSE,NULL)")).getSQLState());
            writer.rollback();
        }
    }

    /** Snapshot and restore a generated fixture into a distinct, already-created disposable schema. */
    static void replayOwnedSchema(Path temp,String source,String target) throws Exception {
        assertTrue(ownedSchema(source) && ownedSchema(target) && !source.equals(target));
        URI local=URI.create(LocalMysql.URL.substring(5));
        assertEquals("127.0.0.1",local.getHost());
        assertEquals("/delta_test",local.getPath());
        assertTrue(local.getPort()>0 && local.getPort()!=3306);
        var file=dump(temp,local.getPort(),source,"aggregate-before.sql");
        var digest=LabMediaCleanup.digest(file);
        var plain=Files.readString(file,StandardCharsets.UTF_8);
        assertFalse(hasRoutingCommand(plain));
        assertTrue(plain.contains("lc_owner_stop"));
        var normalized=rename(plain,source,target);
        assertFalse(hasRoutingCommand(normalized));
        var restore=Files.writeString(temp.resolve("aggregate-replay.sql"),normalized,StandardOpenOption.CREATE_NEW);
        client(local.getPort(),target,false,restore,null);
        assertEquals(digest,LabMediaCleanup.digest(file));
    }

    private static boolean ownedSchema(String s) { return s.matches("delta_[a-f0-9]{32}_test"); }

    private static boolean hasRoutingCommand(String dump) {
        return java.util.regex.Pattern.compile("(?im)^\\s*(?:USE\\s+|(?:CREATE|DROP)\\s+DATABASE\\s+)").matcher(dump).find();
    }
    private static String rename(String dump,String from,String into) {
        return dump.replace("\r\n","\n").replace("`"+from+"`.","`"+into+"`.");
    }
    private static byte[] hash(String value) throws Exception {
        return java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    }
    private static Path dump(Path parent,int port,String source,String name) throws Exception {
        Path staged=Files.createTempFile(parent,"dump-",".part");
        client(port,source,true,null,staged);
        assertTrue(Files.size(staged)>0);
        return Files.move(staged,parent.resolve(name),StandardCopyOption.ATOMIC_MOVE);
    }

    private static void client(int port,String schema,boolean dump,Path input,Path output) throws Exception {
        if(!ownedSchema(schema)) throw new IllegalArgumentException("Unowned local schema");
        var executable=LocalMysql.HOME.resolve(dump?"bin/mysqldump.exe":"bin/mysql.exe");
        var args=new ArrayList<>(List.of(executable.toString(),"--no-defaults","--no-login-paths","--protocol=TCP",
            "--host=127.0.0.1","--port="+port,"--ssl-mode=REQUIRED","--user=root",
            "--default-character-set=utf8mb4"));
        args.addAll(dump?List.of("--single-transaction","--skip-lock-tables","--skip-add-locks","--order-by-primary",
            "--skip-comments","--skip-dump-date","--hex-blob","--triggers","--events","--routines","--set-gtid-purged=OFF",
            "--column-statistics=0","--no-tablespaces"):List.of("--connect-timeout=5","--binary-mode=1","--local-infile=0"));
        args.add(schema);
        var command=new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD);
        if(dump) command.redirectOutput(output.toFile());
        else command.redirectInput(input.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        // Random, process-local test credential; never include it in arguments, SQL or reports.
        command.environment().put("MYSQL_PWD",LocalMysql.PASSWORD);
        var process=command.start();
        try {
            assertTrue(process.waitFor(90,TimeUnit.SECONDS),"Local MySQL client timed out");
            assertEquals(0,process.exitValue(),"Local MySQL client failed");
        } finally {
            if(process.isAlive()) process.destroyForcibly().waitFor();
        }
    }
}
