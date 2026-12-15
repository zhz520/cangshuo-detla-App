-- The V050 custodian map consumes, but does not certify, an existing identity
-- reference. Recusal compares only its independent opaque subject with V044's
-- custodian subject. Unknown, suspended, deleted or revoked identities never match.
CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_subject_recusal AS
SELECT u.user_id,s.actor,a.revision
FROM usr_account u JOIN plat_lc_person_subject p
  ON p.person_ref=UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(u.id_card_hash)),256))
  AND p.revoked_at IS NULL
JOIN plat_web_custody_subject s ON s.subject_digest<>p.subject_digest
JOIN plat_web_admin a ON a.actor=s.actor
JOIN plat_web_custody_activation z ON z.actor=a.actor AND z.active_revision=a.revision
WHERE u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
  AND LOWER(u.id_card_hash) REGEXP '^[0-9a-f]{64}$'
  AND NOT EXISTS(SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=u.user_id)
  AND a.identity_source='INDEPENDENT' AND a.enabled=1 AND a.must_rotate=0 AND a.retired_at IS NULL;

CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_correction_recusal AS
SELECT f.club_id,f.action_id,r.actor,r.revision
FROM fin_action f JOIN trd_order o USING(club_id,order_id)
JOIN pcf_subject_recusal r ON r.user_id=o.customer_user_id
WHERE f.channel='WECHAT_ISV_PS' AND f.adjusts_action_id IS NULL;

-- An individual's verified tax identity can identify the payee. A company
-- representative alone cannot verify the firm's complete beneficiary roster.
CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_promo_recusal AS
SELECT p.promoter_id,p.user_id,r.actor,r.revision
FROM plat_promoter p JOIN usr_account u USING(user_id)
JOIN pcf_subject_recusal r USING(user_id)
WHERE p.promoter_status='ACTIVE' AND p.entity_type='NATURAL_PERSON'
  AND p.linked_club_id=0 AND p.settlement_channel='PERSONAL_TAX_WITHHOLD'
  AND BINARY LOWER(u.id_card_hash)=BINARY LOWER(p.tax_id_or_idcard_hash)
  AND (EXISTS(SELECT 1 FROM promo_decision d JOIN promo_grant g USING(token_digest)
            JOIN gov_operator signer ON signer.actor=d.actor
          WHERE d.promoter_id=p.promoter_id AND d.operation='CERTIFY' AND d.target_id=d.promoter_id
            AND g.promoter_id=d.promoter_id AND g.operation=d.operation
            AND g.target_id=d.target_id AND g.actor=d.actor AND g.club_id<=>d.club_id
            AND g.expires_at>d.decided_at AND g.revoked_at IS NULL AND signer.revoked_at IS NULL
            AND LOWER(HEX(d.evidence_digest))=p.esign_promoter_contract_id)
       OR EXISTS(SELECT 1 FROM pcf_contract k JOIN pcf_admission m USING(promoter_id,subject_digest)
          WHERE k.promoter_id=p.promoter_id AND m.outcome='AWAITING_CONTRACT'
            AND LOWER(HEX(k.receipt_digest))=p.esign_promoter_contract_id));

CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_correction_pair AS
SELECT t.ticket_id,t.club_id,t.original_id,t.evidence_digest
FROM pcf_ticket t JOIN pcf_verdict v USING(ticket_id,maker)
JOIN pcf_correction_recusal m ON m.club_id=t.club_id AND m.action_id=t.original_id
  AND m.actor=t.maker AND m.revision=t.maker_revision
JOIN pcf_correction_recusal c ON c.club_id=t.club_id AND c.action_id=t.original_id
  AND c.actor=v.checker AND c.revision=v.checker_revision
WHERE t.finding='WRONG_CONTROL_AMOUNT' AND v.outcome='APPROVED';

CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_live_claim_review AS
SELECT q.request_id,q.club_id,q.promoter_id,d.decision_id,d.actor,d.actor_revision
FROM merchant_promo_request q JOIN pcf_promotion d
  ON d.operation='REVIEW' AND d.club_id=q.club_id AND d.promoter_id=q.promoter_id AND d.target_id=q.request_id
  AND d.settle_month=q.settle_month AND d.amount_cents=q.amount_cents AND d.tax_cents=q.tax_cents
  AND d.actor=q.reviewed_by AND d.evidence_digest=UNHEX(q.review_ref)
