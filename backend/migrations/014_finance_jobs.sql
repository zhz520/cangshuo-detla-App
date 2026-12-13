-- Keep the timing basis independent of timestamp precision; a refund and a split
-- may commit in the same millisecond. No production payment adapter is enabled.
ALTER TABLE trd_order_refund
    ADD refund_phase ENUM('PRE_SPLIT','POST_SPLIT'),
    ADD KEY ix_refund_day(club_id,refund_status,updated_at);
ALTER TABLE trd_wechat_profit_sharing
    ADD snapshot_promoter_id BIGINT UNSIGNED,
    ADD snapshot_promo_bps INT UNSIGNED,
    ADD CHECK ((snapshot_promoter_id IS NULL AND snapshot_promo_bps IS NULL) OR
        (snapshot_promoter_id IS NOT NULL AND snapshot_promo_bps IS NOT NULL AND snapshot_promo_bps<=10000)),
    ADD KEY ix_split_day(club_id,ps_status,split_completed_at);
ALTER TABLE trd_order ADD KEY ix_order_timeouts(club_id,order_status,created_at);
ALTER TABLE cs_boss_lock_record ADD KEY ix_expire_by_club(club_id,lock_status,expire_at);
ALTER TABLE club_member_binding ADD KEY ix_member_day(club_id,joined_at);
ALTER TABLE cs_performance_ledger ADD KEY ix_perf_day(club_id,occurred_at);

CREATE TABLE club_daily_report (
    club_id BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    new_members BIGINT UNSIGNED NOT NULL,
    paid_orders BIGINT UNSIGNED NOT NULL,
    paid_customers BIGINT UNSIGNED NOT NULL,
    paid_cents BIGINT NOT NULL,
    refunded_cents BIGINT NOT NULL,
    split_cash_cents BIGINT NOT NULL,
    rebate_cents BIGINT NOT NULL,
    split_return_cents BIGINT NOT NULL,
    rebate_return_cents BIGINT NOT NULL,
    cs_performance_cents BIGINT NOT NULL,
    player_earned_cents BIGINT NOT NULL,
    computed_at DATETIME(3) NOT NULL,
    PRIMARY KEY(club_id,business_day),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE club_finance_check (
    club_id BIGINT UNSIGNED NOT NULL,
    business_day DATE NOT NULL,
    check_no TINYINT UNSIGNED NOT NULL,
    result ENUM('PASS','FAIL','NOT_VERIFIABLE') NOT NULL,
    anomaly_count BIGINT UNSIGNED NOT NULL,
    reason VARCHAR(80) NOT NULL,
    checked_at DATETIME(3) NOT NULL,
    PRIMARY KEY(club_id,business_day,check_no),
    CHECK (check_no BETWEEN 1 AND 9),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- A charge belongs to one successful customer refund. A later offset belongs
-- to one separate, same-club earning of that same player. Neither is editable.
ALTER TABLE player_earning ADD KEY ix_player_debt(club_id,player_profile_id,recovery_due_cents);
CREATE TABLE player_recovery_posting (
    posting_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    refund_id BIGINT UNSIGNED,
    source_order_id BIGINT UNSIGNED,
    charged_cents BIGINT NOT NULL,
    recovered_cents BIGINT NOT NULL,
    posted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (club_id,order_id,player_profile_id,refund_id),
    UNIQUE (club_id,order_id,player_profile_id,source_order_id),
    FOREIGN KEY (club_id,order_id,player_profile_id) REFERENCES player_earning(club_id,order_id,player_profile_id),
    FOREIGN KEY (club_id,source_order_id,player_profile_id) REFERENCES player_earning(club_id,order_id,player_profile_id),
    FOREIGN KEY (club_id,order_id,refund_id) REFERENCES trd_order_refund(club_id,order_id,refund_id),
    CHECK ((refund_id IS NOT NULL AND source_order_id IS NULL AND charged_cents>0 AND recovered_cents BETWEEN 0 AND charged_cents)
        OR (refund_id IS NULL AND source_order_id IS NOT NULL AND source_order_id<>order_id AND charged_cents=0 AND recovered_cents>0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER recovery_no_update BEFORE UPDATE ON player_recovery_posting FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable recovery';
CREATE TRIGGER recovery_no_delete BEFORE DELETE ON player_recovery_posting FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable recovery';
