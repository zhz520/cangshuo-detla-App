package cn.zhanxingge.club.core.designsystem.components

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.R
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.designsystem.theme.IosShapes
import cn.zhanxingge.club.core.model.AppLiveStore
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/* ============================================================================
   1. 七阶贵族尊享等级体系数据模型（Lv.1 骑士 → Lv.7 帝皇，每阶专属徽章与权益）
   ============================================================================ */

@Immutable
data class NoblePrivilegeItem(
    val title: String,
    val desc: String,
    val accent: String
)

@Immutable
data class NobleTierSpec(
    val level: Int,
    val title: String,
    val englishTag: String,
    val emblemName: String,
    val requiredExp: Int,
    val discountLabel: String,
    val monthlyCoupon: String,
    val cardBgStart: Color,
    val cardBgMid: Color,
    val cardBgEnd: Color,
    val metalLight: Color,
    val metalMain: Color,
    val metalDeep: Color,
    val gemColor: Color,
    val gemCore: Color,
    val privileges: List<NoblePrivilegeItem>,
    val iconUrl: String = ""
)

val NOBLE_TIERS: List<NobleTierSpec> = listOf(
    NobleTierSpec(
        level = 1,
        title = "骑士",
        englishTag = "BRONZE KNIGHT",
        emblemName = "青铜星盾徽",
        requiredExp = 0,
        discountLabel = "9.8 折",
        monthlyCoupon = "¥10",
        cardBgStart = Color(0xFF2B2019),
        cardBgMid = Color(0xFF171210),
        cardBgEnd = Color(0xFF332318),
        metalLight = Color(0xFFF3C6A0),
        metalMain = Color(0xFFCD8552),
        metalDeep = Color(0xFF7C4421),
        gemColor = Color(0xFFFFB26B),
        gemCore = Color(0xFFFFF3E0),
        privileges = listOf(
            NoblePrivilegeItem("骑士星盾铭牌", "个人主页与订单展示青铜骑士专属勋章", "身份"),
            NoblePrivilegeItem("下单享 9.8 折", "全店精选段位/护航服务享会员基础折扣", "折扣"),
            NoblePrivilegeItem("月度礼券 ¥10", "每月 1 日自动派发无门槛专属立减券", "礼券"),
            NoblePrivilegeItem("极速响应客服", "售前/售后队列享优先接待提速通道", "服务"),
            NoblePrivilegeItem("免费改名特权", "每年额外赠送 1 次尊享昵称修改机会", "特权"),
            NoblePrivilegeItem("生日祝福礼包", "生日当月解锁专属上分折扣券与礼遇", "礼遇")
        )
    ),
    NobleTierSpec(
        level = 2,
        title = "男爵",
        englishTag = "STERLING BARON",
        emblemName = "白银双剑徽",
        requiredExp = 800,
        discountLabel = "9.6 折",
        monthlyCoupon = "¥25",
        cardBgStart = Color(0xFF1F2633),
        cardBgMid = Color(0xFF11151E),
        cardBgEnd = Color(0xFF283244),
        metalLight = Color(0xFFF2F7FF),
        metalMain = Color(0xFFB7C7DF),
        metalDeep = Color(0xFF5D6E8A),
        gemColor = Color(0xFF7CC4FF),
        gemCore = Color(0xFFEBF7FF),
        privileges = listOf(
            NoblePrivilegeItem("白银双剑铭牌", "评论区与聊天室展示钛银双剑立体徽章", "身份"),
            NoblePrivilegeItem("下单享 9.6 折", "覆盖全品类排位冲分与战术护航项目", "折扣"),
            NoblePrivilegeItem("月度礼券 ¥25", "每月领取满减 + 无门槛双券组合包", "礼券"),
            NoblePrivilegeItem("优先匹配达人", "派单大厅自动标记男爵优先发车标识", "加速"),
            NoblePrivilegeItem("免排队查战绩", "指定达人实时战绩与声线试听优先解锁", "体验"),
            NoblePrivilegeItem("掉星加急补单", "遇异常局享极速补单绿色核验通道", "保障")
        )
    ),
    NobleTierSpec(
        level = 3,
        title = "子爵",
        englishTag = "GOLDEN VISCOUNT",
        emblemName = "流金桂冠徽",
        requiredExp = 2000,
        discountLabel = "9.5 折",
        monthlyCoupon = "¥50",
        cardBgStart = Color(0xFF2E2311),
        cardBgMid = Color(0xFF13110E),
        cardBgEnd = Color(0xFF3A2A12),
        metalLight = Color(0xFFFFF1BA),
        metalMain = Color(0xFFE7B955),
        metalDeep = Color(0xFF9C6916),
        gemColor = Color(0xFFFFC94D),
        gemCore = Color(0xFFFFFCEB),
        privileges = listOf(
            NoblePrivilegeItem("流金桂冠铭牌", "24K 流金皇冠动效勋章全端高亮展示", "身份"),
            NoblePrivilegeItem("下单享 9.5 折", "可与门店限时活动叠加的尊享折上折", "折扣"),
            NoblePrivilegeItem("月度礼券 ¥50", "每月解锁 ¥50 尊享无门槛护航/冲分礼券", "礼券"),
            NoblePrivilegeItem("明星达人插队", "预约明星王牌达人享优先锁位特权", "加速"),
            NoblePrivilegeItem("1v1 专属管家", "配备专属金牌顾问全程跟单与定制排班", "管家"),
            NoblePrivilegeItem("极速原路秒退", "未开局申请退款享免人工排队秒级原路退", "保障")
        )
    ),
    NobleTierSpec(
        level = 4,
        title = "伯爵",
        englishTag = "EMERALD EARL",
        emblemName = "翡翠金翼盾",
        requiredExp = 3000,
        discountLabel = "9.3 折",
        monthlyCoupon = "¥88",
        cardBgStart = Color(0xFF0E2922),
        cardBgMid = Color(0xFF0A1714),
        cardBgEnd = Color(0xFF15382C),
        metalLight = Color(0xFFA7F3D0),
        metalMain = Color(0xFF34D399),
        metalDeep = Color(0xFF065F46),
        gemColor = Color(0xFFF6D277),
        gemCore = Color(0xFFECFDF5),
        privileges = listOf(
            NoblePrivilegeItem("翡翠金翼铭牌", "帝王翡翠与流金双翼联名立体身份徽章", "身份"),
            NoblePrivilegeItem("下单享 9.3 折", "全游戏高段位定制单与双护车队尊享折扣", "折扣"),
            NoblePrivilegeItem("月度礼券 ¥88", "每月发放高额护航现金券 + 加急免单券", "礼券"),
            NoblePrivilegeItem("免收加急费用", "每月享 3 次免费极速发车加急优先特权", "加速"),
            NoblePrivilegeItem("私享双排定制", "可预约国服前百榜单大神一对一专场", "私享"),
            NoblePrivilegeItem("双倍成长加速", "消费与评价成长值享 1.2x 贵族加成", "加速")
        )
    ),
    NobleTierSpec(
        level = 5,
        title = "侯爵",
        englishTag = "SAPPHIRE MARQUIS",
        emblemName = "苍穹蓝钻翼",
        requiredExp = 6000,
        discountLabel = "9.1 折",
        monthlyCoupon = "¥128",
        cardBgStart = Color(0xFF0E1D3B),
        cardBgMid = Color(0xFF091020),
        cardBgEnd = Color(0xFF162C56),
        metalLight = Color(0xFFDBEAFE),
        metalMain = Color(0xFF60A5FA),
        metalDeep = Color(0xFF1D4ED8),
        gemColor = Color(0xFF93C5FD),
        gemCore = Color(0xFFFFFFFF),
        privileges = listOf(
            NoblePrivilegeItem("苍穹蓝钻铭牌", "皇家蓝宝石星芒双翼专属尊贵动效徽章", "身份"),
            NoblePrivilegeItem("下单享 9.1 折", "全品类与战队定制车队享侯爵专属低价", "折扣"),
            NoblePrivilegeItem("月度礼券 ¥128", "每月高额礼金包 + 免费录像/复盘权益", "礼券"),
            NoblePrivilegeItem("国服首席直约", "免排队直连门店首席国服打手专属档期", "私享"),
            NoblePrivilegeItem("全程免费录像", "下单自动附赠高清对局复盘与精彩集锦", "特权"),
            NoblePrivilegeItem("专属进场流光", "聊天室与排行榜展示苍穹星轨入场动效", "特效")
        )
    ),
    NobleTierSpec(
        level = 6,
        title = "公爵",
        englishTag = "AMETHYST DUKE",
        emblemName = "紫晶星皇冕",
        requiredExp = 12000,
        discountLabel = "8.9 折",
        monthlyCoupon = "¥188",
        cardBgStart = Color(0xFF24123D),
        cardBgMid = Color(0xFF110A1E),
        cardBgEnd = Color(0xFF331854),
        metalLight = Color(0xFFF3E8FF),
        metalMain = Color(0xFFC084FC),
        metalDeep = Color(0xFF6D28D9),
        gemColor = Color(0xFFFDE08D),
        gemCore = Color(0xFFFFFFFF),
        privileges = listOf(
            NoblePrivilegeItem("紫晶星皇铭牌", "皇室紫晶三重冕与星环围绕立体大徽章", "身份"),
            NoblePrivilegeItem("下单享 8.9 折", "解锁公爵尊享 8.9 折与巅峰赛特惠通道", "折扣"),
            NoblePrivilegeItem("月度礼券 ¥188", "每月尊享 ¥188 礼遇金 + 全场免加急费", "礼券"),
            NoblePrivilegeItem("全天候店长直连", "门店主理人 7x24h 绿色通道即时响应", "管家"),
            NoblePrivilegeItem("隐身神秘特权", "榜单支持一键开启“神秘公爵”尊贵隐身", "隐私"),
            NoblePrivilegeItem("专属限定装扮", "解锁紫晶流光个人主页背景与金边头像框", "装扮")
        )
    ),
    NobleTierSpec(
        level = 7,
        title = "帝皇",
        englishTag = "OBSIDIAN SOVEREIGN",
        emblemName = "黑金红宝龙冕",
        requiredExp = 25000,
        discountLabel = "8.5 折",
        monthlyCoupon = "¥388",
        cardBgStart = Color(0xFF28190E),
        cardBgMid = Color(0xFF0A0A0F),
        cardBgEnd = Color(0xFF3B1A14),
        metalLight = Color(0xFFFFF4C4),
        metalMain = Color(0xFFF2BC46),
        metalDeep = Color(0xFFB45309),
        gemColor = Color(0xFFEF4444),
        gemCore = Color(0xFFFFF1F2),
        privileges = listOf(
            NoblePrivilegeItem("黑金龙冕至尊徽", "全服唯一黑金红宝帝皇冠冕 + 动态星尘光环", "至尊"),
            NoblePrivilegeItem("全场尊享 8.5 折", "全平台至高折扣礼遇 + 赛季冲榜专属补贴", "至高"),
            NoblePrivilegeItem("月度礼券 ¥388", "每月尊享 ¥388 至尊礼遇金与不限次加急", "礼券"),
            NoblePrivilegeItem("专属明星战队", "随时一键召集 4 排明星国服车队专属陪玩", "私享"),
            NoblePrivilegeItem("全服定制尊号", "自定义黑金动态铭牌与全榜至尊金辉特权", "定制"),
            NoblePrivilegeItem("黑卡赔付护航", "最高规格无忧保障 · 先行极速赔付承诺", "护航")
        )
    )
)

