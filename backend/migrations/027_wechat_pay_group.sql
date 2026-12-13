-- Each child retains a real partner order number and transaction ID. One
-- signed envelope and a pair of independent queries cover the whole set.
CREATE TABLE wx_pay_group (
    club_id BIGINT UNSIGNED NOT NULL,
    group_no VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    batch_id BIGINT UNSIGNED,
    buyer_id BIGINT UNSIGNED NOT NULL,
    config_version BIGINT UNSIGNED NOT NULL,
    sp_mchid VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    member_count INT UNSIGNED NOT NULL,
    total_cents BIGINT UNSIGNED NOT NULL,
    expires_at_s BIGINT UNSIGNED NOT NULL,
    state ENUM('SENDING','WAIT_QUERY','PAID','CLOSED_UNPAID','REVIEW') NOT NULL,
    next_check_at DATETIME(3),
    close_claimed TINYINT UNSIGNED NOT NULL DEFAULT 0,
    conflict_digest BINARY(32),
    PRIMARY KEY (club_id,group_no),
    UNIQUE (sp_mchid,group_no),
    UNIQUE (club_id,group_no,sp_mchid),
    KEY ix_wx_group_check (club_id,config_version,next_check_at),
    CHECK (member_count BETWEEN 1 AND 30 AND total_cents BETWEEN 1 AND 2147483647),
    CHECK ((member_count>1)=(batch_id IS NOT NULL)),
    CHECK ((state IN ('SENDING','WAIT_QUERY'))=(next_check_at IS NOT NULL)),
    CHECK ((state='REVIEW')=(conflict_digest IS NOT NULL)),
    CHECK (close_claimed IN (0,1)),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY (buyer_id) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE wx_pay_member (
    club_id BIGINT UNSIGNED NOT NULL,
    group_no VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sp_mchid VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (club_id,action_id),
    UNIQUE (club_id,group_no,order_id),
    FOREIGN KEY (club_id,group_no,sp_mchid) REFERENCES wx_pay_group(club_id,group_no,sp_mchid),
    FOREIGN KEY (club_id,action_id,sp_mchid) REFERENCES wx_app_attempt(club_id,action_id,sp_mchid),
    FOREIGN KEY (club_id,order_id,action_id) REFERENCES fin_action(club_id,order_id,action_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE wx_pay_event (
    club_id BIGINT UNSIGNED NOT NULL,
    group_no VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sp_mchid VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    body_digest BINARY(32) NOT NULL,
    signature_digest BINARY(32) NOT NULL,
    result_digest BINARY(32) NOT NULL,
    received_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (sp_mchid,event_id),
    FOREIGN KEY (club_id,group_no,sp_mchid) REFERENCES wx_pay_group(club_id,group_no,sp_mchid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Persist each authenticated terminal GET before another network call. Never
-- replace a previous observation on retry. The ordered, non-PII child evidence
-- carries only transaction/time; immutable member bindings commit the amounts.
CREATE TABLE wx_pay_observation (
    club_id BIGINT UNSIGNED NOT NULL,
    group_no VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    outcome ENUM('PAID','CLOSED_UNPAID') NOT NULL,
    result_digest BINARY(32) NOT NULL,
    signature_digest BINARY(32) NOT NULL,
    nonce_digest BINARY(32) NOT NULL,
    transcript_digest BINARY(32) NOT NULL,
    body_digest BINARY(32) NOT NULL,
    signed_s BIGINT UNSIGNED NOT NULL,
    child_evidence JSON NOT NULL,
    observed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (signature_digest),
    UNIQUE (club_id,group_no,signature_digest,result_digest),
    CHECK (JSON_TYPE(child_evidence)='ARRAY' AND JSON_LENGTH(child_evidence) BETWEEN 1 AND 30),
    FOREIGN KEY (club_id,group_no) REFERENCES wx_pay_group(club_id,group_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE wx_pay_proof (
    club_id BIGINT UNSIGNED NOT NULL,
    group_no VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    combine_transaction_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    outcome ENUM('PAID','CLOSED_UNPAID') NOT NULL,
    result_digest BINARY(32) NOT NULL,
    signature_digest BINARY(32) NOT NULL,
    second_signature_digest BINARY(32) NOT NULL,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,group_no),
    UNIQUE (combine_transaction_id),
    UNIQUE (signature_digest),
    UNIQUE (second_signature_digest),
    CHECK (signature_digest<>second_signature_digest),
    FOREIGN KEY (club_id,group_no,signature_digest,result_digest)
        REFERENCES wx_pay_observation(club_id,group_no,signature_digest,result_digest),
    FOREIGN KEY (club_id,group_no,second_signature_digest,result_digest)
        REFERENCES wx_pay_observation(club_id,group_no,signature_digest,result_digest),
    FOREIGN KEY (club_id,group_no) REFERENCES wx_pay_group(club_id,group_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER wx_pay_group_transition BEFORE UPDATE ON wx_pay_group FOR EACH ROW
BEGIN
    IF OLD.club_id<>NEW.club_id OR OLD.group_no<>NEW.group_no OR OLD.buyer_id<>NEW.buyer_id
       OR NOT (OLD.batch_id<=>NEW.batch_id) OR OLD.sp_mchid<>NEW.sp_mchid
       OR OLD.config_version<>NEW.config_version OR OLD.expires_at_s<>NEW.expires_at_s
       OR OLD.total_cents<>NEW.total_cents OR OLD.member_count<>NEW.member_count
       OR OLD.close_claimed>NEW.close_claimed OR OLD.state='REVIEW'
       OR (OLD.state IN ('CLOSED_UNPAID','PAID') AND NEW.state<>'REVIEW')
       OR NEW.state='SENDING' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='INVALID_PAY_GROUP_TRANSITION';
    END IF;
END$$
DELIMITER ;
CREATE TRIGGER wx_pay_group_no_delete BEFORE DELETE ON wx_pay_group FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAY_GROUP';
CREATE TRIGGER wx_pay_member_no_update BEFORE UPDATE ON wx_pay_member FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAY_MEMBER';
CREATE TRIGGER wx_pay_member_no_delete BEFORE DELETE ON wx_pay_member FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAY_MEMBER';
CREATE TRIGGER wx_pay_event_no_update BEFORE UPDATE ON wx_pay_event FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAY_EVENT';
CREATE TRIGGER wx_pay_event_no_delete BEFORE DELETE ON wx_pay_event FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAY_EVENT';
CREATE TRIGGER wx_pay_observation_no_update BEFORE UPDATE ON wx_pay_observation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAY_OBSERVATION';
CREATE TRIGGER wx_pay_observation_no_delete BEFORE DELETE ON wx_pay_observation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAY_OBSERVATION';
CREATE TRIGGER wx_pay_proof_no_update BEFORE UPDATE ON wx_pay_proof FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAY_PROOF';
CREATE TRIGGER wx_pay_proof_no_delete BEFORE DELETE ON wx_pay_proof FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAY_PROOF';
