-- Preserve historical decisions and stamp only new Web effects. An old Web
-- review without a frozen scope is intentionally not eligible for settlement.
ALTER TABLE pcf_promotion ADD COLUMN source_scope_digest BINARY(32);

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

-- Source-club interests include historical assignments and sales. A missing
-- mapping for a known participant is unresolved, never evidence of separation.
CREATE SQL SECURITY INVOKER VIEW pcf_store_participant AS
SELECT club_id,owner_user_id user_id FROM club_tenant
UNION SELECT club_id,user_id FROM club_staff
UNION SELECT club_id,user_id FROM club_member_binding
UNION SELECT club_id,user_id FROM club_player_profile
UNION SELECT club_id,customer_user_id FROM trd_order
UNION SELECT club_id,created_by FROM club_invite_code;

CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_store_legal AS
SELECT w.club_id,w.user_id,w.application_id,w.license_digest,
    UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(HEX(k.person_digest))),256)) applicant_ref,
    UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(HEX(k.principal_digest))),256)) principal_ref
FROM plat_lc_review w JOIN usr_merchant_intake i USING(application_id,user_id,request_mac)
JOIN club_tenant t ON t.club_id=w.club_id AND t.owner_user_id=w.user_id
  AND BINARY t.esign_service_contract_id=BINARY LOWER(HEX(w.service_digest))
  AND BINARY t.esign_poa_contract_id=BINARY COALESCE(LOWER(HEX(w.mandate_digest)),'')
  AND (w.purpose<>'TRANSFER' OR w.previous_club_revision<t.lifecycle_revision)
JOIN gov_proof k ON k.application_id=w.application_id AND k.user_id=w.user_id
  AND k.stage='LICENSE' AND k.result='LICENSE_LIVE' AND k.evidence_digest=w.license_digest
WHERE w.purpose IN ('OPEN','TRANSFER') AND i.state='OPENED'
  AND w.decided_at<w.expires_at
  AND NOT EXISTS(SELECT 1 FROM plat_lc_review z WHERE z.club_id=w.club_id AND z.purpose IN ('OPEN','TRANSFER')
    AND (z.decided_at>w.decided_at OR z.decided_at=w.decided_at AND z.application_id>w.application_id));

-- If any legacy opening is recorded, require the complete current proof chain
-- for the latest one. Missing documents are not equivalent to no opening.
CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_store_legacy_legal AS
SELECT d.club_id,i.user_id,i.application_id,k.evidence_digest license_digest,
    UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(HEX(k.person_digest))),256)) applicant_ref,
    UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(HEX(k.principal_digest))),256)) principal_ref
FROM gov_decision d
JOIN gov_grant g ON g.token_digest=d.token_digest AND g.club_id IS NULL AND g.operation='OPEN'
  AND g.target_id=d.target_id AND g.actor=d.actor AND g.expires_at>d.decided_at AND g.revoked_at IS NULL
JOIN gov_operator issuer ON issuer.actor=d.actor AND issuer.revoked_at IS NULL
JOIN gov_decision v ON v.target_id=d.target_id AND v.operation='REVIEW' AND v.club_id IS NULL
  AND v.decided_at<=d.decided_at AND v.evidence_digest=d.evidence_digest AND v.actor<>d.actor
JOIN gov_grant gv ON gv.token_digest=v.token_digest AND gv.club_id IS NULL AND gv.operation='REVIEW'
  AND gv.target_id=v.target_id AND gv.actor=v.actor AND gv.expires_at>v.decided_at AND gv.revoked_at IS NULL
JOIN gov_operator reviewer ON reviewer.actor=v.actor AND reviewer.revoked_at IS NULL
  AND reviewer.person_digest<>issuer.person_digest
JOIN usr_merchant_intake i ON i.application_id=d.target_id AND i.state='OPENED'
JOIN club_tenant t ON t.club_id=d.club_id AND t.owner_user_id=i.user_id
JOIN gov_proof k ON k.application_id=i.application_id AND k.user_id=i.user_id AND k.stage='LICENSE'
  AND k.result='LICENSE_LIVE' AND k.received_at<=d.decided_at
