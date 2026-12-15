package cn.cangshuo.delta;

import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static cn.cangshuo.delta.Api.*;

/** Compatibility policy for recognized Android traffic, not device/build attestation. */
@Component
class AndroidReleaseGate {
    static final String CLIENT="APP_ANDROID", BUILD="X-App-Build";
    static final int REQUIRED=42600;
    static final String REASON="ANDROID_UPDATE_REQUIRED";
    private final Db db;
    AndroidReleaseGate(Db db){this.db=db;}

    record Decision(OpsController.Release policy,boolean blocked,boolean androidTraffic) {}
    Decision check(List<String> clients,List<String> builds,Tokens.Auth auth,boolean lock) {
        boolean declared=clients.contains(CLIENT);
        boolean issued=auth!=null && CLIENT.equals(auth.clientType());
        if(!declared && !issued)return new Decision(null,false,false);
        if(lock)anchor(db,false);
        // Indexed lookup of the effective published revision, never a pending proposal or legacy recommendation.
        var row=OpsPolicy.active(db,"A10",CLIENT,lock);
        if(row==null)return new Decision(null,false,true);
        var policy=OpsPolicy.parse(row.get("body"),OpsController.Release.class);
        require(policy!=null && policy.client()==OpsController.Client.APP_ANDROID && policy.minimumCode()!=null
            && policy.latestCode()!=null && policy.rolloutBps()!=null && policy.minimumCode()>=0
            && policy.latestCode()>0 && policy.minimumCode()<=policy.latestCode()
            && policy.rolloutBps()>=0 && policy.rolloutBps()<=10000
            && policy.latestName()!=null && policy.notes()!=null,50300);
        if(policy.minimumCode()==0)return new Decision(policy,false,true);
        require(clients.size()==1 && declared && (auth==null || issued),40100);
        return new Decision(policy,build(builds)<policy.minimumCode(),true);
    }

    // V010 supplies this stable PK row, including before the first signed A10 publication.
    // Its legacy display value is not a floor. The owner accounts are locked before this
    // row; a publisher takes the exclusive side before reading or publishing the policy.
    static void anchor(Db db,boolean publish) {
        require(TransactionSynchronizationManager.isActualTransactionActive(),50300);
        require(db.find("""
            SELECT 1 FROM plat_system_config WHERE config_key='android_latest_code'
            """+(publish?" FOR UPDATE":" FOR SHARE"))!=null,50300);
    }

    private static int build(List<String> values) {
        if(values.size()!=1)return 0;
        String header=values.getFirst();
        if(!header.matches("[1-9][0-9]{0,9}"))return 0;
        try {return Integer.parseInt(header);}
        catch(NumberFormatException invalid){return 0;}
    }

    // Resolved Spring route + exact verb. Allow no credential issuance or private lookups.
    static boolean recovery(String method,String route) {
        if("GET".equals(method))return "/api/v1/bootstrap".equals(route)||"/api/v1/auth/challenge".equals(route);
        return "POST".equals(method) && switch(route) {
            case "/api/v1/account/logout", "/api/v1/account/devices/{id}/revoke",
                 "/api/v1/account/push/revoke", "/api/v1/account/delete-request/withdraw" -> true;
            default -> false;
        };
    }
}
