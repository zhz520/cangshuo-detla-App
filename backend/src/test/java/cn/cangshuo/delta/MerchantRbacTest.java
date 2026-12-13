package cn.cangshuo.delta;

import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MerchantRbacTest extends HttpSuite {
    private static final String M="/merchant-api/v1/", EDIT=M+"rbac/editor", ASSIGN=M+"staff/202/roles";
    private static JsonNode find(JsonNode rows,String key,long id) {
        for(var row:rows)if(row.path(key).asLong()==id)return row;
        throw new AssertionError(key+" not found");
    }
    private String revision(User u) { return "?revision="+get(u,EDIT).get("revision").asText(); }

    @Test void roleChangeInvalidatesASelectionAndRevocationOrLogoutInvalidatesAccess() {
        var owner=login("3902785").merchant(2);
        var staff=login("5371692").merchant(2);
        call(owner.merchant(3),"GET",EDIT,null,null,40302);
        call(staff,"GET",EDIT,null,null,40302);
        var manager=Map.of("name","员工授权","permissions",List.of("rbac.manage"));
        var staffRead=Map.of("name","岗位","permissions",List.of("staff.read"));
        long role=post(owner,M+"rbac/roles",staffRead).get("roleId").asLong();
        var old=revision(owner);
        call(owner,"PUT",M+"rbac/roles/"+role+old,manager,key(),200);
        var grant=Map.of("roleIds",List.of(role));
        call(owner,"PUT",ASSIGN+old,grant,key(),40907);
        assertEquals(302,db.number("SELECT role_id FROM club_staff_role_rel WHERE club_id=2 AND staff_id=202"));
        call(owner,"PUT",ASSIGN+revision(owner),grant,key(),200);
        String replayKey=key();
        String path=M+"rbac/roles"+revision(staff);
        try {
            var view=get(staff,EDIT);
            assertEquals("[\"rbac.manage\"]",view.get("grantable").toString());
            assertFalse(find(view.get("staff"),"staffId",201).path("editable").asBoolean(true));
            assertFalse(find(view.get("staff"),"staffId",202).path("editable").asBoolean(true));
            assertFalse(find(view.get("roles"),"roleId",role).path("editable").asBoolean(true));
            assertFalse(find(view.get("roles"),"roleId",302).path("assignable").asBoolean(true));
            call(staff,"POST",path,staffRead,key(),40302);
            call(staff,"POST",path,manager,replayKey,200);
        } finally {
            call(owner,"PUT",ASSIGN+revision(owner),Map.of("roleIds",List.of(302)),key(),200);
        }
        call(staff,"POST",path,manager,replayKey,40302);
        call(staff,"GET",EDIT,null,null,40302);
        post(owner.at(0),"/api/v1/account/logout",Map.of());
        call(owner,"GET",EDIT,null,null,40100);
    }

    @Test void roleSetLongerThanGroupConcatIsNeverTruncatedAndPresetCannotBeEdited() {
        var owner=login("3902785").merchant(2);
        Set<Long> expected=new TreeSet<>(List.of(302L));
        long base=4500000000000000000L;
        try {
            for(int i=0;i<55;i++) {
                long id=base+i;
                db.update("""
                    INSERT INTO club_role(role_id,club_id,role_code,role_name,is_system_preset,permissions_json,push_event_scopes_json)
                    VALUES(?,2,?,'岗位',1,JSON_ARRAY('staff.read'),JSON_ARRAY())
                    """,id,"TEST_SNAPSHOT_"+i);
                expected.add(id);
            }
            call(owner,"PUT",ASSIGN+revision(owner),Map.of("roleIds",expected),key(),200);
            var view=get(owner,EDIT);
            var preset=find(view.get("roles"),"roleId",base);
            assertTrue(preset.path("preset").asBoolean());
            assertTrue(preset.path("assignable").asBoolean());
            assertFalse(preset.path("editable").asBoolean(true));
            var row=find(view.get("staff"),"staffId",202);
            Set<Long> actual=new TreeSet<>();
            row.get("roleIds").forEach(id->actual.add(id.asLong()));
            assertEquals(expected,actual);
            call(owner,"PUT",M+"rbac/roles/"+base+revision(owner),
                Map.of("name","不应修改","permissions",List.of("staff.read")),key(),40400);
        } finally {
            call(owner,"PUT",ASSIGN,Map.of("roleIds",List.of(302)),key(),200);
        }
    }
}