JOIN gov_proof s ON s.application_id=i.application_id AND s.user_id=i.user_id AND s.stage='SERVICE'
  AND s.person_digest=k.person_digest AND s.principal_digest=k.principal_digest AND s.received_at<=d.decided_at
LEFT JOIN gov_proof m ON m.application_id=i.application_id AND m.user_id=i.user_id AND m.stage='MANDATE'
  AND m.person_digest=k.person_digest AND m.principal_digest=k.principal_digest AND m.received_at<=d.decided_at
WHERE d.operation='OPEN' AND i.declared_delegate=(m.user_id IS NOT NULL)
  AND i.declared_delegate=(k.person_digest<>k.principal_digest)
  AND BINARY t.esign_service_contract_id=BINARY LOWER(HEX(s.evidence_digest))
  AND BINARY t.esign_poa_contract_id=BINARY COALESCE(LOWER(HEX(m.evidence_digest)),'')
  AND NOT EXISTS(SELECT 1 FROM gov_decision n WHERE n.club_id=d.club_id AND n.operation='OPEN'
    AND (n.decided_at>d.decided_at OR n.decided_at=d.decided_at AND n.decision_id>d.decision_id));

CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_store_snapshot AS
SELECT t.club_id,t.promoter_id,t.owner_user_id,t.lifecycle_revision,
    UNHEX(SHA2(CONCAT('A15_STORE_V1:',t.club_id,':',t.owner_user_id,':',t.lifecycle_revision,':',t.promoter_id,':',
      SHA2(t.company_name,256),':',SHA2(t.unified_credit_code,256),':',SHA2(t.legal_person_name,256),':',
      SHA2(t.license_image_private_key,256),':',SHA2(t.promoter_invite_code,256),':',SHA2(p.promo_code_norm,256),':',
      SHA2(t.esign_service_contract_id,256),':',SHA2(t.esign_poa_contract_id,256),':',p.pcf_revision),256)) scope_digest
FROM club_tenant t JOIN plat_promoter p ON p.promoter_id=t.promoter_id
WHERE t.is_official_demo=0 AND t.club_status<>'CLOSED';

-- One independently vetted relationship receipt covers only the current
-- operator revision, source store, current ownership/legal snapshot and
-- its recorded recruitment authorization. No application-facing issuance.
CREATE TABLE pcf_store_clearance (
    receipt_digest BINARY(32) PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    promoter_id BIGINT UNSIGNED NOT NULL,
    actor BIGINT UNSIGNED NOT NULL,
    actor_revision BIGINT UNSIGNED NOT NULL,
    scope_digest BINARY(32) NOT NULL,
    principal_ref BINARY(32) NOT NULL,
    license_digest BINARY(32) NOT NULL,
    issued_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3),
    INDEX ix_pcf_store_review(club_id,promoter_id,actor,actor_revision,expires_at),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(promoter_id) REFERENCES plat_promoter(promoter_id),
    FOREIGN KEY(actor,actor_revision) REFERENCES plat_web_custody_activation(actor,active_revision),
    FOREIGN KEY(principal_ref) REFERENCES plat_lc_person_subject(person_ref),
    CHECK(expires_at>issued_at AND expires_at<=issued_at+INTERVAL 1 HOUR)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER pcf_store_clearance_issue BEFORE INSERT ON pcf_store_clearance FOR EACH ROW
