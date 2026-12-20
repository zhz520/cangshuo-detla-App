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
    private final com.fasterxml.jackson.databind.ObjectMapper json=new com.fasterxml.jackson.databind.ObjectMapper();
    private List<String> strings(Object data) {
        if(data==null) return List.of();
        try { return Arrays.asList(json.readValue(data.toString(),String[].class)); }
        catch(Exception ex){throw fail(50000);}
    }
    private final Db db;
    private final Session s;
    private final Gateway gateway;
    StoreController(StoreMapper mapper,Db db,Session s,Gateway gateway) {
        this.mapper=mapper; this.db=db; this.s=s; this.gateway=gateway;
    }

    static final String SOURCE="""
        FROM product p JOIN product_category c USING(club_id,category_id)
        JOIN product_sku sk USING(club_id,product_id) JOIN sku_admission a USING(club_id,sku_id)
        """;
    static final String FILTER="""
        WHERE p.club_id=? AND a.client_type=? AND a.approved_at<=UTC_TIMESTAMP(3) AND a.revoked_at IS NULL
        AND p.on_sale=1 AND sk.on_sale=1 AND c.active=1
        """;

    static final String ADMITTED=SOURCE+FILTER;
    static int offset(int page,int pageSize) {
        require(page>0 && page<=10000 && pageSize>0 && pageSize<=100,40000);
        return (page-1)*pageSize;
    }
    @GetMapping("/categories")
    Api<?> categories() {
        return ok(db.list("""
            SELECT DISTINCT g.category_id categoryId,g.parent_id parentId,g.name,g.sort_order sortOrder
            FROM product_category g JOIN (
                SELECT DISTINCT c.club_id,c.category_id,c.parent_id
            """+ADMITTED+"""
            ) admitted ON admitted.club_id=g.club_id AND g.category_id IN (admitted.category_id,admitted.parent_id)
            WHERE g.active=1 ORDER BY sortOrder,categoryId
            """,s.club(),s.client()));
    }
    @GetMapping("/banners")
    Api<?> banners() { return ok(bannerRows()); }
    private List<Map<String,Object>> bannerRows() {
        var shop=db.list("""
            SELECT b.banner_id bannerId,b.title,b.product_id productId,f.media_url imageUrl
            FROM club_banner b JOIN media_file f USING(club_id,media_id)
            WHERE b.club_id=? AND b.archived_at IS NULL AND b.starts_at<=UTC_TIMESTAMP(3)
              AND (b.ends_at IS NULL OR b.ends_at>UTC_TIMESTAMP(3)) AND (b.product_id IS NULL OR EXISTS(SELECT 1
            """+ADMITTED+" AND p.product_id=b.product_id)) ORDER BY b.sort_order,b.banner_id",s.club(),s.club(),s.client());
        var managed=db.list("""
            SELECT b.banner_id bannerId,b.title,
                   IF(b.target_type='PRODUCT',b.target_value,NULL) productId,b.image_url imageUrl
              FROM plat_global_banner b
             WHERE b.club_id IN (0,?) AND b.enabled=1
               AND (b.starts_at IS NULL OR b.starts_at<=UTC_TIMESTAMP(3))
               AND (b.ends_at IS NULL OR b.ends_at>=UTC_TIMESTAMP(3))
               AND ((b.club_id IN (0,1) AND EXISTS(SELECT 1
            """+PlatformCatalogMedia.ELIGIBLE+"""
                 AND f.public_path IS NOT NULL AND f.mime_type IN ('image/jpeg','image/png')
                 AND b.image_url=CONCAT('/media/public/',f.public_path)))
               OR (b.club_id<>0 AND EXISTS(SELECT 1
            """+PlatformCatalogMedia.ELIGIBLE+"""
                 AND f.mime_type IN ('image/jpeg','image/png')
                 AND b.image_url=CONCAT('/api/v1/club/media/',f.club_id,'/',f.media_id))))
               AND (b.target_type<>'PRODUCT' OR (b.club_id=? AND EXISTS (SELECT 1
            """+ADMITTED+"""
                 AND p.archived_at IS NULL AND CAST(p.product_id AS CHAR)=b.target_value)))
             ORDER BY b.sort_order,b.banner_id DESC
            """,s.club(),1L,s.club(),s.club(),s.club(),s.client());
        // A banner never exposes arbitrary targets. Only a currently admitted same-shop product is actionable.
        var result=new ArrayList<Map<String,Object>>(managed);
        var shopIds=new HashSet<String>();
        for(var row:shop)shopIds.add(row.get("bannerId").toString());
        result.removeIf(row->shopIds.contains(row.get("bannerId").toString()));
        result.addAll(shop);
        return result;
    }

    enum Sort {
        RECOMMEND("p.sort_order"),SALES("salesCount DESC"),PRICE_ASC("priceCents"),PRICE_DESC("priceCents DESC"),NEWEST("p.created_at DESC");
        final String sql;
        Sort(String sql) { this.sql=sql; }
    }
    private List<Map<String,Object>> catalog(Long id,Long category,String game,String platform,String keyword,
                                              Sort sort,int size,int start,long min,long max) {
        return catalog(id,category,game,platform,keyword,sort,size,start,min,max,false);
    }
    private List<Map<String,Object>> catalog(Long id,Long category,String game,String platform,String keyword,
                                              Sort sort,int size,int start,long min,long max,boolean search) {
        require(min>=0 && min<=max && keyword.length()<=100,40000);
        return db.list("""
            SELECT p.product_id productId,p.category_id categoryId,p.title,p.is_hot hot,p.description,p.game,p.platform,
              MAX(f.media_url) imageUrl,MIN(sk.price_cents) priceCents,
              CAST(RIGHT(MIN(CONCAT(LPAD(sk.price_cents,20,'0'),LPAD(sk.sku_id,20,'0'))),20) AS UNSIGNED) skuId,
              p.display_sales+COALESCE(MAX(s.sales),0) salesCount
            """+SOURCE+"""
            JOIN media_file f ON f.club_id=p.club_id AND f.media_id=p.cover_media_id AND f.scope='STORE'
            LEFT JOIN (SELECT product_id,club_id,COUNT(*) sales FROM trd_order WHERE club_id=?
                AND paid_at IS NOT NULL AND pay_amount_cents>refunded_online_cents GROUP BY club_id,product_id) s
                ON s.club_id=p.club_id AND s.product_id=p.product_id
            """+FILTER+"""

            AND (? IS NULL OR p.product_id=?) AND (? IS NULL OR p.category_id=? OR c.parent_id=?)
            AND (? IS NULL OR p.game=?) AND (? IS NULL OR p.platform=? OR (? AND p.platform='全平台'))
            AND LOCATE(?,CONCAT_WS(' ',p.title,p.description,p.game,IF(?,p.platform,NULL)))>0
            GROUP BY p.club_id,p.product_id HAVING priceCents BETWEEN ? AND ? ORDER BY
            """+sort.sql+",p.product_id LIMIT ? OFFSET ?",s.club(),s.club(),s.client(),id,id,category,category,category,
            game,game,platform,platform,search,keyword,search,min,max,size,start);
    }
    @GetMapping("/products")
    Api<?> products(@RequestParam(required=false) Long categoryId,@RequestParam(required=false) String game,
        @RequestParam(defaultValue="0") long minCents,@RequestParam(defaultValue="9223372036854775807") long maxCents,
        @RequestParam(required=false) String platform,@RequestParam(defaultValue="") String keyword,
        @RequestParam(defaultValue="RECOMMEND") Sort sort,@RequestParam(defaultValue="1") int page,
        @RequestParam(defaultValue="20") int pageSize) {
        return ok(Map.of("page",page,"pageSize",pageSize,"items",catalog(null,categoryId,game,platform,keyword,
            sort,pageSize,offset(page,pageSize),minCents,maxCents)));
    }
    @GetMapping("/products/{id}")
    Api<?> detail(@PathVariable long id) {
        var result=catalog(id,null,null,null,"",Sort.RECOMMEND,1,0,0,Long.MAX_VALUE);
        require(!result.isEmpty(),40400);
        var item=result.getFirst();
        item.put("skus",prices(id));
        item.put("addons",db.list("SELECT addon_id addonId,name,price_cents priceCents FROM product_addon WHERE club_id=? AND product_id=? AND active=1",s.club(),id));
        item.put("photos",db.list("""
            SELECT f.media_url imageUrl FROM product_photo p JOIN media_file f USING(club_id,media_id)
            WHERE p.club_id=? AND p.product_id=? AND f.scope='STORE' ORDER BY p.sort_order
            """,s.club(),id));
        return ok(item);
    }
    private Object prices(Long id) {
        return db.list("""
            SELECT p.product_id productId,p.title,p.category_id categoryId,sk.sku_id skuId,sk.name,sk.unit,sk.price_cents priceCents
            """+ADMITTED+" AND (? IS NULL OR p.product_id=?) ORDER BY c.sort_order,p.sort_order,p.product_id,sk.price_cents,sk.sku_id",
            s.club(),s.client(),id,id);
    }
    @GetMapping("/price-sheet") Api<?> sheet(){ return ok(prices(null)); }
    private List<Map<String,Object>> news(Long id,String category,int size,int start) {
        var rows=db.list("""
            WITH candidates AS (
              SELECT a.announcement_id announcementId,a.title,a.summary,a.highlight,a.highlights,a.pinned,
                     a.published_at publishedAt,a.category,a.author,a.read_count readCount,f.media_url coverUrl,
                     a.cta,a.cta_product_id productId,IF(? IS NULL,NULL,a.body) body,a.sort_order sortOrder,
                     0 isPlatform,'FEED' displayType
                FROM club_announcement a LEFT JOIN media_file f
                  ON f.club_id=a.club_id AND f.media_id=a.cover_id AND f.scope='STORE'
               WHERE a.club_id=? AND a.archived_at IS NULL AND a.published_at<=UTC_TIMESTAMP(3)
                 AND (a.withdrawn_at IS NULL OR a.withdrawn_at>UTC_TIMESTAMP(3))
              UNION ALL
              SELECT n.notice_id,n.title,n.summary,'',NULL,n.pinned,n.updated_at,'公告',NULL,NULL,NULL,
                     NULL,NULL,IF(? IS NULL,NULL,n.body),n.sort_order,1,n.display_type
                FROM plat_global_notice n WHERE n.club_id IN (0,?) AND n.enabled=1
            ), ordered AS (
              SELECT *,ROW_NUMBER() OVER(PARTITION BY announcementId ORDER BY isPlatform) identityRank
                FROM candidates WHERE (? IS NULL OR announcementId=?)
            )
            SELECT announcementId,title,summary,highlight,highlights,pinned,publishedAt,category,author,
                   readCount,coverUrl,cta,productId,body,isPlatform,displayType
              FROM ordered WHERE identityRank=1 AND (? IS NULL OR category=?)
             ORDER BY pinned DESC,sortOrder,publishedAt DESC,announcementId DESC LIMIT ? OFFSET ?
            """,id,s.club(),id,s.club(),id,id,category,category,size,start);
        for(var row:rows)row.put("highlights",strings(row.get("highlights")));
        return rows;
    }
    private List<Map<String,Object>> newsList(String category,int size,int start) {
        var rows=news(null,category,size,start);
        rows.forEach(row->row.remove("isPlatform"));
        return rows;
    }
    @GetMapping("/announcements")
    Api<?> news(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize,
                @RequestParam(required=false) String category) {
        return ok(newsList(category,pageSize,offset(page,pageSize)));
    }
    @GetMapping("/announcements/{id}")
    Api<?> announcement(@PathVariable long id) {
        require(id>0,40000);
        var rows=news(id,null,1,0);
        require(!rows.isEmpty(),40400);
        var result=rows.getFirst();
        if(!Db.flag(result,"isPlatform"))
            db.update("UPDATE club_announcement SET read_count=read_count+1 WHERE club_id=? AND announcement_id=?",s.club(),id);
        result.remove("isPlatform");
        result.put("paragraphs",result.get("body").toString().lines().filter(line->!line.isBlank()).toList());
        return ok(result);
    }
    // A whole roster uses one identity space. A missing card must not resolve to a staff profile.
    static boolean displayRoster(Db db,long club) {
        return club==1 && db.find("""
            SELECT 1 FROM demo_talent JOIN club_tenant USING(club_id)
            WHERE club_id=? AND is_official_demo=1 LIMIT 1
            """,club)!=null;
    }
    private List<Map<String,Object>> roster(Long id,String game,String keyword,String status,String group,int size,int start) {
        if(!displayRoster(db,s.club())) {
            var players=mapper.players(id,game,keyword,status,size,start);
            players.forEach(row->row.put("album",strings(row.get("album"))));
            return players;
        }
        var rows=db.list("""
            SELECT t.player_id playerId,t.name,t.game,t.group_name groupName,t.title,t.bio,t.specialty,t.rating,
                t.order_count orderCount,t.designation_bps designationBps,t.positive_bps positiveBps,
                a.media_url avatarUrl,c.media_url coverUrl,v.media_url voiceUrl,t.voice_sec voiceSec,t.album,
                IF(t.available,'IDLE','OFF_DUTY') status,TRUE displayOnly
            FROM demo_talent t LEFT JOIN media_file a ON a.club_id=t.club_id AND a.media_id=t.avatar_id AND a.scope='STORE'
            LEFT JOIN media_file c ON c.club_id=t.club_id AND c.media_id=t.cover_id AND c.scope='STORE'
            LEFT JOIN media_file v ON v.club_id=t.club_id AND v.media_id=t.voice_id AND v.scope='STORE'
            WHERE t.club_id=? AND t.catalog_state='PUBLISHED' AND (? IS NULL OR t.player_id=?) AND (? IS NULL OR t.game=?)
                AND (? IS NULL OR t.group_name=?) AND LOCATE(?,CONCAT_WS(' ',t.name,t.specialty,t.game))>0
            HAVING (? IS NULL OR status=?) ORDER BY t.order_count DESC,t.player_id LIMIT ? OFFSET ?
            """,s.club(),id,id,game,game,group,group,keyword,status,status,size,start);
        rows.forEach(r->r.put("album",strings(r.get("album"))));
        return rows;
    }
    // P10 is a read. Keep terms out of URLs, the idempotency ledger and responses.
    private record Search(String keyword,int page,int pageSize,Sort sort,String platform,long minCents,Long maxCents) {
        @Override public String toString() { return "Search[redacted]"; }
    }
    private static final Set<String> PLAYER_FIELDS=Set.of("playerId","name","game","status","avatarUrl","specialty");
    private static final Set<String> PRODUCT_FIELDS=Set.of("productId","title","game","description","platform","priceCents","imageUrl");
    private List<Map<String,Object>> previews(List<Map<String,Object>> rows,int size,Set<String> fields) {
        return rows.stream().limit(size).map(row->{
            Map<String,Object> preview=new LinkedHashMap<>(row);
            preview.keySet().retainAll(fields);
            return preview;
        }).toList();
    }
    @PostMapping("/search")
    Api<?> search(jakarta.servlet.http.HttpServletRequest request) throws Exception {
        require(request.getQueryString()==null && request.getContentType()!=null &&
            "application/json".equalsIgnoreCase(request.getContentType().split(";",2)[0].strip()),40000);
        Search input;
        try {
            byte[] bytes=request.getInputStream().readNBytes(2049);
            require(bytes.length<=2048,40000);
            com.fasterxml.jackson.databind.JsonNode data=json.readerFor(com.fasterxml.jackson.databind.JsonNode.class)
                .with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .readValue(bytes);
            require(data!=null && data.isObject(),40000);
            for(var field:data.properties()) {
                var value=field.getValue();
                require(switch(field.getKey()) {
                    case "keyword","platform" -> value.isTextual();
                    case "sort" -> value.isTextual() && Arrays.stream(Sort.values())
                        .anyMatch(sort->sort.name().equals(value.textValue()));
                    case "page","pageSize" -> value.isIntegralNumber() && value.canConvertToInt();
                    case "minCents","maxCents" -> value.isIntegralNumber() && value.canConvertToLong();
                    default -> false;
                },40000);
            }
            input=json.treeToValue(data,Search.class);
        } catch(java.io.IOException ex) { throw fail(40000); }
        require(input!=null && input.keyword()!=null && input.keyword().length()<=64 &&
            input.keyword().getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=160 &&
            input.keyword().codePoints().noneMatch(c->Character.isISOControl(c) ||
                Character.getType(c)==Character.FORMAT || Character.getType(c)==Character.SURROGATE),40000);
        require(input.page()>=1 && input.page()<=100 && input.pageSize()>=1 && input.pageSize()<=24,40000);
        require(input.platform()==null || Set.of("手游","端游").contains(input.platform()),40000);
        int size=input.pageSize(),start=offset(input.page(),size);
        String term=input.keyword().strip();
        var products=catalog(null,null,null,input.platform(),term,Objects.requireNonNullElse(input.sort(),Sort.RECOMMEND),
            size+1,start,input.minCents(),Objects.requireNonNullElse(input.maxCents(),Long.MAX_VALUE),true);
        var players=roster(null,null,term,null,null,size+1,start);
        // Only preview fields. Details and checkout must re-read the actual player or available SKUs.
        gateway.recheckSearch();
        String namespace=s.viewer()==0?"":HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
            .digest(("P10:"+s.club()+":"+s.viewer()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        return ok(Map.of("clubId",s.club(),"historyScope",namespace,"page",input.page(),
            "products",previews(products,size,PRODUCT_FIELDS),"players",previews(players,size,PLAYER_FIELDS),
            "moreProducts",products.size()>size,"morePlayers",players.size()>size));
    }

    @GetMapping("/players")
    Api<?> players(@RequestParam(required=false) String game,@RequestParam(defaultValue="") String keyword,
       @RequestParam(required=false) String group,@RequestParam(required=false) String status,
       @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize) {
        return ok(roster(null,game,keyword,status,group,pageSize,offset(page,pageSize)));
    }
    @GetMapping("/players/{id}")
    Api<?> player(@PathVariable long id) {
        var result=roster(id,null,"",null,null,1,0);
        require(!result.isEmpty(),40400);
        var p=result.getFirst();
        p.put("reviews",p.containsKey("displayOnly")?List.of():mapper.reviews(id));
        return ok(p);
    }
    @GetMapping("/home")
    Api<?> home() {
        var shop=mapper.shop();
        // Resolve through the same tenant-scoped provenance and live moderation policy as the editor.
        Object logo=shop.remove("logoMediaId");
        if(logo!=null && db.find("SELECT 1 "+PlatformCatalogMedia.ELIGIBLE+
            " AND f.media_id=? AND f.mime_type IN ('image/jpeg','image/png')",s.club(),logo)!=null)
            shop.put("logoUrl","/api/v1/club/media/"+s.club()+"/"+logo);
        var shortcuts=db.list("""
            SELECT slot_no slotNo,title,icon_key iconKey,action_type actionType,action_target actionTarget,sort_order sortOrder
              FROM app_home_shortcut WHERE enabled=1 AND (club_id=? OR (club_id=0 AND NOT EXISTS (
                  SELECT 1 FROM app_home_shortcut configured WHERE configured.club_id=?)))
             ORDER BY sort_order,slot_no
            """,s.club(),s.club());
        var home=new LinkedHashMap<String,Object>();
        home.put("club",shop);
        home.put("categories",categories().data());
        home.put("banners",bannerRows());
        home.put("announcements",newsList(null,5,0));
        home.put("shortcuts",shortcuts);
        home.put("products",catalog(null,null,null,null,"",Sort.RECOMMEND,20,0,0,Long.MAX_VALUE));
        return ok(home);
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
        String projection=boss?"b.user_id uid,NULL playerId,b.club_nickname name,MAX(av.media_url) avatarUrl,MAX(b.wealth_level) memberLevelNo,MAX(ml.level_name) memberLevel,MAX(mli.media_url) memberLevelIconUrl,SUM(o.pay_amount_cents-o.refunded_online_cents) score":
            "p.user_id uid,p.player_profile_id playerId,p.stage_nickname name,MAX(av.media_url) avatarUrl,0 memberLevelNo,'' memberLevel,NULL memberLevelIconUrl,"+(rated?"SUM(v.stars>=4)":"COUNT(*)")+" score";
        String source=boss?"""
            JOIN club_member_binding b ON b.club_id=o.club_id AND b.user_id=o.customer_user_id
             AND b.member_status='JOINED' AND b.switch_wealth_stealth=0
            JOIN usr_account u ON u.user_id=b.user_id
            LEFT JOIN media_file av ON av.club_id=b.club_id AND av.media_id=b.avatar_media_id
            LEFT JOIN club_membership_level ml ON ml.club_id=b.club_id AND ml.level_no=b.wealth_level
            LEFT JOIN media_file mli ON mli.club_id=ml.club_id AND mli.media_id=ml.icon_media_id AND mli.scope='STORE'
            """:"""
            JOIN order_player x USING(club_id,order_id)
            JOIN club_player_profile p USING(club_id,player_profile_id)
            JOIN usr_account u ON u.user_id=p.user_id AND u.age_status='ADULT_VERIFIED'
            LEFT JOIN media_file av ON av.club_id=p.club_id AND av.media_id=p.avatar_media_id
            LEFT JOIN player_review v ON v.club_id=o.club_id AND v.order_id=o.order_id
                          AND v.player_profile_id=x.player_profile_id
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
            SELECT playerId,name,avatarUrl,memberLevelNo,memberLevel,memberLevelIconUrl,score,gap gapToPrevious,positionNo,(uid=?) isMe FROM board
            WHERE positionNo<=100 OR uid=? ORDER BY positionNo
            """,s.club(),s.viewer(),s.viewer());
        var data=new LinkedHashMap<String,Object>();
        data.put("items",board.stream().limit(100).toList());
        data.put("me",board.stream().filter(row->Db.flag(row,"isMe")).findFirst().orElse(null));
        data.put("unit",boss?"CENTS":rated?"POSITIVE_REVIEWS":"ORDERS");
        return ok(data);
    }
}
