-- Detached APP verification only. These are immutable matching decisions, not
-- cash balances, withdrawal permissions or a substitute for a provider bill.
CREATE TABLE wx_app_review (
    club_id BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    reason ENUM('CONFLICT','ORIGINAL','INELIGIBLE','AMBIGUOUS_LOCK','INVALID_RECEIPT','SIGNED_MISMATCH',
                'SIGNATURE_REPLAY','SIGNATURE_REORDER','MULTIPLE_TERMINALS') NOT NULL,
    conflict_digest BINARY(32) NULL,
    proofs JSON NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,action_id),
    FOREIGN KEY (club_id,action_id) REFERENCES wx_app_dispatch(club_id,action_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE wx_app_resolution (
    club_id BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    sp_mchid VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt_key VARCHAR(72) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt_digest BINARY(32) NOT NULL,
    binding BINARY(32) NOT NULL,
    notice_signature_digest BINARY(32) NULL,
    query_digest BINARY(32) NOT NULL,
    signature_digest BINARY(32) NOT NULL,
    nonce_digest BINARY(32) NOT NULL,
    transcript_digest BINARY(32) NOT NULL,
    query_signed_s BIGINT UNSIGNED NOT NULL,
    second_query_digest BINARY(32) NOT NULL,
    second_signature_digest BINARY(32) NOT NULL,
    second_nonce_digest BINARY(32) NOT NULL,
    second_transcript_digest BINARY(32) NOT NULL,
    second_signed_s BIGINT UNSIGNED NOT NULL,
    outcome ENUM('PAID','CLOSED_UNPAID') NOT NULL,
    transaction_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
    paid_at DATETIME(3) NULL,
    paid_order_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(outcome='PAID',order_id,NULL)) STORED,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,action_id),
    UNIQUE (club_id,paid_order_id),
    UNIQUE (sp_mchid,receipt_key),
    UNIQUE (transaction_id),
    UNIQUE (signature_digest),
    UNIQUE (second_signature_digest),
    CHECK (signature_digest<>second_signature_digest AND nonce_digest<>second_nonce_digest
           AND transcript_digest<>second_transcript_digest AND query_signed_s<=second_signed_s),
    CHECK ((LEFT(receipt_key,2)='N:' AND notice_signature_digest IS NOT NULL)
        OR (LEFT(receipt_key,2)='Q:' AND notice_signature_digest IS NULL
            AND receipt_digest IN (query_digest,second_query_digest))),
    CHECK ((outcome='PAID')=(transaction_id IS NOT NULL) AND (outcome='PAID')=(paid_at IS NOT NULL)),
    FOREIGN KEY (club_id,order_id,action_id) REFERENCES fin_action(club_id,order_id,action_id),
    FOREIGN KEY (club_id,action_id,sp_mchid) REFERENCES wx_app_attempt(club_id,action_id,sp_mchid),
    FOREIGN KEY (sp_mchid,receipt_key) REFERENCES wx_app_receipt(sp_mchid,receipt_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- The key alone is insufficient: the same service merchant can serve many clubs.
DELIMITER $$
CREATE TRIGGER wx_resolution_match BEFORE INSERT ON wx_app_resolution FOR EACH ROW
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM wx_app_receipt r
        JOIN wx_app_attempt a USING(club_id,action_id,sp_mchid)
        JOIN wx_app_dispatch d USING(club_id,action_id)
        WHERE a.club_id=NEW.club_id AND a.action_id=NEW.action_id AND a.order_id=NEW.order_id
          AND a.binding=NEW.binding AND r.sp_mchid=NEW.sp_mchid AND r.receipt_key=NEW.receipt_key
          AND r.payload_digest=NEW.receipt_digest AND BINARY r.outcome=BINARY NEW.outcome
          AND (r.transaction_id<=>NEW.transaction_id) AND (r.paid_at<=>NEW.paid_at)
          AND (d.transaction_id<=>NEW.transaction_id) AND (d.observed_paid_at<=>NEW.paid_at)
          AND d.state=IF(NEW.outcome='PAID','PAID_EVIDENCE','CLOSED_EVIDENCE')
          AND d.conflict_digest IS NULL
          AND NOT EXISTS (SELECT 1 FROM wx_app_receipt extra WHERE extra.club_id=r.club_id
              AND extra.action_id=r.action_id AND extra.outcome<>'PENDING' AND extra.receipt_key<>r.receipt_key)
          AND NOT EXISTS (SELECT 1 FROM wx_app_review x WHERE x.club_id=a.club_id AND x.action_id=a.action_id)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='WX_RESOLUTION_MISMATCH';
    END IF;
END$$
DELIMITER ;

CREATE TRIGGER wx_resolution_no_update BEFORE UPDATE ON wx_app_resolution FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_RESOLUTION';
CREATE TRIGGER wx_resolution_no_delete BEFORE DELETE ON wx_app_resolution FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_RESOLUTION';
CREATE TRIGGER wx_review_no_update BEFORE UPDATE ON wx_app_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_REVIEW';
CREATE TRIGGER wx_review_no_delete BEFORE DELETE ON wx_app_review FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_WX_REVIEW';
