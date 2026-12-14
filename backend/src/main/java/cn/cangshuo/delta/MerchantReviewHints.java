package cn.cangshuo.delta;

import java.util.*;
import java.util.stream.Collectors;
import static cn.cangshuo.delta.Db.*;

// View hints, never an authorization decision. Evaluate the live acting
// employee over only the current result page, without exposing participant IDs.
final class MerchantReviewHints {
    private MerchantReviewHints() {}

    private static final String NO_TEAM_OR_ASSIGNMENT="""
        NOT EXISTS(SELECT 1 FROM player_team_member m WHERE m.club_id=o.club_id AND m.order_id=o.order_id
          AND m.user_id=a.uid AND m.status IN ('SERVING','COMPLETED','REPLACED','ACCEPTED'))
        AND NOT EXISTS(SELECT 1 FROM order_player x JOIN club_player_profile p USING(club_id,player_profile_id)
          WHERE x.club_id=o.club_id AND x.order_id=o.order_id AND p.user_id=a.uid
            AND x.state IN ('SERVING','REPLACED','COMPLETED'))
        """;

    // MediaController registers validated, sanitized image bytes with length/hash.
    // Project only the bounded evidence shape; the writer locks and rehashes
    // the one selected proof before approval.
    static final String PRIVATE_APPLICATION_IMAGE="""
        f.scope='EVIDENCE' AND f.public_path IS NULL AND f.sha256 IS NOT NULL
          AND f.bytes_count BETWEEN 1 AND %d AND f.bytes_count=OCTET_LENGTH(f.content)
          AND ((f.mime_type='image/png' AND HEX(LEFT(f.content,8))='89504E470D0A1A0A')
            OR (f.mime_type='image/jpeg' AND HEX(LEFT(f.content,3))='FFD8FF'))
        """.formatted(MediaController.MAX_IMAGE_BYTES);

    enum Kind {
        REFUND("refundId","canReject","orders.read","""
            SELECT f.refund_id id,
              (o.paid_at IS NOT NULL AND o.paid_at>UTC_TIMESTAMP(3)-INTERVAL 1 YEAR
               AND o.paid_at<=UTC_TIMESTAMP(3)
               AND (f.refund_status='WAIT_CS_REVIEW'
                 OR (o.paid_attempt_no IS NOT NULL AND EXISTS(%s)
                   AND (o.settled_status<>'PENDING' OR (o.wx_share_after IS NOT NULL
                     AND NOT EXISTS(SELECT 1 FROM trd_wechat_profit_sharing q
                       WHERE q.club_id=o.club_id AND q.order_id=o.order_id)))))) canApprove
            FROM actor a JOIN trd_order_refund f ON f.club_id=a.clubId
            JOIN visible v ON v.rowId=f.refund_id
            JOIN trd_order o USING(club_id,order_id) JOIN order_contract c USING(club_id,order_id)
            WHERE f.customer_user_id<>a.uid
              AND ((f.refund_status='WAIT_CS_REVIEW' AND EXISTS(%s))
                 OR (f.refund_status='WAIT_MANAGER_APPROVE' AND f.cs_reviewer_staff_id<>a.staff
                    AND EXISTS(%s)))
            """.formatted(WeChatOriginal.REVIEWER.formatted("f.order_id","f.club_id","f.cs_reviewer_staff_id","'refund.review'"),
                WeChatOriginal.REVIEWER.formatted("f.order_id","f.club_id","a.staff","'refund.review'"),
                WeChatOriginal.REVIEWER.formatted("f.order_id","f.club_id","a.staff","'refund.approve'"))),
        COMPLAINT("orderId","canResolve","orders.manage","""
            SELECT o.order_id id FROM actor a JOIN order_complaint c ON c.club_id=a.clubId
            JOIN visible v ON v.rowId=c.order_id JOIN trd_order o USING(club_id,order_id)
            WHERE c.state IN ('OPEN','APPEALED') AND o.paid_at IS NOT NULL
              AND c.customer_user_id=o.customer_user_id AND o.customer_user_id<>a.uid AND
            """+NO_TEAM_OR_ASSIGNMENT),
        REPLACEMENT("requestId","canReview","orders.manage","""
            SELECT r.request_id id,(o.order_status<>'SERVING') needsStaleResolution
            FROM actor a JOIN player_replacement r ON r.club_id=a.clubId
            JOIN visible v ON v.rowId=r.request_id
            JOIN trd_order o USING(club_id,order_id) JOIN order_contract c USING(club_id,order_id)
            JOIN player_team t USING(club_id,order_id)
            LEFT JOIN club_player_profile incoming ON incoming.club_id=r.club_id AND incoming.player_profile_id=r.target_id
            WHERE r.status='PENDING' AND t.demo_id IS NULL
              AND o.customer_user_id<>a.uid AND r.requester_user_id<>a.uid
              AND (r.target_id IS NULL OR incoming.user_id<>a.uid) AND
            """+NO_TEAM_OR_ASSIGNMENT),
        PLAYER("playerId","canManage","players.manage","""
            SELECT p.player_profile_id id,
              (p.audit_status='PENDING' AND applicant.age_status='ADULT_VERIFIED'
               AND applicant.account_status='ACTIVE' AND %s) canApproveApplication
            FROM actor a JOIN club_player_profile p ON p.club_id=a.clubId
            JOIN visible v ON v.rowId=p.player_profile_id JOIN usr_account applicant ON applicant.user_id=p.user_id
            LEFT JOIN player_application n ON n.club_id=p.club_id AND n.player_profile_id=p.player_profile_id AND n.user_id=p.user_id
            LEFT JOIN media_file f ON f.club_id=n.club_id AND f.media_id=n.proof_media_id AND f.owner_user_id=n.user_id
            WHERE p.user_id<>a.uid AND (p.audit_status IN ('APPROVED','FROZEN')
                OR (p.audit_status='PENDING' AND f.media_id IS NOT NULL))
            """.formatted(PRIVATE_APPLICATION_IMAGE)),
        DEPOSIT("depositNo","canReview","withdraw.approve","""
            SELECT d.deposit_no id FROM actor a JOIN player_deposit d ON d.club_id=a.clubId
            JOIN visible v ON v.rowId=d.deposit_no
            JOIN club_player_profile p USING(club_id,player_profile_id)
            WHERE d.state='WAIT_AUDIT' AND p.user_id<>a.uid
            """);
        final String key,flag,permission,sql;
        Kind(String key,String flag,String permission,String sql) {
            this.key=key;this.flag=flag;this.permission=permission;this.sql=sql;
        }
    }

