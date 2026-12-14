package cn.cangshuo.delta;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.util.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

/** Explicit local exercise, not a scheduled task or a production media-directory mutator. */
final class LabMediaCleanup {
    private static final LinkOption NO_LINKS=LinkOption.NOFOLLOW_LINKS;
    private final Path directory;
    private final Object rootKey;
    private final String marker=UUID.randomUUID().toString();
    private final Db db;
    private final TransactionTemplate tx;

    LabMediaCleanup(Db db,PlatformTransactionManager manager,Path isolatedParent) throws IOException {
        this.db=db;
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        guard(false);
        // No configured paths, no traversal of any live media directory.
        var parent=Path.of(System.getProperty("java.io.tmpdir")).toRealPath();
        var ownedParent=isolatedParent.toAbsolutePath().normalize();
        if(!ownedParent.startsWith(parent) || !ownedParent.toRealPath().equals(ownedParent))
            throw new IOException("An isolated nonlinked temporary parent is required");
        directory=Files.createTempDirectory(ownedParent,"delta-isolated-media-");
        Files.writeString(directory.resolve(".owner"),marker,StandardOpenOption.CREATE_NEW);
        rootKey=attrs(directory).fileKey();
        checkRoot();
    }

    Path directory() { return directory; }

    private void guard(boolean inTransaction) {
        if(!db.isolated(inTransaction) || db.find("""
            SELECT 1 FROM plat_system_config WHERE config_key='local_seed_v1' AND config_value='1'
              AND DATABASE() REGEXP '^delta_[0-9a-f]{32}_test$' AND @@global.bind_address='127.0.0.1'
            """)==null) throw new IllegalStateException("An isolated seeded MySQL test schema is required");
    }

    // The app's file-backed layout is restricted by V008 to official-demo STORE assets.
    // BLOB-backed/EVIDENCE rows are not candidates, including private invoice and payout files.
    private Map<String,Object> candidate(long id) {
        return db.find("""
            SELECT m.public_path,m.sha256,m.bytes_count FROM media_file m JOIN club_tenant t USING(club_id)
            WHERE m.club_id=1 AND m.media_id=? AND t.license_type='TEST' AND t.is_official_demo=1
              AND m.scope='STORE' AND m.content IS NULL AND m.withdrawal_id IS NULL
              AND m.mime_type IN ('image/png','image/jpeg') AND m.bytes_count BETWEEN 1 AND 5242880
              AND m.created_at<UTC_TIMESTAMP(3)-INTERVAL 90 DAY
              AND BINARY m.public_path=BINARY CONCAT(m.sha256,IF(m.mime_type='image/png','.png','.jpg'))
            FOR UPDATE
            """,id);
    }

