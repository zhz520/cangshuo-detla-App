# Club 服务部署与更新

## 双 PC 后台 Art Design Pro 交互升级｜2026-12-20 07:37:38 UTC

仅发布平台总控（`https://admin.idcgov.cn`）与商家工作台（`https://merchant.idcgov.cn`）静态站点，源码提交 `99340ee2d1f6e71170e4722b55551b8fa69510dc`（基线 `ecee228`）。后端 JAR、数据库 V057、Nginx 配置、SSL 证书及主站均未改动、未重启服务；无新迁移、无 OTA 或强更。

- 发布前备份 `/www/backup/club-deploy/20261220T073737Z-web-99340ee`，含原双站完整静态目录与 `SHA256SUMS`（校验通过，摘要 `432f5c903443d6b06708127e4b852b4a62d0304115d94e5093e80b3429da8515`）。两站按站点原子交换静态目录并保留旧指纹 `assets/` 资源，权限 `root:root`（目录 `0755` / 文件 `0644`），未修改账号、权限或业务数据。
- 公网 HTTPS 验收通过：双站入口 HTML 及首屏入口 JS/CSS 逐字节 SHA-256 与本次构建产物完全一致；匿名受保护接口拒绝、跨站接口返回 404；主站 `bootstrap` 与 `club/home` 正常返回 200；源站 `nginx -t` 通过，`cangshuo-club-api` 与 `certbot.timer` 均 `active`。离线验证：`admin-web` 单测 `84/84` + `typecheck` + `build`，`merchant-web` 单测 `55/55` + `typecheck` + `build`。
- 回退边界：若仅静态站异常，直接从 `/www/backup/club-deploy/20261220T073737Z-web-99340ee` 原子回切对应站点目录，保留新旧指纹 `assets/` 资源，不重启后端、不触碰数据库或 Nginx 配置。

| 制品 / 回执 | SHA-256 |
| --- | --- |
| 平台 Web 归档（91 文件） | `73c73a02380fd584b6e9371b0567c7f593b75eb7f60a183c40ddf2075df7e88b` |
| 平台入口 `index.html`（公网实测一致） | `fd786c4a05a55cec24dcb6014c4a65885f1718d381eb0a1ea1360b0a8c6c889b` |
| 平台站上线后完整清单（459 文件） | `988f9e6919f959b67fd5b325db0143888352dc016a0582de8faddffd133c2d3e` |
| 商家 Web 归档（57 文件） | `1123463c7cb159ea1cb74191a6b1602255598c99baae8420898448791d16bd3a` |
| 商家入口 `index.html`（公网实测一致） | `559938ac29250a572d0417438815fd7f2fa29cdd0e22ce4046f4ae64b5bf81fe` |
| 商家站上线后完整清单（252 文件） | `4ad5d2bd0bec4011dc3f8df19f8b6ae500aa5409aaaa7efbefb78711b57aec25` |
| 切换前双站备份 `SHA256SUMS` | `432f5c903443d6b06708127e4b852b4a62d0304115d94e5093e80b3429da8515` |

## 星黄体验版｜2026-12-20 04:49:32 UTC

当前生产源码 `ecee228`（基线 `0bd614d`），已上线 Java 后端、平台总控和商家工作台。V057 不变；无新迁移、无 Nginx 配置修改、无 OTA 或强更。Android 1.0.0 仍为内测包。

- 后端 JAR 与旧包仅 MediaController.class 内容不同。新增上传的官方体验站头像改走店内媒体路径，不再写入公开静态目录，不追溯改写既有文件。双 Web 使用本地 Art Design Pro 适配组件和加载动效，按站点原子交换目录，保留旧指纹资源。
- 切换前在线备份 `/www/backup/club-deploy/20261220T044904Z-star-ecee228`，含前版 JAR、双站、配置、媒体及单事务数据库快照，16 项校验通过。非停写快照，未做异库恢复。清单摘要 `ce4ae5144fff7b55ebed591cff5fa000160f9753da2a29058b1c4e33881bfee2`。异常先保全当前数据与日志，经批准按同结构回退流程恢复匹配制品；不回灌生产库或媒体，注意旧版公开头像路径风险。
- 生产 MySQL 8.0.46，切换前后 57/57 份迁移脚本与 Flyway 成功记录及校验值一致；208 表、13 视图、319 触发器、1 例程。重启命令至首次探测启动接口就绪约 10.8 秒。04:51:14 UTC 复核原进程正常，异常重启 0，JAR、两站清单、代理配置、备份校验通过。
- 切换前后源站均 38/38，Windows 公网 36/36：三站 TLS、入口资源、CSP、缓存、官方目录 107 商品 / 94 达人、媒体 200/304、匿名与错站拒绝。公网经既有 Windows 代理访问命名 HTTPS，不代表直连或 HTTP/2 验证。生产不做账号登录、资料上传、下单或支付；登录和头像回读证据来自隔离联调。

| 制品 / 回执 | SHA-256 |
| --- | --- |
| 后端 JAR | `365108cff39e82cd203842fa566db92e696fb34114bfb031b8691b3ee3cc0204` |
| 平台站完整清单（393 文件） | `cce47a4015bef94020fbaf437a029f7227d0bcdb12d9aebedba49646f555cd83` |
| 商家站完整清单（208 文件） | `564a9f3da52e884bffdd04cc8cf02fea09df20cef9dd999ba8483b70722959d0` |
| 发布制品清单 | `9d597b8eaa77feae8a6a5933cfebffaa1ddab6cc6316d34bfd9579d8bfd947f8` |
| 源站验收 | `6371839242dcdcb23a93f4494d665926fee13c31cb537487dd1049ab44bb5b74` |
| 发布终态 | `50d7533ccf5a76cd48260db7bea3b6602e6ba8f8232cb26762152b4c1d1e402f` |
| Windows 公网验收 | `ca93c2be77ee571df4ac9b2d0b800e63c96dc4693e6bafec56fbe6f068ba9b99` |

## 历史部署：商业体验版｜基于 V057（ccf896f）

当时生产源码 `0bd614d`，数据库仍为 V057。未新增迁移，未更改 V001–V057、种子、数据库权限或支付网关。文末为前一版上线记录。

| 站点 | 独立精确 GET | 业务授权与口径 |
| --- | --- | --- |
| admin | `/platform-api/v1/ops/manage/analytics` | A1.read；只有同时具备 A5.read 才返回成功现金分账。平台新增注册、私域付款、客服锁客及转化、俱乐部排行 |
| merchant | `/merchant-api/v1/reports/analytics` | 私域在职、orders.read、当前店；门店新增绑定、付款及商品排行，无平台指标 |

两个接口只收一个 `days=7` 或 `days=30`。按上海自然日含今天；GMV 为已确认付款总额，未扣退款，不是可提现余额。商家原有邀请码列表的转化字段仅对同时具备目录和订单读权的私域网页员工开放。所有静态依赖随两站独立构建，不放开 CDN。

### 生产回执｜2026-12-19 16:12:26 UTC

- 已授权发布源码 `0bd614dcb6db63c238add5f37ed88298b2f78d1f` 的 Java 后端与双 Web。按站点各新增上表一条精确 GET 规则，未扩展通配转发。切换前后 `nginx -t` 通过；主站、共享主配置、两站扩展配置、服务单元及 drop-in 摘要不变，三站 TLS 证书与上次回执相符。
- 切换前在线备份 `/www/backup/club-deploy/20261219T161157Z-ux-0bd614d`（含旧 JAR、两站静态目录和配置、服务配置、媒体、单事务数据库快照），16 项摘要及 gzip 完整性通过。不是停写快照，未做异库恢复。清单 SHA-256 `7e7566b0ab872481ae657b33c76e09bbb0d0c1c74a8f0495d9a010a64131849b`；库压缩包 `b5a108d1ebc34affb335f91b33781c7586b9ba81f310d9f8e5e4ce2b779e025f`。
- 生产 MySQL 8.0.46；旧、新 JAR 的 57 份 SQL 内容完全一致，切换前后全部对应生产 Flyway 成功记录和校验值。结构计数未变：208 表、13 视图、319 触发器、1 例程。服务重启命令至首次观测启动接口就绪约 10.9 秒，不代表精确停机时长。随后逐站原子交换静态目录并保留旧指纹资源。16:13:48 UTC 复核服务正常、无异常重启。
- 源站上线前 26/26，上线后源站、Windows 公网各 36/36。双站入口与 JS/CSS 摘要、CSP、媒体 200/304、官方目录 107 商品及 94 达人通过。两个报表周期匿名均为 401 且禁止缓存，错站、重复及额外参数均 404；另在源站验证 HEAD 均 405。公网使用既有 Windows 代理访问命名 HTTPS（HTTP/1.1），未验证直连或 HTTP/2。
- 生产只做匿名只读检查，未使用业务账号、未制造交易。登录态、报表和权限的联调证据来自隔离环境，不代表生产账号验收。未公开分发 Android 内部签名包，未开启 OTA 或强更。

