ALTER TABLE product ADD is_hot BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE club_announcement ADD highlight VARCHAR(160) NOT NULL DEFAULT '';
ALTER TABLE club_player_profile
    ADD title_badge VARCHAR(32) NOT NULL DEFAULT '',
    ADD designation_bps INT UNSIGNED NOT NULL DEFAULT 0,
    ADD CHECK (designation_bps <= 10000);
ALTER TABLE club_member_binding ADD pretty_id BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE club_membership_level
    ADD english_tag VARCHAR(48) NOT NULL DEFAULT '',
    ADD emblem_name VARCHAR(48) NOT NULL DEFAULT '';
