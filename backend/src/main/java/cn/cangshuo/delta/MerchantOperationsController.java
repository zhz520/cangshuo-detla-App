package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

// Internal read models. Deliberately independent of customer checkout, payout and
// refund decisions: existing endpoints remain the only way to move those states.
@RestController
@RequestMapping("/merchant-api/v1")
class MerchantOperationsController {
    private final Session s;
    private final Db db;
    private final Writes writes;

    MerchantOperationsController(Session s,Db db,Writes writes) {
        this.s=s;this.db=db;this.writes=writes;
    }

    // Hold the same tenant and role records as the RBAC editor until the sensitive
    // read or the write (including an idempotent replay) has completed.
    static long grant(Db db,Session s,boolean owner,String... codes) {
        var tenant=db.find("""
            SELECT owner_user_id FROM club_tenant
            WHERE club_id=? AND club_status='ACTIVE' AND is_official_demo=0 FOR SHARE
            """,s.club());
        require(tenant!=null && (!owner || num(tenant,"owner_user_id")==s.user()),40302);
        for(String code:codes)require(db.find("""
            SELECT r.role_id FROM club_staff st JOIN club_staff_role_rel sr USING(club_id,staff_id)
            JOIN club_role r USING(club_id,role_id)
            WHERE st.club_id=? AND st.user_id=? AND st.staff_id=? AND st.staff_status='ACTIVE'
              AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE(?)) ORDER BY r.role_id LIMIT 1 FOR SHARE
            """,s.club(),s.user(),s.staff(),code)!=null,40302);
        return s.club();
    }

    static int offset(int page,int size) {
        require(page>=1 && page<=10000 && size>=1 && size<=100,40000);
        return (page-1)*size;
    }
    static Map<String,Object> page(List<Map<String,Object>> rows,int page,int size) {
        return Map.of("items",rows.stream().limit(size).toList(),"page",page,"size",size,"hasMore",rows.size()>size);
    }

    record Period(LocalDateTime start,LocalDateTime end) {
        static Period of(Db db,LocalDate from,LocalDate to) {
            var today=db.jdbcTime().plusHours(8).toLocalDate();
            require(from!=null && to!=null && from.getYear()>=2000 && !to.isAfter(today)
                && !from.isAfter(to) && to.isBefore(from.plusDays(93)),40000);
            return new Period(from.atStartOfDay().minusHours(8),to.plusDays(1).atStartOfDay().minusHours(8));
        }
    }

    enum Status { WAIT_PAY, CANCELLED, WAIT_GRAB, SERVING, WAIT_CONFIRM, COMPLETED, REFUNDED }
    private static final String ORDER="""
        SELECT o.order_id orderId,o.order_no orderNo,o.order_status status,o.order_mode mode,
           o.product_id productId,o.sku_id skuId,o.product_snapshot_json->>'$.title' title,
           o.product_snapshot_json->>'$.name' skuName,o.product_snapshot_json->>'$.quantity' quantity,
           o.primary_player_profile_id playerId,o.required_player_count teamSize,o.is_urgent urgent,
           o.created_at createdAt,o.paid_at paidAt,o.completed_at completedAt,
           o.pay_amount_cents amountCents,o.refunded_online_cents returnedCents,o.refund_pending_cents pendingCents,
           o.settled_status settlement,c.state complaintStatus,
           EXISTS(SELECT 1 FROM player_replacement pr WHERE pr.club_id=o.club_id
              AND pr.pending_order=o.order_id) replacementPending
        FROM trd_order o JOIN club_tenant t USING(club_id) LEFT JOIN order_complaint c USING(club_id,order_id)
        WHERE o.club_id=? AND t.is_official_demo=0
        """;

