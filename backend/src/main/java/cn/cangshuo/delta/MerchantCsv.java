package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import org.springframework.http.*;
import static cn.cangshuo.delta.Api.require;

// Fixed projection only: the caller supplies column names, never customer input or arbitrary SQL.
final class MerchantCsv {
    private MerchantCsv() {}
    private static String field(Object value) {
        String raw=Objects.toString(value,"");
        if(value instanceof Number && raw.matches("-?[0-9]+"))return raw;
        StringBuilder text=new StringBuilder();
        raw.codePoints().forEach(c->{
            if(Character.isISOControl(c) || Character.getType(c)==Character.FORMAT
                    || c==0x2028 || c==0x2029) text.append(' ');
            else text.appendCodePoint(c);
        });
        String cleaned=text.toString();
        String normalized=Normalizer.normalize(cleaned,Normalizer.Form.NFKC).stripLeading();
        // Never let an importer's whitespace trimming expose a formula or coerce an ID into a float.
        if(!normalized.isEmpty() && ("=+-@".indexOf(normalized.charAt(0))>=0
            || normalized.matches("[0-9]+")))cleaned="'"+cleaned;
        return "\""+cleaned.replace("\"","\"\"")+"\"";
    }
    static ResponseEntity<byte[]> download(String name,List<String> header,List<? extends List<?>> rows) {
        require(name.matches("[a-zA-Z0-9_-]{1,64}") && !header.isEmpty() && header.size()<=64
            && rows.size()<=10000,40000);
        var output=new StringBuilder();
        row(output,header);
        for(var values:rows) {
            require(values.size()==header.size(),40000);
            row(output,values);
            require(output.length()<=4_194_304,41300);
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+name+".csv\"")
            .header("X-Content-Type-Options","nosniff").cacheControl(CacheControl.noStore())
            .body(output.toString().getBytes(StandardCharsets.UTF_8));
    }
    private static void row(StringBuilder target,List<?> values) {
        var line=new StringJoiner(",");
        for(var value:values)line.add(field(value));
        target.append(line).append("\r\n");
    }
}
