package cn.cangshuo.delta;

import java.util.*;
import static cn.cangshuo.delta.Api.require;
import static cn.cangshuo.delta.Db.*;

/** Shared isolated erasure. No controller, scheduler, standalone transaction or filesystem access. */
final class FixtureErasure {
    private FixtureErasure() {}

    // This is a fingerprint of business facts, not a hash of contact information or message bodies.
    static final String ORDER_DIGEST="""
        UNHEX(SHA2(CONCAT_WS(':','ORD1',o.club_id,o.order_id,o.order_status,o.settled_status,
          o.pay_amount_cents,o.refunded_online_cents,o.refund_pending_cents,o.paid_attempt_no,o.paid_config_version,
          s.actual_split_cents,s.rebate_offset_cents,s.returned_split_cents,s.returned_rebate_cents,
          p.action_id,p.amount_cents,f.request_digest,x.action_id,x.request_digest),256))
        """;

    // Only a paid and settled LocalIsv fixture with an exact, live, independent alternative
    // custody receipt can leave the App. Never treat a status string as payment evidence.
    static boolean covered(Db db,long user,long request,byte[] token) {
        if(!db.isolated(true)) return false;
        return db.find("""
            SELECT 1 FROM trd_order o
            WHERE o.customer_user_id=? AND (o.order_status<>'CANCELLED' OR o.paid_at IS NOT NULL
              OR o.paid_attempt_no IS NOT NULL OR EXISTS(SELECT 1 FROM payment_attempt a
                 WHERE a.club_id=o.club_id AND a.order_id=o.order_id)
              OR EXISTS(SELECT 1 FROM fin_action z WHERE z.club_id=o.club_id AND z.order_id=o.order_id))
            AND NOT EXISTS(
              SELECT 1 FROM plat_fixture_claim_custody c
              JOIN plat_closure_grant g ON g.token_hash=c.token_hash AND g.request_id=c.request_id
                AND g.fixture_user_id=c.user_id AND g.operation='APPROVE' AND g.operator_user_id<>c.custodian_id
                AND g.revoked_at IS NULL AND g.expires_at>UTC_TIMESTAMP(3)
              JOIN plat_closure_operator a ON a.operator_user_id=c.custodian_id AND a.revoked_at IS NULL
              JOIN usr_account u ON u.user_id=c.custodian_id AND u.account_status='ACTIVE'
              JOIN usr_account buyer ON buyer.user_id=c.user_id AND buyer.age_status='ADULT_VERIFIED'
              JOIN order_contract k ON k.club_id=c.club_id AND k.order_id=c.order_id AND k.verified=1
              JOIN payment_attempt p ON p.club_id=c.club_id AND p.order_id=c.order_id AND p.state='PAID_CONFIRMED'
              JOIN fin_action f ON f.club_id=c.club_id AND f.order_id=c.order_id AND f.action_id=p.action_id
              JOIN trd_wechat_profit_sharing s ON s.club_id=c.club_id AND s.order_id=c.order_id AND s.ps_status='SUCCESS'
              JOIN fin_action x ON x.club_id=c.club_id AND x.order_id=c.order_id AND x.biz_no=s.out_order_no
                AND x.parent_no=p.attempt_no AND x.kind IN ('UNFREEZE','SPLIT_AND_UNFREEZE') AND x.state='SUCCESS'
              WHERE c.club_id=o.club_id AND c.order_id=o.order_id AND c.user_id=o.customer_user_id
                AND c.request_id=? AND c.token_hash=? AND c.issued_at<=UTC_TIMESTAMP(3)
                AND c.custody_digest<>UNHEX(REPEAT('00',32)) AND c.order_digest=%s
                AND NOT EXISTS(SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=c.custodian_id)
                AND o.order_status='COMPLETED' AND o.settled_status='SETTLED' AND o.completed_at IS NOT NULL
                AND o.paid_at IS NOT NULL AND o.refund_pending_cents=0 AND o.refunded_online_cents=0
                AND o.paid_attempt_no=p.attempt_no AND o.pay_amount_cents=p.amount_cents
                AND f.state='SUCCESS' AND f.kind='PAY' AND f.biz_no=p.attempt_no AND f.channel_no=o.channel_trade_no
                AND BINARY o.channel_trade_no=BINARY CONCAT('LOCAL',p.attempt_no)
                AND k.receiver_ref=o.sub_mchid AND k.config_version=o.paid_config_version
                AND f.config_version=k.config_version AND x.config_version=k.config_version
                AND f.receiver_ref=k.receiver_ref AND x.receiver_ref=k.receiver_ref
                AND s.wx_transaction_id=o.channel_trade_no AND s.sub_mchid=o.sub_mchid
                AND s.order_pay_amount_cents=o.pay_amount_cents AND s.split_base_pay_cents=o.pay_amount_cents
                AND s.actual_split_cents=x.amount_cents AND s.returned_rebate_cents=0 AND s.returned_split_cents=0
                AND s.actual_split_cents+s.rebate_offset_cents=s.planned_split_cents
                AND NOT EXISTS(SELECT 1 FROM wx_app_attempt w WHERE w.club_id=o.club_id AND w.order_id=o.order_id)
                AND NOT EXISTS(SELECT 1 FROM trd_order_refund r WHERE r.club_id=o.club_id AND r.order_id=o.order_id)
                AND NOT EXISTS(SELECT 1 FROM order_complaint r WHERE r.club_id=o.club_id AND r.order_id=o.order_id)
                AND NOT EXISTS(SELECT 1 FROM player_earning e WHERE e.club_id=o.club_id AND e.order_id=o.order_id
                                   AND e.recovery_due_cents<>0)
                AND NOT EXISTS(SELECT 1 FROM fin_action z WHERE z.club_id=o.club_id AND z.order_id=o.order_id
                                   AND z.action_id NOT IN (x.action_id,p.action_id)))
            LIMIT 1
            """.formatted(ORDER_DIGEST),user,request,token)==null;
    }

