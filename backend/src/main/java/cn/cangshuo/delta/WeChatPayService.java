package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpHeaders;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import static cn.cangshuo.delta.WeChatPayProvider.*;
import static cn.cangshuo.delta.WeChatAppPayments.*;
import static cn.cangshuo.delta.WeChatV3.require;
import static cn.cangshuo.delta.Db.*;

/** Explicit isolated route. POST belongs to the committing request only.
 * All other callers get a DB cursor; callbacks and scheduled recovery query
 * the original partner order number outside the transaction. */
@Service
@Profile("local & !prod")
@ConditionalOnProperty(name="delta.wx-sandbox",havingValue="true")
class WeChatPayService {
    private final Db db;
    private final Trade trade;
    private final Gateway gateway;
    private final Writes writes;
    private final Session session;
    private final WeChatPayProvider route;
    private final WeChatAppJournal journal;
    private final WeChatAppReconciliation resolver;
    private final TransactionTemplate tx;
    private final long club;
    private final long version;

    WeChatPayService(Db db,Trade trade,Writes writes,Session session,Gateway gateway,WeChatPayProvider route,
                     PlatformTransactionManager manager) {
        this.gateway=gateway;
        this.db=db; this.trade=trade; this.writes=writes; this.session=session; this.route=route;
        club=route.profile().club();
        version=route.profile().version();
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        journal=new WeChatAppJournal(db,route.profile(),new WeChatAppPayments(route.wire(),route.app(),route.notifyUrl()),manager);
        resolver=new WeChatAppReconciliation(db,route.profile(),route.app(),route.wire(),manager);
    }

    private record Send(Group group,List<String> titles) {}
    private void isolated() {
        require(!TransactionSynchronizationManager.isActualTransactionActive() && db.isolated(false));
    }

    Api<?> prepay(TradeController.Prepay input) {
        isolated();
        Api.require(session.club()==club && trade.channel()==route,40203);
        AtomicReference<Send> original=new AtomicReference<>();
        var cached=writes.run(input,()->{
            Api.require(db.isolated(true),40203);
            var orders=WeChatPayStatus.basket(db,club,session.user(),input.orderId(),input.batchId(),true);
            Api.require((orders.size()>1)==(input.batchId()!=null),40907);
            if(orders.stream().anyMatch(r->!flag(r,"available"))) {
                var previous=trade.status(null,num(orders.getFirst(),"order_id"));
                Api.require("PENDING_CONFIRM".equals(previous.get("attemptState"))
                    && !flag(previous,"reviewRequired") && !flag(previous,"localConfirmation")
                    && WeChatPayStatus.ids(orders).equals(previous.get("orderIds"))
                    && db.find("""
                        SELECT 1 FROM wx_pay_member m JOIN wx_app_attempt a USING(club_id,action_id)
                        WHERE m.club_id=? AND BINARY a.attempt_no=BINARY ? AND a.config_version=?
                        """,club,previous.get("paymentAttemptId"),version)!=null,40907);
                return previous;
            }
            var attempts=new ArrayList<Attempt>();
            var titles=new ArrayList<String>();
            long total=0,expiry=Long.MAX_VALUE;
            for(var row:orders) {
                long order=num(row,"order_id");
                var attempt=trade.reserve(order);
                long action=db.number("""
                    SELECT action_id FROM payment_attempt WHERE club_id=? AND order_id=? AND attempt_no=?
                      AND state='PENDING_CONFIRM' FOR UPDATE
                    """,club,order,attempt.get("paymentAttemptId"));
                var a=journal.prepare(action);
                attempts.add(a);
                titles.add(journal.ready(a));
                total=Math.addExact(total,a.amountCents());
                expiry=Math.min(expiry,a.expiresAt());
            }
            Api.require(total<=Integer.MAX_VALUE,40000);
            String number=input.batchId()==null?attempts.getFirst().attemptNo():"C"+id();
            Group group=new Group(number,input.batchId(),attempts,total,expiry);
            db.update("""
                INSERT INTO wx_pay_group(club_id,group_no,batch_id,buyer_id,config_version,sp_mchid,
                    member_count,total_cents,expires_at_s,state,next_check_at)
                VALUES(?,?,?,?,?,?,?,?,?,'SENDING',UTC_TIMESTAMP(3)+INTERVAL 30 SECOND)
                """,club,number,input.batchId(),session.user(),version,route.profile().spMerchant(),
                attempts.size(),total,expiry);
            for(var a:attempts) {
                db.update("INSERT INTO wx_pay_member(club_id,group_no,sp_mchid,action_id,order_id) VALUES(?,?,?,?,?)",
                    club,number,a.spMerchant(),a.actionId(),a.orderId());
                require(db.update("""
                    UPDATE wx_app_dispatch SET state='SENDING',revision=revision+1,next_check_at=UTC_TIMESTAMP(3)+INTERVAL 30 SECOND
                    WHERE club_id=? AND action_id=? AND state='READY'
                    """,club,a.actionId())==1);
            }
            original.set(new Send(group,List.copyOf(titles)));
            return trade.status(group.first().attemptNo(),null);
        });

        // Writes.run persists only a cursor; no signature, prepay_id or nonce.
        Send send=original.get();
        if(send==null) {
            String cursor=cached.data() instanceof JsonNode node?node.path("paymentAttemptId").asText()
                :(String)((Map<?,?>)cached.data()).get("paymentAttemptId");
            return Api.ok(trade.status(cursor,null));
        }
        isolated();
        var group=send.group();
        Launch launch=null;
        try {
            var reply=route.prepay(group,send.titles());
            var denied=new AtomicReference<Api.Failure>();
            launch=tx.execute(status->release(group,reply,denied));
            // A denied buyer cannot see the SDK token. The partner's prepay
            // fingerprint still belongs to this original group after commit.
            if(denied.get()!=null) throw denied.get();
        } catch(WeChatV3.Unconfirmed unknown) {
            // SENDING is already query-only; a lost response cannot authorize another POST.
        }
        var result=trade.status(group.first().attemptNo(),null);
        if(launch!=null && !flag(result,"reviewRequired") && "PENDING_CONFIRM".equals(result.get("attemptState")))
            result.put("wxPay",launch);
        return Api.ok(result);
    }

