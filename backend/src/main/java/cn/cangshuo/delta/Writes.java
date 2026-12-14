package cn.cangshuo.delta;

import java.util.*;
import java.util.function.Supplier;
import java.security.MessageDigest;
import com.fasterxml.jackson.databind.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.Api.*;

@Service
class Writes {
    private final Session s;
    private final Db db;
    private final ObjectMapper json;
    private final Gateway gateway;
    Writes(Session s,Db db,ObjectMapper json,Gateway gateway) {
        this.gateway=gateway;
        this.s=s; this.db=db; this.json=json.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }
    // 先锁账号，再锁目标店/业务行。幂等记录和业务变更在同一提交中可见。
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Api<?> run(Object input,Supplier<Object> work) { return run(s::club,input,work); }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Api<?> run(Supplier<Long> target,Object input,Supplier<Object> work) {
        require(db.find("SELECT 1 FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR UPDATE",s.user())!=null,40100);
        gateway.recheckWrite(s.user());
        long club=target.get();
        s.bind(club);
        if(s.access()!=null) {
            if(s.access().value()==Access.Scope.MERCHANT && "withdraw.approve".equals(s.access().permission()))
                lockWithdrawalGrant(club);
            if(s.access().value()==Access.Scope.MERCHANT && DemoController.FINAL_REFUND.equals(s.access().permission()))
                DemoController.lockFinalGrant(db,s);
            try { gateway.authorize(s.access(),club,s.user()); }
            catch(Api.Failure denied){throw denied;}
            catch(Exception e){throw new IllegalStateException(e);}
        }
        String key=s.key();
        byte[] hash;
        try { hash=MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(s.client(),input))); }
        catch(Exception e) { throw new IllegalStateException(e); }
        var previous=db.find("""
            SELECT request_hash,result_json FROM api_idempotency
            WHERE club_id=? AND user_id=? AND operation=? AND request_key=? FOR UPDATE
            """,club,s.user(),s.operation(),key);
        if(previous!=null) {
            require(Arrays.equals(hash,(byte[])previous.get("request_hash")),40900);
            try { return ok(json.readTree(previous.get("result_json").toString())); }
            catch(Exception e) { throw new IllegalStateException(e); }
        }
        Object result=work.get();
        String encoded;
        try { encoded=json.writeValueAsString(result); } catch(Exception e) { throw new IllegalStateException(e); }
        db.update("""
            INSERT INTO api_idempotency(club_id,user_id,operation,request_key,request_hash,result_json)
            VALUES(?,?,?,?,?,?)
            """,club,s.user(),s.operation(),key,hash,encoded);
        return ok(result);
    }

    // Follow the role editor's lock order. A gateway snapshot taken before an
    // in-flight revocation must not authorise a payout, approval or even a replay.
    private void lockWithdrawalGrant(long club) {
        require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' FOR UPDATE",club)!=null,40302);
        require(db.find("""
            SELECT r.role_id FROM club_staff st JOIN club_staff_role_rel sr USING(club_id,staff_id)
            JOIN club_role r USING(club_id,role_id)
            WHERE st.club_id=? AND st.user_id=? AND st.staff_id=? AND st.staff_status='ACTIVE'
              AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('withdraw.approve'))
            ORDER BY r.role_id LIMIT 1 FOR UPDATE
            """,club,s.user(),s.staff())!=null,40302);
    }
}