| 制品 / 回执 | SHA-256 |
| --- | --- |
| 后端 JAR | `4f5ee0770c3fe607a94af003ea008576fd5479dd928a3dcfa412e1398ac4277e` |
| 平台站完整清单（305 文件） | `07386a1f879fa5ef95167e104b759f1ea0be82a5191a6dc2494ab006f8a4a59e` |
| 商家站完整清单（156 文件） | `ed495b50d72c01219c7880612df051e6fca2adc6dcaa105df4fe1318e28105a5` |
| 平台站代理配置 | `315ae7d7ef61057b71c7daa65fcc28d729cdd6dca9f2a7a8951d55d9c7f86f4b` |
| 商家站代理配置 | `6a8649042b56b52f8cd0919401841f2b5138c99a68b7ce8eeafd71842e079fad` |
| 发布制品清单 | `d82487752909189747537747defec47ad0adf463f905f4c3aa1bb6723bcc74ee` |
| 源站验收 | `a598e33cedeefc5af90d95ed430dd70d2bf2e28f5a760f69cd6245d53c9996dc` |
| 发布终态 | `ae27453f8f0d174da393f1283ea2ac14c3d6f05e99eb01e6bae5c640cfb94a6e` |
| Windows 公网验收 | `1362e2fb76338bcb5af3e115afb4b50a9ee32a0d8d0b1e9a9d4690b888932b4b` |

### 验收范围与回退条件

1. 先比对现网两站精确路由；仅按需补上表路径。主站、其他站点、通配规则、证书和共享配置不动。保全 V057 JAR、双站静态目录、两份配置及哈希；核对 Flyway 57/57。沿用相邻只读路由同源、Cookie 白名单、请求头、真实 IP、限流、禁止缓存及 CSP，配置检查通过后才重载。
2. 验证未登录、错站、非 GET、重复/额外参数被拒；A1 无 A5 时响应和导出均不含分账。商家错店、停职、演示店无法读私域报表。验证切店/登出清空旧图表、Cookie 重启恢复及撤销、客服取票与会话。不要为验收在生产构造订单或产生资金流水。
3. 同时核对两个周期、零交易日、跨上海零点和退款前金额，核对邀请码去重口径。复核财务巡检、A4 双控、V055 停单清偿、App 刷新令牌轮换及门禁。失败时停止切换；保全现库与日志，经批准成套恢复匹配 V057 的两站规则、静态目录和 JAR，不回灌数据库。

## 历史部署（2026-12-18 UTC，V056，后端与双 PC Web）

生产制品对应 `e647dc21a0f1ff868ee08cfd5f6d44b43f8931f2`，V001–V055 历史 SQL 未改。Java 21 业务进程仍以原账号运行，不在启动时迁移数据库；未更改原账号的数据库授权。

| 制品、线上文件清单或回执 | SHA-256 |
| --- | --- |
| 后端 JAR（34,509,795 字节） | `1eda666f92b33b10587c46e3e9133cb70cded608c6da7028ea253ae87231be1e` |
| 平台 Web 归档（55 文件） | `db53edf0c36912be7700f6b715eba8f47aa8c727003802f9330a18cb59ef4554` |
| 商家 Web 归档（34 文件） | `7873c488d7d8df564c568f6377c662f919572ceed899baca26dc371eccfebd86` |
| 平台线上完整清单（152 文件） | `0f56acb06f76d96856d61f0d0fe49d456c50f241fd9997d2cc38a59d40c36d01` |
| 商家线上完整清单（78 文件） | `db828189276cc6f376bb7a55b56e418004d37ed561cadc8c5c4f5f3489cfbc91` |
| 停写备份压缩库 | `d87633f0bdc8fe5223be3696c7ab53032abc2cc9f7cc33e6326c7a511f5e67be` |
| 停写备份清单（不含清单自身） | `57aee91f3f586afe83d67783f5328b001d71186f6a0f87e4221611a71e5ffa75` |
| 新停写备份独立恢复回执 | `6b978e61f475753edbbe9d13db11c30a4864a73136fb17fc453adcb01afa5700` |
| Windows 三站 HTTPS 独立验收回执 | `62ab85a7c490ad9487ce14dc9c933a5addd0b23fdaa6d79cf4da751520124eba` |
| 切换日志 | `1939ee47e108d11929ed5965869ab814c237c26ffae99735a64338b6061ae807` |

- 易混淆的两份备份：先用生产在线一致性快照在隔离 MySQL 8.0.46 试迁 V055→V056，并独立恢复 V055；它不是停写回退备份。正式停写备份在 `/www/backup/club-deploy/20261218T093823Z-v056-stop-e647dc2/`。09:38:22 UTC 连续确认 31867 无监听、目标库非维护连接归零。压缩库通过 `gzip -t` 与 SHA-256 校验，并以 `mysql --comments` 独立恢复本次新备份，Flyway 55/55 验证通过后才改生产结构。导出保留触发器、例程和二进制字段；备份含旧 JAR、媒体、运行配置和受影响站点的配置及静态前像。
- 独立 Flyway 仅对 `cangshuo_club` 执行 V056，`validate` 56/56。生产为 204 基表、13 视图、317 触发器、1 存储过程、400 外键、697 项外键列映射；原有 200 张业务表的行摘要在启动前未变，无孤儿引用、跨库引用或排序规则冲突。
- 09:40:07 UTC 后端健康，距停写确认约 105 秒；09:40:11 UTC 完成三站源站验收。平台/商家目录按站点原子替换，保留旧的带指纹静态资源供已打开页面继续使用。仅更新站点 9 独立 `delta-pc.conf`（SHA-256 `173ae0db0731333fc0d28c837fa2451dbd7fc180611604873d0cfbe7f1721c80`）；五条平台管理 GET 精确放行，不增加跨站或通配路径。站点 7/8 配置、宝塔和证书结构无改动，`nginx -t` 通过，业务与 `certbot.timer` 均为 active。
- 源站以受信证书与域名校验三站 HTTPS。主站引导/首页 HTTP 200、107 商品/94 达人，媒体 HTTP/2 200/304 且与备份内容摘要一致；两套 PC 首页及入口 JS/CSS 按制品核验。未登录本域接口返回 401，跨站路径返回 404，无票据商家 WebSocket 返回 403。此项是匿名验证，不等于登录后的 CRUD 或私域报价 `40203` 实测。
- 独立 Windows 复测走既有代理的常规域名 HTTPS，验证证书链、域名和三张叶证书，与源站一致；复测三站入口、平台/商家入口资源、匿名拒绝及媒体 200/304（该 Windows 客户端为 HTTP/1.1；源站另验 HTTP/2）。公网 DoH 三域名 A 记录均为 `154.201.90.33`，Windows 本机 DNS 为代理合成地址，不将该结果记为公网直连；维护 SSH 另经物理网卡直连。
- 2026-12-18 源站 TLS 叶证书 SHA-256：`club.idcgov.cn` `b822e2648d5e6550bedb6615aac9d807ad770d5d33399ea15a2111e8c7fd43bf`；`admin.idcgov.cn` `9a4586f8c13bcab714f4a04b14d45219472a406909cd57a1646bd951d74685e5`；`merchant.idcgov.cn` `64a49eba69ab185435fce4d113ddcf052af74fa64bcd9679100a02897b1f4dac`。
- 平台首户在本次切换前已由离线流程升为 `SUPER_ADMIN` 并有审计；本次未修改该首户、任何账号、角色或 App 绑定，未新增或重置账号。真实支付、分账、退款、提现和外部通道仍关闭，V055 的 A2 外部证明、A3 真实停单/A5 真实冲正/A15 实际结清边界不变。OTA、强制更新及 L2 原生热修未激活；不把本次后端/Web 上线记为正式 APK 发布。
- 09:39:55 UTC 记录新版启动意图起，即视为可能已有业务写入。异常先停写、保全现库、媒体及自最初停写坐标开始的原生 binlog，核对增量后优先向前修复；需要回退时必须先在隔离实例演练对应回放与对账，不能把旧快照直接覆盖在线库、只换旧 JAR 或恢复共享宝塔配置。仅 Web 故障先隔离该站，保留旧根和新旧指纹资源，不能连带回退数据库。

## 历史部署：V055（2026-12-17 UTC，仅常规运营）

### 制品与真实库试迁

生产运行提交 `2da8edb3d70944938ce50dc18572d94b1fa93ee2` 对应的制品，历史迁移 V001–V043 未改。两套 Web 归档只含入口和指纹资源，部署前独立解包并逐文件校验。

| 制品或回执 | SHA-256 |
| --- | --- |
| 后端 JAR（34,475,310 字节） | `022f48292caac29b4ba4326ed98ebff7366a78ffd025d19dc9f91adb024e14cf` |
| 平台 Web 归档（49 文件） | `28a3630f40626cad353dbcd870ad5e312dcbed22a60c16f8bea7ed7b7cc06a57` |
| 商家 Web 归档（34 文件） | `a06d50b591ed49049614971a9034dbc26bc153df1814d9d8bf7e214ab2534048` |
| 停写备份清单（不含清单自身） | `1f5598df42f9d4186bcdffa39efd08029ac044875d1432fafd2f74f6c8728a5b` |
| 同 SQL_MODE 隔离复演回执 | `f888e248545cb1f39fd4e27b58b88f18af45400f9370129d3cacd824e290a5ba` |
| 正式切换回执 | `7037199603e080d2b396fe3918405de49d177095e7a82ad3fa39c8c8703e6cbf` |

