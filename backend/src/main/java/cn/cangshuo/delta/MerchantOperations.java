package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@RequestMapping("/merchant-api/v1")
class MerchantOperations {
    private final Session s;
    private final Db db;
    private final Writes writes;
    private final Trade trade;
    private final BoosterTeam team;
    private final BoosterWallet wallet;
    private final BoosterShifts shifts;
    private final OriginalRefundPolicy refunds;
    private final Optional<GovernanceKeys> governance;
    MerchantOperations(Session s,Db db,Writes writes,Trade trade,BoosterTeam team,BoosterWallet wallet,BoosterShifts shifts,
                       OriginalRefundPolicy refunds,Optional<GovernanceKeys> governance){
        this.governance=governance;
        this.refunds=refunds;
        this.s=s;this.db=db;this.writes=writes;this.trade=trade;this.team=team;this.wallet=wallet;this.shifts=shifts;
    }

    private long audit(String action,long target,Object before,Object after,String reason){
        long auditId=id();
        db.update("""
            INSERT INTO merchant_audit(club_id,audit_id,staff_id,action,target_id,previous_value,new_value,reason)
            VALUES(?,?,?,?,?,?,?,?)
            """,s.club(),auditId,s.staff(),action,target,Objects.toString(before,""),Objects.toString(after,""),reason);
        return auditId;
    }

    @GetMapping("/dashboard") @Access(value=MERCHANT,permission="orders.read")
    Api<?> dashboard(){
        var result=db.one("""
            SELECT
             (SELECT COUNT(*) FROM club_staff WHERE club_id=? AND staff_status='ACTIVE' AND work_duty_status='ON_DUTY') onDuty,
             (SELECT COUNT(*) FROM trd_order_refund WHERE club_id=? AND refund_status IN ('WAIT_CS_REVIEW','WAIT_MANAGER_APPROVE')) pending,
             (SELECT COUNT(*) FROM chat_conversation WHERE club_id=? AND staff_user_id=? AND closed_at IS NULL) chats
            """,s.club(),s.club(),s.club(),s.user());
        var days=db.list("""
            WITH RECURSIVE days AS (
              SELECT DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR) d,0 n
              UNION ALL SELECT d-INTERVAL 1 DAY,n+1 FROM days WHERE n<6
            )
            SELECT DATE_FORMAT(d,'%m-%d') dayLabel,COUNT(o.order_id) paid,
                COALESCE(SUM(o.pay_amount_cents-o.refunded_online_cents),0) netCents
            FROM days LEFT JOIN trd_order o ON o.club_id=? AND o.paid_at>=d-INTERVAL 8 HOUR
                AND o.paid_at<d+INTERVAL 16 HOUR AND o.pay_amount_cents>o.refunded_online_cents
            GROUP BY d ORDER BY d
            """,s.club());
        result.put("days",days);
        return ok(result);
    }

    record Invite(@NotBlank @Size(max=32) String code,@NotNull @Pattern(regexp="CUSTOMER|BOOSTER") String target,
        @NotBlank @Size(max=64) String channel,@Min(0) @Max(1000000) int maxUses,
        @Min(0) @Max(3650) int validDays,boolean active){}