    private Map<String,Object> lock(String number) {
        require(db.isolated(true));
        return db.one("""
            SELECT *,next_check_at<=UTC_TIMESTAMP(3) due FROM wx_pay_group
            WHERE club_id=? AND group_no=? AND config_version=? AND sp_mchid=? FOR UPDATE
            """,club,number,version,route.profile().spMerchant());
    }

    private Group snapshot(Map<String,Object> row) {
        String number=(String)row.get("group_no");
        List<Attempt> children=new ArrayList<>();
        for(var item:db.list("SELECT order_id,action_id FROM wx_pay_member WHERE club_id=? AND group_no=? ORDER BY order_id LIMIT 31",
            club,number)) {
            var a=journal.snapshot(num(item,"action_id"));
            require(a!=null && a.orderId()==num(item,"order_id") && a.buyerId()==num(row,"buyer_id"));
            children.add(a);
        }
        require(children.size()==num(row,"member_count"));
        return new Group(number,row.get("batch_id")==null?null:num(row,"batch_id"),children,
            num(row,"total_cents"),num(row,"expires_at_s"));
    }

    private boolean clean(Group group) {
        for(var a:group.items()) {
            if(db.find("""
                SELECT 1 FROM wx_app_attempt x JOIN wx_app_dispatch d USING(club_id,action_id)
                LEFT JOIN wx_app_review r USING(club_id,action_id)
                WHERE x.club_id=? AND x.order_id=? AND (r.action_id IS NOT NULL OR d.state='REVIEW')
                LIMIT 1 FOR SHARE
                """,club,a.orderId())!=null) return false;
        }
        return true;
    }

    private Launch release(Group group,WeChatAppPayments.Prepay reply,AtomicReference<Api.Failure> denied) {
        var row=lock(group.number());
        try {
            db.update("INSERT INTO wx_app_prepay_owner(prepay_digest,club_id,action_id) VALUES(UNHEX(?),?,?)",
                reply.fingerprint(),club,group.first().actionId());
        } catch(DuplicateKeyException duplicate) {
            hold(group,reply.fingerprint());
            return null;
        }
        if(!"SENDING".equals(row.get("state")) || flag(row,"due")) return null;
        try {
            require(group.equals(snapshot(row)) && clean(group));
            for(var item:group.items()) journal.ready(item);
            var launch=reply.signFor(group.first());
            try { gateway.recheckPayLaunch(group.first().buyerId(),club); }
            catch(Api.Failure revoked) { denied.set(revoked); return null; }
            if(db.update("""
                UPDATE wx_pay_group SET state='WAIT_QUERY',next_check_at=UTC_TIMESTAMP(3)+INTERVAL 30 SECOND
                WHERE club_id=? AND group_no=? AND state='SENDING' AND next_check_at>UTC_TIMESTAMP(3)
                  AND UTC_TIMESTAMP(3)<TIMESTAMPADD(SECOND,expires_at_s,'1970-01-01 00:00:00')
                  AND NOT EXISTS(SELECT 1 FROM wx_pay_event e WHERE e.club_id=? AND e.group_no=?)
                """,club,group.number(),club,group.number())!=1) return null;
            for(var item:group.items()) require(db.update("""
                UPDATE wx_app_dispatch SET revision=revision+1,state='WAIT_QUERY',next_check_at=UTC_TIMESTAMP(3)+INTERVAL 30 SECOND
                WHERE club_id=? AND action_id=? AND state='SENDING'
                """,club,item.actionId())==1);
            return launch;
        } catch(WeChatV3.Unconfirmed mismatch) {
            hold(group,reply.fingerprint());
            return null;
        }
    }

