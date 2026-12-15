package cn.cangshuo.delta;

import static cn.cangshuo.delta.Api.require;

/** Identity hashes are only lookup references inside SQL. The trusted issuer
 * maps each verified participant into the same opaque subject namespace as the
 * separately accredited platform custodian. Missing or revoked mappings deny
 * financial effects; they never prove that two people are different. */
final class FinanceRecusal {
    private FinanceRecusal() {}

    static void correction(Db db,long club,long action,long actor,long revision) {
        require(db.find("""
            SELECT 1 FROM pcf_correction_recusal WHERE club_id=? AND action_id=?
                AND actor=? AND revision=? FOR SHARE
            """,club,action,actor,revision)!=null,40302);
    }

    static void promoter(Db db,long club,long promoter,long actor,long revision) {
        require(db.find("""
            SELECT 1 FROM pcf_promo_recusal r JOIN club_tenant t ON t.promoter_id=r.promoter_id
            WHERE t.club_id=? AND t.is_official_demo=0 AND t.club_status<>'CLOSED'
              AND r.promoter_id=? AND r.actor=? AND r.revision=? FOR SHARE
            """,club,promoter,actor,revision)!=null,40302);
    }

    static void claim(Db db,long request,long actor,long revision) {
        require(db.find("""
            SELECT 1 FROM merchant_promo_request q JOIN pcf_promo_recusal r
              ON r.promoter_id=q.promoter_id AND r.user_id=q.applicant_user_id
            JOIN club_tenant t ON t.club_id=q.club_id AND t.promoter_id=q.promoter_id
            WHERE q.request_id=? AND q.kind='WITHHOLD' AND t.is_official_demo=0 AND t.club_status<>'CLOSED'
              AND r.actor=? AND r.revision=? FOR SHARE
            """,request,actor,revision)!=null,40302);
    }
}