- 用生产 V043 真实快照在 MySQL 8.0.46 隔离实例试迁 V043→V055，并独立恢复 V043。生产 `SQL_MODE` 是 `STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION`，初次隔离实例默认多四项。以生产实际会话模式进行独立复演，核实原差异仅来自 SQL_MODE；未修改生产 MySQL 全局模式，也未在生产重复迁移。
- 导出保留 `--triggers --routines`，独立恢复用 `mysql --comments` 保留 SQL 中的版本条件注释。恢复后核对 Flyway、例程定义、触发器及外键，不能只核对表行数。

### 停写、切换与验收

- 首轮停服后恢复原 V043 服务，不计为 V055 上线。第二轮于 14:17:51 UTC 请求停服，核实 `127.0.0.1:31867` 无监听及目标库/业务账号非维护连接归零；停写全量备份目录为 `/www/backup/club-deploy/20261217T141745Z-v055-stop/`。压缩库与 SHA-256 清单通过核验。应用绑定端口前完成 SQL_MODE 复演比对，此前无新版应用写入。
- 独立 Flyway 执行 V044–V055，`validate` 55/55。生产为 201 基表、13 视图、317 触发器、1 存储过程、400 外键、697 项外键列映射；无孤儿引用、跨库引用或排序规则冲突。未更改应用数据库授权，也未设置生产停单执行身份。14:30:51 UTC 引导和首页返回 200；后端运行 Java 21，`SPRING_FLYWAY_ENABLED=false`。14:30:56 UTC 两个 PC 站静态发布完成。仅更新目标站点独立配置；宝塔、站点 7 和证书边界维持原样。
- Windows 经现有代理以系统信任链和域名验证独立复测三站 HTTPS 200；公网 DoH 独立解析与目标一致。平台和商家公网入口与制品相符，抽验 JS/CSS 字节摘要 4/4，主站仍有 107 商品、94 达人，公开媒体 HTTP/2 200/304。未登录、跨站路由及无票据 WebSocket 均按边界拒绝。Windows 直连 DNS 返回代理的合成地址，本轮不把该路径记为公网直连验收。

### 上线范围与回退边界

- 本次仅放行常规运营。A2 外部证明终审、A3 真实停单与清偿、A5 真实资金冲正、A15 真实结清或银行付款未开放。支付、分账、原路退款及其它真实外部 Provider 保持关闭，安卓强更未开启。未做生产登录后的 CRUD 或实测私域报价 `40203`；不能用本地演练替代这两项。
- 现有独立平台首户未升 `SUPER_ADMIN`，未重置或新建账号。后续由所有者在可信的服务器本机维护会话中，按 [OfflinePlatformAdmin](../backend/src/main/java/cn/cangshuo/delta/OfflinePlatformAdmin.java) 内建 `offline-promote-platform-super-admin` 路径核对备份、目标首户和当期授权，完成后复核审计及退出旧会话。不通过网页绕开离线校验，不改既有口令或资金双审权限。
- MySQL DDL 会隐式提交，不能指望事务或 Flyway 自动撤销。自开始尝试启动新版服务起，即按可能已有写入处理；异常先停写并保全原生 binlog、当前库、媒体及相关制品，核对实际增量，优先向前修复。真需回退时，只按验证过的同一停写点成套恢复并处理增量，不盲覆数据库、不单切旧 JAR、不恢复共享宝塔配置。

## 历史部署：V043（2026-12-15 UTC）

生产后端为 V043。主站 https://club.idcgov.cn 保留原服务，商家站 https://merchant.idcgov.cn 制品未改，平台站 https://admin.idcgov.cn 已更新 V043 静态制品。以下为切换、恢复、公网复测和生产首户验收记录。

### 制品和真实库试迁

- 制品来自 `838be15b65750e480ff4c8c0ed0e9f93e7a8180c`，生产后端 JAR 为 34,125,828 字节；V001–V042 的历史迁移未修改。发布使用已审核的固定 SHA-256 核验制品，不以制品旁的可变回执作为信任来源。
- 本地 MySQL 8.4.4 在 `utf8mb4_general_ci` 和 `utf8mb4_0900_ai_ci` 两种默认排序规则下，分别通过全量 43/43、带数据 V042→V043、独立异库恢复 V042 及元数据与全表数据比对。后端 70 套件共 250/250，失败、错误和跳过均为 0；签名核验的伙伴、推广扣罚财务巡检各 9/9。平台 Web 离线构建、类型检查、40/40 单测和隔离 Chromium 实际登录、16/16 页面读取、仅保存未发布说明草稿、退出及旧令牌失效通过。这些是本地验收，不是生产登录结果。
- 以生产 V042 真实快照在原生 MySQL 8.0.46 的两个隔离实例完成试迁与独立恢复。试迁为 Flyway 43/43、168 基表、3 视图、202 触发器及 321 外键，无孤儿引用或排序冲突；165 个原业务表的旧列数据及 197 个原触发器匹配。另一实例独立恢复 V042 为 42/42、166 基表、3 视图、197 触发器及 320 外键，原行和元数据匹配。实际候选 JAR 的离线首户命令仅在隔离库验证首次创建及重复拒绝，不借用 App 或商家身份。试迁目录 `/www/backup/club-deploy/v043-rehearsal-20261215T114407Z/`。

### 生产停写、迁移与恢复

- 直接停止 `cangshuo-club-api.service`，核对原进程正常关闭、`127.0.0.1:31867` 无监听，连接生产账号或生产库的非维护连接为 0。没有新增 Nginx 隔离规则。独立 Flyway 于 12:05:47 核验 V042。停写全量备份为 `/www/backup/club-deploy/20261215T120556Z-v043-stop/`，包含业务库及触发器、247 个媒体文件、原 JAR、运行配置和 systemd、宝塔 Nginx 备份；压缩库与真实试迁快照字节一致。`gzip -t` 和严格的 330 项 SHA-256 清单（不包含清单自身）均通过。停写备份的 binlog 位点为 `mysql-bin.000009:5815743`。
- 12:06:20 独立迁移任务仅将 `cangshuo_club` 从 V042 升至 V043，12:06:25 独立 validate 43/43。核验为 168 基表、3 视图、202 触发器、321 外键。未改历史 SQL、未执行 `clean`，未给应用运行账号增加 DDL 权限或调整 MySQL 全局设置。
- 初次启动一度通过引导与首页健康检查，随后因生效配置未通过安全检查而短暂停止；12:06:41 已再次核验服务停止、端口无监听、非维护连接归零。原因是原服务没有设置 Flyway 开关，候选默认开启；应用进程启动时进行了 Flyway 校验，已处于最新版，没有再执行迁移。
- 先将首次可能开放公网至再次停写的连续原生 binlog 区间保存在 `/www/backup/club-deploy/20261215T120641Z-v043-incident/`，并完成 V043 的当时库和媒体快照及独立校验。在这段已验证区间，起止位点均为 `mysql-bin.000009:5821595`，未记录 binlog 事件。该结论只覆盖这个区间，不延伸到恢复上线后的写入；保留原始区间用于恢复判定，不将原始日志纳入文档或版本库。
- 恢复只新增当前服务的 `/etc/systemd/system/cangshuo-club-api.service.d/60-offline-flyway-boundary.conf`，设置 `SPRING_FLYWAY_ENABLED=false`；未改原 unit、原运行配置、数据库或 grants，未改动 Nginx，也未恢复旧库或旧 JAR。先于 12:15:02 独立 validate V043 43/43（仅校验），到 12:15:18 回环和主站 HTTPS 引导返回 200，首页检查及生效安全策略检查通过。恢复前后取证均为 `mysql-bin.000009:5836323`，这一经核验区间未记录 binlog 事件；与前次暂停的零事件区间分别记录，均不延伸到后续写入。目标进程使用原运行账号、`prod` 和已生效的 Flyway 关闭设置，没有应用内 Flyway 启动记录，校验时 `NRestarts=0`。原运行配置、宝塔与证书路径不变，真实外部服务及安卓强更保持关闭边界。

### 平台静态发布与三站公网复测

- 仅更新宝塔站 9（https://admin.idcgov.cn）的静态制品。发布前备份原 37 个文件至 `/www/backup/club-deploy/20261215T121625Z-admin-v043/`。先校验并上架新指纹资源，再原子切换入口；保留 36 个旧指纹资源，没有更新商家站制品或编辑任一站 Nginx 配置。
- Windows 直连复测新版本 37 文件和保留的 36 个旧资源，按并集 63 个公网 HTTPS URL，63/63 字节摘要一致。平台入口 `index.html` 的公网原始字节摘要与制品相同，入口 `no-store`、`Referrer-Policy: strict-origin`，指纹资源 `immutable`。两 PC 站 JS/CSS 均为 HTTP 200，不存在的指纹资源均为 404。
- 三站 HTTPS 均为 200。主站旧版 Android 引导和首页的 HTTP 与业务码均为 200，核实 107 件唯一商品、94 名达人。商家和平台受保护 API 未登录均为 HTTP 401 / `40100`，相互跨站调用不开放的 API 均为 404；平台公开注册和引导初始化路由在标准请求头下均为 404。这是公网未登录检查，首户后的只读验收单列。
- 宝塔面板和任务服务运行，`nginx -t` 通过，目标后端和 `certbot.timer` active；未修改其他站点或证书。真实支付、分账和退款、短信、推送、实名与电子签仍关闭，安卓强制更新保持关闭，应用运行账号的授权未变。

