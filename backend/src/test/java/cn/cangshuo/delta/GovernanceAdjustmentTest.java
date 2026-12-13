package cn.cangshuo.delta;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class GovernanceAdjustmentTest extends WeChatPaySuite {
    @DynamicPropertySource static void configLab(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    @Autowired PlatformTransactionManager tx;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;
    private final GovernanceFixture lab=new GovernanceFixture(this);

    @Test void independentCorrectionOfOneCentOriginalFaultNeverChangesChannelOrOldPosting() throws Exception {
        // Inject only at first recognition, before any row exists. Never edit or unlock history.
        db.update("""
            CREATE TRIGGER governance_one_cent_fixture BEFORE INSERT ON fin_posting FOR EACH ROW
            BEGIN
              IF NEW.club_id=2 AND NEW.leg='PAY' THEN
                SET NEW.delta_cents=NEW.delta_cents+SIGN(NEW.delta_cents);
                SET NEW.after_cents=NEW.before_cents+NEW.delta_cents;
              END IF;
            END
            """);
        var fixture=new WeChatDayFixture(this,tx,settlement);
        long order;
        try {order=fixture.complete();}
        finally {db.update("DROP TRIGGER governance_one_cent_fixture");}
        long action=db.number("SELECT action_id FROM fin_action WHERE club_id=2 AND order_id=? AND kind='PAY'",order);
        var historical=db.list("SELECT * FROM fin_posting WHERE club_id=2 AND action_id=? ORDER BY account_ref",action);
        assertEquals(2,historical.size());
        assertEquals(1991,Math.abs(Db.num(historical.getFirst(),"delta_cents")));
        assertEquals("FAIL",audit.inspect(2,fixture.day()).result());
        var first=lab.operator(); var last=lab.operator();
        lab.call(lab.grant(first,"PROPOSE",action,3,"PREVIEW"),40400);
        assertEquals("AUDIT_REQUIRED",lab.preview(first,"PROPOSE",action,2).at("/details/state").asText());
        audit.save(2,fixture.day());
        audit.save(2,fixture.day());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM gov_finance_case t JOIN gov_finance_alert a USING(club_id,business_day,check_no,alert_digest)
            WHERE t.club_id=2 AND t.business_day=? AND t.original_id=? AND t.finding='WRONG_CONTROL_AMOUNT'
              AND t.bill_cents=1990 AND t.business_cents=1990 AND t.posted_cents=1991 AND a.result='FAIL'
            """,fixture.day(),action));
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_adjustment"));
        var proposal=lab.preview(first,"PROPOSE",action,2);
        assertEquals(1990,proposal.at("/details/verifiedCents").asLong(),proposal.toString());
        assertEquals(1991,proposal.at("/details/postedCents").asLong());
        lab.call(lab.issue(last,"RESOLVE",action,2),40302);
        lab.call(lab.grant(first,"PROPOSE",action,2,proposal.path("snapshot").asText()),200);
        lab.call(lab.issue(first,"RESOLVE",action,2),40302);
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE adjusts_action_id=?",action));
        var resolve=lab.issue(last,"RESOLVE",action,2);
        try(var exec=Executors.newVirtualThreadPerTaskExecutor()){
            var a=exec.submit(()->lab.call(resolve,200));
            var b=exec.submit(()->lab.call(resolve,200));
            assertEquals(a.get(12,TimeUnit.SECONDS),b.get(12,TimeUnit.SECONDS));
        }
        assertEquals(historical,db.list("SELECT * FROM fin_posting WHERE club_id=2 AND action_id=? ORDER BY account_ref",action));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM gov_adjustment a JOIN fin_action f ON a.original_id=f.action_id
            JOIN fin_action r ON a.red_id=r.action_id JOIN fin_action b ON a.blue_id=b.action_id
            WHERE a.club_id=2 AND f.action_id=? AND f.amount_cents=1990 AND f.state='SUCCESS'
              AND r.amount_cents=1991 AND b.amount_cents=1990 AND r.kind='ADJUST_RED' AND b.kind='ADJUST_BLUE'
              AND r.parent_no=f.biz_no AND b.parent_no=f.biz_no
            """,action));
        assertEquals(4,db.number("""
            SELECT COUNT(*) FROM fin_action f JOIN fin_posting p USING(club_id,action_id)
            WHERE f.adjusts_action_id=? AND f.channel='INTERNAL' AND p.leg='PAY'
            """,action));
        assertEquals("PASS",audit.inspect(2,fixture.day()).result());
        audit.save(2,fixture.day());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM gov_finance_case t JOIN gov_adjustment a USING(club_id,original_id)
            JOIN gov_decision d USING(club_id,decision_id)
            WHERE t.club_id=2 AND t.original_id=? AND t.evidence_digest=d.evidence_digest
            """,action));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM gov_finance_case WHERE original_id=?",action));
        assertThrows(DataAccessException.class,()->db.update("UPDATE gov_finance_alert SET anomalies=0 WHERE club_id=2"));
        var closed=lab.preview(last,"RESOLVE",action,2);
        assertEquals("ALREADY_ADJUSTED",closed.at("/details/state").asText());
        // The old first-level review cannot authorize a new snapshot.
        lab.call(lab.grant(last,"RESOLVE",action,2,closed.path("snapshot").asText()),40302);
        assertEquals(2,db.number("SELECT COUNT(*) FROM fin_action WHERE adjusts_action_id=?",action));
        assertThrows(DataAccessException.class,()->db.update("UPDATE fin_posting SET posted_at=UTC_TIMESTAMP(3) WHERE action_id=?",action));
        assertThrows(DataAccessException.class,()->db.update("UPDATE fin_action SET state='CLOSED' WHERE adjusts_action_id=?",action));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM gov_adjustment WHERE original_id=?",action));
    }
}

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
class GovernanceBillControlTest extends WeChatPaySuite {
    @DynamicPropertySource static void configLab(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    @Autowired PlatformTransactionManager tx;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;

    @Test void noFileIsNotZeroAndSignedOneCentConflictHasNoAutomaticPosting() throws Exception {
        var fixture=new WeChatDayFixture(this,tx,settlement);
        var day=FinanceReports.yesterday();
        audit.save(2,day);
        audit.save(2,day);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM gov_finance_alert WHERE club_id=2 AND business_day=? AND check_no=1
              AND result='NOT_VERIFIABLE'
            """,day));
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_finance_case"));
        long order=fixture.complete(true);
        long action=db.number("SELECT action_id FROM fin_action WHERE club_id=2 AND order_id=? AND kind='COMMISSION_RETURN'",order);
        audit.save(2,fixture.day());
        audit.save(2,fixture.day());
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM gov_finance_case WHERE club_id=2 AND business_day=? AND original_id=?
              AND finding='CHANNEL_CONFLICT' AND bill_cents=59 AND business_cents=60 AND posted_cents=60
            """,fixture.day(),action));
        var lab=new GovernanceFixture(this);
        var op=lab.operator();
        assertEquals("CHANNEL_CONFLICT",lab.preview(op,"PROPOSE",action,2).at("/details/state").asText());
        lab.call(lab.issue(op,"PROPOSE",action,2),40906);
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_decision WHERE club_id=2"));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE adjusts_action_id IS NOT NULL"));
        assertEquals("FAIL",audit.inspect(2,fixture.day()).result());
    }
}
