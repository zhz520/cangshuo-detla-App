ALTER TABLE product ADD COLUMN archived_at DATETIME(3) NULL;

CREATE TABLE IF NOT EXISTS merchant_storefront (
    club_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    hours VARCHAR(100) NOT NULL,
    public_license_media_id BIGINT UNSIGNED NULL,
    price_list_media_id BIGINT UNSIGNED NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(club_id,public_license_media_id) REFERENCES media_file(club_id,media_id),
    FOREIGN KEY(club_id,price_list_media_id) REFERENCES media_file(club_id,media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS merchant_audit (
    club_id BIGINT UNSIGNED NOT NULL,
    audit_id BIGINT UNSIGNED NOT NULL,
    staff_id BIGINT UNSIGNED NOT NULL,
    action VARCHAR(40) NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    previous_value VARCHAR(255) NOT NULL,
    new_value VARCHAR(255) NOT NULL,
    reason VARCHAR(255) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,audit_id),
    KEY ix_merchant_target (club_id,action,target_id,created_at),
    FOREIGN KEY (club_id,staff_id) REFERENCES club_staff(club_id,staff_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER IF NOT EXISTS merchant_audit_no_update BEFORE UPDATE ON merchant_audit
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable merchant audit';
CREATE TRIGGER IF NOT EXISTS merchant_audit_no_delete BEFORE DELETE ON merchant_audit
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable merchant audit';

CREATE TABLE IF NOT EXISTS merchant_shift (
    club_id BIGINT UNSIGNED NOT NULL,
    staff_id BIGINT UNSIGNED NOT NULL,
    start_at DATETIME(3) NOT NULL,
    end_at DATETIME(3) NOT NULL,
    state ENUM('PLANNED','STARTED','FINISHED','CANCELLED') NOT NULL DEFAULT 'PLANNED',
    PRIMARY KEY (club_id,staff_id,start_at),
    KEY ix_due (club_id,state,start_at,end_at),
    CHECK (end_at > start_at),
    FOREIGN KEY (club_id,staff_id) REFERENCES club_staff(club_id,staff_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS merchant_dispatch_notice (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    voice_text VARCHAR(512) NOT NULL,
    strong_reminder BOOLEAN NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,order_id,player_profile_id),
    KEY ix_dispatch_player(club_id,player_profile_id,created_at),
    FOREIGN KEY (club_id,order_id) REFERENCES trd_order(club_id,order_id),
    FOREIGN KEY (club_id,player_profile_id) REFERENCES club_player_profile(club_id,player_profile_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS merchant_promo_request (
    request_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    promoter_id BIGINT UNSIGNED NOT NULL,
    rebate_club_id BIGINT UNSIGNED NULL,
    applicant_user_id BIGINT UNSIGNED NOT NULL,
    kind ENUM('REBATE','BANK_INVOICE') NOT NULL,
    amount_cents BIGINT NOT NULL,
    state ENUM('PENDING_TAX','REVIEWED','CONVERTED','REJECTED','PENDING_INVOICE','PAID') NOT NULL,
    invoice_club_id BIGINT UNSIGNED NULL,
    invoice_media_id BIGINT UNSIGNED NULL,
    reviewed_by BIGINT UNSIGNED NULL,
    review_ref VARCHAR(64) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY ix_promo_request(club_id,promoter_id,state),
    UNIQUE KEY uk_invoice(invoice_club_id,invoice_media_id),
    UNIQUE KEY uk_promo_review(review_ref),
    CHECK (amount_cents>0 AND (reviewed_by IS NULL OR reviewed_by<>applicant_user_id)),
    CHECK (state NOT IN ('REVIEWED','CONVERTED','PAID') OR (reviewed_by IS NOT NULL AND review_ref IS NOT NULL)),
    CHECK ((kind='REBATE' AND rebate_club_id IS NOT NULL AND invoice_media_id IS NULL
        AND state IN ('PENDING_TAX','REVIEWED','REJECTED','CONVERTED')) OR
        (kind='BANK_INVOICE' AND rebate_club_id IS NULL AND invoice_club_id IS NOT NULL AND invoice_media_id IS NOT NULL
        AND state IN ('PENDING_INVOICE','REVIEWED','REJECTED','PAID'))),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(rebate_club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(promoter_id) REFERENCES plat_promoter(promoter_id),
    FOREIGN KEY(applicant_user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY(invoice_club_id,invoice_media_id) REFERENCES media_file(club_id,media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS merchant_refund_responsibility (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    refund_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    initial_staff_id BIGINT UNSIGNED NOT NULL,
    reason VARCHAR(255) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    confirmed_staff_id BIGINT UNSIGNED NULL,
    confirmed_at DATETIME(3) NULL,
    PRIMARY KEY(club_id,refund_id),
    CHECK(CHAR_LENGTH(TRIM(reason))>0 AND (confirmed_staff_id IS NULL OR initial_staff_id<>confirmed_staff_id)),
    CHECK((confirmed_staff_id IS NULL)=(confirmed_at IS NULL)),
    FOREIGN KEY(club_id,order_id,refund_id) REFERENCES trd_order_refund(club_id,order_id,refund_id),
    FOREIGN KEY(club_id,order_id,player_profile_id) REFERENCES player_earning(club_id,order_id,player_profile_id),
    FOREIGN KEY(club_id,initial_staff_id) REFERENCES club_staff(club_id,staff_id),
    FOREIGN KEY(club_id,confirmed_staff_id) REFERENCES club_staff(club_id,staff_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER IF NOT EXISTS immutable_responsibility BEFORE UPDATE ON merchant_refund_responsibility FOR EACH ROW
BEGIN
    IF OLD.confirmed_staff_id IS NOT NULL OR NEW.confirmed_staff_id IS NULL OR
        NEW.club_id<>OLD.club_id OR NEW.order_id<>OLD.order_id OR NEW.refund_id<>OLD.refund_id OR
        NEW.player_profile_id<>OLD.player_profile_id OR NEW.initial_staff_id<>OLD.initial_staff_id OR
        NEW.created_at<>OLD.created_at OR BINARY NEW.reason<>BINARY OLD.reason THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 IMMUTABLE_RESPONSIBILITY';
    END IF;
END$$
DELIMITER ;
CREATE TRIGGER IF NOT EXISTS responsibility_no_delete BEFORE DELETE ON merchant_refund_responsibility
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable responsibility';

ALTER TABLE fin_player_withdraw ADD UNIQUE KEY uk_club_withdraw(club_id,withdraw_id);
ALTER TABLE media_file
    MODIFY scope ENUM('STORE','CHAT','EVIDENCE','REVIEW','WITHDRAW_EVIDENCE') NOT NULL,
    ADD withdrawal_id BIGINT UNSIGNED NULL,
    ADD FOREIGN KEY(club_id,withdrawal_id) REFERENCES fin_player_withdraw(club_id,withdraw_id),
    ADD CHECK ((scope='WITHDRAW_EVIDENCE')=(withdrawal_id IS NOT NULL)),
    ADD CHECK (scope<>'WITHDRAW_EVIDENCE' OR (public_path IS NULL AND content IS NOT NULL
        AND mime_type IN ('image/png','image/jpeg')));

DELIMITER $$
CREATE TRIGGER immutable_withdraw_evidence BEFORE UPDATE ON media_file FOR EACH ROW
BEGIN
    IF OLD.scope='WITHDRAW_EVIDENCE' OR NEW.scope='WITHDRAW_EVIDENCE' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 IMMUTABLE_WITHDRAW_EVIDENCE';
    END IF;
END$$
CREATE TRIGGER retain_withdraw_evidence BEFORE DELETE ON media_file FOR EACH ROW
BEGIN
    IF OLD.scope='WITHDRAW_EVIDENCE' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 IMMUTABLE_WITHDRAW_EVIDENCE';
    END IF;
END$$
DELIMITER ;
