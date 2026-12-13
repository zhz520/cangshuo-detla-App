package cn.cangshuo.delta;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.*;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.core.env.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

// 入驻前的账号域预申请。仅提供本人的只读核验进度，不接受自报签章、审核、开店或收款状态。
@RestController
class MerchantIntake implements AccountClosureCheck {
    private final Db db;
    private final Session s;
    private final Gateway gateway;
    private final AccountSecrets secrets;
    private final ObjectMapper json;
    private final MerchantIntakeExpiry expiry;
    private final Optional<GovernanceKeys> governance;

    MerchantIntake(Db db,Session s,Gateway gateway,AccountSecrets secrets,ObjectMapper json,MerchantIntakeExpiry expiry,
                   Optional<GovernanceKeys> governance) {
        this.governance=governance;
        this.db=db; this.s=s; this.gateway=gateway; this.secrets=secrets; this.json=json;
        this.expiry=expiry;
    }

    private boolean available(){return expiry.accepting() && secrets.configured();}

    record Draft(@NotBlank @Size(max=64) String clubName,
                 @NotNull @Pattern(regexp="ENTERPRISE|INDIVIDUAL") String licenseType,
                 @NotBlank @Size(max=128) String companyName,
                 @NotNull @Pattern(regexp="[0-9A-HJ-NP-RTUWXY]{18}") String creditCode,
                 @NotBlank @Size(max=128) String settlementName,
                 @NotNull @JsonDeserialize(using=IntakeBoolean.class) Boolean declaredDelegate,
                 @NotNull @JsonDeserialize(using=IntakeBoolean.class) Boolean consent,
                 @NotNull @Pattern(regexp="[a-f0-9]{64}") String serviceSha256,
                 @Pattern(regexp="[a-f0-9]{64}") String mandateSha256,
                 @Size(max=32) String promoCode) {}

    private static final String FIELDS="""
        CAST(application_id AS CHAR) applicationId,state,declared_delegate declaredDelegate,
               DATE_FORMAT(expires_at,'%Y-%m-%dT%H:%i:%sZ') expiresAt
        FROM usr_merchant_intake WHERE user_id=?
        """;
    private static final String RESULT="SELECT "+FIELDS;
    static final String EXPIRE="""
        UPDATE usr_merchant_intake SET state='EXPIRED',closed_at=UTC_TIMESTAMP(3),
            subject_cipher=NULL,source_club_id=NULL,promoter_id=NULL
        WHERE state='PENDING_IDENTITY' AND expires_at<=UTC_TIMESTAMP(3)
        """;

    public boolean blocked(long userId) {
        // 注销前必须实际擦除已过期密文；仅时间过滤、仍有存量数据时不可放行。
        expiry.purgeFor(userId);
        return reviewBlocked(userId);
    }

    @Override public boolean reviewBlocked(long userId) {
        return db.find("SELECT 1 FROM usr_merchant_intake WHERE pending_user_id=?",userId)!=null;
    }

    @GetMapping("/api/v1/account/merchant-intake") @Access(ACCOUNT)
    Api<?> current() {
        expiry.purgeFor(s.user());
        var row=db.find(RESULT+" AND state='PENDING_IDENTITY' AND expires_at>UTC_TIMESTAMP(3)",s.user());
        if(governance.isPresent() && db.isolated(false)) {
            if(row==null) {
                var latest=db.find("""
                    SELECT state FROM usr_merchant_intake WHERE user_id=? ORDER BY submitted_at DESC,application_id DESC LIMIT 1
                    """,s.user());
                if(latest!=null && Set.of("OPENED","REJECTED").contains(latest.get("state")))
                    return ok(Map.of("state","NONE","available",available(),"lastDecision",latest.get("state")));
            } else {
                var stage=db.find("""
                    SELECT CASE
                      WHEN EXISTS(SELECT 1 FROM gov_decision d WHERE d.target_id=i.application_id AND d.operation='REVIEW') THEN 'PENDING_FINAL'
                      WHEN EXISTS(SELECT 1 FROM gov_proof p WHERE p.application_id=i.application_id AND stage='SERVICE') THEN 'PENDING_REVIEW'
                      WHEN EXISTS(SELECT 1 FROM gov_proof p WHERE p.application_id=i.application_id AND stage='MANDATE') THEN 'PENDING_SERVICE'
                      WHEN EXISTS(SELECT 1 FROM gov_proof p WHERE p.application_id=i.application_id AND stage='LICENSE')
                         THEN IF(i.declared_delegate,'PENDING_MANDATE','PENDING_SERVICE') END progress
                    FROM usr_merchant_intake i WHERE i.application_id=? AND i.pending_user_id=? AND i.expires_at>UTC_TIMESTAMP(3)
                    """,row.get("applicationId"),s.user());
                if(stage!=null && stage.get("progress")!=null)row.put("verificationStage",stage.get("progress"));
            }
        }
        return ok(row==null?Map.of("state","NONE","available",available()):row);
    }
    private Map<String,Object> lockAccount() {
        var row=db.find("SELECT id_card_hash,age_status FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR UPDATE",s.user());
        require(row!=null,40100);
        gateway.recheckWrite(s.user());
        expiry.purgeFor(s.user());
        return row;
    }

    // Old V018 ASCII keys remain replayable until the account is erased. New keys are
    // converted by V029 before storage, including the app's withdrawal route.
    static void eraseTerminalKeys(Db db,long user) {
        require(db.isolated(true),50300);
        db.update("""
            UPDATE usr_merchant_intake SET
              request_key=IF(LEFT(request_key,1)=0x00,request_key,CONCAT(0x00,UNHEX(SHA2(request_key,256)))),
              withdraw_key=IF(LEFT(withdraw_key,1)=0x00,withdraw_key,CONCAT(0x00,UNHEX(SHA2(withdraw_key,256))))
            WHERE user_id=? AND state<>'PENDING_IDENTITY' AND subject_cipher IS NULL
              AND (LEFT(request_key,1)<>0x00 OR LEFT(withdraw_key,1)<>0x00)
            """,user);
    }

