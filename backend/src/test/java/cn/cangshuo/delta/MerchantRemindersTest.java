package cn.cangshuo.delta;

import java.util.*;
import java.util.concurrent.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import static org.junit.jupiter.api.Assertions.*;

@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class MerchantRemindersTest extends HttpSuite {
    private static final String M="/merchant-api/v1/",R=M+"reminders/",A="/api/v1/";
    @Autowired MerchantReminders jobs;
    @Autowired BoosterWallet wallet;

    private String only(User who,String lane,String type) {
        JsonNode inbox=get(who,R+lane);
        assertEquals(1,inbox.size());
        var r=inbox.get(0);
        assertEquals(3,r.size());
        assertEquals(type,r.get("category").asText());
        assertTrue(r.get("noticeKey").asText().matches("[0-9a-f]{32}"));
        assertTrue(r.has("createdAt"));
        return r.get("noticeKey").asText();
    }

    @Test void lockNoticeOnlyToItsOnDutyOwnerAndReadNeverReleasesTheLock() {
        var cs=login("3902785").merchant(2);
        var other=login("5371692").merchant(2);
        long lock=post(cs,M+"cs-locks",Map.of("bossShortId","5371692")).get("lockId").asLong();
        jobs.locks(2);
        assertTrue(get(cs,R+"cs").isEmpty());
        db.update("UPDATE cs_boss_lock_record SET locked_at=UTC_TIMESTAMP(3)-INTERVAL 275 MINUTE WHERE club_id=2 AND lock_id=?",lock);
        call(cs,"PUT",M+"staff/me/duty-status",Map.of("status","OFF_DUTY"),key(),200);
        jobs.locks(2);
        assertEquals(0,db.number("SELECT COUNT(*) FROM merchant_reminder WHERE club_id=2"));
        call(cs,"PUT",M+"staff/me/duty-status",Map.of("status","ON_DUTY"),key(),200);
        jobs.locks(3);
        jobs.locks(2);
        jobs.locks(2);
        String notice=only(cs,"cs","LOCK"),path=R+"cs/"+notice+"/read";
        assertTrue(get(other,R+"cs").isEmpty());
        call(other,"POST",path,null,key(),40400);
        call(cs.merchant(3),"POST",path,null,key(),40302);
        call(cs,"POST",R+"dispatch/"+notice+"/read",null,key(),40400);
        call(cs.at(2),"GET",R+"cs",null,null,40001);
        db.update("UPDATE cs_boss_lock_record SET matched_order_count=1 WHERE club_id=2 AND lock_id=?",lock);
        assertTrue(get(cs,R+"cs").isEmpty());
        call(cs,"POST",path,null,key(),40400);
        db.update("UPDATE cs_boss_lock_record SET matched_order_count=0 WHERE club_id=2 AND lock_id=?",lock);
        String retry=key();
        assertTrue(call(cs,"POST",path,null,retry,200).get("read").asBoolean());
        assertTrue(call(cs,"POST",path,null,retry,200).get("read").asBoolean());
        jobs.locks(2);
        assertTrue(get(cs,R+"cs").isEmpty());
        assertEquals(1,db.number("SELECT COUNT(*) FROM merchant_reminder WHERE club_id=2 AND read_at IS NOT NULL"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM cs_boss_lock_record WHERE club_id=2 AND lock_id=? AND lock_status='ACTIVE'",lock));
        call(cs,"PUT",M+"staff/me/duty-status",Map.of("status","OFF_DUTY"),key(),200);
        call(cs,"POST",path,null,retry,40302);
        ageRead(notice);
        assertEquals(0,jobs.purgeRead(2));
        db.update("UPDATE cs_boss_lock_record SET locked_at=UTC_TIMESTAMP(3)-INTERVAL 301 MINUTE WHERE club_id=2 AND lock_id=?",lock);
        assertEquals(1,jobs.purgeRead(2));
        assertEquals(1,db.number("SELECT COUNT(*) FROM cs_boss_lock_record WHERE club_id=2 AND lock_id=? AND lock_status='ACTIVE'",lock));
    }

    @Test void teamClockDoesNotBackdateOrNotifyASecondTimeOnConcurrentScans() throws Exception {
        User buyer=login("4893512"),pro=login("2598374").booster(2);
        User dispatch=login("3902785").merchant(2),cs=login("5371692").merchant(2);
        long order=post(buyer,A+"orders",Map.of("skuId",2103,"quantity",1)).get("orderId").asLong();
        String attempt=post(buyer,A+"pay/prepay",Map.of("orderId",order)).get("paymentAttemptId").asText();
        post(buyer,A+"local/pay/"+attempt+"/confirm",Map.of("state","PAID_CONFIRMED","amountCents",3990));
        db.update("UPDATE trd_order SET required_player_count=2 WHERE club_id=2 AND order_id=?",order);
        call(pro,"PUT",A+"player/duty-status",Map.of("status","ON_DUTY"),key(),200);
        post(pro,A+"player/hall/orders/"+order+"/grab",null);
        assertEquals(1,db.number("SELECT COUNT(*) FROM merchant_team_observation WHERE club_id=2 AND order_id=?",order));
        // Model a pre-migration FORMING row in this disposable test schema.
        db.update("DELETE FROM merchant_team_observation WHERE club_id=2 AND order_id=?",order);
        jobs.teams(2);
        assertTrue(get(dispatch,R+"dispatch").isEmpty());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM merchant_team_observation WHERE club_id=2 AND order_id=?
              AND observed_at>UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE
            """,order));
        db.update("UPDATE merchant_team_observation SET observed_at=UTC_TIMESTAMP(3)-INTERVAL 11 MINUTE WHERE club_id=2 AND order_id=?",order);
        var start=new CyclicBarrier(2);
        Callable<Boolean> scan=()->{start.await(5,TimeUnit.SECONDS);jobs.teams(2);return true;};
        try(var pool=Executors.newFixedThreadPool(2)) {
            for(var f:pool.invokeAll(List.of(scan,scan),15,TimeUnit.SECONDS))assertTrue(f.get());
        }
        String first=only(dispatch,"dispatch","TEAM");
        assertEquals(first,only(dispatch,"cs","TEAM"));
        assertNotEquals(first,only(cs,"cs","TEAM"));
        call(cs,"GET",R+"dispatch",null,null,40302);
        assertEquals(2,db.number("SELECT COUNT(*) FROM merchant_reminder WHERE club_id=2"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM player_team WHERE club_id=2 AND order_id=? AND status='FORMING'",order));
        post(dispatch,R+"dispatch/"+first+"/read",null);
        ageRead(first);
        assertEquals(0,jobs.purgeRead(2));
        jobs.teams(2);
        assertTrue(get(dispatch,R+"dispatch").isEmpty());
        db.update("UPDATE player_team SET status='ACTIVE' WHERE club_id=2 AND order_id=?",order);
        assertTrue(get(dispatch,R+"dispatch").isEmpty());
        db.update("UPDATE player_team SET status='FORMING' WHERE club_id=2 AND order_id=?",order);
        jobs.teams(2);
        assertTrue(get(cs,R+"cs").isEmpty());
        assertEquals(1,jobs.purgeRead(2));
        assertEquals(1,db.number("SELECT COUNT(*) FROM merchant_reminder WHERE club_id=2 AND read_at IS NULL"));
        call(dispatch,"POST",R+"dispatch/"+first+"/read",null,key(),40400);
        db.update("UPDATE merchant_team_observation SET observed_at=UTC_TIMESTAMP(3)-INTERVAL 11 MINUTE WHERE club_id=2 AND order_id=?",order);
        jobs.teams(2);
        assertNotEquals(first,only(dispatch,"dispatch","TEAM"));
    }

    private void ageRead(String notice) {
        assertEquals(1,db.update("""
            UPDATE merchant_reminder SET created_at=UTC_TIMESTAMP(3)-INTERVAL 100 DAY,
                read_at=UTC_TIMESTAMP(3)-INTERVAL 95 DAY
            WHERE club_id=2 AND notice_key=UNHEX(?) AND read_at IS NOT NULL
            """,notice));
    }

    @Test void retentionIsTenantBoundAndExcludesUnreadOrRecentlyReadItems() {
        assertEquals(254,db.update("""
            INSERT INTO merchant_reminder(club_id,staff_id,recipient_user_id,event_type,source_id,event_cycle,
                notice_key,created_at,read_at)
            WITH RECURSIVE series(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM series WHERE n<253)
            SELECT 2,201,102,'WITHDRAWAL',0,TIMESTAMPDIFF(HOUR,'2000-01-01',UTC_TIMESTAMP(3))-2400-n,
                UNHEX(LPAD(HEX(n+1),32,'0')),
                IF(n=253,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)-INTERVAL 100 DAY),
                CASE WHEN n=251 THEN NULL WHEN n>=252 THEN UTC_TIMESTAMP(3) ELSE UTC_TIMESTAMP(3)-INTERVAL 95 DAY END
            FROM series
            """));
        assertEquals(0,jobs.purgeRead(3));
        assertEquals(250,jobs.purgeRead(2));
        assertEquals(1,jobs.purgeRead(2));
        assertEquals(0,jobs.purgeRead(2));
        assertEquals(3,db.number("SELECT COUNT(*) FROM merchant_reminder WHERE club_id=2"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM merchant_reminder WHERE club_id=2 AND read_at IS NULL"));
        assertEquals(2,db.number("SELECT COUNT(*) FROM merchant_reminder WHERE club_id=2 AND read_at>=UTC_TIMESTAMP(3)-INTERVAL 1 DAY"));
    }

    @Test void hourlyQueueIsRoleScopedAndSelfExcludedAndNeverApprovesMoney() {
        var finance=login("3902785").merchant(2);
        var applicant=login("5371692").booster(2);
        db.update("UPDATE usr_account SET real_name_cipher=?,verified_wechat_cipher=? WHERE user_id=104",
            wallet.seal("identity:104","测试实名"),wallet.seal("wechat:104","fixture104"));
        call(applicant,"PUT",A+"player/payee",Map.of("name","测试实名","account","fixture104"),key(),200);
        db.update("UPDATE club_player_profile SET withdrawable_cents=1000,deposit_required_cents=0 WHERE club_id=2 AND player_profile_id=210");
        long wid=post(applicant,A+"player/withdraws",Map.of("amountCents",200,"method","MANUAL")).get("withdrawId").asLong();
        db.update("UPDATE club_role SET permissions_json=JSON_ARRAY('withdraw.approve') WHERE club_id=2");
        jobs.withdrawals(2);
        jobs.withdrawals(2);
        String notice=only(finance,"finance","WITHDRAWAL");
        assertTrue(get(applicant.merchant(2),R+"finance").isEmpty());
        call(finance,"GET",R+"cs",null,null,40302);
        db.update("UPDATE club_role SET permissions_json=JSON_ARRAY('staff.read') WHERE club_id=2");
        call(finance,"POST",R+"finance/"+notice+"/read",null,key(),40302);
        db.update("UPDATE club_role SET permissions_json=JSON_ARRAY('withdraw.approve') WHERE club_id=2");
        post(finance,R+"finance/"+notice+"/read",null);
        jobs.withdrawals(2);
        assertTrue(get(finance,R+"finance").isEmpty());
        assertEquals(1,db.number("SELECT COUNT(*) FROM merchant_reminder WHERE club_id=2 AND recipient_user_id=102"));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM fin_player_withdraw WHERE club_id=2 AND withdraw_id=?
                AND withdraw_status='PENDING_AUDIT' AND manual_claim_staff_id IS NULL AND audit_manager_staff_id IS NULL
            """,wid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=2 AND kind='WITHDRAW'"));
    }
}
