package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.http.HttpHeaders;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("local & !prod")
@ConditionalOnProperty(name="delta.wx-sandbox",havingValue="true")
class WeChatPayNotice {
    private final WeChatPayService service;
    WeChatPayNotice(WeChatPayService service) { this.service=service; }

    @PostMapping(path="/api/channel/notice",consumes="application/json")
    ResponseEntity<Void> receive(HttpServletRequest request) throws IOException {
        if(request.getContentLengthLong()>WeChatV3.LIMIT) return ResponseEntity.status(413).build();
        Map<String,List<String>> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for(String name:Collections.list(request.getHeaderNames()))
            if(name.regionMatches(true,0,"Wechatpay-",0,10))
                headers.put(name,Collections.list(request.getHeaders(name)));
        try {
            service.notice(HttpHeaders.of(headers,(k,v)->true),request.getInputStream().readNBytes(WeChatV3.LIMIT+1));
            return ResponseEntity.noContent().build();
        } catch(WeChatV3.Unconfirmed | Api.Failure unverified) {
            return ResponseEntity.badRequest().build();
        }
    }
}

@Component
@Profile("local & !prod")
@ConditionalOnProperty(name={"delta.wx-sandbox","delta.jobs.enabled"},havingValue="true")
class WeChatPayRecovery {
    private final WeChatPayService payments;
    WeChatPayRecovery(WeChatPayService payments) { this.payments=payments; }
    @Scheduled(fixedDelay=30000) void run() { payments.recoverDue(); }
}
