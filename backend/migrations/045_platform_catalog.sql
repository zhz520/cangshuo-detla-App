-- Preserve every existing media owner and URL. An administrator is never an App user.
ALTER TABLE media_file
    MODIFY owner_user_id BIGINT UNSIGNED NULL,
    ADD platform_actor BIGINT UNSIGNED NULL,
    ADD platform_label VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL,
    ADD CONSTRAINT fk_store_platform_actor FOREIGN KEY(platform_actor) REFERENCES plat_web_admin(actor),
    ADD CONSTRAINT ck_store_single_owner CHECK (
        (owner_user_id IS NOT NULL AND platform_actor IS NULL AND platform_label IS NULL) OR
        (owner_user_id IS NULL AND platform_actor IS NOT NULL AND platform_label IS NOT NULL
         AND scope='STORE' AND public_path IS NULL AND content IS NOT NULL AND sha256 IS NOT NULL
         AND bytes_count IS NOT NULL AND bytes_count=OCTET_LENGTH(content) AND bytes_count>0));

-- Retire rows rather than severing historical invoice, cart or order references.
ALTER TABLE product_category ADD archived_at DATETIME(3) NULL,
    ADD CONSTRAINT ck_category_archive CHECK (archived_at IS NULL OR active=0);
ALTER TABLE club_banner ADD archived_at DATETIME(3) NULL,
    ADD CONSTRAINT ck_banner_archive CHECK (archived_at IS NULL OR ends_at IS NOT NULL);
ALTER TABLE club_announcement ADD archived_at DATETIME(3) NULL, ADD sort_order INT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_news_archive CHECK (archived_at IS NULL OR withdrawn_at IS NOT NULL);

-- Disclosure is tied to a specific owner and subject at publication, not just to the shop id.
ALTER TABLE club_license_disclosure
    MODIFY changed_by BIGINT UNSIGNED NULL,
    ADD platform_actor BIGINT UNSIGNED NULL, ADD owner_at_publication BIGINT UNSIGNED NULL,
    ADD CONSTRAINT fk_disclosure_actor FOREIGN KEY(platform_actor) REFERENCES plat_web_admin(actor),
    ADD CONSTRAINT fk_disclosure_owner FOREIGN KEY(owner_at_publication) REFERENCES usr_account(user_id),
    ADD CONSTRAINT ck_disclosure_actor CHECK (
        (changed_by IS NOT NULL AND platform_actor IS NULL AND owner_at_publication IS NULL) OR
        (changed_by IS NULL AND platform_actor IS NOT NULL AND owner_at_publication IS NOT NULL));

ALTER TABLE club_invite_code
    MODIFY created_by BIGINT UNSIGNED NULL,
    ADD platform_actor BIGINT UNSIGNED NULL,
    ADD CONSTRAINT fk_invite_actor FOREIGN KEY(platform_actor) REFERENCES plat_web_admin(actor),
    ADD CONSTRAINT ck_invite_actor CHECK (
        (created_by IS NOT NULL AND platform_actor IS NULL) OR
        (created_by IS NULL AND platform_actor IS NOT NULL AND target_role='CUSTOMER'));
