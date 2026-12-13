-- 账号域：图形验证与 OTP 在进店前签发，无 club_id；保留上一版验证码自然过期。
ALTER TABLE auth_sms_code ADD issue_id CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD UNIQUE KEY uk_sms_issue(issue_id);

CREATE TABLE auth_sms_delivery (
    issue_id CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    purpose ENUM('LOGIN','RESET','DELETE') NOT NULL,
    phone_cipher VARCHAR(128) CHARACTER SET ascii NULL,
    biz_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    state ENUM('SUBMITTING','ACCEPTED','UNKNOWN','DELIVERED','FAILED','EXPIRED') NOT NULL,
    issued_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    next_check_at DATETIME(3) NULL,
    check_seq INT UNSIGNED NOT NULL DEFAULT 0,
    UNIQUE KEY uk_sms_biz(biz_id),
    KEY ix_sms_check(next_check_at),
    KEY ix_sms_retire(issued_at),
    CHECK ((state IN ('SUBMITTING','ACCEPTED','UNKNOWN')) = (phone_cipher IS NOT NULL)),
    CHECK ((state IN ('SUBMITTING','ACCEPTED','UNKNOWN')) = (next_check_at IS NOT NULL)),
    CHECK (state <> 'ACCEPTED' OR biz_id IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
