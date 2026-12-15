package cn.cangshuo.delta;

import java.util.*;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.OpsController.*;

/** Signed maker/checker control. Exact subject, proposed values, live baseline, revision and
 * administrator revision are bound. Preview never modifies the subject or creates a ticket. */
@Component
class OpsWorkflow {
    private final Db db;
    private final PlatformSession web;
    private final OpsSubjects subjects;
    OpsWorkflow(Db db,PlatformSession web,OpsSubjects subjects) {
        this.db=db;this.web=web;this.subjects=subjects;
    }
    private static String intent(String area,String subject,long revision,long maker,long grant,String body,String live) {
        return sha(String.join("\n","ops-request-v1",area,subject,Long.toString(revision),
            Long.toString(maker),Long.toString(grant),sha(body),sha(live)));
    }
    private static String decision(String area,long id,String digest,boolean accept) {
        return sha(String.join("\n","ops-vote-v1",area,Long.toString(id),digest,accept?"ACCEPT":"REJECT"));
    }
    private void next(String area,String subject,long revision) {
        var active=OpsPolicy.active(db,area,subject,true);
        // Once a subject has moved to the Web publication lane, stale signed proposals must not supersede it.
        require(active==null || !active.containsKey("web_published"),40907);
        require(revision==(active==null?1:num(active,"revision")+1),40907);
    }
    record Plan(String key,Object value) {}
    Api<?> stage(String area,Change<?> change,Supplier<Plan> plan) {
        return stage(area,change,change,plan);
    }
    Api<?> stage(String area,Change<?> change,Object receiptInput,Supplier<Plan> plan) {
        String[] proof=new String[1];
        return web.write("ops."+area,receiptInput,()->{
            if(change.intent()!=null)proof[0]=web.proof(change.intent());
        },()->{
            var p=plan.get();
            long version=Math.addExact(change.expected(),1);
            next(area,p.key(),version);
            String body=web.encode(p.value());
            String live=subjects.verify(p.key(),body,web.actor(),web.actor(),change.expected());
            String digest=intent(area,p.key(),version,web.actor(),web.revision(),body,live);
            if(change.intent()==null)return Map.of("state","PREVIEW","intent",digest,"revision",version);
            require(digest.equals(change.intent()),40907);
            long id=id();
            Long club=switch(p.value()) {
                case Media m -> m.clubId();
                case Screen s -> s.clubId();
                case Demo d -> 1L;
                default -> null;
            };
            db.update("""
                INSERT INTO plat_ops_change(change_id,area,subject_key,revision,maker,maker_revision,maker_person,
                    club_id,body,digest,proof_digest) VALUES(?,?,?,?,?,?,UNHEX(?),?,?,UNHEX(?),UNHEX(?))
                """,id,area,p.key(),version,web.actor(),web.revision(),web.person(),club,body,digest,proof[0]);
            return Map.of("state","PENDING","id",Long.toString(id),"revision",version);
        });
    }
    Api<?> review(String area,Vote v) {
        String[] proof=new String[1];
        return web.write("ops."+area+"."+v.id(),v,()->proof[0]=web.proof(v.intent()),()->{
            var row=db.one("""
                SELECT maker,maker_revision,LOWER(HEX(maker_person)) person,subject_key,revision,
                       body,LOWER(HEX(digest)) digest FROM plat_ops_change
                WHERE area=? AND change_id=? AND created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY FOR UPDATE
                """,area,v.id());
            long maker=num(row,"maker"), grant=num(row,"maker_revision");
            String digest=row.get("digest").toString(),key=row.get("subject_key").toString(),body=row.get("body").toString();
            long revision=num(row,"revision");
            require(maker!=web.actor() && !web.person().equals(row.get("person"))
                && web.recheck(maker,area+".write").equals(row.get("person"))
                && num(web.active(maker),"revision")==grant,40302);
            require(decision(area,v.id(),digest,v.accept()).equals(v.intent()),40302);
            if(v.accept() && "A10".equals(area) && AndroidReleaseGate.CLIENT.equals(key))
                AndroidReleaseGate.anchor(db,true);
            require(db.find("SELECT 1 FROM plat_ops_vote WHERE change_id=? FOR UPDATE",v.id())==null,40907);
            if(v.accept()) {
                next(area,key,revision);
                String live=subjects.verify(key,body,maker,web.actor(),revision-1);
                require(digest.equals(intent(area,key,revision,maker,grant,body,live)),40907);
            }
            db.update("""
                INSERT INTO plat_ops_vote(change_id,area,subject_key,revision,maker,digest,checker,proof_digest,allowed)
                VALUES(?,?,?,?,?,UNHEX(?),?,UNHEX(?),?)
                """,v.id(),area,key,revision,maker,digest,web.actor(),proof[0],v.accept());
            String state=v.accept()?subjects.apply(key,body,web.actor()):"REJECTED";
            return Map.of("state",state,"id",Long.toString(v.id()),"revision",revision);
        });
    }
    private static String label(String key) {
        return key.startsWith("BLOCK:")?key.substring(0,18):key;
    }
    private static Object projected(String key,Object body) {
        if(!key.startsWith("BLOCK:"))return OpsPolicy.parse(body,Map.class);
        var r=OpsPolicy.parse(body,Restriction.class);
        return Map.of("scope",r.scope(),"alias",r.alias(),"blocked",r.blocked(),"reason",r.reason());
    }
    Map<String,Object> board(String area,Map<String,?> fields) { return board(area,fields,""); }
    Map<String,Object> board(String area,Map<String,?> fields,String prefix) {
        var result=new LinkedHashMap<String,Object>(fields);
        var pending=db.list("""
            SELECT c.change_id id,c.subject_key target,c.revision,c.body,c.maker=? mine,
                LOWER(HEX(c.digest)) intent,c.created_at createdAt
            FROM plat_ops_change c
            WHERE c.area=? AND c.subject_key LIKE ? AND c.created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY
              AND NOT EXISTS(SELECT 1 FROM plat_web_publication w
                 WHERE w.area=c.area AND w.subject_key=c.subject_key AND w.published IS NOT NULL)
              AND NOT EXISTS(SELECT 1 FROM plat_ops_vote v WHERE v.change_id=c.change_id)
              AND NOT EXISTS(SELECT 1 FROM plat_ops_vote v
                WHERE v.area=c.area AND v.subject_key=c.subject_key AND v.published>=c.revision)
            ORDER BY c.created_at DESC,c.change_id LIMIT 100
            """,web.actor(),area,prefix+"%");
        for(var p:pending) {
            long id=num(p,"id");
            String request=p.get("intent").toString();
            p.put("id",Long.toString(id));
            String subject=p.get("target").toString();
            p.put("target",label(subject));
            p.put("value",projected(subject,p.remove("body")));
            p.put("approveIntent",decision(area,id,request,true));
            p.put("rejectIntent",decision(area,id,request,false));
        }
        result.put("pending",pending);
        var active=db.list("""
            SELECT c.subject_key target,c.body,c.revision,v.decided_at decidedAt
            FROM plat_ops_vote v JOIN plat_ops_change c USING(change_id)
            WHERE v.area=? AND c.subject_key LIKE ? AND v.published IS NOT NULL AND NOT EXISTS(
                SELECT 1 FROM plat_ops_vote n
                WHERE n.area=v.area AND n.subject_key=v.subject_key AND n.published>v.published)
              AND NOT EXISTS(SELECT 1 FROM plat_web_publication w
                WHERE w.area=c.area AND w.subject_key=c.subject_key AND w.published IS NOT NULL)
            UNION ALL
            SELECT w.subject_key target,w.body,w.published revision,w.created_at decidedAt
            FROM plat_web_publication w
            WHERE w.area=? AND w.subject_key LIKE ? AND w.published IS NOT NULL AND NOT EXISTS(
                SELECT 1 FROM plat_web_publication n
                WHERE n.area=w.area AND n.subject_key=w.subject_key AND n.published>w.published)
            ORDER BY decidedAt DESC,target LIMIT 200
            """,area,prefix+"%",area,prefix+"%");
        for(var row:active) {
            String subject=row.get("target").toString();
            row.put("target",label(subject));
            row.put("value",projected(subject,row.remove("body")));
        }
        result.put("active",active);
        return result;
    }
}
