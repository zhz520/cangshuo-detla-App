# ① 核心数据库表结构设计（V3.2 · 29 张核心表 · 纯微信服务商分账 + 商业折扣抵扣金 + 纯原路退款 + 客服业绩 + 多角色 RBAC + 招商推广员分级 DDL）

> **给老板的 3 分钟白话导读（不用懂 SQL 代码也能看懂）**：
> - **这份文档是干什么的？** 这是直接交给后端程序员在 MySQL 数据库里运行建表的“账本与数据图纸”，一共 **29 张表**（全部按 `1–29` 顺序编号，可直接在空数据库里一键跑通，同时支撑 **安卓/苹果/鸿蒙三端原生 App、同域名分链接三合一全功能 H5 与电脑后台**）。
> - **老板怎么看？** 您不需要看中间英文的 `CREATE TABLE` 代码块，只需看下面这张 **「29 张表白话分组清单」**，以及第四、五节里的 **「大白话解读与人民币算账举例」** 即可。
> - **为什么代码里金额全写 `cents`（分）、比例全写 `bps`（万分比）？** 因为电脑算小数点容易出现除不尽差 1 分钱的问题，所以系统底层全部用整数存：**`10000 分 = 100 元`**，**`600 bps = 6.00%`**，**`3000 bps = 30.00%`**。
>
> #### 29 张核心数据表「大白话分组总览」
> | 分组 | 表序号 | 大白话管什么事 |
> | --- | --- | --- |
> | **1. 店铺资质与邀请码** | 第 `1 ~ 5` 张 | 管平台默认手续费率、俱乐部营业执照与电子合同编号、微信特约商户号与分账授权监控、以及支持汉字/数字/字母（不区分大小写）的进店邀请码。 |
> | **2. 微信分账与抵扣金账本** | 第 `6 ~ 8` 张 | 管每笔订单微信分了多少钱、抵扣金免了多少钱、退款退回多少佣金，以及商家「商业折扣抵扣金」余额与流水（**零现金充值、不能提现、关店清零**）。 |
> | **3. 账号、老板短 ID 与打手防撞单** | 第 `9 ~ 13` 张 | 管全平台手机号/18+实名账号、**老板 7~8 位数字短 ID**、玩家绑了哪几家俱乐部、打手跨店接单忙碌锁（防同时接两家店的活）、打手上下班状态与店内钱包。 |
> | **4. 订单、纯原路退款、提现与客服锁客** | 第 `14 ~ 18` 张 | 管玩家买单、**两阶段纯微信原路退款**（数据库硬锁死：禁止线下退款、初审和终审绝不能是同一个人、退款总额绝不能超实付）、打手提现、**客服录老板 ID 锁定 5 小时业绩**与退款扣业绩流水。 |
> | **5. 员工多角色、语音播报与推送设置** | 第 `19 ~ 23` 张 | 管店内员工上下班、店长给员工叠加分配多个角色、店长设置「全员秒推 / 阶梯优先推送 + 高价加急强提醒」、以及老板/打手/客服/店长/员工个人的推送开关与夜间免打扰。 |
> | **6. 招商推广员与战略合伙人分润** | 第 `24 ~ 26` 张 | 管推广员等级（含**战略合作伙伴终身抽佣**）、防自己推自己店铺套利、按平台实际到手净微信现金计提分润、跨月退款冲减与违规双人批准扣回。 |
> | **7. 底层资金安全保险柜（控制表）** | 第 `27 ~ 29` 张 | **最核心的防错锁**：第 27 张管平台双人复核过的微信收款配置版本；第 28 张用数据库外键强行锁死“每一笔对外收付指令都必须对准这家店已复核通过的收款账号，填错或漏审直接被数据库拒掉”；第 29 张管不可篡改的资金流水明细。 |

---

## 一、云原生数据库全局设计规范（面向 10 万 ~ 100 万 DAU）

1. **存储引擎与字符集**：MySQL 8.0 / 腾讯云 TDSQL-C（InnoDB，`utf8mb4_0900_ai_ci`），默认开启 `ROW` 格式 Binlog。
2. **原生多租户分片键（Shard Key）规范**：
   - 除平台级全局基础表（`usr_account`、`plat_system_config`、`club_tenant`）外，**所有俱乐部域业务表、资金账本表、业绩表、员工 RBAC 与推送表均强制携带 `club_id BIGINT UNSIGNED NOT NULL`**。
   - **除平台跨店调度、全局唯一号和跨店忙闲索引外，店内高频业务索引应以 `club_id` 作为最左前缀列**，用于访问效率；索引不是租户授权或物理隔离。拆库前实测跨分片事务。
3. **金融级金额与费率精度规范（零浮点数）**：
   - **所有金额字段一律使用 `BIGINT`（单位：人民币「分」`cents`）**；
   - **所有比例/手续费率一律使用基点 `INT UNSIGNED`（单位：`bps`，万分之一，`600 bps = 6.00%`）**；
   - **舍入统一口径**：`fee_cents = ROUND(pay_amount_cents * fee_rate_bps / 10000)`；订单快照锁定下单时刻费率与收佣轨道，后台调费率绝不追溯影响历史在途订单。
4. **并发安全与幂等红线**：
   - 资金账本、微信分账状态流转、客服 5 小时互斥锁客单均必须在本地数据库事务内采用行锁（`SELECT ... FOR UPDATE`）+ 唯一幂等键（`idempotency_key`）双重保护。

---

## 二、一期微信服务商分账 + 商业折扣抵扣金状态机（纯原路退款，零商家现金预充）

```mermaid
stateDiagram-v2
    state "一期唯一收佣轨道：微信服务商分账 + 抵扣金自动免佣" as WX {
        [*] --> WX_WAIT_SPLIT : "微信支付成功 (profit_sharing=true，资金暂冻于sub_mchid，不预充现金)"
        WX_WAIT_SPLIT --> WX_SPLIT_DONE : "1. 正常完结过观察期 (优先消耗商业折扣抵扣金减免分账；余款微信分账+查证解冻)"
        WX_WAIT_SPLIT --> WX_REFUND_BEFORE_SPLIT : "2. 分账前原路全额退款 (0佣金，原抵扣未消耗不扣)"
        WX_SPLIT_DONE --> WX_SPLIT_RETURNED : "3. 分账后原路退款 (客户退款单与平台退佣单独立追踪；抵扣部分原栏退回抵扣金，永不变现)"
    }
```

---

## 三、核心表结构 DDL（MySQL 8.0 · 26 张基础表；另见第五节 3 张资金控制表，共 29 张）

### 3.1 平台配置、俱乐部主体、分账收佣与柔性邀请码域（5 张）

