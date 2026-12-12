-- 交易接口尚未开放。即使由其他写入方调用，也不能把未成年人、未决退款或跨店履约写穿。
DELIMITER $$

CREATE TRIGGER IF NOT EXISTS order_age_guard BEFORE INSERT ON trd_order FOR EACH ROW
BEGIN
    DECLARE age_state VARCHAR(20);
    SELECT age_status INTO age_state FROM usr_account WHERE user_id=NEW.customer_user_id FOR SHARE;
    IF age_state='MINOR' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40319 MINOR_CONSUMPTION_FORBIDDEN';
    END IF;
END$$

CREATE TRIGGER IF NOT EXISTS payment_attempt_guard BEFORE INSERT ON payment_attempt FOR EACH ROW
BEGIN
    DECLARE age_state VARCHAR(20);
    DECLARE order_state VARCHAR(24);
    SELECT u.age_status,o.order_status INTO age_state,order_state
        FROM trd_order o JOIN usr_account u ON u.user_id=o.customer_user_id
        WHERE o.club_id=NEW.club_id AND o.order_id=NEW.order_id FOR UPDATE;
    IF age_state='MINOR' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40319 MINOR_CONSUMPTION_FORBIDDEN';
    END IF;
    IF order_state IS NULL OR order_state<>'WAIT_PAY' OR NEW.state<>'PENDING_CONFIRM' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='ORDER_NOT_PAYABLE';
    END IF;
END$$

CREATE TRIGGER IF NOT EXISTS refund_start BEFORE INSERT ON trd_order_refund FOR EACH ROW
BEGIN
    IF NEW.refund_status<>'WAIT_CS_REVIEW' OR NEW.cs_reviewer_staff_id IS NOT NULL
        OR NEW.manager_approver_staff_id IS NOT NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='REFUND_MUST_START_AT_CS';
    END IF;
END$$

