package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

// Embedded rule triage only. SQL projects counts, never messages, sender IDs or contact details.
// Separate 3h windows prevent a single busy morning from occupying the whole daily sample.
final class LabPrivacyPlan {
    private static final Map<String,String> TERMS=Map.of(
        "SEXUAL","色情|招嫖|裸聊",
        "GAMBLING","赌博|下注|博彩",
        "OFF_PLATFORM","私单|私下转账|脱离平台交易",
        "CHEAT_THEFT","外挂|盗号|代开挂",
        "LAUNDERING","洗钱|跑分|出借银行卡",
        "THREAT","杀了你|人身威胁|打死你",
        "MINOR_RISK","未成年|未满十八|小学生充值",
        "OTHER_ILLEGAL","毒品|伪造证件|非法交易");
    private static final String COUNTS=TERMS.entrySet().stream()
        .map(e->"COALESCE(SUM(REGEXP_LIKE(terms,'"+e.getValue()+"')),0) AS risk_"+e.getKey())
        .collect(Collectors.joining(","));

    static void screen(Db db,long club,LocalDate day) {
        if(db.find("SELECT 1 FROM lab_chat_screen WHERE club_id=? AND business_day=?",club,day)!=null) return;
        var start=day.atStartOfDay().minusHours(8);
        var counts=new TreeMap<String,Long>();
        int sampled=0;
        for(int i=0;i<8;i++) {
            var row=db.one("SELECT COUNT(*) samples,"+COUNTS+"""
                 FROM (
                   SELECT REGEXP_REPLACE(m.body,'[^一-龥]','') terms FROM chat_message m
                   JOIN usr_account u ON m.sender_id=u.user_id
                   WHERE m.club_id=? AND m.sent_at>=? AND m.sent_at<? AND m.body IS NOT NULL
                     AND u.account_status='ACTIVE' AND m.body NOT IN ('','[消息已清除]')
                     AND m.product_id IS NULL AND m.order_id IS NULL AND m.media_id IS NULL
                   ORDER BY m.sent_at,m.conversation_id,m.message_id LIMIT 32
                 ) sample_text
                """,club,start,start.plusHours(3));
            sampled+=Math.toIntExact(Db.num(row,"samples"));
            TERMS.keySet().forEach(category->counts.merge(category,Db.num(row,"risk_"+category),Long::sum));
            start=start.plusHours(3);
        }
        boolean alert=counts.values().stream().anyMatch(n->n>0);
        try {
            db.update("""
                INSERT INTO lab_chat_screen(club_id,business_day,sampled,risk_counts,ai_state,alert_state)
                VALUES(?,?,?,?,'NOT_VERIFIABLE',?)
                """,club,day,sampled,Checkout.json(counts),alert?"REVIEW_PENDING":"NO_RULE_HIT");
        } catch(org.springframework.dao.DuplicateKeyException overlap) {
            // Concurrent daily run. The sole key is (club_id,business_day); never replace the first observation.
            db.one("SELECT 1 FROM lab_chat_screen WHERE club_id=? AND business_day=?",club,day);
        }
    }

    // Conservative estimate, not a deletion manifest. Exclude every V033 media FK regardless of
    // scope, public hashes, shared files, implicit JSON/legacy paths, receipts and retained evidence.
    // A substring match can only keep extra images. Never traverse the media directory.
    private static final String CANDIDATES="""
        SELECT COUNT(*) FROM media_file m
        WHERE m.club_id=? AND m.scope='STORE' AND m.public_path IS NULL AND m.withdrawal_id IS NULL
          AND m.mime_type IN ('image/png','image/jpeg') AND m.created_at<UTC_TIMESTAMP(3)-INTERVAL 90 DAY
          AND m.bytes_count>0 AND m.bytes_count=OCTET_LENGTH(m.content) AND m.sha256=SHA2(m.content,256)
          AND NOT EXISTS (SELECT 1 FROM media_file x WHERE x.club_id=m.club_id AND x.media_id<>m.media_id
            AND COALESCE(x.sha256,SHA2(x.content,256),m.sha256)=m.sha256)
          AND NOT EXISTS (SELECT 1 FROM club_tenant t WHERE t.club_id=m.club_id AND t.license_image_private_key<>'')
          AND NOT EXISTS (SELECT 1 FROM club_member_binding b WHERE b.club_id=m.club_id
            AND m.media_id IN (b.avatar_media_id,b.background_id))
          AND NOT EXISTS (SELECT 1 FROM club_player_profile b WHERE b.club_id=m.club_id
            AND m.media_id IN (b.avatar_media_id,b.voice_media_id))
          AND NOT EXISTS (SELECT 1 FROM product p WHERE p.club_id=m.club_id AND p.cover_media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM product_photo p WHERE p.club_id=m.club_id AND p.media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM club_banner b WHERE b.club_id=m.club_id AND b.media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM club_announcement a WHERE a.club_id=m.club_id AND
            (a.cover_id=m.media_id OR LOCATE(CAST(m.media_id AS CHAR),CONCAT_WS(' ',a.body,a.highlights))>0))
          AND NOT EXISTS (SELECT 1 FROM demo_talent t WHERE t.club_id=m.club_id
            AND (m.media_id IN (t.avatar_id,t.cover_id,t.voice_id) OR t.album IS NOT NULL))
          AND NOT EXISTS (SELECT 1 FROM merchant_storefront s WHERE s.club_id=m.club_id
            AND m.media_id IN (s.public_license_media_id,s.price_list_media_id))
          AND NOT EXISTS (SELECT 1 FROM player_application a WHERE a.club_id=m.club_id AND a.proof_media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM chat_message c WHERE c.club_id=m.club_id AND c.media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM order_progress e WHERE e.club_id=m.club_id AND e.media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM demo_event e WHERE e.club_id=m.club_id AND e.media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM order_complaint c WHERE c.club_id=m.club_id AND c.evidence_media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM demo_complaint c WHERE c.club_id=m.club_id AND c.evidence_media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM merchant_promo_request r WHERE r.invoice_club_id=m.club_id AND r.invoice_media_id=m.media_id)
          AND NOT EXISTS (SELECT 1 FROM player_review r WHERE r.club_id=m.club_id
            AND LOCATE(CAST(m.media_id AS CHAR),CAST(r.photos AS CHAR))>0)
          AND NOT EXISTS (SELECT 1 FROM demo_review r WHERE r.club_id=m.club_id
            AND LOCATE(CAST(m.media_id AS CHAR),CAST(r.photos AS CHAR))>0)
          AND NOT EXISTS (SELECT 1 FROM api_idempotency i WHERE i.club_id=m.club_id
            AND LOCATE(CAST(m.media_id AS CHAR),CAST(i.result_json AS CHAR))>0)
          AND NOT EXISTS (SELECT 1 FROM trd_order o WHERE o.club_id=m.club_id
            AND LOCATE(CAST(m.media_id AS CHAR),CAST(o.product_snapshot_json AS CHAR))>0)
        """;

    static void preview(Db db,long club,LocalDate day) {
        if(db.find("SELECT 1 FROM lab_media_plan WHERE club_id=? AND business_day=?",club,day)!=null) return;
        db.update("""
            INSERT INTO lab_media_plan(club_id,business_day,candidate_count,mode)
            VALUES(?,?,?,'PREVIEW_ONLY') ON DUPLICATE KEY UPDATE mode='PREVIEW_ONLY'
            """,club,day,db.number(CANDIDATES,club));
    }
}
