package cn.zhanxingge.club.core.model

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 纯 UI 阶段的本地 Mock 状态容器（不接后端/网络/支付 SDK，仅支撑全量 66 页原生交互演示）。
 */
@Stable
class AppMockStore {
    var accountRole by mutableStateOf(AccountRole.PLAYER)
    var isDarkTheme by mutableStateOf(false)
    var themeFlipOriginX by mutableDoubleStateOf(-1.0)
    var themeFlipOriginY by mutableDoubleStateOf(-1.0)
    var themeFlipSeq by mutableIntStateOf(0)
    var homeGridMode by mutableStateOf(true)
    var t2GridMode by mutableStateOf(true)
    var p09GridMode by mutableStateOf(false)
    var p10GridMode by mutableStateOf(false)
    var clubProfile by mutableStateOf(ClubProfile())

    fun triggerInkDropThemeFlip(originX: Float = -1f, originY: Float = -1f) {
        themeFlipOriginX = originX.toDouble()
        themeFlipOriginY = originY.toDouble()
        themeFlipSeq += 1
    }
    var userProfile by mutableStateOf(UserProfile())
    var userVoiceSec by mutableIntStateOf(8)
    var showProfileTitleTags by mutableStateOf(true)
    var showProfileBio by mutableStateOf(true)
    var showProfileVoice by mutableStateOf(true)
    var showProfileGameCards by mutableStateOf(true)
    var showProfileStats by mutableStateOf(true)
    var showProfileFeed by mutableStateOf(true)

    val joinedClubs = mutableStateListOf(
        ClubOption(BrandConfig.DEFAULT_CLUB_NAME, "XINGGE88", "4.9", "5.2万+", "18 名达人在岗", "官方认证"),
        ClubOption("星河电竞俱乐部", "XINGHE66", "4.8", "2.1万+", "12 名达人在岗", "精选门店"),
        ClubOption("极境电竞俱乐部", "JIJING99", "4.9", "1.8万+", "9 名达人在岗", "战术专精")
    )

    val userGames = mutableStateListOf(
        GameCard("王者荣耀", "QQ区", "荣耀王者 62★", true),
        GameCard("三角洲行动", "官方服", "绝密航天 S4", true),
        GameCard("和平精英", "微信区", "无敌战神", true)
    )

    val onboardGames = mutableStateListOf("王者荣耀", "三角洲行动")

    var loginPhone by mutableStateOf("138 0013 6391")
    var inviteInput by mutableStateOf("XINGGE88")
    var invitePreviewName by mutableStateOf(BrandConfig.DEFAULT_CLUB_NAME)
    var invitePreviewMeta by mutableStateOf("评分 4.9 · 已服务 5.2万+")

    var cacheSizeMb by mutableDoubleStateOf(42.8)
    var personalRec by mutableStateOf(true)
    var pushMaster by mutableStateOf(true)
    var pushDnd by mutableStateOf(true)
    var dndRange by mutableStateOf("23:00–09:00")
    val sysPerms = mutableStateMapOf(
        "camera" to true,
        "album" to true,
        "mic" to true,
        "notify" to true
    )
    val bossPushModes = mutableStateMapOf(
        "order" to "响铃震动",
        "refund" to "响铃震动",
        "chat" to "响铃震动",
        "promo" to "静默通知",
        "banner" to "关闭"
    )
    val devices = mutableStateListOf(
        LoginDevice("d1", "Xiaomi 15 Pro", "成都 · 当前设备", true),
        LoginDevice("d2", "MatePad Pro 13.2", "成都 · 3 天前", false)
    )

