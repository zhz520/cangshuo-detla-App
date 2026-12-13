-- V019：一个会话只启用当前店当前身份，未证明 Registration ID 归属前仅允许一次透传挑战。
CREATE TABLE push_device (
    enrollment_seq BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    club_id BIGINT UNSIGNED NOT NULL,
    device_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    session_id BIGINT UNSIGNED NOT NULL,
    role_scope ENUM('PLAYER','BOOSTER','MERCHANT') NOT NULL,
    privacy_version VARCHAR(48) NOT NULL,
    registration_mac BINARY(32) NOT NULL,
    registration_cipher VARCHAR(256) CHARACTER SET ascii COLLATE ascii_bin,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    verified_at DATETIME(3),
    revoked_at DATETIME(3),
    live_session BIGINT UNSIGNED GENERATED ALWAYS AS (IF(revoked_at IS NULL,session_id,NULL)) STORED,
    verified_mac BINARY(32) GENERATED ALWAYS AS
        (IF(revoked_at IS NULL AND verified_at IS NOT NULL,registration_mac,NULL)) STORED,
    PRIMARY KEY(club_id,device_id),
    UNIQUE KEY uk_push_enrollment(enrollment_seq),
    KEY ix_push_registration(registration_mac,enrollment_seq),
    UNIQUE KEY uk_push_session(live_session),
    UNIQUE KEY uk_push_device(verified_mac),
    KEY ix_push_owner(user_id,created_at),
    KEY ix_push_club(club_id,revoked_at,verified_at,device_id),
    CHECK((revoked_at IS NULL)=(registration_cipher IS NOT NULL)),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY(session_id) REFERENCES usr_login_session(session_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE push_delivery (
    delivery_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    club_id BIGINT UNSIGNED NOT NULL,
    device_id BIGINT UNSIGNED NOT NULL,
    category ENUM('verify','chat','order','refund','hall','assign','dispatch') NOT NULL,
    source_id BIGINT UNSIGNED NOT NULL,
    silent BOOLEAN NOT NULL,
    revision VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state ENUM('QUEUED','SENDING','RETRY','ACCEPTED','RECEIVED','SUPPRESSED','EXPIRED','UNKNOWN') NOT NULL DEFAULT 'QUEUED',
    attempts TINYINT UNSIGNED NOT NULL DEFAULT 0,
    lease_id BIGINT UNSIGNED,
    provider_cid VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin,
    provider_msg_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    next_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    received_at DATETIME(3),
    PRIMARY KEY(delivery_id),
    UNIQUE KEY uk_delivery_event(club_id,device_id,category,source_id,revision),
    UNIQUE KEY uk_delivery_cid(provider_cid),
    KEY ix_delivery_due(club_id,state,next_at,delivery_id),
    KEY ix_delivery_cleanup(club_id,created_at),
    CHECK(attempts<=3),
    CHECK((state='SENDING')=(lease_id IS NOT NULL)),
    CHECK((state='RECEIVED')=(received_at IS NOT NULL)),
    CHECK(state<>'ACCEPTED' OR provider_msg_id IS NOT NULL),
    FOREIGN KEY(club_id,device_id) REFERENCES push_device(club_id,device_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 不改业务与资金表的状态流转；全局账号/会话切换同步销毁其所有旧路由，避免切回后复活。
DELIMITER $$
CREATE TRIGGER push_session_revoked AFTER UPDATE ON usr_login_session FOR EACH ROW
BEGIN
    IF NEW.revoked_at IS NOT NULL AND OLD.revoked_at IS NULL THEN
        UPDATE push_device SET revoked_at=UTC_TIMESTAMP(3),registration_cipher=NULL
         WHERE session_id=NEW.session_id AND user_id=NEW.user_id AND revoked_at IS NULL;
    END IF;
END$$
CREATE TRIGGER push_account_switched AFTER UPDATE ON usr_account FOR EACH ROW
BEGIN
    IF NOT (NEW.last_active_club_id <=> OLD.last_active_club_id) OR NEW.account_status<>'ACTIVE' THEN
        UPDATE push_device SET revoked_at=UTC_TIMESTAMP(3),registration_cipher=NULL
         WHERE user_id=NEW.user_id AND revoked_at IS NULL;
    END IF;
END$$
DELIMITER ;
