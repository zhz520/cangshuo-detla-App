# V048 · Android 第三方登录与首次绑手机

## 边界与启用前提

- 只给 **App 账号**签发会话，平台和商家 Web 不接受。保留短信和短 ID 密码登录；新增微信开放平台**网站应用**、QQ 互联网站应用、Sign in with Apple **Services ID**。使用系统浏览器，不是原生厂商 SDK；微信网页扫码可能需要另一台设备。没有鸿蒙登录入口。A10 的客户端版本类型与此无关。
- 默认全关。仅在服务端按渠道设置 `delta.oauth.<wechat|qq|apple>.enabled=true`、`.id`、`.secret`。Apple 的 secret 是签发给 Services ID 的有期限 ES256 client_secret，需按期轮换；不把私钥、口令、授权码、会话或渠道令牌放进仓库、APK、示例、日志。未配渠道或缺安全前置条件返回 HTTP 503 / `50301 PROVIDER_NOT_CONFIGURED`，不生成模拟成功响应。
- 复用既有受控 `delta.account-key`（独立于 JWT 的服务端随机 32 字节密钥，无内置值；不要改现值）。按用途、渠道和 client ID 隔离 HMAC；换密钥、换 client ID 或迁移上游主体标识前必须单独审查绑定与防重建索引。首绑还需独立的阿里云 `delta.sms.template.oauthbind`（不得复用登录、重置、注销模板）及原有短信服务；未开通时不允许绑定，不能用普通登录码代替。模板必须明确提示绑定行为及验证码不得泄露。
- 回调域名固定 `https://club.idcgov.cn`。在各提供方登记下列精确路径和 HTTPS 域名。回调无通配反代，不得开放到平台站或商家站，不能复用邀请链接。登录页只有系统浏览器出站，不添加自定义 scheme。启用前须单独审查站点 7 的回调日志隔离和所有上游代理、错误日志、客户端 HTTP 调试、APM 的脱敏；禁记原请求行、query、原始 URL、表单、请求体、凭据和响应内容。特别是微信和 QQ 的 GET 会携带一次性 code/state。回调页不能经 CDN 缓存或注入第三方脚本。仅上述核验全部通过后才允许设置 `delta.oauth.returnsredacted=true`，这项声明**不代替**实际日志配置。本包不变更任何网关，不启用真实渠道。
- 只有按受控渠道实测注册与域名回调、短信送达、浏览器返回、授权取消、首次绑定、复登、停用、注销后防重建，才能验收真实登录；本地隔离用例不会向渠道发请求。

## 接口与交互

App 使用原有匿名 `APP_ANDROID` / `PLAYER_MODE` 版本头、构建号和 `Idempotency-Key`，无 bearer。四步均为 JSON `POST /api/v1/auth/oauth/{wechat|qq|apple}`。请求状态仅属于当前匿名会话；不能传 openid、主体 ID、昵称或外部 token 冒充认证。