    // Never infer ownership from a name, a URL or a substring. An exact locally issued
    // upload + one matching chat attachment + exact bytes is the only disposable class.
    // A legacy pointer without a foreign key is an unknown hold, not a negative lookup:
    // even an encoded, obsolete or unrecognised value blocks that club's media disposal.
    static boolean sharedMedia(Db db,long user) {
        if(db.find("SELECT 1 FROM media_file WHERE owner_user_id=? LIMIT 1",user)==null) return false;
        return db.find("""
            SELECT 1 FROM media_file m WHERE m.owner_user_id=? AND (
              m.scope<>'CHAT' OR m.public_path IS NOT NULL OR m.withdrawal_id IS NOT NULL
              OR m.mime_type NOT IN ('image/jpeg','image/png') OR m.content IS NULL OR m.bytes_count IS NULL
              OR m.bytes_count NOT BETWEEN 1 AND 5242880 OR OCTET_LENGTH(m.content)<>m.bytes_count
              OR m.sha256 IS NULL OR BINARY m.sha256<>BINARY SHA2(m.content,256)
              OR EXISTS(SELECT 1 FROM media_file twin WHERE (twin.club_id<>m.club_id OR twin.media_id<>m.media_id)
                  AND (twin.sha256=m.sha256 OR (twin.sha256 IS NULL AND SHA2(twin.content,256)=m.sha256)))
              OR (SELECT COUNT(*) FROM api_idempotency a WHERE a.club_id=m.club_id
                   AND a.user_id=m.owner_user_id AND a.operation='MediaController.upload'
                   AND BINARY (a.result_json->>'$.mediaId')=BINARY CAST(m.media_id AS CHAR)
                   AND BINARY (a.result_json->>'$.url')=BINARY m.media_url)<>1
              OR (SELECT COUNT(*) FROM chat_message j WHERE j.club_id=m.club_id AND j.media_id=m.media_id)<>1
              OR NOT EXISTS(SELECT 1 FROM chat_message j JOIN chat_participant seat USING(club_id,conversation_id)
                   WHERE j.club_id=m.club_id AND j.media_id=m.media_id AND j.sender_id=m.owner_user_id
                     AND seat.user_id=m.owner_user_id AND j.body IS NULL)
              OR EXISTS(SELECT 1 FROM fin_promoter_commission_ledger f WHERE f.club_id=m.club_id
                   AND OCTET_LENGTH(f.invoice_or_voucher_private_key)>0)
              OR EXISTS(SELECT 1 FROM fin_player_withdraw w WHERE w.club_id=m.club_id
                   AND OCTET_LENGTH(w.manual_voucher_private_key)>0)
              OR EXISTS(SELECT 1 FROM pay_config_version p WHERE p.club_id=m.club_id
                   AND BINARY p.evidence_ref<>BINARY 'local-test')
              OR EXISTS(SELECT 1 FROM fin_action f WHERE f.club_id=m.club_id AND OCTET_LENGTH(f.evidence_ref)>0)
              OR EXISTS(SELECT 1 FROM gov_proof v WHERE v.evidence_digest=UNHEX(m.sha256))
              OR EXISTS(SELECT 1 FROM gov_decision v WHERE v.evidence_digest=UNHEX(m.sha256))
              OR EXISTS(SELECT 1 FROM promo_decision p WHERE UNHEX(m.sha256) IN
                    (p.snapshot_digest,p.proof_digest,p.evidence_digest))
              OR EXISTS(SELECT 1 FROM plat_tenant_claim_custody c WHERE UNHEX(m.sha256) IN
                    (c.custody_digest,c.order_digest))
              OR EXISTS(SELECT 1 FROM club_member_binding b WHERE b.club_id=m.club_id
                   AND m.media_id IN (b.avatar_media_id,b.background_id))
              OR EXISTS(SELECT 1 FROM club_player_profile p WHERE p.club_id=m.club_id AND m.media_id IN (p.avatar_media_id,p.voice_media_id))
              OR EXISTS(SELECT 1 FROM chat_message x WHERE x.club_id=m.club_id AND x.media_id=m.media_id
                   AND (x.sender_id<>m.owner_user_id OR m.scope<>'CHAT'))
              OR EXISTS(SELECT 1 FROM player_review r WHERE r.club_id=m.club_id AND r.customer_user_id<>m.owner_user_id
                   AND INSTR(CAST(r.photos AS CHAR),CAST(m.media_id AS CHAR))>0)
              OR EXISTS(SELECT 1 FROM demo_review r WHERE r.club_id=m.club_id AND r.customer_user_id<>m.owner_user_id
                   AND INSTR(CAST(r.photos AS CHAR),CAST(m.media_id AS CHAR))>0)
              OR EXISTS(SELECT 1 FROM demo_talent a WHERE a.club_id=m.club_id AND
                   (m.media_id IN (a.avatar_id,a.cover_id,a.voice_id) OR INSTR(CAST(a.album AS CHAR),CAST(m.media_id AS CHAR))>0))
              OR EXISTS(SELECT 1 FROM order_progress p WHERE p.club_id=m.club_id AND p.media_id=m.media_id)
              OR EXISTS(SELECT 1 FROM demo_event e WHERE e.club_id=m.club_id AND e.media_id=m.media_id)
              OR EXISTS(SELECT 1 FROM order_complaint c WHERE c.club_id=m.club_id AND c.evidence_media_id=m.media_id)
              OR EXISTS(SELECT 1 FROM demo_complaint c WHERE c.club_id=m.club_id AND c.evidence_media_id=m.media_id)
              OR EXISTS(SELECT 1 FROM player_application a WHERE a.club_id=m.club_id AND a.proof_media_id=m.media_id)
              OR EXISTS(SELECT 1 FROM merchant_promo_request a WHERE a.invoice_club_id=m.club_id AND a.invoice_media_id=m.media_id)
              OR EXISTS(SELECT 1 FROM merchant_storefront d WHERE d.club_id=m.club_id AND m.media_id IN (d.public_license_media_id,d.price_list_media_id))
              OR EXISTS(SELECT 1 FROM club_announcement a WHERE a.club_id=m.club_id AND a.cover_id=m.media_id)
              OR EXISTS(SELECT 1 FROM product p WHERE p.club_id=m.club_id AND p.cover_media_id=m.media_id)
              OR EXISTS(SELECT 1 FROM product_photo p WHERE p.club_id=m.club_id AND p.media_id=m.media_id)
              OR EXISTS(SELECT 1 FROM club_banner b WHERE b.club_id=m.club_id AND b.media_id=m.media_id)
              OR EXISTS(SELECT 1 FROM cs_boss_lock_record l WHERE l.club_id=m.club_id
                   AND OCTET_LENGTH(l.evidence_image_key)>0)
              OR EXISTS(SELECT 1 FROM club_tenant t WHERE t.club_id=m.club_id
                   AND OCTET_LENGTH(t.license_image_private_key)>0))
            LIMIT 1
            """,user)!=null || implicitReference(db,user);
    }

