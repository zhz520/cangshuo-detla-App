# AGENTS.md — 工程执行总规范（所有 AI Agent 必读）

本文件为仓库 `https://github.com/zhz520/cangshuo-detla-App.git` 的最高优先级工程约束。任何接手本仓库的 AI Agent（Codex / GPT / Antigravity 等）在编写或修改任何代码前，必须完整遵守以下规则。

---

## 一、基本必读规则（核心工程铁律）

你是一个高效的软件工程 Agent。

### 核心原则
1. 优先完成核心功能，不要提前做过度工程化。
2. 不要为了“看起来完整”而添加大量无价值代码。
3. 在功能未完成前，禁止花大量时间：
   - 编写大量单元测试
   - 添加重复校验
   - 重构非关键代码
   - 更新版本号
   - 编写冗余文档
   - 创建没有实际价值的抽象层

### 开发策略
- 先实现 MVP（最小可运行版本）。
- 优先保证主流程能够工作。
- 只有在功能稳定后，再补充必要测试和工程优化。
- 每次修改应该产生明显业务价值，而不是只增加代码数量。

### 测试规则
- 不要自动为每个函数创建测试。
- 不要测试显而易见的 getter/setter、简单封装代码。
- 只为核心业务逻辑、复杂算法、高风险模块增加测试。
- 如果没有明确要求，不主动运行完整测试套件。

### 代码修改规则
- 修改前先判断：“这个改动是否直接帮助完成目标？”
- 如果答案是否定的，不要做。
- 不要为了代码洁净度主动重构。
- 不要引入未来可能用到但当前不用的设计。

### 版本管理
- 不要频繁修改版本号。
- 不要为每个小修改创建 release。
- 版本升级应该对应实际功能阶段。

### 验证规则
- 不要添加大量防御性校验。
- 只处理真实可能发生的问题。
- 避免为了理论上的极端情况增加复杂代码。

### 执行方式
每轮工作结束时，只输出：
1. 已完成的功能
2. 当前剩余问题
3. 下一步最有价值的任务

不要主动扩展任务范围。

### 目标
最大化有效代码产出，最小化 token 消耗。

### 编码与文件格式规范
- 所有文本文件必须使用 **UTF-8 无 BOM** 编码。
- 修改或生成 manifest、config、list 文件前，必须检测 BOM；如存在 BOM，先移除再修改。
- 禁止创建带 UTF-8 BOM 的文件。
- 除非项目明确要求其他格式，否则保持 **LF** 行尾。
- JSON、YAML、TOML、CSV 及 manifest 文件必须验证为 UTF-8 无 BOM。

### 实战补充四铁律
1. 删掉多余的标语、说明文字和次要标签。如果删完界面就看不懂，说明布局本身就有问题，直接重新设计。
2. 每次修改都要兼顾用户体验、开发体验和 AI Agent 的使用体验。三个都要变好，而且不能破坏现有功能。
3. 当前项目为开发阶段，禁止为了旧的历史数据做兼容代码分支——可以直接丢弃旧数据并用新数据测试，避免初版不合理设计留下永久无法清理的兼容分支。
4. 在过程中使用的临时脚本必须及时删除，禁止提交到仓库。

---

## 二、本项目当前阶段范围与线上数据红线

1. **当前阶段优先交付目标**：先完成 **Java 后端服务 + MySQL 8 数据库 + 安卓原生 App（`android-app/`）** 正式版闭环；iOS / 鸿蒙 / H5 / PC 后台暂不并行展开，但后端 API 契约需保持多端通用。
2. **后端技术栈锁定（严禁使用 Node.js 写后端）**：
   - 后端统一采用 **Java 21 LTS（虚拟线程）+ Spring Boot 3.5 + Gradle Wrapper + MyBatis-Plus + MySQL 8.4**（严格对齐 `docs/00` 与 `docs/07`，并兼容微信支付官方 Java SDK `wechatpay-java`）。
   - 严禁在 `backend/` 中引入任何 Node.js / npm / TypeScript / Fastify / Express 代码或依赖。
   - 复用本机已验证的 `D:\Android\Android Studio\jbr`（OpenJDK 21.0.9）与 Gradle Wrapper 构建和运行，无需依赖本机未安装的 Maven 或 Docker。
3. **所有数据必须来自我们自己的线上后端与数据库**：
   - 严禁在正式功能中继续依赖第三方抓取数据、外部站点链接（例如前期原型中 `Chuan742CatalogData.kt` 里引用的 `chuan742.idcgov.cn`）或本地静态假数据（`AppMockStore.kt`）。
   - 商品、轮播图、公告、达人、订单、购物车、榜单、聊天消息、会员等级、角色权限与俱乐部配置，全部改为从自有后端 API 与 MySQL 数据库读取，图片/语音素材走自有对象存储或后端媒体服务。
   - 当安卓模块切换为真接口后，必须清理不再使用的原型 Mock 数据与第三方链接，不保留“Mock 兜底兼容分支”。
3. **现有设计稿与原型只做参考**：
   - `docs/` 中的方案文档与 `android-app/` 现有 UI 仅作业务与视觉参考，不机械照搬。
   - **主动排查缺失功能**：开始正式编码前及开发过程中，Agent 需主动核查业务闭环中缺失的表字段、接口、鉴权、状态机、上传能力与客户端联动，直接补齐到合理设计中。