    var homeGameFilter by mutableStateOf("全部")
    var homePlatformFilter by mutableStateOf("全部端")
    var homePriceFilter by mutableStateOf("不限")
    var homeSortMode by mutableStateOf(ServiceSortMode.RECOMMEND)
    var t2Game by mutableStateOf("体验单")
    var t2TopTab by mutableStateOf("全部")
    var t2PlatformFilter by mutableStateOf("全部端")
    var t2SortMode by mutableStateOf(ServiceSortMode.RECOMMEND)
    var showT2Recommendations by mutableStateOf(true)
    var t3Filter by mutableStateOf("全部")
    var p07Tab by mutableStateOf("热门服务")
    var p09Game by mutableStateOf("全部")
    var p09PlatformFilter by mutableStateOf("全部端")
    var p09SortMode by mutableStateOf(ServiceSortMode.RECOMMEND)
    var p10SortMode by mutableStateOf(ServiceSortMode.RECOMMEND)
    var p10PlatformFilter by mutableStateOf("全部端")
    var p17Tab by mutableStateOf("全部")
    var p24Tab by mutableStateOf("老板榜")
    var p24Period by mutableStateOf("日榜")
    var p24TalentSub by mutableStateOf("接单")
    var p26Tab by mutableStateOf("动态")
    var searchQuery by mutableStateOf("")
    var unreadMsg by mutableStateOf(true)
    var currentAnnouncementId by mutableStateOf("ann_1")
    var showRoleSwitcherSheet by mutableStateOf(false)

    var playingVoiceId by mutableStateOf<String?>(null)

    var currentProductId by mutableStateOf("p122")
    var p11SkuName by mutableStateOf("手游专区")
    var p11BasePrice by mutableDoubleStateOf(59.90)
    val p11Addons = mutableStateListOf<Int>()
    var currentTalentId by mutableStateOf("pl68")
    val likedTalents = mutableStateListOf<String>()
    val likedServices = mutableStateListOf<String>()

    val services = mutableStateListOf<ServiceItem>().apply {
        addAll(Chuan742CatalogData.initialServices())
    }

    val talents = mutableStateListOf<TalentItem>().apply {
        addAll(Chuan742CatalogData.initialTalents())
    }

