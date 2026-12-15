package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

@RestController
@RequestMapping("/platform-api/v1/ops/lifecycle")
class PlatformLifecycleController {
    private final Db db;
    private final PlatformSession web;
    private final OpsSubjects subjects;
    private final PlatformCatalogMedia media;
    private final PlatformLifecycleIntake intake;
    private final PlatformLifecycleRunoff runoff;
    PlatformLifecycleController(Db db,PlatformSession web,OpsSubjects subjects,PlatformCatalogMedia media,
                                PlatformLifecycleIntake intake,PlatformLifecycleRunoff runoff) {
        this.db=db;this.web=web;this.subjects=subjects;this.media=media;this.intake=intake;this.runoff=runoff;
    }

    @GetMapping("/dashboard") @PlatformAccess("A1.read")
    Api<?> dashboard() {
        return web.read("lifecycle:dashboard",()->{
            var data=subjects.dashboard();
            data.putAll(db.one("""
                SELECT (SELECT COUNT(*) FROM club_tenant WHERE is_official_demo=0) clubs,
                  (SELECT COUNT(*) FROM usr_account WHERE account_status<>'DELETED') users,
                  (SELECT COUNT(*) FROM trd_order o JOIN club_tenant t USING(club_id) WHERE t.is_official_demo=0) orders,
                  (SELECT COUNT(*) FROM usr_merchant_intake WHERE state='PENDING_IDENTITY'
                       AND expires_at>UTC_TIMESTAMP(3)) intakeCount,
                  (SELECT COUNT(*) FROM club_tenant t LEFT JOIN gov_close_request r USING(club_id)
                       LEFT JOIN plat_lc_runoff_ticket p ON p.club_id=t.club_id AND p.ticket_id=(
                          SELECT MAX(q.ticket_id) FROM plat_lc_runoff_ticket q WHERE q.club_id=t.club_id)
                       LEFT JOIN plat_lc_owner_response a ON a.club_id=p.club_id AND a.ticket_id=p.ticket_id
                       WHERE t.club_status<>'CLOSED' AND (r.club_id IS NOT NULL OR (p.ticket_id IS NOT NULL
                         AND (a.action='ACCEPT' OR (a.ticket_id IS NULL
                           AND p.requested_at>=UTC_TIMESTAMP(3)-INTERVAL 2 DAY))))) runoffCount,
                  (SELECT COUNT(*) FROM merchant_payment_change c LEFT JOIN merchant_payment_change_receipt r
                       USING(club_id,request_id) WHERE r.request_id IS NULL) referralCount
                """));
            data.put("revision",configRevision());
            return data;
        });
    }
    private String configRevision() {
        var rows=db.list("""
            SELECT config_key,config_value,updated_at,updated_by FROM plat_system_config
            WHERE config_key IN ('maintenance_enabled','maintenance_message','maintenance_recovery_at')
            ORDER BY config_key
            """);
        require(rows.size()==3,50300);
        return sha(web.encode(rows));
    }
    record Maintenance(@NotNull @JsonDeserialize(using=IntakeBoolean.class) Boolean enabled,
                       @NotBlank @Size(max=160) String message,@NotNull @Size(max=24) String recoveryAt,
                       @NotBlank @Pattern(regexp="[a-f0-9]{64}") String revision,@NotNull String currentPassword) {
        @Override public String toString(){return "[maintenance]";}
    }
    @PostMapping("/maintenance") @PlatformAccess("A1.write")
    Api<?> maintenance(@Valid @RequestBody Maintenance c) {
        var edits=Map.of("maintenance_enabled",c.enabled()?"1":"0","maintenance_message",c.message().strip(),
                         "maintenance_recovery_at",c.recoveryAt());
        return web.confirmedWrite("lifecycle:maintenance",List.of(c.revision(),edits),c.currentPassword(),()->{
            OpsSubjects.publicText(c.message());
            if(!c.recoveryAt().isEmpty()) {
                try {require(c.enabled() && Instant.parse(c.recoveryAt()).isAfter(Instant.now()),40000);}
                catch(DateTimeException invalid){throw fail(40000);}
            }
            db.one("SELECT config_value FROM plat_system_config WHERE config_key='maintenance_enabled' FOR UPDATE");
            require(c.revision().equals(configRevision()),40907);
            edits.forEach((k,v)->{
                db.update("UPDATE plat_system_config SET config_value=?,updated_by=? WHERE config_key=?",v,web.actor(),k);
                require(v.equals(db.one("SELECT config_value FROM plat_system_config WHERE config_key=?",k).get("config_value")),40907);
            });
            return Map.of("status","PUBLISHED","enabled",c.enabled());
        });
    }

