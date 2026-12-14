-- Isolated signed ceremonies and two-person platform review. No production grants or provider secrets.
ALTER TABLE usr_merchant_intake
    MODIFY state ENUM('PENDING_IDENTITY','WITHDRAWN','EXPIRED','OPENED','REJECTED') NOT NULL DEFAULT 'PENDING_IDENTITY',
    ADD UNIQUE KEY ux_intake_subject(application_id,user_id);

-- The provider keeps the original credentials. Store only bound digests, never an image, token or name.
CREATE TABLE gov_proof (
    user_id BIGINT UNSIGNED NOT NULL,
    application_id BIGINT UNSIGNED,
    entity_id BIGINT UNSIGNED NOT NULL,
    stage ENUM('AGE','LICENSE','MANDATE','SERVICE') NOT NULL,
    result ENUM('ADULT','MINOR','LICENSE_LIVE','SEAL_DELEGATE','PLATFORM_MERCHANT') NOT NULL,
    key_digest BINARY(32) NOT NULL,
    intent_digest BINARY(32) NOT NULL,
    person_digest BINARY(32) NOT NULL,
    principal_digest BINARY(32) NOT NULL,
    evidence_digest BINARY(32) NOT NULL UNIQUE,
    token_digest BINARY(32) NOT NULL UNIQUE,
    nonce_digest BINARY(32) NOT NULL UNIQUE,
    received_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(user_id,entity_id,stage),
    UNIQUE KEY ux_proof_key(user_id,key_digest),
    FOREIGN KEY(user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY(application_id,user_id) REFERENCES usr_merchant_intake(application_id,user_id),
    CHECK ((stage='AGE' AND entity_id=0 AND application_id IS NULL AND result IN ('ADULT','MINOR'))
        OR (application_id IS NOT NULL AND application_id=entity_id AND entity_id>0 AND
             ((stage='LICENSE' AND result='LICENSE_LIVE') OR (stage='MANDATE' AND result='SEAL_DELEGATE')
             OR (stage='SERVICE' AND result='PLATFORM_MERCHANT'))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE gov_operator (
    actor BIGINT UNSIGNED PRIMARY KEY,
    subject_digest BINARY(32) NOT NULL UNIQUE,
    person_digest BINARY(32) NOT NULL UNIQUE,
    revoked_at DATETIME(3),
    FOREIGN KEY(actor) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Pinned, short-lived, exact-token grants. An intake does not yet have a tenant.
CREATE TABLE gov_grant (
    token_digest BINARY(32) PRIMARY KEY,
    actor BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED,
    operation ENUM('REVIEW','OPEN','REJECT','PROPOSE','RESOLVE','CHECK','CLOSE') NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3),
    FOREIGN KEY(actor) REFERENCES gov_operator(actor),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    CHECK ((operation IN ('REVIEW','OPEN','REJECT'))=(club_id IS NULL)),
    CHECK (operation NOT IN ('CHECK','CLOSE') OR club_id=target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE gov_decision (
    decision_id BIGINT UNSIGNED PRIMARY KEY,
    target_id BIGINT UNSIGNED NOT NULL,
    operation ENUM('REVIEW','OPEN','REJECT','PROPOSE','RESOLVE','CHECK','CLOSE') NOT NULL,
    actor BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED,
    token_digest BINARY(32) NOT NULL UNIQUE,
    key_digest BINARY(32) NOT NULL,
    evidence_digest BINARY(32) NOT NULL,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY ux_decision_target(target_id,operation,evidence_digest),
    UNIQUE KEY ux_decision_key(actor,key_digest),
    UNIQUE KEY ux_club_decision(club_id,decision_id),
    FOREIGN KEY(actor) REFERENCES gov_operator(actor),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(token_digest) REFERENCES gov_grant(token_digest),
    CHECK ((operation IN ('REVIEW','REJECT'))=(club_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER gov_proof_lock BEFORE UPDATE ON gov_proof FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable verification proof';
CREATE TRIGGER gov_proof_keep BEFORE DELETE ON gov_proof FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable verification proof';
CREATE TRIGGER gov_review_lock BEFORE UPDATE ON gov_decision FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform review';
CREATE TRIGGER gov_review_keep BEFORE DELETE ON gov_decision FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform review';

DELIMITER $$
CREATE TRIGGER gov_operator_guard BEFORE UPDATE ON gov_operator FOR EACH ROW
BEGIN
    IF OLD.revoked_at IS NOT NULL OR NEW.revoked_at IS NULL OR NEW.actor<>OLD.actor
       OR NEW.person_digest<>OLD.person_digest OR NEW.subject_digest<>OLD.subject_digest THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 governance identity cannot be reassigned';
    END IF;
END$$
CREATE TRIGGER gov_distinct BEFORE INSERT ON gov_decision FOR EACH ROW
BEGIN
    DECLARE prev_op VARCHAR(12);
    SET prev_op=CASE NEW.operation WHEN 'OPEN' THEN 'REVIEW' WHEN 'REJECT' THEN 'REVIEW'
        WHEN 'RESOLVE' THEN 'PROPOSE' WHEN 'CLOSE' THEN 'CHECK' END;
    IF NOT EXISTS (SELECT 1 FROM gov_grant g JOIN gov_operator a USING(actor)
        WHERE g.token_digest=NEW.token_digest AND g.actor=NEW.actor AND g.operation=NEW.operation
          AND g.target_id=NEW.target_id AND (NEW.operation='OPEN' OR (g.club_id <=> NEW.club_id))
          AND g.expires_at>UTC_TIMESTAMP(3) AND g.revoked_at IS NULL AND a.revoked_at IS NULL)
        OR (prev_op IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM gov_decision d JOIN gov_operator a USING(actor)
            WHERE d.target_id=NEW.target_id AND d.operation=prev_op AND d.actor<>NEW.actor
              AND d.evidence_digest=NEW.evidence_digest AND a.revoked_at IS NULL
              AND (NEW.operation IN ('OPEN','REJECT') OR d.club_id=NEW.club_id)))
        THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent platform review required';
    END IF;
END$$
-- A valid client key is ASCII with no NUL. The prefix disambiguates digests and legacy V018 bytes.
CREATE TRIGGER gov_intake_keys BEFORE INSERT ON usr_merchant_intake FOR EACH ROW
BEGIN
    SET NEW.request_key=CONCAT(0x00,UNHEX(SHA2(NEW.request_key,256)));
    IF NEW.withdraw_key IS NOT NULL THEN
        SET NEW.withdraw_key=CONCAT(0x00,UNHEX(SHA2(NEW.withdraw_key,256)));
    END IF;
END$$

CREATE TRIGGER gov_intake_guard BEFORE UPDATE ON usr_merchant_intake FOR EACH ROW
BEGIN
    IF NEW.application_id<>OLD.application_id OR NEW.user_id<>OLD.user_id OR NEW.request_mac<>OLD.request_mac
       OR NEW.service_sha256<>OLD.service_sha256 OR NOT(NEW.mandate_sha256<=>OLD.mandate_sha256)
       OR NEW.declared_delegate<>OLD.declared_delegate THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable intake';
    END IF;
    IF OLD.state<>'PENDING_IDENTITY' THEN
        -- Legacy terminal rows permit exactly one deterministic, account-specific PII reduction.
        IF NEW.state<>OLD.state OR NEW.submitted_at<>OLD.submitted_at OR NEW.expires_at<>OLD.expires_at
           OR NOT(NEW.closed_at<=>OLD.closed_at)
           OR NEW.request_key<>IF(LEFT(OLD.request_key,1)=0x00,OLD.request_key,CONCAT(0x00,UNHEX(SHA2(OLD.request_key,256))))
           OR NOT(NEW.withdraw_key<=>IF(LEFT(OLD.withdraw_key,1)=0x00,OLD.withdraw_key,CONCAT(0x00,UNHEX(SHA2(OLD.withdraw_key,256)))))
           OR NOT EXISTS(SELECT 1 FROM usr_account u JOIN usr_delete_request r USING(user_id)
              JOIN plat_closure_decision d USING(request_id) WHERE u.user_id=OLD.user_id AND u.account_status='DELETED'
                AND r.state='APPROVED' AND d.outcome='APPROVED' AND d.decided_at=r.closed_at) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable terminal intake';
        END IF;
    ELSE
        IF NEW.request_key<>OLD.request_key OR (NEW.state='PENDING_IDENTITY' AND
              (BINARY NEW.subject_cipher<>BINARY OLD.subject_cipher OR NOT(NEW.promoter_id<=>OLD.promoter_id)
               OR NOT(NEW.source_club_id<=>OLD.source_club_id)))
           OR (NEW.state IN ('OPENED','REJECTED') AND (OLD.expires_at<=UTC_TIMESTAMP(3) OR NOT EXISTS (
              SELECT 1 FROM gov_decision d WHERE d.target_id=OLD.application_id
                AND d.operation=IF(NEW.state='OPENED','OPEN','REJECT') AND d.actor<>OLD.user_id))) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable intake';
        END IF;
        IF NEW.withdraw_key IS NOT NULL THEN
            SET NEW.withdraw_key=CONCAT(0x00,UNHEX(SHA2(NEW.withdraw_key,256)));
        END IF;
    END IF;
END$$
DELIMITER ;
