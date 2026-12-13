# Delta Java 服务

在 backend 目录设置 PowerShell 环境变量 JAVA_HOME 指向 D:\Android\Android Studio\jbr，GRADLE_USER_HOME、TEMP、TMP 和 TMPDIR 指向 D 盘开发缓存。运行 `.\gradlew.bat test`（需要本机 MYSQL_HOME 指向 MySQL 8.4 根目录）。测试自动创建随机端口的独立 MySQL 与 HTTP 服务，结束后关闭并删除实例。不读取现有数据库。

启动：设置 DB_URL（MySQL JDBC URL）、DB_USER、DB_PASSWORD、JWT_SECRET（独立随机至少 32 字节），执行 `.\gradlew.bat bootRun`，默认 127.0.0.1:31867。Flyway 自动应用 migrations。仅本机全新 *_dev 或 *_test 库可启用 SPRING_PROFILES_ACTIVE=local 加载种子；须设置 SEED_PASSWORD（12～72 字节）。非本地部署不要设置此 profile 或种子口令。

请求头 X-Client-Type: APP_ANDROID、X-Workspace-Mode: PLAYER_MODE、X-App-Version；店内另传 X-Club-Id，登录后 Authorization: Bearer 加令牌，写请求用 Idempotency-Key。响应为 code/message/data；成功码 200，ID 与人民币分用 Long。详见 src/test 的真实 HTTP 调用。

- GET /api/v1/bootstrap → 官方空间；POST /api/v1/auth/password-login（bossShortId、password）。种子 7281946 未绑店、3902785 双角色、5371692 达人兼运营、8629041 未成年。
- POST /api/v1/clubs/resolve-invite、/api/v1/my-clubs/join（inviteCode：潮汐Ab8、山岚66），加入时不带旧店头；GET /api/v1/my-clubs，PATCH /api/v1/my-clubs/{id}/preferences，GET /api/v1/my-clubs/{id}/leave-check，DELETE /api/v1/my-clubs/{id}。
- GET /api/v1/club/ 下的 home、categories、banners、products、products/{id}、price-sheet、announcements、announcements/{id}、players、players/{id}、rankings、media/{club}/{id}。用相同鉴权头加载同源媒体。POST /api/v1/media 上传私有 PNG、JPEG 或单声道 PCM WAV；门店公共素材使用 MERCHANT_MODE 下的 /merchant-api/v1/media（catalog.write）。
- 开发库回退：停止服务后切回原有连接或新建空库重跑迁移，不在生产库执行清库。

本地支付联调需同时启用 local（不能含 prod）及 DELTA_LOCAL_PAY=true。仅在此模式下，预支付会返回 localConfirmation，并允许原买家通过 POST /api/v1/local/pay/{paymentAttemptId}/confirm 确认实付分与结果。生产未安装 wechatpay-java 通道适配器时拒绝发起支付，不返回模拟成功。不得用本地种子配置开通真实商户。

## V026：P28-F 申请与 A11 单工单演练

- 本人通过 `/api/v1/account/delete-check` 全店预检，密码或短信验真后 `POST /api/v1/account/delete-request`。审核前可以 `POST /api/v1/account/delete-request/withdraw` 撤回。15 天是最短等待时间，不会自动审批。历史申请缺少验真快照、协议版本或账号状态变化须重新申请。
- 审批仅限本机合成夹具：`local` 且无 `prod`，`delta.account-closure.enabled=true`，`server.address=127.0.0.1`，`server.forward-headers-strategy=none`，MySQL 必须为 `127.0.0.1` 上独立的 `*_test` 或 `*_dev`。仅配置专用 RSA 公钥 `delta.account-closure.public-key`（Base64 X.509，至少 2048 位）；不复用财务读取凭据。迁移不创建任何审核员或授权。隔离演练见 `AccountClosureTest`，不使用真实账号。
- `GET /platform-api/v1/account-closures/{requestId}` 预检；`POST` 同路径加 `/approve` 或 `/reject`，无请求体，带 `Idempotency-Key`。仅直连，`X-Client-Type: PLATFORM_WEB`，不带店铺、工作台或转发头。独立 RS256 票据最长 5 分钟，绑定操作、申请号、平台主体和可撤销的单次工单授权；无 App、商家、财务读取或仅凭来源地址的审批权限。
- 审批时再次锁定账号、核对验真快照与全店债务。查退权利、签约档案或公开素材未分离时保留申请并返回阻断项，不能强制放行。通过仅永久停用身份、撤销会话及推送路由、移除可逆登录资料和当前资料中的个人字段。保留防重复注册的手机号 HMAC、年龄与风控摘要、交易/投诉等历史证据和统计；不删账号主键、共享附件、账本或合同。
