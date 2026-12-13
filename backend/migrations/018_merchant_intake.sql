-- 入驻前仅为本人账号申请，不是一家俱乐部。来源店无权读取申请人资料。
CREATE TABLE usr_merchant_intake (
    application_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    request_key VARBINARY(128) NOT NULL,
    request_mac BINARY(32) NOT NULL,
    withdraw_key VARBINARY(128) NULL,
    state ENUM('PENDING_IDENTITY','WITHDRAWN','EXPIRED') NOT NULL DEFAULT 'PENDING_IDENTITY',
    pending_user_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(state='PENDING_IDENTITY',user_id,NULL)) STORED,
    subject_cipher TEXT NULL,
    declared_delegate TINYINT(1) NOT NULL,
    service_sha256 BINARY(32) NOT NULL,
    mandate_sha256 BINARY(32) NULL,
    promoter_id BIGINT UNSIGNED NULL,
    source_club_id BIGINT UNSIGNED NULL,
    submitted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at DATETIME(3) NOT NULL,
    closed_at DATETIME(3) NULL,
    UNIQUE KEY uk_intake_submit(user_id,request_key),
    UNIQUE KEY uk_intake_withdraw(user_id,withdraw_key),
    UNIQUE KEY uk_intake_pending(pending_user_id),
    KEY ix_intake_expiry(state,expires_at),
    KEY ix_intake_rate(user_id,submitted_at),
    FOREIGN KEY (user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY (source_club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY (promoter_id) REFERENCES plat_promoter(promoter_id),
    CHECK (declared_delegate IN (0,1) AND declared_delegate=(mandate_sha256 IS NOT NULL)),
    CHECK (source_club_id IS NULL OR promoter_id IS NOT NULL),
    CHECK (expires_at>submitted_at),
    CHECK ((state='WITHDRAWN')=(withdraw_key IS NOT NULL)),
    CHECK ((state='PENDING_IDENTITY' AND subject_cipher IS NOT NULL AND closed_at IS NULL)
        OR (state<>'PENDING_IDENTITY' AND subject_cipher IS NULL AND promoter_id IS NULL
            AND source_club_id IS NULL AND closed_at IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