    val announcements = mutableStateListOf(
        AnnouncementItem(
            id = "ann_1",
            category = "赛季活动",
            title = "新人福利单 ¥59.90 限时特惠 & 88保1000w 热销加场",
            summary = "新客首单立享体验单特惠价，绝密航天 / 巴克什全天候在线发车，未撤离自动补局零风险。",
            publishedAt = "今天 10:00",
            author = "仙蛊电竞 · 活动企划组",
            views = "6.8k",
            pinned = true,
            coverImage = ImageKey.HERO_SEASON,
            coverUrl = "https://chuan742.idcgov.cn/file/742/2026/12/06/5543a983ece746749a0f8843425941ef.jpg",
            sections = listOf(
                "一、活动热门专场" to "体验单「新人福利单（手游 ¥59.90 / 端游 ¥88.00）」与「88保1000w」「188保1个亿」已全量补足晚间黄金档打手名额，下单后平均 30 秒极速匹配发车。",
                "二、指定打手说明" to "俱乐部打手均按商品项目计价（非按小时收费）。指定「凡蛊 / 凡蛊初成」免收指定费，指定「仙蛊」享 +7% 专属调度费，指定「九转仙蛊」享 +12% 首席调度费。",
                "三、撤离保底承诺" to "所有标注保底金额的订单均以最终成功带出局内价值核算，中途遭遇外挂或意外失利由俱乐部无条件补打至达标为止。"
            ),
            highlights = listOf("平均 30 秒极速派单", "保底单未达标免费补打", "全程支持微信原路退款"),
            ctaLabel = "立即选购热门服务",
            ctaRoute = AppRoutes.P09
        ),
        AnnouncementItem(
            id = "ann_2",
            category = "合规保障",
            title = "微信服务商直连分账 & 未开局全额原路退保障声明",
            summary = "全平台订单资金走官方合规通道，不设预充资金池，严禁任何线下私转行为。",
            publishedAt = "昨天 18:20",
            author = "资金与合规风控部",
            views = "4.2k",
            pinned = true,
            coverImage = ImageKey.HERO_OFFICIAL,
            coverUrl = "https://chuan742.idcgov.cn/file/742/2026/12/06/b28df47f9be242ccacfab6ff69088b6a.jpg",
            sections = listOf(
                "一、交易资金透明隔离" to "用户在俱乐部内发起的每一笔订单，均通过微信支付服务商直连分账体系结算，订单确认验收前资金全程受担保保护。",
                "二、无忧原路退款机制" to "凡未正式进局开打的订单，可随时在「我的订单」一键发起原路退款；商家终审通过后款项原路退回至原微信支付账户。",
                "三、反私转安全提醒" to "任何诱导脱离平台微信/支付宝私下转账的行为均属严重违规，私下交易不受平台掉星与战损赔付保护，欢迎在「设置-意见反馈」举报。"
            ),
            highlights = listOf("微信官方直连分账", "未开局支持全额原路退", "2 小时风控响应赔付"),
            ctaLabel = "查看我的订单",
            ctaRoute = AppRoutes.P17
        ),
        AnnouncementItem(
            id = "ann_3",
            category = "趣味上新",
            title = "趣味单全新上架：双红出击、阿萨拉牌盒单、老板拯救大战",
            summary = "手游 / 端游双端同步更新 20+ 创意整活玩法，情绪价值与高燃节目效果拉满。",
            publishedAt = "04-14 21:00",
            author = "玩法研发中心",
            views = "3.5k",
            pinned = false,
            coverImage = ImageKey.GAME_PEACE,
            coverUrl = "https://chuan742.idcgov.cn/file/742/2026/12/06/f5975e18f05249d9b98b22ab255c644e.jpg",
            sections = listOf(
                "一、本周人气整活单" to "全新上线「双红出击」「老板拯救大战」「原地成僧」「鼠攻单」「萌攻单」「3×3 包战损」等 20 余款创意玩法，兼顾高爆撤离与语音整活。",
                "二、双端精准筛选" to "现在可在商品列表顶部直接按「体验单 / 保底单 / 趣味单 / 自定义单」及「手游 / 端游」一键筛选，并支持按销量与价格升降序快速查找。"
            ),
            highlights = listOf("手游/端游双端齐全", "支持指定心仪打手发车", "支持多维筛选排序"),
            ctaLabel = "逛逛趣味单专区",
            ctaRoute = AppRoutes.T2
        ),
        AnnouncementItem(
            id = "ann_4",
            category = "贵族升级",
            title = "星穹贵族 LV1–LV7 动态晶钻勋章体系焕新上线",
            summary = "全新升级 7 阶动态矢量晶钻勋章、专属折上折与月度无门槛礼券，个人主页实时展示。",
            publishedAt = "04-11 12:30",
            author = "会员权益运营组",
            views = "5.1k",
            pinned = false,
            coverImage = ImageKey.GAME_HOK_2,
            coverUrl = "",
            sections = listOf(
                "一、动态晶钻矢量徽章" to "LV1 骑士至 LV7 帝皇全部升级为高帧率动态矢量晶钻勋章，支持多切面流光扫掠与星轨粒子动画，在个人主页与会员中心全场景点亮。",
                "二、核心等级权益" to "达到 Lv.3 子爵即可解锁全场 9.5 折与每月 ¥50 无门槛礼券；达到 Lv.5 侯爵享国服首席直约与全程免费录屏复盘。"
            ),
            highlights = listOf("7 阶动态矢量勋章", "全场最高 8.5 折", "每月最高 ¥388 礼遇金"),
            ctaLabel = "前往星穹贵族中心",
            ctaRoute = AppRoutes.P25_VIP
        ),
        AnnouncementItem(
            id = "ann_5",
            category = "打手招募",
            title = "九转仙蛊 / 仙蛊首席打手评级考核通道开启",
            summary = "高胜率航天 / 巴克什绝活打手可申请进阶评级，享专属荣誉徽章与高额分账激励。",
            publishedAt = "04-08 16:00",
            author = "达人经纪与考核中心",
            views = "2.9k",
            pinned = false,
            coverImage = ImageKey.HERO_SEASON,
            coverUrl = "",
            sections = listOf(
                "一、达人评级阶梯" to "俱乐部达人划分为「凡蛊初成 → 凡蛊 → 仙蛊 → 九转仙蛊」四级进阶体系，依据历史撤离率、老板好评率与语音服务体验综合评定。",
                "二、一键切换工作台" to "已签约认证的达人、商家客服或推广员，可直接在「我的」页面右上角一键切换至对应工作台处理订单与收益。"
            ),
            highlights = listOf("18+ 实名与活体核身", "微信直连分账免手续费", "最高享指定单 +12% 加成"),
            ctaLabel = "去达人大厅看看",
            ctaRoute = AppRoutes.T3
        ),
        AnnouncementItem(
            id = "ann_6",
            category = "服务规范",
            title = "绝密护航与自定义单录屏验单规范（2026 修订版）",
            summary = "明确单局结算口径、战损核算规则及异常局 2 小时极速补单流程。",
            publishedAt = "04-03 09:15",
            author = "质量与仲裁委员会",
            views = "1.9k",
            pinned = false,
            coverImage = ImageKey.HERO_OFFICIAL,
            coverUrl = "",
            sections = listOf(
                "一、战绩留痕标准" to "每局结束后达人需在履约页上传清晰结算截图，老板确认验收后方完成分账结算。",
                "二、异常局快速处理" to "如遇对局异常、掉线或未达保底线，请联系专属售后客服，核实后 2 小时内安排免费补打或按协议原路退差。"
            ),
            highlights = listOf("每局清晰截图留痕", "未确认不提前结算", "2 小时专属售后仲裁"),
            ctaLabel = "联系官方客服",
            ctaRoute = AppRoutes.P22
        )
    )

