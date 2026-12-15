package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.OpsWorkflow.Plan;

@RestController
@RequestMapping("/platform-api/v1/ops")
class OpsController {
    private final PlatformSession web;
    private final OpsWorkflow flow;
    private final OpsSubjects subjects;
    private final Db db;
    OpsController(PlatformSession web,OpsWorkflow flow,OpsSubjects subjects,Db db) {
        this.web=web; this.flow=flow; this.subjects=subjects; this.db=db;
    }
    record Change<T>(@NotNull @Min(0) @Max(2147483646) Long expected,@Valid @NotNull T value,
                     @Pattern(regexp="[a-f0-9]{64}") String intent) {}
    record Vote(@NotNull @Positive Long id,@NotNull Boolean accept,@NotNull @Pattern(regexp="[a-f0-9]{64}") String intent) {}
    record Maintenance(@NotNull Boolean enabled,@NotBlank @Size(max=160) String message,@NotNull @Size(max=25) String recoveryAt) {}
    record Demo(@NotBlank @Size(max=64) String name,@NotBlank @Size(max=100) String hours,
                @NotNull @Size(max=500) String notice,@Positive Long priceListId,Boolean clearPriceList) {}
    enum ReviewKind { CARD, STORE }
    enum Verdict { ESCALATE, ACKNOWLEDGE }
    record Media(@NotNull @Positive Long clubId,@NotNull ReviewKind kind,@NotNull @Positive Long itemId,
                 @NotNull @Min(0) Long revision,@NotNull Verdict verdict) {}
    record Screen(@NotNull @Positive Long clubId,@NotNull @Pattern(regexp="[0-9]{4}-[0-9]{2}-[0-9]{2}") String date,
                  @NotNull Verdict verdict) {}
    record Words(@NotNull @Size(max=256) List<@NotBlank @Size(min=2,max=30) String> terms) {}
    enum Scope { PERSON, DEVICE }
    enum Reason { FRAUD, HARASSMENT, PROHIBITED_CONTENT, REVOKE }
    record Block(@NotNull Scope scope,@NotNull @Pattern(regexp="[0-9]{7,8}") String bossShortId,
                 @NotNull Boolean blocked,@NotNull Reason reason,String targetRef) {
        @Override public String toString(){return "[REDACTED]";}
    }
    record Restriction(Scope scope,String alias,boolean blocked,Reason reason,String subjectDigest,
                       String targetRef,String shortProof) {}
    enum Client { APP_ANDROID, APP_IOS, APP_HARMONY }
    record Release(@NotNull Client client,@NotNull @Positive Integer latestCode,
                   @NotNull @Pattern(regexp="[0-9][0-9A-Za-z._-]{0,30}") String latestName,
                   @NotNull @PositiveOrZero Integer minimumCode,@NotNull @Min(0) @Max(10000) Integer rolloutBps,
                   @NotBlank @Size(max=600) String notes) {}
    record Domains(@NotEmpty @Size(max=8) List<@NotBlank @Size(max=250) String> origins) {}
    record Contract(@NotBlank @Size(max=7500) String terms,@NotBlank @Size(max=7500) String privacy) {}
    record Agreement(String version,String terms,String privacy) {}
    enum Referral { REFER_APPROVAL, REFER_REJECTION }
    record Closure(@NotNull @Positive Long requestId,@NotNull Referral referral) {}

