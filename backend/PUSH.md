# Android 可选离线通知（V019）

## 默认边界

常规 Debug / Release 和 LOCAL_DEBUG 不包含通道 SDK、接收器、设备注册或通知权限申请；P28-G 只保存当前俱乐部、当前身份的服务端偏好。前台语音仍由达人台中的本地语音引擎负责。不要把普通 APK 或供应商受理当成设备送达。渠道版仍沿用项目现有签名配置，不能以开发证书发布。

## 服务端

仅在 prod、非 local/test，分别把 DELTA_PUSH_ENABLED、DELTA_PUSH_DISPATCH_ENABLED 设置为严格小写 true（不联动 DELTA_JOBS_ENABLED），选择 DELTA_PUSH_PROVIDER=jpush，且配置 DELTA_PUSH_APP_KEY、DELTA_PUSH_MASTER_SECRET、DELTA_ACCOUNT_KEY（稳定的 32 字节十六进制账号主密钥）后，才允许注册与发送。凭据只进运行环境；不要放在 App、仓库、报告或请求日志。禁用 HTTP 调试、所有方法自动重试和跳过主机校验。只允许固定极光 HTTPS 地址，无重定向，超时 4 秒，限制响应体 256 KiB。没有可用 provider 时注册拒绝 50300，仍可撤销。

- Android 注册路径为当前工作台前缀下的 POST push-devices，必须已登录、明确同意并匹配当前隐私版本。后端从令牌确定会话和用户，从网关确定俱乐部和角色。一个会话只保留最后启用的店与身份。Registration ID 只以 AES-GCM 密文和用途隔离的 HMAC 留存。
- 首次绑定只发无展示内容的透传挑战，通过挂载同一 JWT 的 POST /api/v1/account/push/receipt 返回 HMAC 凭据，90 秒内证明归属后才允许业务通知。设备更换账号时，先使用新会话验证同一注册号的挑战，成功后才清除旧路由和旧挑战，旧回执不能反抢。商户还须有 staff.duty、具体业务权限及明确的角色事件订阅并集，不能用订阅替代权限。chat 需 cs.lock，dispatch 需 dispatch.write；空订阅不推送。
- 设备只收到通用提醒和不透明凭据，不含店铺、订单、消息正文或金额。响铃与振动受系统渠道设置控制，静默提示采用透传，在客户端会话存活且回执已验证时只展示应用内横幅，不保证后台必达。后台没有伪造语音。仅活动中的订单/退款进展、未读会话、符合游戏/金额/阶梯规则的待接订单、超时未接的派单提醒进入队列。
- 发送前复核当前会话、俱乐部、隐私版本、店铺免打扰、角色上下班与权限、类别、跨午夜勿扰和业务状态。主开关关闭、会话撤销或切店会销毁旧密文，切回不会恢复；POST /api/v1/account/push/revoke 只撤销本人本会话的指定随机设备句柄。GET /api/v1/account/push 不返回注册号。
- 供应商签发的 CID 先持久化，再 POST 推送。只有相同 CID 在 90 秒内最多尝试三次，异常耗尽为 UNKNOWN，已有 msg_id 仅为 ACCEPTED，原会话带签名回执才记 RECEIVED。没有公开的未签名回调或以 HTTP 200 冒充送达。生产隐私清理使用独立定时线程，不依赖发送、主密钥及财务定时任务；每轮完成后延迟 60 秒再扫描。供应商超时不会阻塞清理，仍须监测数据库可用性、扫描耗时与积压。会话过期、挑战超时、隐私版本变化会清密文，过期记录约 24 小时后分批清理。静默消息签收并不授予展示许可，服务端必须重新验证未读、勿扰和身份。
- 回退：关闭推送入口与任务，确认无在途工作，按切换时一致备份恢复应用与数据库。V019 涉及触发器和表，不能把 MySQL DDL 当成可事务回滚的语句，不运行 clean/repair。

## 渠道构建

当前构建硬阻断 JPUSH_RELEASE=true，设置密钥不能绕过。必须先由独立隔离的审计环境验证完整合并清单、所有厂商初始化组件、授权/拒绝/撤销前后网络行为，复核运行中撤销系统通知权限、离线冷启动与维护页的停用路径、页面销毁后的会话生命周期和五家厂商合并清单；经审查解除代码门禁后方可在单独的渠道作业使用该属性；与 LOCAL_DEBUG 互斥。客户端环境标识：JPUSH_APPKEY、HUAWEI_APPID、HONOR_APPID、XIAOMI_APPID、XIAOMI_APPKEY、VIVO_APPID、VIVO_APPKEY、OPPO_APPID、OPPO_APPKEY、OPPO_CLIENT_IDENTITY（厂商要求打入客户端的 OPPO AppSecret，仅限客户端标识）。这些输入会进入 APK，可被读取，绝不能用服务端密钥替代。小米与 OPPO 前缀由构建自动添加。需在极光和相应厂商控制台配置同一包名、发布证书指纹、通道及必要的通知类别/权限，核对华为项目的 AGConnect 要求，完成 SDK 隐私合规和清单复审。

