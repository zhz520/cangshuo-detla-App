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

    static void promoter(Db db,long club,long promoter,String period,long actor,long revision) {
        require(db.find("""
            SELECT 1 FROM pcf_promo_recusal r
            WHERE r.club_id=? AND r.promoter_id=? AND r.actor=? AND r.revision=?
              AND NOT EXISTS(SELECT 1 FROM pcf_promotion sealed WHERE sealed.club_id=r.club_id
                AND sealed.promoter_id=r.promoter_id AND sealed.operation='SEAL' AND sealed.settle_month=?
                AND NOT (sealed.source_scope_digest<=>r.scope_digest)) FOR SHARE
            """,club,promoter,actor,revision,period)!=null,40302);
    }

    static void claim(Db db,long request,long actor,long revision) {
        require(db.find("""
            SELECT 1 FROM merchant_promo_request q JOIN pcf_promo_recusal r
              ON r.club_id=q.club_id AND r.promoter_id=q.promoter_id AND r.user_id=q.applicant_user_id
            JOIN club_tenant t ON t.club_id=q.club_id AND t.promoter_id=q.promoter_id
            JOIN promo_month m ON m.club_id=q.club_id AND m.promoter_id=q.promoter_id AND m.settle_month=q.settle_month
            WHERE q.request_id=? AND q.kind='WITHHOLD' AND t.is_official_demo=0 AND t.club_status<>'CLOSED'
              AND r.actor=? AND r.revision=?
              AND (m.pcf_web=0 OR EXISTS(SELECT 1 FROM pcf_promotion sealed WHERE sealed.decision_id=m.pcf_web_id
                AND sealed.club_id=q.club_id AND sealed.promoter_id=q.promoter_id AND sealed.settle_month=q.settle_month
                AND sealed.operation='SEAL' AND sealed.source_scope_digest=r.scope_digest))
              AND NOT EXISTS(SELECT 1 FROM pcf_promotion reviewed WHERE reviewed.operation='REVIEW'
                AND reviewed.club_id=q.club_id AND reviewed.promoter_id=q.promoter_id AND reviewed.target_id=q.request_id
                AND reviewed.settle_month=q.settle_month AND reviewed.amount_cents=q.amount_cents
                AND NOT (reviewed.source_scope_digest<=>r.scope_digest)) FOR SHARE
            """,request,actor,revision)!=null,40302);
    }
}