    private boolean referenced(long id,String digest,String name) {
        if(db.find("""
            SELECT 1 FROM media_file WHERE (club_id<>1 OR media_id<>?) AND
                (BINARY public_path=BINARY ? OR BINARY sha256=BINARY ? OR
                 (sha256 IS NULL AND SHA2(content,256)=?)) LIMIT 1
            """,id,name,digest,digest)!=null) return true;
        // Check every current schema FK, including ones added after this cleanup code.
        // Fail closed for a shape other than the app's composite (club_id,media_id) key.
        for(var fk:db.list("""
            SELECT TABLE_NAME tab,CONSTRAINT_NAME fk,
              MAX(IF(REFERENCED_COLUMN_NAME='club_id',COLUMN_NAME,NULL)) club_col,
              MAX(IF(REFERENCED_COLUMN_NAME='media_id',COLUMN_NAME,NULL)) id_col,
              COUNT(*) cols
            FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE
            WHERE TABLE_SCHEMA=DATABASE() AND REFERENCED_TABLE_SCHEMA=DATABASE()
                AND REFERENCED_TABLE_NAME='media_file'
            GROUP BY TABLE_NAME,CONSTRAINT_NAME
            """)) {
            if(Db.num(fk,"cols")!=2 || fk.get("club_col")==null || fk.get("id_col")==null) return true;
            if(db.find("SELECT 1 FROM "+identifier(fk.get("tab"))+" WHERE "+identifier(fk.get("club_col"))+
                "=1 AND "+identifier(fk.get("id_col"))+"=? LIMIT 1",id)!=null) return true;
        }
        // Legacy opaque links have no authoritative negative match. Keep the whole shop
        // when one is present. Exact finance proof hashes can also be retained globally.
        if(db.find("""
            SELECT 1 WHERE
                EXISTS(SELECT 1 FROM club_tenant WHERE club_id=1 AND OCTET_LENGTH(license_image_private_key)>0)
             OR EXISTS(SELECT 1 FROM cs_boss_lock_record WHERE club_id=1 AND OCTET_LENGTH(evidence_image_key)>0)
             OR EXISTS(SELECT 1 FROM fin_player_withdraw WHERE club_id=1 AND OCTET_LENGTH(manual_voucher_private_key)>0)
             OR EXISTS(SELECT 1 FROM fin_promoter_commission_ledger WHERE club_id=1
                        AND OCTET_LENGTH(invoice_or_voucher_private_key)>0)
             OR EXISTS(SELECT 1 FROM pay_config_version WHERE club_id=1 AND BINARY evidence_ref<>BINARY 'local-test')
             OR EXISTS(SELECT 1 FROM fin_action WHERE club_id=1 AND OCTET_LENGTH(evidence_ref)>0)
             OR EXISTS(SELECT 1 FROM gov_proof WHERE evidence_digest=UNHEX(?))
             OR EXISTS(SELECT 1 FROM gov_decision WHERE evidence_digest=UNHEX(?))
             OR EXISTS(SELECT 1 FROM promo_decision WHERE UNHEX(?) IN (evidence_digest,proof_digest,snapshot_digest))
             OR EXISTS(SELECT 1 FROM plat_fixture_claim_custody WHERE UNHEX(?) IN (custody_digest,order_digest))
             OR EXISTS(SELECT 1 FROM plat_tenant_claim_custody WHERE UNHEX(?) IN (custody_digest,order_digest))
            """,digest,digest,digest,digest,digest)!=null) return true;
        // Text/JSON are only vetoes. Inspect all tenants because they can contain legacy URLs.
        return db.find("""
            WITH refs AS (
                SELECT CONVERT(CONCAT_WS(' ',title,summary,body,highlight,highlights,cta,author) USING utf8mb4)
                         COLLATE utf8mb4_bin AS reftext FROM club_announcement
                UNION ALL SELECT CONCAT_WS(' ',club_name,notice_text) FROM club_tenant
                UNION ALL SELECT CONCAT_WS(' ',title,description) FROM product
                UNION ALL SELECT title FROM club_banner
                UNION ALL SELECT CONCAT_WS(' ',product_snapshot_json,service_fields) FROM trd_order
                UNION ALL SELECT service_fields FROM demo_order
                UNION ALL SELECT CONCAT_WS(' ',body,tags,photos) FROM player_review
                UNION ALL SELECT CONCAT_WS(' ',body,tags,photos) FROM demo_review
                UNION ALL SELECT album FROM demo_talent
                UNION ALL SELECT CONCAT_WS(' ',target_id,previous_value,new_value,reason) FROM merchant_audit
                UNION ALL SELECT detail FROM order_progress
                UNION ALL SELECT detail FROM demo_event
                UNION ALL SELECT reason FROM order_complaint
                UNION ALL SELECT reason FROM demo_complaint
                UNION ALL SELECT reason_detail FROM trd_order_refund
                UNION ALL SELECT body FROM chat_message
                UNION ALL SELECT result_json FROM api_idempotency
            )
            SELECT 1 FROM refs WHERE INSTR(reftext,CAST(? AS CHAR))>0 OR INSTR(LOWER(reftext),?)>0 LIMIT 1
            """,id,digest)!=null;
    }

    private static String identifier(Object name) {
        if(!(name instanceof String n) || !n.matches("[A-Za-z0-9_]+")) throw new IllegalStateException("Invalid schema");
        return "`"+n+"`";
    }

