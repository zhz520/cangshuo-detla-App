-- A11 / P28-F: retain the authenticated request, never copy a password, OTP or token here.
-- No grants, issuers, user changes or automatic decisions are provisioned by this migration.
ALTER TABLE usr_delete_request ADD UNIQUE KEY ux_delete_owner(request_id,user_id);

CREATE TABLE usr_delete_consent (
    request_id BIGINT UNSIGNED PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    session_id BIGINT UNSIGNED NOT NULL,
    proof_method ENUM('PASSWORD','SMS') NOT NULL,
    age_status ENUM('UNKNOWN','MINOR','ADULT_VERIFIED') NOT NULL,
    account_updated_at DATETIME(3) NOT NULL,
    policy_digest BINARY(32) NOT NULL,
    verified_at DATETIME(3) NOT NULL,
    FOREIGN KEY(request_id,user_id) REFERENCES usr_delete_request(request_id,user_id),
    FOREIGN KEY(session_id) REFERENCES usr_login_session(session_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- An operator is a separate platform identity. The user mapping is for separation of duties only.
CREATE TABLE plat_closure_operator (
    operator_user_id BIGINT UNSIGNED PRIMARY KEY,
    subject_hash BINARY(32) NOT NULL UNIQUE,
    revoked_at DATETIME(3),
    FOREIGN KEY(operator_user_id) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- A short-lived, revocable, exact-token permit for ONE explicitly identified local fixture.
CREATE TABLE plat_closure_grant (
    token_hash BINARY(32) PRIMARY KEY,
    operator_user_id BIGINT UNSIGNED NOT NULL,
    request_id BIGINT UNSIGNED NOT NULL,
    fixture_user_id BIGINT UNSIGNED NOT NULL,
    operation ENUM('APPROVE','REJECT') NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3),
    FOREIGN KEY(operator_user_id) REFERENCES plat_closure_operator(operator_user_id),
    FOREIGN KEY(request_id,fixture_user_id) REFERENCES usr_delete_request(request_id,user_id),
    CHECK(operator_user_id<>fixture_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plat_closure_decision (
    request_id BIGINT UNSIGNED PRIMARY KEY,
    operator_user_id BIGINT UNSIGNED NOT NULL,
    key_digest BINARY(32) NOT NULL,
    outcome ENUM('APPROVED','REJECTED') NOT NULL,
    decided_at DATETIME(3) NOT NULL,
    UNIQUE KEY ux_closure_key(operator_user_id,key_digest),
    FOREIGN KEY(request_id) REFERENCES usr_delete_request(request_id),
    FOREIGN KEY(operator_user_id) REFERENCES plat_closure_operator(operator_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER closure_proof_no_update BEFORE UPDATE ON usr_delete_consent FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable account request proof';
CREATE TRIGGER closure_proof_no_delete BEFORE DELETE ON usr_delete_consent FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable account request proof';
CREATE TRIGGER closure_decision_no_update BEFORE UPDATE ON plat_closure_decision FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable closure review';
CREATE TRIGGER closure_decision_no_delete BEFORE DELETE ON plat_closure_decision FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable closure review';

DELIMITER $$
CREATE TRIGGER closure_request_guard BEFORE UPDATE ON usr_delete_request FOR EACH ROW
BEGIN
    IF OLD.state<>'PENDING' OR NEW.state='PENDING' OR NEW.request_id<>OLD.request_id OR NEW.user_id<>OLD.user_id
        OR NEW.request_key<>OLD.request_key OR NEW.requested_at<>OLD.requested_at OR NEW.review_after<>OLD.review_after
        OR NEW.closed_at IS NULL OR NEW.closed_at>UTC_TIMESTAMP(3) OR NEW.closed_at<NEW.requested_at
        OR (NEW.state IN ('APPROVED','REJECTED') AND NOT EXISTS (
            SELECT 1 FROM plat_closure_decision d WHERE d.request_id=OLD.request_id AND d.operator_user_id<>OLD.user_id
              AND d.outcome=NEW.state AND d.decided_at=NEW.closed_at))
        OR (NEW.state='APPROVED' AND (NEW.closed_at<OLD.review_after OR NOT EXISTS (
            SELECT 1 FROM usr_delete_consent c WHERE c.request_id=OLD.request_id AND c.user_id=OLD.user_id
              AND c.verified_at=OLD.requested_at))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 invalid closure transition';
    END IF;
END$$
CREATE TRIGGER closure_account_guard BEFORE UPDATE ON usr_account FOR EACH ROW
BEGIN
    IF OLD.account_status='DELETED' OR (NEW.account_status='DELETED' AND (
        OLD.account_status<>'ACTIVE' OR NEW.user_id<>OLD.user_id OR NEW.boss_short_id<>OLD.boss_short_id
        OR NEW.age_status<>OLD.age_status OR NOT (BINARY NEW.phone_hash <=> BINARY OLD.phone_hash)
        OR BINARY NEW.id_card_hash<>BINARY OLD.id_card_hash OR NEW.last_active_club_id<>0
        OR OCTET_LENGTH(NEW.password_hash)+OCTET_LENGTH(NEW.real_name_cipher)
          +OCTET_LENGTH(NEW.verified_wechat_cipher)+COALESCE(OCTET_LENGTH(NEW.phone_cipher),0)<>0
        OR NOT EXISTS (SELECT 1 FROM usr_delete_request r JOIN plat_closure_decision d USING(request_id)
            WHERE r.user_id=OLD.user_id AND r.state='APPROVED' AND d.outcome='APPROVED'
              AND d.operator_user_id<>OLD.user_id AND r.closed_at=d.decided_at))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 invalid closed account';
    END IF;
END$$
DELIMITER ;
