-- docs/05 §4.5 does not set a business threshold. One cent is the historical
-- positive-integer fallback; each shop can require a higher amount in cents.
ALTER TABLE club_tenant
    ADD COLUMN minimum_withdraw_cents BIGINT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_minimum_withdraw CHECK (minimum_withdraw_cents > 0);

ALTER TABLE media_file ADD KEY ix_receipt_digest (club_id,scope,sha256);

ALTER TABLE fin_player_withdraw
    ADD COLUMN manual_claim_staff_id BIGINT UNSIGNED NULL,
    ADD COLUMN manual_claimed_at DATETIME(3) NULL,
    ADD COLUMN manual_payee_hint VARCHAR(12) NOT NULL DEFAULT '',
    ADD FOREIGN KEY (club_id,manual_claim_staff_id) REFERENCES club_staff(club_id,staff_id),
    ADD CONSTRAINT ck_manual_claim_pair CHECK ((manual_claim_staff_id IS NULL)=(manual_claimed_at IS NULL));

-- Do not rewrite or delete any legacy pending withdrawals. New submissions
-- serialize on the tenant/player wallet and inspect idx_club_player_status.
-- A submitted receipt is evidence of a possible payout: no automatic release
-- of the frozen funds and no self-certification by the uploader.
DELIMITER $$
CREATE TRIGGER withdraw_claim_owner BEFORE INSERT ON media_file FOR EACH ROW
BEGIN
    IF NEW.scope='WITHDRAW_EVIDENCE' AND NOT EXISTS (
        SELECT 1 FROM fin_player_withdraw w JOIN club_staff s
            ON s.club_id=w.club_id AND s.staff_id=w.manual_claim_staff_id
        WHERE w.club_id=NEW.club_id AND w.withdraw_id=NEW.withdrawal_id
          AND w.withdraw_status='MANUAL_CLAIMED' AND w.payout_method='MANUAL'
          AND s.user_id=NEW.owner_user_id AND s.staff_status='ACTIVE' AND s.user_id<>w.player_user_id
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 CLAIM_OWNER_REQUIRED';
    END IF;
END$$

CREATE TRIGGER withdraw_receipt_guard BEFORE UPDATE ON fin_player_withdraw FOR EACH ROW
BEGIN
    IF NEW.withdraw_status='MANUAL_CLAIMED' THEN
        IF OLD.withdraw_status<>'PENDING_AUDIT' OR OLD.payout_method<>'MANUAL' OR NEW.payout_method<>'MANUAL'
            OR OLD.manual_claim_staff_id IS NOT NULL OR NEW.manual_claimed_at IS NULL
            OR NOT EXISTS (SELECT 1 FROM club_staff s WHERE s.club_id=OLD.club_id
                AND s.staff_id=NEW.manual_claim_staff_id AND s.staff_status='ACTIVE' AND s.user_id<>OLD.player_user_id)
            OR EXISTS (SELECT 1 FROM media_file m WHERE m.club_id=OLD.club_id
                AND m.withdrawal_id=OLD.withdraw_id AND m.scope='WITHDRAW_EVIDENCE') THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 MANUAL_CLAIM_CONFLICT';
        END IF;
    END IF;
    IF OLD.withdraw_status='MANUAL_CLAIMED' AND (NEW.withdraw_status<>'MANUAL_PAID'
        OR NOT (OLD.manual_claim_staff_id <=> NEW.manual_claim_staff_id)
        OR NOT (OLD.manual_claimed_at <=> NEW.manual_claimed_at)
        OR OLD.manual_payee_hint<>NEW.manual_payee_hint) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 MANUAL_CLAIM_LOCKED';
    END IF;
    IF NEW.withdraw_status IN ('MANUAL_CLAIMED','MANUAL_PAID') AND OLD.withdraw_status<>'MANUAL_PAID'
        AND (OLD.withdraw_status NOT IN ('PENDING_AUDIT','MANUAL_CLAIMED') OR OLD.payout_method<>'MANUAL'
             OR EXISTS (SELECT 1 FROM fin_action a WHERE a.club_id=OLD.club_id AND a.kind='WITHDRAW'
                 AND (a.biz_no=OLD.withdraw_no OR a.order_id=OLD.withdraw_id))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 MANUAL_CHANNEL_CONFLICT';
    END IF;
    -- A pre-upgrade pending order with a receipt may be verified but never reclaimed.
    IF OLD.withdraw_status IN ('PENDING_AUDIT','MANUAL_CLAIMED') AND OLD.payout_method='MANUAL' THEN
        IF NEW.withdraw_status='MANUAL_PAID' THEN
            IF NEW.payout_method<>'MANUAL' OR NOT EXISTS (
                SELECT 1 FROM media_file m JOIN club_staff s ON s.club_id=m.club_id
                WHERE m.club_id=OLD.club_id AND m.withdrawal_id=OLD.withdraw_id
                  AND m.scope='WITHDRAW_EVIDENCE' AND m.public_path IS NULL
                  AND CAST(m.media_id AS CHAR)=NEW.manual_voucher_private_key
                  AND s.staff_id=NEW.audit_manager_staff_id AND s.staff_status='ACTIVE'
                  AND m.owner_user_id NOT IN (s.user_id,OLD.player_user_id)
                  AND s.user_id<>OLD.player_user_id
                  AND (OLD.withdraw_status='PENDING_AUDIT' OR EXISTS (
                      SELECT 1 FROM club_staff c WHERE c.club_id=m.club_id
                        AND c.staff_id=OLD.manual_claim_staff_id AND c.user_id=m.owner_user_id))
            ) THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 INDEPENDENT_VOUCHER_REVIEW_REQUIRED';
            END IF;
        ELSEIF (NEW.withdraw_status<>OLD.withdraw_status OR NEW.payout_method<>OLD.payout_method)
            AND EXISTS (SELECT 1 FROM media_file m WHERE m.club_id=OLD.club_id
                AND m.withdrawal_id=OLD.withdraw_id AND m.scope='WITHDRAW_EVIDENCE') THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 PAYOUT_EVIDENCE_PENDING_REVIEW';
        END IF;
    END IF;
END$$
DELIMITER ;
