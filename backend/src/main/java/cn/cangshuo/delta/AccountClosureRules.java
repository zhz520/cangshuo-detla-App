package cn.cangshuo.delta;

import java.util.*;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Db.flag;

@Component
class AccountClosureRules {
    @org.springframework.beans.factory.annotation.Value("${delta.account-closure.tenant-isolation:false}")
    private boolean tenantMode;
    boolean tenantMode() { return tenantMode; }

    private final Db db;
    private final List<AccountClosureCheck> checks;

    AccountClosureRules(Db db,List<AccountClosureCheck> checks) {
        this.db=db; this.checks=checks;
    }

    // 不从会员绑定表枚举门店：已退店的余额、官方体验单、角色身份都必须纳入。
    List<String> blockers(long user) { return blockers(user,false); }
    private List<String> blockers(long user,boolean review) {
        var row=db.one("""
            WITH me AS (SELECT CAST(? AS UNSIGNED) uid),
              players AS (SELECT p.* FROM club_player_profile p JOIN me ON p.user_id=me.uid),
              orders_for_me AS (
                SELECT o.club_id,o.order_id,o.order_status,o.settled_status,o.refund_pending_cents
                FROM trd_order o JOIN me WHERE o.customer_user_id=me.uid OR EXISTS (
                    SELECT 1 FROM players p WHERE p.club_id=o.club_id AND
                    (p.player_profile_id=o.primary_player_profile_id OR EXISTS(
                      SELECT 1 FROM order_player x WHERE x.club_id=o.club_id AND x.order_id=o.order_id
                        AND x.player_profile_id=p.player_profile_id)))),
              demos AS (SELECT d.* FROM demo_order d JOIN me WHERE d.buyer=me.uid OR d.worker=me.uid
                OR EXISTS(SELECT 1 FROM player_team_member m WHERE m.club_id=d.club_id AND m.order_id=d.order_id
                  AND m.user_id=me.uid AND m.status IN ('INVITED','ACCEPTED','SERVING','REPLACED','COMPLETED'))),
              promoters AS (SELECT p.* FROM plat_promoter p JOIN me ON p.user_id=me.uid)
            SELECT
              EXISTS(SELECT 1 FROM orders_for_me WHERE order_status NOT IN ('COMPLETED','CANCELLED','REFUNDED')
                OR (order_status='COMPLETED' AND settled_status<>'SETTLED') OR settled_status='PENDING' OR refund_pending_cents>0) openOrder,
              (EXISTS(SELECT 1 FROM player_team_member m WHERE m.user_id=me.uid
                AND m.status IN ('INVITED','ACCEPTED','SERVING')) OR EXISTS(
                SELECT 1 FROM player_replacement r WHERE r.status='PENDING' AND (r.requester_user_id=me.uid
                  OR EXISTS(SELECT 1 FROM players p WHERE p.club_id=r.club_id AND p.player_profile_id=r.target_id)
                  OR EXISTS(SELECT 1 FROM orders_for_me o WHERE o.club_id=r.club_id AND o.order_id=r.order_id)
                  OR EXISTS(SELECT 1 FROM demos d WHERE d.club_id=r.club_id AND d.order_id=r.order_id)))) teamWork,
              EXISTS(SELECT 1 FROM orders_for_me JOIN payment_attempt USING(club_id,order_id)
                WHERE state='PENDING_CONFIRM') pendingPayment,
              EXISTS(SELECT 1 FROM orders_for_me JOIN fin_action USING(club_id,order_id)
                WHERE state IN ('READY','SENT','UNKNOWN','DISPUTED')) pendingFinance,
              EXISTS(SELECT 1 FROM orders_for_me JOIN trd_order_refund USING(club_id,order_id)
                WHERE refund_status NOT IN ('SUCCEEDED','REJECTED','FAILED')) pendingRefund,
              EXISTS(SELECT 1 FROM orders_for_me JOIN order_complaint USING(club_id,order_id)
                WHERE state<>'CLOSED') complaint,
              EXISTS(SELECT 1 FROM demos d WHERE d.status NOT IN ('COMPLETED','CANCELLED','REFUNDED')
                OR d.reserved_cents>0 OR EXISTS(SELECT 1 FROM demo_complaint c
                  WHERE c.club_id=d.club_id AND c.order_id=d.order_id AND c.state<>'CLOSED') OR EXISTS(SELECT 1 FROM demo_refund r WHERE r.club_id=d.club_id
                  AND r.order_id=d.order_id AND r.status NOT IN ('REJECTED','RETURNED'))) demoOrder,
              EXISTS(SELECT 1 FROM club_customer_prepaid_wallet WHERE user_id=me.uid AND balance_cents>0) wallet,
              EXISTS(SELECT 1 FROM players WHERE withdrawable_cents>0 OR pending_settle_cents>0
                OR frozen_withdraw_cents>0) playerFunds,
              (EXISTS(SELECT 1 FROM players WHERE deposit_paid_cents>0) OR EXISTS(
                SELECT 1 FROM player_deposit JOIN players USING(club_id,player_profile_id)
                WHERE state NOT IN ('REFUNDED','CLOSED'))) deposit,
              EXISTS(SELECT 1 FROM fin_player_withdraw WHERE player_user_id=me.uid AND
                withdraw_status NOT IN ('SUCCEEDED','REJECTED','FAILED','CANCELLED','PAID') AND NOT
                (withdraw_status='MANUAL_PAID' AND payout_method='MANUAL' AND TRIM(manual_voucher_private_key)<>'')) withdrawal,
              EXISTS(SELECT 1 FROM player_earning JOIN players USING(club_id,player_profile_id)
                WHERE recovery_due_cents>0) recovery,
              EXISTS(SELECT 1 FROM usr_player_global_busy_state WHERE user_id=me.uid AND active_serving_count>0) serving,
              EXISTS(SELECT 1 FROM players WHERE audit_status NOT IN ('REJECTED','TERMINATED')) playerRole,
              EXISTS(SELECT 1 FROM club_staff WHERE user_id=me.uid AND staff_status='ACTIVE') staffRole,
              EXISTS(SELECT 1 FROM club_tenant WHERE owner_user_id=me.uid AND club_status<>'CLOSED') ownerRole,
              (EXISTS(SELECT 1 FROM merchant_promo_request r WHERE r.applicant_user_id=me.uid
                  AND r.state IN ('PENDING_INVOICE','PENDING_TAX','REVIEWED'))
                OR EXISTS(SELECT 1 FROM promoters WHERE promoter_status NOT IN ('REJECTED','TERMINATED'))
                OR EXISTS(SELECT 1 FROM promoters JOIN promoter_receivable USING(promoter_id) WHERE recovery_cents>0)
                OR EXISTS(SELECT 1 FROM promoters JOIN fin_promoter_commission_ledger USING(promoter_id)
                    WHERE payout_status NOT IN ('PAID','CREDITED_TO_REBATE') AND commission_delta_cents<>0)) promoter
            FROM me
            """,user);
        var result=new ArrayList<String>();
        row.forEach((key,value)->{if(flag(row,key)) result.add(key);});
        for(var check:checks) if(review?check.reviewBlocked(user):check.blocked(user)) result.add("relatedBusiness");
        return result.stream().distinct().toList();
    }

