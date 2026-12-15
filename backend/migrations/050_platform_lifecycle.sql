-- V050. Keep signed lab decisions separate from independently authenticated browser actions.
-- No user/role grants, activation or sample data. Existing receipt rows keep their gov_operator FK.
ALTER TABLE club_tenant
    ADD profile_text VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '',
    ADD logo_media_id BIGINT UNSIGNED NULL,
    ADD lifecycle_revision BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ADD CONSTRAINT fk_lc_logo FOREIGN KEY(club_id,logo_media_id) REFERENCES media_file(club_id,media_id);

ALTER TABLE merchant_payment_change_receipt
    MODIFY handled_by BIGINT UNSIGNED NULL,
    ADD platform_handler BIGINT UNSIGNED NULL,
    ADD FOREIGN KEY(platform_handler) REFERENCES plat_web_admin(actor),
    ADD CONSTRAINT ck_lc_receipt_origin CHECK ((handled_by IS NULL)<>(platform_handler IS NULL));

CREATE TABLE plat_lc_payment_draft (
    club_id BIGINT UNSIGNED NOT NULL,
    channel VARCHAR(24) NOT NULL DEFAULT 'WECHAT_ISV_PS',
    config_version BIGINT UNSIGNED NOT NULL,
    maker BIGINT UNSIGNED NOT NULL,
    maker_revision BIGINT UNSIGNED NOT NULL,
    scope_digest BINARY(32) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,config_version),
    FOREIGN KEY(club_id,channel,config_version) REFERENCES pay_config_version(club_id,channel,config_version),
    FOREIGN KEY(maker) REFERENCES plat_web_admin(actor),
    CHECK(channel='WECHAT_ISV_PS' AND maker_revision>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Private bridge between provider-verified person evidence and the same opaque
-- subject namespace used by independently accredited platform custodians.
-- Do not populate from browser data, a nickname or equal numeric account ids.
CREATE TABLE plat_lc_person_subject (
    person_ref BINARY(32) PRIMARY KEY,
    subject_digest BINARY(32) NOT NULL UNIQUE,
    revoked_at DATETIME(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plat_lc_screening (
    screening_id BIGINT UNSIGNED PRIMARY KEY,
    application_id BIGINT UNSIGNED NOT NULL,
    request_mac BINARY(32) NOT NULL,
    purpose ENUM('OPEN','TRANSFER') NOT NULL,
    target_club BIGINT UNSIGNED,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    snapshot_digest BINARY(32) NOT NULL,
    evidence_digest BINARY(32) NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    screened_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY ix_lc_screen(application_id,snapshot_digest,screened_at),
    FOREIGN KEY(application_id) REFERENCES usr_merchant_intake(application_id),
    FOREIGN KEY(target_club) REFERENCES club_tenant(club_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    CHECK((purpose='TRANSFER')=(target_club IS NOT NULL) AND actor_revision>0 AND expires_at>screened_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- A platform intake does not stand in for a shop owner's authenticated request.
CREATE TABLE plat_lc_runoff_ticket (
    club_id BIGINT UNSIGNED PRIMARY KEY,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    reason_cipher TEXT NOT NULL,
    requested_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    CHECK(actor_revision>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- No plaintext applicant PII, credential or evidence bytes in receipts. Rejection reason is encrypted.
CREATE TABLE plat_lc_review (
    application_id BIGINT UNSIGNED PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    request_mac BINARY(32) NOT NULL,
    purpose ENUM('OPEN','TRANSFER','REJECT') NOT NULL,
    club_id BIGINT UNSIGNED,
    previous_owner_id BIGINT UNSIGNED,
    previous_club_revision BIGINT UNSIGNED,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    screening_id BIGINT UNSIGNED,
    snapshot_digest BINARY(32) NOT NULL,
    evidence_digest BINARY(32),
    license_digest BINARY(32),
    service_digest BINARY(32),
    mandate_digest BINARY(32),
    expires_at DATETIME(3),
    reason_cipher TEXT,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(application_id,user_id) REFERENCES usr_merchant_intake(application_id,user_id),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    FOREIGN KEY(screening_id) REFERENCES plat_lc_screening(screening_id),
    CHECK(actor_revision>0 AND (purpose='REJECT')=(screening_id IS NULL)),
    CHECK((purpose='TRANSFER')=(previous_owner_id IS NOT NULL) AND
          (previous_owner_id IS NULL)=(previous_club_revision IS NULL) AND
          (previous_owner_id IS NULL OR previous_owner_id<>user_id)),
    CHECK((purpose='REJECT' AND reason_cipher IS NOT NULL AND club_id IS NULL AND evidence_digest IS NULL)
        OR (purpose IN ('OPEN','TRANSFER') AND club_id>1 AND club_id IS NOT NULL AND reason_cipher IS NULL
           AND evidence_digest IS NOT NULL AND license_digest IS NOT NULL AND service_digest IS NOT NULL
           AND expires_at IS NOT NULL AND expires_at>decided_at))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- A request names the actual tenant owner as the subject, not as the platform operator.
-- Every final decision must point at an immutable, current inspection of this exact run-off request.
CREATE TABLE plat_lc_runoff (
    issue_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    purpose ENUM('START','CHECK','CLOSE') NOT NULL,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    request_digest BINARY(32) NOT NULL,
    snapshot_digest BINARY(32) NOT NULL,
    checked_issue BIGINT UNSIGNED,
    idempotency_digest BINARY(32) NOT NULL,
    issued_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    final_club BIGINT UNSIGNED GENERATED ALWAYS AS (IF(purpose='CLOSE',club_id,NULL)) STORED,
    UNIQUE(final_club),
    UNIQUE(actor,idempotency_digest),
    UNIQUE(club_id,issue_id),
    KEY ix_lc_runoff(club_id,purpose,issued_at),
    FOREIGN KEY(club_id) REFERENCES gov_close_request(club_id),
    FOREIGN KEY(club_id,checked_issue) REFERENCES plat_lc_runoff(club_id,issue_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    CHECK(actor_revision>0 AND purpose<>'START' AND (purpose='CLOSE')=(checked_issue IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER lc_person_insert BEFORE INSERT ON plat_lc_person_subject FOR EACH ROW
BEGIN
    IF BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') OR NEW.revoked_at IS NOT NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent local identity evidence required';
    END IF;
END$$
CREATE TRIGGER lc_person_update BEFORE UPDATE ON plat_lc_person_subject FOR EACH ROW
BEGIN
    IF BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') OR OLD.revoked_at IS NOT NULL
        OR NEW.revoked_at IS NULL OR NEW.person_ref<>OLD.person_ref OR NEW.subject_digest<>OLD.subject_digest THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 immutable independent identity evidence';
    END IF;
    SET NEW.revoked_at=UTC_TIMESTAMP(3);
END$$
DELIMITER ;

CREATE TRIGGER lc_person_delete BEFORE DELETE ON plat_lc_person_subject FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable independent identity evidence';
CREATE TRIGGER lc_screening_update BEFORE UPDATE ON plat_lc_screening FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform screening';
CREATE TRIGGER lc_screening_delete BEFORE DELETE ON plat_lc_screening FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform screening';
CREATE TRIGGER lc_runoff_ticket_update BEFORE UPDATE ON plat_lc_runoff_ticket FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform runoff ticket';
CREATE TRIGGER lc_runoff_ticket_delete BEFORE DELETE ON plat_lc_runoff_ticket FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform runoff ticket';

CREATE TRIGGER lc_payment_draft_update BEFORE UPDATE ON plat_lc_payment_draft FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform payment_draft';
CREATE TRIGGER lc_payment_draft_delete BEFORE DELETE ON plat_lc_payment_draft FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform payment_draft';
CREATE TRIGGER lc_review_update BEFORE UPDATE ON plat_lc_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform review';
CREATE TRIGGER lc_review_delete BEFORE DELETE ON plat_lc_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform review';
CREATE TRIGGER lc_runoff_update BEFORE UPDATE ON plat_lc_runoff FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform runoff';
CREATE TRIGGER lc_runoff_delete BEFORE DELETE ON plat_lc_runoff FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform runoff';

DROP TRIGGER gov_intake_guard;
DROP TRIGGER gov_terminal_guard;
DELIMITER $$
CREATE TRIGGER lc_transfer_interest_guard BEFORE INSERT ON plat_lc_review FOR EACH ROW
BEGIN
    IF NEW.purpose='TRANSFER' AND NOT EXISTS(
        SELECT 1 FROM club_tenant t JOIN usr_account u ON u.user_id=t.owner_user_id
        JOIN plat_lc_screening b ON b.screening_id=NEW.screening_id AND b.target_club=t.club_id
        JOIN plat_web_custody_subject m ON m.actor=b.actor
        JOIN plat_web_custody_subject f ON f.actor=NEW.actor
        JOIN plat_lc_person_subject outgoing ON outgoing.person_ref=
            UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(u.id_card_hash)),256))
        WHERE t.club_id=NEW.club_id AND t.owner_user_id=NEW.previous_owner_id AND t.owner_user_id<>NEW.user_id
          AND t.lifecycle_revision=NEW.previous_club_revision AND t.club_status='ACTIVE'
          AND t.is_official_demo=0 AND t.wechat_pay_enabled=0
          AND b.application_id=NEW.application_id AND b.request_mac=NEW.request_mac AND b.purpose='TRANSFER'
          AND b.snapshot_digest=NEW.snapshot_digest AND b.evidence_digest=NEW.evidence_digest
          AND u.age_status='ADULT_VERIFIED' AND u.account_status='ACTIVE'
          AND outgoing.revoked_at IS NULL AND outgoing.subject_digest NOT IN (m.subject_digest,f.subject_digest)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent transfer review required';
    END IF;
END$$

CREATE TRIGGER gov_intake_guard BEFORE UPDATE ON usr_merchant_intake FOR EACH ROW
BEGIN
    IF NEW.application_id<>OLD.application_id OR NEW.user_id<>OLD.user_id OR NEW.request_mac<>OLD.request_mac
       OR NEW.service_sha256<>OLD.service_sha256 OR NOT(NEW.mandate_sha256<=>OLD.mandate_sha256)
       OR NEW.declared_delegate<>OLD.declared_delegate THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable intake';
    END IF;
    IF OLD.state<>'PENDING_IDENTITY' THEN
        -- Legacy terminal rows permit exactly one deterministic, account-specific PII reduction.
        IF NEW.state<>OLD.state OR NEW.submitted_at<>OLD.submitted_at OR NEW.expires_at<>OLD.expires_at
           OR NOT(NEW.closed_at<=>OLD.closed_at)
           OR NEW.request_key<>IF(LEFT(OLD.request_key,1)=0x00,OLD.request_key,CONCAT(0x00,UNHEX(SHA2(OLD.request_key,256))))
           OR NOT(NEW.withdraw_key<=>IF(LEFT(OLD.withdraw_key,1)=0x00,OLD.withdraw_key,CONCAT(0x00,UNHEX(SHA2(OLD.withdraw_key,256)))))
           OR NOT EXISTS(SELECT 1 FROM usr_account u JOIN usr_delete_request r USING(user_id)
              JOIN plat_closure_decision d USING(request_id) WHERE u.user_id=OLD.user_id AND u.account_status='DELETED'
                AND r.state='APPROVED' AND d.outcome='APPROVED' AND d.decided_at=r.closed_at) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable terminal intake';
        END IF;
    ELSE
        IF NEW.request_key<>OLD.request_key OR (NEW.state='PENDING_IDENTITY' AND
              (BINARY NEW.subject_cipher<>BINARY OLD.subject_cipher OR NOT(NEW.promoter_id<=>OLD.promoter_id)
               OR NOT(NEW.source_club_id<=>OLD.source_club_id)))
           OR (NEW.state IN ('OPENED','REJECTED') AND (OLD.expires_at<=UTC_TIMESTAMP(3) OR NOT EXISTS (
              SELECT 1 FROM gov_decision d WHERE d.target_id=OLD.application_id
                AND d.operation=IF(NEW.state='OPENED','OPEN','REJECT') AND d.actor<>OLD.user_id)
              AND NOT EXISTS (
                SELECT 1 FROM plat_lc_review w JOIN plat_web_admin a ON a.actor=w.actor
                WHERE w.application_id=OLD.application_id AND w.user_id=OLD.user_id
                  AND w.request_mac=OLD.request_mac AND a.revision=w.actor_revision
                  AND a.identity_source='INDEPENDENT' AND a.enabled=1 AND a.must_rotate=0 AND a.retired_at IS NULL
                  AND w.decided_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE AND UTC_TIMESTAMP(3)
                  AND ((w.purpose='REJECT' AND NEW.state='REJECTED'
                    AND (a.roles_json=JSON_ARRAY('SUPER_ADMIN') OR JSON_CONTAINS(a.roles_json,JSON_QUOTE('FINANCE_MAKER'))))
                    OR (NEW.state='OPENED' AND w.purpose IN ('OPEN','TRANSFER') AND w.expires_at>UTC_TIMESTAMP(3)
                      AND (a.roles_json=JSON_ARRAY('SUPER_ADMIN') OR
                        (w.purpose='OPEN' AND JSON_CONTAINS(a.roles_json,JSON_QUOTE('FINANCE_CHECKER'))))
                      AND EXISTS(
                        SELECT 1 FROM plat_lc_screening b
                        JOIN plat_web_admin x ON x.actor=b.actor AND x.revision=b.actor_revision
                        JOIN plat_web_custody_activation p ON p.actor=x.actor AND p.active_revision=x.revision
                        JOIN plat_web_custody_activation q ON q.actor=a.actor AND q.active_revision=a.revision
                        JOIN plat_web_custody_subject ps ON ps.actor=x.actor
                        JOIN plat_web_custody_subject qs ON qs.actor=a.actor
                        WHERE b.screening_id=w.screening_id AND b.application_id=w.application_id
                          AND b.request_mac=w.request_mac AND b.purpose=w.purpose
                          AND (b.target_club<=>IF(w.purpose='TRANSFER',w.club_id,NULL))
                          AND b.evidence_digest=w.evidence_digest AND b.snapshot_digest=w.snapshot_digest
                          AND b.expires_at=w.expires_at AND b.screened_at BETWEEN w.decided_at-INTERVAL 15 MINUTE AND w.decided_at
                          AND x.actor<>a.actor AND ps.subject_digest<>qs.subject_digest
                          AND x.identity_source='INDEPENDENT' AND x.enabled=1 AND x.must_rotate=0 AND x.retired_at IS NULL
                          AND (x.roles_json=JSON_ARRAY('SUPER_ADMIN') OR JSON_CONTAINS(x.roles_json,JSON_QUOTE('FINANCE_MAKER')))
                          AND NOT EXISTS (SELECT 1 FROM plat_web_delegation z WHERE z.action_code IN ('CREATE','RESET')
                            AND ((z.subject=x.actor AND z.controller=a.actor) OR (z.subject=a.actor AND z.controller=x.actor)))
                      )
                      AND EXISTS(
                        SELECT 1 FROM club_tenant t JOIN usr_account u ON t.owner_user_id=u.user_id
                        JOIN gov_proof k ON k.user_id=u.user_id AND k.application_id=w.application_id AND k.stage='LICENSE'
                        JOIN gov_proof s ON s.user_id=u.user_id AND s.application_id=w.application_id AND s.stage='SERVICE'
                        LEFT JOIN gov_proof m ON m.user_id=u.user_id AND m.application_id=w.application_id AND m.stage='MANDATE'
                        JOIN plat_lc_screening b ON b.screening_id=w.screening_id
                        JOIN plat_web_custody_subject mover ON mover.actor=b.actor
                        JOIN plat_web_custody_subject finisher ON finisher.actor=w.actor
                        JOIN plat_lc_person_subject applicant ON applicant.person_ref=
                            UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(HEX(k.person_digest))),256))
                        JOIN plat_lc_person_subject principal ON principal.person_ref=
                            UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(HEX(k.principal_digest))),256))
                        WHERE t.club_id=w.club_id
                          AND applicant.revoked_at IS NULL AND principal.revoked_at IS NULL
                          AND applicant.subject_digest NOT IN (mover.subject_digest,finisher.subject_digest)
                          AND principal.subject_digest NOT IN (mover.subject_digest,finisher.subject_digest)
                          AND (OLD.promoter_id IS NULL OR EXISTS(
                            SELECT 1 FROM plat_promoter promo JOIN usr_account ac USING(user_id)
                            JOIN plat_lc_person_subject ps ON ps.person_ref=
                              UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(ac.id_card_hash)),256))
                            WHERE promo.promoter_id=OLD.promoter_id
                              AND ps.revoked_at IS NULL AND ps.subject_digest NOT IN (mover.subject_digest,finisher.subject_digest))) AND t.is_official_demo=0 AND t.wechat_pay_enabled=0
                          AND u.user_id=w.user_id AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
                          AND k.person_digest=UNHEX(u.id_card_hash) AND s.person_digest=k.person_digest
                          AND k.principal_digest=s.principal_digest AND k.evidence_digest=w.license_digest
                          AND s.evidence_digest=w.service_digest AND (m.evidence_digest<=>w.mandate_digest)
                          AND OLD.declared_delegate=(m.user_id IS NOT NULL)
                          AND OLD.declared_delegate=(k.person_digest<>k.principal_digest)
                          AND (m.user_id IS NULL OR (m.person_digest=k.person_digest AND m.principal_digest=k.principal_digest))
                          AND BINARY t.esign_service_contract_id=BINARY LOWER(HEX(s.evidence_digest))
                          AND BINARY t.esign_poa_contract_id=BINARY COALESCE(LOWER(HEX(m.evidence_digest)),'')
                      )))))) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable intake';
        END IF;
        IF NEW.withdraw_key IS NOT NULL THEN
            SET NEW.withdraw_key=CONCAT(0x00,UNHEX(SHA2(NEW.withdraw_key,256)));
        END IF;
    END IF;
END$$

CREATE TRIGGER lc_owner_transfer_guard BEFORE UPDATE ON club_tenant FOR EACH ROW
BEGIN
    IF NEW.owner_user_id<>OLD.owner_user_id AND (
        OLD.club_id=1 OR OLD.is_official_demo=1 OR NEW.is_official_demo<>OLD.is_official_demo
        OR NEW.club_id<>OLD.club_id OR OLD.club_status<>'ACTIVE' OR NEW.club_status<>OLD.club_status
        OR OLD.wechat_pay_enabled<>0 OR NEW.wechat_pay_enabled<>0 OR NEW.lifecycle_revision<>OLD.lifecycle_revision+1
        OR NOT EXISTS(
            SELECT 1 FROM plat_lc_review w JOIN plat_lc_screening b ON b.screening_id=w.screening_id
            JOIN usr_merchant_intake i ON i.application_id=w.application_id AND i.user_id=w.user_id
            JOIN usr_account u ON u.user_id=w.user_id
            JOIN usr_account oldowner ON oldowner.user_id=w.previous_owner_id
            JOIN gov_proof k ON k.application_id=i.application_id AND k.user_id=i.user_id AND k.stage='LICENSE'
            JOIN gov_proof svc ON svc.application_id=i.application_id AND svc.user_id=i.user_id AND svc.stage='SERVICE'
            LEFT JOIN gov_proof poa ON poa.application_id=i.application_id AND poa.user_id=i.user_id AND poa.stage='MANDATE'
            JOIN plat_web_admin x ON x.actor=b.actor AND x.revision=b.actor_revision
            JOIN plat_web_admin y ON y.actor=w.actor AND y.revision=w.actor_revision
            JOIN plat_web_custody_activation a ON a.actor=x.actor AND a.active_revision=x.revision
            JOIN plat_web_custody_activation c ON c.actor=y.actor AND c.active_revision=y.revision
            JOIN plat_web_custody_subject mx ON mx.actor=x.actor
            JOIN plat_web_custody_subject cy ON cy.actor=y.actor AND cy.subject_digest<>mx.subject_digest
            JOIN plat_lc_person_subject purchaser ON purchaser.person_ref=
                UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(HEX(k.person_digest))),256))
            JOIN plat_lc_person_subject principal ON principal.person_ref=
                UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(HEX(k.principal_digest))),256))
            JOIN plat_lc_person_subject outgoing ON outgoing.person_ref=
                UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(oldowner.id_card_hash)),256))
            WHERE w.purpose='TRANSFER' AND w.club_id=OLD.club_id AND w.previous_owner_id=OLD.owner_user_id
              AND w.user_id=NEW.owner_user_id AND w.previous_club_revision=OLD.lifecycle_revision
              AND b.application_id=w.application_id AND b.purpose=w.purpose AND b.target_club=w.club_id
              AND b.request_mac=w.request_mac AND b.snapshot_digest=w.snapshot_digest AND b.evidence_digest=w.evidence_digest
              AND i.request_mac=w.request_mac AND i.state='PENDING_IDENTITY' AND i.expires_at>UTC_TIMESTAMP(3)
              AND i.promoter_id IS NULL
              AND w.decided_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE AND UTC_TIMESTAMP(3)
              AND b.screened_at BETWEEN w.decided_at-INTERVAL 15 MINUTE AND w.decided_at
              AND b.expires_at=w.expires_at AND w.expires_at>UTC_TIMESTAMP(3)
              AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
              AND oldowner.account_status='ACTIVE' AND oldowner.age_status='ADULT_VERIFIED'
              AND k.person_digest=UNHEX(u.id_card_hash) AND svc.person_digest=k.person_digest
              AND svc.principal_digest=k.principal_digest AND k.evidence_digest=w.license_digest
              AND svc.evidence_digest=w.service_digest AND (poa.evidence_digest<=>w.mandate_digest)
              AND i.declared_delegate=(poa.user_id IS NOT NULL)
              AND i.declared_delegate=(k.person_digest<>k.principal_digest)
              AND (poa.user_id IS NULL OR (poa.person_digest=k.person_digest AND poa.principal_digest=k.principal_digest))
              AND BINARY NEW.esign_service_contract_id=BINARY LOWER(HEX(svc.evidence_digest))
              AND BINARY NEW.esign_poa_contract_id=BINARY COALESCE(LOWER(HEX(poa.evidence_digest)),'')
              AND purchaser.revoked_at IS NULL AND principal.revoked_at IS NULL AND outgoing.revoked_at IS NULL
              AND purchaser.subject_digest NOT IN (mx.subject_digest,cy.subject_digest)
              AND principal.subject_digest NOT IN (mx.subject_digest,cy.subject_digest)
              AND outgoing.subject_digest NOT IN (mx.subject_digest,cy.subject_digest)
              AND x.actor<>y.actor AND x.identity_source='INDEPENDENT' AND y.identity_source='INDEPENDENT'
              AND x.enabled=1 AND y.enabled=1 AND x.must_rotate=0 AND y.must_rotate=0
              AND x.retired_at IS NULL AND y.retired_at IS NULL
              AND (x.roles_json=JSON_ARRAY('SUPER_ADMIN') OR JSON_CONTAINS(x.roles_json,JSON_QUOTE('FINANCE_MAKER')))
              AND y.roles_json=JSON_ARRAY('SUPER_ADMIN')
              AND NOT EXISTS(SELECT 1 FROM plat_web_delegation z WHERE z.action_code IN ('CREATE','RESET')
                  AND ((z.subject=x.actor AND z.controller=y.actor) OR (z.subject=y.actor AND z.controller=x.actor)))
              AND NOT EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=OLD.club_id)
              AND NOT EXISTS(SELECT 1 FROM usr_delete_request r WHERE r.pending_user_id=u.user_id)
        )) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 exact independent transfer required';
    END IF;
