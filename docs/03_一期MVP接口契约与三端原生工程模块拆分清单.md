# ③ 一期 MVP 接口契约与 Android / iOS / 鸿蒙三端全原生 + 同域名分链接全功能 H5 工程模块拆分清单（V3.2）

> **给老板的 3 分钟白话导读**：
> - **这份文档是给谁用的？** 这是给 **后端开发团队**、**安卓（Kotlin）/ 苹果（Swift）/ 鸿蒙（ArkTS）三个原生 App 团队** 以及 **Vue 3 前端团队（同时负责全功能手机 H5 与电脑后台）** 对接用的“技术接口与工程文件夹说明书”。
> - **老板需要关注什么？**
>   1. **四端全覆盖、体验完全一致**：后端统一给出一份标准接口清单（OpenAPI 3.1），自动生成安卓、苹果、鸿蒙与 TypeScript（H5 + 电脑后台共用）一致的数据结构。**不管是三个原生 App 还是手机 H5（同一域名下每家店不同后缀链接如 `/s/CS888`），里面都完整包含「玩家端 + 打手工作台 + 商家工作台」全套功能**，在「我的」页面一键热切换。
>   2. **每次点按钮都有三道防错锁**：请求头里的 `X-Club-Id` 相当于“店铺门牌号”（H5 额外采用“网址店铺码最高优先级 + 标签页独立隔离”，彻底防串店）；`Idempotency-Key` 相当于“防手抖连点防重单号”（连点十次付款/退款也只执行一次）；`X-Workspace-Mode` 标明当前是在玩家、打手还是商家台（后端实时查员工在职表，普通玩家抓包也进不去商家接口）。
>   3. **语音播报诚实互补、各取最优路线**：安卓走原生前台听单服务 + 五大厂商推送；苹果走前台语音 + 后台官方 APNs 定制人声；鸿蒙走原生 Push Kit + CoreSpeechKit；**手机 H5 支持亮屏常亮语音听单，锁屏/后台由微信服务号消息通知 + 高价急单短信兜底，并在顶栏引导一键打开/下载原生 App**。

---

## 第一部分：一期 MVP 全局网关契约与核心 API 清单

### 1.1 全局请求头、租户隔离与幂等规范

所有经过 `club-gateway` 的 HTTPS 请求统一遵循以下契约（后端统一输出 **OpenAPI 3.1 + JSON Schema**，自动生成 Kotlin / Swift / ArkTS / TypeScript[H5 与 PC 共用] 强类型 DTO，保证三端原生与全功能 H5 通过同一契约兼容性测试）：

| Header 名称 | 必填范围 | 示例值 | 网关校验规则 |
| --- | --- | --- | --- |
| `Authorization` | 登录后必填 | `Bearer eyJhbGci...` | 区分 `APP_USER_TOKEN`（三端原生 App 与移动端全功能 H5 共用的三合一统一令牌，调用 `/merchant-api/**` 时后端实时强校验 `club_staff` 在职状态与多角色权限码，杜绝普通玩家抓包越权）、`MERCHANT_WEB_TOKEN`、`PLATFORM_ADMIN_TOKEN` |
| `X-Club-Id` | 所有俱乐部内接口必填 | `188001002003` | 网关前置校验当前用户在 `club_member_binding`（客户端，官方体验空间允许公开访客访问）或 `club_staff`（商家工作台/PC）中归属合法，未绑定返回 `40301`；本人历史订单售后走独立只读/申请授权，不恢复店内访问 |
| `Idempotency-Key` | 所有写资金/建单/分账/退款/提现/锁客必填 | `550e8400-e29b-41d4-a716-446655440000` | 服务端按租户、操作域、调用主体、键登记请求摘要；同键异参拒绝。资金动作另以稳定业务号去重 |
| `X-Client-Type` | 全局必填 | `APP_ANDROID` / `APP_IOS` / `APP_HARMONY` / `H5_WECHAT` / `H5_BROWSER` / `MERCHANT_WEB` / `PLATFORM_WEB` | 精准区分安卓/iOS/鸿蒙原生、微信内 H5、外部浏览器 H5 与 PC Web，用于推送通道 / 服务号通知路由、音频格式分发与微信 APP / JSAPI / H5 支付调起 |
| `X-Workspace-Mode` | 移动端 App & H5 必填 | `PLAYER_MODE` / `BOOSTER_MODE` / `MERCHANT_MODE` | 标识当前移动端 App 或全功能 H5 处于玩家端、达人工作台还是商家工作台，便于审计追踪与多态路由 |
| `X-App-Version` | App & H5 必填 | `1.0.0` | 按三端原生独立版本线与 H5 构建版本号执行灰度、缓存刷新与强制更新检查 |