```sql
-- 1. 平台全局配置表（全局默认费率、官方直营体验空间ID、风控参数等）
CREATE TABLE plat_system_config (
    config_key          VARCHAR(64)     NOT NULL COMMENT '配置键，如 platform.default_fee_rate_bps, official.experience_club_id, h5.primary_share_domain, h5.fallback_domains_json, h5.pay_auth_domain',
    config_value        TEXT            NOT NULL COMMENT '配置值',
    value_type          VARCHAR(16)     NOT NULL DEFAULT 'STRING' COMMENT 'STRING / INT / JSON / BOOL',
    remark              VARCHAR(255)    NOT NULL DEFAULT '' COMMENT '配置说明',
    updated_by          BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '修改管理员ID',
    updated_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台总控全局参数配置表';

-- 2. 俱乐部租户主表（含官方直营空间标记、分账收佣模式、客服锁客配置与二期储值门禁）
CREATE TABLE club_tenant (
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '俱乐部全局唯一ID（全库核心分片键）',
    club_code                   VARCHAR(24)     NOT NULL COMMENT '俱乐部对外展示编号',
    club_name                   VARCHAR(64)     NOT NULL COMMENT '俱乐部品牌名称',
    club_logo_url               VARCHAR(512)    NOT NULL DEFAULT '' COMMENT '俱乐部Logo',
    notice_text                 VARCHAR(500)    NOT NULL DEFAULT '' COMMENT '门头滚动喇叭公告',
    rating_score                DECIMAL(3,2)    NOT NULL DEFAULT 5.00 COMMENT '俱乐部综合评分',

    -- 法定主体与电子签章合规字段
    license_type                VARCHAR(16)     NOT NULL COMMENT 'ENTERPRISE(企业法人) / INDIVIDUAL(个体工商户)',
    company_name                VARCHAR(128)    NOT NULL COMMENT '营业执照主体全称（亮照公示）',
    unified_credit_code         VARCHAR(32)     NOT NULL COMMENT '统一社会信用代码',
    license_image_private_key   VARCHAR(512)    NOT NULL COMMENT '私有加密存储的营业执照原件Key',
    legal_person_name           VARCHAR(64)     NOT NULL COMMENT '法定代表人/经营者姓名',
    owner_user_id               BIGINT UNSIGNED NOT NULL COMMENT '超级店长账号ID',
    is_legal_person_operated    TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '1=法人本人运营，0=非法人受托运营（强制校验授权委托书）',
    esign_service_contract_id   VARCHAR(64)     NOT NULL DEFAULT '' COMMENT '腾讯电子签《入驻及技术服务协议》存证ID',
    esign_poa_contract_id       VARCHAR(64)     NOT NULL DEFAULT '' COMMENT '腾讯电子签《非法人入驻收款授权委托书》存证ID',
    esign_prepaid_commit_id     VARCHAR(64)     NOT NULL DEFAULT '' COMMENT '企业店《预付储值合规承诺函》存证ID（二期启用储值时）',

    -- 平台后台分账收佣模式与动态手续费率配置（一期纯微信服务商分账，二期仅接持牌分账机构或支付宝直付通）
    commission_mode             VARCHAR(32)     NOT NULL DEFAULT 'WECHAT_PROFIT_SHARING_ONLY'
                                COMMENT 'WECHAT_PROFIT_SHARING_ONLY(一期唯一：纯微信服务商分账，零现金预充) / LICENSED_AGGREGATOR_PS(二期预留：持牌聚合分账机构) / ALIPAY_DIRECT_PAY_PS(二期预留：支付宝官方直付通分账)',
    wechat_pay_enabled          TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '平台准入：仅当微信特约商户分账授权与有效配置版本齐全时可置1接新单',
    custom_fee_rate_bps         INT UNSIGNED    NULL DEFAULT NULL COMMENT '单店自定义技术服务费率(bps)；NULL表示跟随全局默认，600=6.00%',

    -- 客服 5 小时锁客业绩规则（俱乐部后台可配）
    cs_lock_duration_minutes    INT UNSIGNED    NOT NULL DEFAULT 300 COMMENT '客服录老板ID有效锁客时长（分钟，默认300分钟=5小时）',
    cs_lock_cooldown_minutes    INT UNSIGNED    NOT NULL DEFAULT 1440 COMMENT '同客服对同老板到期未成单冷却期（分钟，默认24小时防无限续锁）',
    cs_max_active_locks         INT UNSIGNED    NOT NULL DEFAULT 20 COMMENT '单客服同时处于生效中的最大锁客人数上限',

    -- 二期可选：企业店储值总池风控（一期默认0关闭）
    prepaid_wallet_enabled      TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否开启玩家店内预存服务金（仅ENTERPRISE可置1）',
    prepaid_pool_limit_cents    BIGINT UNSIGNED NOT NULL DEFAULT 5000000 COMMENT '未核销储值总池安全水位上限（分）',
    prepaid_pool_current_cents  BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '当前未核销储值总额（分）',

    -- 一级招商推广员归因与抽佣期限（NULL表示该推广员对此俱乐部享终身抽佣）
    promoter_id                 BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '一级招商归属推广员ID（0表示平台自招无推广员）',
    promoter_invite_code        VARCHAR(32)     NOT NULL DEFAULT '' COMMENT '入驻时填写/扫码带入的招商推广码快照',
    promoter_bind_is_lifetime   TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '1=战略合作伙伴等终身抽佣永不过期，0=按promoter_bind_expire_at截止',
    promoter_bind_expire_at     DATETIME(3)     NULL DEFAULT NULL COMMENT '抽佣截止时间（promoter_bind_is_lifetime=1时为NULL表示终身有效）',
    show_promoter_join_in_mine  TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '若本店已认证为推广员，店长自主开关：1=在本店客户端「我的」页展示“申请入驻/开同款俱乐部”引荐入口，0=隐藏',

    is_official_demo            TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '1=平台官方直营体验空间（未绑私域店用户的公开合规默认首页）',
    club_status                 VARCHAR(24)     NOT NULL DEFAULT 'PENDING_AUDIT' COMMENT 'PENDING_AUDIT / ACTIVE / FROZEN / CLOSED',
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id),
    UNIQUE KEY uk_club_code (club_code),
    KEY idx_status (club_status),
    KEY idx_credit_code (unified_credit_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='入驻俱乐部主体、分账收佣模式与经营参数主表';

-- 3. 俱乐部手续费率与收佣模式变更审计表
CREATE TABLE club_fee_rate_audit (
    audit_id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    club_id             BIGINT UNSIGNED NOT NULL COMMENT '0表示修改全局默认费率，>0表示指定俱乐部',
    old_fee_rate_bps    INT UNSIGNED    NULL COMMENT '变更前费率(bps)',
    new_fee_rate_bps    INT UNSIGNED    NULL COMMENT '变更后费率(bps，NULL代表恢复跟随全局默认)',
    old_commission_mode VARCHAR(32)     NOT NULL DEFAULT '' COMMENT '变更前收佣模式',
    new_commission_mode VARCHAR(32)     NOT NULL DEFAULT '' COMMENT '变更后收佣模式',
    change_reason       VARCHAR(255)    NOT NULL DEFAULT '' COMMENT '变更原因/商务批注',
    operator_admin_id   BIGINT UNSIGNED NOT NULL COMMENT '平台操作管理员ID',
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (audit_id),
    KEY idx_club_created (club_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台手续费率与收佣模式变更审计记录';

-- 4. 俱乐部受监管收款商户与微信分账授权台账表（一期仅微信服务商特约商户；平台统一配置，商家无编辑权）
CREATE TABLE club_payment_sub_merchant (
    id                          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID',
    channel                     VARCHAR(24)     NOT NULL DEFAULT 'WECHAT_ISV_PS' COMMENT 'WECHAT_ISV_PS(一期唯一：微信服务商特约商户分账；二期可扩展受监管持牌聚合/支付宝直付通)',
    sub_mchid                   VARCHAR(64)     NOT NULL COMMENT '当前活跃微信特约商户号 sub_mchid（历史配置与旧单以 pay_config_version 为准）',
    sub_appid                   VARCHAR(64)     NOT NULL DEFAULT '' COMMENT '关联子商户AppID',
    settlement_account_name     VARCHAR(128)    NOT NULL COMMENT '结算账户开户名称（须与营业执照一致）',
    settlement_bank_masked      VARCHAR(64)     NOT NULL DEFAULT '' COMMENT '脱敏结算银行卡号',

    -- 微信服务商分账专属风控巡检字段（防商家后台私自调低/关闭分账比例）
    profit_sharing_authorized   TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否已向平台服务商完成分账授权',
    max_profit_sharing_bps      INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '微信接口实时查回的特约商户允许最大分账比例(bps，如2000=20%)',
    ps_circuit_broken           TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '微信分账授权异常熔断标记：1=因比例低于签约费率/关闭授权已熔断微信接新单',
    last_ps_check_at            DATETIME(3)     NULL DEFAULT NULL COMMENT '最近一次巡检微信分账最大比例时间',

    auto_payout_enabled         TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否已开通特约商户线上转账给达人（模式A）',
    applyment_status            VARCHAR(24)     NOT NULL DEFAULT 'AUDITING' COMMENT 'AUDITING / ACTIVE / REJECTED / DISABLED',
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_club_channel (club_id, channel),
    KEY idx_sub_mchid (sub_mchid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部受监管收款特约商户与微信分账授权台账表';

-- 5. 俱乐部私域柔性邀请码矩阵表（支持汉字/文字、数字、字母或任意组合，字母默认不区分大小写）
CREATE TABLE club_invite_code (
    code_id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    club_id             BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID',
    invite_code_display VARCHAR(32)     NOT NULL COMMENT '原始展示邀请码（支持汉字/数字/字母组合，2~16字符，如：苍烁电竞 / CS888 / 三角洲01）',
    invite_code_norm    VARCHAR(32)     NOT NULL COMMENT '归一化检索码（去首尾空格+全角转半角+ASCII字母统一转大写，确保字母不区分大小写且全平台唯一）',
    target_role         VARCHAR(16)     NOT NULL DEFAULT 'CUSTOMER' COMMENT 'CUSTOMER(玩家进店码) / PLAYER(达人招募入驻码)',
    channel_label       VARCHAR(64)     NOT NULL DEFAULT '默认渠道' COMMENT '渠道备注（如：抖音官号、客服A专属码）',
    joined_count        INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '累计绑定人数',
    max_uses            INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '0表示不限次数，>0限制最大可用人数',
    expires_at          DATETIME(3)     NULL DEFAULT NULL COMMENT 'NULL表示长期有效',
    status              TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '1=启用，0=停用',
    created_by          BIGINT UNSIGNED NOT NULL,
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (code_id),
    UNIQUE KEY uk_invite_code_norm (invite_code_norm),
    KEY idx_club_role_status (club_id, target_role, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部私域柔性邀请码与二维码归因表（字母不区分大小写）';
```

---

### 3.2 微信服务商分账与商业折扣抵扣金账本域（3 张 · 零商家现金预充）

