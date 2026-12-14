-- Only the local-only review controller can consume these records. Nothing in this migration
-- enrols an identity, creates a grant, releases a legal hold, or purges an existing account.
-- A second operator's per-order receipt attests to alternate handling of a *fixture* claim.
CREATE TABLE plat_fixture_claim_custody (
    token_hash BINARY(32) NOT NULL,
    request_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    custodian_id BIGINT UNSIGNED NOT NULL,
    custody_digest BINARY(32) NOT NULL,
    order_digest BINARY(32) NOT NULL,
    issued_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(token_hash,club_id,order_id),
    UNIQUE(custody_digest),
    FOREIGN KEY(token_hash) REFERENCES plat_closure_grant(token_hash),
    FOREIGN KEY(request_id,user_id) REFERENCES usr_delete_request(request_id,user_id),
    FOREIGN KEY(club_id,order_id,user_id) REFERENCES trd_order(club_id,order_id,customer_user_id),
    FOREIGN KEY(custodian_id) REFERENCES plat_closure_operator(operator_user_id),
    CHECK (custodian_id<>user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER custody_no_update BEFORE UPDATE ON plat_fixture_claim_custody FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable fixture receipt';
CREATE TRIGGER custody_no_delete BEFORE DELETE ON plat_fixture_claim_custody FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable fixture receipt';

-- A request digest can survive without a reusable key or response containing profile data.
CREATE TABLE plat_erased_request (
    request_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    operation VARCHAR(64) NOT NULL,
    key_digest BINARY(32) NOT NULL,
    request_hash BINARY(32) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY(request_id,club_id,operation,key_digest),
    FOREIGN KEY(request_id) REFERENCES plat_closure_decision(request_id),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER erased_request_no_update BEFORE UPDATE ON plat_erased_request FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable request digest';
CREATE TRIGGER erased_request_no_delete BEFORE DELETE ON plat_erased_request FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable request digest';

CREATE TABLE plat_erasure_result (
    request_id BIGINT UNSIGNED PRIMARY KEY,
    grant_hash BINARY(32) NOT NULL,
    paid_orders INT UNSIGNED NOT NULL,
    scrubbed_messages INT UNSIGNED NOT NULL,
    detached_objects INT UNSIGNED NOT NULL,
    erased_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(request_id) REFERENCES plat_closure_decision(request_id),
    FOREIGN KEY(grant_hash) REFERENCES plat_closure_grant(token_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER erasure_result_no_update BEFORE UPDATE ON plat_erasure_result FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable erasure result';
CREATE TRIGGER erasure_result_no_delete BEFORE DELETE ON plat_erasure_result FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable erasure result';

-- The issue-to-recipient relation must disappear at terminal receipt or within 30 min,
-- including if the short-lived code was replaced, consumed or expired earlier.
CREATE TABLE auth_sms_pending_owner (
    issue_id CHAR(32) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    KEY ix_pending_recipient(user_id),
    FOREIGN KEY(issue_id) REFERENCES auth_sms_delivery(issue_id) ON DELETE CASCADE,
    FOREIGN KEY(user_id) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DELIMITER $$
CREATE TRIGGER drop_sms_pending_owner AFTER UPDATE ON auth_sms_delivery FOR EACH ROW
BEGIN
    IF NEW.phone_cipher IS NULL AND OLD.phone_cipher IS NOT NULL THEN
        DELETE FROM auth_sms_pending_owner WHERE issue_id=OLD.issue_id;
    END IF;
END$$
DELIMITER ;