    @GetMapping("/invite-codes") @Access(value=MERCHANT,permission="catalog.read")
    @Transactional(timeout=10)
    public Api<?> invites(){
        boolean metrics="MERCHANT_WEB".equals(s.client()) && s.permissions().contains("orders.read") && db.find(
            "SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0",s.club())!=null;
        if(metrics) MerchantOperationsController.grant(db,s,false,"catalog.read","orders.read");
        var codes=db.list("""
            SELECT code_id codeId,invite_code_display code,target_role target,channel_label channel,
                joined_count joined,max_uses maxUses,expires_at expiresAt,status active,
                (status=1 AND (expires_at IS NULL OR expires_at>UTC_TIMESTAMP(3))
                AND (max_uses=0 OR joined_count<max_uses)) usable
            FROM club_invite_code WHERE club_id=? ORDER BY created_at DESC,code_id DESC
            """,s.club());
        if(!metrics) return ok(codes);
        // A rejoin replaces the source; do not credit the new code for earlier purchases.
        // Count people, not orders. The historical joined_count includes repeat visits.
        var byCode=new HashMap<Long,Map<String,Object>>();
        for(var row:db.list("""
            SELECT i.code_id codeId,COUNT(*) members,SUM(EXISTS(
                SELECT 1 FROM trd_order o JOIN payment_attempt a USING(club_id,order_id)
                WHERE o.club_id=b.club_id AND o.customer_user_id=b.user_id
                  AND o.paid_at>=b.joined_at AND o.paid_at<=UTC_TIMESTAMP(3)
                  AND a.attempt_no=o.paid_attempt_no AND BINARY a.attempt_no=BINARY o.paid_attempt_no
                  AND a.state='PAID_CONFIRMED' AND a.amount_cents=o.pay_amount_cents
            )) buyers
            FROM club_member_binding b JOIN club_invite_code i
              ON i.club_id=b.club_id AND i.invite_code_norm=b.source_invite_code
            WHERE b.club_id=? AND b.member_status='JOINED' AND i.target_role='CUSTOMER'
            GROUP BY i.code_id
            """,s.club())) byCode.put(num(row,"codeId"),row);
        for(var code:codes) {
            if(!"CUSTOMER".equals(code.get("target"))) continue;
            var cohort=byCode.get(num(code,"codeId"));
            long members=cohort==null?0:num(cohort,"members");
            long paid=cohort==null?0:num(cohort,"buyers");
            code.put("currentMembers",members);
            code.put("paidMembers",paid);
            code.put("conversionBps",members==0?null:Money.ratio(10000,paid,members));
        }
        return ok(codes);
    }
    @PostMapping("/invite-codes") @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> createInvite(@Valid @RequestBody Invite v){return saveInvite(0,v);}
    @PutMapping("/invite-codes/{id}") @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> editInvite(@PathVariable long id,@Valid @RequestBody Invite v){require(id>0,40000);return saveInvite(id,v);}
    private Api<?> saveInvite(long id,Invite v){
        String normalized=new IdentityController.Invite(v.code()).code();
        return writes.run(List.of(id,v),()->{
            db.one("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0 FOR SHARE",s.club());
            var expiry=v.validDays()==0?null:db.jdbcTime().plusDays(v.validDays());
            long code=id==0?id():id;
            if(id==0)db.update("""
                INSERT INTO club_invite_code(code_id,club_id,invite_code_display,invite_code_norm,target_role,
                  channel_label,max_uses,expires_at,status,created_by) VALUES(?,?,?,?,?,?,?,?,?,?)
                """,code,s.club(),normalized,normalized,v.target(),v.channel(),v.maxUses(),expiry,v.active(),s.user());
            else {
                var before=db.one("SELECT * FROM club_invite_code WHERE club_id=? AND code_id=? FOR UPDATE",s.club(),id);
                require(v.maxUses()==0||num(before,"joined_count")<=v.maxUses(),40000);
                require(num(before,"joined_count")==0 || (v.target().equals(before.get("target_role"))
                    && normalized.equals(before.get("invite_code_norm"))),40907);
                db.update("""
                    UPDATE club_invite_code SET invite_code_display=?,invite_code_norm=?,target_role=?,channel_label=?,
                        max_uses=?,expires_at=?,status=? WHERE club_id=? AND code_id=?
                    """,normalized,normalized,v.target(),v.channel(),v.maxUses(),expiry,v.active(),s.club(),id);
            }
            return Map.of("codeId",code,"code",normalized);
        });
    }
    @DeleteMapping("/invite-codes/{id}") @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> removeInvite(@PathVariable long id){
        return writes.run(id,()->{
            db.one("SELECT 1 FROM club_invite_code WHERE club_id=? AND code_id=? FOR UPDATE",s.club(),id);
            db.update("UPDATE club_invite_code SET status=0 WHERE club_id=? AND code_id=?",s.club(),id);
            return Map.of("codeId",id,"active",false);
        });
    }

    record ProxyOrder(@NotNull @Pattern(regexp="[0-9]{7,8}") String bossShortId,@NotNull @Valid TradeController.Item item){}
    @PostMapping("/orders/proxy") @Access(value=MERCHANT,permission="orders.manage",write=true)
    Api<?> proxy(@Valid @RequestBody ProxyOrder v){
        return writes.run(v,()->{
            var buyer=db.one("""
                SELECT b.user_id,u.age_status FROM club_member_binding b JOIN usr_account u USING(user_id)
                WHERE b.club_id=? AND b.member_status='JOINED' AND u.boss_short_id=? AND u.account_status='ACTIVE' FOR SHARE
                """,s.club(),v.bossShortId());
            require(!"MINOR".equals(buyer.get("age_status")),40319);
            require(v.item().expectedCents()!=null && !v.item().fromCart(),40000);
            var order=trade.createFor(num(buyer,"user_id"),v.item());
            audit("PROXY_ORDER",numFrom(order,"orderId"),null,buyer.get("user_id"),"WAIT_PAY");
            return order;
        });
    }
    private static long numFrom(Object result,String k){return ((Number)((Map<?,?>)result).get(k)).longValue();}

