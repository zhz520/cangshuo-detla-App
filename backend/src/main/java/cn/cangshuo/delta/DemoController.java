package cn.cangshuo.delta;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Db.*;

// A separate, non-financial state machine. Never issue a provider request or post to a ledger.
@RestController
@Access(value=MEMBER,write=true)
class DemoController {
    private final Db db;
    private final Session s;
    private final Writes writes;
    private final BoosterTeam team;
    private final BoosterShifts shifts;
    DemoController(Db db,Session s,Writes writes,BoosterTeam team,BoosterShifts shifts) {
        this.db=db;this.s=s;this.writes=writes;this.team=team;this.shifts=shifts;
    }
    static final String FINAL_REFUND="demo.refund.final";
    static final String CHANNEL="DEMO_SIMULATED";
    static final String ORDERS="/api/v1/demo/orders", HALL="/api/v1/player/demo/hall/orders",
        JOBS="/api/v1/player/demo/orders", REVIEWS="/merchant-api/v1/demo/refunds";
    static final String SELECT="""
        SELECT order_id orderId,CONCAT('D',order_id) orderNo,channel,sku_id skuId,title,sku_name skuName,
        status,urgent,quantity,amount_cents-returned_cents amountCents,paid_at paidAt,designation playerId,
        paid_at IS NOT NULL AND reserved_cents=0 AND returned_cents<amount_cents refundable,created_at createdAt
        FROM demo_order WHERE club_id=?
        """;
    static final String RECENT=" ORDER BY created_at DESC LIMIT 100";
    void official() {
        require(s.club()==1 && db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=1 AND club_status='ACTIVE' FOR SHARE",s.club())!=null,40203);
    }
    void adult() { require(db.find("SELECT 1 FROM usr_account WHERE user_id=? AND age_status='MINOR'",s.user())==null,40319); }
    Api<?> write(Object input,Supplier<Object> block) {
        official();
        return writes.run(input,()->{official();return block.get();});
    }
    record Quote(String channel,long skuId,long productId,String title,String skuName,long unitPriceCents,long payAmountCents){}
    Quote price(TradeController.Item item) {
        adult();
        var p=db.find("SELECT sk.price_cents,sk.name,p.product_id,p.title,p.game "+StoreController.ADMITTED+
            " AND sk.sku_id=? AND p.purchase_mode='NORMAL' FOR SHARE",s.club(),s.client(),item.skuId());
        require(p!=null,40320);
        long unit=Checkout.unit(db,s.club(),p,item.addonIds());
        long total=Math.multiplyExact(unit,item.quantity());
        if(item.playerId()!=null) {
            var card=db.one("SELECT designation_bps FROM demo_talent WHERE club_id=? AND player_id=? AND available=1 AND catalog_state='PUBLISHED' FOR SHARE",s.club(),item.playerId());
            total=Math.addExact(total,Math.ceilDiv(Math.multiplyExact(total,num(card,"designation_bps")),10000L));
        }
        require(total>0 && total<=Integer.MAX_VALUE,40000);
        return new Quote(CHANNEL,item.skuId(),num(p,"product_id"),p.get("title").toString(),p.get("name").toString(),unit,total);
    }
    @PostMapping(ORDERS+"/quote") @Access(MEMBER)
    Api<?> quote(@Valid @RequestBody TradeController.Item item){official();return ok(price(item));}
    @PostMapping(ORDERS)
    Api<?> create(@Valid @RequestBody TradeController.Item item) {
        return write(item,()->createLine(item,price(item),null,0));
    }
    Map<String,Object> createLine(TradeController.Item item,Quote q,Long batch,long discount) {
        OpsPolicy.assertNewBusiness(db,s.user());
        require(item.expectedCents()!=null && item.expectedCents()==q.payAmountCents(),40900);
        Checkout.validateFields(db,s.club(),item);
        if(item.fromCart()) Checkout.consume(db,s.club(),s.user(),item);
        long id=id();
        require(discount>=0 && q.payAmountCents()>discount,40000);
        db.update("""
            INSERT INTO demo_order(club_id,order_id,buyer,sku_id,quantity,designation,addons,title,sku_name,urgent,
                amount_cents,status,batch_id,service_fields,coupon_discount_cents)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,'WAIT_PAY',?,?,?)
            """,s.club(),id,s.user(),q.skuId(),item.quantity(),item.playerId(),Checkout.json(Checkout.ids(item.addonIds())),
            q.title(),q.skuName(),item.urgent(),q.payAmountCents()-discount,batch,Checkout.json(item.fields()),discount);
        OrderRooms.create(db,s.club(),id,s.user(),true,false);
        return event(id,"WAIT_PAY","");
    }
    private Map<String,Object> event(long id,String type,String detail) { return event(id,type,detail,null); }
    private Map<String,Object> event(long id,String type,String detail,Long media) {
        db.update("INSERT INTO demo_event(club_id,order_id,actor,event_type,detail,media_id) VALUES(?,?,?,?,?,?)",s.club(),id,s.user(),type,detail,media);
        return db.one(SELECT+" AND order_id=?",s.club(),id);
    }
    private Map<String,Object> lock(long id) {
        return db.one("SELECT * FROM demo_order WHERE club_id=? AND order_id=? FOR UPDATE",s.club(),id);
    }
    private void release(Map<String,Object> row) {
        if(row.get("worker")==null || "COMPLETED".equals(row.get("status")))return;
        require(db.update("""
            UPDATE usr_player_global_busy_state SET serving_club_id=IF(active_serving_count=1,0,serving_club_id),
                active_serving_count=active_serving_count-1,version=version+1
            WHERE user_id=? AND serving_club_id=? AND active_serving_count>0
            """,row.get("worker"),s.club())==1,40901);
        team.releaseDemo(s.club(),num(row,"order_id"));
    }
    @GetMapping(ORDERS) @Access(MEMBER)
    Api<?> orders(){official();return ok(db.list(SELECT+" AND buyer=?"+RECENT,s.club(),s.user()));}
    @GetMapping(ORDERS+"/{id}") @Access(MEMBER)
    Api<?> order(@PathVariable long id){
        official();
        var o=db.one(SELECT+" AND order_id=? AND buyer=?",s.club(),id,s.user());
        o.put("progress",db.list("SELECT event_type type,detail,created_at createdAt,CONCAT('/api/v1/club/media/',club_id,'/',media_id) imageUrl FROM demo_event WHERE club_id=? AND order_id=? ORDER BY event_id",s.club(),id));
        o.put("refunds",db.list("SELECT refund_id refundId,amount_cents amountCents,status FROM demo_refund WHERE club_id=? AND order_id=?"+RECENT,s.club(),id));
        return ok(o);
    }
    @PostMapping(ORDERS+"/{id}/{step:confirm|cancel|accept}")
    Api<?> transition(@PathVariable long id,@PathVariable String step) {
        return write(List.of(id,step),()->{
            return transition(id,step,null);
        });
    }
    private Object transition(long id,String step,Long batch) {
        var row=lock(id);
        require(num(row,"buyer")==s.user() && (batch==null || num(row,"batch_id")==batch),40400);
        boolean accept=step.equals("accept");
        require((accept?"WAIT_ACCEPT":"WAIT_PAY").equals(row.get("status")) && num(row,"reserved_cents")==0,40907);
        if(accept) {
            team.assertReady(s.club(),id);
            require(db.find("SELECT 1 FROM demo_complaint WHERE club_id=? AND order_id=? AND state<>'CLOSED'",s.club(),id)==null,40907);
            release(row);
        }
        if(step.equals("confirm")) {
            adult();
            require(db.find("SELECT 1 "+StoreController.ADMITTED+" AND sk.sku_id=? AND p.purchase_mode='NORMAL' FOR SHARE",
                s.club(),s.client(),row.get("sku_id"))!=null,40320);
            require(db.find("SELECT 1 FROM demo_order WHERE club_id=? AND order_id=? AND created_at>UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE",
                s.club(),id)!=null,40907);
        }
        String next=accept?"COMPLETED":step.equals("cancel")?"CANCELLED":"WAIT_GRAB";
        db.update("UPDATE demo_order SET status=?,paid_at=IF(?='WAIT_GRAB',UTC_TIMESTAMP(3),paid_at) WHERE club_id=? AND order_id=?",next,next,s.club(),id);
        if("CANCELLED".equals(next)) Trade.releaseCoupon(db,s.club(),id,true);
        return event(id,next,"");
    }
    @PostMapping("/api/v1/demo/batches/{id}/confirm")
    Api<?> confirmBatch(@PathVariable long id) {
        return write(id,()->{
            var orders=db.list("SELECT order_id FROM demo_order WHERE club_id=? AND buyer=? AND batch_id=? ORDER BY order_id FOR UPDATE",
                s.club(),s.user(),id);
            require(!orders.isEmpty(),40400);
            for(var o:orders) transition(num(o,"order_id"),"confirm",id);
            return Map.of("channel",CHANNEL,"status","WAIT_GRAB","batchId",id);
        });
    }
    @GetMapping(HALL) @Access(BOOSTER)
    Api<?> hall(){
        official();
        return ok(shifts.hall(s.club(),s.player(),true));
    }
    @GetMapping(JOBS) @Access(BOOSTER)
    Api<?> jobs(){official();return ok(db.list(SELECT+"""
            AND (worker=? OR EXISTS(SELECT 1 FROM player_team_member m WHERE m.club_id=demo_order.club_id
                AND m.order_id=demo_order.order_id AND m.user_id=? AND m.status='SERVING'))
            """+RECENT,s.club(),s.user(),s.user()));}
    @PostMapping(HALL+"/{id}/grab") @Access(value=BOOSTER,write=true)
    Api<?> grab(@PathVariable long id){
        return write(id,()->{
            var row=lock(id);
            require("WAIT_GRAB".equals(row.get("status")) && num(row,"reserved_cents")==0 && num(row,"buyer")!=s.user(),40907);
            require(db.find("SELECT 1 FROM club_player_profile WHERE club_id=? AND user_id=? AND work_duty_status='ON_DUTY' FOR UPDATE",s.club(),s.user())!=null,40907);
            require(db.find("""
                SELECT 1 FROM usr_player_global_busy_state WHERE user_id=? AND active_serving_count>0 AND serving_club_id<>? FOR UPDATE
                """,s.user(),s.club())==null,40901);
            require(shifts.eligible(s.club(),s.player(),id,true),40907);
            require(db.update("""
                UPDATE usr_player_global_busy_state SET serving_club_id=?,active_serving_count=active_serving_count+1,version=version+1
                WHERE user_id=? AND (active_serving_count=0 OR serving_club_id=?)
                """,s.club(),s.user(),s.club())==1,40901);
            db.update("UPDATE demo_order SET worker=?,status='SERVING' WHERE club_id=? AND order_id=?",s.user(),s.club(),id);
            team.demoGrabbed(s.club(),id,s.player());
            return event(id,"SERVING","");
        });
    }
    @PostMapping(JOBS+"/{id}/{step:progress|complete}") @Access(value=BOOSTER,write=true)
    Api<?> submit(@PathVariable long id,@PathVariable String step,@Valid @RequestBody BoosterController.Update update){
        return write(List.of(id,step,update),()->{
            var row=lock(id);
            require("SERVING".equals(row.get("status")) && num(row,"reserved_cents")==0,40907);
            require(num(row,"worker")==s.user() || ("progress".equals(step) && db.find("""
                SELECT 1 FROM player_team_member WHERE club_id=? AND order_id=? AND user_id=? AND status='SERVING'
                """,s.club(),id,s.user())!=null),40907);
            team.assertReady(s.club(),id);
            MediaController.requireImage(db,s.club(),s.user(),update.mediaId(),"EVIDENCE");
            if(step.equals("complete")) db.update("UPDATE demo_order SET status='WAIT_ACCEPT' WHERE club_id=? AND order_id=?",s.club(),id);
            return event(id,step.equals("complete")?"WAIT_ACCEPT":"PROGRESS",update.detail(),update.mediaId());
        });
    }
    @PostMapping(ORDERS+"/{id}/refunds")
    Api<?> refund(@PathVariable long id,@Valid @RequestBody TradeController.Refund request){
        return write(List.of(id,request),()->{
            var row=lock(id);
            require(num(row,"buyer")==s.user(),40400);
            require(row.get("paid_at")!=null && num(row,"reserved_cents")==0 &&
                request.amountCents()<=num(row,"amount_cents")-num(row,"returned_cents"),40905);
            long refund=id();
            db.update("UPDATE demo_order SET reserved_cents=? WHERE club_id=? AND order_id=?",request.amountCents(),s.club(),id);
            db.update("INSERT INTO demo_refund(club_id,order_id,refund_id,amount_cents,reason,status) VALUES(?,?,?,?,?,'PENDING_FIRST')",
                s.club(),id,refund,request.amountCents(),request.reason());
            event(id,"PENDING_FIRST",request.reason());
            return Map.of("channel",CHANNEL,"refundId",refund,"status","PENDING_FIRST");
        });
    }
    // Recheck the exact assignment under lock both for the redacted queue and before idempotent replay.
    static void lockFinalGrant(Db db,Session s) {
        long uid=s.user(),club=s.club();
        // Match Writes' lock order; new staff, player, owner and membership rows reference this account.
        require(club==1 && db.find("SELECT 1 FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR UPDATE",uid)!=null,40302);
        require(db.find("""
            SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=1 AND club_status='ACTIVE'
              AND owner_user_id<>? FOR SHARE
            """,club,uid)!=null,40302);
        rejectOtherClubAuthority(db,club,uid);
        var player=db.find("SELECT work_duty_status FROM club_player_profile WHERE club_id=? AND user_id=? FOR SHARE",club,uid);
        require(player==null || "OFF_DUTY".equals(player.get("work_duty_status")),40302);
        var roles=db.list("""
            SELECT r.role_code<>'OWNER' AND r.permissions_json=JSON_ARRAY(?) sole_grant
            FROM club_staff st JOIN club_member_binding b USING(club_id,user_id)
            JOIN club_staff_role_rel sr USING(club_id,staff_id) JOIN club_role r USING(club_id,role_id)
            WHERE st.club_id=? AND st.user_id=? AND st.staff_id=? AND b.member_status='JOINED'
              AND st.staff_status='ACTIVE' AND st.is_super_manager=0 AND st.work_duty_status='OFF_DUTY'
            FOR SHARE
            """,FINAL_REFUND,club,uid,s.staff());
        require(roles.size()==1 && flag(roles.getFirst(),"sole_grant"),40302);
    }
    private static void rejectOtherClubAuthority(Db db,long club,long uid) {
        // Leaving a store does not revoke its merchant/player identity. Lock existing rows
        // even when inactive/unapproved so in-flight grant changes cannot bypass this check.
        require(db.find("SELECT 1 FROM club_tenant WHERE owner_user_id=? AND club_id<>? LIMIT 1 FOR SHARE",uid,club)==null,40302);
        require(db.list("SELECT staff_status='ACTIVE' live FROM club_staff WHERE user_id=? AND club_id<>? FOR SHARE",uid,club)
            .stream().noneMatch(row->flag(row,"live")),40302);
        require(db.list("SELECT audit_status='APPROVED' live FROM club_player_profile WHERE user_id=? AND club_id<>? FOR SHARE",uid,club)
            .stream().noneMatch(row->flag(row,"live")),40302);
        require(db.list("SELECT member_status='JOINED' live FROM club_member_binding WHERE user_id=? AND club_id<>? FOR SHARE",uid,club)
            .stream().noneMatch(row->flag(row,"live")),40302);
    }
    // Worker may have been cleared by a reassignment. V009 orders can also predate team membership.
    private static final String INDEPENDENT="""
        AND o.buyer<>? AND (o.worker IS NULL OR o.worker<>?)
        AND NOT EXISTS (SELECT 1 FROM player_team_member m JOIN player_team t USING(club_id,order_id)
            WHERE m.club_id=o.club_id AND m.order_id=o.order_id AND t.demo_id=m.order_id AND m.user_id=?
              AND m.status IN ('ACCEPTED','SERVING','REPLACED','COMPLETED'))
        AND NOT EXISTS (SELECT 1 FROM demo_event e WHERE e.club_id=o.club_id AND e.order_id=o.order_id
            AND e.actor=? AND e.event_type IN ('SERVING','PROGRESS','WAIT_ACCEPT'))
        """;
    @org.springframework.transaction.annotation.Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @GetMapping(REVIEWS) @Access(value=MERCHANT,permission="demo.read",alternativeRead=FINAL_REFUND)
    Api<?> refunds(){
        long uid=s.user();
        if(s.permissions().contains(FINAL_REFUND)) {
            lockFinalGrant(db,s);
            return ok(db.list("""
                SELECT r.refund_id refundId,r.order_id orderId,r.amount_cents amountCents,r.status,
                       o.channel,o.title,1 canReview FROM demo_refund r JOIN demo_order o USING(club_id,order_id)
                WHERE r.club_id=? AND r.status='PENDING_FINAL' AND r.first_uid<>? AND r.final_uid IS NULL
                  AND o.channel='DEMO_SIMULATED' AND o.paid_at IS NOT NULL AND o.reserved_cents=r.amount_cents
                """+INDEPENDENT+" ORDER BY r.created_at,r.refund_id LIMIT 100",s.club(),uid,uid,uid,uid,uid));
        }
        official();
        return ok(db.list("""
            SELECT refund_id refundId,r.order_id orderId,r.reason,r.amount_cents amountCents,
              r.status,o.channel,o.title,r.created_at createdAt,
              (r.status='PENDING_FIRST' AND ?
            """+INDEPENDENT+"""
              ) canReview FROM demo_refund r JOIN demo_order o USING(club_id,order_id)
            WHERE r.club_id=? ORDER BY r.created_at DESC LIMIT 100
            """,s.permissions().contains("demo.review"),uid,uid,uid,uid,s.club()));
    }
    @PostMapping(REVIEWS+"/{id}/cs-review") @Access(value=MERCHANT,permission="demo.review",write=true)
    Api<?> first(@PathVariable long id,@Valid @RequestBody TradeController.Review review){return review(id,review,false);}
    @PostMapping(REVIEWS+"/{id}/approve-online") @Access(value=MERCHANT,permission=FINAL_REFUND,write=true)
    Api<?> last(@PathVariable long id,@Valid @RequestBody TradeController.Review review){return review(id,review,true);}
    private Api<?> review(long id,TradeController.Review input,boolean last){
        return write(List.of(id,input),()->{
            var r=db.one("SELECT * FROM demo_refund WHERE club_id=? AND refund_id=? FOR UPDATE",s.club(),id);
            long order=num(r,"order_id"),amount=num(r,"amount_cents");
            var row=lock(order);
            long uid=s.user();
            require(CHANNEL.equals(row.get("channel")) && row.get("paid_at")!=null && num(row,"reserved_cents")==amount
                && r.get("final_uid")==null && (last?"PENDING_FINAL":"PENDING_FIRST").equals(r.get("status"))
                && (last?r.get("first_uid")!=null && num(r,"first_uid")!=uid:r.get("first_uid")==null),40905);
            require(db.find("SELECT 1 FROM demo_order o WHERE o.club_id=? AND o.order_id=? "+INDEPENDENT+" FOR SHARE",
                s.club(),order,uid,uid,uid,uid)!=null,40905);
            String status=!input.approve()?"REJECTED":last?"RETURNED":"PENDING_FINAL";
            if(!input.approve() || last) {
                boolean full=input.approve() && num(row,"returned_cents")+amount==num(row,"amount_cents");
                if(full)release(row);
                db.update("""
                    UPDATE demo_order SET reserved_cents=0,returned_cents=returned_cents+?,status=IF(?,'REFUNDED',status)
                    WHERE club_id=? AND order_id=?
                    """,input.approve()?amount:0,full,s.club(),order);
            }
            db.update("UPDATE demo_refund SET status=?,"+(last?"final_uid":"first_uid")+"=? WHERE club_id=? AND refund_id=?",status,s.user(),s.club(),id);
            var updated=event(order,status,"");
            return last?Map.of("channel",CHANNEL,"orderId",order,"refundId",id,"status",updated.get("status"),
                "refundStatus",status):updated;
        });
    }
}