    @GetMapping("/orders/search") @Access(value=MERCHANT,permission="orders.read")
    Api<?> search(@RequestParam(required=false) Status status,@RequestParam(required=false) String orderNo,
                  @RequestParam(required=false) Long productId,@RequestParam(required=false) Long playerId,
                  @RequestParam(required=false) Boolean urgent,@RequestParam(required=false) LocalDate from,
                  @RequestParam(required=false) LocalDate to,@RequestParam(defaultValue="1") int page,
                  @RequestParam(defaultValue="30") int size) {
        var params=new ArrayList<Object>();
        params.add(s.club());
        var sql=new StringBuilder(ORDER);
        if(status!=null){sql.append(" AND o.order_status=?");params.add(status.name());}
        if(orderNo!=null) {
            require(orderNo.matches("[A-Za-z0-9_.:-]{1,32}"),40000);
            sql.append(" AND o.order_no=?");params.add(orderNo);
        }
        if(productId!=null) {
            require(productId>0,40000);
            sql.append(" AND o.product_id=?");params.add(productId);
        }
        if(playerId!=null) {
            require(playerId>0,40000);
            sql.append("""
                 AND (o.primary_player_profile_id=? OR EXISTS (SELECT 1 FROM order_player p
                       WHERE p.club_id=o.club_id AND p.order_id=o.order_id AND p.player_profile_id=?))
                """);
            params.add(playerId);params.add(playerId);
        }
        if(urgent!=null){sql.append(" AND o.is_urgent=?");params.add(urgent);}
        if(from!=null || to!=null) {
            Period period=Period.of(db,from,to);
            sql.append(" AND o.created_at>=? AND o.created_at<?");
            params.add(period.start());params.add(period.end());
        }
        sql.append(" ORDER BY o.created_at DESC,o.order_id DESC LIMIT ? OFFSET ?");
        params.add(size+1);params.add(offset(page,size));
        return ok(page(db.list(sql.toString(),params.toArray()),page,size));
    }

    @GetMapping("/orders/{id}") @Access(value=MERCHANT,permission="orders.read")
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Api<?> order(@PathVariable long id,@RequestParam(defaultValue="1") int timelinePage) {
        grant(db,s,false,"orders.read");
        boolean finance=s.permissions().contains("finance.read");
        if(finance)grant(db,s,false,"finance.read");
        var row=db.one(ORDER+" AND o.order_id=?",s.club(),id);
        row.put("players",db.list("""
            SELECT x.player_profile_id playerId,p.stage_nickname name,x.state,x.share_bps shareBps
            FROM order_player x JOIN club_player_profile p USING(club_id,player_profile_id)
            WHERE x.club_id=? AND x.order_id=? ORDER BY x.player_profile_id
            """,s.club(),id));
        // Do not mix raw service fields, evidence, review authors or chat messages into a timeline.
        var events=db.list("""
            WITH target AS (SELECT club_id,order_id,created_at,paid_at,completed_at FROM trd_order
                            WHERE club_id=? AND order_id=?)
            SELECT 'CREATED' kind,created_at occurredAt,0 eventId FROM target
            UNION ALL SELECT 'PAID',paid_at,0 FROM target WHERE paid_at IS NOT NULL
            UNION ALL SELECT 'COMPLETED',completed_at,0 FROM target WHERE completed_at IS NOT NULL
            UNION ALL SELECT p.event_type,p.created_at,p.event_id FROM target JOIN order_progress p USING(club_id,order_id)
            UNION ALL SELECT 'REPLACEMENT_REQUEST',r.created_at,r.request_id
                      FROM target JOIN player_replacement r USING(club_id,order_id)
            UNION ALL SELECT CONCAT('REPLACEMENT_',r.status),r.reviewed_at,r.request_id
                      FROM target JOIN player_replacement r USING(club_id,order_id) WHERE r.reviewed_at IS NOT NULL
            UNION ALL SELECT 'REFUND_REQUEST',r.created_at,r.refund_id FROM target JOIN trd_order_refund r USING(club_id,order_id)
            UNION ALL SELECT CONCAT('REFUND_',r.refund_status),r.updated_at,r.refund_id
                      FROM target JOIN trd_order_refund r USING(club_id,order_id) WHERE r.refund_status<>'WAIT_CS_REVIEW'
            ORDER BY occurredAt DESC,eventId DESC,kind DESC LIMIT 101 OFFSET ?
            """,s.club(),id,offset(timelinePage,100));
        row.put("timeline",page(events,timelinePage,100));
        row.put("refunds",db.list("""
            SELECT r.refund_id refundId,r.refund_status status,r.refund_amount_cents amountCents,
              r.refund_mode mode,r.refund_phase phase,r.platform_fee_return_cents feeReturnCents,
              r.cs_reviewed_at reviewedAt,r.manager_approved_at approvedAt,r.updated_at updatedAt
            FROM trd_order_refund r WHERE r.club_id=? AND r.order_id=? ORDER BY r.created_at DESC,r.refund_id DESC LIMIT 100
            """,s.club(),id));
        row.put("refundLegs",db.list("""
            SELECT l.refund_id refundId,l.leg,a.state,a.amount_cents amountCents FROM refund_leg l
            JOIN fin_action a USING(club_id,order_id,action_id) WHERE l.club_id=? AND l.order_id=?
            ORDER BY l.refund_id,l.leg LIMIT 300
            """,s.club(),id));
        if(!finance) {
            for(Object item:(List<?>)row.get("players"))((Map<?,?>)item).remove("shareBps");
            for(Object item:(List<?>)row.get("refunds"))((Map<?,?>)item).remove("feeReturnCents");
            for(Object item:(List<?>)row.get("refundLegs")) {
                var leg=(Map<?,?>)item;
                if(!"CUSTOMER_REFUND".equals(leg.get("leg")))leg.remove("amountCents");
            }
        }
        return ok(row);
    }

