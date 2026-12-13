package cn.zhanxingge.club.core.model

data class PageDirectoryEntry(
    val route: String,
    val code: String,
    val title: String,
    val group: String,
    val badge: String? = null
)

object AppRoutes {
    // 启动与首次注册引导
    const val P00 = "P00"
    const val P01 = "P01"
    const val P03 = "P03"
    const val P03_A = "P03-A"
    const val P03_B = "P03-B"
    const val P05 = "P05"

    // 玩家端 5 Tab + 官方体验空间
    const val T1 = "T1"
    const val T1_OFF = "T1-OFF"
    const val T2 = "T2"
    const val T3 = "T3"
    const val T4 = "T4"
    const val T5 = "T5"

    // 俱乐部与个人主页子页
    const val P06 = "P06"
    const val P07 = "P07"
    const val P07_LIC = "P07-LIC"
    const val P26 = "P26"
    const val P26_GAME = "P26-GAME"
    const val P26_FAV = "P26-FAV"
    const val P28_E = "P28-E"
    const val P28_AV = "P28-AV"
    const val P28_BG = "P28-BG"
    const val P28_U = "P28-U"
    const val P28_SEX = "P28-SEX"
    const val P28_BDAY = "P28-BDAY"
    const val P28_CITY = "P28-CITY"
    const val P28_BIO = "P28-BIO"

    // 交易 / 榜单 / 聊天 / 正规设置独立页
    const val P09 = "P09"
    const val P10 = "P10"
    const val P11 = "P11"
    const val P12 = "P12"
    const val P13 = "P13"
    const val P14 = "P14"
    const val P15 = "P15"
    const val P17 = "P17"
    const val P18 = "P18"
    const val P22 = "P22"
    const val P23 = "P23"
    const val P23_DETAIL = "P23-DETAIL"
    const val P24 = "P24"
    const val P25_VIP = "P25-VIP"
    const val P28 = "P28"
    const val P28_ARCHIVE = "P28-ARCHIVE"
    const val P28_G = "P28-G"
    const val P28_F = "P28-F"
    const val P28_PERM = "P28-PERM"
    const val P28_FB = "P28-FB"
    const val P28_ABOUT = "P28-ABOUT"
    const val P28_AGREE = "P28-AGREE"
    const val P28_PRIV = "P28-PRIV"

    // 达人工作台
    const val W0 = "W0"
    const val W1 = "W1"
    const val W2 = "W2"
    const val W3 = "W3"
    const val W6 = "W6"
    const val W7 = "W7"
    const val W8 = "W8"
    const val W13 = "W13"

    // 商家与客服后台
    const val M0 = "M0"
    const val M1 = "M1"
    const val M1_2 = "M1-2"
    const val M1_3 = "M1-3"
    const val M1_5 = "M1-5"
    const val M2 = "M2"
    const val M2_NEW = "M2-NEW"
    const val M3 = "M3"
    const val M3_2 = "M3-2"
    const val M4 = "M4"
    const val M4_NEW = "M4-NEW"
    const val M5 = "M5"

    // 推广员后台
    const val PR1 = "PR1"

    // 辅助：UI评审全页目录（可从设置页快速跳转验收全部66页）
    const val DIRECTORY = "DIRECTORY"

    val PLAYER_TABS = listOf(T1, T2, T3, T4, T5)
    val TALENT_TABS = listOf(W1, W2, W6, W7)
    val MERCHANT_TABS = listOf(M1, M2, M3, M4, M5)

    val ALL_TAB_ROUTES = (PLAYER_TABS + TALENT_TABS + MERCHANT_TABS + listOf(T1_OFF)).toSet()

    val IMMERSIVE_ROUTES = setOf(P03_A, P03_B, P07, P18, P25_VIP, P26)

