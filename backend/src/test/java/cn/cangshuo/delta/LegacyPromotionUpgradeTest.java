package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.GovernanceFixture.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static org.junit.jupiter.api.Assertions.*;

@Import({WeChatDayFixture.Observation.class,PromotionPeriodTest.PeriodConfiguration.class,LegacyPromotionUpgradeTest.BeforeV035.class})
class LegacyPromotionUpgradeTest extends WeChatPaySuite {
    private static final long PROMOTER=92,OLD_CLAIM=9201,TERMINAL_CLAIM=9202;
    private static final String OLD_MONTH="2026-01",BASE="/merchant-api/v1/promoter/";
    @DynamicPropertySource static void gov(DynamicPropertyRegistry r) {GovernanceFixture.configure(r);}
    @Autowired PromotionPeriodTest.MonthEnd clock;
    @Autowired PlatformTransactionManager manager;
    @Autowired Settlement settlement;
    @Autowired Flyway flyway;

    @TestConfiguration(proxyBeanMethods=false)
    static class BeforeV035 {
        @Bean FlywayMigrationStrategy legacyState() {
            return latest->{
                var source=latest.getConfiguration().getDataSource();
                var jdbc=new JdbcTemplate(source);
                if(!new Db(jdbc).isolated(false))throw new IllegalStateException("Upgrade fixture requires isolated MySQL");
                var previous=Flyway.configure().dataSource(source).target("33")
                    .validateMigrationNaming(true).cleanDisabled(true).load();
                assertEquals(33,previous.migrate().migrationsExecuted);
                previous.validate();
                new TransactionTemplate(new DataSourceTransactionManager(source)).executeWithoutResult(tx->{
                    try {new Seed(jdbc,LocalMysql.PASSWORD).run(new DefaultApplicationArguments());}
                    catch(Exception ex){throw new IllegalStateException(ex);}
                    jdbc.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=108",sha(key()));
                    jdbc.update("""
                        INSERT INTO plat_promoter(promoter_id,user_id,linked_club_id,entity_type,entity_name,tax_id_or_idcard_hash,
                            level_id,promo_code_display,promo_code_norm,promoter_status)
                        SELECT ?,owner_user_id,club_id,'ENTERPRISE',company_name,SHA2(unified_credit_code,256),
                            1,'ARCHIVE1','ARCHIVE1','ACTIVE' FROM club_tenant WHERE club_id=3
                        """,PROMOTER);
                    jdbc.update("UPDATE club_tenant SET promoter_id=? WHERE club_id=2",PROMOTER);
                    jdbc.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(308,3,108,'promoter')");
                    jdbc.update("""
                        INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
                        VALUES(308,3,'PROMO','promoter',JSON_ARRAY('promo.manage'),JSON_ARRAY())
                        """);
                    jdbc.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(3,308,308)");
                    // Exact pre-upgrade V033 write shape: no month, no certificate and no money posting.
                    jdbc.update("""
                        INSERT INTO merchant_promo_request(request_id,club_id,promoter_id,rebate_club_id,applicant_user_id,
                            kind,amount_cents,state,reviewed_by,review_ref,created_at)
                        VALUES(?,2,?,3,108,'REBATE',7,'PENDING_TAX',NULL,NULL,'2026-01-15 10:00:00'),
                              (?,2,?,3,108,'REBATE',2,'REJECTED',105,'historical-review','2026-01-16 10:00:00')
                        """,OLD_CLAIM,PROMOTER,TERMINAL_CLAIM,PROMOTER);
                });
                latest.migrate();
                latest.validate();
            };
        }
    }

