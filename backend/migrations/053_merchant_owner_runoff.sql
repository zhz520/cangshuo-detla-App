-- A platform support ticket is never a merchant's authorization to stop new commerce.
-- A Web consent receipt names the actual owner and verified active merchant session.
ALTER TABLE plat_lc_runoff_ticket
    ADD ticket_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT FIRST,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY(ticket_id),
    ADD UNIQUE KEY uq_lc_runoff_ticket(club_id,ticket_id);

CREATE TABLE plat_lc_owner_response (
    club_id BIGINT UNSIGNED NOT NULL,
    ticket_id BIGINT UNSIGNED NOT NULL,
    owner_user_id BIGINT UNSIGNED NOT NULL,
    staff_id BIGINT UNSIGNED NOT NULL,
    session_id BIGINT UNSIGNED NOT NULL,
    lifecycle_revision BIGINT UNSIGNED NOT NULL,
    action ENUM('ACCEPT','DECLINE') NOT NULL,
    revision_digest BINARY(32) NOT NULL,
    key_digest BINARY(32) NOT NULL,
    receipt_mac BINARY(32) NOT NULL UNIQUE,
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,ticket_id),
    UNIQUE KEY uq_lc_owner_idem(club_id,owner_user_id,key_digest),
    FOREIGN KEY(club_id,ticket_id) REFERENCES plat_lc_runoff_ticket(club_id,ticket_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE gov_close_request
    ADD request_source ENUM('OWNER_DIRECT','OWNER_WEB') NOT NULL DEFAULT 'OWNER_DIRECT',
    ADD owner_ticket_id BIGINT UNSIGNED,
    ADD CONSTRAINT fk_lc_close_response FOREIGN KEY(club_id,owner_ticket_id)
        REFERENCES plat_lc_owner_response(club_id,ticket_id),
    ADD CHECK((request_source='OWNER_WEB')=(owner_ticket_id IS NOT NULL));

CREATE TRIGGER lc_response_update BEFORE UPDATE ON plat_lc_owner_response FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable owner response';
CREATE TRIGGER lc_response_delete BEFORE DELETE ON plat_lc_owner_response FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable owner response';

DELIMITER $$
CREATE TRIGGER lc_response_guard BEFORE INSERT ON plat_lc_owner_response FOR EACH ROW
BEGIN
    IF NOT EXISTS(
        SELECT 1 FROM plat_lc_runoff_ticket q JOIN club_tenant t USING(club_id)
        JOIN club_staff s ON s.club_id=q.club_id AND s.user_id=t.owner_user_id
        JOIN usr_account u ON u.user_id=t.owner_user_id
        JOIN usr_login_session l ON l.user_id=u.user_id
        JOIN club_member_binding mb ON mb.club_id=t.club_id AND mb.user_id=u.user_id
        WHERE q.club_id=NEW.club_id AND q.ticket_id=NEW.ticket_id
          AND q.requested_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 2 DAY AND UTC_TIMESTAMP(3)
          AND t.owner_user_id=NEW.owner_user_id AND t.lifecycle_revision=NEW.lifecycle_revision
          AND t.is_official_demo=0 AND t.club_status='ACTIVE'
          AND s.staff_status='ACTIVE' AND s.staff_id=NEW.staff_id AND s.is_super_manager=1
          AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED' AND mb.member_status='JOINED'
          AND l.session_id=NEW.session_id AND l.client_type='MERCHANT_WEB' AND l.login_method='PASSWORD'
          AND l.expires_at>UTC_TIMESTAMP(3) AND l.revoked_at IS NULL
          AND NOT EXISTS(SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=u.user_id)
          AND NOT EXISTS(SELECT 1 FROM gov_close_request c WHERE c.club_id=q.club_id)
          AND NOT EXISTS(SELECT 1 FROM plat_lc_runoff_ticket newer WHERE newer.club_id=q.club_id
            AND newer.ticket_id>q.ticket_id)
          AND EXISTS(SELECT 1 FROM club_staff_role_rel x JOIN club_role r USING(club_id,role_id)
            WHERE x.club_id=s.club_id AND x.staff_id=s.staff_id
              AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('rbac.manage')))
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 current verified shop owner required';
    END IF;
    SET NEW.decided_at=UTC_TIMESTAMP(3);
END$$

CREATE TRIGGER lc_web_owner_close_guard BEFORE INSERT ON gov_close_request FOR EACH ROW
FOLLOWS gov_request_guard
BEGIN
    -- V030 consumers stop new commerce from the existence of a request alone.
    -- The normal production JDBC account can register consent, not effective run-off.
    -- A fixture schema on the same physical machine may exercise both actual flows.
    IF NOT (DATABASE() REGEXP '^[A-Za-z0-9_]+_(test|dev)$'
          AND SUBSTRING_INDEX(SESSION_USER(),'@',-1) IN ('localhost','127.0.0.1')) AND
       (BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') OR NEW.request_source<>'OWNER_WEB') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 effective runoff requires an independent local writer';
    END IF;

    IF NEW.request_source='OWNER_WEB' AND NOT EXISTS (
        SELECT 1 FROM plat_lc_owner_response a JOIN club_tenant t USING(club_id)
        JOIN usr_login_session l ON l.session_id=a.session_id AND l.user_id=a.owner_user_id
        WHERE a.club_id=NEW.club_id AND a.ticket_id=NEW.owner_ticket_id AND a.owner_user_id=NEW.owner_user_id
          AND t.owner_user_id=a.owner_user_id AND t.lifecycle_revision=a.lifecycle_revision
          AND a.action='ACCEPT' AND a.receipt_mac=NEW.key_digest
          AND a.decided_at BETWEEN UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE AND UTC_TIMESTAMP(3)
          AND l.client_type='MERCHANT_WEB' AND l.revoked_at IS NULL AND l.expires_at>UTC_TIMESTAMP(3)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 original web owner consent required';
    END IF;
END$$

-- Ordinary production app JDBC cannot manufacture effective checks or final
-- approval rows, or change a first close even if a historical request exists.
CREATE TRIGGER lc_platform_runoff_writer_guard BEFORE INSERT ON plat_lc_runoff FOR EACH ROW
BEGIN
    IF NOT (DATABASE() REGEXP '^[A-Za-z0-9_]+_(test|dev)$'
          AND SUBSTRING_INDEX(SESSION_USER(),'@',-1) IN ('localhost','127.0.0.1'))
       AND BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 effective platform runoff requires an independent local writer';
    END IF;
END$$

CREATE TRIGGER lc_legacy_runoff_writer_guard BEFORE INSERT ON gov_decision FOR EACH ROW
FOLLOWS gov_distinct
BEGIN
    IF NEW.operation IN ('CHECK','CLOSE') AND NOT (DATABASE() REGEXP '^[A-Za-z0-9_]+_(test|dev)$'
          AND SUBSTRING_INDEX(SESSION_USER(),'@',-1) IN ('localhost','127.0.0.1'))
       AND BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 effective legacy runoff requires an independent local writer';
    END IF;
END$$

CREATE TRIGGER lc_terminal_runoff_writer_guard BEFORE UPDATE ON club_tenant FOR EACH ROW
FOLLOWS gov_terminal_guard
BEGIN
    IF OLD.club_status<>'CLOSED' AND NEW.club_status='CLOSED' AND NOT (DATABASE() REGEXP '^[A-Za-z0-9_]+_(test|dev)$'
          AND SUBSTRING_INDEX(SESSION_USER(),'@',-1) IN ('localhost','127.0.0.1'))
       AND BINARY SESSION_USER() NOT IN ('root@localhost','root@127.0.0.1') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40302 effective first-close requires an independent local writer';
    END IF;
END$$
DELIMITER ;
