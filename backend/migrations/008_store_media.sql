ALTER TABLE media_file
    MODIFY content MEDIUMBLOB NULL,
    MODIFY mime_type ENUM('image/png','image/jpeg','audio/wav','audio/mp4') NOT NULL,
    ADD public_path VARCHAR(80) CHARACTER SET ascii,
    ADD sha256 CHAR(64) CHARACTER SET ascii,
    ADD bytes_count INT UNSIGNED,
    ADD media_url VARCHAR(200) GENERATED ALWAYS AS (IF(public_path IS NULL,
        CONCAT('/api/v1/club/media/',club_id,'/',media_id),CONCAT('https://club.idcgov.cn/media/public/',public_path))) VIRTUAL,
    ADD CHECK ((content IS NOT NULL AND public_path IS NULL) OR
        (content IS NULL AND scope='STORE' AND club_id=1 AND public_path IS NOT NULL AND sha256 IS NOT NULL
        AND bytes_count>0 AND LEFT(public_path,64)=sha256));
UPDATE media_file SET sha256=SHA2(content,256),bytes_count=OCTET_LENGTH(content);

ALTER TABLE product_category ADD parent_id BIGINT UNSIGNED,
    ADD FOREIGN KEY(club_id,parent_id) REFERENCES product_category(club_id,category_id);
ALTER TABLE product ADD display_sales INT UNSIGNED NOT NULL DEFAULT 0;
ALTER TABLE club_banner MODIFY product_id BIGINT UNSIGNED NULL;
ALTER TABLE club_announcement
    ADD category VARCHAR(32) NOT NULL DEFAULT '公告', ADD author VARCHAR(64),
    ADD read_count BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ADD highlights JSON, ADD cta VARCHAR(24), ADD cta_product_id BIGINT UNSIGNED,
    ADD cover_id BIGINT UNSIGNED,
    ADD FOREIGN KEY(club_id,cover_id) REFERENCES media_file(club_id,media_id),
    ADD FOREIGN KEY(club_id,cta_product_id) REFERENCES product(club_id,product_id);
ALTER TABLE club_member_binding
    ADD gender VARCHAR(12), ADD birthday DATE, ADD city VARCHAR(64), ADD signature VARCHAR(256),
    ADD show_games BOOLEAN NOT NULL DEFAULT TRUE, ADD background_id BIGINT UNSIGNED,
    ADD FOREIGN KEY(club_id,background_id) REFERENCES media_file(club_id,media_id);
CREATE INDEX ix_catalog_sales ON trd_order(club_id,product_id,paid_at);
CREATE TABLE product_addon (
    club_id BIGINT UNSIGNED NOT NULL,product_id BIGINT UNSIGNED NOT NULL,addon_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(64) NOT NULL,price_cents BIGINT UNSIGNED NOT NULL,active BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY(club_id,product_id,addon_id),
    FOREIGN KEY(club_id,product_id) REFERENCES product(club_id,product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE product_photo (
    club_id BIGINT UNSIGNED NOT NULL,product_id BIGINT UNSIGNED NOT NULL,media_id BIGINT UNSIGNED NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,PRIMARY KEY(club_id,product_id,media_id),
    FOREIGN KEY(club_id,product_id) REFERENCES product(club_id,product_id),
    FOREIGN KEY(club_id,media_id) REFERENCES media_file(club_id,media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Public display cards do not create identities, grant work privileges or assert age verification.
CREATE TABLE demo_talent (
    club_id BIGINT UNSIGNED NOT NULL CHECK(club_id=1),player_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(100) NOT NULL,game VARCHAR(128) NOT NULL,group_name VARCHAR(64) NOT NULL,
    title VARCHAR(256),bio TEXT,specialty VARCHAR(512),rating DECIMAL(3,2),order_count INT UNSIGNED NOT NULL,
    designation_bps INT UNSIGNED NOT NULL CHECK(designation_bps<=10000),positive_bps INT UNSIGNED,
    available BOOLEAN NOT NULL,avatar_id BIGINT UNSIGNED,cover_id BIGINT UNSIGNED,voice_id BIGINT UNSIGNED,
    voice_sec INT UNSIGNED,album JSON,PRIMARY KEY(club_id,player_id),KEY ix_group(club_id,group_name,order_count),
    FOREIGN KEY(club_id,avatar_id) REFERENCES media_file(club_id,media_id),
    FOREIGN KEY(club_id,cover_id) REFERENCES media_file(club_id,media_id),
    FOREIGN KEY(club_id,voice_id) REFERENCES media_file(club_id,media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE demo_favorite (
    club_id BIGINT UNSIGNED NOT NULL,user_id BIGINT UNSIGNED NOT NULL,player_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY(club_id,user_id,player_id),FOREIGN KEY(user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY(club_id,player_id) REFERENCES demo_talent(club_id,player_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
