package cn.cangshuo.delta;

import java.security.Signature;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.TestPropertySource;
import static org.junit.jupiter.api.Assertions.*;

@TestPropertySource(properties={"delta.jobs.enabled=false","delta.profile-review.enabled=false","delta.profile-review-public-key="})
class BoosterCardPrivacyTest extends HttpSuite {
    @Autowired ApplicationContext context;
    @Autowired BoosterCardChecks checks;

    static void cleanup(ApplicationContext context) throws Exception {
        assertTrue(context.getBeansOfType(ClubJobs.class).isEmpty());
        assertTrue(context.getBeansOfType(BoosterCardQueue.class).isEmpty());
        assertTrue(context.getBeansOfType(BoosterCardScanner.class).isEmpty());
        var bean=context.getBean(BoosterCardExpiry.class);
        var scheduler=context.getBean("profilePrivacyScheduler",ThreadPoolTaskScheduler.class);
        assertNotSame(context.getBean("taskScheduler"),scheduler);
        var registrar=context.getBean(ScheduledAnnotationBeanPostProcessor.class);
        var task=registrar.getScheduledTasks().stream().map(entry->entry.getTask().getRunnable())
            .filter(it->it.toString().equals(bean.getClass().getName()+".purge"))
            .findFirst().orElseThrow(()->new AssertionError("missing profile expiry callback"));
        scheduler.submit(task).get(10,TimeUnit.SECONDS);
    }

    @org.springframework.scheduling.annotation.EnableScheduling
    static class EnableReviewSchedules {}

    @Test void enabledWorkerHasAnIndependentExecutorAndStillRequiresARealScanner() throws Exception {
        // A scheduling-only context. No business jobs, network clients or additional database.
        try(var jobs=new AnnotationConfigApplicationContext()) {
            jobs.getEnvironment().getPropertySources().addFirst(new MapPropertySource("review-test",
                Map.of("delta.jobs.enabled","true","delta.profile-review.enabled","true")));
            jobs.registerBean(Db.class,()->db);
            jobs.registerBean(BoosterCardChecks.class,()->checks);
            jobs.registerBean(PlatformTransactionManager.class,()->context.getBean(PlatformTransactionManager.class));
            jobs.register(EnableReviewSchedules.class,BoosterCardQueue.class,BoosterCardExpiry.class);
            jobs.refresh();
            assertNotNull(jobs.getBean(BoosterCardQueue.class));
            assertTrue(jobs.getBeansOfType(ClubJobs.class).isEmpty());
            var privacy=jobs.getBean("profilePrivacyScheduler",ThreadPoolTaskScheduler.class);
            var scan=jobs.getBean("profileScanScheduler",ThreadPoolTaskScheduler.class);
            assertNotSame(privacy,scan);
            var registrar=jobs.getBean(ScheduledAnnotationBeanPostProcessor.class);
            var tasks=registrar.getScheduledTasks().stream().map(t->t.getTask().getRunnable().toString()).toList();
            assertTrue(tasks.contains(BoosterCardQueue.class.getName()+".sweep"));
            assertTrue(tasks.contains(BoosterCardExpiry.class.getName()+".purge"));
            var entered=new CountDownLatch(1);
            var release=new CountDownLatch(1);
            try {
                scan.submit(()->{
                    entered.countDown();
                    try { release.await(10,TimeUnit.SECONDS); }
                    catch(InterruptedException ex) {Thread.currentThread().interrupt();}
                });
                assertTrue(entered.await(5,TimeUnit.SECONDS));
                privacy.submit(jobs.getBean(BoosterCardExpiry.class)::purge).get(5,TimeUnit.SECONDS);
            } finally { release.countDown(); }
            String key=Base64.getEncoder().encodeToString(BoosterCardTest.generate().getPublic().getEncoded());
            jobs.getEnvironment().setActiveProfiles("prod");
            var missing=new BoosterCardChecks(db,jobs.getEnvironment(),key,true,jobs.getBeanProvider(BoosterCardScanner.class));
            assertFalse(missing.accepts());
            assertFalse(missing.configured());
        }
    }

    @Test void purgeWithoutJobsKeyScannerIntakeOrActorAccess() throws Exception {
        assertFalse(checks.accepts());
        assertFalse(checks.configured());
        var bytes=new ClassPathResource("seeds/intro.wav").getContentAsByteArray();
        byte[] digest=BoosterCardChecks.digest("待审","","",bytes);
        db.update("""
            INSERT INTO player_card_revision(club_id,player_profile_id,user_id,revision_no,stage_name,specialty,bio,
                voice_bytes,voice_sec,content_digest,created_at,expires_at)
            VALUES(2,210,104,1,'待审','','',?,4,?,UTC_TIMESTAMP(3)-INTERVAL 2 DAY,UTC_TIMESTAMP(3)-INTERVAL 1 DAY),
                  (2,220,106,1,'待审','','',?,4,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)+INTERVAL 1 DAY)
            """,bytes,digest,bytes,digest);
        // A receipt from a previously trusted test-only signer. The scanner and
        // key have been removed; neither may be required to erase expired audio.
        long issued=db.number("SELECT UNIX_TIMESTAMP()-90000");
        var fields=Map.<String,Object>of("club_id",3L,"player_profile_id",310L,"user_id",108L,
            "revision_no",1L,"content_digest",digest);
        var signer=Signature.getInstance("Ed25519");
        signer.initSign(BoosterCardTest.generate().getPrivate());
        signer.update(BoosterCardChecks.signedFields(fields,true,issued));
        byte[] receipt=signer.sign();
        db.update("""
            INSERT INTO player_card_revision(club_id,player_profile_id,user_id,revision_no,stage_name,specialty,bio,
                voice_bytes,voice_sec,content_digest,created_at,expires_at,state,scan_signature,scan_issued)
            VALUES(3,310,108,1,'待审','','',?,4,?,UTC_TIMESTAMP(3)-INTERVAL 2 DAY,UTC_TIMESTAMP(3)-INTERVAL 1 DAY,
                'WAIT_OWNER',?,?)
            """,bytes,digest,receipt,issued);
        db.update("UPDATE club_player_profile SET audit_status='FROZEN' WHERE club_id=2 AND player_profile_id=210");
        cleanup(context);
        cleanup(context);
        assertEquals(2,db.number("""
            SELECT COUNT(*) FROM player_card_revision WHERE state='EXPIRED' AND voice_bytes IS NULL AND decided_at IS NOT NULL
            """));
        assertArrayEquals(receipt,(byte[])db.one("""
            SELECT scan_signature FROM player_card_revision WHERE club_id=3 AND player_profile_id=310 AND revision_no=1
            """).get("scan_signature"));
        assertArrayEquals(bytes,(byte[])db.one("""
            SELECT voice_bytes FROM player_card_revision WHERE club_id=2 AND player_profile_id=220 AND state='WAIT_SCAN'
            """).get("voice_bytes"));
    }
}
