package cn.cangshuo.delta;

import java.io.*;
import java.lang.reflect.Type;
import java.util.*;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.server.*;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.*;
import static cn.cangshuo.delta.Api.*;

// A merchant browser must not silently round random 63-bit IDs in normal JSON or replay responses.
// Apply solely after Gateway has selected this contract. No mapper-wide changes to App or platform DTOs.
@ControllerAdvice
class MerchantWebNumbers extends RequestBodyAdviceAdapter implements ResponseBodyAdvice<Object> {
    private final HttpServletRequest request;
    private final ObjectMapper json;
    MerchantWebNumbers(HttpServletRequest request,ObjectMapper json) {
        this.request=request;
        this.json=json.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    }
    private boolean applies(Class<?> converter) {
        return MappingJackson2HttpMessageConverter.class.isAssignableFrom(converter)
            && Boolean.TRUE.equals(request.getAttribute(MerchantWebAuth.VERIFIED));
    }
    public boolean supports(MethodParameter method,Class<? extends HttpMessageConverter<?>> converter) {
        return applies(converter);
    }
    public boolean supports(MethodParameter method,Type type,Class<? extends HttpMessageConverter<?>> converter) {
        return applies(converter);
    }
    private static boolean decimal(String key) {
        return !Set.of("bossShortId","shortId","clientMessageId","gameId","playerShortId").contains(key)
            && (key.endsWith("Id") || key.endsWith("Ids") || key.endsWith("Cents") ||
                key.endsWith("_id") || key.endsWith("_cents") || Set.of("id","seq","copies","tiers").contains(key));
    }
    private static boolean safe(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToLong()
            && node.longValue()>=-9007199254740991L && node.longValue()<=9007199254740991L;
    }
    private static JsonNode numbers(JsonNode node,String field,boolean in,int depth) {
        require(depth<=48,40000);
        if(node instanceof ObjectNode map) {
            map.properties().forEach(e->e.setValue(numbers(e.getValue(),e.getKey(),in,depth+1)));
        } else if(node instanceof ArrayNode list) {
            for(int n=0;n<list.size();n++)list.set(n,numbers(list.get(n),field,in,depth+1));
        } else if(node!=null && !node.isNull()) {
            if(!in && node.isNumber() && decimal(field))
                return TextNode.valueOf(node.decimalValue().toBigIntegerExact().toString());
            if(!in && node.isIntegralNumber() && !safe(node))return TextNode.valueOf(node.asText());
            if(in && decimal(field)) {
                require(node.isTextual() || safe(node),40000);
                require(node.asText().matches("0|[1-9][0-9]{0,18}"),40000);
                try {return LongNode.valueOf(Long.parseLong(node.asText()));}
                catch(NumberFormatException ex){throw fail(40000);}
            }
            if(in && (field.endsWith("Bps") || field.equals("bps")))
                require(safe(node) && node.longValue()>=0 && node.longValue()<=10000,40000);
        }
        return node;
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage input,MethodParameter method,Type type,
                                          Class<? extends HttpMessageConverter<?>> converter) throws IOException {
        var bytes=input.getBody().readNBytes(1_048_577);
        require(bytes.length<=1_048_576,41300);
        try {
            var node=json.readTree(bytes);
            require(node!=null && !node.isNull(),40000);
            var encoded=json.writeValueAsBytes(numbers(node,"",true,0));
            return new HttpInputMessage() {
                public HttpHeaders getHeaders(){return input.getHeaders();}
                public InputStream getBody(){return new ByteArrayInputStream(encoded);}
            };
        } catch(com.fasterxml.jackson.core.JsonProcessingException bad){throw fail(40000);}
    }
    public Object beforeBodyWrite(Object body,MethodParameter method,MediaType type,
        Class<? extends HttpMessageConverter<?>> converter,ServerHttpRequest req,ServerHttpResponse res) {
        if(body instanceof Api<?> api && api.code()==200)
            return ok(numbers(json.valueToTree(api.data()),"",false,0));
        return body;
    }
}
