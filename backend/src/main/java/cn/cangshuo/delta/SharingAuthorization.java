package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.PaymentGovernance.Terms;

/** Read the independent local channel's signed observation log. No network
 * inside a transaction, no signing key here, no operator override or live IO. */
@Service @GovernanceLab
class SharingAuthorization {
    private final Db db;
    private final GovernanceKeys keys;
    SharingAuthorization(Db db,GovernanceKeys keys) {this.db=db;this.keys=keys;}

    record Scope(long club,long owner,String company,String subject,long version,long rate,boolean enabled,boolean closing) {}
    record Result(long serial,LocalDateTime observed,LocalDateTime expires,long ceiling,String reason) {
        boolean good(){return "HEALTHY".equals(reason);}
        Result failed(String reason){return new Result(serial,observed,expires,0,reason);}
    }

    Scope scope(long club) {
        require(db.isolated(true),50300);
        var t=db.one("""
            SELECT t.owner_user_id,t.wechat_pay_enabled,t.company_name,t.unified_credit_code,
              COALESCE(v.config_version,0) version,EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=t.club_id) closing,
              COALESCE(t.custom_fee_rate_bps,IF(d.config_value REGEXP '^[0-9]{1,5}$',CAST(d.config_value AS SIGNED),-1)) rate
            FROM club_tenant t LEFT JOIN plat_system_config d ON d.config_key='default_fee_bps'
            LEFT JOIN pay_config_version v ON v.club_id=t.club_id AND v.state='ACTIVE' AND v.is_verified=1
            WHERE t.club_id=? AND t.is_official_demo=0 AND t.club_status='ACTIVE' FOR UPDATE
            """,club);
        String name=(String)t.get("company_name");
        String subject=sha(num(t,"owner_user_id")+":"+sha(name)+":"+sha((String)t.get("unified_credit_code")));
        long rate=num(t,"rate");
        return new Scope(club,num(t,"owner_user_id"),name,subject,num(t,"version"),
            rate<=10000?rate:-1,flag(t,"wechat_pay_enabled"),flag(t,"closing"));
    }

    static String message(String binding,long serial,long observed,long expires,long authorized,long ceiling) {
        return "DELTA_LAB_PS_V1:"+binding+":"+serial+":"+observed+":"+expires+":"+authorized+":"+ceiling;
    }

    Result report(Scope scope,long version,String binding,long lastSerial,LocalDateTime lastObserved) {
        var row=db.find("""
            SELECT * FROM lab_ps_observation WHERE club_id=? AND config_version=?
            ORDER BY serial_no DESC LIMIT 1 FOR SHARE
            """,scope.club(),version);
        var previous=new Result(lastSerial,lastObserved,null,0,"NO_PROOF");
        if(row==null)return previous;
        long serial=num(row,"serial_no"),at=num(row,"observed_s"),until=num(row,"valid_until_s"),
            enabled=num(row,"authorized"),limit=num(row,"ceiling_bps");
        if(!keys.signedObservation(message(binding,serial,at,until,enabled,limit),(byte[])row.get("proof")))
            return previous.failed("INVALID_PROOF");
        long now=db.jdbcTime().toEpochSecond(ZoneOffset.UTC);
        if(serial<lastSerial || at<1 || at>now || lastObserved!=null && at<lastObserved.toEpochSecond(ZoneOffset.UTC))
            return new Result(Math.max(serial,lastSerial),lastObserved,null,0,"STALE_PROOF");
        var seen=LocalDateTime.ofEpochSecond(at,0,ZoneOffset.UTC);
        var r=new Result(serial,seen,seen.plusMinutes(15),limit,"HEALTHY");
        if(until<=now || at<=now-900)return r.failed("EXPIRED");
        if(enabled!=1)return r.failed("DISABLED");
        if(limit<1 || limit>10000 || scope.rate()<0)return r.failed("INVALID_RATE");
        if(limit<scope.rate())return r.failed("BELOW_FEE");
        return new Result(serial,seen,LocalDateTime.ofEpochSecond(Math.min(until,at+900),0,ZoneOffset.UTC),limit,"HEALTHY");
    }

