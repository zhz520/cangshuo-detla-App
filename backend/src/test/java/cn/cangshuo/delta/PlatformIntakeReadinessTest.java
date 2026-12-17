package cn.cangshuo.delta;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static org.junit.jupiter.api.Assertions.*;

class PlatformIntakeReadinessTest extends HttpSuite {
    @DynamicPropertySource static void intake(DynamicPropertyRegistry props) {
        String accountKey=sha(key());
        props.add("delta.account-key",()->accountKey);
        props.add("delta.lifecycle.review-vault",()->"");
        props.add("delta.lifecycle.review-public-key",()->"");
    }

    @Test void missingIndependentProviderAllowsReadAndRejectButDoesNotGrantScreening() throws Exception {
        assertTrue(db.isolated(false));
        var platform=new PlatformAdminFixture(this);
        var root=platform.first();
        var owner=login("3902785").at(2);
        var docs=get(owner,"/api/v1/merchant-agreements");
        var application=post(owner,"/api/v1/club/merchant-intake",
            Map.of("companyName","隔离测试主体","settlementName","隔离测试主体",
                "clubName","材料缺失回归","licenseType","ENTERPRISE","creditCode","9"+"4".repeat(17),
                "consent",true,"declaredDelegate",false,"serviceSha256",docs.at("/0/sha256").asText()))
            .required("applicationId").asText();
        String path="/ops/lifecycle/intakes/"+application;
        var detail=platform.api(root.token(),path,null,null,200);
        assertEquals("UNCONFIGURED",detail.required("evidenceReadiness").asText());
        assertFalse(detail.required("verified").asBoolean());
        for(String field:new String[]{"screeningId","reason","key","vault","credentialRef","evidenceDigest"})assertFalse(detail.has(field));
        String revision=detail.required("revision").asText();
        platform.api(root.token(),path+"/evidence",null,null,50300);
        platform.api(root.token(),path+"/decision",
            Map.of("action","OPEN","revision",revision,"reason","","currentPassword",root.password()),key(),50300);
        var rejected=platform.api(root.token(),path+"/decision",
            Map.of("action","REJECT","revision",revision,"reason","材料尚未核验","currentPassword",root.password()),key(),200);
        assertEquals("REJECTED",rejected.required("status").asText());
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_lc_screening WHERE application_id=?",Long.parseLong(application)));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM usr_merchant_intake WHERE application_id=? AND state='REJECTED' AND subject_cipher IS NULL
            """,Long.parseLong(application)));
    }
}