    /** Quarantine while the SQL row/reference ranges are locked; purge only after commit. */
    boolean deleteExpired(long id) {
        if(TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Independent transaction required");
        var parked=directory.resolve(".quarantine-"+UUID.randomUUID());
        boolean deleted=Boolean.TRUE.equals(tx.execute(ignored->{
            guard(true);
            var row=candidate(id);
            if(row==null) return false;
            var name=(String)row.get("public_path");
            if(!name.matches("[0-9a-f]{64}\\.(png|jpg)")) return false;
            var digest=(String)row.get("sha256");
            if(referenced(id,digest,name)) return false;
            var file=directory.resolve(name);
            try {
                checkRoot();
                if(!Files.exists(file,NO_LINKS)) return false;
                var before=attrs(file);
                if(!before.isRegularFile() || before.isSymbolicLink() || before.isOther() ||
                    !file.toRealPath().equals(file) || before.size()!=Db.num(row,"bytes_count") ||
                    !Objects.equals(digest,digest(file))) return false;
                Files.move(file,parked,StandardCopyOption.ATOMIC_MOVE);
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCompletion(int status) {
                        try {
                            checkRoot();
                            if(!sameFile(before,attrs(parked))) throw new IOException("Quarantined object changed");
                            if(status==STATUS_COMMITTED) Files.delete(parked);
                            if(status==STATUS_ROLLED_BACK) {
                                if(Files.exists(file,NO_LINKS)) throw new IOException("Cannot overwrite replacement object");
                                Files.move(parked,file,StandardCopyOption.ATOMIC_MOVE);
                            }
                        } catch(IOException e) { throw new java.io.UncheckedIOException(e); }
                    }
                });
                if(!sameFile(before,attrs(parked)) || !digest.equals(digest(parked)))
                    throw new IOException("Candidate changed during quarantine");
                if(db.update("""
                    DELETE FROM media_file WHERE club_id=1 AND media_id=? AND BINARY public_path=BINARY ?
                      AND BINARY sha256=BINARY ? AND content IS NULL AND bytes_count=?
                    """,id,name,digest,Db.num(row,"bytes_count"))!=1)
                    throw new IllegalStateException("Media row changed during quarantine");
                return true;
            } catch(IOException e) { throw new java.io.UncheckedIOException(e); }
        }));
        if(deleted && Files.exists(parked,NO_LINKS)) throw new IllegalStateException("Media remains in quarantine");
        return deleted;
    }

    private void checkRoot() throws IOException {
        var state=attrs(directory);
        if(!state.isDirectory() || state.isSymbolicLink() || state.isOther() ||
            !directory.toRealPath().equals(directory) || !Objects.equals(rootKey,state.fileKey()))
            throw new IOException("Isolated media root changed");
        var owner=directory.resolve(".owner");
        var ownership=attrs(owner);
        if(!ownership.isRegularFile() || ownership.isSymbolicLink() || ownership.isOther() ||
            ownership.size()!=marker.length() || !owner.toRealPath().equals(owner))
            throw new IOException("Invalid isolated media ownership marker");
        try(var in=Files.newInputStream(owner,NO_LINKS)) {
            if(!marker.equals(new String(in.readNBytes(marker.length()+1),java.nio.charset.StandardCharsets.US_ASCII)))
                throw new IOException("Wrong isolated media owner");
        }
    }

    private static BasicFileAttributes attrs(Path p) throws IOException {
        return Files.readAttributes(p,BasicFileAttributes.class,NO_LINKS);
    }
    private static boolean sameFile(BasicFileAttributes a,BasicFileAttributes b) {
        return b.isRegularFile() && !b.isSymbolicLink() && !b.isOther() && a.size()==b.size() &&
            a.lastModifiedTime().equals(b.lastModifiedTime()) && Objects.equals(a.fileKey(),b.fileKey());
    }
    static String digest(Path p) throws IOException {
        try(var in=Files.newInputStream(p,NO_LINKS)) {
            var hash=MessageDigest.getInstance("SHA-256");
            byte[] block=new byte[8192];
            for(int n;(n=in.read(block))!=-1;) hash.update(block,0,n);
            return HexFormat.of().formatHex(hash.digest());
        } catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