    val pendingTalents = mutableStateListOf(
        PendingTalent("pt1", "仙蛊电竞-北冥", "三角洲行动", "绝密主C", ImageKey.AVATAR_PRO_2)
    )

    val cart = mutableStateListOf(
        CartItem("c1", "p122", "新人福利单", "体验单 · 手游", 59.90, 1, true, ImageKey.GAME_PEACE, "https://chuan742.idcgov.cn/file/742/2026/11/29/18dd8421436a46f4b2ea9a441d815e72.jpg"),
        CartItem("c2", "p134", "88保1000w", "体验单 · 手游", 88.00, 1, true, ImageKey.HERO_SEASON, "https://chuan742.idcgov.cn/file/742/2026/11/29/2a3c5a10b8fd4fb6bd2a23e9db4086b5.jpg")
    )

    var checkout by mutableStateOf(CheckoutDraft())
    var lastPayAmount by mutableDoubleStateOf(59.90)
    var lastOrderNo by mutableStateOf("XG202604180092")

    val orders = mutableStateListOf(
        OrderItem("XG202604180092", "88保1000w", "体验单 · 手游", "仙蛊电竞-小尊", "林夏", 88.00, "进行中", "已撤离 640w/1000w", ImageKey.HERO_SEASON, "https://chuan742.idcgov.cn/file/742/2026/11/29/2a3c5a10b8fd4fb6bd2a23e9db4086b5.jpg"),
        OrderItem("XG202604180088", "188保1个亿", "趣味单 · 手游", "仙蛊电竞-秋意", "陈默", 188.00, "待验收", "已达标待确认", ImageKey.GAME_HOK_2, "https://chuan742.idcgov.cn/file/742/2026/12/03/b4f092b2f73b4b13a25f6b512797a502.jpg"),
        OrderItem("XG202604180076", "新人福利单", "体验单 · 手游", "仙蛊电竞-茉莉", "林夏", 59.90, "待支付", "待锁位", ImageKey.GAME_PEACE, "https://chuan742.idcgov.cn/file/742/2026/11/29/18dd8421436a46f4b2ea9a441d815e72.jpg"),
        OrderItem("XG202604170051", "148保1600w", "保底单 · 手游", "仙蛊电竞-白玉", "陈默", 148.00, "已完成", "已验收", ImageKey.GAME_HOK, "https://chuan742.idcgov.cn/file/742/2026/11/29/56b487e22b0e4412ac38addd0233a008.jpg"),
        OrderItem("XG202604150033", "双红出击！", "趣味单 · 手游", "仙蛊电竞-纪心", "林夏", 688.00, "已完成", "五星好评", ImageKey.GAME_PEACE, "https://chuan742.idcgov.cn/file/742/2026/12/06/f5975e18f05249d9b98b22ab255c644e.jpg")
    )

