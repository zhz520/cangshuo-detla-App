-- Non-financial, in-app work queue. Never backdate a pre-migration team:
-- its first observation is recorded on a subsequent local job pass.
CREATE TABLE merchant_team_observation (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    cycle BIGINT UNSIGNED NOT NULL DEFAULT 1,
    observed_at DATETIME(3) NOT NULL,
    PRIMARY KEY (club_id,order_id),
    FOREIGN KEY (club_id,order_id) REFERENCES player_team(club_id,order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- A team may fill, disband and form again between sweeps. Keep a separate
-- generation, even if both transitions have the same millisecond timestamp.
DELIMITER $$
CREATE TRIGGER merchant_team_seen AFTER INSERT ON player_team FOR EACH ROW
BEGIN
    IF NEW.trade_id IS NOT NULL AND NEW.status='FORMING' THEN
        INSERT INTO merchant_team_observation(club_id,order_id,observed_at)
        VALUES(NEW.club_id,NEW.order_id,UTC_TIMESTAMP(3));
    END IF;
END$$

CREATE TRIGGER merchant_team_reforming AFTER UPDATE ON player_team FOR EACH ROW
BEGIN
    IF NEW.trade_id IS NOT NULL AND NEW.status='FORMING' AND
        (OLD.status<>'FORMING' OR NOT (NEW.leader_id <=> OLD.leader_id) OR NEW.capacity<>OLD.capacity) THEN
        INSERT INTO merchant_team_observation(club_id,order_id,observed_at)
        VALUES(NEW.club_id,NEW.order_id,UTC_TIMESTAMP(3))
        ON DUPLICATE KEY UPDATE observed_at=UTC_TIMESTAMP(3),cycle=cycle+1;
    END IF;
END$$
DELIMITER ;

CREATE TABLE merchant_reminder (
    club_id BIGINT UNSIGNED NOT NULL,
    staff_id BIGINT UNSIGNED NOT NULL,
    recipient_user_id BIGINT UNSIGNED NOT NULL,
    event_type ENUM('TEAM','LOCK','WITHDRAWAL') NOT NULL,
    source_id BIGINT UNSIGNED NOT NULL,
    event_cycle BIGINT UNSIGNED NOT NULL,
    notice_key BINARY(16) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    read_at DATETIME(3) NULL,
    PRIMARY KEY (club_id,staff_id,recipient_user_id,event_type,source_id,event_cycle),
    UNIQUE KEY uk_staff_notice (club_id,staff_id,recipient_user_id,notice_key),
    KEY ix_staff_inbox (club_id,staff_id,recipient_user_id,read_at,created_at DESC),
    KEY ix_reminder_retention (club_id,read_at),
    FOREIGN KEY (club_id,staff_id) REFERENCES club_staff(club_id,staff_id),
    FOREIGN KEY (recipient_user_id) REFERENCES usr_account(user_id),
    CHECK ((event_type='TEAM' AND source_id>0 AND event_cycle>0)
        OR (event_type='LOCK' AND source_id>0 AND event_cycle=0)
        OR (event_type='WITHDRAWAL' AND source_id=0 AND event_cycle>0)),
    CHECK (read_at IS NULL OR read_at>=created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
