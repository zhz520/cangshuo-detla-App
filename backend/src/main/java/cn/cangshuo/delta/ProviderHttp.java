package cn.cangshuo.delta;

import java.io.IOException;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLContext;
import static cn.cangshuo.delta.Api.*;

// 只提供传输；各供应商自行锁定端点、验证签名与业务回执。不得记录请求或返回体。
final class ProviderHttp {
    private ProviderHttp() {}

    // JDK 21 把无值 -D 视为开启；重试开关还可由 conf/net.properties 提供。
    static boolean safeTransport(Properties source) {
        for(String key:List.of("jdk.httpclient.enableAllMethodRetry",
                "jdk.internal.httpclient.disableHostnameVerification","jdk.internal.httpclient.debug")) {
            if(!"false".equalsIgnoreCase(source.getProperty(key,"false"))) return false;
        }
        return source.getProperty("jdk.httpclient.HttpClient.log","").isBlank();
    }
    static boolean safeRuntimeDefaults() {
        var defaults=new Properties();
        try(var input=Files.newInputStream(Path.of(System.getProperty("java.home"),"conf","net.properties"))) {
            defaults.load(input);
            return safeTransport(defaults);
        } catch(IOException | RuntimeException e) { return false; }
    }

    static HttpClient client() {
        try {
            var tls=SSLContext.getInstance("TLS");
            tls.init(null,null,null);
            var settings=tls.getDefaultSSLParameters();
            settings.setEndpointIdentificationAlgorithm("HTTPS");
            return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .sslContext(tls).sslParameters(settings)
                .version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY).build();
        } catch(GeneralSecurityException unavailable) { throw fail(50300); }
    }

    static HttpResponse<byte[]> send(HttpClient client,HttpRequest request,Duration timeout) {
        CompletableFuture<HttpResponse<byte[]>> call=null;
        try {
            require(safeTransport(System.getProperties()),50300);
            call=client.sendAsync(request,ignored->new LimitedBody());
            return call.get(timeout.toMillis(),TimeUnit.MILLISECONDS);
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw fail(50300);
        } catch(Exception e) {
            throw fail(50300);
        } finally {
            if(call!=null && !call.isDone()) call.cancel(true);
        }
    }

    // 同时限制分块和定长响应；超过 256 KiB 立即取消，不能先完整缓存后判断。
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> bytes=HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private int remaining=256*1024;

        public CompletionStage<byte[]> getBody() { return bytes.getBody(); }
        public void onSubscribe(Flow.Subscription sub) { subscription=sub; bytes.onSubscribe(sub); }
        public void onNext(List<ByteBuffer> chunks) {
            if(remaining<0) return;
            for(ByteBuffer chunk:chunks) {
                remaining-=chunk.remaining();
                if(remaining<0) {
                    subscription.cancel();
                    bytes.onError(new IOException("Oversized provider response"));
                    return;
                }
            }
            bytes.onNext(chunks);
        }
        public void onError(Throwable error) { if(remaining>=0) bytes.onError(error); }
        public void onComplete() { if(remaining>=0) bytes.onComplete(); }
    }
}