    private record Grant(String path,String token,String proof,String key){}
    private Grant grant(Operator operator,String op,long id,String month,long amount,String snapshot) throws Exception {
        var scope=new HashMap<>(Map.of("operation",op,"target",Long.toString(id),"club","2",
            "month",month,"amount",Long.toString(amount),"tax","0","promoter",Long.toString(PROMOTER),"snapshot",snapshot));
        String token=sign("operator",operator.sub(),scope);
        db.update("""
            INSERT INTO promo_grant(token_digest,actor,club_id,promoter_id,operation,target_id,expires_at)
            VALUES(UNHEX(?),?,2,?,?,?,UTC_TIMESTAMP(3)+INTERVAL 3 MINUTE)
            """,sha(token),operator.id(),PROMOTER,op,id);
        String path=PlatformPromotion.BASE+id+"/"+op.toLowerCase(Locale.ROOT);
        if("PREVIEW".equals(snapshot))return new Grant(path,token,null,null);
        scope.put("purpose","PROMOTER_"+op);
        scope.put("result","SUCCESS");
        scope.put("evidence",sha(key()));
        return new Grant(path,token,sign("signature",Long.toString(PROMOTER),scope),key());
    }
    private JsonNode send(Grant g,int expected) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(base()+g.path()))
            .header("X-Client-Type","PLATFORM_WEB").header("Authorization","Bearer "+g.token());
        if(g.key()!=null) {
            request.header("Idempotency-Key",g.key()).POST(HttpRequest.BodyPublishers.noBody());
            if(g.proof()!=null)request.header("X-Promotion-Proof",g.proof());
        }
        var response=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        var root=json.readTree(response.body());
        assertEquals(expected,root.path("code").asInt(),g.path()+" "+root.path("message"));
        return root.path("data");
    }
    private Map<String,Object> claim(long id) {
        return db.one("SELECT * FROM merchant_promo_request WHERE request_id=?",id);
    }

    @Test void preV035PendingClaimMayBeIndependentlyArchivedAndReissuedWithoutChangingHistory() throws Exception {
        flyway.validate();
        assertTrue(Integer.parseInt(flyway.info().current().getVersion().getVersion())>=35);
        var terminalBefore=claim(TERMINAL_CLAIM);
        var legacyBefore=claim(OLD_CLAIM);
        assertNull(legacyBefore.get("settle_month"));
        assertNull(terminalBefore.get("settle_month"));
        assertEquals("PENDING_TAX",legacyBefore.get("state"));
        assertEquals("",db.one("SELECT esign_promoter_contract_id certificate FROM plat_promoter WHERE promoter_id=?",PROMOTER).get("certificate"));
        assertEquals(7,db.number("""
            SELECT SUM(amount_cents) FROM merchant_promo_request WHERE club_id=2 AND promoter_id=? AND state='PENDING_TAX'
            """,PROMOTER));
        var gov=new GovernanceFixture(this);
        var reviewer=gov.operator();
        var self=gov.bind(108);
        var merchant=login("7539264").merchant(3);
        String period=clock.current().toString();
        send(grant(reviewer,"DENY_LEGACY",OLD_CLAIM,"2026-02",7,"PREVIEW"),40400);
        send(grant(reviewer,"DENY_LEGACY",TERMINAL_CLAIM,OLD_MONTH,2,"PREVIEW"),40400);
        send(grant(self,"DENY_LEGACY",OLD_CLAIM,OLD_MONTH,7,"PREVIEW"),40302);
        send(grant(reviewer,"PAY",OLD_CLAIM,OLD_MONTH,7,"PREVIEW"),40302);
        var preview=send(grant(reviewer,"DENY_LEGACY",OLD_CLAIM,OLD_MONTH,7,"PREVIEW"),200);
        assertTrue(preview.at("/details/legacy").asBoolean());
        var denial=grant(reviewer,"DENY_LEGACY",OLD_CLAIM,OLD_MONTH,7,preview.path("snapshot").asText());
        send(new Grant(denial.path(),denial.token(),null,denial.key()),40100);
        assertEquals(legacyBefore,claim(OLD_CLAIM));

        // Exercise the complete reissue path on a separately signed month with real test receipts.
        db.update("UPDATE plat_promoter SET esign_promoter_contract_id=? WHERE promoter_id=?",sha(key()),PROMOTER);
        var channel=new WeChatDayFixture(this,manager,settlement);
        channel.complete();
        clock.month=clock.month.plusMonths(1);
        var seal=send(grant(reviewer,"SEAL",PROMOTER,period,0,"PREVIEW"),200).path("snapshot").asText();
        send(grant(reviewer,"SEAL",PROMOTER,period,0,seal),200);
        var body=Map.of("sourceClubId",2,"amountCents",7,"acknowledged",true);
        call(merchant,"POST",BASE+"convert-to-rebate",body,key(),40906);
        assertEquals(send(denial,200),send(denial,200));
        var archived=claim(OLD_CLAIM);
        assertEquals("REJECTED",archived.get("state"));
        assertEquals(withoutState(legacyBefore),withoutState(archived));
        assertEquals(terminalBefore,claim(TERMINAL_CLAIM));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM promo_decision WHERE club_id=2 AND promoter_id=? AND target_id=?
              AND operation='DENY_LEGACY' AND settle_month=? AND amount_cents=7
            """,PROMOTER,OLD_CLAIM,OLD_MONTH));
        assertEquals(0,db.number("SELECT available_rebate_cents FROM club_fee_rebate_account WHERE club_id=3"));
        long replacement=post(merchant,BASE+"convert-to-rebate",body).path("requestId").asLong();
        assertNotEquals(OLD_CLAIM,replacement);
        assertEquals(period,claim(replacement).get("settle_month"));
        send(grant(reviewer,"DENY_LEGACY",replacement,period,7,"PREVIEW"),40400);
        send(grant(reviewer,"PAY",OLD_CLAIM,OLD_MONTH,7,"PREVIEW"),40400);
    }

    private static Map<String,Object> withoutState(Map<String,Object> row) {
        var kept=new HashMap<>(row);
        kept.remove("state");
        kept.remove("updated_at");
        return kept;
    }
}
