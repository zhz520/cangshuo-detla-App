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

    // Fixtures model an old test store with separately checked legal ownership.
    // No identity claims, credentials or synthetic receipts are valid in production.
    static void verifyRoster(Db db,long club,long staffId,PlatformAdminFixture fixture,PlatformAdminFixture.Account sameStaff) {
        assertTrue(db.isolated(false));
        for(var row:db.list("SELECT user_id FROM pcf_store_participant WHERE club_id=?",club)) {
            long id=Db.num(row,"user_id");
            db.update("UPDATE usr_account SET id_card_hash=? WHERE user_id=? AND id_card_hash=''",
                sha(PlatformAdminFixture.secret()),id);
            if(id==staffId) approve(db,id,fixture,sameStaff);
            else assertEquals(1,db.update("""
                INSERT INTO plat_lc_person_subject(person_ref,subject_digest)
                SELECT UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(id_card_hash)),256)),RANDOM_BYTES(32)
                FROM usr_account WHERE user_id=?
                """,id));
        }
    }

    static void verifyStore(Db db,long club,long promoter,PlatformAdminFixture.Account actor) {
        assertTrue(db.isolated(false));
        assertEquals(1,db.update("""
            INSERT INTO pcf_store_clearance(receipt_digest,club_id,promoter_id,actor,actor_revision,scope_digest,
                principal_ref,license_digest,expires_at)
            SELECT RANDOM_BYTES(32),s.club_id,s.promoter_id,?,?,s.scope_digest,
                UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(u.id_card_hash)),256)),UNHEX(?),
                UTC_TIMESTAMP(3)+INTERVAL 1 HOUR
            FROM pcf_store_snapshot s JOIN usr_account u ON u.user_id=s.owner_user_id
            WHERE s.club_id=? AND s.promoter_id=?
            """,actor.actor(),actor.revision(),sha("isolated-store-license:"+club),club,promoter));
    }

    static void renewStore(Db db,long club,long promoter,PlatformAdminFixture.Account actor) {
        assertTrue(db.isolated(false));
        db.update("""
            UPDATE pcf_store_clearance SET revoked_at=UTC_TIMESTAMP(3)
            WHERE club_id=? AND promoter_id=? AND actor=? AND actor_revision=? AND revoked_at IS NULL
            """,club,promoter,actor.actor(),actor.revision());
        verifyStore(db,club,promoter,actor);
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
