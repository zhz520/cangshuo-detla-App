package cn.cangshuo.delta;

import java.time.LocalDate;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

/** Context is reduced to local signal categories and speaker relationship before leaving SQL. */
@RestController
@RequestMapping("/platform-api/v1/ops/publishing")
class WebSignals {
    private final PlatformSession web;
    private final Db db;
    private final DailySignals signals;
    private final WebPublishing publishing;
    WebSignals(PlatformSession web,Db db,DailySignals signals,WebPublishing publishing) {
        this.web=web;this.db=db;this.signals=signals;this.publishing=publishing;
    }
    record Scan(@NotNull @Positive Long clubId,@NotNull LocalDate date,String currentPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }
    enum Decision { RESOLVED, DISMISSED, RESTRICTED }
    record Handle(@NotNull @Positive Long clubId,@NotNull LocalDate date,@NotNull @Positive Long signalId,
                  @NotNull Decision action,@NotNull @Pattern(regexp="[a-f0-9]{64}") String snapshot,String currentPassword) {
        @Override public String toString(){return "[REDACTED]";}
    }

    @GetMapping("/signals") @PlatformAccess("A8.read")
    Api<?> alerts(@RequestParam long clubId,@RequestParam(required=false) LocalDate date) {
        var day=date==null?FinanceReports.yesterday():date;
        DailySignals.validate(clubId,day);
        return web.read("ops.A8."+clubId+"."+day,()->{
            db.one("SELECT 1 FROM club_tenant WHERE club_id=?",clubId);
            var scan=db.find("SELECT sampled FROM plat_chat_scan WHERE club_id=? AND business_day=?",clubId,day);
            return Map.of("clubId",Long.toString(clubId),"date",day.toString(),"observed",scan!=null,
                "sampled",scan==null?0:Math.toIntExact(num(scan,"sampled")),"alerts",db.list("""
                    SELECT CAST(s.signal_id AS CHAR) signalId,s.category,
                      COALESCE(h.disposition,'OPEN') disposition,
                      DATE_FORMAT(m.sent_at+INTERVAL 8 HOUR,'%H:%i') AS `localTime`
                    FROM plat_chat_signal s JOIN chat_message m USING(club_id,conversation_id,message_id)
                    LEFT JOIN plat_chat_handling h USING(club_id,business_day,signal_id)
                    WHERE s.club_id=? AND s.business_day=? ORDER BY m.sent_at DESC,s.signal_id
                    """,clubId,day));
        });
    }
    @PostMapping("/scan") @PlatformAccess("A8.write")
    Api<?> sample(@RequestBody @Valid Scan s) {
        return web.confirmedWrite("ops.A8.scan."+s.clubId()+"."+s.date(),List.of(s.clubId(),s.date().toString()),
            s.currentPassword(),web::requireSuperAdmin,()->{
                signals.sample(s.clubId(),s.date());
                return Map.of("state","SCANNED");
            });
    }

    private Map<String,Object> target(long club,LocalDate day,long id) {
        return db.one("""
            SELECT m.message_id,m.conversation_id,m.sender_id,m.sent_at,s.category,
              CASE WHEN %s THEN %s ELSE 'REMOVED' END observed
            FROM plat_chat_signal s JOIN chat_message m USING(club_id,conversation_id,message_id)
            JOIN usr_account u ON u.user_id=m.sender_id
            WHERE s.club_id=? AND s.business_day=? AND s.signal_id=? FOR SHARE
            """.formatted(DailySignals.TEXT,DailySignals.CLASSIFY),club,day,id);
    }
    private String stamp(long club,LocalDate day,long id,Map<String,Object> target) {
        return sha(web.encode(List.of(web.tokenDigest(),web.revision(),club,day.toString(),id,target)));
    }
    @GetMapping("/context") @PlatformAccess("A8.read")
    Api<?> context(@RequestParam long clubId,@RequestParam LocalDate date,@RequestParam long signalId) {
        DailySignals.validate(clubId,date);
        require(signalId>0,40000);
        return web.read("ops.A8.context."+clubId+"."+date+"."+signalId,()->{
            web.requireSuperAdmin();
            var m=target(clubId,date,signalId);
            require(m.get("category").equals(m.get("observed")),40907);
            var context=new ArrayList<Map<String,Object>>();
            for(boolean before:List.of(true,false)) {
                var order=before?"DESC":"ASC";
                var rows=db.list("""
                    SELECT IF(m.sender_id=?,'SAME','OTHER') speaker,%s category,
                      DATE_FORMAT(m.sent_at+INTERVAL 8 HOUR,'%%H:%%i') AS `localTime`
                    FROM chat_message m JOIN usr_account u ON u.user_id=m.sender_id
                    WHERE m.club_id=? AND m.conversation_id=? AND (m.sent_at,m.message_id) %s (?,?)
                      AND m.sent_at>=? AND m.sent_at<? AND %s
                    ORDER BY m.sent_at %s,m.message_id %s LIMIT 2
                    """.formatted(DailySignals.CLASSIFY,before?"<":">",DailySignals.TEXT,order,order),
                    m.get("sender_id"),clubId,m.get("conversation_id"),m.get("sent_at"),m.get("message_id"),
                    date.atStartOfDay().minusHours(8),date.atStartOfDay().plusHours(16));
                if(before) {
                    context.addAll(rows.reversed());
                    context.add(Map.of("speaker","TARGET","category",m.get("category"),"localTime",""));
                }else context.addAll(rows);
            }
            return Map.of("signalId",Long.toString(signalId),"context",context,"snapshot",stamp(clubId,date,signalId,m));
        });
    }

    @PostMapping("/signals") @PlatformAccess("A8.write")
    Api<?> handle(@RequestBody @Valid Handle h) {
        DailySignals.validate(h.clubId(),h.date());
        return web.confirmedWrite("ops.A8.handle."+h.clubId()+"."+h.signalId(),
            List.of(h.clubId(),h.date().toString(),h.signalId(),h.action(),h.snapshot()),h.currentPassword(),
            web::requireSuperAdmin,()->{
                var m=target(h.clubId(),h.date(),h.signalId());
                require(m.get("category").equals(m.get("observed"))
                    && h.snapshot().equals(stamp(h.clubId(),h.date(),h.signalId(),m)),40907);
                require(db.find("""
                    SELECT 1 FROM plat_chat_handling WHERE club_id=? AND business_day=? AND signal_id=? FOR UPDATE
                    """,h.clubId(),h.date(),h.signalId())==null,40907);
                if(h.action()==Decision.RESTRICTED) {
                    var person=db.one("SELECT boss_short_id FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR SHARE",
                        num(m,"sender_id"));
                    publishing.restrictSender(person.get("boss_short_id").toString());
                }
                db.update("""
                    INSERT INTO plat_chat_handling(club_id,business_day,signal_id,disposition,actor) VALUES(?,?,?,?,?)
                    """,h.clubId(),h.date(),h.signalId(),h.action().name(),web.actor());
                return Map.of("state",h.action().name());
            });
    }
}
