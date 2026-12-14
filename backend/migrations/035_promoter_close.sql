-- Grants are pinned to a single signed scope. The platform verifier has no issuance path.
CREATE TABLE promo_grant (
    token_digest BINARY(32) PRIMARY KEY,
    actor BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED,
    promoter_id BIGINT UNSIGNED NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    operation ENUM('CERTIFY','DECLINE','FREEZE','PENALTY','RELEASE','SEAL','REVIEW','DENY','DENY_LEGACY','PAY') NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3),
    FOREIGN KEY(actor) REFERENCES gov_operator(actor),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(promoter_id) REFERENCES plat_promoter(promoter_id),
    CHECK(club_id IS NOT NULL OR operation IN ('CERTIFY','DECLINE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE promo_decision (
    decision_id BIGINT UNSIGNED PRIMARY KEY,
    actor BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED,
    promoter_id BIGINT UNSIGNED NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    operation ENUM('CERTIFY','DECLINE','FREEZE','PENALTY','RELEASE','SEAL','REVIEW','DENY','DENY_LEGACY','PAY') NOT NULL,
    settle_month CHAR(7) NOT NULL,
    amount_cents BIGINT NOT NULL,
    tax_cents BIGINT NOT NULL,
    token_digest BINARY(32) NOT NULL UNIQUE,
    key_digest BINARY(32) NOT NULL,
    snapshot_digest BINARY(32) NOT NULL,
    proof_digest BINARY(32) NOT NULL UNIQUE,
    evidence_digest BINARY(32) NOT NULL UNIQUE,
    prior_decision BIGINT UNSIGNED,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    op_group VARCHAR(12) GENERATED ALWAYS AS
        (CASE WHEN operation IN ('PENALTY','RELEASE') THEN 'DISPOSE'
              WHEN operation IN ('CERTIFY','DECLINE') THEN 'ADMISSION' ELSE operation END) STORED,
    op_period CHAR(7) GENERATED ALWAYS AS (IF(operation='SEAL',settle_month,'')) STORED,
    op_club BIGINT UNSIGNED GENERATED ALWAYS AS (COALESCE(club_id,0)) STORED,
    UNIQUE KEY ux_promo_once(op_club,promoter_id,target_id,op_group,op_period),
    UNIQUE KEY ux_promo_key(actor,key_digest),
    UNIQUE KEY ux_promo_decision(club_id,promoter_id,decision_id),
    FOREIGN KEY(actor) REFERENCES gov_operator(actor),
    FOREIGN KEY(token_digest) REFERENCES promo_grant(token_digest),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(promoter_id) REFERENCES plat_promoter(promoter_id),
    FOREIGN KEY(prior_decision) REFERENCES promo_decision(decision_id),
    CHECK((operation IN ('PENALTY','RELEASE','PAY'))=(prior_decision IS NOT NULL)),
    CHECK(club_id IS NOT NULL OR operation IN ('CERTIFY','DECLINE')),
    CHECK(amount_cents>=0 AND tax_cents>=0 AND (tax_cents=0 OR (tax_cents<amount_cents AND operation IN ('REVIEW','PAY'))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE promo_month (
    club_id BIGINT UNSIGNED NOT NULL,
    promoter_id BIGINT UNSIGNED NOT NULL,
    settle_month CHAR(7) NOT NULL,
    decision_id BIGINT UNSIGNED NOT NULL UNIQUE,
    entries BIGINT NOT NULL,
    earned_cents BIGINT NOT NULL,
    refund_cents BIGINT NOT NULL,
    penalty_cents BIGINT NOT NULL,
    release_cents BIGINT NOT NULL,
    net_cents BIGINT NOT NULL,
    PRIMARY KEY(club_id,promoter_id,settle_month),
    FOREIGN KEY(club_id,promoter_id,decision_id) REFERENCES promo_decision(club_id,promoter_id,decision_id),
    CHECK(entries>0 AND earned_cents>=0 AND refund_cents>=0 AND penalty_cents>=0 AND release_cents>=0),
    CHECK(net_cents=earned_cents-refund_cents-penalty_cents+release_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Existing invoices still require private evidence. Personal withholding is a separate route.
ALTER TABLE merchant_promo_request
    DROP CHECK merchant_promo_request_chk_3,
    MODIFY kind ENUM('REBATE','BANK_INVOICE','WITHHOLD') NOT NULL,
    ADD settle_month CHAR(7),
    ADD tax_cents BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT promo_month_tax CHECK(tax_cents>=0 AND tax_cents<amount_cents AND (tax_cents=0 OR kind='WITHHOLD')),
    ADD CONSTRAINT promo_month_kind CHECK (
      (kind='REBATE' AND rebate_club_id IS NOT NULL AND invoice_media_id IS NULL AND invoice_club_id IS NULL
          AND state IN ('PENDING_TAX','REVIEWED','REJECTED','CONVERTED')) OR
      (kind='BANK_INVOICE' AND rebate_club_id IS NULL AND invoice_club_id IS NOT NULL AND invoice_media_id IS NOT NULL
          AND state IN ('PENDING_INVOICE','REVIEWED','REJECTED','PAID')) OR
      (kind='WITHHOLD' AND rebate_club_id IS NULL AND invoice_club_id IS NULL AND invoice_media_id IS NULL
          AND state IN ('PENDING_TAX','REVIEWED','REJECTED','PAID')));

CREATE TRIGGER promo_decision_lock BEFORE UPDATE ON promo_decision FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable promoter decision';
CREATE TRIGGER promo_decision_keep BEFORE DELETE ON promo_decision FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable promoter decision';
CREATE TRIGGER promo_month_lock BEFORE UPDATE ON promo_month FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable promoter period';
CREATE TRIGGER promo_month_keep BEFORE DELETE ON promo_month FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable promoter period';
CREATE TRIGGER promo_claim_keep BEFORE DELETE ON merchant_promo_request FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable promoter claim';

CREATE SQL SECURITY INVOKER VIEW promo_open_hold AS
SELECT d.club_id,d.promoter_id,d.target_id order_id,d.decision_id FROM promo_decision d
WHERE d.operation='FREEZE' AND NOT EXISTS(SELECT 1 FROM promo_decision f WHERE f.prior_decision=d.decision_id);

-- Cross-month debts and reservations are netted only within one promoter AND one source club.
CREATE SQL SECURITY INVOKER VIEW promo_balance AS
SELECT e.club_id,e.promoter_id,e.earned,e.monthly,e.net,
    e.paid+COALESCE(r.paid,0) paid,COALESCE(r.held,0) held,
    GREATEST(0,e.paid+COALESCE(r.paid,0)-e.net) recovery,
    IF(e.held OR h.club_id IS NOT NULL,e.net,0) frozen,
    IF(e.held OR h.club_id IS NOT NULL,0,GREATEST(0,LEAST(e.net,COALESCE(m.sealed,0))
        -e.paid-COALESCE(r.paid,0)-COALESCE(r.held,0))) payable,
    m.period_month
FROM (
    SELECT club_id,promoter_id,SUM(commission_delta_cents) net,
        SUM(IF(event_type IN ('FEE_SETTLED_EARN','ONLINE_REFUND_CLAWBACK'),commission_delta_cents,0)) earned,
        SUM(IF(settle_month=DATE_FORMAT(UTC_TIMESTAMP()+INTERVAL 8 HOUR,'%Y-%m'),commission_delta_cents,0)) monthly,
        SUM(IF(payout_status IN ('PAID','CREDITED_TO_REBATE'),commission_delta_cents,0)) paid,
        MAX(payout_status='FROZEN_VIOLATION') held
    FROM fin_promoter_commission_ledger GROUP BY club_id,promoter_id
) e LEFT JOIN (
    SELECT club_id,promoter_id,SUM(net_cents) sealed,MAX(settle_month) period_month
    FROM promo_month GROUP BY club_id,promoter_id
) m USING(club_id,promoter_id)
LEFT JOIN (
    SELECT club_id,promoter_id,SUM(IF(state IN ('CONVERTED','PAID'),amount_cents,0)) paid,
        SUM(IF(state IN ('PENDING_TAX','PENDING_INVOICE','REVIEWED'),amount_cents,0)) held
    FROM merchant_promo_request GROUP BY club_id,promoter_id
) r USING(club_id,promoter_id)
LEFT JOIN (SELECT DISTINCT club_id,promoter_id FROM promo_open_hold) h USING(club_id,promoter_id);

DELIMITER $$
CREATE TRIGGER promo_invoice_lock BEFORE UPDATE ON media_file FOR EACH ROW
BEGIN
    IF EXISTS (SELECT 1 FROM merchant_promo_request r
        WHERE r.invoice_club_id=OLD.club_id AND r.invoice_media_id=OLD.media_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable promoter invoice';
    END IF;
END$$

CREATE TRIGGER promo_operator_check BEFORE INSERT ON promo_decision FOR EACH ROW
BEGIN
    IF NOT EXISTS (SELECT 1 FROM promo_grant g JOIN gov_operator a USING(actor)
        WHERE g.token_digest=NEW.token_digest AND g.actor=NEW.actor AND (g.club_id <=> NEW.club_id)
        AND g.promoter_id=NEW.promoter_id AND g.target_id=NEW.target_id AND g.operation=NEW.operation
        AND g.revoked_at IS NULL AND g.expires_at>UTC_TIMESTAMP(3) AND a.revoked_at IS NULL FOR SHARE)
      OR (NEW.prior_decision IS NOT NULL AND NOT EXISTS (SELECT 1 FROM promo_decision p
          WHERE p.decision_id=NEW.prior_decision AND p.club_id=NEW.club_id AND p.promoter_id=NEW.promoter_id
          AND p.target_id=NEW.target_id AND p.actor<>NEW.actor AND p.amount_cents=NEW.amount_cents
          AND p.tax_cents=NEW.tax_cents AND p.operation=IF(NEW.operation='PAY','REVIEW','FREEZE'))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent promoter approval required';
    END IF;
END$$

CREATE TRIGGER promo_closed_book BEFORE INSERT ON fin_promoter_commission_ledger FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM promo_month m WHERE m.club_id=NEW.club_id AND m.promoter_id=NEW.promoter_id
        AND m.settle_month>=NEW.settle_month FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 closed promoter period';
    END IF;
END$$

CREATE TRIGGER promo_claim_start BEFORE INSERT ON merchant_promo_request FOR EACH ROW
BEGIN
    IF NEW.state NOT IN ('PENDING_TAX','PENDING_INVOICE') OR NEW.reviewed_by IS NOT NULL
        OR NEW.review_ref IS NOT NULL OR NEW.tax_cents<>0 OR NOT EXISTS(
           SELECT 1 FROM promo_month m JOIN plat_promoter p USING(promoter_id)
           WHERE m.club_id=NEW.club_id AND m.promoter_id=NEW.promoter_id AND m.settle_month=NEW.settle_month
             AND p.user_id=NEW.applicant_user_id AND p.promoter_status='ACTIVE' FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 promoter period required';
    END IF;
END$$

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
                  AND LOWER(HEX(d.evidence_digest))=NEW.review_ref)) FOR SHARE))
        OR (NEW.state='CONVERTED' AND NOT EXISTS (SELECT 1 FROM club_fee_rebate_ledger l
            WHERE l.club_id=NEW.rebate_club_id AND l.biz_type='PROMO_CONVERSION'
              AND l.idempotency_key=CONCAT('PROMO:',NEW.request_id) AND l.avail_delta_cents=NEW.amount_cents FOR SHARE)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 invalid promoter claim transition';
    END IF;
END$$
DELIMITER ;
