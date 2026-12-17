package cn.cangshuo.delta;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@org.springframework.scheduling.annotation.EnableScheduling
@SpringBootApplication
public class DeltaApplication {
    public static void main(String[] args) {
        if(args.length>0 && OfflineOwnerOrderStop.COMMAND.equals(args[0])) {
            if(System.console()!=null) {
                System.out.println("OWNER_ORDER_STOP INVALID");
                System.exit(OfflineOwnerOrderStop.Outcome.INVALID.code);
            }
            System.exit(OfflineOwnerOrderStop.run(args,System.in,System.out));
            return;
        }
        if(args.length>0 && (OfflinePlatformAdmin.COMMAND.equals(args[0]) || OfflinePlatformAdmin.PROMOTE.equals(args[0])
                || OfflinePlatformAdmin.CUSTODY.equals(args[0]))) {
            if(System.console()!=null) {
                System.out.println("PLATFORM_BOOTSTRAP INVALID");
                System.exit(OfflinePlatformAdmin.Outcome.INVALID.code);
            }
            System.exit(OfflinePlatformAdmin.run(args,System.in,System.out));
            return;
        }
        SpringApplication.run(DeltaApplication.class, args);
    }
}
