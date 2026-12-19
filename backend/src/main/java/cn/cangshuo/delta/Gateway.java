package cn.cangshuo.delta;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Access.Scope.*;

@Configuration
class Gateway implements WebMvcConfigurer,HandlerInterceptor {
    private final Db db;
    private final Session session;
    private final PlatformSession platform;
    private final AndroidReleaseGate android;
    private final Tokens tokens;
    private final ObjectMapper json;
    private final HttpServletRequest request;
    private final Map<String,AtomicInteger> limits=new ConcurrentHashMap<>();
    private volatile long minute;

    Gateway(Db db,Session session,Tokens tokens,ObjectMapper json,HttpServletRequest request,PlatformSession platform,
            AndroidReleaseGate android) {
        this.platform=platform;
        this.android=android;
        this.request=request;
        this.db=db; this.session=session; this.tokens=tokens; this.json=json;
    }
    public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(this); }
    private static boolean isLoopback(String ip) {
        return "127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip);
    }
    static String clientIp(HttpServletRequest req) {
        String remote=req.getRemoteAddr();
        if(!isLoopback(remote)) return remote;
        // Only the immediate local reverse proxy's single overwritten X-Real-IP
        // can shape the throttle key. An inbound forwarding chain is not identity.
        var values=Collections.list(req.getHeaders("X-Real-IP"));
        if(values.size()!=1) return remote;
        String real=values.getFirst();
        if(real==null || real.length()>45) return remote;
        if(real.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            String[] octets=real.split("\\.");
            if(Arrays.stream(octets).allMatch(x->Integer.parseInt(x)<=255))
                return String.join(".",Arrays.stream(octets).map(x->Integer.toString(Integer.parseInt(x))).toList());
        }
        if(real.contains(":") && real.matches("[0-9a-fA-F:.]+")) {
            try {return java.net.InetAddress.getByName(real).getHostAddress();}
            catch(java.net.UnknownHostException ignore){}
        }
        return remote;
    }
    private synchronized void limit(String ip) {
        long now=System.currentTimeMillis()/60000;
        if(minute!=now){ limits.clear(); minute=now; }
        require(limits.computeIfAbsent(ip,k->new AtomicInteger()).incrementAndGet()<=45,42900);
    }
    @Override
    public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler) throws Exception {
        res.setHeader("Cache-Control","private, no-store");
        if(!(handler instanceof HandlerMethod method)) return true;
        var web=method.getMethodAnnotation(PlatformAccess.class);
        if(web!=null) {
            if("LOGIN".equals(web.value())) limit("platform-login:"+clientIp(req));
            platform.initialize(req,res,method,web.value());
            return true;
        }
        if(method.getBean() instanceof PlatformPromotion promotion) {
            limit("promotion:"+req.getRemoteAddr());
            req.setAttribute(PlatformPromotion.ATTRIBUTE,promotion.authenticate(req));
            return true;
        }
        if(method.getBean() instanceof PlatformGovernance governance) {
            limit("governance:"+req.getRemoteAddr());
            req.setAttribute(PlatformGovernance.ATTRIBUTE,governance.authenticate(req));
            return true;
        }
        if(method.getBean() instanceof GovernanceIntake)limit("verification:"+req.getRemoteAddr());
        if(method.getBean() instanceof PlatformAccountClosure closure) {
            limit("closure:"+req.getRemoteAddr());
            req.setAttribute(PlatformAccountClosure.ATTRIBUTE,closure.authenticate(req));
            return true;
        }
        if(method.getBean() instanceof PlatformFinanceRead reader) {
            // A separately authenticated local-only reader, never an App Session or owner override.
            limit(req.getRemoteAddr());
            req.setAttribute(PlatformFinanceRead.ATTRIBUTE,reader.authenticate(req));
            return true;
        }
        if(method.getBeanType()==OAuthReturnController.class) {
            // Only a provider's three exact browser returns. Never creates an App session.
            require(OAuthReturnController.allowed(req),40400);
            limit("oauth-return:"+req.getRemoteAddr());
            return true;
        }
        if(method.getBean() instanceof WeChatPayNotice) {
            // A bounded, loopback-only channel webhook. It authenticates the raw
            // envelope itself; neither app headers nor a JWT can authorize it.
            require(req.getRemoteAddr().equals("127.0.0.1") || req.getRemoteAddr().equals("0:0:0:0:0:0:0:1")
                || req.getRemoteAddr().equals("::1"),40400);
            limit("wechat-notice:"+req.getRemoteAddr());
            return true;
        }
        require(!req.getRequestURI().startsWith("/platform-api/"),40400);
        Access a=method.getMethodAnnotation(Access.class);
        if(a==null) a=method.getBeanType().getAnnotation(Access.class);
        if(a==null) throw fail(40400);
        boolean merchant=req.getRequestURI().startsWith("/merchant-api/");
        boolean webAuth=method.getBeanType()==MerchantWebAuth.class;
        require(merchant==(a.value()==MERCHANT || webAuth) &&
            (!merchant || webAuth || !a.permission().isBlank()),40302);
        String expected=merchant?"MERCHANT_MODE":a.value()==BOOSTER?"BOOSTER_MODE":"PLAYER_MODE";
        require(expected.equals(req.getHeader("X-Workspace-Mode")),40001);
        String client=req.getHeader("X-Client-Type");
        boolean merchantWeb="MERCHANT_WEB".equals(client);
        require(!webAuth || merchantWeb,40302);
        if(merchantWeb) {
            require(merchant,40302);
            MerchantWebAuth.checkHeaders(req,merchantOrigin);
        } else require(client!=null && Set.of("APP_ANDROID","APP_IOS","APP_HARMONY","H5_BROWSER","H5_WECHAT").contains(client),40000);
        require(req.getHeader("X-App-Version")!=null && req.getHeader("X-App-Version").matches("[0-9A-Za-z][0-9A-Za-z._-]{0,31}"),40000);
        if((a.value()==PUBLIC && "POST".equals(req.getMethod())) || method.getMethod().getName().equals("lookupBoss") ||
            (a.value()==ACCOUNT && Set.of("changePassword","requestDeletion","feedback").contains(method.getMethod().getName())))
            limit(clientIp(req));
        String header=req.getHeader("Authorization");
        String effectiveAuth=merchantWeb && !(webAuth && a.value()==PUBLIC)
            ? MerchantWebAuth.authorization(req) : header;
        var auth=effectiveAuth==null?null:tokens.verified(effectiveAuth,merchantWeb);
        long uid=auth==null?0:auth.userId();
        if(webAuth) {
            if(a.value()==PUBLIC)require(header==null,40100);
            else require(a.value()==ACCOUNT && uid!=0,40100);
            session.init(uid,client,"MerchantWebAuth."+method.getMethod().getName());
            if(a.write())session.writeKey(req.getHeader("Idempotency-Key"));
            req.setAttribute(MerchantWebAuth.VERIFIED,Boolean.TRUE);
            if(auth!=null) req.setAttribute(MerchantWebAuth.AUTH_ATTR,auth);
            return true;
        }
        if(uid==0) require(a.value()==PUBLIC || a.value()==STORE,40100);
        if(method.getBeanType()==StoreController.class && method.getMethod().getName().equals("search")) {
            // Searches must not consume the sign-in or SMS budget, even for a guest.
            limit(uid==0?"search-ip:"+clientIp(req):"search-user:"+uid);
        }
        session.init(uid,client,method.getBeanType().getSimpleName()+"."+method.getMethod().getName());
        if(!merchantWeb)session.androidRelease(checkAndroid(req,auth,false));
        checkAvailability(uid,req);
        if(a.write()) session.writeKey(req.getHeader("Idempotency-Key"));
        if(a.value()==PUBLIC || a.value()==ACCOUNT) return true;
        long club;
        try { club=Long.parseLong(req.getHeader("X-Club-Id")); } catch(NumberFormatException e) { throw fail(40000); }
        require(club>0,40000);
        if(merchantWeb) {
            require(Long.toString(club).equals(req.getHeader("X-Club-Id")),40000);
            if(method.getBeanType()==MerchantWeb.class && "ticket".equals(method.getMethod().getName()))
                limit("merchant-ws:"+uid);
            req.setAttribute(MerchantWebAuth.VERIFIED,Boolean.TRUE);
        }
        session.bind(club);
        session.access(a);
        authorize(a,club,uid);
        return true;
    }
    @Override
    public void afterCompletion(HttpServletRequest req,HttpServletResponse res,Object handler,Exception ex) {
        if(handler instanceof HandlerMethod method && method.hasMethodAnnotation(PlatformAccess.class))
            platform.failed(res.getStatus());
    }
    @org.springframework.beans.factory.annotation.Autowired private MerchantOrigin merchantOrigin;
    boolean maintenance() {
        var policy=db.one("SELECT config_value FROM plat_system_config WHERE config_key='maintenance_enabled'");
        return !Set.of("0","false").contains(policy.get("config_value").toString().toLowerCase(Locale.ROOT));
    }
    private void checkAvailability(long uid,HttpServletRequest req) {
        // 不封锁查单、申诉、账号保护或撤回申请。匹配已解析的路由而非原始路径前缀。
        if("GET".equals(req.getMethod()) || "HEAD".equals(req.getMethod())) return;
        var route=String.valueOf(req.getAttribute(org.springframework.web.servlet.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        if(route.startsWith("/api/v1/auth/") || route.startsWith("/api/v1/account/") ||
           route.equals("/api/v1/feedback")) return;
        require(uid==0 || db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=?",uid)==null,40907);
        if(route.matches("/api/v1/(demo/)?orders/[^/]+/complaints") ||
            (route.equals("/api/v1/media") && Arrays.equals(req.getParameterValues("scope"),new String[]{"EVIDENCE"}))) return;
        require(!maintenance(),50300);
    }
    private AndroidReleaseGate.Decision checkAndroid(HttpServletRequest req,Tokens.Auth auth,boolean lock) {
        var route=String.valueOf(req.getAttribute(org.springframework.web.servlet.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        boolean recovery=AndroidReleaseGate.recovery(req.getMethod(),route);
        var decision=android.check(Collections.list(req.getHeaders("X-Client-Type")),
            Collections.list(req.getHeaders(AndroidReleaseGate.BUILD)),auth,
            lock && !recovery && !"GET".equals(req.getMethod()) && !"HEAD".equals(req.getMethod()));
        require(!decision.blocked() || recovery,AndroidReleaseGate.REQUIRED);
        return decision;
    }
    // For HTTP effects using their own transactions instead of Writes. Existing auth,
    // account, tenant and handler checks still apply; lock holds only to this commit.
    void recheckAndroidMutation() {
        if(!session.androidRelease().androidTraffic())return;
        var header=request.getHeader("Authorization");
        var auth=header==null?null:tokens.verified(header);
        require(auth==null || auth.userId()==session.viewer(),40100);
        checkAndroid(request,auth,true);
    }
    void recheckAndroidRefresh(Tokens.Auth proof) {
        require(proof!=null && proof.clientType().equals(session.client()),40100);
        checkAndroid(request,proof,true);
    }
    void recheckSearch() {
        var auth=session.viewer()==0?null:tokens.verified(request.getHeader("Authorization"));
        require(auth==null || auth.userId()==session.viewer(),40100);
        checkAndroid(request,auth,false);
        require(canVisit(session.viewer(),session.club()),40301);
    }
    // Revalidate the original buyer under the live request after partner I/O.
    // The lock remains held until the SDK release decision commits.
    void recheckPayLaunch(long uid,long club) {
        require(session.user()==uid && session.club()==club && "APP_ANDROID".equals(session.client())
            && session.access()!=null && session.access().value()==MEMBER && session.access().write(),40301);
        var auth=tokens.verified(request.getHeader("Authorization"));
        require(auth.userId()==uid && db.find("""
            SELECT 1 FROM usr_account u JOIN usr_login_session ls USING(user_id)
            WHERE u.user_id=? AND u.account_status='ACTIVE' AND ls.session_id=?
              AND ls.revoked_at IS NULL AND ls.expires_at>UTC_TIMESTAMP(3) FOR SHARE
            """,uid,auth.sessionId())!=null,40100);
        require(db.find("""
            SELECT 1 FROM club_tenant t JOIN club_member_binding b USING(club_id) JOIN usr_account u USING(user_id)
            WHERE t.club_id=? AND t.is_official_demo=0 AND t.club_status='ACTIVE' AND t.wechat_pay_enabled=1
              AND b.user_id=? AND b.member_status='JOINED' AND u.last_active_club_id=t.club_id FOR SHARE
            """,club,uid)!=null,40301);
        require(db.find("""
            SELECT 1 FROM plat_system_config WHERE config_key='maintenance_enabled'
              AND LOWER(config_value) IN ('0','false') FOR SHARE
            """)!=null,50300);
        recheckWrite(uid);
    }
    void recheckWrite(long uid) {
        // 与撤销令牌、提交注销的账号行锁相同；旧会话即使已通过网关也不能排队穿透。
        boolean merchantWeb="MERCHANT_WEB".equals(session.client());
        var proof=merchantWeb?MerchantWebAuth.authorization(request):request.getHeader("Authorization");
        var auth=tokens.verified(proof,merchantWeb);
        require(auth.userId()==uid,40100);
        if(!merchantWeb)checkAndroid(request,auth,true);
        if(merchantWeb) {
            require(db.find("""
                SELECT 1 FROM usr_login_session
                WHERE session_id=? AND user_id=? AND client_type='MERCHANT_WEB' AND revoked_at IS NULL
                  AND expires_at>UTC_TIMESTAMP(3) AND COALESCE(absolute_expires_at,expires_at)>UTC_TIMESTAMP(3) FOR SHARE
                """,auth.sessionId(),uid)!=null,40100);
            require(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE' FOR UPDATE",
                session.club())!=null,40301);
        }
        checkAvailability(uid,request);
    }
    void authorize(Access a,long club,long uid) throws Exception {
        if(a.value()==MERCHANT) {
            var roles=db.list("""
                SELECT s.staff_id,r.permissions_json FROM club_staff s JOIN club_tenant t USING(club_id)
                JOIN club_staff_role_rel sr USING(club_id,staff_id) JOIN club_role r USING(club_id,role_id)
                WHERE s.club_id=? AND s.user_id=? AND s.staff_status='ACTIVE' AND t.club_status='ACTIVE'
                """,club,uid);
            if("MERCHANT_WEB".equals(session.client()))require(!roles.isEmpty(),40301);
            Set<String> grants=new TreeSet<>();
            for(var role:roles) grants.addAll(Arrays.asList(json.readValue(role.get("permissions_json").toString(),String[].class)));
            // A mixed role must never open the complaint/evidence or real-money routes for this reviewer.
            if(grants.contains(DemoController.FINAL_REFUND))
                require(club==1 && roles.size()==1 && grants.size()==1,40302);
            boolean ownProjection="MERCHANT_WEB".equals(session.client()) && !a.write()
                && "web.self".equals(a.permission()) && "MerchantWeb.me".equals(session.operation()) && !grants.isEmpty();
            require(ownProjection || grants.contains(a.permission()) || (!a.write() && !a.alternativeRead().isBlank()
                && grants.contains(a.alternativeRead())),40302);
            session.merchant(Db.num(roles.getFirst(),"staff_id"),grants);
        } else if(a.value()==BOOSTER) {
            var p=db.find("""
                SELECT p.player_profile_id,u.age_status FROM club_player_profile p
                JOIN club_tenant t USING(club_id) JOIN usr_account u USING(user_id)
                WHERE p.club_id=? AND p.user_id=? AND p.audit_status='APPROVED' AND t.club_status='ACTIVE'
                """,club,uid);
            require(p!=null,40301);
            require("ADULT_VERIFIED".equals(p.get("age_status")),40318);
            session.booster(Db.num(p,"player_profile_id"));
        } else {
            require(canVisit(uid,club),40301);
        }
    }
    boolean canVisit(long uid,long club) {
        return db.find("""
                SELECT 1 FROM club_tenant t LEFT JOIN usr_account u ON u.user_id=?
                LEFT JOIN club_member_binding b ON b.club_id=t.club_id AND b.user_id=u.user_id
                WHERE t.club_id=? AND (?=0 OR u.account_status='ACTIVE') AND t.club_status='ACTIVE' AND COALESCE(b.member_status,'')<>'BLOCKED' AND (
                  (t.is_official_demo=1 AND NOT EXISTS (SELECT 1 FROM club_member_binding x
                   JOIN club_tenant c USING(club_id) WHERE x.user_id=u.user_id AND x.member_status='JOINED' AND c.is_official_demo=0))
                  OR (t.is_official_demo=0 AND b.member_status='JOINED' AND u.last_active_club_id=t.club_id))
                """,uid,club,uid)!=null;
    }
}
