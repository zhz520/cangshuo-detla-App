package cn.zhanxingge.club.core.model

import androidx.compose.runtime.Immutable

// All prices, totals and balances are integer RMB cents, including presentation models.
fun Long.toYuan():String = java.math.BigDecimal.valueOf(this,2).stripTrailingZeros().toPlainString()
fun Int.bpsText(): String = java.math.BigDecimal.valueOf(toLong(), 2).stripTrailingZeros().toPlainString() + "%"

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
    val confirmText: String = "",
    val cancelText: String? = "取消",
    val danger: Boolean = false,
    val onConfirm: (() -> Unit)? = null
)

@Immutable
data class ClubProfile(
    val name: String = "",
    val hours: String = "",
    val priceListUrl: String = "",
    val inviteCode: String = "",
    val intro: String = "",
    val notice: String = "",
    val score: String = "",
    val logoUrl: String = ""
)

@Immutable
data class AppEntryConfig(val officialDemoCardTitle: String = "") {
    val officialDemoEnabled get() = officialDemoCardTitle.isNotBlank()
}

@Immutable
data class HomeShortcutItem(
    val slotNo: Int,
    val title: String,
    val iconKey: String,
    val actionType: String,
    val actionTarget: String = ""
)

@Immutable
data class ClubOption(
    val name: String,
    val id: Long,
    val nickname: String,
    val memberLevel: String,
    val pinned: Boolean,
    val muted: Boolean,
    val merchant: Boolean,
    val booster: Boolean,
    val active: Boolean,
    val memberLevelNo: Int = 0,
    val memberLevelIconUrl: String = ""
)

@Immutable
data class UserProfile(
    val nick: String = "",
    val shortId: String = "",
    val avatar: ImageKey = ImageKey.AVATAR_PRO_1,
    val bgImg: ImageKey = ImageKey.HERO_SEASON,
    val gender: String = "",
    val birthday: String = "",
    val zodiac: String = "",
    val city: String = "",
    val bio: String = "",
    val hideWealth: Boolean = false,
    val age: Int = 0,
    val likeCount: Int = 0,
    val avatarUrl:String="", val backgroundUrl:String=""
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
    val author: String = "",
    val views: String = "",
    val pinned: Boolean = false,
    val coverImage: ImageKey = ImageKey.HERO_SEASON,
    val coverUrl: String = "",
    val sections: List<Pair<String, String>> = emptyList(),
    val highlights: List<String> = emptyList(),
    val ctaLabel: String? = null
)

@Immutable
data class ServiceItem(
    val id: String,
    val game: String,
    val tag: String,
    val title: String,
    val desc: String,
    val price: Long,
    val image: ImageKey,
    val onSale: Boolean = true,
    val salesLabel: String = "",
    val skuId: Long = 0L, val hot:Boolean = false,
    val originalPrice: Long? = null,
    val unit: String = "",
    val platform: String = "",
    val salesCount: Int = 0,
    val imageUrl: String = ""
)

@Immutable
data class TalentItem(
    val id: String,
    val name: String,
    val avatar: ImageKey,
    val availability: String,
    val group: String,
    val star: Boolean,
    val game: String,
    val tier: String,
    val timbre: String,
    val voiceSec: Int,
    val waveProfile: String,
    val price: Long,
    val rate: String,
    val winRate: String,
    val orders: String,
    val bio: String,
    val city: String = "",
    val gender: String = "",
    val verified: Boolean = false,
    val badgeTier: String = "",
    val specialty: String = "",
    val promoTag: String? = null,
    val originalPrice: Long? = null,
    val unit: String = "",
    val designationBps: Int = 0,
    val avatarUrl: String = "",
    val coverImageUrl: String = "",
    val serviceTypes: String = "", val voiceUrl:String="",
    val album: List<String> = emptyList()
) {
    val assignable get() = availability == "IDLE"
    val status get() = when (availability) {
        "IDLE" -> "在线"
        "BUSY" -> "忙碌"
        "OFF_DUTY" -> "离线"
        else -> "暂不可约"
    }
    val designationLabel get() = if (designationBps > 0) "指定 +${designationBps.bpsText()}" else "免指定费"
}

@Immutable
data class ConversationPreview(
    val id: String,
    val name: String,
    val avatar: ImageKey,
    val preview: String,
    val time: String,
    val unreadCount: Int = 0,
    val online: Boolean = true,
    val avatarUrl: String = "",
    val channel: String = "",
    val orderId: String = "",
    val closed: Boolean = false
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
    val price: Long,
    val qty: Int,
    val checked: Boolean,
    val image: ImageKey,
    val imageUrl: String = ""
)

@Immutable
data class CheckoutDraft(
    val title: String = "",
    val sku: String = "",
    val image: ImageKey = ImageKey.GAME_PEACE,
    val basePrice: Long = 0L,
    val rush: Boolean = false,
    val coupon: Long = 0L,
    val talentName: String = "",
    val note: String = "",
    val imageUrl: String = "",
    val skuId:Long=0, val playerId:Long?=null, val qty:Int=1, val cart:Boolean=false, val extras:List<Long> = emptyList()
)

@Immutable
data class OrderItem(
    val id: String,
    val title: String,
    val sku: String,
    val talent: String,
    val csOwner: String,
    val amount: Long,
    val status: String,
    val progress: String, val refundable:Boolean,
    val image: ImageKey,
    val imageUrl: String = "",
    val orderNo: String = "",
    val paidAt: String = ""
) {
    fun inTab(tab: String) = when (tab) {
        "全部" -> true
        "售后" -> status == "售后" || status.contains("退款")
        else -> status == tab
    }
}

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
    val price: Long
)

@Immutable
data class TalentOrder(
    val id: String,
    val title: String,
    val amountCents: Long,
    val started: Boolean,
    val proofs: List<ImageKey>,
    val status: String,
    val teammate: String = "",
    val splitRatio: String = ""
)

@Immutable
data class CoopInvite(
    val id: String,
    val from: String,
    val title: String,
    val ratio: String,
    val shareEarn: Long
)

@Immutable
data class RefundRequest(
    val id: String,
    val title: String,
    val orderId: String,
    val amount: Long,
    val reason: String, val state:String=""
) {
    val firstReview get() = state == "PENDING_FIRST" || state == "WAIT_CS_REVIEW"
}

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

data class RankingEntry(
    val position: Long,
    val name: String,
    val avatarUrl: String,
    val score: String,
    val level: Int = 0,
    val memberLevel: String = "",
    val levelIconUrl: String = ""
)
data class RankingSnapshot(val rows: List<RankingEntry>, val mine: RankingEntry?, val updatedAt: String)

data class LiveBanner(val title:String,val imageUrl:String,val productId:String)
data class Sku(val id:Long,val name:String,val cents:Long, val unit: String = "")
data class Detail(val id:String,val skus:List<Sku>,val photos:List<String>,val extras:List<Sku>)
