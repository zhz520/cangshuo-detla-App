package cn.cangshuo.delta;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Access.Scope.*;

@RestController
@Access(STORE)
@RequestMapping("/api/v1/club")
class StoreController {
    private final StoreMapper mapper;
    private final Db db;
    private final Session s;
    StoreController(StoreMapper mapper,Db db,Session s) { this.mapper=mapper; this.db=db; this.s=s; }

    static final String ADMITTED="""
        FROM product p JOIN product_category c USING(club_id,category_id)
        JOIN product_sku sk USING(club_id,product_id) JOIN sku_admission a USING(club_id,sku_id)
        WHERE p.club_id=? AND a.client_type=? AND a.approved_at<=UTC_TIMESTAMP(3) AND a.revoked_at IS NULL
        AND p.on_sale=1 AND sk.on_sale=1 AND c.active=1
        """;

    static int offset(int page,int pageSize) {
        require(page>0 && page<=10000 && pageSize>0 && pageSize<=100,40000);
        return (page-1)*pageSize;
    }
    @GetMapping("/categories")
    Api<?> categories() {
        return ok(db.list("SELECT DISTINCT c.category_id categoryId,c.name,c.sort_order sortOrder "+ADMITTED+
            " ORDER BY sortOrder,categoryId",s.club(),s.client()));
    }
    @GetMapping("/banners")
    Api<?> banners() {
        return ok(db.list("""
            SELECT b.banner_id bannerId,b.title,b.product_id productId,
              CONCAT('/api/v1/club/media/',b.club_id,'/',b.media_id) imageUrl
            FROM club_banner b WHERE b.club_id=? AND b.starts_at<=UTC_TIMESTAMP(3)
              AND (b.ends_at IS NULL OR b.ends_at>UTC_TIMESTAMP(3)) AND EXISTS(SELECT 1
            """+ADMITTED+" AND p.product_id=b.product_id) ORDER BY b.sort_order,b.banner_id",s.club(),s.club(),s.client()));
    }

    enum Sort {
        RECOMMEND("p.sort_order"),SALES("salesCount DESC"),PRICE_ASC("priceCents"),PRICE_DESC("priceCents DESC"),NEWEST("p.created_at DESC");
        final String sql;
        Sort(String sql) { this.sql=sql; }
    }
    private List<Map<String,Object>> catalog(Long id,Long category,String game,String platform,String keyword,
                                              Sort sort,int size,int start) {
        require(keyword.length()<=100,40000);
        return db.list("""
            SELECT p.product_id productId,p.category_id categoryId,p.title,p.is_hot hot,p.description,p.game,p.platform,
              CONCAT('/api/v1/club/media/',p.club_id,'/',p.cover_media_id) imageUrl,
              MIN(sk.price_cents) priceCents,
              (SELECT COUNT(*) FROM trd_order o WHERE o.club_id=p.club_id AND o.product_id=p.product_id
               AND o.paid_at IS NOT NULL AND o.pay_amount_cents>o.refunded_online_cents) salesCount
            """+ADMITTED+"""
            AND (? IS NULL OR p.product_id=?) AND (? IS NULL OR p.category_id=?)
            AND (? IS NULL OR p.game=?) AND (? IS NULL OR p.platform=?)
            AND LOCATE(?,CONCAT_WS(' ',p.title,p.description,p.game))>0
            GROUP BY p.club_id,p.product_id ORDER BY
            """+sort.sql+",p.product_id LIMIT ? OFFSET ?",s.club(),s.client(),id,id,category,category,
            game,game,platform,platform,keyword,size,start);
    }
    @GetMapping("/products")
    Api<?> products(@RequestParam(required=false) Long categoryId,@RequestParam(required=false) String game,
        @RequestParam(required=false) String platform,@RequestParam(defaultValue="") String keyword,
        @RequestParam(defaultValue="RECOMMEND") Sort sort,@RequestParam(defaultValue="1") int page,
        @RequestParam(defaultValue="20") int pageSize) {
        return ok(Map.of("page",page,"pageSize",pageSize,"items",catalog(null,categoryId,game,platform,keyword,
            sort,pageSize,offset(page,pageSize))));
    }
    @GetMapping("/products/{id}")
    Api<?> detail(@PathVariable long id) {
        var result=catalog(id,null,null,null,"",Sort.RECOMMEND,1,0);
        require(!result.isEmpty(),40400);
        var item=result.getFirst();
        item.put("skus",prices(id));
        return ok(item);
    }
    private Object prices(Long id) {
        return db.list("""
            SELECT p.product_id productId,p.title,p.category_id categoryId,sk.sku_id skuId,sk.name,sk.unit,sk.price_cents priceCents
            """+ADMITTED+" AND (? IS NULL OR p.product_id=?) ORDER BY c.sort_order,p.sort_order,p.product_id,sk.price_cents,sk.sku_id",
            s.club(),s.client(),id,id);
    }
    @GetMapping("/price-sheet") Api<?> sheet(){ return ok(prices(null)); }
    @GetMapping("/announcements")
    Api<?> news(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize) {
        return ok(mapper.news(pageSize,offset(page,pageSize)));
    }
    @GetMapping("/announcements/{id}")
    Api<?> announcement(@PathVariable long id) {
        var result=mapper.announcement(id);
        require(result!=null,40400);
        result.put("paragraphs",result.get("body").toString().lines().filter(line->!line.isBlank()).toList());
        return ok(result);
    }
    @GetMapping("/players")
    Api<?> players(@RequestParam(required=false) String game,@RequestParam(defaultValue="") String keyword,
       @RequestParam(required=false) String status,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize) {
        return ok(mapper.players(null,game,keyword,status,pageSize,offset(page,pageSize)));
    }
    @GetMapping("/players/{id}")
    Api<?> player(@PathVariable long id) {
        var result=mapper.players(id,null,"",null,1,0);
        require(!result.isEmpty(),40400);
        var p=result.getFirst();
        p.put("reviews",mapper.reviews(id));
        return ok(p);
    }
    @GetMapping("/home")
    Api<?> home() {
        return ok(Map.of("club",mapper.shop(),"categories",categories().data(),"banners",banners().data(),
            "announcements",mapper.news(5,0),"products",catalog(null,null,null,null,"",Sort.RECOMMEND,20,0)));
    }
    enum Period { DAY,WEEK,MONTH,ALL }
    enum Board { PLAYER,BOSS }
    enum Metric { ORDERS_HEAT,RATING_POPULARITY }

