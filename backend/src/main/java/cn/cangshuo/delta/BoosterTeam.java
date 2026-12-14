package cn.cangshuo.delta;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@Service
class BoosterTeam {
    private final Db db;
    private final BoosterShifts shifts;
    BoosterTeam(Db db,BoosterShifts shifts){this.db=db;this.shifts=shifts;}

    record Job(long club,long id,boolean demo,long buyer,long leader,int required,String status,long reserved) {}
    private Job job(long club,long id,boolean lock) {
        var d=db.find("""
            SELECT o.buyer,p.player_profile_id leader,o.status,o.reserved_cents reserved
            FROM demo_order o JOIN club_tenant t USING(club_id)
            LEFT JOIN club_player_profile p ON p.club_id=o.club_id AND p.user_id=o.worker
            WHERE o.club_id=? AND o.order_id=? AND t.is_official_demo=1 AND o.channel='DEMO_SIMULATED'
            """+(lock?" FOR UPDATE":""),club,id);
        if(d!=null)return new Job(club,id,true,num(d,"buyer"),d.get("leader")==null?0:num(d,"leader"),
            1,d.get("status").toString(),num(d,"reserved"));
        var o=db.one("""
            SELECT customer_user_id buyer,COALESCE(primary_player_profile_id,0) leader,required_player_count sizeRequired,
              order_status status,refund_pending_cents reserved FROM trd_order WHERE club_id=? AND order_id=?
            """+(lock?" FOR UPDATE":""),club,id);
        return new Job(club,id,false,num(o,"buyer"),num(o,"leader"),(int)num(o,"sizeRequired"),o.get("status").toString(),num(o,"reserved"));
    }
    private Job serving(long club,long id) {
        Job j=job(club,id,true);
        require("SERVING".equals(j.status) && j.reserved==0 && j.leader>0,40907);
        require(db.find("SELECT 1 FROM player_replacement WHERE club_id=? AND pending_order=?",club,id)==null,40907);
        return j;
    }
    void assertReady(long club,long id) {
        require(db.find("SELECT 1 FROM player_team WHERE club_id=? AND order_id=? AND status<>'ACTIVE'",club,id)==null,40907);
        require(db.find("SELECT 1 FROM player_replacement WHERE club_id=? AND pending_order=?",club,id)==null,40907);
    }
    private Map<String,Object> profile(long club,long player) {
        return db.one("SELECT user_id,commission_share_bps FROM club_player_profile WHERE club_id=? AND player_profile_id=?",club,player);
    }
    private long qualified(Job j,long player,boolean idle) {
        var p=db.one("""
            SELECT p.user_id,g.active_serving_count busy,g.serving_club_id activeClub
            FROM club_player_profile p JOIN usr_account u USING(user_id)
            JOIN club_tenant t USING(club_id) JOIN usr_player_global_busy_state g USING(user_id)
            WHERE p.club_id=? AND p.player_profile_id=? AND
            """+BoosterShifts.QUALIFIED+" FOR UPDATE",j.club,player);
        require(num(p,"user_id")!=j.buyer,40302);
        require(num(p,"busy")==0 || !idle && num(p,"activeClub")==j.club,40901);
        return num(p,"user_id");
    }
    Object assign(long club,long id,long player,long reviewer) {
        Job j=job(club,id,true);
        require(j.buyer!=reviewer && num(profile(club,player),"user_id")!=reviewer,40302);
        require(!j.demo && db.find("""
            SELECT 1 FROM trd_order o JOIN product g USING(club_id,product_id)
            JOIN club_player_profile p ON p.club_id=o.club_id AND p.game=g.game
            WHERE o.club_id=? AND o.order_id=? AND p.player_profile_id=? FOR UPDATE
            """,club,id,player)!=null,40907);
        return take(j,player,true);
    }
    Object grab(long club,long id,long player,long user) {
        Job j=job(club,id,true);
        require(!j.demo && j.buyer!=user && (j.leader==0 || j.leader==player),40302);
        return take(j,player,false);
    }
    private Object take(Job j,long player,boolean manual) {
        require("WAIT_GRAB".equals(j.status) && j.reserved==0,40907);
        require(j.leader==0 || j.leader==player,40302);
        var p=profile(j.club,player);
        var busy=db.one("SELECT serving_club_id FROM usr_player_global_busy_state WHERE user_id=?",p.get("user_id"));
        require(num(busy,"serving_club_id")==0 || num(busy,"serving_club_id")==j.club,40901);
        require(shifts.eligible(j.club,player,j.id,j.demo),40907);
        long uid=qualified(j,player,manual);
        if(j.demo) {
            demoLock(j.club,uid);
            db.update("UPDATE demo_order SET worker=?,status='SERVING' WHERE club_id=? AND order_id=?",uid,j.club,j.id);
            demoGrabbed(j.club,j.id,player);
        } else {
            long share=remaining(j.club,j.id,num(p,"commission_share_bps"));
            db.update("INSERT INTO order_player(club_id,order_id,player_profile_id,share_bps,state) VALUES(?,?,?,?,'SERVING')",
                j.club,j.id,player,share);
            db.update("UPDATE trd_order SET order_status='SERVING',primary_player_profile_id=? WHERE club_id=? AND order_id=?",player,j.club,j.id);
            if(j.required>1 || team(j.club,j.id)!=null)attach(job(j.club,j.id,true),share);
        }
        if(!j.demo) OrderRooms.sync(db,j.club,j.id,false);
        return Map.of("orderId",j.id,"status","SERVING");
    }
    private Map<String,Object> team(long club,long order){
        return db.find("SELECT * FROM player_team WHERE club_id=? AND order_id=?",club,order);
    }
    private long remaining(long club,long order,long defaults) {
        var t=team(club,order);
        if(t==null)return defaults;
        require("REASSIGN".equals(t.get("status")),40907);
        long left=num(t,"pool_bps")-db.number("""
            SELECT COALESCE(SUM(share_bps),0) FROM player_team_member
            WHERE club_id=? AND order_id=? AND status='REPLACED'
            """,club,order);
        require(left>0,40907);
        return left;
    }
    void demoGrabbed(long club,long id,long player) {
        OrderRooms.sync(db,club,id,true);
        if(team(club,id)!=null) {
            var j=job(club,id,true);
            require(j.demo && j.leader==player,40907);
            attach(j,remaining(club,id,0));
        }
    }
    private void attach(Job j,long share) {
        require(j.required>=1 && j.required<=5,40907);
        var t=team(j.club,j.id);
        String state=j.required>1?"FORMING":"ACTIVE";
        if(t==null)db.update("""
            INSERT INTO player_team(club_id,order_id,trade_id,demo_id,leader_id,pool_bps,capacity,status)
            VALUES(?,?,?,?,?,?,?,?)
            """,j.club,j.id,j.demo?null:j.id,j.demo?j.id:null,j.leader,share,j.required,state);
        else db.update("UPDATE player_team SET status=?,leader_id=?,capacity=? WHERE club_id=? AND order_id=?",
            state,j.leader,j.required,j.club,j.id);
        insertMember(j,j.leader,num(profile(j.club,j.leader),"user_id"),share,"SERVING");
    }
    private void ensure(Job j) {
        if(team(j.club,j.id)!=null)return;
        long share=j.demo ? num(profile(j.club,j.leader),"commission_share_bps") :
            db.number("SELECT share_bps FROM order_player WHERE club_id=? AND order_id=? AND player_profile_id=? AND state='SERVING'",j.club,j.id,j.leader);
        attach(j,share);
    }
    private void insertMember(Job j,long id,long user,long bps,String status) {
        require(db.find("""
            SELECT 1 FROM player_team_member WHERE club_id=? AND order_id=? AND player_profile_id=?
            AND status NOT IN ('CANCELLED','DECLINED','EXPIRED')
            """,j.club,j.id,id)==null,40907);
        db.update("""
            INSERT INTO player_team_member(club_id,order_id,player_profile_id,user_id,share_bps,status,expires_at)
            VALUES(?,?,?,?,?,?,IF(?='INVITED',UTC_TIMESTAMP(3)+INTERVAL 5 MINUTE,NULL)) AS n
            ON DUPLICATE KEY UPDATE share_bps=n.share_bps,status=n.status,expires_at=n.expires_at
            """,j.club,j.id,id,user,bps,status,status);
    }
    Object detail(long club,long id,long player) {
        var j=job(club,id,false);
        var mine=db.find("SELECT status FROM player_team_member WHERE club_id=? AND order_id=? AND player_profile_id=?",club,id,player);
        require(j.leader==player || mine!=null && Set.of("INVITED","ACCEPTED","SERVING","COMPLETED","REPLACED").contains(mine.get("status")),40400);
        var t=team(club,id);
        var data=new LinkedHashMap<String,Object>();
        data.put("leader",player==j.leader);
        data.put("status",t==null?"ACTIVE":t.get("status"));
        data.put("capacity",t==null?j.required:t.get("capacity"));
        data.put("poolBps",t==null?num(profile(club,j.leader),"commission_share_bps"):t.get("pool_bps"));
        data.put("members",db.list("""
            SELECT m.player_profile_id playerId,p.stage_nickname name,m.status,m.share_bps shareBps,m.expires_at expiresAt
            FROM player_team_member m JOIN club_player_profile p USING(club_id,player_profile_id)
            WHERE m.club_id=? AND m.order_id=? ORDER BY m.player_profile_id
            """,club,id));
        data.put("replacements",db.list("""
            SELECT request_id requestId,status,kind,retained_bps retainedBps,review_reason reviewReason
            FROM player_replacement WHERE club_id=? AND order_id=? ORDER BY created_at DESC LIMIT 10
            """,club,id));
        if("SERVING".equals(j.status) && (player==j.leader || mine!=null && "SERVING".equals(mine.get("status"))))
            data.put("candidates",db.list("""
                SELECT p.player_profile_id playerId,p.stage_nickname name,p.game
                FROM club_player_profile p JOIN usr_account u USING(user_id)
                JOIN club_tenant t USING(club_id) JOIN usr_player_global_busy_state g USING(user_id)
                WHERE p.club_id=? AND p.user_id<>? AND p.player_profile_id<>? AND g.active_serving_count=0
                AND NOT EXISTS (SELECT 1 FROM player_team_member m WHERE m.club_id=p.club_id AND m.order_id=?
                    AND m.player_profile_id=p.player_profile_id AND m.status IN ('INVITED','ACCEPTED','SERVING','REPLACED'))
                AND
                """+BoosterShifts.QUALIFIED+" ORDER BY p.stage_nickname LIMIT 60",club,j.buyer,j.leader,id));
        return data;
    }
    Object invitations(long club,long player) {
        return db.list("""
            SELECT m.order_id orderId,m.share_bps shareBps,p.stage_nickname leaderName,m.status,m.expires_at expiresAt,
              COALESCE(d.title,o.product_snapshot_json->>'$.title') title
            FROM player_team_member m JOIN player_team t USING(club_id,order_id)
            JOIN club_player_profile p ON p.club_id=t.club_id AND p.player_profile_id=t.leader_id
            LEFT JOIN demo_order d ON d.club_id=t.club_id AND d.order_id=t.demo_id
            LEFT JOIN trd_order o ON o.club_id=t.club_id AND o.order_id=t.trade_id
            WHERE m.club_id=? AND m.player_profile_id=? AND t.status='FORMING'
              AND m.status IN ('INVITED','ACCEPTED') AND m.expires_at>UTC_TIMESTAMP(3)
              AND COALESCE(d.status,o.order_status)='SERVING'
            ORDER BY m.expires_at LIMIT 100
            """,club,player);
    }
    Object invite(long club,long id,long leader,long target,int share,int size) {
        var j=serving(club,id);
        require(leader==j.leader && leader!=target,40302);
        require(size>=Math.max(2,j.required) && size<=5 && share>0,40000);
        ensure(j);
        var t=team(club,id);
        require("FORMING".equals(t.get("status")) || "ACTIVE".equals(t.get("status")),40907);
        require(db.find("SELECT 1 FROM player_team_member WHERE club_id=? AND order_id=? AND player_profile_id<>? AND status='SERVING'",club,id,leader)==null,40907);
        require(j.demo?db.find("SELECT 1 FROM demo_event WHERE club_id=? AND order_id=? AND event_type='PROGRESS'",club,id)==null:
            db.find("SELECT 1 FROM order_progress WHERE club_id=? AND order_id=? AND event_type='PROGRESS'",club,id)==null,40907);
        expire(club,id);
        long used=db.number("""
            SELECT COALESCE(SUM(share_bps),0) FROM player_team_member
            WHERE club_id=? AND order_id=? AND status IN ('INVITED','ACCEPTED','REPLACED')
            """,club,id);
        long count=db.number("SELECT COUNT(*) FROM player_team_member WHERE club_id=? AND order_id=? AND status IN ('INVITED','ACCEPTED')",club,id);
        require((count==0 || num(t,"capacity")==size) && count+1<size && used+share<num(t,"pool_bps"),40000);
        insertMember(j,target,qualified(j,target,true),share,"INVITED");
        db.update("UPDATE player_team SET status='FORMING',capacity=? WHERE club_id=? AND order_id=?",size,club,id);
        return detail(club,id,leader);
    }
    Object respond(long club,long id,long player,long target,String action) {
        var j=serving(club,id);
        require(player!=j.leader?target==player && !action.equals("withdraw"):action.equals("withdraw") && target!=player,40302);
        String status=switch(action) {
            case "accept"->"ACCEPTED"; case "decline"->"DECLINED"; case "withdraw"->"CANCELLED"; default->throw fail(40000);
        };
        if(status.equals("ACCEPTED"))qualified(j,player,true);
        require(db.update("""
            UPDATE player_team_member SET status=? WHERE club_id=? AND order_id=? AND player_profile_id=?
            AND (status='INVITED' OR (?<>'ACCEPTED' AND status='ACCEPTED')) AND expires_at>UTC_TIMESTAMP(3)
            """,status,club,id,target,status)==1,40907);
        return Map.of("status",status);
    }
    Object start(long club,long id,long leader) {
        var j=serving(club,id);
        require(leader==j.leader,40302);
        qualified(j,leader,false);
        var t=team(club,id);
        require(t!=null && "FORMING".equals(t.get("status")),40907);
        var rows=db.list("""
            SELECT player_profile_id,share_bps,user_id FROM player_team_member WHERE club_id=? AND order_id=?
             AND status='ACCEPTED' AND expires_at>UTC_TIMESTAMP(3) ORDER BY player_profile_id FOR UPDATE
            """,club,id);
        require(rows.size()+1==num(t,"capacity"),40907);
        long mine=num(t,"pool_bps")-db.number("SELECT COALESCE(SUM(share_bps),0) FROM player_team_member WHERE club_id=? AND order_id=? AND status='REPLACED'",club,id);
        for(var m:rows) {
            long pid=num(m,"player_profile_id"),bps=num(m,"share_bps");
            long user=qualified(j,pid,true);
            mine-=bps;
            if(j.demo)demoLock(club,user);
            else db.update("INSERT INTO order_player(club_id,order_id,player_profile_id,share_bps,state) VALUES(?,?,?,?,'SERVING')",club,id,pid,bps);
        }
        require(mine>0,40907);
        if(!j.demo)db.update("UPDATE order_player SET share_bps=? WHERE club_id=? AND order_id=? AND player_profile_id=?",mine,club,id,leader);
        db.update("""
            UPDATE player_team_member SET status='SERVING',expires_at=NULL,share_bps=IF(player_profile_id=?, ?,share_bps)
            WHERE club_id=? AND order_id=? AND (player_profile_id=? OR status='ACCEPTED')
            """,leader,mine,club,id,leader);
        db.update("UPDATE player_team SET status='ACTIVE' WHERE club_id=? AND order_id=?",club,id);
        OrderRooms.sync(db,club,id,j.demo);
        return Map.of("status","ACTIVE","leaderBps",mine);
    }
    Object disband(long club,long id,long leader) {
        var j=serving(club,id);
        require(leader==j.leader && j.required==1,40302);
        require(db.update("UPDATE player_team SET status='ACTIVE',capacity=1 WHERE club_id=? AND order_id=? AND status='FORMING'",club,id)==1,40907);
        db.update("UPDATE player_team_member SET status='CANCELLED' WHERE club_id=? AND order_id=? AND status IN ('INVITED','ACCEPTED')",club,id);
        return Map.of("status","ACTIVE");
    }
    private void demoLock(long club,long user) {
        require(club==1 && db.update("""
            UPDATE usr_player_global_busy_state SET serving_club_id=?,active_serving_count=active_serving_count+1,version=version+1
            WHERE user_id=? AND (active_serving_count=0 OR serving_club_id=?)
            """,club,user,club)==1,40901);
    }
    private void demoUnlock(long club,long user) {
        require(club==1 && db.update("""
            UPDATE usr_player_global_busy_state SET serving_club_id=IF(active_serving_count=1,0,serving_club_id),
              active_serving_count=active_serving_count-1,version=version+1
            WHERE user_id=? AND serving_club_id=? AND active_serving_count>0
            """,user,club)==1,40901);
    }
    // DemoController owns its worker's busy count. Here only release accepted teammates.
    void releaseDemo(long club,long id) {
        var t=team(club,id);
        if(t==null)return;
        require(t.get("demo_id")!=null,40907);
        for(var m:db.list("SELECT user_id FROM player_team_member WHERE club_id=? AND order_id=? AND player_profile_id<>? AND status='SERVING' FOR UPDATE",
                club,id,t.get("leader_id")))demoUnlock(club,num(m,"user_id"));
        db.update("UPDATE player_team_member SET status=IF(status='SERVING','COMPLETED','CANCELLED') WHERE club_id=? AND order_id=? AND status IN ('SERVING','INVITED','ACCEPTED')",club,id);
        db.update("UPDATE player_team SET status='RELEASED' WHERE club_id=? AND order_id=?",club,id);
        db.update("UPDATE player_replacement SET status='STALE' WHERE club_id=? AND pending_order=?",club,id);
    }
    private int expire(long club,long id) {
        return db.update("""
            UPDATE player_team_member SET status='EXPIRED' WHERE club_id=? AND order_id=?
             AND status IN ('INVITED','ACCEPTED') AND expires_at<=UTC_TIMESTAMP(3)
            """,club,id);
    }
    @Transactional
    public int expireDue(long club) {
        int n=0;
        for(var row:db.list("""
            SELECT DISTINCT order_id FROM player_team_member WHERE club_id=?
              AND status IN ('INVITED','ACCEPTED') AND expires_at<=UTC_TIMESTAMP(3) LIMIT 100
            """,club)){
            long order=num(row,"order_id");
            job(club,order,true);
            n+=expire(club,order);
        }
        return n;
    }
    Object customerRequest(long club,long id,long user,String reason) {
        Job j=serving(club,id);
        require(j.buyer==user,40400);
        return request(j,user,"CUSTOMER",null,0,reason);
    }
    Object replace(long club,long id,long player,long user,boolean all,Long target,int retained,String reason) {
        var j=serving(club,id);
        ensure(j);
        require(!all || player==j.leader,40302);
        require(db.find("""
            SELECT 1 FROM player_team_member WHERE club_id=? AND order_id=? AND user_id=? AND player_profile_id=? AND status='SERVING'
            """,club,id,user,player)!=null,40302);
        if(!all) {
            require(target!=null && target!=player,40000);
            qualified(j,target,true);
        } else require(target==null,40000);
        return request(j,user,all?"REPLACE_ALL":"REPLACE_SELF",target,retained,reason);
    }
    private Object request(Job j,long user,String kind,Long target,int retained,String reason) {
        ensure(j);
        require(reason!=null && !reason.isBlank() && reason.length()<=500 && retained>=0 && retained<10000,40000);
        require("ACTIVE".equals(team(j.club,j.id).get("status")) || !"REPLACE_SELF".equals(kind),40907);
        long rid=id();
        db.update("""
            INSERT INTO player_replacement(club_id,request_id,order_id,requester_user_id,kind,target_id,retained_bps,reason)
            VALUES(?,?,?,?,?,?,?,?)
            """,j.club,rid,j.id,user,kind,target,retained,reason.strip());
        return Map.of("requestId",rid,"status","PENDING");
    }
    Object review(long club,long requestId,long reviewer,boolean approve,String reason) {
        var ref=db.one("SELECT order_id FROM player_replacement WHERE club_id=? AND request_id=?",club,requestId);
        long id=num(ref,"order_id");
        Job j=job(club,id,true);
        var r=db.one("SELECT * FROM player_replacement WHERE club_id=? AND request_id=? FOR UPDATE",club,requestId);
        require("PENDING".equals(r.get("status")),40907);
        require(num(r,"requester_user_id")!=reviewer && j.buyer!=reviewer,40302);
        require(reason!=null && !reason.isBlank() && reason.length()<=500,40000);
        require(db.find("""
            SELECT 1 FROM player_team_member WHERE club_id=? AND order_id=? AND user_id=?
              AND status IN ('ACCEPTED','SERVING','COMPLETED','REPLACED')
            """,club,id,reviewer)==null,40302);
        if(r.get("target_id")!=null)require(num(profile(club,num(r,"target_id")),"user_id")!=reviewer,40302);
        String status=!"SERVING".equals(j.status)?"STALE":approve?"APPROVED":"REJECTED";
        if("APPROVED".equals(status)) {
            require(j.reserved==0 && num(team(club,id),"leader_id")==j.leader,40907);
            boolean single="REPLACE_SELF".equals(r.get("kind"));
            long incoming=single?num(r,"target_id"):0;
            long uid=single?qualified(j,incoming,true):0;
            require(uid!=reviewer,40302);
            var rows=db.list("""
                SELECT player_profile_id,user_id,share_bps FROM player_team_member
                WHERE club_id=? AND order_id=? AND status='SERVING' AND (?=0 OR user_id=?) FOR UPDATE
                """,club,id,single?1:0,r.get("requester_user_id"));
            require(!rows.isEmpty(),40907);
            for(var row:rows) {
                long player=num(row,"player_profile_id"),share=num(row,"share_bps");
                long keep=Math.multiplyExact(share,num(r,"retained_bps"))/10000;
                if(j.demo)demoUnlock(club,num(row,"user_id"));
                else require(db.update("UPDATE order_player SET state='REPLACED',share_bps=? WHERE club_id=? AND order_id=? AND player_profile_id=? AND state='SERVING'",
                    keep,club,id,player)==1,40907);
                db.update("UPDATE player_team_member SET status='REPLACED',share_bps=? WHERE club_id=? AND order_id=? AND player_profile_id=?",keep,club,id,player);
                if(single) {
                    insertMember(j,incoming,uid,share-keep,"SERVING");
                    if(j.demo)demoLock(club,uid);
                    else db.update("INSERT INTO order_player(club_id,order_id,player_profile_id,share_bps,state) VALUES(?,?,?,?,'SERVING')",club,id,incoming,share-keep);
                    if(player==j.leader) {
                        db.update("UPDATE player_team SET leader_id=? WHERE club_id=? AND order_id=?",incoming,club,id);
                        if(j.demo)db.update("UPDATE demo_order SET worker=? WHERE club_id=? AND order_id=?",uid,club,id);
                        else db.update("UPDATE trd_order SET primary_player_profile_id=? WHERE club_id=? AND order_id=?",incoming,club,id);
                    }
                }
            }
            if(!single) {
                db.update("UPDATE player_team_member SET status='CANCELLED' WHERE club_id=? AND order_id=? AND status IN ('INVITED','ACCEPTED')",club,id);
                db.update("UPDATE player_team SET leader_id=NULL,status='REASSIGN' WHERE club_id=? AND order_id=?",club,id);
                if(j.demo)db.update("UPDATE demo_order SET worker=NULL,status='WAIT_GRAB' WHERE club_id=? AND order_id=?",club,id);
                else db.update("UPDATE trd_order SET primary_player_profile_id=NULL,order_status='WAIT_GRAB' WHERE club_id=? AND order_id=?",club,id);
            }
            OrderRooms.sync(db,club,id,j.demo);
            if(j.demo)db.update("INSERT INTO demo_event(club_id,order_id,actor,event_type,detail) VALUES(?,?,?,'REPLACED',?)",club,id,reviewer,single?"接力已通过":"重新派单");
            else db.update("INSERT INTO order_progress(club_id,order_id,event_id,actor_id,event_type,detail) VALUES(?,?,?,?,'REPLACED',?)",
                club,id,Db.id(),reviewer,single?"接力已通过":"重新派单");
        }
        db.update("UPDATE player_replacement SET reviewer_user_id=?,review_reason=?,status=?,reviewed_at=UTC_TIMESTAMP(3) WHERE club_id=? AND request_id=?",
            reviewer,reason,status,club,requestId);
        return Map.of("requestId",requestId,"orderId",id,"status",status);
    }
}
