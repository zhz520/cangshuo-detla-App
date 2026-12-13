package cn.cangshuo.delta;

import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import jakarta.annotation.PreDestroy;
import org.slf4j.*;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.*;
import static cn.cangshuo.delta.Db.*;

@Service
final class PushDelivery {
    private final Db db;
    private final AccountSecrets secrets;
    private final PushPolicy policy;
    private final PushGateway provider;
    PushDelivery(Db db,AccountSecrets secrets,PushPolicy policy,List<PushGateway> providers) {
        this.db=db; this.secrets=secrets; this.policy=policy;
        this.provider=providers.size()==1?providers.getFirst():null;
    }
    boolean enabled(){return provider!=null;}
    boolean permitted(long club,long user,String role,String privacy){return policy.permitted(club,user,role,privacy);}

    void enqueue(long club,long device,PushPolicy.Event event) {
        db.update("""
            INSERT INTO push_delivery(club_id,device_id,category,source_id,revision,silent)
            VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE delivery_id=push_delivery.delivery_id
            """,club,device,event.category(),event.id(),event.revision(),event.silent());
    }

    String proof(Map<String,Object> row) {
        StringJoiner parts=new StringJoiner(":");
        for(String k:List.of("club_id","user_id","session_id","device_id","role_scope","category","source_id",
            "revision","delivery_id","provider_cid")) parts.add(row.get(k).toString());
        parts.add(Boolean.toString(flag(row,"silent")));
        return row.get("delivery_id")+"."+HexFormat.of().formatHex(secrets.mac("push-proof-v1",parts.toString()));
    }

    private static final String LIVE="""
        JOIN usr_login_session s ON s.session_id=d.session_id AND s.user_id=d.user_id
         AND s.revoked_at IS NULL AND s.expires_at>UTC_TIMESTAMP(3) AND s.client_type='APP_ANDROID'
        WHERE d.club_id=? AND d.revoked_at IS NULL
        """;

    void discover(long club) {
        if(!enabled()) return;
        long cursor=0;
        while(true) {
            var devices=db.list("SELECT d.* FROM push_device d "+LIVE+"""
                AND d.verified_at IS NOT NULL AND d.device_id>? ORDER BY d.device_id LIMIT 100
                """,club,cursor);
            for(var device:devices) {
                cursor=num(device,"device_id");
                for(var event:policy.events(device)) enqueue(club,cursor,event);
            }
            if(devices.size()<100) return;
        }
    }

    private Map<String,Object> current(long club,long id,long lease) {
        var row=db.find("""
            SELECT d.*,q.delivery_id,q.category,q.source_id,q.revision,q.silent,q.provider_cid
            FROM push_device d JOIN push_delivery q USING(club_id,device_id)
            """+LIVE+"""
            AND q.delivery_id=? AND q.state='SENDING' AND q.lease_id=? AND q.next_at>UTC_TIMESTAMP(3)
            AND q.created_at>UTC_TIMESTAMP(3)-INTERVAL 90 SECOND
            """,club,id,lease);
        if(row==null) return null;
        var event=new PushPolicy.Event(row.get("category").toString(),num(row,"source_id"),
            row.get("revision").toString(),flag(row,"silent"));
        return policy.events(row).contains(event)?row:null;
    }

    // 客户端签收只证明收到，不是展示授权；迟到的静默通知还需当前权限、未读和勿扰条件。
    boolean allowBanner(Map<String,Object> row) {
        if(!enabled() || !flag(row,"silent") || "verify".equals(row.get("category")) || row.get("verified_at")==null) return false;
        try {
            var event=new PushPolicy.Event(row.get("category").toString(),num(row,"source_id"),
                row.get("revision").toString(),true);
            return policy.events(row).contains(event);
        } catch(RuntimeException unavailable) {return false;}
    }