BEGIN
    IF BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1')
        OR NEW.revoked_at IS NOT NULL OR NEW.receipt_digest=REPEAT(X'00',32) OR NEW.license_digest=REPEAT(X'00',32)
        OR NOT EXISTS(SELECT 1 FROM pcf_store_snapshot t WHERE t.club_id=NEW.club_id AND t.promoter_id=NEW.promoter_id
          AND t.scope_digest=NEW.scope_digest FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent source club clearance required';
    END IF;
    SET NEW.issued_at=UTC_TIMESTAMP(3),NEW.expires_at=UTC_TIMESTAMP(3)+INTERVAL 1 HOUR;
END$$
CREATE TRIGGER pcf_store_clearance_revoke BEFORE UPDATE ON pcf_store_clearance FOR EACH ROW
BEGIN
    IF BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1')
        OR OLD.revoked_at IS NOT NULL OR NEW.revoked_at IS NULL
        OR NEW.receipt_digest<>OLD.receipt_digest OR NEW.club_id<>OLD.club_id OR NEW.promoter_id<>OLD.promoter_id
        OR NEW.actor<>OLD.actor OR NEW.actor_revision<>OLD.actor_revision OR NEW.scope_digest<>OLD.scope_digest
        OR NEW.license_digest<>OLD.license_digest OR NEW.principal_ref<>OLD.principal_ref
        OR NEW.issued_at<>OLD.issued_at OR NEW.expires_at<>OLD.expires_at THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent source club clearance revocation required';
    END IF;
    SET NEW.revoked_at=UTC_TIMESTAMP(3);
END$$
DELIMITER ;
CREATE TRIGGER pcf_store_clearance_keep BEFORE DELETE ON pcf_store_clearance FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable source club clearance';

-- An individual's verified tax identity can identify the payee. A company
-- representative alone cannot verify the firm's complete beneficiary roster.
CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_promo_recusal AS
SELECT p.promoter_id,p.user_id,r.actor,r.revision,snap.club_id,
  UNHEX(SHA2(CONCAT('A15_REVIEW_V1:',HEX(snap.scope_digest),':',HEX(c.principal_ref),':',HEX(c.license_digest)),256)) scope_digest
FROM plat_promoter p JOIN usr_account u USING(user_id)
JOIN pcf_subject_recusal r USING(user_id)
JOIN plat_web_custody_subject actor_subject ON actor_subject.actor=r.actor
JOIN plat_lc_person_subject payee ON payee.person_ref=UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(u.id_card_hash)),256))
JOIN pcf_store_snapshot snap ON snap.promoter_id=p.promoter_id
JOIN pcf_store_clearance c ON c.club_id=snap.club_id AND c.promoter_id=p.promoter_id
  AND c.actor=r.actor AND c.actor_revision=r.revision AND c.scope_digest=snap.scope_digest
  AND c.issued_at<=UTC_TIMESTAMP(3) AND c.expires_at>UTC_TIMESTAMP(3) AND c.revoked_at IS NULL
