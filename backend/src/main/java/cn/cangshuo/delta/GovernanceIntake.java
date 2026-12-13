package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.ACCOUNT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.*;

@RestController @GovernanceLab
@RequestMapping("/api/v1/account")
class GovernanceIntake {
    private final Db db;
    private final Session session;
    private final Gateway gateway;
    private final AccountSecrets secrets;
    private final GovernanceKeys keys;
    private final IdentityProvider identity;
    private final ContractProvider signatures;
    private final MerchantIntakeExpiry expiry;
    GovernanceIntake(Db db,Session session,Gateway gateway,AccountSecrets secrets,GovernanceKeys keys,
                     IdentityProvider identity,ContractProvider signatures,MerchantIntakeExpiry expiry) {
        this.db=db; this.session=session; this.gateway=gateway; this.secrets=secrets; this.keys=keys;
        this.identity=identity; this.signatures=signatures; this.expiry=expiry;
    }
    record Signed(@NotBlank @Size(max=4096) String proof) {}
    record Progress(String state,String purpose,String intent,String document) {
        Progress(String state){this(state,null,null,null);}
    }
    private static final String AGE="/verification",SHOP="/merchant-intake/{id}/verification";
    @GetMapping({AGE,SHOP}) @Access(ACCOUNT)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> status(@PathVariable(required=false) Long id,HttpServletRequest request) {
        return ok(progress(actor(request,id),id));
    }

    private Map<String,Object> actor(HttpServletRequest req,Long id) {
        keys.direct(req);
        require(id==null || id>0,40000);
        var account=db.one("""
            SELECT user_id,age_status,id_card_hash,created_at FROM usr_account
            WHERE user_id=? AND account_status='ACTIVE' FOR UPDATE
            """,session.user());
        gateway.recheckWrite(session.user());
        require(db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=?",session.user())==null,40907);
        return account;
    }
    private Progress progress(Map<String,Object> u,Long id) {
        long user=num(u,"user_id");
        String age=u.get("age_status").toString();
        String stage="AGE",doc="",context=""+u.get("created_at");
        if(id==null) {
            if(!age.equals("UNKNOWN"))return new Progress(age);
        } else {
            var row=db.one("""
                SELECT state,LOWER(HEX(request_mac)) draft,declared_delegate,
                       LOWER(HEX(service_sha256)) service,LOWER(HEX(mandate_sha256)) mandate,
                       expires_at>UTC_TIMESTAMP(3) live FROM usr_merchant_intake
                WHERE user_id=? AND application_id=? FOR UPDATE
                """,user,id);
            String state=row.get("state").toString();
            if(!"PENDING_IDENTITY".equals(state))return new Progress(state);
            if(!flag(row,"live"))return new Progress("EXPIRED");
            require(expiry.accepting() && !gateway.maintenance(),50300);
            require("ADULT_VERIFIED".equals(age),40318);
            var proofs=db.list("""
                SELECT stage,LOWER(HEX(token_digest)) token FROM gov_proof
                WHERE user_id=? AND application_id=? ORDER BY stage
                """,user,id);
            Set<String> done=new HashSet<>();
            context=id+":"+row.get("draft")+":"+row.get("service")+":"+row.get("mandate");
            for(var proof:proofs) {
                done.add(proof.get("stage").toString());
                context+=":"+proof.get("token");
            }
            if(!done.contains("LICENSE"))stage="LICENSE";
            else if(flag(row,"declared_delegate") && !done.contains("MANDATE"))stage="MANDATE";
            else if(!done.contains("SERVICE"))stage="SERVICE";
            else return new Progress(db.find("SELECT 1 FROM gov_decision WHERE target_id=? AND operation='REVIEW'",id)==null
                ?"PENDING_REVIEW":"PENDING_FINAL");
            if(!"LICENSE".equals(stage)) {
                String kind=stage.toLowerCase(Locale.ROOT);
                doc=row.get(kind).toString();
                require(document(kind).equals(doc),40907);
            }
        }
        String intent=HexFormat.of().formatHex(secrets.mac("lab-ceremony:"+stage,
            user+":"+age+":"+u.get("id_card_hash")+":"+context));
        return new Progress(switch(stage) {
            case "MANDATE" -> "PENDING_MANDATE";
            case "SERVICE" -> "PENDING_SERVICE";
            default -> "PENDING_IDENTITY";
        },stage,intent,doc);
    }
    static String document(String name) {
        try {return LicenseDisclosure.document(name).get("sha256");}
        catch(IOException absent){throw fail(50300);}
    }

    @PostMapping({AGE,SHOP}) @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> accept(@PathVariable(required=false) Long id,@Valid @RequestBody Signed body,HttpServletRequest request) {
        var u=actor(request,id);
        long user=session.user(),target=id==null?0:id;
        String idem=sha(session.key()),token=sha(body.proof());
        var prev=db.find("""
            SELECT entity_id,LOWER(HEX(token_digest)) token FROM gov_proof WHERE user_id=? AND key_digest=UNHEX(?)
            """,user,idem);
        if(prev!=null) {
            require(num(prev,"entity_id")==target && token.equals(prev.get("token")),40900);
            return ok(progress(u,id));
        }
        var status=progress(u,id);
        String stage=status.purpose();
        require(stage!=null && !gateway.maintenance(),40907);
        var expected=new Intent(user,stage,status.intent(),status.document());
        boolean identify="AGE".equals(stage) || "LICENSE".equals(stage);
        var p=identify?identity.verifyIdentity(body.proof(),expected):signatures.verifySignatures(body.proof(),expected);
        String existing=u.get("id_card_hash").toString();
        require(existing.isEmpty() || existing.equals(p.person()),40302);
        boolean delegate=id!=null && flag(db.one("""
            SELECT declared_delegate FROM usr_merchant_intake WHERE application_id=? AND user_id=?
            """,id,user),"declared_delegate");
        require(delegate!=p.person().equals(p.principal()),40302);
        if(!identify)require(db.find("""
            SELECT 1 FROM gov_proof WHERE application_id=? AND user_id=? AND stage='LICENSE'
                AND person_digest=UNHEX(?) AND principal_digest=UNHEX(?)
            """,id,user,p.person(),p.principal())!=null,40302);
        if(identify) {
            // Never move a known minor to verified or let a fresh alias defeat an existing age/risk decision.
            require(db.find("SELECT 1 FROM usr_account WHERE id_card_hash=? AND user_id<>? FOR SHARE",p.person(),user)==null,40302);
            String age=id==null && "MINOR".equals(p.result())?"MINOR":"ADULT_VERIFIED";
            db.update("UPDATE usr_account SET age_status=?,id_card_hash=? WHERE user_id=?",age,p.person(),user);
            u.put("age_status",age); u.put("id_card_hash",p.person());
        }
        require(p.expires().isAfter(Instant.now()),40100);
        db.update("""
            INSERT INTO gov_proof(user_id,application_id,entity_id,stage,result,key_digest,intent_digest,
                person_digest,principal_digest,evidence_digest,token_digest,nonce_digest)
            VALUES (?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?))
            """,user,id,target,stage,p.result(),idem,status.intent(),p.person(),p.principal(),p.evidence(),token,p.nonce());
        return ok(progress(u,id));
    }
}