```sql
-- 6. 微信服务商分账执行与回退控制表（一期唯一收佣核心表）
CREATE TABLE trd_wechat_profit_sharing (
    ps_id                       BIGINT UNSIGNED NOT NULL COMMENT '分账单雪花ID',
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID（分片键）',
    order_id                    BIGINT UNSIGNED NOT NULL COMMENT '关联业务订单ID',
    order_no                    VARCHAR(32)     NOT NULL COMMENT '业务订单号',
    sub_mchid                   VARCHAR(64)     NOT NULL COMMENT '收款特约商户号',
    wx_transaction_id           VARCHAR(64)     NOT NULL COMMENT '微信支付订单号',
    out_order_no                VARCHAR(64)     NOT NULL COMMENT '商户分账单号（唯一幂等）',
    wx_order_id                 VARCHAR(64)     NOT NULL DEFAULT '' COMMENT '微信返回分账单号',
    order_pay_amount_cents      BIGINT UNSIGNED NOT NULL COMMENT '原订单实付金额（分）',
    split_base_pay_cents        BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '分账时刻不可变剩余实付基数 P_split = 原实付 − 分账前已成功原路退额（分；分账前已退额已免佣，不进入分账后退佣计算）',
    snapshot_fee_rate_bps       INT UNSIGNED    NOT NULL COMMENT '下单锁定平台抽佣费率（bps）',
    planned_split_cents         BIGINT UNSIGNED NOT NULL COMMENT '按 P_split 算出的分账时刻实际锁定总费 F_split = actual_split_cents + rebate_offset_cents（分）',
    rebate_offset_cents         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '本单实际消耗的商家【商业折扣抵扣金】D_split（分；全额抵免时actual_split_cents=0并调微信全额解冻，月底票税口径由财税复核）',
    actual_split_cents          BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '本单实际通过微信分账划入平台服务商商户号的现金金额 C_split（分）',
    returned_split_cents        BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '因分账后【线上原路退款】通过分账回退退回子商户的现金金额（分）',
    returned_rebate_cents       BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '因分账后【线上原路退款】原栏退回商家抵扣金账户的金额（分；绝不变现）',
    trigger_reason              VARCHAR(32)     NOT NULL DEFAULT 'NORMAL_SETTLE' COMMENT 'NORMAL_SETTLE(正常完结分账) / ONLINE_REFUND_ZERO(分账前原路全额退无需分账)',
    unfreeze_unsplit            TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '分账同时是否解冻剩余全部资金给俱乐部（1=是）',
    ps_status                   VARCHAR(24)     NOT NULL DEFAULT 'WAIT_SPLIT' COMMENT 'WAIT_SPLIT / PROCESSING / SPLIT_SUCCESS / UNFREEZE_ONLY / PARTIAL_RETURNED / FULL_RETURNED / FAILED',
    freeze_expire_at            DATETIME(3)     NOT NULL COMMENT '微信最长冻结截止时间（普通服务商支付后30天，超25天触发强告警）',
    split_completed_at          DATETIME(3)     NULL DEFAULT NULL COMMENT '分账完结时间',
    last_error_msg              VARCHAR(255)    NOT NULL DEFAULT '' COMMENT '失败告警原因（供自动重试与运维排查）',
    version                     INT UNSIGNED    NOT NULL DEFAULT 0,
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (ps_id),
    UNIQUE KEY uk_club_order (club_id, order_id),
    UNIQUE KEY uk_out_order_no (out_order_no),
    KEY idx_status_expire (ps_status, freeze_expire_at),
    CONSTRAINT chk_ps_base_le_pay CHECK (split_base_pay_cents <= order_pay_amount_cents),
    CONSTRAINT chk_ps_return_le_actual CHECK (returned_split_cents <= actual_split_cents),
    CONSTRAINT chk_ps_return_le_rebate CHECK (returned_rebate_cents <= rebate_offset_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='微信服务商自动分账、抵扣免佣与分账回退台账表';

-- 7. 俱乐部技术服务费商业折扣抵扣金账户主表（瘦身版：零现金预充、零授信透支、零闭店退现金本金，仅管理推广激励抵扣金）
CREATE TABLE club_fee_rebate_account (
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    available_rebate_cents      BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '可用商业折扣抵扣金余额（分；仅限自动抵免本店微信分账手续费，不可提现、不可变现）',
    reserved_rebate_cents       BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '微信分账执行中在途预占抵扣金（分，恒>=0）',
    total_rebate_credited_cents BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '累计从商家推广激励转入的抵扣金总额（分）',
    total_rebate_used_cents     BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '累计已核销免佣抵扣总额（分，扣除原路退单原栏退回部分，供月度财税折扣开票核对）',
    total_invoiced_cents        BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '累计已开票技术服务费净额（分）',
    version                     BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id),
    CONSTRAINT chk_rebate_non_neg CHECK (available_rebate_cents >= 0 AND reserved_rebate_cents >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部技术服务费商业折扣抵扣金账户表（零现金预充）';

-- 8. 俱乐部商业折扣抵扣金不可变流水台账（按行锁内分配的递增 seq 衔接，不依赖雪花 ID 排序）
CREATE TABLE club_fee_rebate_ledger (
    club_id                 BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID（分片键）',
    seq                     BIGINT UNSIGNED NOT NULL COMMENT '本店抵扣金账户行锁内分配的严格递增序号',
    ledger_id               BIGINT UNSIGNED NOT NULL COMMENT '全局唯一流水ID',
    biz_type                VARCHAR(32)     NOT NULL COMMENT 'PROMOTER_CREDIT(推广奖励转入抵扣金) / SPLIT_RESERVE(发起微信分账预占抵扣) / SPLIT_CONFIRM_USE(分账确认核销) / SPLIT_FAIL_RELEASE(分账失败释放预占) / ONLINE_REFUND_RETURN(线上原路退款原栏退回抵扣金) / CLOSE_EXPIRE(闭店未使用抵扣金清零作废)',
    ref_order_id            BIGINT UNSIGNED NOT NULL DEFAULT 0,
    ref_refund_id           BIGINT UNSIGNED NOT NULL DEFAULT 0,
    idempotency_key         VARCHAR(64)     NOT NULL,
    avail_delta_cents       BIGINT          NOT NULL DEFAULT 0,
    avail_before_cents      BIGINT UNSIGNED NOT NULL,
    avail_after_cents       BIGINT UNSIGNED NOT NULL,
    reserved_delta_cents    BIGINT          NOT NULL DEFAULT 0,
    reserved_before_cents   BIGINT UNSIGNED NOT NULL,
    reserved_after_cents    BIGINT UNSIGNED NOT NULL,
    remark                  VARCHAR(255)    NOT NULL DEFAULT '',
    created_at              DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id, seq),
    UNIQUE KEY uk_ledger_id (ledger_id),
    UNIQUE KEY uk_club_idempotency (club_id, idempotency_key),
    KEY idx_club_created (club_id, created_at),
    CONSTRAINT chk_rebate_avail_math CHECK (CAST(avail_after_cents AS SIGNED) = CAST(avail_before_cents AS SIGNED) + avail_delta_cents),
    CONSTRAINT chk_rebate_reserved_math CHECK (CAST(reserved_after_cents AS SIGNED) = CAST(reserved_before_cents AS SIGNED) + reserved_delta_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部商业折扣抵扣金不可变双栏账本流水';
```

---

### 3.3 统一账号（含老板短 ID）、多俱乐部绑定与达人防撞单域（5 张）