    // The high-entropy database nonce never travels to the client. Bind the digest
    // to a particular tenant and acting employee, not to an order or username.
    private static final String REVIEW_REF="SHA2(CONCAT(HEX(x.review_ref),':',x.club_id,':',?,':',?),256)";
    private Map<String,Object> locate(String ref) {
        require(ref.matches("[0-9a-f]{64}"),40400);
        return db.one("""
            SELECT order_id orderId,player_profile_id playerId FROM merchant_review_ref x
            WHERE x.club_id=? AND
            """+REVIEW_REF+"=?",s.club(),s.staff(),s.user(),ref);
    }

    @GetMapping("/reviews") @Access(value=MERCHANT,permission="orders.manage")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> reviews(@RequestParam(required=false) Long playerId,@RequestParam(required=false) Integer stars,
                          @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int size) {
        grant(db,s,false,"orders.read","orders.manage");
        require((playerId==null || playerId>0) && (stars==null || stars>=1 && stars<=5),40000);
        boolean web="MERCHANT_WEB".equals(s.client());
        String hint=web?"""
              ,(r.customer_user_id<>? AND NOT EXISTS(SELECT 1
                 FROM order_player z JOIN club_player_profile q USING(club_id,player_profile_id)
                 WHERE z.club_id=r.club_id AND z.order_id=r.order_id AND q.user_id=?)) canHide
            """:"";
        var args=new ArrayList<Object>(List.of(s.staff(),s.user()));
        if(web){args.add(s.user());args.add(s.user());}
        Collections.addAll(args,s.club(),playerId,playerId,stars,stars,size+1,offset(page,size));
        var rows=db.list("""
            SELECT %s reviewRef,r.player_profile_id playerId,r.stars,r.body,r.tags,
              COALESCE(JSON_LENGTH(r.photos),0) photoCount,
              DATE(r.published_at+INTERVAL 8 HOUR) publishedDay,p.stage_nickname name %s
            FROM player_review r JOIN club_player_profile p USING(club_id,player_profile_id)
              JOIN merchant_review_ref x ON x.club_id=r.club_id AND x.order_id=r.order_id
                  AND x.player_profile_id=r.player_profile_id
            WHERE r.club_id=? AND r.published_at<=UTC_TIMESTAMP(3)
              AND (? IS NULL OR r.player_profile_id=?) AND (? IS NULL OR r.stars=?)
            ORDER BY publishedDay DESC,reviewRef LIMIT ? OFFSET ?
            """.formatted(REVIEW_REF,hint),args.toArray());
        for(var row:rows) {
            row.put("tags",Checkout.strings(row.get("tags")));
            if(web)row.put("canHide",flag(row,"canHide"));
        }
        return ok(page(rows,page,size));
    }

