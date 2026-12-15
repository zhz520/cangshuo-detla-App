-- An independent Web review is never a legacy governance grant. A document-only
-- decision is terminal and cannot subsequently authorize a receiver change.
CREATE TABLE pcf_activation_review (
    decision_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    config_version BIGINT UNSIGNED NOT NULL,
    maker BIGINT UNSIGNED NOT NULL,
    maker_revision BIGINT UNSIGNED NOT NULL,
    checker BIGINT UNSIGNED NOT NULL,
    checker_revision BIGINT UNSIGNED NOT NULL,
    outcome ENUM('REVIEWED_INACTIVE','REJECTED','SANDBOX_ACTIVE') NOT NULL,
    scope_digest BINARY(32) NOT NULL,
    observation_serial BIGINT UNSIGNED NULL,
    reason VARCHAR(240) NOT NULL,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE(club_id,config_version),
    UNIQUE(club_id,config_version,decision_id),
    FOREIGN KEY(club_id,config_version) REFERENCES plat_lc_payment_draft(club_id,config_version),
    FOREIGN KEY(maker,maker_revision) REFERENCES plat_web_custody_activation(actor,active_revision),
    FOREIGN KEY(checker,checker_revision) REFERENCES plat_web_custody_activation(actor,active_revision),
    FOREIGN KEY(club_id,config_version,observation_serial) REFERENCES lab_ps_observation(club_id,config_version,serial_no),
    CHECK(maker<>checker AND (outcome='SANDBOX_ACTIVE')=(observation_serial IS NOT NULL)),
    CHECK(CHAR_LENGTH(TRIM(reason)) BETWEEN 2 AND 240)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER pcf_activation_review_update BEFORE UPDATE ON pcf_activation_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_activation_review_delete BEFORE DELETE ON pcf_activation_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';

-- Existing rows retain their V034 FK semantics. Only a true local sandbox
-- activation may join the common receiver history; never a provisional approval.
ALTER TABLE ps_activation
    ADD COLUMN pcf_web TINYINT UNSIGNED NOT NULL DEFAULT 0 CHECK(pcf_web IN (0,1)),
    ADD COLUMN pcf_direct_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(pcf_web=0,decision_id,NULL)) STORED,
    ADD COLUMN pcf_web_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(pcf_web=1,decision_id,NULL)) STORED,
    ADD CONSTRAINT pcf_activation_direct FOREIGN KEY(club_id,pcf_direct_id)
        REFERENCES gov_decision(club_id,decision_id),
    ADD CONSTRAINT pcf_activation_web FOREIGN KEY(club_id,config_version,pcf_web_id)
        REFERENCES pcf_activation_review(club_id,config_version,decision_id);