```sql
-- 9. 平台全局统一自然人账号表（内置 7~8 位非连续数字短 ID 供客服录单锁客）
CREATE TABLE usr_account (
    user_id                 BIGINT UNSIGNED NOT NULL COMMENT '全局内部雪花用户ID',
    boss_short_id           VARCHAR(12)     NOT NULL COMMENT '对外展示 7~8 位非连续随机纯数字短 ID（如 6391842，防穷举盲猜，供老板复制发给客服录业绩）',
    phone_cipher            VARCHAR(256)    NOT NULL COMMENT 'AES-GCM加密手机号',
    phone_hash              CHAR(64)        NOT NULL COMMENT 'HMAC-SHA256手机号摘要',
    password_hash           VARCHAR(128)    NOT NULL DEFAULT '',
    is_adult_verified       TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否通过18+实名+人脸活体核验',
    real_name_cipher        VARCHAR(256)    NOT NULL DEFAULT '',
    id_card_hash            CHAR(64)        NOT NULL DEFAULT '',
    account_status          VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / BANNED / DELETED',
    last_active_club_id     BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '上次激活停留的俱乐部ID（0且未绑私域店时自动进入官方直营体验空间）',
    created_at              DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at              DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_boss_short_id (boss_short_id),
    UNIQUE KEY uk_phone_hash (phone_hash),
    KEY idx_id_card_hash (id_card_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台统一账号、老板数字短ID与18+实名基座表';

-- 10. 用户与俱乐部私域绑定关系及店内独立资料表
CREATE TABLE club_member_binding (
    binding_id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    club_id                 BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID（分片键）',
    user_id                 BIGINT UNSIGNED NOT NULL COMMENT '用户ID',
    source_invite_code      VARCHAR(32)     NOT NULL COMMENT '进店使用的邀请码原值（官方体验空间为 OFFICIAL_DIRECT）',
    club_nickname           VARCHAR(64)     NOT NULL COMMENT '用户在本店昵称/马甲',
    club_avatar_url         VARCHAR(512)    NOT NULL DEFAULT '',
    is_pinned               TINYINT(1)      NOT NULL DEFAULT 0,
    mute_notifications      TINYINT(1)      NOT NULL DEFAULT 0,
    glory_points            BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '本店荣耀财富值（消费1元=10荣耀值）',
    wealth_level            INT UNSIGNED    NOT NULL DEFAULT 0,
    switch_upgrade_broadcast TINYINT(1)     NOT NULL DEFAULT 1,
    switch_wealth_stealth   TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '财富隐身开关：1=隐藏等级且不上本店老板排行榜',
    switch_colored_nickname TINYINT(1)      NOT NULL DEFAULT 1,
    member_status           VARCHAR(16)     NOT NULL DEFAULT 'JOINED' COMMENT 'JOINED / LEFT / BLOCKED',
    joined_at               DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    left_at                 DATETIME(3)     NULL DEFAULT NULL,
    PRIMARY KEY (binding_id),
    UNIQUE KEY uk_club_user (club_id, user_id),
    KEY idx_user_status (user_id, member_status),
    KEY idx_club_glory (club_id, switch_wealth_stealth, glory_points DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户多俱乐部私域绑定关系与店内独立贵族档案表';

-- 11. 玩家店内独立预存服务金钱包表（二期企业店可选，一期默认关闭）
CREATE TABLE club_customer_prepaid_wallet (
    club_id                 BIGINT UNSIGNED NOT NULL,
    user_id                 BIGINT UNSIGNED NOT NULL,
    balance_cents           BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '0 <= balance_cents <= 500000（产品风控上限，适用规则待核）',
    total_recharged_cents   BIGINT UNSIGNED NOT NULL DEFAULT 0,
    total_consumed_cents    BIGINT UNSIGNED NOT NULL DEFAULT 0,
    version                 BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at              DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id, user_id),
    CONSTRAINT chk_prepaid_statutory_cap CHECK (balance_cents >= 0 AND balance_cents <= 500000)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='玩家单俱乐部独立预存服务金账户（二期企业店可选）';

-- 12. 达人全局跨俱乐部防撞单忙碌锁表
CREATE TABLE usr_player_global_busy_state (
    user_id                 BIGINT UNSIGNED NOT NULL,
    active_serving_count    INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '>0时其余签约俱乐部自动对外显示忙碌中且不推送抢单',
    serving_club_id         BIGINT UNSIGNED NOT NULL DEFAULT 0,
    compliance_commit_hash  CHAR(64)        NOT NULL DEFAULT '' COMMENT '18+自由职业者合规承诺书SHA-256存证哈希',
    version                 BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at              DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='多俱乐部签约达人全局防撞单忙碌联动表';

-- 13. 俱乐部签约达人独立档案、上下班排班与店内收益钱包表
CREATE TABLE club_player_profile (
    player_profile_id       BIGINT UNSIGNED NOT NULL COMMENT '店内达人档案ID',
    club_id                 BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID（分片键）',
    user_id                 BIGINT UNSIGNED NOT NULL COMMENT '达人全局user_id',
    stage_nickname          VARCHAR(64)     NOT NULL,
    gender                  TINYINT UNSIGNED NOT NULL DEFAULT 0,
    display_age             TINYINT UNSIGNED NOT NULL DEFAULT 18,
    avatar_url              VARCHAR(512)    NOT NULL,
    voice_card_url          VARCHAR(512)    NOT NULL DEFAULT '',
    voice_duration_sec      TINYINT UNSIGNED NOT NULL DEFAULT 0,
    level_id                BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '本店达人等级ID（用于阶梯优先推送分层）',
    cert_tags_json          JSON            NULL COMMENT '认证头衔数组（如 ["明星打手", "单考"]，用于阶梯推送匹配）',
    specialty_badge         VARCHAR(32)     NOT NULL DEFAULT '',
    honor_slogan            VARCHAR(128)    NOT NULL DEFAULT '',
    commission_share_bps    INT UNSIGNED    NOT NULL DEFAULT 7500,

    -- 上下班总闸与定时排班（下班自动停止一切抢单/派单语音与工作推送）
    work_duty_status        VARCHAR(16)     NOT NULL DEFAULT 'OFF_DUTY' COMMENT 'ON_DUTY(上班接单中/空闲) / OFF_DUTY(下班休息中，严格停推工作通知)',
    auto_duty_schedule_json JSON            NULL COMMENT '定时自动上下班排班表，如 {"enabled":true,"start":"18:00","end":"02:00","weekdays":[1,2,3,4,5,6,7]}',
    paid_order_count        INT UNSIGNED    NOT NULL DEFAULT 0,
    rating_avg              DECIMAL(3,2)    NOT NULL DEFAULT 5.00 COMMENT '本店综合好评评分（用于打手排行榜与阶梯优先推送）',

    -- 本店独立达人资金池
    withdrawable_cents      BIGINT UNSIGNED NOT NULL DEFAULT 0,
    pending_settle_cents    BIGINT UNSIGNED NOT NULL DEFAULT 0,
    frozen_withdraw_cents   BIGINT UNSIGNED NOT NULL DEFAULT 0,
    deposit_required_cents  BIGINT          NOT NULL DEFAULT -1 COMMENT '-1沿用本店规则，0免押，>0指定分',
    deposit_paid_cents      BIGINT UNSIGNED NOT NULL DEFAULT 0,

    audit_status            VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / APPROVED / REJECTED / FROZEN',
    version                 BIGINT UNSIGNED NOT NULL DEFAULT 0,
    created_at              DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at              DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (player_profile_id),
    UNIQUE KEY uk_club_user (club_id, user_id),
    KEY idx_club_duty_tier (club_id, audit_status, work_duty_status, level_id, rating_avg DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部达人独立档案、上下班排班与店内收益钱包表';
```

---

### 3.4 交易订单、纯原路退款、达人提现与客服 5 小时锁客业绩域（5 张）

