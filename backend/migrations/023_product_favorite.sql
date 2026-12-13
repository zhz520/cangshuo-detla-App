CREATE TABLE product_favorite (
    club_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    product_id BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,user_id,product_id),
    KEY ix_product_favorite_recent (club_id,user_id,created_at,product_id),
    FOREIGN KEY (club_id,product_id) REFERENCES product(club_id,product_id),
    FOREIGN KEY (user_id) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
