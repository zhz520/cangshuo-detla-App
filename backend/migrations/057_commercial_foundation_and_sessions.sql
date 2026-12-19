-- V057: Commercial foundation — sliding persistent sessions (admin/merchant/app),
-- rotating refresh tokens, baseline plat_system_config, App entry mode, home 5 shortcuts,
-- global banners/notices, and safe append-only platform order notes.

-- 1. Platform Web Session: relax hard 30-min cap to 24h sliding / 7d absolute cap
ALTER TABLE plat_web_session DROP CHECK plat_web_session_chk_1;

ALTER TABLE plat_web_session
    ADD COLUMN last_active_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    ADD COLUMN absolute_expires_at DATETIME(3) NULL;

-- Stop the platform writers for this migration: MySQL DDL commits independently.
-- V037 only permits first revocation, so remove its exact guard before metadata backfill.
DROP TRIGGER web_session_guard;

UPDATE plat_web_session
   SET last_active_at = created_at,
       absolute_expires_at = expires_at
 WHERE absolute_expires_at IS NULL;

ALTER TABLE plat_web_session
    MODIFY COLUMN absolute_expires_at DATETIME(3) NOT NULL,
    ADD CONSTRAINT chk_plat_web_session_ttl
        CHECK (expires_at > created_at
           AND expires_at <= absolute_expires_at
           AND absolute_expires_at <= created_at + INTERVAL 7 DAY);

DELIMITER $$
CREATE TRIGGER web_session_guard BEFORE UPDATE ON plat_web_session FOR EACH ROW
BEGIN
    IF NEW.actor <> OLD.actor
        OR NEW.token_digest <> OLD.token_digest
        OR NEW.revision <> OLD.revision
        OR NEW.login_key <> OLD.login_key
        OR NEW.created_at <> OLD.created_at
        OR NEW.absolute_expires_at <> OLD.absolute_expires_at
        OR OLD.revoked_at IS NOT NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='cannot extend or reactivate platform session';
    END IF;
    IF NEW.revoked_at IS NULL THEN
        IF NEW.expires_at < OLD.expires_at OR NEW.expires_at > OLD.absolute_expires_at
            OR NEW.last_active_at < OLD.last_active_at OR NEW.last_active_at > NEW.expires_at THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='cannot extend platform session beyond absolute limit';
        END IF;
    ELSEIF NEW.expires_at <> OLD.expires_at OR NEW.last_active_at <> OLD.last_active_at THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='cannot rewrite session history during revocation';
    END IF;
END$$
DELIMITER ;

-- 2. User & Merchant Login Session: rotating 30d refresh token (App) + 7d sliding (Merchant Web)
ALTER TABLE usr_login_session
    ADD COLUMN refresh_token_digest BINARY(32) NULL,
    ADD COLUMN last_active_at DATETIME(3) NULL,
    ADD COLUMN absolute_expires_at DATETIME(3) NULL,
    ADD UNIQUE KEY ux_usr_session_refresh (refresh_token_digest);

UPDATE usr_login_session
   SET last_active_at = login_at,
       absolute_expires_at = expires_at
 WHERE absolute_expires_at IS NULL;

-- 3. Baseline system config & App entry/launch mode settings
INSERT IGNORE INTO plat_system_config(config_key, config_value, value_type, remark) VALUES
('privacy_version', '1', 'STRING', '当前生效隐私协议版本'),
('default_fee_bps', '600', 'INT', '默认平台技术服务费率万分比'),
('maintenance_enabled', '0', 'BOOL', '系统维护模式开关'),
('maintenance_message', '系统维护中，请稍后重试', 'STRING', '维护模式提示语'),
('app_entry_mode', 'INVITE_FIRST', 'STRING', 'App首次进入模式: INVITE_FIRST 或 DIRECT_DEMO'),
('invite_gate_title', '欢迎进入专属俱乐部空间', 'STRING', '首次进入邀请码引导标题'),
('invite_gate_subtitle', '输入俱乐部邀请码直达门店，或先浏览官方直营体验站', 'STRING', '首次进入邀请码引导副标题'),
('official_demo_enabled', '1', 'BOOL', '是否对外展示官方直营体验站'),
('official_demo_card_title', '官方直营体验空间', 'STRING', '官方体验站展示卡片标题'),
('official_demo_card_desc', '官方示范价目、9秒声线与完整下单流程体验', 'STRING', '官方体验站展示卡片简介');