private val NORMAL_MEMBER_TIER = NobleTierSpec(
    level = 0,
    title = "普通会员",
    englishTag = "MEMBER",
    emblemName = "星徽会员",
    requiredExp = 0,
    discountLabel = "标准价",
    monthlyCoupon = "—",
    cardBgStart = Color(0xFF2B313F),
    cardBgMid = Color(0xFF1F2430),
    cardBgEnd = Color(0xFF151922),
    metalLight = Color(0xFFE2E8F0),
    metalMain = Color(0xFF94A3B8),
    metalDeep = Color(0xFF64748B),
    gemColor = Color(0xFF60A5FA),
    gemCore = Color(0xFFDBEAFE),
    privileges = emptyList()
)

fun nobleTierForLevel(level: Int): NobleTierSpec = when {
    level <= 0 -> NORMAL_MEMBER_TIER
    else -> NOBLE_TIERS.firstOrNull { it.level == level } ?: NOBLE_TIERS.first()
}

@DrawableRes
fun nobleTierDrawableRes(level: Int): Int = when (level.coerceIn(1, 7)) {
    1 -> R.drawable.vip_rank_lv1
    2 -> R.drawable.vip_rank_lv2
    3 -> R.drawable.vip_rank_lv3
    4 -> R.drawable.vip_rank_lv4
    5 -> R.drawable.vip_rank_lv5
    6 -> R.drawable.vip_rank_lv6
    else -> R.drawable.vip_rank_lv7
}

@Composable
fun NobleTierIcon(
    level: Int,
    iconUrl: String = "",
    size: Dp = 32.dp,
    modifier: Modifier = Modifier
) {
    val cleanUrl = iconUrl.trim()
    var remoteBitmap by remember(cleanUrl) {
        mutableStateOf(if (cleanUrl.isNotBlank()) AppImageCache.preview(cleanUrl) else null)
    }
    LaunchedEffect(cleanUrl) {
        if (cleanUrl.isNotBlank()) {
            AppImageCache.loadRemote(cleanUrl, 360)?.let { remoteBitmap = it }
        }
    }
    val bmp = remoteBitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size)
        )
    } else {
        Image(
            painter = painterResource(nobleTierDrawableRes(level.coerceIn(1, 7))),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size)
        )
    }
}

/* ============================================================================
   2. 七阶多切面晶体虹彩贵族勋章（深度提炼多切面钻晶折射 + 阶梯翼展 + 星轨光环美学）
      - Lv.1 骑士：冰银五角切面棱晶
      - Lv.2 男爵：苍蓝六角冰晶 + 精工侧鳍
      - Lv.3 子爵：香槟流金棱钻 + 羽翼双展 + 顶星闪芒
      - Lv.4 伯爵：翡翠流金双层切面翼钻 + 棱光十字
      - Lv.5 侯爵：皇家蓝虹彩晶钻 + 双层晶翼 + 倾角星轨光环
      - Lv.6 公爵：紫粉全息虹彩圣钻 + 展开大晶翼 + 倾角光环 + 悬浮碎晶
      - Lv.7 帝皇：至尊虹彩星穹钻 + 双层倾角星环 + 浮游棱晶 + 顶冠与十字星芒
   ============================================================================ */