    private boolean owned(long club,long id,long lease) {
        return db.find("""
            SELECT 1 FROM push_device d JOIN push_delivery q USING(club_id,device_id)
            JOIN usr_account a ON a.user_id=d.user_id AND a.account_status='ACTIVE'
            JOIN club_tenant t ON t.club_id=d.club_id AND t.club_status='ACTIVE'
            JOIN plat_system_config p ON p.config_key='privacy_version' AND BINARY p.config_value=BINARY d.privacy_version
            """+LIVE+"""
            AND q.delivery_id=? AND q.state='SENDING' AND q.lease_id=? AND q.next_at>UTC_TIMESTAMP(3)
            AND q.created_at>UTC_TIMESTAMP(3)-INTERVAL 90 SECOND
            AND ((q.category='verify' AND d.verified_at IS NULL) OR (q.category<>'verify' AND d.verified_at IS NOT NULL))
            """,club,id,lease)!=null;
    }

    private static final String READY="""
        WHERE club_id=? AND state IN ('QUEUED','RETRY','SENDING') AND attempts<3
        AND next_at<=UTC_TIMESTAMP(3) AND created_at>UTC_TIMESTAMP(3)-INTERVAL 90 SECOND
        """;

    void drain(long club) {
        if(!enabled()) return;
        for(var row:db.list("SELECT delivery_id FROM push_delivery "+READY+" ORDER BY next_at,delivery_id LIMIT 32",club))
            send(club,num(row,"delivery_id"));
    }

    // 没有跨越网络调用的事务。租约过期或回执先到时旧 worker 的 CAS 不能覆盖新状态。
    void send(long club,long id) {
        if(!enabled()) return;
        long lease=id();
        if(db.update("""
            UPDATE push_delivery SET state='SENDING',lease_id=?,attempts=attempts+1,
             next_at=UTC_TIMESTAMP(3)+INTERVAL 20 SECOND
            """+READY+" AND delivery_id=?",lease,club,id)!=1) return;
        String state="SUPPRESSED",message=null;
        try {
            var row=current(club,id,lease);
            if(row==null) return;
            if(row.get("provider_cid")==null) {
                String cid=provider.cid();
                if(db.update("""
                    UPDATE push_delivery SET provider_cid=? WHERE club_id=? AND delivery_id=?
                    AND state='SENDING' AND lease_id=? AND provider_cid IS NULL
                    """,cid,club,id,lease)!=1) return;
            }
            // 获取 CID 期间可能换店、撤销、改勿扰、已读或下班；发送前从库重新核验。
            row=current(club,id,lease);
            if(row==null) return;
            String registration=secrets.decrypt("push:"+club+":"+row.get("device_id"),(String)row.get("registration_cipher"));
            if(!MessageDigest.isEqual((byte[])row.get("registration_mac"),secrets.mac("push-registration",registration)))return;
            PushGateway.Mode mode="verify".equals(row.get("category"))?PushGateway.Mode.VERIFY:
                flag(row,"silent")?PushGateway.Mode.SILENT:PushGateway.Mode.ALERT;
            String receipt=proof(row);
            // policy.events 可能耗时；发网前再校验业务条件，并以短查询最后确认租约及设备会话仍有效。
            if(current(club,id,lease)==null || !owned(club,id,lease)) return;
            message=provider.send(row.get("provider_cid").toString(),registration,receipt,mode);
            state="ACCEPTED";
        } catch(GeneralSecurityException invalid) {
            state="SUPPRESSED";
        } catch(RuntimeException ambiguous) {
            // 只允许原 CID 重试；未拿到服务端消息号不当作失败或送达。
            state="RETRY";
        } finally {
            db.update("""
                UPDATE push_delivery SET state=IF(?='RETRY' AND attempts>=3,'UNKNOWN',?),lease_id=NULL,
                  provider_msg_id=?,next_at=UTC_TIMESTAMP(3)+INTERVAL 5 SECOND
                WHERE club_id=? AND delivery_id=? AND state='SENDING' AND lease_id=?
                """,state,state,message,club,id,lease);
        }
    }

