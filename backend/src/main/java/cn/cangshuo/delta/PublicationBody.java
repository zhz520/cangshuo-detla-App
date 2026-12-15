package cn.cangshuo.delta;

import java.io.*;
import java.lang.reflect.Type;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;
import static cn.cangshuo.delta.Api.*;

/** Restrict browser-only commands to their exact DTO. A legacy proof, duplicated target
 * or any undeclared nested authorization field must be rejected, not silently discarded. */
@ControllerAdvice(assignableTypes={WebPublishing.class,WebClosures.class,WebMediaReview.class,WebSignals.class})
final class PublicationBody extends RequestBodyAdviceAdapter {
    private static final int MAX_BODY=128*1024;
    private final ObjectMapper strict;
    PublicationBody(ObjectMapper mapper) {
        strict=mapper.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    }

    @Override public boolean supports(MethodParameter param,Type target,Class<? extends HttpMessageConverter<?>> converter) {
        return true;
    }

    @Override public HttpInputMessage beforeBodyRead(HttpInputMessage input,MethodParameter param,Type target,
            Class<? extends HttpMessageConverter<?>> converter) throws IOException {
        var headers=input.getHeaders();
        require(headers.getFirst("X-Operator-Proof")==null,40302);
        require(headers.getContentType()!=null && MediaType.APPLICATION_JSON.isCompatibleWith(headers.getContentType()),40000);
        var bytes=input.getBody().readNBytes(MAX_BODY+1);
        require(bytes.length<=MAX_BODY,41300);
        try { strict.readerFor(strict.constructType(target)).readValue(bytes); }
        catch(IOException | RuntimeException invalid){throw fail(40000);}
        return new HttpInputMessage(){
            @Override public InputStream getBody(){return new ByteArrayInputStream(bytes);}
            @Override public HttpHeaders getHeaders(){return headers;}
        };
    }
}