JOIN pcf_promo_recusal r ON r.promoter_id=q.promoter_id AND r.user_id=q.applicant_user_id
  AND r.actor=d.actor AND r.revision=d.actor_revision
JOIN club_tenant t ON t.club_id=q.club_id AND t.promoter_id=q.promoter_id
WHERE q.kind='WITHHOLD' AND t.is_official_demo=0 AND t.club_status<>'CLOSED';

DELIMITER $$
CREATE TRIGGER pcf_recheck_ticket BEFORE INSERT ON pcf_ticket FOR EACH ROW
FOLLOWS pcf_ticket_authority
BEGIN
    IF NEW.finding='WRONG_CONTROL_AMOUNT' AND NOT EXISTS (
        SELECT 1 FROM pcf_correction_recusal r WHERE r.club_id=NEW.club_id AND r.action_id=NEW.original_id
          AND r.actor=NEW.maker AND r.revision=NEW.maker_revision FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent buyer recusal required';
    END IF;
END$$

CREATE TRIGGER pcf_recheck_verdict BEFORE INSERT ON pcf_verdict FOR EACH ROW
FOLLOWS pcf_check_verdict
BEGIN
    IF EXISTS (
        SELECT 1 FROM pcf_ticket t WHERE t.ticket_id=NEW.ticket_id AND t.finding='WRONG_CONTROL_AMOUNT'
          AND NOT EXISTS (
            SELECT 1 FROM pcf_correction_recusal m JOIN pcf_correction_recusal c USING(club_id,action_id)
            WHERE m.club_id=t.club_id AND m.action_id=t.original_id
              AND m.actor=t.maker AND m.revision=t.maker_revision
              AND c.actor=NEW.checker AND c.revision=NEW.checker_revision FOR SHARE
          ) FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent buyer recusal required';
    END IF;
END$$

CREATE TRIGGER pcf_recheck_correction_post BEFORE INSERT ON fin_action FOR EACH ROW
FOLLOWS gov_adj_action_guard
BEGIN
    IF NEW.adjusts_action_id IS NOT NULL AND BINARY LEFT(NEW.evidence_ref,4)=BINARY 'pcf:' AND NOT EXISTS (
        SELECT 1 FROM pcf_correction_pair p WHERE p.club_id=NEW.club_id AND p.original_id=NEW.adjusts_action_id
          AND p.evidence_digest=NEW.request_digest AND BINARY NEW.evidence_ref=BINARY CONCAT('pcf:',p.ticket_id)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent buyer recusal required';
    END IF;
END$$

CREATE TRIGGER pcf_recheck_correction_apply BEFORE INSERT ON pcf_adjustment FOR EACH ROW
FOLLOWS pcf_adjust_guard
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pcf_correction_pair p WHERE p.club_id=NEW.club_id AND p.original_id=NEW.original_id
          AND p.ticket_id=NEW.ticket_id FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent buyer recusal required';
    END IF;
END$$

CREATE TRIGGER pcf_recheck_promotion BEFORE INSERT ON pcf_promotion FOR EACH ROW
FOLLOWS pcf_promotion_guard
BEGIN
    IF NEW.operation='SEAL' AND NOT EXISTS (
        SELECT 1 FROM pcf_promo_recusal r JOIN club_tenant t ON t.promoter_id=r.promoter_id
        WHERE t.club_id=NEW.club_id AND t.is_official_demo=0 AND t.club_status<>'CLOSED'
          AND r.promoter_id=NEW.promoter_id AND r.actor=NEW.actor AND r.revision=NEW.actor_revision FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent beneficiary recusal required';
    END IF;
    IF NEW.operation IN ('REVIEW','PAY') AND NOT EXISTS (
        SELECT 1 FROM merchant_promo_request q JOIN pcf_promo_recusal r
          ON r.promoter_id=q.promoter_id AND r.user_id=q.applicant_user_id
        JOIN club_tenant t ON t.club_id=q.club_id AND t.promoter_id=q.promoter_id
        WHERE q.request_id=NEW.target_id AND q.club_id=NEW.club_id AND q.promoter_id=NEW.promoter_id
          AND q.kind='WITHHOLD' AND q.settle_month=NEW.settle_month AND q.amount_cents=NEW.amount_cents
          AND t.is_official_demo=0 AND t.club_status<>'CLOSED'
          AND r.actor=NEW.actor AND r.revision=NEW.actor_revision
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent beneficiary recusal required';
    END IF;
    IF NEW.operation='PAY' AND NOT EXISTS (
        SELECT 1 FROM pcf_live_claim_review p WHERE p.request_id=NEW.target_id AND p.club_id=NEW.club_id
          AND p.promoter_id=NEW.promoter_id AND p.decision_id=NEW.prior_decision
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 current independent reviewer required';
    END IF;
END$$

CREATE TRIGGER pcf_recheck_period BEFORE INSERT ON promo_month FOR EACH ROW
FOLLOWS pcf_month_guard
BEGIN
    IF NEW.pcf_web=1 AND NOT EXISTS (
        SELECT 1 FROM pcf_promotion d JOIN pcf_promo_recusal r ON r.promoter_id=d.promoter_id
          AND r.actor=d.actor AND r.revision=d.actor_revision
        JOIN club_tenant t ON t.club_id=d.club_id AND t.promoter_id=d.promoter_id
        WHERE d.decision_id=NEW.decision_id AND d.club_id=NEW.club_id AND d.promoter_id=NEW.promoter_id
          AND d.operation='SEAL' AND d.settle_month=NEW.settle_month
          AND t.is_official_demo=0 AND t.club_status<>'CLOSED' FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent beneficiary recusal required';
    END IF;
END$$

CREATE TRIGGER pcf_recheck_claim_proof BEFORE INSERT ON pcf_document FOR EACH ROW
FOLLOWS pcf_claim_proof
BEGIN
    IF NEW.purpose IN ('TRANSFER','TAX') AND NOT EXISTS (
        SELECT 1 FROM pcf_live_claim_review p WHERE p.request_id=NEW.claim_id AND p.club_id=NEW.club_id
          AND p.actor=NEW.registered_by AND p.actor_revision=NEW.actor_revision FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent beneficiary recusal required';
    END IF;
END$$

CREATE TRIGGER pcf_recheck_claim_state BEFORE UPDATE ON merchant_promo_request FOR EACH ROW
FOLLOWS promo_claim_step
BEGIN
    -- Match only exact V046 browser decisions. Legacy signed transitions have
    -- no matching Web provenance, and retain their original authorization path.
    IF OLD.state<>NEW.state AND NEW.state IN ('REVIEWED','CONVERTED','PAID') AND EXISTS (
        SELECT 1 FROM pcf_promotion d WHERE d.target_id=NEW.request_id AND d.club_id=NEW.club_id
          AND d.promoter_id=NEW.promoter_id AND d.amount_cents=NEW.amount_cents
          AND d.operation='REVIEW' AND d.settle_month=NEW.settle_month AND d.tax_cents=NEW.tax_cents
          AND d.actor=NEW.reviewed_by AND d.evidence_digest=UNHEX(NEW.review_ref)
          AND (NEW.kind<>'WITHHOLD' OR NOT EXISTS (
            SELECT 1 FROM pcf_promo_recusal r JOIN club_tenant t ON t.promoter_id=r.promoter_id
            WHERE t.club_id=NEW.club_id AND t.is_official_demo=0 AND t.club_status<>'CLOSED'
              AND r.promoter_id=NEW.promoter_id AND r.user_id=NEW.applicant_user_id
              AND r.actor=d.actor AND r.revision=d.actor_revision
          ) OR (NEW.state='PAID' AND NOT EXISTS (
            SELECT 1 FROM pcf_promotion z JOIN pcf_promo_recusal r ON r.promoter_id=z.promoter_id
              AND r.actor=z.actor AND r.revision=z.actor_revision
            WHERE z.operation='PAY' AND z.prior_decision=d.decision_id AND z.basis_digest=d.basis_digest
              AND z.club_id=NEW.club_id AND z.promoter_id=NEW.promoter_id AND z.target_id=NEW.request_id
              AND z.settle_month=NEW.settle_month AND z.amount_cents=NEW.amount_cents AND z.tax_cents=NEW.tax_cents
              AND r.user_id=NEW.applicant_user_id
          ))) FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 current independent beneficiary recusal required';
    END IF;
END$$
DELIMITER ;
