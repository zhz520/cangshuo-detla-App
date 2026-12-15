package cn.cangshuo.delta;

import static cn.cangshuo.delta.GovernanceKeys.sha;
import static org.junit.jupiter.api.Assertions.*;

/** Model an independently approved link in a disposable local database only.
 * No Web endpoint can create this evidence, and production must never seed it. */
final class FinanceRecusalFixture {
    private FinanceRecusalFixture() {}

    static void approve(Db db,long participant,PlatformAdminFixture fixture,PlatformAdminFixture.Account samePerson) {
        assertTrue(db.isolated(false));
        // Use the same provider namespace as the independently activated platform
        // account only when this participant really represents the same synthetic person.
        assertEquals(1,db.update("""
            INSERT INTO plat_lc_person_subject(person_ref,subject_digest)
            SELECT UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(id_card_hash)),256)),UNHEX(?)
            FROM usr_account WHERE user_id=? AND age_status='ADULT_VERIFIED' AND account_status='ACTIVE'
              AND LOWER(id_card_hash) REGEXP '^[0-9a-f]{64}$'
            """,sha("CUSTODY_SUBJECT:v1:"+fixture.subject(samePerson)),participant));
    }

    static void revoke(Db db,long participant) {
        assertTrue(db.isolated(false));
        assertEquals(1,db.update("""
            UPDATE plat_lc_person_subject r JOIN usr_account u
              ON r.person_ref=UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(u.id_card_hash)),256))
            SET r.revoked_at=UTC_TIMESTAMP(3) WHERE u.user_id=? AND r.revoked_at IS NULL
            """,participant));
    }
}
