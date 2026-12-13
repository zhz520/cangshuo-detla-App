package cn.cangshuo.delta;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class WeChatSettlementTest extends WeChatPaySuite {
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;

    @Test void verifiedDayRequiresAllThreeSourcesAndIndependentOriginalLegs() {
        var f=new WeChatDayFixture(this,manager,settlement);
        long order=f.complete();
        var day=f.day();
        var report=audit.inspect(2,day);
        System.out.println("Isolated partner "+day+" "+report.checks());
        assertEquals(9,report.checks().size());
        assertEquals("PASS",report.result(),report.checks().toString());
        assertEquals(9,report.checks().stream().filter(c->"PASS".equals(c.result())).count());
        audit.save(2,day);
        assertEquals(9,db.number("SELECT COUNT(*) FROM club_finance_check WHERE club_id=2 AND business_day=? AND result='PASS'",day));
        assertEquals("NOT_VERIFIABLE",audit.inspect(2,day.minusDays(1)).checks().getFirst().result());
        assertNotEquals("PASS",audit.inspect(3,day).result());
        assertEquals(WeChatDayBook.Result.ALREADY_STORED,f.ingest(false));
        assertEquals(5,db.number("SELECT COUNT(*) FROM wx_day_bill_line WHERE club_id=2 AND business_day=?",day));
        assertEquals(10,db.number("SELECT COUNT(*) FROM fin_posting WHERE club_id=2"));
        assertEquals(0,db.number("SELECT SUM(delta_cents) FROM fin_posting WHERE club_id=2"));
        assertEquals(-59,db.number("SELECT SUM(delta_cents) FROM fin_posting WHERE club_id=2 AND account_ref=?",
            "WX_COMMISSION:"+WeChatPartnerFixture.SUB));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM wx_settlement_proof WHERE club_id=2"));
        assertThrows(DataAccessException.class,()->db.update("UPDATE wx_day_bill_line SET amount_cents=1 WHERE club_id=2"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM fin_posting WHERE club_id=2"));
        assertThrows(DataAccessException.class,()->db.update("""
            UPDATE fin_action SET parent_no='OTHER' WHERE club_id=2 AND order_id=? AND kind='COMMISSION_RETURN'
            """,order));
        assertEquals("PASS",audit.inspect(2,day).result());
        // A second, correctly signed file with a one-cent conflict cannot replace or clear the first.
        assertEquals(WeChatDayBook.Result.CONFLICT,f.ingest(true));
        assertEquals("FAIL",audit.inspect(2,day).result());
        assertEquals(WeChatDayBook.Result.ALREADY_STORED,f.ingest(false));
        assertEquals("FAIL",audit.inspect(2,day).result());
    }
}

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class WeChatDayMismatchTest extends WeChatPaySuite {
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;

    @Test void correctlySignedFirstStatementWithOneCentDriftCannotPass() {
        var f=new WeChatDayFixture(this,manager,settlement);
        f.complete(true);
        var check=audit.inspect(2,f.day()).checks().getFirst();
        assertEquals("FAIL",check.result());
        assertTrue(check.anomalies()>0);
        assertEquals(0,db.number("SELECT COUNT(*) FROM wx_bill_conflict"));
        assertEquals(59,db.number("SELECT amount_cents FROM wx_day_bill_line WHERE kind='COMMISSION_RETURN'"));
        assertEquals(60,db.number("SELECT amount_cents FROM wx_settlement_proof WHERE kind='COMMISSION_RETURN'"));
    }
}

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class WeChatStaleResultTest extends WeChatPaySuite {
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;

    @Test void lateSignedSuccessSurvivesLeaseAndContradictoryCloseDoesNotReleaseQuota() {
        new WeChatDayFixture(this,manager,settlement).stale();
    }
}

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class WeChatLateBillTest extends WeChatPaySuite {
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;

    @Test void disputedOtherDayCannotBeHiddenByPreviouslyVerifiedReport() {
        var f=new WeChatDayFixture(this,manager,settlement);
        f.complete();
        assertEquals("PASS",audit.inspect(2,f.day()).result());
        var late=partner.result.deepCopy()
            .put("success_time",java.time.Instant.ofEpochSecond(paymentSeconds-3*86400).toString());
        assertEquals(204,deliver(event(late)));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_pay_group WHERE club_id=2 AND state='REVIEW'"));
        assertEquals("FAIL",audit.inspect(2,f.day()).checks().getFirst().result());
        assertEquals(10,db.number("SELECT COUNT(*) FROM fin_posting WHERE club_id=2"));
    }
}

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class WeChatHoldTeamTest extends WeChatPaySuite {
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;

    @Test void acceptedWorkersKeepTheirOwnShareAcrossAttributedThenUnassignedRefunds() {
        new WeChatDayFixture(this,manager,settlement).team();
    }
}

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class WeChatSignedPostTest extends WeChatPaySuite {
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;

    @Test void signedPostSuccessCannotBeDiscardedByContradictoryClosedQuery() {
        new WeChatDayFixture(this,manager,settlement).stale(true);
    }
}

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class WeChatRefundExpiryTest extends WeChatPaySuite {
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;

    @Test void originalYearBoundsFirstPostButNeverBlocksAnExistingQuery() {
        new WeChatDayFixture(this,manager,settlement).cutoff();
    }
}

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class WeChatArchiveTest extends WeChatPaySuite {
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;

    @Test void departedBuyerCanOnlyRequestReviewThroughTheOriginalArchive() {
        new WeChatDayFixture(this,manager,settlement).archive();
    }
}
