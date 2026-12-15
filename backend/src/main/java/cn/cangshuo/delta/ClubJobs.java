package cn.cangshuo.delta;

import java.util.function.LongConsumer;
import org.slf4j.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Db.num;

// Explicit opt-in: DELTA_JOBS_ENABLED=true. Tenant enumeration is the only
// global query. Each worker scopes its writes and transactions to one tenant.
@Component
@ConditionalOnProperty(name="delta.jobs.enabled",havingValue="true")
class ClubJobs {
    private static final Logger log=LoggerFactory.getLogger(ClubJobs.class);
    private final Db db;
    private final OrderTimeouts timeouts;
    private final BoosterShifts players;
    private final MerchantShifts staff;
    private final BoosterTeam teams;
    private final DispatchJobs dispatch;
    private final FinanceReports reports;
    private final FinanceAudit audit;
    private final MerchantReminders reminders;
    private final StaffHandoffs handoffs;

    ClubJobs(Db db,OrderTimeouts timeouts,BoosterShifts players,MerchantShifts staff,BoosterTeam teams,
             DispatchJobs dispatch,FinanceReports reports,FinanceAudit audit,MerchantReminders reminders,StaffHandoffs handoffs) {
        this.handoffs=handoffs;
        this.reminders=reminders;
        this.db=db; this.timeouts=timeouts; this.players=players; this.staff=staff; this.teams=teams;
        this.dispatch=dispatch; this.reports=reports; this.audit=audit;
    }

    @Scheduled(fixedDelay=5000)
    void escalate() { each("dispatch",true,dispatch::escalateDue); }

    @Scheduled(fixedDelay=60000)
    void minute() {
        each("booster-duty",true,players::applyDue);
        each("staff-duty",true,staff::applyDue);
        each("staff-handoff",true,handoffs::dispatch);
        each("cs-lock",false,timeouts::expireLocks);
        each("cs-follow-up",true,reminders::locks);
        each("unpaid",false,timeouts::cancelDue);
    }

    @Scheduled(fixedDelay=300000)
    void invitations() { each("invitations",false,teams::expireDue); }

    @Scheduled(fixedDelay=600000)
    void complete() { each("accept",true,timeouts::acceptDue); }

    @Scheduled(fixedDelay=600000)
    void shortTeams() { each("team-shortage",true,reminders::teams); }

    @Scheduled(cron="0 0 * * * *",zone="Asia/Shanghai")
    void pendingWithdrawals() { each("withdrawal-review",true,reminders::withdrawals); }

    @Scheduled(cron="0 10 * * * *",zone="Asia/Shanghai")
    void reminderRetention() { each("read-reminder-retention",false,reminders::purgeRead); }

    @Scheduled(cron="0 0 1 * * *",zone="Asia/Shanghai")
    void daily() {
        var day=FinanceReports.yesterday();
        each("daily",false,club->reports.save(club,day));
    }

    @org.springframework.beans.factory.annotation.Autowired private DailySignals signals;
    @Scheduled(cron="0 20 2 * * *",zone="Asia/Shanghai")
    void screenMessages() {
        var day=FinanceReports.yesterday();
        each("chat-screen",true,club->signals.sample(club,day));
    }

    @Scheduled(cron="0 30 9 * * *",zone="Asia/Shanghai")
    void reconcile() {
        var day=FinanceReports.yesterday();
        each("audit",false,club->audit.save(club,day));
    }

    private void each(String task,boolean activeOnly,LongConsumer process) {
        long cursor=0;
        while(true) {
            var clubs=db.list("""
                SELECT club_id FROM club_tenant WHERE club_id>? AND (?=0 OR club_status='ACTIVE')
                ORDER BY club_id LIMIT 128
                """,cursor,activeOnly?1:0);
            for(var tenant:clubs) {
                cursor=num(tenant,"club_id");
                try { process.accept(cursor); }
                catch(RuntimeException ex) {
                    log.error("Job {} club {} failed: {}",task,cursor,ex.getClass().getSimpleName());
                }
            }
            if(clubs.size()<128) return;
        }
    }
}
