-- 仅在独立空开发库内执行；不创建支付凭据、真实手机号或外部链接。
INSERT IGNORE INTO plat_system_config (config_key,config_value) VALUES
('local_seed_v1','1'),('privacy_version','1'),('default_fee_bps','600');

INSERT INTO usr_account (user_id,boss_short_id,age_status,last_active_club_id) VALUES
(101,'7281946','UNKNOWN',0),(102,'3902785','ADULT_VERIFIED',2),
(103,'8629041','MINOR',0),(104,'5371692','ADULT_VERIFIED',2),
(105,'6942803','ADULT_VERIFIED',0),(106,'2598374','ADULT_VERIFIED',0),
(107,'4893512','ADULT_VERIFIED',2),(108,'7539264','ADULT_VERIFIED',3);

INSERT INTO club_tenant
(club_id,club_code,club_name,notice_text,license_type,company_name,unified_credit_code,
 license_image_private_key,legal_person_name,owner_user_id,is_official_demo,club_status) VALUES
(1,'OFFICIAL','官方直营体验空间','欢迎体验双排陪练','TEST','直营测试','TEST01','','测试主体',105,1,'ACTIVE'),
(2,'TIDE','潮汐电竞','今晚开放战术复盘预约','TEST','潮汐测试','TEST02','','测试主体',102,0,'ACTIVE'),
(3,'PEAK','山岚俱乐部','周末训练营开放报名','TEST','山岚测试','TEST03','','测试主体',108,0,'ACTIVE');

INSERT INTO club_membership_level (club_id,level_no,level_name,min_points)
SELECT club_id,0,'普通会员',0 FROM club_tenant;
INSERT INTO club_membership_level (club_id,level_no,level_name,min_points,english_tag,emblem_name)
SELECT club_id,1,'骑士',1,'BRONZE KNIGHT','青铜星盾徽' FROM club_tenant
UNION ALL SELECT club_id,2,'男爵',800,'STERLING BARON','白银双剑徽' FROM club_tenant
UNION ALL SELECT club_id,3,'子爵',2000,'GOLDEN VISCOUNT','流金桂冠徽' FROM club_tenant
UNION ALL SELECT club_id,4,'伯爵',3000,'EMERALD EARL','翡翠金翼盾' FROM club_tenant
UNION ALL SELECT club_id,5,'侯爵',6000,'SAPPHIRE MARQUIS','苍穹蓝钻翼' FROM club_tenant
UNION ALL SELECT club_id,6,'公爵',12000,'AMETHYST DUKE','紫晶星皇冕' FROM club_tenant
UNION ALL SELECT club_id,7,'帝皇',25000,'OBSIDIAN SOVEREIGN','黑金红宝龙冕' FROM club_tenant;
INSERT INTO club_fee_rebate_account (club_id) SELECT club_id FROM club_tenant;
INSERT INTO store_coupon(club_id,coupon_id,title,threshold_cents,discount_cents,expires_at)
SELECT club_id,1001,'体验满 9 元减 1 元',900,100,UTC_TIMESTAMP(3)+INTERVAL 90 DAY
FROM club_tenant WHERE club_id=1 AND is_official_demo=1;
INSERT INTO club_invite_code (club_id,invite_code_display,invite_code_norm,created_by) VALUES
(2,'潮汐Ab8','潮汐AB8',102),(3,'山岚66','山岚66',108);

INSERT INTO club_member_binding (club_id,user_id,source_invite_code,club_nickname,switch_wealth_stealth) VALUES
(1,106,'','黎明',0),(1,105,'','向晴',0),(2,102,'','听潮',0),(2,104,'','晚星',0),
(2,107,'','匿名会员',1),(3,108,'','云山',0);

INSERT INTO club_staff (staff_id,club_id,user_id,staff_name,work_duty_status) VALUES
(201,2,102,'听潮','ON_DUTY'),(202,2,104,'晚星','ON_DUTY');
INSERT INTO club_role (role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json) VALUES
(301,2,'CS','客服',JSON_ARRAY('staff.read','staff.duty','cs.lock','cs.rank','refund.review','refund.approve','orders.read',
 'rbac.manage','dispatch.write','withdraw.approve'),JSON_ARRAY()),
(302,2,'OPS','运营',JSON_ARRAY('staff.read','staff.duty','cs.lock','catalog.read','catalog.write','refund.approve','orders.read'),JSON_ARRAY());
INSERT INTO club_role (role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json) VALUES
(303,2,'OWNER','店长',JSON_ARRAY('orders.manage','players.manage','finance.read','promo.manage','cs.adjust'),JSON_ARRAY());
INSERT INTO club_staff_role_rel (club_id,staff_id,role_id) VALUES (2,201,301),(2,201,302),(2,201,303),(2,202,302);