    @GetMapping("/rankings")
    Api<?> rankings(@RequestParam(defaultValue="PLAYER") Board type,@RequestParam(defaultValue="ORDERS_HEAT") Metric subType,
                    @RequestParam(defaultValue="ALL") Period period) {
        boolean boss=type==Board.BOSS, rated=subType==Metric.RATING_POPULARITY;
        String today="DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR)";
        String from=switch(period) {
            case DAY -> today;
            case WEEK -> today+" - INTERVAL WEEKDAY("+today+") DAY";
            case MONTH -> "DATE_FORMAT("+today+",'%Y-%m-01')";
            case ALL -> null;
        };
        String projection=boss?"b.user_id uid,NULL playerId,b.club_nickname name,SUM(o.pay_amount_cents-o.refunded_online_cents) score":
            "p.user_id uid,p.player_profile_id playerId,p.stage_nickname name,"+(rated?"SUM(v.stars>=4)":"COUNT(*)")+" score";
        String source=boss?"""
            JOIN club_member_binding b ON b.club_id=o.club_id AND b.user_id=o.customer_user_id
             AND b.member_status='JOINED' AND b.switch_wealth_stealth=0
            JOIN usr_account u ON u.user_id=b.user_id
            """:"""
            JOIN order_player x USING(club_id,order_id)
            JOIN club_player_profile p USING(club_id,player_profile_id)
            JOIN usr_account u ON u.user_id=p.user_id AND u.age_status='ADULT_VERIFIED'
            LEFT JOIN player_review v USING(club_id,order_id,player_profile_id)
            """;
        var board=db.list("WITH scores AS (SELECT "+projection+" FROM trd_order o "+source+"""
            WHERE o.club_id=? AND o.paid_at<=UTC_TIMESTAMP(3) AND u.account_status='ACTIVE'
             AND o.order_status='COMPLETED' AND o.pay_amount_cents>o.refunded_online_cents
            """+(from==null?"":" AND o.paid_at>=("+from+")-INTERVAL 8 HOUR")+
            (boss?"":" AND x.state='COMPLETED' AND p.audit_status='APPROVED'")+
            (!boss && rated?" AND v.published_at<=UTC_TIMESTAMP(3)":"")+"""
             GROUP BY uid,playerId,name HAVING score>0
            ), board AS (
             SELECT *,ROW_NUMBER() OVER w positionNo,LAG(score) OVER w - score gap
             FROM scores WINDOW w AS (ORDER BY score DESC,uid)
            )
            SELECT playerId,name,score,gap gapToPrevious,positionNo,(uid=?) isMe FROM board
            WHERE positionNo<=100 OR uid=? ORDER BY positionNo
            """,s.club(),s.viewer(),s.viewer());
        var data=new LinkedHashMap<String,Object>();
        data.put("items",board.stream().limit(100).toList());
        data.put("me",board.stream().filter(row->Db.flag(row,"isMe")).findFirst().orElse(null));
        data.put("unit",boss?"CENTS":rated?"POSITIVE_REVIEWS":"ORDERS");
        return ok(data);
    }
}