    // A terminal account loses App access. Retain the application for manual resolution
    // when protected claims or shared records cannot be separated from that access.
    List<String> review(long user,long request) { return review(user,request,null); }
    List<String> review(long user,long request,byte[] grant) {
        var reasons=new ArrayList<>(blockers(user,true));
        var row=db.one("""
            WITH me AS (SELECT CAST(? AS UNSIGNED) uid)
            SELECT
              NOT EXISTS(SELECT 1 FROM usr_delete_consent c JOIN usr_delete_request r USING(request_id,user_id)
                JOIN usr_login_session l USING(session_id,user_id) JOIN usr_account u USING(user_id)
                JOIN plat_system_config p ON p.config_key='privacy_version'
                WHERE c.request_id=? AND c.user_id=me.uid AND c.verified_at=r.requested_at
                  AND l.login_at<=c.verified_at AND c.verified_at<l.expires_at
                  AND (l.revoked_at IS NULL OR l.revoked_at>=c.verified_at) AND TRIM(p.config_value)<>''
                  AND u.account_status='ACTIVE' AND c.age_status=u.age_status AND c.account_updated_at=u.updated_at
                  AND c.policy_digest=UNHEX(SHA2(p.config_value,256))) consentChanged,
              EXISTS(SELECT 1 FROM trd_order o WHERE o.customer_user_id=me.uid AND
                (o.paid_at IS NOT NULL OR o.paid_attempt_no IS NOT NULL OR o.order_status<>'CANCELLED'
                  OR EXISTS(SELECT 1 FROM payment_attempt a WHERE a.club_id=o.club_id AND a.order_id=o.order_id)
                  OR EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=o.club_id AND f.order_id=o.order_id))) historicalClaims,

              (EXISTS(SELECT 1 FROM player_card_revision WHERE user_id=me.uid)
                OR EXISTS(SELECT 1 FROM player_pledge WHERE user_id=me.uid)
                OR EXISTS(SELECT 1 FROM player_application WHERE user_id=me.uid)
                OR EXISTS(SELECT 1 FROM club_tenant WHERE owner_user_id=me.uid)
                OR EXISTS(SELECT 1 FROM club_staff f WHERE f.user_id=me.uid AND (
                  f.staff_status NOT IN ('INACTIVE','SUSPENDED')
                  OR EXISTS(SELECT 1 FROM club_staff_role_rel r WHERE r.club_id=f.club_id AND r.staff_id=f.staff_id
                    AND NOT EXISTS(SELECT 1 FROM club_tenant t JOIN gov_close_request q USING(club_id,owner_user_id)
                      JOIN gov_decision d USING(club_id)
                      WHERE t.club_id=f.club_id AND t.club_status='CLOSED' AND f.staff_status='INACTIVE'
                        AND f.work_duty_status='OFF_DUTY' AND d.operation='CLOSE' AND d.target_id=t.club_id))
                  OR EXISTS(SELECT 1 FROM fin_player_withdraw w WHERE w.club_id=f.club_id
                    AND w.manual_claim_staff_id=f.staff_id AND w.withdraw_status='MANUAL_CLAIMED')
                  OR EXISTS(SELECT 1 FROM chat_conversation c WHERE c.club_id=f.club_id
                    AND c.staff_user_id=f.user_id AND c.closed_at IS NULL)))
                OR EXISTS(SELECT 1 FROM plat_promoter WHERE user_id=me.uid)
                OR EXISTS(SELECT 1 FROM plat_closure_operator WHERE operator_user_id=me.uid)) identityArchive,
              EXISTS(SELECT 1 FROM player_card_revision WHERE user_id=me.uid
                AND state IN ('WAIT_SCAN','WAIT_OWNER')) pendingVoice,
              EXISTS(SELECT 1 FROM cs_boss_lock_record WHERE boss_user_id=me.uid AND lock_status='ACTIVE'
                AND expire_at>UTC_TIMESTAMP(3)) activeAttribution,
              EXISTS(SELECT 1 FROM push_device d JOIN push_delivery p USING(club_id,device_id)
                WHERE d.user_id=me.uid AND p.state='SENDING') delivering,
              EXISTS(SELECT 1 FROM fin_player_withdraw w WHERE w.player_user_id=me.uid AND
                (EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=w.club_id AND f.kind='WITHDRAW'
                  AND (f.biz_no=w.withdraw_no OR f.order_id=w.withdraw_id) AND f.state IN ('READY','SENT','UNKNOWN','DISPUTED'))
                OR (w.withdraw_status='MANUAL_PAID' AND NOT EXISTS(
                  SELECT 1 FROM media_file m JOIN club_staff st ON st.club_id=m.club_id
                  WHERE m.club_id=w.club_id AND m.withdrawal_id=w.withdraw_id AND m.scope='WITHDRAW_EVIDENCE'
                    AND CAST(m.media_id AS CHAR)=w.manual_voucher_private_key AND m.public_path IS NULL
                    AND st.staff_id=w.audit_manager_staff_id AND st.user_id<>me.uid
                    AND m.owner_user_id NOT IN (st.user_id,me.uid))))) withdrawalProof
            FROM me
            """,user,request);
        row.forEach((key,value)->{if(flag(row,key)) reasons.add(key);});
        if(reasons.contains("historicalClaims") && grant!=null &&
                (FixtureErasure.covered(db,user,request,grant) ||
                 tenantMode && TenantErasure.covered(db,user,request,grant))) reasons.remove("historicalClaims");
        if(FixtureErasure.sharedMedia(db,user)) reasons.add("sharedMedia");
        if(FixtureErasure.protectedData(db,user)) reasons.add("relatedBusiness");
        return reasons.stream().distinct().toList();
    }
}