```sql
-- 14. 俱乐部服务订单主表（一期纯微信分账 + 仅允许渠道原路退款 + 客服归因）
CREATE TABLE trd_order (
    order_id                    BIGINT UNSIGNED NOT NULL,
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID（分片键）',
    order_no                    VARCHAR(32)     NOT NULL,
    batch_no                    VARCHAR(32)     NOT NULL DEFAULT '',
    customer_user_id            BIGINT UNSIGNED NOT NULL,
    order_mode                  VARCHAR(16)     NOT NULL COMMENT 'DESIGNATED / SELF_DISPATCH / FLASH_SALE',
    is_urgent                   TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否加急单（触发店长配置的加急强提醒播报）',
    product_id                  BIGINT UNSIGNED NOT NULL,
    sku_id                      BIGINT UNSIGNED NOT NULL DEFAULT 0,
    product_snapshot_json       JSON            NOT NULL,
    required_player_count       TINYINT UNSIGNED NOT NULL DEFAULT 1,
    primary_player_profile_id   BIGINT UNSIGNED NOT NULL DEFAULT 0,

    -- 人民币计价与支付通道（一期仅微信服务商分账）
    total_amount_cents          BIGINT UNSIGNED NOT NULL,
    vip_discount_cents          BIGINT UNSIGNED NOT NULL DEFAULT 0,
    coupon_discount_cents       BIGINT UNSIGNED NOT NULL DEFAULT 0,
    pay_amount_cents            BIGINT UNSIGNED NOT NULL,
    pay_channel                 VARCHAR(24)     NOT NULL DEFAULT 'WECHAT_ISV_PS' COMMENT '一期仅 WECHAT_ISV_PS；二期预留受监管聚合分账/支付宝直付通',
    pay_scene                   VARCHAR(24)     NOT NULL DEFAULT 'APP' COMMENT 'APP(三端原生App支付) / WECHAT_JSAPI(微信内H5网页支付) / H5_MWEB(手机外部浏览器H5支付)，均归属 WECHAT_ISV_PS 服务商分账轨道',
    sub_mchid                   VARCHAR(64)     NOT NULL DEFAULT '',
    channel_trade_no            VARCHAR(64)     NOT NULL DEFAULT '',

    paid_attempt_no             VARCHAR(64)     NULL COMMENT '经核对的成功支付尝试，其余未决不得改写',
    paid_config_version         BIGINT UNSIGNED NULL COMMENT '原收款主体配置版本（严格关联 pay_config_version）',
    -- 分账收佣快照
    commission_track            VARCHAR(32)     NOT NULL DEFAULT 'WECHAT_PROFIT_SHARING' COMMENT 'WECHAT_PROFIT_SHARING（二期扩展受监管分账轨道）',
    platform_fee_rate_bps       INT UNSIGNED    NOT NULL COMMENT '下单锁定的平台抽佣费率快照（bps）',
    platform_fee_expected_cents BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '本单应抽平台技术服务费（分）',

    -- 客服 5 小时锁客业绩归因快照
    attribution_cs_staff_id     BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '归属业绩客服staff_id（0表示自然流量无客服归属）',
    attribution_lock_id         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '命中的客服锁客单lock_id（店长人工补录时为0）',

    -- 退款与结算状态（禁止商家线下退款，仅渠道原路退款）
    refunded_online_cents       BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '累计渠道原路已退成功金额（分）',
    refund_pending_cents        BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '在途退款占用金额（分，出款前占额防并发超退）',
    order_status                VARCHAR(24)     NOT NULL DEFAULT 'WAIT_PAY',
    settle_eligible_at          DATETIME(3)     NULL DEFAULT NULL,
    settled_status              VARCHAR(16)     NOT NULL DEFAULT 'UNSETTLED',
    paid_at                     DATETIME(3)     NULL DEFAULT NULL,
    completed_at                DATETIME(3)     NULL DEFAULT NULL,
    version                     INT UNSIGNED    NOT NULL DEFAULT 0,
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (order_id),
    CHECK (refunded_online_cents + refund_pending_cents <= pay_amount_cents),
    UNIQUE KEY uk_order_no (order_no),
    KEY idx_club_customer_status (club_id, customer_user_id, order_status, created_at DESC),
    KEY idx_club_cs_paid (club_id, attribution_cs_staff_id, paid_at DESC),
    KEY idx_club_settle_scan (club_id, settled_status, settle_eligible_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部交易订单主表（纯微信分账+纯原路退款+客服归因）';

-- 15. 订单两阶段原路退款表（彻底取消商家线下退款，强制异人初终审，客户退款与平台退佣拆单独立查证）
CREATE TABLE trd_order_refund (
    refund_id                   BIGINT UNSIGNED NOT NULL,
    club_id                     BIGINT UNSIGNED NOT NULL,
    refund_no                   VARCHAR(32)     NOT NULL,
    order_id                    BIGINT UNSIGNED NOT NULL,
    customer_user_id            BIGINT UNSIGNED NOT NULL,
    refund_mode                 VARCHAR(16)     NOT NULL DEFAULT 'ONLINE_ORIGINAL' COMMENT '仅允许 ONLINE_ORIGINAL（渠道原路退款）；系统取消商家线下退款入口',
    refund_amount_cents         BIGINT UNSIGNED NOT NULL,
    platform_fee_return_cents   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '对应平台应退服务费目标总额（分，拆为现金退佣+原栏退回抵扣金，经独立 fin_action 查证，不替代客户退款结果）',
    reason_category             VARCHAR(32)     NOT NULL,
    reason_detail               VARCHAR(500)    NOT NULL DEFAULT '',
    cs_reviewer_staff_id        BIGINT UNSIGNED NOT NULL DEFAULT 0,
    cs_reviewed_at              DATETIME(3)     NULL DEFAULT NULL,
    manager_approver_staff_id   BIGINT UNSIGNED NOT NULL DEFAULT 0,
    manager_approved_at         DATETIME(3)     NULL DEFAULT NULL,
    channel_refund_no           VARCHAR(64)     NOT NULL DEFAULT '',
    refund_status               VARCHAR(24)     NOT NULL DEFAULT 'WAIT_CS_REVIEW' COMMENT 'WAIT_CS_REVIEW / WAIT_MANAGER_APPROVE / PROCESSING_ONLINE / SUCCEEDED / REJECTED / FAILED',
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (refund_id),
    CHECK (refund_mode = 'ONLINE_ORIGINAL'),
    CHECK (refund_amount_cents > 0),
    CHECK (manager_approver_staff_id = 0 OR (cs_reviewer_staff_id <> 0 AND manager_approver_staff_id <> cs_reviewer_staff_id)),
    UNIQUE KEY uk_refund_no (refund_no),
    KEY idx_club_order (club_id, order_id),
    KEY idx_club_status (club_id, refund_status, created_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单两阶段渠道原路退款表（禁止线下退款、强约束异人初终审）';

-- 16. 达人店内提现与双模结算表
CREATE TABLE fin_player_withdraw (
    withdraw_id                 BIGINT UNSIGNED NOT NULL,
    club_id                     BIGINT UNSIGNED NOT NULL,
    withdraw_no                 VARCHAR(32)     NOT NULL,
    player_profile_id           BIGINT UNSIGNED NOT NULL,
    player_user_id              BIGINT UNSIGNED NOT NULL,
    apply_amount_cents          BIGINT UNSIGNED NOT NULL,
    payee_channel               VARCHAR(24)     NOT NULL COMMENT 'WECHAT / ALIPAY / BANK_CARD',
    payee_real_name_cipher      VARCHAR(256)    NOT NULL,
    payee_account_cipher        VARCHAR(256)    NOT NULL,
    payout_method               VARCHAR(24)     NOT NULL DEFAULT '' COMMENT 'AUTO_SUB_MCH_TRANSFER / MANUAL_VOUCHER',
    channel_transfer_no         VARCHAR(64)     NOT NULL DEFAULT '',
    manual_voucher_private_key  VARCHAR(512)    NOT NULL DEFAULT '',
    audit_manager_staff_id      BIGINT UNSIGNED NOT NULL DEFAULT 0,
    audit_remark                VARCHAR(255)    NOT NULL DEFAULT '',
    withdraw_status             VARCHAR(24)     NOT NULL DEFAULT 'PENDING_AUDIT',
    completed_at                DATETIME(3)     NULL DEFAULT NULL,
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (withdraw_id),
    UNIQUE KEY uk_withdraw_no (withdraw_no),
    KEY idx_club_player_status (club_id, player_profile_id, withdraw_status),
    KEY idx_club_status_created (club_id, withdraw_status, created_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='达人店内提现与线上/线下双模结算表';

-- 17. 客服 5 小时锁客归因单表（先录先得互斥锁 + 冷却期防无限续锁）
CREATE TABLE cs_boss_lock_record (
    lock_id                     BIGINT UNSIGNED NOT NULL COMMENT '锁客单雪花ID',
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID（分片键）',
    cs_staff_id                 BIGINT UNSIGNED NOT NULL COMMENT '录单客服staff_id',
    boss_user_id                BIGINT UNSIGNED NOT NULL COMMENT '被锁老板user_id（强校验已绑定本俱乐部）',
    boss_short_id               VARCHAR(12)     NOT NULL COMMENT '录入时使用的老板数字短ID快照',
    lock_source                 VARCHAR(24)     NOT NULL DEFAULT 'MANUAL_INPUT' COMMENT 'MANUAL_INPUT(客服手录ID) / IM_QUICK_LOCK(售前聊天一键锁客)',
    evidence_image_key          VARCHAR(512)    NOT NULL DEFAULT '' COMMENT '可选：聊单截图凭证私有Key',
    locked_at                   DATETIME(3)     NOT NULL COMMENT '锁定开始时间',
    expire_at                   DATETIME(3)     NOT NULL COMMENT '锁定到期时间（默认 locked_at + 5 小时，按俱乐部配置）',
    cooldown_until              DATETIME(3)     NULL DEFAULT NULL COMMENT '到期未成交后，同客服对同老板的冷却截止时间（防无限续锁）',
    active_mutex_key            VARCHAR(64)     NULL DEFAULT NULL COMMENT '互斥锁唯一键：生效中时填 "{club_id}:{boss_user_id}"，过期/取消置NULL，数据库级防并发撞客',
    matched_order_count         INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '窗口内命中的已支付订单数（支持多单全部计入）',
    matched_pay_cents           BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '窗口内累计命中实付金额（分）',
    lock_status                 VARCHAR(24)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE(生效中) / EXPIRED(已到期) / REASSIGNED(店长改判) / CANCELLED(作废)',
    expiring_notified           TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否已发送到期前30分钟跟单提醒推送',
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (lock_id),
    UNIQUE KEY uk_active_mutex (active_mutex_key),
    KEY idx_club_cs_status (club_id, cs_staff_id, lock_status, expire_at),
    KEY idx_club_boss_cooldown (club_id, boss_user_id, cs_staff_id, cooldown_until),
    KEY idx_expire_scan (lock_status, expire_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客服录老板ID 5小时互斥锁客记录表';

-- 18. 客服业绩明细与退款扣减/店长改判台账表（驱动商家端「客服业绩排行榜」与提成结算）
CREATE TABLE cs_performance_ledger (
    perf_id                     BIGINT UNSIGNED NOT NULL COMMENT '业绩流水雪花ID',
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID（分片键）',
    cs_staff_id                 BIGINT UNSIGNED NOT NULL COMMENT '业绩归属客服staff_id',
    order_id                    BIGINT UNSIGNED NOT NULL COMMENT '关联订单ID',
    refund_id                   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '关联退款单ID（退款扣减时填）',
    lock_id                     BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '命中的锁客单ID',
    event_type                  VARCHAR(32)     NOT NULL COMMENT 'ORDER_PAID(窗口内下单实付入账) / REFUND_DEDUCT(渠道原路退款实时扣减) / MANAGER_ASSIGN_ADD(店长补录/改判调增) / MANAGER_ASSIGN_SUB(店长改判调减)',
    amount_delta_cents          BIGINT          NOT NULL COMMENT '业绩变动金额（分；支付/调增为正，退款/调减为负）',
    idempotency_key             VARCHAR(64)     NOT NULL,
    operator_staff_id           BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '人工补录/改判操作的店长staff_id',
    audit_remark                VARCHAR(255)    NOT NULL DEFAULT '',
    occurred_at                 DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (perf_id),
    UNIQUE KEY uk_club_idempotency (club_id, idempotency_key),
    KEY idx_club_cs_time (club_id, cs_staff_id, occurred_at DESC),
    KEY idx_club_order (club_id, order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客服实时业绩与退款扣减/店长改判不可变台账表';
```

---

### 3.5 商家端员工多角色叠加 RBAC、派单语音播报策略与全角色推送偏好域（5 张）