DELIMITER $$
CREATE TRIGGER pcf_activation_authority BEFORE INSERT ON pcf_activation_review FOR EACH ROW
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM plat_lc_payment_draft d
        JOIN pay_config_version v USING(club_id,channel,config_version)
        JOIN plat_web_admin a ON a.actor=d.maker AND a.revision=d.maker_revision
        JOIN plat_web_admin b ON b.actor=NEW.checker AND b.revision=NEW.checker_revision
        JOIN plat_web_custody_subject m ON m.actor=a.actor
        JOIN plat_web_custody_subject c ON c.actor=b.actor AND c.subject_digest<>m.subject_digest
        WHERE d.club_id=NEW.club_id AND d.config_version=NEW.config_version
          AND d.channel='WECHAT_ISV_PS' AND d.maker=NEW.maker AND d.maker_revision=NEW.maker_revision
          AND d.scope_digest=NEW.scope_digest AND d.created_at<=UTC_TIMESTAMP(3)
          AND d.created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR
          AND v.state='DRAFT' AND v.operator_id=d.maker AND v.is_verified=0 AND v.reviewer_id IS NULL
          AND a.enabled=1 AND b.enabled=1 AND a.must_rotate=0 AND b.must_rotate=0
          AND a.retired_at IS NULL AND b.retired_at IS NULL
          AND a.identity_source='INDEPENDENT' AND b.identity_source='INDEPENDENT'
          AND JSON_OVERLAPS(a.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER'))
          AND JSON_OVERLAPS(b.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_CHECKER'))
          AND NOT EXISTS(SELECT 1 FROM plat_web_delegation p WHERE p.action_code IN ('CREATE','RESET')
            AND ((p.subject=a.actor AND p.controller=b.actor) OR (p.subject=b.actor AND p.controller=a.actor)))
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 invalid platform payment review';
    END IF;
    IF NEW.outcome='SANDBOX_ACTIVE' AND (DATABASE() NOT REGEXP '_(test|dev)$' OR NOT EXISTS (
        SELECT 1 FROM lab_ps_observation o WHERE o.club_id=NEW.club_id AND o.config_version=NEW.config_version
          AND o.serial_no=NEW.observation_serial AND o.authorized=1 AND o.ceiling_bps BETWEEN 1 AND 10000
          AND o.valid_until_s>UNIX_TIMESTAMP() AND o.observed_s>UNIX_TIMESTAMP()-900 AND o.observed_s<=UNIX_TIMESTAMP()
          AND NOT EXISTS(SELECT 1 FROM lab_ps_observation n WHERE n.club_id=o.club_id
            AND n.config_version=o.config_version AND n.serial_no>o.serial_no)
    )) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40203 activation requires current sandbox authorization';
    END IF;
END$$

CREATE TRIGGER pcf_receiver_guard BEFORE INSERT ON ps_activation FOR EACH ROW
BEGIN
    IF NEW.pcf_web=0 AND EXISTS (
        SELECT 1 FROM plat_lc_payment_draft d WHERE d.club_id=NEW.club_id AND d.config_version=NEW.config_version
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 web draft requires web authorization';
    END IF;
    IF NEW.pcf_web=1 AND NOT EXISTS(
        SELECT 1 FROM pcf_activation_review r
          JOIN pay_config_version v USING(club_id,config_version)
        WHERE r.club_id=NEW.club_id AND r.config_version=NEW.config_version AND r.decision_id=NEW.decision_id
          AND v.channel=NEW.channel AND BINARY v.receiver_ref=NEW.receiver_ref AND v.state='DRAFT'
          AND r.outcome='SANDBOX_ACTIVE'
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 review does not activate receiver';
    END IF;
END$$

DROP TRIGGER ps_config_lock$$
CREATE TRIGGER ps_config_lock BEFORE UPDATE ON pay_config_version FOR EACH ROW
BEGIN
    IF OLD.club_id<>NEW.club_id OR OLD.config_version<>NEW.config_version OR BINARY OLD.channel<>BINARY NEW.channel
       OR BINARY OLD.receiver_ref<>BINARY NEW.receiver_ref OR BINARY OLD.app_ref<>BINARY NEW.app_ref
       OR BINARY OLD.credential_ref<>BINARY NEW.credential_ref OR BINARY OLD.evidence_ref<>BINARY NEW.evidence_ref
       OR OLD.operator_id<>NEW.operator_id THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 immutable configuration and independent activation required';
    END IF;
    IF OLD.is_verified=0 THEN
        IF OLD.state<>'DRAFT' THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 rejected configuration is terminal';
        ELSEIF EXISTS (SELECT 1 FROM plat_lc_payment_draft d WHERE d.club_id=OLD.club_id
            AND d.config_version=OLD.config_version AND d.channel=OLD.channel) THEN
            IF NOT EXISTS (
                SELECT 1 FROM pcf_activation_review r
                LEFT JOIN ps_activation x ON x.club_id=r.club_id AND x.config_version=r.config_version
                WHERE r.club_id=OLD.club_id AND r.config_version=OLD.config_version AND r.maker=OLD.operator_id
                  AND r.checker=NEW.reviewer_id AND OLD.reviewer_id IS NULL
                  AND ((r.outcome='REJECTED' AND NEW.state='REJECTED' AND NEW.is_verified=0 AND x.decision_id IS NULL)
                    OR (r.outcome='SANDBOX_ACTIVE' AND NEW.state='ACTIVE' AND NEW.is_verified=1
                      AND x.pcf_web=1 AND x.decision_id=r.decision_id AND x.receiver_ref=BINARY OLD.receiver_ref))
            ) THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent platform activation required';
            END IF;
        ELSEIF NEW.state<>'ACTIVE' OR NEW.is_verified<>1 OR NOT EXISTS (
            SELECT 1 FROM ps_activation x JOIN gov_decision d USING(club_id,decision_id)
            JOIN gov_decision first_review ON first_review.club_id=d.club_id
              AND first_review.target_id=d.target_id AND first_review.evidence_digest=d.evidence_digest
            JOIN gov_operator a ON a.actor=first_review.actor
            JOIN gov_operator b ON b.actor=d.actor
            WHERE x.pcf_web=0 AND x.club_id=OLD.club_id AND x.config_version=OLD.config_version
              AND x.receiver_ref=BINARY OLD.receiver_ref AND d.target_id=OLD.config_version
              AND d.operation='ACTIVATE' AND d.actor=NEW.reviewer_id
              AND first_review.operation='PAY_DRAFT' AND first_review.actor=OLD.operator_id
              AND a.revoked_at IS NULL AND b.revoked_at IS NULL AND a.person_digest<>b.person_digest
        ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 immutable configuration and independent activation required';
        END IF;
    END IF;
END$$
DELIMITER ;
ALTER TABLE ps_activation DROP FOREIGN KEY ps_activation_ibfk_2;