    private void hold(Group group,String digest) {
        if("REVIEW".equals(lock(group.number()).get("state"))) return;
        db.update("UPDATE wx_pay_group SET state='REVIEW',conflict_digest=UNHEX(?),next_check_at=NULL WHERE club_id=? AND group_no=?",
            digest,club,group.number());
        for(var a:group.items()) {
            db.update("""
                UPDATE wx_app_dispatch SET revision=revision+1,state='REVIEW',next_check_at=NULL,
                    conflict_digest=COALESCE(conflict_digest,UNHEX(?)) WHERE club_id=? AND action_id=?
                """,digest,club,a.actionId());
            db.update("""
                INSERT INTO wx_app_review(club_id,action_id,reason,conflict_digest)
                SELECT ?,?,'CONFLICT',UNHEX(?) WHERE NOT EXISTS (
                    SELECT 1 FROM wx_app_review WHERE club_id=? AND action_id=?)
                """,club,a.actionId(),digest,club,a.actionId());
        }
    }

    private Map<String,Object> event(String number) {
        return db.find("""
            SELECT event_id,LOWER(HEX(body_digest)) body,LOWER(HEX(signature_digest)) signature,
                   LOWER(HEX(result_digest)) fingerprint
            FROM wx_pay_event WHERE club_id=? AND group_no=? ORDER BY received_at,event_id LIMIT 1
            """,club,number);
    }

    void notice(HttpHeaders headers,byte[] bytes) {
        isolated();
        Event verified=route.authenticate(headers,bytes);
        var group=tx.execute(status->{
            var row=lock(verified.groupNo());
            var owner=snapshot(row);
            var result=route.inspect(owner,verified.payload(),verified.proof());
            var previous=event(owner.number());
            var existing=db.find("SELECT LOWER(HEX(result_digest)) fingerprint FROM wx_pay_proof WHERE club_id=? AND group_no=?",
                club,owner.number());
            try {
                db.update("""
                    INSERT INTO wx_pay_event(club_id,group_no,sp_mchid,event_id,body_digest,signature_digest,result_digest)
                    VALUES(?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?))
                    """,club,owner.number(),route.profile().spMerchant(),verified.eventId(),
                    verified.proof().body(),verified.proof().signature(),result.fingerprint());
            } catch(DuplicateKeyException replay) {
                if(db.find("""
                    SELECT 1 FROM wx_pay_event WHERE club_id=? AND group_no=? AND sp_mchid=? AND event_id=?
                     AND result_digest=UNHEX(?) FOR SHARE
                    """,club,owner.number(),route.profile().spMerchant(),verified.eventId(),result.fingerprint())==null)
                    hold(owner,verified.proof().body());
                return null;
            }
            if(!"PAID".equals(result.state()) || contradictsObservation(owner,result)
                || (previous!=null && !previous.get("fingerprint").equals(result.fingerprint()))
                || (existing!=null && !existing.get("fingerprint").equals(result.fingerprint()))) {
                hold(owner,verified.proof().body());
                return null;
            }
            if(existing!=null || "REVIEW".equals(row.get("state")) || previous!=null) return null;
            return owner;
        });
        if(group!=null) query(group);
    }

    void recoverDue() {
        isolated();
        for(var due:db.list("""
            SELECT group_no FROM wx_pay_group WHERE club_id=? AND config_version=? AND sp_mchid=?
             AND next_check_at<=UTC_TIMESTAMP(3) ORDER BY next_check_at LIMIT 50
            """,club,version,route.profile().spMerchant())) {
            var group=tx.execute(status->{
                var row=lock((String)due.get("group_no"));
                if(!flag(row,"due")) return null;
                db.update("""
                    UPDATE wx_pay_group SET state='WAIT_QUERY',next_check_at=UTC_TIMESTAMP(3)+INTERVAL 30 SECOND
                    WHERE club_id=? AND group_no=?
                    """,club,row.get("group_no"));
                return snapshot(row);
            });
            if(group!=null) query(group);
        }
    }

