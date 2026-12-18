-- V056：平台运营管理（短信/推送/第三方登录/支付通道配置、App 三模式更新与热修复补丁）。

CREATE TABLE plat_channel_setting (
    channel_key VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    display_name VARCHAR(64) NOT NULL,
    category ENUM('SMS','PUSH','OAUTH','PAYMENT') NOT NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 0,
    config_json JSON NOT NULL,
    secret_configured TINYINT(1) NOT NULL DEFAULT 0,
    secret_cipher TEXT NULL,
    remark VARCHAR(255) NOT NULL DEFAULT '',
    updated_by BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (channel_key),
    CHECK (enabled IN (0,1)),
    CHECK (secret_configured IN (0,1)),
    CHECK ((secret_configured=0 AND secret_cipher IS NULL) OR (secret_configured=1 AND secret_cipher IS NOT NULL)),
    CHECK (channel_key<>'PAY_WECHAT_ISV' OR (enabled=0 AND secret_configured=0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台外部通道与三方接入配置';

INSERT INTO plat_channel_setting(channel_key,display_name,category,enabled,config_json,remark) VALUES
('SMS_ALIYUN','阿里云验证码短信','SMS',0,JSON_OBJECT('provider','aliyun','signName','','templateLogin','','templateReset','','templateDelete','','templateOauthBind',''),'用于登录、重置、注销与绑定手机验证码'),
('PUSH_JPUSH','极光 / 厂商离线推送','PUSH',0,JSON_OBJECT('provider','jpush','appKey','','huaweiAppId','','xiaomiAppId','','oppoAppId','','vivoAppId','','honorAppId',''),'用于订单与消息离线推送'),
('OAUTH_WECHAT','微信开放平台登录','OAUTH',0,JSON_OBJECT('provider','wechat','appId','','callbackOrigin','https://club.idcgov.cn'),'Android 网站应用扫码登录'),
('OAUTH_QQ','QQ 互联登录','OAUTH',0,JSON_OBJECT('provider','qq','appId','','callbackOrigin','https://club.idcgov.cn'),'Android QQ 网站应用登录'),
('OAUTH_APPLE','Sign in with Apple','OAUTH',0,JSON_OBJECT('provider','apple','servicesId','','teamId','','keyId','','callbackOrigin','https://club.idcgov.cn'),'Apple 网站授权登录'),
('PAY_WECHAT_ISV','微信支付服务商分账','PAYMENT',0,JSON_OBJECT('provider','WECHAT_ISV_PS','spMchid','','spAppid','','certSerialNo','','notifyOrigin','https://club.idcgov.cn'),'一期唯一收佣轨道，开启前须完成商户进件');

CREATE TABLE app_release_package (
    release_id BIGINT UNSIGNED NOT NULL,
    client_type ENUM('APP_ANDROID','APP_IOS','APP_HARMONY') NOT NULL,
    version_code INT UNSIGNED NOT NULL,
    version_name VARCHAR(31) NOT NULL,
    update_mode ENUM('OPTIONAL','MANDATORY') NOT NULL DEFAULT 'OPTIONAL',
    minimum_code INT UNSIGNED NOT NULL DEFAULT 0,
    rollout_bps INT UNSIGNED NOT NULL DEFAULT 10000,
    download_url VARCHAR(512) NOT NULL DEFAULT '',
    apk_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT '',
    apk_bytes BIGINT UNSIGNED NOT NULL DEFAULT 0,
    notes VARCHAR(600) NOT NULL DEFAULT '',
    status ENUM('DRAFT','ACTIVE','DISABLED') NOT NULL DEFAULT 'DRAFT',
    created_by BIGINT UNSIGNED NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (release_id),
    UNIQUE KEY uk_release_client_code (client_type, version_code),
    KEY ix_release_active (client_type, status, version_code DESC),
    CHECK (version_code >= 1),
    CHECK (minimum_code <= version_code),
    CHECK (rollout_bps <= 10000),
    CHECK (update_mode <> 'MANDATORY' OR (minimum_code >= 1 AND rollout_bps = 10000)),
    CHECK (update_mode <> 'OPTIONAL' OR minimum_code=0),
    CHECK (status<>'ACTIVE' OR (client_type='APP_ANDROID' AND download_url<>'' AND CHAR_LENGTH(apk_sha256)=64
        AND apk_bytes BETWEEN 1 AND 209715200))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户端整包发布（普通更新/强制更新）';

CREATE TABLE app_hot_patch (
    patch_id BIGINT UNSIGNED NOT NULL,
    client_type ENUM('APP_ANDROID','APP_IOS','APP_HARMONY') NOT NULL DEFAULT 'APP_ANDROID',
    patch_kind ENUM('CONFIG','NATIVE_PATCH') NOT NULL,
    base_version_code INT UNSIGNED NOT NULL DEFAULT 0,
    patch_version INT UNSIGNED NOT NULL,
    rollout_bps INT UNSIGNED NOT NULL DEFAULT 10000,
    download_url VARCHAR(512) NOT NULL DEFAULT '',
    patch_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT '',
    patch_signature VARCHAR(512) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT '',
    patch_bytes BIGINT UNSIGNED NOT NULL DEFAULT 0,
    config_json JSON NULL,
    notes VARCHAR(600) NOT NULL DEFAULT '',
    status ENUM('DRAFT','ACTIVE','DISABLED') NOT NULL DEFAULT 'DRAFT',
    created_by BIGINT UNSIGNED NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (patch_id),
    UNIQUE KEY uk_patch_target (client_type, patch_kind, base_version_code, patch_version),
    KEY ix_patch_active (client_type, patch_kind, status, base_version_code, patch_version DESC),
    CHECK (patch_version >= 1),
    CHECK (rollout_bps <= 10000),
    CHECK (patch_kind <> 'NATIVE_PATCH' OR base_version_code >= 1),
    CHECK (status<>'ACTIVE' OR (patch_kind='CONFIG' AND client_type='APP_ANDROID' AND base_version_code=0
        AND config_json IS NOT NULL AND JSON_TYPE(config_json)='OBJECT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户端热更新（L1 远程配置 / L2 原生热修复补丁）';
