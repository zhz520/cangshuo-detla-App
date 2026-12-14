-- Opt-in localhost lab only. No seed data, grants, existing order or payment mutations.
CREATE TABLE lab_flash_sale (
    club_id BIGINT UNSIGNED NOT NULL, sale_id BIGINT UNSIGNED NOT NULL,
    sku_id BIGINT UNSIGNED NOT NULL, creator_staff_id BIGINT UNSIGNED NOT NULL,
    original_cents BIGINT UNSIGNED NOT NULL, sale_cents BIGINT UNSIGNED NOT NULL,
    opens_at DATETIME(3) NOT NULL, closes_at DATETIME(3) NOT NULL,
    capacity INT UNSIGNED NOT NULL, available INT UNSIGNED NOT NULL,
    phase ENUM('UPCOMING','OPEN','ENDED') NOT NULL DEFAULT 'UPCOMING',
    stock_check ENUM('PENDING','BALANCED','BLOCKED') NOT NULL DEFAULT 'PENDING',
    checked_at DATETIME(3),
    PRIMARY KEY(club_id,sale_id), KEY ix_flash_time(club_id,phase,opens_at,closes_at),
    KEY ix_flash_sku(club_id,sku_id,closes_at),
    FOREIGN KEY(club_id,sku_id) REFERENCES product_sku(club_id,sku_id),
    FOREIGN KEY(club_id,creator_staff_id) REFERENCES club_staff(club_id,staff_id),
    CHECK(opens_at<closes_at AND capacity BETWEEN 1 AND 10000 AND available<=capacity),
    CHECK(sale_cents>0 AND sale_cents<original_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE lab_flash_hold (
    club_id BIGINT UNSIGNED NOT NULL, sale_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL, buyer_id BIGINT UNSIGNED NOT NULL,
    sale_cents BIGINT UNSIGNED NOT NULL, held_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,order_id), UNIQUE(club_id,sale_id,buyer_id),
    FOREIGN KEY(club_id,sale_id) REFERENCES lab_flash_sale(club_id,sale_id),
    FOREIGN KEY(club_id,order_id,buyer_id) REFERENCES trd_order(club_id,order_id,customer_user_id),
    FOREIGN KEY(club_id,order_id,sale_cents) REFERENCES trd_order(club_id,order_id,pay_amount_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Separate release receipt; an unpaid cancellation frees the unit, not another purchase by that account.
CREATE TABLE lab_flash_release (
    club_id BIGINT UNSIGNED NOT NULL, order_id BIGINT UNSIGNED NOT NULL,
    released_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,order_id),
    FOREIGN KEY(club_id,order_id) REFERENCES lab_flash_hold(club_id,order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER lab_hold_no_update BEFORE UPDATE ON lab_flash_hold FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_FLASH_HOLD';
CREATE TRIGGER lab_hold_no_delete BEFORE DELETE ON lab_flash_hold FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_FLASH_HOLD';
CREATE TRIGGER lab_release_no_update BEFORE UPDATE ON lab_flash_release FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_FLASH_RELEASE';
CREATE TRIGGER lab_release_no_delete BEFORE DELETE ON lab_flash_release FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_FLASH_RELEASE';

-- Aggregate-only prefilter. No transcripts, message IDs, recipient addresses or contact data.
CREATE TABLE lab_chat_screen (
    club_id BIGINT UNSIGNED NOT NULL, business_day DATE NOT NULL,
    sampled SMALLINT UNSIGNED NOT NULL, risk_counts JSON NOT NULL,
    ai_state ENUM('NOT_VERIFIABLE') NOT NULL,
    alert_state ENUM('NO_RULE_HIT','REVIEW_PENDING') NOT NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,business_day), KEY ix_screen_review(club_id,alert_state,business_day),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    CHECK(sampled<=256 AND JSON_TYPE(risk_counts)='OBJECT' AND JSON_LENGTH(risk_counts)=8)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER lab_screen_no_update BEFORE UPDATE ON lab_chat_screen FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_SCREEN';
CREATE TRIGGER lab_screen_no_delete BEFORE DELETE ON lab_chat_screen FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_SCREEN';

-- Candidates are counts, never a deletion queue or proof of disposability.
CREATE TABLE lab_media_plan (
    club_id BIGINT UNSIGNED NOT NULL, business_day DATE NOT NULL,
    candidate_count BIGINT UNSIGNED NOT NULL, mode ENUM('PREVIEW_ONLY') NOT NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,business_day), FOREIGN KEY(club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Database backups are platform-wide, not attributable to a single shop.
CREATE TABLE lab_backup_check (
    through_hour_utc DATETIME NOT NULL PRIMARY KEY, verified_hours TINYINT UNSIGNED NOT NULL,
    result ENUM('NOT_VERIFIABLE','INCOMPLETE','LAB_READBACK_OK') NOT NULL,
    recorded_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CHECK(verified_hours<=24 AND (result='LAB_READBACK_OK')=(verified_hours=24))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
