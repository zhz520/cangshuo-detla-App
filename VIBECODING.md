# VIBECODING.md — 正式开发协同指南与阶段交付路线

本文档用于指导用户与 GPT / Codex 高效开展 **多俱乐部私域电竞 App** 的正式编码工作。开始任何开发前，必须先阅读根目录 [AGENTS.md](./AGENTS.md)。

---

## 1. 仓库定位与目录蓝图

- **GitHub 仓库**：`https://github.com/zhz520/cangshuo-detla-App.git`
- **当前阶段范围**：**Java 21 + Spring Boot 3.5 后端服务 + MySQL 8 数据库 + 安卓原生 App（Kotlin + Jetpack Compose）**（后端严禁使用 Node.js）
- **当前目录与目标演进**：

```text
cangshuo-detla-App/
├── AGENTS.md                 # 最高优先级必读规则（工程铁律 + 业务/资金红线 + 本机工具链）
├── VIBECODING.md             # 本文档：Vibe Coding 开发节奏、缺口自查与阶段验收标准
├── README.md                 # 项目说明与快速上手
├── .gitignore                # 统一忽略构建产物、密钥、日志与本地缓存
├── docs/                     # 7 份前期方案/DDL/契约/PRD/页面地图/资金审查（仅作参考基线）
├── backend/                  # 【正式新建】后端 API 服务、MySQL 8 迁移脚本与自有线上初始化数据
├── shared-api-spec/          # 【按需新建】后端唯一真理源 OpenAPI 契约（供安卓与后续多端对齐）
└── android-app/              # 【参考原型 -> 正式改造】原生 Android 多模块工程，全面去 Mock 接真接口
```

---

## 2. 关键前提（给 GPT / Codex 的核心上下文）

1. **现有设计与原型只做参考**：
   - `docs/00` ~ `docs/07` 与 `android-app/` 现有 Compose 页面展示了前期沉淀的业务思路和交互风格，但**不是不可改动的死规定**。
   - 发现文档与实际工程冲突、字段遗漏、流程断点、过度复杂或无用装饰文案时，应直接按更合理的 MVP 方案修正并说明。
2. **100% 替换为我们自己的线上数据**：
   - 目前 `android-app/core/model/Chuan742CatalogData.kt` 和 `AppMockStore.kt` 属于原型演示数据，其中外部图片地址（`chuan742.idcgov.cn`）严禁进入正式上线代码。
   - 必须建设自有 MySQL 数据库表、自有初始化种子数据与自有媒体上传/访问接口（本地开发可走后端静态媒体路由，线上无缝切对象存储/CDN）。
3. **不留历史兼容包袱**：
   - 当前处于开发阶段，发现表结构或 DTO 设计不合理可直接重构迁移并清库重灌测试数据，禁止为了旧原型写兼容分支。
4. **先跑通主业务闭环，再按需补细节**：
   - 先打通“登录/官方体验空间/邀请码锁店 -> 浏览自有商品与达人 -> 下单/支付状态机 -> 达人抢单与履约 -> 商家订单与双人原路退款/客服 5h 锁客”主链路，避免一上来堆叠低价值边缘模块。

---

## 3. 正式开发四阶段路线（按顺序推进）

### Phase 0：快速缺口审计（Gap Audit，轻量可执行）
在写第一行正式业务代码前，先对照 `docs/` 与 `android-app/` 做一次精简自查，明确：
- `docs/01` 的 29 张表中，一期 MVP 必须立即建表落地的核心表有哪些，哪些字段或缺失表需要补齐（例如：商品 SKU、轮播图/公告表、聊天会话与消息表、达人评价/收藏/游戏名片、媒体文件表等 `01` 中尚未细化的客户端业务表）。
- `docs/03` 接口契约中，安卓端实际页面需要但尚未列出的接口有哪些（如分页商品、商品详情、购物车、公告列表/详情、个人资料修改、媒体上传、会话消息等）。
- 后端技术栈已锁定为 **Java 21 LTS（使用本机 `D:\Android\Android Studio\jbr` OpenJDK 21.0.9）+ Spring Boot 3.5 + Gradle Wrapper + MyBatis-Plus + MySQL 8.4**，直接复用已通过验证的 `backend/migrations/*.sql` 与 `backend/seeds/dev.sql`（如发现缺失表/字段可直接迭代补充），禁止引入任何 Node.js 后端代码。

