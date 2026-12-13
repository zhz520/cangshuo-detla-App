-- Detached transport evidence only. These tables do not post a payment, reserve
-- a second payment attempt, release funds, schedule a transfer or open a gate.
CREATE TABLE wx_app_attempt (
    club_id BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    buyer_id BIGINT UNSIGNED NOT NULL,
    channel VARCHAR(24) NOT NULL DEFAULT 'WECHAT_ISV_PS',
    config_version BIGINT UNSIGNED NOT NULL,
    verified TINYINT NOT NULL DEFAULT 1,
    app_id VARCHAR(32) NOT NULL,
    sp_mchid VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sub_mchid VARCHAR(96) NOT NULL,
    attempt_no VARCHAR(64) NOT NULL,
    amount_cents BIGINT UNSIGNED NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'CNY',
    expires_at_s BIGINT UNSIGNED NOT NULL,
    binding BINARY(32) NOT NULL,
    PRIMARY KEY (club_id,action_id),
    UNIQUE (club_id,action_id,sp_mchid),
    UNIQUE (sp_mchid,attempt_no),
    CHECK (channel='WECHAT_ISV_PS' AND verified=1 AND currency='CNY'),
    CHECK (amount_cents BETWEEN 1 AND 2147483647 AND expires_at_s>0),
    FOREIGN KEY (club_id,order_id) REFERENCES order_contract(club_id,order_id),
    FOREIGN KEY (club_id,action_id) REFERENCES payment_attempt(club_id,action_id),
    FOREIGN KEY (club_id,attempt_no) REFERENCES payment_attempt(club_id,attempt_no),
    FOREIGN KEY (club_id,order_id,action_id,channel,amount_cents)
        REFERENCES fin_action(club_id,order_id,action_id,channel,amount_cents),
    FOREIGN KEY (club_id,channel,config_version,sub_mchid,verified)
        REFERENCES pay_config_version(club_id,channel,config_version,receiver_ref,is_verified)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE wx_app_dispatch (
    club_id BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    state ENUM('READY','SENDING','WAIT_QUERY','QUERYING','PAID_EVIDENCE','CLOSED_EVIDENCE','REVIEW') NOT NULL,
    revision BIGINT UNSIGNED NOT NULL DEFAULT 0,
    next_check_at DATETIME(3) NULL,
    transaction_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
    observed_paid_at DATETIME(3) NULL,
    conflict_digest BINARY(32) NULL,
    PRIMARY KEY (club_id,action_id),
    UNIQUE (transaction_id),
    KEY ix_wx_query (club_id,state,next_check_at),
    CHECK ((state IN ('SENDING','WAIT_QUERY','QUERYING'))=(next_check_at IS NOT NULL)),
    CHECK ((transaction_id IS NULL)=(observed_paid_at IS NULL)),
    CHECK (state<>'PAID_EVIDENCE' OR transaction_id IS NOT NULL),
    CHECK (transaction_id IS NULL OR state IN ('PAID_EVIDENCE','REVIEW')),
    FOREIGN KEY (club_id,action_id) REFERENCES wx_app_attempt(club_id,action_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Global digest, deliberately not scoped by tenant, app or merchant. A signed
-- response contains no order number, so even a stale response consumes its ID.
CREATE TABLE wx_app_prepay_owner (
    prepay_digest BINARY(32) PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    reserved_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (club_id,action_id),
    FOREIGN KEY (club_id,action_id) REFERENCES wx_app_dispatch(club_id,action_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- No ciphertext, payer openid, API keys, launch token or raw webhook in the journal.
CREATE TABLE wx_app_receipt (
    club_id BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    sp_mchid VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt_key VARCHAR(72) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload_digest BINARY(32) NOT NULL,
    outcome ENUM('PAID','CLOSED_UNPAID','PENDING','MANUAL_REVIEW') NOT NULL,
    transaction_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
    paid_at DATETIME(3) NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (sp_mchid,receipt_key),
    CHECK ((outcome='PAID')=(transaction_id IS NOT NULL) AND (outcome='PAID')=(paid_at IS NOT NULL)),
    FOREIGN KEY (club_id,action_id,sp_mchid) REFERENCES wx_app_attempt(club_id,action_id,sp_mchid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER wx_prepay_owner_immutable BEFORE UPDATE ON wx_app_prepay_owner FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_PREPAY_OWNER';
CREATE TRIGGER wx_prepay_owner_no_delete BEFORE DELETE ON wx_app_prepay_owner FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_PREPAY_OWNER';
CREATE TRIGGER wx_attempt_immutable BEFORE UPDATE ON wx_app_attempt FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_ATTEMPT';
CREATE TRIGGER wx_attempt_no_delete BEFORE DELETE ON wx_app_attempt FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_ATTEMPT';
CREATE TRIGGER wx_receipt_immutable BEFORE UPDATE ON wx_app_receipt FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_RECEIPT';
CREATE TRIGGER wx_receipt_no_delete BEFORE DELETE ON wx_app_receipt FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_RECEIPT';
CREATE TRIGGER wx_dispatch_no_delete BEFORE DELETE ON wx_app_dispatch FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_DISPATCH';

DELIMITER $$
CREATE TRIGGER wx_dispatch_start BEFORE INSERT ON wx_app_dispatch FOR EACH ROW
BEGIN
    IF NEW.state<>'READY' OR NEW.revision<>0 OR NEW.conflict_digest IS NOT NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='INVALID_WX_DISPATCH_INITIAL_STATE';
    END IF;
END$$
CREATE TRIGGER wx_dispatch_transition BEFORE UPDATE ON wx_app_dispatch FOR EACH ROW
BEGIN
    IF OLD.club_id<>NEW.club_id OR OLD.action_id<>NEW.action_id OR NEW.revision<>OLD.revision+1
        OR (OLD.transaction_id IS NOT NULL AND
            (NOT (NEW.transaction_id<=>OLD.transaction_id) OR NOT (NEW.observed_paid_at<=>OLD.observed_paid_at)))
        OR (OLD.conflict_digest IS NOT NULL AND NOT (NEW.conflict_digest<=>OLD.conflict_digest))
        OR NOT (NEW.state='REVIEW'
             OR (OLD.state='READY' AND NEW.state='SENDING')
             OR (OLD.state IN ('SENDING','WAIT_QUERY','QUERYING') AND
                 NEW.state IN ('WAIT_QUERY','QUERYING','PAID_EVIDENCE','CLOSED_EVIDENCE'))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='INVALID_WX_DISPATCH_TRANSITION';
    END IF;
END$$
DELIMITER ;
