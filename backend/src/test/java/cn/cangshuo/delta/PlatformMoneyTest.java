package cn.cangshuo.delta;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.context.annotation.Import(WeChatDayFixture.Observation.class)
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class PlatformMoneyTest extends WeChatPaySuite {
    @DynamicPropertySource static void configLab(DynamicPropertyRegistry r){GovernanceFixture.configure(r);}
    @Autowired PlatformTransactionManager tx;
    @Autowired Settlement settlement;
    @Autowired FinanceAudit audit;
    private final PlatformAdminFixture users=new PlatformAdminFixture(this);
    private final FinanceWeb api=new FinanceWeb(this);

    @Test void exactOneCentCorrectionWithNoLegacyOperatorAndNoExternalSignature() throws Exception {
        assertTrue(db.isolated(false));
        db.update("""
            CREATE TRIGGER web_finance_control_fixture BEFORE INSERT ON fin_posting FOR EACH ROW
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
        finally {db.update("DROP TRIGGER web_finance_control_fixture");}
        long action=db.number("SELECT action_id FROM fin_action WHERE club_id=2 AND order_id=? AND kind='PAY'",order);
        String historical="SELECT * FROM fin_posting WHERE club_id=2 AND action_id=? ORDER BY account_ref";
        var old=db.list(historical,action);
        assertEquals("FAIL",audit.inspect(2,fixture.day()).result());
        audit.save(2,fixture.day());
        var root=users.first();
        var maker=users.accredit(users.delegate(root,"FINANCE_MAKER"));
        var checker=users.accredit(users.delegate(root,"FINANCE_CHECKER"));
        var unbound=users.delegate(root,"BILLING_MAKER");
        var buyerReviewer=users.accredit(users.delegate(root,"BILLING_CHECKER"));
        long buyerId=db.number("SELECT customer_user_id FROM trd_order WHERE club_id=2 AND order_id=?",order);
        String path="/finance/tickets/2";
        var terms=Map.of("originalId",Long.toString(action),"reason","控制分录与渠道凭证差一分");
        var body=Map.of("terms",terms,"currentPassword",maker.password());
        String idem=key();
        var unopened=api.get(checker.token(),"/exceptions?clubId=2",200).at("/cases/items/0");
        assertEquals(Long.toString(action),unopened.required("actionId").asText());
        assertEquals("0",unopened.required("proposed").asText());
        api.post(unbound.token(),path,Map.of("terms",terms,"currentPassword",unbound.password()),key(),40302);
        api.post(maker.token(),"/finance/tickets/3",body,key(),40400);
        api.post(maker.token(),path,body,key(),40302); // no trusted mapping for the original buyer
        assertEquals(0,db.number("SELECT COUNT(*) FROM pcf_ticket WHERE original_id=?",action));
        // The strict sandbox here does not call a real identity provider. Supply a
        // synthetic verified original buyer, not an independent reviewer alias.
        db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=?",
            GovernanceKeys.sha(key()),buyerId);
        FinanceRecusalFixture.approve(db,buyerId,users,buyerReviewer);
        String eligibility="SELECT COUNT(*) FROM pcf_correction_recusal WHERE club_id=2 AND action_id=? AND actor=? AND revision=?";
        assertEquals(0,db.number(eligibility,action,buyerReviewer.actor(),buyerReviewer.revision()));
        assertEquals(1,db.number(eligibility,action,checker.actor(),checker.revision()));
        var ticket=api.post(maker.token(),path,body,idem,200);
        assertEquals("PENDING",ticket.get("state").asText());
        assertEquals(ticket,api.post(maker.token(),path,body,idem,200));
        var listed=api.get(checker.token(),path,200);
        assertEquals("ISOLATED_FIXTURE",listed.required("correctionExecutor").asText());
        var row=listed.required("items").get(0);
        assertEquals(ticket.required("ticketId"),row.required("ticketId"));
        assertEquals("WRONG_CONTROL_AMOUNT",row.required("finding").asText());
        assertEquals("1991",row.required("postedCents").textValue());
        assertEquals("1990",row.required("billCents").textValue());
        var observed=api.get(checker.token(),"/exceptions?clubId=2",200).at("/cases/items/0");
        assertEquals(Long.toString(action),observed.required("actionId").asText());
        assertEquals("1",observed.required("proposed").asText());
        assertEquals("1991",observed.required("postedCents").textValue());
        assertEquals("1990",observed.required("businessCents").textValue());
        assertEquals("1990",observed.required("billCents").textValue());
        String vote=path+"/"+ticket.path("ticketId").asText()+"/review";
        var decision=Map.of("approve",true,"reason","签名账证和原科目一致");
        api.post(maker.token(),vote,Map.of("terms",decision,"currentPassword",maker.password()),key(),40302);
        api.post(buyerReviewer.token(),vote,Map.of("terms",decision,"currentPassword",buyerReviewer.password()),key(),40302);
        assertEquals(0,db.number("SELECT COUNT(*) FROM pcf_adjustment"));
        var approval=Map.of("terms",decision,"currentPassword",checker.password());
        String reviewKey=key();
        var result=api.post(checker.token(),vote,approval,reviewKey,200);
        assertEquals("APPLIED",result.path("state").asText());
        assertEquals(result,api.post(checker.token(),vote,approval,reviewKey,200));
        assertEquals(old,db.list(historical,action));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM pcf_adjustment a JOIN pcf_verdict v USING(ticket_id)
              JOIN fin_action r ON r.club_id=a.club_id AND r.action_id=a.red_id
              JOIN fin_action b ON b.club_id=a.club_id AND b.action_id=a.blue_id
            WHERE a.club_id=2 AND a.original_id=? AND v.outcome='APPROVED' AND v.maker<>v.checker
              AND r.amount_cents=1991 AND b.amount_cents=1990 AND a.state='APPLIED'
            """,action));
        assertEquals(0,db.number("SELECT COUNT(*) FROM gov_decision WHERE operation='RESOLVE' AND target_id=?",action));
        var checked=audit.inspect(2,fixture.day());
        assertEquals("PASS",checked.result());
        assertEquals(9,checked.checks().stream().filter(check->"PASS".equals(check.result())).count());
        FinanceRecusalFixture.revoke(db,buyerId);
        assertEquals(0,db.number(eligibility,action,checker.actor(),checker.revision()));
        api.post(checker.token(),vote,approval,reviewKey,40302);
        assertEquals(1,db.update("UPDATE plat_web_admin SET enabled=0 WHERE actor=?",maker.actor()));
        api.post(checker.token(),vote,approval,reviewKey,40302);
        assertEquals(1,db.number("SELECT COUNT(*) FROM pcf_adjustment WHERE original_id=? AND state='APPLIED'",action));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM pcf_adjustment WHERE original_id=?",action));
        assertThrows(DataAccessException.class,()->db.update("UPDATE fin_action SET state='CLOSED' WHERE action_id=?",action));
    }

    @Test void feeCompareAndSetAndUnavailableBill() throws Exception {
        var root=users.first();
        var maker=users.delegate(root,"FINANCE_MAKER");
        db.update("UPDATE club_tenant SET wechat_pay_enabled=0 WHERE club_id=3");
        int fallback=api.get(maker.token(),"/fees",200).path("defaultBps").intValue();
        var change=new HashMap<String,Object>();
        change.put("defaultBps",fallback); change.put("priorBps",null);
        change.put("desiredBps",600.01); change.put("inherit",false);
        var request=Map.of("terms",change,"currentPassword",maker.password());
        String route="/finance/fees/3";
        api.post(maker.token(),route,request,key(),40000);
        change.put("desiredBps",600);
        var token=key();
        var answer=api.post(maker.token(),route,request,token,200);
        assertEquals("APPLIED",answer.path("state").asText());
        assertEquals(answer,api.post(maker.token(),route,request,token,200));
        api.post(maker.token(),route,request,key(),40907);
        assertEquals(600,db.number("SELECT custom_fee_rate_bps FROM club_tenant WHERE club_id=3"));
        assertEquals(0,db.number("SELECT wechat_pay_enabled FROM club_tenant WHERE club_id=3"));
        String day=FinanceReports.yesterday().toString();
        var report=api.post(maker.token(),"/finance/reconcile/3",Map.of("terms",Map.of("date",day,"confirmed",true),"currentPassword",maker.password()),key(),200);
        assertEquals(9,report.path("checks").size());
        assertNotEquals("PASS",report.path("state").asText());
        api.get(maker.token(),"/finance/summary/3?date="+day,200);
        api.get(maker.token(),"/finance/summary/1?date="+day,40400);
    }
}
