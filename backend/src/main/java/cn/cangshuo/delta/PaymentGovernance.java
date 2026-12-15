package cn.cangshuo.delta;

import com.nimbusds.jwt.JWTClaimsSet;
import java.util.*;
import org.springframework.stereotype.Service;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.*;
import static cn.cangshuo.delta.PlatformGovernance.*;

// Local platform decisions only. The signed grant supplies the draft, never the
// tenant, a URL parameter or an unsigned operator-supplied authorization status.
@Service @GovernanceLab
class PaymentGovernance {
    private final Db db;
    private final SharingAuthorization health;
    private final boolean simulated;
    PaymentGovernance(Db db,SharingAuthorization health,Optional<WeChatIsv> provider) {
        this.db=db;this.health=health;
        this.simulated=provider.orElse(null) instanceof LocalIsv;
    }

    record Terms(String receiver,String app,String credential,String evidence) {
        static Terms from(JWTClaimsSet c) {
            require("WECHAT_ISV_PS".equals(c.getClaim("channel")),40000);
            return new Terms(field(c,"receiver","[1-9][0-9]{7,11}"),
                field(c,"app","wx[0-9a-f]{16}"),field(c,"credential","kms://wechat/[a-z0-9_-]{3,64}"),
                field(c,"evidence","(?!0{64})[0-9a-f]{64}"));
        }
        static Terms from(Map<String,Object> row) {
            return new Terms((String)row.get("receiver_ref"),(String)row.get("app_ref"),
                (String)row.get("credential_ref"),(String)row.get("evidence_ref"));
        }
        String binding(long club,long version,String subject) {
            return sha("WECHAT_ISV_PS:"+club+":"+version+":"+subject+":"+sha(receiver)+":"
                +sha(app)+":"+sha(credential)+":"+sha(evidence));
        }
    }

    private Map<String,Object> version(Permit p) {
        return db.one("""
            SELECT * FROM pay_config_version WHERE club_id=? AND config_version=? AND channel='WECHAT_ISV_PS'
            FOR UPDATE
            """,p.club(),p.target());
    }
    void checkReplay(Permit p) {require(p.terms().equals(Terms.from(version(p))),40900);}

    Plan prepare(Actor actor,Permit p) {
        long club=p.club(),version=p.target();
        require(db.isolated(true) && club>0,40302);
        // A platform employee may have become a buyer of this club since the draft.
        require(db.find("""
            SELECT 1 FROM club_member_binding b JOIN usr_account u USING(user_id) WHERE b.club_id=?
              AND (b.user_id=? OR u.id_card_hash=?) FOR SHARE
            """,club,actor.id(),actor.person())==null,40302);
        var scope=health.scope(club);
        if("PS_CHECK".equals(p.op())) {
            String digest=sha("PS_CHECK:"+club+":"+p.target()+":"+scope.version()+":"+scope.subject());
            return new Plan(digest,club,health.status(club),()->{},ignored->health.inspect(club));
        }
        // A signed transport has one pinned profile. Rotation would strand the new route
        // and invalidate the original merchant's statement coverage. Don't even stage it.
        require(simulated && db.find("SELECT 1 FROM wx_app_attempt WHERE club_id=? LIMIT 1 FOR SHARE",club)==null
            && db.find("SELECT 1 FROM wx_day_bill WHERE club_id=? LIMIT 1 FOR SHARE",club)==null,40907);
        require(!scope.closing() && scope.rate()>=0 && (scope.version()==0 || scope.enabled()),40907);
        long current=db.number("SELECT COALESCE(MAX(config_version),0) FROM pay_config_version WHERE club_id=?",club);
        boolean submit="PAY_DRAFT".equals(p.op());
        require(version==(submit?current+1:current) && version>scope.version(),40907);
        Terms terms;
        if(submit)terms=p.terms();
        else {
            var row=version(p);
            require("DRAFT".equals(row.get("state")) && row.get("reviewer_id")==null,40907);
            terms=Terms.from(row);
            require(db.find("""
                SELECT 1 FROM gov_decision d JOIN gov_grant g USING(token_digest)
                WHERE d.club_id=? AND d.target_id=? AND d.actor=? AND d.operation='PAY_DRAFT'
                  AND g.revoked_at IS NULL AND g.actor=d.actor AND g.club_id=d.club_id
                  AND g.operation=d.operation AND g.target_id=d.target_id FOR SHARE
                """,club,version,row.get("operator_id"))!=null,40302);
        }
        // One receiver = one indivisible day statement. Do not attach a second
        // club or version to a receiver used by an earlier contract.
        require(db.find("""
            SELECT 1 FROM pay_config_version WHERE receiver_ref=? AND is_verified=1 LIMIT 1 FOR SHARE
            """,terms.receiver())==null,40907);
        String binding=terms.binding(club,version,scope.subject());
        String snapshot=sha("CONFIG:"+binding+":"+scope.version()+":"+scope.rate()+":"+scope.enabled());
        var details=Map.of("channel","WECHAT_ISV_PS","previousVersion",scope.version(),"version",version,
            "receiver",terms.receiver(),"app",terms.app(),"credentialFingerprint",sha(terms.credential()),
            "evidence",terms.evidence(),"requiredBps",scope.rate(),"binding",binding);
        return new Plan(snapshot,club,details,()->{},decision->{
            if(submit) {
                db.update("""
                    INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,
                      credential_ref,evidence_ref,operator_id) VALUES(?,'WECHAT_ISV_PS',?,?,?,?,?,?)
                    """,club,version,terms.receiver(),terms.app(),terms.credential(),terms.evidence(),actor.id());
            } else activate(scope,version,terms,actor.id(),decision,binding,null);
        });
    }
    boolean webSandbox() {return simulated && db.isolated(true);}

