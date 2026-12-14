package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.MerchantOperationsController.*;

// A referral is never a proposal for a version, much less an activation.
// There is no arbitrary merchant identifier, credential, payload or callback destination.
@RestController
@RequestMapping("/merchant-api/v1/payment-change-requests")
class MerchantPaymentChanges {
    private final Db db;
    private final Session s;
    private final Writes writes;

    MerchantPaymentChanges(Db db,Session s,Writes writes) {
        this.db=db;this.s=s;this.writes=writes;
    }

    static final String LIST="""
        SELECT q.club_id clubId,q.request_id requestId,q.category,q.reason_code reasonCode,q.opened_at openedAt,
            COALESCE(r.outcome,'OPEN') status,r.handled_at handledAt
        FROM merchant_payment_change q LEFT JOIN merchant_payment_change_receipt r USING(club_id,request_id)
        """;
    @GetMapping @Access(value=MERCHANT,permission="finance.read")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> history(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int size) {
        grant(db,s,true,"finance.read");
        return ok(page(db.list(LIST+"""
            WHERE q.club_id=? ORDER BY q.opened_at DESC,q.request_id DESC LIMIT ? OFFSET ?
            """,s.club(),size+1,offset(page,size)),page,size));
    }

    @PostMapping @Access(value=MERCHANT,permission="finance.read",write=true)
    Api<?> open(@RequestBody JsonNode input) {
        require(input.isObject() && input.size()==2 && input.path("category").isTextual()
            && input.path("reasonCode").isTextual(),40000);
        String category=input.get("category").textValue(),reason=input.get("reasonCode").textValue();
        require(switch(category) {
            case "SUBJECT" -> reason.equals("REGISTRATION_CHANGED");
            case "SETTLEMENT" -> reason.equals("BANK_CHANGED");
            case "AUTHORIZATION" -> Set.of("GRANT_EXPIRING","SUSPENDED").contains(reason);
            default -> false;
        },40000);
        return writes.run(()->{
            // Serialize live-owner checks and avoid two keys opening the same pending category.
            db.one("SELECT 1 FROM club_tenant WHERE club_id=? FOR UPDATE",s.club());
            return grant(db,s,true,"finance.read");
        },List.of(category,reason),()->{
            require(db.find("SELECT 1 FROM gov_close_request WHERE club_id=? FOR SHARE",s.club())==null,40907);
            require(db.find("""
                SELECT 1 FROM merchant_payment_change q LEFT JOIN merchant_payment_change_receipt r USING(club_id,request_id)
                WHERE q.club_id=? AND q.category=? AND r.request_id IS NULL LIMIT 1 FOR UPDATE
                """,s.club(),category)==null,40907);
            long request=id();
            db.update("""
                INSERT INTO merchant_payment_change(club_id,request_id,opened_by_staff_id,category,reason_code)
                VALUES(?,?,?,?,?)
                """,s.club(),request,s.staff(),category,reason);
            return Map.of("requestId",request,"category",category,"reasonCode",reason,"status","OPEN");
        });
    }
}

@RestController
@RequestMapping("/platform-api/v1/ops/payment-change-requests")
class PlatformPaymentChanges {
    private final Db db;
    private final PlatformSession web;
    PlatformPaymentChanges(Db db,PlatformSession web){this.db=db;this.web=web;}

    @GetMapping @PlatformAccess("A3.read")
    Api<?> inbox(@RequestParam(required=false) Long clubId,@RequestParam(defaultValue="true") boolean pending,
                 @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="30") int size) {
        require(clubId==null || clubId>0,40000);
        return web.read("referrals:"+(clubId==null?"all":clubId),()->page(db.list(MerchantPaymentChanges.LIST+"""
            WHERE (? IS NULL OR q.club_id=?) AND (?=0 OR r.request_id IS NULL)
            ORDER BY q.opened_at DESC,q.club_id,q.request_id DESC LIMIT ? OFFSET ?
            """,clubId,clubId,pending,size+1,offset(page,size)),page,size));
    }

    @PostMapping("/{id}/receipt") @PlatformAccess("A3.write")
    Api<?> receipt(@PathVariable long id,@RequestParam long clubId,@RequestBody JsonNode input) {
        require(id>0 && clubId>0 && input.isObject() && input.size()==1 && input.path("outcome").isTextual(),40000);
        String outcome=input.get("outcome").textValue();
        require(Set.of("REFERRED","DECLINED").contains(outcome),40000);
        return web.write("referral:"+clubId+":"+id,List.of(clubId,id,outcome),()->{
            var row=db.one("""
                SELECT s.user_id opener,u.id_card_hash person,t.owner_user_id ownerId
                FROM merchant_payment_change q JOIN club_staff s
                    ON s.club_id=q.club_id AND s.staff_id=q.opened_by_staff_id
                JOIN usr_account u ON u.user_id=s.user_id JOIN club_tenant t ON t.club_id=q.club_id
                WHERE q.club_id=? AND q.request_id=? AND t.is_official_demo=0 FOR UPDATE
                """,clubId,id);
            require(num(row,"opener")!=web.actor() && num(row,"ownerId")!=web.actor()
                && !web.person().equalsIgnoreCase((String)row.get("person")),40302);
        },()->{
            require(db.find("SELECT 1 FROM merchant_payment_change_receipt WHERE club_id=? AND request_id=? FOR UPDATE",
                clubId,id)==null,40907);
            db.update("""
                INSERT INTO merchant_payment_change_receipt(club_id,request_id,handled_by,outcome) VALUES(?,?,?,?)
                """,clubId,id,web.actor(),outcome);
            return Map.of("clubId",clubId,"requestId",id,"status",outcome);
        });
    }
}
