CREATE TABLE IF NOT EXISTS player_earning (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    rate_bps INT UNSIGNED NOT NULL,
    earned_cents BIGINT UNSIGNED NOT NULL,
    recovered_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    recovery_due_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY(club_id,order_id,player_profile_id),
    CHECK (rate_bps<=10000 AND recovered_cents+recovery_due_cents<=earned_cents),
    FOREIGN KEY(club_id,order_id,player_profile_id) REFERENCES order_player(club_id,order_id,player_profile_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS direct_chat (
    club_id BIGINT UNSIGNED NOT NULL,
    first_user_id BIGINT UNSIGNED NOT NULL,
    second_user_id BIGINT UNSIGNED NOT NULL,
    conversation_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (club_id,first_user_id,second_user_id),
    UNIQUE (club_id,conversation_id),
    CHECK (first_user_id < second_user_id),
    FOREIGN KEY (club_id,conversation_id) REFERENCES chat_conversation(club_id,conversation_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER IF NOT EXISTS no_withdraw_self_approval BEFORE UPDATE ON fin_player_withdraw FOR EACH ROW
BEGIN
    IF OLD.withdraw_status<>'PENDING_AUDIT' AND NEW.payout_method<>OLD.payout_method THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 PAYOUT_IN_PROGRESS';
    END IF;
    IF NEW.audit_manager_staff_id IS NOT NULL AND EXISTS(
        SELECT 1 FROM club_staff WHERE club_id=NEW.club_id AND staff_id=NEW.audit_manager_staff_id
        AND user_id=NEW.player_user_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 SELF_REVIEW';
    END IF;
END$$
DELIMITER ;
