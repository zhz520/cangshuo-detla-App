-- An observed desk is not a role grant or a change to the App's active club.
-- Presence is scoped to one live browser login and one explicitly selected club.
CREATE TABLE merchant_web_chat_presence (
    club_id BIGINT UNSIGNED NOT NULL,
    session_id BIGINT UNSIGNED NOT NULL,
    observed_at DATETIME(3) NOT NULL,
    PRIMARY KEY(club_id,session_id),
    KEY ix_web_chat_seen(observed_at),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY(session_id) REFERENCES usr_login_session(session_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
