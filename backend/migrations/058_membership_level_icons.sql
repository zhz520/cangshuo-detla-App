-- V058: Membership level custom icons & tier display benefits (per-club configurable).
ALTER TABLE club_membership_level
    ADD COLUMN icon_media_id BIGINT UNSIGNED NULL,
    ADD COLUMN discount_label VARCHAR(24) NOT NULL DEFAULT '',
    ADD COLUMN monthly_coupon VARCHAR(24) NOT NULL DEFAULT '',
    ADD CONSTRAINT fk_club_membership_level_icon
        FOREIGN KEY (club_id, icon_media_id) REFERENCES media_file(club_id, media_id);

UPDATE club_membership_level SET discount_label='9.8 折', monthly_coupon='¥10' WHERE level_no=1 AND discount_label='';
UPDATE club_membership_level SET discount_label='9.6 折', monthly_coupon='¥25' WHERE level_no=2 AND discount_label='';
UPDATE club_membership_level SET discount_label='9.5 折', monthly_coupon='¥50' WHERE level_no=3 AND discount_label='';
UPDATE club_membership_level SET discount_label='9.3 折', monthly_coupon='¥88' WHERE level_no=4 AND discount_label='';
UPDATE club_membership_level SET discount_label='9.1 折', monthly_coupon='¥128' WHERE level_no=5 AND discount_label='';
UPDATE club_membership_level SET discount_label='8.9 折', monthly_coupon='¥188' WHERE level_no=6 AND discount_label='';
UPDATE club_membership_level SET discount_label='8.5 折', monthly_coupon='¥388' WHERE level_no=7 AND discount_label='';
