CREATE TABLE IF NOT EXISTS product_category (
    club_id BIGINT UNSIGNED NOT NULL,
    category_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(64) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (club_id,category_id),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS product (
    club_id BIGINT UNSIGNED NOT NULL,
    product_id BIGINT UNSIGNED NOT NULL,
    category_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(100) NOT NULL,
    description TEXT NOT NULL,
    game VARCHAR(64) NOT NULL,
    platform VARCHAR(24) NOT NULL,
    cover_media_id BIGINT UNSIGNED NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    on_sale BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,product_id),
    KEY ix_shelf (club_id,on_sale,sort_order),
    FOREIGN KEY (club_id,category_id) REFERENCES product_category(club_id,category_id),
    FOREIGN KEY (club_id,cover_media_id) REFERENCES media_file(club_id,media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS product_sku (
    club_id BIGINT UNSIGNED NOT NULL,
    product_id BIGINT UNSIGNED NOT NULL,
    sku_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(80) NOT NULL,
    unit VARCHAR(12) NOT NULL,
    price_cents BIGINT UNSIGNED NOT NULL,
    on_sale BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (club_id,sku_id),
    UNIQUE (club_id,product_id,sku_id),
    FOREIGN KEY (club_id,product_id) REFERENCES product(club_id,product_id),
    CHECK (price_cents > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS sku_admission (
    club_id BIGINT UNSIGNED NOT NULL,
    sku_id BIGINT UNSIGNED NOT NULL,
    client_type VARCHAR(24) NOT NULL,
    approved_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3) NULL,
    PRIMARY KEY (club_id,sku_id,client_type),
    FOREIGN KEY (club_id,sku_id) REFERENCES product_sku(club_id,sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS club_banner (
    club_id BIGINT UNSIGNED NOT NULL,
    banner_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(80) NOT NULL,
    media_id BIGINT UNSIGNED NOT NULL,
    product_id BIGINT UNSIGNED NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    starts_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    ends_at DATETIME(3) NULL,
    PRIMARY KEY (club_id,banner_id),
    FOREIGN KEY (club_id,media_id) REFERENCES media_file(club_id,media_id),
    FOREIGN KEY (club_id,product_id) REFERENCES product(club_id,product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS club_announcement (
    club_id BIGINT UNSIGNED NOT NULL,
    announcement_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(100) NOT NULL,
    summary VARCHAR(256) NOT NULL,
    body TEXT NOT NULL,
    pinned BOOLEAN NOT NULL DEFAULT FALSE,
    published_at DATETIME(3) NULL,
    withdrawn_at DATETIME(3) NULL,
    PRIMARY KEY (club_id,announcement_id),
    KEY ix_published (club_id,pinned,published_at),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS cart_item (
    club_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    sku_id BIGINT UNSIGNED NOT NULL,
    quantity INT UNSIGNED NOT NULL,
    PRIMARY KEY (club_id,user_id,sku_id),
    CHECK (quantity > 0),
    FOREIGN KEY (user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY (club_id,sku_id) REFERENCES product_sku(club_id,sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS game_card (
    club_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    game VARCHAR(64) NOT NULL,
    nickname VARCHAR(64) NOT NULL,
    tier VARCHAR(32) NOT NULL,
    PRIMARY KEY (club_id,user_id,game),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY (user_id) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS player_favorite (
    club_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,user_id,player_profile_id),
    FOREIGN KEY (user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY (club_id,player_profile_id) REFERENCES club_player_profile(club_id,player_profile_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS chat_conversation (
    club_id BIGINT UNSIGNED NOT NULL,
    conversation_id BIGINT UNSIGNED NOT NULL,
    subject VARCHAR(96) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,conversation_id),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS chat_participant (
    club_id BIGINT UNSIGNED NOT NULL,
    conversation_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    last_read_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    left_at DATETIME(3) NULL,
    PRIMARY KEY (club_id,conversation_id,user_id),
    KEY ix_inbox (club_id,user_id,left_at),
    FOREIGN KEY (club_id,conversation_id) REFERENCES chat_conversation(club_id,conversation_id),
    FOREIGN KEY (user_id) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS chat_message (
    club_id BIGINT UNSIGNED NOT NULL,
    conversation_id BIGINT UNSIGNED NOT NULL,
    message_id BIGINT UNSIGNED NOT NULL,
    sender_id BIGINT UNSIGNED NOT NULL,
    client_message_id VARCHAR(64) NOT NULL,
    body VARCHAR(2000) NULL,
    media_id BIGINT UNSIGNED NULL,
    sent_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,conversation_id,message_id),
    UNIQUE (club_id,sender_id,client_message_id),
    FOREIGN KEY (club_id,conversation_id,sender_id) REFERENCES chat_participant(club_id,conversation_id,user_id),
    FOREIGN KEY (club_id,media_id) REFERENCES media_file(club_id,media_id),
    CHECK (body IS NOT NULL OR media_id IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
