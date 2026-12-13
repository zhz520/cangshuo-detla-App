package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.WeChatBill.*;

/** Two signed manifests + exact files, scoped and loaded atomically; never a client upload. */
final class WeChatDayBook {
    enum Result { STORED, ALREADY_STORED, CONFLICT }
    private final Db db;
    private final WeChatV3 wire;
    private final Files files;
    private final WeChatBillCheck source;
    private final TransactionTemplate tx;

    WeChatDayBook(Db db,WeChatAppJournal.Profile profile,WeChatV3 wire,Files files,PlatformTransactionManager manager) {
        this.db=db; this.wire=wire; this.files=files;
        source=new WeChatBillCheck(db,profile,wire,files,manager);
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    Result ingest(LocalDate day) {
        check(!TransactionSynchronizationManager.isActualTransactionActive(),Problem.SNAPSHOT);
        var s=tx.execute(t->source.scope());
        var trade=fetch(wire,files,s,day,Kind.TRADE_ALL);
        var sharing=fetch(wire,files,s,day,Kind.SHARING);
        return tx.execute(t->{
            check(db.isolated(true),Problem.SNAPSHOT);
            db.one("SELECT club_id FROM club_tenant WHERE club_id=? FOR UPDATE",s.club());
            check(s.equals(source.scope()),Problem.SCOPE);
            var old=db.find("""
                SELECT LOWER(HEX(trade_file)) trade,LOWER(HEX(sharing_file)) sharing FROM wx_day_bill
                WHERE club_id=? AND config_version=? AND business_day=? FOR UPDATE
                """,s.club(),s.version(),day);
            if(old!=null) {
                if(trade.fileSha256().equals(old.get("trade")) && sharing.fileSha256().equals(old.get("sharing")))
                    return Result.ALREADY_STORED;
                if(db.find("""
                    SELECT 1 FROM wx_bill_conflict WHERE club_id=? AND config_version=? AND business_day=?
                    AND trade_file=UNHEX(?) AND sharing_file=UNHEX(?)
                    """,s.club(),s.version(),day,trade.fileSha256(),sharing.fileSha256())==null)
                    db.update("""
                        INSERT INTO wx_bill_conflict(club_id,config_version,business_day,trade_file,sharing_file)
                        VALUES(?,?,?,UNHEX(?),UNHEX(?))
                        """,s.club(),s.version(),day,trade.fileSha256(),sharing.fileSha256());
                return Result.CONFLICT;
            }
            db.update("""
                INSERT INTO wx_day_bill(club_id,config_version,business_day,receiver_ref,sp_mchid,app_id,
                  trade_count,sharing_count,trade_manifest,sharing_manifest,trade_file,sharing_file)
                VALUES(?,?,?,?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?))
                """,s.club(),s.version(),day,s.sub(),s.service(),s.app(),trade.entries().size(),sharing.entries().size(),
                trade.manifestSha256(),sharing.manifestSha256(),trade.fileSha256(),sharing.fileSha256());
            for(var bill:List.of(trade,sharing)) for(var e:bill.entries())
                db.update("""
                    INSERT INTO wx_day_bill_line(club_id,config_version,business_day,kind,action_no,provider_no,
                        transaction_id,attempt_no,detail_no,binding,amount_cents,fee_cents,face_cents,observed_at,eligible)
                    VALUES(?,?,?,?,?,?,?,?,?,UNHEX(?),?,?,?,?,?)
                    """,s.club(),s.version(),day,e.type().name(),e.actionNo(),e.providerNo(),e.transaction(),
                    e.merchantOrder(),e.detail(),e.binding(),e.amount(),e.fee(),e.face(),
                    LocalDateTime.ofEpochSecond(e.time(),0,ZoneOffset.UTC),e.eligible() && !e.discounted());
            return Result.STORED;
        });
    }
}