#### 核心标准业务错误码
- `40301 CLUB_NOT_JOINED`：尚未通过邀请码加入该私域俱乐部，拒绝访问店内资源。
- `40302 STAFF_PERMISSION_DENIED`：当前商家员工所绑定的多角色并集不包含该操作权限。
- `40203 WECHAT_PS_AUTH_BROKEN`：该俱乐部微信特约商户分账授权比例异常或低于签约费率，已自动暂停微信接新单，需店长恢复微信分账授权。
- `40318 ADULT_VERIFY_REQUIRED`：未满 18 周岁或未完成本人实名活体核验。
- `40319 MINOR_CONSUMPTION_FORBIDDEN`：已知未成年人一律禁止下单、支付（含任意小额）、赞赏、购卡与付费活动（保留历史订单查询与原路退费申诉）。
- `40905 REFUND_QUOTA_EXCEEDED`：本次退款金额超过该订单剩余可退额度（含在途退款占额冲突）或初终审为同一人被拒绝。
- `40901 PLAYER_GLOBAL_BUSY`：该达人当前正在其他签约俱乐部履约服务中（跨店防撞单拦截）。
- `40902 BOSS_LOCKED_BY_OTHER_CS`：该老板当前处于其他客服的 5 小时有效锁客窗口内，先录先得禁止覆盖。
- `40903 CS_LOCK_COOLDOWN`：您对该老板上一次锁客到期未成交，尚处于冷却期内，暂不可重复续锁。
- `40904 PROMOTER_SELF_REFERRAL`：招商推广员实名主体与所引荐俱乐部法人/超级店长一致，禁止自推套利。

---

### 1.2 八大业务域核心 API 接口清单

#### 域 1：合规引导、柔性邀请码与私域多俱乐部 CRUD（`club-tenant-service`）
| 方法 | 路径 | 端 | 功能说明 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/bootstrap` | 三端原生 & H5 | 返回隐私协议版本号、**公开可用的「官方直营体验空间」`officialExperienceClubId`**（供未绑私域店的新用户/审核员或直接打开 H5 根域名访客完整体验，无违规审核开关）及当前生效 H5 分享主域名 |
| `POST` | `/api/v1/auth/sms-login` | 全端 | 手机号短信登录/自动注册（前置滑块），返回用户 **`bossShortId`（7~8位数字短ID）**、已绑私域俱乐部列表、**可切换的达人/商家身份列表（驱动 App 与 H5「我的」页动态显示「切达人台 / 切商家工作台」）** 及 `lastActiveClubId` |
| `POST` / `GET` | `/api/v1/auth/wechat-h5-openid` & `/api/v1/h5/wechat-jssdk-config` | 微信内 H5 | 微信内打开 H5 静默换取/绑定当前用户 `openid`（供微信服务商 `JSAPI` 支付与服务号新单提醒使用），并下发当前 URL 的微信 JS-SDK 签名（供 `wx.scanQRCode` 原生扫码与自定义分享卡片使用） |
| `POST` | `/api/v1/clubs/resolve-invite` | 三端原生 & H5 | 解析 H5 专属后缀路由 `/s/{inviteCode}`、邀请码、二维码或口令（支持**汉字/数字/字母或任意组合，服务端自动去空格并转大写归一化实现字母不区分大小写**），预览或直达锁定该俱乐部 |
| `POST` | `/api/v1/my-clubs/join` | 三端原生 & H5 | **【增】** 凭有效邀请码或 H5 `/s/{inviteCode}` 专属链接绑定私域俱乐部并立即锁定为当前激活空间（自动隐去官方体验空间） |
| `GET` | `/api/v1/my-clubs` | 三端原生 & H5 | **【查】** “我的俱乐部”抽屉列表（含各店未读红点、置顶态、身份徽章） |
| `PATCH` | `/api/v1/my-clubs/{clubId}/preferences` | 三端原生 & H5 | **【改】** 切换激活俱乐部、置顶、单店免打扰、3 项贵族隐私开关 |
| `GET` / `DELETE` | `/api/v1/my-clubs/{clubId}/leave-check` & `/{clubId}` | 三端原生 & H5 | **【删】** 四重结清预检 + 退店（保留全局历史账单归档） |

#### 域 2：私域门户、达人工作台与客户端两大榜单（`club-roster-service` & `club-growth-service`）
| 方法 | 路径 | 端 | 功能说明 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/club/home` | 玩家侧 | 本店商品主会场聚合：门头、亮照、Banner、公告、飘屏（二期开启）、爆火单、分类与上架商品流 |
| `GET` | `/api/v1/club/players` | 玩家侧 | 达人 Tab 分页筛选（9s 静态语音条、空闲/跨店忙碌态、单考/明星头衔、人民币单价、付款人数） |
| `GET` | `/api/v1/club/price-sheet` | 玩家侧 | 一页全品类价目表结构化报价矩阵 |
| `GET` | `/api/v1/club/rankings` | 玩家侧 | **客户端两大私域榜单**：`type=BOSS(老板排行榜，尊重财富隐身)` / `type=PLAYER(打手排行榜，subType=ORDERS_HEAT|RATING_POPULARITY)`，支持 `DAY/WEEK/MONTH/ALL` 周期、距上一名差值与吸底我的排名 |
| `POST` | `/api/v1/player/identity-esign` | 达人台 | 达人首次 18+ 实名活体 + 签署《合规履约承诺书》SHA-256 存证 |
| `POST` | `/api/v1/player/clubs/apply` | 达人台 | 凭俱乐部「达人招募码」提交该店入驻资料与 9s 语音名片 |
| `PUT` | `/api/v1/player/duty-status` | 达人台 | 达人一键切换本店 **`ON_DUTY(上班接单)` / `OFF_DUTY(下班休息，立即停推语音与工作消息)`** 及配置定时排班表 |

