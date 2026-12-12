package cn.zhanxingge.club.core.model

import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt

/**
 * 零正则分配的轻量金额格式化（避免在 LazyColumn 滚动帧中反复创建 Formatter）。
 */
fun Double.toYuan(withDecimals: Boolean = true): String {
    if (!withDecimals) return this.roundToInt().toString()
    val cents = (this * 100.0).roundToInt()
    val whole = cents / 100
    val frac = kotlin.math.abs(cents % 100)
    return if (frac < 10) "$whole.0$frac" else "$whole.$frac"
}

enum class AccountRole(val label: String) {
    PLAYER("普通玩家"),
    TALENT("认证达人"),
    MERCHANT("商家 / 客服"),
    PROMOTER("招商推广员")
}

enum class ImageKey {
    AVATAR_DOODLE,
    AVATAR_PRO_1,
    AVATAR_PRO_2,
    AVATAR_PRO_3,
    GAME_HOK,
    GAME_HOK_2,
    GAME_PEACE,
    HERO_OFFICIAL,
    HERO_SEASON
}

enum class ToastTone {
    INFO,
    SUCCESS,
    WARN,
    DANGER
}

@Immutable
data class ToastState(
    val message: String,
    val tone: ToastTone = ToastTone.INFO,
    val id: Long = System.currentTimeMillis()
)

@Immutable
data class ConfirmDialogState(
    val title: String,
    val description: String,
    val confirmText: String = "确定",
    val cancelText: String? = "取消",
    val danger: Boolean = false,
    val onConfirm: (() -> Unit)? = null
)

@Immutable
data class ClubProfile(
    val name: String = BrandConfig.DEFAULT_CLUB_NAME,
    val hours: String = "24h 在岗",
    val inviteCode: String = "XINGGE88",
    val intro: String = "专注王者荣耀、三角洲行动与和平精英高胜率护航，微信服务商直连分账保障。",
    val notice: String = "下单立享限时折扣 · 百星打手极速发车",
    val score: String = "4.9",
    val served: String = "5.2万+",
    val onlineCount: String = "18"
)

@Immutable
data class ClubOption(
    val name: String,
    val code: String,
    val score: String,
    val served: String,
    val onlineDesc: String,
    val badge: String
)

@Immutable
data class UserProfile(
    val nick: String = "林星晚",
    val shortId: String = "6391842",
    val avatar: ImageKey = ImageKey.AVATAR_PRO_1,
    val bgImg: ImageKey = ImageKey.HERO_SEASON,
    val gender: String = "女",
    val birthday: String = "02-14",
    val zodiac: String = "水瓶座",
    val city: String = "成都",
    val bio: String = "江畔何人初见月？常驻王者/三角洲，欢迎一起上分",
    val hideWealth: Boolean = false,
    val age: Int = 21,
    val likeCount: Int = 1286
)

@Immutable
data class GameCard(
    val game: String,
    val area: String,
    val rank: String,
    val showOnProfile: Boolean = true
)

enum class ServiceSortMode(val label: String) {
    RECOMMEND("综合"),
    SALES("销量"),
    PRICE_ASC("价格 ↑"),
    PRICE_DESC("价格 ↓"),
    NEWEST("最新")
}

@Immutable
data class AnnouncementItem(
    val id: String,
    val category: String,
    val title: String,
    val summary: String,
    val publishedAt: String,
    val author: String = "俱乐部运营中心",
    val views: String = "2.4k",
    val pinned: Boolean = false,
    val coverImage: ImageKey = ImageKey.HERO_SEASON,
    val coverUrl: String = "",
    val sections: List<Pair<String, String>> = emptyList(),
    val highlights: List<String> = emptyList(),
    val ctaLabel: String? = null,
    val ctaRoute: String? = null
)

@Immutable
data class ServiceItem(
    val id: String,
    val game: String,
    val tag: String,
    val title: String,
    val desc: String,
    val price: Double,
    val image: ImageKey,
    val onSale: Boolean = true,
    val salesLabel: String = "2.4k+已约",
    val originalPrice: Double? = null,
    val unit: String = "单",
    val platform: String = "手游",
    val salesCount: Int = 0,
    val imageUrl: String = ""
)

