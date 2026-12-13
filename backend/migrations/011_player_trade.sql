-- Existing pairs are private conversations. Service windows are distinct and can be reopened
-- after closing without erasing the previous history or rating.
ALTER TABLE direct_chat ADD channel ENUM('DIRECT','PRESALE','AFTERSALE') NOT NULL DEFAULT 'DIRECT',
    ADD archived_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    DROP PRIMARY KEY, ADD PRIMARY KEY(club_id,first_user_id,second_user_id,channel,archived_id),
    ADD CHECK(archived_id=0 OR archived_id=conversation_id);
ALTER TABLE chat_conversation ADD customer_id BIGINT UNSIGNED, ADD staff_user_id BIGINT UNSIGNED,
    ADD closed_at DATETIME(3), ADD rating TINYINT UNSIGNED,
    ADD CHECK(rating IS NULL OR (rating BETWEEN 1 AND 5 AND closed_at IS NOT NULL)),
    ADD CHECK((customer_id IS NULL AND staff_user_id IS NULL) OR
              (customer_id IS NOT NULL AND staff_user_id IS NOT NULL AND customer_id<>staff_user_id)),
    ADD KEY ix_service_inbox(club_id,staff_user_id,closed_at);
ALTER TABLE chat_message ADD product_id BIGINT UNSIGNED, ADD order_id BIGINT UNSIGNED,
    ADD CHECK ((product_id IS NOT NULL)+(order_id IS NOT NULL)+(media_id IS NOT NULL)<=1),
    ADD FOREIGN KEY(club_id,product_id) REFERENCES product(club_id,product_id);

ALTER TABLE product ADD purchase_mode ENUM('NORMAL','CONSULT','PAUSED') NOT NULL DEFAULT 'NORMAL';
ALTER TABLE product_category ADD order_fields JSON,
    ADD CHECK(order_fields IS NULL OR JSON_TYPE(order_fields)='ARRAY');
ALTER TABLE cart_item ADD addons JSON;
ALTER TABLE game_card ADD region VARCHAR(64) NOT NULL DEFAULT '';
ALTER TABLE demo_order ADD batch_id BIGINT UNSIGNED, ADD service_fields JSON,
    ADD coupon_discount_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ADD KEY ix_demo_batch(club_id,buyer,batch_id), ADD UNIQUE(club_id,order_id,buyer);
ALTER TABLE trd_order ADD batch_id BIGINT UNSIGNED, ADD service_fields JSON, ADD addons JSON,
    ADD KEY ix_order_batch(club_id,customer_user_id,batch_id);

-- A store coupon can be claimed once per user. It applies to a single qualifying line;
-- cancellation before payment releases it. No coupon can be spent in two batches.
CREATE TABLE store_coupon (
    club_id BIGINT UNSIGNED NOT NULL,coupon_id BIGINT UNSIGNED NOT NULL,title VARCHAR(64) NOT NULL,
    threshold_cents BIGINT UNSIGNED NOT NULL,discount_cents BIGINT UNSIGNED NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,expires_at DATETIME(3) NOT NULL,
    PRIMARY KEY(club_id,coupon_id),CHECK(discount_cents>0 AND threshold_cents>discount_cents),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE coupon_claim (
    club_id BIGINT UNSIGNED NOT NULL,coupon_id BIGINT UNSIGNED NOT NULL,user_id BIGINT UNSIGNED NOT NULL,
    claimed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),order_id BIGINT UNSIGNED,demo_order_id BIGINT UNSIGNED,
    PRIMARY KEY(club_id,coupon_id,user_id),UNIQUE(club_id,order_id),UNIQUE(club_id,demo_order_id),
    CHECK(order_id IS NULL OR demo_order_id IS NULL),
    FOREIGN KEY(club_id,coupon_id) REFERENCES store_coupon(club_id,coupon_id),
    FOREIGN KEY(user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY(club_id,order_id,user_id) REFERENCES trd_order(club_id,order_id,customer_user_id),
    FOREIGN KEY(club_id,demo_order_id,user_id) REFERENCES demo_order(club_id,order_id,buyer)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE media_file MODIFY scope ENUM('STORE','CHAT','EVIDENCE','REVIEW') NOT NULL,
    ADD voice_sec INT UNSIGNED;
ALTER TABLE demo_event ADD media_id BIGINT UNSIGNED,
    ADD FOREIGN KEY(club_id,media_id) REFERENCES media_file(club_id,media_id);
CREATE TABLE demo_complaint (
    club_id BIGINT UNSIGNED NOT NULL,order_id BIGINT UNSIGNED NOT NULL,customer_user_id BIGINT UNSIGNED NOT NULL,
    reason VARCHAR(1000) NOT NULL,evidence_media_id BIGINT UNSIGNED,
    state ENUM('OPEN','APPEALED','CLOSED') NOT NULL DEFAULT 'OPEN',
    PRIMARY KEY(club_id,order_id),
    FOREIGN KEY(club_id,order_id,customer_user_id) REFERENCES demo_order(club_id,order_id,buyer),
    FOREIGN KEY(club_id,evidence_media_id) REFERENCES media_file(club_id,media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE player_review ADD tags JSON,ADD anonymous BOOLEAN NOT NULL DEFAULT TRUE,ADD photos JSON;
CREATE TABLE demo_review (
    club_id BIGINT UNSIGNED NOT NULL,order_id BIGINT UNSIGNED NOT NULL,customer_user_id BIGINT UNSIGNED NOT NULL,
    talent_id BIGINT UNSIGNED,stars TINYINT UNSIGNED NOT NULL,body VARCHAR(500) NOT NULL,
    tags JSON,anonymous BOOLEAN NOT NULL,photos JSON,published_at DATETIME(3),
    PRIMARY KEY(club_id,order_id),CHECK(stars BETWEEN 1 AND 5),
    FOREIGN KEY(club_id,order_id,customer_user_id) REFERENCES demo_order(club_id,order_id,buyer),
    FOREIGN KEY(club_id,talent_id) REFERENCES demo_talent(club_id,player_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
