package cn.cangshuo.delta;

import java.util.*;
import java.util.function.Supplier;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.OpsController.*;
import static cn.cangshuo.delta.OpsSubjects.publicText;

/** Browser-only publishing. No client-assigned version, proof, publisher, health report or approval. */
@RestController
@RequestMapping("/platform-api/v1/ops/publishing")
class WebPublishing {
    private final PlatformSession web;
    private final Db db;
    private final OpsPolicy policy;
    private final OpsSubjects subjects;

    WebPublishing(PlatformSession web,Db db,OpsPolicy policy,OpsSubjects subjects) {
        this.web=web;this.db=db;this.policy=policy;this.subjects=subjects;
    }
    record Edit<T>(@NotNull @Min(0) @Max(2147483646) Integer seq,
                   @NotNull @Min(0) @Max(2147483646) Integer expected,
                   @NotNull Boolean draft,@NotNull @Valid T value,String currentPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    record Copy(@NotBlank @Size(max=7500) String terms,@NotBlank @Size(max=7500) String privacy,
                @NotNull Boolean resign) {}
    record Pool(@NotNull @Size(max=8) List<@NotBlank @Size(max=250) String> origins) {}

    // A draft consumes a sequence number, but never a published revision. Both counters have to
    // match to edit, preventing overwriting an unseen draft or a concurrently accepted V039 policy.
    private Map<String,Object> view(String area,String key) {
        var active=OpsPolicy.active(db,area,key,false);
        var events=db.list("""
            SELECT seq,published,body,DATE_FORMAT(created_at,'%Y-%m-%dT%H:%i:%s.%fZ') createdAt
            FROM plat_web_publication WHERE area=? AND subject_key=? ORDER BY seq DESC LIMIT 12
            """,area,key);
        var result=new LinkedHashMap<String,Object>();
        result.put("key",key);
        result.put("seq",events.isEmpty()?0:Math.toIntExact(num(events.getFirst(),"seq")));
        result.put("revision",active==null?0:Math.toIntExact(num(active,"revision")));
        if(active!=null)result.put("active",OpsPolicy.parse(active.get("body"),Map.class));
        var rows=new ArrayList<Object>();
        for(var e:events) {
            rows.add(Map.of("seq",Math.toIntExact(num(e,"seq")),
                "revision",e.get("published")==null?0:Math.toIntExact(num(e,"published")),
                "createdAt",e.get("createdAt"),"value",OpsPolicy.parse(e.get("body"),Map.class)));
        }
        result.put("history",rows);
        return result;
    }
    private String setting(String key,boolean lock) {
        return db.one("SELECT config_value FROM plat_system_config WHERE config_key=?"+(lock?" FOR UPDATE":""),
            key).get("config_value").toString();
    }
    private Api<?> publish(String area,String key,Edit<?> edit,Supplier<Object> validated) {
        return web.confirmedWrite("ops."+area+"."+key,
            List.of(key,edit.seq(),edit.expected(),edit.draft(),edit.value()),
            edit.currentPassword(),web::requireSuperAdmin,()->persist(area,key,edit,validated));
    }
    private Object persist(String area,String key,Edit<?> edit,Supplier<Object> validated) {
        if(AndroidReleaseGate.CLIENT.equals(key))AndroidReleaseGate.anchor(db,true);
        var current=OpsPolicy.active(db,area,key,true);
        var event=db.find("""
            SELECT seq FROM plat_web_publication WHERE area=? AND subject_key=? ORDER BY seq DESC LIMIT 1 FOR UPDATE
            """,area,key);
        int sequence=event==null?0:Math.toIntExact(num(event,"seq"));
        require(edit.expected()==(current==null?0:num(current,"revision"))
            && (key.startsWith("BLOCK:") || edit.seq()==sequence),40907);
        Object value=validated.get();
        int seq=Math.addExact(sequence,1);
        Integer revision=edit.draft()?null:edit.expected()+1;
        db.update("""
            INSERT INTO plat_web_publication(change_id,area,subject_key,seq,published,actor,actor_revision,body)
            VALUES(?,?,?,?,?,?,?,?)
            """,id(),area,key,seq,revision,web.actor(),web.revision(),web.encode(value));
        return Map.of("seq",seq,"revision",edit.draft()?edit.expected():edit.expected()+1,
            "state",edit.draft()?"DRAFT":"PUBLISHED");
    }

    @GetMapping("/versions") @PlatformAccess("A10.read")
    Api<?> versions() {
        return web.read("ops.A10.versions",()->Map.of(
            "clients",Arrays.stream(Client.values()).map(c->view("A10",c.name())).toList(),
            "androidFloor",Integer.parseInt(setting("android_latest_code",false))));
    }
    @PostMapping("/versions") @PlatformAccess("A10.write")
    Api<?> release(@Valid @RequestBody Edit<Release> edit) {
        var v=edit.value();
        String key=v.client().name();
        return publish("A10",key,edit,()->{
            publicText(v.notes());
            // Do not strand clients outside a phased rollout. Zero always disables the floor.
            require(v.minimumCode()<=v.latestCode() && (v.minimumCode()==0 || v.rolloutBps()==10000),40000);
            var live=OpsPolicy.active(db,"A10",key,true);
            if(live!=null) {
                var old=OpsPolicy.parse(live.get("body"),Release.class);
                require(v.latestCode()>old.latestCode() ||
                    v.latestCode().equals(old.latestCode()) && v.latestName().equals(old.latestName()),40907);
                require(v.minimumCode()==0 || v.minimumCode()>=old.minimumCode(),40907);
            } else if(AndroidReleaseGate.CLIENT.equals(key)) {
                require(v.latestCode()>=Integer.parseInt(setting("android_latest_code",false)),40907);
            }
            return v;
        });
    }
    @GetMapping("/domains") @PlatformAccess("A10.read")
    Api<?> domains() {
        return web.read("ops.A10.domains",()->Map.of("pool",view("A10","H5"),"owned",policy.owned()));
    }
    @PostMapping("/domains") @PlatformAccess("A10.write")
    Api<?> domains(@Valid @RequestBody Edit<Pool> edit) {
        require(!edit.draft(),40000);
        return publish("A10","H5",edit,()->{
            var origins=edit.value().origins();
            if(!origins.isEmpty())policy.verifyOrigins(origins);
            // Removing the last owned origin disables sharing; no unverified fallback.
            return new Domains(origins);
        });
    }

    @GetMapping("/agreements") @PlatformAccess("A11.read")
    Api<?> agreements() {
        return web.read("ops.A11.agreement",()->Map.of("agreement",view("A11","AGREEMENT"),
            "consentVersion",setting("privacy_version",false)));
    }
    @PostMapping("/agreements") @PlatformAccess("A11.write")
    Api<?> agreement(@Valid @RequestBody Edit<Copy> edit) {
        return publish("A11","AGREEMENT",edit,()->{
            var copy=edit.value();
            publicText(copy.terms());publicText(copy.privacy());
            if(edit.draft())return copy;
            String version=setting("privacy_version",true);
            if(copy.resign()) {
                version="policy-"+(edit.expected()+1)+"-"+GovernanceKeys.sha(web.encode(copy)).substring(0,16);
                require(db.update("""
                    UPDATE plat_system_config SET config_value=?,updated_by=? WHERE config_key='privacy_version'
                    """,version,web.actor())==1,40907);
            }
            return new Agreement(version,copy.terms(),copy.privacy());
        });
    }

    @GetMapping("/words") @PlatformAccess("A9.read")
    Api<?> words() { return web.read("ops.A9.words",()->view("A9","WORDS")); }

    @PostMapping("/words") @PlatformAccess("A9.write")
    Api<?> words(@Valid @RequestBody Edit<Words> edit) {
        require(!edit.draft(),40000);
        return publish("A9","WORDS",edit,()->{
            var input=edit.value().terms();
            var clean=input.stream().map(OpsPolicy::normalize).distinct().sorted().toList();
            require(clean.size()==input.size() && clean.stream().allMatch(w->w.matches("[\\p{IsHan}a-z0-9]{2,30}")),40000);
            return new Words(clean);
        });
    }

    @GetMapping("/blacklist") @PlatformAccess("A9.read")
    Api<?> blacklist(@RequestParam(defaultValue="") String after) {
        require(after.isEmpty() || after.matches("[a-f0-9]{12}"),40000);
        return web.read("ops.A9.blacklist",()->{
            var active=db.list("""
                SELECT c.subject_key target,c.body,v.published revision,v.decided_at decidedAt,0 webCoverage
                  FROM plat_ops_vote v JOIN plat_ops_change c USING(change_id)
                 WHERE v.area='A9' AND c.subject_key LIKE 'BLOCK:%' AND v.published IS NOT NULL
                   AND LEFT(c.subject_key,18)>? AND NOT EXISTS(
                      SELECT 1 FROM plat_ops_vote n WHERE n.area=v.area AND n.subject_key=v.subject_key AND n.published>v.published)
                   AND NOT EXISTS(SELECT 1 FROM plat_web_publication p
                      WHERE p.area=v.area AND p.subject_key=v.subject_key AND p.published IS NOT NULL)
                UNION ALL
                SELECT w.subject_key target,w.body,w.published revision,w.created_at decidedAt,1 webCoverage
                  FROM plat_web_publication w
                 WHERE w.area='A9' AND w.subject_key LIKE 'BLOCK:%' AND w.published IS NOT NULL
                   AND LEFT(w.subject_key,18)>? AND NOT EXISTS(
                      SELECT 1 FROM plat_web_publication n
                       WHERE n.area=w.area AND n.subject_key=w.subject_key AND n.published>w.published)
                ORDER BY target LIMIT 101
                ""","BLOCK:"+after,"BLOCK:"+after);
            boolean more=active.size()>100;
            if(more)active.removeLast();
            var result=new ArrayList<Object>();
            for(var item:active){
                var r=OpsPolicy.parse(item.get("body"),Restriction.class);
                String label=item.get("target").toString().substring(0,18);
                require(label.equals("BLOCK:"+r.alias()),40907);
                result.add(Map.of("target",label,"revision",Long.toString(num(item,"revision")),
                    "alias",r.alias(),"scope",r.scope(),"reason",r.reason(),"blocked",r.blocked(),
                    "extended",flag(item,"webCoverage"),"decidedAt",item.get("decidedAt").toString()));
            }
            return Map.of("records",result,"more",more);
        });
    }

    // A8 action resolves the sender from the live signal inside the same confirmed transaction.
    // Never permit a user-provided target or a scope change, or relax an existing disposition.
    void restrictSender(String shortId) {
        web.requireSuperAdmin();
        var value=new Block(Scope.PERSON,shortId,true,Reason.PROHIBITED_CONTENT,null);
        var plan=subjects.block(value);
        var live=OpsPolicy.active(db,"A9",plan.key(),true);
        int revision=live==null?0:Math.toIntExact(num(live,"revision"));
        if(live!=null){
            var previous=OpsPolicy.parse(live.get("body"),Restriction.class);
            require(previous.scope()==Scope.PERSON &&
                ((Restriction)plan.value()).subjectDigest().equals(previous.subjectDigest()),40907);
            if(previous.blocked())return;
            value=new Block(Scope.PERSON,shortId,true,Reason.PROHIBITED_CONTENT,plan.key().substring(0,18));
        }
        var bound=subjects.block(value);
        require(bound.key().equals(plan.key()),40907);
        persist("A9",bound.key(),new Edit<>(revision,revision,false,value,null),()->{
            subjects.verify(bound.key(),web.encode(bound.value()),web.actor(),web.actor(),revision);
            return bound.value();
        });
    }

    @PostMapping("/restrictions") @PlatformAccess("A9.write")
    Api<?> restrict(@Valid @RequestBody Edit<Block> edit) {
        require(!edit.draft() && edit.seq().equals(edit.expected())
            && (edit.value().targetRef()==null || edit.value().targetRef().matches("BLOCK:[a-f0-9]{12}")),40000);
        var c=new Change<>(edit.expected().longValue(),edit.value(),null);
        return web.confirmedWrite("ops.A9.restrictions",subjects.blockReceipt(c),edit.currentPassword(),
            web::requireSuperAdmin,()->{
                var plan=subjects.block(edit.value());
                return persist("A9",plan.key(),edit,()->{
                    subjects.verify(plan.key(),web.encode(plan.value()),web.actor(),web.actor(),edit.expected());
                    return plan.value();
                });
            });
    }
}