### Phase 1：数据库与后端 MVP 底座（`backend/`）
- 在 `backend/migrations/` 落地可重复执行的 MySQL 8 建表脚本（UTF-8 无 BOM、LF、InnoDB、`utf8mb4_0900_ai_ci`），严格执行：
  - 业务表携带 `club_id`；金额全用 `BIGINT` 分；费率全用 `INT UNSIGNED` 基点 `bps`。
  - 资金控制表、幂等键表、双人复核约束与不可变流水约束落库。
- 提供可一键执行的自有测试种子数据脚本（官方直营体验空间 + 至少 1 个测试私域俱乐部 + 自有商品/分类/轮播/公告/达人/测试账号与角色，全部使用自有域名/后端媒体路径）。
- 完成核心基础域 API：
  - 启动引导 `/api/v1/bootstrap`、登录与签发 JWT（含 `bossShortId` 与多身份列表）、柔性邀请码解析与多俱乐部 CRUD。
  - 统一鉴权中间件（`Authorization`、`X-Club-Id`、`X-Workspace-Mode`、`Idempotency-Key`）与标准错误码（`40301`/`40302`/`40203`/`40318`/`40319`/`40901`/`40902`/`40903`/`40905`）。
  - 门店首页聚合、商品分类与多维筛选排序、商品详情、价目表、搜索、公告箱与详情、达人名录与主页、客户端排行榜。

### Phase 2：交易、支付分账、纯原路退款与三合一工作台后端
- 订单报价（含未成年人 `40319` 拦截、SKU 准入拦截）、创建订单、支付尝试（`payment_attempt`）与微信服务商分账 `WECHAT_ISV_PS` 适配层（本地联调可提供明确隔离的测试通道模拟器，严禁污染生产支付分支）。
- 两阶段纯原路退款（初审 + 异人终审 + 占额防超退 + 退客/退佣分单）、商业折扣抵扣金不可变账本。
- 达人工作台 API：上下班总闸、抢单大厅与跨店忙碌锁、履约进度上报、提现申请。
- 商家工作台 API：多角色 RBAC 管理、员工上下班、派单语音策略、客服 5 小时互斥锁客与业绩榜、商品上下架、退款初终审、达人提现审批。
- 实时消息 / 聊天室（HTTP + WebSocket）与自有媒体上传接口。

### Phase 3：安卓 App 去 Mock 接入自有线上后端（`android-app/`）
- 在 `android-app/core/` 新增网络与持久化基础设施（如 `core:network`：OkHttp + Retrofit + Kotlinx Serialization，统一注入 `Authorization`、`X-Club-Id`、`X-Workspace-Mode`、`Idempotency-Key` 与标准错误码处理；`BuildConfig.API_BASE_URL` 环境配置）。
- 将 `feature:invite-gate`、`feature:player-store`、`feature:booster-workbench`、`feature:merchant-workbench`、`feature:push-settings` 逐步从 `AppMockStore` 切换至真实 Repository / ViewModel + 后端 API。
- 清理 `Chuan742CatalogData.kt`、所有 `chuan742.idcgov.cn` 硬编码 URL 及无用本地 Mock 状态；图片/语音全部从自有后端返回 URL 加载并保留骨架加载动效。
- 保持 UI 简洁（遵循无灰底小图标、无整页/图标放大动效、无底部上浮入场动画、分离式下拉刷新、零切页闪白）。

### Phase 4：联调自检与交付
- 后端关键高风险逻辑（多租户防越权、资金分账/抵扣/原路退款防超退、幂等防重、客服 5h 互斥锁客、跨店防撞单、未成年人拦截）补齐核心验证测试。
- 串行编译安卓 Debug + Release APK 通过，验证真机/本地连后端完整主流程可跑通。

---

## 4. 阶段提交与每轮输出格式（严格对齐 `AGENTS.md`）

- **每完成一个阶段（并通过编译与核心实测）立即做一次干净的 `git commit`**（清理临时脚本与隔离测试库后提交，保持提交粒度清晰可回滚）。
- 每轮提交或答复结束后，只输出三项精简结论：
1. **已完成的功能**
2. **当前剩余问题**
3. **下一步最有价值的任务**
