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
    private final AccountClosureRules rules;
    private final Gateway gateway;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();

    AccountSecurity(Db db,Session s,Tokens tokens,HttpServletRequest request,AccountSecrets secrets,
                    SmsVerification verification,AccountClosureRules rules,Gateway gateway) {
        this.db=db; this.s=s; this.tokens=tokens; this.request=request; this.secrets=secrets;
        this.verification=verification; this.rules=rules; this.gateway=gateway;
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
        if(lock) {current();gateway.recheckAndroidMutation();}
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

    private Map<String,Object> pending() {
        return db.find("""
            SELECT CAST(request_id AS CHAR) requestId,state,DATE_FORMAT(review_after,'%Y-%m-%dT%H:%i:%sZ') reviewAfter
            FROM usr_delete_request WHERE pending_user_id=?
            """,s.user());
    }
    @GetMapping("/account/delete-check")
    Api<?> check() {
        var open=pending();
        var reasons=open==null?rules.blockers(s.user()):rules.review(s.user(),Long.parseLong(open.get("requestId").toString()));
        var last=open==null?db.find("""
            SELECT state FROM usr_delete_request WHERE user_id=? ORDER BY requested_at DESC,request_id DESC LIMIT 1
            """,s.user()):open;
        return ok(Map.of("canApply",reasons.isEmpty() && open==null,"blockers",reasons,
            "lastState",last==null?"":last.get("state"),"pending",open==null?Map.of():open));
    }

    record DeleteRequest(@Size(max=72) String password,@Size(max=6) String code) {}
    @PostMapping("/account/delete-request") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    Api<?> requestDeletion(@Valid @RequestBody DeleteRequest input) {
        var user=account(true);
        // V026 request rows are immutable. Keep legacy retries readable; persist only a tagged digest for new keys.
        var previous=db.find("""
            SELECT state FROM usr_delete_request WHERE user_id=?
                AND request_key IN (?,CONCAT(0x00,UNHEX(SHA2(?,256))))
            """,s.user(),s.key(),s.key());
        if(previous!=null) {
            require("PENDING".equals(previous.get("state")),40907);
            return ok(pending());
        }
        require(pending()==null,40907);
        if(user.get("password_hash").toString().isEmpty()) {
            require(user.get("phone_hash")!=null,40100);
            verification.verify(user.get("phone_hash").toString(),"DELETE",input.code());
        } else verifyPassword(user,input.password());
        require(rules.blockers(s.user()).isEmpty(),40906);
        // 只进入人工审核队列；冷静期后仍须重新清账获批，不删除账务历史。
        long requestId=id(), sessionId=current();
        db.update("""
            INSERT INTO usr_delete_request(request_id,user_id,request_key,requested_at,review_after)
            VALUES(?,?,CONCAT(0x00,UNHEX(SHA2(?,256))),UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)+INTERVAL 15 DAY)
            """,requestId,s.user(),s.key());
        // The authenticated action and privacy-version snapshot are evidence, not a new login permission.
        require(db.update("""
            INSERT INTO usr_delete_consent(request_id,user_id,session_id,proof_method,age_status,
                account_updated_at,policy_digest,verified_at)
            SELECT r.request_id,r.user_id,l.session_id,?,u.age_status,u.updated_at,UNHEX(SHA2(p.config_value,256)),r.requested_at
            FROM usr_delete_request r JOIN usr_account u USING(user_id) JOIN usr_login_session l USING(user_id)
              JOIN plat_system_config p ON p.config_key='privacy_version'
            WHERE r.request_id=? AND r.user_id=? AND l.session_id=? AND l.revoked_at IS NULL
              AND l.login_at<=r.requested_at AND l.expires_at>r.requested_at AND u.account_status='ACTIVE'
            """,user.get("password_hash").toString().isEmpty()?"SMS":"PASSWORD",requestId,s.user(),sessionId)==1,40907);
        db.update("""
            UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3)
            WHERE user_id=? AND session_id<>? AND revoked_at IS NULL
            """,s.user(),sessionId);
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