### 生产平台首户

- 初始化前在原生 MySQL 8.0.46 完成 `20261215T123956Z-v043-before-first-admin` 专用备份，核验范围为 8 个目标表和 16 个触发器，不作为生产全库回退点。审查通过后，准入仅比对目标库这八表的原始数据、DDL、触发器和一次性闸门与当次新备份一致，不读取其他库。真正创建仍由 JAR 内单例事务锁定闸门并检查既有账号，防止重复生成。
- 生产首名独立平台管理员已创建；历史治理绑定为空，未关联 App 或商家人员。独立核验了闸门已消费和创建审计已落库。实际四个角色是 `OPERATIONS_READER`、`FINANCE_READER`、`AUDITOR`、`BASIC_ADMIN_DRAFT`，仅有对应读取权限及独立的发布说明草稿权限，不获发布、提权或高风险审批权限；既有角色和权限边界不变。
- 首轮 HTTPS 实测登录、会话身份读取、A1 大盘及 A3 俱乐部列表通过。A5 查账请求误用官方演示店上下文返回 HTTP 404，因此没有通过首轮财务只读验收；随后安全登出，旧会话已撤销。除初始化的首户、闸门和审计以及登录登出的技术状态外，本轮无业务或资金写入。

- 复测沿用同一账号和原凭据，未重启服务、未再次初始化或重发密码。修正 A5 查询至经授权的非演示目标后，HTTPS 登录、会话身份读取和八项核心只读 GET 均通过，含财务读取。退出接口确认撤销；使用同一旧令牌复查返回 HTTP 401 / `40100`，本次复测会话已撤销。没有新增业务或资金写入。
- 通过上述检查后，原加密凭据按不覆盖方式原子交付，私密查看组件已安装。凭据与其保管位置不纳入版本库。

### 核验索引

以下为文件 SHA-256；索引不包含备份或诊断日志正文、凭据、私密文件路径。

| 对象 | SHA-256 |
| --- | --- |
| 生产 V043 JAR | `f8122c5f98296afd5cff962eeb70e5b559180ed63a35ddf13e6d174a75f57f0d` |
| 真实试迁验收回执 | `007cd62c9f41e76f1cfa5873d41a9789aa9db4722f67537ec3f5439c7c7fe855` |
| V042 停写库 gzip（与真实试迁快照相同） | `597c0de77a6c7046e18a676e5c1da28e9aa204b417562f29d55ad22cac11de3b` |
| V042 停写备份清单（330 项） | `fa9c79e0754810bc5aeaa18eaa85506d9c53d244a0bdeaada64a31fb3adcbbc8` |
| 故障区间原生 binlog 核验回执 | `9ce248a36a38e03c2630ce4eb15cb48ce0e8bcaec898c090eb086bcd0ffcf7a0` |
| 故障现场 V043 库 gzip | `652b8fa15aa1613a21a88925805a2b08d326f6769fd20b6e24ad06a72c2d4a94` |
| 故障现场 V043 库与媒体清单（330 项） | `fde85d8d603b174ecd2dabe08b68d89aa319e8b16ab7f993dfcc566f5ced9cc6` |
| 目标服务 Flyway 关闭 drop-in | `7cfa592f92f65c4691da62f374dd9e719e2910bfb43467b086d99bca766117aa` |
| 生产后端恢复回执 | `9e0bd422bbe8d59f393a8fa9b43bf3ef9504080bf0ce0809974a178c1d3d0b8f` |
| 平台站旧静态备份清单（37 项） | `dd772cf9df5c4d9166eb0b123e8d2aea12975d287561ffff1da826b49e191476` |
| 平台站 V043 静态发布清单（37 文件） | `1090157409d8518056f19ea11a6b4e33610679820b103adda6482c0a2ce83255` |
| 平台站公网新入口原始字节 | `425eb8b2ee99eb598cc67798f9bd6163eb7617262e4541bcae517373259ed672` |
| 生产首户前目标表备份清单（8 表、16 触发器） | `91628ef60c2cc4f5efea776e9c82e4a5521ef4e182c08bc4ad3acdc6ca146d87` |

### 本次回退边界

从**首次可能执行服务启动**起即按可能有公网写入处理，不能以健康检查是否通过代替确认。首次现场捕获的零事件区间不适用于恢复启动后的时间。再次故障应先停写并核验目标端口与非维护连接归零，优先保全这次的原生可回放 binlog 区间和边界，随后另存当前 V043 的库、媒体、配置及相关审计。按目标库增量和真实写量对账，优先向前修复；如需恢复旧版本，须单独验证恢复与增量处理方案，不能用 V042 停写备份盲目覆盖当前库，也不能只回切旧 JAR。若仅平台静态发布异常，按单独验证的静态备份回切入口，保留原不可变资源，不回退后端或数据库。

## V054 候选上线门禁（未独立部署，由 V055 接续）

- 必须先固定同一提交的 JAR、两套 Web 发布包和 SHA-256 清单。V001–V043 必须和生产已验证历史逐字节一致。对 V044–V054 任一文件修订后，从未升过的 V043 快照重新演练，禁止修 Flyway 历史值。用 MySQL 8.0.46 真实 V043 隔离副本核验迁移、`validate` 54/54 和 V043 独立恢复；本地 MySQL 8.4.4 双排序规则迁移、回归、财务 9/9 及真实 Chromium 门禁不得用旧包替代。
- 首名管理员升权仅允许现有独立首户按离线提升流程执行。一律比对待发布 JAR 与迁移制品指纹，核验 Flyway SQL 成功版本 V001–V054，无未识别版本或重复项；同时确认账号、口令哈希、既有 App/商家/俱乐部角色保持不变，仅目标首户角色与审计按授权变更。不新增或覆盖凭据，不将口令或财务资格码作为参数、日志、URL 或审计正文。高风险资金操作仍要求异人、当前密码和独立的管理员资金资格，不能用浏览器取消真实支付安全拦截。
- 双 PC 分站须先验离线代理等价规则，再逐条审核站点 8/9 自有 `delta-pc.conf`。平台以 `admin-web/src/core/api.ts` 和各模块 `allowlist.ts` 的方法/路径/查询为白名单，拒绝通配 `/ops/`、旧签署写入口、跨站 API、WebSocket、外部签名头及敏感查询。附件大小按 JSON 整包，目录媒体 900000 B、财务证据 1536 KiB，仅精确上传路径。A6 发票 PDF 原文件上限 1 MiB，沿用原登记和受控查看接口，下载为短时本页 Blob、不可内联预览，不调整端点或限额；JPEG 仍可受控预览。登记文件不等于核验税务渠道。私有预览标记 `private, no-store`，CSP 只给 `img-src` 和 `media-src` 保留同源与必要 `blob:`，不允许 `script-src blob:`。商家 WSS 只限原 `/merchant-api/v1/ws/chat` 票据路径，静态及媒体继续与平台后台隔离。商家实际店主清偿同意路由只允许 `GET /merchant-api/v1/web/closure-ticket` 与 `POST /merchant-api/v1/web/closure-ticket/decision`，无查询，后者限 2 KiB JSON，端点另校验私域同店、当前店主与得授权的身份。
- 通过全量门禁后才在维护窗口停写、对零业务连接状态做可验证备份和受控升级。站点 7、宝塔主结构、Certbot 证书保持原样。任一阶段失败先停止继续放量；一旦新版已有可能写入，先保全此后原生 binlog 和现场快照，未经对账不得覆盖恢复旧库。本小节仅记录准入条件，不声称 V054 已迁移、已启动或已验收。

## V055 例程的独立恢复门禁

- 新增 `lc_owner_stop` 存储过程。备份须同时保留 `--triggers --routines`；在另一个一次性隔离库恢复后执行 Flyway `validate`，比对 `SHOW CREATE PROCEDURE`、`SQL SECURITY DEFINER`、可用的定义者身份、停单/订单/换主触发器及关键行。目标环境尚未单独获批前，不配置生产写入身份或授权。
- 备份不携带业务账号授权。隔离恢复后核实 `delta_runoff_writer` 没有继承表读写、额外过程、DDL 或跨库权限；若为演练另行授予，仅允许对隔离库的 `lc_owner_stop` 执行。核验业务账号不能调用、写停单记录或更换已停单店主，且写入例程只接受回环、非 3306 的专用测试库。核验同一 UTC 会话中 `SYSDATE(3)` 不随 `SET timestamp` 改变；启用 `sysdate-is-now` 的实例不得用于演练。

## 历史部署：V042（2026-12-15 UTC）

制品来自 `6179b834f31e7eb8982afc35f3f4bb624a36464a`，使用已验收的 `delta-v042-local-closeout` 归档。三站共用一套后端，Web 站只部署各自的 `dist/`，不部署源码、运行环境配置或密钥。