    @GetMapping("/orders/{id}/eligible") @Access(value=MERCHANT,permission="orders.manage")
    Api<?> candidates(@PathVariable long id){
        return ok(db.list("""
            SELECT p.player_profile_id playerId,p.stage_nickname name,p.level_id levelId
            FROM (
            """+BoosterShifts.TRADE+" AND o.order_id=?"+"""
            ) q JOIN club_player_profile p USING(club_id)
            JOIN usr_account u ON u.user_id=p.user_id JOIN club_tenant t ON t.club_id=p.club_id
            JOIN usr_player_global_busy_state g ON g.user_id=p.user_id
            LEFT JOIN club_dispatch_push_policy x ON x.club_id=p.club_id
            WHERE t.is_official_demo=0 AND p.game=q.gameName AND g.active_serving_count=0
            AND p.user_id<>? AND q.buyerId<>? AND p.user_id<>q.buyerId AND q.designated IN (0,p.player_profile_id)
            AND NOT EXISTS (SELECT 1 FROM player_team_member m WHERE m.club_id=p.club_id AND m.order_id=q.orderId
                AND m.player_profile_id=p.player_profile_id AND m.status='REPLACED')
            AND (x.club_id IS NULL OR x.dispatch_mode='ALL_INSTANT' OR q.designated=p.player_profile_id
              OR (x.high_value_remind_enabled=1 AND q.amountCents>=x.high_value_threshold_cents)
              OR (x.urgent_remind_enabled=1 AND q.urgent=1)
              OR TIMESTAMPDIFF(SECOND,q.paidAt,UTC_TIMESTAMP(3)) >= x.ungrabbed_escalate_sec *
                 COALESCE((SELECT tier.pos-1 FROM JSON_TABLE(COALESCE(x.tiers_json,JSON_ARRAY()),'$[*]'
                     COLUMNS(pos FOR ORDINALITY,lvl BIGINT PATH '$')) tier WHERE tier.lvl=p.level_id LIMIT 1),JSON_LENGTH(x.tiers_json),0))
            AND
            """+BoosterShifts.QUALIFIED+" ORDER BY p.level_id DESC,p.player_profile_id LIMIT 50",s.club(),id,s.user(),s.user()));
    }
    record Assignment(@Positive long playerId){}
    @PostMapping("/orders/{id}/assign") @Access(value=MERCHANT,permission="orders.manage",write=true)
    Api<?> assign(@PathVariable long id,@Valid @RequestBody Assignment v){
        return writes.run(List.of(id,v),()->{
            require(shifts.eligible(s.club(),v.playerId(),id,false),40901);
            var result=team.assign(s.club(),id,v.playerId(),s.user());
            audit("ASSIGN",id,null,v.playerId(),"ASSIGNED");
            return result;
        });
    }
    @GetMapping("/replacements") @Access(value=MERCHANT,permission="orders.manage")
    Api<?> replacements(){return requests(false);}
    @GetMapping("/demo/replacements") @Access(value=MERCHANT,permission="demo.read")
    Api<?> demoReplacements(){official();return requests(true);}
    private Api<?> requests(boolean demo) {
        var rows=db.list("""
            SELECT r.request_id requestId,r.order_id orderId,r.kind,r.reason,r.retained_bps retainedBps,
                r.target_id targetId,r.created_at createdAt FROM player_replacement r JOIN player_team t USING(club_id,order_id)
            JOIN club_tenant c USING(club_id)
            WHERE r.club_id=? AND r.status='PENDING' AND c.is_official_demo=? AND (t.demo_id IS NOT NULL)=?
            ORDER BY r.created_at LIMIT 100
            """,s.club(),demo,demo);
        return ok(demo?rows:MerchantReviewHints.apply(db,s,rows,MerchantReviewHints.Kind.REPLACEMENT));
    }
    private void independent(long orderId){
        require(db.find("""
            SELECT 1 FROM player_team_member WHERE club_id=? AND order_id=? AND user_id=?
            AND status IN ('SERVING','COMPLETED','REPLACED','ACCEPTED') LIMIT 1 FOR SHARE
            """,s.club(),orderId,s.user())==null,40302);
        require(db.find("""
            SELECT 1 FROM order_player p JOIN club_player_profile f USING(club_id,player_profile_id)
            WHERE p.club_id=? AND p.order_id=? AND f.user_id=? AND p.state IN ('SERVING','REPLACED','COMPLETED')
            LIMIT 1 FOR SHARE
            """,s.club(),orderId,s.user())==null,40302);
    }
    record Decision(@NotNull Boolean approve,@NotBlank @Size(max=255) String reason){}
    @PostMapping("/replacements/{id}/review") @Access(value=MERCHANT,permission="orders.manage",write=true)
    Api<?> replacement(@PathVariable long id,@Valid @RequestBody Decision v){return decide(id,v,false);}
    @PostMapping("/demo/replacements/{id}/review") @Access(value=MERCHANT,permission="demo.approve",write=true)
    Api<?> demoReplacement(@PathVariable long id,@Valid @RequestBody Decision v){return decide(id,v,true);}
    private Api<?> decide(long id,Decision v,boolean demo){
        return writes.run(List.of(id,v),()->{
            if(demo)official();
            var request=db.one("""
                SELECT r.order_id FROM player_replacement r JOIN player_team t USING(club_id,order_id)
                JOIN club_tenant c USING(club_id) WHERE r.club_id=? AND r.request_id=?
                AND c.is_official_demo=? AND (t.demo_id IS NOT NULL)=?
                """,s.club(),id,demo,demo);
            long oid=num(request,"order_id");
            if(demo)db.one("SELECT 1 FROM demo_order WHERE club_id=? AND order_id=? AND channel='DEMO_SIMULATED' FOR UPDATE",s.club(),oid);
            else trade.order(oid,false);
            independent(oid);
            var r=team.review(s.club(),id,s.user(),v.approve(),v.reason());
            audit(demo?"DEMO_REPLACEMENT":"REPLACEMENT",id,"PENDING",v.approve(),v.reason());
            return r;
        });
    }

