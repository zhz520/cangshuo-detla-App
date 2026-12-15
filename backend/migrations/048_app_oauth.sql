-- OAuth 只授予原生 App 账号会话，不接收商家、平台身份，亦不自动认领任何俱乐部。
ALTER TABLE usr_login_session
    MODIFY login_method ENUM('PASSWORD','SMS','OAUTH_WECHAT','OAUTH_QQ','OAUTH_APPLE')
      CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL;
ALTER TABLE auth_sms_code
    MODIFY purpose ENUM('LOGIN','RESET','DELETE','OAUTH_BIND')
      CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL;
ALTER TABLE auth_sms_delivery
    MODIFY purpose ENUM('LOGIN','RESET','DELETE','OAUTH_BIND')
      CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL;

-- subject_mac 按渠道 + client_id + sub/openid 隔离；不落地授权码、渠道令牌或用户资料。
CREATE TABLE auth_oauth_binding (
    provider ENUM('wechat','qq','apple') NOT NULL,
    subject_mac BINARY(32) NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    bound_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (provider,subject_mac),
    UNIQUE KEY uk_oauth_user_provider(user_id,provider),
    CONSTRAINT fk_oauth_user FOREIGN KEY (user_id) REFERENCES usr_account(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 与手机号墓碑相同的防重建语义；不保留关联用户、注销时间或可逆身份。
CREATE TABLE auth_oauth_retired (
    deny_mac BINARY(32) PRIMARY KEY
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE auth_oauth_flow (
    flow_mac BINARY(32) PRIMARY KEY,
    provider ENUM('wechat','qq','apple') NOT NULL,
    state_mac BINARY(32) NOT NULL,
    challenge BINARY(32) NOT NULL,
    step ENUM('START','EXCHANGE','RECEIPT','BIND','USED') NOT NULL,
    code_mac BINARY(32),
    subject_mac BINARY(32),
    receipt_mac BINARY(32),
    attempts_left TINYINT UNSIGNED NOT NULL DEFAULT 5,
    expires_at DATETIME(3) NOT NULL,
    UNIQUE KEY uk_oauth_state(state_mac),
    UNIQUE KEY uk_oauth_exchange(code_mac),
    KEY ix_oauth_expiry(expires_at),
    KEY ix_oauth_subject(provider,subject_mac),
    CHECK (attempts_left<=5),
    CHECK ((step='START') = (code_mac IS NULL)),
    CHECK ((step IN ('RECEIPT','BIND')) = (subject_mac IS NOT NULL)),
    CHECK ((step='RECEIPT') = (receipt_mac IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER oauth_erase_account AFTER UPDATE ON usr_account FOR EACH ROW
BEGIN
    IF NEW.account_status='DELETED' AND OLD.account_status<>'DELETED' THEN
        UPDATE auth_oauth_flow f JOIN auth_oauth_binding b
          ON b.provider=f.provider AND b.subject_mac=f.subject_mac
        SET f.step='USED',f.subject_mac=NULL,f.receipt_mac=NULL
        WHERE b.user_id=NEW.user_id;
        INSERT INTO auth_oauth_retired(deny_mac)
            SELECT UNHEX(SHA2(CONCAT('oauth-retired:',HEX(subject_mac)),256))
            FROM auth_oauth_binding WHERE user_id=NEW.user_id;
        DELETE FROM auth_oauth_binding WHERE user_id=NEW.user_id;
    END IF;
END$$
DELIMITER ;