    val recentChats = mutableStateListOf(
        ConversationPreview("chat_pl68", "仙蛊电竞-小尊", ImageKey.AVATAR_PRO_1, "老板晚上航天车队已就位，直接选商品指定我就行~", "刚刚", 2, true, "https://chuan742.idcgov.cn/file/742/2026/11/13/07ce5592a4de47b883f556d9959691ee.jpg"),
        ConversationPreview("chat_pl70", "仙蛊电竞-秋意", ImageKey.AVATAR_PRO_3, "刚才那把绝密航天撤了 380w，验收截图发你啦", "18分钟前", 1, true, "https://chuan742.idcgov.cn/file/742/2026/11/13/5e499450e6874ebaa5c9982e9b5813c9.jpg"),
        ConversationPreview("chat_pl62", "仙蛊电竞-茉莉", ImageKey.AVATAR_PRO_1, "老板好呀，今天想打趣味单还是保底单？我在线秒接~", "1小时前", 0, true, "https://chuan742.idcgov.cn/file/742/2026/11/13/17286df78da34843a81171b7b2dd89e4.jpg"),
        ConversationPreview("chat_pl116", "仙蛊电竞-白玉", ImageKey.AVATAR_PRO_2, "红狼威龙全熟，随时可以发车", "昨天", 0, true, "https://chuan742.idcgov.cn/file/742/2026/11/23/0bb6347d5662405a9e035d1abe46411b.jpg"),
        ConversationPreview("chat_pl78", "仙蛊电竞-纪心", ImageKey.AVATAR_PRO_2, "这局结束大概 15 分钟后有空档，可以先预约", "昨天", 0, false, "https://chuan742.idcgov.cn/file/742/2026/11/13/b09f08c4129746c4bfcbbd4e6428aba2.jpg"),
        ConversationPreview("chat_pl69", "仙蛊电竞-小栀", ImageKey.AVATAR_PRO_3, "哈哈哈哈老板今天手感太好了，下次还找我玩！", "3天前", 0, true, "https://chuan742.idcgov.cn/file/742/2026/11/18/50b96c59e0f342e6be54f4fea3a74855.jpg")
    )

    var chatTarget by mutableStateOf("售前客服")
    val chatMessages = mutableStateListOf(
        ChatMessage(false, "老板您好！发送短 ID（6391842）可由专属客服为您优先发车~"),
        ChatMessage(true, "预约晚白夜打今晚 8 点巅峰赛，有空吗？"),
        ChatMessage(false, "晚白夜当前空闲，点右上角「下单」即可锁位。")
    )

    // 达人工作台
    var talentOnline by mutableStateOf(true)
    var w1Filter by mutableStateOf("全部")
    var w2Tab by mutableStateOf("进行中")
    var w13Voice by mutableStateOf(true)
    var w13Auto by mutableStateOf(true)
    val w13Days = mutableStateListOf(0, 1, 2, 3, 4, 5, 6)
    val w13Games = mutableStateListOf("王者荣耀", "三角洲行动")
    var w13MinPrice by mutableIntStateOf(20)
    val w13EventModes = mutableStateMapOf(
        "hall" to "语音播报",
        "assign" to "语音播报",
        "coop" to "响铃震动",
        "accept" to "响铃震动",
        "income" to "静默通知"
    )
    var talentBalance by mutableDoubleStateOf(3420.50)
    val hallOrders = mutableStateListOf(
        HallOrder("H901", "王者荣耀", true, true, "国服冲分 · 星耀II 上王者", 78.0, 62.4),
        HallOrder("H902", "三角洲行动", false, false, "绝密航天 500 万双护局", 128.0, 102.4),
        HallOrder("H903", "王者荣耀", true, false, "巅峰赛 1900 → 2100 冲分", 320.0, 256.0)
    )
    val myTalentOrders = mutableStateListOf(
        TalentOrder("XG202604180092", "王者荣耀 · 国服冲分", 62.4, true, listOf(ImageKey.GAME_HOK, ImageKey.GAME_HOK_2), "履约中"),
        TalentOrder("XG202604170051", "和平精英 · 王牌护航", 20.0, true, listOf(ImageKey.GAME_PEACE, ImageKey.GAME_PEACE, ImageKey.GAME_PEACE), "已完成")
    )
    val coopInvites = mutableStateListOf(
        CoopInvite("CO1", "雾雾", "绝密航天 500 万双护局", "50/50", 51.2)
    )
    var currentW3Id by mutableStateOf("XG202604180092")

