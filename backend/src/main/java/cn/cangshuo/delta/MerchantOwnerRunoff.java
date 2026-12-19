package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

/** Owner consent only. Never closes the tenant, alters payment visibility or bypasses final reconciliation. */
@RestController
@RequestMapping("/merchant-api/v1/web/closure-ticket")
class MerchantOwnerRunoff {
    private final Db db;
    private final Session session;
    private final Tokens tokens;
    private final Writes writes;
    private final AccountSecrets secrets;
    private final boolean isolatedWrites;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();
    private final Map<Long,Attempt> attempts=new HashMap<>();
    MerchantOwnerRunoff(Db db,Session session,Tokens tokens,Writes writes,AccountSecrets secrets,
                        @Value("${delta.lifecycle.owner-runoff-isolated-writes:false}") boolean isolatedWrites) {
        this.db=db;this.session=session;this.tokens=tokens;this.writes=writes;this.secrets=secrets;
        this.isolatedWrites=isolatedWrites;
    }

    private record Attempt(long expiry,int count) {}
    private synchronized void attempt(long account) {
        long now=System.nanoTime();
        var current=attempts.get(account);
        if(current!=null && current.expiry()-now>0) {
            require(current.count()<8,42900);
            attempts.put(account,new Attempt(current.expiry(),current.count()+1));
        } else {
            attempts.values().removeIf(a->a.expiry()-now<=0);
            require(attempts.size()<8192,42900);
            attempts.put(account,new Attempt(now+300_000_000_000L,1));
        }
    }
    private record Owner(long club,long user,long staff,long session,long revision,String passwordHash) {
        @Override public String toString(){return "[verified merchant owner]";}
    }
    private Owner owner(HttpServletRequest req,boolean writing) {
        long club=session.club(),uid=session.user(),staff=session.staff();
        require(club>1 && "MERCHANT_WEB".equals(session.client())
            && Boolean.TRUE.equals(req.getAttribute(MerchantWebAuth.VERIFIED))
            && Long.toString(club).equals(req.getHeader("X-Club-Id")),40302);
        var auth=tokens.verified(MerchantWebAuth.authorization(req),true);
        require(auth.userId()==uid,40100);
        var account=db.find("""
            SELECT password_hash FROM usr_account WHERE user_id=? AND account_status='ACTIVE'
              AND age_status='ADULT_VERIFIED' AND NOT EXISTS(SELECT 1 FROM usr_delete_request WHERE pending_user_id=?)
            """+(writing?" FOR UPDATE":" FOR SHARE"),uid,uid);
        require(account!=null,40302);
        var tenant=db.find("""
            SELECT t.lifecycle_revision FROM club_tenant t JOIN club_staff s USING(club_id)
            JOIN club_member_binding mb USING(club_id,user_id)
            WHERE t.club_id=? AND t.owner_user_id=s.user_id AND s.user_id=? AND s.staff_id=?
              AND t.club_status='ACTIVE' AND t.is_official_demo=0
              AND s.staff_status='ACTIVE' AND s.is_super_manager=1 AND mb.member_status='JOINED'
              AND EXISTS(SELECT 1 FROM club_staff_role_rel x JOIN club_role r USING(club_id,role_id)
                WHERE x.club_id=s.club_id AND x.staff_id=s.staff_id
                  AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('rbac.manage')))
            """+(writing?" FOR UPDATE":" FOR SHARE"),club,uid,staff);
        require(tenant!=null,40302);
        require(db.find("""
            SELECT 1 FROM usr_login_session WHERE session_id=? AND user_id=?
              AND client_type='MERCHANT_WEB' AND login_method='PASSWORD'
              AND revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3) FOR SHARE
            """,auth.sessionId(),uid)!=null,40100);
        return new Owner(club,uid,staff,auth.sessionId(),num(tenant,"lifecycle_revision"),
            Objects.toString(account.get("password_hash"),""));
    }
    private Map<String,Object> latest(long club) {
        return db.find("""
            SELECT q.ticket_id,q.requested_at,q.reason_cipher,a.action,a.receipt_mac,a.owner_user_id,a.staff_id,
              a.session_id,a.lifecycle_revision,LOWER(HEX(a.revision_digest)) digest,LOWER(HEX(a.key_digest)) write_key,
              q.requested_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 2 DAY AND UTC_TIMESTAMP(3) live,
              a.decided_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE AND UTC_TIMESTAMP(3) consent_live
            FROM plat_lc_runoff_ticket q LEFT JOIN plat_lc_owner_response a USING(club_id,ticket_id)
            WHERE q.club_id=? ORDER BY q.ticket_id DESC LIMIT 1 FOR SHARE
            """,club);
    }
    private String revision(Owner o,Map<String,Object> ticket) {
        return HexFormat.of().formatHex(secrets.mac("merchant-runoff-review-v1",
            o.club()+":"+o.user()+":"+o.staff()+":"+o.session()+":"+o.revision()+":"+num(ticket,"ticket_id")));
    }