    @GetMapping("/intakes/{application}") @PlatformAccess("A2.read")
    Api<?> detail(@PathVariable long application) {
        return web.read("intake:review:"+application,()->intake.detail(application));
    }
    @GetMapping("/intakes/{application}/evidence") @PlatformAccess("A2.read")
    Api<?> evidence(@PathVariable long application,jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store, private");
        return web.read("intake:evidence:"+application,()->intake.preview(application));
    }
    record Decision(@NotNull @Pattern(regexp="OPEN|REJECT|TRANSFER") String action,
                    @NotNull @Size(max=180) String reason,@Positive Long clubId,@Positive Long screeningId,
                    @NotBlank @Pattern(regexp="[a-f0-9]{64}") String revision,
                    @NotNull String currentPassword) {
        @Override public String toString(){return "[admission decision]";}
    }
    @PostMapping("/intakes/{application}/decision") @PlatformAccess("A2.write")
    Api<?> decide(@PathVariable long application,@RequestBody @Valid Decision c) {
        require(application>0 && c.screeningId()==null && ("TRANSFER".equals(c.action())==(c.clubId()!=null)),40000);
        return web.confirmedWrite("intake:"+c.action()+":"+application,
            Arrays.asList(c.action(),c.clubId(),c.revision(),sha(c.reason())),c.currentPassword(),
            ()->intake.decide(application,c));
    }

    @PostMapping("/intakes/{application}/finalize") @PlatformAccess("A2.approve")
    Api<?> finalizeIntake(@PathVariable long application,@RequestBody @Valid Decision c) {
        require(application>0 && c.screeningId()!=null && !"REJECT".equals(c.action())
            && ("TRANSFER".equals(c.action())==(c.clubId()!=null)),40000);
        return web.confirmedWrite("intake:finalize:"+application,
            Arrays.asList(c.action(),c.clubId(),c.revision(),c.screeningId(),sha(c.reason())),c.currentPassword(),
            ()->intake.reauthorize(application,c),()->intake.finalizeIntake(application,c));
    }