    static List<Map<String,Object>> apply(Db db,Session s,List<Map<String,Object>> rows,Kind kind) {
        if(!"MERCHANT_WEB".equals(s.client()) || rows.isEmpty())return rows;
        // JSON_TABLE parses only IDs already projected by this tenant-scoped DAO.
        // Deposit identifiers are opaque model strings, not numeric player IDs.
        String keys=rows.stream().map(row->Objects.toString(row.get(kind.key),""))
            .filter(key->key.matches(kind==Kind.DEPOSIT?"[A-Za-z0-9_-]{1,64}":"[1-9][0-9]{0,18}"))
            .map(key->"\""+key+"\"").collect(Collectors.joining(",","[","]"));
        String keyType=kind==Kind.DEPOSIT?"VARCHAR(64)":"BIGINT UNSIGNED";
        var allowed=db.list("""
            WITH actor AS (
              SELECT st.club_id clubId,st.user_id uid,st.staff_id staff
              FROM club_staff st JOIN club_tenant t USING(club_id) JOIN usr_account u USING(user_id)
              WHERE st.club_id=? AND st.user_id=? AND st.staff_id=? AND st.staff_status='ACTIVE'
                AND t.is_official_demo=0 AND t.club_status='ACTIVE' AND u.account_status='ACTIVE'
                AND EXISTS(SELECT 1 FROM club_staff_role_rel sr JOIN club_role g USING(club_id,role_id)
                  WHERE sr.club_id=st.club_id AND sr.staff_id=st.staff_id AND JSON_CONTAINS(g.permissions_json,JSON_QUOTE(?)))
            ), visible AS (
              SELECT rowId FROM JSON_TABLE(?, '$[*]' COLUMNS(rowId %s PATH '$')) AS own_rows
            )
            """.formatted(keyType)+kind.sql,s.club(),s.user(),s.staff(),kind.permission,keys);
        var ids=allowed.stream().collect(Collectors.toMap(row->row.get("id").toString(),row->row));
        for(var row:rows){
            var proof=ids.get(Objects.toString(row.get(kind.key),""));
            row.put(kind.flag,proof!=null);
            switch(kind){
                case REFUND->row.put("canApprove",proof!=null && flag(proof,"canApprove"));
                case REPLACEMENT->row.put("needsStaleResolution",proof!=null && flag(proof,"needsStaleResolution"));
                case PLAYER->row.put("canApproveApplication",proof!=null && flag(proof,"canApproveApplication"));
                default->{}
            }
        }
        return rows;
    }
}
