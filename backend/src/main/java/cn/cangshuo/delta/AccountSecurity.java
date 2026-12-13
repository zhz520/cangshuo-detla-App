package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@RequestMapping("/api/v1")
@Access(ACCOUNT)
class AccountSecurity {
    private final Db db;
    private final Session s;
    private final Tokens tokens;
    private final HttpServletRequest request;
    private final AccountSecrets secrets;
    private final SmsVerification verification;
    private final List<AccountClosureCheck> checks;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();

    AccountSecurity(Db db,Session s,Tokens tokens,HttpServletRequest request,AccountSecrets secrets,
                    SmsVerification verification,List<AccountClosureCheck> checks) {
        this.db=db; this.s=s; this.tokens=tokens; this.request=request; this.secrets=secrets;
        this.verification=verification; this.checks=checks;
    }

    private long current() {
        var auth=tokens.verified(request.getHeader("Authorization"));
        require(auth.userId()==s.user(),40100);
        return auth.sessionId();
    }
    private Map<String,Object> account(boolean lock) {
        var user=db.find("""
            SELECT boss_short_id,age_status,password_hash,phone_cipher,phone_hash
            FROM usr_account WHERE user_id=? AND account_status='ACTIVE'
            """+(lock?" FOR UPDATE":""),s.user());
        require(user!=null,40100);
        if(lock) current();
        return user;
    }
    private void verifyPassword(Map<String,Object> user,String password) {
        String hash=user.get("password_hash").toString();
        require(!hash.isBlank() && password!=null && password.getBytes(StandardCharsets.UTF_8).length<=72 &&
            passwords.matches(password,hash),40100);
    }

    @GetMapping("/account/security")
    Api<?> security() {
        var user=account(false);
        long sid=current();
        var devices=db.list("""
            SELECT CAST(session_id AS CHAR) sessionId,device_label deviceName,client_type clientType,
              app_version appVersion,login_method loginMethod,DATE_FORMAT(login_at,'%Y-%m-%dT%H:%i:%sZ') loginAt,
              (session_id=?) isCurrent,(revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3)) active
            FROM usr_login_session WHERE user_id=? ORDER BY isCurrent DESC,active DESC,login_at DESC LIMIT 25
            """,sid,s.user());
        return ok(Map.of("bossShortId",user.get("boss_short_id"),"ageStatus",user.get("age_status"),
            "phone",secrets.maskedPhone((String)user.get("phone_cipher"),(String)user.get("phone_hash")),
            "hasPassword",!user.get("password_hash").toString().isBlank(),"devices",devices));
    }

    record Change(@NotBlank @Size(max=72) String oldPassword,@NotBlank @Size(min=8,max=72) String newPassword) {}
    @PostMapping("/account/password") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> changePassword(@Valid @RequestBody Change input) {
        require(!input.oldPassword().equals(input.newPassword()) &&
            input.newPassword().getBytes(StandardCharsets.UTF_8).length<=72,40000);
        verifyPassword(account(true),input.oldPassword());
        db.update("UPDATE usr_account SET password_hash=? WHERE user_id=?",passwords.encode(input.newPassword()),s.user());
        db.update("UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL",s.user());
        return ok(Map.of("loginRequired",true));
    }

    @PostMapping("/account/devices/{id}/revoke") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> revoke(@PathVariable long id) {
        account(true);
        boolean self=id==current();
        require(db.find("SELECT 1 FROM usr_login_session WHERE user_id=? AND session_id=?",s.user(),id)!=null,40400);
        db.update("""
            UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3)
            WHERE user_id=? AND session_id=? AND revoked_at IS NULL
            """,s.user(),id);
        return ok(Map.of("loginRequired",self));
    }

    @PostMapping("/account/logout") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> logout() { return revoke(current()); }