    static Map<String,Object> shop(Db db,long club) {
        require(club>0,40000);
        var row=db.one("""
            SELECT t.club_id clubId,t.club_name name,t.profile_text profile,t.club_status status,
                t.logo_media_id logoId,t.is_official_demo official,t.lifecycle_revision serial,
                t.updated_at edited,t.owner_user_id ownerId,EXISTS(SELECT 1 FROM gov_close_request r
                   WHERE r.club_id=t.club_id) closing
            FROM club_tenant t WHERE t.club_id=? FOR UPDATE
            """,club);
        return row;
    }
    private String revision(Map<String,Object> row) {return sha(web.encode(row));}
    @GetMapping("/clubs/{club}") @PlatformAccess("A3.read")
    Api<?> club(@PathVariable long club) {
        return web.read("club:"+club,()->{
            var row=shop(db,club);
            String revision=revision(row);
            row.keySet().removeAll(List.of("ownerId","serial","edited"));
            row.put("revision",revision);
            if(web.isSuperAdmin())row.put("owner",db.one("""
                SELECT u.boss_short_id shortId FROM club_tenant t JOIN usr_account u ON t.owner_user_id=u.user_id
                WHERE t.club_id=?
                """,club).get("shortId"));
            return row;
        });
    }
    record Edit(@NotBlank @Size(max=64) String name,@NotNull @Size(max=500) String profile,@Positive Long logoId,
                @NotBlank @Pattern(regexp="[a-f0-9]{64}") String revision,@NotNull String currentPassword) {
        @Override public String toString(){return "[shop profile]";}
    }
    @PostMapping("/clubs/{club}/profile") @PlatformAccess("A3.write")
    Api<?> profile(@PathVariable long club,@Valid @RequestBody Edit c) {
        return web.confirmedWrite("club:profile:"+club,Arrays.asList(c.name(),c.profile(),c.logoId(),c.revision()),
            c.currentPassword(),web::requireSuperAdmin,()->{
                var row=shop(db,club);
                require(revision(row).equals(c.revision()) && !flag(row,"closing")
                    && !"CLOSED".equals(row.get("status")),40907);
                OpsSubjects.publicText(c.name());OpsSubjects.publicText(c.profile());
                require(!c.name().contains("\n"),40000);
                if(c.logoId()!=null)media.image(club,c.logoId());
                require(db.update("""
                    UPDATE club_tenant SET club_name=?,profile_text=?,logo_media_id=?,
                      lifecycle_revision=lifecycle_revision+1 WHERE club_id=? AND club_status<>'CLOSED'
                    """,c.name().strip(),c.profile().strip(),c.logoId(),club)==1,40907);
                return Map.of("status","UPDATED","clubId",club);
            });
    }
    record State(@NotNull @Pattern(regexp="ENABLE|DISABLE|FREEZE|UNFREEZE") String action,
                 @NotBlank @Pattern(regexp="[a-f0-9]{64}") String revision,@NotNull String currentPassword) {
        @Override public String toString(){return "[shop status]";}
    }
    @PostMapping("/clubs/{club}/status") @PlatformAccess("A3.write")
    Api<?> status(@PathVariable long club,@Valid @RequestBody State c) {
        return web.confirmedWrite("club:status:"+club,List.of(c.revision(),c.action()),c.currentPassword(),
            web::requireSuperAdmin,()->{
                var row=shop(db,club);
                require(club!=1 && !flag(row,"official"),40302);
                require(!flag(row,"closing") && revision(row).equals(c.revision()),40907);
                String before=switch(c.action()) {
                    case "ENABLE" -> "INACTIVE";
                    case "UNFREEZE" -> "FROZEN";
                    default -> "ACTIVE";
                };
                String after=switch(c.action()) {
                    case "DISABLE" -> "INACTIVE";
                    case "FREEZE" -> "FROZEN";
                    default -> "ACTIVE";
                };
                require(before.equals(row.get("status")),40907);
                // Inactive shops cannot serve orders or receive refunds. Never strand obligations.
                if(before.equals("ACTIVE"))runoff.requireIdle(club);
                require(db.update("""
                    UPDATE club_tenant SET club_status=?,lifecycle_revision=lifecycle_revision+1
                    WHERE club_id=? AND club_status=? AND is_official_demo=0
                    """,after,club,before)==1,40907);
                return Map.of("status",after,"clubId",club);
            });
    }

