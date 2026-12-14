-- Web sign-in has no tenant yet. Reserve a digest once per employee; never persist a JWT or password.
ALTER TABLE usr_login_session
    ADD COLUMN merchant_login_key BINARY(32) NULL,
    ADD UNIQUE KEY uk_merchant_login(user_id,merchant_login_key),
    ADD CONSTRAINT ck_merchant_login_scope CHECK(merchant_login_key IS NULL OR client_type='MERCHANT_WEB');

-- STORE also includes member avatars and voice. Never infer merchant ownership from STORE alone.
CREATE TABLE merchant_media_asset (
    club_id BIGINT UNSIGNED NOT NULL,
    media_id BIGINT UNSIGNED NOT NULL,
    label VARCHAR(64) NOT NULL DEFAULT '',
    pinned BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT UNSIGNED NOT NULL DEFAULT 1,
    archived_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,media_id),
    KEY ix_merchant_media(club_id,archived_at,pinned DESC,media_id DESC),
    FOREIGN KEY(club_id,media_id) REFERENCES media_file(club_id,media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Legacy upload receipts are admitted only when the authenticated merchant operation, actor,
-- tenant, numeric media id and validated image agree. Imported/ambiguous assets remain untouched.
INSERT INTO merchant_media_asset(club_id,media_id)
SELECT DISTINCT f.club_id,f.media_id
FROM api_idempotency i JOIN media_file f ON f.club_id=i.club_id AND f.owner_user_id=i.user_id
    AND BINARY JSON_UNQUOTE(JSON_EXTRACT(i.result_json,'$.mediaId'))=BINARY CAST(f.media_id AS CHAR)
WHERE BINARY i.operation=BINARY 'MediaController.publish'
    AND f.scope='STORE' AND f.mime_type IN ('image/png','image/jpeg')
    AND f.sha256 IS NOT NULL AND f.bytes_count>0
    AND BINARY JSON_UNQUOTE(JSON_EXTRACT(i.result_json,'$.mime'))=BINARY f.mime_type;
