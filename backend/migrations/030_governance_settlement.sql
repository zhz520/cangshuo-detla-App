-- Owner-requested run-off stops new commerce, not historical refunds, withdrawals or recovery.
CREATE TABLE gov_close_request (
    club_id BIGINT UNSIGNED PRIMARY KEY,
    owner_user_id BIGINT UNSIGNED NOT NULL,
    key_digest BINARY(32) NOT NULL,
    requested_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(club_id,owner_user_id) REFERENCES club_staff(club_id,user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER gov_close_request_lock BEFORE UPDATE ON gov_close_request FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable closure request';
CREATE TRIGGER gov_close_request_keep BEFORE DELETE ON gov_close_request FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable closure request';

-- The 09:30 clock may precede delivery. Missing evidence is a signal, never an inferred amount.
CREATE TABLE gov_finance_alert (
    club_id BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    check_no TINYINT UNSIGNED NOT NULL,
    alert_digest BINARY(32) NOT NULL,
    result ENUM('FAIL','NOT_VERIFIABLE') NOT NULL,
    reason VARCHAR(80) NOT NULL,
    anomalies BIGINT UNSIGNED NOT NULL,
    observed_at DATETIME(3) NOT NULL,
    PRIMARY KEY(club_id,business_day,check_no,alert_digest),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    CHECK(check_no BETWEEN 1 AND 9)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER gov_alert_lock BEFORE UPDATE ON gov_finance_alert FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable audit observation';
CREATE TRIGGER gov_alert_keep BEFORE DELETE ON gov_finance_alert FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable audit observation';

-- Only observed, independently attributable differences have two amounts. A case is
-- open until gov_adjustment links BOTH journals to a reviewed RESOLVE decision.
CREATE TABLE gov_finance_case (
    club_id BIGINT UNSIGNED NOT NULL,
    original_id BIGINT UNSIGNED NOT NULL,
    config_version BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    check_no TINYINT UNSIGNED NOT NULL DEFAULT 1,
    alert_digest BINARY(32) NOT NULL,
    account_digest BINARY(32) NOT NULL,
    evidence_digest BINARY(32) NOT NULL,
    finding ENUM('WRONG_CONTROL_AMOUNT','CHANNEL_CONFLICT') NOT NULL,
    posted_cents BIGINT NOT NULL,
    business_cents BIGINT NOT NULL,
    bill_cents BIGINT NOT NULL,
    PRIMARY KEY(club_id,original_id),
    UNIQUE(club_id,business_day,account_digest,evidence_digest),
    FOREIGN KEY(club_id,business_day,check_no,alert_digest)
        REFERENCES gov_finance_alert(club_id,business_day,check_no,alert_digest),
    FOREIGN KEY(club_id,original_id) REFERENCES fin_action(club_id,action_id),
    FOREIGN KEY(club_id,config_version,business_day) REFERENCES wx_day_bill(club_id,config_version,business_day),
    CHECK(check_no=1 AND posted_cents>0 AND business_cents>0 AND bill_cents>0 AND (
        (finding='WRONG_CONTROL_AMOUNT' AND posted_cents<>business_cents AND business_cents=bill_cents)
        OR (finding='CHANNEL_CONFLICT' AND business_cents<>bill_cents)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER gov_case_lock BEFORE UPDATE ON gov_finance_case FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable difference';
CREATE TRIGGER gov_case_keep BEFORE DELETE ON gov_finance_case FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable difference';

CREATE TABLE gov_adjustment (
    club_id BIGINT UNSIGNED NOT NULL,
    original_id BIGINT UNSIGNED NOT NULL,
    decision_id BIGINT UNSIGNED NOT NULL UNIQUE,
    red_id BIGINT UNSIGNED NOT NULL UNIQUE,
    blue_id BIGINT UNSIGNED NOT NULL UNIQUE,
    original_day DATE NOT NULL,
    correction_day DATE NOT NULL,
    PRIMARY KEY(club_id,original_id),
    FOREIGN KEY(club_id,original_id) REFERENCES fin_action(club_id,action_id),
    FOREIGN KEY(club_id,original_id) REFERENCES gov_finance_case(club_id,original_id),
    FOREIGN KEY(club_id,decision_id) REFERENCES gov_decision(club_id,decision_id),
    FOREIGN KEY(club_id,red_id) REFERENCES fin_action(club_id,action_id),
    FOREIGN KEY(club_id,blue_id) REFERENCES fin_action(club_id,action_id),
    CHECK(original_day<=correction_day AND red_id<>blue_id AND red_id<>original_id AND blue_id<>original_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER gov_adjustment_lock BEFORE UPDATE ON gov_adjustment FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable correction';
CREATE TRIGGER gov_adjustment_keep BEFORE DELETE ON gov_adjustment FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable correction';

DELIMITER $$
CREATE TRIGGER gov_request_guard BEFORE INSERT ON gov_close_request FOR EACH ROW
BEGIN
    IF NOT EXISTS(SELECT 1 FROM club_tenant t JOIN club_staff s USING(club_id)
        WHERE t.club_id=NEW.club_id AND t.owner_user_id=NEW.owner_user_id AND t.club_status='ACTIVE'
          AND t.is_official_demo=0 AND s.user_id=t.owner_user_id AND s.staff_status='ACTIVE' FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 active owner only';
    END IF;
END$$

CREATE TRIGGER gov_terminal_guard BEFORE UPDATE ON club_tenant FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM gov_close_request r WHERE r.club_id=OLD.club_id) AND (
        OLD.club_status='CLOSED' OR (NEW.club_status='CLOSED' AND (
        NEW.wechat_pay_enabled<>0 OR NOT EXISTS(SELECT 1 FROM gov_decision d
            WHERE d.operation='CLOSE' AND d.target_id=OLD.club_id AND d.club_id=OLD.club_id)))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 settlement required';
    END IF;
END$$

-- No reactivation of historical assignments, even through a queued write.
CREATE TRIGGER gov_closed_club_staff_insert BEFORE INSERT ON club_staff FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER gov_closed_club_staff_update BEFORE UPDATE ON club_staff FOR EACH ROW
BEGIN
    IF (NEW.staff_status<>'INACTIVE' OR NEW.work_duty_status<>'OFF_DUTY' OR NEW.club_id<>OLD.club_id OR NEW.user_id<>OLD.user_id) AND
        EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id IN (NEW.club_id,OLD.club_id) FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER gov_closed_club_staff_role_rel_insert BEFORE INSERT ON club_staff_role_rel FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER gov_closed_club_staff_role_rel_update BEFORE UPDATE ON club_staff_role_rel FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id IN (NEW.club_id,OLD.club_id) FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER gov_closed_club_staff_role_rel_delete BEFORE DELETE ON club_staff_role_rel FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id =OLD.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER gov_closed_club_customer_prepaid_wallet_insert BEFORE INSERT ON club_customer_prepaid_wallet FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER gov_closed_club_customer_prepaid_wallet_update BEFORE UPDATE ON club_customer_prepaid_wallet FOR EACH ROW
BEGIN
    IF (NEW.balance_cents<>OLD.balance_cents OR NEW.total_recharged_cents<>OLD.total_recharged_cents OR NEW.total_consumed_cents<>OLD.total_consumed_cents OR OLD.club_id<>NEW.club_id) AND
        EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id IN (NEW.club_id,OLD.club_id) FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER gov_closed_merchant_shift_insert BEFORE INSERT ON merchant_shift FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER gov_closed_cs_boss_lock_record_insert BEFORE INSERT ON cs_boss_lock_record FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER gov_closed_chat_conversation_insert BEFORE INSERT ON chat_conversation FOR EACH ROW
BEGIN
    IF NEW.staff_user_id IS NOT NULL AND
        EXISTS(SELECT 1 FROM gov_decision WHERE operation='CLOSE'
        AND target_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$

CREATE TRIGGER gov_adjust_guard BEFORE INSERT ON gov_adjustment FOR EACH ROW
BEGIN
    IF NOT EXISTS (SELECT 1 FROM gov_decision d JOIN fin_action o ON o.club_id=d.club_id AND o.action_id=d.target_id
        JOIN gov_finance_case c ON c.club_id=d.club_id AND c.original_id=d.target_id
          AND c.evidence_digest=d.evidence_digest AND c.business_day=NEW.original_day
        JOIN fin_action r ON r.club_id=o.club_id AND r.adjusts_action_id=o.action_id
        JOIN fin_action b ON b.club_id=o.club_id AND b.adjusts_action_id=o.action_id
        WHERE d.operation='RESOLVE' AND d.decision_id=NEW.decision_id AND d.club_id=NEW.club_id
          AND o.action_id=NEW.original_id AND o.state='SUCCESS' AND o.channel='WECHAT_ISV_PS'
          AND r.action_id=NEW.red_id AND b.action_id=NEW.blue_id AND r.kind='ADJUST_RED' AND b.kind='ADJUST_BLUE'
          AND r.state='SUCCESS' AND b.state='SUCCESS' AND r.request_digest=d.evidence_digest AND b.request_digest=d.evidence_digest
          AND c.finding='WRONG_CONTROL_AMOUNT' AND r.amount_cents=c.posted_cents AND b.amount_cents=c.bill_cents AND b.amount_cents=o.amount_cents AND r.parent_no=o.biz_no AND b.parent_no=o.biz_no) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 reviewed correction required';
    END IF;
END$$

CREATE TRIGGER gov_adj_action_guard BEFORE INSERT ON fin_action FOR EACH ROW
BEGIN
    IF NEW.adjusts_action_id IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM gov_decision d WHERE d.operation='RESOLVE' AND d.club_id=NEW.club_id
          AND d.target_id=NEW.adjusts_action_id AND d.evidence_digest=NEW.request_digest
          AND NEW.state='SUCCESS' AND BINARY NEW.biz_no=BINARY CONCAT(NEW.kind,':',d.target_id)
          AND BINARY NEW.evidence_ref=BINARY CONCAT('gov:',d.decision_id)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 resolution required';
    END IF;
END$$
CREATE TRIGGER gov_adjust_posting_guard BEFORE INSERT ON fin_posting FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM gov_adjustment a WHERE a.club_id=NEW.club_id
        AND NEW.action_id IN (a.original_id,a.red_id,a.blue_id)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 correction already recorded';
    END IF;
END$$
CREATE TRIGGER gov_adj_action_lock BEFORE UPDATE ON fin_action FOR EACH ROW
BEGIN
    IF OLD.adjusts_action_id IS NOT NULL OR NEW.adjusts_action_id IS NOT NULL
        OR EXISTS (SELECT 1 FROM gov_adjustment x WHERE x.club_id=OLD.club_id AND x.original_id=OLD.action_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable reviewed instruction';
    END IF;
END$$

CREATE TRIGGER gov_freeze_trd_order BEFORE INSERT ON trd_order FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM gov_close_request WHERE club_id=NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 store winding down';
    END IF;
END$$
CREATE TRIGGER gov_freeze_payment_attempt BEFORE INSERT ON payment_attempt FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM gov_close_request WHERE club_id=NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 store winding down';
    END IF;
END$$
CREATE TRIGGER gov_freeze_player_deposit BEFORE INSERT ON player_deposit FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM gov_close_request WHERE club_id=NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 store winding down';
    END IF;
END$$
CREATE TRIGGER gov_freeze_trd_order_refund BEFORE INSERT ON trd_order_refund FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM gov_close_request WHERE club_id=NEW.club_id FOR SHARE)
        AND EXISTS (SELECT 1 FROM club_tenant WHERE club_id=NEW.club_id AND club_status='CLOSED' FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 store winding down';
    END IF;
END$$
CREATE TRIGGER gov_freeze_merchant_promo_request BEFORE INSERT ON merchant_promo_request FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM gov_close_request WHERE club_id=NEW.club_id FOR SHARE)
        AND EXISTS (SELECT 1 FROM club_tenant WHERE club_id=NEW.club_id AND club_status='CLOSED' FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 store winding down';
    END IF;
END$$
CREATE TRIGGER gov_freeze_fin_player_withdraw BEFORE INSERT ON fin_player_withdraw FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM gov_close_request WHERE club_id=NEW.club_id FOR SHARE)
        AND EXISTS (SELECT 1 FROM club_tenant WHERE club_id=NEW.club_id AND club_status='CLOSED' FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 store winding down';
    END IF;
END$$
CREATE TRIGGER gov_freeze_order_complaint BEFORE INSERT ON order_complaint FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM gov_close_request WHERE club_id=NEW.club_id FOR SHARE)
        AND EXISTS (SELECT 1 FROM club_tenant WHERE club_id=NEW.club_id AND club_status='CLOSED' FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 store winding down';
    END IF;
END$$
CREATE TRIGGER gov_freeze_fin_action BEFORE INSERT ON fin_action FOR EACH ROW
BEGIN
    IF NEW.kind IN ('PAY','DEPOSIT_PAY') AND EXISTS (SELECT 1 FROM gov_close_request WHERE club_id=NEW.club_id FOR SHARE)
        OR EXISTS (SELECT 1 FROM club_tenant WHERE club_id=NEW.club_id AND club_status='CLOSED' FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 store winding down';
    END IF;
END$$
DELIMITER ;