    record Payment(@NotNull @Pattern(regexp="[1-9][0-9]{7,11}") String receiver,
                   @NotNull @Pattern(regexp="wx[0-9a-f]{16}") String app,
                   @NotNull @Pattern(regexp="(?!0{64})[0-9a-f]{64}") String evidence,
                   @NotNull @PositiveOrZero Long previousVersion,@NotNull String currentPassword) {
        @Override public String toString(){return "[payment application]";}
    }
    @PostMapping("/clubs/{club}/payments") @PlatformAccess("A3.write")
    Api<?> payment(@PathVariable long club,@Valid @RequestBody Payment c) {
        require(club>1,40302);
        require(c.previousVersion()<Long.MAX_VALUE,40000);
        var terms=new PaymentGovernance.Terms(c.receiver(),c.app(),"kms://wechat/club-"+club+"-v"+Math.addExact(c.previousVersion(),1),c.evidence());
        return web.confirmedWrite("club:payment:"+club,List.of(c.previousVersion(),sha(web.encode(terms))),
            c.currentPassword(),web::requireFinancialCustody,()->{
                runoff.requireActivationSchema();
                var t=db.one("""
                    SELECT t.owner_user_id,t.wechat_pay_enabled,t.company_name,t.unified_credit_code,
                      COALESCE(v.config_version,0) version,
                      COALESCE(t.custom_fee_rate_bps,IF(d.config_value REGEXP '^[0-9]{1,5}$',
                          CAST(d.config_value AS SIGNED),-1)) rate
                    FROM club_tenant t LEFT JOIN plat_system_config d ON d.config_key='default_fee_bps'
                    LEFT JOIN pay_config_version v ON v.club_id=t.club_id AND v.state='ACTIVE' AND v.is_verified=1
                    WHERE t.club_id=? AND t.is_official_demo=0 AND t.club_status='ACTIVE'
                      AND NOT EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=t.club_id) FOR UPDATE
                    """,club);
                long previous=db.number("SELECT COALESCE(MAX(config_version),0) FROM pay_config_version WHERE club_id=?",club);
                require(previous==c.previousVersion() && previous<Long.MAX_VALUE && num(t,"rate")>=0 && num(t,"rate")<=10000,40907);
                require(db.find("""
                    SELECT 1 FROM pay_config_version p LEFT JOIN plat_lc_payment_draft w USING(club_id,channel,config_version)
                    LEFT JOIN pcf_activation_review r USING(club_id,config_version)
                    WHERE (p.receiver_ref=? AND p.is_verified=1)
                     OR (p.club_id=? AND p.state='DRAFT' AND r.outcome IS NULL AND (w.created_at IS NULL OR
                         w.created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY)) LIMIT 1 FOR SHARE
                    """,terms.receiver(),club)==null,40907);
                long version=previous+1;
                String subject=sha(num(t,"owner_user_id")+":"+sha((String)t.get("company_name"))+":"
                    +sha((String)t.get("unified_credit_code")));
                String snapshot=sha("CONFIG:"+terms.binding(club,version,subject)+":"+num(t,"version")+":"
                    +num(t,"rate")+":"+flag(t,"wechat_pay_enabled"));
                db.update("""
                    INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,
                      credential_ref,evidence_ref,operator_id) VALUES(?,'WECHAT_ISV_PS',?,?,?,?,?,?)
                    """,club,version,terms.receiver(),terms.app(),terms.credential(),terms.evidence(),web.actor());
                db.update("""
                    INSERT INTO plat_lc_payment_draft(club_id,config_version,maker,maker_revision,scope_digest)
                    VALUES(?,?,?,?,UNHEX(?))
                    """,club,version,web.actor(),web.revision(),snapshot);
                return Map.of("status","DRAFT","version",version,"clubId",club);
            });
    }
    record Referral(@NotNull @Pattern(regexp="REFERRED|DECLINED") String outcome,@NotNull String currentPassword) {
        @Override public String toString(){return "[referral]";}
    }
    @PostMapping("/clubs/{club}/referrals/{id}") @PlatformAccess("A3.write")
    Api<?> receipt(@PathVariable long club,@PathVariable long id,@RequestBody @Valid Referral c) {
        return web.confirmedWrite("referral:"+club+":"+id,List.of(club,id,c.outcome()),c.currentPassword(),()->{
            db.one("""
                SELECT 1 FROM merchant_payment_change q JOIN club_tenant t ON t.club_id=q.club_id
                JOIN club_staff s ON s.club_id=q.club_id AND s.staff_id=q.opened_by_staff_id
                WHERE q.club_id=? AND q.request_id=? AND t.is_official_demo=0 AND t.club_status='ACTIVE'
                  AND s.user_id<>? AND t.owner_user_id<>? FOR UPDATE
                """,club,id,web.actor(),web.actor());
            db.update("""
                INSERT INTO merchant_payment_change_receipt(club_id,request_id,platform_handler,outcome) VALUES(?,?,?,?)
                """,club,id,web.actor(),c.outcome());
            return Map.of("clubId",club,"requestId",id,"status",c.outcome());
        });
    }
}