    @GetMapping("/dashboard") @PlatformAccess("A1.read")
    Api<?> dashboard() {return web.read("ops.A1",()->flow.board("A1",subjects.dashboard()));}
    @GetMapping("/demo") @PlatformAccess("A3-B.read")
    Api<?> demo() {return web.read("ops.A3-B",()->flow.board("A3-B",subjects.demo()));}
    @GetMapping("/media") @PlatformAccess("A7.read")
    Api<?> media(@RequestParam long clubId) {
        require(clubId>0,40000);
        return web.read("ops.A7."+clubId,()->flow.board("A7",subjects.media(clubId),"MEDIA:"+clubId+":"));
    }
    @GetMapping("/compliance") @PlatformAccess("A8.read")
    Api<?> compliance(@RequestParam long clubId,@RequestParam(required=false) LocalDate date) {
        require(clubId>0,40000);
        var day=date==null?FinanceReports.yesterday():date;
        require(day.getYear()>=2000 && !day.isAfter(FinanceReports.yesterday()),40000);
        return web.read("ops.A8."+clubId+"."+day,()->flow.board("A8",subjects.screen(clubId,day),"SCREEN:"+clubId+":"+day));
    }
    @GetMapping("/safety") @PlatformAccess("A9.read")
    Api<?> safety() {return web.read("ops.A9",()->flow.board("A9",Map.of("appliesTo","NEW_CHAT_MESSAGES","deviceScope","VERIFIED_PUSH_REGISTRATION_ASSOCIATED_WITH_ACCOUNT")));}
    @GetMapping("/delivery") @PlatformAccess("A10.read")
    Api<?> delivery() {
        return web.read("ops.A10",()->{
            var result=flow.board("A10",subjects.delivery());
            if(web.canDraftReleaseCopy())result.put("copyDrafts",db.list("""
                SELECT CAST(draft_id AS CHAR) draftId,client,notes,
                  DATE_FORMAT(created_at,'%Y-%m-%dT%H:%i:%s.%fZ') createdAt
                FROM plat_web_config_draft WHERE author=? ORDER BY created_at DESC,draft_id DESC LIMIT 12
                """,web.actor()));
            return result;
        });
    }
    @GetMapping("/agreements") @PlatformAccess("A11.read")
    Api<?> agreements() {return web.read("ops.agreements",()->flow.board("A11",subjects.agreements(),"AGREEMENT"));}
    @GetMapping("/account-closures") @PlatformAccess("A11.read")
    Api<?> closures(@RequestParam(defaultValue="0") long after) {
        require(after>=0,40000);
        return web.read("ops.account-closures",()->flow.board("A11",subjects.closures(after),"CLOSURE:"));
    }

