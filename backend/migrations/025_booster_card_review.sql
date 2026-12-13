-- 待审语音绝不经 STORE、素材库、通用证据或公共静态路径分发。
CREATE TABLE player_card_revision (
    club_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    revision_no BIGINT UNSIGNED NOT NULL,
    stage_name VARCHAR(64) NOT NULL,
    specialty VARCHAR(32) NOT NULL,
    bio VARCHAR(128) NOT NULL,
    voice_bytes MEDIUMBLOB,
    voice_sec TINYINT UNSIGNED NOT NULL,
    content_digest BINARY(32) NOT NULL,
    state ENUM('WAIT_SCAN','WAIT_OWNER','REJECTED','WITHDRAWN','EXPIRED','PUBLISHED') NOT NULL DEFAULT 'WAIT_SCAN',
    pending_player BIGINT UNSIGNED GENERATED ALWAYS AS (
        IF(state IN ('WAIT_SCAN','WAIT_OWNER'),player_profile_id,NULL)
    ) STORED,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at DATETIME(3) NOT NULL,
    scan_signature VARBINARY(64),
    scan_issued BIGINT UNSIGNED,
    operator_staff_id BIGINT UNSIGNED,
    operator_reason VARCHAR(160),
    decided_at DATETIME(3),
    PRIMARY KEY (club_id,player_profile_id,revision_no),
    UNIQUE KEY ux_card_pending (club_id,pending_player),
    KEY ix_card_expiry (state,expires_at),
    FOREIGN KEY (club_id,player_profile_id,user_id)
        REFERENCES club_player_profile(club_id,player_profile_id,user_id),
    FOREIGN KEY (club_id,operator_staff_id) REFERENCES club_staff(club_id,staff_id),
    CHECK (revision_no>0 AND voice_sec BETWEEN 0 AND 9),
    CHECK (voice_bytes IS NULL OR (voice_sec>0 AND OCTET_LENGTH(voice_bytes) BETWEEN 46 AND 864044)),
    CHECK (state NOT IN ('WAIT_SCAN','WAIT_OWNER') OR (voice_sec=0)=(voice_bytes IS NULL)),
    CHECK (state NOT IN ('WITHDRAWN','EXPIRED','REJECTED') OR voice_bytes IS NULL),
    CHECK ((state IN ('WAIT_SCAN','WAIT_OWNER'))=(decided_at IS NULL)),
    CHECK ((scan_signature IS NULL)=(scan_issued IS NULL)),
    CHECK (state NOT IN ('WAIT_OWNER','PUBLISHED') OR scan_signature IS NOT NULL),
    CHECK (state<>'PUBLISHED' OR operator_staff_id IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE club_player_profile
    ADD live_voice_revision BIGINT UNSIGNED NULL,
    ADD CONSTRAINT fk_live_profile_voice FOREIGN KEY (club_id,player_profile_id,live_voice_revision)
        REFERENCES player_card_revision(club_id,player_profile_id,revision_no);

DELIMITER $$
CREATE TRIGGER protect_player_card_revision BEFORE UPDATE ON player_card_revision FOR EACH ROW
BEGIN
    IF OLD.club_id<>NEW.club_id OR OLD.player_profile_id<>NEW.player_profile_id OR OLD.user_id<>NEW.user_id
       OR OLD.revision_no<>NEW.revision_no OR OLD.voice_sec<>NEW.voice_sec
       OR OLD.created_at<>NEW.created_at OR OLD.expires_at<>NEW.expires_at OR OLD.content_digest<>NEW.content_digest
       OR BINARY OLD.stage_name<>BINARY NEW.stage_name OR BINARY OLD.specialty<>BINARY NEW.specialty OR BINARY OLD.bio<>BINARY NEW.bio
       OR (NEW.voice_bytes IS NOT NULL AND NOT (OLD.voice_bytes <=> NEW.voice_bytes))
       OR (OLD.scan_signature IS NOT NULL AND (NOT (OLD.scan_signature <=> NEW.scan_signature) OR NOT (OLD.scan_issued <=> NEW.scan_issued)))
       OR NOT ((OLD.state='WAIT_SCAN' AND NEW.state IN ('WAIT_OWNER','REJECTED','WITHDRAWN','EXPIRED'))
            OR (OLD.state='WAIT_OWNER' AND NEW.state IN ('PUBLISHED','REJECTED','WITHDRAWN','EXPIRED'))
            OR (OLD.state='PUBLISHED' AND NEW.state='PUBLISHED' AND OLD.voice_bytes IS NOT NULL AND NEW.voice_bytes IS NULL
                AND OLD.operator_staff_id=NEW.operator_staff_id AND (OLD.operator_reason <=> NEW.operator_reason)
                AND OLD.decided_at=NEW.decided_at)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 immutable revision';
    END IF;
END$$
DELIMITER ;