    @GetMapping @Access(value=MERCHANT,permission="rbac.manage")
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Api<?> ticket(HttpServletRequest req,HttpServletResponse res) {
        res.setHeader("Cache-Control","no-store, private");
        var o=owner(req,false);
        if(db.find("SELECT 1 FROM gov_close_request WHERE club_id=? FOR SHARE",o.club())!=null)
            return ok(Map.of("status","SETTLING"));
        if(db.find("SELECT 1 FROM plat_lc_owner_order_stop WHERE club_id=? FOR SHARE",o.club())!=null)
            return ok(Map.of("status","NEW_ORDERS_PAUSED"));
        var t=latest(o.club());
        if(t==null)return ok(Map.of("status","NONE"));
        if(!secrets.configured())return ok(Map.of("status","NOT_VERIFIABLE"));
        if(t.get("action")!=null) {
            String action=t.get("action").toString();
            if(!Set.of("ACCEPT","DECLINE").contains(action) || num(t,"owner_user_id")!=o.user()
                || num(t,"lifecycle_revision")!=o.revision() || !matchingReceipt(secrets,o.club(),t))
                return ok(Map.of("status","NOT_VERIFIABLE"));
            if("ACCEPT".equals(action))return ok(Map.of("status",flag(t,"live") && flag(t,"consent_live")
                ?"PENDING_VERIFIED_OWNER":"EXPIRED"));
            return ok(Map.of("status","DECLINED"));
        }
        if(!flag(t,"live"))return ok(Map.of("status","EXPIRED"));
        try {
            String reason=secrets.decrypt("platform-runoff:"+o.club(),t.get("reason_cipher").toString());
            return ok(Map.of("status","PENDING_OWNER","ticketId",Long.toString(num(t,"ticket_id")),
                "revision",revision(o,t),"reason",reason));
        } catch(GeneralSecurityException|IllegalArgumentException invalid){throw fail(50300);}
    }
    record Consent(@NotNull @Pattern(regexp="ACCEPT|DECLINE") String action,
                   @NotNull Boolean stopNewOrders,
                   @NotNull @Pattern(regexp="[a-f0-9]{64}") String revision,
                   @NotBlank @Size(max=72) String currentPassword) {
        @Override public String toString(){return "[owner runoff consent]";}
    }

