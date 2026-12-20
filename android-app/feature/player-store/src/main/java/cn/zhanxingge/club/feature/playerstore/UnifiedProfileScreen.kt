package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppBottomSheet
import cn.zhanxingge.club.core.designsystem.components.AppIconSizes
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.ChoiceStrip
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.EmptyResult
import cn.zhanxingge.club.core.designsystem.components.HeartParticleBurstButton
import cn.zhanxingge.club.core.designsystem.components.InlineRegionSkeleton
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.NobleInlineRibbonBadge
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrettyIdBadge
import cn.zhanxingge.club.core.designsystem.components.SearchPillField
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.TalentTitleCrestBadge
import cn.zhanxingge.club.core.designsystem.components.TwitterBlueVerifiedBadge
import cn.zhanxingge.club.core.designsystem.components.UserAvatar
import cn.zhanxingge.club.core.designsystem.components.parallaxHeader
import cn.zhanxingge.club.core.designsystem.components.tactileClickable
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.designsystem.theme.IosShapes
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.ServiceItem
import cn.zhanxingge.club.core.model.TalentItem
import cn.zhanxingge.club.core.model.toYuan
import cn.zhanxingge.club.core.network.ChatTarget

@Composable
fun UnifiedProfileScreen(
    store: AppLiveStore,
    isTalent: Boolean,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val u = store.userProfile
    val selected = store.selectedTalent
    if (isTalent && selected == null) {
        Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
            AppTopBar("达人主页", onBack)
            if (store.rosterLoading) InlineRegionSkeleton(modifier = Modifier.padding(16.dp))
            else EmptyResult("该达人暂不可见", action = "返回") { onBack() }
        }
        return
    }
    val talent = if (isTalent) requireNotNull(selected)
    else TalentItem("", u.nick, u.avatar, "", "", false, "", "", "", 0, "", 0L, "", "", "", u.bio)
    val liked = isTalent && store.likedTalents.contains(talent.id)
    var showVisibilitySheet by remember { mutableStateOf(false) }
    var showAssignServiceSheet by remember { mutableStateOf(false) }
    var activeTab by remember(store, talent.id) { mutableStateOf(if (isTalent) "服务" else "战绩") }
    val services = if (isTalent && talent.assignable) store.services.filter {
        it.onSale && it.tag == talent.game && it.skuId > 0
    } else emptyList()

    fun openService(item: ServiceItem) {
        showAssignServiceSheet = false
        store.designate(talent, item)
        onNavigate(AppRoutes.P11)
    }

    fun follow() {
        if (store.api.signedIn) store.favorite(talent.id) else onNavigate(AppRoutes.P03)
    }

    val scrollState = rememberScrollState()
    val displayName = if (isTalent) talent.name else u.nick
    val displayAvatar = if (isTalent) talent.avatar else u.avatar
    val displayAvatarUrl = if (isTalent) talent.avatarUrl.ifBlank { null } else u.avatarUrl.ifBlank { null }
    val coverImage = if (isTalent) ImageKey.GAME_PEACE else u.bgImg
    val coverImageUrl = if (isTalent) talent.coverImageUrl.ifBlank { null } else u.backgroundUrl.ifBlank { null }
    val useLightCreamCover = !isTalent && coverImageUrl.isNullOrBlank() && !AppColors.darkMode

    val voiceKey = if (isTalent) "profile-t-${talent.id}" else "profile-self"
    val voiceSeconds = if (isTalent) talent.voiceSec else 0
    val voiceCaption = listOf("语音名片", talent.timbre).filter(String::isNotBlank).joinToString(" · ")

    val showTitleTags = if (isTalent) talent.badgeTier.isNotBlank() || talent.group.isNotBlank() else store.showProfileTitleTags
    val showBio = if (isTalent) talent.bio.isNotBlank() else store.showProfileBio
    val showVoice = isTalent && talent.voiceUrl.isNotBlank() && talent.voiceSec > 0
    val showGameCards = isTalent || store.showProfileGameCards
    val showStats = isTalent || store.showProfileStats
    val showFeed = isTalent || store.showProfileFeed

    val topIconTint = if (useLightCreamCover) AppColors.InkPrimary else Color.White
    val coverHeight = if (isTalent) 206.dp else 188.dp
    val sheetOverlapStart = coverHeight - 28.dp
    val avatarSize = 76.dp
    val avatarHalf = avatarSize / 2

    Box(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // Layer 1: Cover backdrop
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(coverHeight + 24.dp)
                        .parallaxHeader({ scrollState.value.toFloat() }, factor = 0.42f)
                ) {
                    if (useLightCreamCover) {
                        SelfProfileCreamCover(Modifier.fillMaxSize())
                    } else if (isTalent && coverImageUrl.isNullOrBlank()) {
                        TalentDarkHeroCover(
                            clubName = store.clubProfile.name.ifBlank { "俱乐部" },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        AppImage(coverImage, "主页背景", imageUrl = coverImageUrl, modifier = Modifier.fillMaxSize())
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color(0x660A0D14),
                                        0.6f to Color(0x280A0D14),
                                        1f to Color(0x990A0D14)
                                    )
                                )
                        )
                    }
                }

                // Layer 2: Scrollable content overlapping the cover
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                ) {
                    // Header card with avatar straddling top edge
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = sheetOverlapStart)
                                .clip(
                                    RoundedCornerShape(
                                        topStart = 22.dp,
                                        topEnd = 22.dp,
                                        bottomStart = if (isTalent) 0.dp else 16.dp,
                                        bottomEnd = if (isTalent) 0.dp else 16.dp
                                    )
                                )
                                .background(AppColors.BgSurface)
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 16.dp)
                        ) {
                            // Top identity row indented to the right of the floating avatar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = avatarSize + 14.dp, top = 12.dp)
                                    .heightIn(min = 50.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = displayName,
                                            fontSize = 19.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AppColors.InkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isTalent) {
                                            if (talent.verified) TwitterBlueVerifiedBadge(size = 15.dp)
                                        } else {
                                            NobleInlineRibbonBadge(
                                                level = store.level,
                                                text = if (store.level > 0) "Lv.${store.level} ${store.memberTitle}".trim() else "Lv.0 ${store.memberTitle.ifBlank { "普通会员" }}",
                                                iconUrl = store.levelIconUrl,
                                                onClick = { onNavigate(AppRoutes.P25_VIP) }
                                            )
                                            Row(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(if (AppColors.darkMode) Color(0xFF172626) else Color(0xFFEAF7F3))
                                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.VerifiedUser,
                                                    contentDescription = null,
                                                    tint = if (AppColors.darkMode) Color(0xFF5EEAD4) else Color(0xFF0F766E),
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = "认证玩家",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (AppColors.darkMode) Color(0xFF5EEAD4) else Color(0xFF0F766E)
                                                )
                                            }
                                        }
                                    }
                                    if (isTalent) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(if (talent.assignable) AppColors.Emerald else AppColors.InkMuted)
                                            )
                                            Text(
                                                text = if (talent.assignable) "在线可约" else talent.status,
                                                fontSize = 12.5.sp,
                                                color = if (talent.assignable) AppColors.EmeraldText else AppColors.InkMuted
                                            )
                                            Box(Modifier.width(0.6.dp).height(10.dp).background(AppColors.DividerSubtle))
                                            Text(
                                                text = talent.designationLabel,
                                                fontSize = 12.5.sp,
                                                color = AppColors.InkSecondary
                                            )
                                        }
                                    } else {
                                        PrettyIdBadge(store, minimal = true)
                                    }
                                }

                                if (isTalent) {
                                    Box(
                                        modifier = Modifier
                                            .height(32.dp)
                                            .clip(CircleShape)
                                            .background(if (liked) AppColors.BgSoftField else AppColors.Gold)
                                            .clickable(enabled = !store.favoritesLoading, role = Role.Button) { follow() }
                                            .padding(horizontal = 15.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = when {
                                                store.favoritesLoading -> "同步中"
                                                store.favoritesFailed -> "重试"
                                                liked -> "已关注"
                                                else -> "+ 关注"
                                            },
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (liked) AppColors.InkSecondary else AppColors.ObsidianOnDark
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            if (isTalent) {
                                // Talent bio, badge, voice, stats card, and game section
                                if (showBio) {
                                    Text(
                                        text = talent.bio,
                                        fontSize = 14.sp,
                                        lineHeight = 21.sp,
                                        color = AppColors.InkSecondary,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(12.dp))
                                }

                                if (showTitleTags) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        val crestTitle = talent.badgeTier.ifBlank { talent.group }
                                        if (crestTitle.isNotBlank()) {
                                            TalentTitleCrestBadge(group = talent.group, titleText = crestTitle)
                                        }
                                        if (talent.tier.isNotBlank() && talent.tier != crestTitle) {
                                            Text(talent.tier, fontSize = 13.sp, color = AppColors.InkSecondary)
                                        }
                                    }
                                    Spacer(Modifier.height(14.dp))
                                }

                                if (showVoice) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Icon(Icons.Rounded.GraphicEq, null, tint = AppColors.InkSecondary, modifier = Modifier.size(15.dp))
                                            Text(voiceCaption, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkSecondary)
                                        }
                                        NaturalVoiceBar(
                                            seconds = voiceSeconds,
                                            playing = store.playingVoiceId == voiceKey,
                                            onClick = { store.toggleVoice(voiceKey) },
                                            large = true,
                                            label = talent.timbre,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    Spacer(Modifier.height(14.dp))
                                }

                                if (showStats) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(AppColors.BgCanvas)
                                            .padding(vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val rateVal = talent.rate.ifBlank { "5.00" }
                                        val orderVal = talent.orders.filter(Char::isDigit).ifBlank { "0" }
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.Star, null, tint = AppColors.Gold, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(rateVal, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                            Spacer(Modifier.width(6.dp))
                                            Text("评分", fontSize = 12.5.sp, color = AppColors.InkMuted)
                                        }
                                        Box(Modifier.width(0.6.dp).height(20.dp).background(AppColors.DividerSubtle))
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(orderVal, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                            Spacer(Modifier.width(6.dp))
                                            Text("累计接单", fontSize = 12.5.sp, color = AppColors.InkMuted)
                                        }
                                    }
                                    Spacer(Modifier.height(16.dp))
                                }

                                if (showGameCards && (talent.game.isNotBlank() || talent.specialty.isNotBlank())) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Client3DIcon(Client3DIconType.GAME_CARD, size = 20.dp)
                                        Text("擅长游戏", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (talent.game.isNotBlank()) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text("服务游戏", fontSize = 13.sp, color = AppColors.InkMuted)
                                                Text(talent.game, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                            }
                                        }
                                        if (talent.game.isNotBlank() && talent.specialty.isNotBlank()) {
                                            Box(Modifier.width(0.6.dp).height(14.dp).background(AppColors.DividerSubtle))
                                            Spacer(Modifier.width(16.dp))
                                        }
                                        if (talent.specialty.isNotBlank()) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text("专精方向", fontSize = 13.sp, color = AppColors.InkMuted)
                                                Text(talent.specialty, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            } else {
                                // Self Profile clean editorial rows (Screenshot 4)
                                if (showBio) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onNavigate(AppRoutes.P28_BIO) }
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = u.bio.ifBlank { "填写个性签名，让俱乐部好友更了解你" },
                                            fontSize = 14.sp,
                                            color = if (u.bio.isBlank()) AppColors.InkMuted else AppColors.InkPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = AppColors.InkMuted, modifier = Modifier.size(18.dp))
                                    }
                                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                }

                                val profileInfo = listOfNotNull(
                                    u.gender.takeIf { it.isNotBlank() },
                                    u.age.takeIf { it > 0 }?.let { "${it}岁" },
                                    u.zodiac.takeIf { it.isNotBlank() },
                                    u.city.takeIf { it.isNotBlank() }
                                ).joinToString(" · ").ifBlank { "保密" }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onNavigate(AppRoutes.P28_E) }
                                        .padding(vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("个人信息", fontSize = 14.sp, color = AppColors.InkPrimary, modifier = Modifier.weight(1f))
                                    Text(profileInfo, fontSize = 13.sp, color = AppColors.InkMuted)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = AppColors.InkMuted, modifier = Modifier.size(18.dp))
                                }

                                if (showTitleTags) {
                                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onNavigate(AppRoutes.P25_VIP) }
                                            .padding(vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("我的勋章", fontSize = 14.sp, color = AppColors.InkPrimary, modifier = Modifier.weight(1f))
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Client3DIcon(Client3DIconType.RANK, size = 19.dp)
                                            Client3DIcon(Client3DIconType.SHIELD, size = 19.dp)
                                            Client3DIcon(Client3DIconType.CROWN, size = 19.dp)
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = AppColors.InkMuted, modifier = Modifier.size(18.dp))
                                    }
                                }

                                if (showStats) {
                                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val favCount = if (store.savedProductsFailed || store.favoritesFailed) "—"
                                        else (store.likedTalents.size + store.likedServices.size).toString()
                                        val doneCount = if (store.ordersFailed) "—"
                                        else store.orders.count { it.status == "已完成" }.toString()
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { onNavigate(AppRoutes.P26_FAV) },
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(favCount, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                            Spacer(Modifier.width(6.dp))
                                            Text("收藏与关注", fontSize = 13.sp, color = AppColors.InkSecondary)
                                        }
                                        Box(Modifier.width(0.6.dp).height(18.dp).background(AppColors.DividerSubtle))
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable {
                                                    store.p17Tab = "已完成"
                                                    onNavigate(AppRoutes.P17)
                                                },
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(doneCount, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                            Spacer(Modifier.width(6.dp))
                                            Text("近期完成", fontSize = 13.sp, color = AppColors.InkSecondary)
                                        }
                                    }
                                }
                            }
                        }

                        // Floating circular avatar overlapping the cover & white sheet
                        Box(
                            modifier = Modifier
                                .padding(start = 18.dp, top = sheetOverlapStart - avatarHalf + 12.dp)
                                .size(avatarSize)
                                .clip(CircleShape)
                                .background(AppColors.BgSurface)
                                .border(3.dp, AppColors.BgSurface, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            UserAvatar(
                                avatar = displayAvatar,
                                imageUrl = displayAvatarUrl,
                                size = avatarSize - 6.dp,
                                nickname = displayName
                            )
                        }
                    }

                    // Self profile game cards card on #F6F7F9 canvas
                    if (!isTalent && showGameCards) {
                        Spacer(Modifier.height(12.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppColors.BgSurface)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Client3DIcon(Client3DIconType.GAME_CARD, size = 20.dp)
                                    Text("我的游戏名片", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                }
                                Row(
                                    modifier = Modifier.clickable { onNavigate(AppRoutes.P26_GAME) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("管理", fontSize = 13.sp, color = AppColors.InkMuted)
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = AppColors.InkMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                            val visibleGames = store.userGames.filter { it.showOnProfile }
                            if (visibleGames.isEmpty()) {
                                Text("暂未展示游戏名片，可在「管理」中开启", fontSize = 13.sp, color = AppColors.InkMuted)
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    visibleGames.forEach { g -> GameRankPill("${g.game} · ${g.area}", g.rank) }
                                }
                            }
                        }
                    }

                    // Tabs & Content section
                    if (showFeed) {
                        Spacer(Modifier.height(12.dp))
                        val tabs = if (isTalent) listOf("服务", "评价", "相册", "动态") else listOf("战绩", "收藏", "动态", "评价")
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.BgSurface)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectableGroup()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(28.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                tabs.forEach { label ->
                                    val checked = label == activeTab
                                    Column(
                                        modifier = Modifier
                                            .selectable(checked, role = Role.Tab) { activeTab = label }
                                            .heightIn(min = 42.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 15.sp,
                                            fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal,
                                            color = if (checked) AppColors.InkPrimary else AppColors.InkSecondary
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Box(
                                            Modifier
                                                .size(width = 20.dp, height = 3.dp)
                                                .background(if (checked) AppColors.Gold else Color.Transparent, CircleShape)
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                when {
                                    isTalent && activeTab == "服务" && !talent.assignable -> {
                                        ProfileEmptySlot("${talent.status}，暂不可指定")
                                    }
                                    isTalent && activeTab == "服务" -> {
                                        val assignable = services.take(6)
                                        if (assignable.isEmpty()) {
                                            if (store.catalogLoading) InlineRegionSkeleton(count = 2)
                                            else EmptyResult(
                                                if (store.catalogFailed) "商品加载失败" else "暂无可指定商品",
                                                action = "刷新"
                                            ) { store.refreshCatalog() }
                                        }
                                        assignable.forEachIndexed { idx, s ->
                                            if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { openService(s) }
                                                    .padding(vertical = 8.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                AppImage(
                                                    s.image,
                                                    s.title,
                                                    imageUrl = s.imageUrl,
                                                    modifier = Modifier.size(60.dp).clip(RoundedCornerShape(10.dp))
                                                )
                                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(
                                                        s.title,
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = AppColors.InkPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    val sub = listOf(s.platform.ifBlank { s.game }, "已售 ${s.salesCount}")
                                                        .filter(String::isNotBlank)
                                                        .joinToString(" · ")
                                                    Text(sub, fontSize = 12.5.sp, color = AppColors.InkMuted)
                                                }
                                                Text(
                                                    text = "¥${s.price.toYuan()}",
                                                    fontSize = 16.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = AppColors.Crimson
                                                )
                                            }
                                        }
                                        if (services.size > assignable.size) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 4.dp)
                                                    .height(42.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(AppColors.BgCanvas)
                                                    .clickable(role = Role.Button) { showAssignServiceSheet = true },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "查看全部 ${services.size} 款可指定商品 ›",
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = AppColors.InkSecondary
                                                )
                                            }
                                        }
                                    }
                                    isTalent && activeTab == "相册" -> {
                                        if (talent.album.isEmpty()) ProfileEmptySlot("暂无公开照片")
                                        talent.album.chunked(3).forEach { group ->
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                group.forEach { url -> ServicePhoto(store, url, Modifier.weight(1f).height(108.dp)) }
                                                repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                                            }
                                        }
                                    }
                                    activeTab == "评价" -> {
                                        if (isTalent) PublishedReviews(store, "players", talent.id)
                                        else ProfileEmptySlot("暂无评价")
                                    }
                                    activeTab == "战绩" -> {
                                        val visibleGames = store.userGames.filter { it.showOnProfile }
                                        if (visibleGames.isEmpty()) {
                                            ProfileEmptySlot("暂无战绩", showTrophy = true)
                                        } else {
                                            visibleGames.forEachIndexed { idx, g ->
                                                if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column {
                                                        Text(g.game, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                                        Text(g.rank, fontSize = 12.sp, color = AppColors.InkSecondary, modifier = Modifier.padding(top = 2.dp))
                                                    }
                                                    SoftTag(g.area)
                                                }
                                            }
                                        }
                                    }
                                    activeTab == "收藏" -> {
                                        LaunchedEffect(store) { store.refreshSavedProducts() }
                                        Text(
                                            if (store.savedProductsFailed) "查看本店收藏与关注 ›"
                                            else "收藏商品 ${store.likedServices.size} · 关注达人 ${store.likedTalents.size} ›",
                                            fontSize = 14.sp,
                                            color = AppColors.GoldText,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onNavigate(AppRoutes.P26_FAV) }
                                                .padding(vertical = 6.dp)
                                        )
                                        store.savedProducts.values.take(3).forEach { saved ->
                                            SavedProductRow(store, saved, onNavigate)
                                        }
                                    }
                                    else -> ProfileEmptySlot("暂无动态")
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }

                // Floating top bar over cover
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = topIconTint, modifier = Modifier.size(26.dp))
                    }

                    if (!isTalent) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { showVisibilitySheet = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Tune, "展示设置", tint = topIconTint, modifier = Modifier.size(AppIconSizes.TopBar))
                            }
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { onNavigate(AppRoutes.P28_BG) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Image, "更换背景", tint = topIconTint, modifier = Modifier.size(AppIconSizes.TopBar))
                            }
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { onNavigate(AppRoutes.P28_E) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Edit, "编辑资料", tint = topIconTint, modifier = Modifier.size(AppIconSizes.TopBar))
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier.size(40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            HeartParticleBurstButton(
                                liked = liked,
                                iconSize = AppIconSizes.TopBar,
                                onToggle = { follow() }
                            )
                        }
                    }
                }
            }

            // Bottom Action Bar
            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
            if (isTalent) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.BgSurface)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (talent.verified) {
                        Row(
                            modifier = Modifier
                                .weight(0.55f)
                                .height(46.dp)
                                .clip(CircleShape)
                                .background(AppColors.BgCanvas)
                                .clickable(role = Role.Button) {
                                    store.chatTarget = ChatTarget.Player(talent.id.toLong(), talent.name)
                                    onNavigate(AppRoutes.P22)
                                },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.ChatBubbleOutline, "私聊", tint = AppColors.InkPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("私聊", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary)
                        }
                    }
                    if (!talent.assignable || services.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(CircleShape)
                                .background(AppColors.Gold)
                                .clickable(role = Role.Button) {
                                    store.chatTarget = ChatTarget.Presale
                                    onNavigate(AppRoutes.P22)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("咨询售前", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.ObsidianOnDark)
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1.45f)
                                .height(46.dp)
                                .clip(CircleShape)
                                .background(if (AppColors.darkMode) AppColors.Gold else Color(0xFF1A1C24))
                                .clickable(role = Role.Button) { showAssignServiceSheet = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "指定 TA · 选择商品下单",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (AppColors.darkMode) AppColors.ObsidianOnDark else AppColors.Gold
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.BgSurface)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(AppColors.BgSoftField)
                            .clickable(role = Role.Button) { onNavigate(AppRoutes.P25_VIP) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("贵族勋章", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.InkPrimary)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(AppColors.BgSoftField)
                            .clickable(role = Role.Button) { onNavigate(AppRoutes.P28_E) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("编辑资料", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.InkPrimary)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(if (AppColors.darkMode) AppColors.Gold else Color(0xFF1A1C24))
                            .clickable(role = Role.Button) { showVisibilitySheet = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "展示管理",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (AppColors.darkMode) AppColors.ObsidianOnDark else AppColors.Gold
                        )
                    }
                }
            }
        }

        if (showAssignServiceSheet && isTalent && talent.assignable) {
            AssignTalentServicePickerSheet(
                talent = talent,
                services = services,
                onDismiss = { showAssignServiceSheet = false },
                onSelectService = ::openService
            )
        }

        if (showVisibilitySheet && !isTalent) {
            AppBottomSheet(title = "主页展示设置", onDismiss = { showVisibilitySheet = false }) {
                Text(
                    "自由控制访客在你的个人主页可见的模块，关闭后立即隐藏",
                    fontSize = 12.sp,
                    color = AppColors.InkMuted,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                ProfileVisToggleRow("勋章与身份铭牌", "展示贵族晶钻与俱乐部勋章墙", store.showProfileTitleTags) {
                    store.showProfileTitleTags = it
                }
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                ProfileVisToggleRow("个人介绍", "展示你的个性简介与擅长说明", store.showProfileBio) {
                    store.showProfileBio = it
                }
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                ProfileVisToggleRow("主页语音条", "展示你的语音签名试听条", store.showProfileVoice) {
                    store.showProfileVoice = it
                }
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                ProfileVisToggleRow("互动统计数据", "展示关注、粉丝与对局统计", store.showProfileStats) {
                    store.showProfileStats = it
                }
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                ProfileVisToggleRow("我的游戏名片", "展示已绑定的游戏大区与段位", store.showProfileGameCards) {
                    store.edit(show = it)
                }
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                ProfileVisToggleRow("动态与评价栏目", "展示主页下方动态、评价与收藏页签", store.showProfileFeed) {
                    store.showProfileFeed = it
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun SelfProfileCreamCover(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(Color(0xFFFFE58F), Color(0xFFFFF1BA), Color(0xFFFFF9E2)))
        )
    ) {
        val cx = size.width * 0.72f
        val cy = size.height * 0.64f
        val r = size.width * 0.14f
        val star = Path().apply {
            moveTo(cx, cy - r)
            quadraticTo(cx + r * 0.22f, cy - r * 0.22f, cx + r, cy)
            quadraticTo(cx + r * 0.22f, cy + r * 0.22f, cx, cy + r)
            quadraticTo(cx - r * 0.22f, cy + r * 0.22f, cx - r, cy)
            quadraticTo(cx - r * 0.22f, cy - r * 0.22f, cx, cy - r)
            close()
        }
        drawPath(star, Color(0x99F5C33B))
        rotate(-20f, pivot = Offset(cx, cy)) {
            drawOval(
                color = Color.White.copy(alpha = 0.6f),
                topLeft = Offset(cx - r * 3.4f, cy - r * 0.9f),
                size = Size(r * 6.8f, r * 1.8f),
                style = Stroke(width = 1.2.dp.toPx())
            )
            drawOval(
                color = Color.White.copy(alpha = 0.35f),
                topLeft = Offset(cx - r * 2.2f, cy - r * 0.6f),
                size = Size(r * 4.4f, r * 1.2f),
                style = Stroke(width = 1.dp.toPx())
            )
        }
        drawCircle(Color.White.copy(alpha = 0.7f), 2.5.dp.toPx(), Offset(size.width * 0.24f, size.height * 0.42f))
        drawCircle(Color.White.copy(alpha = 0.7f), 2.dp.toPx(), Offset(size.width * 0.42f, size.height * 0.28f))
    }
}

@Composable
private fun TalentDarkHeroCover(clubName: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(
            Brush.linearGradient(listOf(Color(0xFF0A1116), Color(0xFF101924), Color(0xFF0B0E14)))
        ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0x28FFDA38), Color.Transparent),
                    center = Offset(size.width * 0.75f, size.height * 0.45f),
                    radius = size.width * 0.4f
                ),
                radius = size.width * 0.4f,
                center = Offset(size.width * 0.75f, size.height * 0.45f)
            )
            drawCircle(Color(0xBBFFDA38), 2.dp.toPx(), Offset(size.width * 0.82f, size.height * 0.34f))
            drawCircle(Color.White.copy(alpha = 0.45f), 1.5.dp.toPx(), Offset(size.width * 0.26f, size.height * 0.38f))
        }
        Text(
            text = clubName,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
            color = Color(0xFFF3D79B).copy(alpha = 0.85f)
        )
    }
}

