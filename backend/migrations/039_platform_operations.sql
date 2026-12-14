-- A1, A3-B, A7–A11. Append-only proposals and votes. Grants, deployment
-- configuration, demo data and old consents are deliberately not seeded here.
CREATE TABLE plat_ops_change (
    change_id BIGINT UNSIGNED PRIMARY KEY,
    area VARCHAR(8) NOT NULL,
    subject_key VARCHAR(96) NOT NULL,
    revision BIGINT UNSIGNED NOT NULL,
    maker BIGINT UNSIGNED NOT NULL,
    maker_revision BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED,
    maker_person BINARY(32) NOT NULL,
    proof_digest BINARY(32) NOT NULL UNIQUE,
    body TEXT NOT NULL,
    digest BINARY(32) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY ux_ops_proposal(change_id,area,subject_key,revision,maker,digest),
    KEY ix_ops_queue(area,created_at),
    FOREIGN KEY(maker) REFERENCES plat_web_admin(actor),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    CHECK ((area IN ('A3-B','A7','A8'))=(club_id IS NOT NULL)),
    CHECK (area<>'A3-B' OR club_id=1),
    CHECK(area IN ('A1','A3-B','A7','A8','A9','A10','A11')),
    CHECK(revision>0 AND maker_revision>0 AND JSON_VALID(body))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plat_ops_vote (
    change_id BIGINT UNSIGNED PRIMARY KEY,
    area VARCHAR(8) NOT NULL,
    subject_key VARCHAR(96) NOT NULL,
    revision BIGINT UNSIGNED NOT NULL,
    maker BIGINT UNSIGNED NOT NULL,
    digest BINARY(32) NOT NULL,
    checker BIGINT UNSIGNED NOT NULL,
    proof_digest BINARY(32) NOT NULL UNIQUE,
    allowed TINYINT UNSIGNED NOT NULL,
    published BIGINT UNSIGNED GENERATED ALWAYS AS (IF(allowed=1,revision,NULL)) STORED,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY ux_ops_release(area,subject_key,published),
    FOREIGN KEY(checker) REFERENCES plat_web_admin(actor),
    FOREIGN KEY(change_id,area,subject_key,revision,maker,digest)
        REFERENCES plat_ops_change(change_id,area,subject_key,revision,maker,digest),
    CHECK(maker<>checker AND allowed IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER plat_ops_change_lock BEFORE UPDATE ON plat_ops_change FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable operations request';
CREATE TRIGGER plat_ops_change_keep BEFORE DELETE ON plat_ops_change FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable operations request';
CREATE TRIGGER plat_ops_vote_lock BEFORE UPDATE ON plat_ops_vote FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable operations decision';
CREATE TRIGGER plat_ops_vote_keep BEFORE DELETE ON plat_ops_vote FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable operations decision';

DELIMITER $$
CREATE TRIGGER plat_ops_check_independent BEFORE INSERT ON plat_ops_vote FOR EACH ROW
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM plat_ops_change c
          JOIN plat_web_admin m ON m.actor=c.maker AND m.enabled=1 AND m.revision=c.maker_revision
          JOIN plat_web_admin r ON r.actor=NEW.checker AND r.enabled=1 AND r.actor<>m.actor
          JOIN gov_operator gm ON gm.actor=m.actor AND gm.person_digest=c.maker_person AND gm.revoked_at IS NULL
          JOIN gov_operator gr ON gr.actor=r.actor AND gr.person_digest<>gm.person_digest AND gr.revoked_at IS NULL
          JOIN usr_account um ON um.user_id=gm.actor AND um.account_status='ACTIVE'
             AND um.age_status='ADULT_VERIFIED' AND UNHEX(um.id_card_hash)=gm.person_digest
          JOIN usr_account ur ON ur.user_id=gr.actor AND ur.account_status='ACTIVE'
             AND ur.age_status='ADULT_VERIFIED' AND UNHEX(ur.id_card_hash)=gr.person_digest
        WHERE c.change_id=NEW.change_id AND c.maker=NEW.maker
          AND c.created_at>UTC_TIMESTAMP(3)-INTERVAL 1 DAY FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 two live independent operators required';
    END IF;
END$$
DELIMITER ;