    static byte[] receiptMac(AccountSecrets secrets,long club,long ticket,long user,long staff,long session,long revision,
                              String action,String inspected,String keyDigest) {
        return secrets.mac("merchant-runoff-receipt-v1",club+":"+ticket+":"+user+":"+staff+":"+session+
            ":"+revision+":"+action+":"+inspected+":"+keyDigest);
    }
    private static boolean matchingReceipt(AccountSecrets secrets,long club,Map<String,Object> receipt) {
        var expected=receiptMac(secrets,club,num(receipt,"ticket_id"),num(receipt,"owner_user_id"),num(receipt,"staff_id"),
            num(receipt,"session_id"),num(receipt,"lifecycle_revision"),receipt.get("action").toString(),
            receipt.get("digest").toString(),receipt.get("write_key").toString());
        return MessageDigest.isEqual(expected,(byte[])receipt.get("receipt_mac"));
    }
    static boolean authenticPendingConsent(Db db,AccountSecrets secrets,long club,long ticket) {
        if(!secrets.configured())return false;
        var row=db.find("""
            SELECT a.receipt_mac,a.ticket_id,a.owner_user_id,a.staff_id,a.session_id,a.lifecycle_revision,a.action,
              LOWER(HEX(a.revision_digest)) digest,LOWER(HEX(a.key_digest)) write_key
            FROM plat_lc_owner_response a JOIN club_tenant t USING(club_id)
            WHERE a.club_id=? AND a.ticket_id=? AND a.action='ACCEPT' AND a.owner_user_id=t.owner_user_id
              AND a.lifecycle_revision=t.lifecycle_revision FOR SHARE
            """,club,ticket);
        return row!=null && matchingReceipt(secrets,club,row);
    }
    static void verifyReceipt(Db db,AccountSecrets secrets,long club) {
        var receipt=db.find("""
            SELECT c.request_source,c.key_digest,r.receipt_mac,r.ticket_id,r.owner_user_id,r.staff_id,
              r.session_id,r.lifecycle_revision,r.action,LOWER(HEX(r.revision_digest)) digest,
              LOWER(HEX(r.key_digest)) write_key
            FROM gov_close_request c LEFT JOIN plat_lc_owner_response r
              ON r.club_id=c.club_id AND r.ticket_id=c.owner_ticket_id AND r.owner_user_id=c.owner_user_id
            WHERE c.club_id=? FOR SHARE
            """,club);
        if(receipt==null || "OWNER_DIRECT".equals(receipt.get("request_source")))return;
        require("OWNER_WEB".equals(receipt.get("request_source")) && "ACCEPT".equals(receipt.get("action")),40907);
        require(matchingReceipt(secrets,club,receipt)
            && MessageDigest.isEqual((byte[])receipt.get("receipt_mac"),(byte[])receipt.get("key_digest")),40907);
    }

    @PostMapping("/decision") @Access(value=MERCHANT,permission="rbac.manage",write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> decide(@RequestBody @Valid Consent c,HttpServletRequest req,HttpServletResponse res) {
        res.setHeader("Cache-Control","no-store, private");
        boolean accept="ACCEPT".equals(c.action());
        require(accept==c.stopNewOrders(),40000);
        var o=owner(req,true);
        attempt(o.user());
        require(c.currentPassword().getBytes(StandardCharsets.UTF_8).length<=72
            && !o.passwordHash().isBlank() && passwords.matches(c.currentPassword(),o.passwordHash()),40100);
        // Never serialize the credential to an idempotency record. Recheck the live owner, session
        // and password before Writes can return an existing response, even on a retry.
        return writes.run(List.of(c.action(),c.revision(),c.stopNewOrders(),o.session(),o.revision()),()->{
            require(db.find("SELECT 1 FROM plat_lc_owner_order_stop WHERE club_id=? FOR SHARE",o.club())==null,40907);
            var t=latest(o.club());
            require(t!=null && t.get("action")==null && flag(t,"live") && revision(o,t).equals(c.revision()),40907);
            require(db.find("SELECT 1 FROM gov_close_request WHERE club_id=? FOR SHARE",o.club())==null,40907);
            long ticketId=num(t,"ticket_id");
            byte[] receipt=receiptMac(secrets,o.club(),ticketId,o.user(),o.staff(),o.session(),o.revision(),
                c.action(),c.revision(),sha(session.key()));
            require(db.update("""
                INSERT INTO plat_lc_owner_response(club_id,ticket_id,owner_user_id,staff_id,session_id,
                  lifecycle_revision,action,revision_digest,key_digest,receipt_mac)
                VALUES(?,?,?,?,?,?,?,UNHEX(?),UNHEX(?),?)
                """,o.club(),ticketId,o.user(),o.staff(),o.session(),o.revision(),c.action(),c.revision(),
                sha(session.key()),receipt)==1,40907);
            // Enabled only for an explicitly opted-in loopback *_test/*_dev transaction.
            // There is no production writer or switch in this service; a consent is not a stop order.
            boolean simulatedEffective=accept && isolatedWrites && db.isolated(true);
            if(simulatedEffective)require(db.update("""
                INSERT INTO gov_close_request(club_id,owner_user_id,key_digest,requested_at,request_source,owner_ticket_id)
                VALUES(?,?,?,UTC_TIMESTAMP(3),'OWNER_WEB',?)
                """,o.club(),o.user(),receipt,ticketId)==1,40907);
            return Map.of("status",simulatedEffective?"SETTLING":accept?"PENDING_VERIFIED_OWNER":"DECLINED","ticketId",Long.toString(ticketId));
        });
    }
}
