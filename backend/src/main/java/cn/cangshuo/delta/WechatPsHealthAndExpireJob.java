package cn.cangshuo.delta;

import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Db.num;

@Component @GovernanceLab
class WechatPsHealthAndExpireJob {
    private static final Logger log=LoggerFactory.getLogger(WechatPsHealthAndExpireJob.class);
    private final Db db;
    private final SharingAuthorization health;
    private final boolean enabled;
    WechatPsHealthAndExpireJob(Db db,SharingAuthorization health,@Value("${delta.jobs.enabled:false}") boolean enabled) {
        this.db=db;this.health=health;this.enabled=enabled;
    }

    @Scheduled(cron="0 */15 * * * *",zone="Asia/Shanghai")
    void poll() {
        if(!enabled || !db.isolated(false))return;
        long cursor=0;
        while(true) {
            var rows=db.list("""
                SELECT club_id FROM club_tenant WHERE club_id>? AND club_status='ACTIVE' AND is_official_demo=0
                ORDER BY club_id LIMIT 128
                """,cursor);
            for(var row:rows) {
                cursor=num(row,"club_id");
                try {health.inspect(cursor);}
                catch(RuntimeException e) {
                    // A failed run never changes the TTL: checkout enforces expiration itself.
                    log.error("PS inspection failed for club {}: {}",cursor,e.getClass().getSimpleName());
                }
            }
            if(rows.size()<128)return;
        }
    }
}

// Only the masked health signal and outstanding order references leave platform scope.
@RestController @GovernanceLab
class MerchantPaymentHealth {
    private final SharingAuthorization health;
    private final Session session;
    private final GovernanceKeys keys;
    MerchantPaymentHealth(SharingAuthorization health,Session session,GovernanceKeys keys) {
        this.health=health;this.session=session;this.keys=keys;
    }

    @GetMapping("/merchant-api/v1/payment-channels")
    @Access(value=Access.Scope.MERCHANT,permission="finance.read")
    @Transactional(readOnly=true)
    public Api<?> status(jakarta.servlet.http.HttpServletRequest request) {
        Api.require(!"MERCHANT_WEB".equals(session.client()),40302);
        keys.direct(request);
        return Api.ok(health.status(session.club()));
    }
}