1. `START`：设备生成 32 字节随机 verifier，发送 `action,challenge`；challenge 为 verifier 文本的 SHA-256 经无填充 Base64URL 编码。后端返回 `flowId,authorizationUrl,provider,expiresIn`。App 仅允许三家固定 HTTPS 页、精确参数与回调地址。设备 S256 仅保护 App 与自有授权中转层，不假定第三方接口支持 PKCE。
2. 浏览器授权后，微信/QQ 以 GET 回到 `/api/v1/auth/oauth/wechat/callback` 或 `/api/v1/auth/oauth/qq/callback`，Apple 以 form POST 回到 `/api/v1/auth/oauth/apple/callback`。仅接受单值 code、state，限 4 KiB。服务端先独占 state 和授权码，再到固定渠道地址换取身份；校验 QQ 关联的客户端 ID，Apple 仅信任固定 JWKS 签名、issuer、audience、nonce、时间一致的身份令牌。任何失败需重新授权。成功页只显示 8 位一次性回执，**不得泄露**；不把登录令牌重定向回 App。
3. 用户返回 App 输入回执。`FINISH` 发送 `action,flowId,verifier,receipt,deviceName`。5 分钟有效，最多错 5 次。已绑定且账号有效则返回原登录结构；否则只返回 `PHONE_BINDING_REQUIRED`，无登录态。外出超时按现有租约重新检查政策，只有同一匿名会话且协议未变才恢复未过期的流程提示；不持久化到磁盘，不保存手机号、短信或浏览器回执。进程退出需重来。
4. `SEND` 发送 `action,flowId,verifier,phone,challengeId,answer`（沿用图形挑战与统一限频）。`BIND` 必须明确 `confirm=true`，发送 `action,flowId,verifier,phone,code,deviceName,confirm`。首绑 5 分钟，只认同一流程独立短信；若手机号已注册，绑定至明确验证的原 App 账号，否则按短信注册规则开户。限制每人每渠道单绑定、同渠道主体单账号；禁止覆盖或自动合并。绑定成功才签发正常 App 会话，不分配俱乐部、员工或平台权限。

`40101 OAUTH_INVALID` 不区分失效授权、重放、撤权或已注销主体；`40908 OAUTH_LINK_CONFLICT` 不暴露另一账号；`42600` 沿用强制更新策略。平台维护时禁止绑定；冻结、待注销、已注销用户不能凭第三方授权建立会话。注销清除 OAuth 绑定与关联流程的主体索引，仅保留无账号关联、无时间戳、以密钥 HMAC 为基础的域隔离不可逆拒绝摘要，防止换手机号重建。现有财务/订单留存规则不变。

## 渠道注册与外部验收清单

- **微信**：按[微信开放平台网站应用](https://developers.weixin.qq.com/doc/oplatform/Website_App/WeChat_Login/Wechat_Login.html)登记网站应用的授权回调域。本实现固定 `qrconnect` + `snsapi_login`，仅用服务端换码返回的 OpenID，不接受公众号静默授权或移动 SDK 的凭据。应用类型区分见[腾讯云开发微信登录文档](https://docs.cloudbase.net/authentication-v3/method/wechat-login)。微信开放平台原始协议页在本轮未能在线复核，启用前须用已获准的网站应用对照当期回调规则及扫码体验再验，不能仅凭合成响应放行。
- **QQ**：逐项核对[网站服务端授权码](https://wiki.connect.qq.com/使用authorization_code获取access_token)的登记域名、state、两次 redirect_uri 一致性，以及[OpenID](https://wiki.connect.qq.com/获取用户openid_oauth2-0) 的客户端 ID。使用 `fmt=json`，不是 Android SDK 的 token 回传。
- **Apple**：在[网站登录配置](https://developer.apple.com/help/account/capabilities/configure-sign-in-with-apple-for-the-web/)中把 Services ID 关联开启此能力的主 App ID，登记域名和完整返回 URL。使用[授权请求](https://developer.apple.com/documentation/signinwithapplerestapi/request-an-authorization-to-the-sign-in-with-apple-server.)的 code 模式与 form_post，不索取用户档案。后端[换码](https://developer.apple.com/documentation/signinwithapplerestapi/generate-and-validate-tokens)并[核验签名和身份声明](https://developer.apple.com/documentation/signinwithapple/verifying-a-user)，audience 与该 Services ID 一致。
- **本地覆盖**：自有 HTTP 与隔离 MySQL 验证默认拒绝、QQ 回执与绑手机、重复授权和并发兑换、账号冻结与待注销、注销清理；测试传输层用合成响应核对微信与 QQ，使用本地临时签名和合成 JWKS 核对 Apple 正反例。Android 单测覆盖 URL 白名单与设备 S256；不等同于三家真实往返、真实短信或真机验收。若上游审批要求使用移动应用 SDK，另行按包名和正式签名申请移动应用资质，不能把网站路径当作已完成移动 SDK 接入。
