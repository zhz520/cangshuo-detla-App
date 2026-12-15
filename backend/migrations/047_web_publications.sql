-- Browser publications use their own immutable history. V039 signatures are never synthesized.
-- No version, update requirement, domain, blacklist or account change is seeded here.
CREATE TABLE plat_web_publication (
    change_id BIGINT UNSIGNED PRIMARY KEY,
    area VARCHAR(8) NOT NULL,
    subject_key VARCHAR(96) NOT NULL,
    seq INT UNSIGNED NOT NULL,
    published INT UNSIGNED,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    body MEDIUMTEXT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY ux_web_sequence(area,subject_key,seq),
    UNIQUE KEY ux_web_published(area,subject_key,published),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    CHECK(seq>0 AND (published IS NULL OR published>0) AND actor_revision>0 AND JSON_VALID(body)),
    CHECK((area='A10' AND subject_key IN ('APP_ANDROID','APP_IOS','APP_HARMONY','H5')) OR
          (area='A11' AND subject_key='AGREEMENT') OR
          (area='A9' AND (subject_key='WORDS' OR subject_key REGEXP '^BLOCK:[0-9a-f]{64}$'))),
    CHECK(published IS NOT NULL OR (area='A10' AND subject_key<>'H5') OR area='A11')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER plat_publication_lock BEFORE UPDATE ON plat_web_publication FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable web publication';
CREATE TRIGGER plat_publication_keep BEFORE DELETE ON plat_web_publication FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable web publication';

-- A browser clearance is not an erasure. It authorizes a separate rechecked execution
-- only for the same, still-pending request and the same immutable consent record.
CREATE TABLE plat_web_closure_clearance (
    request_id BIGINT UNSIGNED PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    consent_digest BINARY(32) NOT NULL,
    cleared_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(request_id,user_id) REFERENCES usr_delete_request(request_id,user_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    CHECK(actor_revision>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER web_clearance_lock BEFORE UPDATE ON plat_web_closure_clearance FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable review';
CREATE TRIGGER web_clearance_keep BEFORE DELETE ON plat_web_closure_clearance FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable review';

-- Mutually exclusive actor namespaces; legacy closure grants still reference the same
-- real operator. A Web operator cannot satisfy a legacy decision or custody join.
ALTER TABLE plat_closure_decision
    MODIFY operator_user_id BIGINT UNSIGNED NULL,
    ADD COLUMN web_actor BIGINT UNSIGNED NULL,
    ADD COLUMN web_revision BIGINT UNSIGNED NULL,
    ADD CONSTRAINT fk_closure_web_actor FOREIGN KEY(web_actor) REFERENCES plat_web_admin(actor),
    ADD UNIQUE KEY ux_closure_web_key(web_actor,key_digest),
    ADD CONSTRAINT ck_closure_actor CHECK (
        (operator_user_id IS NOT NULL AND web_actor IS NULL AND web_revision IS NULL) OR
        (operator_user_id IS NULL AND web_actor IS NOT NULL AND web_revision IS NOT NULL AND web_revision>0)
    );
CREATE TABLE plat_web_erasure_result (
    request_id BIGINT UNSIGNED PRIMARY KEY,
    actor BIGINT UNSIGNED NOT NULL,
    scrubbed_messages INT UNSIGNED NOT NULL,
    erased_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(request_id) REFERENCES plat_closure_decision(request_id),
    FOREIGN KEY(request_id) REFERENCES plat_web_closure_clearance(request_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER web_erasure_result_lock BEFORE UPDATE ON plat_web_erasure_result FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable web erasure result';
CREATE TRIGGER web_erasure_result_keep BEFORE DELETE ON plat_web_erasure_result FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable web erasure result';

DELIMITER $$
CREATE TRIGGER web_terminal_decision BEFORE INSERT ON plat_closure_decision FOR EACH ROW
BEGIN
    IF NEW.web_actor IS NOT NULL AND NOT EXISTS(
        SELECT 1 FROM usr_delete_request r JOIN plat_web_admin a ON a.actor=NEW.web_actor
        WHERE r.request_id=NEW.request_id AND r.state='PENDING'
          AND r.review_after<=NEW.decided_at AND NEW.decided_at<=UTC_TIMESTAMP(3)
          AND a.enabled=1 AND a.identity_source='INDEPENDENT' AND a.revision=NEW.web_revision
          AND a.must_rotate=0 AND a.retired_at IS NULL AND JSON_CONTAINS(a.roles_json,JSON_QUOTE('SUPER_ADMIN'))
          AND (NEW.outcome='REJECTED' OR EXISTS(
            SELECT 1 FROM plat_web_closure_clearance w JOIN usr_delete_consent c USING(request_id,user_id)
             JOIN plat_system_config p ON p.config_key='privacy_version'
             JOIN usr_account u ON u.user_id=w.user_id
            WHERE w.request_id=r.request_id AND w.user_id=r.user_id AND w.actor=a.actor
              AND w.actor_revision=a.revision AND w.consent_digest=c.policy_digest
              AND c.policy_digest=UNHEX(SHA2(p.config_value,256)) AND c.verified_at=r.requested_at
              AND u.account_status='ACTIVE' AND u.updated_at=c.account_updated_at AND u.age_status=c.age_status
              AND w.cleared_at BETWEEN r.review_after AND NEW.decided_at))
        FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 invalid web decision';
    END IF;
END$$
DELIMITER ;

-- Exact V026 conditions, plus the mutually exclusive authenticated Web actor namespace.
DROP TRIGGER closure_request_guard;
DROP TRIGGER closure_account_guard;

DELIMITER $$
CREATE TRIGGER closure_request_guard BEFORE UPDATE ON usr_delete_request FOR EACH ROW
BEGIN
    IF OLD.state<>'PENDING' OR NEW.state='PENDING' OR NEW.request_id<>OLD.request_id OR NEW.user_id<>OLD.user_id
        OR NEW.request_key<>OLD.request_key OR NEW.requested_at<>OLD.requested_at OR NEW.review_after<>OLD.review_after
        OR NEW.closed_at IS NULL OR NEW.closed_at>UTC_TIMESTAMP(3) OR NEW.closed_at<NEW.requested_at
        OR (NEW.state IN ('APPROVED','REJECTED') AND NOT EXISTS (
            SELECT 1 FROM plat_closure_decision d WHERE d.request_id=OLD.request_id AND ((d.operator_user_id IS NOT NULL AND d.operator_user_id<>OLD.user_id)
                  OR (d.operator_user_id IS NULL AND d.web_actor IS NOT NULL AND EXISTS(
                      SELECT 1 FROM plat_web_admin a WHERE a.actor=d.web_actor AND a.identity_source='INDEPENDENT'
                        AND a.revision=d.web_revision AND a.enabled=1 AND a.must_rotate=0 AND a.retired_at IS NULL
                        AND JSON_CONTAINS(a.roles_json,JSON_QUOTE('SUPER_ADMIN')))))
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
              AND ((d.operator_user_id IS NOT NULL AND d.operator_user_id<>OLD.user_id)
                  OR (d.operator_user_id IS NULL AND d.web_actor IS NOT NULL AND EXISTS(
                      SELECT 1 FROM plat_web_admin a WHERE a.actor=d.web_actor AND a.identity_source='INDEPENDENT'
                        AND a.revision=d.web_revision AND a.enabled=1 AND a.must_rotate=0 AND a.retired_at IS NULL
                        AND JSON_CONTAINS(a.roles_json,JSON_QUOTE('SUPER_ADMIN'))))) AND r.closed_at=d.decided_at))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 invalid closed account';
    END IF;
END$$
DELIMITER ;

-- Purpose-limited moderation. Store only a digest and decision; never duplicate private bytes.
CREATE TABLE plat_web_media_review (
    club_id BIGINT UNSIGNED NOT NULL,
    kind ENUM('STORE','CARD') NOT NULL,
    item_id BIGINT UNSIGNED NOT NULL,
    revision_no BIGINT UNSIGNED NOT NULL,
    allowed TINYINT UNSIGNED NOT NULL,
    content_digest BINARY(32) NOT NULL,
    actor BIGINT UNSIGNED NOT NULL,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,kind,item_id,revision_no,allowed),
    KEY ix_review_digest(club_id,allowed,content_digest),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    CHECK(allowed IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER web_media_review_lock BEFORE UPDATE ON plat_web_media_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable media verdict';
CREATE TRIGGER web_media_review_keep BEFORE DELETE ON plat_web_media_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable media verdict';

-- Daily rule signals have no message, identity, contact information or media payload.
CREATE TABLE plat_chat_signal (
    club_id BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    signal_id BIGINT UNSIGNED NOT NULL,
    conversation_id BIGINT UNSIGNED NOT NULL,
    message_id BIGINT UNSIGNED NOT NULL,
    category VARCHAR(24) NOT NULL,
    PRIMARY KEY(club_id,business_day,signal_id),
    UNIQUE KEY ux_risk_message(club_id,conversation_id,message_id),
    FOREIGN KEY(club_id,conversation_id,message_id) REFERENCES chat_message(club_id,conversation_id,message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE plat_chat_handling (
    club_id BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    signal_id BIGINT UNSIGNED NOT NULL,
    disposition ENUM('RESOLVED','DISMISSED','RESTRICTED') NOT NULL,
    actor BIGINT UNSIGNED NOT NULL,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,business_day,signal_id),
    FOREIGN KEY(club_id,business_day,signal_id) REFERENCES plat_chat_signal(club_id,business_day,signal_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER web_chat_handle_lock BEFORE UPDATE ON plat_chat_handling FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable disposition';
CREATE TRIGGER web_chat_handle_keep BEFORE DELETE ON plat_chat_handling FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable disposition';

CREATE TABLE plat_chat_scan (
    club_id BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    sampled INT UNSIGNED NOT NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,business_day),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER web_chat_scan_lock BEFORE UPDATE ON plat_chat_scan FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable daily scan';
CREATE TRIGGER web_chat_scan_keep BEFORE DELETE ON plat_chat_scan FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable daily scan';
CREATE TRIGGER web_chat_signal_lock BEFORE UPDATE ON plat_chat_signal FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable risk event';
CREATE TRIGGER web_chat_signal_keep BEFORE DELETE ON plat_chat_signal FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable risk event';
