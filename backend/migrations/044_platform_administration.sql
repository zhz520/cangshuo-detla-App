-- A12. No seed, grant, bootstrap credential or synthetic App / merchant identity.
-- The V043 first actor remains reserved. Delegates have their own provenance instead of gov_operator FKs.
ALTER TABLE plat_web_admin
    DROP CHECK ck_web_admin_actor_namespace,
    DROP CHECK ck_web_admin_independent_roles,
    ADD must_rotate TINYINT UNSIGNED NOT NULL DEFAULT 0,
    ADD temporary_until DATETIME(3),
    ADD retired_at DATETIME(3),
    ADD CONSTRAINT ck_web_admin_status CHECK
        ((must_rotate=0 AND temporary_until IS NULL OR must_rotate=1 AND temporary_until IS NOT NULL)
         AND (retired_at IS NULL OR enabled=0)),
    ADD CONSTRAINT ck_web_admin_scope CHECK
        ((identity_source='LEGACY_GOVERNANCE' AND actor BETWEEN 1 AND 9223372036854775806
            AND NOT JSON_CONTAINS(roles_json,JSON_QUOTE('SUPER_ADMIN')))
         OR (identity_source='INDEPENDENT' AND actor=9223372036854775807 AND retired_at IS NULL AND must_rotate=0
            AND (JSON_CONTAINS(JSON_ARRAY('OPERATIONS_READER','FINANCE_READER','AUDITOR','BASIC_ADMIN_DRAFT'),roles_json)
                 OR (roles_json=JSON_ARRAY('SUPER_ADMIN') AND enabled=1)))
         OR (identity_source='INDEPENDENT' AND actor BETWEEN 1 AND 9223372036854775806
            AND JSON_CONTAINS(JSON_ARRAY('OPS_MAKER','OPS_CHECKER','FINANCE_MAKER','FINANCE_CHECKER',
                'AUDITOR','OPERATIONS_READER','FINANCE_READER','MODERATION_MAKER','MODERATION_CHECKER',
                'BILLING_MAKER','BILLING_CHECKER','PARTNER_MAKER','PARTNER_CHECKER'),roles_json)));

