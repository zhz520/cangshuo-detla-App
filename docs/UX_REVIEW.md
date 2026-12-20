# V057 商业体验评审｜从进店到履约

## 基于 f795fb5 的纠偏与复测

旧版把内部状态当成产品信息：等待时解释会话恢复，首页搬进了网页搜索、重复推荐和多层筛选，反而遮住了商品。设计从用户下一步要做什么开始，不从接口返回了多少字段开始。以下检查优先于历史建议。

| 场景 | 复测标准 |
| --- | --- |
| 双后台冷启、续登 | 一处加载；失败才给下一步；不显示技术旁白，不重复转圈 |
| 安卓清数据冷启 | 在 360dp 宽度下分别点击两份协议、从正文返回；每份独立可聚焦，触控高度至少 48dp。只读不算同意，拒绝退出后下次仍询问；同意后同版重开不再弹 |
| 登录 | 主动登录时确认，取消不登录；看完协议表单仍在；有效续登不重复问。返回、深链不能绕过登录 |
| 资料 | 默认或系统选图、昵称、性别可跳过。取消选图不改原图。确认才上传；失败不标成已保存 |
| 选店 | 未绑定显示可用官方体验行；已绑定只看已授权店。头像查看、按钮进入，跨店必须先明确切换并重新鉴权 |
| 首页 | 店名、搜索、通知单行对齐，搜索独立页；轮播不挤占商品列表，首屏能看标题、价格与图 |
| 底栏点击 | 依次点五个图标、复点当前项、快速连切；只响应点中的图标，不放大、不重置列表；从详情返回不重播。页面本身不做过渡 |
| 下拉刷新 | 在列表顶部拖动，观察墨色外环、金色内环和四芒星；未过阈值松手收回，过阈值只发起一轮刷新。首屏、后台轮询不拉开刷新头，不叠两个进度 |
| 主页面比例 | 360dp 宽度并排比对五页：页边距 16dp，标题栏至少 56dp，横排商品和达人图 96dp、图文间隔 12dp，同级标题 16sp；分类只有一项时不重复推荐，个人短 ID 不与店名争宽度 |
| 导航与弱网 | 手势/三键、放大字体、小屏分别检查。Tab 即时切换，局部加载和列表布局切换分开，次页进退约 0.4 秒 |

