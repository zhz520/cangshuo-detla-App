package cn.cangshuo.delta;

import java.util.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@Service
class BoosterWallet {
    private final Db db;
    private final Session s;
    private final Trade trade;
    private final boolean isolated;
    private final byte[] key;
    private final SecureRandom random=new SecureRandom();

    BoosterWallet(Db db,Session s,Trade trade,Optional<LocalIsv> local,@Value("${DELTA_PAYEE_KEY:}") String secret){
        this.db=db;this.s=s;this.trade=trade;this.isolated=local.isPresent();
        key=secret.isBlank()?new byte[isolated?32:0]:Base64.getDecoder().decode(secret);
        if(isolated && secret.isBlank())random.nextBytes(key);
    }
    // AES-GCM with per-field context. Ciphertexts cannot be copied to a different recipient/tenant.
    String seal(String context,String text) {
        require(key.length==32,50300);
        byte[] iv=new byte[12];
        random.nextBytes(iv);
        try {
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] b=c.doFinal(text.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(12+b.length).put(iv).put(b).array());
        } catch(GeneralSecurityException e){throw fail(50300);}
    }
    private String open(String context,Object text) {
        require(text!=null && !text.toString().isBlank(),40318);
        require(key.length==32,50300);
        try {
            byte[] b=Base64.getDecoder().decode(text.toString());
            require(b.length>28,40318);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,b,0,12));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(b,12,b.length-12),StandardCharsets.UTF_8);
        }catch(GeneralSecurityException|IllegalArgumentException e){throw fail(40318);}
    }
    private String context(){return s.club()+":"+s.player()+":"+s.user()+":";}
    private void verify(String name,String account) { verify(s.user(),name,account); }
    private void verify(long user,String name,String account) {
        var row=db.find("""
            SELECT real_name_cipher,verified_wechat_cipher FROM usr_account WHERE user_id=?
              AND age_status='ADULT_VERIFIED' AND account_status='ACTIVE' FOR SHARE
            """,user);
        require(row!=null && account.length()>=6 && open("identity:"+user,row.get("real_name_cipher")).equals(name)
            && open("wechat:"+user,row.get("verified_wechat_cipher")).equals(account),40318);
    }
    Map<String,Object> bind(String name,String account) {
        verify(name,account);
        String masked="****"+account.substring(account.length()-4);
        db.update("""
            INSERT INTO player_payee(club_id,player_profile_id,user_id,name_cipher,account_cipher,masked_account)
            VALUES(?,?,?,?,?,?) AS n ON DUPLICATE KEY UPDATE name_cipher=n.name_cipher,
                account_cipher=n.account_cipher,masked_account=n.masked_account
            """,s.club(),s.player(),s.user(),seal(context()+"name",name),seal(context()+"account",account),masked);
        return Map.of("maskedAccount",masked);
    }
    // Called under the profile lock on submission. Frozen balance alone cannot
    // prove there is no older unresolved request from another payment method.
    private boolean pending(long club,long profile) {
        return db.find("""
            SELECT 1 FROM fin_player_withdraw w
            WHERE w.club_id=? AND w.player_profile_id=? AND (
                (w.withdraw_status NOT IN ('SUCCEEDED','PAID','REJECTED','FAILED','CANCELLED')
                 AND NOT (w.withdraw_status='MANUAL_PAID' AND w.payout_method='MANUAL'
                          AND TRIM(w.manual_voucher_private_key)<>''))
                OR EXISTS (SELECT 1 FROM fin_action a WHERE a.club_id=w.club_id AND a.kind='WITHDRAW'
                    AND (a.order_id=w.withdraw_id OR a.biz_no=w.withdraw_no)
                    AND a.state IN ('READY','SENT','UNKNOWN','DISPUTED')))
            LIMIT 1
            """,club,profile)!=null;
    }
    private boolean depositReady(long club,long profile,long required,long paid) {
        if(required<0 || paid<required) return false;
        var deposit=db.find("""
            SELECT d.state, d.amount_cents, f.state confirmation FROM player_deposit d
            LEFT JOIN fin_action f ON f.club_id=d.club_id AND f.action_id=d.payment_action_id
                AND f.kind='DEPOSIT_PAY' AND f.channel='WECHAT_ISV_PS' AND f.biz_no=d.deposit_no
                AND f.amount_cents=d.amount_cents
            WHERE d.club_id=? AND d.active_profile=?
            """,club,profile);
        if(deposit==null) return paid==0;
        return "PAID".equals(deposit.get("state")) && paid==num(deposit,"amount_cents")
            && "SUCCESS".equals(deposit.get("confirmation"));
    }
    // The order payment channel is not proof of automatic payout support.
    // Until a payout provider is available, only the isolated adapter may queue it.
    private boolean autoReady(long club,boolean lock) {
        return isolated && db.find("""
            SELECT 1 FROM club_tenant t JOIN pay_config_version c ON t.club_id=c.club_id
            JOIN club_payment_sub_merchant m ON m.club_id=c.club_id AND m.channel=c.channel AND m.sub_mchid=c.receiver_ref
            WHERE t.club_id=? AND t.wechat_pay_enabled=1 AND t.is_official_demo=0
                AND c.state='ACTIVE' AND c.is_verified=1 AND m.applyment_status='ACTIVE'
            """+(lock?" FOR SHARE":""),club)!=null;
    }
    // Recheck the immutable recipient snapshot before anyone obtains the right
    // to pay. Never copy the account or the identity into a response or audit.
    String authorizePayout(Map<String,Object> w) {
        long club=s.club(),profile=num(w,"player_profile_id"),user=num(w,"player_user_id");
        require(club==num(w,"club_id") && user!=s.user(),40302);
        String aad=club+":"+profile+":"+user+":"+num(w,"withdraw_id")+":";
        String account=open(aad+"account",w.get("payee_account_cipher"));
        verify(user,open(aad+"name",w.get("payee_real_name_cipher")),account);
        var p=lock(club,profile);
        require(!flag(p,"is_official_demo") && "APPROVED".equals(p.get("audit_status"))
            && num(p,"user_id")==user && num(p,"frozen_withdraw_cents")==num(w,"apply_amount_cents")
            && debt(club,profile)==0 && depositReady(club,profile,num(p,"requiredCents"),num(p,"deposit_paid_cents")),40906);
        if("AUTO".equals(w.get("payout_method"))) require(autoReady(club,true),40203);
        return "****"+account.substring(account.length()-4);
    }
    Object withdraw(long amount,boolean manual){
        long club=s.club(),pid=s.player(),wid=id();
        var p=lock(club,pid);
        require(!flag(p,"is_official_demo") && num(p,"user_id")==s.user()
            && amount>=num(p,"minimum_withdraw_cents") && num(p,"withdrawable_cents")>=amount
            && num(p,"frozen_withdraw_cents")==0 && !pending(club,pid) && debt(club,pid)==0
            && depositReady(club,pid,num(p,"requiredCents"),num(p,"deposit_paid_cents")),40906);
        if(!manual) require(autoReady(club,true),40203);
        var payee=db.find("SELECT name_cipher,account_cipher FROM player_payee WHERE club_id=? AND player_profile_id=? AND user_id=? FOR UPDATE",club,pid,s.user());
        require(payee!=null,40318);
        String name=open(context()+"name",payee.get("name_cipher"));
        String account=open(context()+"account",payee.get("account_cipher"));
        verify(name,account);
        require(db.update("""
            UPDATE club_player_profile SET withdrawable_cents=withdrawable_cents-?,frozen_withdraw_cents=frozen_withdraw_cents+?
            WHERE club_id=? AND player_profile_id=? AND frozen_withdraw_cents=0 AND withdrawable_cents>=?
            """,amount,amount,club,pid,amount)==1,40906);
        db.update("""
            INSERT INTO fin_player_withdraw(withdraw_id,club_id,withdraw_no,player_profile_id,player_user_id,apply_amount_cents,
                payee_channel,payee_real_name_cipher,payee_account_cipher,payout_method)
            VALUES(?,?,?,?,?,?,'WECHAT',?,?,?)
            """,wid,club,"W"+wid,pid,s.user(),amount,seal(context()+wid+":name",name),
            seal(context()+wid+":account",account),manual?"MANUAL":"AUTO");
        return Map.of("withdrawId",wid,"status","PENDING_AUDIT");
    }
    private long debt(long club,long pid) {
        return db.number("SELECT COALESCE(SUM(recovery_due_cents),0) FROM player_earning WHERE club_id=? AND player_profile_id=?",club,pid);
    }
    private Map<String,Object> lock(long club,long pid) {
        return db.one("""
            SELECT p.user_id,p.audit_status,p.withdrawable_cents,p.frozen_withdraw_cents,p.deposit_paid_cents,t.is_official_demo,t.minimum_withdraw_cents,
                IF(p.deposit_required_cents<0,t.default_deposit_cents,p.deposit_required_cents) requiredCents
            FROM club_player_profile p JOIN club_tenant t USING(club_id) WHERE p.club_id=? AND p.player_profile_id=? FOR UPDATE
            """,club,pid);
    }
    Object ledger() {
        var data=db.one("""
            SELECT p.withdrawable_cents availableCents,p.pending_settle_cents pendingCents,t.minimum_withdraw_cents minimumWithdrawCents,
              p.frozen_withdraw_cents frozenCents,p.deposit_paid_cents depositPaidCents,w.masked_account maskedAccount,
              IF(p.deposit_required_cents<0,t.default_deposit_cents,p.deposit_required_cents) depositRequiredCents
            FROM club_player_profile p JOIN club_tenant t USING(club_id)
            LEFT JOIN player_payee w USING(club_id,player_profile_id,user_id)
            WHERE p.club_id=? AND p.player_profile_id=?
            """,s.club(),s.player());
        data.put("recoveryCents",debt(s.club(),s.player()));
        data.put("pendingWithdrawal",num(data,"frozenCents")>0 || pending(s.club(),s.player()));
        data.put("autoWithdrawalEnabled",autoReady(s.club(),false));
        data.put("depositReady",depositReady(s.club(),s.player(),num(data,"depositRequiredCents"),num(data,"depositPaidCents")));
        data.put("items",db.list("""
            SELECT o.order_id orderId,o.order_no orderNo,o.product_snapshot_json->>'$.title' title,
              o.completed_at completedAt,e.earned_cents earnedCents,e.recovered_cents recoveredCents,
              e.recovery_due_cents recoveryCents,e.rate_bps shareBps,o.settled_status status
            FROM player_earning e JOIN trd_order o USING(club_id,order_id)
            WHERE e.club_id=? AND e.player_profile_id=? ORDER BY o.completed_at DESC LIMIT 100
            """,s.club(),s.player()));
        data.put("withdrawals",withdrawals());
        data.put("deposit",deposit("current"));
        return data;
    }
    private static final String OWN_WITHDRAWALS="""
        SELECT withdraw_id withdrawId,withdraw_no withdrawNo,apply_amount_cents amountCents,withdraw_status status,
          created_at createdAt,payout_method method,channel_transfer_no transferNo,audit_remark remark,
          (withdraw_status='MANUAL_PAID' AND payout_method='MANUAL' AND manual_voucher_private_key<>'') hasVoucher
        FROM fin_player_withdraw WHERE club_id=? AND player_profile_id=? AND player_user_id=?
        """;
    Object withdrawals() {
        return db.list(OWN_WITHDRAWALS+" ORDER BY created_at DESC LIMIT 100",s.club(),s.player(),s.user());
    }
    Object withdrawal(String id) {
        require(id.matches("W?[1-9][0-9]{0,18}"),40000);
        if(id.startsWith("W")) return db.one(OWN_WITHDRAWALS+" AND withdraw_no=?",s.club(),s.player(),s.user(),id);
        return db.one(OWN_WITHDRAWALS+" AND withdraw_id=?",s.club(),s.player(),s.user(),Long.parseLong(id));
    }
    Object voucher(long wid) {
        return db.one("""
            SELECT m.mime_type mime,m.content image FROM fin_player_withdraw w JOIN media_file m
                ON w.club_id=m.club_id AND CAST(m.media_id AS CHAR)=w.manual_voucher_private_key
            WHERE w.club_id=? AND w.player_profile_id=? AND w.player_user_id=? AND w.withdraw_id=? AND m.withdrawal_id=w.withdraw_id
                AND w.payout_method='MANUAL' AND w.withdraw_status='MANUAL_PAID'
                AND m.scope='WITHDRAW_EVIDENCE' AND m.public_path IS NULL AND m.mime_type IN ('image/png','image/jpeg')
            """,s.club(),s.player(),s.user(),wid);
    }
    Object deposit(String no) {
        var row=db.find("""
            SELECT deposit_no depositId,amount_cents amountCents,state status,refund_no refundId,created_at createdAt
            FROM player_deposit WHERE club_id=? AND player_profile_id=? AND (?='current' OR deposit_no=?)
            ORDER BY (active_profile IS NOT NULL) DESC,created_at DESC LIMIT 1
            """,s.club(),s.player(),no,no);
        require(row!=null || "current".equals(no),40400);
        return row==null?Map.of("status","NONE"):row;
    }
    // No online gateway is enabled yet. Only the isolated local adapter may confirm a deposit.
    Object pay() {
        long club=s.club(),pid=s.player();
        var p=lock(club,pid);
        long cents=num(p,"requiredCents");
        require(isolated && !flag(p,"is_official_demo"),40203);
        require(cents>0 && num(p,"deposit_paid_cents")==0,40907);
        long id=id();
        var cfg=db.find("""
            SELECT c.club_id,c.config_version,c.receiver_ref,? order_id FROM pay_config_version c
            JOIN club_payment_sub_merchant m ON m.club_id=c.club_id AND m.channel=c.channel AND m.sub_mchid=c.receiver_ref
            JOIN club_tenant t ON t.club_id=c.club_id
            WHERE c.club_id=? AND c.state='ACTIVE' AND c.is_verified=1 AND m.applyment_status='ACTIVE'
              AND m.profit_sharing_authorized=1 AND m.ps_circuit_broken=0 AND t.wechat_pay_enabled=1
              AND m.last_ps_check_at>UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE AND m.last_ps_check_at<=UTC_TIMESTAMP(3)
              AND (m.ps_valid_until>UTC_TIMESTAMP(3) OR (m.ps_valid_until IS NULL AND m.ps_serial=0
                  AND NOT EXISTS(SELECT 1 FROM ps_activation a WHERE a.club_id=t.club_id FOR SHARE)))
              AND m.max_profit_sharing_bps BETWEEN 1 AND 10000
              AND m.max_profit_sharing_bps>=COALESCE(t.custom_fee_rate_bps,(SELECT CAST(config_value AS UNSIGNED)
                  FROM plat_system_config WHERE config_key='default_fee_bps' AND config_value REGEXP '^[0-9]{1,5}$' FOR SHARE))
              AND NOT EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=t.club_id FOR SHARE)
              AND NOT EXISTS(SELECT 1 FROM lab_ps_observation r WHERE r.club_id=t.club_id
                  AND r.config_version=c.config_version AND r.serial_no>m.ps_serial FOR SHARE) FOR SHARE
            """,id,club);
        require(cfg!=null,40203);
        String no="DP"+id;
        long action=trade.action(cfg,"DEPOSIT_PAY",no,null,cents,false);
        require(db.find("SELECT 1 FROM fin_action WHERE club_id=? AND action_id=? AND state='SUCCESS'",club,action)!=null,40203);
        db.update("INSERT INTO player_deposit(club_id,player_profile_id,deposit_no,amount_cents,state,payment_action_id) VALUES(?,?,?,?,'PAID',?)",
            club,pid,no,cents,action);
        db.update("UPDATE club_player_profile SET deposit_paid_cents=? WHERE club_id=? AND player_profile_id=?",cents,club,pid);
        return deposit(no);
    }
    private void clear(long club,long pid) {
        require(debt(club,pid)==0 && db.find("""
            SELECT 1 FROM order_player p JOIN trd_order o USING(club_id,order_id)
            LEFT JOIN order_complaint c USING(club_id,order_id)
            WHERE p.club_id=? AND p.player_profile_id=? AND
             (o.order_status IN ('SERVING','WAIT_CONFIRM') OR o.settled_status='PENDING' OR c.state IN ('OPEN','APPEALED'))
            LIMIT 1 FOR UPDATE
            """,club,pid)==null,40906);
    }
    Object refund(String no) {
        long club=s.club(),pid=s.player();
        var p=lock(club,pid);
        require(!flag(p,"is_official_demo") && num(p,"deposit_paid_cents")>0 && num(p,"frozen_withdraw_cents")==0
            && !pending(club,pid),40906);
        clear(club,pid);
        String rid="DR"+id();
        require(db.update("""
            UPDATE player_deposit SET state='WAIT_AUDIT',refund_no=?,reviewed_by=NULL
              WHERE club_id=? AND player_profile_id=? AND deposit_no=? AND state='PAID' AND payment_action_id IS NOT NULL AND amount_cents=?
            """,rid,club,pid,no,p.get("deposit_paid_cents"))==1,40907);
        return deposit(no);
    }
    Object cancel(String refundId) {
        lock(s.club(),s.player());
        require(db.update("""
            UPDATE player_deposit SET state='PAID',refund_no=NULL WHERE club_id=? AND player_profile_id=? AND refund_no=? AND state='WAIT_AUDIT'
            """,s.club(),s.player(),refundId)==1,40907);
        return deposit("current");
    }
    Object reviewDeposit(long club,String no,long reviewer,boolean approve) {
        require(club==s.club(),40301);
        long pid=num(db.one("SELECT player_profile_id FROM player_deposit WHERE club_id=? AND deposit_no=?",club,no),"player_profile_id");
        var p=lock(club,pid);
        require(num(p,"user_id")!=reviewer,40302);
        var paid=db.one("""
            SELECT f.club_id,f.order_id,f.config_version,f.receiver_ref,f.amount_cents,d.refund_no FROM player_deposit d
            JOIN fin_action f ON d.club_id=f.club_id AND d.payment_action_id=f.action_id AND d.deposit_no=f.biz_no
            WHERE d.club_id=? AND d.deposit_no=? AND d.state='WAIT_AUDIT' AND d.amount_cents=f.amount_cents
              AND f.state='SUCCESS' AND f.kind='DEPOSIT_PAY' AND f.channel='WECHAT_ISV_PS' FOR UPDATE
            """,club,no);
        Long action=null;
        if(approve) {
            require(isolated && !flag(p,"is_official_demo"),40203);
            clear(club,pid);
            require(num(p,"frozen_withdraw_cents")==0 && num(p,"deposit_paid_cents")==num(paid,"amount_cents"),40906);
            action=trade.action(paid,"DEPOSIT_REFUND",paid.get("refund_no").toString(),no,num(paid,"amount_cents"),false);
            require(db.find("SELECT 1 FROM fin_action WHERE club_id=? AND action_id=? AND state='SUCCESS'",club,action)!=null,40203);
            db.update("UPDATE club_player_profile SET deposit_paid_cents=0,work_duty_status='OFF_DUTY' WHERE club_id=? AND player_profile_id=?",club,pid);
        }
        db.update("UPDATE player_deposit SET state=?,reviewed_by=?,refund_action_id=? WHERE club_id=? AND deposit_no=?",
            approve?"REFUNDED":"PAID",reviewer,action,club,no);
        return Map.of("depositId",no,"status",approve?"REFUNDED":"PAID");
    }
}