    @GetMapping("/reviews/{ref}/media/{position}") @Access(value=MERCHANT,permission="orders.manage")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ResponseEntity<byte[]> reviewImage(@PathVariable String ref,@PathVariable int position) {
        grant(db,s,false,"orders.read","orders.manage");
        require(position>=0 && position<6,40400);
        var key=locate(ref);
        var img=db.one("""
            SELECT m.mime_type,m.content FROM player_review r JOIN media_file m
              ON m.club_id=r.club_id AND m.owner_user_id=r.customer_user_id AND m.scope='REVIEW'
            WHERE r.club_id=? AND r.order_id=? AND r.player_profile_id=? AND r.published_at<=UTC_TIMESTAMP(3)
              AND m.media_id=CAST(JSON_UNQUOTE(JSON_EXTRACT(r.photos,CONCAT('$[',?,']'))) AS UNSIGNED)
              AND m.public_path IS NULL
              AND m.mime_type IN ('image/jpeg','image/png') AND OCTET_LENGTH(m.content) BETWEEN 1 AND 5242880 FOR SHARE
            """,s.club(),key.get("orderId"),key.get("playerId"),position);
        return ResponseEntity.ok().header("X-Content-Type-Options","nosniff").cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType(img.get("mime_type").toString())).body((byte[])img.get("content"));
    }

    enum Violation { SPAM, HARASSMENT, PERSONAL_INFO, UNLAWFUL_CONTENT }
    record Hide(Violation reason) {}

    @PostMapping("/reviews/{ref}/hide") @Access(value=MERCHANT,permission="orders.manage",write=true)
    Api<?> hide(@PathVariable String ref,@RequestBody Hide input) {
        require(input.reason()!=null,40000);
        return writes.run(()->grant(db,s,false,"orders.read","orders.manage"),List.of(ref,input),()->{
            var key=locate(ref);
            long order=num(key,"orderId"),player=num(key,"playerId");
            var review=db.one("""
                SELECT customer_user_id FROM player_review
                WHERE club_id=? AND order_id=? AND player_profile_id=? AND published_at<=UTC_TIMESTAMP(3) FOR UPDATE
                """,s.club(),order,player);
            require(num(review,"customer_user_id")!=s.user() && db.find("""
                SELECT 1 FROM order_player x JOIN club_player_profile p USING(club_id,player_profile_id)
                WHERE x.club_id=? AND x.order_id=? AND p.user_id=? LIMIT 1 FOR SHARE
                """,s.club(),order,s.user())==null,40302);
            require(db.update("""
                UPDATE player_review SET published_at=NULL
                WHERE club_id=? AND order_id=? AND player_profile_id=? AND published_at IS NOT NULL
                """,s.club(),order,player)==1,40907);
            long audit=id();
            db.update("""
                INSERT INTO merchant_audit(club_id,audit_id,staff_id,action,target_id,previous_value,new_value,reason)
                VALUES(?,?,?,'HIDE_REVIEW',?,?,'HIDDEN',?)
                """,s.club(),audit,s.staff(),order,"PLAYER:"+player,input.reason().name());
            return Map.of("reviewRef",ref,"status","HIDDEN");
        });
    }

    // Successful grabs only: a rejected or rolled-back request is not an idempotency receipt.
    // No bypass for the live adult, deposit, schedule, tier or cross-club busy checks.
    @GetMapping("/players/terms") @Access(value=MERCHANT,permission="players.manage")
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=8)
    public Api<?> terms(@RequestParam(required=false) Long playerId,@RequestParam(defaultValue="1") int page,
                        @RequestParam(defaultValue="30") int size) {
        grant(db,s,false,"players.manage","finance.read");
        require(playerId==null || playerId>0,40000);
        var rows=db.list("""
            SELECT p.player_profile_id playerId,p.stage_nickname name,p.level_id levelId,
              p.commission_share_bps shareBps,p.deposit_paid_cents paidDepositCents,
              t.default_deposit_cents defaultDepositCents,
              IF(p.deposit_required_cents<0,NULL,p.deposit_required_cents) overrideDepositCents,
              IF(p.deposit_required_cents<0,t.default_deposit_cents,p.deposit_required_cents) requiredDepositCents,
              (SELECT COUNT(*) FROM api_idempotency i WHERE i.club_id=p.club_id AND i.user_id=p.user_id
                  AND i.operation='BoosterController.grab' AND i.created_at>UTC_TIMESTAMP(3)-INTERVAL 1 HOUR) grabsLastHour
            FROM club_player_profile p JOIN club_tenant t USING(club_id)
            WHERE p.club_id=? AND p.audit_status<>'TERMINATED' AND (? IS NULL OR p.player_profile_id=?)
            ORDER BY p.player_profile_id LIMIT ? OFFSET ?
            """,s.club(),playerId,playerId,size+1,offset(page,size));
        return ok(page(rows,page,size));
    }

    @GetMapping("/finance/recovery") @Access(value=MERCHANT,permission="finance.read")
    Api<?> recovery(@RequestParam(required=false) Long playerId,@RequestParam(defaultValue="1") int page,
                    @RequestParam(defaultValue="30") int size) {
        require(playerId==null || playerId>0,40000);
        var rows=db.list("""
            SELECT r.posting_id postingId,r.order_id orderId,r.player_profile_id playerId,p.stage_nickname name,
              r.refund_id refundId,r.source_order_id sourceOrderId,r.charged_cents chargedCents,
              r.recovered_cents recoveredCents,r.posted_at postedAt,e.recovery_due_cents currentDueCents
            FROM player_recovery_posting r JOIN player_earning e USING(club_id,order_id,player_profile_id)
            JOIN club_player_profile p USING(club_id,player_profile_id)
            WHERE r.club_id=? AND (? IS NULL OR r.player_profile_id=?)
            ORDER BY r.posted_at DESC,r.posting_id DESC LIMIT ? OFFSET ?
            """,s.club(),playerId,playerId,size+1,offset(page,size));
        return ok(page(rows,page,size));
    }
}
