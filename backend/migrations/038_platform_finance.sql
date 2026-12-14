-- A policy is proposed against a pinned prior state. Approval is an append, not a mutable flag.
CREATE TABLE ops_invoice_request (
    request_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    submitted_by BIGINT UNSIGNED NOT NULL,
    period CHAR(7) NOT NULL,
    gross_cents BIGINT NOT NULL,
    discount_cents BIGINT NOT NULL,
    amount_cents BIGINT NOT NULL,
    basis_digest BINARY(32) NOT NULL,
    submitted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (club_id,period,basis_digest),
    FOREIGN KEY (club_id,submitted_by) REFERENCES club_staff(club_id,user_id),
    CHECK (amount_cents>0 AND discount_cents>=0 AND gross_cents=amount_cents+discount_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE ops_proposal (
    proposal_id BIGINT UNSIGNED PRIMARY KEY,
    scope ENUM('FEE','LEVEL','PROMOTER','INVOICE') NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    maker BIGINT UNSIGNED NOT NULL,
    maker_revision BIGINT UNSIGNED NOT NULL,
    prior_digest BINARY(32) NOT NULL,
    terms JSON NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX (scope,target_id,created_at),
    UNIQUE (proposal_id,maker),
    FOREIGN KEY (maker) REFERENCES gov_operator(actor),
    CHECK (target_id>0 OR scope='FEE'),
    CHECK (JSON_TYPE(terms)='OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE ops_review (
    proposal_id BIGINT UNSIGNED PRIMARY KEY,
    maker BIGINT UNSIGNED NOT NULL,
    checker BIGINT UNSIGNED NOT NULL,
    decision ENUM('APPROVED','REJECTED') NOT NULL,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (proposal_id,maker) REFERENCES ops_proposal(proposal_id,maker),
    FOREIGN KEY (checker) REFERENCES gov_operator(actor),
    CHECK (maker<>checker)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER ops_invoice_immutable BEFORE UPDATE ON ops_invoice_request FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable invoice basis';
CREATE TRIGGER ops_invoice_keep BEFORE DELETE ON ops_invoice_request FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable invoice basis';
CREATE TRIGGER ops_change_immutable BEFORE UPDATE ON ops_proposal FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform proposal';
CREATE TRIGGER ops_change_keep BEFORE DELETE ON ops_proposal FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform proposal';
CREATE TRIGGER ops_review_immutable BEFORE UPDATE ON ops_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform review';
CREATE TRIGGER ops_review_keep BEFORE DELETE ON ops_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform review';

DELIMITER $$
CREATE TRIGGER ops_two_people BEFORE INSERT ON ops_review FOR EACH ROW
BEGIN
    IF NOT EXISTS(SELECT 1 FROM ops_proposal p JOIN gov_operator a ON a.actor=p.maker
        JOIN gov_operator b ON b.actor=NEW.checker JOIN usr_account u ON u.user_id=a.actor
        JOIN usr_account v ON v.user_id=b.actor
        WHERE p.proposal_id=NEW.proposal_id AND p.maker=NEW.maker AND a.actor<>b.actor
          AND a.revoked_at IS NULL AND b.revoked_at IS NULL AND a.person_digest<>b.person_digest
          AND u.account_status='ACTIVE' AND v.account_status='ACTIVE'
          AND u.age_status='ADULT_VERIFIED' AND v.age_status='ADULT_VERIFIED'
          AND a.person_digest=UNHEX(u.id_card_hash) AND b.person_digest=UNHEX(v.id_card_hash)
          AND p.created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent current platform review required';
    END IF;
END$$
DELIMITER ;
