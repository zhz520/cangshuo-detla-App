-- Only a referral. No arbitrary payload, merchant account number, configuration,
-- credit, payout or authority to activate a payment route travels with the ticket.
CREATE TABLE merchant_payment_change (
    club_id BIGINT UNSIGNED NOT NULL,
    request_id BIGINT UNSIGNED NOT NULL,
    opened_by_staff_id BIGINT UNSIGNED NOT NULL,
    category ENUM('SUBJECT','SETTLEMENT','AUTHORIZATION') NOT NULL,
    reason_code ENUM('REGISTRATION_CHANGED','BANK_CHANGED','GRANT_EXPIRING','SUSPENDED') NOT NULL,
    opened_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,request_id),
    KEY ix_merchant_change_inbox (opened_at,club_id,request_id),
    KEY ix_merchant_change_category (club_id,category,opened_at),
    FOREIGN KEY (club_id,opened_by_staff_id) REFERENCES club_staff(club_id,staff_id),
    CHECK ((category='SUBJECT' AND reason_code='REGISTRATION_CHANGED')
        OR (category='SETTLEMENT' AND reason_code='BANK_CHANGED')
        OR (category='AUTHORIZATION' AND reason_code IN ('GRANT_EXPIRING','SUSPENDED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE merchant_payment_change_receipt (
    club_id BIGINT UNSIGNED NOT NULL,
    request_id BIGINT UNSIGNED NOT NULL,
    handled_by BIGINT UNSIGNED NOT NULL,
    outcome ENUM('REFERRED','DECLINED') NOT NULL,
    handled_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,request_id),
    FOREIGN KEY (club_id,request_id) REFERENCES merchant_payment_change(club_id,request_id),
    FOREIGN KEY (handled_by) REFERENCES gov_operator(actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER merchant_change_no_update BEFORE UPDATE ON merchant_payment_change FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable referral';
CREATE TRIGGER merchant_change_no_delete BEFORE DELETE ON merchant_payment_change FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable referral';
CREATE TRIGGER merchant_receipt_no_update BEFORE UPDATE ON merchant_payment_change_receipt FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable receipt';
CREATE TRIGGER merchant_receipt_no_delete BEFORE DELETE ON merchant_payment_change_receipt FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable receipt';

-- A merchant can be the assigned support agent for the same buyer. Neither
-- reviews nor their images may disclose an order/user key to join against that
-- conversation. Allocate independent references also for pre-existing reviews.
CREATE TABLE merchant_review_ref (
    club_id BIGINT UNSIGNED NOT NULL,
    review_ref BINARY(16) NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (club_id,review_ref),
    UNIQUE (club_id,order_id,player_profile_id),
    FOREIGN KEY (club_id,order_id,player_profile_id)
        REFERENCES player_review(club_id,order_id,player_profile_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO merchant_review_ref(club_id,review_ref,order_id,player_profile_id)
SELECT club_id,RANDOM_BYTES(16),order_id,player_profile_id FROM player_review;

CREATE TRIGGER merchant_review_ref_insert AFTER INSERT ON player_review FOR EACH ROW
INSERT INTO merchant_review_ref(club_id,review_ref,order_id,player_profile_id)
VALUES(NEW.club_id,RANDOM_BYTES(16),NEW.order_id,NEW.player_profile_id);
