# 商家 PC 接口契约（本地候选）

## 身份、请求头与同源入口

- 仅使用当前源的 `/merchant-api/v1`。Vite 按同一路径转发 HTTP 与 WS，保留浏览器原 Host 和 Origin；不得让开发代理重写 Origin，不开启任意来源 CORS。TLS 在同机反代终止时，后端通过 `delta.merchant.public-origin` 设置唯一、完整、无路径且不带尾斜杠的 HTTPS 源；必须同时匹配回环连接、原始 Host 和提供的 Origin，不信任转发头。不要在项目内写密钥、远端地址或实收参数。
- 全部请求：`X-Client-Type: MERCHANT_WEB`、`X-Workspace-Mode: MERCHANT_MODE`、`X-App-Version: 1.0.0`。包括登录、登出和申领票据的每次写操作均带 `Idempotency-Key`（新动作生成随机 UUID；仅重试同一请求时沿用）。V057 浏览器使用同源 HttpOnly、SameSite=Strict 的 `delta_merch_sid`，不从脚本读取或拼接凭证。账户接口（登录、恢复、改密、登出）不带门店头；门店业务显式携带正整数十进制 `X-Club-Id`。响应为 `{code,message,data}`，CSV 和图片除外。
- `POST /auth/password-login` 请求 `{phone,password}` 或 `{shortId,password}` 二选一，员工本人手机号或 7–8 位短 ID。响应 `{expiresIn,clubs}`，不回传明文令牌；`GET /auth/session` 恢复，登出撤销。多店先选店，`GET /web/me` 获取 `{clubId,staffId,name,status,owner,official,permissions}`；使用实时权限并集控制菜单、按钮，服务端重新判权。切店或 40100 时丢弃旧响应、缓存及订阅，重新拉取本人投影；`POST /auth/logout` 仅撤销本次商家会话。商家、App、平台不能串用令牌。
- 商家网页 JSON 中数字型 ID、ID 数组、金额分、流水 seq 使用十进制**字符串**；超安全整数也返回字符串。提交相同的规范十进制文本，不经 JS Number 转换。金额不接收小数；费率以 0–10000 范围的整数 bps 表示。金额展现用 BigInt 按分拆元角分，禁止浮点生成金额。业务短 ID、客户端消息号与游戏账号都是文本。不要替换客户端原生契约。

## M1、M4 门店与商品

- 本地候选：`GET /reports/analytics?days=7`（或 30），仅商家网页私域在职员工 `orders.read`。返回 `{days,asOf,trend,ranking}`；按上海自然日连续至今天，逐日为 `{date,gmvCents,paidOrders,buyers,newUsers}`，按确认付款日计退款前金额、付款订单及当日去重买家，按入店日计新增绑定。排行为最多 10 个商品的 `{name,gmvCents,paidOrders}`。金额为十进制分字符串，计数为整数。
- 本地候选：`GET /invite-codes` 的私域商家网页在 `catalog.read` 基础上另有 `orders.read` 才返回 `currentMembers,paidMembers,conversionBps`。按当前有效绑定所用邀请码统计，自本次绑定后本店有确认付款的会员去重；分母为零返回 null。区别于累计加入次数，不得以历史次数或订单笔数替代。

- `catalog.read`：`GET /catalog` 含 categories、products、skus、addons、banners、announcements。商家网页读取的 targetClient 为 APP_ANDROID，approved 只表示该目标端的有效 SKU 准入。写入需 `catalog.write`；`PUT /products|skus|categories|banners|announcements` 沿用原 DTO；`PUT /addons` 用 `{addonId?,productId,name,priceCents,active}`。修改加购项会撤回对应在售准入，不能当作自动批准。
- `POST /products/batch`：`{productIds,operation,categoryId?,priceCents?}`；1–50 个互异 ID，ON/OFF、CATEGORY（仅附 categoryId）、PRICE（仅附 priceCents）、COPY、DELETE。返回 `{count,copies}`，复制为下架草稿且不继承准入；删除只归档，保留历史关联。NORMAL/CONSULT/PAUSED 是另行切换的三态门禁。
- `GET /storefront` 返回 name/hours/notice/priceListId/priceListUrl；`PUT /storefront` 写 name/hours/notice/priceListId（清空价目图传 null），不提交 licenseId，不接触证照原件。证照仅 `GET /license` 确认 canManage/canPublish/revision 后，店主按 revision 调 `POST /license/{revision}/publish?redacted=true`（multipart file，已脱敏，≤2 MiB）或 `/revoke`。缺必要密钥时不能发布。顾客端回显仍由 `/api/v1/club/storefront`、`/api/v1/club/license` 的顾客身份查验；不向顾客端送商家令牌。
- `POST /media` 上传已授权门店图片（multipart file，不传 scope）。`GET /media/library?offset=0&limit=30`（最多 50）返回 items/hasMore；项为 mediaId/label/pinned/mime/bytes/revision/references/truncated/url。只罗列有商家上传凭据的本店图片，不从头像、聊天、举证、语音或来源不明的历史素材反推归属。按 url 用带鉴权的 fetch 取图，限制本源。引用为 PRODUCT、PHOTO、BANNER、NEWS、PRICE_LIST 的可变引用，不含交易快照。
- `PUT /media/library/{mediaId}` 携带 `{label,pinned,revision}`。原地替换先上传新图片，`POST /media/{mediaId}/replace` 携带 `{replacementId,revision}`，只重指可变引用、保留旧图，涉及商品时撤销 SKU 准入。`POST /media/library/archive` 用 `{items:[{mediaId,revision}]}`，只允许 1–50 个无可变引用素材批量归档。过时 revision 或超出 500 个可变引用时拒绝重指。不要把归档表示为物理删除。

## M1 财务专题与 M3 客服订阅

- `finance.read`：`GET /reports/operations?from=YYYY-MM-DD&to=YYYY-MM-DD&offset=0&limit=50`，上海已结束自然日，两端包含、最长 31 天，商品每页最多 100 行。current/previous 分别为本期和前一等长周期，returningCustomers 指在该周期开始前已有实付订单的支付用户；couponOrders 按实付且优惠券抵扣额大于零计。refundBps 为支付订单中截至本次读取已有原路实退的订单占比，分母零时为 null。products 为按商品的退款队列，refundReasons 只分受理类别，不返回自由文本。daily 沿用财务事件日口径，cashMarginCents 为当日实收减当日实退、净现金服务费及达人当日分成，不表示最终到账或已通过外部渠道对账。按相同日期取 `/reports/operations.csv`，仅导出白名单列，超过 5000 种商品需缩短日期。客服提成表权限独立。
- `cs.lock` 在岗客服：同源 POST `/ws/ticket`，请求 `{}`（队列）或 `{conversationId}`（已指派且未关闭的会话）；30 秒内在同源 `/merchant-api/v1/ws/chat` 建立 WebSocket，子协议数组 `['delta.chat.v1','ticket.'+ticket]`。服务端只回显静态子协议；不得放 bearer 到 URL、子协议、消息或日志。连接成功后发送纯文本 PING，收到 PONG 即通过当前在岗与指派校验；QUEUE 仅提示刷新队列，MESSAGE 携带 conversationId/messageId，不含客户正文。使用 `GET /conversations/{id}/messages?after=最后已接收游标` 追补，去重后再更新游标；发消息和标记已读走原鉴权 HTTP POST，使用稳定 clientMessageId 和幂等键。断线重新申请新票、重新握手后补拉，登出/下班/撤权/转接后停止原订阅。