    // Free text and JSON are vetoes only. Signed proof digests and opaque legacy financial
    // evidence above do not rely on substring matching. Only the same tenant's rows are joined.
    private static boolean implicitReference(Db db,long user) {
        return db.find("""
            WITH material AS (
                SELECT club_id,media_id,sha256,owner_user_id FROM media_file WHERE owner_user_id=?
            ), refs AS (
                SELECT club_id, CONVERT(CONCAT_WS(' ',title,summary,body,highlight,highlights,cta,author) USING utf8mb4)
                     COLLATE utf8mb4_bin AS reftext FROM club_announcement
                UNION ALL SELECT club_id,CONCAT_WS(' ',club_name,notice_text) FROM club_tenant
                UNION ALL SELECT club_id,CONCAT_WS(' ',title,description) FROM product
                UNION ALL SELECT club_id,CONCAT_WS(' ',title) FROM club_banner
                UNION ALL SELECT club_id,CONCAT_WS(' ',product_snapshot_json,service_fields) FROM trd_order
                UNION ALL SELECT club_id,CONCAT_WS(' ',service_fields) FROM demo_order
                UNION ALL SELECT club_id,CONCAT_WS(' ',body,tags,photos) FROM player_review
                UNION ALL SELECT club_id,CONCAT_WS(' ',body,tags,photos) FROM demo_review
                UNION ALL SELECT club_id,CONCAT_WS(' ',album) FROM demo_talent
                UNION ALL SELECT club_id,CONCAT_WS(' ',target_id,previous_value,new_value,reason) FROM merchant_audit
                UNION ALL SELECT club_id,detail FROM order_progress
                UNION ALL SELECT club_id,detail FROM demo_event
                UNION ALL SELECT club_id,reason FROM order_complaint
                UNION ALL SELECT club_id,reason FROM demo_complaint
                UNION ALL SELECT club_id,reason_detail FROM trd_order_refund
                UNION ALL SELECT club_id,body FROM chat_message WHERE sender_id<>?
                UNION ALL SELECT club_id,CONCAT_WS(' ',result_json) FROM api_idempotency WHERE user_id<>?
            )
            SELECT 1 FROM material m JOIN refs r USING(club_id)
            WHERE INSTR(r.reftext,CAST(m.media_id AS CHAR))>0
               OR INSTR(LOWER(r.reftext),LOWER(m.sha256))>0
            LIMIT 1
            """,user,user,user)!=null;
    }

