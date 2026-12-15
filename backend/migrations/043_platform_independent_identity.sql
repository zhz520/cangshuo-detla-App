-- Legacy accounts retain their actor, roles, and governance identity.
-- Db.id() excludes the reserved independent actor, Long.MAX_VALUE.
ALTER TABLE plat_web_admin
    ADD identity_source ENUM('LEGACY_GOVERNANCE','INDEPENDENT')
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'LEGACY_GOVERNANCE',
    ADD legacy_governance_actor BIGINT UNSIGNED GENERATED ALWAYS AS
        (CASE WHEN identity_source='LEGACY_GOVERNANCE' THEN actor ELSE NULL END) STORED,
    ADD CONSTRAINT fk_web_admin_legacy_governance
        FOREIGN KEY(legacy_governance_actor) REFERENCES gov_operator(actor),
    ADD CONSTRAINT ck_web_admin_actor_namespace CHECK
        ((identity_source='LEGACY_GOVERNANCE' AND actor BETWEEN 1 AND 9223372036854775806)
         OR (identity_source='INDEPENDENT' AND actor=9223372036854775807)),
    ADD CONSTRAINT ck_web_admin_independent_roles CHECK
        (identity_source<>'INDEPENDENT' OR JSON_CONTAINS(
            JSON_ARRAY('OPERATIONS_READER','FINANCE_READER','AUDITOR','BASIC_ADMIN_DRAFT'),roles_json));

CREATE TABLE plat_web_bootstrap_guard (
    guard_id TINYINT UNSIGNED PRIMARY KEY,
    consumed_at DATETIME(3),
    CHECK(guard_id=1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO plat_web_bootstrap_guard(guard_id,consumed_at)
SELECT 1,IF(EXISTS(SELECT 1 FROM plat_web_admin),UTC_TIMESTAMP(3),NULL);

-- Non-effective copy drafts have no approval, version gate, rollout or publication state.
CREATE TABLE plat_web_config_draft (
    draft_id BIGINT UNSIGNED PRIMARY KEY,
    author BIGINT UNSIGNED NOT NULL CHECK(author=9223372036854775807),
    client ENUM('APP_ANDROID','APP_IOS','APP_HARMONY') CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    notes VARCHAR(600) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY ix_web_config_draft_author(author,created_at,draft_id),
    FOREIGN KEY(author) REFERENCES plat_web_admin(actor),
    CHECK(CHAR_LENGTH(TRIM(notes)) BETWEEN 1 AND 600)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER web_bootstrap_guard_no_delete BEFORE DELETE ON plat_web_bootstrap_guard FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform bootstrap guard';
CREATE TRIGGER web_config_draft_no_update BEFORE UPDATE ON plat_web_config_draft FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform copy draft';
CREATE TRIGGER web_config_draft_no_delete BEFORE DELETE ON plat_web_config_draft FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform copy draft';

DELIMITER $$
CREATE TRIGGER web_admin_identity_source_lock BEFORE UPDATE ON plat_web_admin FOR EACH ROW
FOLLOWS web_admin_revision
BEGIN
    IF NEW.identity_source<>OLD.identity_source THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform identity source';
    END IF;
END$$
CREATE TRIGGER web_bootstrap_guard_once BEFORE UPDATE ON plat_web_bootstrap_guard FOR EACH ROW
BEGIN
    IF OLD.guard_id<>NEW.guard_id OR OLD.consumed_at IS NOT NULL OR NEW.consumed_at IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform bootstrap guard';
    END IF;
END$$
DELIMITER ;

-- Keep the original direct legacy FK until the replacement and every other object exist.
ALTER TABLE plat_web_admin DROP FOREIGN KEY plat_web_admin_ibfk_1;
