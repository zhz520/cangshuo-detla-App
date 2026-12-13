-- 亮照图片仅存负责人另行提交、经服务器重编码并加水印的公示副本，不能引用留档凭证。
CREATE TABLE club_license_disclosure (
    club_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    revision BIGINT UNSIGNED NOT NULL,
    changed_by BIGINT UNSIGNED NOT NULL,
    changed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    subject_hash BINARY(32) NOT NULL,
    watermarked_jpeg MEDIUMBLOB NULL,
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY (changed_by) REFERENCES usr_account(user_id),
    CHECK (revision>0),
    CHECK (watermarked_jpeg IS NULL OR OCTET_LENGTH(watermarked_jpeg) BETWEEN 1 AND 1572864)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE club_license_challenge (
    club_id BIGINT UNSIGNED NOT NULL,
    challenge_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision BIGINT UNSIGNED NOT NULL,
    answer_mac BINARY(32) NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    PRIMARY KEY (club_id,challenge_id),
    KEY ix_disclosure_expiry(club_id,expires_at),
    FOREIGN KEY (club_id) REFERENCES club_license_disclosure(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