JOIN plat_lc_person_subject principal ON principal.person_ref=c.principal_ref AND principal.revoked_at IS NULL
JOIN usr_account own ON own.user_id=snap.owner_user_id
LEFT JOIN pcf_store_legal legal ON legal.club_id=snap.club_id AND legal.user_id=snap.owner_user_id
LEFT JOIN plat_lc_person_subject applicant ON applicant.person_ref=legal.applicant_ref
LEFT JOIN pcf_store_legacy_legal old_legal ON old_legal.club_id=snap.club_id AND old_legal.user_id=snap.owner_user_id
LEFT JOIN plat_lc_person_subject old_applicant ON old_applicant.person_ref=old_legal.applicant_ref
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
            AND LOWER(HEX(k.receipt_digest))=p.esign_promoter_contract_id))
  AND own.account_status='ACTIVE' AND own.age_status='ADULT_VERIFIED'
  AND principal.subject_digest NOT IN (actor_subject.subject_digest,payee.subject_digest)
  AND (
    -- Native decisions outrank legacy. If the latest applicable adjudication
    -- does not corroborate current rights, do not fall back to offline evidence.
    (EXISTS(SELECT 1 FROM plat_lc_review w WHERE w.club_id=snap.club_id AND w.purpose IN ('OPEN','TRANSFER'))
      AND legal.license_digest=c.license_digest AND legal.principal_ref=c.principal_ref
      AND legal.applicant_ref=UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(own.id_card_hash)),256))
      AND applicant.revoked_at IS NULL AND applicant.subject_digest NOT IN (actor_subject.subject_digest,payee.subject_digest))
    OR (NOT EXISTS(SELECT 1 FROM plat_lc_review w WHERE w.club_id=snap.club_id AND w.purpose IN ('OPEN','TRANSFER'))
      AND (NOT EXISTS(SELECT 1 FROM gov_decision old WHERE old.club_id=snap.club_id AND old.operation='OPEN')
        OR (old_legal.license_digest=c.license_digest AND old_legal.principal_ref=c.principal_ref
          AND old_legal.applicant_ref=UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(own.id_card_hash)),256))
          AND old_applicant.revoked_at IS NULL
          AND old_applicant.subject_digest NOT IN (actor_subject.subject_digest,payee.subject_digest))))
  )
  AND NOT EXISTS(
    SELECT 1 FROM pcf_store_clearance later
    WHERE later.club_id=c.club_id AND later.promoter_id=c.promoter_id AND later.scope_digest=c.scope_digest
      AND later.issued_at>=c.issued_at AND (later.license_digest<>c.license_digest OR later.principal_ref<>c.principal_ref)
  )
  AND NOT EXISTS(
    SELECT 1 FROM pcf_store_participant r0 LEFT JOIN usr_account u0 ON u0.user_id=r0.user_id
    LEFT JOIN plat_lc_person_subject m0 ON m0.person_ref=UNHEX(SHA2(CONCAT('LC_PERSON_V1:',LOWER(u0.id_card_hash)),256))
    WHERE r0.club_id=snap.club_id AND (
      m0.person_ref IS NULL OR m0.revoked_at IS NOT NULL OR m0.subject_digest IN (actor_subject.subject_digest,payee.subject_digest)));

CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_correction_pair AS
SELECT t.ticket_id,t.club_id,t.original_id,t.evidence_digest
FROM pcf_ticket t JOIN pcf_verdict v USING(ticket_id,maker)
JOIN pcf_correction_recusal m ON m.club_id=t.club_id AND m.action_id=t.original_id
  AND m.actor=t.maker AND m.revision=t.maker_revision
JOIN pcf_correction_recusal c ON c.club_id=t.club_id AND c.action_id=t.original_id
  AND c.actor=v.checker AND c.revision=v.checker_revision
WHERE t.finding='WRONG_CONTROL_AMOUNT' AND v.outcome='APPROVED';

CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW pcf_live_claim_review AS
SELECT q.request_id,q.club_id,q.promoter_id,d.decision_id,d.actor,d.actor_revision,d.source_scope_digest
FROM merchant_promo_request q JOIN pcf_promotion d
  ON d.operation='REVIEW' AND d.club_id=q.club_id AND d.promoter_id=q.promoter_id AND d.target_id=q.request_id
  AND d.settle_month=q.settle_month AND d.amount_cents=q.amount_cents AND d.tax_cents=q.tax_cents
  AND d.actor=q.reviewed_by AND d.evidence_digest=UNHEX(q.review_ref)
