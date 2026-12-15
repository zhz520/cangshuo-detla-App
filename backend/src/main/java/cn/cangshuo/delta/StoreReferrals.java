package cn.cangshuo.delta;

import java.util.*;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@RestController
class StoreReferrals {
    private final Db db;
    private final Session s;
    private final Writes writes;

    StoreReferrals(Db db,Session s,Writes writes){this.db=db;this.s=s;this.writes=writes;}

    // 认证、店主、级别、签约及店状态必须同时有效。绝不从推荐关系反查其他店铺目录。
    private static final String APPROVED="""
        FROM plat_promoter p
        JOIN usr_account promoterAccount ON promoterAccount.user_id=p.user_id
        JOIN plat_promoter_level l ON l.level_id=p.level_id
        LEFT JOIN club_tenant t ON t.club_id=p.linked_club_id AND t.owner_user_id=p.user_id
            AND t.club_status='ACTIVE' AND t.is_official_demo=0
            AND p.entity_type='ENTERPRISE' AND t.company_name=p.entity_name AND t.company_name<>''
            AND t.unified_credit_code<>'' AND SHA2(UPPER(TRIM(t.unified_credit_code)),256)=p.tax_id_or_idcard_hash
        WHERE p.promoter_status='ACTIVE' AND p.pcf_code_live=1 AND l.status=1 AND promoterAccount.account_status='ACTIVE'
            AND promoterAccount.age_status='ADULT_VERIFIED' AND TRIM(p.esign_promoter_contract_id)<>''
        """;

    @GetMapping("/merchant-api/v1/promoter/store-entry-switch")
    @Access(value=MERCHANT,permission="promo.manage")
    Api<?> setting() {
        var row=db.find("SELECT t.show_promoter_join_in_mine enabled "+APPROVED+" AND t.club_id=? AND p.user_id=?",s.club(),s.user());
        return ok(Map.of("canManage",row!=null,"showPromoterJoinInMine",row!=null && flag(row,"enabled")));
    }

    record Switch(@NotNull @JsonDeserialize(using=IntakeBoolean.class) Boolean showPromoterJoinInMine) {}
    @PutMapping("/merchant-api/v1/promoter/store-entry-switch")
    @Access(value=MERCHANT,permission="promo.manage",write=true)
    Api<?> setting(@Valid @RequestBody Switch change) {
        return writes.run(change,()->{
            require(db.find("SELECT 1 "+APPROVED+" AND t.club_id=? AND p.user_id=? FOR UPDATE",s.club(),s.user())!=null,40302);
            db.update("UPDATE club_tenant SET show_promoter_join_in_mine=? WHERE club_id=? AND owner_user_id=?",
                change.showPromoterJoinInMine(),s.club(),s.user());
            return change;
        });
    }

    @GetMapping("/api/v1/club/merchant-entry") @Access(MEMBER)
    Api<?> entry() {
        var row=db.find("SELECT p.promo_code_display code "+APPROVED+"""
             AND t.club_id=? AND t.show_promoter_join_in_mine=1 AND p.user_id<>?
             AND NOT EXISTS(SELECT 1 FROM usr_account a WHERE a.user_id=? AND a.id_card_hash<>''
                  AND a.id_card_hash IN (p.tax_id_or_idcard_hash,promoterAccount.id_card_hash))
            """,s.club(),s.user(),s.user());
        boolean pending=db.find("SELECT 1 FROM usr_merchant_intake WHERE pending_user_id=? AND expires_at>UTC_TIMESTAMP(3)",s.user())!=null;
        boolean direct=owner(db,s);
        return ok(Map.of("pending",pending,"showPromoterJoinInMine",row!=null,
            "canApply",row!=null || direct,"code",row==null?"":row.get("code")));
    }

    private static boolean owner(Db db,Session s) {
        return db.find("""
            SELECT 1 FROM club_tenant t JOIN club_staff st USING(club_id)
             WHERE t.club_id=? AND t.owner_user_id=? AND st.user_id=t.owner_user_id
               AND t.club_status='ACTIVE' AND t.is_official_demo=0 AND st.staff_status='ACTIVE'
            """,s.club(),s.user())!=null;
    }

    record Referral(Long promoter,Long sourceClub) {}
    static Referral check(Db db,Session s,String code,String company,String credit,String applicantHash) {
        if(code==null || code.isBlank()) {
            // 招商码可留空；没有开放入口时不得用空码绕过门店开关。
            require(owner(db,s) || db.find("SELECT 1 "+APPROVED+
                " AND t.club_id=? AND t.show_promoter_join_in_mine=1 AND p.user_id<>? FOR SHARE",s.club(),s.user())!=null,40302);
            return new Referral(null,null);
        }
        var row=db.one("""
            SELECT p.promoter_id,p.linked_club_id,
                (p.user_id=? OR (?<>'' AND ? IN (p.tax_id_or_idcard_hash,promoterAccount.id_card_hash))
                  OR SHA2(?,256)=p.tax_id_or_idcard_hash OR p.entity_name=?
                  OR t.unified_credit_code=? OR t.company_name=?) selfMatch
            """+APPROVED+"""
             AND p.promo_code_norm=? AND (p.linked_club_id=0 OR (t.club_id=? AND t.show_promoter_join_in_mine=1))
             FOR SHARE
            """,s.user(),applicantHash,applicantHash,credit,company,credit,company,
            new IdentityController.Invite(code).code(),s.club());
        require(!flag(row,"selfMatch"),40904);
        long linked=num(row,"linked_club_id");
        return new Referral(num(row,"promoter_id"),linked==0?null:linked);
    }
}
