package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@Import(WeChatDayFixture.Observation.class)
@TestPropertySource(properties="delta.governance.enabled=false")
class PlatformMoneyCapabilityTest extends WeChatPaySuite {
    @Autowired ApplicationContext context;
    @Autowired PlatformTransactionManager tx;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;
    private final PlatformAdminFixture users=new PlatformAdminFixture(this);
    private final FinanceWeb api=new FinanceWeb(this);
    private static final String PATH="/finance/tickets/2";

    private static Map<String,Object> report(PlatformAdminFixture.Account actor,long original) {
        return Map.of("terms",Map.of("originalId",Long.toString(original),"reason","核对原始记录"),"currentPassword",actor.password());
    }
    private static Map<String,Object> vote(PlatformAdminFixture.Account actor,boolean approve) {
        return Map.of("terms",Map.of("approve",approve,"reason","核对来源记录"),"currentPassword",actor.password());
    }
    private static JsonNode ticket(JsonNode page,String ticket) {
        for(var row:page.required("items"))if(ticket.equals(row.required("ticketId").asText()))return row;
        throw new AssertionError("Recorded ticket not found");
    }

    @Test void missingRuntimeExecutorDoesNotDowngradeKnownCorrectionAndAllowsNonpostingInquiry() throws Exception {
        assertTrue(db.isolated(false));
        assertTrue(context.getBeansOfType(GovernanceExceptions.class).isEmpty());
        var root=users.first();
        var unauthorized=users.delegate(root,"OPERATIONS_READER");
        api.get(null,PATH,40100);
        api.get(unauthorized.token(),PATH,40302);
        api.get(root.token(),"/finance/tickets/1",40400);
        assertEquals("UNAVAILABLE",api.get(root.token(),PATH,200).required("correctionExecutor").asText());

        db.update("""
            CREATE TRIGGER capability_control_fixture BEFORE INSERT ON fin_posting FOR EACH ROW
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
        finally {db.update("DROP TRIGGER capability_control_fixture");}
        long correction=db.number("SELECT action_id FROM fin_action WHERE club_id=2 AND order_id=? AND kind='PAY'",order);
        long inquiry=db.number("SELECT action_id FROM fin_action WHERE club_id=2 AND order_id=? AND kind='SPLIT_AND_UNFREEZE'",order);
        String entries="SELECT * FROM fin_posting WHERE club_id=2 ORDER BY account_ref,seq";
        var history=db.list(entries);
        var report=audit.inspect(2,fixture.day());
        assertEquals("FAIL",report.result());
        // Replay previously captured signed synthetic findings directly in the disposable fixture.
        // This is not a bean/adapter available to the Web service.
        new TransactionTemplate(tx).executeWithoutResult(status->new GovernanceExceptions(db).capture(2,fixture.day(),report));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM gov_finance_case WHERE club_id=2 AND original_id=? AND finding='WRONG_CONTROL_AMOUNT'
            """,correction));
        var investigator=users.delegate(root,"BILLING_MAKER");
        var investigationChecker=users.delegate(root,"FINANCE_CHECKER");
        var raised=api.post(investigator.token(),PATH,report(investigator,inquiry),key(),200);
        assertEquals("INVESTIGATE",raised.required("state").asText());
        String inquiryId=raised.required("ticketId").asText();
        String review=PATH+"/"+inquiryId+"/review";
        api.post(investigationChecker.token(),review,vote(investigationChecker,true),key(),40906);
        var rejected=api.post(investigationChecker.token(),review,vote(investigationChecker,false),key(),200);
        assertEquals("REJECTED",rejected.required("state").asText());
        assertEquals("INVESTIGATE",ticket(api.get(root.token(),PATH,200),inquiryId).required("finding").asText());

        var maker=users.accredit(users.delegate(root,"FINANCE_MAKER"));
        var checker=users.accredit(users.delegate(root,"FINANCE_CHECKER"));
        var buyerWitness=users.accredit(users.delegate(root,"BILLING_CHECKER"));
        long buyerId=db.number("SELECT customer_user_id FROM trd_order WHERE club_id=2 AND order_id=?",order);
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=?",GovernanceKeys.sha(key()),buyerId);
        FinanceRecusalFixture.approve(db,buyerId,users,buyerWitness);
        String recusal="SELECT COUNT(*) FROM pcf_correction_recusal WHERE club_id=2 AND action_id=? AND actor=? AND revision=?";
        assertEquals(1,db.number(recusal,correction,maker.actor(),maker.revision()));
        assertEquals(1,db.number(recusal,correction,checker.actor(),checker.revision()));
        api.post(maker.token(),PATH,report(maker,correction),key(),50300);
        assertEquals(0,db.number("SELECT COUNT(*) FROM pcf_ticket WHERE club_id=2 AND original_id=?",correction));

        long recorded=Db.id();
        assertEquals(1,db.update("""
            INSERT INTO pcf_ticket(ticket_id,club_id,original_id,maker,maker_revision,reason,finding,evidence_digest)
            SELECT ?,club_id,original_id,?,?,'已有隔离凭证',finding,evidence_digest
            FROM gov_finance_case WHERE club_id=2 AND original_id=? AND finding='WRONG_CONTROL_AMOUNT'
            """,recorded,maker.actor(),maker.revision(),correction));
        var list=api.get(checker.token(),PATH,200);
        assertEquals("UNAVAILABLE",list.required("correctionExecutor").asText());
        var pending=ticket(list,Long.toString(recorded));
        assertEquals("PENDING",pending.required("state").asText());
        assertEquals("WRONG_CONTROL_AMOUNT",pending.required("finding").asText());
        assertEquals("1991",pending.required("postedCents").textValue());
        assertEquals("1990",pending.required("billCents").textValue());
        for(String field:List.of("evidenceDigest","actorRevision","receiverRef","credential"))assertFalse(pending.has(field));
        api.post(checker.token(),PATH+"/"+recorded+"/review",vote(checker,true),key(),50300);
        assertEquals(0,db.number("SELECT COUNT(*) FROM pcf_verdict WHERE ticket_id=?",recorded));
        assertEquals(0,db.number("SELECT COUNT(*) FROM pcf_adjustment"));
        assertEquals(history,db.list(entries));
    }
}