-- 4. App Home 5 Quick-Entry Shortcuts (club_id=0 global default, >0 per-club override)
CREATE TABLE app_home_shortcut (
    shortcut_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    slot_no TINYINT UNSIGNED NOT NULL,
    title VARCHAR(16) NOT NULL,
    icon_key VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    action_type ENUM('PRICE_SHEET','CATEGORY','RANKING','PRESALE_CS','AFTERSALE_CS','TALENTS','INVITE','NOTICE','PRODUCT','CLUB_HOME') NOT NULL,
    action_target VARCHAR(128) NOT NULL DEFAULT '',
    sort_order INT NOT NULL DEFAULT 0,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    updated_by BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_shortcut_club_slot (club_id, slot_no),
    CHECK (slot_no BETWEEN 1 AND 5 AND enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='App首页5大快捷功能配置';

INSERT IGNORE INTO app_home_shortcut(shortcut_id, club_id, slot_no, title, icon_key, action_type, action_target, sort_order, enabled) VALUES
(1, 0, 1, '价目表', 'PRICE', 'PRICE_SHEET', '', 1, 1),
(2, 0, 2, '自助下单', 'ORDER', 'CATEGORY', '', 2, 1),
(3, 0, 3, '排行榜', 'RANK', 'RANKING', '', 3, 1),
(4, 0, 4, '售前客服', 'PRESALE', 'PRESALE_CS', '', 4, 1),
(5, 0, 5, '售后客服', 'AFTERSALE', 'AFTERSALE_CS', '', 5, 1);

-- 5. Platform Global / Club Banners
CREATE TABLE plat_global_banner (
    banner_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    title VARCHAR(80) NOT NULL,
    image_url VARCHAR(512) NOT NULL,
    target_type ENUM('NONE','PRODUCT','NOTICE','ROUTE','INVITE') NOT NULL DEFAULT 'NONE',
    target_value VARCHAR(128) NOT NULL DEFAULT '',
    sort_order INT NOT NULL DEFAULT 0,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    starts_at DATETIME(3) NULL,
    ends_at DATETIME(3) NULL,
    updated_by BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY ix_global_banner_club (club_id, enabled, sort_order),
    CHECK (enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台及俱乐部轮播图配置';

-- 6. Platform Global / Club Notices
CREATE TABLE plat_global_notice (
    notice_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    display_type ENUM('TICKER','POPUP','FEED') NOT NULL DEFAULT 'TICKER',
    title VARCHAR(100) NOT NULL,
    summary VARCHAR(240) NOT NULL DEFAULT '',
    body TEXT NOT NULL,
    pinned TINYINT(1) NOT NULL DEFAULT 0,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    sort_order INT NOT NULL DEFAULT 0,
    updated_by BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY ix_global_notice_club (club_id, enabled, pinned DESC, sort_order),
    CHECK (pinned IN (0, 1) AND enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台全局及门店公告配置';

-- 7. Safe Append-Only Platform Order Intervention Notes
CREATE TABLE plat_order_note (
    note_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    is_demo TINYINT(1) NOT NULL DEFAULT 0,
    tag ENUM('REMARK','ESCALATE','DISPUTE','RESOLVED') NOT NULL DEFAULT 'REMARK',
    content VARCHAR(500) NOT NULL,
    actor BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY ix_order_note (club_id, order_id, is_demo, created_at DESC),
    CHECK (is_demo IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台订单运营备注与异常介入记录';

DELIMITER $$
CREATE TRIGGER plat_order_note_immutable_update BEFORE UPDATE ON plat_order_note FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='platform order note is append-only'$$
CREATE TRIGGER plat_order_note_immutable_delete BEFORE DELETE ON plat_order_note FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='platform order note is append-only'$$
DELIMITER ;