    private boolean contradictsObservation(Group group,Result result) {
        return db.find("""
            SELECT 1 FROM wx_pay_observation WHERE club_id=? AND group_no=?
              AND (result_digest<>UNHEX(?) OR outcome<>?) LIMIT 1
            """,club,group.number(),result.fingerprint(),result.state())!=null;
    }

    // REQUIRES_NEW after *each* authenticated GET. A transport failure, a JVM
    // restart, stale freshness window or a later posting rollback must never
    // erase the first terminal observation. All writers lock the same group.
    private boolean observe(Group group,Result result) {
        return Boolean.TRUE.equals(tx.execute(status->{
            var row=lock(group.number());
            var signature=result.proof();
            if(result.terminal()) {
                try {
                    db.update("""
                        INSERT INTO wx_pay_observation(club_id,group_no,outcome,result_digest,signature_digest,
                            nonce_digest,transcript_digest,body_digest,signed_s,child_evidence)
                        VALUES(?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),?,?)
                        """,club,group.number(),result.state(),result.fingerprint(),signature.signature(),
                        signature.nonce(),signature.transcript(),signature.body(),signature.signed(),Checkout.json(result.lines()));
                } catch(DuplicateKeyException repeatedSignature) {
                    // A reused signed GET cannot count as fresh confirmation.
                    hold(group,signature.body());
                    return false;
                }
            }
            if("REVIEW".equals(row.get("state"))) return false;
            var notice=event(group.number());
            if("REVIEW".equals(result.state()) || contradictsObservation(group,result)
                || (notice!=null && !notice.get("fingerprint").equals(result.fingerprint()))
                || db.find("""
                    SELECT 1 FROM wx_pay_proof WHERE club_id=? AND group_no=?
                      AND (result_digest<>UNHEX(?) OR outcome<>?)
                    """,club,group.number(),result.fingerprint(),result.state())!=null) {
                hold(group,signature.body());
                return false;
            }
            return true;
        }));
    }

    private void query(Group group) {
        isolated();
        try {
            Result first=route.query(group);
            if(!observe(group,first)) return;
            if(!first.terminal()) {
                // Never close on a timeout, a USERPAYING reply, an existing
                // payment notice or a status that does not cover every child.
                if("NOTPAY".equals(first.state()) && route.wire().now()>=group.expires()
                    && Boolean.TRUE.equals(tx.execute(status->claimClose(group)))) route.close(group);
                return;
            }
            Result second=route.query(group);
            if(!observe(group,second)) return;
            tx.executeWithoutResult(status->decide(group,first,second));
        } catch(WeChatV3.Unconfirmed unknown) {
            // Retry only GET. The POST and close claims survive every failure.
        } catch(DuplicateKeyException conflict) {
            // A transaction, signature or immutable posting already belongs to a different action.
            tx.executeWithoutResult(status->hold(group,group.first().binding()));
        }
    }

    private boolean claimClose(Group group) {
        var row=lock(group.number());
        if(!"WAIT_QUERY".equals(row.get("state")) || flag(row,"close_claimed") || event(group.number())!=null
            || db.find("SELECT 1 FROM wx_pay_observation WHERE club_id=? AND group_no=? LIMIT 1",club,group.number())!=null
            || !group.equals(snapshot(row)) || !clean(group)) return false;
        return db.update("""
            UPDATE wx_pay_group SET close_claimed=1 WHERE club_id=? AND group_no=? AND close_claimed=0
              AND UTC_TIMESTAMP(3)>=TIMESTAMPADD(SECOND,expires_at_s,'1970-01-01 00:00:00')
            """,club,group.number())==1;
    }