    // Same immutable receiver history and signed observation as the native lab route.
    // Separate Web evidence is recorded only after the sandbox grant verifies. There
    // is no adapter, fallback or switch to activate a production payment profile.
    void activateSandbox(long club,long version,Terms terms,String snapshot,long reviewer,long decision,
                         java.util.function.LongConsumer authorize) {
        require(webSandbox() && authorize!=null,40203);
        var scope=health.scope(club);
        String binding=terms.binding(club,version,scope.subject());
        require(snapshot.equals(sha("CONFIG:"+binding+":"+scope.version()+":"+scope.rate()+":"+scope.enabled())),40907);
        require(!scope.closing() && scope.rate()>=0 && (scope.version()==0 || scope.enabled()),40907);
        require(db.find("SELECT 1 FROM wx_app_attempt WHERE club_id=? LIMIT 1 FOR SHARE",club)==null
            && db.find("SELECT 1 FROM wx_day_bill WHERE club_id=? LIMIT 1 FOR SHARE",club)==null,40907);
        require(db.find("""
            SELECT 1 FROM pay_config_version WHERE club_id=? AND config_version=? AND channel='WECHAT_ISV_PS'
              AND state='DRAFT' AND reviewer_id IS NULL AND is_verified=0 AND receiver_ref=? AND app_ref=?
              AND credential_ref=? AND evidence_ref=? FOR UPDATE
            """,club,version,terms.receiver(),terms.app(),terms.credential(),terms.evidence())!=null,40907);
        activate(scope,version,terms,reviewer,decision,binding,authorize);
    }

    private void activate(SharingAuthorization.Scope scope,long version,Terms terms,long reviewer,long decision,
                          String binding,java.util.function.LongConsumer webAuthority) {
        long club=scope.club();
        var report=health.report(scope,version,binding,0,null);
        require(db.find("SELECT 1 FROM trd_order WHERE club_id=? AND order_status='WAIT_PAY' LIMIT 1 FOR SHARE",club)==null
            && db.find("SELECT 1 FROM payment_attempt WHERE club_id=? AND state='PENDING_CONFIRM' LIMIT 1 FOR SHARE",club)==null
            && db.find("""
                SELECT 1 FROM fin_action WHERE club_id=? AND kind='PAY'
                  AND state NOT IN ('FAILED','CLOSED','SUCCESS') LIMIT 1 FOR SHARE
                """,club)==null,40907);
        require(report.good(),40203);
        if(webAuthority!=null)webAuthority.accept(report.serial());
        db.update("INSERT INTO ps_activation(receiver_ref,club_id,config_version,decision_id,pcf_web) VALUES(?,?,?,?,?)",
            terms.receiver(),club,version,decision,webAuthority==null?0:1);
        if(scope.version()!=0) require(db.update("""
            UPDATE pay_config_version SET state='RETIRED'
            WHERE club_id=? AND config_version=? AND state='ACTIVE' AND is_verified=1
            """,club,scope.version())==1,40907);
        require(db.update("""
            UPDATE pay_config_version SET state='ACTIVE',is_verified=1,reviewer_id=?
            WHERE club_id=? AND config_version=? AND state='DRAFT' AND operator_id<>?
            """,reviewer,club,version,reviewer)==1,40907);
        // Never transfer payout authorization or the old bank label to a new receiver.
        db.update("""
            INSERT INTO club_payment_sub_merchant(club_id,sub_mchid,settlement_account_name,applyment_status)
            VALUES(?,?,?,'ACTIVE') AS incoming ON DUPLICATE KEY UPDATE sub_mchid=incoming.sub_mchid,
              settlement_account_name=incoming.settlement_account_name,sub_appid='',settlement_bank_masked='',
              auto_payout_enabled=0,applyment_status='ACTIVE'
            """,club,terms.receiver(),scope.company());
        health.record(club,report);
        require(db.find("""
            SELECT 1 FROM club_payment_sub_merchant WHERE club_id=? AND ps_circuit_broken=0
                AND ps_valid_until>UTC_TIMESTAMP(3) FOR UPDATE
            """,club)!=null,40203);
        db.update("UPDATE club_tenant SET wechat_pay_enabled=1 WHERE club_id=?",club);
    }
}
