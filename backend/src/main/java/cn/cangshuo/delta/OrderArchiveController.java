package cn.cangshuo.delta;

import java.security.MessageDigest;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import static cn.cangshuo.delta.Access.Scope.ACCOUNT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

// Only the original buyer can inspect paid orders. This grants no access
// to a shop, its chat or its media routes and never changes the active club.
@RestController
@Access(ACCOUNT)
@RequestMapping("/api/v1")
class OrderArchiveController {
    private final Db db;
    private final Session s;
    private final Writes writes;
    private final Settlement settlement;
    private final Gateway gateway;
    private final OriginalRefundPolicy refunds;

    OrderArchiveController(Db db,Session s,Writes writes,Settlement settlement,Gateway gateway,OriginalRefundPolicy refunds) {
        this.db=db;this.s=s;this.writes=writes;this.settlement=settlement;this.gateway=gateway;this.refunds=refunds;
    }
    private static final String OWN="""
        FROM trd_order o JOIN club_tenant t ON t.club_id=o.club_id
        JOIN club_member_binding b ON b.club_id=o.club_id AND b.user_id=o.customer_user_id
        WHERE o.customer_user_id=? AND t.is_official_demo=0 AND o.paid_at IS NOT NULL
          AND (o.order_status IN ('COMPLETED','REFUNDED') OR
               (b.member_status='BLOCKED' AND o.order_status IN ('WAIT_GRAB','SERVING','WAIT_CONFIRM')))
          AND (b.member_status IN ('JOINED','BLOCKED') OR (b.member_status='LEFT' AND b.left_at>=o.paid_at))
        """;
    private static final String SUMMARY="""
        SELECT o.club_id clubId,t.club_name clubName,o.order_id orderId,o.order_no orderNo,
          o.product_snapshot_json->>'$.title' title,o.paid_at paidAt,o.pay_amount_cents paidCents,
          o.refunded_online_cents refundedCents,o.order_status status,b.member_status membership
        """+OWN;

