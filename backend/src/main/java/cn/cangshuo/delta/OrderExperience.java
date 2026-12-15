package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@RequestMapping("/api/v1")
@Access(MEMBER)
class OrderExperience implements AccountClosureCheck {
    private final Db db;
    private final Session s;
    private final Writes writes;
    private final BoosterTeam team;
    private final HttpServletRequest request;
    OrderExperience(Db db,Session s,Writes writes,BoosterTeam team,HttpServletRequest request) {
        this.db=db;this.s=s;this.writes=writes;this.team=team;this.request=request;
    }
    public boolean blocked(long userId) {
        return db.find("SELECT 1 FROM demo_complaint WHERE customer_user_id=? AND state<>'CLOSED' LIMIT 1",userId)!=null;
    }
    private boolean official() {
        return db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=1",s.club())!=null;
    }
    private boolean demo() {
        boolean demo=request.getServletPath().startsWith("/api/v1/demo/");
        require(demo==official(),40400);
        return demo;
    }
    private Map<String,Object> order(long id,boolean demo,boolean lock) {
        return db.one((demo?"""
            SELECT status,designation playerId,reserved_cents held,paid_at paidAt FROM demo_order
            WHERE club_id=? AND order_id=? AND buyer=?
            """:"""
            SELECT order_status status,primary_player_profile_id playerId,refund_pending_cents held,paid_at paidAt
            FROM trd_order WHERE club_id=? AND order_id=? AND customer_user_id=?
            """)+(lock?" FOR UPDATE":""),s.club(),id,s.user());
    }
    @GetMapping({"/orders/{id}/service","/demo/orders/{id}/service"})
    Api<?> service(@PathVariable long id) {
        boolean demo=demo();
        var row=order(id,demo,false);
        row.put("complaint",db.find("SELECT state,reason FROM "+(demo?"demo_complaint":"order_complaint")+
            " WHERE club_id=? AND order_id=?",s.club(),id));
        row.put("reviewed",db.find("SELECT 1 FROM "+(demo?"demo_review":"player_review")+
            " WHERE club_id=? AND order_id=? AND customer_user_id=?",s.club(),id,s.user())!=null);
        row.put("replacement",db.find("""
            SELECT status FROM player_replacement WHERE club_id=? AND order_id=? AND status='PENDING'
            """,s.club(),id));
        return ok(row);
    }
    record Reason(@NotBlank @Size(max=500) String reason) {}
    @PostMapping({"/orders/{id}/replace","/demo/orders/{id}/replace"}) @Access(value=MEMBER,write=true)
    Api<?> replace(@PathVariable long id,@Valid @RequestBody Reason body) {
        boolean demo=demo();
        return writes.run(List.of(demo,id,body),()->{
            var row=order(id,demo,true);
            require("SERVING".equals(row.get("status")) && num(row,"held")==0,40907);
            return team.customerRequest(s.club(),id,s.user(),body.reason().strip());
        });
    }
    record Complaint(@NotBlank @Size(max=1000) String reason,@Positive Long evidenceMediaId) {}
    @PostMapping({"/orders/{id}/complaints","/demo/orders/{id}/complaints"}) @Access(value=MEMBER,write=true)
    Api<?> complain(@PathVariable long id,@Valid @RequestBody Complaint body) {
        boolean demo=demo();
        return writes.run(List.of(demo,id,body),()->{
            var row=order(id,demo,true);
            require(row.get("paidAt")!=null,40907);
            MediaController.requireImage(db,s.club(),s.user(),body.evidenceMediaId(),"EVIDENCE");
            db.update("INSERT INTO "+(demo?"demo_complaint":"order_complaint")+
                "(club_id,order_id,customer_user_id,reason,evidence_media_id) VALUES(?,?,?,?,?)",
                s.club(),id,s.user(),body.reason().strip(),body.evidenceMediaId());
            return Map.of("state","OPEN");
        });
    }
    record Review(@Min(1) @Max(5) int stars,@Size(max=500) String body,
        @Size(max=8) List<@NotBlank @Size(max=16) String> tags,
        @Size(max=6) List<@NotNull @Positive Long> mediaIds,@NotNull Boolean anonymous) {}
    @PostMapping({"/orders/{id}/reviews","/demo/orders/{id}/reviews"}) @Access(value=MEMBER,write=true)
    Api<?> review(@PathVariable long id,@Valid @RequestBody Review body) {
        boolean demo=demo();
        return writes.run(List.of(demo,id,body),()->{
            var row=order(id,demo,true);
            require("COMPLETED".equals(row.get("status")) && row.get("paidAt")!=null && num(row,"held")==0,40907);
            var pictures=body.mediaIds()==null?List.<Long>of():body.mediaIds();
            require(new HashSet<>(pictures).size()==pictures.size(),40000);
            for(long picture:pictures) MediaController.requireImage(db,s.club(),s.user(),picture,"REVIEW");
            Object player=row.get("playerId");
            if(!demo) require(player!=null && db.find("""
                SELECT 1 FROM order_player WHERE club_id=? AND order_id=? AND player_profile_id=? AND state='COMPLETED'
                """,s.club(),id,player)!=null,40907);
            db.update("INSERT INTO "+(demo?"demo_review(club_id,order_id,customer_user_id,talent_id,":"player_review(club_id,order_id,customer_user_id,player_profile_id,")+
                "stars,body,tags,anonymous,photos,published_at) VALUES(?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(3))",
                s.club(),id,s.user(),player,body.stars(),Objects.toString(body.body(),"").strip(),
                Checkout.json(body.tags()),body.anonymous(),Checkout.json(pictures));
            return Map.of("reviewed",true);
        });
    }

