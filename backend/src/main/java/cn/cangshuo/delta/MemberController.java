package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
@RequestMapping("/api/v1")
@Access(MEMBER)
class MemberController {
    private final Db db;
    private final Session s;
    private final Writes writes;
    MemberController(Db db,Session s,Writes writes){this.db=db;this.s=s;this.writes=writes;}

    record Quantity(@Min(1) @Max(99) int quantity,@Size(max=20) List<@NotNull @Positive Long> addonIds) {}
    record Profile(@NotBlank @Size(max=64) String nickname,Boolean wealthStealth,@Positive Long avatarMediaId,
                   @Positive Long backgroundId,@Size(max=12) String gender,@PastOrPresent java.time.LocalDate birthday,
                   @Size(max=64) String city,@Size(max=256) String signature,Boolean showGames) {}
    record Game(@NotBlank @Size(max=64) String game,@NotBlank @Size(max=64) String nickname,
                @NotBlank @Size(max=32) String tier,@Size(max=64) String region) {}

    @GetMapping("/cart")
    Api<?> cart() {
        var rows=db.list("""
            SELECT p.product_id productId,i.sku_id skuId,i.quantity,p.title,sk.name,i.addons,p.purchase_mode purchaseMode,
             f.media_url imageUrl,sk.price_cents+COALESCE((
                SELECT SUM(x.price_cents) FROM product_addon x WHERE x.club_id=i.club_id AND x.product_id=p.product_id
                AND x.active=1 AND JSON_CONTAINS(i.addons,JSON_ARRAY(x.addon_id))),0) priceCents,
             (SELECT GROUP_CONCAT(x.name ORDER BY x.addon_id SEPARATOR '、') FROM product_addon x
                WHERE x.club_id=i.club_id AND x.product_id=p.product_id AND x.active=1
                AND JSON_CONTAINS(i.addons,JSON_ARRAY(x.addon_id))) addonNames,
             (sk.on_sale AND p.on_sale AND p.purchase_mode='NORMAL'
                AND COALESCE(JSON_LENGTH(i.addons),0)=(SELECT COUNT(*) FROM product_addon x
                  WHERE x.club_id=i.club_id AND x.product_id=p.product_id AND x.active=1 AND JSON_CONTAINS(i.addons,JSON_ARRAY(x.addon_id)))
                AND c.active AND a.approved_at<=UTC_TIMESTAMP(3) AND a.revoked_at IS NULL) available
            FROM cart_item i JOIN product_sku sk USING(club_id,sku_id) JOIN product p USING(club_id,product_id)
            JOIN product_category c USING(club_id,category_id)
            JOIN media_file f ON f.club_id=p.club_id AND f.media_id=p.cover_media_id
            LEFT JOIN sku_admission a ON a.club_id=i.club_id AND a.sku_id=i.sku_id AND a.client_type=?
            WHERE i.club_id=? AND i.user_id=? ORDER BY i.sku_id
            """,s.client(),s.club(),s.user());
        rows.forEach(row->row.put("addonIds",Checkout.parseIds(row.remove("addons"))));
        return ok(rows);
    }
    @PutMapping("/cart/{sku}") @Access(value=MEMBER,write=true)
    Api<?> put(@PathVariable long sku,@Valid @RequestBody Quantity body) {
        return writes.run(List.of(sku,body),()->{
            var p=db.find("SELECT sk.product_id,sk.price_cents "+StoreController.ADMITTED+
                " AND sk.sku_id=? AND p.purchase_mode='NORMAL' FOR SHARE",s.club(),s.client(),sku);
            require(p!=null,40320);
            var current=db.find("SELECT addons FROM cart_item WHERE club_id=? AND user_id=? AND sku_id=? FOR UPDATE",s.club(),s.user(),sku);
            var ids=body.addonIds()==null && current!=null?Checkout.parseIds(current.get("addons")):Checkout.ids(body.addonIds());
            Checkout.unit(db,s.club(),p,ids);
            String addons=Checkout.json(ids);
            db.update("""
                INSERT INTO cart_item(club_id,user_id,sku_id,quantity,addons) VALUES(?,?,?,?,?)
                ON DUPLICATE KEY UPDATE quantity=?,addons=?
                """,s.club(),s.user(),sku,body.quantity(),addons,body.quantity(),addons);
            return body;
        });
    }
    @DeleteMapping("/cart/{sku}") @Access(value=MEMBER,write=true)
    Api<?> delete(@PathVariable long sku) {
        return writes.run(sku,()->db.update("DELETE FROM cart_item WHERE club_id=? AND user_id=? AND sku_id=?",s.club(),s.user(),sku));
    }
    @GetMapping("/orders")
    Api<?> orders(){
        return ok(db.list(BoosterController.SUMMARY+" WHERE o.club_id=? AND o.customer_user_id=? ORDER BY o.created_at DESC LIMIT 100",s.club(),s.user()));
    }
    @GetMapping("/orders/{id}")
    Api<?> order(@PathVariable long id) {
        var o=db.one(BoosterController.SUMMARY+" WHERE o.club_id=? AND o.customer_user_id=? AND o.order_id=?",s.club(),s.user(),id);
        o.put("progress",db.list("""
            SELECT event_type type,detail,created_at createdAt,CONCAT('/api/v1/club/media/',club_id,'/',media_id) imageUrl FROM order_progress WHERE club_id=? AND order_id=? ORDER BY created_at
            """,s.club(),id));
        o.put("refunds",db.list("""
            SELECT refund_id refundId,refund_amount_cents amountCents,refund_status status FROM trd_order_refund
            WHERE club_id=? AND order_id=? ORDER BY created_at DESC
            """,s.club(),id));
        o.put("attempt",db.find("""
            SELECT attempt_no paymentAttemptId,state FROM payment_attempt WHERE club_id=? AND order_id=?
            ORDER BY occupied DESC,created_at DESC LIMIT 1
            """,s.club(),id));
        return ok(o);
    }
    @PostMapping("/orders/{id}/cancel") @Access(value=MEMBER,write=true)
    Api<?> cancel(@PathVariable long id) {
        return writes.run(id,()->{
            require(db.update("""
                UPDATE trd_order o SET order_status='CANCELLED' WHERE club_id=? AND customer_user_id=? AND order_id=?
                AND order_status='WAIT_PAY' AND NOT EXISTS(
                    SELECT 1 FROM payment_attempt WHERE club_id=? AND order_id=? AND occupied=1)
                """+Trade.NO_OPEN_PAY_SQL,s.club(),s.user(),id,s.club(),id)==1,40907);
            Trade.releaseCoupon(db,s.club(),id,false);
            return Map.of("orderId",id,"status","CANCELLED");
        });
    }