    @GetMapping("/complaints") @Access(value=MERCHANT,permission="orders.read")
    Api<?> complaints(){
        var rows=db.list("""
            SELECT order_id orderId,state,reason,evidence_media_id evidenceId FROM order_complaint
            WHERE club_id=? AND platform_claimed_by IS NULL AND state IN ('OPEN','APPEALED') ORDER BY order_id LIMIT 100
            """,s.club());
        return ok(MerchantReviewHints.apply(db,s,rows,MerchantReviewHints.Kind.COMPLAINT));
    }
    record Verdict(@NotBlank @Size(max=255) String reason,@Positive Long refundCents){}
    record PrivateVerdict(@NotBlank @Size(max=255) String reason,com.fasterxml.jackson.databind.JsonNode refundCents){}
    @PostMapping("/complaints/{id}/resolve") @Access(value=MERCHANT,permission="orders.manage",write=true)
    Api<?> verdict(@PathVariable long id,@RequestBody @Valid PrivateVerdict v){
        var value=v.refundCents();
        boolean monetary=value!=null && !value.isNull();
        if(monetary) require(value.isIntegralNumber() && value.canConvertToLong() && value.longValue()>0,40000);
        return writes.run(List.of(id,v),()->{
            // Closing a complaint without money does not depend on payment
            // credentials or a legacy order having an online payment contract.
            var order=db.one("""
                SELECT o.* FROM trd_order o JOIN club_tenant t ON t.club_id=o.club_id
                WHERE o.club_id=? AND o.order_id=? AND o.paid_at IS NOT NULL
                  AND t.club_status='ACTIVE' AND t.is_official_demo=0 FOR UPDATE
                """,s.club(),id);
            var complaint=db.one("""
                SELECT * FROM order_complaint WHERE club_id=? AND order_id=? AND platform_claimed_by IS NULL AND state IN ('OPEN','APPEALED') FOR UPDATE
                """,s.club(),id);
            long buyer=num(order,"customer_user_id");
            require(num(complaint,"customer_user_id")==buyer && buyer!=s.user(),40302);
            independent(id);
            // Close this dispute inside the same transaction before checking for
            // other unresolved items. A failed refund check rolls back the close.
            require(db.update("UPDATE order_complaint SET state='CLOSED' WHERE club_id=? AND order_id=?",s.club(),id)==1,40907);
            long rid=0;
            if(monetary){
                require(refunds.withVerdict(s.club(),id,buyer),40907);
                require(value.longValue()<=num(order,"pay_amount_cents")-num(order,"refunded_online_cents")
                    -num(order,"refund_pending_cents"),40905);
                rid=id();
                db.update("""
                    INSERT INTO trd_order_refund(refund_id,club_id,refund_no,order_id,customer_user_id,refund_amount_cents,
                        reason_category,reason_detail) VALUES(?,?,?,?,?,?,'COMPLAINT',?)
                    """,rid,s.club(),"R"+rid,id,buyer,value.longValue(),v.reason());
            }
            audit("VERDICT",id,complaint.get("state"),rid==0?"CLOSED":"WAIT_CS_REVIEW:"+rid,v.reason());
            return Map.of("orderId",id,"refundId",rid,"state","CLOSED");
        });
    }

    private void official(){
        require(s.club()==1 && db.find("""
            SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=1 AND club_status='ACTIVE'
            """,s.club())!=null,40302);
    }
    @GetMapping("/demo/complaints") @Access(value=MERCHANT,permission="demo.read")
    Api<?> demoComplaints(){
        official();
        return ok(db.list("""
            SELECT order_id orderId,state,reason,evidence_media_id evidenceId FROM demo_complaint
            WHERE club_id=? AND platform_claimed_by IS NULL AND state IN ('OPEN','APPEALED') ORDER BY order_id LIMIT 100
            """,s.club()));
    }
    @PostMapping("/demo/complaints/{id}/resolve") @Access(value=MERCHANT,permission="demo.approve",write=true)
    Api<?> demoVerdict(@PathVariable long id,@Valid @RequestBody Verdict v){
        return writes.run(List.of(id,v),()->{
            official();
            var o=db.one("""
                SELECT * FROM demo_order WHERE club_id=? AND order_id=? AND channel='DEMO_SIMULATED' FOR UPDATE
                """,s.club(),id);
            var c=db.one("""
                SELECT * FROM demo_complaint WHERE club_id=? AND order_id=? AND platform_claimed_by IS NULL AND state IN ('OPEN','APPEALED') FOR UPDATE
                """,s.club(),id);
            require(num(o,"buyer")!=s.user() && (o.get("worker")==null || num(o,"worker")!=s.user()),40302);
            independent(id);
            long rid=0;
            if(v.refundCents()!=null){
                require(o.get("paid_at")!=null && num(o,"reserved_cents")==0 &&
                    v.refundCents()<=num(o,"amount_cents")-num(o,"returned_cents"),40905);
                rid=id();
                db.update("UPDATE demo_order SET reserved_cents=? WHERE club_id=? AND order_id=?",v.refundCents(),s.club(),id);
                db.update("""
                    INSERT INTO demo_refund(club_id,order_id,refund_id,amount_cents,reason,status)
                    VALUES(?,?,?,?,?,'PENDING_FIRST')
                    """,s.club(),id,rid,v.refundCents(),v.reason());
            }
            db.update("UPDATE demo_complaint SET state='CLOSED' WHERE club_id=? AND order_id=?",s.club(),id);
            audit("DEMO_VERDICT",id,c.get("state"),rid==0?"CLOSED":"PENDING_FIRST:"+rid,v.reason());
            return Map.of("channel","DEMO_SIMULATED","orderId",id,"refundId",rid,"state","CLOSED");
        });
    }

