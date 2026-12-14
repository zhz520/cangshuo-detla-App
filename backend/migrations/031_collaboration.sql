-- One room per order. Domain and buyer are part of the foreign key; room identifiers are opaque.
CREATE TABLE order_chat (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    trade_id BIGINT UNSIGNED,
    demo_id BIGINT UNSIGNED,
    buyer_id BIGINT UNSIGNED NOT NULL,
    conversation_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY(club_id,order_id),
    UNIQUE(club_id,conversation_id),
    FOREIGN KEY(club_id,trade_id,buyer_id) REFERENCES trd_order(club_id,order_id,customer_user_id),
    FOREIGN KEY(club_id,demo_id,buyer_id) REFERENCES demo_order(club_id,order_id,buyer),
    FOREIGN KEY(club_id,conversation_id) REFERENCES chat_conversation(club_id,conversation_id),
    CHECK ((trade_id IS NOT NULL AND trade_id=order_id AND demo_id IS NULL)
        OR (demo_id IS NOT NULL AND demo_id=order_id AND trade_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Each replacement sees only messages sent AFTER their assignment, including for media/backfill.
ALTER TABLE chat_participant ADD visible_after_id BIGINT UNSIGNED NOT NULL DEFAULT 0;

-- Terminal transitions include automatic cancellation and settlement, not just interactive acceptance.
DELIMITER $$
CREATE TRIGGER archive_trade_room AFTER UPDATE ON trd_order FOR EACH ROW
BEGIN
    IF NEW.order_status<>OLD.order_status AND NEW.order_status IN ('COMPLETED','CANCELLED','REFUNDED') THEN
        UPDATE chat_conversation c JOIN order_chat g USING(club_id,conversation_id)
          SET c.closed_at=UTC_TIMESTAMP(3)
          WHERE g.club_id=NEW.club_id AND g.trade_id=NEW.order_id AND c.closed_at IS NULL;
    END IF;
END$$
CREATE TRIGGER archive_demo_room AFTER UPDATE ON demo_order FOR EACH ROW
BEGIN
    IF NEW.status<>OLD.status AND NEW.status IN ('COMPLETED','CANCELLED','REFUNDED') THEN
        UPDATE chat_conversation c JOIN order_chat g USING(club_id,conversation_id)
          SET c.closed_at=UTC_TIMESTAMP(3)
          WHERE g.club_id=NEW.club_id AND g.demo_id=NEW.order_id AND c.closed_at IS NULL;
    END IF;
END$$
DELIMITER ;

CREATE TABLE staff_handoff (
    sequence_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    event_kind ENUM('TRANSFER','SUSPENDED','INACTIVE','SUPPORT','CLAIM_REVIEW') NOT NULL,
    actor_id BIGINT UNSIGNED NOT NULL,
    previous_staff_id BIGINT UNSIGNED NOT NULL,
    next_staff_id BIGINT UNSIGNED,
    conversation_id BIGINT UNSIGNED,
    withdrawal_id BIGINT UNSIGNED,
    attribution_lock_id BIGINT UNSIGNED,
    happened_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY ix_handoff_pending(club_id,next_staff_id,event_kind,sequence_id),
    FOREIGN KEY(club_id,actor_id) REFERENCES club_staff(club_id,staff_id),
    FOREIGN KEY(club_id,previous_staff_id) REFERENCES club_staff(club_id,staff_id),
    FOREIGN KEY(club_id,next_staff_id) REFERENCES club_staff(club_id,staff_id),
    FOREIGN KEY(club_id,conversation_id) REFERENCES chat_conversation(club_id,conversation_id),
    FOREIGN KEY(club_id,withdrawal_id) REFERENCES fin_player_withdraw(club_id,withdraw_id),
    FOREIGN KEY(club_id,attribution_lock_id) REFERENCES cs_boss_lock_record(club_id,lock_id),
    CHECK (previous_staff_id<>next_staff_id),
    CHECK ((event_kind IN ('SUPPORT','TRANSFER'))=(conversation_id IS NOT NULL)),
    CHECK ((event_kind='CLAIM_REVIEW')=(withdrawal_id IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER handoff_no_update BEFORE UPDATE ON staff_handoff FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable staff handoff';
CREATE TRIGGER handoff_no_delete BEFORE DELETE ON staff_handoff FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable staff handoff';
