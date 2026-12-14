ALTER TABLE club_tenant ADD COLUMN default_deposit_cents BIGINT UNSIGNED NOT NULL DEFAULT 0;

CREATE TABLE player_application (
    club_id BIGINT UNSIGNED NOT NULL, player_profile_id BIGINT UNSIGNED NOT NULL, user_id BIGINT UNSIGNED NOT NULL,
    code_id BIGINT UNSIGNED NOT NULL, rank_label VARCHAR(64) NOT NULL, proof_media_id BIGINT UNSIGNED NOT NULL,
    commit_hash CHAR(64) NOT NULL, created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,player_profile_id),
    FOREIGN KEY (club_id,player_profile_id,user_id) REFERENCES club_player_profile(club_id,player_profile_id,user_id),
    FOREIGN KEY (club_id,proof_media_id) REFERENCES media_file(club_id,media_id),
    FOREIGN KEY (code_id) REFERENCES club_invite_code(code_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE player_pledge (
    club_id BIGINT UNSIGNED NOT NULL, user_id BIGINT UNSIGNED NOT NULL, commit_hash CHAR(64) NOT NULL,
    signed_text VARCHAR(1024) NOT NULL, created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,user_id,commit_hash), FOREIGN KEY (user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    CHECK (commit_hash=SHA2(signed_text,256))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TRIGGER pledge_no_update BEFORE UPDATE ON player_pledge FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PLEDGE';
CREATE TRIGGER pledge_no_delete BEFORE DELETE ON player_pledge FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PLEDGE';

CREATE TABLE player_team (
    club_id BIGINT UNSIGNED NOT NULL, order_id BIGINT UNSIGNED NOT NULL,
    trade_id BIGINT UNSIGNED, demo_id BIGINT UNSIGNED,
    leader_id BIGINT UNSIGNED, pool_bps INT UNSIGNED NOT NULL, capacity TINYINT UNSIGNED NOT NULL,
    status ENUM('FORMING','ACTIVE','REASSIGN','RELEASED') NOT NULL,
    PRIMARY KEY(club_id,order_id),
    FOREIGN KEY(club_id,trade_id) REFERENCES trd_order(club_id,order_id),
    FOREIGN KEY(club_id,demo_id) REFERENCES demo_order(club_id,order_id),
    FOREIGN KEY(club_id,leader_id) REFERENCES club_player_profile(club_id,player_profile_id),
    CHECK ((trade_id IS NOT NULL AND trade_id=order_id AND demo_id IS NULL) OR
           (demo_id IS NOT NULL AND demo_id=order_id AND trade_id IS NULL)),
    CHECK (capacity BETWEEN 1 AND 5 AND pool_bps<=10000)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE player_team_member (
    club_id BIGINT UNSIGNED NOT NULL, order_id BIGINT UNSIGNED NOT NULL, player_profile_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL, share_bps INT UNSIGNED NOT NULL, expires_at DATETIME(3),
    status ENUM('INVITED','ACCEPTED','DECLINED','CANCELLED','EXPIRED','SERVING','REPLACED','COMPLETED') NOT NULL,
    PRIMARY KEY(club_id,order_id,player_profile_id), KEY ix_team_user(club_id,user_id,status),
    KEY ix_team_expiry(club_id,status,expires_at),
    FOREIGN KEY(club_id,order_id) REFERENCES player_team(club_id,order_id),
    FOREIGN KEY(club_id,player_profile_id,user_id) REFERENCES club_player_profile(club_id,player_profile_id,user_id),
    CHECK (share_bps<=10000)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE player_replacement (
    club_id BIGINT UNSIGNED NOT NULL, request_id BIGINT UNSIGNED NOT NULL, order_id BIGINT UNSIGNED NOT NULL,
    requester_user_id BIGINT UNSIGNED NOT NULL, kind ENUM('REPLACE_SELF','REPLACE_ALL','CUSTOMER') NOT NULL,
    target_id BIGINT UNSIGNED, retained_bps INT UNSIGNED NOT NULL DEFAULT 0,
    reason VARCHAR(500) NOT NULL, status ENUM('PENDING','APPROVED','REJECTED','STALE') NOT NULL DEFAULT 'PENDING',
    reviewer_user_id BIGINT UNSIGNED, review_reason VARCHAR(500), reviewed_at DATETIME(3),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    pending_order BIGINT UNSIGNED GENERATED ALWAYS AS (IF(status='PENDING',order_id,NULL)) STORED,
    PRIMARY KEY(club_id,request_id), UNIQUE (club_id,pending_order), KEY ix_order_requests(club_id,order_id,created_at),
    FOREIGN KEY (club_id,order_id) REFERENCES player_team(club_id,order_id),
    FOREIGN KEY (club_id,target_id) REFERENCES club_player_profile(club_id,player_profile_id),
    FOREIGN KEY (requester_user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY (reviewer_user_id) REFERENCES usr_account(user_id),
    CHECK (reviewer_user_id IS NULL OR requester_user_id<>reviewer_user_id),
    CHECK (retained_bps<10000 AND ((kind='REPLACE_SELF')=(target_id IS NOT NULL)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE player_payee (
    club_id BIGINT UNSIGNED NOT NULL, player_profile_id BIGINT UNSIGNED NOT NULL, user_id BIGINT UNSIGNED NOT NULL,
    name_cipher VARCHAR(256) NOT NULL, account_cipher VARCHAR(256) NOT NULL, masked_account VARCHAR(12) NOT NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY(club_id,player_profile_id),
    FOREIGN KEY(club_id,player_profile_id,user_id) REFERENCES club_player_profile(club_id,player_profile_id,user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE player_deposit
    ADD COLUMN refund_no VARCHAR(64) NULL,
    ADD COLUMN reviewed_by BIGINT UNSIGNED NULL,
    ADD COLUMN created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    ADD COLUMN updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    ADD COLUMN active_profile BIGINT UNSIGNED GENERATED ALWAYS AS (IF(state IN ('UNPAID','PAID','WAIT_AUDIT','REFUNDING'),player_profile_id,NULL)) STORED,
    ADD UNIQUE KEY uk_club_deposit_request (club_id,refund_no),
    ADD UNIQUE KEY uk_club_deposit_active (club_id,active_profile),
    ADD KEY ix_deposit_profile (club_id,player_profile_id,created_at),
    ADD FOREIGN KEY (reviewed_by) REFERENCES usr_account(user_id);

ALTER TABLE club_player_profile ADD COLUMN next_duty_at DATETIME(3) NULL,
    ADD KEY ix_duty_due(club_id,next_duty_at);

-- Only trusted verification infrastructure can provision this account-bound recipient.
-- No client-facing route can create an identity or mark a recipient verified.
ALTER TABLE usr_account ADD COLUMN verified_wechat_cipher VARCHAR(256) NOT NULL DEFAULT '';
