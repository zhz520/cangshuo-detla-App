package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

/** One immutable applicant request at a time. Clearance is neither a terminal decision nor an erasure. */
@RestController
@RequestMapping("/platform-api/v1/ops/publishing")
class WebClosures {
    private final Db db;
    private final PlatformSession web;
    private final AccountClosureRules rules;
    WebClosures(Db db,PlatformSession web,AccountClosureRules rules) {
        this.db=db;this.web=web;this.rules=rules;
    }

    enum Action { APPROVE, REJECT, EXECUTE }
    record Review(@NotNull @Positive Long requestId,@NotNull Action action,
                  @NotNull @Pattern(regexp="[a-f0-9]{64}") String snapshot,
                  @Size(max=19) String confirmRequest,String currentPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    private record Check(long user,boolean mature,boolean cleared,List<String> holds,String digest) {}
    private Check inspect(long request,boolean write) {
        long user=num(db.one("SELECT user_id FROM usr_delete_request WHERE request_id=?",request),"user_id");
        // Only legacy identities belong to the App namespace. An unrelated independent
        // platform actor number is not proof of a natural person's identity, either way.
        if(web.hasGovernanceIdentity())require(user!=web.actor() && db.find("""
            SELECT 1 FROM usr_account WHERE user_id=? AND UNHEX(id_card_hash)=UNHEX(?) FOR SHARE
            """,user,web.person())==null,40302);
        var account=db.one("SELECT account_status,updated_at FROM usr_account WHERE user_id=?"+
            (write?" FOR UPDATE":" FOR SHARE"),user);
        var row=db.one("""
            SELECT review_after<=UTC_TIMESTAMP(3) mature,requested_at,state
            FROM usr_delete_request WHERE request_id=? AND user_id=?
            """+(write?" FOR UPDATE":" FOR SHARE"),request,user);
        require("PENDING".equals(row.get("state")),40907);
        var consent=db.find("SELECT HEX(policy_digest) digest FROM usr_delete_consent WHERE request_id=? AND user_id=? FOR SHARE",
            request,user);
        var clearance=db.find("SELECT actor,actor_revision FROM plat_web_closure_clearance WHERE request_id=? FOR SHARE",request);
        var holds=new TreeSet<>(rules.review(user,request));
        if(!"ACTIVE".equals(account.get("account_status")))holds.add("inactive");
        // No use of a lab claim/custody grant or media deletion in the browser path.
        if(db.find("SELECT 1 FROM media_file WHERE owner_user_id=? LIMIT 1 FOR SHARE",user)!=null)holds.add("retainedMedia");
        if(db.find("SELECT 1 FROM club_staff WHERE user_id=? LIMIT 1 FOR SHARE",user)!=null
            || db.find("SELECT 1 FROM club_player_profile WHERE user_id=? LIMIT 1 FOR SHARE",user)!=null)
            holds.add("identityArchive");
        if(clearance!=null && (num(clearance,"actor")!=web.actor() || num(clearance,"actor_revision")!=web.revision()))
            holds.add("approvalChanged");
        boolean mature=flag(row,"mature");
        String digest=sha(web.encode(Arrays.asList("closure-review-v1",web.tokenDigest(),web.actor(),web.revision(),
            request,user,account,row,consent,clearance,holds)));
        return new Check(user,mature,clearance!=null,List.copyOf(holds),digest);
    }

    @GetMapping("/closures") @PlatformAccess("A11.read")
    Api<?> list(@RequestParam(defaultValue="0") long after) {
        require(after>=0,40000);
        return web.read("ops.A11.closures",()->db.list("""
            SELECT CAST(r.request_id AS CHAR) requestId,
                DATE_FORMAT(r.requested_at,'%Y-%m-%dT%H:%i:%sZ') requestedAt,
                DATE_FORMAT(r.review_after,'%Y-%m-%dT%H:%i:%sZ') reviewAfter,
                IF(w.request_id IS NULL,'PENDING','CLEARED') state
            FROM usr_delete_request r LEFT JOIN plat_web_closure_clearance w USING(request_id)
            WHERE r.state='PENDING' AND r.request_id>? ORDER BY r.request_id LIMIT 50
            """,after));
    }
    @GetMapping("/precheck") @PlatformAccess("A11.read")
    Api<?> precheck(@RequestParam long requestId) {
        require(requestId>0,40000);
        return web.read("ops.A11.check."+requestId,()->{
            var c=inspect(requestId,false);
            return Map.of("requestId",Long.toString(requestId),"snapshot",c.digest(),"mature",c.mature(),
                "cleared",c.cleared(),"blockers",c.holds());
        });
    }

    @PostMapping("/closures") @PlatformAccess("A11.write")
    Api<?> decide(@Valid @RequestBody Review review) {
        long id=review.requestId();
        boolean execute=review.action()==Action.EXECUTE;
        require(execute?Long.toString(id).equals(review.confirmRequest()):review.confirmRequest()==null,40000);
        return web.confirmedWrite("ops.A11."+review.action()+"."+id,
            List.of(id,review.action(),review.snapshot()),review.currentPassword(),web::requireSuperAdmin,()->{
                require(!web.hasGovernanceIdentity(),40302);
                var c=inspect(id,true);
                require(c.mature() && c.digest().equals(review.snapshot()),40907);
                if(review.action()!=Action.REJECT)require(c.holds().isEmpty(),40906);
                if(review.action()==Action.APPROVE) {
                    require(!c.cleared() && db.update("""
                        INSERT INTO plat_web_closure_clearance(request_id,user_id,actor,actor_revision,consent_digest)
                        SELECT request_id,user_id,?,?,policy_digest FROM usr_delete_consent WHERE request_id=? AND user_id=?
                        """,web.actor(),web.revision(),id,c.user())==1,40907);
                    return Map.of("state","CLEARED","requestId",Long.toString(id));
                }
                require(!execute || c.cleared(),40907);
                String status=execute?"APPROVED":"REJECTED";
                db.update("""
                    INSERT INTO plat_closure_decision(request_id,web_actor,web_revision,key_digest,outcome,decided_at)
                    VALUES(?,?,?,UNHEX(?),?,UTC_TIMESTAMP(3))
                    """,id,web.actor(),web.revision(),sha(web.key()),status);
                require(db.update("""
                    UPDATE usr_delete_request SET state=?,closed_at=(SELECT decided_at FROM plat_closure_decision WHERE request_id=?)
                    WHERE request_id=? AND user_id=? AND state='PENDING' AND review_after<=UTC_TIMESTAMP(3)
                    """,status,id,id,c.user())==1,40907);
                if(execute) {
                    // A V047-only database has neither history nor tables for V048. Missing
                    // tables on an upgraded schema must never be mistaken for that baseline.
                    long applied=db.number("""
                        SELECT COUNT(*) FROM flyway_schema_history
                        WHERE type='SQL' AND success=1 AND version IN ('048','48')
                        """);
                    long oauth=db.number("""
                        SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()
                          AND table_type='BASE TABLE'
                          AND table_name IN ('auth_oauth_binding','auth_oauth_flow','auth_oauth_retired')
                        """);
                    require(applied==0 && oauth==0 || applied==1 && oauth==3,40906);
                    var bindings=oauth==0?List.<Map<String,Object>>of():db.list("""
                        SELECT provider,subject_mac FROM auth_oauth_binding WHERE user_id=? FOR UPDATE
                        """,c.user());
                    TerminalAccount.close(db,c.user(),id);
                    var result=TerminalAccount.scrub(db,c.user(),id);
                    require(result.media()==0,40906);
                    if(oauth!=0) {
                        require(db.find("SELECT 1 FROM auth_oauth_binding WHERE user_id=? LIMIT 1 FOR SHARE",c.user())==null,40906);
                        for(var identity:bindings) {
                            require(db.find("""
                                SELECT 1 FROM auth_oauth_flow WHERE provider=? AND subject_mac=? LIMIT 1 FOR SHARE
                                """,identity.get("provider"),identity.get("subject_mac"))==null,40906);
                            require(db.find("""
                                SELECT 1 FROM auth_oauth_retired WHERE deny_mac=UNHEX(SHA2(CONCAT('oauth-retired:',HEX(?)),256)) FOR SHARE
                                """,identity.get("subject_mac"))!=null,40906);
                        }
                    }
                    db.update("""
                        INSERT INTO plat_web_erasure_result(request_id,actor,scrubbed_messages) VALUES(?,?,?)
                        """,id,web.actor(),result.messages());
                }
                return Map.of("state",execute?"ERASED":"REJECTED","requestId",Long.toString(id));
            });
    }
}