END$$

CREATE TRIGGER gov_terminal_guard BEFORE UPDATE ON club_tenant FOR EACH ROW
BEGIN
    -- CLOSE triggers irreversible rebate expiry (V005). No outer request gate:
    -- a missing request is itself a hard failure, including direct SQL first-close.
    IF (OLD.club_status='CLOSED' AND (NEW.club_status<>'CLOSED'
         OR EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=OLD.club_id)))
       OR (OLD.club_status<>'CLOSED' AND NEW.club_status='CLOSED' AND (
           OLD.club_status<>'ACTIVE' OR OLD.is_official_demo=1 OR NEW.is_official_demo<>OLD.is_official_demo
           OR NEW.club_id<>OLD.club_id OR NEW.owner_user_id<>OLD.owner_user_id OR NEW.wechat_pay_enabled<>0
           OR NOT EXISTS(SELECT 1 FROM gov_close_request r
                 WHERE r.club_id=OLD.club_id AND r.owner_user_id=OLD.owner_user_id)
           OR NOT EXISTS(
                SELECT 1 FROM gov_decision f JOIN gov_decision m
                  ON m.operation='CHECK' AND m.club_id=f.club_id AND m.target_id=f.target_id
                     AND m.actor<>f.actor AND m.evidence_digest=f.evidence_digest
                JOIN gov_operator x ON x.actor=m.actor AND x.revoked_at IS NULL
                JOIN gov_operator y ON y.actor=f.actor AND y.revoked_at IS NULL
                JOIN gov_grant g ON g.token_digest=f.token_digest AND g.revoked_at IS NULL
                JOIN gov_grant w ON w.token_digest=m.token_digest AND w.revoked_at IS NULL
                JOIN gov_close_request r ON r.club_id=f.club_id AND r.owner_user_id=OLD.owner_user_id
                WHERE f.operation='CLOSE' AND f.target_id=OLD.club_id AND f.club_id=OLD.club_id
                  AND f.actor<>r.owner_user_id AND m.actor<>r.owner_user_id
                  AND w.expires_at>m.decided_at AND g.expires_at>UTC_TIMESTAMP(3)
                  AND m.decided_at BETWEEN r.requested_at AND f.decided_at
                  AND f.decided_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE AND UTC_TIMESTAMP(3)
            )
            AND NOT EXISTS (
              SELECT 1 FROM plat_lc_runoff f JOIN plat_lc_runoff m
                ON m.club_id=f.club_id AND m.issue_id=f.checked_issue AND m.purpose='CHECK'
              JOIN gov_close_request r ON r.club_id=f.club_id AND r.owner_user_id=OLD.owner_user_id
              JOIN plat_web_admin x ON x.actor=m.actor AND x.revision=m.actor_revision
              JOIN plat_web_admin y ON y.actor=f.actor AND y.revision=f.actor_revision
              JOIN plat_web_custody_activation p ON p.actor=x.actor AND p.active_revision=x.revision
              JOIN plat_web_custody_activation q ON q.actor=y.actor AND q.active_revision=y.revision
              JOIN plat_web_custody_subject ps ON ps.actor=x.actor
              JOIN plat_web_custody_subject qs ON qs.actor=y.actor AND ps.subject_digest<>qs.subject_digest
              WHERE f.club_id=OLD.club_id AND f.purpose='CLOSE' AND x.actor<>y.actor
               AND f.request_digest=r.key_digest AND m.request_digest=r.key_digest AND m.snapshot_digest=f.snapshot_digest
               AND m.issued_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 DAY AND f.issued_at
               AND f.issued_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE AND UTC_TIMESTAMP(3)
               AND x.identity_source='INDEPENDENT' AND y.identity_source='INDEPENDENT'
               AND x.enabled=1 AND y.enabled=1 AND x.must_rotate=0 AND y.must_rotate=0
               AND x.retired_at IS NULL AND y.retired_at IS NULL
               AND (x.roles_json=JSON_ARRAY('SUPER_ADMIN') OR JSON_CONTAINS(x.roles_json,JSON_QUOTE('FINANCE_MAKER')))
               AND (y.roles_json=JSON_ARRAY('SUPER_ADMIN') OR JSON_CONTAINS(y.roles_json,JSON_QUOTE('FINANCE_CHECKER')))
               AND NOT EXISTS (SELECT 1 FROM plat_web_delegation z WHERE z.action_code IN ('CREATE','RESET')
                   AND ((z.subject=x.actor AND z.controller=y.actor) OR (z.controller=x.actor AND z.subject=y.actor)))
            ))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 settlement required';
    END IF;
END$$


-- Same finality guards as V030; no change to any legacy guard.
CREATE TRIGGER lc_closed_club_staff_insert BEFORE INSERT ON club_staff FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER lc_closed_club_staff_update BEFORE UPDATE ON club_staff FOR EACH ROW
BEGIN
    IF (NEW.staff_status<>'INACTIVE' OR NEW.work_duty_status<>'OFF_DUTY' OR NEW.club_id<>OLD.club_id OR NEW.user_id<>OLD.user_id) AND
        EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id IN (NEW.club_id,OLD.club_id) FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER lc_closed_club_staff_role_rel_insert BEFORE INSERT ON club_staff_role_rel FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER lc_closed_club_staff_role_rel_update BEFORE UPDATE ON club_staff_role_rel FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id IN (NEW.club_id,OLD.club_id) FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER lc_closed_club_staff_role_rel_delete BEFORE DELETE ON club_staff_role_rel FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id =OLD.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER lc_closed_club_customer_prepaid_wallet_insert BEFORE INSERT ON club_customer_prepaid_wallet FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER lc_closed_club_customer_prepaid_wallet_update BEFORE UPDATE ON club_customer_prepaid_wallet FOR EACH ROW
BEGIN
    IF (NEW.balance_cents<>OLD.balance_cents OR NEW.total_recharged_cents<>OLD.total_recharged_cents OR NEW.total_consumed_cents<>OLD.total_consumed_cents OR OLD.club_id<>NEW.club_id) AND
        EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id IN (NEW.club_id,OLD.club_id) FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER lc_closed_merchant_shift_insert BEFORE INSERT ON merchant_shift FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER lc_closed_cs_boss_lock_record_insert BEFORE INSERT ON cs_boss_lock_record FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$
CREATE TRIGGER lc_closed_chat_conversation_insert BEFORE INSERT ON chat_conversation FOR EACH ROW
BEGIN
    IF NEW.staff_user_id IS NOT NULL AND
        EXISTS(SELECT 1 FROM plat_lc_runoff WHERE purpose='CLOSE'
        AND club_id =NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 reviewed store closure is terminal';
    END IF;
END$$

DELIMITER ;
