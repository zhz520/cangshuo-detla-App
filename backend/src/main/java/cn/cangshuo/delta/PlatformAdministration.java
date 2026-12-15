package cn.cangshuo.delta;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** Independent delegated users only. Legacy operators and the offline super administrator are protected. */
@RestController
@RequestMapping("/platform-api/v1/admins")
class PlatformAdministration {
    private final Db db;
    private final PlatformSession web;
    PlatformAdministration(Db db,PlatformSession web) {this.db=db;this.web=web;}

    record Create(String username,List<String> roles,String currentPassword,String newPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    record Access(String revision,List<String> roles,Boolean enabled,String currentPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    record Reset(String revision,String currentPassword,String newPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    record Retire(String revision,String currentPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }

    private static Set<String> assignment(List<String> roles) {
        require(roles!=null && !roles.isEmpty() && roles.size()<=PlatformRole.values().length
            && roles.stream().allMatch(Objects::nonNull),40000);
        Set<String> normalized=new TreeSet<>(roles);
        require(normalized.size()==roles.size(),40000);
        require(normalized.stream().allMatch(PlatformRole::webAssignable),40302);
        PlatformRole.grants(normalized);
        return normalized;
    }
    private static long version(String revision) {
        require(revision!=null && revision.matches("[1-9][0-9]{0,18}"),40000);
        return Long.parseLong(revision);
    }
    private Map<String,Object> lock(long actor,long revision) {
        require(actor>0 && actor!=web.actor() && actor!=Long.MAX_VALUE,40302);
        var subject=db.find("""
            SELECT a.password_hash,a.enabled,a.roles_json FROM plat_web_admin a
            JOIN plat_web_delegation d ON d.subject=a.actor AND d.action_code='CREATE' AND d.subject_revision=1
            WHERE a.actor=? AND a.revision=? AND a.identity_source='INDEPENDENT' AND a.retired_at IS NULL
            AND d.controller=? FOR UPDATE
            """,actor,revision,web.actor());
        require(subject!=null,40907);
        return subject;
    }

    @PostMapping
    @PlatformAccess("A12.write")
    public Api<?> create(@RequestBody Create input) {
        require(input.username()!=null && input.username().matches("[a-z][a-z0-9_.-]{2,63}"),40000);
        var roles=assignment(input.roles());
        return web.credentialWrite("admin:create",List.of(input.username(),roles),input.currentPassword(),
            web::requireSuperAdmin,()->{
                long actor=id();
                require(db.find("SELECT 1 FROM usr_account WHERE user_id=? FOR SHARE",actor)==null
                    && db.find("SELECT 1 FROM gov_operator WHERE actor=? FOR SHARE",actor)==null,40907);
                String hash=PlatformPasswords.encode(input.newPassword(),input.currentPassword(),null);
                require(db.update("""
                    INSERT INTO plat_web_admin(actor,username,password_hash,identity_source,roles_json,must_rotate,temporary_until)
                    VALUES(?,?,?,'INDEPENDENT',?,1,UTC_TIMESTAMP(3)+INTERVAL 24 HOUR)
                    """,actor,input.username(),hash,web.encode(roles))==1,40907);
                return recordControl(actor,1,"CREATE");
            });
    }

    @PostMapping("/{actor}/access")
    @PlatformAccess("A12.write")
    public Api<?> access(@PathVariable long actor,@RequestBody Access input) {
        long revision=version(input.revision());
        var roles=assignment(input.roles());
        require(input.enabled()!=null,40000);
        return web.confirmedWrite("admin:"+actor,List.of(revision,roles,input.enabled()),input.currentPassword(),
            web::requireSuperAdmin,()->{
                var subject=lock(actor,revision);
                require(flag(subject,"enabled")!=input.enabled() || !roles.equals(web.roles(subject.get("roles_json"))),40907);
                require(db.update("""
                    UPDATE plat_web_admin SET roles_json=?,enabled=? WHERE actor=? AND revision=?
                    """,web.encode(roles),input.enabled(),actor,revision)==1,40907);
                revoke(db,actor);
                return recordControl(actor,revision+1,"ACCESS");
            });
    }

    @PostMapping("/{actor}/reset")
    @PlatformAccess("A12.write")
    public Api<?> reset(@PathVariable long actor,@RequestBody Reset input) {
        long revision=version(input.revision());
        return web.credentialWrite("admin:"+actor,List.of("reset",revision),input.currentPassword(),
            web::requireSuperAdmin,()->{
                var subject=lock(actor,revision);
                String hash=PlatformPasswords.encode(input.newPassword(),input.currentPassword(),
                    subject.get("password_hash").toString());
                require(db.update("""
                    UPDATE plat_web_admin SET password_hash=?,must_rotate=1,temporary_until=UTC_TIMESTAMP(3)+INTERVAL 24 HOUR
                    WHERE actor=? AND revision=?
                    """,hash,actor,revision)==1,40907);
                revoke(db,actor);
                return recordControl(actor,revision+1,"RESET");
            });
    }

    @PostMapping("/{actor}/retire")
    @PlatformAccess("A12.write")
    public Api<?> retire(@PathVariable long actor,@RequestBody Retire input) {
        long revision=version(input.revision());
        return web.confirmedWrite("admin:"+actor,List.of("retire",revision),input.currentPassword(),
            web::requireSuperAdmin,()->{
                var subject=lock(actor,revision);
                require(!flag(subject,"enabled"),40907);
                require(db.update("""
                    UPDATE plat_web_admin SET retired_at=UTC_TIMESTAMP(3)
                    WHERE actor=? AND revision=? AND enabled=0
                    """,actor,revision)==1,40907);
                revoke(db,actor);
                return recordControl(actor,revision+1,"RETIRE");
            });
    }

    static void revoke(Db db,long actor) {
        db.update("""
            UPDATE plat_web_session SET revoked_at=UTC_TIMESTAMP(3) WHERE actor=? AND revoked_at IS NULL
            """,actor);
    }
    private Object recordControl(long actor,long revision,String action) {
        require(db.update("""
            INSERT INTO plat_web_delegation(subject,subject_revision,controller,action_code,roles_json,enabled)
            SELECT actor,revision,?,?,roles_json,enabled FROM plat_web_admin WHERE actor=? AND revision=?
            """,web.actor(),action,actor,revision)==1,40907);
        return Map.of("actorId",Long.toString(actor),"revision",Long.toString(revision),"action",action);
    }
}
