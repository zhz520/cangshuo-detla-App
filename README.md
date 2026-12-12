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
- `android-app/` — 原生 Android（Kotlin + Jetpack Compose）多模块工程（当前含 UI 交互参考原型，正切换为自有后端线上数据）
- `backend/` — 后端 API 服务与 MySQL 8 数据库迁移工程（一期开发落地目录）

---

## 本地构建（Android）

Windows PowerShell 5.1 下串行编译（避免并行 Kotlin Daemon OOM）：

```powershell
Set-Location android-app
.\gradlew.bat :app:assembleDebug --no-parallel --console=plain
if ($LASTEXITCODE -eq 0) { .\gradlew.bat :app:assembleRelease --no-parallel --console=plain }
```