JOIN pcf_promo_recusal r ON r.promoter_id=q.promoter_id AND r.user_id=q.applicant_user_id AND r.club_id=q.club_id
  AND r.actor=d.actor AND r.revision=d.actor_revision AND r.scope_digest=d.source_scope_digest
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
    -- The writer never chooses this scope. Store precisely the independent
    -- evidence used at the moment of each positive immutable decision.
    SET NEW.source_scope_digest=NULL;
    IF NEW.operation='SEAL' THEN
        SET NEW.source_scope_digest=(
            SELECT r.scope_digest FROM pcf_promo_recusal r
            WHERE r.club_id=NEW.club_id AND r.promoter_id=NEW.promoter_id
              AND r.actor=NEW.actor AND r.revision=NEW.actor_revision LIMIT 1
        );
    ELSEIF NEW.operation IN ('REVIEW','PAY') THEN
        SET NEW.source_scope_digest=(
            SELECT r.scope_digest FROM merchant_promo_request q JOIN pcf_promo_recusal r
              ON r.promoter_id=q.promoter_id AND r.user_id=q.applicant_user_id AND r.club_id=q.club_id
            JOIN promo_month m ON m.club_id=q.club_id AND m.promoter_id=q.promoter_id AND m.settle_month=q.settle_month
            WHERE q.request_id=NEW.target_id AND q.club_id=NEW.club_id AND q.promoter_id=NEW.promoter_id
              AND q.kind='WITHHOLD' AND q.settle_month=NEW.settle_month AND q.amount_cents=NEW.amount_cents
              AND r.actor=NEW.actor AND r.revision=NEW.actor_revision
              AND (m.pcf_web=0 OR EXISTS(SELECT 1 FROM pcf_promotion seal
                WHERE seal.decision_id=m.pcf_web_id AND seal.operation='SEAL'
                  AND seal.club_id=m.club_id AND seal.promoter_id=m.promoter_id AND seal.settle_month=m.settle_month
                  AND seal.source_scope_digest=r.scope_digest))
            LIMIT 1
        );
    END IF;
    IF NEW.operation<>'DENY' AND NEW.source_scope_digest IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent beneficiary recusal and current accounting scope required';
    END IF;
    IF NEW.operation='PAY' AND NOT EXISTS (
        SELECT 1 FROM pcf_live_claim_review p WHERE p.request_id=NEW.target_id AND p.club_id=NEW.club_id
          AND p.promoter_id=NEW.promoter_id AND p.decision_id=NEW.prior_decision
          AND p.source_scope_digest=NEW.source_scope_digest
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 current independently reviewed accounting scope required';
    END IF;
END$$

CREATE TRIGGER pcf_recheck_period BEFORE INSERT ON promo_month FOR EACH ROW
FOLLOWS pcf_month_guard
BEGIN
    IF NEW.pcf_web=1 AND NOT EXISTS (
        SELECT 1 FROM pcf_promotion d JOIN pcf_promo_recusal r ON r.promoter_id=d.promoter_id AND r.club_id=d.club_id
          AND r.actor=d.actor AND r.revision=d.actor_revision
        JOIN club_tenant t ON t.club_id=d.club_id AND t.promoter_id=d.promoter_id
        WHERE d.decision_id=NEW.decision_id AND d.club_id=NEW.club_id AND d.promoter_id=NEW.promoter_id
          AND d.operation='SEAL' AND d.settle_month=NEW.settle_month AND d.source_scope_digest=r.scope_digest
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
            SELECT 1 FROM pcf_promo_recusal r JOIN club_tenant t ON t.club_id=r.club_id AND t.promoter_id=r.promoter_id
            WHERE t.club_id=NEW.club_id AND t.is_official_demo=0 AND t.club_status<>'CLOSED'
              AND r.promoter_id=NEW.promoter_id AND r.user_id=NEW.applicant_user_id
              AND r.actor=d.actor AND r.revision=d.actor_revision AND r.scope_digest=d.source_scope_digest
          ) OR (NEW.state='PAID' AND NOT EXISTS (
            SELECT 1 FROM pcf_promotion z JOIN pcf_promo_recusal r ON r.promoter_id=z.promoter_id AND r.club_id=z.club_id
              AND r.actor=z.actor AND r.revision=z.actor_revision
            WHERE z.operation='PAY' AND z.prior_decision=d.decision_id AND z.basis_digest=d.basis_digest
              AND z.club_id=NEW.club_id AND z.promoter_id=NEW.promoter_id AND z.target_id=NEW.request_id
              AND z.settle_month=NEW.settle_month AND z.amount_cents=NEW.amount_cents AND z.tax_cents=NEW.tax_cents
              AND r.user_id=NEW.applicant_user_id AND d.source_scope_digest=z.source_scope_digest
              AND r.scope_digest=z.source_scope_digest
          ))) FOR SHARE
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 current independent beneficiary recusal required';
    END IF;
END$$
DELIMITER ;