首次说明按真实处理行为编写，不照抄其他 App 的 SDK、权限或收集范围。依据：[个人信息保护法（第十四、十六、十七条）](https://www.cac.gov.cn/2021-08/20/c_1631050028355286.htm)、[App 认定方法](https://www.cac.gov.cn/2019-12/27/c_1578986455686625.htm)、[必要个人信息范围规定](https://www.cac.gov.cn/2021-03/22/c_1617990997054277.htm)。正式发行前由运营方核对处理者及联系方式、保存期限、权利行使渠道、登录必要性；客户端门禁不替代后端鉴权。

启动图与安全区按 Android [NinePatch](https://developer.android.com/studio/write/draw9patch)、[系统启动屏](https://developer.android.com/develop/ui/views/launch/splash-screen)、[Compose Insets](https://developer.android.com/develop/ui/compose/system/insets-ui) 检查。以下为前一版静态评审，不是本轮真机结果。

## 初次评审

**优先验证三件事**：指定达人后选规格不丢失人选；支付返回不重复扣款；切店或撤权后看不到上一身份的内容。其次验证找商品、找会话、处理待办是否更快。

2026-12-19 06:36（UTC−08:00）· `codex/commercial-experience-ccf896f` · 基线 `ccf896f` → 本地候选（下表保留初次静态核查时间点）。本文只做调研与静态核查，不代表页面已改完、已编译或验收通过。
**读法**：「源码」是看到的实现，箭头表示路径或对比；「建议 / 验收」是待验证的目标。数字尺寸是本项目建议，不是从截图测得。

## 1. 调研：哪些设计值得借用

[Art Design Pro 仓库](https://github.com/Daymychen/art-design-pro)｜下表为初查的 main 源码与公开文档。集成时按 [开源版提交 f3aaf58](https://github.com/Daymychen/art-design-pro/tree/f3aaf58eec1a0e988f162352c33862327a484f95) 取源码，保留两站各自的 [平台许可](../admin-web/public/art-design-pro.LICENSE.txt) 和 [商家许可](../merchant-web/public/art-design-pro.LICENSE.txt)，随静态制品分发。

- 平台总览 [ArtStatsCard](../admin-web/src/components/art/ArtStatsCard.vue) 保留统计卡结构，改用整数分格式化后的原文，不做浮点滚动。七处列表在 [CrudToolbar](../admin-web/src/components/eladmin/CrudToolbar.vue) 适配 ArtTableHeader 的密度菜单和列控制，保留关键列与本地权限。
- 商家订单 [ArtTimelineListCard](../merchant-web/src/ui/art/ArtTimelineListCard.vue) 保留时间轴组件和可滚动上限，以事件 ID 区分同秒记录，沿用后端分页。未引入上游示例数据、在线图标服务或权限体系。

| 源码 / 文档 | 可见机制 | 在双站的取舍 |
| --- | --- | --- |
| [主布局](https://raw.githubusercontent.com/Daymychen/art-design-pro/main/src/views/index/index.vue) · [顶栏](https://raw.githubusercontent.com/Daymychen/art-design-pro/main/src/components/core/layouts/art-header-bar/index.vue) | 侧栏、顶栏、内容和全局组件分置；菜单模式决定面包屑和快捷入口 | 平台保留模块定位，商家常显当前店、在岗状态；窄屏先收导航，不藏身份 |
| [配置](https://raw.githubusercontent.com/Daymychen/art-design-pro/main/src/config/index.ts) · [主题分层说明（商业版）](https://www.artd.pro/docs/zh/pro/frontend/ui/layout-theme.html) | 开源配置把亮、暗、跟随系统与四种菜单布局分开；商业版文档另述语义变量 | 保留两站自己的主题入口；背景、文本、分隔、焦点、图表按用途取色。切换主题不能改变危险操作含义 |
| [工作标签](https://raw.githubusercontent.com/Daymychen/art-design-pro/main/src/components/core/layouts/art-work-tab/index.vue) | 依当前项、固定项及左右邻项决定可用动作 | 关闭当前页后落到仍有权的相邻页；批量关闭不误关固定项，不把旧门店标签带到新店 |
| [搜索栏](https://www.artd.pro/docs/en/guide/components/art-search-bar.html) · [表头工具](https://raw.githubusercontent.com/Daymychen/art-design-pro/main/src/components/core/tables/art-table-header/index.vue) | 搜索栅格可响应宽度；刷新、密度、列控制独立于业务按钮 | 筛选、批处理、视图设置分行分组；折叠后显示生效条件，避免在旧结果上执行新查询的操作 |
| [表格](https://raw.githubusercontent.com/Daymychen/art-design-pro/main/src/components/core/tables/art-table/index.vue) · [useTable](https://www.artd.pro/docs/en/guide/hooks/use-table.html) | 加载时不渲染空态；新增、编辑、删除有不同翻页策略 | 新筛选回首屏，编辑保留页，删空回前页；先清失效勾选，再允许批量操作 |
| [折线图](https://raw.githubusercontent.com/Daymychen/art-design-pro/main/src/components/core/charts/art-line-chart/index.vue) | 颜色、图例、提示和图高分开配置 | 指标卡决定趋势口径；图旁保留可读明细，不能仅靠悬停或颜色辨认金额 |

[UI Notes](https://uinotes.com/)｜在浏览器逐张查看下列公开静态样本。图库完整列表可能要求登录，部分原图直链不可读，故链接到样本页。仅据可见区域分析，不推断动效、接口或当前版本行为。

| 样本（站内版本） | 看到了什么 | 转化为本项目的决策 |
| --- | --- | --- |
| 京东 v12.2 [0010](https://uinotes.com/pin/514234455775920427) · [1066](https://uinotes.com/pin/157066783922059623) | 搜索、横向分类、快捷入口上下分层；会员福利以同构网格对齐条件和动作 | T1 把搜索移出小图标区；P25-VIP 对齐权益与解锁条件，不复制促销堆叠和领取按钮 |
| 微信 v8.0 [018](https://uinotes.com/pin/452268498497512840) | 头像旁两行主次文本，右边独立放时间和静音标记，提及信息局部突出 | T4 先识别会话再读摘要；长名称让位给时间和未读，不把每条消息包成卡片 |
| 美团 v12.7 [0019](https://uinotes.com/pin/795173712756146016) · 美团外卖 v7.85 [057](https://uinotes.com/pin/844204445208027654) | 位置紧邻搜索，服务按组排列；筛选有可移除条件、分组标题和高亮选项 | 位置换成当前店；T2/P09 分组展示游戏、平台和价位，撤销一个条件不清空其余条件 |
| 小红书 v7.57 [096](https://uinotes.com/pin/457545310283117944) · [115](https://uinotes.com/pin/215223984077807243) · [269](https://uinotes.com/pin/542511712332353954) | 搜索词与补充词字重不同；商品详情上方有分段、下方弹层把分享和站内操作分行；榜单分类后紧跟名次 | P10 强调匹配片段，不编造热搜；P11 主交易与次操作分层；P24 缩短装饰头图，首屏露出榜首 |

## 2. 工程对照：先保留能力，再调整布局

取证：`git show ccf896f:android-app/core/model/src/main/java/cn/zhanxingge/club/core/model/AppRoutes.kt`，同法读取根导航和各 feature；用 `git diff ccf896f` 对照修改，另读 `git status -uall` 所列新组件（差异命令不含未跟踪文件）。
[AppRoutes.kt](../android-app/core/model/src/main/java/cn/zhanxingge/club/core/model/AppRoutes.kt) 的 `ALL_PAGES` 两侧均为 **70 项**，不是旧注释的 66。按 [XingGeAppRoot.kt](../android-app/app/src/main/java/cn/zhanxingge/club/XingGeAppRoot.kt) 分派核对：
- 54 个 `composable(AppRoutes…)` / `workspace(AppRoutes…)`，14 个常驻 Tab（玩家 5、达人 4、商家 5），另有 P01 同意门禁和 P00 维护分支。标签切换不等于压入新详情页。
- `DIRECTORY` 只见常量，非第 71 个页面。另查到 `account_reset` 字符串路由、首次邀请码门禁、强更拦截和身份切换弹层。注册不等于有入口，详见下表。

| 区域 | ccf896f → 工作树源码 | 建议 / 验收（均未实测） |
| --- | --- | --- |
| 平台站 | `AdminApp.vue` 原有分组菜单和 `TagsView` → 增加 `CommandMenu`、外观控制、窄屏抽屉；`CrudToolbar` 可清选择 | Ctrl/⌘+K 后方向键、Enter、Esc 全程可用；中文输入法确认不误跳。关抽屉回触发点；无权菜单不出现在搜索、标签或直达页 |
| 商家站 | `MerchantApp.vue` 原模块导航和页签 → 按会话 epoch 挂载 `WorkspaceFrame.vue`；M2 接入 `WorkDialog` | 订单筛选未应用时标明；打开审批仍能核对订单号、退款单号、金额、决定。切店后搜索、详情、选中项、在途响应一并失效 |
| 双站经营 | 原 A1 经营大盘、M1 概览 → 各接 `AnalyticsPanel.vue`，分别为 `TrendChart` / `TrendPlot`，见 `OperationsAnalytics.java` | 上海时间近 7/30 天逐日核对：平台新注册≠门店新入店，退款前实付 GMV≠安卓今日净额。平台看俱乐部、商家看本店商品；缺凭证报错，不画零线 |
| 安卓公共层 | `XingGeAppRoot` 原玩家未读布尔值固定显示 1 → `NavigationItem` 按会话汇总，T4/W6 可显示 99+；`AppComponents.kt` 提供搜索、选项、空态 | 标题、列表、底栏同一范围对数；0 隐藏，超过 99 读屏仍报真实数。系统返回先关弹层，详情退回原 Tab 和滚动位置，切身份不沿用前一身份缓存 |
| 安卓选购 | `PlayerTabsScreens.kt` 原 T3 选服务直达 P13 → `designate` 后先到 P11；`UnifiedProfileScreen.kt` 也走详情 | 指定路径多一步用于核规格，不得静默变系统派单；另从普通商品进 P11，不应残留上次人选、加购项或价格 |
| 安卓订单 | `PlayerTradeScreens.kt` 原状态列表 → 近期搜索、档案入口；`PlayerInteractions.kt` 加细支付与退款进度；`AppLiveStore.action` 写前重读 | 同一笔单被更新后，旧详情上的取消、验收、退款不得直接执行；提示刷新重选，不能只换成功文案 |

## 3. Android 全路由验收矩阵

下列代码使用目录里的连字符形式。中列为源码定位，右列才是重构目标；同一行覆盖多个入口时须逐一走查，不能只验默认态。

### 进店、找服务、选达人

| 路由 | 源码 / 入口 | 建议 / 验收 |
| --- | --- | --- |
| P01 · P28-AGREE · P28-PRIV | `PrivacyConsentScreen` 和协议正文，位于账号会话之前也可读 | 先展示版本与两份可点正文；返回保留待确认状态。拒绝退出，不默认勾选；升级协议重新确认 |
| P00 · P03 · `account_reset` | `EntryRoot` 维护、登录；`LoginScreen(resetOnly)` 复用找回密码 | 维护只给刷新、允许的登录查单；正常登录保留密码、短信、注册、找回与可用的微信/QQ 入口。授权取消留在当前步，键盘不挡错误和提交 |
| P03-A · P03-B | 性别 → 游戏偏好 → T1；未见常规登录主动导航到 A | 先确认产品入口；保留跳过，游戏来自本店、最多 5 项，空目录可完成。不能把内存选择当成已保存资料 |
| P05 · T1-OFF | `FirstLaunchEntryGateScreen`、`InvitationPanel`、`OfficialExperienceScreen`；独立体验页受 demo 限制 | 文字码或本机扫码 → 店名预览 → 明确确认；登录返回仍核对同一邀请。未绑按配置进官方空间，不把 T1-OFF 当作每次启动必经页 |
| P06 · P07 | 门店管理与主页；置顶、免打扰、退店、服务与达人 | 当前店固定标识，搜索只找已加入店。退店先核未完单、售后和资金，失败说明阻断项；主页保留亮照、价目表和客服直达 |
| P07-LIC | `LicenseScreen.kt`：经营者亮照、`SecureDocument`、图形验证 | 主体、信用代码、门店分行；无副本和查验失败分开提示。5 位码可换；副本 60 秒、收起或切后台后不可继续露出 |
| T1 | `HomeTabScreen`：店头、购物车、公告、`StoreSearchEntry`、轮播、快捷入口和商品流 | 首屏先看店名、搜索、可选服务；无轮播不占空白。滑动时停止自动翻页，点撤架商品原位提示；快捷入口只用本店配置 |
| T2 | `CategoryTabScreen`：顶部分类、精选轮播、平台/价位/排序、列表与网格 | 精选可补入本店其他游戏，和筛选结果分区；有条件时优先露出匹配商品。切网格不清筛选，零命中可重置，失败可重试 |
| P09 | `PriceSheetScreen`：规格报价 / 商品浏览，分别可到 P13、P22 或 P11 | 同列对齐规格、单位和金额；点规格复核准入：正常去确认，仅咨询带商品卡到售前，暂停不可买。报价失败不能显示为零元 |
| P10 | `SearchScreen.kt`：商品/达人分页、`historyScope`、达人状态过滤 | 从 T3 进默认搜达人；切类保留词。已加载无匹配但有下一页时可继续找；清历史只清当前账号本机本店。慢响应不覆盖新词 |
| T3 · P18 | `TalentTabScreen`、`UnifiedProfileScreen` 和指定服务选择层 | 头像、昵称、状态、游戏、指定费优先，试听与关注独立热区；切人停旧音频。忙碌/离线不可指定，服务、评价、私聊与选规格各自可达 |
| P23 · P23-DETAIL | `AnnouncementsScreen` / `AnnouncementDetailScreen` | 分类和置顶先于摘要；详情正文优先，关联商品重新核对再进 P11。撤回、失效、网络失败均能返回原列表 |

### 交易、支付、订单与客服

| 路由 | 源码 / 入口 | 建议 / 验收 |
| --- | --- | --- |
| P11 | `ProductDetailScreen`：规格价差、增值项、收藏、评价、客服与购买模式 | 图下先见标题、价格、计价单位；已选规格有文字和勾选。改规格立即撤旧报价；指定只显示商品小计，禁普通加车；仅咨询、暂停、核对失败各有不同底栏 |
| P12 | `CartScreen`：按 SKU 勾选、改量、清空，`loadCart` 回读 | 行内呈现规格和增值项，底栏只算勾选项；0 项、失效项、超过 30 项不得结算。清空二次确认，部分失败按回读保留剩余项；加载失败不冒充空车 |
| P13 | `CheckoutScreen` → `BasketForm`、动态字段、优惠券、批量建单 | 按服务逐项补资料，缺项定位到行；改券、指定、加急或数量先让旧报价失效。服务端实付与逐项金额齐全才提交；连点只产生同一批订单 |
| P14 · P15 | `CashierScreen`、`WeChatCashier`、`PaySuccessScreen`；真实支付开通不能由页面名推断 | 金额和单笔/合并范围先于按钮；未开通明确阻断。外部返回只查原单，PENDING 等待、REVIEW 核验、CLOSED 查详情；仅本会话匹配且正式查单 PAID 才显示正式成功，返回不再建单 |
| P17 | `MyOrdersScreen`：全部、待支付、进行中、待验收、已完成、售后；状态与进度分离 | 单号/商品/规格搜近期；等待接单和服务中同组不同文案。每单一个主动作，取消、验收、退款须核金额和后果；查单不等于重新支付 |
| P17 内售后 | `ServiceSheet`、`OrderTimeline`、`OrderPaymentRecord`，不是新路由 | 展开看原支付、履约、退款时间线；保留换人、投诉私证、订单群、售后、匿名图评。申请、异人复核、渠道处理中、已退、驳回和失败不可共用成功态 |
| P28-ARCHIVE | `OrderArchiveScreen.kt`：本人历史已付账单与 `ArchiveActions` | 明示原店和账单范围；退店后查单、限额退款、投诉及可用复核不重新绑定；翻页回来定位原单，不把档案变成跨店商品入口 |
| T4 · W6 | `MessageTabScreen` 和 `BoosterMessagesScreen` 共用会话源；T4 有未读、订单群、客服、私聊筛选 | 时间右对齐，摘要一行；未读、已结束、归档可辨。T4 搜最近消息或订单，W6 保留听单入口；两端全部已读均应说明包含筛选外会话 |
| P22 | `ChatRoomScreen`：售前/售后、私聊、订单群；`RoomCards` 发商品/订单 | 键盘出现时输入框与最后消息可见；上翻不抢滚动，发送失败保留内容。卡片复核本店归属，归档只读，客服结束后可评价，已评不重复提交 |

### 我的、会员、设置与合规

| 路由 | 源码 / 入口 | 建议 / 验收 |
| --- | --- | --- |
| T5 · P26 | `MineTabScreen`、`PersonalProfileScreen` 复用统一主页 | 先身份和当前店，再近期订单、收藏、成长值、常用工具；角标直达对应状态。本人编辑与访客操作互斥，读失败用「—」而非 0 |
| P26-GAME · P26-FAV | 游戏名片、本店收藏商品和关注达人 | 名片按游戏、区服、段位排列；保存失败保留输入。失效收藏重新核对，取消后同步详情与我的，切店不串关注 |
| P24 | `RankingScreen`：老板/打手，日/周/月/总榜，接单/好评 | 周期和指标常显，前三不足不补位；隐身不露昵称头像或消费细节。快速换榜和下拉后，榜首、列表、本人名次同一口径 |
| P25-VIP | `VipPrivilegesScreen`：成长、等级预览、权益与榜单 | 当前等级和预览等级分开；明确已生效/待解锁，预览不改权益。无配置能重试；从打手榜返回后不把打手排名当会员榜 |
| P28 · P28-E | 设置中心与资料编辑 | 按账号、通知、隐私、工作台、合规分组；深色、隐身、个性化开关回读一致，未成年保护不是可绕过的开关；退出独立确认 |
| P28-AV · P28-BG · P28-U | 头像、背景、用户名 | 先预览裁切再提交；取消不覆盖旧图，本店改名明确影响范围；失败保持草稿，回主页同步 |
| P28-SEX · P28-BDAY · P28-CITY · P28-BIO | 性别、生日、城市、签名分项编辑 | 当前值预填，保留保密选项和城市手输；日期合法、签名不被键盘遮挡，取消不误保存 |
| P28-G · P28-PERM | `PushSettingsScreen`、`SystemPermsScreen` | 分身份显示推送与跨夜勿扰；同起止不提交，切身份询问未保存项。系统通知、麦克风真实授权与相机/相册按次使用分开，拒绝后可继续其他任务 |
| P28-F · P28-FB · P28-ABOUT | 安全、反馈举报、版本与协议 | 当前设备可识别，下线、改密、注销申请/撤回分别确认；反馈提交后显示编号，不索取敏感凭证。更新失败可重试，协议可回看 |

### 达人、商家和推广工作台

| 路由 | 源码 / 入口 | 建议 / 验收 |
| --- | --- | --- |
| W0 · W8 | `ApplicationForm`、`BoosterCard.kt` | 入驻先核成年实名和本店招募，再交证明与承诺书；公开主页和审核材料分区。新语音可试听、撤回，未发布前仍显示旧卡，不能自审 |
| W1 · W13 | 接单大厅、`LockedListeningControl`、`ShiftSettings` | 上下班、听单状态先于筛选和排序；区分无单与筛空。跨夜标开始日，拒通知不假开锁屏听单；跨店忙碌 40901 回读，不跳履约 |
| W2 · W3 | 我的接单 → 履约详情，含协同邀请和 `Collaboration` | 搜索注明当前列表；接单后按订单 ID 定位，未同步可刷新。队友、分成、满员开单、接力/全队换人按阶段展示；提交验收后回查玩家端 |
| W7 | 达人中心 → `BoosterLedger`，W6 见消息行 | 可提现、待结算、冻结、追偿分列；进入提现核对实名账户、金额和渠道，处理中不切渠道、不重复申请，退押限制保留 |
| M0 · M1 | 入驻预申请、授权协议、工作台、`MerchantReminderInbox` | 材料、签署、审核、开通收款分别显示；通过不等于可收款。店名/在岗置顶，今日净额与七日趋势分开，待审、待接待可直达，不编造缺日 |
| M1-2 · M1-3 · M1-5 | 邀请与招募码、门店装修、阶梯语音 | 顾客码和招募码分清用途，停用前确认，失效不分享；轮播、公告、价目表和亮照公示件回玩家端复核，原件不公开；语音策略遵守下班/勿扰 |
| M2 · M2-NEW | `MerchantOrders.kt`：订单、退款、投诉、换人、指派、归属改判、代客建单 | 审核并列订单、证据、退款额和责任人；改判必填理由。代客单复核老板短 ID、规格、数量，只生成待支付单，老板本人付款 |
| M3 · M3-2 | 客服队列、锁客、业绩榜 → `MerchantCsChatScreen` | 接入、转接、结束分开；显示 5 小时互斥归属剩余时间，转接不重置。40902/40903 分别按服务端原因提示，不抢占；失去在岗权限即停发 |
| M4 · M4-NEW | `MerchantCatalog.kt`：商品、达人和复审、新建服务 | 批量操作常显选中数和范围；草稿 → 加规格 → 准入审核 → 可售。调价重审、复制为草稿；直购/仅咨询/暂停须与 P09、P11、P12 一致 |
| M5 | `MerchantFinance.kt`：分账、抵扣金、提现、退押、追偿、员工、角色、排班、推广 | 按权限分区，抵扣金不可提现。申请、审核、给付核验分阶段；角色变动即时刷新入口，不允许通过旧弹层越权提交 |
| PR1 | `ReferralPanel.kt`：推广员独立看板 | 有效引荐、单日核验、月结、发票、申请与回单分层；预估不作到账，缺证据不展示金额，未知结果用原请求核对 |

## 4. 集成验收：按风险排序，尚未执行

**P0｜先验证业务边界**

1. **双站会话**：对照 `PlatformSession.java`、`MerchantWebAuth.java` 与两站 `core/api.ts`。平台和商家各自使用 HttpOnly、Secure、SameSite=Strict Cookie，路径分别为 `/platform-api/v1`、`/merchant-api/v1`。同源刷新可恢复，退出清本站，另一站不串登；不把会话凭据写入 URL、前端存储、日志或导出。
2. **安卓会话**：`IdentityController.java` 为 2 小时访问期、30 天绝对刷新上限，轮换不重新起算 30 天。`MobileSessionRecovery` 合并并发恢复，`TokenVault` 保存新凭据；断网可重试，刷新失效回登录，强更优先。退出/换号后迟到的刷新不得复活旧身份。
3. **隔离与权限**：切店、切角色或撤权后，用旧入口回访搜索、收藏、会话、报表和审批；校验 `X-Club-Id`、成员绑定、员工在职/在岗及多角色 RBAC。前端过滤不能代替服务端校验。A1.read 看总览、A5.read 控分账字段，汇总导出另核超级管理员；商家趋势限有 orders.read 的非体验店。
4. **交易**：只认自有服务端分值（BIGINT cents）与基点（INT UNSIGNED bps），禁浮点算账；已知未成年人任意金额拦截 40319。建单、预付、分账、退款、提现、锁客用 `Idempotency-Key` 加数据库行锁/唯一约束；超时先查原结果，不换键重放。
5. **资金**：正式收佣仅 `WECHAT_ISV_PS`，商家零现金预充；原路退款初审、终审异人，出款前占额防超退，退客、退佣分单跟踪。无商家线下退款；体验数据不进入实收、分账、提现或推广结算。

**P1｜排版与交互**

- Android 用 360/412 dp 宽、字体 1.0/1.3×、明暗各验：左右 16 dp、组内 8 dp、组间 16–24 dp；标题 18–22 sp、正文 14–16 sp。长标题最多两行，金额、单位、状态和主动作不截断；窄屏改换行，不缩小金额。
- 参照 `AppTopBar` 最小 54 dp、`SearchPillField` 和 `ChoiceStrip` 最小 44 dp；小图标保持透明无灰底，建议触控区至少 48 dp，提供读屏名称与选中态。底栏避开手势区和键盘，末行可滚到按钮上方。
- 双站在 1440/1024/900/390 px 检查：≤900 px 抽屉可用键盘开合；内容间距 16–24 px，指标卡窄屏换行，仅表格区域横向滚动。金额右对齐，危险操作不用主色伪装；弹窗获焦、关闭还焦。
- 首次加载用等高骨架；同店刷新保留可读内容，失效数据禁写。无数据、筛空、加载失败、无权各有不同操作入口。按压只变色或透明度，禁点击放大、整页或列表自下上浮；切页不闪白。

**初查发现与集成修正**（仍需真机覆盖对应路径）

| 位置 | 核查线索 | 最短验收路径 |
| --- | --- | --- |
| [榜单与购物车](../android-app/feature/player-store/src/main/java/cn/zhanxingge/club/feature/playerstore/PlayerTradeScreens.kt) · [数据源](../android-app/core/model/src/main/java/cn/zhanxingge/club/core/model/AppLiveStore.kt) | P24 已按榜种、周期、指标读取同一快照；P25-VIP 单独取老板总榜 | 打手周榜 → 同周期下拉 → 我的会员页 → 返回；每次核对榜种、周期和更新时间，刷新结束以实际回包为准 |
| P12 | 已区分加载、读取错误、空车和部分删除失败；未完成回读时不可提交 | 首次加载失败、部分删除失败分别验证，不能误报空车或全部成功 |
| [达人消息](../android-app/feature/booster-workbench/src/main/java/cn/zhanxingge/club/feature/boosterworkbench/BoosterWorkbenchScreens.kt) | W6 与 T4 现均提示全店范围及筛选外会话，确认后才提交 | 未读筛选 → 全部已读 → 返回 T4；先确认作用范围，再核对两处数量 |
| [登录与入口](../android-app/feature/invite-gate/src/main/java/cn/zhanxingge/club/feature/invitegate/InviteGateScreens.kt) | 编辑资料 → 快速设置进入 P03-A；门店页可选本次偏好；未绑定且允许展示时从切店页进入 T1-OFF。登录后邀请码仅回填，需再次识别确认 | 新用户分别从官方入口、有效邀请进入；记录真实落点，不能用直开组件代替入口验收 |

**范围**：此清单不是测试报告。构建与接口结果以对应候选的集成回执为准。真机、读屏、真实支付、生产与多角色人工验收应另记身份、门店范围、步骤、期望与实测并脱敏。
