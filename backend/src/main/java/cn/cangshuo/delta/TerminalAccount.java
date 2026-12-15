package cn.cangshuo.delta;

import static cn.cangshuo.delta.Api.require;
import static cn.cangshuo.delta.FixtureErasure.sharedMedia;

/** Requires a terminal decision. No endpoint, scheduled sweep or separate transaction. */
final class TerminalAccount {
    private TerminalAccount() {}
    record Outcome(int messages,int media) {}

    static void close(Db db,long user,long request) {
        require(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
            && db.find("""
                SELECT 1 FROM usr_delete_request r JOIN plat_closure_decision d USING(request_id)
                WHERE r.request_id=? AND r.user_id=? AND r.state='APPROVED' AND r.closed_at=d.decided_at
                AND d.outcome='APPROVED' FOR SHARE
                """,request,user)!=null,40906);
        // Keep the keyed phone index so SMS cannot recreate a fresh identity and evade age/risk restrictions.
        // V001 pairs NULL phone_hash with NULL phone_cipher. No reversible phone material survives here.
        require(db.update("""
            UPDATE usr_account SET account_status='DELETED',password_hash='',phone_cipher=IF(phone_hash IS NULL,NULL,''),
              verified_wechat_cipher='',real_name_cipher='',last_active_club_id=0
            WHERE user_id=? AND account_status='ACTIVE'
            """,user)==1,40907);
        db.update("""
            UPDATE usr_login_session SET revoked_at=COALESCE(revoked_at,UTC_TIMESTAMP(3)),device_label='',app_version=''
            WHERE user_id=?
            """,user);
        db.update("""
            UPDATE auth_sms_code c JOIN usr_account u USING(phone_hash)
            SET c.attempts_left=0,c.expires_at=UTC_TIMESTAMP(3) WHERE u.user_id=?
            """,user);
        db.update("""
            UPDATE club_member_binding SET club_nickname='已注销',avatar_media_id=NULL,background_id=NULL,
              gender=NULL,birthday=NULL,city=NULL,signature=NULL,show_games=0,mute_notifications=1,
              switch_wealth_stealth=1,switch_upgrade_broadcast=0,switch_colored_nickname=0,is_pinned=0,
              left_at=IF(member_status='JOINED',UTC_TIMESTAMP(3),left_at),
              member_status=IF(member_status='JOINED','LEFT',member_status)
            WHERE user_id=?
            """,user);
        db.update("DELETE FROM game_card WHERE user_id=?",user);
    }

    static Outcome scrub(Db db,long user,long request) {
        require(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive(),40906);
        var terminal=db.one("""
            SELECT d.web_actor FROM usr_account u JOIN usr_delete_request r USING(user_id)
            JOIN plat_closure_decision d USING(request_id)
            WHERE u.user_id=? AND r.request_id=? AND u.account_status='DELETED' AND d.outcome='APPROVED'
              AND r.state='APPROVED' AND d.decided_at=r.closed_at FOR SHARE
            """,user,request);
        require(terminal.get("web_actor")!=null || db.isolated(true),40906);
        // Recheck the same media plan before removing the source links, under the same SERIALIZABLE
        // approval. The delete below requires an exact tuple, not a blanket sweep by owner or scope.
        var media=db.list("""
            SELECT club_id,media_id,sha256,bytes_count FROM media_file WHERE owner_user_id=?
            ORDER BY club_id,media_id FOR UPDATE
            """,user);
        require(media.isEmpty() || terminal.get("web_actor")==null && !sharedMedia(db,user),40906);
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
        return new Outcome(messages,media.size());
    }
}
