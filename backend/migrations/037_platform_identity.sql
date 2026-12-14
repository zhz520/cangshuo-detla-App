-- A12. No seeded operator, password, role assignment, or bearer token.
-- The custody chain starts with a separately verified, unique natural person in gov_operator.
CREATE TABLE plat_web_admin (
    actor BIGINT UNSIGNED PRIMARY KEY,
    username VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    password_hash VARCHAR(60) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    roles_json JSON NOT NULL,
    enabled TINYINT UNSIGNED NOT NULL DEFAULT 1,
    revision BIGINT UNSIGNED NOT NULL DEFAULT 1,
    CHECK (enabled IN (0,1) AND revision>0 AND CHAR_LENGTH(password_hash)=60),
    CHECK (JSON_TYPE(roles_json)='ARRAY' AND JSON_LENGTH(roles_json) BETWEEN 1 AND 32),
    FOREIGN KEY(actor) REFERENCES gov_operator(actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plat_web_session (
    token_digest BINARY(32) PRIMARY KEY,
    actor BIGINT UNSIGNED NOT NULL,
    revision BIGINT UNSIGNED NOT NULL,
    login_key BINARY(32) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3),
    UNIQUE KEY ux_web_login(actor,login_key),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    CHECK (expires_at>created_at AND expires_at<=created_at+INTERVAL 30 MINUTE)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Only digests, safe resource identifiers and server-side action names. No expiry or cleanup job:
-- append-only retention exceeds six months, independent of session and idempotency lifetimes.
CREATE TABLE plat_web_audit (
    audit_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    actor BIGINT UNSIGNED,
    permission_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    operation VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resource_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    outcome ENUM('OK','REPLAY','DENIED','FAILED') NOT NULL,
    evidence_digest BINARY(32),
    occurred_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY ix_web_audit_actor(actor,audit_id),
    KEY ix_web_audit_permission(permission_code,audit_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plat_web_receipt (
    actor BIGINT UNSIGNED NOT NULL,
    key_digest BINARY(32) NOT NULL,
    intent_digest BINARY(32) NOT NULL,
    result_json JSON NOT NULL,
    PRIMARY KEY(actor,key_digest),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- The maker signs the exact current target revision and proposed role set.
CREATE TABLE plat_web_role_request (
    request_id BIGINT UNSIGNED PRIMARY KEY,
    maker BIGINT UNSIGNED NOT NULL,
    maker_revision BIGINT UNSIGNED NOT NULL,
    subject BIGINT UNSIGNED NOT NULL,
    subject_revision BIGINT UNSIGNED NOT NULL,
    new_roles JSON NOT NULL,
    new_enabled TINYINT UNSIGNED NOT NULL,
    intent_digest BINARY(32) NOT NULL,
    proof_digest BINARY(32) NOT NULL UNIQUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(maker) REFERENCES plat_web_admin(actor),
    FOREIGN KEY(subject) REFERENCES plat_web_admin(actor),
    CHECK (maker<>subject AND new_enabled IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plat_web_role_approval (
    request_id BIGINT UNSIGNED PRIMARY KEY,
    reviewer BIGINT UNSIGNED NOT NULL,
    proof_digest BINARY(32) NOT NULL UNIQUE,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(request_id) REFERENCES plat_web_role_request(request_id),
    FOREIGN KEY(reviewer) REFERENCES plat_web_admin(actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER web_audit_no_update BEFORE UPDATE ON plat_web_audit FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform action';
CREATE TRIGGER web_audit_no_delete BEFORE DELETE ON plat_web_audit FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform action';
CREATE TRIGGER web_role_no_update BEFORE UPDATE ON plat_web_role_request FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable role request';
CREATE TRIGGER web_role_no_delete BEFORE DELETE ON plat_web_role_request FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable role request';
CREATE TRIGGER web_approval_no_update BEFORE UPDATE ON plat_web_role_approval FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable role approval';
CREATE TRIGGER web_approval_no_delete BEFORE DELETE ON plat_web_role_approval FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable role approval';
CREATE TRIGGER web_receipt_no_update BEFORE UPDATE ON plat_web_receipt FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform receipt';
CREATE TRIGGER web_receipt_no_delete BEFORE DELETE ON plat_web_receipt FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform receipt';

DELIMITER $$
CREATE TRIGGER web_admin_revision BEFORE UPDATE ON plat_web_admin FOR EACH ROW
BEGIN
    IF NEW.actor<>OLD.actor OR BINARY NEW.username<>BINARY OLD.username THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform identity';
    END IF;
    -- Password rotation, account suspension and grant changes all permanently invalidate old sessions.
    SET NEW.revision=OLD.revision+1;
END$$
CREATE TRIGGER web_session_guard BEFORE UPDATE ON plat_web_session FOR EACH ROW
BEGIN
    IF NEW.actor<>OLD.actor OR NEW.token_digest<>OLD.token_digest OR NEW.revision<>OLD.revision
        OR NEW.login_key<>OLD.login_key OR NEW.created_at<>OLD.created_at OR NEW.expires_at<>OLD.expires_at
        OR OLD.revoked_at IS NOT NULL OR NEW.revoked_at IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='cannot extend or reactivate platform session';
    END IF;
END$$
CREATE TRIGGER web_role_distinct BEFORE INSERT ON plat_web_role_approval FOR EACH ROW
BEGIN
    IF NOT EXISTS (SELECT 1 FROM plat_web_role_request r
        JOIN plat_web_admin m ON m.actor=r.maker AND m.revision=r.maker_revision AND m.enabled=1
        JOIN plat_web_admin s ON s.actor=r.subject AND s.revision=r.subject_revision
        JOIN plat_web_admin c ON c.actor=NEW.reviewer AND c.enabled=1
        WHERE r.request_id=NEW.request_id AND NEW.reviewer NOT IN (r.maker,r.subject)
          AND r.created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY
          AND JSON_CONTAINS(m.roles_json,JSON_QUOTE('ACCESS_MAKER'))
          AND JSON_CONTAINS(c.roles_json,JSON_QUOTE('ACCESS_CHECKER'))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent access review required';
    END IF;
END$$
DELIMITER ;
