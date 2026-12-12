-- No payment attempt, profit share, revenue, earnings or wallet rows are created by this state machine.
CREATE TABLE demo_order (
    club_id BIGINT UNSIGNED NOT NULL CHECK(club_id=1),order_id BIGINT UNSIGNED NOT NULL,
    channel ENUM('DEMO_SIMULATED') NOT NULL DEFAULT 'DEMO_SIMULATED',
    buyer BIGINT UNSIGNED NOT NULL,worker BIGINT UNSIGNED,sku_id BIGINT UNSIGNED NOT NULL,
    quantity INT UNSIGNED NOT NULL,designation BIGINT UNSIGNED,addons JSON NOT NULL,
    title VARCHAR(100) NOT NULL,sku_name VARCHAR(80) NOT NULL,urgent BOOLEAN NOT NULL,
    amount_cents BIGINT UNSIGNED NOT NULL CHECK(amount_cents>0),
    reserved_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,returned_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    status ENUM('WAIT_PAY','WAIT_GRAB','SERVING','WAIT_ACCEPT','COMPLETED','CANCELLED','REFUNDED') NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),paid_at DATETIME(3),
    PRIMARY KEY(club_id,order_id),KEY ix_buyer(club_id,buyer,created_at),
    KEY ix_worker(club_id,worker,created_at),KEY ix_hall(club_id,status,created_at),
    FOREIGN KEY(buyer) REFERENCES usr_account(user_id),FOREIGN KEY(worker) REFERENCES usr_account(user_id),
    FOREIGN KEY(club_id,sku_id) REFERENCES product_sku(club_id,sku_id),
    CHECK(worker IS NULL OR worker<>buyer),CHECK(reserved_cents+returned_cents<=amount_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE demo_event (
    event_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,actor BIGINT UNSIGNED NOT NULL,event_type VARCHAR(32) NOT NULL,
    detail VARCHAR(1000) NOT NULL,created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(event_id),KEY(club_id,order_id,event_id),
    FOREIGN KEY(club_id,order_id) REFERENCES demo_order(club_id,order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE demo_refund (
    club_id BIGINT UNSIGNED NOT NULL,refund_id BIGINT UNSIGNED NOT NULL,order_id BIGINT UNSIGNED NOT NULL,
    amount_cents BIGINT UNSIGNED NOT NULL CHECK(amount_cents>0),reason VARCHAR(500) NOT NULL,
    status ENUM('PENDING_FIRST','PENDING_FINAL','REJECTED','RETURNED') NOT NULL,
    first_uid BIGINT UNSIGNED,final_uid BIGINT UNSIGNED,created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,refund_id),FOREIGN KEY(club_id,order_id) REFERENCES demo_order(club_id,order_id),
    CHECK(first_uid IS NULL OR final_uid IS NULL OR first_uid<>final_uid),
    CHECK(status<>'RETURNED' OR (first_uid IS NOT NULL AND final_uid IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DELIMITER $$
CREATE TRIGGER demo_quota BEFORE UPDATE ON demo_order FOR EACH ROW
BEGIN
    IF NEW.amount_cents<>OLD.amount_cents OR NEW.returned_cents<OLD.returned_cents
        OR NEW.reserved_cents+NEW.returned_cents>OLD.amount_cents
        OR NEW.returned_cents>OLD.returned_cents+OLD.reserved_cents THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40905 demo quota';
    END IF;
END$$
DELIMITER ;