```sql
-- 19. 俱乐部商家员工账号与上下班在岗总闸表（店长、客服、派单、财务、运营等所有内部员工）
CREATE TABLE club_staff (
    staff_id                    BIGINT UNSIGNED NOT NULL COMMENT '员工雪花ID',
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID（分片键）',
    user_id                     BIGINT UNSIGNED NOT NULL COMMENT '关联平台自然人usr_account.user_id',
    staff_name                  VARCHAR(64)     NOT NULL COMMENT '店内称呼/工号昵称（如：客服小美、派单阿强）',
    is_super_manager            TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '1=超级店长（拥有全权且不可被删除/降权）',
    work_duty_status            VARCHAR(16)     NOT NULL DEFAULT 'OFF_DUTY' COMMENT 'ON_DUTY(上班在线) / OFF_DUTY(下班离线：退出客服队列且全面拦截工作推送)',
    auto_duty_schedule_json     JSON            NULL COMMENT '定时排班自动上下班配置',
    cs_queue_types_json         JSON            NULL COMMENT '客服接单队列配置（如 ["PRE_SALE","AFTER_SALE"]）',
    staff_status                VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / DISABLED / REMOVED',
    created_by                  BIGINT UNSIGNED NOT NULL DEFAULT 0,
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (staff_id),
    UNIQUE KEY uk_club_user (club_id, user_id),
    KEY idx_club_duty (club_id, staff_status, work_duty_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部员工与上下班在岗总闸表';

-- 20. 俱乐部角色权限表（内置模板 + 店长自定义角色，6 大权限域精细勾选）
CREATE TABLE club_role (
    role_id                     BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID（分片键）',
    role_code                   VARCHAR(32)     NOT NULL COMMENT '如 SUPER_MANAGER / VICE_MANAGER / CS_PRE / CS_AFTER / DISPATCHER / FINANCE / PLAYER_ADMIN / CUSTOM_xxx',
    role_name                   VARCHAR(64)     NOT NULL COMMENT '角色展示名',
    is_system_preset            TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '1=系统内置模板角色，0=店长自定义创建角色',
    permissions_json            JSON            NOT NULL COMMENT '细粒度权限点数组（覆盖店铺运营/商品调度/达人管理/客服录客业绩/资金终审/员工排班6大域）',
    push_event_scopes_json      JSON            NOT NULL COMMENT '该角色默认可订阅的业务推送事件集合（员工按所绑角色并集接收推送）',
    created_by                  BIGINT UNSIGNED NOT NULL DEFAULT 0,
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (role_id),
    UNIQUE KEY uk_club_role_code (club_id, role_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部预设及店长自定义角色权限表';

-- 21. 员工与多角色叠加关联表（支持一人身兼多岗，最终权限与推送范围取并集）
CREATE TABLE club_staff_role_rel (
    id                          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID（分片键）',
    staff_id                    BIGINT UNSIGNED NOT NULL COMMENT '员工ID',
    role_id                     BIGINT UNSIGNED NOT NULL COMMENT '角色ID',
    assigned_by                 BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '分配操作人staff_id',
    created_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_club_staff_role (club_id, staff_id, role_id),
    KEY idx_club_role (club_id, role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='俱乐部员工多角色叠加关联表（多对多）';

-- 22. 店长配置的新订单语音播报与阶梯优先推送策略表（1个俱乐部1行）
CREATE TABLE club_dispatch_push_policy (
    club_id                         BIGINT UNSIGNED NOT NULL COMMENT '俱乐部ID',
    dispatch_mode                   VARCHAR(24)     NOT NULL DEFAULT 'ALL_INSTANT' COMMENT 'ALL_INSTANT(全员秒推) / TIERED_PRIORITY(阶梯优先推送)',
    tiers_json                      JSON            NULL COMMENT '阶梯配置，如 [{"tier":1,"filter":"STAR_OR_HIGH_RATING","waitSec":15},{"tier":2,"filter":"ALL_QUALIFIED","waitSec":45}]',
    ungrabbed_escalate_sec          INT UNSIGNED    NOT NULL DEFAULT 60 COMMENT '超过多少秒仍无人抢单，自动升级强提醒上班中的派单员/客服/店长',
    high_value_remind_enabled       TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '是否开启高价单无视部分偏好强提醒',
    high_value_threshold_cents      BIGINT UNSIGNED NOT NULL DEFAULT 30000 COMMENT '高价单阈值（分，默认300元）',
    urgent_remind_enabled           TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '是否开启加急单无视部分偏好强提醒',
    override_player_prefs_json      JSON            NULL COMMENT '允许高价/加急单穿透的打手偏好项，如 ["MIN_AMOUNT_FILTER","NON_URGENT_MUTE"]（严禁穿透OFF_DUTY下班状态）',
    voice_template                  VARCHAR(255)    NOT NULL DEFAULT '【{clubName}】有新订单，{gameName}，{amountYuan}元，点击立即抢单' COMMENT 'TTS语音播报文案模板',
    updated_by                      BIGINT UNSIGNED NOT NULL DEFAULT 0,
    updated_at                      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='店长自定义新单语音播报、阶梯推送与高价加急强提醒配置表';

-- 23. 全 5 类角色个人细粒度消息推送偏好与免打扰设置表
CREATE TABLE usr_push_preference (
    pref_id                     BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    club_id                     BIGINT UNSIGNED NOT NULL COMMENT '所属俱乐部ID（分片键；各店偏好独立隔离）',
    user_id                     BIGINT UNSIGNED NOT NULL COMMENT '自然人全局user_id',
    role_scope                  VARCHAR(16)     NOT NULL COMMENT 'BOSS(老板/玩家) / PLAYER(打手) / MERCHANT_STAFF(店长/客服/其他员工)',
    master_push_enabled         TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '本人推送总开关（0=完全静音不收推送）',

    -- 老板专属对称免打扰时段（员工与打手由各自的 work_duty_status 上下班总闸控制）
    dnd_enabled                 TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否开启定时免打扰时段（主要面向老板夜间勿扰）',
    dnd_start_time              CHAR(5)         NOT NULL DEFAULT '23:00' COMMENT '免打扰开始 HH:mm',
    dnd_end_time                CHAR(5)         NOT NULL DEFAULT '09:00' COMMENT '免打扰结束 HH:mm',

    -- 打手听单语音偏好（仅 PLAYER 使用）
    player_voice_enabled        TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '打手听单TTS语音播报开关',
    player_listen_games_json    JSON            NULL COMMENT '打手只听指定游戏品类ID列表（NULL=全听）',
    player_min_amount_cents     BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '打手听单最低播报金额过滤（分）',

    -- 店长下班极端风控告警可选穿透开关（默认0关闭，充分尊重店长下班）
    manager_off_duty_critical   TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '店长下班后是否允许分账授权异常等极端风控告警穿透（默认0关闭）',

    -- 全角色按消息分类的细粒度开关与提醒方式
    category_settings_json      JSON            NOT NULL COMMENT '按事件类别精细配置，如 {"NEW_ORDER_HALL":"VOICE_TTS","CS_LOCK_EXPIRING":"SOUND_VIBRATE","ORDER_PROGRESS":"SOUND_VIBRATE","PROMOTION":"OFF"}',
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (pref_id),
    UNIQUE KEY uk_club_user_scope (club_id, user_id, role_scope),
    KEY idx_club_scope (club_id, role_scope)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='全角色个人细粒度消息推送偏好与免打扰设置表';
```

---

### 3.6 合规一级招商推广员分级分润与战略合作伙伴终身抽佣域（3 张）