@Composable
fun NobleCrestEmblem(
    level: Int,
    size: Dp = 56.dp,
    modifier: Modifier = Modifier,
    animated: Boolean = true
) {
    val spec = remember(level) { nobleTierForLevel(level) }
    val phaseState = if (animated && LocalTabActive.current) {
        val inf = rememberInfiniteTransition(label = "nobleCrest_$level")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
            label = "crestPhase"
        )
    } else null

    Canvas(modifier = modifier.requiredSize(size)) {
        val s = minOf(this.size.width, this.size.height)
        val cx = s * 0.5f
        val cy = s * 0.5f
        val phase = phaseState?.value ?: 0.28f
        val rad = phase * 2.0 * PI
        val breath = 0.5f + 0.5f * sin(rad).toFloat()
        val sheenProgress = ((phase * 1.45f) % 1.45f) - 0.22f

        // 1. Soft holographic ambient prism aura (clean & airy on pure white)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    spec.gemColor.copy(alpha = 0.20f + 0.10f * breath),
                    spec.metalMain.copy(alpha = 0.08f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = s * 0.48f
            ),
            radius = s * 0.48f,
            center = Offset(cx, cy)
        )

        val prismIridescent = Brush.linearGradient(
            colors = when (spec.level) {
                1 -> listOf(Color(0xFFFBE7D3), Color(0xFFD99562), Color(0xFF8A4B23), Color(0xFFF3C6A0))
                2 -> listOf(Color(0xFFF1F7FF), Color(0xFF93C5FD), Color(0xFF2563EB), Color(0xFFDCEBFF))
                3 -> listOf(Color(0xFFFFF8DC), Color(0xFFF5C451), Color(0xFFAD7014), Color(0xFFFFEAB6))
                4 -> listOf(Color(0xFFD1FAE5), Color(0xFF2DD4BF), Color(0xFF047857), Color(0xFFFDE68A))
                5 -> listOf(Color(0xFFE0F7FA), Color(0xFF60A5FA), Color(0xFF3730A3), Color(0xFFC4B5FD))
                6 -> listOf(Color(0xFFFDF2F8), Color(0xFFE879F9), Color(0xFF6D28D9), Color(0xFF67E8F9))
                else -> listOf(Color(0xFFFFFBEB), Color(0xFF67E8F9), Color(0xFFE879F9), Color(0xFFF5C451))
            },
            start = Offset(s * 0.10f, s * 0.08f),
            end = Offset(s * 0.90f, s * 0.92f)
        )
        val warmGoldBrush = Brush.linearGradient(
            colors = listOf(Color(0xFFFFF7D6), Color(0xFFF2BE4B), Color(0xFF965F12)),
            start = Offset(s * 0.1f, s * 0.1f),
            end = Offset(s * 0.9f, s * 0.9f)
        )

        // 2. Back tilted cosmic orbital ring (Lv.4 ~ Lv.7)
        if (spec.level >= 4) {
            val tilt = -15f + sin(rad).toFloat() * 3.5f
            rotate(degrees = tilt, pivot = Offset(cx, cy + s * 0.02f)) {
                drawArc(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            spec.metalLight.copy(alpha = 0.72f),
                            spec.gemColor.copy(alpha = 0.78f),
                            Color.Transparent
                        )
                    ),
                    startAngle = 178f,
                    sweepAngle = 184f,
                    useCenter = false,
                    topLeft = Offset(cx - s * 0.44f, cy - s * 0.13f),
                    size = Size(s * 0.88f, s * 0.28f),
                    style = Stroke(width = s * 0.024f, cap = StrokeCap.Round)
                )
            }
        }

        // 3. Sculpted animated wings (subtle feather-tip breathing flutter, ZERO icon zoom!)
        if (spec.level >= 2) {
            val wingWave = sin(rad).toFloat() * 2.4f
            val wingScale = if (spec.level == 2) 0.76f else (0.92f + (spec.level - 3) * 0.038f)
            val wingBrush = when {
                spec.level == 2 -> prismIridescent
                spec.level >= 6 -> prismIridescent
                else -> warmGoldBrush
            }
            rotate(degrees = -wingWave, pivot = Offset(cx, cy + s * 0.03f)) {
                drawSingleCrystalWing(cx, cy + s * 0.03f, s * wingScale, -1f, wingBrush, spec.level >= 5)
            }
            rotate(degrees = wingWave, pivot = Offset(cx, cy + s * 0.03f)) {
                drawSingleCrystalWing(cx, cy + s * 0.03f, s * wingScale, 1f, wingBrush, spec.level >= 5)
            }
        }

        // 4. Sculpted top prism crown spire for Lv.3 ~ Lv.7
        if (spec.level >= 3) {
            drawPrismCrownTriad(
                cx = cx,
                cy = s * 0.20f,
                w = s * (0.30f + (spec.level - 3) * 0.038f),
                h = s * 0.17f,
                brush = if (spec.level >= 6) prismIridescent else warmGoldBrush
            )
            // Pulsing crown apex jewel
            drawCircle(
                color = Color.White.copy(alpha = 0.72f + 0.28f * breath),
                radius = s * 0.028f,
                center = Offset(cx, s * 0.085f)
            )
        }

        // 5. Central Brilliant-Cut Crystal Diamond + Clipped Dynamic Prismatic Sheen Sweep!
        val gemCy = cy + if (spec.level >= 3) s * 0.055f else 0f
        val gemRx = s * (0.26f + (spec.level.coerceAtMost(6) - 1) * 0.014f)
        val gemRy = s * (0.30f + (spec.level.coerceAtMost(6) - 1) * 0.012f)
        drawBrilliantCutCrystal(
            cx = cx,
            cy = gemCy,
            rx = gemRx,
            ry = gemRy,
            outerBrush = prismIridescent,
            topLight = Color.White.copy(alpha = 0.88f + 0.10f * breath),
            leftFacet = spec.metalLight.copy(alpha = 0.74f),
            rightFacet = spec.metalDeep.copy(alpha = 0.52f),
            coreGlow = spec.gemCore,
            sheenProgress = sheenProgress
        )

        // 6. Front orbital light arc + orbiting luminous star bead (Lv.4 ~ Lv.7)
        if (spec.level >= 4) {
            val tilt = -15f + sin(rad).toFloat() * 3.5f
            rotate(degrees = tilt, pivot = Offset(cx, cy + s * 0.02f)) {
                drawArc(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color(0xFFFFF7D6).copy(alpha = 0.92f),
                            spec.metalLight.copy(alpha = 0.88f),
                            Color.Transparent
                        )
                    ),
                    startAngle = 4f,
                    sweepAngle = 172f,
                    useCenter = false,
                    topLeft = Offset(cx - s * 0.44f, cy - s * 0.13f),
                    size = Size(s * 0.88f, s * 0.28f),
                    style = Stroke(width = s * 0.028f, cap = StrokeCap.Round)
                )
                // Smoothly orbiting starlight bead along the ellipse
                val orbitX = cx + cos(rad).toFloat() * s * 0.43f
                val orbitY = (cy + s * 0.01f) + sin(rad).toFloat() * s * 0.135f
                if (sin(rad) > -0.15) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color.White, spec.gemColor.copy(alpha = 0.5f), Color.Transparent),
                            center = Offset(orbitX, orbitY),
                            radius = s * 0.075f
                        ),
                        radius = s * 0.075f,
                        center = Offset(orbitX, orbitY)
                    )
                    drawCircle(Color.White, s * 0.022f, Offset(orbitX, orbitY))
                }
            }
        }

        // 7. Secondary counter-orbit golden ribbon & floating micro-prisms for Lv.6 ~ Lv.7
        if (spec.level >= 6) {
            val shardShift = sin(rad).toFloat() * s * 0.026f
            drawFacetedDiamond(s * 0.13f, s * 0.34f + shardShift, s * 0.028f, s * 0.048f, Color(0xFF67E8F9), Color.White)
            drawFacetedDiamond(s * 0.87f, s * 0.39f - shardShift, s * 0.026f, s * 0.044f, Color(0xFFF0ABFC), Color.White)
        }
        if (spec.level >= 7) {
            rotate(degrees = 15f - sin(rad).toFloat() * 2.5f, pivot = Offset(cx, cy + s * 0.02f)) {
                drawArc(
                    brush = warmGoldBrush,
                    startAngle = 16f,
                    sweepAngle = 148f,
                    useCenter = false,
                    topLeft = Offset(cx - s * 0.41f, cy - s * 0.09f),
                    size = Size(s * 0.82f, s * 0.20f),
                    style = Stroke(width = s * 0.018f, cap = StrokeCap.Round)
                )
            }
        }

        // 8. Rotating crisp 4-point specular star flares
        val flareAlpha = 0.72f + 0.28f * breath
        drawFourPointSparkle(
            cx = cx,
            cy = gemCy - gemRy * 0.10f,
            r = s * (if (spec.level >= 6) 0.16f else 0.12f),
            color = Color.White.copy(alpha = flareAlpha)
        )
        if (spec.level >= 3) {
            rotate(phase * 180f, Offset(cx + gemRx * 0.54f, gemCy - gemRy * 0.52f)) {
                drawFourPointSparkle(
                    cx = cx + gemRx * 0.54f,
                    cy = gemCy - gemRy * 0.52f,
                    r = s * 0.062f,
                    color = Color.White.copy(alpha = 0.65f + 0.35f * (1f - breath))
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBrilliantCutCrystal(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    outerBrush: Brush,
    topLight: Color,
    leftFacet: Color,
    rightFacet: Color,
    coreGlow: Color,
    sheenProgress: Float = 0.4f
) {
    val crownY = cy - ry * 0.36f
    val topY = cy - ry
    val botY = cy + ry
    val outer = Path().apply {
        moveTo(cx - rx * 0.56f, topY)
        lineTo(cx + rx * 0.56f, topY)
        lineTo(cx + rx, crownY)
        lineTo(cx, botY)
        lineTo(cx - rx, crownY)
        close()
    }
    drawPath(outer, outerBrush)

    val table = Path().apply {
        moveTo(cx - rx * 0.36f, topY + ry * 0.08f)
        lineTo(cx + rx * 0.36f, topY + ry * 0.08f)
        lineTo(cx + rx * 0.58f, crownY)
        lineTo(cx - rx * 0.58f, crownY)
        close()
    }
    drawPath(table, topLight.copy(alpha = 0.62f))

    val leftTri = Path().apply {
        moveTo(cx - rx, crownY)
        lineTo(cx - rx * 0.42f, crownY)
        lineTo(cx, botY)
        close()
    }
    drawPath(leftTri, leftFacet.copy(alpha = 0.46f))

    val rightTri = Path().apply {
        moveTo(cx + rx, crownY)
        lineTo(cx + rx * 0.42f, crownY)
        lineTo(cx, botY)
        close()
    }
    drawPath(rightTri, rightFacet.copy(alpha = 0.44f))

    val centerKite = Path().apply {
        moveTo(cx, topY + ry * 0.16f)
        lineTo(cx + rx * 0.42f, crownY)
        lineTo(cx, botY * 0.96f + topY * 0.04f)
        lineTo(cx - rx * 0.42f, crownY)
        close()
    }
    drawPath(centerKite, coreGlow.copy(alpha = 0.38f))

    // Dynamic diagonal specular light sweep clipped strictly inside the crystal silhouette
    clipPath(outer) {
        val sx = (cx - rx * 1.4f) + (rx * 2.8f) * sheenProgress
        drawLine(
            brush = Brush.horizontalGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = 0.52f), Color.Transparent),
                startX = sx - rx * 0.55f,
                endX = sx + rx * 0.55f
            ),
            start = Offset(sx - rx * 0.35f, topY - ry * 0.2f),
            end = Offset(sx + rx * 0.35f, botY + ry * 0.2f),
            strokeWidth = rx * 0.52f
        )
    }

    drawPath(outer, Color.White.copy(alpha = 0.78f), style = Stroke(rx * 0.055f, join = StrokeJoin.Round))
    drawLine(Color.White.copy(alpha = 0.65f), Offset(cx - rx, crownY), Offset(cx + rx, crownY), strokeWidth = rx * 0.04f)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSingleCrystalWing(
    cx: Float,
    cy: Float,
    s: Float,
    sign: Float,
    primary: Brush,
    layered: Boolean
) {
    fun wing(scaleMul: Float, yOff: Float, alpha: Float) {
        val w = Path().apply {
            moveTo(cx + sign * s * 0.14f, cy + yOff)
            lineTo(cx + sign * s * 0.47f * scaleMul, cy - s * 0.17f * scaleMul + yOff)
            lineTo(cx + sign * s * 0.41f * scaleMul, cy - s * 0.02f + yOff)
            lineTo(cx + sign * s * 0.35f * scaleMul, cy + s * 0.09f * scaleMul + yOff)
            lineTo(cx + sign * s * 0.14f, cy + s * 0.12f + yOff)
            close()
        }
        drawPath(w, primary, alpha = alpha)
        drawPath(w, Color.White.copy(alpha = 0.58f * alpha), style = Stroke(s * 0.015f, join = StrokeJoin.Round))
    }
    if (layered) {
        wing(1.05f, -s * 0.05f, 0.72f)
    }
    wing(0.92f, s * 0.03f, 0.96f)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPrismCrownTriad(
    cx: Float,
    cy: Float,
    w: Float,
    h: Float,
    brush: Brush
) {
    val mid = Path().apply {
        moveTo(cx, cy - h * 0.72f)
        lineTo(cx + w * 0.18f, cy)
        lineTo(cx, cy + h * 0.34f)
        lineTo(cx - w * 0.18f, cy)
        close()
    }
    val left = Path().apply {
        moveTo(cx - w * 0.44f, cy - h * 0.32f)
        lineTo(cx - w * 0.14f, cy + h * 0.04f)
        lineTo(cx - w * 0.24f, cy + h * 0.36f)
        lineTo(cx - w * 0.46f, cy + h * 0.12f)
        close()
    }
    val right = Path().apply {
        moveTo(cx + w * 0.44f, cy - h * 0.32f)
        lineTo(cx + w * 0.14f, cy + h * 0.04f)
        lineTo(cx + w * 0.24f, cy + h * 0.36f)
        lineTo(cx + w * 0.46f, cy + h * 0.12f)
        close()
    }
    drawPath(left, brush)
    drawPath(right, brush)
    drawPath(mid, brush)
    drawPath(mid, Color.White.copy(alpha = 0.75f), style = Stroke(w * 0.025f, join = StrokeJoin.Round))
}

/**
 * 行内立体晶钻贵族铭牌（参考 lv_pack 横向徽章胶囊：左侧晶钻探出 + 无边框流光渐变底，零线框！）
 */
@Composable
fun NobleInlineRibbonBadge(
    level: Int,
    text: String,
    modifier: Modifier = Modifier,
    iconUrl: String = "",
    onClick: (() -> Unit)? = null
) {
    val pillBrush = when (level) {
        0 -> Brush.horizontalGradient(listOf(Color(0xFFF3F4F6), Color(0xFFE5E7EB)))
        1 -> Brush.horizontalGradient(listOf(Color(0xFFFBE9DD), Color(0xFFF3D4BE)))
        2 -> Brush.horizontalGradient(listOf(Color(0xFFDBEAFE), Color(0xFFBFDBFE)))
        3 -> Brush.horizontalGradient(listOf(Color(0xFFFFF3C4), Color(0xFFF6D68B)))
        4 -> Brush.horizontalGradient(listOf(Color(0xFFD1FAE5), Color(0xFF86EFAC)))
        5 -> Brush.horizontalGradient(listOf(Color(0xFFE0E7FF), Color(0xFFC7D2FE)))
        6 -> Brush.horizontalGradient(listOf(Color(0xFFF3E8FF), Color(0xFFE9D5FF)))
        else -> Brush.horizontalGradient(listOf(Color(0xFFFFF0B8), Color(0xFFF3C357)))
    }
    val textColor = when (level) {
        0 -> Color(0xFF4B5563)
        1 -> Color(0xFF7C3F19)
        2 -> Color(0xFF1E40AF)
        3 -> Color(0xFF784A0B)
        4 -> Color(0xFF065F46)
        5 -> Color(0xFF3730A3)
        6 -> Color(0xFF6B21A8)
        else -> Color(0xFF5A3306)
    }
    Box(
        modifier = modifier
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        if (level > 0) {
            Row(
                modifier = Modifier
                    .padding(start = 8.dp)
                    .height(20.dp)
                    .clip(IosShapes.Pill)
                    .background(pillBrush)
                    .padding(start = 15.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = text,
                    style = TextStyle(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = textColor,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    maxLines = 1
                )
            }
            NobleTierIcon(level = level, iconUrl = iconUrl, size = 21.dp)
        } else {
            Row(
                modifier = Modifier
                    .height(20.dp)
                    .clip(IosShapes.Pill)
                    .background(pillBrush)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = text,
                    style = TextStyle(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * 原创俱乐部星号通行铭牌（精工矢量四芒切面星徽 + 细竖分隔 + 等宽数字，摒弃生硬字符与橙红胶囊）
 */
@Composable
fun PrettyIdBadge(
    store: AppLiveStore,
    modifier: Modifier = Modifier,
    minimal: Boolean = false
) {
    val shortId = store.api.currentBossId(store.userProfile.shortId) ?: return
    val context = LocalContext.current
    val isDark = AppColors.darkMode
    val accent = if (isDark) Color(0xFFFFEAB0) else Color(0xFF181B22)
    val sub = if (isDark) Color(0xFF9EA6B6) else Color(0xFF6B7280)
    val divCol = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFFDDE2EA)
    val copyAction = {
        if (store.api.currentBossId(store.userProfile.shortId) == shortId) {
            try {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                if (clipboard == null) {
                    store.showToast("无法复制，请重试")
                } else {
                    val clip = ClipData.newPlainText("老板短 ID", shortId)
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                    clipboard.setPrimaryClip(clip)
                    store.showToast("已复制")
                }
            } catch (_: RuntimeException) {
                store.showToast("无法复制，请重试")
            }
        }
    }
    if (minimal) {
        Row(
            modifier = modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClickLabel = "复制老板短 ID",
                    onClick = copyAction
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = "ID $shortId",
                style = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    color = sub,
                    fontFeatureSettings = "tnum",
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                ),
                maxLines = 1,
                softWrap = false
            )
            // Lightweight linear copy glyph
            Canvas(modifier = Modifier.size(13.dp)) {
                val sw = 1.25.dp.toPx()
                val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawRoundRect(
                    color = sub,
                    topLeft = Offset(size.width * 0.30f, size.height * 0.30f),
                    size = Size(size.width * 0.58f, size.height * 0.58f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
                    style = st
                )
                val back = Path().apply {
                    moveTo(size.width * 0.16f, size.height * 0.66f)
                    lineTo(size.width * 0.16f, size.height * 0.16f)
                    lineTo(size.width * 0.66f, size.height * 0.16f)
                }
                drawPath(back, color = sub, style = st)
            }
        }
        return
    }
    Row(
        modifier = modifier
            .height(28.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = "复制老板短 ID",
                onClick = copyAction
            )
            .padding(end = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Bespoke multi-faceted golden 4-point star vector emblem (replaces crude Unicode ✦)
        Canvas(modifier = Modifier.size(13.dp)) {
            val w = size.width
            val h = size.height
            val cx = w * 0.46f
            val cy = h * 0.52f
            val r = minOf(w, h) * 0.44f
            // Soft warm halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x4DEAB84D), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = r * 1.15f
                ),
                radius = r * 1.15f,
                center = Offset(cx, cy)
            )
            // Primary faceted 4-point star
            val star = Path().apply {
                moveTo(cx, cy - r)
                quadraticTo(cx + r * 0.22f, cy - r * 0.22f, cx + r, cy)
                quadraticTo(cx + r * 0.22f, cy + r * 0.22f, cx, cy + r)
                quadraticTo(cx - r * 0.22f, cy + r * 0.22f, cx - r, cy)
                quadraticTo(cx - r * 0.22f, cy - r * 0.22f, cx, cy - r)
                close()
            }
            drawPath(
                path = star,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFFFF4C2), Color(0xFFE7B646), Color(0xFFB57816)),
                    start = Offset(cx - r, cy - r),
                    end = Offset(cx + r, cy + r)
                )
            )
            // Bright upper-left specular facet
            val topFacet = Path().apply {
                moveTo(cx, cy - r * 0.85f)
                quadraticTo(cx + r * 0.14f, cy - r * 0.14f, cx + r * 0.42f, cy)
                lineTo(cx, cy)
                lineTo(cx - r * 0.42f, cy)
                quadraticTo(cx - r * 0.14f, cy - r * 0.14f, cx, cy - r * 0.85f)
                close()
            }
            drawPath(path = topFacet, color = Color.White.copy(alpha = 0.45f))
            // Core glint
            drawCircle(Color.White.copy(alpha = 0.92f), r * 0.17f, Offset(cx, cy))
            // Tiny companion satellite star at top-right
            val sx = w * 0.82f
            val sy = h * 0.22f
            val sr = r * 0.34f
            val mini = Path().apply {
                moveTo(sx, sy - sr)
                lineTo(sx + sr * 0.35f, sy - sr * 0.35f)
                lineTo(sx + sr, sy)
                lineTo(sx + sr * 0.35f, sy + sr * 0.35f)
                lineTo(sx, sy + sr)
                lineTo(sx - sr * 0.35f, sy + sr * 0.35f)
                lineTo(sx - sr, sy)
                lineTo(sx - sr * 0.35f, sy - sr * 0.35f)
                close()
            }
            drawPath(path = mini, color = Color(0xFFE5B342))
        }
        Text(
            text = "ID",
            style = TextStyle(
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = sub,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1,
            softWrap = false
        )
        Box(modifier = Modifier.width(0.8.dp).height(9.dp).background(divCol))
        Text(
            text = shortId,
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                fontFeatureSettings = "tnum",
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1,
            softWrap = false
        )
        Text("复制", color = AppColors.VoiceBlue, fontSize = 10.sp, maxLines = 1)
    }
}

/**
 * 推特风官方小蓝 V 认证徽章（#1D9BF0 八瓣锯齿蓝印 + 居中纯白对勾，清晰锐利、零多余文字遮挡）
 */
@Composable
fun TwitterBlueVerifiedBadge(
    size: Dp = 15.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val rOuter = minOf(w, h) * 0.49f
        val rInner = rOuter * 0.80f
        val lobes = 8
        val seal = Path()
        val totalPts = lobes * 2
        for (i in 0 until totalPts) {
            val angle = (-90.0 + i * (360.0 / totalPts)) * PI / 180.0
            val nextAngle = (-90.0 + (i + 1) * (360.0 / totalPts)) * PI / 180.0
            val midAngle = (angle + nextAngle) * 0.5
            val rCur = if (i % 2 == 0) rOuter else rInner
            val rNext = if (i % 2 == 0) rInner else rOuter
            val x1 = cx + (cos(angle) * rCur).toFloat()
            val y1 = cy + (sin(angle) * rCur).toFloat()
            val x2 = cx + (cos(nextAngle) * rNext).toFloat()
            val y2 = cy + (sin(nextAngle) * rNext).toFloat()
            val ctrlR = if (i % 2 == 0) rOuter * 0.99f else rInner * 1.04f
            val cpx = cx + (cos(midAngle) * ctrlR).toFloat()
            val cpy = cy + (sin(midAngle) * ctrlR).toFloat()
            if (i == 0) seal.moveTo(x1, y1)
            seal.quadraticTo(cpx, cpy, x2, y2)
        }
        seal.close()
        drawPath(
            path = seal,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF28A9FA), Color(0xFF1D9BF0), Color(0xFF0E84D6)),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )
        )
        // Crisp white checkmark
        val check = Path().apply {
            moveTo(cx - rOuter * 0.34f, cy + rOuter * 0.02f)
            lineTo(cx - rOuter * 0.08f, cy + rOuter * 0.28f)
            lineTo(cx + rOuter * 0.38f, cy - rOuter * 0.24f)
        }
        drawPath(
            path = check,
            color = Color.White,
            style = Stroke(
                width = (minOf(w, h) * 0.145f).coerceAtLeast(1.4f),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

/**
 * 原创极简俱乐部身份标识（淡青墨轻标，绝不照搬黄色 ID 胶囊）
 */
@Composable
fun AccountIdBadge(
    handle: String,
    modifier: Modifier = Modifier
) {
    val bg = if (AppColors.darkMode) Color(0xFF172626) else Color(0xFFEDF7F5)
    val fg = if (AppColors.darkMode) Color(0xFF5EEAD4) else Color(0xFF0F766E)
    Row(
        modifier = modifier
            .height(22.dp)
            .clip(IosRoundedShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = handle,
            style = TextStyle(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1
        )
    }
}

/**
 * 星芒星轨等级选择器（参考第 2 张截图星轨节点交互：选中态以放大发光四芒星突出，彻底取消线框胶囊！）
 */
@Composable
fun ConstellationTierSelector(
    tiers: List<NobleTierSpec>,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTier = tiers.getOrElse(activeIndex) { tiers.first() }
    val lineColor = if (AppColors.darkMode) Color.White.copy(alpha = 0.14f) else Color(0xFFE5E7EB)
    val starPath = remember { Path() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        // Horizontal constellation hairline behind stars
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .padding(horizontal = 24.dp)
        ) {
            val y = size.height * 0.5f
            drawLine(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, lineColor, activeTier.metalMain.copy(alpha = 0.45f), lineColor, Color.Transparent)
                ),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx()
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            tiers.forEachIndexed { idx, tier ->
                val selected = idx == activeIndex
                val emphasis by animateFloatAsState(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = MotionSpecs.MorphControl,
                    label = "constStar_$idx"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .tactileClickable(shape = IosRoundedShape(10.dp), pressedScale = 0.92f, showHighlight = false) {
                            onSelect(idx)
                        }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.5f
                            if (emphasis > 0.05f) {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(tier.metalMain.copy(alpha = 0.42f * emphasis), Color.Transparent),
                                        center = Offset(cx, cy),
                                        radius = size.minDimension * 0.54f
                                    ),
                                    radius = size.minDimension * 0.54f,
                                    center = Offset(cx, cy)
                                )
                            }
                            val r = size.minDimension * 0.35f
                            starPath.rewind()
                            starPath.moveTo(cx, cy - r)
                            starPath.quadraticTo(cx + r * 0.2f, cy - r * 0.2f, cx + r, cy)
                            starPath.quadraticTo(cx + r * 0.2f, cy + r * 0.2f, cx, cy + r)
                            starPath.quadraticTo(cx - r * 0.2f, cy + r * 0.2f, cx - r, cy)
                            starPath.quadraticTo(cx - r * 0.2f, cy - r * 0.2f, cx, cy - r)
                            starPath.close()
                            drawPath(
                                path = starPath,
                                color = if (selected) tier.metalMain else AppColors.InkMuted.copy(alpha = 0.35f)
                            )
                            if (emphasis > 0.3f) {
                                drawCircle(Color.White.copy(alpha = 0.9f * emphasis), r * 0.22f, Offset(cx, cy))
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tier.title,
                        fontSize = if (selected) 11.5.sp else 10.5.sp,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (selected) AppColors.InkPrimary else AppColors.InkMuted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCrownShape(
    cx: Float,
    cy: Float,
    width: Float,
    height: Float,
    fill: Brush,
    rim: Color
) {
    val halfW = width * 0.5f
    val top = cy - height * 0.5f
    val bottom = cy + height * 0.5f
    val crown = Path().apply {
        moveTo(cx - halfW * 0.78f, bottom)
        lineTo(cx - halfW, top + height * 0.22f)
        lineTo(cx - halfW * 0.44f, top + height * 0.55f)
        lineTo(cx, top)
        lineTo(cx + halfW * 0.44f, top + height * 0.55f)
        lineTo(cx + halfW, top + height * 0.22f)
        lineTo(cx + halfW * 0.78f, bottom)
        close()
    }
    drawPath(crown, fill)
    drawPath(crown, rim.copy(alpha = 0.82f), style = Stroke(width * 0.035f, join = StrokeJoin.Round))
    // Crown base jewel bar
    drawLine(
        color = rim.copy(alpha = 0.85f),
        start = Offset(cx - halfW * 0.72f, bottom - height * 0.14f),
        end = Offset(cx + halfW * 0.72f, bottom - height * 0.14f),
        strokeWidth = height * 0.11f,
        cap = StrokeCap.Round
    )
    drawCircle(rim, width * 0.055f, Offset(cx, top))
    drawCircle(rim, width * 0.042f, Offset(cx - halfW, top + height * 0.22f))
    drawCircle(rim, width * 0.042f, Offset(cx + halfW, top + height * 0.22f))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWingPair(
    cx: Float,
    cy: Float,
    s: Float,
    brush: Brush
) {
    val leftWing = Path().apply {
        moveTo(cx - s * 0.12f, cy + s * 0.04f)
        cubicTo(cx - s * 0.34f, cy - s * 0.18f, cx - s * 0.46f, cy - s * 0.14f, cx - s * 0.47f, cy - s * 0.04f)
        cubicTo(cx - s * 0.38f, cy + s * 0.02f, cx - s * 0.44f, cy + s * 0.09f, cx - s * 0.36f, cy + s * 0.16f)
        cubicTo(cx - s * 0.27f, cy + s * 0.18f, cx - s * 0.20f, cy + s * 0.14f, cx - s * 0.12f, cy + s * 0.14f)
        close()
    }
    val rightWing = Path().apply {
        moveTo(cx + s * 0.12f, cy + s * 0.04f)
        cubicTo(cx + s * 0.34f, cy - s * 0.18f, cx + s * 0.46f, cy - s * 0.14f, cx + s * 0.47f, cy - s * 0.04f)
        cubicTo(cx + s * 0.38f, cy + s * 0.02f, cx + s * 0.44f, cy + s * 0.09f, cx + s * 0.36f, cy + s * 0.16f)
        cubicTo(cx + s * 0.27f, cy + s * 0.18f, cx + s * 0.20f, cy + s * 0.14f, cx + s * 0.12f, cy + s * 0.14f)
        close()
    }
    drawPath(leftWing, brush)
    drawPath(rightWing, brush)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLaurelArc(
    cx: Float,
    cy: Float,
    radius: Float,
    brush: Brush,
    strokeW: Float
) {
    drawArc(
        brush = brush,
        startAngle = 128f,
        sweepAngle = 104f,
        useCenter = false,
        topLeft = Offset(cx - radius, cy - radius),
        size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
        style = Stroke(strokeW, cap = StrokeCap.Round)
    )
    drawArc(
        brush = brush,
        startAngle = -52f,
        sweepAngle = 104f,
        useCenter = false,
        topLeft = Offset(cx - radius, cy - radius),
        size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
        style = Stroke(strokeW, cap = StrokeCap.Round)
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFacetedDiamond(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    mainColor: Color,
    coreHighlight: Color
) {
    val outer = Path().apply {
        moveTo(cx, cy - ry)
        lineTo(cx + rx, cy)
        lineTo(cx, cy + ry)
        lineTo(cx - rx, cy)
        close()
    }
    drawPath(
        outer,
        Brush.linearGradient(
            listOf(coreHighlight, mainColor, mainColor.copy(alpha = 0.72f)),
            Offset(cx - rx, cy - ry),
            Offset(cx + rx, cy + ry)
        )
    )
    val topFacet = Path().apply {
        moveTo(cx, cy - ry * 0.85f)
        lineTo(cx + rx * 0.45f, cy - ry * 0.10f)
        lineTo(cx, cy + ry * 0.08f)
        lineTo(cx - rx * 0.45f, cy - ry * 0.10f)
        close()
    }
    drawPath(topFacet, coreHighlight.copy(alpha = 0.78f))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFacetedDiamond(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    brush: Brush,
    highlight: Color
) {
    val outer = Path().apply {
        moveTo(cx, cy - ry)
        lineTo(cx + rx, cy)
        lineTo(cx, cy + ry)
        lineTo(cx - rx, cy)
        close()
    }
    drawPath(outer, brush)
    drawPath(outer, highlight.copy(alpha = 0.75f), style = Stroke(rx * 0.12f))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStarGem(
    cx: Float,
    cy: Float,
    r: Float,
    fill: Color,
    highlight: Color
) {
    val path = Path().apply {
        val pts = 5
        for (i in 0 until pts * 2) {
            val rad = if (i % 2 == 0) r else r * 0.46f
            val a = (-90.0 + i * (180.0 / pts)) * PI / 180.0
            val px = cx + (cos(a) * rad).toFloat()
            val py = cy + (sin(a) * rad).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    drawPath(path, Brush.radialGradient(listOf(highlight, fill), Offset(cx, cy - r * 0.2f), r * 1.2f))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStarGem(
    cx: Float,
    cy: Float,
    r: Float,
    brush: Brush,
    rim: Color
) {
    val path = Path().apply {
        val pts = 8
        for (i in 0 until pts * 2) {
            val rad = if (i % 2 == 0) r else r * 0.44f
            val a = (-90.0 + i * (180.0 / pts)) * PI / 180.0
            val px = cx + (cos(a) * rad).toFloat()
            val py = cy + (sin(a) * rad).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    drawPath(path, brush)
    drawPath(path, rim.copy(alpha = 0.8f), style = Stroke(r * 0.08f))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFourPointSparkle(
    cx: Float,
    cy: Float,
    r: Float,
    color: Color
) {
    val p = Path().apply {
        moveTo(cx, cy - r)
        quadraticTo(cx + r * 0.18f, cy - r * 0.18f, cx + r, cy)
        quadraticTo(cx + r * 0.18f, cy + r * 0.18f, cx, cy + r)
        quadraticTo(cx - r * 0.18f, cy + r * 0.18f, cx - r, cy)
        quadraticTo(cx - r * 0.18f, cy - r * 0.18f, cx, cy - r)
        close()
    }
    drawPath(p, color)
}

/* ============================================================================
   3. 达人页定制华丽金属铭牌称号（立体徽章 + 黑金/苍蓝/翡翠/紫晶雕花铭牌 + 流光扫掠）
   ============================================================================ */

@Composable
fun TalentTitleCrestBadge(
    group: String,
    titleText: String,
    modifier: Modifier = Modifier
) {
    val (bgBrush, rimColor, textColor, emblemLevel) = when (group) {
        "明星" -> QuadTitleSpec(
            bgBrush = Brush.horizontalGradient(listOf(Color(0xFF2D210E), Color(0xFF17120B), Color(0xFF3A2910))),
            rimColor = Color(0xFFEBC366),
            textColor = Color(0xFFFFEAB0),
            emblemLevel = 7
        )
        "人气" -> QuadTitleSpec(
            bgBrush = Brush.horizontalGradient(listOf(Color(0xFF0E2140), Color(0xFF0A1428), Color(0xFF163260))),
            rimColor = Color(0xFF7CC0FF),
            textColor = Color(0xFFDBEAFE),
            emblemLevel = 5
        )
        "推荐" -> QuadTitleSpec(
            bgBrush = Brush.horizontalGradient(listOf(Color(0xFF0B271F), Color(0xFF071712), Color(0xFF113C30))),
            rimColor = Color(0xFF5EEAD4),
            textColor = Color(0xFFD1FAE5),
            emblemLevel = 4
        )
        else -> QuadTitleSpec(
            bgBrush = Brush.horizontalGradient(listOf(Color(0xFF24133D), Color(0xFF130A22), Color(0xFF351A5C))),
            rimColor = Color(0xFFC4B5FD),
            textColor = Color(0xFFF3E8FF),
            emblemLevel = 6
        )
    }

    val sheenState = if (LocalTabActive.current) {
        rememberInfiniteTransition(label = "titleSheen_$group").animateFloat(
            initialValue = -0.4f,
            targetValue = 1.6f,
            animationSpec = infiniteRepeatable(tween(3000, easing = LinearEasing), RepeatMode.Restart),
            label = "sheen"
        )
    } else null

    val shape = IosShapes.Pill
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush)
            .border(0.85.dp, rimColor.copy(alpha = 0.65f), shape)
    ) {
        // Diagonal metallic sheen sweep (draw-phase only, 0 recomposition)
        Canvas(modifier = Modifier.matchParentSize()) {
            val t = sheenState?.value ?: return@Canvas
            val x = size.width * t
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.24f), Color.Transparent),
                    startX = x - size.width * 0.28f,
                    endX = x + size.width * 0.28f
                ),
                start = Offset(x - size.height * 0.4f, 0f),
                end = Offset(x + size.height * 0.4f, size.height),
                strokeWidth = size.width * 0.26f
            )
        }
        Row(
            modifier = Modifier.padding(start = 4.dp, end = 8.dp, top = 2.5.dp, bottom = 2.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            NobleCrestEmblem(level = emblemLevel, size = 16.dp, animated = false)
            Text(
                text = titleText,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.3.sp,
                color = textColor,
                maxLines = 1
            )
        }
    }
}

private data class QuadTitleSpec(
    val bgBrush: Brush,
    val rimColor: Color,
    val textColor: Color,
    val emblemLevel: Int
)

/* ============================================================================
   4. 「我的」页轻盈无边框贵族尊享条（自然融于纯白页，零厚重线框盒子）
   ============================================================================ */

@Composable
fun NobleVipBannerCard(
    currentLevel: Int,
    title: String,
    currentExp: Int,
    nextLevelExp: Int?,
    modifier: Modifier = Modifier,
    iconUrl: String = "",
    nextTierNameOverride: String = "",
    nextTierIconUrl: String = "",
    onClick: () -> Unit
) {
    val progress = nextLevelExp?.let { if (it > 0) (currentExp.toFloat() / it).coerceIn(0f, 1f) else 0f }
    val nextTierName = remember(currentLevel, nextTierNameOverride) {
        nextTierNameOverride.ifBlank { NOBLE_TIERS.firstOrNull { it.level == currentLevel + 1 }?.title.orEmpty() }
    }
    val displayTitle = if (currentLevel <= 0) {
        title.ifBlank { "普通会员" }
    } else {
        "Lv.$currentLevel ${title.ifBlank { nobleTierForLevel(currentLevel).title }}"
    }
    val emblemLevel = if (currentLevel > 0) currentLevel.coerceIn(1, 7) else 1
    val emblemUrl = if (currentLevel > 0) iconUrl else nextTierIconUrl
    val cardShape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    val bgBrush = Brush.horizontalGradient(
        listOf(Color(0xFF33353A), Color(0xFF232429), Color(0xFF1A1B1F))
    )
    val titleCol = Color(0xFFFFE59E)
    val subCol = Color(0xFFD5D8DF)
    val goldAccent = AppColors.Gold

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(bgBrush)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        // Subtle golden wave ribbons in lower-right corner
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x28FFDA38), Color.Transparent),
                    center = Offset(w * 0.84f, h * 0.65f),
                    radius = h * 0.95f
                ),
                radius = h * 0.95f,
                center = Offset(w * 0.84f, h * 0.65f)
            )
            for (i in 0..2) {
                val dy = i * 5.5.dp.toPx()
                val wave = Path().apply {
                    moveTo(w * 0.50f, h + 4.dp.toPx())
                    cubicTo(w * 0.64f, h * 0.60f + dy, w * 0.78f, h * 0.92f + dy, w * 1.02f, h * 0.42f + dy)
                }
                drawPath(
                    path = wave,
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, Color(0x55E9C36B), Color(0x22E9C36B)),
                        startX = w * 0.50f,
                        endX = w
                    ),
                    style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = displayTitle,
                        fontSize = 17.sp,
                        lineHeight = 23.sp,
                        fontWeight = FontWeight.Bold,
                        color = titleCol,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (currentLevel <= 0) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Lv.0",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFEBD499)
                            )
                        }
                    }
                }
                Text(
                    text = "查看权益 ›",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFEBD499)
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val subtitle = when {
                        nextLevelExp == null -> "成长值 $currentExp"
                        nextTierName.isNotBlank() && nextLevelExp > currentExp ->
                            "成长值 $currentExp/$nextLevelExp · 还差 ${nextLevelExp - currentExp} 升$nextTierName"
                        else -> "成长值 $currentExp/$nextLevelExp"
                    }
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = subCol,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (progress != null) {
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.24f)),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress.coerceAtLeast(0.03f))
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(Brush.horizontalGradient(listOf(goldAccent, Color(0xFFFFF0A6))))
                            )
                        }
                    }
                }
                NobleTierIcon(
                    level = emblemLevel,
                    iconUrl = emblemUrl,
                    size = 40.dp
                )
            }
        }
    }
}

