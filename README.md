# Cangshuo Delta Club App（多俱乐部私域电竞平台）

私域多俱乐部入驻电竞服务平台：一期聚焦 **后端服务 + MySQL 8 数据库 + 安卓全原生三合一 App（玩家消费 / 达人工作台 / 商家工作台）**。

- **GitHub 仓库**：https://github.com/zhz520/cangshuo-detla-App.git
- **工程必读规范**：[AGENTS.md](./AGENTS.md)
- **正式开发路线与协作指南**：[VIBECODING.md](./VIBECODING.md)

---

## 仓库目录

- `AGENTS.md` — 工程铁律、业务与资金安全底线、本机 Windows 工具链核实清单
- `VIBECODING.md` — GPT / Codex 正式开发任务书、缺口自查与分阶段交付路线
- `docs/` — 前期架构方案、数据库 DDL、接口契约、PRD、页面地图与资金审查（参考基线）
  - [00_多俱乐部私域电竞App_项目总体方案书_V2.0终稿.md](./docs/00_多俱乐部私域电竞App_项目总体方案书_V2.0终稿.md)
  - [01_核心数据库表结构设计与服务费账本DDL.md](./docs/01_核心数据库表结构设计与服务费账本DDL.md)
  - [02_俱乐部入驻授权委托书与服务协议标准文本.md](./docs/02_俱乐部入驻授权委托书与服务协议标准文本.md)
  - [03_一期MVP接口契约与三端原生工程模块拆分清单.md](./docs/03_一期MVP接口契约与三端原生工程模块拆分清单.md)
  - [05_多俱乐部私域电竞App_全量产品功能文档_PRD清单.md](./docs/05_多俱乐部私域电竞App_全量产品功能文档_PRD清单.md)
  - [06_全端页面结构与点击跳转地图.md](./docs/06_全端页面结构与点击跳转地图.md)
  - [07_资金安全与业务闭环审查.md](./docs/07_资金安全与业务闭环审查.md)
- `android-app/` — Kotlin + Jetpack Compose，五个业务模块共用 `core:network`。
- [backend/](./backend/README.md) — Java 21 服务、MySQL 8.4 迁移、开发账号和启动配置。

---

## 本地构建（Android）

Windows PowerShell 5.1 下串行编译（避免并行 Kotlin Daemon OOM）：

```powershell
Set-Location android-app
.\gradlew.bat :app:assembleDebug --no-parallel --console=plain
if ($LASTEXITCODE -eq 0) { .\gradlew.bat :app:assembleRelease --no-parallel --console=plain }
```

Debug 和 Release 默认直连 `https://club.idcgov.cn/`；Release 默认未签名，须由发布方签名。仅本地隔离联调时给 Debug 命令加 `-PLOCAL_DEBUG=true`（独立应用 ID）并运行 `adb reverse tcp:31867 tcp:31867`。生产禁用模拟支付。详见[部署与更新](docs/DEPLOY_AND_UPDATE.md)。

仅在全新隔离种子库运行跨端契约测试：设置 `DELTA_TEST_PORT` 为本地后端端口、`DELTA_TEST_SEED` 为该库的种子口令，打开本地支付开关后执行 `.\gradlew.bat :core:network:testDebugUnitTest --tests '*ContractTest*' --no-parallel --no-configuration-cache --rerun-tasks`。测试会写入锁客、订单、退款和聊天记录。