@Immutable
data class TalentItem(
    val id: String,
    val name: String,
    val avatar: ImageKey,
    val status: String,
    val group: String,
    val star: Boolean,
    val game: String,
    val tier: String,
    val timbre: String,
    val voiceSec: Int,
    val waveProfile: String,
    val price: Double,
    val rate: String,
    val winRate: String,
    val orders: String,
    val bio: String,
    val sharePercent: Int,
    val city: String = "",
    val gender: String = "全能",
    val verified: Boolean = true,
    val instantAccept: Boolean = true,
    val badgeTier: String = "凡蛊初成",
    val specialty: String = "突击护航",
    val promoTag: String? = null,
    val originalPrice: Double? = null,
    val unit: String = "单",
    val priceIncreaseRate: Int = 0,
    val avatarUrl: String = "",
    val coverImageUrl: String = "",
    val serviceTypes: String = "三角洲行动"
)

@Immutable
data class ConversationPreview(
    val id: String,
    val name: String,
    val avatar: ImageKey,
    val preview: String,
    val time: String,
    val unreadCount: Int = 0,
    val online: Boolean = true,
    val avatarUrl: String = ""
)

@Immutable
data class PendingTalent(
    val id: String,
    val name: String,
    val game: String,
    val tier: String,
    val avatar: ImageKey
)

@Immutable
data class CartItem(
    val uid: String,
    val serviceId: String,
    val title: String,
    val sku: String,
    val price: Double,
    val qty: Int,
    val checked: Boolean,
    val image: ImageKey,
    val imageUrl: String = ""
)

@Immutable
data class CheckoutDraft(
    val title: String = "新人福利单",
    val sku: String = "体验单 · 手游",
    val image: ImageKey = ImageKey.GAME_PEACE,
    val basePrice: Double = 59.90,
    val rush: Boolean = false,
    val coupon: Double = 10.0,
    val talentName: String = "系统秒派",
    val note: String = "三角洲手游 · 请先看备注",
    val imageUrl: String = "https://chuan742.idcgov.cn/file/742/2026/11/29/18dd8421436a46f4b2ea9a441d815e72.jpg",
    val talentSurchargeRate: Int = 0
)

@Immutable
data class OrderItem(
    val id: String,
    val title: String,
    val sku: String,
    val talent: String,
    val csOwner: String,
    val amount: Double,
    val status: String,
    val progress: String,
    val image: ImageKey,
    val imageUrl: String = ""
)

@Immutable
data class ChatMessage(
    val fromMe: Boolean,
    val text: String
)

@Immutable
data class HallOrder(
    val id: String,
    val game: String,
    val urgent: Boolean,
    val assigned: Boolean,
    val title: String,
    val price: Double,
    val earn: Double
)

@Immutable
data class TalentOrder(
    val id: String,
    val title: String,
    val earn: Double,
    val started: Boolean,
    val proofs: List<ImageKey>,
    val status: String,
    val teammate: String = "",
    val splitRatio: String = "50/50"
)

@Immutable
data class CoopInvite(
    val id: String,
    val from: String,
    val title: String,
    val ratio: String,
    val shareEarn: Double
)

@Immutable
data class RefundRequest(
    val id: String,
    val title: String,
    val bossId: String,
    val amount: Double,
    val reason: String
)

@Immutable
data class CsQueueItem(
    val bossId: String,
    val bossName: String,
    val type: String,
    val wait: String,
    val intent: String,
    val history: String
)

@Immutable
data class LockedBoss(
    val id: String,
    val name: String,
    val cs: String,
    val remain: String
)

@Immutable
data class StaffMember(
    val id: String,
    val name: String,
    val roles: String,
    val online: Boolean
)

@Immutable
data class LoginDevice(
    val id: String,
    val name: String,
    val meta: String,
    val current: Boolean
)

@Immutable
data class WithdrawRequest(
    val id: String,
    val name: String,
    val amountText: String
)