-- 与审核同一事务：终审先占额，渠道确认后转成功或释放；未知状态保持在途。
CREATE TRIGGER IF NOT EXISTS refund_transition BEFORE UPDATE ON trd_order_refund FOR EACH ROW
BEGIN
    IF NEW.club_id<>OLD.club_id OR NEW.order_id<>OLD.order_id OR NEW.refund_id<>OLD.refund_id
        OR NEW.refund_no<>OLD.refund_no OR NEW.refund_amount_cents<>OLD.refund_amount_cents
        OR (OLD.cs_reviewer_staff_id IS NOT NULL AND NOT (OLD.cs_reviewer_staff_id <=> NEW.cs_reviewer_staff_id))
        OR (OLD.manager_approver_staff_id IS NOT NULL AND NOT (OLD.manager_approver_staff_id <=> NEW.manager_approver_staff_id)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_REFUND';
    END IF;
    IF OLD.refund_status='WAIT_CS_REVIEW' AND NEW.refund_status IN ('WAIT_MANAGER_APPROVE','REJECTED')
        AND NEW.cs_reviewer_staff_id IS NOT NULL AND NEW.manager_approver_staff_id IS NULL THEN
        SET NEW.cs_reviewed_at=UTC_TIMESTAMP(3);
    ELSEIF OLD.refund_status='WAIT_MANAGER_APPROVE' AND NEW.refund_status IN ('PROCESSING_ONLINE','REJECTED')
        AND NEW.manager_approver_staff_id IS NOT NULL AND NEW.manager_approver_staff_id<>OLD.cs_reviewer_staff_id THEN
        SET NEW.manager_approved_at=UTC_TIMESTAMP(3);
        IF NEW.refund_status='PROCESSING_ONLINE' THEN
            UPDATE trd_order SET refund_pending_cents=refund_pending_cents+OLD.refund_amount_cents
                WHERE club_id=OLD.club_id AND order_id=OLD.order_id AND paid_at IS NOT NULL
                AND refund_pending_cents+refunded_online_cents+OLD.refund_amount_cents<=pay_amount_cents;
            IF ROW_COUNT()<>1 THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40905 REFUND_QUOTA_EXCEEDED';
            END IF;
        END IF;
    ELSEIF OLD.refund_status='PROCESSING_ONLINE' AND NEW.refund_status IN ('SUCCEEDED','FAILED') THEN
        UPDATE trd_order SET refund_pending_cents=refund_pending_cents-OLD.refund_amount_cents,
            refunded_online_cents=refunded_online_cents+IF(NEW.refund_status='SUCCEEDED',OLD.refund_amount_cents,0)
            WHERE club_id=OLD.club_id AND order_id=OLD.order_id AND refund_pending_cents>=OLD.refund_amount_cents;
        IF ROW_COUNT()<>1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40905 REFUND_QUOTA_EXCEEDED';
        END IF;
    ELSE
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40905 INVALID_REFUND_TRANSITION';
    END IF;
END$$

CREATE TRIGGER IF NOT EXISTS refund_no_delete BEFORE DELETE ON trd_order_refund FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_REFUND'$$

-- 直接接单和从组队邀请转履约均竞争同一全局用户行。
CREATE TRIGGER IF NOT EXISTS serving_insert AFTER INSERT ON order_player FOR EACH ROW
BEGIN
    IF NEW.state='SERVING' THEN
        UPDATE usr_player_global_busy_state g JOIN club_player_profile p USING(user_id)
            SET g.serving_club_id=NEW.club_id,g.active_serving_count=g.active_serving_count+1
            WHERE p.club_id=NEW.club_id AND p.player_profile_id=NEW.player_profile_id
            AND (g.active_serving_count=0 OR g.serving_club_id=NEW.club_id);
        IF ROW_COUNT()<>1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40901 PLAYER_GLOBAL_BUSY';
        END IF;
    END IF;
END$$

CREATE TRIGGER IF NOT EXISTS serving_update AFTER UPDATE ON order_player FOR EACH ROW
BEGIN
    IF NEW.club_id<>OLD.club_id OR NEW.order_id<>OLD.order_id OR NEW.player_profile_id<>OLD.player_profile_id THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_ASSIGNMENT';
    END IF;
    IF OLD.state<>'SERVING' AND NEW.state='SERVING' THEN
        UPDATE usr_player_global_busy_state g JOIN club_player_profile p USING(user_id)
            SET g.serving_club_id=NEW.club_id,g.active_serving_count=g.active_serving_count+1
            WHERE p.club_id=NEW.club_id AND p.player_profile_id=NEW.player_profile_id
            AND (g.active_serving_count=0 OR g.serving_club_id=NEW.club_id);
        IF ROW_COUNT()<>1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40901 PLAYER_GLOBAL_BUSY';
        END IF;
    ELSEIF OLD.state='SERVING' AND NEW.state<>'SERVING' THEN
        UPDATE usr_player_global_busy_state g JOIN club_player_profile p USING(user_id)
            SET g.serving_club_id=IF(g.active_serving_count=1,0,NEW.club_id),
                g.active_serving_count=g.active_serving_count-1
            WHERE p.club_id=NEW.club_id AND p.player_profile_id=NEW.player_profile_id
            AND g.serving_club_id=NEW.club_id AND g.active_serving_count>0;
        IF ROW_COUNT()<>1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='NO_BUSY_LOCK';
        END IF;
    END IF;
END$$

CREATE TRIGGER IF NOT EXISTS serving_no_delete BEFORE DELETE ON order_player FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='USE_ASSIGNMENT_STATE'$$

-- 到期回收由锁客事务先把旧行置 EXPIRED；唯一索引在并发下作最终互斥。
CREATE TRIGGER IF NOT EXISTS cs_lock_guard BEFORE INSERT ON cs_boss_lock_record FOR EACH ROW
BEGIN
    DECLARE cooldown_minutes INT UNSIGNED;
    DECLARE member_id BIGINT UNSIGNED;
    SELECT b.binding_id,t.cs_lock_cooldown_minutes INTO member_id,cooldown_minutes
        FROM club_member_binding b JOIN club_tenant t USING(club_id)
        JOIN usr_account u USING(user_id)
        WHERE b.club_id=NEW.club_id AND b.user_id=NEW.boss_user_id
        AND b.member_status='JOINED' AND u.boss_short_id=NEW.boss_short_id FOR UPDATE;
    IF member_id IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40301 CLUB_NOT_JOINED';
    END IF;
    IF EXISTS(SELECT 1 FROM cs_boss_lock_record WHERE club_id=NEW.club_id
        AND boss_user_id=NEW.boss_user_id AND lock_status='ACTIVE' AND expire_at>NEW.locked_at) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40902 BOSS_LOCKED_BY_OTHER_CS';
    END IF;
    IF EXISTS(SELECT 1 FROM cs_boss_lock_record WHERE club_id=NEW.club_id
        AND boss_user_id=NEW.boss_user_id AND cs_staff_id=NEW.cs_staff_id AND matched_order_count=0
        AND lock_status IN ('ACTIVE','EXPIRED') AND expire_at<=NEW.locked_at
        AND COALESCE(cooldown_until,expire_at+INTERVAL cooldown_minutes MINUTE)>NEW.locked_at) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40903 CS_LOCK_COOLDOWN';
    END IF;
END$$

DELIMITER ;
