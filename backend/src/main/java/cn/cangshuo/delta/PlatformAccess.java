package cn.cangshuo.delta;

import java.lang.annotation.*;
import java.util.*;
import static cn.cangshuo.delta.Api.*;

// A platform action cannot inherit an App, staff or class-level permission by accident.
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@interface PlatformAccess {
    String value();
}

enum PlatformRole {
    OPS_MAKER("write","A1 A3-B A7 A8 A9 A10 A11"),
    OPS_CHECKER("approve","A1 A3-B A7 A8 A9 A10 A11"),
    FINANCE_MAKER("write","A2 A3 A4 A5 A6 A13 A14 A15"),
    FINANCE_CHECKER("approve","A2 A3 A4 A5 A6 A13 A14 A15"),
    ACCESS_MAKER("write","A12"),
    ACCESS_CHECKER("approve","A12"),
    AUDITOR("read","A12"),
    OPERATIONS_READER("read","A1 A3-B A7 A8 A9 A10 A11"),
    FINANCE_READER("read","A2 A3 A4 A5 A6 A13 A14 A15"),
    MODERATION_MAKER("write","A7 A8 A9"),
    MODERATION_CHECKER("approve","A7 A8 A9"),
    BILLING_MAKER("write","A5 A6"),
    BILLING_CHECKER("approve","A5 A6"),
    PARTNER_MAKER("write","A13 A14 A15"),
    PARTNER_CHECKER("approve","A13 A14 A15");

    final Set<String> permissions;
    PlatformRole(String mode,String pages) {
        var grants=new TreeSet<String>();
        for(String page:pages.split(" ")) {
            grants.add(page+".read");
            grants.add(page+"."+mode);
        }
        permissions=Collections.unmodifiableSet(grants);
    }

    static Set<String> grants(Collection<String> roles) {
        require(roles!=null && !roles.isEmpty() && roles.size()<=values().length,40302);
        var grants=new TreeSet<String>();
        for(String role:roles) {
            require(role!=null,40302);
            try { grants.addAll(valueOf(role).permissions); }
            catch(IllegalArgumentException invalid){throw fail(40302);}
        }
        // Access custodians are provisioned out of band. No one can combine both sides of an approval.
        require(roles.size()==1 || Collections.disjoint(roles,List.of("ACCESS_MAKER","ACCESS_CHECKER")),40302);
        for(String code:grants) if(code.endsWith(".write"))
            require(!grants.contains(code.replace(".write",".approve")),40302);
        return grants;
    }
}
