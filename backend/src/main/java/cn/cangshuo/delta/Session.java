package cn.cangshuo.delta;

import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;
import static cn.cangshuo.delta.Api.*;

@Component
@RequestScope
class Session {
    private Access scope;
    Access access(){return scope;}
    void access(Access scope){this.scope=scope;}
    private long uid,club,staff,player;
    private String key, client, operation;
    private AndroidReleaseGate.Decision androidRelease=new AndroidReleaseGate.Decision(null,false,false,null);
    void androidRelease(AndroidReleaseGate.Decision state){androidRelease=state;}
    AndroidReleaseGate.Decision androidRelease(){return androidRelease;}
    private Set<String> grants=Set.of();
    long user() { require(uid>0,40100); return uid; }
    long viewer() { return uid; }
    long club() { require(club>0,40301); return club; }
    long staff() { require(staff>0,40302); return staff; }
    long player() { require(player>0,40302); return player; }
    String client() { return client; }
    String key() { require(key!=null,40002); return key; }
    String operation() { return operation; }
    Set<String> permissions() { return grants; }
    void init(long uid,String client,String operation) { this.uid=uid; this.client=client; this.operation=operation; }
    void bind(long club) { this.club=club; }
    void merchant(long staff, Set<String> permissions) { this.staff=staff; grants=permissions; }
    void booster(long player) { this.player=player; }
    void writeKey(String value) { require(value!=null && value.matches("[A-Za-z0-9_.:-]{1,128}"),40002); key=value; }
}
