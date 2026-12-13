package cn.cangshuo.delta;

import java.security.GeneralSecurityException;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class SmsReceipts {
    private final Db db;
    private final AccountSecrets secrets;
    private final TransactionTemplate tx;

    SmsReceipts(Db db,AccountSecrets secrets,PlatformTransactionManager manager) {
        this.db=db; this.secrets=secrets; tx=new TransactionTemplate(manager);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void reserve(String id,String phone,String purpose) {
        db.update("""
            INSERT INTO auth_sms_delivery(issue_id,purpose,phone_cipher,state,next_check_at)
            VALUES(?,?,?,'SUBMITTING',UTC_TIMESTAMP(3)+INTERVAL 30 SECOND)
            """,id,purpose,secrets.encrypt("sms-phone:"+id,phone));
    }

    @Transactional
    public boolean complete(String id,String biz) {
        boolean accepted=biz!=null && !biz.isBlank();
        String state=accepted?"ACCEPTED":biz==null?"UNKNOWN":"FAILED";
        int changed=db.update("""
            UPDATE auth_sms_delivery SET state=?,biz_id=?,phone_cipher=IF(?,NULL,phone_cipher),
                next_check_at=IF(?,NULL,UTC_TIMESTAMP(3)+INTERVAL 15 SECOND)
            WHERE issue_id=? AND state='SUBMITTING' AND check_seq=0
            """,state,accepted?biz:null,"FAILED".equals(state),"FAILED".equals(state),id);
        if(changed==0) return false;
        if(!accepted) {
            db.update("DELETE FROM auth_sms_code WHERE issue_id=?",id);
            return false;
        }
        return db.update("""
            UPDATE auth_sms_code SET attempts_left=5
            WHERE issue_id=? AND attempts_left=0 AND expires_at>UTC_TIMESTAMP(3)
            """,id)==1;
    }

    // 只查回执，不重发、不恢复失效验证码。查询无需接收无法独立验签的公网回调。
    void reconcile(SmsGateway gateway) {
        db.update("""
            UPDATE auth_sms_delivery SET state='EXPIRED',phone_cipher=NULL,next_check_at=NULL
            WHERE next_check_at IS NOT NULL AND issued_at<=UTC_TIMESTAMP(3)-INTERVAL 30 MINUTE LIMIT 500
            """);
        db.update("DELETE FROM auth_sms_delivery WHERE issued_at<UTC_TIMESTAMP(3)-INTERVAL 7 DAY LIMIT 500");
        db.update("DELETE FROM auth_sms_code WHERE expires_at<=UTC_TIMESTAMP(3) LIMIT 500");
        if(gateway==null) return;
        for(var row:db.list("""
            SELECT issue_id,purpose,biz_id,phone_cipher,check_seq,
                DATE_FORMAT(issued_at+INTERVAL 8 HOUR,'%Y%m%d') sent_day,
                DATE_FORMAT(UTC_TIMESTAMP(3)+INTERVAL 8 HOUR,'%Y%m%d') today
            FROM auth_sms_delivery WHERE next_check_at<=UTC_TIMESTAMP(3)
            AND issued_at>UTC_TIMESTAMP(3)-INTERVAL 30 MINUTE ORDER BY next_check_at LIMIT 32
            """)) {
            try { check(gateway,row); }
            catch(GeneralSecurityException | RuntimeException ignored) {
                // 不记录请求参数、手机号、回执原文或异常详情。
                org.slf4j.LoggerFactory.getLogger(SmsReceipts.class).warn("SMS receipt unavailable; query deferred");
            }
        }
    }

    private void check(SmsGateway gateway,Map<String,Object> row) throws GeneralSecurityException {
        String id=(String)row.get("issue_id");
        long seq=Db.num(row,"check_seq");
        if(db.update("""
            UPDATE auth_sms_delivery SET check_seq=check_seq+1,
                next_check_at=TIMESTAMPADD(SECOND,LEAST(300,30*(check_seq+1)),UTC_TIMESTAMP(3))
            WHERE issue_id=? AND check_seq=? AND next_check_at<=UTC_TIMESTAMP(3)
              AND issued_at>UTC_TIMESTAMP(3)-INTERVAL 30 MINUTE
            """,id,seq)!=1) return;
        String phone=secrets.decrypt("sms-phone:"+id,(String)row.get("phone_cipher"));
        String purpose=(String)row.get("purpose"),biz=(String)row.get("biz_id");
        String day=(String)row.get("sent_day"),today=(String)row.get("today");
        var status=gateway.query(id,phone,purpose,biz,day);
        if(status==SmsGateway.Result.WAITING && !day.equals(today))
            status=gateway.query(id,phone,purpose,biz,today);
        if(status==SmsGateway.Result.WAITING) return;
        var result=status;
        tx.executeWithoutResult(ignored->{
            int updated=db.update("""
                UPDATE auth_sms_delivery SET state=?,phone_cipher=NULL,next_check_at=NULL
                WHERE issue_id=? AND check_seq=? AND next_check_at IS NOT NULL
                """,result.name(),id,seq+1);
            if(updated==1 && result==SmsGateway.Result.FAILED)
                db.update("DELETE FROM auth_sms_code WHERE issue_id=?",id);
        });
    }
}

@Component
@Profile("prod & !local & !test")
@ConditionalOnProperty(name="delta.jobs.enabled",havingValue="true")
class SmsReceiptJob {
    private final SmsReceipts receipts;
    private final ObjectProvider<SmsGateway> gateways;
    SmsReceiptJob(SmsReceipts receipts,ObjectProvider<SmsGateway> gateways) {
        this.receipts=receipts; this.gateways=gateways;
    }
    private final java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean();

    @Scheduled(fixedDelay=15000)
    void poll() {
        if(!busy.compareAndSet(false,true)) return;
        Thread.startVirtualThread(()->{
            try { receipts.reconcile(gateways.getIfAvailable()); }
            catch(RuntimeException ignored) {
                org.slf4j.LoggerFactory.getLogger(SmsReceiptJob.class).error("SMS receipt sweep failed");
            } finally { busy.set(false); }
        });
    }
}
