package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

/** Never accepts an image, identity assertion or signature from an administrator.
 * A trusted provider may deposit an encrypted, signed, short-lived redacted copy in the private vault.
 * V029 proof digests alone (including local test records) never suffice for admission. */
@Service
class PlatformLifecycleIntake {
    private final Db db;
    private final PlatformSession web;
    private final MerchantIntakeExpiry expiry;
    private final AccountSecrets secrets;
    private final PlatformLifecycleRunoff runoff;
    private final ObjectMapper json;
    private final String vault,key;
    PlatformLifecycleIntake(Db db,PlatformSession web,MerchantIntakeExpiry expiry,AccountSecrets secrets,
                            PlatformLifecycleRunoff runoff,ObjectMapper json,
                            @Value("${delta.lifecycle.review-vault:}") String vault,
                            @Value("${delta.lifecycle.review-public-key:}") String key) {
        this.db=db;this.web=web;this.expiry=expiry;this.secrets=secrets;this.runoff=runoff;
        this.json=json;this.vault=vault;this.key=key;
    }

    private record Packet(long deadline,long transferClub,String mime,String image,String signature) {
        @Override public String toString(){return "[redacted intake evidence]";}
    }
    private record Verified(long transferClub,LocalDateTime deadline,byte[] thumbnail,String digest) {}
    private enum EvidenceState { UNCONFIGURED, PENDING, UNUSABLE, VERIFIED }
    private record Evidence(EvidenceState state,Verified verified) {
        static Evidence notReady(EvidenceState state){return new Evidence(state,null);}
    }
    private record Review(Map<String,Object> row,MerchantIntake.Draft draft,Verified verified,String revision,
                          EvidenceState evidenceState,boolean transferPaused) {}
    private static final String PURPOSE="LC_INTRUST_V1";
    private Evidence evidence(long application,String context,boolean ready) {
        if(vault.isBlank() || key.isBlank() || !secrets.configured())return Evidence.notReady(EvidenceState.UNCONFIGURED);
        if(!ready)return Evidence.notReady(EvidenceState.PENDING);
        try {
            Path base=Path.of(vault);
            if(!base.isAbsolute() || !Files.isDirectory(base,LinkOption.NOFOLLOW_LINKS))return Evidence.notReady(EvidenceState.UNUSABLE);
            Path file=base.resolve(application+".sealed");
            var attrs=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(!attrs.isRegularFile() || attrs.size()>2_000_000)return Evidence.notReady(EvidenceState.UNUSABLE);
            Packet packet;
            try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes=in.readNBytes(2_000_001);
                if(bytes.length>2_000_000)return Evidence.notReady(EvidenceState.UNUSABLE);
                String clear=secrets.decrypt("intake-review:"+application,new String(bytes,StandardCharsets.US_ASCII));
                packet=json.readValue(clear,Packet.class);
            }
            long now=db.jdbcTime().toEpochSecond(ZoneOffset.UTC);
            if(packet==null || packet.mime()==null || packet.image()==null || packet.signature()==null
                    || packet.transferClub()<0 || packet.transferClub()==1 || packet.deadline()<=now
                    || packet.deadline()>now+900 || !Set.of("image/png","image/jpeg").contains(packet.mime()))
                return Evidence.notReady(EvidenceState.UNUSABLE);
            String message=String.join(":",PURPOSE,context,Long.toString(packet.deadline()),
                Long.toString(packet.transferClub()),packet.mime(),sha(packet.image()));
            Signature verifier=Signature.getInstance("Ed25519");
            verifier.initVerify(KeyFactory.getInstance("Ed25519")
                .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(key))));
            verifier.update(message.getBytes(StandardCharsets.US_ASCII));
            if(!verifier.verify(Base64.getDecoder().decode(packet.signature())))return Evidence.notReady(EvidenceState.UNUSABLE);
            var image=LicenseImage.render(Base64.getDecoder().decode(packet.image()),packet.mime(),application);
            if(image.length>1_400_000)return Evidence.notReady(EvidenceState.UNUSABLE);
            return new Evidence(EvidenceState.VERIFIED,
                new Verified(packet.transferClub(),LocalDateTime.ofEpochSecond(packet.deadline(),0,ZoneOffset.UTC),image,sha(message)));
        } catch(NoSuchFileException pending) {return Evidence.notReady(EvidenceState.PENDING);}
        catch(IOException|GeneralSecurityException|IllegalArgumentException|SecurityException|Api.Failure invalid) {
            return Evidence.notReady(EvidenceState.UNUSABLE);
        }
    }
    private void reviewer() {
        var actor=web.active(web.actor());
        require(actor!=null && "INDEPENDENT".equals(actor.get("identity_source"))
            && !flag(actor,"must_rotate") && !Collections.disjoint(PlatformRole.grants(web.roles(actor.get("roles_json"))),
                Set.of("A2.write","A2.approve")),40302);
    }
    private Review review(long application) {
        require(application>0,40000);
        reviewer();
        var row=db.one("""
            SELECT i.user_id,i.request_mac,i.subject_cipher,i.declared_delegate,i.promoter_id,i.source_club_id,
                LOWER(HEX(i.request_mac)) mac,LOWER(HEX(i.service_sha256)) serviceDoc,
                LOWER(HEX(i.mandate_sha256)) mandateDoc,LOWER(u.id_card_hash) id_card_hash,
                LOWER(HEX(k.evidence_digest)) licenseProof,LOWER(HEX(k.principal_digest)) principal,
                LOWER(HEX(s.evidence_digest)) serviceProof,LOWER(HEX(m.evidence_digest)) mandateProof,
                (k.person_digest=UNHEX(u.id_card_hash) AND s.person_digest=k.person_digest
                AND s.principal_digest=k.principal_digest AND i.declared_delegate=(m.user_id IS NOT NULL)
                AND i.declared_delegate=(k.person_digest<>k.principal_digest)
                AND (m.user_id IS NULL OR (m.person_digest=k.person_digest AND m.principal_digest=k.principal_digest))
                AND u.age_status='ADULT_VERIFIED' AND u.account_status='ACTIVE'
                AND NOT EXISTS(SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=i.user_id)) ready
            FROM usr_merchant_intake i JOIN usr_account u USING(user_id)
            LEFT JOIN gov_proof k ON k.user_id=u.user_id AND k.application_id=i.application_id AND k.stage='LICENSE'
            LEFT JOIN gov_proof s ON s.user_id=u.user_id AND s.application_id=i.application_id AND s.stage='SERVICE'
            LEFT JOIN gov_proof m ON m.user_id=u.user_id AND m.application_id=i.application_id AND m.stage='MANDATE'
            WHERE i.application_id=? AND i.state='PENDING_IDENTITY' AND i.expires_at>UTC_TIMESTAMP(3) FOR UPDATE
            """,application);
        long owner=num(row,"user_id");
        MerchantIntake.Draft draft;
        String clear;
        try {
            clear=secrets.decrypt("merchant-intake:"+owner+":"+application,row.get("subject_cipher").toString());
            draft=json.readValue(clear,MerchantIntake.Draft.class);
        } catch(GeneralSecurityException|IOException|IllegalArgumentException invalid){throw fail(50300);}
        String context=sha(String.join(":",Long.toString(application),Long.toString(owner),row.get("mac").toString(),
            sha(clear),Objects.toString(row.get("licenseProof"),""),Objects.toString(row.get("serviceProof"),""),
            Objects.toString(row.get("mandateProof"),""),Objects.toString(row.get("principal"),""),
            Objects.toString(row.get("id_card_hash"),"")));
        boolean ready=flag(row,"ready") && expiry.accepting() && Boolean.TRUE.equals(draft.consent())
            && draft.declaredDelegate()==flag(row,"declared_delegate") && draft.companyName().equals(draft.settlementName())
            && draft.serviceSha256().equals(row.get("serviceDoc")) && draft.serviceSha256().equals(GovernanceIntake.document("service"))
            && Objects.equals(draft.mandateSha256(),row.get("mandateDoc"))
            && (!draft.declaredDelegate() || draft.mandateSha256().equals(GovernanceIntake.document("mandate")));
        var result=evidence(application,context,ready);
        var evidence=result.verified();
        String target="";
        boolean transferPaused=false;
        if(evidence!=null && evidence.transferClub()>0) {
            var current=db.find("""
                SELECT lifecycle_revision,owner_user_id,LOWER(id_card_hash) person,
                  EXISTS(SELECT 1 FROM plat_lc_owner_order_stop h WHERE h.club_id=t.club_id FOR SHARE) order_stop
                  FROM club_tenant t JOIN usr_account u ON u.user_id=t.owner_user_id
                WHERE t.club_id=? AND t.is_official_demo=0 FOR SHARE
                """,evidence.transferClub());
            if(current==null)return new Review(row,draft,null,sha(context+":PENDING:"),EvidenceState.UNUSABLE,false);
            transferPaused=flag(current,"order_stop");
            target=String.join(":",Objects.toString(current.get("lifecycle_revision")),
                Objects.toString(current.get("owner_user_id")),Objects.toString(current.get("person"),""));
            if(transferPaused)target+=":NEW_ORDERS_PAUSED";
        }
        return new Review(row,draft,evidence,sha(context+":"+(evidence==null?"PENDING":evidence.digest())+":"+target),
            result.state(),transferPaused);
    }
    Object detail(long application) {
        var review=review(application);
        var d=review.draft();
        var out=new LinkedHashMap<String,Object>();
        out.put("revision",review.revision());out.put("name",d.clubName());out.put("company",d.companyName());
        out.put("type",d.licenseType());out.put("creditSuffix",d.creditCode().substring(14));
        out.put("verified",review.verified()!=null);
        out.put("evidenceReadiness",review.evidenceState().name());
        if(review.verified()!=null && review.verified().transferClub()>0)
            out.put("transferClub",Long.toString(review.verified().transferClub()));
        if(review.verified()!=null) {
            var screen=db.find("""
                SELECT screening_id,actor FROM plat_lc_screening
                WHERE application_id=? AND request_mac=? AND snapshot_digest=UNHEX(?) AND evidence_digest=UNHEX(?)
                  AND expires_at>UTC_TIMESTAMP(3) AND screened_at<=UTC_TIMESTAMP(3)
                ORDER BY screened_at DESC,screening_id DESC LIMIT 1 FOR SHARE
                """,application,review.row().get("request_mac"),review.revision(),review.verified().digest());
            if(screen!=null) {
                out.put("screeningId",Long.toString(num(screen,"screening_id")));
                out.put("myScreening",num(screen,"actor")==web.actor());
            }
        }
        return out;
    }
    Object preview(long application) {
        require(db.number("""
            SELECT COUNT(*) FROM plat_web_audit WHERE actor=? AND operation='PlatformLifecycleController.evidence'
              AND occurred_at>=UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE
            """,web.actor())<10,42900);
        var review=review(application);
        require(review.verified()!=null,50300);
        return Map.of("revision",review.revision(),"image",review.verified().thumbnail());
    }
    private Review exact(long application,PlatformLifecycleController.Decision c) {
        Review r=review(application);
        require(r.revision().equals(c.revision()),40907);
        return r;
    }
    private static Verified approvalEvidence(Review r,PlatformLifecycleController.Decision c) {
        require(c.reason().isEmpty(),40000);
        Verified evidence=r.verified();
        require(evidence!=null,50300);
        require(evidence.transferClub()==("TRANSFER".equals(c.action())?c.clubId():0),40907);
        require(!r.transferPaused(),40906);
        return evidence;
    }
    Object decide(long application,PlatformLifecycleController.Decision c) {
        var r=exact(application,c);
        var row=r.row();
        if("REJECT".equals(c.action())) {
            require(!c.reason().isBlank(),40000);
            OpsSubjects.publicText(c.reason());
            receipt(application,c,r,null,null,secrets.encrypt("intake-rejection:"+application,c.reason().strip()));
            finish(application,num(row,"user_id"),"REJECTED");
            return Map.of("status","REJECTED");
        }
        var evidence=approvalEvidence(r,c);
        long screen=id();
        require(db.update("""
            INSERT INTO plat_lc_screening(screening_id,application_id,request_mac,purpose,target_club,actor,actor_revision,
                snapshot_digest,evidence_digest,expires_at,screened_at)
            VALUES(?,?,?,?,?,?,?,UNHEX(?),UNHEX(?),?,UTC_TIMESTAMP(3))
            """,screen,application,row.get("request_mac"),c.action(),c.clubId(),web.actor(),web.revision(),
            r.revision(),evidence.digest(),evidence.deadline())==1,40907);
        return Map.of("status","PENDING_FINAL","screeningId",Long.toString(screen));
    }

    private Map<String,Object> screen(long application,PlatformLifecycleController.Decision c) {
        require(!"REJECT".equals(c.action()) && c.screeningId()!=null,40000);
        return db.one("""
            SELECT actor,actor_revision,LOWER(HEX(evidence_digest)) evidence,expires_at
            FROM plat_lc_screening WHERE application_id=? AND screening_id=? AND purpose=? AND (target_club<=>?)
              AND snapshot_digest=UNHEX(?) AND expires_at>UTC_TIMESTAMP(3) AND screened_at<=UTC_TIMESTAMP(3) FOR SHARE
            """,application,c.screeningId(),c.action(),c.clubId(),c.revision());
    }
    void reauthorize(long application,PlatformLifecycleController.Decision c) {
        var maker=screen(application,c);
        web.requireIndependentReview(num(maker,"actor"),num(maker,"actor_revision"),"A2.write");
        if("TRANSFER".equals(c.action()))web.requireSuperAdmin();
    }
    private void recuse(Map<String,Object> maker,Review r) {
        var parties=new ArrayList<>(List.of(Objects.toString(r.row().get("id_card_hash"),""),
            Objects.toString(r.row().get("principal"),"")));
        if(r.row().get("promoter_id")!=null) {
            var p=db.one("""
                SELECT LOWER(u.id_card_hash) person FROM plat_promoter p JOIN usr_account u USING(user_id)
                WHERE p.promoter_id=? AND u.age_status='ADULT_VERIFIED' AND u.account_status='ACTIVE' FOR SHARE
                """,r.row().get("promoter_id"));
            parties.add(Objects.toString(p.get("person"),""));
        }
        if(r.verified().transferClub()>0) {
            var old=db.one("""
                SELECT LOWER(u.id_card_hash) person FROM club_tenant t JOIN usr_account u ON t.owner_user_id=u.user_id
                WHERE t.club_id=? AND u.age_status='ADULT_VERIFIED' AND u.account_status='ACTIVE' FOR SHARE
                """,r.verified().transferClub());
            parties.add(Objects.toString(old.get("person"),""));
        }
        for(String party:new LinkedHashSet<>(parties)) {
            require(party.matches("[0-9a-f]{64}"),40302);
            require(db.find("""
                SELECT 1 FROM plat_lc_person_subject t JOIN plat_web_custody_subject m ON m.actor=?
                JOIN plat_web_custody_subject f ON f.actor=?
                WHERE t.person_ref=UNHEX(?) AND t.revoked_at IS NULL AND t.subject_digest NOT IN (m.subject_digest,f.subject_digest) FOR SHARE
                """,maker.get("actor"),web.actor(),sha("LC_PERSON_V1:"+party))!=null,40302);
        }
    }
    Object finalizeIntake(long application,PlatformLifecycleController.Decision c) {
        var r=exact(application,c);
        var evidence=approvalEvidence(r,c);
        var maker=screen(application,c);
        require(evidence.digest().equals(maker.get("evidence")),40907);
        recuse(maker,r);
        var row=r.row();
        long owner=num(row,"user_id");
        boolean transfer="TRANSFER".equals(c.action());
        OpsSubjects.publicText(r.draft().clubName());
        OpsSubjects.publicText(r.draft().companyName());
        long club=transfer?c.clubId():id();
        require(club>1,40907);
        if(!transfer)bootstrap(club,r.draft(),owner,row,referral(row,r.draft()));
        receipt(application,c,r,club,evidence,null);
        if(transfer)transfer(club,owner,r);
        finish(application,owner,"OPENED");
        return Map.of("status",transfer?"TRANSFERRED":"OPENED","clubId",Long.toString(club));
    }
    private void receipt(long application,PlatformLifecycleController.Decision c,Review r,Long club,Verified evidence,String reason) {
        var row=r.row();
        var previous="TRANSFER".equals(c.action())?db.one("""
            SELECT owner_user_id,lifecycle_revision FROM club_tenant WHERE club_id=? FOR SHARE
            """,club):Map.<String,Object>of();
        require(db.update("""
            INSERT INTO plat_lc_review(application_id,user_id,request_mac,purpose,club_id,actor,actor_revision,
                previous_owner_id,previous_club_revision,screening_id,snapshot_digest,evidence_digest,license_digest,
                service_digest,mandate_digest,expires_at,reason_cipher,decided_at)
            VALUES(?,?,?,?,?,?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),UNHEX(?),?,?,UTC_TIMESTAMP(3))
            """,application,num(row,"user_id"),row.get("request_mac"),c.action(),club,web.actor(),web.revision(),
            previous.get("owner_user_id"),previous.get("lifecycle_revision"),
            c.screeningId(),r.revision(),evidence==null?null:evidence.digest(),row.get("licenseProof"),row.get("serviceProof"),
            row.get("mandateProof"),evidence==null?null:evidence.deadline(),reason)==1,40907);
    }
    private void finish(long application,long owner,String state) {
        require(db.update("""
            UPDATE usr_merchant_intake SET state=?,closed_at=UTC_TIMESTAMP(3),subject_cipher=NULL,
                source_club_id=NULL,promoter_id=NULL WHERE application_id=? AND user_id=?
                AND state='PENDING_IDENTITY' AND expires_at>UTC_TIMESTAMP(3)
            """,state,application,owner)==1,40907);
    }
    private void transfer(long club,long owner,Review r) {
        require(club>1 && r.row().get("promoter_id")==null,40907);
        var draft=r.draft();
        // Only a provider-bound replacement for this company, to a verified active, off-duty staff member.
        // No reassignment of payment credentials, open claims, old contracts or promoter entitlements.
        var t=db.one("""
            SELECT t.owner_user_id,old.staff_id original,newstaff.staff_id target,roledef.role_id
            FROM club_tenant t JOIN club_staff old ON old.club_id=t.club_id AND old.user_id=t.owner_user_id
            JOIN club_staff newstaff ON newstaff.club_id=t.club_id AND newstaff.user_id=?
            JOIN club_member_binding b ON b.club_id=t.club_id AND b.user_id=newstaff.user_id
            JOIN club_role roledef ON roledef.club_id=t.club_id AND roledef.role_code='OWNER' AND roledef.is_system_preset=1
            WHERE t.club_id=? AND t.owner_user_id<>newstaff.user_id AND t.club_status='ACTIVE'
              AND t.is_official_demo=0 AND t.wechat_pay_enabled=0 AND t.promoter_id=0 AND t.show_promoter_join_in_mine=0
              AND BINARY t.company_name=BINARY ? AND BINARY t.unified_credit_code=BINARY ? AND t.license_type=?
              AND old.is_super_manager=1 AND newstaff.is_super_manager=0 AND newstaff.staff_status='ACTIVE'
              AND b.member_status='JOINED' AND old.staff_status='ACTIVE'
              AND old.work_duty_status='OFF_DUTY' AND newstaff.work_duty_status='OFF_DUTY'
              AND NOT EXISTS(SELECT 1 FROM pay_config_version p WHERE p.club_id=t.club_id AND p.state IN ('ACTIVE','DRAFT'))
              AND NOT EXISTS(SELECT 1 FROM gov_close_request q WHERE q.club_id=t.club_id)
              AND NOT EXISTS(SELECT 1 FROM plat_lc_owner_order_stop h WHERE h.club_id=t.club_id FOR SHARE)
              AND NOT EXISTS(SELECT 1 FROM plat_promoter p WHERE p.linked_club_id=t.club_id)
              AND NOT EXISTS(SELECT 1 FROM club_staff_role_rel x WHERE x.club_id=t.club_id AND x.staff_id=old.staff_id
                  AND x.role_id<>roledef.role_id)
              AND NOT EXISTS(SELECT 1 FROM usr_login_session s WHERE s.user_id IN (t.owner_user_id,newstaff.user_id)
                  AND s.revoked_at IS NULL AND s.client_type='MERCHANT_WEB' AND s.expires_at>UTC_TIMESTAMP(3)) FOR UPDATE
            """,owner,club,draft.companyName(),draft.creditCode(),draft.licenseType());
        runoff.requireIdle(club);
        require(db.update("""
            UPDATE club_staff_role_rel SET staff_id=? WHERE club_id=? AND staff_id=? AND role_id=?
            """,t.get("target"),club,t.get("original"),t.get("role_id"))==1,40907);
        require(db.update("""
            UPDATE club_staff SET is_super_manager=(staff_id=?) WHERE club_id=? AND staff_id IN (?,?)
            """,t.get("target"),club,t.get("original"),t.get("target"))==2,40907);
        require(db.update("""
            UPDATE club_tenant SET owner_user_id=?,license_image_private_key=?,esign_service_contract_id=?,
              esign_poa_contract_id=?,is_legal_person_operated=?,lifecycle_revision=lifecycle_revision+1
            WHERE club_id=? AND owner_user_id=?
            """,owner,"evidence:"+r.row().get("licenseProof"),r.row().get("serviceProof"),
            Objects.toString(r.row().get("mandateProof"),""),!draft.declaredDelegate(),club,t.get("owner_user_id"))==1,40907);
    }

    private record Referral(long id,boolean lifetime,long months) {}
    private Referral referral(Map<String,Object> intake,MerchantIntake.Draft v) {
        if(intake.get("promoter_id")==null) {
            require(v.promoCode()==null || v.promoCode().isBlank(),40907);
            return new Referral(0,false,0);
        }
        var promo=db.one("""
            SELECT p.promoter_id,p.user_id,p.entity_name,p.tax_id_or_idcard_hash,u.id_card_hash,
              COALESCE(p.custom_is_lifetime,l.is_lifetime_default) lifetime,l.duration_months_default months
            FROM plat_promoter p JOIN plat_promoter_level l USING(level_id) JOIN usr_account u USING(user_id)
            LEFT JOIN club_tenant t ON t.club_id=p.linked_club_id
            WHERE p.promoter_id=? AND p.promo_code_norm=? AND p.promoter_status='ACTIVE' AND p.pcf_code_live=1 AND l.status=1
              AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED' AND TRIM(p.esign_promoter_contract_id)<>''
              AND ((p.linked_club_id=0 AND ? IS NULL) OR (p.linked_club_id=? AND t.owner_user_id=u.user_id
                AND t.club_status='ACTIVE' AND t.show_promoter_join_in_mine=1 AND t.is_official_demo=0
                AND t.company_name=p.entity_name AND p.entity_type='ENTERPRISE'
                AND SHA2(UPPER(TRIM(t.unified_credit_code)),256)=p.tax_id_or_idcard_hash))
              AND p.entity_name<>? AND p.tax_id_or_idcard_hash<>SHA2(?,256)
            FOR SHARE
            """,intake.get("promoter_id"),new IdentityController.Invite(v.promoCode()).code(),
            intake.get("source_club_id"),intake.get("source_club_id"),v.companyName(),v.creditCode());
        require(num(promo,"user_id")!=num(intake,"user_id"),40904);
        for(String hash:List.of("tax_id_or_idcard_hash","id_card_hash")) {
            String h=promo.get(hash).toString().toLowerCase(Locale.ROOT);
            require(h.matches("[0-9a-f]{64}") && !h.equals(intake.get("principal"))
                && !h.equals(intake.get("id_card_hash")),40904);
        }
        return new Referral(num(promo,"promoter_id"),flag(promo,"lifetime"),num(promo,"months"));
    }

    private void bootstrap(long club,MerchantIntake.Draft v,long owner,Map<String,Object> i,Referral p) {
        require(db.find("""
            SELECT 1 FROM club_tenant WHERE unified_credit_code=? AND club_status<>'CLOSED' FOR UPDATE
            """,v.creditCode())==null,40907);
        // No payment credentials, demo privileges or automatic switching of the applicant's current club.
        db.update("""
            INSERT INTO club_tenant(club_id,club_code,club_name,license_type,company_name,unified_credit_code,
              license_image_private_key,legal_person_name,owner_user_id,is_legal_person_operated,
              esign_service_contract_id,esign_poa_contract_id,promoter_id,promoter_invite_code,
              promoter_bind_is_lifetime,promoter_bind_expire_at,is_official_demo,wechat_pay_enabled,club_status)
            VALUES(?,?,?,?,?,?,?,'',?,?,?,?,?,?,?,IF(?,DATE_ADD(UTC_TIMESTAMP(3),INTERVAL ? MONTH),NULL),0,0,'ACTIVE')
            """,club,"C"+club,v.clubName(),v.licenseType(),v.companyName(),v.creditCode(),
            "evidence:"+i.get("licenseProof"),owner,!v.declaredDelegate(),i.get("serviceProof"),
            Objects.toString(i.get("mandateProof"),""),p.id(),Objects.toString(v.promoCode(),""),
            p.lifetime(),p.id()>0 && !p.lifetime(),p.months());
        db.update("INSERT INTO club_membership_level(club_id,level_no,level_name,min_points) VALUES(?,0,'会员',0)",club);
        db.update("""
            INSERT INTO club_member_binding(club_id,user_id,source_invite_code,club_nickname) VALUES(?,?,'','店主')
            """,club,owner);
        db.update("INSERT INTO club_fee_rebate_account(club_id) VALUES(?)",club);
        db.update("INSERT INTO merchant_storefront(club_id,hours) VALUES(?,'')",club);
        db.update("INSERT INTO club_dispatch_push_policy(club_id,tiers_json) VALUES(?,JSON_ARRAY())",club);
        long staff=id();
        db.update("""
            INSERT INTO club_staff(club_id,staff_id,user_id,staff_name,is_super_manager) VALUES(?,?,?,'店主',1)
            """,club,staff,owner);
        db.update("""
            INSERT INTO club_role(club_id,role_code,role_name,is_system_preset,permissions_json,push_event_scopes_json)
            VALUES(?,'OWNER','店主',1,JSON_ARRAY('catalog.read','catalog.write','orders.read','orders.manage',
              'promo.manage','dispatch.write','players.manage','cs.lock','cs.rank','cs.adjust','finance.read',
              'refund.review','refund.approve','withdraw.approve','staff.read','staff.duty','rbac.manage'),JSON_ARRAY())
            """,club);
        db.update("""
            INSERT INTO club_staff_role_rel(club_id,staff_id,role_id)
            SELECT club_id,?,role_id FROM club_role WHERE club_id=? AND role_code='OWNER'
            """,staff,club);
    }
}