-- 自制 PNG 测试样本，二进制保存在各自店内。
INSERT INTO media_file (club_id,media_id,owner_user_id,scope,mime_type,content) VALUES
(1,11,105,'STORE','image/png',X'89504e470d0a1a0a0000000d49484452000000080000000808020000004b6d29dc000000d349444154780101c80037ff002e5dab2e5dab2e5dab2e5dab2e5dab2e5dabf8f5ebf8f5eb002e5dab2e5dab2e5dab2e5dab2e5dabf8f5ebf8f5eb2e5dab002e5dab2e5dab2e5dab2e5dabf8f5ebf8f5eb2e5dab2e5dab002e5dab2e5dab2e5dabf8f5ebf8f5eb2e5dab2e5dab2e5dab002e5dab2e5dabf8f5ebf8f5eb2e5dab2e5dab2e5dab2e5dab002e5dabf8f5ebf8f5eb2e5dab2e5dab2e5dab2e5dab2e5dab00f8f5ebf8f5eb2e5dab2e5dab2e5dab2e5dab2e5dab2e5dab00f8f5eb2e5dab2e5dab2e5dab2e5dab2e5dab2e5dab2e5dab633265fff6f82d450000000049454e44ae426082'),
(2,21,102,'STORE','image/png',X'89504e470d0a1a0a0000000d49484452000000080000000808020000004b6d29dc000000d349444154780101c80037ff001e8a7a1e8a7a1e8a7a1e8a7a1e8a7a1e8a7af8f5ebf8f5eb001e8a7a1e8a7a1e8a7a1e8a7a1e8a7af8f5ebf8f5eb1e8a7a001e8a7a1e8a7a1e8a7a1e8a7af8f5ebf8f5eb1e8a7a1e8a7a001e8a7a1e8a7a1e8a7af8f5ebf8f5eb1e8a7a1e8a7a1e8a7a001e8a7a1e8a7af8f5ebf8f5eb1e8a7a1e8a7a1e8a7a1e8a7a001e8a7af8f5ebf8f5eb1e8a7a1e8a7a1e8a7a1e8a7a1e8a7a00f8f5ebf8f5eb1e8a7a1e8a7a1e8a7a1e8a7a1e8a7a1e8a7a00f8f5eb1e8a7a1e8a7a1e8a7a1e8a7a1e8a7a1e8a7a1e8a7af23d622b60fd92440000000049454e44ae426082'),
(3,31,108,'STORE','image/png',X'89504e470d0a1a0a0000000d49484452000000080000000808020000004b6d29dc000000d349444154780101c80037ff008b47a58b47a58b47a58b47a58b47a58b47a5f8f5ebf8f5eb008b47a58b47a58b47a58b47a58b47a5f8f5ebf8f5eb8b47a5008b47a58b47a58b47a58b47a5f8f5ebf8f5eb8b47a58b47a5008b47a58b47a58b47a5f8f5ebf8f5eb8b47a58b47a58b47a5008b47a58b47a5f8f5ebf8f5eb8b47a58b47a58b47a58b47a5008b47a5f8f5ebf8f5eb8b47a58b47a58b47a58b47a58b47a500f8f5ebf8f5eb8b47a58b47a58b47a58b47a58b47a58b47a500f8f5eb8b47a58b47a58b47a58b47a58b47a58b47a58b47a539b27270494465a20000000049454e44ae426082');

INSERT INTO product_category (club_id,category_id,name) VALUES
(1,11,'双排体验'),(2,21,'进阶训练'),(2,22,'战术课'),(3,31,'训练营');
INSERT INTO product (club_id,product_id,category_id,title,description,game,platform,cover_media_id,on_sale) VALUES
(1,111,11,'双排入门','熟悉地图与队友配合','峡谷','手游',11,1),
(2,211,21,'潮汐进阶陪练','双人配合与节奏训练','峡谷','手游',21,1),
(2,212,22,'战术复盘','对局录像逐段讲解','战场','端游',21,1),
(3,311,31,'山岚周末训练营','小队沟通训练','战场','端游',31,1);
INSERT INTO product_sku (club_id,product_id,sku_id,name,unit,price_cents,on_sale) VALUES
(1,111,1101,'体验一局','局',990,1),(2,211,2101,'单局','局',1990,1),
(2,211,2102,'三局','组',5490,1),(2,212,2103,'一小时','小时',3990,1),
(3,311,3101,'两小时','次',6990,1);
INSERT INTO sku_admission (club_id,sku_id,client_type,approved_at)
SELECT club_id,sku_id,'APP_ANDROID',UTC_TIMESTAMP(3) FROM product_sku;
INSERT INTO club_banner (club_id,banner_id,title,media_id,product_id) VALUES
(1,11,'双排体验',11,111),(2,21,'进阶陪练',21,211),(3,31,'周末训练营',31,311);
INSERT INTO club_announcement (club_id,announcement_id,title,summary,body,published_at) VALUES
(1,11,'预约须知','请确认游戏区服','预约时请填写区服和方便开局的时间。',UTC_TIMESTAMP(3)),
(2,21,'潮汐课程表','复盘课本周开放','战术复盘开放预约，请提前准备对局录像。',UTC_TIMESTAMP(3)),
(3,31,'训练营安排','本周六开课','开课前十分钟集合。',UTC_TIMESTAMP(3));

