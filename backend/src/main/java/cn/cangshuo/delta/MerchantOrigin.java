package cn.cangshuo.delta;

import java.net.URI;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.require;

@Component
final class MerchantOrigin {
    private final String external;
    private final String authority;
    MerchantOrigin(@Value("${delta.merchant.public-origin:}") String external) {
        this.external=external;
        if(external.isEmpty()){authority="";return;}
        var url=URI.create(external);
        if(!"https".equals(url.getScheme()) || url.getHost()==null || url.getUserInfo()!=null
            || !external.equals("https://"+url.getRawAuthority()) || url.getPort()>65535 || url.getPort()==0)
            throw new IllegalArgumentException("Merchant public origin must be an exact HTTPS origin");
        authority=url.getRawAuthority();
    }
    String external(){return external;}
    void verify(String scheme,String host,String peer,String origin) {
        boolean local=peer!=null && Set.of("127.0.0.1","::1","0:0:0:0:0:0:0:1").contains(peer);
        String expected=scheme+"://"+host;
        if(!external.isEmpty()) {
            // TLS terminates on the same host. Trust only its loopback hop plus configured public Host.
            require(local && authority.equalsIgnoreCase(host),40302);
            expected=external;
        }
        if(origin!=null)require(expected.equalsIgnoreCase(origin),40302);
    }
}
