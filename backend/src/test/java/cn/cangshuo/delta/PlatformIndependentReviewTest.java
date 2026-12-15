package cn.cangshuo.delta;

import java.util.*;
import java.sql.DriverManager;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.*;
import static org.junit.jupiter.api.Assertions.*;
import static cn.cangshuo.delta.PlatformAdminFixture.Account;

/** Real loopback HTTP and MySQL: verify the reusable review guard, not any domain accounting action. */
@Import(PlatformIndependentReviewTest.ProbeConfiguration.class)
class PlatformIndependentReviewTest extends HttpSuite {
    private static final String PROBE="/test-support/independent-review";
    private final PlatformAdminFixture fx=new PlatformAdminFixture(this);

    record Probe(String currentPassword,long maker,long revision,String permission,String reference) {
        @Override public String toString(){return "[REDACTED]";}
    }
    @TestConfiguration(proxyBeanMethods=false)
    static class ProbeConfiguration {
        @Bean ReviewProbe reviewProbe(Db db,PlatformSession web){return new ReviewProbe(db,web);}

        // Non-static inner class: not component-scanned by other suites. Test source sets only.
        @RestController
        class ReviewProbe {
            private final Db db;
            private final PlatformSession web;
            ReviewProbe(Db db,PlatformSession web){this.db=db;this.web=web;}

