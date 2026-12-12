package cn.cangshuo.delta;

import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// 仅适配已落库的服务商指令；正式 wechatpay-java 适配器应异步发送并验签查证，不能在持锁事务中等待网络。
interface WeChatIsv {
    record Instruction(String kind,String businessNo,long amountCents,long version,String receiver,String parent) {}
    Map<String,Object> launch(Instruction payment);
    boolean confirmsLocally(Instruction action);
}

@Component
@Profile("local & !prod")
@ConditionalOnProperty(name="delta.local-pay",havingValue="true")
class LocalIsv implements WeChatIsv {
    public Map<String,Object> launch(Instruction payment) {
        return Map.of("localConfirmation",true,"paymentAttemptId",payment.businessNo());
    }
    public boolean confirmsLocally(Instruction action) {
        return !"PAY".equals(action.kind());
    }
}