渠道版仅在隐私协议有效、服务端可用、已登录、总开关已保存开启、用户单独同意、系统允许通知后显式初始化。退出、换店和协议变更停止当前链路。初始化前先保存无敏感数据的启用标记，冷启动异常恢复也会停用 SDK、清理通知、撤回采集授权并保留服务端撤销重试句柄。厂商离线下发后不能撤回已展示通知，回执缺失不能推定手机收到。验收时分别检查五个厂商的首次授权前零采集、拒绝授权、撤销、换店、锁屏与进程被系统清理后的系统送达情况。

依赖：JPush 6.3.0、JCore 5.6.0、五个同版厂商插件，华为 HMS Push 6.13.0.301、荣耀 Push 10.0.31.302。参考极光 [Android 集成](https://docs.jiguang.cn/jpush/client/Android/android_guide)、[厂商通道](https://docs.jiguang.cn/jpush/client/Android/android_3rd_guide)、[推送请求](https://docs.jiguang.cn/jpush/server/push/rest_api_v3_push)、[CID](https://docs.jiguang.cn/jpush/server/push/rest_api_v3_push_advanced)。仅本地回环协议测试不能代替渠道构建和五厂商实机验收。

## 独立静态复核（不生成渠道 APK）

仍由 `check(!pushLive)` 硬阻断 `JPUSH_RELEASE=true`，无密钥与有密钥均不能构建渠道版。常规安装包没有任何 SDK 调用。以下只描述未启用的渠道代码和测试，不代表五家已开通。

- 校验启动引导前及释放旧会话时，断开 Link、停止上次确实启用过的 SDK、清通知并撤回采集授权；从未启用时不调 SDK。停用异常保留重试标记。离线、维护或未完成复核时不恢复；恢复须有本机单独授权记录、同版协议、系统权限、当前会话返回的同一已验证设备句柄、同店同身份及已开启的服务端偏好。按下保存关闭时先作废当前会话、店铺和身份的在途授权，旧回包和离屏确认不能重新开启；如保存失败，本机仍保持停用。退出、撤权时清本机授权并保留撤销重试句柄。恢复前台立即复核，前台多窗口期间每 3 秒复核通知权限，不能代替后台、进程被杀或实机的系统行为验收。
- `:core:network:testDebugUnitTest` 中的 `PushLifecycleTest` 只用惰性替身验证暂停、撤权、重建、授权匹配、离屏确认及过期回包，不用账号、网络或厂商运行时。
- `android-app/verification/push/` 独立于所有 APK 源集。按 `artifacts.sha256` 各行 Maven 坐标准备 30 个官方 AAR 到独立只读目录，使用标准文件名 `artifact-version.aar`。这是锁定版本的静态输入，不是 Gradle 解析结果证明；变更依赖时须重新核准传递依赖、摘要及组件差异。不要向工具传入服务端配置或真实渠道清单。
- 在 `android-app/`，使用 JDK 21，`MERGER_CP` 仅包含 Android Gradle Plugin 缓存中 `com.android.tools.build:manifest-merger:32.1.0` 及其运行依赖，`AAR_DIR` 指向上面的目录。用已产生的普通 Release 合并清单复跑，不设置任何渠道开关：

```powershell
java -cp $env:MERGER_CP verification/push/PushManifestAudit.java app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml $env:AAR_DIR
```

工具仅读取已核摘要的 AAR 清单，使用无效占位符叠加渠道声明，不执行 SDK。相对普通 Release，静态合并新增 3 个 Provider、17 个服务、11 个接收器、9 个 Activity。3 个已知初始化 Provider 和 8 项敏感权限虽已移除，仍有极光 DataProvider、华为 PushProvider、小米 LogUploadFileProvider，以及 4 个可直接启动的华为和 OPPO 组件。输出 BLOCKED 是预期否决，不是放行。组件存在不等于已采集，静态合并也不能证明零采集。仍需核验真实构建依赖、已弃用的授权接口、厂商进程与完整的实体设备授权和撤销行为。