    // 不从会员绑定表枚举门店：已退店的余额、官方体验单、角色身份都必须纳入。
    private List<String> blockers() {
        var row=db.one("""
            WITH me AS (SELECT CAST(? AS UNSIGNED) uid),
              players AS (SELECT p.* FROM club_player_profile p JOIN me ON p.user_id=me.uid),
              orders_for_me AS (
                SELECT o.club_id,o.order_id,o.order_status,o.settled_status,o.refund_pending_cents
                FROM trd_order o JOIN me WHERE o.customer_user_id=me.uid OR EXISTS (
                    SELECT 1 FROM players p WHERE p.club_id=o.club_id AND
                    (p.player_profile_id=o.primary_player_profile_id OR EXISTS(
                      SELECT 1 FROM order_player x WHERE x.club_id=o.club_id AND x.order_id=o.order_id
                        AND x.player_profile_id=p.player_profile_id AND x.state<>'REPLACED')))),
              demos AS (SELECT d.* FROM demo_order d JOIN me WHERE d.buyer=me.uid OR d.worker=me.uid),
              promoters AS (SELECT p.* FROM plat_promoter p JOIN me ON p.user_id=me.uid)
            SELECT
              EXISTS(SELECT 1 FROM orders_for_me WHERE order_status NOT IN ('COMPLETED','CANCELLED','REFUNDED')
                OR (order_status='COMPLETED' AND settled_status<>'SETTLED') OR refund_pending_cents>0) openOrder,
              EXISTS(SELECT 1 FROM orders_for_me JOIN payment_attempt USING(club_id,order_id)
                WHERE state='PENDING_CONFIRM') pendingPayment,
              EXISTS(SELECT 1 FROM orders_for_me JOIN fin_action USING(club_id,order_id)
                WHERE state IN ('READY','SENT','UNKNOWN','DISPUTED')) pendingFinance,
              EXISTS(SELECT 1 FROM orders_for_me JOIN trd_order_refund USING(club_id,order_id)
                WHERE refund_status NOT IN ('SUCCEEDED','REJECTED','FAILED')) pendingRefund,
              EXISTS(SELECT 1 FROM orders_for_me JOIN order_complaint USING(club_id,order_id)
                WHERE state<>'CLOSED') complaint,
              EXISTS(SELECT 1 FROM demos d WHERE d.status NOT IN ('COMPLETED','CANCELLED','REFUNDED')
                OR d.reserved_cents>0 OR EXISTS(SELECT 1 FROM demo_refund r WHERE r.club_id=d.club_id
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
              (EXISTS(SELECT 1 FROM promoters WHERE promoter_status NOT IN ('REJECTED','TERMINATED'))
                OR EXISTS(SELECT 1 FROM promoters JOIN promoter_receivable USING(promoter_id) WHERE recovery_cents>0)
                OR EXISTS(SELECT 1 FROM promoters JOIN fin_promoter_commission_ledger USING(promoter_id)
                    WHERE payout_status NOT IN ('PAID','CREDITED_TO_REBATE') AND commission_delta_cents<>0)) promoter
            FROM me
            """,s.user());
        var result=new ArrayList<String>();
        row.forEach((key,value)->{if(flag(row,key)) result.add(key);});
        for(var check:checks) if(check.blocked(s.user())) result.add("relatedBusiness");
        return result.stream().distinct().toList();
    }
    private Map<String,Object> pending() {
        return db.find("""
            SELECT CAST(request_id AS CHAR) requestId,state,DATE_FORMAT(review_after,'%Y-%m-%dT%H:%i:%sZ') reviewAfter
            FROM usr_delete_request WHERE pending_user_id=?
            """,s.user());
    }
    @GetMapping("/account/delete-check")
    Api<?> check() {
        var reasons=blockers();
        var open=pending();
        return ok(Map.of("canApply",reasons.isEmpty() && open==null,"blockers",reasons,
            "pending",open==null?Map.of():open));
    }

    record DeleteRequest(@Size(max=72) String password,@Size(max=6) String code) {}
    @PostMapping("/account/delete-request") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> requestDeletion(@Valid @RequestBody DeleteRequest input) {
        var user=account(true);
        var previous=db.find("SELECT state FROM usr_delete_request WHERE user_id=? AND request_key=?",s.user(),s.key());
        if(previous!=null) {
            require("PENDING".equals(previous.get("state")),40907);
            return ok(pending());
        }
        require(pending()==null,40907);
        if(user.get("password_hash").toString().isEmpty()) {
            require(user.get("phone_hash")!=null,40100);
            verification.verify(user.get("phone_hash").toString(),"DELETE",input.code());
        } else verifyPassword(user,input.password());
        require(blockers().isEmpty(),40906);
        // 只进入人工审核队列；冷静期后仍须重新清账获批，不删除账务历史。
        db.update("""
            INSERT INTO usr_delete_request(request_id,user_id,request_key,requested_at,review_after)
            VALUES(?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)+INTERVAL 15 DAY)
            """,id(),s.user(),s.key());
        db.update("""
            UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3)
            WHERE user_id=? AND session_id<>? AND revoked_at IS NULL
            """,s.user(),current());
        return ok(pending());
    }

    record Withdraw(@NotNull @Positive Long requestId) {}
    @PostMapping("/account/delete-request/withdraw") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> withdraw(@Valid @RequestBody Withdraw input) {
        account(true);
        require(db.update("""
            UPDATE usr_delete_request SET state='WITHDRAWN',closed_at=UTC_TIMESTAMP(3)
            WHERE user_id=? AND request_id=? AND state='PENDING'
            """,s.user(),input.requestId())==1,40907);
        return ok(Map.of("state","WITHDRAWN"));
    }

    record Feedback(@NotBlank @Pattern(regexp="功能建议|体验异常|违规举报|资金/分账咨询") String category,
                    @NotBlank @Size(max=2000) String content,@Size(max=64) String contact) {}
    @PostMapping("/feedback") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> feedback(@Valid @RequestBody Feedback input) {
        account(true);
        var old=db.find("SELECT feedback_id,category,content,contact_mac FROM usr_feedback WHERE user_id=? AND request_key=?",
            s.user(),s.key());
        String contact=input.contact()==null?"":input.contact().strip();
        if(old!=null) {
            require(input.category().equals(old.get("category")) && input.content().equals(old.get("content")) &&
                Arrays.equals((byte[])old.get("contact_mac"),contact.isEmpty()?null:secrets.mac("feedback:"+old.get("feedback_id"),contact)),40900);
            return ok(Map.of("feedbackId",old.get("feedback_id")));
        }
        require(db.number("""
            SELECT COUNT(*) FROM usr_feedback WHERE user_id=? AND created_at>=UTC_TIMESTAMP(3)-INTERVAL 1 HOUR
            """,s.user())<12,42900);
        long fid=id();
        db.update("""
            INSERT INTO usr_feedback(feedback_id,user_id,request_key,category,content,contact_cipher,contact_mac) VALUES(?,?,?,?,?,?,?)
            """,fid,s.user(),s.key(),input.category(),input.content(),contact.isEmpty()?null:secrets.encrypt("feedback:"+fid,contact),
            contact.isEmpty()?null:secrets.mac("feedback:"+fid,contact));
        return ok(Map.of("feedbackId",fid));
    }
}