    static boolean protectedData(Db db,long user) {
        return db.find("""
            SELECT 1 FROM usr_account u WHERE u.user_id=? AND (
              EXISTS(SELECT 1 FROM auth_sms_pending_owner h JOIN auth_sms_delivery d USING(issue_id)
                WHERE h.user_id=u.user_id AND d.state='SUBMITTING')
              OR EXISTS(SELECT 1 FROM auth_sms_code a JOIN auth_sms_delivery d USING(issue_id)
                WHERE a.phone_hash=u.phone_hash AND d.state='SUBMITTING')
              OR EXISTS(SELECT 1 FROM usr_merchant_intake i WHERE i.user_id=u.user_id AND i.subject_cipher IS NOT NULL)
              OR EXISTS(SELECT 1 FROM usr_feedback f WHERE f.user_id=u.user_id AND f.category NOT IN ('功能建议','体验异常'))
              OR EXISTS(SELECT 1 FROM gov_operator o WHERE o.actor=u.user_id AND o.revoked_at IS NULL)
              OR EXISTS(SELECT 1 FROM order_complaint c WHERE c.customer_user_id=u.user_id)
              OR EXISTS(SELECT 1 FROM demo_complaint c WHERE c.customer_user_id=u.user_id)
              OR EXISTS(SELECT 1 FROM club_player_profile p JOIN order_player w USING(club_id,player_profile_id)
                 WHERE p.user_id=u.user_id)
              OR EXISTS(SELECT 1 FROM cs_boss_lock_record x WHERE x.boss_user_id=u.user_id AND x.evidence_image_key<>'')
              OR EXISTS(SELECT 1 FROM fin_player_withdraw f WHERE f.player_user_id=u.user_id
                 AND f.withdraw_status NOT IN ('FAILED','REJECTED','CANCELLED')))
            """,user)!=null;
    }