    @GetMapping("/profile")
    Api<?> profile() {
        var profile=db.one("""
            SELECT u.boss_short_id bossShortId,COALESCE(b.club_nickname,u.boss_short_id) nickname,u.age_status ageStatus,
             l.level_no level,COALESCE(b.pretty_id,0) prettyId,l.level_name memberLevel,COALESCE(b.glory_points,0) points,COALESCE(b.switch_wealth_stealth,0) wealthStealth,
             b.gender,b.birthday,b.city,b.signature,COALESCE(b.show_games,1) showGames,
             a.media_url avatarUrl,g.media_url backgroundUrl,li.media_url levelIconUrl
            FROM usr_account u LEFT JOIN club_member_binding b ON b.user_id=u.user_id AND b.club_id=?
            LEFT JOIN media_file a ON a.club_id=b.club_id AND a.media_id=b.avatar_media_id AND a.scope='STORE'
            LEFT JOIN media_file g ON g.club_id=b.club_id AND g.media_id=b.background_id AND g.scope='STORE'
            JOIN club_membership_level l ON l.club_id=? AND l.level_no=COALESCE(b.wealth_level,0)
            LEFT JOIN media_file li ON li.club_id=l.club_id AND li.media_id=l.icon_media_id AND li.scope='STORE'
            WHERE u.user_id=?
            """,s.club(),s.club(),s.user());
        profile.put("tiers",db.list("""
            SELECT l.level_no level,l.level_name title,l.english_tag englishTag,l.emblem_name emblemName,
             l.min_points requiredExp,l.discount_label discountLabel,l.monthly_coupon monthlyCoupon,
             l.icon_media_id iconMediaId,f.media_url iconUrl
            FROM club_membership_level l
            LEFT JOIN media_file f ON f.club_id=l.club_id AND f.media_id=l.icon_media_id AND f.scope='STORE'
            WHERE l.club_id=? AND l.level_no BETWEEN 1 AND 7 ORDER BY l.level_no
            """,s.club()));
        return ok(profile);
    }
    @PutMapping("/profile") @Access(value=MEMBER,write=true)
    Api<?> profile(@Valid @RequestBody Profile body) {
        return writes.run(body,()->{
            for(Long image:new Long[]{body.avatarMediaId(),body.backgroundId()}) if(image!=null) db.one("""
                SELECT 1 FROM media_file WHERE club_id=? AND media_id=? AND scope='STORE' AND owner_user_id=? AND mime_type LIKE 'image/%'
                """,s.club(),image,s.user());
            db.update("""
                INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname,switch_wealth_stealth,avatar_media_id)
                VALUES(?,?,'',?,COALESCE(?,0),?) ON DUPLICATE KEY UPDATE club_nickname=?,
                switch_wealth_stealth=COALESCE(?,switch_wealth_stealth),avatar_media_id=COALESCE(?,avatar_media_id)
                """,s.club(),s.user(),body.nickname(),body.wealthStealth(),body.avatarMediaId(),
                body.nickname(),body.wealthStealth(),body.avatarMediaId());
            db.update("""
                UPDATE club_member_binding SET gender=COALESCE(?,gender),birthday=COALESCE(?,birthday),
                city=COALESCE(?,city),signature=COALESCE(?,signature),show_games=COALESCE(?,show_games),
                background_id=COALESCE(?,background_id) WHERE club_id=? AND user_id=?
                """,body.gender(),body.birthday(),body.city(),body.signature(),body.showGames(),body.backgroundId(),s.club(),s.user());
            return body;
        });
    }
    @GetMapping("/game-cards")
    Api<?> games() {
        return ok(db.list("SELECT game,nickname,tier,region FROM game_card WHERE club_id=? AND user_id=?",s.club(),s.user()));
    }
    @PutMapping("/game-cards") @Access(value=MEMBER,write=true)
    Api<?> card(@Valid @RequestBody Game body) {
        return writes.run(body,()->{
            db.update("""
                INSERT INTO game_card(club_id,user_id,game,nickname,tier,region) VALUES(?,?,?,?,?,COALESCE(?,''))
                ON DUPLICATE KEY UPDATE nickname=?,tier=?,region=COALESCE(?,region)
                """,s.club(),s.user(),body.game(),body.nickname(),body.tier(),body.region(),body.nickname(),body.tier(),body.region());
            return body;
        });
    }
    @DeleteMapping("/game-cards") @Access(value=MEMBER,write=true)
    Api<?> deleteGame(@RequestParam String game) {
        return writes.run(game,()->db.update("DELETE FROM game_card WHERE club_id=? AND user_id=? AND game=?",s.club(),s.user(),game));
    }
    // 与目录共用当前客户端的准入条件；不存商品快照，下架或撤销准入后不再可见。
    private static final String VISIBLE_PRODUCT=StoreController.SOURCE+"""
        JOIN media_file m ON m.club_id=p.club_id AND m.media_id=p.cover_media_id AND m.scope='STORE'
        """;

