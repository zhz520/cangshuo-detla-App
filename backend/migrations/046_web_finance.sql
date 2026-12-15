-- Web approvals have their own provenance. A platform administrator is never an App user
-- or an alias for a legacy gov_operator. No credentials, grants or synthetic decisions.
CREATE TABLE pcf_ticket (
    ticket_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    original_id BIGINT UNSIGNED NOT NULL,
    maker BIGINT UNSIGNED NOT NULL,
    maker_revision BIGINT UNSIGNED NOT NULL,
    reason VARCHAR(240) NOT NULL,
    finding ENUM('INVESTIGATE','WRONG_CONTROL_AMOUNT','CHANNEL_CONFLICT') NOT NULL,
    evidence_digest BINARY(32),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (club_id,original_id) REFERENCES fin_action(club_id,action_id),
    FOREIGN KEY (maker) REFERENCES plat_web_admin(actor),
    UNIQUE(ticket_id,club_id,original_id),
    UNIQUE(ticket_id,maker),
    INDEX(club_id,original_id,created_at),
    CHECK ((finding='INVESTIGATE')=(evidence_digest IS NULL)),
    CHECK (maker_revision>0 AND CHAR_LENGTH(TRIM(reason)) BETWEEN 2 AND 240)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE pcf_verdict (
    ticket_id BIGINT UNSIGNED PRIMARY KEY,
    maker BIGINT UNSIGNED NOT NULL,
    checker BIGINT UNSIGNED NOT NULL,
    checker_revision BIGINT UNSIGNED NOT NULL,
    outcome ENUM('APPROVED','REJECTED') NOT NULL,
    reason VARCHAR(240) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (ticket_id,maker) REFERENCES pcf_ticket(ticket_id,maker),
    FOREIGN KEY (checker) REFERENCES plat_web_admin(actor),
    CHECK (maker<>checker AND checker_revision>0 AND CHAR_LENGTH(TRIM(reason)) BETWEEN 2 AND 240)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE pcf_adjustment (
    ticket_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    original_id BIGINT UNSIGNED NOT NULL,
    original_day DATE NOT NULL,
    correction_day DATE NOT NULL,
    state ENUM('APPLIED') NOT NULL DEFAULT 'APPLIED',
    red_id BIGINT UNSIGNED NOT NULL UNIQUE,
    blue_id BIGINT UNSIGNED NOT NULL UNIQUE,
    UNIQUE (club_id,original_id),
    FOREIGN KEY(ticket_id) REFERENCES pcf_verdict(ticket_id),
    FOREIGN KEY(ticket_id,club_id,original_id) REFERENCES pcf_ticket(ticket_id,club_id,original_id),
    FOREIGN KEY(club_id,original_id) REFERENCES gov_finance_case(club_id,original_id),
    FOREIGN KEY(club_id,red_id) REFERENCES fin_action(club_id,action_id),
    FOREIGN KEY(club_id,blue_id) REFERENCES fin_action(club_id,action_id),
    CHECK(original_day<=correction_day AND red_id<>blue_id AND red_id<>original_id AND blue_id<>original_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER pcf_ticket_update BEFORE UPDATE ON pcf_ticket FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_ticket_delete BEFORE DELETE ON pcf_ticket FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_verdict_update BEFORE UPDATE ON pcf_verdict FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_verdict_delete BEFORE DELETE ON pcf_verdict FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_adjustment_update BEFORE UPDATE ON pcf_adjustment FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_adjustment_delete BEFORE DELETE ON pcf_adjustment FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';

DELIMITER $$
-- Ordinary inquiries cannot fund a correction and do not require a custody mandate.
CREATE TRIGGER pcf_ticket_authority BEFORE INSERT ON pcf_ticket FOR EACH ROW
BEGIN
    IF NEW.finding='WRONG_CONTROL_AMOUNT' AND (DATABASE() NOT REGEXP '_(test|dev)$' OR NOT EXISTS (
        SELECT 1 FROM gov_finance_case f JOIN plat_web_admin m
          ON m.actor=NEW.maker AND m.revision=NEW.maker_revision
        JOIN plat_web_custody_activation ma ON ma.actor=m.actor AND ma.active_revision=m.revision
        JOIN plat_web_custody_subject ms ON ms.actor=m.actor
        WHERE f.club_id=NEW.club_id AND f.original_id=NEW.original_id AND f.finding=NEW.finding
          AND f.evidence_digest=NEW.evidence_digest AND m.identity_source='INDEPENDENT' AND m.enabled=1 AND m.must_rotate=0 AND m.retired_at IS NULL
          AND JSON_OVERLAPS(m.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','BILLING_MAKER')) FOR SHARE
    )) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 fresh independent correction mandate required';
    END IF;
END$$
CREATE TRIGGER pcf_check_verdict BEFORE INSERT ON pcf_verdict FOR EACH ROW
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pcf_ticket t JOIN plat_web_admin m ON m.actor=t.maker AND m.revision=t.maker_revision
        JOIN plat_web_admin c ON c.actor=NEW.checker AND c.revision=NEW.checker_revision
        LEFT JOIN plat_web_custody_activation ma ON ma.actor=m.actor AND ma.active_revision=m.revision
        LEFT JOIN plat_web_custody_subject ms ON ms.actor=m.actor
        LEFT JOIN plat_web_custody_activation ca ON ca.actor=c.actor AND ca.active_revision=c.revision
        LEFT JOIN plat_web_custody_subject cs ON cs.actor=c.actor
        WHERE t.ticket_id=NEW.ticket_id AND t.maker=NEW.maker AND m.actor<>c.actor
          AND m.identity_source='INDEPENDENT' AND m.enabled=1 AND m.must_rotate=0 AND m.retired_at IS NULL
          AND JSON_OVERLAPS(m.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','BILLING_MAKER'))
          AND c.identity_source='INDEPENDENT' AND c.enabled=1 AND c.must_rotate=0 AND c.retired_at IS NULL
          AND JSON_OVERLAPS(c.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_CHECKER','BILLING_CHECKER'))
          AND t.created_at<=UTC_TIMESTAMP(3) AND t.created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR
          AND ((t.finding<>'WRONG_CONTROL_AMOUNT' AND NEW.outcome='REJECTED') OR
            (DATABASE() REGEXP '_(test|dev)$' AND t.finding='WRONG_CONTROL_AMOUNT'
              AND ma.actor IS NOT NULL AND ca.actor IS NOT NULL
              AND ms.subject_digest<>cs.subject_digest
          AND NOT EXISTS(SELECT 1 FROM plat_web_delegation x WHERE x.action_code IN ('CREATE','RESET')
            AND ((x.subject=m.actor AND x.controller=c.actor) OR (x.subject=c.actor AND x.controller=m.actor)))
              AND EXISTS(SELECT 1 FROM gov_finance_case f WHERE f.club_id=t.club_id AND f.original_id=t.original_id
                AND f.finding=t.finding AND f.evidence_digest=t.evidence_digest))) FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 fresh independent review required';
    END IF;
END$$

-- Preserve the original V030 resolution check exactly. The second branch can only
-- authorize two typed, amount-checked journal actions, never a payment/refund.
DROP TRIGGER gov_adj_action_guard$$
CREATE TRIGGER gov_adj_action_guard BEFORE INSERT ON fin_action FOR EACH ROW
BEGIN
    IF NEW.adjusts_action_id IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM gov_decision d WHERE d.operation='RESOLVE' AND d.club_id=NEW.club_id
          AND d.target_id=NEW.adjusts_action_id AND d.evidence_digest=NEW.request_digest
          AND NEW.state='SUCCESS' AND BINARY NEW.biz_no=BINARY CONCAT(NEW.kind,':',d.target_id)
          AND BINARY NEW.evidence_ref=BINARY CONCAT('gov:',d.decision_id))
      AND NOT EXISTS (
        SELECT 1 FROM pcf_ticket t JOIN pcf_verdict v USING(ticket_id,maker)
        JOIN plat_web_admin m ON m.actor=t.maker AND m.revision=t.maker_revision
        JOIN plat_web_admin c ON c.actor=v.checker AND c.revision=v.checker_revision
        JOIN plat_web_custody_activation ma ON ma.actor=m.actor AND ma.active_revision=m.revision
        JOIN plat_web_custody_subject ms ON ms.actor=m.actor
        JOIN plat_web_custody_activation ca ON ca.actor=c.actor AND ca.active_revision=c.revision
        JOIN plat_web_custody_subject cs ON cs.actor=c.actor
        JOIN gov_finance_case f ON f.club_id=t.club_id AND f.original_id=t.original_id
          AND f.finding=t.finding AND f.evidence_digest=t.evidence_digest
        JOIN fin_action o ON o.club_id=t.club_id AND o.action_id=t.original_id
        WHERE t.club_id=NEW.club_id AND t.original_id=NEW.adjusts_action_id AND t.evidence_digest=NEW.request_digest
          AND DATABASE() REGEXP '_(test|dev)$'
          AND m.identity_source='INDEPENDENT' AND m.enabled=1 AND m.must_rotate=0 AND m.retired_at IS NULL
          AND JSON_OVERLAPS(m.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','BILLING_MAKER'))
          AND c.identity_source='INDEPENDENT' AND c.enabled=1 AND c.must_rotate=0 AND c.retired_at IS NULL
          AND JSON_OVERLAPS(c.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_CHECKER','BILLING_CHECKER'))
          AND ms.subject_digest<>cs.subject_digest
          AND NOT EXISTS(SELECT 1 FROM plat_web_delegation x WHERE x.action_code IN ('CREATE','RESET')
            AND ((x.subject=m.actor AND x.controller=c.actor) OR (x.subject=c.actor AND x.controller=m.actor)))
          AND v.outcome='APPROVED' AND t.finding='WRONG_CONTROL_AMOUNT'
          AND o.channel='WECHAT_ISV_PS' AND o.state='SUCCESS' AND o.amount_cents=f.bill_cents
          AND o.order_id=NEW.order_id AND BINARY NEW.parent_no=BINARY o.biz_no
          AND NEW.channel='INTERNAL' AND NEW.state='SUCCESS'
          AND BINARY NEW.biz_no=BINARY CONCAT(NEW.kind,':',t.original_id)
          AND BINARY NEW.evidence_ref=BINARY CONCAT('pcf:',t.ticket_id)
          AND ((NEW.kind='ADJUST_RED' AND NEW.amount_cents=f.posted_cents)
            OR (NEW.kind='ADJUST_BLUE' AND NEW.amount_cents=f.bill_cents))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 resolution required';
    END IF;
END$$
CREATE TRIGGER pcf_adjust_guard BEFORE INSERT ON pcf_adjustment FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM gov_adjustment WHERE club_id=NEW.club_id AND original_id=NEW.original_id)
       OR NOT EXISTS(SELECT 1 FROM pcf_ticket t JOIN pcf_verdict v USING(ticket_id,maker)
        JOIN plat_web_admin m ON m.actor=t.maker AND m.revision=t.maker_revision
        JOIN plat_web_admin c ON c.actor=v.checker AND c.revision=v.checker_revision
        JOIN plat_web_custody_activation ma ON ma.actor=m.actor AND ma.active_revision=m.revision
        JOIN plat_web_custody_subject ms ON ms.actor=m.actor
        JOIN plat_web_custody_activation ca ON ca.actor=c.actor AND ca.active_revision=c.revision
        JOIN plat_web_custody_subject cs ON cs.actor=c.actor
        JOIN gov_finance_case f ON f.club_id=t.club_id AND f.original_id=t.original_id
          AND f.evidence_digest=t.evidence_digest AND f.business_day=NEW.original_day
        JOIN fin_action r ON r.club_id=t.club_id AND r.adjusts_action_id=t.original_id
        JOIN fin_action b ON b.club_id=t.club_id AND b.adjusts_action_id=t.original_id
        WHERE t.ticket_id=NEW.ticket_id AND DATABASE() REGEXP '_(test|dev)$'
          AND m.identity_source='INDEPENDENT' AND m.enabled=1 AND m.must_rotate=0 AND m.retired_at IS NULL
          AND JSON_OVERLAPS(m.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','BILLING_MAKER'))
          AND c.identity_source='INDEPENDENT' AND c.enabled=1 AND c.must_rotate=0 AND c.retired_at IS NULL
          AND JSON_OVERLAPS(c.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_CHECKER','BILLING_CHECKER'))
          AND ms.subject_digest<>cs.subject_digest
          AND NOT EXISTS(SELECT 1 FROM plat_web_delegation x WHERE x.action_code IN ('CREATE','RESET')
            AND ((x.subject=m.actor AND x.controller=c.actor) OR (x.subject=c.actor AND x.controller=m.actor)))
          AND v.outcome='APPROVED' AND f.finding='WRONG_CONTROL_AMOUNT'
          AND t.club_id=NEW.club_id AND t.original_id=NEW.original_id
          AND r.action_id=NEW.red_id AND b.action_id=NEW.blue_id AND r.kind='ADJUST_RED' AND b.kind='ADJUST_BLUE'
          AND r.state='SUCCESS' AND b.state='SUCCESS' AND r.request_digest=t.evidence_digest AND b.request_digest=t.evidence_digest
          AND BINARY r.evidence_ref=BINARY CONCAT('pcf:',t.ticket_id) AND BINARY b.evidence_ref=BINARY r.evidence_ref
          AND r.amount_cents=f.posted_cents AND b.amount_cents=f.bill_cents
          AND (SELECT COUNT(*) FROM fin_posting p WHERE p.club_id=t.club_id
              AND p.action_id IN (r.action_id,b.action_id,t.original_id))=6
          AND (SELECT COUNT(*) FROM fin_posting p JOIN fin_posting pr
              ON pr.club_id=p.club_id AND pr.account_ref=p.account_ref AND pr.leg=p.leg AND pr.action_id=r.action_id
              JOIN fin_posting pb ON pb.club_id=p.club_id AND pb.account_ref=p.account_ref AND pb.leg=p.leg AND pb.action_id=b.action_id
              WHERE p.club_id=t.club_id AND p.action_id=t.original_id AND ABS(p.delta_cents)=f.posted_cents
                AND pr.delta_cents=-p.delta_cents AND pb.delta_cents=SIGN(p.delta_cents)*f.bill_cents)=2
          AND (SELECT SUM(p.delta_cents) FROM fin_posting p WHERE p.club_id=t.club_id AND p.action_id=t.original_id)=0) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 incomplete web adjustment';
    END IF;
END$$
CREATE TRIGGER pcf_legacy_guard BEFORE INSERT ON gov_adjustment FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM pcf_adjustment WHERE club_id=NEW.club_id AND original_id=NEW.original_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 correction already recorded';
    END IF;
END$$
CREATE TRIGGER pcf_posting_guard BEFORE INSERT ON fin_posting FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM pcf_adjustment WHERE club_id=NEW.club_id AND NEW.action_id IN (original_id,red_id,blue_id)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 correction already recorded';
    END IF;
END$$
CREATE TRIGGER pcf_action_guard BEFORE UPDATE ON fin_action FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM pcf_adjustment WHERE club_id=OLD.club_id AND original_id=OLD.action_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable reviewed instruction';
    END IF;
END$$
DELIMITER ;

-- Files never have a public media/object URL. The application serves normalized
-- raster copies to the matching authenticated finance area only.
CREATE TABLE pcf_document (
    document_id BIGINT UNSIGNED PRIMARY KEY,
    purpose ENUM('INVOICE','TRANSFER','TAX') NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    invoice_id BIGINT UNSIGNED,
    claim_id BIGINT UNSIGNED,
    registered_by BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    amount_cents BIGINT NOT NULL,
    reference_digest BINARY(32) NOT NULL,
    source_digest BINARY(32) NOT NULL UNIQUE,
    stored_digest BINARY(32) NOT NULL UNIQUE,
    content MEDIUMBLOB NOT NULL,
    registered_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE(purpose,reference_digest),
    UNIQUE(purpose,invoice_id),
    UNIQUE(purpose,claim_id),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY (registered_by) REFERENCES plat_web_admin(actor),
    FOREIGN KEY (invoice_id) REFERENCES ops_invoice_request(request_id),
    FOREIGN KEY (claim_id) REFERENCES merchant_promo_request(request_id),
    CHECK (amount_cents>0 AND actor_revision>0 AND OCTET_LENGTH(content) BETWEEN 100 AND 1048576),
    CHECK ((purpose='INVOICE' AND invoice_id IS NOT NULL AND claim_id IS NULL)
        OR (purpose IN ('TRANSFER','TAX') AND claim_id IS NOT NULL AND invoice_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE pcf_invoice_review (
    request_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    period CHAR(7) NOT NULL,
    basis_digest BINARY(32) NOT NULL,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    outcome ENUM('APPROVED','REJECTED') NOT NULL,
    reason VARCHAR(240) NOT NULL,
    accepted_period CHAR(7) GENERATED ALWAYS AS (IF(outcome='APPROVED',period,NULL)) STORED,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (club_id,accepted_period),
    FOREIGN KEY(request_id) REFERENCES ops_invoice_request(request_id),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    CHECK (actor_revision>0 AND CHAR_LENGTH(TRIM(reason)) BETWEEN 2 AND 240)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER pcf_invoice_review_update BEFORE UPDATE ON pcf_invoice_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_invoice_review_delete BEFORE DELETE ON pcf_invoice_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_document_update BEFORE UPDATE ON pcf_document FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_document_delete BEFORE DELETE ON pcf_document FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
DELIMITER $$
CREATE TRIGGER pcf_invoice_decision BEFORE INSERT ON pcf_invoice_review FOR EACH ROW
BEGIN
    IF NOT EXISTS(SELECT 1 FROM ops_invoice_request i JOIN plat_web_admin a
          ON a.actor=NEW.actor AND a.enabled=1 AND a.revision=NEW.actor_revision
        WHERE i.request_id=NEW.request_id AND i.club_id=NEW.club_id AND i.period=NEW.period
          AND i.basis_digest=NEW.basis_digest FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 invalid invoice decision';
    END IF;
END$$
CREATE TRIGGER pcf_document_guard BEFORE INSERT ON pcf_document FOR EACH ROW
BEGIN
    IF NEW.stored_digest<>UNHEX(SHA2(NEW.content,256))
      OR NOT EXISTS(SELECT 1 FROM plat_web_admin a WHERE a.actor=NEW.registered_by
              AND a.revision=NEW.actor_revision AND a.enabled=1 FOR SHARE)
      OR (NEW.purpose='INVOICE' AND NOT EXISTS (
        SELECT 1 FROM ops_invoice_request i WHERE i.request_id=NEW.invoice_id AND i.club_id=NEW.club_id
          AND i.amount_cents=NEW.amount_cents AND (
            EXISTS(SELECT 1 FROM pcf_invoice_review w WHERE w.request_id=i.request_id AND w.outcome='APPROVED')
            OR EXISTS(SELECT 1 FROM ops_proposal p JOIN ops_review r USING(proposal_id)
                WHERE p.scope='INVOICE' AND p.target_id=i.request_id AND r.decision='APPROVED')) FOR SHARE))
      OR (NEW.purpose<>'INVOICE' AND NOT EXISTS (
        SELECT 1 FROM merchant_promo_request c WHERE c.request_id=NEW.claim_id AND c.club_id=NEW.club_id
          AND c.kind IN ('BANK_INVOICE','WITHHOLD') AND c.state='REVIEWED'
          AND NEW.amount_cents=IF(NEW.purpose='TRANSFER',c.amount_cents-c.tax_cents,c.tax_cents) FOR SHARE)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 wrong document scope';
    END IF;
END$$
DELIMITER ;

-- A13/A14: counters are bumped even by a legacy writer. Pausing a recruitment
-- code does not shorten an existing contract or cancel past entitlements.
ALTER TABLE plat_promoter_level ADD COLUMN pcf_revision BIGINT UNSIGNED NOT NULL DEFAULT 1;
ALTER TABLE plat_promoter ADD COLUMN pcf_revision BIGINT UNSIGNED NOT NULL DEFAULT 1,
    ADD COLUMN pcf_code_live TINYINT UNSIGNED NOT NULL DEFAULT 1,
    ADD CONSTRAINT pcf_invitation_flag CHECK(pcf_code_live IN(0,1));
CREATE TRIGGER pcf_level_revision BEFORE UPDATE ON plat_promoter_level FOR EACH ROW
SET NEW.pcf_revision=OLD.pcf_revision+1;
CREATE TRIGGER pcf_partner_revision BEFORE UPDATE ON plat_promoter FOR EACH ROW
SET NEW.pcf_revision=OLD.pcf_revision+1;
CREATE TABLE pcf_admission (
    promoter_id BIGINT UNSIGNED PRIMARY KEY,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    subject_digest BINARY(32) NOT NULL,
    reason VARCHAR(240) NOT NULL,
    outcome ENUM('AWAITING_CONTRACT','REJECTED') NOT NULL,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (actor) REFERENCES plat_web_admin(actor),
    FOREIGN KEY (promoter_id) REFERENCES plat_promoter(promoter_id),
    CHECK (actor_revision>0 AND CHAR_LENGTH(TRIM(reason)) BETWEEN 2 AND 240)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE pcf_contract (
    promoter_id BIGINT UNSIGNED PRIMARY KEY,
    subject_digest BINARY(32) NOT NULL,
    receipt_digest BINARY(32) NOT NULL UNIQUE,
    verified_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (promoter_id) REFERENCES pcf_admission(promoter_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER pcf_admission_update BEFORE UPDATE ON pcf_admission FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_admission_delete BEFORE DELETE ON pcf_admission FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_contract_update BEFORE UPDATE ON pcf_contract FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_contract_delete BEFORE DELETE ON pcf_contract FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';

-- Web month-close and claims are not synthetic legacy signed decisions.
CREATE TABLE pcf_promotion (
    decision_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    promoter_id BIGINT UNSIGNED NOT NULL,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    operation ENUM('SEAL','REVIEW','DENY','PAY') NOT NULL,
    settle_month CHAR(7) NOT NULL,
    amount_cents BIGINT NOT NULL,
    tax_cents BIGINT NOT NULL,
    evidence_digest BINARY(32) NOT NULL UNIQUE,
    basis_digest BINARY(32) NOT NULL,
    prior_decision BIGINT UNSIGNED,
    reason VARCHAR(240) NOT NULL,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE(club_id,promoter_id,decision_id),
    UNIQUE(club_id,promoter_id,target_id,operation,settle_month),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(promoter_id) REFERENCES plat_promoter(promoter_id),
    FOREIGN KEY(prior_decision) REFERENCES pcf_promotion(decision_id),
    CHECK (actor_revision>0 AND CHAR_LENGTH(TRIM(reason)) BETWEEN 2 AND 240),
    CHECK ((operation='PAY')=(prior_decision IS NOT NULL)),
    CHECK ((operation='SEAL' AND target_id=promoter_id AND amount_cents=0 AND tax_cents=0)
        OR (operation<>'SEAL' AND amount_cents>0 AND tax_cents>=0 AND tax_cents<amount_cents))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER pcf_promotion_update BEFORE UPDATE ON pcf_promotion FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';
CREATE TRIGGER pcf_promotion_delete BEFORE DELETE ON pcf_promotion FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable financial evidence';

ALTER TABLE promo_month
    ADD COLUMN pcf_web TINYINT UNSIGNED NOT NULL DEFAULT 0 CHECK(pcf_web IN (0,1)),
    ADD COLUMN pcf_direct_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(pcf_web=0,decision_id,NULL)) STORED,
    ADD COLUMN pcf_web_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(pcf_web=1,decision_id,NULL)) STORED,
    ADD CONSTRAINT pcf_direct_month FOREIGN KEY(club_id,promoter_id,pcf_direct_id)
        REFERENCES promo_decision(club_id,promoter_id,decision_id),
    ADD CONSTRAINT pcf_web_month FOREIGN KEY(club_id,promoter_id,pcf_web_id)
        REFERENCES pcf_promotion(club_id,promoter_id,decision_id);

-- File registration and confirmation are deliberately separate. An uploaded file
-- alone cannot satisfy this relation. The two humans must attest the same basis.
CREATE SQL SECURITY INVOKER VIEW pcf_verified AS
SELECT d.* FROM pcf_promotion d JOIN plat_web_admin a ON a.actor=d.actor AND a.identity_source='INDEPENDENT'
WHERE d.operation<>'PAY' OR EXISTS(
    SELECT 1 FROM pcf_promotion r
    JOIN pcf_document b ON b.claim_id=r.target_id AND b.club_id=r.club_id AND b.purpose='TRANSFER'
      AND b.registered_by=r.actor AND b.actor_revision=r.actor_revision AND b.amount_cents=r.amount_cents-r.tax_cents
    WHERE r.decision_id=d.prior_decision AND r.operation='REVIEW' AND r.actor<>d.actor AND r.club_id=d.club_id
      AND r.promoter_id=d.promoter_id AND r.target_id=d.target_id AND r.settle_month=d.settle_month
      AND r.amount_cents=d.amount_cents AND r.tax_cents=d.tax_cents AND r.basis_digest=d.basis_digest
      AND b.registered_at>=r.decided_at AND b.registered_at<=d.decided_at
      AND (r.tax_cents=0 OR EXISTS(SELECT 1 FROM pcf_document x
        WHERE x.claim_id=r.target_id AND x.club_id=r.club_id AND x.purpose='TAX' AND x.amount_cents=r.tax_cents
          AND x.registered_by=r.actor AND x.actor_revision=r.actor_revision
          AND x.registered_at>=r.decided_at AND x.registered_at<=d.decided_at)));

DELIMITER $$
-- A private payout document belongs to the current qualified reviewer of its exact claim.
CREATE TRIGGER pcf_claim_proof BEFORE INSERT ON pcf_document FOR EACH ROW
FOLLOWS pcf_document_guard
BEGIN
    IF NEW.purpose IN ('TRANSFER','TAX') AND (DATABASE() NOT REGEXP '_(test|dev)$' OR NOT EXISTS (
        SELECT 1 FROM merchant_promo_request q JOIN pcf_promotion p
          ON p.club_id=q.club_id AND p.promoter_id=q.promoter_id AND p.target_id=q.request_id
          AND p.settle_month=q.settle_month AND p.amount_cents=q.amount_cents AND p.tax_cents=q.tax_cents
          AND p.operation='REVIEW' AND p.actor=q.reviewed_by AND p.evidence_digest=UNHEX(q.review_ref)
        JOIN plat_web_admin m ON m.actor=p.actor AND m.revision=p.actor_revision
        JOIN plat_web_custody_activation ma ON ma.actor=m.actor AND ma.active_revision=m.revision
        JOIN plat_web_custody_subject ms ON ms.actor=m.actor
        WHERE q.request_id=NEW.claim_id AND q.club_id=NEW.club_id AND q.state='REVIEWED'
          AND q.kind IN ('BANK_INVOICE','WITHHOLD') AND NEW.registered_by=p.actor AND NEW.actor_revision=p.actor_revision
          AND NEW.amount_cents=IF(NEW.purpose='TRANSFER',q.amount_cents-q.tax_cents,q.tax_cents)
          AND m.identity_source='INDEPENDENT' AND m.enabled=1 AND m.must_rotate=0 AND m.retired_at IS NULL
          AND JSON_OVERLAPS(m.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','PARTNER_MAKER')) FOR SHARE
    )) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 current claim reviewer required';
    END IF;
    IF NEW.purpose IN ('TRANSFER','TAX') THEN
        SET NEW.registered_at=UTC_TIMESTAMP(3);
    END IF;
END$$

CREATE TRIGGER pcf_promotion_guard BEFORE INSERT ON pcf_promotion FOR EACH ROW
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM plat_web_admin a
        LEFT JOIN plat_web_custody_activation z ON z.actor=a.actor AND z.active_revision=a.revision
        LEFT JOIN plat_web_custody_subject u ON u.actor=a.actor
        WHERE a.actor=NEW.actor AND a.revision=NEW.actor_revision
          AND a.identity_source='INDEPENDENT' AND a.enabled=1 AND a.must_rotate=0 AND a.retired_at IS NULL
          AND ((NEW.operation='PAY' AND JSON_OVERLAPS(a.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_CHECKER','PARTNER_CHECKER')))
            OR (NEW.operation<>'PAY' AND JSON_OVERLAPS(a.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','PARTNER_MAKER'))))
          AND (NEW.operation='DENY' OR
            (DATABASE() REGEXP '_(test|dev)$' AND z.actor IS NOT NULL AND u.actor IS NOT NULL))
        FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 current partner-finance mandate required';
    END IF;
    IF NEW.operation<>'SEAL' AND NOT EXISTS(
        SELECT 1 FROM merchant_promo_request q
        WHERE q.request_id=NEW.target_id AND q.club_id=NEW.club_id AND q.promoter_id=NEW.promoter_id
          AND q.settle_month=NEW.settle_month AND q.amount_cents=NEW.amount_cents AND q.applicant_user_id<>NEW.actor
          AND ((NEW.operation='PAY' AND q.state='REVIEWED' AND q.kind IN ('BANK_INVOICE','WITHHOLD')
                  AND q.tax_cents=NEW.tax_cents)
            OR (NEW.operation IN ('REVIEW','DENY') AND q.state IN ('PENDING_TAX','PENDING_INVOICE')))
        FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 wrong claim state or scope';
    END IF;
    -- Both humans attest the same immutable scope and documents.
    -- This records the already-verified offline payment, not payment IO.
    IF NEW.operation='PAY' AND NOT EXISTS(
        SELECT 1 FROM pcf_promotion p JOIN merchant_promo_request q
          ON q.club_id=p.club_id AND q.promoter_id=p.promoter_id AND q.request_id=p.target_id
          AND q.settle_month=p.settle_month AND q.amount_cents=p.amount_cents AND q.tax_cents=p.tax_cents
          AND q.reviewed_by=p.actor AND UNHEX(q.review_ref)=p.evidence_digest
        JOIN plat_web_admin m ON m.actor=p.actor AND m.revision=p.actor_revision
        JOIN plat_web_admin c ON c.actor=NEW.actor AND c.revision=NEW.actor_revision
        JOIN plat_web_custody_activation ma ON ma.actor=m.actor AND ma.active_revision=m.revision
        JOIN plat_web_custody_subject ms ON ms.actor=m.actor
        JOIN plat_web_custody_activation ca ON ca.actor=c.actor AND ca.active_revision=c.revision
        JOIN plat_web_custody_subject cs ON cs.actor=c.actor
        JOIN pcf_document b ON b.club_id=p.club_id AND b.claim_id=p.target_id AND b.purpose='TRANSFER'
          AND b.amount_cents=p.amount_cents-p.tax_cents AND b.registered_by=p.actor AND b.actor_revision=p.actor_revision
          AND b.registered_at>=p.decided_at AND b.registered_at<=UTC_TIMESTAMP(3)
        LEFT JOIN pcf_document t ON t.club_id=p.club_id AND t.claim_id=p.target_id AND t.purpose='TAX'
          AND t.amount_cents=p.tax_cents AND t.registered_by=p.actor AND t.actor_revision=p.actor_revision
          AND t.registered_at>=p.decided_at AND t.registered_at<=UTC_TIMESTAMP(3)
        WHERE p.decision_id=NEW.prior_decision AND p.operation='REVIEW' AND p.actor<>NEW.actor
          AND p.club_id=NEW.club_id AND p.promoter_id=NEW.promoter_id AND p.target_id=NEW.target_id
          AND p.settle_month=NEW.settle_month AND p.amount_cents=NEW.amount_cents AND p.tax_cents=NEW.tax_cents
          AND p.basis_digest=NEW.basis_digest AND (p.tax_cents=0 OR t.document_id IS NOT NULL)
          AND m.identity_source='INDEPENDENT' AND m.enabled=1 AND m.must_rotate=0 AND m.retired_at IS NULL
          AND JSON_OVERLAPS(m.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','PARTNER_MAKER'))
          AND c.identity_source='INDEPENDENT' AND c.enabled=1 AND c.must_rotate=0 AND c.retired_at IS NULL
          AND JSON_OVERLAPS(c.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_CHECKER','PARTNER_CHECKER'))
          AND ms.subject_digest<>cs.subject_digest
          AND NOT EXISTS(SELECT 1 FROM plat_web_delegation x WHERE x.action_code IN ('CREATE','RESET')
            AND ((x.subject=m.actor AND x.controller=c.actor) OR (x.subject=c.actor AND x.controller=m.actor)))
          AND NEW.evidence_digest=UNHEX(SHA2(CONCAT('offline:',LOWER(HEX(p.basis_digest)),':',
              LOWER(HEX(b.reference_digest)),':',LOWER(HEX(b.stored_digest)),':',
              COALESCE(LOWER(HEX(t.reference_digest)),''),':',COALESCE(LOWER(HEX(t.stored_digest)),'none')),256))
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent claim review and exact offline evidence required';
    END IF;
    SET NEW.decided_at=UTC_TIMESTAMP(3);
END$$
CREATE TRIGGER pcf_month_guard BEFORE INSERT ON promo_month FOR EACH ROW
BEGIN
    IF NEW.pcf_web=1 AND (DATABASE() NOT REGEXP '_(test|dev)$' OR NOT EXISTS (
        SELECT 1 FROM pcf_promotion d JOIN plat_web_admin m ON m.actor=d.actor AND m.revision=d.actor_revision
        JOIN plat_web_custody_activation ma ON ma.actor=m.actor AND ma.active_revision=m.revision
        JOIN plat_web_custody_subject ms ON ms.actor=m.actor
        WHERE d.decision_id=NEW.decision_id AND d.club_id=NEW.club_id AND d.promoter_id=NEW.promoter_id
          AND d.operation='SEAL' AND d.settle_month=NEW.settle_month
          AND m.identity_source='INDEPENDENT' AND m.enabled=1 AND m.must_rotate=0 AND m.retired_at IS NULL
          AND JSON_OVERLAPS(m.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','PARTNER_MAKER')) FOR SHARE)
        OR NOT EXISTS (SELECT 1 FROM fin_promoter_commission_ledger l
            WHERE l.club_id=NEW.club_id AND l.promoter_id=NEW.promoter_id AND l.settle_month=NEW.settle_month
            GROUP BY l.club_id,l.promoter_id,l.settle_month
            HAVING COUNT(*)=NEW.entries AND SUM(l.commission_delta_cents)=NEW.net_cents
              AND SUM(IF(l.event_type='FEE_SETTLED_EARN',l.commission_delta_cents,0))=NEW.earned_cents
              AND SUM(IF(l.event_type='ONLINE_REFUND_CLAWBACK',-l.commission_delta_cents,0))=NEW.refund_cents
              AND SUM(IF(l.event_type='COMPLIANCE_PENALTY_CLAWBACK',-l.commission_delta_cents,0))=NEW.penalty_cents
              AND SUM(IF(l.event_type='PENALTY_RELEASE_ON_REFUND',l.commission_delta_cents,0))=NEW.release_cents)
        ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 invalid monthly seal';
    END IF;
END$$

-- Preserve every V035 state transition and the legacy authority branch.
DROP TRIGGER promo_claim_step$$
CREATE TRIGGER promo_claim_step BEFORE UPDATE ON merchant_promo_request FOR EACH ROW
BEGIN
    IF NEW.request_id<>OLD.request_id OR NEW.club_id<>OLD.club_id OR NEW.promoter_id<>OLD.promoter_id
        OR NEW.kind<>OLD.kind OR NEW.amount_cents<>OLD.amount_cents OR NEW.applicant_user_id<>OLD.applicant_user_id
        OR NEW.created_at<>OLD.created_at
        OR NOT(NEW.invoice_club_id<=>OLD.invoice_club_id) OR NOT(NEW.invoice_media_id<=>OLD.invoice_media_id)
        OR NOT(NEW.rebate_club_id<=>OLD.rebate_club_id) OR NOT(NEW.settle_month<=>OLD.settle_month)
        OR OLD.state IN ('CONVERTED','PAID','REJECTED')
        OR (OLD.state='REVIEWED' AND (NEW.state NOT IN ('REJECTED','CONVERTED','PAID')
            OR NOT(OLD.reviewed_by<=>NEW.reviewed_by) OR NOT(OLD.review_ref<=>NEW.review_ref) OR OLD.tax_cents<>NEW.tax_cents))
        OR (OLD.state<>'REVIEWED' AND NEW.state NOT IN ('REVIEWED','REJECTED'))
        OR (OLD.settle_month IS NULL AND (NEW.state<>'REJECTED' OR NOT(OLD.reviewed_by<=>NEW.reviewed_by)
            OR NOT(OLD.review_ref<=>NEW.review_ref) OR OLD.tax_cents<>NEW.tax_cents))
        OR (NEW.state<>'CONVERTED' AND NOT EXISTS (
            SELECT 1 FROM promo_decision d WHERE d.target_id=NEW.request_id AND d.club_id=NEW.club_id
              AND d.promoter_id=NEW.promoter_id AND d.amount_cents=NEW.amount_cents
              AND d.operation=CASE WHEN OLD.settle_month IS NULL THEN 'DENY_LEGACY'
                  WHEN NEW.state='REVIEWED' THEN 'REVIEW' WHEN NEW.state='PAID' THEN 'PAY' ELSE 'DENY' END
              AND d.settle_month=COALESCE(OLD.settle_month,DATE_FORMAT(OLD.created_at+INTERVAL 8 HOUR,'%Y-%m'))
              AND (NEW.state<>'REVIEWED' OR (d.actor=NEW.reviewed_by AND d.tax_cents=NEW.tax_cents
                  AND LOWER(HEX(d.evidence_digest))=NEW.review_ref)) FOR SHARE)
            AND NOT EXISTS (
            SELECT 1 FROM pcf_verified d
              JOIN plat_web_admin a ON a.actor=d.actor AND a.revision=d.actor_revision
              LEFT JOIN plat_web_custody_activation aa ON aa.actor=a.actor AND aa.active_revision=a.revision
              LEFT JOIN plat_web_custody_subject asu ON asu.actor=a.actor
            WHERE d.target_id=NEW.request_id AND d.club_id=NEW.club_id AND d.promoter_id=NEW.promoter_id
              AND d.amount_cents=NEW.amount_cents AND d.settle_month=OLD.settle_month AND d.tax_cents=NEW.tax_cents
              AND a.identity_source='INDEPENDENT' AND a.enabled=1 AND a.must_rotate=0 AND a.retired_at IS NULL
              AND (
                (NEW.state='REJECTED' AND d.operation='DENY' AND JSON_OVERLAPS(a.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','PARTNER_MAKER')))
                OR (DATABASE() REGEXP '_(test|dev)$' AND aa.actor IS NOT NULL AND asu.actor IS NOT NULL AND (
                    (NEW.state='REVIEWED' AND d.operation='REVIEW' AND d.actor=NEW.reviewed_by
                      AND d.evidence_digest=UNHEX(NEW.review_ref) AND JSON_OVERLAPS(a.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','PARTNER_MAKER')))
                    OR (NEW.state='PAID' AND d.operation='PAY' AND JSON_OVERLAPS(a.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_CHECKER','PARTNER_CHECKER'))
                      AND EXISTS (SELECT 1 FROM pcf_promotion p
                        JOIN plat_web_admin m ON m.actor=p.actor AND m.revision=p.actor_revision
                        JOIN plat_web_custody_activation ma ON ma.actor=m.actor AND ma.active_revision=m.revision
        JOIN plat_web_custody_subject ms ON ms.actor=m.actor
                        WHERE p.decision_id=d.prior_decision AND p.operation='REVIEW'
                          AND p.club_id=d.club_id AND p.promoter_id=d.promoter_id AND p.target_id=d.target_id
                          AND p.settle_month=d.settle_month AND p.amount_cents=d.amount_cents AND p.tax_cents=d.tax_cents
                          AND p.basis_digest=d.basis_digest AND p.actor=NEW.reviewed_by AND p.evidence_digest=UNHEX(NEW.review_ref)
                          AND m.identity_source='INDEPENDENT' AND m.enabled=1 AND m.must_rotate=0 AND m.retired_at IS NULL
          AND JSON_OVERLAPS(m.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','PARTNER_MAKER'))
                          AND ms.subject_digest<>asu.subject_digest
                          AND NOT EXISTS (SELECT 1 FROM plat_web_delegation x WHERE x.action_code IN ('CREATE','RESET')
                            AND ((x.subject=a.actor AND x.controller=m.actor) OR (x.subject=m.actor AND x.controller=a.actor))))
                    )
                ))
              ) FOR SHARE))
        OR (NEW.state='CONVERTED' AND EXISTS (SELECT 1 FROM pcf_promotion d
            WHERE d.club_id=NEW.club_id AND d.promoter_id=NEW.promoter_id AND d.target_id=NEW.request_id
              AND d.settle_month=NEW.settle_month AND d.amount_cents=NEW.amount_cents AND d.tax_cents=0
              AND d.operation='REVIEW' AND d.actor=NEW.reviewed_by AND d.evidence_digest=UNHEX(NEW.review_ref)
              AND (DATABASE() NOT REGEXP '_(test|dev)$' OR NOT EXISTS (
                SELECT 1 FROM plat_web_admin m
                JOIN plat_web_custody_activation ma ON ma.actor=m.actor AND ma.active_revision=m.revision
        JOIN plat_web_custody_subject ms ON ms.actor=m.actor
                WHERE m.actor=d.actor AND m.revision=d.actor_revision AND m.identity_source='INDEPENDENT' AND m.enabled=1 AND m.must_rotate=0 AND m.retired_at IS NULL
          AND JSON_OVERLAPS(m.roles_json,JSON_ARRAY('SUPER_ADMIN','FINANCE_MAKER','PARTNER_MAKER'))
              ))
            FOR SHARE))
        OR (NEW.state='CONVERTED' AND NOT EXISTS (SELECT 1 FROM club_fee_rebate_ledger l
            WHERE l.club_id=NEW.rebate_club_id AND l.biz_type='PROMO_CONVERSION'
              AND l.idempotency_key=CONCAT('PROMO:',NEW.request_id) AND l.avail_delta_cents=NEW.amount_cents FOR SHARE)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 invalid promoter claim transition';
    END IF;
END$$
DELIMITER ;
ALTER TABLE promo_month DROP FOREIGN KEY promo_month_ibfk_1;