#### 域 3：订单交易、一期纯微信服务商分账与纯原路退款（`club-trade-service` & `club-payment-service`）
| 方法 | 路径 | 端 | 功能说明 |
| --- | --- | --- | --- |
| `POST` | `/api/v1/orders/quote` | 玩家侧 | 实时报价（强拦截已知未成年人任意金额下单；**硬拦截未获逐端逐 SKU 审批的二期品类如尊享卡/赞赏，不止隐藏前端按钮**）+ 校验本店微信活跃配置版本与分账授权状态 |
| `POST` | `/api/v1/orders` | 玩家侧 | 创建订单（支持指定达人/自助派单/爆火单、`isUrgent` 加急标识；**按渠道确认的支付时间命中本店当时有效的 5 小时锁客单写入业绩归因**；拦截未成年人及未审批 SKU） |
| `POST` | `/api/v1/pay/prepay` | 玩家侧(App & H5) | 按原店校验报价、SKU 准入、微信活跃配置版本与收款主体（支持 `payScene = APP | WECHAT_JSAPI | H5_MWEB`，均走微信服务商分账 `WECHAT_ISV_PS`；若外部浏览器未开通 `MWEB` 权限则受控返回微信扫码/唤起微信参数），通过数据库外键强绑定 `pay_config_version` 落支付尝试指令（`cfg_verified IS NOT NULL AND cfg_verified = 1`，零商家现金预充）；返回 `paymentAttemptId`，同单未决重试返回同一尝试 |
| `GET` | `/api/v1/pay/attempts/{paymentAttemptId}`<br>（另支持 `GET /api/v1/orders/{orderId}/pay-attempt`） | 三端原生 & H5 共用只读 | **原支付尝试状态查询契约**：强校验原买家归属与订单原店 `club_id`，返回 `attemptState`（`PENDING_CONFIRM` / `PAID_CONFIRMED` / `CLOSED_UNPAID` / `FAILED_PRE_SEND`）、`orderStatus`、`canRetryPay` 与 `nextPollAfterMs`；**服务端仅当同时满足「旧尝试为 `CLOSED_UNPAID` 或 `FAILED_PRE_SEND`」「业务订单仍为 `WAIT_PAY` 未取消」「无其他未决或成功尝试」三条件时才返回 `canRetryPay=true`**；已取消订单严禁沿用原报价重付 |
| `GET` / `POST` | `/api/v1/player/hall/orders` & `/{id}/grab` | 达人台 | 本店抢单大厅 + 抢单（含反外挂验证码 + 跨店忙碌锁） |
| `POST` | `/api/v1/player/orders/{id}/teammates` | 达人台 | 协同护航组队邀请、分成、换人、进度图文上报、提交完成 |
| `POST` | `/merchant-api/v1/refunds/{id}/cs-review` | 商家台/PC | 售后两阶段第 1 步：客服初审（**系统已彻底取消商家线下退款接口，100% 仅渠道原路退款**） |
| `POST` | `/merchant-api/v1/refunds/{id}/approve-online` | 商家台/PC | 与初审严格不同人的终审人确认同一退款单，锁定剩余可退额度后按原订单配置版本发起微信原路退款；客户退款与平台分账回退退佣分单独立查证，受理不等于到账 |

#### 域 4：客服 5 小时锁客业绩系统 & 商家内部「客服业绩排行榜」（`club-trade-service` & `club-growth-service`）
| 方法 | 路径 | 端 | 功能说明 |
| --- | --- | --- | --- |
| `GET` | `/merchant-api/v1/cs-locks/lookup-boss` | 商家台/PC | 按老板数字短 ID 查询老板本店昵称与头像（**强校验该老板已入本店** + 防穷举频次限流） |
| `POST` | `/merchant-api/v1/cs-locks` | 商家台/PC | 客服录入老板 ID 锁定归因窗口（默认 5 小时；数据库唯一键强互斥先录先得 + 冷却期与同时在锁上限校验） |
| `GET` | `/merchant-api/v1/cs-locks/my-active` | 商家台/PC | 查看我当前生效中/已到期锁客列表、剩余倒计时、窗口内已成交订单数与金额 |
| `GET` | `/merchant-api/v1/rankings/cs-performance` | 商家台/PC | **商家内部独占「客服业绩排行榜」**（按净有效业绩额/成单数/5h转化率，支持日/周/月/自定义区间导出核算提成） |
| `POST` | `/merchant-api/v1/orders/{id}/cs-attribution-override` | 商家台/PC | **仅店长/授权高危角色**：人工补录或改判已支付订单的归属客服（强制写审计日志并同步冲正业绩流水） |

#### 域 5：员工多角色叠加 RBAC、上下班总闸、阶梯播报配置与全角色推送偏好（`club-tenant-service` & `club-im-service`）
| 方法 | 路径 | 端 | 功能说明 |
| --- | --- | --- | --- |
| `GET` / `POST` / `PUT` | `/merchant-api/v1/rbac/roles` | 商家台/PC | 店长查看预设模板角色、新建/编辑**自定义角色**及 6 大域细粒度权限树 |
| `POST` / `PUT` | `/merchant-api/v1/staff` & `/{staffId}/roles` | 商家台/PC | 增删员工，**给单名员工叠加分配 1 个或多个角色（权限与推送订阅范围取并集）** |
| `PUT` | `/merchant-api/v1/staff/me/duty-status` | 商家台/PC | 店长/客服/多角色员工一键切 **`ON_DUTY(上班)` / `OFF_DUTY(下班停推且退出客服队列)`** 及配置定时排班表（店长另可调 `PUT /staff/{staffId}/duty-status` 代切） |
| `GET` / `PUT` | `/merchant-api/v1/dispatch-push-policy` | 商家台/PC | **店长配置新单派发与语音播报策略**：切换 `ALL_INSTANT(全员秒推)` / `TIERED_PRIORITY(阶梯优先推送)`、配梯队与超时升级秒数、配**高价单阈值与加急单强提醒**开关 |
| `GET` / `PUT` | `/api/v1/push-preferences` & `/merchant-api/v1/push-preferences` | 全端 | **全 5 类角色个人细粒度消息推送设置**：总开关、按消息类型逐项控制（`VOICE_TTS`/`SOUND_VIBRATE`/`SILENT_BANNER`/`OFF`）、打手听单游戏与最低金额偏好、老板夜间勿扰时段、店长下班极端告警开关 |