-- One immutable record per controlling action. No password data, not even a password digest.
CREATE TABLE plat_web_delegation (
    subject BIGINT UNSIGNED NOT NULL,
    subject_revision BIGINT UNSIGNED NOT NULL,
    controller BIGINT UNSIGNED NOT NULL,
    action_code ENUM('CREATE','ACCESS','RESET','RETIRE') CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    roles_json JSON NOT NULL,
    enabled TINYINT UNSIGNED NOT NULL,
    changed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(subject,subject_revision),
    KEY ix_web_controller(controller,subject,action_code),
    FOREIGN KEY(subject) REFERENCES plat_web_admin(actor),
    FOREIGN KEY(controller) REFERENCES plat_web_admin(actor),
    CHECK(subject<>controller AND subject_revision>0 AND enabled IN (0,1)),
    CHECK((subject_revision=1)=(action_code='CREATE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER web_delegation_no_update BEFORE UPDATE ON plat_web_delegation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable delegation evidence';
CREATE TRIGGER web_delegation_no_delete BEFORE DELETE ON plat_web_delegation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable delegation evidence';
CREATE TRIGGER web_identity_no_delete BEFORE DELETE ON plat_web_admin FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='retire platform identities instead';

DELIMITER $$
-- SESSION_USER(), not CURRENT_USER(): triggers run with their DEFINER's privileges.
CREATE TRIGGER web_offline_provenance BEFORE INSERT ON plat_web_audit FOR EACH ROW
BEGIN
    IF NEW.permission_code IN ('OFFLINE-PROMOTE','OFFLINE-FINANCE')
       AND BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 offline local maintenance required';
    END IF;
END$$

CREATE TRIGGER web_super_not_seeded BEFORE INSERT ON plat_web_admin FOR EACH ROW
BEGIN
    IF JSON_CONTAINS(NEW.roles_json,JSON_QUOTE('SUPER_ADMIN'))
       OR (NEW.identity_source='INDEPENDENT' AND NEW.actor<>9223372036854775807 AND NEW.must_rotate<>1) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='platform onboarding required';
    END IF;
END$$

CREATE TRIGGER web_identity_control BEFORE UPDATE ON plat_web_admin FOR EACH ROW
FOLLOWS web_admin_identity_source_lock
BEGIN
    IF OLD.retired_at IS NOT NULL
       OR (OLD.roles_json=JSON_ARRAY('SUPER_ADMIN') AND NEW.roles_json<>OLD.roles_json)
       OR (OLD.must_rotate=1 AND NEW.must_rotate=0 AND NEW.password_hash=OLD.password_hash) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='protected platform identity';
    END IF;
    IF NEW.roles_json=JSON_ARRAY('SUPER_ADMIN') AND OLD.roles_json<>NEW.roles_json AND
       (BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') OR
        NOT EXISTS(SELECT 1 FROM plat_web_audit q WHERE q.actor=OLD.actor AND q.permission_code='OFFLINE-PROMOTE'
           AND q.operation='authorize-first-admin' AND q.resource_id='platform-first-admin' AND q.outcome='OK')) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='offline first administrator authorization required';
    END IF;
END$$
DELIMITER ;

-- A financial mandate is NOT an assignable role. A verified opaque subject binds exactly one independent actor.
-- A new challenge is needed after any credential/access revision. No raw subject, code or password is retained.
CREATE TABLE plat_web_custody_subject (
    actor BIGINT UNSIGNED PRIMARY KEY,
    subject_digest BINARY(32) NOT NULL UNIQUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE plat_web_custody_challenge (
    actor BIGINT UNSIGNED NOT NULL,
    issued_revision BIGINT UNSIGNED NOT NULL,
    commitment BINARY(32) NOT NULL UNIQUE,
    issued_at DATETIME(3) NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    PRIMARY KEY(actor,issued_revision),
    FOREIGN KEY(actor) REFERENCES plat_web_custody_subject(actor),
    CHECK(issued_revision>0 AND expires_at>issued_at AND expires_at<=issued_at+INTERVAL 15 MINUTE)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE plat_web_custody_activation (
    actor BIGINT UNSIGNED NOT NULL,
    issued_revision BIGINT UNSIGNED NOT NULL,
    active_revision BIGINT UNSIGNED NOT NULL,
    response_digest BINARY(32) NOT NULL UNIQUE,
    activated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(actor,active_revision),
    FOREIGN KEY(actor,issued_revision) REFERENCES plat_web_custody_challenge(actor,issued_revision),
    CHECK(active_revision=issued_revision+1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER web_custody_subject_no_update BEFORE UPDATE ON plat_web_custody_subject FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable custody evidence';
CREATE TRIGGER web_custody_subject_no_delete BEFORE DELETE ON plat_web_custody_subject FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable custody evidence';
CREATE TRIGGER web_custody_challenge_no_update BEFORE UPDATE ON plat_web_custody_challenge FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable custody evidence';
CREATE TRIGGER web_custody_challenge_no_delete BEFORE DELETE ON plat_web_custody_challenge FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable custody evidence';
CREATE TRIGGER web_custody_activation_no_update BEFORE UPDATE ON plat_web_custody_activation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable custody evidence';
CREATE TRIGGER web_custody_activation_no_delete BEFORE DELETE ON plat_web_custody_activation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable custody evidence';

DELIMITER $$
CREATE TRIGGER web_custody_subject_local BEFORE INSERT ON plat_web_custody_subject FOR EACH ROW
BEGIN
    IF BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent local custody required';
    END IF;
END$$
CREATE TRIGGER web_custody_challenge_local BEFORE INSERT ON plat_web_custody_challenge FOR EACH ROW
BEGIN
    IF BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') OR NOT EXISTS(
        SELECT 1 FROM plat_web_admin a
        WHERE a.actor=NEW.actor AND a.revision=NEW.issued_revision AND a.enabled=1 AND a.retired_at IS NULL
          AND a.must_rotate=0 AND a.identity_source='INDEPENDENT'
          AND JSON_OVERLAPS(a.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','FINANCE_CHECKER',
            'PARTNER_MAKER','PARTNER_CHECKER','BILLING_MAKER','BILLING_CHECKER'))
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent local custody required';
    END IF;
    SET NEW.issued_at=UTC_TIMESTAMP(3), NEW.expires_at=UTC_TIMESTAMP(3)+INTERVAL 15 MINUTE;
END$$
CREATE TRIGGER web_custody_activation_check BEFORE INSERT ON plat_web_custody_activation FOR EACH ROW
BEGIN
    IF NOT EXISTS(
        SELECT 1 FROM plat_web_custody_challenge c
        JOIN plat_web_admin a ON a.actor=c.actor AND a.revision=NEW.active_revision
        WHERE c.actor=NEW.actor AND c.issued_revision=NEW.issued_revision
          AND c.expires_at>UTC_TIMESTAMP(3) AND c.issued_at<=UTC_TIMESTAMP(3)
          AND c.commitment=UNHEX(SHA2(NEW.response_digest,256))
          AND a.identity_source='INDEPENDENT' AND a.enabled=1 AND a.retired_at IS NULL AND a.must_rotate=0
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent receipt required';
    END IF;
    SET NEW.activated_at=UTC_TIMESTAMP(3);
END$$
DELIMITER ;
