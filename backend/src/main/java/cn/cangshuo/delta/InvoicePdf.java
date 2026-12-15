package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import static cn.cangshuo.delta.Api.require;

/** Small, bounded envelope check for an opaque invoice original. No PDF
 * rendering, decompression, signature validation, or tax-service call. */
final class InvoicePdf {
    private InvoicePdf() {}
    private static final Pattern HEADER=Pattern.compile("\\A%PDF-(?:1\\.[0-7]|2\\.0)[\\r\\n]");
    private static final Pattern XREF_START=Pattern.compile(
        "\\Axref[ \\t]*[\\r\\n]+[ \\t]*[0-9]{1,10}[ \\t]+[0-9]{1,10}[ \\t]*[\\r\\n]+"
            +"[0-9]{10}[ \\t]+[0-9]{5}[ \\t]+[nf](?=[ \\t\\r\\n])");
    private static final Pattern OBJECT_START=Pattern.compile(
        "\\A[0-9]{1,10}[ \\t]+[0-9]{1,5}[ \\t]+obj(?=[ \\t\\r\\n])");
    private static final Pattern XREF_TYPE=Pattern.compile("/Type[ \\t\\r\\n]*/XRef(?=[ \\t\\r\\n<>/])");
    private static final Pattern TRAILER_ANCHOR=Pattern.compile(
        "/(?:Root[ \\t\\r\\n]+[0-9]{1,10}[ \\t\\r\\n]+[0-9]{1,5}[ \\t\\r\\n]+R|Prev[ \\t\\r\\n]+[0-9]{1,10})(?=[ \\t\\r\\n<>/])");
    private static final Pattern TRAILER_SIZE=Pattern.compile("/Size[ \\t\\r\\n]+[1-9][0-9]{0,9}(?=[ \\t\\r\\n<>/])");

    private static boolean space(char c) {
        return c==' ' || c=='\t' || c=='\n' || c=='\r' || c=='\f';
    }

    static void validate(byte[] source) {
        require(source.length>=100 && source.length<=1_048_576,40000);
        // ISO-8859-1 keeps byte offsets exact without interpreting the contents.
        String data=new String(source,StandardCharsets.ISO_8859_1);
        require(HEADER.matcher(data).find(),40000);
        int end=data.length();
        while(end>0 && space(data.charAt(end-1)))end--;
        int endMarker=end-5;
        require(endMarker>=0 && data.startsWith("%%EOF",endMarker),40000);
        int locator=data.lastIndexOf("startxref",endMarker-1);
        require(locator>=9 && endMarker-locator<=256 && space(data.charAt(locator-1)),40000);
        int at=locator+9;
        require(at<endMarker && space(data.charAt(at)),40000);
        while(at<endMarker && space(data.charAt(at)))at++;
        long target=0;
        int digits=0;
        while(at<endMarker && data.charAt(at)>='0' && data.charAt(at)<='9') {
            target=target*10+(data.charAt(at++)-'0');
            require(++digits<=10 && target<locator,40000);
        }
        require(digits>0 && target>=9 && at<endMarker && space(data.charAt(at)),40000);
        while(at<endMarker && space(data.charAt(at)))at++;
        require(at==endMarker && space(data.charAt((int)target-1)),40000);
        int offset=(int)target;
        String prefix=data.substring(offset,Math.min(locator,offset+512));
        String dict;
        if(XREF_START.matcher(prefix).find()) {
            int trailer=data.lastIndexOf("trailer",locator-1);
            require(trailer>=offset && locator-trailer<=8192 && space(data.charAt(trailer-1)),40000);
            dict=data.substring(trailer+7,locator).strip();
        } else {
            require(OBJECT_START.matcher(prefix).find(),40000);
            int open=data.indexOf("<<",offset);
            int stream=data.indexOf("stream",offset);
            require(open>=offset && stream>open && stream-offset<=8192 && stream+6<locator
                && (data.charAt(stream+6)=='\r' || data.charAt(stream+6)=='\n'),40000);
            dict=data.substring(open,stream).strip();
            require(XREF_TYPE.matcher(dict).find(),40000);
        }
        require(dict.startsWith("<<") && dict.endsWith(">>") && TRAILER_SIZE.matcher(dict).find()
            && TRAILER_ANCHOR.matcher(dict).find() && !dict.contains("/Encrypt"),40000);
    }
}