```sql
-- 24. 平台招商推广员等级阶梯配置表（后台自由增删改，支持配置终身抽佣等级如“战略合作伙伴”）
CREATE TABLE plat_promoter_level (
    level_id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    level_code                  VARCHAR(32)     NOT NULL COMMENT '如 L1_STANDARD / L2_GOLD / L3_STRATEGIC_PARTNER',
    level_name                  VARCHAR(64)     NOT NULL COMMENT '等级名称（如：普通推广员 / 金牌渠道商 / 战略合作伙伴）',
    share_of_platform_fee_bps   INT UNSIGNED    NOT NULL COMMENT '默认分润占【平台实收净技术服务费】的万分比（如 2000=20%，3000=30%；在6%费率下约合GMV的1.2%~1.8%，严防倒挂）',
    is_lifetime_default         TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '该等级默认是否享终身抽佣：1=终身有效（如战略合作伙伴），0=按duration_months计算到期日',
    duration_months_default     INT UNSIGNED    NOT NULL DEFAULT 12 COMMENT '非终身等级默认抽佣有效月数（如 12 或 24 个月）',
    min_active_clubs            INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '建议考核/晋级门槛说明：名下有效活跃俱乐部数',
    sort_order                  INT UNSIGNED    NOT NULL DEFAULT 0,
    status                      TINYINT(1)      NOT NULL DEFAULT 1,
    updated_at                  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (level_id),
    UNIQUE KEY uk_level_code (level_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='招商推广员等级阶梯与终身抽佣规则表';

-- 25. 平台认证一级招商推广员主表（严守零入门费+严格一级直推，支持单人自定义比例与终身抽佣覆盖）
CREATE TABLE plat_promoter (
    promoter_id                     BIGINT UNSIGNED NOT NULL COMMENT '推广员雪花ID',
    user_id                         BIGINT UNSIGNED NOT NULL COMMENT '关联平台自然人usr_account.user_id（强18+实名，防与被招俱乐部法人/店长同人套利）',
    linked_club_id                  BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '若为已入驻商家申请成为推广员，绑定其自身俱乐部club_id（0表示外部独立推广员）',
    entity_type                     VARCHAR(16)     NOT NULL COMMENT 'MERCHANT_CLUB(已入驻商家自裂变) / ENTERPRISE(外部企业/MCN开票) / INDIVIDUAL_BIZ(外部个体户开票) / NATURAL_PERSON(自然人代扣个税或灵工)',
    entity_name                     VARCHAR(128)    NOT NULL COMMENT '企业全称或实名自然人姓名',
    tax_id_or_idcard_hash           CHAR(64)        NOT NULL COMMENT '税号或身份证号哈希（用于防自推套利与税务合规校验）',
    level_id                        BIGINT UNSIGNED NOT NULL COMMENT '当前所属推广员等级ID',
    custom_share_of_fee_bps         INT UNSIGNED    NULL DEFAULT NULL COMMENT '单人自定义分润比例覆盖(占平台实收净服务费bps)；NULL表示沿用等级默认',
    custom_is_lifetime              TINYINT(1)      NULL DEFAULT NULL COMMENT '单人终身抽佣覆盖：1=特批终身抽佣，0=非终身，NULL=沿用等级默认',
    promo_code_display              VARCHAR(32)     NOT NULL COMMENT '专属招商推广码展示值（支持汉字/数字/字母组合）',
    promo_code_norm                 VARCHAR(32)     NOT NULL COMMENT '归一化招商推广码（字母不区分大小写，全平台唯一）',
    settlement_channel              VARCHAR(24)     NOT NULL DEFAULT 'BANK_INVOICE' COMMENT 'BANK_INVOICE(公对公凭发票) / PERSONAL_TAX_WITHHOLD(公对私代扣个税) / FLEX_WORK_PLATFORM(持牌灵工代发)',
    esign_promoter_contract_id      VARCHAR(64)     NOT NULL DEFAULT '' COMMENT '腾讯电子签《一级招商推广及战略合作伙伴协议》存证ID',
    promoter_status                 VARCHAR(16)     NOT NULL DEFAULT 'PENDING_AUDIT' COMMENT 'PENDING_AUDIT / ACTIVE / FROZEN / TERMINATED',
    created_at                      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at                      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (promoter_id),
    UNIQUE KEY uk_user_id (user_id),
    UNIQUE KEY uk_promo_code_norm (promo_code_norm),
    KEY idx_level_status (level_id, promoter_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='认证一级招商推广员与战略合作伙伴主表';

-- 26. 招商推广员分润计提、线上退款冲减与月结打款核销台账表
CREATE TABLE fin_promoter_commission_ledger (
    comm_id                         BIGINT UNSIGNED NOT NULL COMMENT '分润流水雪花ID',
    promoter_id                     BIGINT UNSIGNED NOT NULL COMMENT '推广员ID',
    club_id                         BIGINT UNSIGNED NOT NULL COMMENT '产生交易的归属俱乐部ID',
    order_id                        BIGINT UNSIGNED NOT NULL COMMENT '关联订单ID',
    refund_id                       BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '关联线上原路退款单ID（冲减时填）',
    event_type                      VARCHAR(32)     NOT NULL COMMENT 'FEE_SETTLED_EARN(平台实收净微信现金后计提) / ONLINE_REFUND_CLAWBACK(渠道原路退款冲减) / COMPLIANCE_PENALTY_CLAWBACK(风控+财务双人批准违规扣回) / PENALTY_RELEASE_ON_REFUND(因原单后续退款释放超额违规扣回，确保同单累计负项不超原正计提)',
    platform_net_fee_base_cents     BIGINT UNSIGNED NOT NULL COMMENT '本单平台实际落袋净微信现金服务费基数（分，不含商业折扣抵扣额）',
    snapshot_share_bps              INT UNSIGNED    NOT NULL COMMENT '计提时刻锁定的推广员分润比例快照（占平台净现金服务费bps）',
    commission_delta_cents          BIGINT          NOT NULL COMMENT '分润变动金额（分；计提/释放超额罚扣为正，冲减/批准扣回为负；正值严格 <= platform_net_fee_base_cents 绝对防倒挂）',
    settle_month                    CHAR(7)         NOT NULL COMMENT '归属月结账期（如 2026-12）',
    settlement_target               VARCHAR(24)     NOT NULL DEFAULT 'UNCONVERTED_PAYABLE' COMMENT 'UNCONVERTED_PAYABLE(默认保留为未转换应付推广费，可按协议申请对公结算) / FEE_REBATE_DISCOUNT(经商家确认+财税复核后不可逆转为本店商业折扣抵扣金) / B2B_INVOICE_CASHOUT(外部推广员或商家未转换应付凭票/个税/灵工对公结算)',
    payout_status                   VARCHAR(24)     NOT NULL DEFAULT 'PENDING_MONTH_SETTLE' COMMENT 'PENDING_MONTH_SETTLE / CREDITED_TO_REBATE / READY_TO_PAY / PAID / FROZEN_VIOLATION',
    invoice_or_voucher_private_key  VARCHAR(512)    NOT NULL DEFAULT '' COMMENT '月结回传发票或打款/灵工完税凭证私有Key',
    idempotency_key                 VARCHAR(64)     NOT NULL,
    paid_at                         DATETIME(3)     NULL DEFAULT NULL,
    created_at                      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (comm_id),
    UNIQUE KEY uk_idempotency (idempotency_key),
    KEY idx_promoter_month_status (promoter_id, settle_month, payout_status),
    KEY idx_club_order (club_id, order_id),
    CONSTRAINT chk_promoter_no_inversion CHECK (commission_delta_cents <= CAST(platform_net_fee_base_cents AS SIGNED))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='招商推广员分润计提、防倒挂约束与月结打款核销表';
```

---

## 四、每日自动化财务与业绩对账 9 大核心恒等式

每日凌晨及每次发布前后，对账作业必须针对全量 `club_id` 校验以下 **0 违规红线**（先校验渠道对账单完整性、行数、总额与摘要，再逐笔比对内部流水）：
1. **微信分账净现金与抵扣分列守恒**：微信渠道账单实收分账 − 实际分账回退 = 平台现金净佣（已完成动作）；商业折扣抵扣额与退回抵扣额单列，未达款单列；临近微信 30 天冻结期限（超 25 天）的非终态单必有具名处置人。
2. **微信特约商户分账授权防偷关恒等**：所有开启微信支付且未熔断的俱乐部，其最近巡检的 `max_profit_sharing_bps >= 当前生效费率`，且 `profit_sharing_authorized = 1`。
3. **商业折扣抵扣金账户守恒（零现金预充）**：任意俱乐部的 `club_fee_rebate_account.reserved_rebate_cents` == 本店所有处理中分账单在途预占抵扣额之和；`available_rebate_cents >= 0` 且按行锁内递增 `seq` 严格前后衔接（不以雪花 ID 当提交顺序）；**抵扣金绝不退成现金、闭店未使用直接清零作废**。
4. **纯原路退款额度守恒**：所有 `trd_order_refund.refund_mode = 'ONLINE_ORIGINAL'`，不存在商家线下退款记录；每单 `refunded_online_cents + refund_pending_cents <= pay_amount_cents`；且初审人与终审人严格不同人。
5. **分账前后混合时序与分次原路退款累计舍入守恒**：分账前已成功原路退款部分 `R_pre` 已免佣、不进入分账后退佣计算；分账后严格以分账时刻锁定的 `(P_split, C_split, D_split, F_split = C_split + D_split)` 与分账后累计原路退额 `R_post` 计算：`F_split = 0` 或 `P_split = 0` 时退佣恒为 `0` 且不建退佣动作；否则 `T_post = floor((2×F_split×R_post + P_split)/(2×P_split))` 并按 `C_split / D_split` 原栏分摊（例：原实付 `10000`、先退 `5000` 后按 `P_split=5000` 分账现金 `C_split=300, D_split=0`，再退 `R_post=2500` 时现金退佣 `150`、抵扣退回 `0`），绝不凭空算出未使用过的抵扣金，也绝不将抵扣退成现金。
   > **大白话解释第 5 条**：比如玩家付了 **100 元**（费率 6%，商家没用抵扣金），在还没分账前先退了 **50 元**——退掉的这 50 元根本没收手续费；等到分账时，系统只按留下的 **50 元** 收了 **3 元现金手续费**。如果分账之后客户又退了 **25 元**（退掉了剩余 50 元的一半），平台就老老实实退回 **1.50 元现金手续费**、退 **0 元抵扣金**，既不会多退也不会把没用过的抵扣金算进来。哪怕遇到 **0.01 元（1 分钱）** 的超小单，6% 四舍五入后手续费是 **0 元**，退款时也只给客户退 1 分钱，平台退佣直接记 0，绝不会因为“除以 0”让系统报错卡死。
6. **支付配置版本强引用守恒**：所有外部渠道 `fin_action` 均通过复合外键强制绑定已复核的 `pay_config_version (club_id, channel, config_version, receiver_ref, is_verified=1)`；不存在未核验草稿、跨店版本或主体错配动作，老订单仍可使用本店已退役版本查单和原路退款。
7. **二期储值门禁恒等**：一期默认关闭；二期启用店单客及全店余额不得高于已审核的产品/属地限额，单客汇总等于总池且跨店不可用。
8. **达人钱包恒等**：达人冻结 = 在途提现单之和；待结算 = 观察期分成之和；提现结果未知时严禁换方式重复打款。
9. **客服业绩与招商推广员分润四项独立核对守恒（支持 `120 → 60` 跨月退款冲减及 `120 − 20 = 100` 违规扣回零误报）**：
   - **客服业绩**：任意客服 `SUM(cs_performance_ledger.amount_delta_cents)` == 当前归属全部订单的 `SUM(pay_amount_cents - refunded_online_cents)`（含店长人工补录/改判的一减一加净额）；
   - **招商推广分润（四项独立核对，严格区分临时冻结与已批准扣回）**：
     - ① **原始应得权益（已含退款冲减）**：基于归属俱乐部在抽佣有效期内（或终身）全部已落袋净微信现金分账实收（不含商业折扣抵扣额）按锁定快照比例算出的最新应得额（例：原实收 `400×30%=120`，次月原路退一半后净实收 `200×30%=60`，冲减 `-60`）；
     - ② **已批准违规扣回（含退款重叠封顶规则）**：仅统计经风控与财务双人复核批准的净违规扣回金额（**处于 `FROZEN_VIOLATION` 的临时冻结单仅暂停出款，绝不等同于已批准扣回**）；**若订单先批准违规扣回（如 `-20`）后又发生原路退款冲减（如全退 `-120`），退款冲减优先，该单净违规扣回自动封顶于退款后剩余正应得（`MIN(原批准扣回额, 退款后原始应得)`），超出部分同步记 `PENALTY_RELEASE_ON_REFUND`（`+20`）释放，确保同单累计净扣减恒 ≤ 原正计提 `120`、净应付不跌破 `0`**（平台若需另行追索违约金，单建协议违约应收单，不混入分润负流水）；
     - ③ **最终净应付 = 原始应得 − 净已批准违规扣回**，且台账流水净和 `SUM(fin_promoter_commission_ledger.commission_delta_cents)` 必须严格等于最终净应付（覆盖 4 组必过算例：跨月退款 `120 → 60`、批准扣回 `120 − 20 = 100`、仅临时冻结 `应得 120 / 可出款 0`、先扣 `20` 后全退 `120 - 20 - 120 + 20 = 0`）；
     - ④ **已付与最终净应付之差额单列待追回应收**：若历史已付/已转抵扣总额大于最终净应付，差额单列为「推广员待追回应收」（在下期同主体应付中按协议抵扣或挂应收，不篡改已关账月，不跨店轧差）；推广奖励默认保留为未转换应付，经「商家确认 → 财税复核 → 不可逆入账」三步方可转抵扣金，与对公提现严格互斥。
   > **大白话解释第 9 条（推广员算账 4 种常见情况）**：
   > - **情况 A（跨月退单）**：上个月平台实收 4 元手续费，给推广员发了 **1.20 元（120 分）**；这个月玩家退了一半钱，推广员实际只该拿 **0.60 元（60 分）**。系统不去乱改上个月已经封好的账，而是在这个月记一笔 `-0.60 元`，挂 **待追回 0.60 元**，从他下次推广费里扣回来。
   > - **情况 B（违规扣罚）**：本来该给推广员 **1.20 元**，因违规经风控和财务两个人审批扣罚 **0.20 元**，最终应付就是 **1.00 元**，对账不会误报成错账。
   > - **情况 C（只是临时冻结调查）**：所招店铺涉嫌违规刚被封禁时，系统只是先把这 **1.20 元** **“暂时冻住不打款”**，在风控和财务双人正式下处罚决定前，不会直接把钱扣没。
   > - **情况 D（先罚了 0.20 元，后来这单又全额退款了）**：全额退款已经把原本的 **1.20 元** 全部扣回 `0` 了，系统会自动把之前多扣的那 **0.20 元** 罚扣额度释放掉（`+1.20 - 0.20 - 1.20 + 0.20 = 0`），保证同一单绝不会倒扣出 `-0.20 元` 的糊涂账。