    @PostMapping("/maintenance") @PlatformAccess("A1.write")
    Api<?> maintenance(@RequestBody @Valid Change<Maintenance> c) {
        return flow.stage("A1",c,()->new Plan("MAINTENANCE",c.value()));
    }
    @PostMapping("/demo") @PlatformAccess("A3-B.write")
    Api<?> updateDemo(@RequestBody @Valid Change<Demo> c) {
        return flow.stage("A3-B",c,()->new Plan("DEMO",c.value()));
    }
    @PostMapping("/media") @PlatformAccess("A7.write")
    Api<?> reviewMedia(@RequestBody @Valid Change<Media> c) {
        var m=c.value();
        return flow.stage("A7",c,()->new Plan("MEDIA:"+m.clubId()+":"+m.kind()+":"+m.itemId()+":"+m.revision(),m));
    }
    @PostMapping("/compliance") @PlatformAccess("A8.write")
    Api<?> triage(@RequestBody @Valid Change<Screen> c) {
        return flow.stage("A8",c,()->new Plan("SCREEN:"+c.value().clubId()+":"+c.value().date(),c.value()));
    }
    @PostMapping("/words") @PlatformAccess("A9.write")
    Api<?> words(@RequestBody @Valid Change<Words> c) {
        return flow.stage("A9",c,()->{
            var terms=c.value().terms().stream().map(OpsPolicy::normalize).distinct().sorted().toList();
            require(terms.size()==c.value().terms().size() && terms.stream().allMatch(
                word->word.matches("[\\p{IsHan}a-z]{2,30}")),40000);
            return new Plan("WORDS",new Words(terms));
        });
    }
    @PostMapping("/restrictions") @PlatformAccess("A9.write")
    Api<?> block(@RequestBody @Valid Change<Block> c) {
        return flow.stage("A9",c,subjects.blockReceipt(c),()->subjects.block(c.value()));
    }
    @PostMapping(path="/versions",consumes=MediaType.APPLICATION_JSON_VALUE) @PlatformAccess("A10.write")
    Api<?> version(@RequestBody @Valid Change<Release> c) {
        return flow.stage("A10",c,()->new Plan(c.value().client().name(),c.value()));
    }
    @PostMapping(path="/versions",consumes="application/vnd.delta.release-draft+json") @PlatformAccess("A10.draft")
    Api<?> versionCopyDraft(@RequestBody JsonNode body) {
        require(body.isObject() && body.size()==2 && body.path("client").isTextual() && body.path("notes").isTextual(),40000);
        Client client;
        try { client=Client.valueOf(body.path("client").asText()); }
        catch(IllegalArgumentException invalid){throw fail(40000);}
        String notes=body.path("notes").asText().strip();
        require(!notes.isBlank() && notes.length()<=600,40000);
        OpsSubjects.publicText(notes);
        return web.write("ops.A10.copy-draft",Map.of("client",client.name(),"notes",notes),()->{
            require(db.number("""
                SELECT COUNT(*) FROM plat_web_config_draft WHERE author=?
                  AND created_at>=UTC_TIMESTAMP(3)-INTERVAL 1 DAY
                """,web.actor())<20,42900);
            long id=Db.id();
            db.update("INSERT INTO plat_web_config_draft(draft_id,author,client,notes) VALUES(?,?,?,?)",
                id,web.actor(),client.name(),notes);
            return Map.of("draftId",Long.toString(id),"state","DRAFT_ONLY");
        });
    }
    @PostMapping("/domains") @PlatformAccess("A10.write")
    Api<?> domains(@RequestBody @Valid Change<Domains> c) {
        return flow.stage("A10",c,()->new Plan("H5",c.value()));
    }
    @PostMapping("/agreements") @PlatformAccess("A11.write")
    Api<?> agreement(@RequestBody @Valid Change<Contract> c) {
        return flow.stage("A11",c,()->{
            String version="policy-"+(c.expected()+1)+"-"+GovernanceKeys.sha(web.encode(c.value())).substring(0,16);
            return new Plan("AGREEMENT",new Agreement(version,c.value().terms(),c.value().privacy()));
        });
    }
    @PostMapping("/account-closures") @PlatformAccess("A11.write")
    Api<?> closure(@RequestBody @Valid Change<Closure> c) {
        return flow.stage("A11",c,()->new Plan("CLOSURE:"+c.value().requestId(),c.value()));
    }

    @PostMapping("/A1/review") @PlatformAccess("A1.approve")
    Api<?> voteA1(@RequestBody @Valid Vote v){return flow.review("A1",v);}

    @PostMapping("/A3-B/review") @PlatformAccess("A3-B.approve")
    Api<?> voteA3B(@RequestBody @Valid Vote v){return flow.review("A3-B",v);}

    @PostMapping("/A7/review") @PlatformAccess("A7.approve")
    Api<?> voteA7(@RequestBody @Valid Vote v){return flow.review("A7",v);}

    @PostMapping("/A8/review") @PlatformAccess("A8.approve")
    Api<?> voteA8(@RequestBody @Valid Vote v){return flow.review("A8",v);}

    @PostMapping("/A9/review") @PlatformAccess("A9.approve")
    Api<?> voteA9(@RequestBody @Valid Vote v){return flow.review("A9",v);}

    @PostMapping("/A10/review") @PlatformAccess("A10.approve")
    Api<?> voteA10(@RequestBody @Valid Vote v){return flow.review("A10",v);}

    @PostMapping("/A11/review") @PlatformAccess("A11.approve")
    Api<?> voteA11(@RequestBody @Valid Vote v){return flow.review("A11",v);}
}
