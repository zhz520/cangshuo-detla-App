package cn.cangshuo.delta;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

/** Access custodians are neither assignable nor editable through the Web console. */
@RestController
@RequestMapping("/platform-api/v1")
class PlatformRoleChanges {
    private final Db db;
    private final PlatformSession web;
    PlatformRoleChanges(Db db,PlatformSession web){this.db=db;this.web=web;}

    record Change(String revision,List<String> roles,Boolean enabled) {}

    @GetMapping("/admin-role-requests")
    @PlatformAccess("A12.read")
    public Api<?> requests(@RequestParam(defaultValue="0") long after,@RequestParam(defaultValue="50") int limit) {
        require(after>=0 && limit>0 && limit<=100,40000);
        return web.read("role-requests",()->db.list("""
            SELECT CAST(r.request_id AS CHAR) requestId,CAST(r.maker AS CHAR) makerId,
              CAST(r.subject AS CHAR) actorId,CAST(r.subject_revision AS CHAR) revision,r.new_roles,
              r.new_enabled,LOWER(HEX(r.intent_digest)) intent,
              DATE_FORMAT(r.created_at,'%Y-%m-%dT%H:%i:%s.%fZ') createdAt
            FROM plat_web_role_request r
            JOIN plat_web_admin a ON a.actor=r.subject AND a.revision=r.subject_revision
            JOIN plat_web_admin m ON m.actor=r.maker AND m.revision=r.maker_revision AND m.enabled=1
            WHERE r.request_id>? AND r.created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY
              AND NOT EXISTS(SELECT 1 FROM plat_web_role_approval c WHERE c.request_id=r.request_id)
            ORDER BY r.request_id LIMIT ?
            """,after,limit).stream().map(r->{
                var item=new LinkedHashMap<>(r);
                item.put("enabled",flag(item,"new_enabled"));
                item.put("roles",web.roles(item.remove("new_roles")));
                item.remove("new_enabled");
                return item;
            }).toList());
    }
    private void editable(Collection<String> roles) {
        PlatformRole.grants(roles);
        require(roles.stream().allMatch(PlatformRole::webAssignable),40302);
    }
    private void target(long subject,long revision) {
        require(subject!=web.actor(),40302);
        var row=db.find("""
            SELECT a.roles_json FROM plat_web_admin a JOIN gov_operator g ON g.actor=a.legacy_governance_actor
            JOIN usr_account u ON u.user_id=g.actor
            WHERE a.actor=? AND a.revision=? AND g.revoked_at IS NULL
              AND g.person_digest<>UNHEX(?) AND u.account_status='ACTIVE'
              AND u.age_status='ADULT_VERIFIED' AND g.person_digest=UNHEX(u.id_card_hash)
              AND NOT EXISTS(SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=a.actor)
            FOR UPDATE
            """,subject,revision,web.person());
        require(row!=null,40907);
        editable(web.roles(row.get("roles_json")));
    }
    static String intent(long actor,long revision,boolean enabled,Collection<String> roles) {
        return sha("WEB_ROLE_PROPOSE:"+actor+":"+revision+":"+enabled+":"+String.join(",",new TreeSet<>(roles)));
    }
    static String approval(long request,String intent) {return sha("WEB_ROLE_APPROVE:"+request+":"+intent);}

    @PostMapping("/admins/{actorId}/role-requests")
    @PlatformAccess("A12.write")
    public Api<?> propose(@PathVariable long actorId,@RequestBody Change change) {
        require(actorId>0 && change.revision()!=null && change.revision().matches("[1-9][0-9]{0,18}")
            && change.enabled()!=null && change.roles()!=null && !change.roles().isEmpty()
            && change.roles().size()<=PlatformRole.values().length
            && change.roles().stream().allMatch(Objects::nonNull),40000);
        long revision=Long.parseLong(change.revision());
        Set<String> roles=new TreeSet<>(change.roles());
        require(roles.size()==change.roles().size(),40000);
        editable(roles);
        String intent=intent(actorId,revision,change.enabled(),roles);
        return web.write("admin:"+actorId,intent,()->web.proof(intent),()->{
            target(actorId,revision);
            long request=id();
            db.update("""
                INSERT INTO plat_web_role_request(request_id,maker,maker_revision,subject,subject_revision,
                    new_roles,new_enabled,intent_digest,proof_digest)
                VALUES(?,?,?,?,?,?,?,UNHEX(?),UNHEX(?))
                """,request,web.actor(),web.revision(),actorId,revision,web.encode(roles),change.enabled(),
                intent,web.proof(intent));
            return Map.of("requestId",Long.toString(request),"intent",intent);
        });
    }

    @PostMapping("/admin-role-requests/{id}/approve")
    @PlatformAccess("A12.approve")
    public Api<?> approve(@PathVariable long id,@RequestBody Map<String,String> input) {
        require(id>0 && input.size()==1 && input.get("intent")!=null && input.get("intent").matches("[a-f0-9]{64}"),40000);
        String expected=input.get("intent"),signature=approval(id,expected);
        return web.write("role-request:"+id,expected,()->web.proof(signature),()->{
            var row=db.find("""
                SELECT maker,maker_revision,subject,subject_revision,new_roles,new_enabled,
                    LOWER(HEX(intent_digest)) intent FROM plat_web_role_request
                WHERE request_id=? AND created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY FOR UPDATE
                """,id);
            require(row!=null && expected.equals(row.get("intent")),40907);
            long maker=num(row,"maker"),subject=num(row,"subject"),revision=num(row,"subject_revision");
            require(maker!=web.actor() && !web.person().equals(web.recheck(maker,"A12.write")),40302);
            require(db.find("SELECT 1 FROM plat_web_admin WHERE actor=? AND revision=? FOR SHARE",
                maker,num(row,"maker_revision"))!=null,40302);
            target(subject,revision);
            var roles=web.roles(row.get("new_roles"));
            editable(roles);
            boolean enabled=flag(row,"new_enabled");
            require(expected.equals(intent(subject,revision,enabled,roles)),40907);
            db.update("""
                INSERT INTO plat_web_role_approval(request_id,reviewer,proof_digest) VALUES(?,?,UNHEX(?))
                """,id,web.actor(),web.proof(signature));
            require(db.update("UPDATE plat_web_admin SET roles_json=?,enabled=? WHERE actor=? AND revision=?",
                web.encode(roles),enabled,subject,revision)==1,40907);
            return Map.of("actorId",Long.toString(subject),"revision",Long.toString(revision+1),"enabled",enabled,"roles",roles);
        });
    }
}