    // 来源店仅用于实时校验可见性，绝不将申请详情写进来源店的幂等响应或商家端。
    @PostMapping("/api/v1/club/merchant-intake") @Access(value=MEMBER,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> submit(@Valid @RequestBody Draft v) throws IOException {
        var applicant=lockAccount();
        require(gateway.canVisit(s.user(),s.club()),40301);
        require(!"MINOR".equals(applicant.get("age_status")),40319);
        require("ADULT_VERIFIED".equals(applicant.get("age_status")),40318);
        require(available(),50300);
        String encoded=json.writeValueAsString(v);
        byte[] mac=secrets.mac("merchant-intake:"+s.user()+":"+s.club(),encoded);
        var prior=db.find("SELECT request_mac,"+FIELDS+
            " AND request_key IN (?,CONCAT(0x00,UNHEX(SHA2(?,256)))) FOR UPDATE",s.user(),s.key(),s.key());
        if(prior!=null) {
            require(MessageDigest.isEqual((byte[])prior.remove("request_mac"),mac),40900);
            return ok(prior);
        }
        require(!blocked(s.user()),40907);
        require(db.number("""
            SELECT COUNT(*) FROM usr_merchant_intake
             WHERE user_id=? AND submitted_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY
            """,s.user())<5,42900);
        require(v.consent() && v.companyName().equals(v.companyName().strip()) &&
            v.companyName().equals(v.settlementName()) && v.clubName().equals(v.clubName().strip()) &&
            (v.companyName()+v.clubName()).codePoints().noneMatch(c->Character.isISOControl(c) || Character.getType(c)==Character.FORMAT),40000);
        require(v.declaredDelegate()==(v.mandateSha256()!=null),40000);
        require(v.serviceSha256().equals(LicenseDisclosure.document("service").get("sha256")) &&
            (!v.declaredDelegate() || v.mandateSha256().equals(LicenseDisclosure.document("mandate").get("sha256"))),40907);
        var p=StoreReferrals.check(db,s,v.promoCode(),v.companyName(),v.creditCode(),applicant.get("id_card_hash").toString());
        long id=id();
        String protectedSubject=secrets.encrypt("merchant-intake:"+s.user()+":"+id,encoded);
        db.update("""
            INSERT INTO usr_merchant_intake(application_id,user_id,request_key,request_mac,subject_cipher,declared_delegate,
                service_sha256,mandate_sha256,promoter_id,source_club_id,expires_at)
            VALUES(?,?,?,?,?,?,UNHEX(?),UNHEX(?),?,?,UTC_TIMESTAMP(3)+INTERVAL 1 DAY)
            """,id,s.user(),s.key(),mac,protectedSubject,v.declaredDelegate(),v.serviceSha256(),v.mandateSha256(),p.promoter(),p.sourceClub());
        return ok(db.one(RESULT+" AND application_id=?",s.user(),id));
    }

    // 即便来源店关闭、离店或撤下入口，也可由原申请人本人撤回。
    @PostMapping("/api/v1/account/merchant-intake/{id}/withdraw") @Access(value=ACCOUNT,write=true)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Api<?> withdraw(@PathVariable long id) {
        lockAccount();
        var prior=db.find("""
            SELECT application_id FROM usr_merchant_intake WHERE user_id=?
              AND withdraw_key IN (?,CONCAT(0x00,UNHEX(SHA2(?,256))))
            """,s.user(),s.key(),s.key());
        if(prior!=null)require(num(prior,"application_id")==id,40900);
        else require(db.update("""
            UPDATE usr_merchant_intake SET state='WITHDRAWN',closed_at=UTC_TIMESTAMP(3),withdraw_key=?,
                subject_cipher=NULL,promoter_id=NULL,source_club_id=NULL
            WHERE application_id=? AND user_id=? AND state='PENDING_IDENTITY' AND expires_at>UTC_TIMESTAMP(3)
            """,s.key(),id,s.user())==1,40400);
        return ok(Map.of("state","WITHDRAWN"));
    }
}

// 隐私保留周期不由资金作业开关控制。关闭收件、切换环境或移除密钥后仍要清理已收资料。
@Component
class MerchantIntakeExpiry {
    private final Db db;
    private final boolean accepting;
    MerchantIntakeExpiry(Db db,Environment env){
        this.db=db;
        accepting=allowNew(env);
    }
    static boolean allowNew(Environment env) {
        boolean local=env.acceptsProfiles(Profiles.of("local & !prod"));
        boolean production=env.acceptsProfiles(Profiles.of("prod & !local & !test"));
        // 仅隔离本地环境默认接受预申请；生产另需显式 DELTA_MERCHANT_INTAKE_ENABLED=true。
        return (local || production) && "true".equals(env.getProperty("delta.merchant.intake.enabled",local?"true":"false"));
    }
    boolean accepting(){return accepting;}
    void purgeFor(long userId){
        db.update(MerchantIntake.EXPIRE+" AND pending_user_id=?",userId);
    }
    @Scheduled(fixedDelay=60_000)
    void purge(){db.update(MerchantIntake.EXPIRE+" ORDER BY expires_at LIMIT 200");}
}

// 同意、受托申报和店铺开关只接受 JSON 布尔字面量，不接受 Jackson 的数字/字符串转换。
final class IntakeBoolean extends JsonDeserializer<Boolean> {
    @Override public Boolean deserialize(JsonParser parser,DeserializationContext context) throws IOException {
        return parser.getBooleanValue();
    }
}