    val ALL_PAGES: List<PageDirectoryEntry> = listOf(
        PageDirectoryEntry(P01, "P01", "协议与隐私弹窗", "启动与首次注册引导", "合规"),
        PageDirectoryEntry(P03, "P03", "手机号登录注册", "启动与首次注册引导"),
        PageDirectoryEntry(P03_A, "P03-A", "引导① 选择性别", "启动与首次注册引导", "引导"),
        PageDirectoryEntry(P03_B, "P03-B", "引导② 兴趣游戏", "启动与首次注册引导", "引导"),
        PageDirectoryEntry(P05, "P05", "邀请码进店", "启动与首次注册引导"),
        PageDirectoryEntry(P00, "P00", "系统维护页", "启动与首次注册引导"),

        PageDirectoryEntry(T1, "T1", "俱乐部首页", "玩家端 · 5 Tab", "默认"),
        PageDirectoryEntry(T1_OFF, "T1-OFF", "官方体验空间", "玩家端 · 5 Tab"),
        PageDirectoryEntry(T2, "T2", "分类", "玩家端 · 5 Tab"),
        PageDirectoryEntry(T3, "T3", "达人", "玩家端 · 5 Tab"),
        PageDirectoryEntry(T4, "T4", "消息", "玩家端 · 5 Tab"),
        PageDirectoryEntry(T5, "T5", "我的", "玩家端 · 5 Tab"),

        PageDirectoryEntry(P07, "P07", "俱乐部主页（含切换）", "俱乐部与个人主页子页", "核心"),
        PageDirectoryEntry(P06, "P06", "切换/管理俱乐部", "俱乐部与个人主页子页", "独立页"),
        PageDirectoryEntry(P07_LIC, "P07-LIC", "电子营业执照公示", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P26, "P26", "个人主页", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P26_GAME, "P26-GAME", "我的游戏名片", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P26_FAV, "P26-FAV", "本店收藏", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P28_E, "P28-E", "编辑资料", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P28_AV, "P28-AV", "更换头像", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P28_BG, "P28-BG", "更换主页背景", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P28_U, "P28-U", "修改用户名", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P28_SEX, "P28-SEX", "修改性别", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P28_BDAY, "P28-BDAY", "修改生日与星座", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P28_CITY, "P28-CITY", "选择城市", "俱乐部与个人主页子页"),
        PageDirectoryEntry(P28_BIO, "P28-BIO", "编辑个性签名", "俱乐部与个人主页子页"),

        PageDirectoryEntry(P09, "P09", "一页价目表", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P10, "P10", "店内搜索", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P11, "P11", "商品详情", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P12, "P12", "购物车", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P13, "P13", "确认下单", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P14, "P14", "微信收银台", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P15, "P15", "支付成功", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P17, "P17", "我的订单", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P18, "P18", "达人主页", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P22, "P22", "聊天室", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P23, "P23", "公告箱", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P23_DETAIL, "P23-DETAIL", "公告详情", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P24, "P24", "排行榜", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P25_VIP, "P25-VIP", "贵族等级与权益", "交易 / 榜单 / 合规设置", "尊享"),
        PageDirectoryEntry(P28, "P28", "应用设置中心", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P28_ARCHIVE, "P28-ARCHIVE", "全局历史账单", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P28_G, "P28-G", "推送与勿扰", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P28_F, "P28-F", "账号安全与注销", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P28_PERM, "P28-PERM", "系统权限管理", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P28_FB, "P28-FB", "意见反馈与举报", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P28_ABOUT, "P28-ABOUT", "关于应用", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P28_AGREE, "P28-AGREE", "用户服务协议正文", "交易 / 榜单 / 合规设置"),
        PageDirectoryEntry(P28_PRIV, "P28-PRIV", "隐私政策正文", "交易 / 榜单 / 合规设置"),

        PageDirectoryEntry(W0, "W0", "18+认证入驻", "达人工作台"),
        PageDirectoryEntry(W1, "W1", "接单大厅", "达人工作台", "大厅"),
        PageDirectoryEntry(W2, "W2", "我的接单", "达人工作台"),
        PageDirectoryEntry(W3, "W3", "履约详情", "达人工作台"),
        PageDirectoryEntry(W6, "W6", "达人消息", "达人工作台"),
        PageDirectoryEntry(W7, "W7", "达人中心", "达人工作台"),
        PageDirectoryEntry(W8, "W8", "编辑达人主页", "达人工作台"),
        PageDirectoryEntry(W13, "W13", "听单与排班", "达人工作台"),

        PageDirectoryEntry(M0, "M0", "商家入驻", "商家与客服后台"),
        PageDirectoryEntry(M1, "M1", "商家工作台", "商家与客服后台", "商家"),
        PageDirectoryEntry(M1_2, "M1-2", "邀请码与海报", "商家与客服后台"),
        PageDirectoryEntry(M1_3, "M1-3", "门店装修", "商家与客服后台"),
        PageDirectoryEntry(M1_5, "M1-5", "阶梯语音策略", "商家与客服后台"),
        PageDirectoryEntry(M2, "M2", "订单与原路退", "商家与客服后台"),
        PageDirectoryEntry(M2_NEW, "M2-NEW", "人工代客建单", "商家与客服后台", "独立页"),
        PageDirectoryEntry(M3, "M3", "客服与锁客", "商家与客服后台"),
        PageDirectoryEntry(M3_2, "M3-2", "客服接待台", "商家与客服后台"),
        PageDirectoryEntry(M4, "M4", "商品与达人", "商家与客服后台"),
        PageDirectoryEntry(M4_NEW, "M4-NEW", "发布新服务商品", "商家与客服后台", "独立页"),
        PageDirectoryEntry(M5, "M5", "财务·权限·我的", "商家与客服后台"),

        PageDirectoryEntry(PR1, "PR1", "推广员看板", "推广员后台", "合作")
    )
}
