-- The official exhibition roster and real player identities never share a key space.
ALTER TABLE demo_talent
    ADD catalog_state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PUBLISHED',
    ADD catalog_revision BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_demo_catalog_state CHECK (catalog_state IN ('PUBLISHED','OFFLINE','FROZEN','ARCHIVED')
        AND (catalog_state='PUBLISHED' OR available=0));
ALTER TABLE club_player_profile
    ADD catalog_hold BOOLEAN NOT NULL DEFAULT FALSE,
    ADD catalog_album JSON,
    ADD CONSTRAINT ck_profile_hold CHECK (catalog_hold=0 OR audit_status IN ('FROZEN','TERMINATED')),
    ADD CONSTRAINT ck_profile_album CHECK (catalog_album IS NULL OR JSON_TYPE(catalog_album)='ARRAY');

-- Scope is deliberately per-account, not per club. Erasure wins over notes and re-enablement.
ALTER TABLE usr_account
    ADD catalog_note VARCHAR(160) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '',
    ADD catalog_revision BIGINT UNSIGNED NOT NULL DEFAULT 0;
CREATE TRIGGER platform_note_scrub BEFORE UPDATE ON usr_account FOR EACH ROW
SET NEW.catalog_note=IF(NEW.account_status='DELETED','',NEW.catalog_note);

-- No origin text, amount, buyer snapshot, or private evidence is rewritten by a platform decision.
ALTER TABLE order_complaint
    ADD platform_claimed_by BIGINT UNSIGNED NULL,
    ADD platform_closed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD platform_appeal_done BOOLEAN NOT NULL DEFAULT FALSE,
    ADD platform_revision BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ADD CONSTRAINT fk_platform_claim_0 FOREIGN KEY(platform_claimed_by) REFERENCES plat_web_admin(actor),
    ADD CONSTRAINT ck_platform_claim_0 CHECK (platform_claimed_by IS NULL OR state IN ('OPEN','APPEALED'));
ALTER TABLE demo_complaint
    ADD platform_claimed_by BIGINT UNSIGNED NULL,
    ADD platform_closed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD platform_appeal_done BOOLEAN NOT NULL DEFAULT FALSE,
    ADD platform_revision BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ADD CONSTRAINT fk_platform_claim_1 FOREIGN KEY(platform_claimed_by) REFERENCES plat_web_admin(actor),
    ADD CONSTRAINT ck_platform_claim_1 CHECK (platform_claimed_by IS NULL OR state IN ('OPEN','APPEALED'));
ALTER TABLE player_review
    ADD platform_hidden_at DATETIME(3) NULL,
    ADD platform_reviewed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD platform_revision BIGINT UNSIGNED NOT NULL DEFAULT 0;
ALTER TABLE demo_review
    ADD platform_hidden_at DATETIME(3) NULL,
    ADD platform_reviewed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD platform_revision BIGINT UNSIGNED NOT NULL DEFAULT 0;

CREATE TABLE plat_catalog_decision (
    event_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    actor BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NULL,
    subject VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    profile_id BIGINT UNSIGNED NULL,
    action_code VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    occurred_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY ix_decision_target(club_id,subject,target_id,occurred_at),
    FOREIGN KEY(actor) REFERENCES plat_web_admin(actor),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    CHECK ((subject='ACCOUNT' AND club_id IS NULL) OR
           (subject IN ('REVIEW','COMPLAINT','DEMO_CARD','PROFILE') AND club_id IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER plat_catalog_event_noedit BEFORE UPDATE ON plat_catalog_decision FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable catalog event';
CREATE TRIGGER plat_catalog_event_nodelete BEFORE DELETE ON plat_catalog_decision FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable catalog event';
