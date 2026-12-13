package cn.cangshuo.delta;

import java.time.LocalDate;
import org.slf4j.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/** Opt-in only. Missing provider/file transport can never authorize a PASS. */
@Component
@Profile("local & !prod")
@ConditionalOnProperty(name={"delta.jobs.enabled","delta.wx-sandbox"},havingValue="true")
class WeChatSettlementJobs {
    private static final Logger log=LoggerFactory.getLogger(WeChatSettlementJobs.class);
    private final Db db;
    private final Settlement settlement;
    private final PlatformTransactionManager manager;
    private final ObjectProvider<WeChatPayProvider> routes;
    private final ObjectProvider<WeChatBill.Files> files;
    private final FinanceAudit audit;
    private final FinanceReports reports;

    WeChatSettlementJobs(Db db,Settlement settlement,PlatformTransactionManager manager,
                         ObjectProvider<WeChatPayProvider> routes,ObjectProvider<WeChatBill.Files> files,
                         FinanceAudit audit,FinanceReports reports) {
        this.db=db; this.settlement=settlement; this.manager=manager;
        this.routes=routes; this.files=files; this.audit=audit; this.reports=reports;
    }

    @Scheduled(fixedDelay=60000)
    void release() {
        for(var route:routes) {
            var worker=new WeChatSettlement(db,settlement,route.profile(),route.wire(),manager);
            for(long id:worker.mature()) {
                try { worker.release(id); }
                catch(RuntimeException ex) { log.warn("Split remains held for club {}",route.profile().club()); }
            }
        }
    }

    @Scheduled(fixedDelay=30000)
    void follow() {
        for(var route:routes) {
            var worker=new WeChatSettlement(db,settlement,route.profile(),route.wire(),manager);
            for(long id:worker.due()) {
                try { worker.follow(id); }
                catch(RuntimeException ex) { log.warn("Original action not released for club {}",route.profile().club()); }
            }
        }
    }

    @Scheduled(cron="0 15 10,12 * * *",zone="Asia/Shanghai")
    void reconcile() {
        LocalDate day=FinanceReports.yesterday();
        for(var route:routes) {
            long club=route.profile().club();
            try {
                var transport=files.getIfUnique();
                if(transport!=null) new WeChatDayBook(db,route.profile(),route.wire(),transport,manager).ingest(day);
            } catch(RuntimeException ex) {
                log.warn("No verified replacement bill for club {} day {}",club,day);
            }
            if(db.isolated(false)) {
                reports.save(club,day);
                audit.save(club,day);
            }
        }
    }
}