    static void apply(Db db,long user,long request,byte[] token) {
        require(db.isolated(true),50300);
        require(db.find("""
            SELECT 1 FROM usr_account u JOIN usr_delete_request r USING(user_id)
            JOIN plat_closure_decision d USING(request_id)
            JOIN plat_closure_grant g ON g.request_id=d.request_id AND g.operator_user_id=d.operator_user_id
              AND g.fixture_user_id=u.user_id AND g.operation='APPROVE' AND g.token_hash=?
            WHERE u.user_id=? AND r.request_id=? AND u.account_status='DELETED'
              AND d.outcome='APPROVED' AND r.state='APPROVED' AND d.decided_at=r.closed_at
            """,token,user,request)!=null,40906);
        // Recheck the same media plan before removing the source links, under the same SERIALIZABLE
        // approval. The delete below requires an exact tuple, not a blanket sweep by owner or scope.
        var media=db.list("""
            SELECT club_id,media_id,sha256,bytes_count FROM media_file WHERE owner_user_id=?
            ORDER BY club_id,media_id FOR UPDATE
            """,user);
        require(media.isEmpty() || !sharedMedia(db,user),40906);
        db.update("""
            INSERT INTO plat_erased_request(request_id,club_id,operation,key_digest,request_hash,created_at)
            SELECT ?,club_id,operation,UNHEX(SHA2(request_key,256)),request_hash,created_at
            FROM api_idempotency WHERE user_id=?
            """,request,user);
        db.update("DELETE FROM api_idempotency WHERE user_id=?",user);
        // V029 authenticates terminal-only key minimisation against this exact approved tombstone.
        // Do not change service, mandate or proof receipts; a malformed legacy key is a hold.
        MerchantIntake.eraseTerminalKeys(db,user);
        require(db.find("""
            SELECT 1 FROM usr_merchant_intake WHERE user_id=? AND (
              pending_user_id IS NOT NULL OR subject_cipher IS NOT NULL
              OR OCTET_LENGTH(request_key)<>33 OR LEFT(request_key,1)<>0x00
              OR (withdraw_key IS NOT NULL AND (OCTET_LENGTH(withdraw_key)<>33 OR LEFT(withdraw_key,1)<>0x00)))
            LIMIT 1
            """,user)==null,40906);
        db.update("DELETE FROM usr_feedback WHERE user_id=? AND category IN ('功能建议','体验异常')",user);
        db.update("DELETE FROM cart_item WHERE user_id=?",user);
        db.update("DELETE FROM player_favorite WHERE user_id=?",user);
        db.update("DELETE FROM demo_favorite WHERE user_id=?",user);
        db.update("DELETE FROM product_favorite WHERE user_id=?",user);
        db.update("DELETE FROM usr_push_preference WHERE user_id=?",user);
        db.update("""
            DELETE q FROM push_delivery q JOIN push_device p USING(club_id,device_id)
            WHERE p.user_id=? AND p.revoked_at IS NOT NULL AND q.state<>'SENDING'
            """,user);
        db.update("DELETE FROM push_device WHERE user_id=? AND revoked_at IS NOT NULL",user);
        for(var row:db.list("""
            SELECT h.issue_id FROM auth_sms_pending_owner h WHERE h.user_id=?
            UNION SELECT c.issue_id FROM auth_sms_code c JOIN usr_account u USING(phone_hash)
              WHERE u.user_id=? AND c.issue_id IS NOT NULL
            """,user,user))
            db.update("""
                UPDATE auth_sms_delivery SET phone_cipher=NULL,next_check_at=NULL,state='EXPIRED'
                WHERE issue_id=? AND state IN ('ACCEPTED','UNKNOWN')
                """,row.get("issue_id"));
        db.update("DELETE c FROM auth_sms_code c JOIN usr_account u USING(phone_hash) WHERE u.user_id=?",user);
        db.update("""
            UPDATE club_member_binding SET source_invite_code='',pretty_id=0 WHERE user_id=?
            """,user);
        db.update("""
            UPDATE club_staff SET staff_name='已注销',auto_duty_schedule_json=NULL,cs_queue_types_json=NULL
            WHERE user_id=? AND staff_status IN ('SUSPENDED','INACTIVE')
            """,user);
        db.update("""
            UPDATE club_player_profile SET stage_nickname='已注销',gender=0,display_age=18,
              voice_media_id=NULL,voice_duration_sec=0,cert_tags_json=NULL,specialty_badge='',honor_slogan='',
              title_badge='',work_duty_status='OFF_DUTY',auto_duty_schedule_json=NULL,next_duty_at=NULL
            WHERE user_id=? AND audit_status IN ('TERMINATED','REJECTED')
            """,user);
        db.update("DELETE FROM player_payee WHERE user_id=?",user);
        db.update("""
            UPDATE fin_player_withdraw SET payee_real_name_cipher='',payee_account_cipher='',manual_payee_hint=''
            WHERE player_user_id=? AND withdraw_status IN ('FAILED','REJECTED','CANCELLED')
            """,user);
        db.update("UPDATE trd_order SET service_fields=NULL,updated_at=updated_at WHERE customer_user_id=? AND service_fields IS NOT NULL",user);
        db.update("UPDATE demo_order SET service_fields=NULL WHERE buyer=? AND service_fields IS NOT NULL",user);
        db.update("UPDATE demo_event SET detail='' WHERE actor=? AND detail<>''",user);
        db.update("UPDATE demo_refund f JOIN demo_order o USING(club_id,order_id) SET f.reason='' WHERE o.buyer=?",user);
        db.update("UPDATE player_replacement SET reason='' WHERE requester_user_id=? AND status<>'PENDING'",user);
        db.update("UPDATE player_review SET body='',tags=NULL,photos=NULL,anonymous=1,published_at=NULL WHERE customer_user_id=?",user);
        db.update("UPDATE demo_review SET body='',tags=NULL,photos=NULL,anonymous=1,published_at=NULL WHERE customer_user_id=?",user);
        int messages=db.update("""
            UPDATE chat_message SET body='[消息已清除]',media_id=NULL,order_id=NULL,product_id=NULL,
              client_message_id=SHA2(CONCAT_WS(':',club_id,conversation_id,message_id),256)
            WHERE sender_id=?
            """,user);
        db.update("""
            UPDATE chat_conversation c JOIN direct_chat d USING(club_id,conversation_id)
            JOIN chat_participant p USING(club_id,conversation_id)
            SET c.closed_at=COALESCE(c.closed_at,UTC_TIMESTAMP(3)),d.archived_id=d.conversation_id,
                p.left_at=COALESCE(p.left_at,UTC_TIMESTAMP(3))
            WHERE p.user_id=? AND p.left_at IS NULL AND (c.customer_id IS NULL OR c.customer_id=p.user_id)
            """,user);
        db.update("UPDATE chat_participant SET left_at=UTC_TIMESTAMP(3) WHERE user_id=? AND left_at IS NULL",user);
        // Transactional BLOBs only. An unexpected FK prevents the entire closure; never disable checks.
        for(var file:media) require(db.update("""
            DELETE FROM media_file WHERE club_id=? AND media_id=? AND owner_user_id=? AND scope='CHAT'
              AND public_path IS NULL AND withdrawal_id IS NULL AND BINARY sha256=BINARY ?
              AND bytes_count=? AND sha256=SHA2(content,256) AND bytes_count=OCTET_LENGTH(content)
            """,file.get("club_id"),file.get("media_id"),user,file.get("sha256"),file.get("bytes_count"))==1,40906);
        db.update("""
            INSERT INTO plat_erasure_result(request_id,grant_hash,paid_orders,scrubbed_messages,detached_objects)
            SELECT ?,?,COUNT(*),?,? FROM trd_order WHERE customer_user_id=? AND paid_at IS NOT NULL
            """,request,token,messages,media.size(),user);
    }
}