| 宝塔站点 | 公网入口 | 路径与核验结果 |
| --- | --- | --- |
| 7 | https://club.idcgov.cn | `/www/wwwroot/club-api/app.jar`，原 `cangshuo-club-api.service` 仅监听 `127.0.0.1:31867`；启动引导 HTTP 200、业务码 200 |
| 8 | https://merchant.idcgov.cn | `/www/wwwroot/merchant.idcgov.cn/`，商家静态文件 34/34 一致 |
| 9 | https://admin.idcgov.cn | `/www/wwwroot/admin.idcgov.cn/`，平台静态文件 37/37 一致 |

### 后端升级与停写备份

- 用生产 V036 快照在隔离 MySQL 8.0.46 完成独立恢复和 V037–V042 试迁。首次停服时 systemd 将 JVM 退出 143 记为 `exit-code`，检查未通过即恢复 V036，未进迁移。核实全部 10 个业务连接均属唯一服务进程后，05:56:06 再次停服，确认本次 Tomcat 和 Hikari 已正常关闭、退出 143、MainPID=0；05:56:08 和 05:56:09 两次确认 31867 无监听、同账号或同库非维护连接均为 0。未更改成功退出码配置，未使用 Nginx 503 隔离。
- 停写备份 `/www/backup/club-deploy/20261215T055609Z/` 包含全库 `cangshuo_club.sql.gz`（`--single-transaction --triggers --hex-blob`）、247 个媒体文件、旧 JAR、`config/.env`、systemd 单元和 drop-in 原状态、宝塔 Nginx 站点及主配置。压缩库 288335 字节，与试迁快照逐字节相同。`gzip -t` 和排除清单自身的 318 项 `SHA256SUMS` 严格校验及回读均通过。
- 05:56:26 独立 Flyway 仅对 `cangshuo_club` 执行 V037–V042 共 6 条，05:56:28 再次独立 validate 通过 42/42。166 基表、3 视图、197 触发器；320 外键无孤儿引用或排序规则冲突，缺失 DEFINER 为 0。原 149 个非历史表的原列数据摘要和 169 个触发器定义未变。未向应用账号授予 DDL 权限，未修改既有用户、员工或授权。
- 旧包留在 `releases/previous-v036.jar`；核验 `releases/<SHA-256>.jar` 后原子替换 `app.jar`。原 unit、`.env` 和站点 7 不变。仅新增 `/etc/systemd/system/cangshuo-club-api.service.d/50-merchant-public-origin.conf`，设置 `DELTA_MERCHANT_PUBLIC_ORIGIN=https://merchant.idcgov.cn`，已核实运行进程生效。05:56:44 本机恢复健康，验收时 NRestarts=0。
- Windows 直连公网，以旧版 APP_ANDROID 2.0.4 不带 `X-App-Build` 实测：引导、首页、分页 107 件唯一商品、94 名达人、2 条公告、107 条价目、搜索、店铺与证照接口通过。接口可用不代表已发布经营信息。两张海报 ETag、immutable、200/304 和字节摘要通过；源站另验 HTTPS HTTP/2。既有验收会员私域真实及模拟报价均为 HTTP 402 / `40203`，没有下单或支付。真实微信支付、分账与退款、短信、推送、实名与电子签未开启，安卓强制更新仍关闭。

| 对象 | SHA-256 |
| --- | --- |
| 生产 JAR | `57e7f5ffccdd0118c5a3c38cc181dc94650bf44a374be4ecbefaf650dc929c18` |
| 停写库 gzip | `939eefbca40c8d30cd499a7e24e99027f09703ec04ed0041d6e09e7e882cf665` |
| 停写备份清单 | `4e310ed5a7af92792bd39a6ec2a5bcddc90d20fe8bf2b1caae20ea54a4e072e0` |
| 后端维护记录 `cutover-v042-r2.log` | `77b6fd05cd6ec2b6d0cca7f2c14d8cf1c41c4a6bef5bca86142d78ec8d61e3c2` |
| 新增商家来源 drop-in | `3d8a9e5f87167db47d929182c15c2591eba752d3ec9edf637024de0f0df1d871` |

### 商家与平台 PC 站

- 发布前备份 `/www/backup/club-deploy/20261215T055831Z-pc-v042/`，初始 69 项清单 SHA-256 `58ae88c1c1b33f5896f9b938bfdb37275f90feb1659322f133fb45f28dceefc5`；后生成的 `*-http.conf`、`*-https.conf` 不在初始清单内。两站静态目录和文件均属 `root:root`，权限分别为 0755 和 0644。两域权威 A 记录均指向 `154.201.90.33`，无 AAAA。06:02:11 通过 `nginx -t` 后重载，原 36 个生效配置块及 UFW 未变。
- 两站公网 HTTP 根路径 308、HTTPS 根路径 200，TLS 1.3；分别使用独立的 Let's Encrypt YE1 单域证书。商家证书到期 2027-03-15 05:03:13 UTC，平台证书到期 05:03:21 UTC。各站保留独立宝塔证书软链接，续期统一使用 Certbot；`/etc/letsencrypt/renewal-hooks/deploy/52-delta-pc-nginx` 仅针对这两个域名。钩子已配置并通过 `sh -n`，本次未验证到期续签。
- 配置分站放在 `/www/server/panel/vhost/nginx/extension/<域名>/delta-pc.conf` 和 `/www/server/panel/vhost/nginx/proxy/<域名>/delta-pc.conf`。商家站仅开放静态资源、`/merchant-api/v1/` 及 `/media/public/<64hex>.<jpg|png|wav|m4a>`；保留原 Host 和 Origin，WebSocket 升级仅限带票据的 `/merchant-api/v1/ws/chat`。公开媒体实测 200/304。
- 平台站只开放静态资源及 `/platform-api/v1/` 下 18 组方法、路径与查询参数白名单。禁用 WebSocket，不从浏览器代办独立签批证明，不向外暴露可绕过限制的旧 finance/governance 直连路由；不等于禁用白名单内的财务查询。平台保留 `Referrer-Policy: strict-origin`，两站启用 CSP。
- 两站实测未登录受保护接口均为 HTTP 401 / `40100`；跨站接口和原生 `/api/` 均为 404。上线验收时平台管理员数为 0，首名管理员须另行授权并离线初始化，不能借用 App 或商家身份；本次不含后台已登录业务验收。
- 06:03:51 宝塔复核：`bt status` 正常、`nginx -t` 成功，`cangshuo-club-api.service` 和 `certbot.timer` 均 active。站点 7 与 `cangshuo_club` 关联仍唯一，原站两条证书软链接路径未变；原站回环及公网直连 HTTP/2 均为 200，启动引导业务码 200。
- 06:32 UTC 独立公网 Chrome 验收 2/2：商家站 `#/m1/store` 与平台站 `#/a1/dashboard` 均保留原路由并显示各自登录页，首屏 JS/CSS 文件名与归档一致，未见站点脚本或 CSP 报错；未输入凭据、登录或提交表单。

### 本次回退边界

- **单站故障先隔离该站。** 只用已留存且复核过的该域名 `*-challenge.conf` 替换对应的 `extension/<域名>/delta-pc.conf`；仅在 `nginx -t` 通过后重载。确认只保留 ACME 挑战，其余请求返回 404，保留该站 TLS、静态根和面板记录。不要回写整套面板库或共享 Nginx，也不要因此回退后端。
- **V042 已有开服后写入，禁止直接恢复 V036 全库或只切旧 JAR。** `mysql-bin.000009` 停写位点 5229413；05:56:32 启动前和 05:56:48 自检后均为 5260708。至 05:58:34 位点 5268482，目标库仅新增 1 条 `usr_login_session`，无其他变更。后续故障先重新停写，另存当前库和媒体，按 5260708 之后的 binlog 核对会话、订单、账本及媒体增量，优先向前修复。确需回退时先隔离验证 V036 库、媒体、旧包与增量重放方案，联动隔离双站，仅撤本次新增且内容核对一致的来源 drop-in 后执行 `systemctl daemon-reload`。

## V036 部署（2026-12-14 UTC，历史记录）

