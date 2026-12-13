-- Scoped local partner evidence. Never infer a payment from a file or from a posting.
ALTER TABLE fin_action ADD adjusts_action_id BIGINT UNSIGNED NULL,
    ADD CONSTRAINT fk_adjust_source FOREIGN KEY(club_id,order_id,adjusts_action_id)
        REFERENCES fin_action(club_id,order_id,action_id),
    ADD CHECK ((adjusts_action_id IS NULL AND kind NOT IN ('ADJUST_RED','ADJUST_BLUE'))
        OR (adjusts_action_id IS NOT NULL AND kind IN ('ADJUST_RED','ADJUST_BLUE')
            AND channel='INTERNAL' AND parent_no IS NOT NULL AND adjusts_action_id<>action_id));

ALTER TABLE club_tenant ADD settle_hold_days INT UNSIGNED NULL,
    ADD CHECK (settle_hold_days IS NULL OR settle_hold_days BETWEEN 1 AND 24);
ALTER TABLE trd_order ADD wx_share_after DATETIME(3) NULL,
    ADD KEY ix_share_hold(club_id,settled_status,wx_share_after);
DELIMITER $
CREATE TRIGGER wx_share_after_guard BEFORE UPDATE ON trd_order FOR EACH ROW
BEGIN
    IF OLD.wx_share_after IS NOT NULL AND NOT (OLD.wx_share_after<=>NEW.wx_share_after) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_SHARE_HOLD';
    END IF;
END$
DELIMITER ;

