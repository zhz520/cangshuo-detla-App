-- Local, least-privilege reader. No principal, session or grant is seeded by a migration.
CREATE TABLE plat_finance_reader (
    reader_id BIGINT UNSIGNED PRIMARY KEY,
    subject_hash BINARY(32) NOT NULL UNIQUE,
    revoked_at DATETIME(3) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plat_finance_session (
    session_hash BINARY(32) PRIMARY KEY,
    reader_id BIGINT UNSIGNED NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3) NULL,
    FOREIGN KEY(reader_id) REFERENCES plat_finance_reader(reader_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plat_finance_scope (
    reader_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    operation ENUM('REPORT','EXCEPTIONS') NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3) NULL,
    PRIMARY KEY(reader_id,club_id,operation),
    FOREIGN KEY(reader_id) REFERENCES plat_finance_reader(reader_id),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- No subject, token, channel ID, customer information, URL, or request body in the audit.
CREATE TABLE plat_finance_read_audit (
    audit_id BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
    reader_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NULL,
    business_day DATE NULL,
    operation ENUM('REPORT','EXCEPTIONS') NOT NULL,
    outcome ENUM('ALLOWED','DENIED') NOT NULL,
    recorded_at DATETIME(3) NOT NULL,
    KEY ix_reader_time(reader_id,recorded_at),
    FOREIGN KEY(reader_id) REFERENCES plat_finance_reader(reader_id),
    FOREIGN KEY(club_id) REFERENCES club_tenant(club_id),
    CHECK ((outcome='ALLOWED' AND club_id IS NOT NULL AND business_day IS NOT NULL)
        OR (outcome='DENIED' AND club_id IS NULL AND business_day IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER plat_finance_read_no_update BEFORE UPDATE ON plat_finance_read_audit FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform read audit';
CREATE TRIGGER plat_finance_read_no_delete BEFORE DELETE ON plat_finance_read_audit FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='immutable platform read audit';