- 生产后端为提交 fe2ef401c154770c15b4fe1525ffe985efc8c176；生产 app.jar 与同摘要归档 SHA-256 为 a62a793828e9ad20954509b49c60bac03f517d7368f1ecd6cd2d690c485947df。2026-12-14 11:22:52 UTC 独立 Flyway validate 通过，V001–V036 共 36 条成功；150 张基表、3 个视图、169 个触发器，原 26 个触发器定义一致，无孤立 DEFINER。仍由唯一的 cangshuo-club-api.service 以 clubapi 运行，数据库运行账号增删改查权限未变。
- 发布前用 V009 真实副本验证带数据迁移及 V009 恢复，再直停应用确认 31867 无监听、业务账号无会话；停写期间允许 API 暂时返回 502。保持宝塔站点和 Nginx 配置原样，不编辑、不重载。停写后全量备份：`/www/backup/club-deploy/20261214T112228Z/`，含全库、247 个媒体文件、旧 JAR、环境配置、systemd 单元与 Nginx 配置；gzip 及 319 项清单校验通过。`SHA256SUMS` 摘要 `1d6ea7997efa410a19e7d5807601cd315db709de48972e207c2184043aafb148`，数据库 gzip 摘要 `c095c786e2635fbe0500c3dbb7b4b1175eab41534eb8ad66ebe3a4c65717b5d7`。`releases/previous.jar` 对应这个停写点的 V009。
- 原子切包启动后，本机健康检查通过，站点 HTTPS 在 11:23:04 UTC 前恢复 200。公网核对启动引导、首页、107 件商品、94 张达人卡、2 张海报、公告、搜索、规格价目、营业时间与证照公示接口；接口通过，店铺尚未配置营业时间或发布价目图、证照。以正式域名和证书直验生产 Nginx，公开媒体 HTTP/2 200/304、强 ETag、immutable 与内容摘要均通过；另从 Windows 公网复核 HTTPS 200/304 与缓存头。宝塔运行正常，`nginx -t`、应用服务和 `certbot.timer` 均通过，Nginx 生效配置摘要不变。只读确认宝塔站点 7 的域名绑定与 `cangshuo_club` 数据库关联各 1 条，未写入面板数据库。
- 私域测试账号登录仅新增会话，真实与模拟报价均返回 40203，未建立订单或真实资金流水。复核重开公网后已检查的 binlog 区间，仅发现这条预期会话写入，其余业务数据摘要一致。生产未新增账号、角色或权限，晚星仅在隔离副本验证独立模拟终审，未在生产授予 DEMO_FINAL；不把副本的演示退款验收算作生产验收。本次未启用真实微信支付、分账及原路退款、短信实发或真实推送。
- 安卓内部 Release 包 `android-app/app/build/outputs/apk/release/app-release.apk` 内嵌 `https://club.idcgov.cn/`，验签通过，SHA-256 `a2cfad7f97203798cab4ba8399f4c9310f8a4803df408dcf5ee20f9892de5691`；仍为调试签名，不用于上架。Windows 未发现指定 ADB 真机，未安装或真机验收。

## V009 部署基线（2026-12-12，历史记录）

