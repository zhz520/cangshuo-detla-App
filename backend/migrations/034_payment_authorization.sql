-- The receiving account never belongs to a tenant RBAC role.
ALTER TABLE gov_grant MODIFY operation
    ENUM('REVIEW','OPEN','REJECT','PROPOSE','RESOLVE','CHECK','CLOSE','PAY_DRAFT','ACTIVATE','PS_CHECK') NOT NULL;
ALTER TABLE gov_decision MODIFY operation
    ENUM('REVIEW','OPEN','REJECT','PROPOSE','RESOLVE','CHECK','CLOSE','PAY_DRAFT','ACTIVATE','PS_CHECK') NOT NULL;

ALTER TABLE pay_config_version ADD INDEX ix_receiver_history(receiver_ref,is_verified);
ALTER TABLE club_payment_sub_merchant
    ADD COLUMN ps_valid_until DATETIME(3) NULL,
    ADD COLUMN ps_observed_at DATETIME(3) NULL,
    ADD COLUMN ps_reason VARCHAR(32) NOT NULL DEFAULT 'INITIAL',
    ADD COLUMN ps_serial BIGINT UNSIGNED NOT NULL DEFAULT 0;

-- Both channel foreign keys must match the explicit V003 collation, not the database default.
-- Only independently signed local observations. No operator or tenant ingestion endpoint.
CREATE TABLE lab_ps_observation (
    club_id BIGINT UNSIGNED NOT NULL,
    channel VARCHAR(24) NOT NULL DEFAULT 'WECHAT_ISV_PS',
    config_version BIGINT UNSIGNED NOT NULL,
    serial_no BIGINT UNSIGNED NOT NULL,
    observed_s BIGINT NOT NULL,
    valid_until_s BIGINT NOT NULL,
    authorized TINYINT UNSIGNED NOT NULL,
    ceiling_bps INT UNSIGNED NOT NULL,
    proof VARBINARY(512) NOT NULL,
    PRIMARY KEY(club_id,config_version,serial_no),
    FOREIGN KEY(club_id,channel,config_version) REFERENCES pay_config_version(club_id,channel,config_version),
    CHECK (serial_no BETWEEN 1 AND 9223372036854775807)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER ps_report_keep BEFORE DELETE ON lab_ps_observation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable authorization observation';
CREATE TRIGGER ps_report_lock BEFORE UPDATE ON lab_ps_observation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable authorization observation';

-- Receiver-level day statements are not safely divisible across two configurations.
CREATE TABLE ps_activation (
    receiver_ref VARBINARY(64) PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    channel VARCHAR(24) NOT NULL DEFAULT 'WECHAT_ISV_PS',
    config_version BIGINT UNSIGNED NOT NULL,
    decision_id BIGINT UNSIGNED NOT NULL UNIQUE,
    UNIQUE(club_id,config_version),
    FOREIGN KEY(club_id,channel,config_version) REFERENCES pay_config_version(club_id,channel,config_version),
    FOREIGN KEY(club_id,decision_id) REFERENCES gov_decision(club_id,decision_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER ps_activation_keep BEFORE DELETE ON ps_activation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable activation';
CREATE TRIGGER ps_activation_lock BEFORE UPDATE ON ps_activation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable activation';

-- Deduplicate an outage by episode and an aging hold by order.
CREATE TABLE ps_risk_alert (
    club_id BIGINT UNSIGNED NOT NULL,
    category ENUM('AUTHORIZATION','AGING_HOLD') NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    episode BIGINT UNSIGNED NOT NULL,
    owner_user_id BIGINT UNSIGNED NOT NULL,
    reason VARCHAR(32) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,category,target_id,episode),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(owner_user_id) REFERENCES usr_account(user_id),
    CHECK ((category='AGING_HOLD')=(episode=0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER ps_alert_keep BEFORE DELETE ON ps_risk_alert FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable channel alert';
CREATE TRIGGER ps_alert_lock BEFORE UPDATE ON ps_risk_alert FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable channel alert';

CREATE TRIGGER ps_config_keep BEFORE DELETE ON pay_config_version FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable payment configuration';
DELIMITER $$
CREATE TRIGGER ps_config_lock BEFORE UPDATE ON pay_config_version FOR EACH ROW
BEGIN
    IF OLD.club_id<>NEW.club_id OR OLD.config_version<>NEW.config_version OR BINARY OLD.channel<>BINARY NEW.channel
       OR BINARY OLD.receiver_ref<>BINARY NEW.receiver_ref OR BINARY OLD.app_ref<>BINARY NEW.app_ref
       OR BINARY OLD.credential_ref<>BINARY NEW.credential_ref OR BINARY OLD.evidence_ref<>BINARY NEW.evidence_ref
       OR OLD.operator_id<>NEW.operator_id OR (OLD.is_verified=0 AND (
          OLD.state<>'DRAFT' OR NEW.state<>'ACTIVE' OR NEW.is_verified<>1 OR NOT EXISTS (
            SELECT 1 FROM ps_activation x JOIN gov_decision d USING(club_id,decision_id)
            JOIN gov_decision first_review ON first_review.club_id=d.club_id
              AND first_review.target_id=d.target_id AND first_review.evidence_digest=d.evidence_digest
            JOIN gov_operator a ON a.actor=first_review.actor
            JOIN gov_operator b ON b.actor=d.actor
            WHERE x.club_id=OLD.club_id AND x.config_version=OLD.config_version
              AND x.receiver_ref=BINARY OLD.receiver_ref AND d.target_id=OLD.config_version
              AND d.operation='ACTIVATE' AND d.actor=NEW.reviewer_id
              AND first_review.operation='PAY_DRAFT' AND first_review.actor=OLD.operator_id
              AND a.revoked_at IS NULL AND b.revoked_at IS NULL AND a.person_digest<>b.person_digest
          ))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 immutable configuration and independent activation required';
    END IF;
END$$
DELIMITER ;