    @GetMapping("/order-archive")
    @Transactional(readOnly=true)
    public Api<?> list(@RequestParam(defaultValue="0") long after) {
        require(after>=0,40000);
        String sort=" ORDER BY o.paid_at DESC,o.order_id DESC LIMIT 31";
        List<Map<String,Object>> rows;
        if(after==0) rows=db.list(SUMMARY+sort,s.user());
        else {
            var cursor=db.one("SELECT o.paid_at "+OWN+" AND o.order_id=?",s.user(),after);
            rows=db.list(SUMMARY+" AND (o.paid_at,o.order_id)<(?,?)"+sort,s.user(),cursor.get("paid_at"),after);
        }
        return ok(Map.of("items",rows.subList(0,Math.min(30,rows.size())),
            "nextOrderId",rows.size()>30?num(rows.get(29),"orderId"):0L));
    }
    private Map<String,Object> own(long club,long order,boolean lock) {
        return db.one(SUMMARY+" AND o.club_id=? AND o.order_id=?"+(lock?" FOR UPDATE":""),s.user(),club,order);
    }
    // The paid order, original binding and buyer are verified by own(). A
    // complaint never authorizes money, even after a full refund or a year.
    private boolean canSeekReview(long club,boolean lock) {
        return db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=?",s.user())==null
            && db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' AND is_official_demo=0"
                +(lock?" FOR SHARE":""),club)!=null;
    }

    private static final String REFUNDS="""
        SELECT refund_id refundId,order_id orderId,refund_amount_cents amountCents,refund_status status,
          created_at createdAt FROM trd_order_refund WHERE club_id=? AND customer_user_id=?
        """;
    @GetMapping("/order-archive/{club}/{id}")
    @Transactional(readOnly=true)
    public Api<?> detail(@RequestHeader("X-Club-Id") long header,@PathVariable long club,@PathVariable long id) {
        require(club>0 && header==club,40301);
        var order=own(club,id,false);
        boolean restricted=!"JOINED".equals(order.get("membership"));
        boolean review=restricted && canSeekReview(club,false);
        order.put("canApply",restricted && refunds.fromArchive(club,id,s.user(),false));
        order.put("refunds",db.list(REFUNDS+" AND order_id=? ORDER BY created_at DESC,refund_id DESC LIMIT 100",club,s.user(),id));
        var complaint=db.find("SELECT state,platform_closed FROM order_complaint WHERE club_id=? AND order_id=? AND customer_user_id=?",club,id,s.user());
        order.put("canComplain",review && complaint==null);
        order.put("canAppeal",review && complaint!=null && "CLOSED".equals(complaint.get("state"))
            && !gateway.maintenance() && !appealed(club,id));
        if(complaint!=null) {
            order.put("complaintState",complaint.get("state"));
            if("CLOSED".equals(complaint.get("state"))) {
                // Only the public outcome, never internal remarks, reviewer IDs
                // or any other audit fields, is part of the buyer's projection.
                var outcome=db.find("""
                    SELECT CASE WHEN new_value='CLOSED' THEN 'NO_REFUND_REQUEST'
                        WHEN LEFT(new_value,15)='WAIT_CS_REVIEW:' THEN 'REFUND_REQUESTED'
                        ELSE 'CLOSED' END outcome
                    FROM merchant_audit WHERE club_id=? AND target_id=? AND action='VERDICT'
                    ORDER BY (previous_value='APPEALED') DESC,created_at DESC,audit_id DESC LIMIT 1
                    """,club,id);
                if(Db.flag(complaint,"platform_closed"))order.put("complaintOutcome","NO_REFUND_REQUEST");
                else if(outcome!=null) order.put("complaintOutcome",outcome.get("outcome"));
            }
        }
        return ok(order);
    }

    @GetMapping("/my/refunds/{id}")
    @Transactional(readOnly=true)
    public Api<?> progress(@RequestHeader("X-Club-Id") long club,@PathVariable long id) {
        var row=db.one(REFUNDS+" AND refund_id=?",club,s.user(),id);
        own(club,num(row,"orderId"),false);
        return ok(row);
    }

    // Invoked by Writes with the active account locked, before checking the key.
    private long target(long club,long id) {
        require(club>0 && id>0,40000);
        require(!"JOINED".equals(own(club,id,true).get("membership")),40301);
        return club;
    }
    record Request(@NotNull JsonNode amountCents,@NotBlank @Size(max=500) String reason) {}
    @PostMapping(value="/orders/{id}/refunds",params="scope=archive") @Access(value=ACCOUNT,write=true)
    Api<?> refund(@RequestHeader("X-Club-Id") long club,@PathVariable long id,@RequestBody @Valid Request body) {
        var amount=body.amountCents();
        require(amount.isIntegralNumber() && amount.canConvertToLong() && amount.longValue()>0,40000);
        return writes.run(()->target(club,id),List.of(id,body),()->{
            require(refunds.fromArchive(club,id,s.user(),true),40907);
            // Creates WAIT_CS_REVIEW only. Never approve or make a payment here.
            return settlement.apply(id,new TradeController.Refund(amount.longValue(),body.reason().strip()));
        });
    }

    @PostMapping(value="/orders/{id}/complaints",params="scope=archive",consumes="multipart/form-data")
    @Access(value=ACCOUNT,write=true)
    Api<?> complaint(@RequestHeader("X-Club-Id") long club,@PathVariable long id,@RequestParam String reason,
                     @RequestPart(required=false) MultipartFile file) throws Exception {
        String text=reason.strip();
        require(!text.isEmpty() && text.length()<=1000,40000);
        if(file!=null) {
            require(file.getSize()<=5L*1024*1024,41300);
            require(Set.of("image/png","image/jpeg").contains(Objects.toString(file.getContentType(),"")),40000);
        }
        var asset=file==null?null:MediaController.validate(file);
        String digest=asset==null?"":HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(asset.bytes()));
        return writes.run(()->target(club,id),List.of(id,text,digest),()->{
            require(canSeekReview(club,true),40907);
            require(db.find("SELECT 1 FROM order_complaint WHERE club_id=? AND order_id=? FOR UPDATE",club,id)==null,40907);
            Long media=null;
            if(asset!=null) {
                media=Db.id();
                db.update("""
                    INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,sha256,bytes_count)
                    VALUES(?,?,?,'EVIDENCE',?,?,?,?)
                    """,club,media,s.user(),asset.mime(),asset.bytes(),digest,asset.bytes().length);
            }
            db.update("""
                INSERT INTO order_complaint(club_id,order_id,customer_user_id,reason,evidence_media_id)
                VALUES(?,?,?,?,?)
                """,club,id,s.user(),text,media);
            return Map.of("orderId",id,"state","OPEN");
        });
    }
    private boolean appealed(long club,long id) {
        return db.find("""
            SELECT 1 FROM merchant_audit WHERE club_id=? AND action='VERDICT' AND target_id=?
                AND previous_value='APPEALED'
            UNION ALL SELECT 1 FROM order_complaint WHERE club_id=? AND order_id=? AND platform_appeal_done=1 LIMIT 1
            """,club,id,club,id)!=null;
    }
    @PostMapping("/orders/{id}/complaints/appeal") @Access(value=ACCOUNT,write=true)
    Api<?> appeal(@RequestHeader("X-Club-Id") long club,@PathVariable long id) {
        return writes.run(()->target(club,id),id,()->{
            require(canSeekReview(club,true),40907);
            require(!appealed(club,id) && db.update("""
                UPDATE order_complaint SET state='APPEALED',platform_closed=0 WHERE club_id=? AND order_id=?
                    AND customer_user_id=? AND state='CLOSED'
                """,club,id,s.user())==1,40907);
            return Map.of("orderId",id,"state","APPEALED");
        });
    }
}