#### 域 6：商家微信分账、商业折扣抵扣金台账 & 达人双模提现（`club-payment-service`）
| 方法 | 路径 | 端 | 功能说明 |
| --- | --- | --- | --- |
| `GET` | `/merchant-api/v1/finance/wechat-profit-sharing` | 商家台/PC | 查看微信特约商户分账授权健康状态（最大分账比例 vs 当前费率）、每笔订单分账/抵扣免佣/解冻/分账回退明细 |
| `GET` | `/merchant-api/v1/fee-rebate/account` & `/ledgers` | 商家台/PC | 查询本店**商业折扣抵扣金余额**（仅限自动免佣抵扣微信分账，零现金充值、不可提现、闭店清零）、按 `seq` 排序的不可变流水与月度开票申请 |
| `POST` | `/merchant-api/v1/withdraws/{id}/approve` | 商家台/PC | 店长/授权财务审批达人提现（模式 A 特约商户自动转账 / 模式 B 线下打款经独立核验后核销；自动状态不明时禁线下补打） |

#### 域 7：平台总控后台 —— 支付配置版本、动态费率与 9 大恒等式风控（`platform-admin-api`）
| 方法 | 路径 | 端 | 功能说明 |
| --- | --- | --- | --- |
| `PUT` | `/platform-api/v1/settings/default-fee-rate` | 平台总控 | 设置全平台默认技术服务费率（如 `600 bps = 6.00%`） |
| `PUT` | `/platform-api/v1/clubs/{clubId}/commission-policy` | 平台总控 | 配置单店收佣模式（一期固定 `WECHAT_PROFIT_SHARING_ONLY`；二期预留受监管持牌聚合分账/支付宝直付通）与自定义专属费率 |
| `POST` | `/platform-api/v1/clubs/{clubId}/wechat-ps-check` | 平台总控 | 手动/定时巡检指定俱乐部微信特约商户允许最大分账比例，异常即时暂停新单并告警 |
| `GET` | `/platform-api/v1/finance/reconciliation-report` | 平台总控 | 每日渠道对账单完整性校验 + 9 大财务、客服业绩与招商分润（统一遵循 `01` 第 9 条四项独立核对）巡检面板 |
| `GET` / `PUT` | `/platform-api/v1/settings/h5-domains` | 平台总控 | 管理 H5 分享展示主域名、已备案备用防封域名池与一键秒级热切换（固定微信支付授权域名分离，切展示域名不断在途支付） |