            @PostMapping("/platform-api/v1"+PROBE)
            @PlatformAccess("A5.approve")
            public Api<?> check(@RequestBody Probe input) {
                Api.require(db.isolated(false),50300);
                var safe=List.of(input.maker(),input.revision(),input.permission(),input.reference());
                return web.confirmedWrite("eligibility-check",safe,input.currentPassword(),
                    ()->web.requireIndependentReview(input.maker(),input.revision(),input.permission()),
                    ()->Map.of("eligible",true));
            }
        }
    }
    private void check(Account reviewer,String currentPassword,Account maker,String permission,
                       String reference,String requestKey,int expected) throws Exception {
        var result=fx.api(reviewer.token(),PROBE,new Probe(currentPassword,maker.actor(),maker.revision(),
            permission,reference),requestKey,expected);
        if(expected==200)assertTrue(result.required("eligible").booleanValue());
    }
    @Test void expiredPrivateCodeNeverBindsEvenWithValidPassword() throws Exception {
        var actor=fx.delegate(fx.first(),"FINANCE_CHECKER");
        String code=PlatformAdminFixture.secret(),digest=GovernanceKeys.sha("CUSTODY_CODE:v1:"+code);
        String url=LocalMysql.URL.replace("/delta_test?","/"+fx.database()+"?");
        assertNotEquals(LocalMysql.URL,url);
        // Simulate a historical issue on a dedicated fixture connection only; the application uses real time.
        try(var c=DriverManager.getConnection(url,"root",LocalMysql.PASSWORD); var clock=c.createStatement();
            var person=c.prepareStatement("""
                INSERT INTO plat_web_custody_subject(actor,subject_digest) VALUES(?,UNHEX(?))
                """);
            var challenge=c.prepareStatement("""
                INSERT INTO plat_web_custody_challenge(actor,issued_revision,commitment,issued_at,expires_at)
                VALUES(?,?,UNHEX(SHA2(UNHEX(?),256)),UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)+INTERVAL 15 MINUTE)
                """)) {
            clock.execute("SET SESSION timestamp=1700000000");
            person.setLong(1,actor.actor());
            person.setString(2,GovernanceKeys.sha("CUSTODY_SUBJECT:v1:"+fx.subject(actor)));
            assertEquals(1,person.executeUpdate());
            challenge.setLong(1,actor.actor());
            challenge.setLong(2,actor.revision());
            challenge.setString(3,digest);
            assertEquals(1,challenge.executeUpdate());
        }
        assertEquals(1L,db.number("""
            SELECT COUNT(*) FROM plat_web_custody_challenge WHERE actor=? AND expires_at<UTC_TIMESTAMP(3)
            """,actor.actor()));
        fx.api(actor.token(),"/auth/finance-enrollment",Map.of("currentPassword",actor.password(),
            "newPassword",PlatformAdminFixture.secret(),"enrollmentCode",code),key(),40302);
        assertEquals(0L,db.number("SELECT COUNT(*) FROM plat_web_custody_activation WHERE actor=?",actor.actor()));
    }
    @Test void unrelatedRotatedDelegatesOnlyAndFreshAuthorizationEvenOnReplay() throws Exception {
        Account owner=fx.accredit(fx.first());
        Account maker=fx.delegate(owner,"FINANCE_MAKER");
        Account checker=fx.delegate(owner,"FINANCE_CHECKER");
        String reference=key(),idempotency=key();
        // Two rotated passwords created by the same administrator are NOT independent onboarding.
        check(checker,checker.password(),maker,"A5.write",reference,key(),40302);
        String code=PlatformAdminFixture.secret();
        fx.issue(maker,fx.subject(maker),code,OfflinePlatformAdmin.Outcome.ISSUED);
        fx.issue(checker,fx.subject(maker),PlatformAdminFixture.secret(),OfflinePlatformAdmin.Outcome.DENIED);
        fx.issue(maker,fx.subject(maker),PlatformAdminFixture.secret(),OfflinePlatformAdmin.Outcome.ABORTED);
        fx.api(maker.token(),"/auth/finance-enrollment",Map.of("currentPassword",maker.password(),
            "newPassword",PlatformAdminFixture.secret(),"enrollmentCode",PlatformAdminFixture.secret()),key(),40302);
        Account previous=maker;
        maker=fx.activate(maker,code);
        fx.api(previous.token(),"/auth/me",null,null,40100);
        fx.api(maker.token(),"/auth/finance-enrollment",Map.of("currentPassword",maker.password(),
            "newPassword",PlatformAdminFixture.secret(),"enrollmentCode",code),key(),40302);
        check(checker,checker.password(),maker,"A5.write",reference,key(),40302);
        checker=fx.accredit(checker);
        check(checker,checker.password(),maker,"A5.write",reference,idempotency,200);
        check(checker,checker.password(),maker,"A5.write",reference,idempotency,200);
        check(checker,PlatformAdminFixture.secret(),maker,"A5.write",reference,idempotency,40302);
        check(checker,checker.password(),maker,"A5.write",key(),idempotency,40900);
        check(checker,checker.password(),maker,"A4.write",reference,key(),40302);
        check(owner,owner.password(),owner,"A5.write",reference,key(),40302);
        check(owner,owner.password(),maker,"A5.write",reference,key(),40302);
        check(checker,checker.password(),owner,"A5.write",reference,key(),40302);
        check(maker,maker.password(),maker,"A5.write",reference,key(),40302);
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_web_audit WHERE actor=? AND resource_id='eligibility-check' AND outcome='OK'",checker.actor()));
        assertEquals(1,db.number("SELECT COUNT(*) FROM plat_web_audit WHERE actor=? AND resource_id='eligibility-check' AND outcome='REPLAY'",checker.actor()));

        String updated=PlatformAdminFixture.secret();
        fx.api(maker.token(),"/auth/change-password",Map.of("currentPassword",maker.password(),"newPassword",updated),key(),200);
        check(checker,checker.password(),maker,"A5.write",reference,idempotency,40302);
        Account rotated=fx.login(maker.username(),updated);
        assertEquals(maker.revision()+1,rotated.revision());
        check(checker,checker.password(),rotated,"A5.write",reference,key(),40302);
        rotated=fx.accredit(rotated);
        check(checker,checker.password(),rotated,"A5.write",reference,key(),200);
        fx.api(owner.token(),"/admins/"+rotated.actor()+"/access",Map.of("currentPassword",owner.password(),
            "revision",Long.toString(rotated.revision()),"roles",List.of("FINANCE_READER"),"enabled",true),key(),200);
        check(checker,checker.password(),rotated,"A5.write",reference,key(),40302);
        Account readOnly=fx.login(rotated.username(),rotated.password());
        check(checker,checker.password(),readOnly,"A5.write",reference,key(),40302);
        String temporary=PlatformAdminFixture.secret();
        fx.api(owner.token(),"/admins/"+checker.actor()+"/reset",Map.of("currentPassword",owner.password(),
            "revision",Long.toString(checker.revision()),"newPassword",temporary),key(),200);
        check(checker,checker.password(),owner,"A5.write",reference,key(),40100);
        Account locked=fx.login(checker.username(),temporary);
        check(locked,temporary,owner,"A5.write",reference,key(),40302);
        String fresh=PlatformAdminFixture.secret();
        fx.api(locked.token(),"/auth/change-password",Map.of("currentPassword",temporary,"newPassword",fresh),key(),200);
        Account afterReset=fx.login(locked.username(),fresh);
        check(afterReset,fresh,owner,"A5.write",reference,key(),40302);
        afterReset=fx.accredit(afterReset);
        check(afterReset,afterReset.password(),owner,"A5.write",reference,key(),40302);
    }
}