    @GetMapping("/product-favorites")
    Api<?> savedProducts(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="100") int pageSize) {
        return ok(db.list("""
            SELECT p.product_id productId,p.title,p.game,m.media_url imageUrl,MIN(sk.price_cents) priceCents
            """+VISIBLE_PRODUCT+"""
            JOIN product_favorite pf ON pf.club_id=p.club_id AND pf.product_id=p.product_id
            """+StoreController.FILTER+"""
            AND pf.user_id=?
            GROUP BY p.product_id,p.title,p.game,m.media_url,pf.created_at
            ORDER BY pf.created_at DESC,p.product_id DESC LIMIT ? OFFSET ?
            """,s.club(),s.client(),s.user(),pageSize,StoreController.offset(page,pageSize)));
    }

    @PutMapping("/product-favorites/{id}") @Access(value=MEMBER,write=true)
    Api<?> saveProduct(@PathVariable long id) {
        return writes.run(id,()->{
            db.one("SELECT 1 "+VISIBLE_PRODUCT+StoreController.FILTER+" AND p.product_id=? LIMIT 1 FOR SHARE",
                s.club(),s.client(),id);
            db.update("""
                INSERT INTO product_favorite(club_id,user_id,product_id) VALUES(?,?,?)
                ON DUPLICATE KEY UPDATE product_id=product_id
                """,s.club(),s.user(),id);
            return Map.of("productId",id,"saved",true);
        });
    }

    @DeleteMapping("/product-favorites/{id}") @Access(value=MEMBER,write=true)
    Api<?> unsaveProduct(@PathVariable long id) {
        return writes.run(id,()->{
            // 下架后仍可删除自己的收藏；不回显商品是否存在、是否曾收藏。
            db.update("DELETE FROM product_favorite WHERE club_id=? AND user_id=? AND product_id=?",
                s.club(),s.user(),id);
            return Map.of("productId",id,"saved",false);
        });
    }

    @GetMapping("/favorites")
    Api<?> favorites() {
        if(StoreController.displayRoster(db,s.club()))
            return ok(db.list("""
                SELECT p.player_id playerId,p.name,p.game,m.media_url avatarUrl
                FROM demo_favorite f JOIN demo_talent p USING(club_id,player_id)
                LEFT JOIN media_file m ON m.club_id=p.club_id AND m.media_id=p.avatar_id AND m.scope='STORE'
                WHERE f.club_id=? AND f.user_id=? AND p.catalog_state='PUBLISHED'
                """,s.club(),s.user()));
        return ok(db.list("""
            SELECT p.player_profile_id playerId,p.stage_nickname name,p.game,
             CONCAT('/api/v1/club/media/',p.club_id,'/',p.avatar_media_id) avatarUrl
            FROM player_favorite f JOIN club_player_profile p USING(club_id,player_profile_id)
            """+StoreMapper.PUBLIC_PROFILE_JOINS+" WHERE f.club_id=? AND f.user_id=? AND "+
            StoreMapper.PUBLIC_PROFILE+" ORDER BY f.created_at DESC",s.club(),s.user()));
    }
    @PutMapping("/favorites/{id}") @Access(value=MEMBER,write=true)
    Api<?> favorite(@PathVariable long id) {
        return writes.run(id,()->{
            if(StoreController.displayRoster(db,s.club())) {
                db.one("SELECT 1 FROM demo_talent WHERE club_id=? AND player_id=? AND catalog_state='PUBLISHED' FOR SHARE",s.club(),id);
                db.update("INSERT INTO demo_favorite VALUES(?,?,?) ON DUPLICATE KEY UPDATE player_id=player_id",s.club(),s.user(),id);
                return Map.of("playerId",id);
            }
            db.one(StoreMapper.VISIBLE_BY_ID,s.club(),id);
            db.update("""
                INSERT INTO player_favorite(club_id,user_id,player_profile_id) VALUES(?,?,?)
                ON DUPLICATE KEY UPDATE created_at=UTC_TIMESTAMP(3)
                """,s.club(),s.user(),id);
            return Map.of("playerId",id);
        });
    }
    @DeleteMapping("/favorites/{id}") @Access(value=MEMBER,write=true)
    Api<?> unfavorite(@PathVariable long id){
        return writes.run(id,()->db.update(StoreController.displayRoster(db,s.club())?
            "DELETE FROM demo_favorite WHERE club_id=? AND user_id=? AND player_id=?":
            "DELETE FROM player_favorite WHERE club_id=? AND user_id=? AND player_profile_id=?",
            s.club(),s.user(),id));
    }
}
