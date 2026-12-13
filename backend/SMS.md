# 阿里云国内验证码短信

默认关闭。正式环境单独注入下列变量，仓库内不保存密钥、签名值、模板号。只授予短信专用 RAM 身份 `dysms:SendSms` 和 `dysms:QuerySendDetails`。本地测试仅绑定回环服务，不发短信。

| 变量 | 要求 |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | 包含 `prod`，不能同时启用 `local` 或 `test` |
| `DELTA_SMS_ENABLED`、`DELTA_JOBS_ENABLED` | 两项均为 `true`。后者会同时启用业务定时任务，启用前应核对现有任务清单 |
| `DELTA_SMS_PROVIDER` | `aliyun` |
| `DELTA_ACCOUNT_KEY` | 已配置的账号域 32 字节稳定密钥（64 位十六进制），不要更换现有账号密钥 |
| `DELTA_SMS_ACCESS_ID`、`DELTA_SMS_ACCESS_SECRET` | RAM 凭据。STS 临时凭据另配 `DELTA_SMS_ACCESS_TOKEN`，过期前轮换并重启 |
| `DELTA_SMS_SIGN` | 审核通过的国内短信签名名称 |
| `DELTA_SMS_TEMPLATE_LOGIN`、`DELTA_SMS_TEMPLATE_RESET`、`DELTA_SMS_TEMPLATE_DELETE` | 已审核的三用途模板编号，各仅含一个名为 `code` 的六位验证码变量，有效期 5 分钟 |

只访问阿里云国内官方服务端点，HTTPS 校验证书，禁止重定向。RPC 规范查询串含手机号和模板参数，禁止在 JDK、代理、APM 中启用请求 URL、请求头、响应体或原始异常采集；显式校验 TLS 主机名；JDK 系统属性或 conf/net.properties 开启请求日志、全方法重试、内部调试或关闭主机名校验时拒绝加载通道（包括无值开关）。响应上限 256 KiB。未配置时图形验证和发码均返回 `50300`，不生成测试码、不回显验证码，不影响其他登录方式。

## 发送与查证

- 单次图形验证、IP 与号码限频、验证码 MAC 和发码流水预留在同一事务提交；网络调用在事务外。验证码在供应商明确受理且返回有效流水号后才可用。验证码按手机号和用途绑定，最多尝试 5 次，成功仅消费一次。
- 阿里云发送接口自身不幂等。每次使用独立 `OutId`，不按超时自动补发。失败/未知返回 `50300` 并使验证码失效，按服务器冷却期重新验证后才可请求新码。
- 不开放未签名 HTTP 回执入口。使用 ACS3-HMAC-SHA256 签名主动查证，核对业务流水、号码、模板及运营商状态。迟到通知不能恢复失效验证码，旧失败回执不能撤销新码。受理不等于送达。
- 仅暂存用于查证的 AES-GCM 加密号码。任务每 15 秒扫描，终态立即清除号码，超过 30 分钟的未决记录下次清扫时标为 `EXPIRED` 并清除号码；流水 7 日后分批删除。停用前先关闭发码开关、保留清扫任务至未决记录过期。需监控长期 `SUBMITTING`、`UNKNOWN` 和 `EXPIRED` 比例。
- V016 新增账号域表 `auth_sms_delivery` 与 `auth_sms_code.issue_id`，不属于任一私域角色。回退必须停写后恢复同一时点的旧库和旧包，不能仅换旧包。真实到达率、RAM 授权、运营商签名与模板仍须在获准后联调。
