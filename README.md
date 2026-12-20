# Cangshuo Delta Club App（多俱乐部私域电竞平台）

多俱乐部私域入驻电竞服务平台，包含 **Java 21 后端 + MySQL 8 数据库**、**安卓全原生三合一 App（玩家消费 / 达人工作台 / 商家工作台）**、**平台 PC 后台** 与 **商家 PC 工作台**。

- **GitHub 仓库**：https://github.com/zhz520/cangshuo-detla-App.git
- **线上入口（V057 · 星黄体验版 ecee228）**：主站/API `https://club.idcgov.cn` · 商家 PC `https://merchant.idcgov.cn` · 平台 PC `https://admin.idcgov.cn`
- **后端与双 Web 已上线，Android 仅内测**：[体验调研与页面验收](./docs/UX_REVIEW.md) · [双后台路由与上线回执](./docs/DEPLOY_AND_UPDATE.md)
- **工程必读规范**：[AGENTS.md](./AGENTS.md)
- **开发路线与协作指南**：[VIBECODING.md](./VIBECODING.md)

---

## 仓库目录

### 核心工程
- [backend/](./backend/README.md) — Java 21 + Spring Boot 3.5 + MyBatis-Plus + Flyway（V001–V057）。另含 [SMS](./backend/SMS.md)、[PUSH](./backend/PUSH.md)、[微信支付与对账/分账](./backend/WECHAT_SETTLEMENT.md) 专题文档。
- `android-app/` — Kotlin + Jetpack Compose 多模块工程（`app` + `core:model/network/designsystem` + 5 个业务 `feature` 模块）。
- [admin-web/](./admin-web/README.md) — 平台 PC 管理后台（Vue 3 + TypeScript + Vite，A1–A15 与合规/风控/财务/目录/生命周期模块）。
- [merchant-web/](./merchant-web/README.md) — 商家 PC 工作台（Vue 3 + TypeScript + Vite，M1–M5 门店/订单/客服/商品/财务模块）。

### 文档目录（`docs/`）
- **部署与接口契约**：
  - [DEPLOY_AND_UPDATE.md](./docs/DEPLOY_AND_UPDATE.md) — 生产部署记录（V009 → V036 → V042 → V043 → V055）、宝塔/Nginx 边界与回退规范
  - [PC_MERCHANT_API.md](./docs/PC_MERCHANT_API.md) — 商家 PC 接口契约与 WebSocket 客服协议
  - [APP_OAUTH.md](./docs/APP_OAUTH.md) — V048 Android 第三方登录（微信 / QQ / Apple）与首绑手机规范
  - [LOCAL_COLLABORATION_AND_ERASURE.md](./docs/LOCAL_COLLABORATION_AND_ERASURE.md) / [LOCAL_TENANT_ERASURE.md](./docs/LOCAL_TENANT_ERASURE.md) — 订单协同、交接与本地注销演练边界
- **前期架构基线（参考）**：
  - [00_总体方案书](./docs/00_多俱乐部私域电竞App_项目总体方案书_V2.0终稿.md) · [01_数据库DDL](./docs/01_核心数据库表结构设计与服务费账本DDL.md) · [02_入驻协议](./docs/02_俱乐部入驻授权委托书与服务协议标准文本.md) · [03_一期MVP契约](./docs/03_一期MVP接口契约与三端原生工程模块拆分清单.md) · [05_PRD全量清单](./docs/05_多俱乐部私域电竞App_全量产品功能文档_PRD清单.md) · [06_页面跳转地图](./docs/06_全端页面结构与点击跳转地图.md) · [07_资金安全审查](./docs/07_资金安全与业务闭环审查.md)

---

## 本地构建与验证

### 1. Java 后端（`backend/`）
需设置 `JAVA_HOME='D:\Android\Android Studio\jbr'` 与 `MYSQL_HOME='D:\mysql\mysql-8.4.4-winx64'`，测试会自动启停随机端口隔离 MySQL 与 HTTP 实例：
```powershell
Set-Location backend
.\gradlew.bat test
```

### 2. Android App（`android-app/`）
Windows PowerShell 5.1 下串行编译（避免并行 Kotlin Daemon OOM）：
```powershell
Set-Location android-app
.\gradlew.bat :app:assembleDebug --no-parallel --console=plain
if ($LASTEXITCODE -eq 0) { .\gradlew.bat :app:assembleRelease --no-parallel --console=plain }
```

Debug 和 Release 默认直连 `https://club.idcgov.cn/`；Release 默认使用调试签名，正式上架须由发布方签名。仅本地隔离联调时给 Debug 命令加 `-PLOCAL_DEBUG=true`（独立应用 ID）并运行 `adb reverse tcp:31867 tcp:31867`。生产禁用模拟支付，详见[部署与更新](./docs/DEPLOY_AND_UPDATE.md)。

跨端契约测试（仅限全新隔离种子库，会写入锁客、订单、退款和聊天记录）：设置 `DELTA_TEST_PORT`、`DELTA_TEST_SEED` 并开启本地支付开关后执行 `.\gradlew.bat :core:network:testDebugUnitTest --tests '*ContractTest*' --no-parallel --no-configuration-cache --rerun-tasks`。

### 3. 平台 / 商家 PC Web（`admin-web/`、`merchant-web/`）
两套前端均使用 Node 22 + pnpm 10 离线缓存构建，默认仅绑定 `127.0.0.1` 代理至本机 Java 端口 `31867`（详情见各自 `README.md`）：
```powershell
pnpm run typecheck; if ($LASTEXITCODE -eq 0) { pnpm test }; if ($LASTEXITCODE -eq 0) { pnpm run build }
```
