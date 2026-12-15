package cn.cangshuo.delta;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.*;
import java.util.*;
import javax.imageio.ImageIO;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

class PlatformCatalogTest extends HttpSuite {
    private static final String ACCOUNT_KEY=key().replace("-","")+key().replace("-","");
    @DynamicPropertySource static void accountKey(DynamicPropertyRegistry r){r.add("delta.account-key",()->ACCOUNT_KEY);}
    private final PlatformAdminFixture fixture=new PlatformAdminFixture(this);
    private PlatformAdminFixture.Account root;
    @BeforeEach void setup() throws Exception {root=fixture.first();}
    private JsonNode api(String path,Object body,String key,int expected) throws Exception {
        return fixture.api(root.token(),"/ops/catalog/"+path,body,key,expected);
    }
    private JsonNode read(String path) throws Exception {return api(path,null,null,200);}
    private JsonNode write(String path,Map<String,Object> body,int code) throws Exception {
        var input=new HashMap<>(body);
        input.put("currentPassword",root.password());
        return api(path,input,key(),code);
    }
    private JsonNode create(String path,Object value,int code) throws Exception {
        return write(path,Map.of("value",value,"remove",false),code);
    }
    private JsonNode change(String path,JsonNode detail,Object value,int code) throws Exception {
        var input=new HashMap<String,Object>();
        input.put("id",detail.path("id").asText());input.put("version",detail.path("version").asText());
        input.put("remove",value==null);if(value!=null)input.put("value",value);
        return write(path,input,code);
    }
    private String image() throws Exception {
        var png=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(280,290,BufferedImage.TYPE_INT_RGB),"png",png);
        return Base64.getEncoder().encodeToString(png.toByteArray());
    }
    private String upload(long club) throws Exception {
        return write(club+"/assets",Map.of("label","封面","mime","image/png","base64",image()),200).required("id").textValue();
    }
    private int view(String id) throws Exception {
        return http.send(request(GUEST,"/api/v1/club/media/1/"+id).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode();
    }
    private Map<String,Object> category(String title) {
        return new HashMap<>(Map.of("title",title,"active",true,"sortOrder",0,"orderFields",List.of("REGION","NOTE")));
    }
    private Map<String,Object> product(String category,String media) {
        var p=new HashMap<String,Object>();
        p.putAll(Map.of("title","目录验收","game","实战","platform","全平台","description","真人服务","mode","NORMAL",
            "categoryId",category,"mediaId",media,"hot",true,"active",true,"sortOrder",2));
        p.put("serviceReviewed",true);
        p.put("skus",List.of(Map.of("name","普通","unit","小时","priceCents","999","active",true,"clients",List.of("APP_ANDROID")),
            Map.of("name","双人","unit","小时","priceCents","1999","active",true,"clients",List.of("APP_IOS"))));
        return p;
    }
    @Test void rootApprovesEachSkuForItsOwnClientAndRetainsHistoryOnRetirement() throws Exception {
        String photo=upload(1);
        assertEquals(404,view(photo));
        String parent=create("1/categories",category("训练营"),200).required("id").textValue();
        var child=category("进阶");child.put("parentId",parent);
        String cid=create("1/categories",child,200).required("id").textValue();
        var p=product(cid,photo);
        p.put("serviceReviewed",false);create("1/products",p,40000);
        p.put("serviceReviewed",true);
        var intent=Map.of("value",p,"remove",false,"currentPassword",root.password());
        String requestKey=key();
        var saved=api("1/products",intent,requestKey,200);
        assertEquals(saved,api("1/products",intent,requestKey,200));
        String id=saved.required("id").textValue();
        var original=read("1/products/"+id);
        assertEquals(2,original.required("skus").size());
        assertTrue(read("1/products?page=1").required("items").size()>0);
        var app=get(GUEST,"/api/v1/club/products/"+id);
        assertEquals(999,app.required("priceCents").asLong());
        assertEquals(1,app.required("skus").size());
        assertEquals(app.required("skuId").asText(),app.required("skus").get(0).required("skuId").asText());
        assertEquals(200,view(photo));
        assertTrue(get(GUEST,"/api/v1/club/categories").toString().contains(parent));
        var conflicting=category("循环");conflicting.put("parentId",cid);
        change("1/categories",read("1/categories/"+parent),conflicting,40907);
        change("1/categories",read("1/categories/"+cid),null,40906);
        // Simulate a genuine simultaneous merchant write. A stale editor cannot approve unseen prices.
        db.update("UPDATE product_sku SET price_cents=price_cents+1 WHERE club_id=1 AND product_id=?",id);
        change("1/products",original,null,40907);
        change("1/categories",read("1/categories/"+cid),category("调整分类"),200);
        call(GUEST,"GET","/api/v1/club/products/"+id,null,null,40400);
        assertEquals(404,view(photo));
        change("1/products",read("1/products/"+id),null,200);
        assertEquals(2,db.number("SELECT COUNT(*) FROM product_sku WHERE club_id=1 AND product_id=?",id));
        change("1/categories",read("1/categories/"+cid),null,200);
        assertEquals(0,db.number("SELECT COUNT(*) FROM plat_web_receipt WHERE LOCATE(?,result_json)>0",root.password()));
    }
    @Test void privateTargetsAndUnpublishedPersonalOrEvidenceMediaAreNotInterchangeable() throws Exception {
        long demoPayIsOn=db.number("SELECT wechat_pay_enabled FROM club_tenant WHERE club_id=1");
        var op=fixture.delegate(root,"OPS_MAKER");
        fixture.api(op.token(),"/ops/catalog/2/products",null,null,40302);
        fixture.api(op.token(),"/ops/catalog/1/categories",Map.of("remove",false,"value",category("非超管"),
            "currentPassword",op.password()),key(),40302);
        api("1/categories",Map.of("remove",false,"value",category("未验证")),key(),40302);
        String media=upload(2);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM media_file WHERE club_id=2 AND media_id=? AND owner_user_id IS NULL
              AND platform_actor=? AND scope='STORE' AND public_path IS NULL
            """,media,root.actor()));
        assertEquals("image/jpeg",read("2/assets/"+media).path("mime").asText());
        api("1/assets/"+media,null,null,40400);
        create("1/products",product("11",media),40400);
        write("1/assets",Map.of("label","错误格式","mime","image/jpeg","base64",image()),40000);
        write("1/assets",Map.of("label","超限","mime","image/png","base64",Base64.getEncoder().encodeToString(new byte[655361])),41300);
        for(String scope:List.of("EVIDENCE","STORE","CHAT")){
            long id=Db.id();
            db.update("""
                INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content)
                SELECT 2,?,102,?,'image/png',content FROM media_file WHERE club_id=2 AND media_id=21
                """,id,scope);
            api("2/assets/"+id,null,null,40400);
            create("2/products",product("21",Long.toString(id)),40400);
        }
        assertEquals(demoPayIsOn,db.number("SELECT wechat_pay_enabled FROM club_tenant WHERE club_id=1"));
    }
    @Test void privateTenantQuotesStayFailClosedWithoutTheRealChannel() {
        var buyer=login("4893512").at(2);
        var item=Map.of("skuId",2101,"quantity",1);
        long enabled=db.number("SELECT wechat_pay_enabled FROM club_tenant WHERE club_id=2 AND is_official_demo=0");
        db.update("UPDATE club_tenant SET wechat_pay_enabled=0 WHERE club_id=2 AND is_official_demo=0");
        try {
            call(buyer,"POST","/api/v1/orders/quote",item,key(),40203);
            call(buyer,"POST",DemoController.ORDERS+"/quote",item,key(),40203);
        } finally {
            db.update("UPDATE club_tenant SET wechat_pay_enabled=? WHERE club_id=2 AND is_official_demo=0",enabled);
        }
    }
    @Test void homeAndPublicDisclosureUseRealReferencesAndNoOriginalDocument() throws Exception {
        String media=upload(1);
        var banner=Map.of("title","店内公告","mediaId",media,"active",true,"sortOrder",-500);
        String bid=create("1/banners",banner,200).required("id").textValue();
        assertEquals(bid,get(GUEST,"/api/v1/club/banners").get(0).required("bannerId").asText());
        change("1/banners",read("1/banners/"+bid),null,200);
        var news=Map.of("title","本周营业","mediaId",media,"summary","开放","body","营业如常","pinned",true,"active",true,"sortOrder",-500);
        String nid=create("1/news",news,200).required("id").textValue();
        assertEquals("营业如常",get(GUEST,"/api/v1/club/announcements/"+nid).required("body").asText());
        change("1/news",read("1/news/"+nid),null,200);
        call(GUEST,"GET","/api/v1/club/announcements/"+nid,null,null,40400);
        change("1/storefront",read("1/storefront"),Map.of("title","体验空间","hours","10:00–19:00","notice","正常营业","mediaId",media),200);
        assertEquals("10:00–19:00",get(GUEST,"/api/v1/club/storefront").required("hours").asText());
        var shop=read("1/storefront");
        var consent=Map.of("version",shop.required("version"),"revision",shop.required("revision"),
            "withdraw",false,"redacted",true,"mime","image/png","base64",image());
        write("1/disclosure",consent,200);
        write("1/disclosure",consent,40907);
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM club_license_disclosure WHERE club_id=1 AND changed_by IS NULL AND platform_actor=?
              AND watermarked_jpeg IS NOT NULL AND owner_at_publication=105
            """,root.actor()));
        var after=read("1/storefront");
        assertTrue(after.required("published").asBoolean()||after.required("published").asInt()==1);
        write("1/disclosure",Map.of("version",after.required("version"),"revision",after.required("revision"),
            "withdraw",true,"redacted",false),200);
        var invitation=Map.of("title","普通顾客","code","练习Code19","active",true,"maxUses",1);
        create("1/invites",invitation,40302);
        String invite=create("2/invites",invitation,200).required("id").textValue();
        assertEquals(2,post(GUEST.at(0),"/api/v1/clubs/resolve-invite",Map.of("inviteCode","练习code19")).required("clubId").asLong());
        change("2/invites",read("2/invites/"+invite),null,200);
        call(GUEST.at(0),"POST","/api/v1/clubs/resolve-invite",Map.of("inviteCode","练习Code19"),key(),40400);
    }
}
