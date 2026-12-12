package cn.zhanxingge.club.feature.playerstore

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AccountIdBadge
import cn.zhanxingge.club.core.designsystem.components.AppBottomSheet
import cn.zhanxingge.club.core.designsystem.components.AppIconSizes
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.HeartParticleBurstButton
import cn.zhanxingge.club.core.designsystem.components.MotionSpecs
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.NobleCrestEmblem
import cn.zhanxingge.club.core.designsystem.components.NobleInlineRibbonBadge
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrettyIdBadge
import cn.zhanxingge.club.core.designsystem.components.TwitterBlueVerifiedBadge
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.TalentTitleCrestBadge
import cn.zhanxingge.club.core.designsystem.components.UserAvatar
import cn.zhanxingge.club.core.designsystem.components.parallaxHeader
import cn.zhanxingge.club.core.designsystem.components.scrollReveal
import cn.zhanxingge.club.core.designsystem.components.tactileClickable
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.designsystem.theme.IosShapes
import cn.zhanxingge.club.core.model.AppMockStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.Chuan742CatalogData
import cn.zhanxingge.club.core.model.CheckoutDraft
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.ServiceItem
import cn.zhanxingge.club.core.model.TalentItem
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.model.toYuan

/**
 * 统一「用户 & 达人/打手」双端共用个人主页：
 * - 学习第 5 张图视觉层级：沉浸式视差头图在底层，纯白大圆角内容层向上压覆在头图上层
 * - 零头像线框、无边框靓号/ID/晶钻铭牌、纯白无盒勋章荣誉墙与清晰发丝分隔模块
 */
