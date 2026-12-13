package cn.cangshuo.delta;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

@TestPropertySource(properties={"delta.jobs.enabled=false","delta.sms.enabled=false","delta.account-key=",
    "delta.sms.access.id=","delta.sms.access.secret="})
class SmsRetentionTest extends HttpSuite {
    @Autowired ApplicationContext context;
    @Autowired SmsRetention retention;
    @Autowired SmsReceipts receipts;

    private String delivery(String state,int minutes,boolean pending) {
        String id=key().replace("-","");
        db.update("""
            INSERT INTO auth_sms_delivery(issue_id,purpose,state,biz_id,issued_at,phone_cipher,next_check_at)
            VALUES(?,'LOGIN',?,?,TIMESTAMPADD(MINUTE,?,UTC_TIMESTAMP(3)),
                   IF(?,HEX(RANDOM_BYTES(32)),NULL),IF(?,UTC_TIMESTAMP(3)+INTERVAL 2 MINUTE,NULL))
            """,id,state,id,-minutes,pending,pending);
        return id;
    }

    @Test void registeredWithoutJobsKeysOrSenderAndDoesNotChangeLiveCodesOrTerminalHistory() throws Exception {
        assertTrue(db.isolated(false));
        assertFalse(context.getBean(AccountSecrets.class).configured());
        assertTrue(context.getBeansOfType(SmsGateway.class).isEmpty());
        assertTrue(context.getBeansOfType(SmsReceiptJob.class).isEmpty());
        assertTrue(context.getBeansOfType(ClubJobs.class).isEmpty());
        var scheduler=context.getBean("smsPrivacyScheduler",ThreadPoolTaskScheduler.class);
        assertNotSame(context.getBean("taskScheduler"),scheduler);
        assertNotSame(context.getBean("profilePrivacyScheduler"),scheduler);
        var callback=context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks().stream()
            .map(t->t.getTask().getRunnable()).filter(r->r.toString().equals(SmsRetention.class.getName()+".purge"))
            .findFirst().orElseThrow(()->new AssertionError("SMS privacy sweep not registered"));

        String waiting=delivery("SUBMITTING",31,true);
        String accepted=delivery("ACCEPTED",31,true);
        String unresolved=delivery("UNKNOWN",31,true);
        String active=delivery("ACCEPTED",1,true);
        String success=delivery("DELIVERED",6*24*60,false);
        String failed=delivery("FAILED",60,false);
        String old=delivery("DELIVERED",8*24*60,false);
        db.update("""
            INSERT INTO auth_sms_code(phone_hash,purpose,code_mac,attempts_left,expires_at,issue_id) VALUES
              (SHA2(?,256),'LOGIN',RANDOM_BYTES(32),5,UTC_TIMESTAMP(3)+INTERVAL 4 MINUTE,?),
              (SHA2(?,256),'RESET',RANDOM_BYTES(32),2,UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE,?)
            """,active,active,accepted,accepted);
        scheduler.submit(callback).get(10,TimeUnit.SECONDS);
        scheduler.submit(callback).get(10,TimeUnit.SECONDS);
        assertFalse(receipts.complete(waiting,key()));
        assertEquals(3,db.number("""
            SELECT COUNT(*) FROM auth_sms_delivery WHERE issue_id IN (?,?,?)
              AND state='EXPIRED' AND phone_cipher IS NULL AND next_check_at IS NULL
            """,waiting,accepted,unresolved));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM auth_sms_delivery WHERE issue_id=? AND state='ACCEPTED'
              AND phone_cipher IS NOT NULL AND next_check_at IS NOT NULL AND check_seq=0
            """,active));
        assertEquals(5,db.number("SELECT attempts_left FROM auth_sms_code WHERE issue_id=?",active));
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_sms_code WHERE issue_id=?",accepted));
        assertEquals(0,db.number("SELECT COUNT(*) FROM auth_sms_delivery WHERE issue_id=?",old));
        assertEquals("DELIVERED",db.one("SELECT state FROM auth_sms_delivery WHERE issue_id=?",success).get("state"));
        assertEquals("FAILED",db.one("SELECT state FROM auth_sms_delivery WHERE issue_id=?",failed).get("state"));
    }

    @Test @Transactional
    void eachPassIsBoundedAndTheNextPassFinishesTheBacklog() {
        assertTrue(db.isolated(true));
        String batch=key().replace("-","").substring(0,26);
        db.update("""
            INSERT INTO auth_sms_delivery(issue_id,purpose,state,issued_at,phone_cipher,next_check_at)
            WITH RECURSIVE series(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM series WHERE n<501)
            SELECT CONCAT(?,LPAD(n,6,'0')),'RESET','UNKNOWN',UTC_TIMESTAMP(3)-INTERVAL 1 HOUR,
                   HEX(RANDOM_BYTES(32)),UTC_TIMESTAMP(3) FROM series
            """,batch);
        String count="SELECT COUNT(phone_cipher) FROM auth_sms_delivery WHERE LEFT(issue_id,26)=?";
        retention.purge();
        assertEquals(1,db.number(count,batch));
        retention.purge();
        assertEquals(0,db.number(count,batch));
    }
}
