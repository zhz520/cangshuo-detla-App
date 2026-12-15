package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** Support decisions have no settlement, refund, payout or role-grant entry point. */
@RestController
@RequestMapping("/platform-api/v1/ops/catalog")
class PlatformOperationsDesk {
    private final PlatformSession web;
    private final Db db;
    private final AccountSecrets secrets;
    private final PlatformRoster roster;
    PlatformOperationsDesk(PlatformSession web,Db db,AccountSecrets secrets,PlatformRoster roster) {
        this.web=web;this.db=db;this.secrets=secrets;this.roster=roster;
    }
    private static String resource(String kind,long club,long id){return "desk."+kind+"."+club+"."+id;}
    private void scope(long club,boolean writing) {
        web.requireSuperAdmin();
        require(club>0,40000);
        db.one("""
            SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=?
            """+(writing?" FOR UPDATE":" FOR SHARE"),club,club==1);
    }
    private static Object page(List<Map<String,Object>> rows,int page,long club) {
        return Map.of("page",page,"clubId",club,"items",rows.stream().limit(20).toList(),"more",rows.size()>20);
    }
    private static int start(int page){return StoreController.offset(page,20);}
    private void version(String kind,long club,Map<String,Object> row) {
        row.put("version",GovernanceKeys.sha(web.encode(List.of(kind,club,row))));
    }
    private static void check(Map<String,Object> row,String version) {require(version.equals(row.get("version")),40907);}
    private static String redact(String text) {
        return Objects.toString(text,"").replaceAll("[A-Za-z0-9_.+-]+@[A-Za-z0-9.-]+","[邮箱]")
            .replaceAll("(?:[0-9][ -]?){7,}[0-9Xx]?","[号码]");
    }
    enum Reason { SECURITY, INAPPROPRIATE, VERIFIED, SERVICE, RESOLVED, NEED_MERCHANT, CORRECTION }
    static void audit(Db db,long actor,Long club,String subject,long id,Long profile,String action,Reason reason) {
        db.update("""
            INSERT INTO plat_catalog_decision(event_id,actor,club_id,subject,target_id,profile_id,action_code,reason_code)
            VALUES(?,?,?,?,?,?,?,?)
            """,id(),actor,club,subject,id,profile,action,reason.name());
    }
    private static final String USERS="""
        SELECT u.user_id id,u.boss_short_id shortId,u.account_status status,u.age_status age,
          (SELECT COUNT(*) FROM club_member_binding b WHERE b.user_id=u.user_id AND b.member_status='JOINED') clubs,
          (u.catalog_note<>'') hasNote
        FROM usr_account u WHERE u.account_status<>'DELETED'
        """;
    @GetMapping("/users") @PlatformAccess("A3-B.read")
    Api<?> users(@RequestParam(defaultValue="1") int page) {
        return web.read("desk.users",()->{
            web.requireSuperAdmin();
            return page(db.list(USERS+" ORDER BY u.user_id LIMIT 21 OFFSET ?",start(page)),page,0);
        });
    }
    enum LookUp {SHORT_ID,PHONE,NICKNAME}
    record Search(String currentPassword,@NotNull LookUp type,@NotBlank @Size(max=64) String term,
                  @NotNull @Min(1) @Max(10000) Integer page) {
        @Override public String toString(){return "[account lookup]";}
    }