    private void decide(Group group,Result first,Result second) {
        var row=lock(group.number());
        if("REVIEW".equals(row.get("state"))) return;
        var notice=event(group.number());
        var proof=db.find("SELECT LOWER(HEX(result_digest)) fingerprint FROM wx_pay_proof WHERE club_id=? AND group_no=?",
            club,group.number());
        if(!second.terminal() || !second.proof().independent(first.proof()) || !first.fingerprint().equals(second.fingerprint())
            || contradictsObservation(group,first) || db.number("""
                SELECT COUNT(*) FROM wx_pay_observation WHERE club_id=? AND group_no=? AND outcome=?
                  AND result_digest=UNHEX(?) AND signature_digest IN (UNHEX(?),UNHEX(?))
                """,club,group.number(),first.state(),first.fingerprint(),first.proof().signature(),second.proof().signature())!=2
            || (notice!=null && !notice.get("fingerprint").equals(first.fingerprint()))
            || (proof!=null && !proof.get("fingerprint").equals(first.fingerprint()))) {
            hold(group,second.proof().body());
            return;
        }
        if(proof!=null) return;
        var buyer=group.first().buyerId();
        db.one("SELECT user_id FROM usr_account WHERE user_id=? FOR UPDATE",buyer);
        db.one("SELECT club_id FROM club_tenant WHERE club_id=? FOR UPDATE",club);
        if(!group.equals(snapshot(row)) || !clean(group)
            || !WeChatPayStatus.ids(WeChatPayStatus.basket(db,club,buyer,group.first().orderId(),null,true))
                .equals(group.items().stream().map(Attempt::orderId).toList())) {
            hold(group,second.proof().body());
            return;
        }
        List<Map<String,Object>> locks=new ArrayList<>();
        for(var a:group.items()) {
            var line=first.lines().get(locks.size());
            if(!resolver.groupEligible(a,line)) {
                hold(group,second.proof().body());
                return;
            }
            if(line.paid()==null) { locks.add(null); continue; }
            var paid=LocalDateTime.ofEpochSecond(line.paid(),0,ZoneOffset.UTC);
            var candidates=db.list("""
                SELECT lock_id,cs_staff_id FROM cs_boss_lock_record
                WHERE club_id=? AND boss_user_id=? AND locked_at<=? AND expire_at>?
                  AND lock_status IN ('ACTIVE','EXPIRED') ORDER BY lock_id LIMIT 2 FOR UPDATE
                """,club,buyer,paid,paid);
            if(candidates.size()>1 || paid.isAfter(db.jdbcTime())) {
                hold(group,second.proof().body());
                return;
            }
            locks.add(candidates.isEmpty()?null:candidates.getFirst());
        }
        long now=db.jdbcTime().toEpochSecond(ZoneOffset.UTC);
        if(Math.abs(first.proof().signed()-now)>=300 || Math.abs(second.proof().signed()-now)>=300) return;
        db.update("""
            INSERT INTO wx_pay_proof(club_id,group_no,combine_transaction_id,outcome,result_digest,signature_digest,second_signature_digest)
            VALUES(?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?))
            """,club,group.number(),first.parent(),first.state(),first.fingerprint(),first.proof().signature(),second.proof().signature());
        boolean paid="PAID".equals(first.state());
        require(db.update("""
            UPDATE wx_pay_group SET state=?,next_check_at=NULL WHERE club_id=? AND group_no=? AND state IN ('SENDING','WAIT_QUERY')
            """,first.state(),club,group.number())==1);
        for(int i=0;i<group.items().size();i++) {
            var a=group.items().get(i);
            var line=first.lines().get(i);
            var time=paid?LocalDateTime.ofEpochSecond(line.paid(),0,ZoneOffset.UTC):null;
            String receipt=(notice==null?"Q:"+first.proof().body():"N:"+notice.get("event_id"))+(group.combined()?":"+i:"");
            String digest=notice==null?first.proof().body():(String)notice.get("body");
            require(db.update("""
                UPDATE wx_app_dispatch SET state=?,revision=revision+1,next_check_at=NULL,transaction_id=?,observed_paid_at=?
                WHERE club_id=? AND action_id=? AND state IN ('SENDING','WAIT_QUERY') AND conflict_digest IS NULL
                """,paid?"PAID_EVIDENCE":"CLOSED_EVIDENCE",line.transaction(),time,club,a.actionId())==1);
            db.update("""
                INSERT INTO wx_app_receipt(club_id,action_id,sp_mchid,receipt_key,payload_digest,outcome,transaction_id,paid_at)
                VALUES(?,?,?,?,UNHEX(?),?,?,?)
                """,club,a.actionId(),a.spMerchant(),receipt,digest,first.state(),line.transaction(),time);
            resolver.applyMember(group,a,line,first.state(),receipt,digest,notice==null?null:(String)notice.get("signature"),
                first.proof(),second.proof(),locks.get(i));
            if(paid) WeChatPosting.payment(db,club,a.actionId());
        }
    }
}