- 154.201.90.33，Ubuntu 24.04；https://club.idcgov.cn → 宝塔 Nginx → 127.0.0.1:31867。只开放域名入口，不开放应用端口。
- 服务 cangshuo-club-api.service，以 clubapi 运行；独立 Temurin /www/server/java/jdk-21.0.13.1，虚拟线程。/www/wwwroot/club-api/ 下 app.jar、releases/、config/.env（root:root 600）、media/、logs/application.log。prod 禁用本地支付；未开通微信服务商分账的真实交易返回 40203，官方体验模拟单独立运行。
- 宝塔 MySQL 8.0.46，库/账号 cangshuo_club，仅本机、仅该库增删改查。**正式库已从 V007 迁至 V009**，Flyway 9 条成功、validate 通过，26 个触发器。备份必须同时包含全库（含私域 BLOB 与媒体索引）、media/、JAR、环境配置、服务单元和 Nginx 配置。
- 站点 ID 7，静态根目录 /www/wwwroot/club.idcgov.cn。宝塔「网站 → 设置」查看域名、配置、SSL、访问/错误日志；「数据库」按库名查找、备份、维护。勿重置 root、直接写面板数据库或将业务账号放开远程访问。不要在日志中记录 Authorization、口令、Cookie 或请求体。
- 主配置 /www/server/panel/vhost/nginx/club.idcgov.cn.conf 保持面板生成结构。extension/club.idcgov.cn/club-api.conf 引用 proxy/club.idcgov.cn/*.conf；独立 club-api.conf 转发 /api/、/merchant-api/、/media/，包含 WebSocket 升级，上传请求 6 MB、文件 5 MB。除公开哈希资源外，媒体访问仍需店头和权限。不要在面板新建同路径代理；保留 SSL、PROXY、PHP、REWRITE、CERT-APPLY-CHECK 起止标记、include 及 .well-known。修改前完整备份，校验失败只还原本站文件，不覆盖其他站点。
- 首张证书到期 2027-03-12 UTC。Certbot webroot + certbot.timer，面板证书路径软链接到 /etc/letsencrypt/live/club.idcgov.cn；续期后 51-club-nginx 钩子校验再重载。不要同时开启宝塔自动续签或覆盖软链接；更换签发方前先备份并确认唯一续期来源。

## HTTP/2 与官方体验数据（2026-12-12，历史记录）

- 本站已启用 HTTP/2、JSON gzip（256 B 起）、TLS 会话缓存 20 MB / 1 天。其他站点仍使用 10 MB 的 SSL 共享区，本站用独立 ClubSSL，不能以相同区名声明不同大小。静态映射在 extension/club.idcgov.cn/club-api.conf，保留面板的 SSL、PROXY 及证书标记。只允许 GET/HEAD 访问 /media/public/<sha256>.<jpg|png|m4a|wav>；ETag、30 天 immutable，更新需换哈希，不覆盖原 URL。私聊与举证不放公开目录。
- 2026-12-12 16:44 UTC 正式切换。切换前 V007 全库及配置备份：`/www/backup/club-deploy/20261212T164403Z/`，`gzip -t` 与 `SHA256SUMS` 通过。旧版 `releases/previous.jar` 与备份一致。**运行中的 app.jar** 与 releases 制品 SHA-256 均为 `5c3bb99edf5f6405de76353327925d64e87ca0aabca8076d4381554e1726bd14`。已配置 `MEDIA_PUBLIC_DIR=/www/wwwroot/club-api/media/public`，clubapi 可写、Nginx 的 www 用户只读，config/ 和 releases/ 不开放。
- Nginx 变更前备份及数据包：`/www/backup/club-deploy/20261212T151732Z/bundle.tar.gz`，SHA-256 `39eded5bca0d187dd5449d7e52bd9db87165a1d663685525338637a7dee6bf22`。官方演示目录已入库，仅限 `club_id=1 AND is_official_demo=1`。发布顺序：先逐文件核验 SHA-256、类型和字节数，再事务导入 catalog.json。包内 236 个文件与索引、磁盘一致；另有 11 个原公开 BLOB 已转存并清空 content，逐个与备份原文核对通过。V008 仅对 4 条私域媒体回填 sha256、bytes_count，原文与备份一致、无公开路径。
- 有效目录：11 个分类（4 父、7 子）、107 件在售商品及安卓准入规格、2 张海报、2 条公告、94 张达人展示卡（不授予履约身份）。`/api/v1/club/home` 返回 7 个直接挂商品的子类、20 件首屏商品和两张海报；`/api/v1/club/products?pageSize=100` 分两页取全，`/api/v1/club/players?pageSize=100` 返回 94 人。两张海报及语音实测 HTTP/2 200、If-None-Match 304，ETag、2592000 秒 immutable 与内容摘要通过。本机 bootstrap code=200，宝塔站点 7、库登记、bt status、nginx -t 正常。
- `/api/v1/demo/orders`、`/api/v1/player/demo/`、`/merchant-api/v1/demo/refunds` 仅处理 DEMO_SIMULATED。现有体验运营追加 DEMO_FIRST（demo.read、demo.review），黎明追加 DEMO_FINAL（demo.read、demo.approve）；不增登录账号或真实退款权限。禁止购买人、履约人审核，初终审不得同人。仅模拟审核不需要 staff.read。
- HTTPS 分两单验收：5990 分单由黎明履约、会员验收 COMPLETED，忙碌锁已释放并恢复下班；6000 分待接单未分配，体验运营初审、黎明终审，RETURNED / REFUNDED，剩余占额 0。重复建单同键返回原单，重复占额 40905、越级审核 40302、跨店 40301，私域真实和模拟报价均为 40203。未产生真实交易、退款、分账、达人收益或资金流水。

## 在宝塔定位与管理 Club（2026-12-13 UTC 核验）

- **网站 → PHP 项目/网站列表**：搜索 `club.idcgov.cn`（站点 7，静态入口，不运行 PHP），在「设置」查看域名、SSL、访问日志和错误日志。网站根目录是 `/www/wwwroot/club.idcgov.cn`，不是 Java 程序目录。
- **文件**：直接打开并收藏 `/www/wwwroot/club-api/`。这里部署编译后的 `app.jar`，不是源码仓库；源码在本地 `backend/`。查看 `logs/application.log`、`releases/`、`media/public/`。不要把运行目录映射为网站根目录，也不要通过面板编辑器打开或分享环境配置。
- **终端**：`systemctl status cangshuo-club-api --no-pager` 查状态，`journalctl -u cangshuo-club-api -n 40 --no-pager` 查启动日志。仅维护窗口按下文备份、更新和验收。唯一进程管理者是 systemd；宝塔「Java 项目」中未另建实例，勿再启动同一 JAR、注册守护任务或占用 31867。
- **数据库 → MySQL**：搜索 `cangshuo_club`（登记 8，关联站点 7，仅本机）。当日为 V009，62 张基表、1 个视图、26 个触发器。当前版本见文首。运行账户不得用于迁移。
- **面板保存前后**：先执行下文备份。本站独立 extension 引用 proxy，核对三组 PROXY 标记及公开媒体映射，不要在「反向代理」里重建、删除或覆盖；SSL 页只查看，证书由 Certbot 负责。改后比较本站文件与证书软链接，执行 `nginx -t`、`bt status`、`systemctl is-active certbot.timer cangshuo-club-api` 及下文 Health，再验图片 200/304。不要在生产上试点保存或强制续签。
- **本次核验**：面板相关 SQLite 快检通过；27 份 Nginx 配置与 V009 切换前备份一致。本站 API 连接失败记录集中在当时切换窗口；此次未重启、未改配置。另有非本站的站点 3 本机上游未监听，仅报告，不在本站更新流程中处理。

官方演示公告补图前备份：`/www/backup/club-deploy/20261213T030839Z/`，全库 gzip 与清单校验通过。复用指定来源轮播 4、5 在本站已发布的压缩图（海报 910004、910005）；仅将演示店两条空封面 920002、920001 的 cover_id 分别关联到 810131、810145。无需发布后端。回退时仅在核验官方店标志、两行仍为上述关联并重新备份后，事务恢复两行原 NULL，不删除共用媒体。

复核图片时同时检查首页、公告、全部商品分页和达人列表，把达人封面与相册也计入。2026-12-13 UTC 在官方店核验了 231 个不同的自有图片 URL（海报与公告共用 2、商品 104、头像 93、达人封面 13、相册 19）。逐个 GET 校验 200、路径 SHA-256、解码、MIME、ETag 及 30 天 immutable；两张海报带 If-None-Match 均返回 304。这是服务端资源核验，不代表逐图真机验收。达人 710149 无人像，真机列表和详情均取昵称显示「忧郁」，不补假图。

## Windows PowerShell 5.1 公共初始化

从仓库根目录执行。SSH 主机指纹经控制台核对，独立 known_hosts 不覆盖全局记录。换机先线下核实并配置该记录；指纹变化立即停止。

~~~powershell
$ErrorActionPreference = 'Stop'
$repo = (Get-Location).Path
if (!$repo.StartsWith('D:\')) { throw '请从 D 盘项目根目录执行' }
$env:JAVA_HOME = 'D:\Android\Android Studio\jbr'
$env:ANDROID_HOME = 'D:\Android\sdk'
$env:MYSQL_HOME = 'D:\mysql\mysql-8.4.4-winx64'
$t = 'D:\CodexData\temp\delta-app-java'
$env:TEMP = $env:TMP = $env:TMPDIR = $t
$env:GRADLE_USER_HOME = "$t\gradle"
$env:ANDROID_USER_HOME = "$t\android"
$env:GRADLE_RO_DEP_CACHE = "$t\android-cache"
$dest = 'root@154.201.90.33'
$known = 'D:\CodexData\outputs\club-deploy\known_hosts'
$f = ssh-keygen.exe -lf $known
if ($LASTEXITCODE -ne 0 -or ($f -split ' ')[1] -cne 'SHA256:Nd9HJwk7E8C/tCA+wQzjC42wLbMO78Qnn4GCiLv771M') { throw '主机记录不匹配' }
$opt = @('-i',"$env:USERPROFILE\.ssh\club_154_ed25519",'-o','ServerAliveInterval=15',
 '-o','ServerAliveCountMax=8','-o','TCPKeepAlive=yes','-o','ConnectTimeout=30',
 '-o','StrictHostKeyChecking=yes','-o','BatchMode=yes','-o','IdentitiesOnly=yes',
 '-o',"UserKnownHostsFile=$known",'-o','HostKeyAlgorithms=ssh-ed25519','-o','UpdateHostKeys=no')
function Remote([string]$script) {
    $payload = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($script.Replace([string][char]13,'')))
    & ssh.exe @opt $dest "echo $payload | base64 -d | bash -eu"
    if ($LASTEXITCODE -ne 0) { throw "SSH 失败 $LASTEXITCODE" }
}
function Health {
    $h = @{'X-App-Version'='2.0.4';'X-Workspace-Mode'='PLAYER_MODE';'X-Client-Type'='APP_ANDROID'}
    $base = 'https://club.idcgov.cn/api/v1/'
    $b = Invoke-RestMethod ($base+'bootstrap') -Headers $h -TimeoutSec 12
    if ($b.code -ne 200 -or !$b.data.officialExperienceClubId) { throw 'bootstrap 异常' }
    $h['X-Club-Id'] = [string]$b.data.officialExperienceClubId
    $storefront = Invoke-RestMethod ($base+'club/home') -Headers $h -TimeoutSec 12
    if ($storefront.code -ne 200 -or !$storefront.data.products.Count) { throw '首页异常' }
    "首页正常，商品数 $($storefront.data.products.Count)"
}
Remote 'bt status; systemctl is-active cangshuo-club-api certbot.timer; /www/server/nginx/sbin/nginx -t'
Health
~~~

本机验收账号仅保存在 Windows 当前用户 DPAPI 密文，切勿发到群或提交。需要时在私人终端用以下命令读取，验收后停用或轮换账号。客户端登录用短 ID 和对应口令。

~~~powershell
Add-Type -AssemblyName System.Security
$enc = [IO.File]::ReadAllBytes('D:\CodexData\outputs\club-deploy\acceptance.dpapi')
$buf = [Security.Cryptography.ProtectedData]::Unprotect($enc,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
$accounts = [Text.Encoding]::UTF8.GetString($buf) | ConvertFrom-Json
$buf.Clear()
$accounts.PSObject.Properties.Name
# 仅本人在私密终端按需查看 $accounts.体验会员 或 $accounts.体验运营 等。使用后关闭终端。
~~~

## 更新和回滚

先审查后端 diff。以下标准更新限数据库版本相同的构建；新增迁移先在隔离副本试迁并独立验证恢复，再停写并按文首标准做全量备份（下方同版本示例不含 drop-in 与完整清单），确认校验通过后，由 DBA 对照 JAR 内 db/migration 审查，使用独立受控 Flyway 任务只对本库 migrate、validate，核对历史成功记录。线上启用 binlog，触发器需要受控 DDL 权限，不给运行账号提权、不改全局参数、不改历史 SQL、不 clean。若迁移不兼容旧程序，禁止直接回滚 JAR；先停写、对账，人工制定恢复方案。

~~~powershell
Set-Location "$repo\backend"
.\gradlew.bat test bootJar --console=plain
if ($LASTEXITCODE -ne 0) { throw '后端验证失败' }
$jar = "$repo\backend\build\libs\delta-club.jar"
$sha = (Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash.ToLowerInvariant()
$backup = @'
set -o pipefail
umask 077
cd /www/wwwroot/club-api
b=/www/backup/club-deploy/$(date -u +%Y%m%dT%H%M%SZ)
mkdir "$b"
cp -a media "$b/"
cp -a app.jar config/.env /etc/systemd/system/cangshuo-club-api.service "$b/"
cp -a /www/server/nginx/conf "$b/nginx-conf"
cp -a /www/server/panel/vhost/nginx "$b/nginx"
cd /www/server/panel
./pyenv/bin/python - "$b" <<'PY'
import os,sys,subprocess,pathlib
sys.path.insert(0,'class')
import public
out=pathlib.Path(sys.argv[1])/'cangshuo_club.sql'
with out.open('xb') as f:
 subprocess.run(['/www/server/mysql/bin/mysqldump','-uroot','--socket=/tmp/mysql.sock','--single-transaction','--set-gtid-purged=OFF','--no-tablespaces','--hex-blob','--triggers','--routines','cangshuo_club'],stdout=f,check=True,env=dict(os.environ,MYSQL_PWD=public.M('config').where('id=?',(1,)).getField('mysql_root')))
PY
gzip "$b/cangshuo_club.sql"
gzip -t "$b/cangshuo_club.sql.gz"
echo "$b"
'@
Remote $backup
~~~

确认备份路径及容量。仅在维护窗口单人执行，禁止并发更新。跨版本上线先在生产副本演练并验证恢复，再直停应用、核对业务连接归零，完成全量备份和摘要校验，受控迁移后启动。未恢复公网写入前如失败，且确认没有停写点后的业务写入，可按同一停写点的库、媒体、配置及旧 JAR 成套恢复，不改其他站点。不要仅回切 JAR，也不要覆盖整套宝塔配置。

**V036 的最早公网暴露点为 2026-12-14 11:22:53 UTC。** 此后视为可能已写入；出现问题先限制写入并另存现状，核对会话、订单和账本等增量，保全数据后优先向前修复或制定恢复和数据重放方案。不得直接把 V009 全库备份覆盖回生产，也不得单独切回 V009 的 `previous.jar`。以下回滚函数仅适用于明确验证同库结构且媒体兼容的构建。

~~~powershell
function Switch-Club([string]$file) {
    if ($file -notmatch '^(previous|[0-9a-f]{64})$') { throw '版本不合法' }
    $swap = @'
set -o pipefail
umask 077
cd /www/wwwroot/club-api
exec 9>config/release.lock
flock -n 9
file=VERSION
if [ "$file" = previous ]; then
    test -s releases/previous.jar
else
    echo "$file  releases/$file.jar" | sha256sum -c -
fi
candidate=$(sha256sum "releases/$file.jar")
if [ "${candidate%% *}" = 14094b6093ab635db5311897c1d42cf229e88d6da3f89721afe2d8e33f948754 ]; then
    echo 'Blocked: V007 cannot read V009 public media' >&2
    exit 1
fi
if [ "$file" = previous ]; then
    cp -a app.jar releases/before-rollback.jar
else
    cp -a app.jar releases/previous.jar
fi
install -o root -g clubapi -m 640 "releases/$file.jar" app.jar.next
mv -f app.jar.next app.jar
systemctl restart cangshuo-club-api
for i in $(seq 1 45); do
    if curl -fs --max-time 3 -H 'X-Client-Type: APP_ANDROID' -H 'X-Workspace-Mode: PLAYER_MODE' -H 'X-App-Version: 2.0.4' http://127.0.0.1:31867/api/v1/bootstrap | grep -q '"code":200'; then exit 0; fi
    sleep 1
done
exit 1
'@
    Remote ($swap.Replace('VERSION',$file))
    Health
}
function Undo-Club { Switch-Club previous }
& scp.exe @opt $jar "${dest}:/www/wwwroot/club-api/releases/$sha.jar"
if ($LASTEXITCODE -ne 0) { throw '上传失败' }
Switch-Club $sha
~~~

异常先用 `Remote 'journalctl -u cangshuo-club-api -n 40 --no-pager'` 在私密终端排查。仅当确认上一个归档制品与当前库和媒体完全兼容时，才在同一 PowerShell 窗口执行 `Undo-Club`，再验登录、首页和订单。首版归档 releases/420f4bc.jar。若仅调整 Nginx，先运行 `Remote $backup`，编辑本站独立文件，再执行 `Remote '/www/server/nginx/sbin/nginx -t; /www/server/nginx/sbin/nginx -s reload; bt status'` 和 `Health`。

## 安卓发布

发布时调整 app/build.gradle.kts 的 versionCode、versionName。两包默认直连本站；仅隔离调试给 Debug 加 -PLOCAL_DEBUG=true。按顺序执行：

~~~powershell
Set-Location "$repo\android-app"
.\gradlew.bat :app:assembleDebug --no-parallel --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Debug 失败' }
.\gradlew.bat :app:assembleRelease --no-parallel --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Release 失败' }
Get-ChildItem app\build\outputs\apk -Recurse -Filter *.apk | Get-FileHash
~~~

Debug 为独立包。当前 app-release.apk 为 R8 优化的内部验收包，使用本机调试证书，不得上架。覆盖安装前用 apksigner verify --print-certs 比对原包证书，不一致时使用已核对的原验收签名签署副本，不要卸载或清除用户数据。正式发布另用发布方正式证书。

## 2026-12-18：V056 内 611ce52 受控上线

- 上线源提交 `611ce5288829fb537ec2af4c47fee5d8b918c150`，制品清单 SHA-256：`b8e25416347545ba5613727c6a7f66928dc4724b46d03e4c3a9d775a53713515`。生产 MySQL 8.0.46 的 V056 迁移历史精确核对 56/56；迁移文件未变，生产未执行 Flyway migrate 或 DDL。离线验收：后端 299/299、三组财务巡检 9/9，平台 Web 77/77、商家 Web 52/52，双 Web 类型检查与构建通过。

| 生产制品 | SHA-256 |
| --- | --- |
| 后端 JAR | `b092c826b9c3cb2b1a61640f096ab7df4389117ee0474c5678efee4a885db61c` |
| 平台 Web dist 归档 | `cb8d24db25961fdac8a2b31d8c24764897cd8d90cf0c2782015c80bf500dc30b` |
| 商家 Web dist 归档 | `9f71f9b66dbf23d8eda4a3f534c4ce81880b1f97a5ae819608fc2cce8f1c0d42` |
| 站点 9 精确路由配置 | `bb935f49ea027527675debaa3b481f45eca53d1fa7ec69a31aac27cd011a6e1a` |

- 停写备份：`/www/backup/club-deploy/20261218T154751Z-611ce52-stop`。首次配置变更前的 `SHA256SUMS` 为 `499e95bb9e8e731f602a20cdc7f59abd3b58171ea0a5b33bcf97eecaf5add99b`，SQL gzip 为 `ef9d48290d0e77241ec4a95160dfdca7cb52a4341d9d486660768e550da4025b`（通过 gzip 校验）。同版本隔离实例实际恢复并核对结构、业务行摘要、外键与 V056 历史后才继续。停服意图 15:47:51.681 UTC，15:47:54.490 确认无监听与业务连接。站点 9 重载初期的新路由探针遇到旧进程返回 404，保护流程停在切 JAR 之前；确认新进程稳定返回 405、站点隔离保持后，保留已落盘的账号保护配置继续切包，未重复初始化。15:58:09.335 UTC 应用恢复健康并原子切换两套静态站，15:58:14.713 源站验收全绿；从停服意图到恢复约 10 分 18 秒。故障时不得用旧快照覆盖已可能恢复写入的数据库，也不得撤销现行的账号保护配置；只按受控同结构制品回退流程另行核验。
- 源站及独立 Windows 公网验收（凭据未使用）：`club.idcgov.cn`、`admin.idcgov.cn`、`merchant.idcgov.cn` HTTPS 正常。官方目录 107 商品/94 达人；双 PC 首页资源与制品摘要相符；同站未登录 401、跨站 404、新写入口用 GET 验证 405、无票据商家 WebSocket 403；公开媒体 200/304、ETag 与 immutable 正常。站点 7/8 原 Nginx 配置、宝塔结构及证书未变。源站终态回执 SHA-256 `d4a774ea04a9d9ea15f9e06c053dd7e62b216403ce2b3fc8407371bc8f42ba37`；独立公网回执 `af53c3cb35a27bb32a5b65e8f6c9372a92fc6970672e40bad5270e99c75fa593`。
- 八个既有账号全行摘要保持一致，未补绑手机号、修改账号或角色。不提供给既有账号直接重绑手机号；有业务依赖的账号按 A11 注销审核，不作直接物理删除。未登录、未创建新账号、未实测线上手机号登录。真实支付、退款、分账、短信、推送和第三方登录仍关闭，未实际交易；本次未开启 Android 强更或 OTA，未发布 APK。

## 2026-12-19：V057 受控上线

- 源码 `570bbabffcaf45cb1c3e79ff9f025cb95beba66e`；生产 JAR SHA-256 `05786616dcb4ae1efbf1811f016f86b719df6fedc7f043dd947c1b6c99518b0a`。2026-12-19 13:55:39 UTC 已观测到服务、源站验收及发布终态就绪；该时间不是精确停机时长。
- 停写备份：`/www/backup/club-deploy/20261219T135227Z-v057-stop-570bbab-32cc483b`。清单 SHA-256 `c0227617894e53ac7a0e3857a88d85d5eb4bc39fbd0ff2bb4418599e42b46fc2`，数据库 gzip SHA-256 `d6fea305d148aca7e4c70e86f620eddfea480a09ddeaaebf26140db2d53c407d`。同版 MySQL 8.0.46 异库恢复 56/56，203 张历史业务表摘要匹配，恢复回执 `6195ec536e8dbb7909b836b5b44139584a9741ac8d31b2b61b5cca8f13e014a2`。真实生产 TCP/TLS JDBC 在切换前也验证 56/56。
- 两站独立 Nginx 规则只改站点 8/9；主站第 7 站、宝塔共享配置与证书不变。新版商家匿名会话不带 `X-Club-Id` 实测 401；带该头仍为 403，跨站仍为 404。V057 校验 57/57 后才交换双站静态目录、替换 JAR 并启动。最终 208 表、13 视图、319 触发器、1 例程；原 56 条迁移历史及 203 张旧业务表投影摘要一致。
- 平台静态清单 248 文件，SHA-256 `50a89dc4e0453a5555f2645c29e2c472f93abea6c3dc0462ca837a82df4e26b5`；商家 119 文件，SHA-256 `02d2f084222b6a7f3a00c491f474b8c129e8e504826934115a0c94cd2794f78f`。
- 源站三站匿名只读验收通过：启动与首页 200，公开 107 件商品、94 名达人，双后台入口及资源 200，媒体 200/304，匿名与跨站隔离、无票 WSS 403 符合预期。源站回执 `4f816a7695a493fe07d8d5af43d6e9cc41b8b8f52d4fd2bb217a48717fe6c4d0`；发布终态 `ea3e2446988ff2a9543f3ed82ee465df3e20e97174e6d3e890b45bdd62ae240f`。
- Windows 公网匿名只读 26/26：使用既有 FlClash 命名 HTTPS，实测 HTTP/1.1，不代表直连 DNS 或 HTTP/2 实测。回执 `058df37f79530cd97d0b5a021dbf7879196753fcd56754c8f42084dfb192c885`。未在生产账号上做登录、Cookie 刷新或写入。未改凭据和角色；真实交易、强更及 OTA 保持关闭，未分发 APK。
- 沿用已通过的离线制品，不重跑全量：后端 304/304、财务三组各 9/9、平台 Web 81/81、商家 Web 54/54、Android 85/85。双 Web 类型检查及构建、Android 串行 Debug/Release 构建均通过。

### 回退边界

- `DDL_INTENT` 前，只有同一维护授权下确认原 V056 库、JAR、服务、两站静态目录和实际生效的旧 Nginx 配置均匹配，才允许单次启动旧版。边缘部分切换须先按封存原件与精确摘要恢复，不凭缺失的完成记录推断未更改。
- 自 `DDL_INTENT` 起，不自动启动 V056 或回灌旧库。自 `START_INTENT` 起按可能已有业务写入处理，先保全现库、binlog 和对应文件；回退须在独立环境验证数据库与应用版本配对，再凭新的维护决定执行。旧 JAR 不可单独用于回退 V057 数据库。
