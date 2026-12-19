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

    static final long MAX_APK_BYTES=200L*1024*1024;
    record Artifact(String mode,String url,String sha,long bytes) {}
    record Decision(OpsController.Release policy,boolean blocked,boolean androidTraffic,Artifact artifact) {}

    static boolean validPackage(String url,String sha,long bytes) {
        return url!=null && url.matches("https://club[.]idcgov[.]cn/releases/android/[A-Za-z0-9][A-Za-z0-9._-]{0,127}[.]apk")
            && sha!=null && sha.matches("[0-9a-f]{64}") && bytes>0 && bytes<=MAX_APK_BYTES;
    }

    Decision check(List<String> clients,List<String> builds,Tokens.Auth auth,boolean lock) {
        boolean declared=clients.contains(CLIENT);
        boolean issued=auth!=null && CLIENT.equals(auth.clientType());
        if(!declared && !issued)return new Decision(null,false,false,null);
        if(lock)anchor(db,false);
        var row=OpsPolicy.active(db,"A10",CLIENT,lock);
        var signed=row==null?null:OpsPolicy.parse(row.get("body"),OpsController.Release.class);
        if(row!=null)require(validPolicy(signed),50300);
        var policy=signed;
        Artifact artifact=null;
        var pkg=db.find("""
            SELECT version_code,version_name,minimum_code,rollout_bps,notes,update_mode,download_url,apk_sha256,apk_bytes
            FROM app_release_package WHERE client_type=? AND status='ACTIVE'
            ORDER BY version_code DESC LIMIT 1
            """+(lock?" FOR SHARE":""),CLIENT);
        if(pkg!=null) {
            long latest=Db.num(pkg,"version_code"), requestedMin=Db.num(pkg,"minimum_code"), rollout=Db.num(pkg,"rollout_bps");
            String mode=pkg.get("update_mode").toString(),url=pkg.get("download_url").toString(),sha=pkg.get("apk_sha256").toString();
            long bytes=Db.num(pkg,"apk_bytes");
            boolean isolatedMandatory="MANDATORY".equals(mode) && requestedMin>0 && requestedMin<=latest
                && rollout==10000 && db.isolated(lock);
            boolean optional="OPTIONAL".equals(mode) && requestedMin==0;
            // A console recommendation cannot replace a higher independent release or lower its mandatory floor.
            if(validPackage(url,sha,bytes) && (optional || isolatedMandatory)
                && latest>0 && latest<=Integer.MAX_VALUE && rollout>=0 && rollout<=10000
                && (signed==null || latest>=signed.latestCode())) {
                int floor=Math.max(signed==null?0:signed.minimumCode(),(int)requestedMin);
                policy=new OpsController.Release(OpsController.Client.APP_ANDROID,(int)latest,pkg.get("version_name").toString(),
                    floor,(int)rollout,pkg.get("notes").toString());
                artifact=new Artifact(mode,url,sha,bytes);
            }
        }
        if(policy==null)return new Decision(null,false,true,null);
        require(validPolicy(policy),50300);
        if(policy.minimumCode()==0)return new Decision(policy,false,true,artifact);
        require(clients.size()==1 && declared && (auth==null || issued),40100);
        return new Decision(policy,build(builds)<policy.minimumCode(),true,artifact);
    }

    private static boolean validPolicy(OpsController.Release policy) {
        return policy!=null && policy.client()==OpsController.Client.APP_ANDROID && policy.minimumCode()!=null
            && policy.latestCode()!=null && policy.rolloutBps()!=null && policy.minimumCode()>=0
            && policy.latestCode()>0 && policy.minimumCode()<=policy.latestCode()
            && policy.rolloutBps()>=0 && policy.rolloutBps()<=10000
            && policy.latestName()!=null && policy.notes()!=null;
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
            case "/api/v1/account/logout", "/api/v1/auth/refresh/logout", "/api/v1/account/devices/{id}/revoke",
                 "/api/v1/account/push/revoke", "/api/v1/account/delete-request/withdraw" -> true;
            default -> false;
        };
    }
}
