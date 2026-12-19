package cn.cangshuo.delta;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;

@RestController
@RequestMapping("/merchant-api/v1")
class MerchantWeb {
    private final Session s;
    private final Db db;
    private final Tokens tokens;
    private final SupportChat support;
    private final SecureRandom random=new SecureRandom();
    MerchantWeb(Session s,Db db,Tokens tokens,SupportChat support) {
        this.s=s;this.db=db;this.tokens=tokens;this.support=support;
    }
    @GetMapping("/web/me") @Access(value=MERCHANT,permission="web.self")
    Api<?> me() {
        require("MERCHANT_WEB".equals(s.client()),40302);
        var result=db.one("""
            SELECT f.staff_id staffId,f.club_id clubId,f.staff_name name,f.work_duty_status status,
                f.user_id=t.owner_user_id owner,t.is_official_demo official
            FROM club_staff f JOIN club_tenant t USING(club_id)
            WHERE f.club_id=? AND f.staff_id=? AND f.user_id=? AND f.staff_status='ACTIVE' AND t.club_status='ACTIVE'
            """,s.club(),s.staff(),s.user());
        result.put("permissions",s.permissions());
        return ok(result);
    }

    record Subscribe(@Positive Long conversationId) {}
    record Binding(Tokens.Auth auth,long club,long room,String origin) {}
    private record Redemption(long sessionId,String key) {}
    private record Entry(Binding binding,String ticket,Instant until) {}
    private final Map<Redemption,Entry> requests=new HashMap<>();
    private final Map<String,Entry> unused=new HashMap<>();

    @PostMapping("/ws/ticket") @Access(value=MERCHANT,permission="cs.lock",write=true)
    Api<?> ticket(@Valid @RequestBody Subscribe input,HttpServletRequest request) {
        require(support.verifiedWeb(s.club(),s.user()) && request.getHeader("Origin")!=null,40302);
        var auth=tokens.verified(MerchantWebAuth.authorization(request),true);
        long room=Objects.requireNonNullElse(input.conversationId(),0L);
        support.webSignal(auth,s.club(),room,0,false,false);
        return issue(new Binding(auth,s.club(),room,request.getHeader("Origin")),s.key());
    }
    // Deliberately transient: never store tickets in api_idempotency, logs, URLs or user data.
    private synchronized Api<?> issue(Binding b,String key) {
        var now=Instant.now();
        var request=new Redemption(b.auth().sessionId(),key);
        var previous=requests.get(request);
        if(previous!=null) {
            require(previous.binding().equals(b) && previous.until().isAfter(now)
                && unused.containsKey(previous.ticket()),40900);
            return ok(Map.of("ticket",previous.ticket(),"expiresIn",Math.max(0,previous.until().getEpochSecond()-now.getEpochSecond())));
        }
        require(requests.size()<4096,42900);
        byte[] bytes=new byte[32];random.nextBytes(bytes);
        String ticket=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var entry=new Entry(b,ticket,now.plusSeconds(30));
        requests.put(request,entry);unused.put(ticket,entry);
        return ok(Map.of("ticket",ticket,"expiresIn",30));
    }
    synchronized Binding redeem(String ticket,String origin) {
        var entry=unused.remove(ticket);
        require(entry!=null && entry.until().isAfter(Instant.now()) && entry.binding().origin().equals(origin),40302);
        return entry.binding();
    }
    @Scheduled(fixedDelay=15000)
    synchronized void expire() {
        var now=Instant.now();
        requests.values().removeIf(entry->!entry.until().isAfter(now));
        unused.values().removeIf(entry->!entry.until().isAfter(now));
    }
}
