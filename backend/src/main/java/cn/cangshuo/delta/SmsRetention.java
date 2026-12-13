package cn.cangshuo.delta;

import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

// 账号域固定期限清理：不取密钥、号码、验证码内容或供应商客户端，不依赖业务作业开关。
@Component
class SmsRetention {
    private final Db db;
    SmsRetention(Db db) { this.db=db; }

    @Bean(defaultCandidate=false)
    static ThreadPoolTaskScheduler smsPrivacyScheduler() {
        var scheduler=new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("sms-privacy-");
        return scheduler;
    }

    @Scheduled(fixedDelay=15_000,scheduler="smsPrivacyScheduler")
    void purge() {
        // 使用数据库时间和原子条件更新。已终结的流水不改写；查证退避不延长密文寿命。
        db.update("""
            UPDATE auth_sms_delivery SET state='EXPIRED',phone_cipher=NULL,next_check_at=NULL
            WHERE next_check_at IS NOT NULL AND state IN ('SUBMITTING','ACCEPTED','UNKNOWN')
              AND issued_at<=UTC_TIMESTAMP(3)-INTERVAL 30 MINUTE
            ORDER BY next_check_at,issue_id LIMIT 500
            """);
        db.update("""
            DELETE FROM auth_sms_delivery
            WHERE issued_at<UTC_TIMESTAMP(3)-INTERVAL 7 DAY AND state IN ('DELIVERED','FAILED','EXPIRED')
              AND next_check_at IS NULL AND phone_cipher IS NULL
            ORDER BY issued_at,issue_id LIMIT 500
            """);
        db.update("DELETE FROM auth_sms_code WHERE expires_at<=UTC_TIMESTAMP(3) ORDER BY expires_at LIMIT 500");
    }
}
