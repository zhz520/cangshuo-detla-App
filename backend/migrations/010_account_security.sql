-- 以下均为全平台账户域，不依赖当前 club_id；一次会话对应一个不可重用的 JWT ID。
INSERT INTO plat_system_config(config_key,config_value) VALUES
('maintenance_enabled','0'),('maintenance_message','系统维护中，请稍后重试'),
('maintenance_recovery_at',''),('android_latest_code','1'),('android_latest_name','2.0.4')
ON DUPLICATE KEY UPDATE config_key=plat_system_config.config_key;

CREATE TABLE usr_login_session (
    session_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    client_type VARCHAR(24) NOT NULL,
    app_version VARCHAR(32) NOT NULL,
    device_label VARCHAR(64) NOT NULL,
    login_method ENUM('PASSWORD','SMS') NOT NULL,
    login_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3) NULL,
    KEY ix_user_logins(user_id,login_at DESC),
    FOREIGN KEY (user_id) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE auth_rate_bucket (
    bucket_id BINARY(32) PRIMARY KEY,
    attempts INT UNSIGNED NOT NULL,
    window_at DATETIME(3) NOT NULL,
    last_at DATETIME(3) NOT NULL,
    KEY ix_bucket_expiry(last_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE auth_challenge (
    challenge_id CHAR(36) PRIMARY KEY,
    answer_mac BINARY(32) NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    KEY ix_challenge_expiry(expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE auth_sms_code (
    phone_hash CHAR(64) NOT NULL,
    purpose ENUM('LOGIN','RESET','DELETE') NOT NULL,
    code_mac BINARY(32) NOT NULL,
    attempts_left TINYINT UNSIGNED NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    PRIMARY KEY (phone_hash,purpose),
    KEY ix_code_expiry(expires_at),
    CHECK(attempts_left<=5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE usr_delete_request (
    request_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    request_key VARBINARY(128) NOT NULL,
    state ENUM('PENDING','WITHDRAWN','REJECTED','APPROVED') NOT NULL DEFAULT 'PENDING',
    pending_user_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(state='PENDING',user_id,NULL)) STORED,
    requested_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    review_after DATETIME(3) NOT NULL,
    closed_at DATETIME(3) NULL,
    UNIQUE KEY uk_one_open(pending_user_id),
    UNIQUE KEY uk_delete_request(user_id,request_key),
    FOREIGN KEY (user_id) REFERENCES usr_account(user_id),
    CHECK (review_after>=requested_at+INTERVAL 15 DAY),
    CHECK ((state='PENDING')=(closed_at IS NULL)),
    CHECK (state<>'APPROVED' OR closed_at>=review_after)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE usr_feedback (
    feedback_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    request_key VARBINARY(128) NOT NULL,
    category VARCHAR(32) NOT NULL,
    content VARCHAR(2000) NOT NULL,
    contact_cipher VARCHAR(512) NULL,
    contact_mac BINARY(32) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_feedback_request(user_id,request_key),
    FOREIGN KEY (user_id) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