    // 商家 / 客服 / 推广员后台
    var staffDutyOnline by mutableStateOf(true)
    var m15Mode by mutableStateOf("tiered")
    var m15T0 by mutableStateOf(true)
    var m15T30 by mutableStateOf(true)
    var m15T60 by mutableStateOf(true)
    var m15HighThreshold by mutableStateOf("300")
    var m2Tab by mutableStateOf("原路退款")
    var m3Tab by mutableStateOf("接待队列")
    var m3PerfPeriod by mutableStateOf("日榜")
    var m4Tab by mutableStateOf("商品")
    var prTab by mutableStateOf("总览")
    var alertPenetrate by mutableStateOf(true)

    val merchantRefunds = mutableStateListOf(
        RefundRequest("RF01", "王者荣耀 · 国服冲分", "6391842", 78.0, "临时有事未开局"),
        RefundRequest("RF02", "和平精英 · 四排护航", "7820149", 22.0, "拍错区服")
    )
    val csQueue = mutableStateListOf(
        CsQueueItem("8842109", "顾言深", "售前", "18s", "三角洲 500 万双护", "¥1,480"),
        CsQueueItem("6391842", "林星晚", "售前", "42s", "今晚 8 点巅峰赛", "¥2,400"),
        CsQueueItem("7820149", "陆沉舟", "售后", "1m", "查询原路退款进度", "¥960")
    )
    var activeCsBossId by mutableStateOf("8842109")
    val m32Messages = mutableStateListOf(
        ChatMessage(false, "你好，我想订一局三角洲绝密航天双护，现在能发车吗？"),
        ChatMessage(true, "老板您好！目前雾雾和阿川都在岗，随时发车~")
    )
    val lockedBosses = mutableStateListOf(
        LockedBoss("6391842", "林星晚", "林夏", "04:42:18"),
        LockedBoss("7820149", "陆沉舟", "陈默", "01:15:09")
    )
    val pendingWithdraws = mutableStateListOf(
        WithdrawRequest("WD1", "晚白夜", "680.00")
    )
    val staffList = mutableStateListOf(
        StaffMember("sf1", "林夏", "售前 + 派单", true),
        StaffMember("sf2", "陈默", "客服 + 初审", true),
        StaffMember("sf3", "周宁", "财务终审", false)
    )

    // 全局统一确认弹窗 & 顶部毛玻璃轻提示
    var activeDialog by mutableStateOf<ConfirmDialogState?>(null)
    var activeToast by mutableStateOf<ToastState?>(null)

    fun showToast(message: String, tone: ToastTone = ToastTone.INFO) {
        activeToast = ToastState(message, tone, System.currentTimeMillis())
    }

    fun dismissToast() {
        activeToast = null
    }

    fun showConfirm(
        title: String,
        description: String,
        confirmText: String = "确定",
        cancelText: String? = "取消",
        danger: Boolean = false,
        onConfirm: (() -> Unit)? = null
    ) {
        activeDialog = ConfirmDialogState(title, description, confirmText, cancelText, danger, onConfirm)
    }

    fun dismissDialog() {
        activeDialog = null
    }

    fun toggleVoice(id: String) {
        playingVoiceId = if (playingVoiceId == id) null else id
    }

    fun lockBossId(bid: String, name: String) {
        if (lockedBosses.any { it.id == bid }) {
            showConfirm(
                title = "撞客保护拦截",
                description = "老板 #$bid 正处于其他客服的 5 小时锁客保护期，禁止覆盖归属。",
                confirmText = "知道了",
                cancelText = null
            )
            return
        }
        lockedBosses.add(0, LockedBoss(bid, name.ifBlank { "新老板" }, "林夏", "05:00:00"))
        showToast("已锁客 #$bid（5 小时有效）", ToastTone.SUCCESS)
    }
}