    void record(long club,Result result) {
        db.update("""
            UPDATE club_payment_sub_merchant SET profit_sharing_authorized=?,max_profit_sharing_bps=?,
              ps_circuit_broken=?,last_ps_check_at=UTC_TIMESTAMP(3),ps_serial=?,ps_observed_at=?,
              ps_valid_until=?,ps_reason=? WHERE club_id=? AND channel='WECHAT_ISV_PS'
            """,result.good(),result.ceiling(),!result.good(),result.serial(),result.observed(),
            result.expires(),result.reason(),club);
    }

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public void inspect(long club) {
        var scope=scope(club);
        // Aging is not conditional on a healthy authorization, or even on
        // accepting new sales. Cover orders whose split task hasn't been created.
        db.update("""
            INSERT INTO ps_risk_alert(club_id,category,target_id,episode,owner_user_id,reason)
            SELECT o.club_id,'AGING_HOLD',o.order_id,0,?,'UNRESOLVED_25D'
            FROM trd_order o LEFT JOIN trd_wechat_profit_sharing s USING(club_id,order_id)
            WHERE o.club_id=? AND o.paid_attempt_no IS NOT NULL AND o.order_status<>'REFUNDED'
              AND o.settled_status<>'SETTLED' AND (o.paid_at<=UTC_TIMESTAMP(3)-INTERVAL 25 DAY+INTERVAL 15 MINUTE
              OR s.freeze_expire_at<=UTC_TIMESTAMP(3)+INTERVAL 5 DAY+INTERVAL 15 MINUTE)
              AND NOT EXISTS(SELECT 1 FROM ps_risk_alert a WHERE a.club_id=o.club_id
                  AND a.category='AGING_HOLD' AND a.target_id=o.order_id)
            """,scope.owner(),club);
        var row=db.find("""
            SELECT m.*,v.receiver_ref,v.credential_ref,v.evidence_ref,v.app_ref,
                TIMESTAMPDIFF(SECOND,'1970-01-01',m.ps_observed_at) previous_s
            FROM club_payment_sub_merchant m LEFT JOIN pay_config_version v ON v.club_id=m.club_id
              AND v.channel=m.channel AND v.state='ACTIVE' AND v.is_verified=1
            WHERE m.club_id=? FOR UPDATE
            """,club);
        if(row==null && !scope.enabled())return;
        long serial=row==null?0:num(row,"ps_serial");
        var previous=row==null || row.get("previous_s")==null?null:
            LocalDateTime.ofEpochSecond(num(row,"previous_s"),0,ZoneOffset.UTC);
        Result result;
        if(row==null || scope.version()==0 || !row.get("sub_mchid").equals(row.get("receiver_ref"))
            || !"ACTIVE".equals(row.get("applyment_status")))
            result=new Result(serial,previous,null,0,"NO_ACTIVE_CONFIGURATION");
        else {
            var binding=Terms.from(row).binding(club,scope.version(),scope.subject());
            result=report(scope,scope.version(),binding,serial,previous);
            if(result.good() && flag(row,"ps_circuit_broken") && result.serial()<=serial)
                result=result.failed("NEED_NEW_PROOF");
        }
        if(row!=null)record(club,result);
        if(!result.good() && (row==null || !flag(row,"ps_circuit_broken") || "INITIAL".equals(row.get("ps_reason")))) {
            long target=scope.version();
            if(row==null && db.find("""
                SELECT 1 FROM ps_risk_alert WHERE club_id=? AND category='AUTHORIZATION' AND target_id=? LIMIT 1
                """,club,target)!=null)return;
            db.update("""
                INSERT INTO ps_risk_alert(club_id,category,target_id,episode,owner_user_id,reason)
                VALUES(?,'AUTHORIZATION',?,?,?,?)
                """,club,target,id(),scope.owner(),result.reason());
        }
    }

    Map<String,Object> status(long club) {
        require(db.isolated(true),50300);
        var signal=db.one("""
            SELECT CASE WHEN t.wechat_pay_enabled<>1 THEN 'OFF'
                 WHEN v.club_id IS NULL OR m.applyment_status<>'ACTIVE' THEN 'NO_ACTIVE_CONFIGURATION'
                 WHEN m.ps_circuit_broken=1 THEN m.ps_reason
                 WHEN m.profit_sharing_authorized<>1 THEN 'DISABLED'
                 WHEN EXISTS(SELECT 1 FROM lab_ps_observation r WHERE r.club_id=t.club_id
                    AND r.config_version=v.config_version AND r.serial_no>m.ps_serial) THEN 'CHECK_PENDING'
                 WHEN m.ps_valid_until IS NULL AND (m.ps_serial<>0 OR EXISTS(
                    SELECT 1 FROM ps_activation a WHERE a.club_id=t.club_id)) THEN 'NO_PROOF'
                 WHEN m.last_ps_check_at IS NULL OR m.last_ps_check_at<=UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE
                   OR m.last_ps_check_at>UTC_TIMESTAMP(3) OR m.ps_valid_until<=UTC_TIMESTAMP(3) THEN 'EXPIRED'
                 WHEN m.max_profit_sharing_bps<1 OR m.max_profit_sharing_bps<
                    COALESCE(t.custom_fee_rate_bps,IF(d.config_value REGEXP '^[0-9]{1,5}$',CAST(d.config_value AS UNSIGNED),10001))
                    THEN 'BELOW_FEE'
                 WHEN EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=t.club_id) THEN 'SETTLING'
                 ELSE 'HEALTHY' END reason,
              IF(m.sub_mchid IS NULL,'',CONCAT('****',RIGHT(m.sub_mchid,4))) maskedReceiver,
              m.max_profit_sharing_bps maxSharingBps,m.last_ps_check_at lastCheck
            FROM club_tenant t LEFT JOIN club_payment_sub_merchant m USING(club_id)
            LEFT JOIN pay_config_version v ON v.club_id=t.club_id AND v.state='ACTIVE' AND v.is_verified=1
               AND BINARY v.receiver_ref=BINARY m.sub_mchid
            LEFT JOIN plat_system_config d ON d.config_key='default_fee_bps'
            WHERE t.club_id=? AND t.club_status='ACTIVE' AND t.is_official_demo=0
            """,club);
        signal.put("agingOrders",db.list("""
            SELECT CAST(o.order_id AS CHAR) orderId,a.created_at sinceAt FROM ps_risk_alert a
            JOIN trd_order o ON o.club_id=a.club_id AND o.order_id=a.target_id
            WHERE a.club_id=? AND a.category='AGING_HOLD' AND o.order_status<>'REFUNDED' AND o.settled_status<>'SETTLED'
            ORDER BY a.created_at,a.target_id LIMIT 100
            """,club));
        return signal;
    }
}