-- Never discard an authenticated terminal result just because its lease went stale.
CREATE TABLE wx_settlement_observation (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    source_kind ENUM('POST','QUERY') NOT NULL,
    outcome ENUM('SUCCESS','CLOSED','CONFLICT') NOT NULL,
    result_digest BINARY(32) NOT NULL,
    body_digest BINARY(32) NOT NULL,
    signature_digest BINARY(32) NOT NULL,
    nonce_digest BINARY(32) NOT NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,action_id,signature_digest),
    KEY ix_source_order(club_id,order_id,action_id),
    FOREIGN KEY(club_id,order_id,action_id) REFERENCES fin_action(club_id,order_id,action_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER wx_observation_no_update BEFORE UPDATE ON wx_settlement_observation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';
CREATE TRIGGER wx_observation_no_delete BEFORE DELETE ON wx_settlement_observation FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';

CREATE TABLE wx_settlement_proof (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    payment_id BIGINT UNSIGNED NOT NULL,
    kind ENUM('CUSTOMER_REFUND','SPLIT_AND_UNFREEZE','UNFREEZE','COMMISSION_RETURN') NOT NULL,
    action_no VARCHAR(64) NOT NULL,
    parent_no VARCHAR(64) NOT NULL,
    provider_no VARCHAR(64) NOT NULL,
    amount_cents BIGINT UNSIGNED NOT NULL,
    outcome ENUM('SUCCESS','CLOSED') NOT NULL,
    instruction_digest BINARY(32) NOT NULL,
    body_digest BINARY(32) NOT NULL,
    signature_digest BINARY(32) NOT NULL,
    observed_at DATETIME(3) NOT NULL,
    completed_at DATETIME(3),
    detail_no VARCHAR(64),
    unfreeze_detail VARCHAR(64),
    unfrozen_cents BIGINT UNSIGNED NOT NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,action_id),
    UNIQUE (signature_digest),
    UNIQUE (kind,provider_no),
    CHECK ((outcome='CLOSED' AND kind='CUSTOMER_REFUND' AND completed_at IS NULL)
        OR (outcome='SUCCESS' AND completed_at IS NOT NULL AND completed_at>=observed_at)),
    CHECK ((kind='UNFREEZE')=(amount_cents=0)),
    CHECK ((unfreeze_detail IS NULL)=(unfrozen_cents=0)),
    CHECK (kind IN ('UNFREEZE','SPLIT_AND_UNFREEZE') OR unfrozen_cents=0),
    FOREIGN KEY(club_id,order_id,action_id) REFERENCES fin_action(club_id,order_id,action_id),
    FOREIGN KEY(club_id,payment_id) REFERENCES wx_app_resolution(club_id,action_id),
    FOREIGN KEY(club_id,action_id,signature_digest) REFERENCES wx_settlement_observation(club_id,action_id,signature_digest)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE wx_day_bill (
    club_id BIGINT UNSIGNED NOT NULL,
    config_version BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    receiver_ref VARCHAR(96) NOT NULL,
    sp_mchid VARCHAR(32) NOT NULL,
    app_id VARCHAR(32) NOT NULL,
    channel VARCHAR(24) NOT NULL DEFAULT 'WECHAT_ISV_PS',
    verified TINYINT NOT NULL DEFAULT 1,
    trade_count INT UNSIGNED NOT NULL,
    sharing_count INT UNSIGNED NOT NULL,
    trade_manifest BINARY(32) NOT NULL,
    sharing_manifest BINARY(32) NOT NULL,
    trade_file BINARY(32) NOT NULL,
    sharing_file BINARY(32) NOT NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,config_version,business_day),
    CHECK (channel='WECHAT_ISV_PS' AND verified=1 AND sp_mchid<>receiver_ref),
    CHECK (trade_count BETWEEN 1 AND 20000 AND sharing_count BETWEEN 1 AND 20000),
    FOREIGN KEY(club_id,channel,config_version,receiver_ref,verified)
        REFERENCES pay_config_version(club_id,channel,config_version,receiver_ref,is_verified)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE wx_day_bill_line (
    club_id BIGINT UNSIGNED NOT NULL,
    config_version BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    kind ENUM('PAY','CUSTOMER_REFUND','SPLIT_AND_UNFREEZE','UNFREEZE','COMMISSION_RETURN') NOT NULL,
    action_no VARCHAR(64) NOT NULL,
    provider_no VARCHAR(64) NOT NULL,
    transaction_id VARCHAR(64) NOT NULL,
    attempt_no VARCHAR(64),
    detail_no VARCHAR(64),
    binding BINARY(32),
    amount_cents BIGINT UNSIGNED NOT NULL,
    fee_cents BIGINT NOT NULL,
    face_cents BIGINT UNSIGNED NOT NULL,
    observed_at DATETIME(3) NOT NULL,
    eligible TINYINT NOT NULL,
    PRIMARY KEY(club_id,config_version,business_day,kind,action_no),
    UNIQUE (club_id,config_version,business_day,kind,provider_no),
    CHECK (eligible IN (0,1)),
    FOREIGN KEY(club_id,config_version,business_day) REFERENCES wx_day_bill(club_id,config_version,business_day)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE wx_bill_conflict (
    club_id BIGINT UNSIGNED NOT NULL,
    config_version BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    trade_file BINARY(32) NOT NULL,
    sharing_file BINARY(32) NOT NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,config_version,business_day,trade_file,sharing_file),
    FOREIGN KEY(club_id,config_version,business_day) REFERENCES wx_day_bill(club_id,config_version,business_day)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER wx_settlement_proof_no_update BEFORE UPDATE ON wx_settlement_proof FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';
CREATE TRIGGER wx_settlement_proof_no_delete BEFORE DELETE ON wx_settlement_proof FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';
CREATE TRIGGER wx_day_bill_no_update BEFORE UPDATE ON wx_day_bill FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';
CREATE TRIGGER wx_day_bill_no_delete BEFORE DELETE ON wx_day_bill FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';
CREATE TRIGGER wx_day_bill_line_no_update BEFORE UPDATE ON wx_day_bill_line FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';
CREATE TRIGGER wx_day_bill_line_no_delete BEFORE DELETE ON wx_day_bill_line FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';
CREATE TRIGGER wx_bill_conflict_no_update BEFORE UPDATE ON wx_bill_conflict FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';
CREATE TRIGGER wx_bill_conflict_no_delete BEFORE DELETE ON wx_bill_conflict FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_CHANNEL_EVIDENCE';

-- A posted instruction is historical evidence. A correction must use a new action.
DELIMITER $$
CREATE TRIGGER wx_posted_action_guard BEFORE UPDATE ON fin_action FOR EACH ROW
BEGIN
    IF OLD.state IN ('SUCCESS','CLOSED','FAILED','DISPUTED') AND
       (EXISTS(SELECT 1 FROM wx_pay_member m WHERE m.club_id=OLD.club_id AND m.action_id=OLD.action_id)
        OR EXISTS(SELECT 1 FROM wx_settlement_proof p WHERE p.club_id=OLD.club_id AND p.action_id=OLD.action_id)
        OR EXISTS(SELECT 1 FROM fin_posting l WHERE l.club_id=OLD.club_id AND l.action_id=OLD.action_id)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_POSTED_ACTION';
    END IF;
END$$
DELIMITER ;

-- Acceptance fixes each worker's personal share. A team refund is not a pooled clawback.
CREATE TABLE wx_earning_hold (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    accepted_base_cents BIGINT UNSIGNED NOT NULL,
    accepted_cents BIGINT UNSIGNED NOT NULL,
    rate_bps INT UNSIGNED NOT NULL,
    sole_worker TINYINT UNSIGNED NOT NULL,
    PRIMARY KEY(club_id,order_id,player_profile_id),
    FOREIGN KEY(club_id,order_id,player_profile_id)
        REFERENCES player_earning(club_id,order_id,player_profile_id),
    CHECK(rate_bps BETWEEN 1 AND 10000 AND sole_worker IN (0,1)
        AND accepted_base_cents>0 AND accepted_cents<=accepted_base_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE wx_hold_refund (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    refund_id BIGINT UNSIGNED NOT NULL,
    basis ENUM('SOLE','ASSIGNED','NO_TEAM_DEBIT','REVIEW') NOT NULL,
    owner_id BIGINT UNSIGNED NULL,
    initial_staff_id BIGINT UNSIGNED NULL,
    confirmed_staff_id BIGINT UNSIGNED NULL,
    before_cents BIGINT UNSIGNED NOT NULL,
    after_cents BIGINT UNSIGNED NOT NULL,
    charged_cents BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY(club_id,order_id,refund_id),
    UNIQUE KEY uq_hold_before(club_id,order_id,before_cents),
    FOREIGN KEY(club_id,order_id,refund_id) REFERENCES trd_order_refund(club_id,order_id,refund_id),
    FOREIGN KEY(club_id,order_id,owner_id) REFERENCES wx_earning_hold(club_id,order_id,player_profile_id),
    FOREIGN KEY(club_id,initial_staff_id) REFERENCES club_staff(club_id,staff_id),
    FOREIGN KEY(club_id,confirmed_staff_id) REFERENCES club_staff(club_id,staff_id),
    CHECK(before_cents>after_cents AND after_cents+charged_cents<=before_cents),
    CHECK((basis IN ('ASSIGNED','SOLE') AND owner_id IS NOT NULL) OR
          (basis IN ('REVIEW','NO_TEAM_DEBIT') AND owner_id IS NULL AND charged_cents=0)),
    CHECK((basis='ASSIGNED' AND initial_staff_id IS NOT NULL AND confirmed_staff_id IS NOT NULL
                AND initial_staff_id<>confirmed_staff_id)
          OR (basis<>'ASSIGNED' AND initial_staff_id IS NULL AND confirmed_staff_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER wx_earning_hold_no_update BEFORE UPDATE ON wx_earning_hold FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_EARNING_HOLD';
CREATE TRIGGER wx_earning_hold_no_delete BEFORE DELETE ON wx_earning_hold FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_EARNING_HOLD';
CREATE TRIGGER wx_hold_refund_no_update BEFORE UPDATE ON wx_hold_refund FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_HOLD_REFUND';
CREATE TRIGGER wx_hold_refund_no_delete BEFORE DELETE ON wx_hold_refund FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_HOLD_REFUND';
