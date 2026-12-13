package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.stereotype.Component;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;
import static cn.cangshuo.delta.PlatformGovernance.*;

@Component @GovernanceLab
class GovernanceOpening {
    private final Db db;
    private final AccountSecrets secrets;
    private final ObjectMapper json;
    private final MerchantIntakeExpiry expiry;
    GovernanceOpening(Db db,AccountSecrets secrets,ObjectMapper json,MerchantIntakeExpiry expiry) {
        this.db=db; this.secrets=secrets; this.json=json; this.expiry=expiry;
    }
    private MerchantIntake.Draft unseal(long id,long owner,Object cipher) {
        try {
            return json.readValue(secrets.decrypt("merchant-intake:"+owner+":"+id,cipher.toString()),MerchantIntake.Draft.class);
        } catch(Exception invalid){throw fail(40907);}
    }

    Plan prepare(Actor actor,Permit p) {
        long target=p.target();
        var intake=db.one("""
            SELECT i.user_id,i.subject_cipher,i.declared_delegate,i.promoter_id,i.source_club_id,
              LOWER(HEX(i.request_mac)) requestMac,LOWER(HEX(i.service_sha256)) serviceDoc,
              LOWER(HEX(i.mandate_sha256)) mandateDoc,LOWER(u.id_card_hash) id_card_hash,
              LOWER(HEX(k.evidence_digest)) licenseProof,LOWER(HEX(k.principal_digest)) principal,
              LOWER(HEX(s.evidence_digest)) serviceProof,LOWER(HEX(m.evidence_digest)) mandateProof
            FROM usr_merchant_intake i JOIN usr_account u USING(user_id)
            JOIN gov_proof k ON k.application_id=i.application_id AND k.user_id=u.user_id AND k.stage='LICENSE'
              AND k.person_digest=UNHEX(u.id_card_hash)
            JOIN gov_proof s ON s.application_id=k.application_id AND s.stage='SERVICE'
              AND s.person_digest=k.person_digest AND s.principal_digest=k.principal_digest
            LEFT JOIN gov_proof m ON m.application_id=k.application_id AND m.stage='MANDATE'
              AND m.person_digest=k.person_digest AND m.principal_digest=k.principal_digest
            WHERE i.application_id=? AND i.state='PENDING_IDENTITY' AND i.expires_at>UTC_TIMESTAMP(3)
              AND i.declared_delegate=(m.user_id IS NOT NULL) AND i.declared_delegate=(k.person_digest<>k.principal_digest)
              AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
              AND NOT EXISTS(SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=i.user_id)
            FOR UPDATE
            """,target);
        long owner=num(intake,"user_id");
        require(actor.id()!=owner && !actor.person().equals(intake.get("principal"))
            && !actor.person().equals(intake.get("id_card_hash")),40302);
        boolean delegate=flag(intake,"declared_delegate");
        var draft=unseal(target,owner,intake.get("subject_cipher"));
        require(expiry.accepting() && draft.declaredDelegate()==delegate && draft.consent()
            && draft.companyName().equals(draft.settlementName())
            && draft.serviceSha256().equals(intake.get("serviceDoc"))
            && draft.serviceSha256().equals(GovernanceIntake.document("service"))
            && Objects.equals(draft.mandateSha256(),intake.get("mandateDoc"))
            && (!delegate || draft.mandateSha256().equals(GovernanceIntake.document("mandate"))),40907);
        var promo=referral(intake,draft,actor);
        String digest=sha("opening:"+target+":"+owner+":"+intake.get("requestMac")+":"+intake.get("licenseProof")
            +":"+intake.get("mandateProof")+":"+intake.get("serviceProof")+":"+promo);
        var details=Map.of("delegate",delegate,"licenseEvidence",intake.get("licenseProof"),
            "mandateEvidence",Objects.toString(intake.get("mandateProof"),""),"serviceEvidence",intake.get("serviceProof"),
            "serviceDocument",draft.serviceSha256(),"mandateDocument",Objects.toString(draft.mandateSha256(),""),
            "companyName",draft.companyName(),"clubName",draft.clubName(),"licenseType",draft.licenseType());
        boolean open=p.op().equals("OPEN");
        Long club=open?id():null;
        return new Plan(digest,club,details,()->{
            if(open)bootstrap(club,draft,owner,intake,promo);
        },decision->{
            if(!p.op().equals("REVIEW"))require(db.update("""
                UPDATE usr_merchant_intake SET state=?,closed_at=UTC_TIMESTAMP(3),subject_cipher=NULL,
                  source_club_id=NULL,promoter_id=NULL WHERE application_id=? AND user_id=?
                  AND state='PENDING_IDENTITY' AND expires_at>UTC_TIMESTAMP(3)
                """,open?"OPENED":"REJECTED",target,owner)==1,40907);
        });
    }

    private record Referral(long id,boolean lifetime,long months) {}
    private Referral referral(Map<String,Object> intake,MerchantIntake.Draft v,Actor actor) {
        if(intake.get("promoter_id")==null) {
            require(v.promoCode()==null || v.promoCode().isBlank(),40907);
            return new Referral(0,false,0);
        }
        var promo=db.one("""
            SELECT p.promoter_id,p.user_id,p.entity_name,p.tax_id_or_idcard_hash,u.id_card_hash,
              COALESCE(p.custom_is_lifetime,l.is_lifetime_default) lifetime,l.duration_months_default months
            FROM plat_promoter p JOIN plat_promoter_level l USING(level_id) JOIN usr_account u USING(user_id)
            LEFT JOIN club_tenant t ON t.club_id=p.linked_club_id
            WHERE p.promoter_id=? AND p.promo_code_norm=? AND p.promoter_status='ACTIVE' AND l.status=1
              AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED' AND TRIM(p.esign_promoter_contract_id)<>''
              AND ((p.linked_club_id=0 AND ? IS NULL) OR (p.linked_club_id=? AND t.owner_user_id=u.user_id
                AND t.club_status='ACTIVE' AND t.show_promoter_join_in_mine=1 AND t.is_official_demo=0
                AND t.company_name=p.entity_name AND p.entity_type='ENTERPRISE'
                AND SHA2(UPPER(TRIM(t.unified_credit_code)),256)=p.tax_id_or_idcard_hash))
              AND p.entity_name<>? AND p.tax_id_or_idcard_hash<>SHA2(?,256)
            FOR SHARE
            """,intake.get("promoter_id"),new IdentityController.Invite(v.promoCode()).code(),
            intake.get("source_club_id"),intake.get("source_club_id"),v.companyName(),v.creditCode());
        require(num(promo,"user_id")!=actor.id() && num(promo,"user_id")!=num(intake,"user_id"),40904);
        for(String hash:List.of("tax_id_or_idcard_hash","id_card_hash")) {
            String h=promo.get(hash).toString().toLowerCase(Locale.ROOT);
            require(h.matches("[0-9a-f]{64}") && !h.equals(intake.get("principal"))
                && !h.equals(intake.get("id_card_hash")) && !h.equals(actor.person()),40904);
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
            "lab-digest:"+i.get("licenseProof"),owner,!v.declaredDelegate(),i.get("serviceProof"),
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