    // Audit and receipt digests are readable/immutable. Never commit a guessable hash of a search or note.
    // Binding to the request key leaves retries stable without correlating repeated lookups under new keys.
    private String privateIntent(String scope,String value) {
        return HexFormat.of().formatHex(secrets.mac("platform.catalog.intent.v1."+scope,web.key()+"\n"+value));
    }
    // Private search does not put a phone or nickname in URLs, request receipts, or resource identifiers.
    @PostMapping("/users/search") @PlatformAccess("A3-B.write")
    Api<?> search(@RequestBody @Valid Search s) {
        String term=s.term().strip();
        return web.confirmedWrite("desk.users.search",List.of(s.type(),privateIntent("lookup."+s.type().name(),term),s.page()),
            s.currentPassword(),web::requireSuperAdmin,()->{
                String where=switch(s.type()) {
                    case SHORT_ID -> {require(term.matches("[0-9]{7,8}"),40000);yield "u.boss_short_id=?";}
                    case PHONE -> {require(term.matches("1[3-9][0-9]{9}"),40000);require(secrets.configured(),50300);yield "u.phone_hash=?";}
                    case NICKNAME -> """
                        EXISTS(SELECT 1 FROM club_member_binding b WHERE b.user_id=u.user_id
                            AND b.member_status='JOINED' AND LOCATE(?,b.club_nickname)>0)
                        """;
                };
                var ids=db.list("SELECT u.user_id id FROM usr_account u WHERE u.account_status<>'DELETED' AND "+where+
                    " ORDER BY u.user_id LIMIT 21 OFFSET ?",s.type()==LookUp.PHONE?secrets.phoneHash(term):term,start(s.page()));
                return page(ids,s.page(),0);
            });
    }