INSERT INTO usr_player_global_busy_state (user_id) VALUES (106),(104),(108);
INSERT INTO club_player_profile
(player_profile_id,club_id,user_id,stage_nickname,avatar_media_id,game,price_cents,
 work_duty_status,audit_status,specialty_badge,paid_order_count) VALUES
(110,1,106,'黎明',11,'峡谷',990,'ON_DUTY','APPROVED','入门教学',1),
(210,2,104,'晚星',21,'峡谷',1990,'ON_DUTY','APPROVED','节奏训练',2),
(220,2,106,'长风',21,'战场',3990,'OFF_DUTY','APPROVED','战术分析',0),
(310,3,108,'云山',31,'战场',6990,'ON_DUTY','APPROVED','小队协作',0);

-- 本地已完结业务样本专供实时榜单聚合；不生成任何待执行的渠道资金动作。
INSERT INTO trd_order
(order_id,club_id,order_no,customer_user_id,order_mode,product_id,sku_id,product_snapshot_json,
 primary_player_profile_id,total_amount_cents,pay_amount_cents,platform_fee_rate_bps,
 order_status,settled_status,paid_at,completed_at)
SELECT d.id,s.club_id,CONCAT('LOCAL-',d.id),d.buyer,'DESIGNATED',s.product_id,s.sku_id,
 JSON_OBJECT('title',(SELECT title FROM product p WHERE p.club_id=s.club_id AND p.product_id=s.product_id),'name',s.name,'priceCents',s.price_cents),d.player,s.price_cents,s.price_cents,600,
 'COMPLETED','SETTLED',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3)
FROM (SELECT 501 id,1 club_id,1101 sku,105 buyer,110 player
 UNION ALL SELECT 502,2,2101,102,210 UNION ALL SELECT 503,2,2102,107,210) d
JOIN product_sku s ON s.club_id=d.club_id AND s.sku_id=d.sku;
INSERT INTO order_player (club_id,order_id,player_profile_id,share_bps,state)
SELECT club_id,order_id,primary_player_profile_id,10000,'COMPLETED' FROM trd_order;
INSERT INTO player_review (club_id,order_id,player_profile_id,customer_user_id,stars,body,published_at)
SELECT club_id,order_id,primary_player_profile_id,customer_user_id,5,'讲解清楚',UTC_TIMESTAMP(3) FROM trd_order;

-- 本地资质样本仅含逻辑引用，绝无外部渠道凭据。模拟仍须单独开关。
UPDATE club_tenant SET wechat_pay_enabled=1;
INSERT INTO club_payment_sub_merchant(club_id,sub_mchid,settlement_account_name,profit_sharing_authorized,
  max_profit_sharing_bps,last_ps_check_at,applyment_status)
SELECT club_id,CONCAT('LOCAL-',club_id),company_name,1,1000,UTC_TIMESTAMP(3),'ACTIVE' FROM club_tenant;
INSERT INTO pay_config_version(club_id,channel,config_version,receiver_ref,app_ref,credential_ref,operator_id,
  reviewer_id,evidence_ref,state,is_verified)
SELECT club_id,channel,1,sub_mchid,'local-app','local-only',102,104,'local-test','ACTIVE',1 FROM club_payment_sub_merchant;
INSERT INTO plat_promoter_level(level_id,level_code,level_name,share_of_platform_fee_bps) VALUES(1,'START','推广员',2000);
INSERT INTO plat_promoter(promoter_id,user_id,entity_type,entity_name,tax_id_or_idcard_hash,level_id,
  promo_code_display,promo_code_norm,promoter_status)
VALUES(91,105,'NATURAL_PERSON','本地推广员',SHA2('local',256),1,'LOCAL91','LOCAL91','ACTIVE');
UPDATE club_tenant SET promoter_id=91,promoter_bind_is_lifetime=1 WHERE club_id=2;
INSERT INTO club_dispatch_push_policy(club_id,updated_by) SELECT club_id,owner_user_id FROM club_tenant;

UPDATE product SET is_hot=1 WHERE product_id IN (111,211,311);
INSERT INTO club_banner (club_id,banner_id,title,media_id,product_id) VALUES (2,22,'战术复盘',21,212);
UPDATE club_announcement SET highlight=summary,
 body=CONCAT(body,CHAR(10),CHAR(10),'如需调整时间，可在消息页联系本店客服。');
UPDATE club_player_profile SET title_badge=specialty_badge,
 honor_slogan=CONCAT('专注',game,' · ',specialty_badge),designation_bps=IF(player_profile_id=110,500,0);
UPDATE club_member_binding SET avatar_media_id=club_id*10+1;
UPDATE club_member_binding SET glory_points=2400,wealth_level=3,pretty_id=1 WHERE club_id=2 AND user_id=102;
UPDATE club_member_binding SET glory_points=850,wealth_level=2 WHERE club_id=1 AND user_id=105;
