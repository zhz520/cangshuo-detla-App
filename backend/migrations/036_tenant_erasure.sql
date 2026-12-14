-- Ordinary tenant claim custody. This migration neither grants access nor erases data.
ALTER TABLE plat_closure_grant MODIFY operation ENUM('APPROVE','REJECT','CUSTODY') NOT NULL;

CREATE TABLE plat_tenant_claim_custody (
    approval_hash BINARY(32) NOT NULL,
    custody_grant_hash BINARY(32) NOT NULL UNIQUE,
    request_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    custodian_id BIGINT UNSIGNED NOT NULL,
    custody_digest BINARY(32) NOT NULL UNIQUE,
    order_digest BINARY(32) NOT NULL,
    approver_person BINARY(32) NOT NULL,
    custodian_person BINARY(32) NOT NULL,
    issued_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(approval_hash,club_id,order_id),
    FOREIGN KEY(approval_hash) REFERENCES plat_closure_grant(token_hash),
    FOREIGN KEY(custody_grant_hash) REFERENCES plat_closure_grant(token_hash),
    FOREIGN KEY(request_id,user_id) REFERENCES usr_delete_request(request_id,user_id),
    FOREIGN KEY(club_id,order_id,user_id) REFERENCES trd_order(club_id,order_id,customer_user_id),
    FOREIGN KEY(custodian_id) REFERENCES plat_closure_operator(operator_user_id),
    CHECK(custodian_id<>user_id AND approver_person<>custodian_person)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER tenant_custody_no_update BEFORE UPDATE ON plat_tenant_claim_custody FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable tenant claim receipt';
CREATE TRIGGER tenant_custody_no_delete BEFORE DELETE ON plat_tenant_claim_custody FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable tenant claim receipt';
DELIMITER $$
CREATE TRIGGER tenant_custody_scope BEFORE INSERT ON plat_tenant_claim_custody FOR EACH ROW
BEGIN
    IF NOT EXISTS(
        SELECT 1 FROM plat_closure_grant a JOIN plat_closure_grant c
          ON c.request_id=a.request_id AND c.fixture_user_id=a.fixture_user_id
         AND c.operator_user_id<>a.operator_user_id
        JOIN plat_closure_operator aa ON aa.operator_user_id=a.operator_user_id
        JOIN plat_closure_operator ca ON ca.operator_user_id=c.operator_user_id
        JOIN gov_operator ga ON ga.actor=a.operator_user_id AND ga.revoked_at IS NULL
        JOIN gov_operator gc ON gc.actor=c.operator_user_id AND gc.revoked_at IS NULL
        JOIN usr_account ua ON ua.user_id=ga.actor AND ua.account_status='ACTIVE'
          AND ua.age_status='ADULT_VERIFIED' AND UNHEX(ua.id_card_hash)=ga.person_digest
        JOIN usr_account uc ON uc.user_id=gc.actor AND uc.account_status='ACTIVE'
          AND uc.age_status='ADULT_VERIFIED' AND UNHEX(uc.id_card_hash)=gc.person_digest
        JOIN usr_account buyer ON buyer.user_id=a.fixture_user_id AND buyer.account_status='ACTIVE'
          AND buyer.age_status='ADULT_VERIFIED' AND UNHEX(buyer.id_card_hash) NOT IN (ga.person_digest,gc.person_digest)
        JOIN usr_delete_request r ON r.request_id=a.request_id AND r.user_id=a.fixture_user_id
        WHERE a.token_hash=NEW.approval_hash AND c.token_hash=NEW.custody_grant_hash
          AND a.operation='APPROVE' AND c.operation='CUSTODY'
          AND a.request_id=NEW.request_id AND a.fixture_user_id=NEW.user_id
          AND c.operator_user_id=NEW.custodian_id AND r.state='PENDING'
          AND ga.person_digest=NEW.approver_person AND gc.person_digest=NEW.custodian_person
          AND ga.person_digest<>UNHEX(REPEAT('00',32)) AND gc.person_digest<>UNHEX(REPEAT('00',32))
          AND UNHEX(buyer.id_card_hash)<>UNHEX(REPEAT('00',32))
          AND r.review_after<=UTC_TIMESTAMP(3) AND a.revoked_at IS NULL AND c.revoked_at IS NULL
          AND aa.revoked_at IS NULL AND ca.revoked_at IS NULL
          AND LEAST(a.expires_at,c.expires_at)>UTC_TIMESTAMP(3) FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent tenant claim custody required';
    END IF;
END$$
DELIMITER ;