    private Map<String,Object> account(long id,boolean locked) {
        require(id>0,40000);
        var row=db.one("""
            SELECT user_id id,boss_short_id shortId,phone_cipher,phone_hash,age_status age,account_status status,
              catalog_revision revision,catalog_note note,created_at createdAt
            FROM usr_account WHERE user_id=? AND account_status<>'DELETED'
            """+(locked?" FOR UPDATE":" FOR SHARE"),id);
        row.put("phone",secrets.maskedPhone((String)row.remove("phone_cipher"),(String)row.remove("phone_hash")));
        row.put("clubs",db.number("SELECT COUNT(*) FROM club_member_binding WHERE user_id=? AND member_status='JOINED'",id));
        row.put("memberships",db.list("""
            SELECT b.club_id clubId,t.club_name club,b.club_nickname nickname
            FROM club_member_binding b JOIN club_tenant t USING(club_id)
            WHERE b.user_id=? AND b.member_status='JOINED' ORDER BY b.club_id LIMIT 50
            """,id));
        version("account",0,row);
        return row;
    }
    @GetMapping("/users/{id}") @PlatformAccess("A3-B.read")
    Api<?> account(@PathVariable long id) {
        return web.read(resource("account",0,id),()->{web.requireSuperAdmin();return account(id,false);});
    }
    enum AccountAction { NOTE,PAUSE,BAN,RESTORE }
    record UserChange(String currentPassword,@NotNull @Positive Long id,@NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,
                      @NotNull AccountAction action,@NotNull Reason reason,@Size(max=160) String note) {
        @Override public String toString(){return "[account action]";}
    }
    @PostMapping("/users/change") @PlatformAccess("A3-B.write")
    Api<?> change(@RequestBody @Valid UserChange input) {
        long id=input.id();
        var intent=List.of(id,input.version(),input.action(),input.reason(),
            input.note()==null?"":privateIntent("account-note",input.note()));
        return web.confirmedWrite(resource("account",0,id),intent,input.currentPassword(),web::requireSuperAdmin,()->{
            var user=account(id,true);
            check(user,input.version());
            String old=user.get("status").toString();
            require(db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=? FOR UPDATE",id)==null,40906);
            if(input.action()==AccountAction.NOTE) {
                require(input.note()!=null && redact(input.note()).equals(input.note())
                    && input.note().codePoints().noneMatch(Character::isISOControl),40000);
                db.update("UPDATE usr_account SET catalog_note=?,catalog_revision=catalog_revision+1 WHERE user_id=?",input.note().strip(),id);
            } else {
                require(input.note()==null,40000);
                String status=switch(input.action()) {
                    case PAUSE -> "PLAT_PAUSED";
                    case BAN -> "PLAT_BANNED";
                    case RESTORE -> "ACTIVE";
                    default -> throw fail(40000);
                };
                if(status.equals("ACTIVE"))require(Set.of("PLAT_PAUSED","PLAT_BANNED").contains(old),40907);
                else {
                    require("ACTIVE".equals(old)||("PLAT_PAUSED".equals(old)&&"PLAT_BANNED".equals(status)),40907);
                    // Do not strand obligations, revoke custody or disable a current assignee in lieu of a handover.
                    require(db.find("""
                        SELECT 1 FROM club_tenant WHERE owner_user_id=? AND club_status<>'CLOSED'
                        UNION ALL SELECT 1 FROM club_staff WHERE user_id=? AND staff_status='ACTIVE'
                        UNION ALL SELECT 1 FROM gov_operator WHERE actor=? AND revoked_at IS NULL
                        UNION ALL SELECT 1 FROM usr_player_global_busy_state WHERE user_id=? AND active_serving_count>0
                        UNION ALL SELECT 1 FROM trd_order o WHERE o.customer_user_id=? AND
                            (o.order_status NOT IN ('CANCELLED','COMPLETED','REFUNDED') OR o.refund_pending_cents>0
                             OR EXISTS(SELECT 1 FROM order_complaint c
                                WHERE c.club_id=o.club_id AND c.order_id=o.order_id AND c.customer_user_id=o.customer_user_id
                                  AND c.state IN ('OPEN','APPEALED')))
                        UNION ALL SELECT 1 FROM demo_order o WHERE (o.buyer=? OR o.worker=?) AND
                            (o.status NOT IN ('CANCELLED','COMPLETED','REFUNDED') OR o.reserved_cents>0
                             OR EXISTS(SELECT 1 FROM demo_complaint c
                                WHERE c.club_id=o.club_id AND c.order_id=o.order_id AND c.customer_user_id=o.buyer
                                  AND c.state IN ('OPEN','APPEALED')))
                        LIMIT 1
                        """,id,id,id,id,id,id,id)==null,40906);
                    for(var p:db.list("SELECT club_id,player_profile_id FROM club_player_profile WHERE user_id=? FOR UPDATE",id))
                        MerchantOperations.checkOpenWork(db,num(p,"club_id"),num(p,"player_profile_id"),id);
                    db.update("UPDATE club_player_profile SET work_duty_status='OFF_DUTY',version=version+1 WHERE user_id=?",id);
                }
                db.update("UPDATE usr_account SET account_status=?,catalog_revision=catalog_revision+1 WHERE user_id=?",status,id);
                db.update("UPDATE usr_login_session SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL",id);
            }
            audit(db,web.actor(),null,"ACCOUNT",id,null,input.action().name(),input.reason());
            return Map.of("id",id);
        });
    }

    private static final String ORDERS="""
        SELECT o.club_id clubId,o.order_id id,t.club_name shop,o.order_no ref,o.order_status status,
            o.pay_amount_cents amountCents,o.refunded_online_cents returnedCents,o.refund_pending_cents pendingCents,
            o.created_at createdAt,o.paid_at paidAt,0 demo
        FROM trd_order o JOIN club_tenant t ON t.club_id=o.club_id AND t.is_official_demo=0 AND t.club_id<>1
        UNION ALL
        SELECT d.club_id,d.order_id,t.club_name,CAST(d.order_id AS CHAR CHARACTER SET utf8mb4) COLLATE utf8mb4_0900_ai_ci,
            CONVERT(d.status USING utf8mb4) COLLATE utf8mb4_0900_ai_ci,
            d.amount_cents,d.returned_cents,d.reserved_cents,d.created_at,d.paid_at,1
        FROM demo_order d JOIN club_tenant t ON t.club_id=d.club_id AND t.is_official_demo=1 AND t.club_id=1
        WHERE d.channel='DEMO_SIMULATED'
        """;
    @GetMapping({"/orders","/{clubId}/orders"}) @PlatformAccess("A3-B.read")
    Api<?> orders(@PathVariable(required=false) Long clubId,@RequestParam(defaultValue="1") int page,
                  @RequestParam(defaultValue="") String ref) {
        require(ref.matches("[A-Za-z0-9_-]{0,32}"),40000);
        return web.read(resource("orders",clubId==null?0:clubId,0),()->{
            web.requireSuperAdmin();
            if(clubId!=null)scope(clubId,false);
            return page(db.list("SELECT * FROM ("+ORDERS+") all_orders "+
                " WHERE (? IS NULL OR clubId=?) AND (?='' OR ref=? OR CAST(id AS CHAR)=?) ORDER BY createdAt DESC,clubId,id DESC LIMIT 21 OFFSET ?",
                clubId,clubId,ref,ref,ref,start(page)),page,clubId==null?0:clubId);
        });
    }
    @GetMapping("/{clubId}/orders/{id}") @PlatformAccess("A3-B.read")
    Api<?> order(@PathVariable long clubId,@PathVariable long id) {
        return web.read(resource("orders",clubId,id),()->{
            scope(clubId,false);
            var order=db.one("SELECT * FROM ("+ORDERS+") all_orders WHERE clubId=? AND id=?",clubId,id);
            order.put("progress",db.list("SELECT event_type type,created_at createdAt FROM "+
                (clubId==1?"demo_event":"order_progress")+" WHERE club_id=? AND order_id=? ORDER BY created_at,event_id LIMIT 100",clubId,id));
            order.put("complaint",db.find("SELECT state FROM "+complaintTable(clubId)+" WHERE club_id=? AND order_id=?",clubId,id));
            return order;
        });
    }

    private static String complaintTable(long club){return club==1?"demo_complaint":"order_complaint";}
    private static String reviewTable(long club){return club==1?"demo_review":"player_review";}
    private static String issues(long club,boolean reviews) {
        return reviews?
            "SELECT r.order_id id,"+(club==1?"NULL ":"r.player_profile_id ")+"""
                 profileId,r.stars,r.body textValue,r.platform_revision revision,
                 CASE WHEN r.platform_hidden_at IS NOT NULL THEN 'HIDDEN'
                   WHEN r.published_at IS NULL OR r.published_at>UTC_TIMESTAMP(3) THEN 'UNPUBLISHED'
                   WHEN r.platform_reviewed THEN 'APPROVED' ELSE 'VISIBLE' END status,
                 r.published_at publishedAt,r.platform_hidden_at previousPublication
            FROM """+" "+reviewTable(club)+" r JOIN usr_account u ON u.user_id=r.customer_user_id WHERE r.club_id=? AND u.account_status<>'DELETED' ":
            """
            SELECT r.order_id id,r.reason textValue,r.state status,r.platform_revision revision,
                r.evidence_media_id IS NOT NULL hasEvidence,r.platform_claimed_by IS NOT NULL claimed
            FROM """+" "+complaintTable(club)+" r WHERE r.club_id=? ";
    }
    @GetMapping("/{clubId}/{kind:reviews|complaints|talents}") @PlatformAccess("A3-B.read")
    Api<?> items(@PathVariable long clubId,@PathVariable String kind,@RequestParam(defaultValue="1") int page) {
        return web.read(resource(kind,clubId,0),()->{
            scope(clubId,false);
            if(kind.equals("talents"))return page(roster.list(clubId,start(page)),page,clubId);
            boolean reviews=kind.equals("reviews");
            var rows=db.list(issues(clubId,reviews)+(reviews?
                " ORDER BY r.order_id DESC,profileId LIMIT 21 OFFSET ?":" ORDER BY r.state='CLOSED',r.order_id DESC LIMIT 21 OFFSET ?"),
                clubId,start(page));
            for(var row:rows) {
                version(kind,clubId,row);
                row.put("textValue",redact((String)row.get("textValue")));
            }
            return page(rows,page,clubId);
        });
    }
    enum Action { CLAIM, RELEASE, CLOSE, APPROVE, HIDE, RESTORE }
    record Decision(String currentPassword,@NotNull @Positive Long id,@Positive Long profileId,
                    @NotBlank @Pattern(regexp="[a-f0-9]{64}") String version,@NotNull Action action,@NotNull Reason reason) {
        @Override public String toString(){return "[moderation decision]";}
    }
    @PostMapping("/{clubId}/{kind:reviews|complaints}") @PlatformAccess("A3-B.write")
    Api<?> decide(@PathVariable long clubId,@PathVariable String kind,@Valid @RequestBody Decision d) {
        boolean review=kind.equals("reviews"),profile=review&&clubId!=1;
        require(profile==(d.profileId()!=null),40000);
        String where=" AND r.order_id=?"+(profile?" AND r.player_profile_id=?":"");
        Object[] args=profile?new Object[]{clubId,d.id(),d.profileId()}:new Object[]{clubId,d.id()};
        var intent=List.of(kind,clubId,d.id(),profile?d.profileId():0,d.action(),d.reason(),d.version());
        return web.confirmedWrite(resource(kind,clubId,d.id()),intent,d.currentPassword(),()->scope(clubId,true),()->{
            if(!review) {
                String order=clubId==1?
                    "SELECT 1 FROM demo_order WHERE club_id=? AND order_id=? AND channel='DEMO_SIMULATED' FOR UPDATE":
                    "SELECT 1 FROM trd_order WHERE club_id=? AND order_id=? AND paid_at IS NOT NULL FOR UPDATE";
                db.one(order,clubId,d.id());
            }
            var row=db.one(issues(clubId,review)+where+" FOR UPDATE",args);
            version(kind,clubId,row);check(row,d.version());
            String status=row.get("status").toString();
            if(review) {
                String edit=switch(d.action()) {
                    case APPROVE -> {require(status.equals("VISIBLE"),40907);yield "platform_reviewed=1";}
                    case HIDE -> {
                        require(Set.of("VISIBLE","APPROVED").contains(status),40907);
                        yield "platform_hidden_at=published_at,published_at=NULL,platform_reviewed=0";
                    }
                    case RESTORE -> {
                        require(status.equals("HIDDEN") && row.get("publishedAt")==null,40907);
                        yield "published_at=platform_hidden_at,platform_hidden_at=NULL,platform_reviewed=1";
                    }
                    default -> throw fail(40000);
                };
                require(db.update("UPDATE "+reviewTable(clubId)+" r SET "+edit+
                    ",platform_revision=platform_revision+1 WHERE r.club_id=?"+where,args)==1,40907);
            } else {
                require(!"CLOSED".equals(status),40907);
                String table=complaintTable(clubId);
                int changed=switch(d.action()){
                    case CLAIM -> db.update("UPDATE "+table+" SET platform_claimed_by=?,platform_revision=platform_revision+1 "+
                        "WHERE club_id=? AND order_id=? AND platform_claimed_by IS NULL",web.actor(),clubId,d.id());
                    case RELEASE -> db.update("UPDATE "+table+" SET platform_claimed_by=NULL,platform_revision=platform_revision+1 "+
                        "WHERE club_id=? AND order_id=? AND platform_claimed_by=?",clubId,d.id(),web.actor());
                    case CLOSE -> db.update("UPDATE "+table+" SET platform_claimed_by=NULL,platform_closed=1,platform_appeal_done=(state='APPEALED'),"+
                        "state='CLOSED',platform_revision=platform_revision+1 WHERE club_id=? AND order_id=? AND platform_claimed_by=?",
                        clubId,d.id(),web.actor());
                    default -> throw fail(40000);
                };
                require(changed==1,40907);
            }
            audit(db,web.actor(),clubId,review?"REVIEW":"COMPLAINT",d.id(),d.profileId(),d.action().name(),d.reason());
            return Map.of("clubId",clubId,"id",d.id());
        });
    }

    record Card(String currentPassword,@Positive Long id,@Pattern(regexp="[a-f0-9]{64}") String version,
                @NotNull @Valid PlatformRoster.Change value,@NotNull Reason reason) {
        @Override public String toString(){return "[catalog card]";}
    }
    @PostMapping("/{clubId}/talents") @PlatformAccess("A3-B.write")
    Api<?> card(@PathVariable long clubId,@Valid @RequestBody Card input) {
        require((input.id()==null)==(input.version()==null),40000);
        var intent=List.of(clubId,Objects.requireNonNullElse(input.id(),0L),Objects.toString(input.version(),""),input.value(),input.reason());
        return web.confirmedWrite(resource("talents",clubId,Objects.requireNonNullElse(input.id(),0L)),
            intent,input.currentPassword(),()->scope(clubId,true),()->roster.edit(clubId,input));
    }
}