## 五、一期资金控制明细与写事务（3 张控制表 · 含配置版本数据库级硬外键）

以下三张表与上文 26 张表一起在空库按顺序执行（总计 **29 张**）。平台限权维护不可变支付配置版本，库内只存 KMS 密钥引用；通过 `pay_config_version` 唯一活动槽与 **`fin_action → pay_config_version` 复合外键**，数据库引擎级拦截不存在版本、他店版本、主体错配及未复核草稿，同时放行旧单使用本店已退役版本查退。

```sql
-- 27. 支付配置不可变版本表（仅平台经办+异人复核激活；is_verified=1 仅允许 ACTIVE/RETIRED）
CREATE TABLE pay_config_version (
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
 is_verified TINYINT(1) NOT NULL DEFAULT 0 COMMENT '1=已异人复核生效或已退役(允许被外部资金指令引用); 0=草稿/驳回(禁止引用)',
 active_slot TINYINT GENERATED ALWAYS AS (IF(state='ACTIVE',1,NULL)) STORED,
 CHECK (config_version > 0),
 PRIMARY KEY(club_id,channel,config_version),
 UNIQUE KEY uk_active_cfg (club_id,channel,active_slot),
 UNIQUE KEY uk_cfg_verified (club_id,channel,config_version,receiver_ref,is_verified),
 CHECK(reviewer_id IS NULL OR reviewer_id<>operator_id),
 CHECK(state NOT IN ('ACTIVE','RETIRED') OR reviewer_id IS NOT NULL),
 CHECK((state IN ('ACTIVE','RETIRED') AND is_verified = 1) OR (state IN ('DRAFT','REJECTED') AND is_verified = 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台受控支付配置不可变版本表';

-- 28. 统一资金动作表（外部渠道动作通过复合外键强制绑定已复核配置版本与收款主体；纯内部记账置 NULL）
CREATE TABLE fin_action (
 action_id BIGINT UNSIGNED PRIMARY KEY,
 club_id BIGINT UNSIGNED NOT NULL,
 order_id BIGINT UNSIGNED NOT NULL,
 kind VARCHAR(28) NOT NULL,
 biz_no VARCHAR(64) NOT NULL,
 parent_no VARCHAR(64) NULL,
 channel VARCHAR(24) NOT NULL,
 config_version BIGINT UNSIGNED NULL DEFAULT NULL COMMENT '外部渠道必填；INTERNAL纯内部动作必须为NULL',
 receiver_ref VARCHAR(96) NULL DEFAULT NULL COMMENT '外部渠道必填且须与配置版本完全一致；INTERNAL必须为NULL',
 cfg_verified TINYINT(1) NULL DEFAULT NULL COMMENT '外部渠道恒为1以触发复合外键；INTERNAL必须为NULL',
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
   REFERENCES pay_config_version (club_id, channel, config_version, receiver_ref, is_verified)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='统一资金指令与外部动作台账（数据库级强制绑定已核验支付配置版本）';

-- 29. 分户不可变记账分录表
CREATE TABLE fin_posting (
 club_id BIGINT UNSIGNED NOT NULL, account_ref VARCHAR(96) NOT NULL, seq BIGINT UNSIGNED NOT NULL,
 action_id BIGINT UNSIGNED NOT NULL, leg VARCHAR(32) NOT NULL, delta_cents BIGINT NOT NULL,
 before_cents BIGINT NOT NULL, after_cents BIGINT NOT NULL, posted_at DATETIME(3) NOT NULL,
 PRIMARY KEY(club_id,account_ref,seq), UNIQUE(club_id,action_id,account_ref,leg),
 FOREIGN KEY (club_id,action_id) REFERENCES fin_action(club_id,action_id),
 CHECK(after_cents=before_cents+delta_cents)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='资金分户不可变记账分录表';
```

1. **一期纯微信服务商分账支付与重试边界**：锁订单并校验本店微信 `pay_config_version` 处于 `ACTIVE` 且分账授权比例达标；服务端从该活跃版本提取 `config_version` 与 `receiver_ref` 落 `fin_action`（不预充、不预占商家现金）。同订单只容许一个未决支付尝试，客户端重试返回同一尝试；不在数据库事务内等网络；状态未知只查原业务号。**仅当同时满足「旧支付尝试已为 `CLOSED_UNPAID`（渠道确认未付关单）或 `FAILED_PRE_SEND`（已证实调渠道前失败从未发出）」「业务订单仍处于 `WAIT_PAY` 未取消」「无其他未决或成功尝试」三条件时，才允许重开新支付尝试**；已取消业务订单严禁沿用旧报价或重开支付。
2. **纯渠道原路退款（彻底取消线下退款）**：可退 = 实付 − 已原路退 − 在途占用。初终审严格不同人；终审锁原单校验并占额，成功时同一事务将占用转为已退，确定失败才释放，未知继续占用。**客户原路退款**与**平台分账回退退佣**使用不同 `kind`/业务号、关联同一退款号并独立查证，不将退佣失败伪装为客户退款成功或一概卡死客户退款。渠道账单若发现系统外退款先登记差错工单并暂停该单出款。
3. **分账前后混合时序与商业折扣抵扣金计算（含 `F_split = 0` 防除零硬约束）**：全部用整数分。
   - **分账时刻锁定不可变基数**：设原实付 `P`，分账前已完成原路退款 `R_pre`，则分账时刻剩余实付基数 **`P_split = P − R_pre`**（`R_pre` 已免佣，绝不进入分账后退佣计算）。若商家 `club_fee_rebate_account` 有可用商业折扣抵扣金，优先预占并核销 `D_split`，剩余实分微信现金 `C_split`，锁定分账时刻总费 **`F_split = C_split + D_split`**（全额抵免时 `C_split = 0` 并调微信全额解冻）。
   - **分账后发生一次或多次原路退款**：设 **`R_post`** 为**分账之后累计成功的原路退款额**（`0 <= R_post <= P_split`）：
     - **当 `F_split = 0` 或 `P_split = 0`**（如免佣或实付 1 分按 6% 舍入得 0 分）：客户原路退款照常办理，**累计应退费 `T_post = 0`、现金退佣为 `0`、抵扣退回为 `0`，严禁执行除以 `F_split` 运算，且不创建平台退佣 `fin_action`**；
     - **仅当 `F_split > 0` 且 `P_split > 0`**：累计应退总费 `T_post = floor((2×F_split×R_post + P_split)/(2×P_split))`，按实际锁定的 `C_split` 与 `D_split` 分栏：累计现金退佣目标 = `floor((2×T_post×C_split + F_split)/(2×F_split))`，累计抵扣退回目标 = `T_post − 累计现金退佣目标`（严格 `<= D_split`，**不使用 `F_order − C_split`，杜绝凭空算出未使用过的抵扣金**）；本次现金/抵扣退回取各自累计目标减此前已退目标；**绝不把抵扣退成现金**。
4. **明细、核对与人工工单**：`fin_action` 覆盖支付尝试、微信分账/解冻、原路退款、分账回退、达人押金缴退、达人提现与推广付款；纯内部抵扣金/推广记账走 `channel='INTERNAL'`。`fin_posting` 由服务端锁分户分配递增 `seq` 只追加不覆盖。每日按渠道账期先验对账单完整性再核三方明细，差错按账龄升级且经办/复核分离；关账后推广冲减写当前期、引用原期并统一按第 9 条四项独立核对规则校验。
5. **冲突裁决与幂等分工**：支付/关单、投诉/结算、提现/追回均以服务端条件更新裁决，同类资源按主键排序加锁；客户端请求去重另持久化请求主体/域/键/摘要及响应，同键同参读原结果、同键异参拒绝。