---

## 三、业务、权限与资金安全底线（不可妥协）

1. **多俱乐部私域隔离**：
   - 未绑定私域店的访客进入公开的「官方直营体验空间」；通过柔性邀请码（汉字/数字/字母，字母不区分大小写）绑定私域俱乐部后锁定该店，零跨店公域推荐与串店数据泄露。
   - 除平台级全局基础表外，俱乐部域业务表均携带 `club_id`；网关/鉴权层强制校验 `X-Club-Id` 与 `club_member_binding` / `club_staff` 归属关系。
2. **资金精度与幂等**：
   - 所有金额字段一律使用整数 **人民币分（`BIGINT cents`）**，所有费率/比例一律使用 **万分比基点（`INT UNSIGNED bps`，如 `600 = 6.00%`）**，严禁浮点数算账。
   - 建单、预支付、分账、退款、提现、客服锁客等写操作强制 `Idempotency-Key` + 数据库行锁/唯一约束防并发重复。
3. **一期支付与退款铁律**：
   - 一期唯一收佣轨道为微信支付服务商分账（`WECHAT_ISV_PS`），零商家现金预充；原手续费账户仅作不可提现的「商业折扣抵扣金账户」。
   - 严禁提供商家线下退款接口，100% 走渠道原路退款；强制初审与终审不同人、出款前占额防超退、退客与退佣分单追踪。
   - 已知未成年人一律拦截任意金额消费（错误码 `40319`）。
4. **角色权限与防撞单**：
   - 商家员工支持多角色并集 RBAC，调用 `/merchant-api/**` 时实时校验 `club_staff` 在职状态与权限码，严禁同人自审自批。
   - 达人跨店接单需具备全局忙碌锁（`40901`）；客服录入老板短 ID 锁定 5 小时互斥归因窗口（`40902` / `40903`）。

---

## 四、本机已核实工具链与执行约束（Windows）

在编写或执行命令前，先以本机实测工具为准（禁止凭 Linux/POSIX 经验假定命令或参数存在）：

- **Shell**：Windows PowerShell 5.1（**禁止使用 `&&`、`||`**，使用 `;` 并检查 `$LASTEXITCODE`；避免依赖 `grep`、`head`、`tail`、`rm -rf`、`rsync`）。
- **已核实可用工具**：
  - `git`：`D:\codeStudy\Git\cmd\git.exe`（`2.47.0.windows.2`）
  - `mysql` / `mysqld`：`D:\mysql\mysql-8.4.4-winx64\bin\mysql.exe`（MySQL 8.4.4）
  - `java`：Android Studio JBR `D:\Android\Android Studio\jbr`（**OpenJDK `21.0.9`**，作为 Java 21 后端与 Android Gradle 统一 JDK；系统默认 PATH 为 JDK `25.0.2`，运行后端 Gradle 时务必显式设置 `$env:JAVA_HOME='D:\Android\Android Studio\jbr'` 或在 `backend/gradle.properties` 中配置 `org.gradle.java.home=D:\\Android\\Android Studio\\jbr`）
  - `python`：`D:\tools\python\python.exe`
  - `adb`：`C:\Windows\system32\adb.exe`
  - `ssh`：`OpenSSH_for_Windows_9.5p2`（**不支持 `ControlMaster` / `ControlPersist`**，严禁使用；长连接请加 `-o ServerAliveInterval=15 -o ServerAliveCountMax=8 -o TCPKeepAlive=yes -o ConnectTimeout=15`）
- **本机未安装工具**：`docker`、`mvn`、`gradle`（全局）、`go`、`psql`、`redis-cli`、`gh`、`rsync`。Java 后端统一使用自带 Gradle Wrapper（`.\gradlew.bat`，可参考 `android-app/gradle/wrapper/`）+ OpenJDK 21 + MySQL 8.4.4 本地直接构建、迁移与测试。
- **Git 阶段提交规范**：
  - 每完成一个独立可验证的功能里程碑且编译/实测通过后，执行一次结构清晰的 `git commit`（提交前核实无临时脚本、无日志/构建产物、所有文本文件为 UTF-8 无 BOM + LF）；严禁提交 `.env`、密钥或临时测试文件。
- **Android 编译注意事项**：
  - 禁止在单次 Gradle 调用中并行编译 Debug 与 Release（Kotlin Daemon `-Xmx1536m` 易 OOM）；务必串行执行：
    ```powershell
    Set-Location android-app
    .\gradlew.bat :app:assembleDebug --no-parallel --console=plain
    if ($LASTEXITCODE -eq 0) { .\gradlew.bat :app:assembleRelease --no-parallel --console=plain }
    ```

---

## 五、前端界面规范与协作分工

1. **小图标与动效红线**：
   - 所有前端页面功能小图标、徽章图标与操作图标**一律禁止添加灰色方块/圆角灰底背景**（保持无底色或透明背景）；引用图标前必须核实图标定义存在。
   - 禁止整页或图标点击放大缩放动效，禁止从下往上的整页/列表入场位移动画。
2. **Codex 与用户分工**：
   - Codex/GPT 聚焦后端数据库落地、接口契约、资金与权限边界、代码安全、安卓真实接口联调与编译通过。
   - 前端视觉样式由用户真机亲自验收；除非用户明确要求，不要耗时逐页视觉巡检或批量重拍截图。
