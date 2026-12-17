-- A pause on new orders is NOT an effective runoff request or authority to close.
-- Provision no users or grants here; an independently provisioned loopback
-- delta_runoff_writer account can be granted EXECUTE on this one exact routine.
CREATE TABLE plat_lc_owner_order_stop (
    club_id BIGINT UNSIGNED PRIMARY KEY,
    ticket_id BIGINT UNSIGNED NOT NULL,
    stopped_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_lc_order_stop_receipt FOREIGN KEY(club_id,ticket_id)
        REFERENCES plat_lc_owner_response(club_id,ticket_id),
    CHECK(club_id>1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER lc_owner_stop_update BEFORE UPDATE ON plat_lc_owner_order_stop FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable order stop';
CREATE TRIGGER lc_owner_stop_delete BEFORE DELETE ON plat_lc_owner_order_stop FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable order stop';

DELIMITER $$
CREATE TRIGGER lc_owner_stop_writer BEFORE INSERT ON plat_lc_owner_order_stop FOR EACH ROW
BEGIN
    IF BINARY SESSION_USER() NOT IN ('delta_runoff_writer@localhost','delta_runoff_writer@127.0.0.1')
       OR @@session.autocommit<>0 OR @@session.time_zone<>'+00:00' OR @@port=3306
       OR DATABASE() NOT REGEXP '^(delta|cangshuo_club)_[a-z0-9_]{1,40}_test$' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 independent order-stop writer required';
    END IF;
    SET NEW.stopped_at=SYSDATE(3);
END$$

-- Lock the tenant first. Order insertion takes a shared lock on the same row.
-- READ returns claims, never the stored MAC. APPLY requires the independently
-- computed existing receipt proof in the same locked transaction.
CREATE PROCEDURE lc_owner_stop(IN chosen_club BIGINT UNSIGNED, IN chosen_ticket BIGINT UNSIGNED,
                               IN do_apply BOOLEAN, IN verified_mac VARBINARY(32))
SQL SECURITY DEFINER
writer: BEGIN
    DECLARE tenant_owner BIGINT UNSIGNED DEFAULT NULL;
    DECLARE tenant_rev BIGINT UNSIGNED DEFAULT NULL;
    DECLARE latest_ticket BIGINT UNSIGNED DEFAULT NULL;
    DECLARE existing_ticket BIGINT UNSIGNED DEFAULT NULL;
    DECLARE eligible_ticket BIGINT UNSIGNED DEFAULT NULL;
    DECLARE ticket_at DATETIME(3) DEFAULT NULL;
    DECLARE decided_at DATETIME(3) DEFAULT NULL;
    DECLARE login_expires DATETIME(3) DEFAULT NULL;
    DECLARE wall_utc DATETIME(3) DEFAULT NULL;
    IF BINARY SESSION_USER() NOT IN ('delta_runoff_writer@localhost','delta_runoff_writer@127.0.0.1')
       OR @@session.autocommit<>0 OR @@session.time_zone<>'+00:00' OR @@port=3306
       OR DATABASE() NOT REGEXP '^(delta|cangshuo_club)_[a-z0-9_]{1,40}_test$'
       OR chosen_club IS NULL OR chosen_club<=1
       OR chosen_ticket IS NULL OR chosen_ticket=0 OR do_apply IS NULL OR do_apply NOT IN (0,1)
       OR (do_apply=0 AND verified_mac IS NOT NULL)
       OR (do_apply=1 AND (verified_mac IS NULL OR OCTET_LENGTH(verified_mac)<>32)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 order-stop context rejected';
    END IF;
    SELECT t.owner_user_id,t.lifecycle_revision INTO tenant_owner,tenant_rev
    FROM club_tenant t WHERE t.club_id=chosen_club AND t.club_status='ACTIVE' AND t.is_official_demo=0 FOR UPDATE;
    IF tenant_owner IS NULL OR tenant_rev IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 active tenant required';
    END IF;

    SELECT ticket_id INTO existing_ticket FROM plat_lc_owner_order_stop WHERE club_id=chosen_club FOR SHARE;
    IF existing_ticket IS NOT NULL THEN
        IF existing_ticket<>chosen_ticket THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 different order stop recorded';
        END IF;
        SELECT 'ALREADY_PAUSED' AS result;
        LEAVE writer;
    END IF;

    SELECT ticket_id INTO latest_ticket FROM plat_lc_runoff_ticket
    WHERE club_id=chosen_club ORDER BY ticket_id DESC LIMIT 1 FOR SHARE;
    IF latest_ticket IS NULL OR latest_ticket<>chosen_ticket THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40907 stale order-stop request';
    END IF;

    SELECT a.ticket_id,q.requested_at,a.decided_at,l.expires_at
      INTO eligible_ticket,ticket_at,decided_at,login_expires
    FROM plat_lc_owner_response a JOIN plat_lc_runoff_ticket q USING(club_id,ticket_id)
    JOIN usr_account u ON u.user_id=a.owner_user_id
    JOIN club_staff s ON s.club_id=a.club_id AND s.staff_id=a.staff_id AND s.user_id=a.owner_user_id
    JOIN club_member_binding m ON m.club_id=a.club_id AND m.user_id=a.owner_user_id
    JOIN usr_login_session l ON l.session_id=a.session_id AND l.user_id=a.owner_user_id
    WHERE a.club_id=chosen_club AND a.ticket_id=chosen_ticket AND a.action='ACCEPT'
      AND (do_apply=0 OR a.receipt_mac=verified_mac)
      AND a.owner_user_id=tenant_owner AND a.lifecycle_revision=tenant_rev
      AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
      AND s.staff_status='ACTIVE' AND s.is_super_manager=1 AND m.member_status='JOINED'
      AND l.client_type='MERCHANT_WEB' AND l.login_method='PASSWORD'
      AND l.revoked_at IS NULL
      AND NOT EXISTS(SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=u.user_id FOR SHARE)
      AND NOT EXISTS(SELECT 1 FROM gov_close_request c WHERE c.club_id=chosen_club FOR SHARE)
      AND EXISTS(SELECT 1 FROM club_staff_role_rel x JOIN club_role r USING(club_id,role_id)
          WHERE x.club_id=s.club_id AND x.staff_id=s.staff_id
            AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('rbac.manage')) FOR SHARE)
    FOR SHARE;
    -- Session SET timestamp can alter NOW/UTC_TIMESTAMP. With fixed UTC,
    -- read actual wall time after locking all eligibility records.
    SET wall_utc=SYSDATE(3);
    IF eligible_ticket IS NULL OR ticket_at NOT BETWEEN wall_utc-INTERVAL 2 DAY AND wall_utc
       OR decided_at NOT BETWEEN wall_utc-INTERVAL 1 MINUTE AND wall_utc OR login_expires<=wall_utc THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 current owner consent required';
    END IF;

    IF do_apply THEN
        INSERT INTO plat_lc_owner_order_stop(club_id,ticket_id) VALUES(chosen_club,chosen_ticket);
        SELECT 'PAUSED' AS result;
    ELSE
        SELECT 'VERIFY' AS result,owner_user_id,staff_id,session_id,lifecycle_revision,
               LOWER(HEX(revision_digest)) AS revision_digest,LOWER(HEX(key_digest)) AS key_digest
        FROM plat_lc_owner_response WHERE club_id=chosen_club AND ticket_id=chosen_ticket FOR SHARE;
    END IF;
END$$

CREATE TRIGGER lc_owner_stop_transfer BEFORE UPDATE ON club_tenant FOR EACH ROW
PRECEDES lc_owner_transfer_guard
BEGIN
    IF NOT(NEW.owner_user_id<=>OLD.owner_user_id)
       AND EXISTS(SELECT 1 FROM plat_lc_owner_order_stop WHERE club_id=OLD.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 paused shop requires separate owner resolution';
    END IF;
END$$

CREATE TRIGGER lc_owner_stop_new_order BEFORE INSERT ON trd_order FOR EACH ROW
FOLLOWS gov_freeze_trd_order
BEGIN
    IF EXISTS (SELECT 1 FROM club_tenant WHERE club_id=NEW.club_id AND is_official_demo=0 FOR SHARE)
       AND EXISTS (SELECT 1 FROM plat_lc_owner_order_stop WHERE club_id=NEW.club_id FOR SHARE) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 store has paused new orders';
    END IF;
END$$
DELIMITER ;
