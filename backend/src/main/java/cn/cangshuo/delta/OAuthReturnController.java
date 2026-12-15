package cn.cangshuo.delta;

import jakarta.servlet.http.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;

/** Fixed website returns: no redirect, cookies, application headers, tokens or account data. */
@RestController
class OAuthReturnController {
    private static final String BASE="/api/v1/auth/oauth/";
    private final AppOAuthController app;
    OAuthReturnController(AppOAuthController app) { this.app=app; }

    static boolean allowed(HttpServletRequest r) {
        if(r.getHeader("Authorization")!=null || r.getHeader("Content-Encoding")!=null
            || r.getHeader("Transfer-Encoding")!=null) return false;
        String path=r.getRequestURI();
        return switch(r.getMethod()) {
            case "GET" -> (path.equals(BASE+"wechat/callback") || path.equals(BASE+"qq/callback"))
                && r.getContentLengthLong()<=0 && r.getQueryString()!=null && r.getQueryString().length()<=4096;
            case "POST" -> path.equals(BASE+"apple/callback") && r.getQueryString()==null
                && r.getContentLengthLong()>0 && r.getContentLengthLong()<=4096
                && Collections.list(r.getHeaders("Content-Type")).size()==1
                && r.getContentType().matches("(?i)application/x-www-form-urlencoded(?:; *charset=UTF-8)?");
            default -> false;
        };
    }

    @GetMapping(value={BASE+"wechat/callback",BASE+"qq/callback"},produces="text/html;charset=UTF-8")
    String website(HttpServletRequest req,HttpServletResponse res) {
        return receive(req.getRequestURI().equals(BASE+"wechat/callback")?"wechat":"qq",req,res);
    }

    @PostMapping(value=BASE+"apple/callback",consumes="application/x-www-form-urlencoded",produces="text/html;charset=UTF-8")
    String apple(HttpServletRequest req,HttpServletResponse res) { return receive("apple",req,res); }

    private String receive(String provider,HttpServletRequest req,HttpServletResponse res) {
        res.setHeader("Content-Security-Policy","default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
        res.setHeader("Referrer-Policy","no-referrer");
        res.setHeader("X-Content-Type-Options","nosniff");
        res.setHeader("X-Frame-Options","DENY");
        res.setHeader("Cache-Control","no-store");
        var params=req.getParameterMap();
        require(allowed(req) && params.keySet().equals(Set.of("state","code"))
            && params.get("state").length==1 && params.get("code").length==1,40101);
        String receipt=app.receive(provider,params.get("state")[0],params.get("code")[0]);
        return """
            <!doctype html><html lang="zh-CN"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>授权完成</title><main><h2>授权完成，请返回 App</h2>
            <p>在发起登录的手机上输入以下一次性回执：</p><h1>%s</h1>
            <p>请勿转发或告知他人。若非本人发起，请直接关闭本页。</p></main></html>
            """.formatted(receipt);
    }
}