#### 域 8：合规一级招商推广员分级分润与战略合作伙伴终身抽佣（`club-tenant-service` & `club-payment-service`）
| 方法 | 路径 | 端 | 功能说明 |
| --- | --- | --- | --- |
| `GET` / `POST` / `PUT` | `/platform-api/v1/promoter-levels` | 平台总控 | 配置推广员等级阶梯（如普通/金牌/**战略合作伙伴**）、默认占平台实收净服务费比例、默认有效期与 `isLifetimeDefault` 终身抽佣开关 |
| `POST` / `PUT` | `/platform-api/v1/promoters/{id}/policy` | 平台总控 | 审核认证一级推广员、分配等级、**单人自定义分润比例及特批「终身抽佣」覆盖**（留审计日志） |
| `GET` / `POST` | `/platform-api/v1/promoter-settlements` & `/{id}/mark-paid` | 平台总控 | 月度分润汇总审核、核验企业发票/个税代扣/灵工完税凭证并标记公户已打款 |
| `GET` | `/api/v1/promoter/dashboard` | 推广员端(H5/App认证入口) | 查看本人推广等级（是否享终身抽佣）、专属柔性招商码与推广海报二维码、名下已入驻俱乐部流水、本月预估分润与历史月结打款记录 |
| `POST` | `/merchant-api/v1/promoter/apply` | 商家台/PC | 已入驻俱乐部一键申请成为认证一级推广员（复用主体资质，电签补充条款，获得专属招商码） |
| `PUT` | `/merchant-api/v1/promoter/store-entry-switch` | 商家台/PC | 商家推广员自主开关是否在本店客户端「我的」页展示「申请入驻 / 开一家同款俱乐部」入口（`showPromoterJoinInMine`） |
| `POST` | `/merchant-api/v1/promoter/convert-to-rebate` | 商家台/PC | 商家推广奖励默认保留为未转换应付；按 **① 商家确认申请 → ② 平台财税复核 → ③ 不可逆入账商业折扣抵扣金** 三步转换（入账后永久不可提现） |
| `POST` | `/merchant-api/v1/promoter/surplus-cashout` | 商家台/PC | 仅锁定尚未转换的应付推广费办理对公结算（强制上传「市场推广服务费」增值税发票走收支两条线）；已转抵扣金严禁提现 |
| `POST` | `/api/v1/promoter/settlements/{id}/upload-invoice` | 推广员端 | 外部企业/个体户推广员在线上传月结「市场推广服务费」增值税发票供平台公户打款核销 |

---

### 1.3 关键核心接口 JSON 载荷契约示例

#### 契约示例 A：平台总控配置俱乐部「微信分账模式 + 自定义费率」
`PUT /platform-api/v1/clubs/188001002003/commission-policy`
```json
{
  "commissionMode": "WECHAT_PROFIT_SHARING_ONLY",
  "wechatPayEnabled": true,
  "useGlobalDefaultRate": false,
  "customFeeRateBps": 600,
  "changeReason": "一期纯微信服务商分账免预充，核定技术服务费率6.00%"
}
```

#### 契约示例 B：客服录入老板数字短 ID 锁定 5 小时业绩
`POST /merchant-api/v1/cs-locks`
```json
// Request (Header 带 Idempotency-Key)
{
  "bossShortId": "6391842",
  "lockSource": "MANUAL_INPUT",
  "evidenceImageKey": "private/cs_locks/club_188001/chat_01.png"
}

// Response
{
  "code": 200,
  "data": {
    "lockId": "88902612080012",
    "bossShortId": "6391842",
    "bossClubNickname": "元少",
    "lockedAt": "2026-12-08T20:00:00+08:00",
    "expireAt": "2026-12-09T01:00:00+08:00",
    "durationMinutes": 300,
    "tip": "锁定成功！未来 5 小时内该老板在本店支付的全部订单将自动计入您的业绩"
  }
}
```

#### 契约示例 C：店长配置「阶梯优先推送 + 高价/加急强提醒」策略
`PUT /merchant-api/v1/dispatch-push-policy`
```json
{
  "dispatchMode": "TIERED_PRIORITY",
  "tiers": [
    { "tier": 1, "filter": "STAR_OR_HIGH_RATING", "waitSec": 15 },
    { "tier": 2, "filter": "ALL_QUALIFIED_ON_DUTY", "waitSec": 45 }
  ],
  "ungrabbedEscalateSec": 60,
  "highValueRemindEnabled": true,
  "highValueThresholdCents": 30000,
  "urgentRemindEnabled": true,
  "overridePlayerPrefs": ["MIN_AMOUNT_FILTER", "NON_URGENT_MUTE"],
  "voiceTemplate": "【{clubName}】有新订单，{gameName}，{amountYuan}元，点击立即抢单"
}
```

#### 契约示例 D：平台总控将推广员晋升为「战略合作伙伴（享终身抽佣）」
`PUT /platform-api/v1/promoters/77001928/policy`
```json
{
  "levelCode": "L3_STRATEGIC_PARTNER",
  "customShareOfFeeBps": 3000,
  "customIsLifetime": true,
  "changeReason": "头部电竞公会战略合作伙伴，核定占平台实收净服务费30%（6%费率下约合流水1.8%），特批终身抽佣"
}
```

#### 契约示例 E：WebSocket 新单美团式语音播报信令帧（三端原生统一消费）
```json
{
  "frameId": "f_01JEG2K8M1",
  "type": "NEW_ORDER_VOICE_BROADCAST",
  "clubId": "188001002003",
  "payload": {
    "orderId": "99202612080188",
    "orderMode": "SELF_DISPATCH",
    "clubName": "苍烁电竞",
    "gameName": "三角洲行动",
    "amountYuan": "588",
    "isHighValue": true,
    "isUrgent": false,
    "ttsText": "【苍烁电竞】高价大单提醒，三角洲行动，588元，点击立即抢单！",
    "iosApnsSound": "high_value_order_alert.caf",
    "harmonyVoiceExt": true,
    "overrideApplied": ["MIN_AMOUNT_FILTER"]
  },
  "sentAt": 1796740800123
}
```

---

## 第二部分：Android / iOS / 鸿蒙三端全原生 + 同域名分链接全功能 H5 工程架构与模块拆分清单

### 2.1 三端全原生 + 全功能移动端 H5 统一业务分层（共享同一套 OpenAPI 3.1 契约，四端均三合一热切换）

| 能力层 | Android 原生（Kotlin） | iOS 原生（Swift） | 鸿蒙 HarmonyOS NEXT（ArkTS） | 全功能移动端 H5（Vue 3 + TS） |
| --- | --- | --- | --- | --- |
| **UI 与导航** | `Jetpack Compose` + Navigation Compose（三态 BottomBar 热切换） | `SwiftUI` + NavigationStack（三态 TabView 热切换） | `ArkUI`（Stage 模型 + Navigation/Tabs 三态热切换） | `Vue 3` + `Vite` + `Vant 4` + Vue Router（`/s/:code` 分店路由 + 三态 TabBar 热切换；小图标严禁灰底色块） |
| **网络与契约** | `OkHttp` + `Retrofit` + Kotlinx Serialization + Hilt | `URLSession` + `async/await` + Codable | `@kit.NetworkKit` / `rcp` + 强类型 TS DTO | `Fetch/Axios` + `Pinia` + **与 PC 后台 100% 共用 OpenAPI 生成的 TS SDK** |
| **本地缓存与防串店隔离** | `Room`（按 `club_id` 隔离）+ DataStore | `GRDB` / `SwiftData`（按 `club_id` 隔离）+ Keychain | `@kit.ArkData`（RelationalStore RDB + Preferences） | **URL 店铺码最高优先级 + 标签页 `sessionStorage` 作用域隔离** + `IndexedDB`（按 `club_id` 分库缓存） |
| **9 秒静态语音秒播** | `ExoPlayer (Media3)` 单实例复用池 + 磁盘 LRU | `AVAudioPlayer` 单实例复用池 + 磁盘 LRU | `@kit.MediaKit (AVPlayer)` 单实例复用池 + 本地缓存 | HTML5 `AudioContext / Audio` 全局单实例互斥播放器 |
| **听单语音播报与消息触达** | 前台本地 TTS + **听单前台服务（ForegroundService）+ 华为/小米/OPPO/vivo/荣耀五大厂商推送通道** | 前台 `AVSpeechSynthesizer` + **后台 APNs `Notification Service Extension` 定制人声 `.caf`** | 前台 `@kit.CoreSpeechKit` TTS + **后台 `@kit.PushKit` 系统级推送与语音扩展通知** | **亮屏 `Screen Wake Lock` 常亮 + Web Speech/语音流播报**；锁屏/后台由**微信服务号消息通知 + 高价急单短信**兜底 + 顶栏一键唤端/引导下原生 App |
| **支付、扫码与活体合规** | 微信原生 Android SDK + 腾讯云活体 SDK | 微信原生 iOS SDK + 腾讯云活体 + `PrivacyInfo.xcprivacy` | 微信鸿蒙原生 OpenSDK + 鸿蒙活体核身 SDK | **微信服务商 `JSAPI`（微信内）/ `H5` 支付** + 腾讯云网页版 18+ 活体 + 腾讯电子签 H5 + `wx.scanQRCode`/相册扫码 |

### 2.2 标准化三端原生 + Web/H5 同仓（Monorepo）仓库目录布局

```text
esports-club-clients/
├── shared-api-spec/                        # 【单一真理源】OpenAPI 3.1 + WebSocket JSON Schema + 枚举字典（一键生成四端 DTO）
│
├── android-app/                            # 【Android 全原生工程：Kotlin + Jetpack Compose + Gradle 多模块】
│   ├── app/                                # 应用壳：隐私合规0-SDK启动锁、三态外壳(玩家5Tab/达人4Tab/商家5Tab)、推送直达路由器
│   ├── core/
│   │   ├── core-network/                   # OkHttp/Retrofit、JWT、X-Club-Id、X-Workspace-Mode、40203/40319 拦截
│   │   ├── core-club-scope/                # ActiveClubScope 切换销毁缓存、零跨店串数据
│   │   ├── core-im/                        # OkHttp WebSocket 心跳重连 + Room 按 club_id 离线消息库
│   │   ├── core-audio-tts/                 # Media3 9秒语音互斥池 + 前台听单保活服务 + Android TTS + 五大厂商推送适配
│   │   └── core-design-system/             # Compose 通用组件库（无灰底矢量图标规范、排行榜勋章、动效）
│   └── feature/
│       ├── feature-invite-gate/            # 官方直营空间引导、柔性邀请码(汉字/数字/字母不区分大小写)、扫码与多店CRUD
│       ├── feature-player-store/           # 首页商品主会场、分类价目表、达人Tab(9s语音)、纯微信分账下单收银、老板/打手双榜
│       ├── feature-booster-workbench/      # 达人工作台：18+活体、上班/下班总闸、听单语音偏好、防撞单、抢单协同提现押金
│       ├── feature-merchant-workbench/     # 商家工作台（由「我的」切入）：电签、多角色RBAC、阶梯推送、5h锁客业绩、微信分账抵扣金财务与自裂变推广
│       └── feature-push-settings/          # 全5类角色个人细粒度推送设置与老板夜间勿扰
│
├── ios-app/                                # 【iOS 全原生工程：Swift + SwiftUI + SPM 本地多模块】
│   ├── ClubApp/                            # 主工程 + NotificationServiceExtension（后台定制人声.caf）+ PrivacyInfo.xcprivacy
│   └── Packages/
│       ├── CoreNetwork/                    # URLSession async/await、统一拦截器与 40203/40319 拦截
│       ├── CoreClubScope/                  # Observable 多俱乐部作用域容器（切店清旧缓存）
│       ├── CoreIM/                         # URLSessionWebSocketTask + GRDB 按 club_id 离线存储
│       ├── CoreAudioTTS/                   # AVAudioPlayer 9s语音互斥池 + AVSpeechSynthesizer + APNs 音频映射
│       ├── FeatureInviteGate/              # 官方体验空间、柔性邀请码、AVFoundation 扫码与多店CRUD
│       ├── FeaturePlayerStore/             # 玩家端 5 Tab、老板/打手双榜、一期微信原生支付
│       ├── FeatureBoosterWorkbench/        # 达人工作台 4 Tab、上班/下班总闸与听单偏好
│       └── FeatureMerchantWorkbench/       # 商家工作台 5 Tab（由「我的」切入）：多角色RBAC、5h锁客、阶梯播报、微信分账与抵扣金财务
│
├── harmony-app/                            # 【鸿蒙全原生工程：HarmonyOS NEXT · ArkTS + ArkUI · Stage 多 HAR/HSP 模块】
│   ├── entry/                              # 主 EntryAbility + 隐私合规启动窗 + 三态工作台热切换外壳
│   ├── commons/
│   │   ├── core_network/                   # NetworkKit/rcp、JWT、X-Club-Id、X-Client-Type=APP_HARMONY
│   │   ├── core_club_scope/                # AppStorageV2/状态容器切店销毁缓存
│   │   ├── core_im/                        # WebSocket 长连接 + RelationalStore (RDB) 离线消息库
│   │   └── core_audio_tts/                 # AVPlayer 9s语音互斥池 + @kit.CoreSpeechKit TTS + @kit.PushKit 推送语音通知
│   └── features/
│       ├── feature_invite_gate/            # 官方体验空间、柔性邀请码、@kit.ScanKit 扫码与多店CRUD
│       ├── feature_player_store/           # 玩家端 5 Tab、老板/打手双榜、一期微信鸿蒙原生支付
│       ├── feature_booster_workbench/      # 达人工作台 4 Tab、上班/下班总闸与听单偏好
│       └── feature_merchant_workbench/     # 商家工作台 5 Tab（由「我的」切入）：多角色RBAC、5h锁客、阶梯播报、微信分账与抵扣金财务
│
└── web-monorepo/                           # 【Vue 3 + Vite + TypeScript 同仓工程：全功能手机 H5 + 商家 PC 后台 + 平台总控】
    ├── packages/
    │   ├── shared-ts-sdk/                  # 自动生成的 OpenAPI TS 请求层、幂等键生成器、WebSocket 客户端、金额分/元格式化
    │   └── shared-icons/                   # 统一 SVG Symbol 图标注册表（强制校验图标ID真实存在，严禁灰色方块/圆角灰底背景）
    ├── apps/
    │   ├── mobile-h5/                      # 【同域名分链接 · 三合一全功能移动端 H5（Vue 3 + Vant 4）】
    │   │   ├── router-club-guard/          # 专属链接路由守卫：/s/:inviteCode(进店)、/s/:code/recruit(招打手)、/s/:code/merchant(商家台)、/join?promo=(招商)、/(官方体验空间)；sessionStorage 标签页级防串店销毁旧缓存
    │   │   ├── core-wx-pay-bridge/         # 微信内静默 OAuth openid + 服务商 JSAPI 分账支付 + 外部浏览器 H5 支付/二维码兜底 + wx.scanQRCode
    │   │   ├── core-wake-voice/            # 亮屏 Screen Wake Lock 防息屏 + Web Speech 听单播报 + Universal Link 一键唤起/下载原生 App 横条
    │   │   ├── views-player/               # 玩家 5 Tab 全套页面（商品/价目表/9s语音/收银台/原路退款/老板&打手双榜/短ID）
    │   │   ├── views-booster/              # 打手工作台 4 Tab 全套页面（网页18+活体、上下班总闸、抢单协同换人、提现与押金缴退）
    │   │   ├── views-merchant/             # 商家工作台 5 Tab 全套页面（H5腾讯电子签、多角色RBAC、5h锁客与客服业绩榜、阶梯策略、原路退款双审、抵扣金与自裂变推广）
    │   │   └── views-promoter/             # 推广员专属工作台 PR1~PR3
    │   ├── merchant-pc-web/                # 商家 PC Web 大屏管理后台（Vue 3 + TS）
    │   └── platform-admin-web/             # 平台总控后台（含支付配置版本双人复核、H5 主备域名池热切、9大对账与差错台）
```

### 2.3 三端全原生 + 全功能 H5 五个硬性工程规范
1. **私域零串店 + 同域名分链接标签页级隔离 + 零违规审核开关**：三端原生未绑私域店或 H5 直接打开无后缀根域名均默认进入公开可用的 `officialExperienceClubId`；**H5 访问 `/s/{inviteCode}` 时以 URL 店铺参数为最高优先级，在当前标签页 `sessionStorage` 独立锁定 `X-Club-Id` 并立即销毁上一店临时购物车与报价缓存（防同一手机先后点开 A、B 两店链接串单）**；切入 `MERCHANT_MODE` 时后端对 `/merchant-api/**` 实时强鉴权。
2. **语音播报诚实分级、各取平台最优合规方案**：Android 原生听单前台服务 + 五大厂商通道；iOS 原生前台动态 TTS + 后台 APNs 预录定制人声 `.caf`；鸿蒙原生 `@kit.CoreSpeechKit` + `@kit.PushKit`；**H5 打手端提供「点击开启亮屏常亮语音听单」（`Screen Wake Lock` + Web 语音），退后台/锁屏不作虚假保活承诺，自动由微信服务号消息通知 + 高价急单短信兜底，并在大厅顶部常驻一键唤起/下载原生 App 入口**。
3. **一期纯微信服务商分账（App + JSAPI + H5 全打通）+ 零商家预充**：四端收银台一期统一走微信支付服务商分账 `WECHAT_ISV_PS`（原生 App 调微信 OpenSDK，微信内 H5 调服务商 `JSAPI`，手机外部浏览器调已获批 `H5` 支付或受控展示微信扫码/唤起微信；彻底移除无监管商家自直连支付宝），商家永无预充欠费烦恼。
4. **纯原路退款 + 未成年人一律禁消费 + 隐私合规硬锁**：四端统一取消商家线下退款入口（全部微信原路退回，初终审严格不同人）；四端对已知未成年人硬拦截任意金额下单/支付/赞赏/购卡，保留历史单查询与退费申诉；原生冷启动与 H5 首次访问未同意《隐私政策》前零初始化非必要追踪/第三方 SDK。
5. **H5 防微信连坐封域名 + 全前端小图标透明无灰底规范**：H5 采用 **「分享展示落地域名池（多备用已备案域名后台 10 秒热切）+ 固定微信支付授权域名 & API 网关域名分离」** 架构；所有前端页面（H5、App 与管理端）的功能小图标、徽章图标与操作图标**一律保持透明/无底色，严禁添加灰色方块或圆角灰底背景**，且引用 `<UiIcon>` 或 SVG symbol 前必须经构建期校验图标 ID 真实存在，杜绝空白占位。

---

## 第三部分：首发资金安全、押金缴退与异常闭环专项接口契约

> **大白话说明**：下面这张表把最容易出资金纠纷的 9 个关键环节（平台双人配收款号、支付卡住查单、退店或未成年退费、打手提现、打手缴退押金、投诉注销闭店、平台财务差错工单）单独列清了权责和防错规则。

| 调用方 | 方法及路径 | 输入及结果（含状态码大白话说明） |
|---|---|---|
| 商家财务页 | `GET /merchant-api/v1/payment-channels` | 仅返回本店微信特约商户脱敏状态、分账授权健康灯与原因；**不返回密钥或任何配置编辑表单**。 |
| 商家 | `POST /merchant-api/v1/payment-change-requests` | 仅填原因、变更类型与安全材料引用；提交申请工单供平台处理，商家不能直接改收款配置。 |
| 平台配置岗 / 独立复核岗 | `POST /platform-api/v1/clubs/{clubId}/payment-config-versions`；`POST 同路径 /{version}/activate` | A 员工提交主体、渠道、KMS 密钥引用与验证证据；**必须是另一名 B 员工复核**将 `is_verified` 置 1 并原子切换生效版本，拒绝旧版本重复激活；所有外部 `fin_action` 经数据库复合外键硬绑定已复核版本。 |
| 玩家（三端原生 & H5 共用） | `GET /api/v1/pay/attempts/{paymentAttemptId}`；`GET /api/v1/orders/{orderId}/pay-attempt` | 校验原买家归属与原订单 `club_id`（不信任 H5 浏览器当前切店缓存）；返回 `attemptState`（`PENDING_CONFIRM`[微信确认中] / `PAID_CONFIRMED`[已付成功] / `CLOSED_UNPAID`[微信确认未付已关单] / `FAILED_PRE_SEND`[发往微信前就失败未发出]）、`orderStatus`、`canRetryPay`、`nextPollAfterMs`。服务端按「旧尝试可重试（`CLOSED_UNPAID` 或 `FAILED_PRE_SEND`）+ 订单仍为 `WAIT_PAY`（待支付未取消）+ 无其他未决/成功尝试」三条件共同计算 `canRetryPay`；**已超时取消的订单必须重新下单报价，严禁沿用旧报价重付**。 |
| 玩家 / 退店历史买家 / 监护人 | `POST /api/v1/orders/{id}/refunds`；`GET /api/v1/my/refunds/{id}` | 返回 `refundId`、客户原路退款状态及可追踪进度；历史单按原买家授权（含已知未成年人历史单查询与监护人原路退费），不重开店内新消费权限。 |
| 达人（提现） | `POST /api/v1/player/withdrawals`；`GET /api/v1/player/withdrawals/{id}` | 提现金额按分、本店同名收款资料版本；服务端先冻结；处理中只查原提现号，**自动打款状态未明时严禁换线下方式重打**。 |
| 达人（押金缴退闭环） | `POST /api/v1/player/deposits/pay-prepay`；`GET /api/v1/player/deposits/{depositId}`（及 `/current`）；`POST /api/v1/player/deposits/{depositId}/refund-apply`；`POST /api/v1/player/deposits/refunds/{refundId}/cancel` | 与提现查询严格分离：按单人覆盖/全局应缴额建微信缴押单（`0` 元免押拒绝建单）并查原押金缴存单状态；无在途单/未决投诉/达人追偿欠款时幂等关联原押金支付单发起原路退押；**仅 `WAIT_AUDIT`（待审核）态允许打手撤销退押，一旦进入 `PROCESSING_ONLINE`（原路退押处理中）或 `SUCCEEDED`（已退成）严禁撤销**。 |
| 玩家 / 商家 / 平台 | `POST /api/v1/orders/{id}/complaints`；`POST /api/v1/account/delete-request`；`POST /merchant-api/v1/club/close-apply`；`POST /merchant-api/v1/products/batch` | 补齐由老 Delta 转化的必备闭环：订单投诉私有证据存取与申诉、应用商店必查账号永久注销前置清账/撤回/审批、俱乐部闭店清退流程、商品 5 项批量操作与门店媒体库无断链替换。 |
| 平台财务 | `GET /platform-api/v1/finance/exceptions`；`POST 同路径 /{id}/resolve` | 处理缺账单、系统外渠道退款、超 1 年原路窗口法定争议、达人提现后独立追偿欠款与跨月推广追回；涉及金额须不同人复核并以新冲正流水结案。 |

预支付返回 paymentAttemptId、原订单号和服务端状态。关单、回调和主动查单按原渠道/主体/版本路由，不使用当前切店头；原报文验签并比对本地交易类型、商户、App、金额、币种、交易号。状态未知返回处理中，禁止按失败重建或跨渠道付款；仅当同时满足「旧支付尝试处于 `CLOSED_UNPAID`（渠道确认未付关单）或 `FAILED_PRE_SEND`（已证实调渠道前失败从未发出）」「业务订单仍处于 `WAIT_PAY` 未取消」「无其他未决或成功尝试」三条件时，才允许重新发起新尝试（已取消业务订单严禁沿用旧报价重付）。配置变更只能引用仍归属原主体的可用凭据，轮换不要求继续使用已吊销密钥。读取资金结果校验资源归属，不以客户端提交的角色或店号代替授权。
