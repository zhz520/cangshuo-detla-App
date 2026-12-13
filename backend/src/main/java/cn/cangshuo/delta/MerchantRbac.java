package cn.cangshuo.delta;

import java.security.MessageDigest;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

// M5-5: metadata for the existing merchant permissions, not an additional source of authority.
@Service
class MerchantRbac {
    record Permission(String domain,String code,String label) {}
    record Event(String code,String label,List<String> needs) {}
    record Role(long roleId,String name,Set<String> permissions,Set<String> pushEvents,
                boolean preset,boolean owner,boolean assignable,boolean editable) {}
    record Staff(long staffId,String name,String status,String dutyStatus,boolean self,boolean owner,
                 Set<Long> roleIds,boolean editable) {}
    record Editor(long clubId,String revision,List<Permission> catalog,List<Event> events,
                  Set<String> grantable,List<Role> roles,List<Staff> staff) {}

    private static final List<Permission> CATALOG=List.of(
        new Permission("店铺运营","catalog.read","查看店铺、证照、邀请码与商品"),
        new Permission("店铺运营","catalog.write","管理店铺、证照、邀请码与商品"),
        new Permission("店铺运营","promo.manage","招商推广与推广费结算"),
        new Permission("商品与调度","orders.read","查看订单、退款和投诉凭证"),
        new Permission("商品与调度","orders.manage","代下单、派单、换人及投诉处置"),
        new Permission("商品与调度","dispatch.write","派单播报策略与提醒"),
        new Permission("达人管理","players.manage","审核达人资质与名片"),
        new Permission("客服与业绩","cs.lock","接待会话与锁客"),
        new Permission("客服与业绩","cs.rank","查看客服业绩榜"),
        new Permission("客服与业绩","cs.adjust","改判业绩归属"),
        new Permission("财务与资金","finance.read","查看分账、追偿、报表与巡检"),
        new Permission("财务与资金","refund.review","原路退款初审"),
        new Permission("财务与资金","refund.approve","原路退款终审"),
        new Permission("财务与资金","withdraw.approve","提现打款、凭证核验与退押审核"),
        new Permission("员工与排班","staff.read","查看本人岗位与权限"),
        new Permission("员工与排班","staff.duty","本人上下班与推送设置"),
        new Permission("员工与排班","rbac.manage","管理员工、角色授权与排班")
    );
    private static final List<Event> EVENTS=List.of(
        new Event("chat","客服会话",List.of("staff.duty","cs.lock")),
        new Event("dispatch","派单提醒",List.of("staff.duty","dispatch.write"))
    );

    static boolean validEvents(Set<String> scopes,Set<String> permissions) {
        return scopes.stream().allMatch(code->EVENTS.stream()
            .anyMatch(event->event.code().equals(code) && permissions.containsAll(event.needs())));
    }

    private final Session s;
    private final Db db;
    private final ObjectMapper json;
    MerchantRbac(Session s,Db db,ObjectMapper json){this.s=s;this.db=db;this.json=json;}

    private Set<String> strings(Object value) {
        try { return new TreeSet<>(Arrays.asList(json.readValue(value.toString(),String[].class))); }
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
    }

    // Read roles and every relation from one consistent snapshot. A concatenated list of IDs
    // can be truncated by MySQL, which is unsafe for a PUT that replaces the entire set.
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Editor editor() {
        var people=db.list("""
            SELECT st.staff_id,st.staff_name,st.staff_status,st.work_duty_status,
                   st.user_id=? self_row,st.user_id=t.owner_user_id owner_row,sr.role_id
            FROM club_staff st JOIN club_tenant t USING(club_id)
            LEFT JOIN club_staff_role_rel sr USING(club_id,staff_id)
            WHERE st.club_id=? AND t.club_status='ACTIVE' ORDER BY st.staff_id,sr.role_id
            """,s.user(),s.club());
        Map<Long,Set<Long>> memberships=new LinkedHashMap<>();
        Set<Long> protectedRoles=new HashSet<>();
        for(var row:people) {
            var ids=memberships.computeIfAbsent(num(row,"staff_id"),id->new TreeSet<>());
            if(row.get("role_id")==null)continue;
            long id=num(row,"role_id");
            ids.add(id);
            if(flag(row,"self_row") || flag(row,"owner_row"))protectedRoles.add(id);
        }
        require(people.stream().anyMatch(p->flag(p,"self_row") && num(p,"staff_id")==s.staff()
            && "ACTIVE".equals(p.get("staff_status"))),40302);
        var rows=db.list("""
            SELECT role_id,role_name,role_code='OWNER' owner_role,is_system_preset,permissions_json,push_event_scopes_json
            FROM club_role WHERE club_id=? ORDER BY role_id
            """,s.club());
        Map<Long,Set<String>> permissions=new HashMap<>();
        for(var row:rows)permissions.put(num(row,"role_id"),strings(row.get("permissions_json")));
        Set<String> held=new TreeSet<>();
        for(long id:memberships.get(s.staff()))held.addAll(permissions.get(id));
        require(held.contains("rbac.manage"),40302);
        held.retainAll(CATALOG.stream().map(Permission::code).toList());

        Set<Long> assignable=new HashSet<>();
        List<Role> roles=new ArrayList<>();
        for(var row:rows) {
            long id=num(row,"role_id");
            var grants=permissions.get(id);
            var events=strings(row.get("push_event_scopes_json"));
            boolean preset=flag(row,"is_system_preset"),owner=flag(row,"owner_role");
            boolean allowed=!owner && !grants.isEmpty() && held.containsAll(grants) && validEvents(events,grants);
            if(allowed)assignable.add(id);
            roles.add(new Role(id,row.get("role_name").toString(),grants,events,preset,owner,allowed,
                allowed && !preset && !protectedRoles.contains(id)));
        }
        List<Staff> staff=new ArrayList<>();
        for(var row:people) {
            long id=num(row,"staff_id");
            var ids=memberships.remove(id);
            if(ids==null)continue;
            boolean self=flag(row,"self_row"),owner=flag(row,"owner_row");
            String status=row.get("staff_status").toString();
            staff.add(new Staff(id,row.get("staff_name").toString(),status,row.get("work_duty_status").toString(),
                self,owner,ids,!self && !owner && status.equals("ACTIVE") && assignable.containsAll(ids)));
        }
        String revision;
        try {
            var canonical=json.writeValueAsBytes(List.of(s.club(),s.staff(),roles,staff));
            revision=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch(java.security.NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        return new Editor(s.club(),revision,CATALOG,EVENTS,held,roles,staff);
    }
}
