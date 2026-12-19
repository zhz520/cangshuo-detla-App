package cn.cangshuo.delta;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import static org.junit.jupiter.api.Assertions.*;

// A real loopback HTTP hop with the original TLS Host. No DNS, TLS, forwarded-header authority, or external requests.
@TestPropertySource(properties="delta.merchant.public-origin=https://portal.invalid")
class MerchantProxyTest extends HttpSuite {
    private static final String HOST="portal.invalid", ORIGIN="https://"+HOST;
    private String exchange(String request,boolean ws) throws IOException {
        try(var socket=new Socket("127.0.0.1",port)) {
            socket.setSoTimeout(6000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            var in=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
            if(!ws)return in.lines().collect(java.util.stream.Collectors.joining("\n"));
            StringBuilder headers=new StringBuilder();
            for(String line;(line=in.readLine())!=null && !line.isEmpty();)headers.append(line).append('\n');
            return headers.toString();
        }
    }
    private JsonNode postRaw(String host,String origin,String path,String token,Map<String,?> body,int code) throws IOException {
        String jsonBody=json.writeValueAsString(body);
        String result=exchange("POST /merchant-api/v1/"+path+" HTTP/1.0\r\nHost: "+host+"\r\nOrigin: "+origin+
            "\r\nX-Forwarded-Proto: https\r\nX-Forwarded-Host: "+HOST+"\r\nX-Client-Type: MERCHANT_WEB\r\n"+
            "X-App-Version: 1\r\nX-Workspace-Mode: MERCHANT_MODE\r\nIdempotency-Key: "+key()+"\r\n"+
            (token==null?"":"X-Club-Id: 2\r\nAuthorization: Bearer "+token+"\r\n")+
            "Content-Type: application/json\r\nConnection: close\r\nContent-Length: "+
            jsonBody.getBytes(StandardCharsets.UTF_8).length+"\r\n\r\n"+jsonBody,false);
        int start=result.indexOf("\n\n");
        assertTrue(start>0);
        var response=json.readTree(result.substring(start+2));
        assertEquals(code,response.path("code").asInt());
        var cookies=result.substring(0,start).lines()
            .filter(l->l.regionMatches(true,0,"Set-Cookie:",0,11)).map(l->l.substring(11).strip()).toList();
        return WebFixtureCookies.merchantBody(response.path("data"),path,code==200?200:code/100,cookies);
    }
    private String handshake(String origin,String token) throws IOException {
        return exchange("GET /merchant-api/v1/ws/chat HTTP/1.1\r\nHost: "+HOST+"\r\nOrigin: "+origin+
            "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\n"+
            "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Protocol: delta.chat.v1, ticket."+token+"\r\n\r\n",true);
    }
    @Test void tlsTerminationValidatesExplicitAuthorityAndOriginForHttpAndWebsocket() throws Exception {
        var credentials=Map.of("shortId","3902785","password",LocalMysql.PASSWORD);
        postRaw("other.invalid",ORIGIN,"auth/password-login",null,credentials,40302);
        postRaw(HOST,"https://other.invalid","auth/password-login",null,credentials,40302);
        var login=postRaw(HOST,ORIGIN,"auth/password-login",null,credentials,200);
        var session=login.path("token").asText();
        String ticket=postRaw(HOST,ORIGIN,"ws/ticket",session,Map.of(),200).path("ticket").asText();
        assertTrue(handshake("https://other.invalid",ticket).startsWith("HTTP/1.1 403"));
        String ok=handshake(ORIGIN,ticket);
        assertTrue(ok.startsWith("HTTP/1.1 101"));
        assertTrue(ok.toLowerCase(Locale.ROOT).contains("sec-websocket-protocol: delta.chat.v1"));
        assertFalse(ok.contains(ticket));
        assertThrows(Api.Failure.class,()->new MerchantOrigin(ORIGIN).verify("http",HOST,"203.0.113.1",ORIGIN));
    }
}