    void expire(long club) {
        db.update("""
            UPDATE push_device d JOIN usr_login_session s ON s.session_id=d.session_id AND s.user_id=d.user_id
            SET d.registration_cipher=NULL,d.revoked_at=UTC_TIMESTAMP(3)
            WHERE d.club_id=? AND d.revoked_at IS NULL AND (s.expires_at<=UTC_TIMESTAMP(3) OR s.revoked_at IS NOT NULL
              OR (d.verified_at IS NULL AND d.created_at<=UTC_TIMESTAMP(3)-INTERVAL 90 SECOND)
              OR NOT EXISTS(SELECT 1 FROM plat_system_config p WHERE p.config_key='privacy_version'
                            AND BINARY p.config_value=BINARY d.privacy_version))
            """,club);
        db.update("""
            UPDATE push_delivery SET state=IF(provider_cid IS NULL,'EXPIRED','UNKNOWN'),lease_id=NULL
            WHERE club_id=? AND state IN ('QUEUED','RETRY','SENDING') AND next_at<=UTC_TIMESTAMP(3)
              AND (attempts>=3 OR created_at<=UTC_TIMESTAMP(3)-INTERVAL 90 SECOND)
            """,club);
        db.update("DELETE FROM push_delivery WHERE club_id=? AND created_at<UTC_TIMESTAMP(3)-INTERVAL 24 HOUR LIMIT 500",club);
        db.update("""
            DELETE FROM push_device WHERE club_id=? AND revoked_at<UTC_TIMESTAMP(3)-INTERVAL 24 HOUR
            AND NOT EXISTS(SELECT 1 FROM push_delivery q WHERE q.club_id=push_device.club_id AND q.device_id=push_device.device_id)
            LIMIT 500
            """,club);
    }
}

@Component
@Profile("prod & !local & !test")
final class PushJobs {
    private static final Logger logger=LoggerFactory.getLogger(PushJobs.class);
    private final PushDelivery delivery;
    private final Db db;
    private final ScheduledExecutorService retention=Executors.newSingleThreadScheduledExecutor(
        Thread.ofPlatform().daemon().name("push-privacy-cleanup").factory());
    private final ScheduledExecutorService transport=Executors.newSingleThreadScheduledExecutor(
        Thread.ofPlatform().daemon().name("push-delivery").factory());
    PushJobs(PushDelivery delivery,Db db){this.db=db;this.delivery=delivery;}

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        // 隐私清理独立于网络投递，通道关闭或连续超时也不占其定时线程。
        retention.scheduleWithFixedDelay(()->tick(true),2,60,TimeUnit.SECONDS);
        if(delivery.enabled()) transport.scheduleWithFixedDelay(()->tick(false),2,5,TimeUnit.SECONDS);
    }
    @PreDestroy void stop(){transport.shutdownNow();retention.shutdownNow();}

    private void tick(boolean cleanup) {
        try {
            long cursor=0;
            while(!Thread.currentThread().isInterrupted()) {
                var rows=db.list("SELECT club_id FROM club_tenant WHERE club_id>? ORDER BY club_id LIMIT 100",cursor);
                for(var row:rows) {
                    cursor=num(row,"club_id");
                    if(Thread.currentThread().isInterrupted()) return;
                    try {
                        if(cleanup) delivery.expire(cursor);
                        else if(delivery.enabled()) {
                            delivery.discover(cursor);
                            delivery.drain(cursor);
                        }
                    } catch(RuntimeException e) {
                        logger.warn("Push worker skipped a club: {}",e.getClass().getSimpleName());
                    }
                }
                if(rows.size()<100) break;
            }
        } catch(RuntimeException e) { logger.warn("Push scan unavailable: {}",e.getClass().getSimpleName()); }
    }
}