@Composable
private fun ProfileEmptySlot(text: String, showTrophy: Boolean = false) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showTrophy) {
            Client3DIcon(Client3DIconType.RANK, size = 34.dp)
        }
        Text(text, fontSize = 13.5.sp, color = AppColors.InkMuted)
    }
}

@Composable
private fun GameRankPill(title: String, rank: String) {
    Column(
        modifier = Modifier
            .clip(IosRoundedShape(10.dp))
            .background(AppColors.BgCanvas)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(title, fontSize = 11.sp, color = AppColors.InkMuted, maxLines = 1)
        Text(rank, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun ProfileVisToggleRow(title: String, desc: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    SettingRowItem(
        title = title,
        subtitle = desc,
        showChevron = false,
        trailingContent = { PrecisionSwitch(checked = checked, onCheckedChange = onToggle) }
    )
}

/**
 * 指定打手选商品底部抽屉（支持按分类与端游/手游快速筛选）
 */
@Composable
fun AssignTalentServicePickerSheet(
    talent: TalentItem,
    services: List<ServiceItem>,
    onDismiss: () -> Unit,
    onSelectService: (ServiceItem) -> Unit
) {
    var cat by remember { mutableStateOf("全部") }
    var plat by remember { mutableStateOf("全部端") }
    var query by remember(talent.id) { mutableStateOf("") }
    val filtered = remember(services, cat, plat, query) {
        services.filter { s ->
            s.onSale && s.title.contains(query.trim(), ignoreCase = true) &&
                (cat == "全部" || s.game == cat) &&
                (plat == "全部端" || s.platform == plat || s.platform == "全平台")
        }
    }

    AppBottomSheet(title = "指定「${talent.name}」选商品", onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            UserAvatar(avatar = talent.avatar, imageUrl = talent.avatarUrl, size = 34.dp, nickname = talent.name)
            Column(modifier = Modifier.weight(1f)) {
                Text(talent.name, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${talent.badgeTier} · ${talent.specialty}", fontSize = 11.5.sp, color = AppColors.InkMuted, maxLines = 1)
            }
            SoftTag(
                text = talent.designationLabel,
                bg = if (talent.designationBps > 0) AppColors.TintGold else AppColors.TintGreen,
                fg = if (talent.designationBps > 0) AppColors.GoldText else AppColors.EmeraldText
            )
        }

        SearchPillField(query, { query = it.take(64) }, "搜索可指定的商品", {})
        val categories = services.map { it.game }.filter(String::isNotBlank).distinct()
        if (categories.size > 1) ChoiceStrip(listOf("全部") + categories, cat) { cat = it }
        val platforms = services.map { it.platform }.filter(String::isNotBlank).distinct()
        if (platforms.size > 1) ChoiceStrip(listOf("全部端") + platforms, plat) { plat = it }
        if (filtered.isEmpty()) EmptyResult("没有匹配的商品", action = "重置") {
            query = ""
            cat = "全部"
            plat = "全部端"
        }

        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(filtered, key = { it.id }) { s ->
                val finalP = s.price
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactileClickable(shape = IosRoundedShape(8.dp)) { onSelectService(s) }
                            .padding(vertical = 10.dp, horizontal = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppImage(
                            key = s.image,
                            contentDescription = s.title,
                            imageUrl = s.imageUrl,
                            modifier = Modifier.size(48.dp).clip(IosRoundedShape(8.dp))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${s.game} · ${s.platform} · ${s.salesLabel}", fontSize = 11.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 2.dp))
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("¥${finalP.toYuan()}", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                            Text(
                                text = "选规格",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.InkSecondary
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                }
            }
        }
    }
}
