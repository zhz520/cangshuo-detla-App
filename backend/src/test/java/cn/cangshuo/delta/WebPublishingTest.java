package cn.cangshuo.delta;

import java.net.URI;
import java.net.http.*;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessException;
import org.springframework.test.annotation.DirtiesContext;
import static org.junit.jupiter.api.Assertions.*;

@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class WebPublishingTest extends HttpSuite {
    private PlatformAdminFixture fixture;
    private PlatformAdminFixture.Account admin;

    @BeforeEach void setUp() throws Exception {
        assertTrue(db.isolated(false));
        fixture=new PlatformAdminFixture(this);
        admin=fixture.first();
    }
    private JsonNode api(String path,Object body,String idem,int expected) throws Exception {
        var req=HttpRequest.newBuilder(URI.create(base()+"/platform-api/v1/ops/publishing/"+path))
            .header("Authorization","Bearer "+admin.token()).header("X-Client-Type","PLATFORM_WEB");
        if(body!=null) {
            var value=json.valueToTree(body);
            ((com.fasterxml.jackson.databind.node.ObjectNode)value).put("currentPassword",admin.password());
            req.header("Content-Type","application/json").header("Idempotency-Key",idem)
               .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(value)));
        }
        var response=http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        assertFalse(response.body().contains(admin.password()));
        var result=json.readTree(response.body());
        assertEquals(expected,result.path("code").asInt(),path);
        assertEquals(expected==200?200:expected/100,response.statusCode());
        return result.path("data");
    }
    private Map<String,Object> edit(int seq,int expected,boolean draft,Object value) {
        return Map.of("seq",seq,"expected",expected,"draft",draft,"value",value);
    }
    private Map<String,Object> release(int min,int rollout){
        return Map.of("client","APP_ANDROID","latestCode",900,"latestName","9.0.0",
            "rolloutBps",rollout,"minimumCode",min,"notes","优化后台体验");
    }
    private JsonNode boot(){return get(GUEST,"/api/v1/bootstrap");}

    @Test void draftThenPublishWithIndependentDisableAndImmutableHistory() throws Exception {
        api("versions",edit(0,0,true,release(900,10000)),key(),200);
        assertFalse(boot().path("version").path("updateRequired").asBoolean());
        api("versions",edit(1,0,false,release(900,100)),key(),40000);
        api("versions",edit(0,0,false,release(900,10000)),key(),40907);
        var body=edit(1,0,false,release(900,10000));
        var prior=key();
        assertEquals(api("versions",body,prior,200),api("versions",body,prior,200));
        assertTrue(boot().path("version").path("updateRequired").asBoolean());
        api("versions",edit(2,1,false,release(0,10000)),prior,40900);
        api("versions",edit(2,1,false,release(0,10000)),key(),200);
        assertFalse(boot().path("version").path("updateRequired").asBoolean());
        var clients=api("versions",null,null,200).required("clients");
        assertEquals(3,clients.size());
        assertEquals(3,clients.get(0).required("history").size());
        assertThrows(DataAccessException.class,()->db.update("UPDATE plat_web_publication SET seq=seq+5"));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM plat_web_publication"));
    }

    @Test void publicationAndConsentVersionsAreIndependentAndNoDomainProbes() throws Exception {
        var initial=boot().required("privacyVersion").textValue();
        var copy=Map.of("terms","条款甲","privacy","隐私甲","resign",false);
        api("agreements",edit(0,0,false,Map.of("terms","条款甲","privacy","隐私甲","resign",false,
            "proof","not.a.signature")),key(),40000);
        var legacy=new HashMap<>(edit(0,0,false,copy));
        legacy.put("intent","0".repeat(64));
        api("agreements",legacy,key(),40000);
        api("agreements",edit(0,0,false,copy),key(),200);
        var first=boot();
        assertEquals(initial,first.required("privacyVersion").asText());
        assertEquals(initial,first.required("agreement").required("version").asText());
        assertEquals("条款甲",first.required("agreement").required("terms").asText());
        api("agreements",edit(1,1,false,Map.of("terms","<b>","privacy","隐私乙","resign",true)),key(),40000);
        api("agreements",edit(1,1,false,Map.of("terms","条款乙","privacy","隐私乙","resign",true)),key(),200);
        var second=boot();
        assertNotEquals(initial,second.required("privacyVersion").asText());
        assertEquals(second.required("privacyVersion"),second.required("agreement").required("version"));
        api("domains",edit(0,0,false,Map.of("origins",List.of("https://unowned.invalid"))),key(),40302);
        assertFalse(boot().has("shareOrigin"));
    }

    @Test void dictionaryMutationIsScopedAndDoesNotTurnLegacyWritersIntoPublishers() throws Exception {
        var buyer=login("4893512");
        var room=post(buyer,"/api/v1/conversations",Map.of("channel","PRESALE")).path("conversationId").asText();
        String path="/api/v1/conversations/"+room+"/messages";
        api("words",edit(0,0,false,Map.of("terms",List.of("线下交易","线下--交易"))),key(),40000);
        api("words",edit(0,0,false,Map.of("terms",List.of("线下交易"))),key(),200);
        call(buyer,"POST",path,Map.of("body","线 下--交 易","clientMessageId",key()),key(),40302);
        api("words",edit(1,1,false,Map.of("terms",List.of())),key(),200);
        post(buyer,path,Map.of("body","线 下--交 易","clientMessageId",key()));
        admin=fixture.delegate(admin,"OPS_MAKER");
        api("words",edit(2,2,false,Map.of("terms",List.of("测试"))),key(),40302);
        assertEquals(2,db.number("SELECT COUNT(*) FROM plat_web_publication"));
    }
}