    record Attribution(@Positive long staffId,@NotBlank @Size(max=255) String reason){}
    @PostMapping("/orders/{id}/cs-attribution-override") @Access(value=MERCHANT,permission="cs.adjust",write=true)
    Api<?> adjust(@PathVariable long id,@RequestBody @Valid Attribution v){
        return writes.run(List.of(id,v),()->{
            var order=trade.order(id,false);
            require(order.get("paid_at")!=null && num(order,"refund_pending_cents")==0,40907);
            var target=db.one("""
                SELECT st.user_id FROM club_staff st JOIN club_staff_role_rel r USING(club_id,staff_id)
                JOIN club_role g USING(club_id,role_id)
                WHERE st.club_id=? AND st.staff_id=? AND st.staff_status='ACTIVE'
                  AND JSON_CONTAINS(g.permissions_json,JSON_QUOTE('cs.lock')) LIMIT 1 FOR SHARE
                """,s.club(),v.staffId());
            long prior=order.get("attribution_cs_staff_id")==null?0:num(order,"attribution_cs_staff_id");
            require(v.staffId()!=s.staff() && prior!=s.staff() && prior!=v.staffId()
                && num(target,"user_id")!=num(order,"customer_user_id") && num(order,"customer_user_id")!=s.user(),40302);
            long net=num(order,"pay_amount_cents")-num(order,"refunded_online_cents");
            require(net>0,40907);
            long event=audit("CS_OVERRIDE",id,prior,v.staffId(),v.reason());
            if(prior!=0) performance(prior,id,-net,"ADJUST_OUT",event,v.reason());
            performance(v.staffId(),id,net,"ADJUST_IN",event,v.reason());
            if(order.get("attribution_lock_id")!=null)
                require(db.update("""
                    UPDATE cs_boss_lock_record SET matched_order_count=matched_order_count-1,matched_pay_cents=matched_pay_cents-?
                    WHERE club_id=? AND lock_id=? AND matched_order_count>0 AND matched_pay_cents>=?
                    """,net,s.club(),order.get("attribution_lock_id"),net)==1,40907);
            db.update("UPDATE trd_order SET attribution_cs_staff_id=?,attribution_lock_id=NULL WHERE club_id=? AND order_id=?",
                v.staffId(),s.club(),id);
            return Map.of("auditId",event,"netCents",net);
        });
    }
    private void performance(long staff,long order,long cents,String kind,long event,String reason){
        db.update("""
            INSERT INTO cs_performance_ledger(perf_id,club_id,cs_staff_id,order_id,event_type,amount_delta_cents,
                idempotency_key,operator_staff_id,audit_remark)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,id(),s.club(),staff,order,kind,cents,kind+":"+event,s.staff(),reason);
    }

    @GetMapping("/players") @Access(value=MERCHANT,permission="players.manage")
    Api<?> players(){
        var rows=db.list("""
            SELECT p.player_profile_id playerId,p.stage_nickname name,p.game,p.audit_status status,
                p.level_id levelId,p.work_duty_status duty,a.rank_label rankLabel,a.proof_media_id proofMediaId
            FROM club_player_profile p LEFT JOIN player_application a USING(club_id,player_profile_id)
            WHERE p.club_id=? AND p.audit_status<>'TERMINATED'
            ORDER BY p.audit_status='PENDING' DESC,p.updated_at DESC LIMIT 200
            """,s.club());
        return ok(MerchantReviewHints.apply(db,s,rows,MerchantReviewHints.Kind.PLAYER));
    }
    @GetMapping("/players/{id}/proof") @Access(value=MERCHANT,permission="players.manage")
    void proof(@PathVariable long id,jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
        var asset=db.one("""
            SELECT f.content,f.mime_type FROM player_application a JOIN media_file f
            ON f.club_id=a.club_id AND f.media_id=a.proof_media_id AND f.owner_user_id=a.user_id
            WHERE a.club_id=? AND a.player_profile_id=? AND f.scope='EVIDENCE' AND f.public_path IS NULL
                AND f.mime_type IN ('image/png','image/jpeg')
            """,s.club(),id);
        response.setHeader("Cache-Control","private, no-store");
        response.setHeader("X-Content-Type-Options","nosniff");
        response.setContentType(asset.get("mime_type").toString());
        response.getOutputStream().write((byte[])asset.get("content"));
    }

    enum Action { APPROVE, REJECT, FREEZE, UNFREEZE, LEVEL, TERMINATE }
    record PlayerAction(@NotNull Action action,@NotBlank @Size(max=255) String reason,@Positive Long levelId){}
    @PostMapping("/players/{id}/review") @Access(value=MERCHANT,permission="players.manage",write=true)
    Api<?> player(@PathVariable long id,@Valid @RequestBody PlayerAction v){
        return writes.run(List.of(id,v),()->{
            var p=db.one("""
                SELECT p.*,u.age_status,u.account_status FROM club_player_profile p JOIN usr_account u USING(user_id)
                WHERE p.club_id=? AND p.player_profile_id=? FOR UPDATE
                """,s.club(),id);
            require(num(p,"user_id")!=s.user(),40302);
            String status=p.get("audit_status").toString();
            long level=num(p,"level_id");
            String next=switch(v.action()){
                case APPROVE,REJECT -> {
                    require(status.equals("PENDING"),40907);
                    boolean approve=v.action()==Action.APPROVE;
                    // Rejection can close a malformed application; only approval
                    // requires the original privately uploaded, registered bytes.
                    String image=approve?" AND "+MerchantReviewHints.PRIVATE_APPLICATION_IMAGE
                        +" AND BINARY LOWER(f.sha256)=BINARY SHA2(f.content,256)":"";
                    db.one("""
                        SELECT 1 FROM player_application a JOIN media_file f ON f.club_id=a.club_id
                            AND f.media_id=a.proof_media_id AND f.owner_user_id=a.user_id
                        WHERE a.club_id=? AND a.player_profile_id=? AND a.user_id=?
                        """+image+" FOR SHARE",s.club(),id,p.get("user_id"));
                    yield approve?"APPROVED":"REJECTED";
                }
                case LEVEL -> {
                    require(status.equals("APPROVED") && v.levelId()!=null,40907);
                    level=v.levelId();yield status;
                }
                case FREEZE -> {require(status.equals("APPROVED"),40907);yield "FROZEN";}
                case UNFREEZE -> {require(!flag(p,"catalog_hold"),40302);require(status.equals("FROZEN"),40907);yield "APPROVED";}
                case TERMINATE -> {
                    require(Set.of("FROZEN","APPROVED").contains(status),40907);
                    for(String amount:List.of("withdrawable_cents","pending_settle_cents","frozen_withdraw_cents","deposit_paid_cents"))
                        require(num(p,amount)==0,40906);
                    require(db.find("""
                        SELECT 1 FROM player_earning WHERE club_id=? AND player_profile_id=? AND recovery_due_cents>0 LIMIT 1 FOR UPDATE
                        """,s.club(),id)==null,40906);
                    require(db.find("""
                        SELECT 1 FROM player_deposit WHERE club_id=? AND player_profile_id=? AND state NOT IN ('REFUNDED','CLOSED')
                        LIMIT 1 FOR UPDATE
                        """,s.club(),id)==null,40906);
                    require(db.find("""
                        SELECT 1 FROM fin_player_withdraw WHERE club_id=? AND player_profile_id=?
                        AND withdraw_status NOT IN ('MANUAL_PAID','AUTO_PAID','SUCCEEDED','REJECTED','FAILED','CLOSED')
                        LIMIT 1 FOR UPDATE
                        """,s.club(),id)==null,40906);
                    yield "TERMINATED";
                }
            };
            if(next.equals("APPROVED")){
                require(!"MINOR".equals(p.get("age_status")),40319);
                require("ADULT_VERIFIED".equals(p.get("age_status")) && "ACTIVE".equals(p.get("account_status")),40318);
            }
            if(Set.of("FROZEN","TERMINATED").contains(next))checkOpenWork(db,s.club(),id,num(p,"user_id"));
            db.update("""
                UPDATE club_player_profile SET level_id=?,audit_status=?,version=version+1,
                    work_duty_status=IF(?='APPROVED',work_duty_status,'OFF_DUTY')
                WHERE club_id=? AND player_profile_id=?
                """,level,next,next,s.club(),id);
            audit("PLAYER_"+v.action(),id,status+":"+p.get("level_id"),next+":"+level,v.reason());
            return Map.of("playerId",id,"status",next,"levelId",level);
        });
    }

    // The profile is already locked. Solo jobs may have no team row. A completed full
    // refund can legitimately have no profit-sharing record and remain UNSETTLED.
    static void checkOpenWork(Db db,long club,long id,long uid){
        require(db.find("""
            SELECT 1 FROM trd_order o
            LEFT JOIN order_player p ON p.club_id=o.club_id AND p.order_id=o.order_id AND p.player_profile_id=?
            WHERE o.club_id=? AND (p.player_profile_id IS NOT NULL OR o.primary_player_profile_id=?)
            AND (o.order_status NOT IN ('CANCELLED','COMPLETED','REFUNDED') OR o.refund_pending_cents>0
                OR (o.order_status='COMPLETED' AND o.settled_status<>'SETTLED') OR o.settled_status='PENDING'
                OR EXISTS(SELECT 1 FROM trd_order_refund r WHERE r.club_id=o.club_id AND r.order_id=o.order_id
                    AND r.refund_status NOT IN ('SUCCEEDED','FAILED','REJECTED'))
                OR EXISTS(SELECT 1 FROM order_complaint c WHERE c.club_id=o.club_id AND c.order_id=o.order_id
                    AND c.state<>'CLOSED'))
            LIMIT 1 FOR UPDATE
            """,id,club,id)==null,40906);
        require(db.find("""
            SELECT 1 FROM demo_order o
            LEFT JOIN player_team_member m ON m.club_id=o.club_id AND m.order_id=o.order_id AND m.player_profile_id=?
            WHERE o.club_id=? AND (o.worker=? OR m.status IN ('INVITED','ACCEPTED','SERVING','REPLACED','COMPLETED'))
            AND (o.status NOT IN ('CANCELLED','COMPLETED','REFUNDED') OR o.reserved_cents>0
                OR EXISTS(SELECT 1 FROM demo_complaint c WHERE c.club_id=o.club_id AND c.order_id=o.order_id AND c.state<>'CLOSED')
                OR EXISTS(SELECT 1 FROM demo_refund r WHERE r.club_id=o.club_id AND r.order_id=o.order_id
                    AND r.status IN ('PENDING_FIRST','PENDING_FINAL')))
            LIMIT 1 FOR UPDATE
            """,id,club,uid)==null,40906);
        require(db.find("""
            SELECT 1 FROM player_team_member m JOIN player_team t USING(club_id,order_id)
            LEFT JOIN trd_order o ON o.club_id=t.club_id AND o.order_id=t.trade_id
            WHERE m.club_id=? AND m.player_profile_id=? AND m.status IN ('INVITED','ACCEPTED','SERVING')
              AND t.status<>'RELEASED' AND o.order_status NOT IN ('REFUNDED','CANCELLED','COMPLETED') LIMIT 1 FOR UPDATE
            """,club,id)==null,40906);
    }

    @GetMapping("/deposits") @Access(value=MERCHANT,permission="withdraw.approve")
    Api<?> deposits(){
        var rows=db.list("""
            SELECT deposit_no depositNo,amount_cents amountCents,player_profile_id playerId
            FROM player_deposit WHERE club_id=? AND state='WAIT_AUDIT' ORDER BY deposit_no LIMIT 100
            """,s.club());
        return ok(MerchantReviewHints.apply(db,s,rows,MerchantReviewHints.Kind.DEPOSIT));
    }
    @PostMapping("/deposits/{no}/review") @Access(value=MERCHANT,permission="withdraw.approve",write=true)
    Api<?> deposit(@PathVariable String no,@RequestBody @Valid TradeController.Review v){
        return writes.run(List.of(no,v),()->wallet.reviewDeposit(s.club(),no,s.user(),v.approve()));
    }

    @GetMapping("/finance") @Access(value=MERCHANT,permission="finance.read")
    Api<?> finance(){
        boolean owner=governance.isPresent() && db.isolated(false) && s.permissions().contains("rbac.manage")
            && db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND owner_user_id=? AND is_official_demo=0 AND club_status='ACTIVE'",
                s.club(),s.user())!=null;
        return ok(Map.of(
            "canInitiateClosure",owner && !"MERCHANT_WEB".equals(s.client()),
            "account",db.one("""
                SELECT available_rebate_cents availableCents,reserved_rebate_cents reservedCents
                FROM club_fee_rebate_account WHERE club_id=?
                """,s.club()),
            "ledger",db.list("""
                SELECT seq,biz_type kind,avail_delta_cents deltaCents,avail_after_cents balanceCents,
                    reserved_delta_cents heldCents,created_at createdAt
                FROM club_fee_rebate_ledger WHERE club_id=? ORDER BY seq DESC LIMIT 100
                """,s.club()),
            "splits",db.list("""
                SELECT order_id orderId,CONCAT('****',RIGHT(sub_mchid,4)) maskedMerchant,ps_status status,
                    actual_split_cents paidCents,rebate_offset_cents rebateCents,
                    returned_split_cents returnedCents,returned_rebate_cents restoredCents
                FROM trd_wechat_profit_sharing WHERE club_id=? ORDER BY ps_id DESC LIMIT 100
                """,s.club()),
            "debts",db.list("""
                SELECT e.order_id orderId,p.stage_nickname name,e.recovery_due_cents dueCents,e.recovered_cents recoveredCents
                FROM player_earning e JOIN club_player_profile p USING(club_id,player_profile_id)
                WHERE e.club_id=? AND (e.recovery_due_cents>0 OR e.recovered_cents>0)
                ORDER BY e.recovery_due_cents DESC LIMIT 100
                """,s.club())));
    }

    private Map<String,Object> manual(long id){
        require(id>0,40000);
        var w=db.one("SELECT * FROM fin_player_withdraw WHERE club_id=? AND withdraw_id=? FOR UPDATE",s.club(),id);
        require(num(w,"player_user_id")!=s.user(),40302);
        require(Set.of("PENDING_AUDIT","MANUAL_CLAIMED").contains(w.get("withdraw_status"))
            && "MANUAL".equals(w.get("payout_method")),40907);
        require(db.find("""
            SELECT 1 FROM fin_action WHERE club_id=? AND kind='WITHDRAW'
            AND (biz_no=? OR order_id=?) LIMIT 1 FOR UPDATE
            """,s.club(),w.get("withdraw_no"),id)==null,40907);
        return w;
    }

    // No expiry or takeover: the external result may already be irreversible.
    @PostMapping("/withdraws/{id}/claim") @Access(value=MERCHANT,permission="withdraw.approve",write=true)
    Api<?> claim(@PathVariable long id){
        return writes.run(id,()->{
            var w=manual(id);
            require("PENDING_AUDIT".equals(w.get("withdraw_status")) && db.find("""
                SELECT 1 FROM media_file WHERE club_id=? AND withdrawal_id=? AND scope='WITHDRAW_EVIDENCE' LIMIT 1
                """,s.club(),id)==null,40907);
            String hint=wallet.authorizePayout(w);
            require(db.update("""
                UPDATE fin_player_withdraw SET withdraw_status='MANUAL_CLAIMED',manual_claim_staff_id=?,
                    manual_claimed_at=UTC_TIMESTAMP(3),manual_payee_hint=?
                WHERE club_id=? AND withdraw_id=? AND withdraw_status='PENDING_AUDIT' AND manual_claim_staff_id IS NULL
                """,s.staff(),hint,s.club(),id)==1,40907);
            audit("MANUAL_CLAIM",id,"PENDING_AUDIT","MANUAL_CLAIMED","仅锁定线下处理人，不产生转账");
            return Map.of("withdrawId",id,"status","MANUAL_CLAIMED");
        });
    }

    @PostMapping("/withdraws/{id}/evidence") @Access(value=MERCHANT,permission="withdraw.approve",write=true)
    Api<?> evidence(@PathVariable long id,@RequestPart org.springframework.web.multipart.MultipartFile file) throws Exception {
        require(Set.of("image/png","image/jpeg").contains(Objects.toString(file.getContentType(),"")),40000);
        var asset=MediaController.validate(file);
        String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(asset.bytes()));
        return writes.run(List.of(id,hash),()->{
            var w=manual(id);
            require("MANUAL_CLAIMED".equals(w.get("withdraw_status")),40907);
            require(num(w,"manual_claim_staff_id")==s.staff(),40302);
            // Serialise duplicate image checks across different withdrawals in this club.
            db.one("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=0 FOR UPDATE",s.club());
            require(db.find("""
                SELECT 1 FROM media_file WHERE club_id=? AND scope='WITHDRAW_EVIDENCE'
                    AND (withdrawal_id=? OR sha256=?) LIMIT 1
                """,s.club(),id,hash)==null,40907);
            require(db.find("""
                SELECT 1 FROM club_player_profile WHERE club_id=? AND player_profile_id=?
                    AND frozen_withdraw_cents>=? FOR UPDATE
                """,s.club(),w.get("player_profile_id"),w.get("apply_amount_cents"))!=null,40906);
            long media=id();
            db.update("""
                INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count,withdrawal_id)
                VALUES(?,?,?,'WITHDRAW_EVIDENCE',?,?,?,?,?)
                """,s.club(),media,s.user(),asset.mime(),asset.bytes(),hash,asset.bytes().length,id);
            return Map.of("mediaId",media,"withdrawId",id);
        });
    }

    record Voucher(@NotNull com.fasterxml.jackson.databind.JsonNode mediaId,@NotBlank @Size(max=255) String reason){
        long checkedId(){
            require(mediaId.isIntegralNumber() && mediaId.canConvertToLong() && mediaId.longValue()>0,40000);
            return mediaId.longValue();
        }
    }
    @PostMapping("/withdraws/{id}/manual-voucher") @Access(value=MERCHANT,permission="withdraw.approve",write=true)
    Api<?> voucher(@PathVariable long id,@Valid @RequestBody Voucher v){
        long receipt=v.checkedId();
        return writes.run(List.of(id,v),()->{
            var w=manual(id);
            var proof=db.one("""
                SELECT owner_user_id,sha256 FROM media_file WHERE club_id=? AND media_id=?
                AND withdrawal_id=? AND scope='WITHDRAW_EVIDENCE' AND public_path IS NULL
                AND mime_type IN ('image/png','image/jpeg') FOR UPDATE
                """,s.club(),receipt,id);
            require(num(proof,"owner_user_id")!=s.user() && num(proof,"owner_user_id")!=num(w,"player_user_id"),40302);
            require(db.find("""
                SELECT 1 FROM media_file WHERE club_id=? AND scope='WITHDRAW_EVIDENCE'
                    AND media_id<>? AND (withdrawal_id=? OR sha256=?) LIMIT 1
                """,s.club(),receipt,id,proof.get("sha256"))==null,40907);
            require(db.find("""
                SELECT 1 FROM fin_player_withdraw WHERE club_id=? AND manual_voucher_private_key=? LIMIT 1 FOR UPDATE
                """,s.club(),Long.toString(receipt))==null,40907);
            long pid=num(w,"player_profile_id"),cents=num(w,"apply_amount_cents");
            // This reconciles an already paid receipt. Debt incurred after the
            // exclusive claim remains in the separate recovery ledger.
            require(db.update("""
                UPDATE club_player_profile SET frozen_withdraw_cents=frozen_withdraw_cents-?
                WHERE club_id=? AND player_profile_id=? AND frozen_withdraw_cents>=?
                """,cents,s.club(),pid,cents)==1,40906);
            db.update("""
                UPDATE fin_player_withdraw SET withdraw_status='MANUAL_PAID',manual_voucher_private_key=?,
                    audit_manager_staff_id=?,audit_remark=?,completed_at=UTC_TIMESTAMP(3) WHERE club_id=? AND withdraw_id=?
                """,Long.toString(receipt),s.staff(),v.reason(),s.club(),id);
            audit("MANUAL_VOUCHER",id,w.get("withdraw_status"),"MANUAL_PAID",v.reason());
            return Map.of("withdrawId",id,"status","MANUAL_PAID");
        });
    }
}