    @GetMapping("/{kind:products|players}/{id}/reviews") @Access(STORE)
    Api<?> published(@PathVariable String kind,@PathVariable long id) {
        boolean demo=official(),product="products".equals(kind);
        boolean display=!product && demo && StoreController.displayRoster(db,s.club());
        if(product) db.one("SELECT 1 "+StoreController.ADMITTED+" AND p.product_id=? LIMIT 1",s.club(),s.client(),id);
        else if(display)
            db.one("SELECT 1 FROM demo_talent WHERE club_id=? AND player_id=? AND catalog_state='PUBLISHED'",s.club(),id);
        else db.one(StoreMapper.VISIBLE_BY_ID,s.club(),id);
        String from=demo?"""
            FROM demo_review r JOIN demo_order o USING(club_id,order_id) JOIN product_sku sk USING(club_id,sku_id)
            """:"FROM player_review r JOIN trd_order o USING(club_id,order_id) ";
        String filter;
        if(product) filter=demo?"sk.product_id":"o.product_id";
        else if(!demo) filter="r.player_profile_id";
        else if(display) filter="r.talent_id";
        else {
            // No display roster: only untargeted demo orders can identify a real worker.
            from+=" JOIN club_player_profile p ON p.club_id=o.club_id AND p.user_id=o.worker ";
            filter="r.talent_id IS NULL AND p.player_profile_id";
        }
        var rows=db.list("""
            SELECT r.stars,r.body,r.tags,r.photos,r.published_at publishedAt,
                IF(r.anonymous,'匿名玩家',COALESCE(b.club_nickname,'本店玩家')) nickname
            """+from+"""
             LEFT JOIN club_member_binding b ON b.club_id=r.club_id AND b.user_id=r.customer_user_id AND b.member_status='JOINED'
             WHERE r.club_id=? AND r.published_at<=UTC_TIMESTAMP(3) AND
            """+filter+"=? ORDER BY r.published_at DESC LIMIT 30",s.club(),id);
        for(var row:rows) {
            row.put("tags",Checkout.strings(row.get("tags")));
            row.put("photos",Checkout.parseIds(row.get("photos")).stream().map(media->"/api/v1/club/media/"+s.club()+"/"+media).toList());
        }
        return ok(rows);
    }
}
