CREATE TABLE IF NOT EXISTS trd_order (
    order_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    order_no VARCHAR(32) NOT NULL,
    batch_no VARCHAR(32) NOT NULL DEFAULT '',
    customer_user_id BIGINT UNSIGNED NOT NULL,
    order_mode VARCHAR(16) NOT NULL,
    is_urgent TINYINT(1) NOT NULL DEFAULT 0,
    product_id BIGINT UNSIGNED NOT NULL,
    sku_id BIGINT UNSIGNED NOT NULL,
    product_snapshot_json JSON NOT NULL,
    required_player_count TINYINT UNSIGNED NOT NULL DEFAULT 1,
    primary_player_profile_id BIGINT UNSIGNED NULL,
    total_amount_cents BIGINT UNSIGNED NOT NULL,
    vip_discount_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    coupon_discount_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    pay_amount_cents BIGINT UNSIGNED NOT NULL,
    pay_channel VARCHAR(24) NOT NULL DEFAULT 'WECHAT_ISV_PS',
    pay_scene VARCHAR(24) NOT NULL DEFAULT 'APP',
    sub_mchid VARCHAR(64) NOT NULL DEFAULT '',
    channel_trade_no VARCHAR(64) NOT NULL DEFAULT '',
    paid_attempt_no VARCHAR(64) NULL,
    paid_config_version BIGINT UNSIGNED NULL,
    commission_track VARCHAR(32) NOT NULL DEFAULT 'WECHAT_ISV_PS',
    platform_fee_rate_bps INT UNSIGNED NOT NULL,
    platform_fee_expected_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    attribution_cs_staff_id BIGINT UNSIGNED NULL,
    attribution_lock_id BIGINT UNSIGNED NULL,
    refunded_online_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    refund_pending_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    order_status VARCHAR(24) NOT NULL DEFAULT 'WAIT_PAY',
    settle_eligible_at DATETIME(3) NULL DEFAULT NULL,
    settled_status VARCHAR(16) NOT NULL DEFAULT 'UNSETTLED',
    paid_at DATETIME(3) NULL DEFAULT NULL,
    completed_at DATETIME(3) NULL DEFAULT NULL,
    version INT UNSIGNED NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (order_id),
    CHECK (refunded_online_cents + refund_pending_cents <= pay_amount_cents),
    UNIQUE KEY uk_order_no (order_no),
    KEY idx_club_customer_status (club_id, customer_user_id, order_status, created_at DESC),
    KEY idx_club_cs_paid (club_id, attribution_cs_staff_id, paid_at DESC),
    KEY idx_club_settle_scan (club_id, settled_status, settle_eligible_at),
    CHECK (platform_fee_rate_bps <= 10000),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    UNIQUE (club_id,order_id),
    UNIQUE (club_id,order_id,customer_user_id),
    UNIQUE (club_id,order_id,pay_amount_cents),
    CHECK (pay_channel='WECHAT_ISV_PS' AND commission_track='WECHAT_ISV_PS'),
    CHECK (total_amount_cents=pay_amount_cents+vip_discount_cents+coupon_discount_cents),
    CHECK (order_status IN ('WAIT_PAY','CANCELLED','WAIT_GRAB','SERVING','WAIT_CONFIRM','COMPLETED','REFUNDED')),
    FOREIGN KEY (customer_user_id) REFERENCES usr_account(user_id),
    FOREIGN KEY (club_id,primary_player_profile_id) REFERENCES club_player_profile(club_id,player_profile_id),
    FOREIGN KEY (club_id,product_id,sku_id) REFERENCES product_sku(club_id,product_id,sku_id),
    FOREIGN KEY (club_id,attribution_cs_staff_id) REFERENCES club_staff(club_id,staff_id),
    FOREIGN KEY (club_id,attribution_lock_id) REFERENCES cs_boss_lock_record(club_id,lock_id),
    KEY ix_paid (club_id,paid_at,order_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部交易订单主表（纯微信分账+纯原路退款+客服归因）';

CREATE TABLE IF NOT EXISTS trd_order_refund (
    refund_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    refund_no VARCHAR(32) NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    customer_user_id BIGINT UNSIGNED NOT NULL,
    refund_mode VARCHAR(16) NOT NULL DEFAULT 'ONLINE_ORIGINAL',
    refund_amount_cents BIGINT UNSIGNED NOT NULL,
    platform_fee_return_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    reason_category VARCHAR(32) NOT NULL,
    reason_detail VARCHAR(500) NOT NULL DEFAULT '',
    cs_reviewer_staff_id BIGINT UNSIGNED NULL,
    cs_reviewed_at DATETIME(3) NULL DEFAULT NULL,
    manager_approver_staff_id BIGINT UNSIGNED NULL,
    manager_approved_at DATETIME(3) NULL DEFAULT NULL,
    channel_refund_no VARCHAR(64) NOT NULL DEFAULT '',
    refund_status VARCHAR(24) NOT NULL DEFAULT 'WAIT_CS_REVIEW',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (refund_id),
    CHECK (refund_mode = 'ONLINE_ORIGINAL'),
    CHECK (refund_amount_cents > 0),
    CHECK (manager_approver_staff_id IS NULL OR (cs_reviewer_staff_id IS NOT NULL AND manager_approver_staff_id <> cs_reviewer_staff_id)),
    UNIQUE KEY uk_refund_no (refund_no),
    KEY idx_club_order (club_id, order_id),
    KEY idx_club_status (club_id, refund_status, created_at DESC),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    UNIQUE (club_id,order_id,refund_id),
    CHECK (refund_status IN ('WAIT_CS_REVIEW','WAIT_MANAGER_APPROVE','PROCESSING_ONLINE','SUCCEEDED','REJECTED','FAILED')),
    CHECK (refund_status NOT IN ('PROCESSING_ONLINE','SUCCEEDED','FAILED') OR manager_approver_staff_id IS NOT NULL),
    FOREIGN KEY (club_id,order_id,customer_user_id) REFERENCES trd_order(club_id,order_id,customer_user_id),
    FOREIGN KEY (club_id,cs_reviewer_staff_id) REFERENCES club_staff(club_id,staff_id),
    FOREIGN KEY (club_id,manager_approver_staff_id) REFERENCES club_staff(club_id,staff_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单两阶段渠道原路退款表（禁止线下退款、强约束异人初终审）';

CREATE TABLE IF NOT EXISTS trd_wechat_profit_sharing (
    ps_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    order_no VARCHAR(32) NOT NULL,
    sub_mchid VARCHAR(64) NOT NULL,
    wx_transaction_id VARCHAR(64) NOT NULL,
    out_order_no VARCHAR(64) NOT NULL,
    wx_order_id VARCHAR(64) NOT NULL DEFAULT '',
    order_pay_amount_cents BIGINT UNSIGNED NOT NULL,
    split_base_pay_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    snapshot_fee_rate_bps INT UNSIGNED NOT NULL,
    planned_split_cents BIGINT UNSIGNED NOT NULL,
    rebate_offset_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    actual_split_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    returned_split_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    returned_rebate_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    trigger_reason VARCHAR(32) NOT NULL DEFAULT 'NORMAL_SETTLE',
    unfreeze_unsplit TINYINT(1) NOT NULL DEFAULT 1,
    ps_status VARCHAR(24) NOT NULL DEFAULT 'WAIT_SPLIT',
    freeze_expire_at DATETIME(3) NOT NULL,
    split_completed_at DATETIME(3) NULL DEFAULT NULL,
    last_error_msg VARCHAR(255) NOT NULL DEFAULT '',
    version INT UNSIGNED NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (ps_id),
    UNIQUE KEY uk_club_order (club_id, order_id),
    UNIQUE KEY uk_out_order_no (out_order_no),
    KEY idx_status_expire (ps_status, freeze_expire_at),
    CONSTRAINT chk_ps_base_le_pay CHECK (split_base_pay_cents <= order_pay_amount_cents),
    CONSTRAINT chk_ps_return_le_actual CHECK (returned_split_cents <= actual_split_cents),
    CONSTRAINT chk_ps_return_le_rebate CHECK (returned_rebate_cents <= rebate_offset_cents),
    CHECK (snapshot_fee_rate_bps <= 10000),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY (club_id,order_id,order_pay_amount_cents) REFERENCES trd_order(club_id,order_id,pay_amount_cents),
    CHECK (actual_split_cents+rebate_offset_cents <= split_base_pay_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='微信服务商自动分账、抵扣免佣与分账回退台账表';

CREATE TABLE IF NOT EXISTS club_fee_rebate_account (
    club_id BIGINT UNSIGNED NOT NULL,
    available_rebate_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    reserved_rebate_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    total_rebate_credited_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    total_rebate_used_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    total_invoiced_cents BIGINT UNSIGNED NOT NULL DEFAULT 0,
    version BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id),
    CONSTRAINT chk_rebate_non_neg CHECK (available_rebate_cents >= 0 AND reserved_rebate_cents >= 0),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部技术服务费商业折扣抵扣金账户表（零现金预充）';

CREATE TABLE IF NOT EXISTS club_fee_rebate_ledger (
    club_id BIGINT UNSIGNED NOT NULL,
    seq BIGINT UNSIGNED NOT NULL,
    ledger_id BIGINT UNSIGNED NOT NULL,
    biz_type VARCHAR(32) NOT NULL,
    ref_order_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ref_refund_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    idempotency_key VARCHAR(64) NOT NULL,
    avail_delta_cents BIGINT NOT NULL DEFAULT 0,
    avail_before_cents BIGINT UNSIGNED NOT NULL,
    avail_after_cents BIGINT UNSIGNED NOT NULL,
    reserved_delta_cents BIGINT NOT NULL DEFAULT 0,
    reserved_before_cents BIGINT UNSIGNED NOT NULL,
    reserved_after_cents BIGINT UNSIGNED NOT NULL,
    remark VARCHAR(255) NOT NULL DEFAULT '',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id, seq),
    UNIQUE KEY uk_ledger_id (ledger_id),
    UNIQUE KEY uk_club_idempotency (club_id, idempotency_key),
    KEY idx_club_created (club_id, created_at),
    CONSTRAINT chk_rebate_avail_math CHECK (CAST(avail_after_cents AS SIGNED) = CAST(avail_before_cents AS SIGNED) + avail_delta_cents),
    CONSTRAINT chk_rebate_reserved_math CHECK (CAST(reserved_after_cents AS SIGNED) = CAST(reserved_before_cents AS SIGNED) + reserved_delta_cents),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部商业折扣抵扣金不可变双栏账本流水';

CREATE TABLE IF NOT EXISTS fin_player_withdraw (
    withdraw_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    withdraw_no VARCHAR(32) NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    player_user_id BIGINT UNSIGNED NOT NULL,
    apply_amount_cents BIGINT UNSIGNED NOT NULL,
    payee_channel VARCHAR(24) NOT NULL,
    payee_real_name_cipher VARCHAR(256) NOT NULL,
    payee_account_cipher VARCHAR(256) NOT NULL,
    payout_method VARCHAR(24) NOT NULL DEFAULT '',
    channel_transfer_no VARCHAR(64) NOT NULL DEFAULT '',
    manual_voucher_private_key VARCHAR(512) NOT NULL DEFAULT '',
    audit_manager_staff_id BIGINT UNSIGNED NULL,
    audit_remark VARCHAR(255) NOT NULL DEFAULT '',
    withdraw_status VARCHAR(24) NOT NULL DEFAULT 'PENDING_AUDIT',
    completed_at DATETIME(3) NULL DEFAULT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (withdraw_id),
    UNIQUE KEY uk_withdraw_no (withdraw_no),
    KEY idx_club_player_status (club_id, player_profile_id, withdraw_status),
    KEY idx_club_status_created (club_id, withdraw_status, created_at DESC),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY (club_id,player_profile_id,player_user_id) REFERENCES club_player_profile(club_id,player_profile_id,user_id),
    FOREIGN KEY (club_id,audit_manager_staff_id) REFERENCES club_staff(club_id,staff_id),
    CHECK (apply_amount_cents>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='达人店内提现与线上/线下双模结算表';

CREATE TABLE IF NOT EXISTS cs_performance_ledger (
    perf_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    cs_staff_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    refund_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    lock_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    event_type VARCHAR(32) NOT NULL,
    amount_delta_cents BIGINT NOT NULL,
    idempotency_key VARCHAR(64) NOT NULL,
    operator_staff_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    audit_remark VARCHAR(255) NOT NULL DEFAULT '',
    occurred_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (perf_id),
    UNIQUE KEY uk_club_idempotency (club_id, idempotency_key),
    KEY idx_club_cs_time (club_id, cs_staff_id, occurred_at DESC),
    KEY idx_club_order (club_id, order_id),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY (club_id,order_id) REFERENCES trd_order(club_id,order_id),
    FOREIGN KEY (club_id,cs_staff_id) REFERENCES club_staff(club_id,staff_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客服实时业绩与退款扣减/店长改判不可变台账表';

CREATE TABLE IF NOT EXISTS fin_promoter_commission_ledger (
    comm_id BIGINT UNSIGNED NOT NULL,
    promoter_id BIGINT UNSIGNED NOT NULL,
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    refund_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    event_type VARCHAR(32) NOT NULL,
    platform_net_fee_base_cents BIGINT UNSIGNED NOT NULL,
    snapshot_share_bps INT UNSIGNED NOT NULL,
    commission_delta_cents BIGINT NOT NULL,
    settle_month CHAR(7) NOT NULL,
    settlement_target VARCHAR(24) NOT NULL DEFAULT 'UNCONVERTED_PAYABLE',
    payout_status VARCHAR(24) NOT NULL DEFAULT 'PENDING_MONTH_SETTLE',
    invoice_or_voucher_private_key VARCHAR(512) NOT NULL DEFAULT '',
    idempotency_key VARCHAR(64) NOT NULL,
    paid_at DATETIME(3) NULL DEFAULT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (comm_id),
    UNIQUE KEY uk_idempotency (idempotency_key),
    KEY idx_promoter_month_status (promoter_id, settle_month, payout_status),
    KEY idx_club_order (club_id, order_id),
    CONSTRAINT chk_promoter_no_inversion CHECK (commission_delta_cents <= CAST(platform_net_fee_base_cents AS SIGNED)),
    CHECK (snapshot_share_bps <= 10000),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    FOREIGN KEY (club_id,order_id) REFERENCES trd_order(club_id,order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='招商推广员分润计提、防倒挂约束与月结打款核销表';

CREATE TABLE IF NOT EXISTS pay_config_version (
    club_id BIGINT UNSIGNED NOT NULL,
    channel VARCHAR(24) NOT NULL,
    config_version BIGINT UNSIGNED NOT NULL,
    receiver_ref VARCHAR(96) NOT NULL,
    app_ref VARCHAR(96) NOT NULL,
    credential_ref VARCHAR(160) NOT NULL,
    operator_id BIGINT UNSIGNED NOT NULL,
    reviewer_id BIGINT UNSIGNED NULL,
    evidence_ref VARCHAR(160) NOT NULL,
    state ENUM('DRAFT','ACTIVE','RETIRED','REJECTED') NOT NULL DEFAULT 'DRAFT',
    is_verified TINYINT(1) NOT NULL DEFAULT 0,
    active_slot TINYINT GENERATED ALWAYS AS (IF(state='ACTIVE',1,NULL)) STORED,
    CHECK (config_version > 0),
    PRIMARY KEY(club_id,channel,config_version),
    UNIQUE KEY uk_active_cfg (club_id,channel,active_slot),
    UNIQUE KEY uk_cfg_verified (club_id,channel,config_version,receiver_ref,is_verified),
    CHECK(reviewer_id IS NULL OR reviewer_id<>operator_id),
    CHECK(state NOT IN ('ACTIVE','RETIRED') OR reviewer_id IS NOT NULL),
    CHECK((state IN ('ACTIVE','RETIRED') AND is_verified = 1) OR (state IN ('DRAFT','REJECTED') AND is_verified = 0)),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    CHECK (channel='WECHAT_ISV_PS')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台受控支付配置不可变版本表';

CREATE TABLE IF NOT EXISTS fin_action (
    action_id BIGINT UNSIGNED PRIMARY KEY,
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    kind VARCHAR(28) NOT NULL,
    biz_no VARCHAR(64) NOT NULL,
    parent_no VARCHAR(64) NULL,
    channel VARCHAR(24) NOT NULL,
    config_version BIGINT UNSIGNED NULL DEFAULT NULL,
    receiver_ref VARCHAR(96) NULL DEFAULT NULL,
    cfg_verified TINYINT(1) NULL DEFAULT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'CNY',
    amount_cents BIGINT UNSIGNED NOT NULL,
    request_digest BINARY(32) NOT NULL,
    channel_no VARCHAR(96) NULL,
    state ENUM('READY','SENT','UNKNOWN','SUCCESS','FAILED','DISPUTED','CLOSED') NOT NULL,
    next_check_at DATETIME(3) NULL,
    evidence_ref VARCHAR(160) NULL,
    UNIQUE(club_id,action_id),
    UNIQUE(club_id,kind,biz_no),
    UNIQUE(channel,receiver_ref,kind,channel_no),
    KEY ix_follow(state,next_check_at),
    KEY ix_order(club_id,order_id,kind),
    CHECK (
    (channel = 'INTERNAL' AND config_version IS NULL AND receiver_ref IS NULL AND cfg_verified IS NULL)
    OR (channel <> 'INTERNAL' AND config_version IS NOT NULL AND receiver_ref IS NOT NULL AND cfg_verified IS NOT NULL AND cfg_verified = 1)
    ),
    CONSTRAINT fk_fin_action_pay_cfg FOREIGN KEY (club_id, channel, config_version, receiver_ref, cfg_verified)
    REFERENCES pay_config_version (club_id, channel, config_version, receiver_ref, is_verified),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id),
    CHECK (currency='CNY' AND channel IN ('WECHAT_ISV_PS','INTERNAL')),
    UNIQUE (club_id,order_id,action_id),
    UNIQUE (club_id,order_id,action_id,channel,amount_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='统一资金指令与外部动作台账（数据库级强制绑定已核验支付配置版本）';

CREATE TABLE IF NOT EXISTS fin_posting (
    club_id BIGINT UNSIGNED NOT NULL, account_ref VARCHAR(96) NOT NULL, seq BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL, leg VARCHAR(32) NOT NULL, delta_cents BIGINT NOT NULL,
    before_cents BIGINT NOT NULL, after_cents BIGINT NOT NULL, posted_at DATETIME(3) NOT NULL,
    PRIMARY KEY(club_id,account_ref,seq), UNIQUE(club_id,action_id,account_ref,leg),
    FOREIGN KEY (club_id,action_id) REFERENCES fin_action(club_id,action_id),
    CHECK(after_cents=before_cents+delta_cents),
    FOREIGN KEY (club_id) REFERENCES club_tenant(club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='资金分户不可变记账分录表';

-- 同一订单只能有一个在途或成功的支付尝试。fin_action 强制外部指令绑定异人核验的配置版本。
CREATE TABLE IF NOT EXISTS payment_attempt (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    attempt_no VARCHAR(64) NOT NULL,
    channel VARCHAR(24) NOT NULL DEFAULT 'WECHAT_ISV_PS',
    amount_cents BIGINT UNSIGNED NOT NULL,
    state ENUM('PENDING_CONFIRM','PAID_CONFIRMED','CLOSED_UNPAID','FAILED_PRE_SEND') NOT NULL,
    occupied TINYINT GENERATED ALWAYS AS (IF(state IN ('PENDING_CONFIRM','PAID_CONFIRMED'),1,NULL)) STORED,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,attempt_no),
    UNIQUE (club_id,action_id),
    UNIQUE (club_id,order_id,occupied),
    CHECK (channel='WECHAT_ISV_PS' AND amount_cents > 0),
    FOREIGN KEY (club_id,order_id,amount_cents) REFERENCES trd_order(club_id,order_id,pay_amount_cents),
    FOREIGN KEY (club_id,order_id,action_id,channel,amount_cents)
        REFERENCES fin_action(club_id,order_id,action_id,channel,amount_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS refund_leg (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    refund_id BIGINT UNSIGNED NOT NULL,
    leg ENUM('CUSTOMER_REFUND','COMMISSION_RETURN','REBATE_RETURN') NOT NULL,
    action_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (club_id,refund_id,leg),
    UNIQUE (club_id,action_id),
    FOREIGN KEY (club_id,order_id,refund_id) REFERENCES trd_order_refund(club_id,order_id,refund_id),
    FOREIGN KEY (club_id,order_id,action_id) REFERENCES fin_action(club_id,order_id,action_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS order_player (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    share_bps INT UNSIGNED NOT NULL,
    state ENUM('INVITED','SERVING','REPLACED','COMPLETED') NOT NULL,
    PRIMARY KEY (club_id,order_id,player_profile_id),
    CHECK (share_bps <= 10000),
    FOREIGN KEY (club_id,order_id) REFERENCES trd_order(club_id,order_id),
    FOREIGN KEY (club_id,player_profile_id) REFERENCES club_player_profile(club_id,player_profile_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS order_progress (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    event_id BIGINT UNSIGNED NOT NULL,
    actor_id BIGINT UNSIGNED NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    detail VARCHAR(1000) NOT NULL,
    media_id BIGINT UNSIGNED NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id,order_id,event_id),
    FOREIGN KEY (club_id,order_id) REFERENCES trd_order(club_id,order_id),
    FOREIGN KEY (club_id,media_id) REFERENCES media_file(club_id,media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS order_complaint (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    customer_user_id BIGINT UNSIGNED NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    evidence_media_id BIGINT UNSIGNED NULL,
    state ENUM('OPEN','APPEALED','CLOSED') NOT NULL DEFAULT 'OPEN',
    PRIMARY KEY (club_id,order_id),
    FOREIGN KEY (club_id,order_id,customer_user_id) REFERENCES trd_order(club_id,order_id,customer_user_id),
    FOREIGN KEY (club_id,evidence_media_id) REFERENCES media_file(club_id,media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS player_review (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    customer_user_id BIGINT UNSIGNED NOT NULL,
    stars TINYINT UNSIGNED NOT NULL,
    body VARCHAR(500) NOT NULL,
    published_at DATETIME(3) NULL,
    PRIMARY KEY (club_id,order_id,player_profile_id),
    CHECK (stars BETWEEN 1 AND 5),
    FOREIGN KEY (club_id,order_id,customer_user_id) REFERENCES trd_order(club_id,order_id,customer_user_id),
    FOREIGN KEY (club_id,order_id,player_profile_id) REFERENCES order_player(club_id,order_id,player_profile_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS player_deposit (
    club_id BIGINT UNSIGNED NOT NULL,
    player_profile_id BIGINT UNSIGNED NOT NULL,
    deposit_no VARCHAR(64) NOT NULL,
    amount_cents BIGINT UNSIGNED NOT NULL,
    state ENUM('UNPAID','PAID','WAIT_AUDIT','REFUNDING','REFUNDED','CLOSED') NOT NULL,
    payment_action_id BIGINT UNSIGNED NULL,
    refund_action_id BIGINT UNSIGNED NULL,
    PRIMARY KEY (club_id,deposit_no),
    CHECK (amount_cents > 0),
    FOREIGN KEY (club_id,player_profile_id) REFERENCES club_player_profile(club_id,player_profile_id),
    FOREIGN KEY (club_id,payment_action_id) REFERENCES fin_action(club_id,action_id),
    FOREIGN KEY (club_id,refund_action_id) REFERENCES fin_action(club_id,action_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER IF NOT EXISTS club_fee_rate_audit_no_update
BEFORE UPDATE ON club_fee_rate_audit FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';

CREATE TRIGGER IF NOT EXISTS club_fee_rate_audit_no_delete
BEFORE DELETE ON club_fee_rate_audit FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';

CREATE TRIGGER IF NOT EXISTS club_fee_rebate_ledger_no_update
BEFORE UPDATE ON club_fee_rebate_ledger FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';

CREATE TRIGGER IF NOT EXISTS club_fee_rebate_ledger_no_delete
BEFORE DELETE ON club_fee_rebate_ledger FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';

CREATE TRIGGER IF NOT EXISTS fin_posting_no_update
BEFORE UPDATE ON fin_posting FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';

CREATE TRIGGER IF NOT EXISTS fin_posting_no_delete
BEFORE DELETE ON fin_posting FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';

CREATE TRIGGER IF NOT EXISTS cs_performance_ledger_no_update
BEFORE UPDATE ON cs_performance_ledger FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';

CREATE TRIGGER IF NOT EXISTS cs_performance_ledger_no_delete
BEFORE DELETE ON cs_performance_ledger FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';

CREATE TRIGGER IF NOT EXISTS fin_promoter_commission_ledger_no_update
BEFORE UPDATE ON fin_promoter_commission_ledger FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';

CREATE TRIGGER IF NOT EXISTS fin_promoter_commission_ledger_no_delete
BEFORE DELETE ON fin_promoter_commission_ledger FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only ledger';