@Composable
fun UnifiedProfileScreen(
    store: AppMockStore,
    isTalent: Boolean,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val u = store.userProfile
    val talent = remember(store.currentTalentId, store.talents.toList()) {
        store.talents.find { it.id == store.currentTalentId } ?: store.talents.first()
    }
    val liked = isTalent && store.likedTalents.contains(talent.id)
    var showVisibilitySheet by remember { mutableStateOf(false) }
    var showAssignServiceSheet by remember { mutableStateOf(false) }
    var activeTab by remember(isTalent) { mutableStateOf(if (isTalent) "服务" else "动态") }
    var profileLiked by remember { mutableStateOf(false) }
    var likeCount by remember(u.likeCount) { mutableIntStateOf(if (isTalent) 3642 else u.likeCount) }
    val scrollState = rememberScrollState()

    val displayName = if (isTalent) talent.name else u.nick
    val displayAvatar = if (isTalent) talent.avatar else u.avatar
    val displayAvatarUrl = if (isTalent) talent.avatarUrl.ifBlank { null } else null
    val coverImage = if (isTalent) ImageKey.GAME_PEACE else u.bgImg
    val coverImageUrl = if (isTalent) talent.coverImageUrl.ifBlank { null } else null

    val voiceKey = if (isTalent) "profile-t-${talent.id}" else "profile-self"
    val voiceSeconds = if (isTalent) talent.voiceSec else store.userVoiceSec
    val voiceCaption = if (isTalent) "声线名片 · ${talent.timbre}" else "我的语音签名 · 点击试听"

    val showTitleTags = isTalent || store.showProfileTitleTags
    val showBio = isTalent || store.showProfileBio
    val showVoice = isTalent || store.showProfileVoice
    val showGameCards = isTalent || store.showProfileGameCards
    val showStats = isTalent || store.showProfileStats
    val showFeed = isTalent || store.showProfileFeed

    val sheetShape = IosRoundedShape(topStart = 24.dp, topEnd = 24.dp)

    Box(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // Layer 1: Parallax Full-Bleed Cover Image underneath the overlapping white sheet
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(256.dp)
                        .parallaxHeader({ scrollState.value.toFloat() }, factor = 0.45f)
                ) {
                    AppImage(coverImage, "主页背景", imageUrl = coverImageUrl, modifier = Modifier.fillMaxSize())
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color(0x660A0D14),
                                    0.6f to Color(0x240A0D14),
                                    1f to Color(0x880A0D14)
                                )
                            )
                    )
                }

                // Layer 2: Scrollable White Content Sheet Rising Over the Cover Image!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                ) {
                    // Transparent spacer revealing the top cover art (sheet overlaps upward onto cover!)
                    Spacer(Modifier.height(206.dp))

                    // Pure White Overlapping Sheet
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(sheetShape)
                            .background(AppColors.BgCanvas)
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Identity Row: Clean Borderless Avatar + Name + Pretty ID + Right-Side Like Counter
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            UserAvatar(avatar = displayAvatar, imageUrl = displayAvatarUrl, size = 68.dp)

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = displayName,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AppColors.InkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isTalent) {
                                        if (talent.verified) {
                                            TwitterBlueVerifiedBadge(size = 16.dp)
                                        }
                                    } else {
                                        NobleInlineRibbonBadge(
                                            level = 3,
                                            text = "Lv.3 子爵",
                                            onClick = { onNavigate(AppRoutes.P25_VIP) }
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isTalent) {
                                        SoftTag(
                                            text = if (talent.status == "空闲") "⚡ 在线可约" else "接单忙碌",
                                            bg = if (talent.status == "空闲") AppColors.TintGreen else AppColors.TintAmber,
                                            fg = if (talent.status == "空闲") AppColors.EmeraldText else AppColors.AmberText
                                        )
                                        SoftTag(
                                            text = if (talent.priceIncreaseRate > 0) "指定 +${talent.priceIncreaseRate}%" else "免指定费",
                                            bg = if (talent.priceIncreaseRate > 0) AppColors.TintGold else AppColors.BgSoftField,
                                            fg = if (talent.priceIncreaseRate > 0) AppColors.GoldText else AppColors.InkSecondary
                                        )
                                    } else {
                                        PrettyIdBadge(
                                            shortId = u.shortId,
                                            onClick = { store.showToast("已复制星号：${u.shortId}", ToastTone.SUCCESS) }
                                        )
                                        AccountIdBadge("认证玩家")
                                    }
                                }
                            }

                            // Clean right-side Like counter (no zoom bounce!)
                            Column(
                                modifier = Modifier
                                    .tactileClickable(shape = IosRoundedShape(12.dp)) {
                                        profileLiked = !profileLiked
                                        likeCount += if (profileLiked) 1 else -1
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = if (profileLiked) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
                                    contentDescription = "点赞",
                                    tint = if (profileLiked) AppColors.Crimson else AppColors.InkPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "$likeCount",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (profileLiked) AppColors.Crimson else AppColors.InkSecondary,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }

                        // Bio Row (clean single-line editorial style matching Screenshot 5)
                        if (showBio) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (!isTalent) Modifier.tactileClickable(shape = IosRoundedShape(8.dp)) {
                                            onNavigate(AppRoutes.P28_BIO)
                                        } else Modifier
                                    )
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isTalent) talent.bio else u.bio.ifBlank { "点击填写你的个性签名，让俱乐部好友更了解你" },
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.sp,
                                    color = AppColors.InkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!isTalent) {
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = AppColors.InkMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        // Metadata Line: Gender | Age | Zodiac | City
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (!isTalent) Modifier.tactileClickable(shape = IosRoundedShape(8.dp)) { onNavigate(AppRoutes.P28_E) } else Modifier)
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isTalent) "${talent.badgeTier}  |  ${talent.serviceTypes}  |  ${talent.tier}"
                                else "${u.gender}  |  ${u.age}岁  |  ${u.zodiac}  |  ${u.city}",
                                fontSize = 12.5.sp,
                                color = AppColors.InkSecondary
                            )
                            if (!isTalent) {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = AppColors.InkMuted, modifier = Modifier.size(18.dp))
                            }
                        }

                        // Honor & Crystalline Level Badge Wall (Screenshot 5 clean background-free icon row!)
                        if (showTitleTags) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tactileClickable(shape = IosRoundedShape(10.dp)) { onNavigate(AppRoutes.P25_VIP) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isTalent) {
                                        TalentTitleCrestBadge(group = talent.group, titleText = talent.badgeTier)
                                        NobleCrestEmblem(level = if (talent.priceIncreaseRate >= 12) 7 else if (talent.priceIncreaseRate >= 7) 5 else 3, size = 26.dp, animated = true)
                                        Client3DIcon(Client3DIconType.RANK, size = 22.dp)
                                        Client3DIcon(Client3DIconType.SHIELD, size = 22.dp)
                                        SoftTag("保底撤离", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                                    } else {
                                        NobleCrestEmblem(level = 3, size = 28.dp, animated = true)
                                        NobleCrestEmblem(level = 5, size = 26.dp, animated = true)
                                        NobleCrestEmblem(level = 7, size = 26.dp, animated = true)
                                        Client3DIcon(Client3DIconType.RANK, size = 22.dp)
                                        Client3DIcon(Client3DIconType.SHIELD, size = 22.dp)
                                        Client3DIcon(Client3DIconType.CROWN, size = 22.dp)
                                    }
                                }
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = AppColors.InkMuted, modifier = Modifier.size(18.dp))
                            }
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

                        // Voice Bar
                        if (showVoice) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier.scrollReveal("prof_voice", 0)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Icon(Icons.Rounded.GraphicEq, null, tint = AppColors.InkSecondary, modifier = Modifier.size(15.dp))
                                        Text(voiceCaption, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkSecondary)
                                    }
                                    if (!isTalent) {
                                        Text(
                                            "重录语音",
                                            fontSize = 12.sp,
                                            color = AppColors.FocusBlue,
                                            modifier = Modifier.tactileClickable(shape = IosShapes.Pill) {
                                                store.userVoiceSec = if (store.userVoiceSec == 8) 12 else 8
                                                store.showToast("已更新主页语音名片（${store.userVoiceSec}\"）", ToastTone.SUCCESS)
                                            }.padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                NaturalVoiceBar(
                                    seconds = voiceSeconds,
                                    playing = store.playingVoiceId == voiceKey,
                                    onClick = { store.toggleVoice(voiceKey) },
                                    large = true,
                                    label = if (isTalent) talent.timbre else "语音名片",
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        // Stats Row
                        if (showStats) {
                            Row(
                                modifier = Modifier.fillMaxWidth().scrollReveal("prof_stats", 1),
                                horizontalArrangement = Arrangement.spacedBy(26.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isTalent) {
                                    ProfileMetricItem(talent.rate, "好评率")
                                    ProfileMetricItem(talent.winRate, "本季胜率")
                                    ProfileMetricItem(talent.orders, "累计接单")
                                } else {
                                    ProfileMetricItem("12", "关注")
                                    ProfileMetricItem("48", "粉丝")
                                    ProfileMetricItem("${store.orders.size}", "完成对局")
                                }
                            }
                        }

                        // Game Cards Strip
                        if (showGameCards) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.scrollReveal("prof_games", 2)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Icon(Icons.Rounded.SportsEsports, null, tint = AppColors.InkSecondary, modifier = Modifier.size(16.dp))
                                        Text(if (isTalent) "擅长游戏与段位" else "我的游戏名片", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary)
                                    }
                                    if (!isTalent) {
                                        Text(
                                            "管理 ›",
                                            fontSize = 12.sp,
                                            color = AppColors.InkMuted,
                                            modifier = Modifier.tactileClickable(shape = IosShapes.Pill) {
                                                onNavigate(AppRoutes.P26_GAME)
                                            }.padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (isTalent) {
                                        GameRankPill(talent.game, talent.tier)
                                        GameRankPill("专精方向", talent.specialty)
                                        GameRankPill("服务保障", "纯绿手打 · 掉星包赔")
                                    } else {
                                        val visibleGames = store.userGames.filter { it.showOnProfile }
                                        if (visibleGames.isEmpty()) {
                                            Text("暂未展示游戏名片，点击「管理」开启", fontSize = 12.sp, color = AppColors.InkMuted)
                                        } else {
                                            visibleGames.forEach { g -> GameRankPill("${g.game} · ${g.area}", g.rank) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Feed / Services / Reviews Tabs directly on pure white
                    if (showFeed) {
                        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                        val tabs = if (isTalent) listOf("服务", "评价", "动态") else listOf("动态", "评价", "战绩", "收藏")
                        if (activeTab !in tabs) activeTab = tabs.first()
                        SlidingUnderlineTabs(
                            tabs = tabs,
                            selectedTab = activeTab,
                            onSelect = { activeTab = it },
                            goldGradient = true,
                            showBottomDivider = true
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.BgCanvas)
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            when {
                                isTalent && activeTab == "服务" -> {
                                    val assignable = remember(store.services.toList()) { store.services.take(8) }
                                    assignable.forEachIndexed { idx, s ->
                                        if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                        val finalP = s.price * (1.0 + talent.priceIncreaseRate / 100.0)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .tactileClickable(shape = IosRoundedShape(10.dp)) {
                                                    store.checkout = CheckoutDraft(
                                                        title = s.title,
                                                        sku = "${s.game} · ${s.platform}",
                                                        image = s.image,
                                                        basePrice = finalP,
                                                        rush = false,
                                                        coupon = 10.0,
                                                        talentName = talent.name,
                                                        note = "指定打手：${talent.name}",
                                                        imageUrl = s.imageUrl,
                                                        talentSurchargeRate = talent.priceIncreaseRate
                                                    )
                                                    onNavigate(AppRoutes.P13)
                                                }
                                                .padding(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AppImage(s.image, s.title, imageUrl = s.imageUrl, modifier = Modifier.size(52.dp).clip(IosRoundedShape(8.dp)))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(s.title, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${s.game} · ${s.platform} · ${s.salesLabel}", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 2.dp))
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text("¥${finalP.toYuan(false)}", fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                                                if (talent.priceIncreaseRate > 0) {
                                                    Text("含指定+${talent.priceIncreaseRate}%", fontSize = 10.sp, color = AppColors.GoldText)
                                                }
                                            }
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp)
                                            .clip(IosRoundedShape(10.dp))
                                            .background(AppColors.BgSoftField)
                                            .tactileClickable(shape = IosRoundedShape(10.dp)) { showAssignServiceSheet = true }
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("查看全部 ${store.services.size} 款可指定商品 ›", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary)
                                    }
                                }
                                activeTab == "评价" -> {
                                    ProfileFeedItem("顾言深", "刚刚 · 5.0 星好评", "「${if (isTalent) talent.name else "晚白夜"}带飞非常稳，沟通顺畅报点准，五连胜直接毕业！」")
                                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                    ProfileFeedItem("陆沉舟", "昨天 · 5.0 星好评", "「声音好听态度超好，完全不压力，下次还继续指定！」")
                                }
                                activeTab == "战绩" -> {
                                    store.userGames.filter { it.showOnProfile }.forEachIndexed { idx, g ->
                                        if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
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
                                activeTab == "收藏" -> {
                                    Text(
                                        "已收藏 ${store.likedTalents.size} 位认证达人 · ${store.likedServices.size} 项精选服务",
                                        fontSize = 13.5.sp,
                                        color = AppColors.InkSecondary
                                    )
                                }
                                else -> {
                                    ProfileFeedItem(
                                        author = displayName,
                                        meta = "2 小时前 · ${if (isTalent) talent.game else store.clubProfile.name}",
                                        content = if (isTalent) "今日已顺利带飞 6 位老板达成目标段位，晚间档期充足，欢迎随时私聊或指定发车~"
                                        else "刚在 ${store.clubProfile.name} 完成 2 局高胜率排位，体验超丝滑！"
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }

                // Floating Top Action Bar over Cover (zero clunky bordered boxes!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .tactileClickable(shape = CircleShape, pressedScale = 0.90f, showHighlight = false, onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = Color.White, modifier = Modifier.size(26.dp))
                    }

                    if (!isTalent) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .tactileClickable(shape = CircleShape, pressedScale = 0.90f, showHighlight = false) {
                                        showVisibilitySheet = true
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Tune, "展示设置", tint = Color.White, modifier = Modifier.size(AppIconSizes.TopBar))
                            }
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .tactileClickable(shape = CircleShape, pressedScale = 0.90f, showHighlight = false) {
                                        onNavigate(AppRoutes.P28_BG)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.PhotoLibrary, "更换背景", tint = Color.White, modifier = Modifier.size(AppIconSizes.TopBar))
                            }
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .tactileClickable(shape = CircleShape, pressedScale = 0.90f, showHighlight = false) {
                                        onNavigate(AppRoutes.P28_E)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Edit, "编辑资料", tint = Color.White, modifier = Modifier.size(AppIconSizes.TopBar))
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
                                onToggle = {
                                    if (liked) store.likedTalents.remove(talent.id) else store.likedTalents.add(talent.id)
                                    store.showToast(if (liked) "已取消收藏" else "已收藏 ${talent.name}", ToastTone.SUCCESS)
                                }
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
                        .background(AppColors.BgCanvas)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(0.85f)
                            .height(44.dp)
                            .background(AppColors.BgInput, IosShapes.Pill)
                            .tactileClickable(shape = IosShapes.Pill, pressedScale = 0.96f) {
                                store.chatTarget = talent.name
                                onNavigate(AppRoutes.P22)
                            },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.ChatBubbleOutline, "私聊", tint = AppColors.InkPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("私聊", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.45f)
                            .height(44.dp)
                            .background(
                                if (AppColors.darkMode) Brush.horizontalGradient(listOf(Color(0xFFE5C07B), Color(0xFFD4A44D)))
                                else Brush.horizontalGradient(listOf(Color(0xFF232734), Color(0xFF11141C))),
                                IosShapes.Pill
                            )
                            .tactileClickable(shape = IosShapes.Pill, showHighlight = false) {
                                showAssignServiceSheet = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (talent.priceIncreaseRate > 0) "指定 TA · 选商品 (+${talent.priceIncreaseRate}%)" else "指定 TA · 选择商品下单",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (AppColors.darkMode) AppColors.ObsidianOnDark else Color(0xFFF7E4B8)
                        )
                    }
                }
            } else {
                // Screenshot 5 clean bottom dock for self profile
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.BgCanvas)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .background(AppColors.BgInput, IosShapes.Pill)
                            .tactileClickable(shape = IosShapes.Pill) { onNavigate(AppRoutes.P25_VIP) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("贵族勋章", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .background(AppColors.BgInput, IosShapes.Pill)
                            .tactileClickable(shape = IosShapes.Pill) { onNavigate(AppRoutes.P28_E) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("编辑资料", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .background(AppColors.Obsidian, IosShapes.Pill)
                            .tactileClickable(shape = IosShapes.Pill, showHighlight = false) { showVisibilitySheet = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "展示管理",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White
                        )
                    }
                }
            }
        }

        if (showAssignServiceSheet && isTalent) {
            AssignTalentServicePickerSheet(
                talent = talent,
                services = store.services,
                onDismiss = { showAssignServiceSheet = false },
                onSelectService = { s ->
                    showAssignServiceSheet = false
                    val finalP = s.price * (1.0 + talent.priceIncreaseRate / 100.0)
                    store.checkout = CheckoutDraft(
                        title = s.title,
                        sku = "${s.game} · ${s.platform}",
                        image = s.image,
                        basePrice = finalP,
                        rush = false,
                        coupon = 10.0,
                        talentName = talent.name,
                        note = "指定打手：${talent.name}",
                        imageUrl = s.imageUrl,
                        talentSurchargeRate = talent.priceIncreaseRate
                    )
                    onNavigate(AppRoutes.P13)
                }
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
                    store.showProfileGameCards = it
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
private fun ProfileMetricItem(value: String, label: String) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
        Text(label, fontSize = 11.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 1.dp))
    }
}

@Composable
private fun GameRankPill(title: String, rank: String) {
    Column(
        modifier = Modifier
            .clip(IosRoundedShape(10.dp))
            .background(AppColors.BgInput)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(title, fontSize = 11.sp, color = AppColors.InkMuted, maxLines = 1)
        Text(rank, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun ProfileFeedItem(author: String, meta: String, content: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(author, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
            Text(meta, fontSize = 11.sp, color = AppColors.InkMuted)
        }
        Text(content, fontSize = 13.sp, lineHeight = 19.sp, color = AppColors.InkSecondary)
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
 * 指定打手选商品底部抽屉（支持按分类与端游/手游快速筛选，并实时计算打手评级指定加成）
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
    val filtered = remember(services.size, cat, plat) {
        services.filter { s ->
            s.onSale &&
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
            UserAvatar(avatar = talent.avatar, imageUrl = talent.avatarUrl.ifBlank { null }, size = 34.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(talent.name, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${talent.badgeTier} · ${talent.specialty}", fontSize = 11.5.sp, color = AppColors.InkMuted, maxLines = 1)
            }
            SoftTag(
                text = if (talent.priceIncreaseRate > 0) "指定 +${talent.priceIncreaseRate}%" else "免指定费",
                bg = if (talent.priceIncreaseRate > 0) AppColors.TintGold else AppColors.TintGreen,
                fg = if (talent.priceIncreaseRate > 0) AppColors.GoldText else AppColors.EmeraldText
            )
        }

        // Category pills
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Chuan742CatalogData.categories.forEach { c ->
                val on = cat == c
                SoftTag(
                    text = c,
                    bg = if (on) AppColors.Obsidian else AppColors.BgSoftField,
                    fg = if (on) (if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White) else AppColors.InkSecondary,
                    modifier = Modifier.tactileClickable(shape = IosShapes.Chip) { cat = c }
                )
            }
        }

        // Platform pills
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Chuan742CatalogData.platforms.forEach { p ->
                val on = plat == p
                SoftTag(
                    text = p,
                    bg = if (on) AppColors.TintBlue else AppColors.BgSoftField,
                    fg = if (on) AppColors.VoiceBlue else AppColors.InkSecondary,
                    modifier = Modifier.tactileClickable(shape = IosShapes.Chip) { plat = p }
                )
            }
            Spacer(Modifier.weight(1f))
            Text("共 ${filtered.size} 款", fontSize = 11.5.sp, color = AppColors.InkMuted)
        }

        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(filtered, key = { it.id }) { s ->
                val finalP = s.price * (1.0 + talent.priceIncreaseRate / 100.0)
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
                            Text("¥${finalP.toYuan(false)}", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                            Text(
                                text = "选此商品",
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