/**
 * 随贵族等级（Lv.1 → Lv.7）逐级递增的卡片内部建筑级奢华装饰纹样：
 * - Lv.1：极简拉丝微光
 * - Lv.2：+ 几何银菱纹与双环底纹
 * - Lv.3：+ 流金雕花同心环 + 四隅金角饰 + 扫光束
 * - Lv.4：+ 翡翠切面棱线 + 展翼弧光 + 微星尘
 * - Lv.5：+ 苍穹斜倾星轨环 + 星芒点阵 + 双层扫光
 * - Lv.6：+ 皇室内嵌双金框 + 巴洛克拱纹 + 密布紫金星尘
 * - Lv.7：+ 18 道旋转帝皇放射圣光 + 四角红宝铆钉 + 双翼金浪雕纹 + 璀璨星辉星尘
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawProgressiveTierBackdrop(
    tier: NobleTierSpec,
    sheen: Float,
    compact: Boolean = false
) {
    val w = size.width
    val h = size.height
    val lv = tier.level
    val cx = w * 0.80f
    val cy = h * 0.44f

    // Level 1+: Base spotlight aura behind crest
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(tier.metalMain.copy(alpha = 0.16f + lv * 0.025f), Color.Transparent),
            center = Offset(cx, cy),
            radius = w * (0.36f + lv * 0.025f)
        ),
        radius = w * (0.36f + lv * 0.025f),
        center = Offset(cx, cy)
    )

    // Level 1+: Subtle brushed diagonal metallic line
    drawLine(
        color = tier.metalLight.copy(alpha = 0.06f),
        start = Offset(0f, h * 0.88f),
        end = Offset(w * 0.48f, 0f),
        strokeWidth = 1f * density
    )

    // Level 2+: Geometric chevron lattice & double ring
    if (lv >= 2) {
        drawCircle(tier.metalLight.copy(alpha = 0.08f), w * 0.20f, Offset(cx, cy), style = Stroke(0.9f * density))
        val step = 18f * density
        for (i in 0..3) {
            val ox = w * 0.56f + i * step
            drawLine(
                color = tier.metalLight.copy(alpha = 0.055f),
                start = Offset(ox, 0f),
                end = Offset(ox - h * 0.35f, h),
                strokeWidth = 0.8f * density
            )
        }
    }

    // Level 3+: Guilloché outer ring + royal L-corner brackets + sweeping specular beam
    if (lv >= 3) {
        drawCircle(tier.metalLight.copy(alpha = 0.065f), w * 0.32f, Offset(cx, cy), style = Stroke(0.85f * density))
        if (!compact) {
            val pad = 9f * density
            val arm = 12f * density
            val cornerCol = tier.metalLight.copy(alpha = 0.26f)
            val sw = 1.1f * density
            drawLine(cornerCol, Offset(pad, pad + arm), Offset(pad, pad), strokeWidth = sw)
            drawLine(cornerCol, Offset(pad, pad), Offset(pad + arm, pad), strokeWidth = sw)
            drawLine(cornerCol, Offset(w - pad, h - pad - arm), Offset(w - pad, h - pad), strokeWidth = sw)
            drawLine(cornerCol, Offset(w - pad, h - pad), Offset(w - pad - arm, h - pad), strokeWidth = sw)
        }
        val bx = w * sheen
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, tier.metalLight.copy(alpha = 0.13f + lv * 0.01f), Color.Transparent),
                startX = bx - w * 0.22f,
                endX = bx + w * 0.22f
            ),
            start = Offset(bx - h * 0.55f, 0f),
            end = Offset(bx + h * 0.55f, h),
            strokeWidth = w * 0.20f
        )
    }

    // Level 4+: Faceted diamond prism lattice + swept wing arcs
    if (lv >= 4) {
        val dCol = tier.metalMain.copy(alpha = 0.14f)
        val rx = 28f * density
        val ry = 36f * density
        val diamond = Path().apply {
            moveTo(cx, cy - ry); lineTo(cx + rx, cy); lineTo(cx, cy + ry); lineTo(cx - rx, cy); close()
        }
        drawPath(diamond, dCol, style = Stroke(1f * density))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tier.gemColor.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(w * 0.10f, h * 0.92f),
                radius = w * 0.36f
            ),
            radius = w * 0.36f,
            center = Offset(w * 0.10f, h * 0.92f)
        )
    }

    // Level 5+: Celestial orbital arcs + constellation stars
    if (lv >= 5) {
        val orbitCol = tier.metalLight.copy(alpha = 0.16f)
        drawArc(
            color = orbitCol,
            startAngle = -20f,
            sweepAngle = 165f,
            useCenter = false,
            topLeft = Offset(cx - w * 0.38f, cy - h * 0.38f),
            size = androidx.compose.ui.geometry.Size(w * 0.76f, h * 0.76f),
            style = Stroke(1.1f * density)
        )
        val starCoords = listOf(
            Offset(w * 0.52f, h * 0.20f),
            Offset(w * 0.62f, h * 0.74f),
            Offset(w * 0.91f, h * 0.22f),
            Offset(w * 0.44f, h * 0.82f)
        )
        starCoords.forEachIndexed { idx, pt ->
            drawFourPointSparkle(pt.x, pt.y, (3.2f + (idx % 2) * 1.6f) * density, tier.metalLight.copy(alpha = 0.55f))
        }
    }

    // Level 6+: Inner royal engraved inset double-frame + corner filigree + rich stardust
    if (lv >= 6 && !compact) {
        val inset = 6.5f * density
        val frameCol = tier.metalLight.copy(alpha = 0.24f)
        drawRoundRect(
            color = frameCol,
            topLeft = Offset(inset, inset),
            size = androidx.compose.ui.geometry.Size(w - inset * 2f, h - inset * 2f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(9f * density, 9f * density),
            style = Stroke(0.85f * density)
        )
        val pad = 9f * density
        val arm = 12f * density
        val sw = 1.2f * density
        drawLine(tier.metalLight.copy(alpha = 0.35f), Offset(w - pad - arm, pad), Offset(w - pad, pad), strokeWidth = sw)
        drawLine(tier.metalLight.copy(alpha = 0.35f), Offset(w - pad, pad), Offset(w - pad, pad + arm), strokeWidth = sw)
        drawLine(tier.metalLight.copy(alpha = 0.35f), Offset(pad, h - pad - arm), Offset(pad, h - pad), strokeWidth = sw)
        drawLine(tier.metalLight.copy(alpha = 0.35f), Offset(pad, h - pad), Offset(pad + arm, h - pad), strokeWidth = sw)
        val dust = listOf(
            Offset(w * 0.14f, h * 0.18f), Offset(w * 0.35f, h * 0.14f),
            Offset(w * 0.58f, h * 0.48f), Offset(w * 0.72f, h * 0.84f),
            Offset(w * 0.88f, h * 0.76f), Offset(w * 0.26f, h * 0.78f)
        )
        dust.forEachIndexed { idx, pt ->
            drawCircle(tier.metalLight.copy(alpha = 0.35f + (idx % 3) * 0.12f), (1.3f + (idx % 2) * 0.8f) * density, pt)
        }
    }

    // Level 7 (EMPEROR): 18-ray imperial sunburst + gilded filigree waves + 4 ruby corner studs + dual aurora beams
    if (lv >= 7) {
        val rays = 18
        for (i in 0 until rays) {
            val angle = (i * (360.0 / rays) + sheen * 24.0) * PI / 180.0
            val rInner = w * 0.11f
            val rOuter = w * (if (i % 2 == 0) 0.46f else 0.33f)
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(tier.metalLight.copy(alpha = if (i % 2 == 0) 0.24f else 0.12f), Color.Transparent),
                    start = Offset(cx + cos(angle).toFloat() * rInner, cy + sin(angle).toFloat() * rInner),
                    end = Offset(cx + cos(angle).toFloat() * rOuter, cy + sin(angle).toFloat() * rOuter)
                ),
                start = Offset(cx + cos(angle).toFloat() * rInner, cy + sin(angle).toFloat() * rInner),
                end = Offset(cx + cos(angle).toFloat() * rOuter, cy + sin(angle).toFloat() * rOuter),
                strokeWidth = (if (i % 2 == 0) 1.4f else 0.9f) * density,
                cap = StrokeCap.Round
            )
        }
        val wave = Path().apply {
            moveTo(0f, h * 0.78f)
            cubicTo(w * 0.24f, h * 0.60f, w * 0.48f, h * 0.94f, w * 0.74f, h * 0.74f)
            cubicTo(w * 0.86f, h * 0.65f, w * 0.94f, h * 0.72f, w, h * 0.64f)
        }
        drawPath(wave, Brush.horizontalGradient(listOf(Color.Transparent, tier.metalMain.copy(alpha = 0.34f), tier.metalLight.copy(alpha = 0.45f))), style = Stroke(1.3f * density))
        if (!compact) {
            val studOff = 12f * density
            listOf(
                Offset(studOff, studOff),
                Offset(w - studOff, studOff),
                Offset(studOff, h - studOff),
                Offset(w - studOff, h - studOff)
            ).forEach { pt ->
                drawCircle(tier.metalLight.copy(alpha = 0.85f), 2.8f * density, pt)
                drawCircle(tier.gemColor, 1.5f * density, pt)
            }
        }
        val bx2 = w * (1.2f - sheen * 0.85f)
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, tier.gemColor.copy(alpha = 0.14f), Color.Transparent),
                startX = bx2 - w * 0.20f,
                endX = bx2 + w * 0.20f
            ),
            start = Offset(bx2 - h * 0.4f, 0f),
            end = Offset(bx2 + h * 0.4f, h),
            strokeWidth = w * 0.18f
        )
    }
}
