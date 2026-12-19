package cn.zhanxingge.club.feature.playerstore

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import cn.zhanxingge.club.core.designsystem.components.LocalTabActive
import cn.zhanxingge.club.core.designsystem.components.AppImageCache
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Verified
import cn.zhanxingge.club.core.designsystem.components.AppIconSizes
import cn.zhanxingge.club.core.model.HomeShortcutItem
import cn.zhanxingge.club.core.designsystem.components.NicknameAvatar
import cn.zhanxingge.club.core.designsystem.components.NobleInlineRibbonBadge
import cn.zhanxingge.club.core.designsystem.components.NobleVipBannerCard
import cn.zhanxingge.club.core.designsystem.components.PrettyIdBadge
import cn.zhanxingge.club.core.designsystem.components.TwitterBlueVerifiedBadge
import cn.zhanxingge.club.core.designsystem.components.scrollReveal
import cn.zhanxingge.club.core.designsystem.components.tactileClickable
import androidx.compose.ui.layout.ContentScale
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.designsystem.theme.IosShapes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.CompactOrderButton
import cn.zhanxingge.club.core.designsystem.components.GridListMorphToggle
import cn.zhanxingge.club.core.designsystem.components.HeartParticleBurstButton
import cn.zhanxingge.club.core.designsystem.components.HotActionButton
import cn.zhanxingge.club.core.designsystem.components.InlineRegionSkeleton
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.OnDemandRefreshBox
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.RoleSwitchCapsule
import cn.zhanxingge.club.core.designsystem.components.ServiceFilterSortBar
import cn.zhanxingge.club.core.designsystem.components.serviceMorphRows
import cn.zhanxingge.club.core.designsystem.components.rememberProductLimit
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.components.UnderlineTextField
import cn.zhanxingge.club.core.designsystem.components.UserAvatar
import cn.zhanxingge.club.core.designsystem.components.filterAndSortServices
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.network.STORE
import cn.zhanxingge.club.core.network.flag
import cn.zhanxingge.club.core.model.AccountRole
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.ChatTarget
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.CartItem
import cn.zhanxingge.club.core.model.CheckoutDraft
import cn.zhanxingge.club.core.model.GameCard
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.ServiceItem
import cn.zhanxingge.club.core.model.TalentItem
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.model.toYuan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private data class HomeBannerSlide(
    val title: String,
    val image: ImageKey,
    val imageUrl: String,
    val actionKey: String
)

/* ==================== T1 俱乐部首页（顶部柔雾光晕层次 + 店铺权益公告轮播 + 立体浮雕卡片） ==================== */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit, homeList: LazyListState) {
    val active = LocalTabActive.current
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val iconTriggers = remember { mutableStateMapOf<String, Int>() }
    val games = store.categories
    val filteredServices = remember(
        store.services.toList(),
        store.homeGameFilter,
        store.homePlatformFilter,
        store.homePriceFilter,
        store.homeSortMode
    ) {
        filterAndSortServices(
            all = store.services.filter { it.onSale },
            category = store.homeGameFilter,
            platform = store.homePlatformFilter,
            priceBracket = store.homePriceFilter,
            sortMode = store.homeSortMode
        )
    }
    val productLimit = rememberProductLimit(filteredServices)
    val hotFeatured = store.services.firstOrNull { it.hot }
    val banners = remember(store.banners) {
        store.banners.map { HomeBannerSlide(it.title,ImageKey.HERO_OFFICIAL,it.imageUrl,it.productId) }
    }
    LaunchedEffect(active, banners) {
        if (active) banners.take(2).forEach { AppImageCache.loadRemote(it.imageUrl, 960) }
    }
    val bannerVirtualCount = 10_000
    val bannerStartPage = remember(banners.size) { (bannerVirtualCount / 2 / banners.size.coerceAtLeast(1)) * banners.size }
    val bannerPagerState = rememberPagerState(initialPage = bannerStartPage, pageCount = { bannerVirtualCount })
    val isBannerDragged by bannerPagerState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(active, bannerPagerState, isBannerDragged, banners.size) {
        if (!active || isBannerDragged || banners.size <= 1) return@LaunchedEffect
        while (currentCoroutineContext().isActive) {
            delay(4000)
            if (!homeList.isScrollInProgress && homeList.firstVisibleItemIndex == 0 && !bannerPagerState.isScrollInProgress) {
                try {
                    val target = (bannerPagerState.currentPage + 1).coerceAtMost(bannerVirtualCount - 1)
                    bannerPagerState.animateScrollToPage(
                        page = target,
                        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
                    )
                } catch (e: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw e
                }
            }
        }
    }

    val noticeItems = store.announcements
    var noticeIdx by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, noticeItems.size) {
        while (active && noticeItems.size > 1) {
            delay(3600)
            if (!homeList.isScrollInProgress && homeList.firstVisibleItemIndex == 0) {
                noticeIdx = (noticeIdx + 1) % noticeItems.size.coerceAtLeast(1)
            }
        }
    }

    // Pure White Canvas (ZERO pastel color wash in light mode!)
    Box(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        val isDark = AppColors.darkMode

        Column(modifier = Modifier.fillMaxSize()) {
            // Refined Editorial Header (Pure White + Uniform Animated SVG Icons)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 8.dp, bottom = 8.dp, start = 16.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onNavigate(AppRoutes.P07) }
                        .padding(vertical = 2.dp, horizontal = 2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = store.clubProfile.name.ifBlank { "官方直营体验空间" },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.InkPrimary,
                            letterSpacing = (-0.2).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "进入俱乐部主页",
                            tint = AppColors.InkMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    val subMeta = listOfNotNull(
                        store.clubProfile.score.takeIf { it.isNotBlank() }?.let { "评分 $it" },
                        store.clubProfile.hours.takeIf { it.isNotBlank() }?.let { "营业时间 $it" }
                    ).joinToString("  ·  ")
                    if (subMeta.isNotBlank()) {
                        Text(
                            text = subMeta,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.InkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                // Uniform 22dp animated SVG Search & Bell icons inside 40dp tactile targets (ZERO grey boxes!)
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .tactileClickable(shape = CircleShape, pressedScale = 0.90f) {
                                iconTriggers["search"] = (iconTriggers["search"] ?: 0) + 1
                                store.beginSearch()
                                onNavigate(AppRoutes.P10)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Client3DIcon(Client3DIconType.SEARCH, AppIconSizes.TopBar, trigger = iconTriggers["search"] ?: 0)
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .tactileClickable(shape = CircleShape, pressedScale = 0.90f) {
                                iconTriggers["bell"] = (iconTriggers["bell"] ?: 0) + 1
                                onNavigate(AppRoutes.P23)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Client3DIcon(Client3DIconType.BELL, AppIconSizes.TopBar, trigger = iconTriggers["bell"] ?: 0)
                        if (store.unreadMsg) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(7.5.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.Crimson)
                                    .border(1.3.dp, AppColors.BgCanvas, CircleShape)
                            )
                        }
                    }
                }
            }

            OnDemandRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    scope.launch {
                        refreshing = true; store.refresh()
                        delay(680)
                        refreshing = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                LazyColumn(
                    state = homeList,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    // 1. Auto-Playing 3-Slide Hero Banner Carousel + Elevated 5-Icon Card + Notice Ticker Carousel
                    item(key = "top_header_block") {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {

                            if (banners.isNotEmpty()) Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(top = 4.dp)
                                    .aspectRatio(2.35f)
                                    .clip(RoundedCornerShape(10.dp))
                            ) {
                                HorizontalPager(state = bannerPagerState, modifier = Modifier.fillMaxSize()) { page ->
                                    val b = banners[page % banners.size.coerceAtLeast(1)]
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .tactileClickable(shape = RoundedCornerShape(10.dp), showHighlight = false) {
                                                if(b.actionKey.isNotBlank()){store.currentProductId=b.actionKey;onNavigate(AppRoutes.P11)}
                                            }
                                    ) {
                                        AppImage(
                                            key = b.image,
                                            contentDescription = b.title,
                                            imageUrl = b.imageUrl,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                // Morphing Pill Page Indicators
                                if (banners.size > 1) Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val activeBannerIdx = bannerPagerState.currentPage % banners.size.coerceAtLeast(1)
                                    repeat(banners.size) { idx ->
                                        val selected = activeBannerIdx == idx
                                        val dotW by animateDpAsState(if (selected) 16.dp else 5.dp, tween(240), label = "dotW")
                                        Box(
                                            modifier = Modifier
                                                .width(dotW)
                                                .height(4.5.dp)
                                                .clip(IosRoundedShape(999.dp))
                                                .background(if (selected) Color.White else Color.White.copy(alpha = 0.45f))
                                        )
                                    }
                                }
                            }

                            // Dynamic 5-Icon Shortcut Bar driven by backend app_home_shortcut (fallback to default 5)
                            val shortcutItems = store.homeShortcuts.ifEmpty {
                                listOf(
                                    HomeShortcutItem(1, "价目表", "PRICE", "PRICE_SHEET"),
                                    HomeShortcutItem(2, "自助下单", "ORDER", "CATEGORY"),
                                    HomeShortcutItem(3, "排行榜", "RANK", "RANKING"),
                                    HomeShortcutItem(4, "售前客服", "PRESALE", "PRESALE_CS"),
                                    HomeShortcutItem(5, "售后客服", "AFTERSALE", "AFTERSALE_CS")
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                shortcutItems.take(5).forEach { sc ->
                                    val ico = when (sc.iconKey.uppercase()) {
                                        "PRICE" -> Client3DIconType.PRICE
                                        "ORDER" -> Client3DIconType.ORDER
                                        "RANK" -> Client3DIconType.RANK
                                        "PRESALE" -> Client3DIconType.PRESALE
                                        "AFTERSALE" -> Client3DIconType.AFTERSALE
                                        "TALENT" -> Client3DIconType.CROWN
                                        "INVITE" -> Client3DIconType.CLUB
                                        "NOTICE" -> Client3DIconType.BELL
                                        else -> Client3DIconType.PRICE
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .tactileClickable(shape = IosRoundedShape(12.dp), pressedScale = 1f) {
                                                iconTriggers[sc.title] = (iconTriggers[sc.title] ?: 0) + 1
                                                when (sc.actionType) {
                                                    "PRICE_SHEET" -> onNavigate(AppRoutes.P09)
                                                    "CATEGORY" -> onNavigate(AppRoutes.T2)
                                                    "RANKING" -> onNavigate(AppRoutes.P24)
                                                    "PRESALE_CS" -> { store.chatTarget = ChatTarget.Presale; onNavigate(AppRoutes.P22) }
                                                    "AFTERSALE_CS" -> { store.chatTarget = ChatTarget.Aftersale; onNavigate(AppRoutes.P22) }
                                                    "TALENTS" -> onNavigate(AppRoutes.T3)
                                                    "INVITE" -> onNavigate(AppRoutes.P05)
                                                    "NOTICE" -> onNavigate(AppRoutes.P23)
                                                    "CLUB_HOME" -> onNavigate(AppRoutes.P07)
                                                    "PRODUCT" -> if (sc.actionTarget.isNotBlank()) {
                                                        store.currentProductId = sc.actionTarget
                                                        onNavigate(AppRoutes.P11)
                                                    } else onNavigate(AppRoutes.T2)
                                                    else -> onNavigate(AppRoutes.P09)
                                                }
                                            }
                                            .padding(vertical = 5.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                            Client3DIcon(ico, AppIconSizes.Shortcut, trigger = iconTriggers[sc.title] ?: 0, ambient = false)
                                        }
                                        Spacer(Modifier.height(5.dp))
                                        Text(sc.title, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = AppColors.InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }

                            // Minimalist Unboxed Announcement Ticker (Click straight into Announcement Detail!)
                            val activeAnn = noticeItems.getOrNull(noticeIdx)
                            if (activeAnn != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 2.dp)
                                        .tactileClickable(shape = IosShapes.Chip) {
                                            store.currentAnnouncementId = activeAnn.id
                                            onNavigate(AppRoutes.P23_DETAIL)
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Campaign,
                                        contentDescription = "公告",
                                        tint = Color(0xFFC88B2E),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    AnimatedContent(
                                        targetState = activeAnn.title,
                                        transitionSpec = {
                                            (slideInVertically(tween(340)) { it } + fadeIn(tween(260)))
                                                .togetherWith(slideOutVertically(tween(260)) { -it } + fadeOut(tween(200)))
                                        },
                                        modifier = Modifier.weight(1f),
                                        label = "homeNoticeTicker"
                                    ) { noticeText ->
                                        Text(
                                            text = noticeText,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = AppColors.InkSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = AppColors.InkMuted.copy(alpha = 0.7f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 2. 爆火单 Section (Clean Bordered Horizontal Card)
                    if(hotFeatured!=null) item(key = "hot_section") {
                        Spacer(Modifier.height(6.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.BgSurface)
                                .border(1.dp, AppColors.BorderHairline, RoundedCornerShape(12.dp))
                                .clickable {
                                    store.currentProductId = hotFeatured.id
                                    store.p11BasePrice = hotFeatured.price
                                    onNavigate(AppRoutes.P11)
                                }
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text("爆火单", fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                                    Client3DIcon(Client3DIconType.FIRE, 14.dp, trigger = iconTriggers["fire"] ?: 0)
                                    if (hotFeatured.salesCount > 0) {
                                        Text(
                                            text = hotFeatured.salesLabel,
                                            fontSize = 11.sp,
                                            color = AppColors.InkMuted,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Text("全部 ›", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.clickable { onNavigate(AppRoutes.T2) })
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(68.dp).clip(RoundedCornerShape(10.dp))) {
                                    AppImage(hotFeatured.image, hotFeatured.title, imageUrl = hotFeatured.imageUrl, modifier = Modifier.fillMaxSize())
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        hotFeatured.title,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppColors.InkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subLine = listOfNotNull(
                                        hotFeatured.platform.takeIf { it.isNotBlank() },
                                        hotFeatured.desc.takeIf { it.isNotBlank() }
                                    ).joinToString(" · ")
                                    if (subLine.isNotBlank()) {
                                        Text(
                                            subLine,
                                            fontSize = 12.sp,
                                            color = AppColors.InkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "¥${hotFeatured.price.toYuan()}",
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = AppColors.Crimson
                                        )
                                        Box(
                                            modifier = Modifier
                                                .height(28.dp)
                                                .clip(IosShapes.Pill)
                                                .background(
                                                    if (isDark) Brush.horizontalGradient(listOf(Color(0xFFE5C07B), Color(0xFFD4A44D)))
                                                    else Brush.horizontalGradient(listOf(Color(0xFF232734), Color(0xFF11141C)))
                                                )
                                                .padding(horizontal = 12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                "立即抢",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isDark) AppColors.ObsidianOnDark else Color(0xFFF7E4B8),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                // Sliding Underline Category Tabs + Multi-Dimensional Filter & Sort Bar + Grid-to-List Morph Switch
                item(key = "category_tabs") {
                    Spacer(Modifier.height(6.dp))
                    SlidingUnderlineTabs(
                        tabs = games,
                        selectedTab = store.homeGameFilter,
                        onSelect = { store.homeGameFilter = it },
                        goldGradient = true,
                        showBottomDivider = true,
                        trailingFadeColor = AppColors.BgCanvas
                    )
                    ServiceFilterSortBar(
                        sortMode = store.homeSortMode,
                        onSortChange = { store.homeSortMode = it },
                        platform = store.homePlatformFilter,
                        onPlatformChange = { store.homePlatformFilter = it },
                        priceBracket = store.homePriceFilter,
                        onPriceBracketChange = { store.homePriceFilter = it },
                        resultCount = filteredServices.size,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        trailing = {
                            GridListMorphToggle(
                                isGrid = store.homeGridMode,
                                onToggle = { store.homeGridMode = it }
                            )
                        }
                    )
                }

                // Keep list mounted during pull-to-refresh so scroll position never resets or jumps!
                if (filteredServices.isNotEmpty()) {
                    serviceMorphRows(
                        savedIds = store.likedServices,
                        services = filteredServices,
                        limit = productLimit,
                        isGrid = store.homeGridMode,
                        onServiceClick = { s ->
                            store.currentProductId = s.id
                            store.p11BasePrice = s.price
                            onNavigate(AppRoutes.P11)
                        },
                        onSwipeToggle = { store.homeGridMode = it },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
    }
}

/* ==================== T2 分类（无侧边栏 · 顶部一级分类默认全展开 · 推荐商品轮播 · 全宽商品展厅） ==================== */
@Composable
fun CategoryTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val active = LocalTabActive.current
    val gameList = store.categories
    var t2PriceBracket by remember { mutableStateOf("不限") }
    val list = remember(
        store.services.toList(),
        store.t2Game,
        store.t2PlatformFilter,
        t2PriceBracket,
        store.t2SortMode
    ) {
        filterAndSortServices(
            all = store.services.filter { it.onSale },
            category = store.t2Game,
            platform = store.t2PlatformFilter,
            priceBracket = t2PriceBracket,
            sortMode = store.t2SortMode
        )
    }
    // Curated recommended products carousel
    val recommendedCarousel = remember(store.services.toList(), store.t2Game) {
        val gameItems = store.services.filter { it.onSale && (store.t2Game == "全部" || it.game == store.t2Game) }
        val others = store.services.filter { it.onSale && it.game != store.t2Game }
        (gameItems + others).distinctBy { it.id }.take(4)
    }
    LaunchedEffect(active, recommendedCarousel, store.showT2Recommendations) {
        if (active && store.showT2Recommendations) {
            recommendedCarousel.forEach { AppImageCache.loadRemote(it.imageUrl, 360) }
        }
    }
    val recSize = recommendedCarousel.size.coerceAtLeast(1)
    val recVirtualCount = if (recSize > 1) 10_000 else 1
    val recStartPage = remember(recSize) { if (recSize > 1) (recVirtualCount / 2 / recSize) * recSize else 0 }
    val recPagerState = rememberPagerState(initialPage = recStartPage, pageCount = { recVirtualCount })
    val categoryList = rememberLazyListState()
    val isRecDragged by recPagerState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(store.t2Game) {
        if (recSize > 1) recPagerState.scrollToPage(recStartPage)
    }
    LaunchedEffect(active, recPagerState, isRecDragged, recSize, store.showT2Recommendations) {
        if (!active || isRecDragged || recSize <= 1 || !store.showT2Recommendations) return@LaunchedEffect
        while (currentCoroutineContext().isActive) {
            delay(4000)
            if (!categoryList.isScrollInProgress && categoryList.firstVisibleItemIndex == 0 && !recPagerState.isScrollInProgress) {
                try {
                    val target = (recPagerState.currentPage + 1).coerceAtMost(recVirtualCount - 1)
                    recPagerState.animateScrollToPage(
                        page = target,
                        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
                    )
                } catch (e: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw e
                }
            }
        }
    }

    val cartCount = store.cart.sumOf { it.qty }
    val productLimit = rememberProductLimit(list)
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isDark = AppColors.darkMode

    val catTriggers = remember { mutableStateMapOf<String, Int>() }
    Box(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Pure White Unified Top Header with Uniform 22dp Animated Icons
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(bottom = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f).clickable {
                        onNavigate(if (store.demo) AppRoutes.P05 else AppRoutes.P06)
                    }) {
                        Text("分类", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                        Text(store.clubProfile.name + " ▾", fontSize = 12.sp, color = AppColors.InkMuted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .tactileClickable(shape = CircleShape, pressedScale = 0.90f) {
                                    catTriggers["price"] = (catTriggers["price"] ?: 0) + 1
                                    onNavigate(AppRoutes.P09)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Client3DIcon(Client3DIconType.PRICING_TAG, AppIconSizes.TopBar, trigger = catTriggers["price"] ?: 0)
                        }
                        GridListMorphToggle(isGrid = store.t2GridMode, onToggle = { store.t2GridMode = it })
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .tactileClickable(shape = CircleShape, pressedScale = 0.90f) {
                                    catTriggers["cart"] = (catTriggers["cart"] ?: 0) + 1
                                    onNavigate(AppRoutes.P12)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Client3DIcon(Client3DIconType.CART, AppIconSizes.TopBar, trigger = catTriggers["cart"] ?: 0)
                            if (cartCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 4.dp, end = 4.dp)
                                        .size(15.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.Crimson)
                                        .border(1.2.dp, AppColors.BgCanvas, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "$cartCount",
                                        style = TextStyle(
                                            fontSize = 8.5.sp,
                                            lineHeight = 9.sp,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                // Crisp Clean Search Bar directly on pure white
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(38.dp)
                        .background(AppColors.BgInput, IosShapes.Pill)
                        .tactileClickable(shape = IosShapes.Pill, pressedScale = 0.985f) {
                            store.beginSearch()
                            onNavigate(AppRoutes.P10)
                        }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = "搜索", tint = AppColors.InkMuted, modifier = Modifier.size(16.dp))
                    Text("搜索游戏 / 服务 / 商品", fontSize = 13.sp, color = AppColors.InkMuted, modifier = Modifier.weight(1f))
                }

                Spacer(Modifier.height(6.dp))

                // 2. Top Level-1 Categories: Single clean full-width tab strip (NO expand/collapse toggle!)
                SlidingUnderlineTabs(
                    tabs = gameList,
                    selectedTab = store.t2Game,
                    onSelect = { store.t2Game = it },
                    goldGradient = true,
                    trailingFadeColor = AppColors.BgCanvas
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

        // 3. Full-Width Content Showcase: Compact Recommended Carousel + Filter Bar + Full-Width Products
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true; store.refresh()
                    delay(680)
                    refreshing = false
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            LazyColumn(
                state = categoryList,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 10.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Clean Single-Frame Recommended Carousel (Zero edge peeking, zero overlapping adjacent cards!)
                if (recommendedCarousel.isNotEmpty()) {
                    item(key = "t2_rec_carousel_${store.t2Game}") {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = store.showT2Recommendations,
                            exit = fadeOut(tween(180)) + shrinkVertically(tween(240))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "精选推荐",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppColors.InkPrimary
                                    )
                                    Text(
                                        text = "暂不看",
                                        fontSize = 11.5.sp,
                                        color = AppColors.InkMuted,
                                        modifier = Modifier
                                            .tactileClickable(shape = IosShapes.Pill, pressedScale = 0.94f) {
                                                store.showT2Recommendations = false
                                            }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                ) {
                                    HorizontalPager(
                                        state = recPagerState,
                                        contentPadding = PaddingValues(0.dp),
                                        pageSpacing = 12.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    ) { page ->
                                        val rec = recommendedCarousel[page % recommendedCarousel.size]
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(94.dp)
                                                .tactileClickable(shape = RoundedCornerShape(12.dp)) {
                                                    store.currentProductId = rec.id
                                                    store.p11BasePrice = rec.price
                                                    onNavigate(AppRoutes.P11)
                                                }
                                                .background(AppColors.BgSoftField)
                                                .padding(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AppImage(
                                                rec.image,
                                                rec.title,
                                                imageUrl = rec.imageUrl,
                                                modifier = Modifier
                                                    .width(90.dp)
                                                    .fillMaxHeight()
                                                    .clip(IosRoundedShape(8.dp))
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                                verticalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column {
                                                    Text(
                                                        rec.title,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = AppColors.InkPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        rec.desc,
                                                        fontSize = 11.5.sp,
                                                        color = AppColors.InkMuted,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.padding(top = 3.dp)
                                                    )
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(verticalAlignment = Alignment.Bottom) {
                                                        Text("¥${rec.price.toYuan()}", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                                                        Text("起", fontSize = 10.sp, color = AppColors.Crimson, modifier = Modifier.padding(start = 1.dp, bottom = 1.dp))
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .height(27.dp)
                                                            .clip(IosShapes.Pill)
                                                            .background(AppColors.Obsidian)
                                                            .padding(horizontal = 12.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = "查看 ›",
                                                            style = TextStyle(
                                                                fontSize = 11.5.sp,
                                                                lineHeight = 13.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = if (isDark) AppColors.ObsidianOnDark else Color(0xFFF7E4B8),
                                                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                            ),
                                                            maxLines = 1,
                                                            softWrap = false
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val activeRecIdx = recPagerState.currentPage % recommendedCarousel.size
                                    repeat(recommendedCarousel.size) { idx ->
                                        val selected = activeRecIdx == idx
                                        val dotW by animateDpAsState(if (selected) 14.dp else 4.5.dp, tween(240), label = "recDotW")
                                        Box(
                                            modifier = Modifier
                                                .padding(horizontal = 2.dp)
                                                .width(dotW)
                                                .height(4.dp)
                                                .clip(IosShapes.Pill)
                                                .background(if (selected) AppColors.Obsidian else AppColors.InkMuted.copy(alpha = 0.25f))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Multi-Dimensional Sort & Platform/Price Filter Strip
                item(key = "t2_secondary_tabs") {
                    ServiceFilterSortBar(
                        sortMode = store.t2SortMode,
                        onSortChange = { store.t2SortMode = it },
                        platform = store.t2PlatformFilter,
                        onPlatformChange = { store.t2PlatformFilter = it },
                        priceBracket = t2PriceBracket,
                        onPriceBracketChange = { t2PriceBracket = it },
                        resultCount = list.size,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                if (list.isNotEmpty()) {
                    serviceMorphRows(
                        savedIds = store.likedServices,
                        services = list,
                        limit = productLimit,
                        isGrid = store.t2GridMode,
                        onServiceClick = { s ->
                            store.currentProductId = s.id
                            store.p11BasePrice = s.price
                            onNavigate(AppRoutes.P11)
                        },
                        onSwipeToggle = { store.t2GridMode = it },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
        }
    }
}

/* ==================== T3 达人（真实打手名录 · 原创墨玉声线胶囊 · 去掉按小时计价与地区 · 指定打手可选商品） ==================== */
@Composable
fun TalentTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit, preparedRows: Int) {
    val filters = remember(store.talents.toList()) {
        val top = if (store.api.signedIn) listOf("全部", "已关注") else listOf("全部")
        (top + store.talents.map { it.group }.filter { it.isNotBlank() } + "仅看在线").distinct()
    }
    LaunchedEffect(filters) { if (store.t3Filter !in filters) store.t3Filter = "全部" }
    val list = remember(store.talents.toList(), store.likedTalents.toList(), store.t3Filter) {
        store.talents.filter {
            when (store.t3Filter) {
                "全部" -> true
                "仅看在线" -> it.assignable
                "已关注" -> it.id in store.likedTalents
                else -> it.group == store.t3Filter
            }
        }
    }
    val feedState = rememberLazyListState()
    val active = LocalTabActive.current
    val rowCount = if (active) list.size else minOf(preparedRows, list.size)
    val following = store.api.signedIn && store.t3Filter == "已关注"
    LaunchedEffect(active, following, store.likedTalents.toList()) {
        if (active && following && store.likedTalents.isNotEmpty()) store.refreshTalents()
    }
    if (active) LaunchedEffect(list, feedState) {
        snapshotFlow { feedState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }.collectLatest { last ->
            if (last == null || last !in list.indices) return@collectLatest
            delay(90)
            list.subList(last + 1, minOf(list.size, last + 5)).forEach {
                AppImageCache.loadRemote(it.avatarUrl, 360)
            }
        }
    }
    val t3Triggers = remember { mutableStateMapOf<String, Int>() }
    var refreshing by remember { mutableStateOf(false) }
    var assigningTalent by remember { mutableStateOf<TalentItem?>(null) }
    val scope = rememberCoroutineScope()
    Box(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        Column(modifier = Modifier.fillMaxSize()) {
            AppTopBar(
                title = "达人",
                largeTitle = true,
                trailing = {
                    Text(if (store.demo) "加入门店" else "切换门店", color = AppColors.VoiceBlue, fontSize = 13.sp,
                        modifier = Modifier.clickable { onNavigate(if (store.demo) AppRoutes.P05 else AppRoutes.P06) }
                            .padding(8.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .tactileClickable(shape = CircleShape) {
                                t3Triggers["search"] = (t3Triggers["search"] ?: 0) + 1
                                store.beginSearch(players = true)
                                onNavigate(AppRoutes.P10)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Client3DIcon(Client3DIconType.SEARCH, AppIconSizes.TopBar, trigger = t3Triggers["search"] ?: 0)
                    }
                }
            )
            Box(modifier = Modifier.background(AppColors.BgCanvas)) {
                SlidingUnderlineTabs(
                    tabs = filters,
                    selectedTab = store.t3Filter,
                    onSelect = { store.t3Filter = it },
                    showBottomDivider = true
                )
            }
            OnDemandRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    scope.launch {
                        refreshing = true; store.refresh()
                        delay(680)
                        refreshing = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                LazyColumn(
                    state = feedState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    if (following && (store.rosterLoading || store.rosterFailed || list.isEmpty() ||
                            list.size < store.likedTalents.size)) item {
                        val hint = when {
                            store.rosterFailed -> "达人加载失败，请下拉重试"
                            store.rosterLoading -> "正在同步本店关注…"
                            store.likedTalents.isEmpty() -> "还没有关注本店达人"
                            else -> "仅显示本店当前可见的关注达人"
                        }
                        Text(hint, fontSize = 13.sp, color = AppColors.InkMuted, modifier = Modifier.padding(16.dp))
                    }
                    items(rowCount, key = { list[it].id }) { idx ->
                        val t = list[idx]
                        val liked = store.likedTalents.contains(t.id)
                        TalentFeedRow(
                            t = t,
                            liked = liked,
                            playing = store.playingVoiceId == "t3-${t.id}",
                            onToggleLike = {
                                store.favorite(t.id)
                            },
                            onToggleVoice = { store.toggleVoice("t3-${t.id}") },
                            onOpenProfile = {
                                store.currentTalentId = t.id
                                onNavigate(AppRoutes.P18)
                            },
                            onAssign = {
                                store.currentTalentId = t.id
                                assigningTalent = t
                            },
                            modifier = Modifier.scrollReveal("t3_${t.id}", idx)
                        )
                        if (idx < list.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = AppColors.DividerSubtle,
                                modifier = Modifier.padding(start = 98.dp, end = 16.dp)
                            )
                        }
                    }
                }
            }
        }

        assigningTalent?.let { selected ->
            val target = store.talents.find { it.id == selected.id && it.assignable } ?: return@let
            AssignTalentServicePickerSheet(
                talent = target,
                services = store.services,
                onDismiss = { assigningTalent = null },
                onSelectService = { s ->
                    assigningTalent = null
                    store.checkout=CheckoutDraft(s.title,s.platform,s.image,s.price,talentName=target.name,imageUrl=s.imageUrl,skuId=s.skuId,playerId=target.id.toLong())
                    onNavigate(AppRoutes.P13)
                }
            )
        }
    }
}

@Composable
private fun TalentFeedRow(
    t: cn.zhanxingge.club.core.model.TalentItem,
    liked: Boolean,
    playing: Boolean,
    onToggleLike: () -> Unit,
    onToggleVoice: () -> Unit,
    onOpenProfile: () -> Unit,
    onAssign: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = AppColors.darkMode
    val roleColors = when (t.badgeTier) {
        "九转仙蛊" -> Color(0xFFFFF4DC) to Color(0xFF9A6816)
        "仙蛊" -> Color(0xFFEDF7F5) to Color(0xFF0F766E)
        "凡蛊" -> Color(0xFFEDF3FF) to Color(0xFF2563EB)
        else -> Color(0xFFF3F5F8) to Color(0xFF475569)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .tactileClickable(shape = IosRoundedShape(0.dp), pressedScale = 1f, onClick = onOpenProfile)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Left: Compact 72dp Square-Rounded Portrait + Voice Pill
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(10.dp))
        ) {
            if (t.avatarUrl.isBlank()) NicknameAvatar(t.name, 72.dp)
            else AppImage(t.avatar, t.name, imageUrl = t.avatarUrl, modifier = Modifier.fillMaxSize(), thumbnail = true)
            // Original Frosted Obsidian + Mint-Teal Voice Pill (ZERO blue-purple screenshot copy!)
            if(t.voiceSec>0 && t.voiceUrl.isNotBlank()) Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
                    .height(22.dp)
                    .clip(IosShapes.Pill)
                    .background(
                        if (playing) Color(0xEB0F2A2A)
                        else Color(0xC9141822)
                    )
                    .border(
                        width = 0.6.dp,
                        color = if (playing) Color(0xFF2DD4BF) else Color.White.copy(alpha = 0.20f),
                        shape = IosShapes.Pill
                    )
                    .clickable(onClick = onToggleVoice)
                    .padding(start = 5.dp, end = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "试听声线",
                    tint = Color(0xFF2DD4BF),
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = if (playing) "播放中" else "${t.voiceSec}\" 试听",
                    style = TextStyle(
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (playing) Color(0xFF5EEAD4) else Color.White,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    maxLines = 1
                )
            }
        }

        // Right: 4-Tier Clean Information Hierarchy (NO city/region, NO per-hour price!)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Tier 1: Name + Verified + Right-aligned "⚡ 在线可约" / "接单忙碌" (NO city!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = t.name,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppColors.InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (t.verified) {
                        TwitterBlueVerifiedBadge(size = 15.dp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (t.assignable) {
                        Icon(Icons.Rounded.Bolt, null, tint = AppColors.Emerald, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = if (t.assignable) "在线可约" else t.status,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (t.assignable) AppColors.EmeraldText else AppColors.AmberText,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Tier 2: Level Badge (九转仙蛊/仙蛊/凡蛊/凡蛊初成) + Game Tier + Specialty
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .background(if (isDark) AppColors.BgInput else roleColors.first, IosShapes.Chip)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = t.badgeTier,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) AppColors.GoldSoft else roleColors.second,
                        maxLines = 1
                    )
                }
                Row(
                    modifier = Modifier
                        .background(AppColors.BgInput, IosShapes.Chip)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Client3DIcon(Client3DIconType.GAME_DELTA, 13.dp)
                    Text(t.tier, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary, maxLines = 1)
                }
                Text(
                    text = t.specialty,
                    fontSize = 11.sp,
                    color = AppColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }

            // Tier 3: Collapse empty bio completely so card stays compact
            if (t.bio.isNotBlank()) {
                Text(
                    text = t.bio,
                    fontSize = 12.sp,
                    color = AppColors.InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Tier 4: Designation Surcharge Rule + Order count (weight 1f) + Heart + Guaranteed Unclipped "去指定" Button
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    SoftTag(
                        text = t.designationLabel,
                        bg = if (t.designationBps > 0) AppColors.TintGold else AppColors.BgSoftField,
                        fg = if (t.designationBps > 0) AppColors.GoldText else AppColors.InkSecondary
                    )
                    Text(
                        text = if (t.orders.endsWith("单")) t.orders else "${t.orders}单",
                        fontSize = 11.sp,
                        color = AppColors.InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    HeartParticleBurstButton(liked = liked, iconSize = 18.dp, onToggle = onToggleLike)
                    if (t.assignable) Box(
                        modifier = Modifier
                            .height(27.dp)
                            .widthIn(min = 58.dp)
                            .background(
                                if (isDark) Brush.horizontalGradient(listOf(Color(0xFFE5C07B), Color(0xFFD4A44D)))
                                else Brush.horizontalGradient(listOf(Color(0xFF232734), Color(0xFF11141C))),
                                IosShapes.Pill
                            )
                            .tactileClickable(shape = IosShapes.Pill, showHighlight = false, onClick = onAssign)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "去指定",
                            style = TextStyle(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isDark) AppColors.ObsidianOnDark else Color(0xFFF7E4B8),
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

/* ==================== T4 消息（纯白平铺 + 透明无底色 SVG 动画图标 + 真实达人私聊流） ==================== */
@Composable
fun MessageTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    var refreshing by remember { mutableStateOf(false) }
    val msgTriggers = remember { mutableStateMapOf<String, Int>() }
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = "消息",
            largeTitle = true,
            bordered = true,
            trailing = {
                Text(
                    "全部已读",
                    fontSize = 13.sp,
                    color = AppColors.InkMuted,
                    modifier = Modifier
                        .tactileClickable(shape = IosShapes.Pill) {
                            store.markAllRead()
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        )
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true; store.refresh()
                    delay(680)
                    refreshing = false
                }
            },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                item(key = "msg_official") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            MsgSvgChannelRow(
                                iconType = Client3DIconType.MSG_CS,
                                trigger = msgTriggers["cs"] ?: 0,
                                title = "售前客服",
                                preview = store.clubProfile.notice,
                                time = "",
                                unread = store.recentChats.any { it.name=="售前客服" && it.unreadCount>0 }
                            ) {
                                msgTriggers["cs"] = (msgTriggers["cs"] ?: 0) + 1
                                store.chatTarget = ChatTarget.Presale
                                onNavigate(AppRoutes.P22)
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(start = 72.dp, end = 16.dp))
                            MsgSvgChannelRow(
                                iconType = Client3DIconType.MSG_GUARD,
                                trigger = msgTriggers["guard"] ?: 0,
                                title = "售后保障中心",
                                preview = if(store.demo)store.simulation else store.clubProfile.notice,
                                time = "",
                                unread = store.recentChats.any { it.name=="售后客服" && it.unreadCount>0 }
                            ) {
                                msgTriggers["guard"] = (msgTriggers["guard"] ?: 0) + 1
                                store.chatTarget = ChatTarget.Aftersale
                                onNavigate(AppRoutes.P22)
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(start = 72.dp, end = 16.dp))
                            MsgSvgChannelRow(
                                iconType = Client3DIconType.MSG_NOTICE,
                                trigger = msgTriggers["notice"] ?: 0,
                                title = "俱乐部公告箱",
                                preview = store.announcements.firstOrNull()?.title ?: store.clubProfile.notice,
                                time = "",
                                unread = false
                            ) {
                                msgTriggers["notice"] = (msgTriggers["notice"] ?: 0) + 1
                                onNavigate(AppRoutes.P23)
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(start = 72.dp, end = 16.dp))
                        }
                    }

                    items(store.recentChats.size, key = { store.recentChats[it].id }) { idx ->
                        val c = store.recentChats[idx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .scrollReveal("msg_${c.id}", idx)
                                .tactileClickable(shape = IosRoundedShape(0.dp), pressedScale = 0.988f) {
                                    store.chatTarget = ChatTarget.Existing(c.id.toLong(), c.name)
                                    onNavigate(AppRoutes.P22)
                                }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(modifier = Modifier.size(44.dp)) {
                                UserAvatar(avatar = c.avatar, imageUrl = c.avatarUrl.ifBlank { null }, size = 44.dp, nickname = c.name)
                                if (c.online) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(AppColors.Emerald)
                                            .border(1.8.dp, AppColors.BgCanvas, CircleShape)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(c.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(c.time, fontSize = 11.5.sp, color = AppColors.InkMuted)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        c.preview,
                                        fontSize = 12.5.sp,
                                        color = AppColors.InkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    if (c.unreadCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .size(17.dp)
                                                .clip(CircleShape)
                                                .background(AppColors.Crimson),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "${c.unreadCount}",
                                                style = TextStyle(
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (idx < store.recentChats.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(start = 72.dp, end = 16.dp))
                        }
                    }
            }
        }
    }
}

@Composable
private fun MsgSvgChannelRow(
    iconType: Client3DIconType,
    trigger: Int,
    title: String,
    preview: String,
    time: String,
    unread: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(shape = IosRoundedShape(0.dp), pressedScale = 0.988f, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ZERO background color circle/box — pure transparent 44dp alignment slot with uniform 28dp animated SVG icon!
        Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Client3DIcon(type = iconType, size = AppIconSizes.Shortcut, trigger = trigger)
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(time, fontSize = 11.5.sp, color = AppColors.InkMuted)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    preview,
                    fontSize = 12.5.sp,
                    color = AppColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                if (unread) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(AppColors.Crimson))
                }
            }
        }
    }
}

/* ==================== T5 我的（用户视角重排：纯白无盒、统一图标尺寸、彻底去掉与顶部“设置”重复的入口） ==================== */
@Composable
fun MineTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val u = store.userProfile
    val mineTriggers = remember { mutableStateMapOf<String, Int>() }
    val mineActive = LocalTabActive.current
    var merchantEntry by remember(store.api) { mutableStateOf("") }
    var themeBtnOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset(-1f, -1f)) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val runningOrders = store.orders.count { it.status == "进行中" || it.status == "待验收" || it.status == "待支付" }
    LaunchedEffect(store.api, mineActive, refreshing) {
        merchantEntry = ""
        if (store.api.signedIn && mineActive && !refreshing) {
            try {
                val gate = store.api.get(STORE + "merchant-entry")
                merchantEntry = when {
                    gate.flag("pending") -> "商家预申请进度"
                    gate.flag("showPromoterJoinInMine") -> "申请入驻 / 开一家同款俱乐部"
                    else -> ""
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { merchantEntry = "" }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        // 1. Clean Top Utility Bar (Left: 1-Tap Role Switcher · Right: Theme & Settings)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoleSwitchCapsule(
                currentRole = store.accountRole,
                onClick = { if(store.api.signedIn)store.showRoleSwitcherSheet=true else onNavigate(AppRoutes.P03) }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .onGloballyPositioned { coords ->
                            val pos = coords.positionInRoot()
                            themeBtnOrigin = androidx.compose.ui.geometry.Offset(
                                pos.x + coords.size.width / 2f,
                                pos.y + coords.size.height / 2f
                            )
                        }
                        .tactileClickable(shape = CircleShape) {
                            mineTriggers["theme"] = (mineTriggers["theme"] ?: 0) + 1
                            store.triggerInkDropThemeFlip(themeBtnOrigin.x, themeBtnOrigin.y)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Client3DIcon(Client3DIconType.THEME_MODE, AppIconSizes.TopBar, trigger = mineTriggers["theme"] ?: 0)
                }
                Spacer(Modifier.width(2.dp))
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .tactileClickable(shape = CircleShape) {
                            mineTriggers["settings"] = (mineTriggers["settings"] ?: 0) + 1
                            onNavigate(AppRoutes.P28)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Client3DIcon(Client3DIconType.SETTINGS, AppIconSizes.TopBar, trigger = mineTriggers["settings"] ?: 0)
                }
            }
        }

        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true; store.refresh()
                    delay(680)
                    refreshing = false
                }
            },
            modifier = Modifier.weight(1f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppColors.BgCanvas)
                    .verticalScroll(rememberScrollState())
            ) {
                // 2. Open User Identity Header (Zero Avatar Wireframe + Pretty ID + Crystalline Ribbon!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactileClickable(shape = IosRoundedShape(12.dp), pressedScale = 0.985f) { onNavigate(AppRoutes.P26) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    UserAvatar(avatar = u.avatar, imageUrl = u.avatarUrl, size = 64.dp, nickname = u.nick.ifBlank { "用户" })
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if(store.api.signedIn)u.nick else "点击登录", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                            if(store.level>0) NobleInlineRibbonBadge(level = store.level, text = "Lv.${store.level}")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PrettyIdBadge(store)
                            Text(
                                store.clubProfile.name,
                                modifier = Modifier.clickable { onNavigate(AppRoutes.P07) },
                                fontSize = 11.5.sp,
                                color = AppColors.InkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text("个人主页 ›", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = AppColors.InkMuted)
                }

                // 3. 4-Column Personal Assets Strip (Zero duplication with shortcuts below!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .scrollReveal("mine_metrics", 0),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    listOf(
                        Triple(store.cart.sumOf { it.qty }.toString(),"购物车",AppRoutes.P12),
                        Triple(if (store.savedProductsFailed) "—" else (store.likedTalents.size + store.likedServices.size).toString(),
                            "收藏与关注",AppRoutes.P26_FAV),
                        Triple(store.orders.size.toString(),"订单",AppRoutes.P17),
                        Triple(store.points.toString(),"成长值",AppRoutes.P25_VIP)
                    ).forEach { (num, lbl, dest) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .tactileClickable(shape = IosRoundedShape(10.dp), pressedScale = 0.94f) { onNavigate(dest) }
                                .padding(vertical = 4.dp)
                        ) {
                            Text(num, fontSize = 17.5.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                            Text(lbl, fontSize = 11.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }

                // 4. Sleek Borderless VIP Progress Strip
                NobleVipBannerCard(
                    currentLevel = store.level,
                    currentExp = store.points,
                    nextLevelExp = store.nextLevel.coerceAtLeast(1),
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .scrollReveal("mine_vip", 1),
                    onClick = { onNavigate(AppRoutes.P25_VIP) }
                )

                Spacer(Modifier.height(18.dp))

                // 5. Primary User Task: 我的订单 (Uniform 28dp Animated SVG Icons!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .scrollReveal("mine_orders", 2)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("我的订单", fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                        Text(
                            "全部订单 ›",
                            fontSize = 12.sp,
                            color = AppColors.InkMuted,
                            modifier = Modifier
                                .tactileClickable(shape = IosShapes.Pill) {
                                    store.p17Tab = "全部"
                                    onNavigate(AppRoutes.P17)
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(
                            Triple(Client3DIconType.ORD_PAY, "待支付", "待支付"),
                            Triple(Client3DIconType.ORD_RUN, "进行中", "进行中"),
                            Triple(Client3DIconType.ORD_CHECK, "待验收", "待验收"),
                            Triple(Client3DIconType.ORD_RATE, "已完成", "已完成"),
                            Triple(Client3DIconType.ORD_REFUND, "售后", "售后")
                        ).forEach { (ico, lbl, tab) ->
                            val count = if (tab == "售后") {
                                store.orders.count { it.status in setOf("售后", "退款中", "已退款") }
                            } else {
                                store.orders.count { it.status == tab }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .tactileClickable(shape = IosRoundedShape(12.dp), pressedScale = 1f) {
                                        mineTriggers["ord_$lbl"] = (mineTriggers["ord_$lbl"] ?: 0) + 1
                                        store.p17Tab = tab
                                        onNavigate(AppRoutes.P17)
                                    }
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                    Client3DIcon(ico, AppIconSizes.Shortcut, trigger = mineTriggers["ord_$lbl"] ?: 0)
                                    if (count > 0 && (tab == "待支付" || tab == "进行中" || tab == "待验收" || tab == "售后")) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(15.dp)
                                                .clip(CircleShape)
                                                .background(AppColors.Crimson)
                                                .border(1.2.dp, AppColors.BgCanvas, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "$count",
                                                style = TextStyle(
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                )
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(lbl, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = AppColors.InkSecondary)
                            }
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = AppColors.DividerSubtle,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
                )

                // 6. 常用工具 (4 UNIQUE high-value tools, STRICTLY identical 28dp icon size as Orders above!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .scrollReveal("mine_tools", 3)
                ) {
                    Text("常用工具", fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(
                            Triple(Client3DIconType.GAME_CARD, "游戏名片", AppRoutes.P26_GAME),
                            Triple(Client3DIconType.RANK, "排行榜", AppRoutes.P24),
                            Triple(Client3DIconType.CLUB, "切换门店", AppRoutes.P06),
                            Triple(Client3DIconType.MSG_CS, "在线客服", AppRoutes.P22),
                            if (store.allows(AccountRole.TALENT)) Triple(Client3DIconType.ORDER, "达人工作台", AppRoutes.W1)
                            else Triple(Client3DIconType.ORDER, "达人入驻", AppRoutes.W0)
                        ).forEach { (ico, lbl, dest) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .tactileClickable(shape = IosRoundedShape(12.dp), pressedScale = 0.93f) {
                                        mineTriggers["tool_$lbl"] = (mineTriggers["tool_$lbl"] ?: 0) + 1
                                        if (lbl == "在线客服") store.chatTarget = ChatTarget.Presale
                                        onNavigate(dest)
                                    }
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                    Client3DIcon(ico, AppIconSizes.Shortcut, trigger = mineTriggers["tool_$lbl"] ?: 0)
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(lbl, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = AppColors.InkSecondary)
                            }
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = AppColors.DividerSubtle,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )

                // 7. 俱乐部服务（清晰精简，身份切换已收敛至顶部一键切换胶囊！）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .scrollReveal("mine_eco", 4)
                ) {
                    SettingRowItem(
                        title = "切换身份与工作台",
                        subtitle = AccountRole.entries.filter(store::allows).joinToString(" / ") { it.label },
                        leading = { Client3DIcon(Client3DIconType.JOIN, AppIconSizes.RowLeading, trigger = mineTriggers["eco_role"] ?: 0) },
                        trailingText = store.accountRole.label,
                        onClick = {
                            mineTriggers["eco_role"] = (mineTriggers["eco_role"] ?: 0) + 1
                            if(store.api.signedIn)store.showRoleSwitcherSheet=true else onNavigate(AppRoutes.P03)
                        }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    SettingRowItem(
                        title = "一页价目表",
                        subtitle = "全分类体验单 · 保底单 · 趣味单透明速查",
                        leading = { Client3DIcon(Client3DIconType.PRICING_TAG, AppIconSizes.RowLeading, trigger = mineTriggers["eco_price"] ?: 0) },
                        trailingText = "${store.services.size}项",
                        onClick = { mineTriggers["eco_price"] = (mineTriggers["eco_price"] ?: 0) + 1; onNavigate(AppRoutes.P09) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    if (merchantEntry.isNotBlank()) {
                        SettingRowItem(merchantEntry, onClick = { onNavigate(AppRoutes.M0) })
                        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    }
                    SettingRowItem(
                        title = "意见反馈与帮助",
                        subtitle = if (runningOrders > 0) "当前有 $runningOrders 笔进行中订单保障中" else "功能建议 · 违规举报 · 服务咨询",
                        leading = { Client3DIcon(Client3DIconType.FEEDBACK, AppIconSizes.RowLeading, trigger = mineTriggers["eco_fb"] ?: 0) },
                        onClick = { mineTriggers["eco_fb"] = (mineTriggers["eco_fb"] ?: 0) + 1; onNavigate(AppRoutes.P28_FB) }
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/* ==================== P26 个人主页（与达人主页共用统一旗舰主页系统 + 可视模块自由控制） ==================== */
@Composable
fun PersonalProfileScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    UnifiedProfileScreen(
        store = store,
        isTalent = false,
        onBack = onBack,
        onNavigate = onNavigate
    )
}

/* ==================== P26-GAME 我的游戏名片（独立页） ==================== */
@Composable
fun GameCardsScreen(store: AppLiveStore, onBack: () -> Unit) {
    var gName by remember { mutableStateOf("") }
    var gArea by remember { mutableStateOf("") }
    var gRank by remember { mutableStateOf("") }
    var gameId by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("我的游戏名片", onBack = onBack, bordered = true)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column {
                Text("已绑定名片（${store.userGames.size} 个）", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.padding(bottom = 6.dp))
                store.userGames.forEachIndexed { idx, g ->
                    if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    SettingRowItem(
                        title = "${g.game} · ${g.area}",
                        subtitle = g.rank,
                        leading = { Client3DIcon(Client3DIconType.GAME_CARD, AppIconSizes.RowLeading) },
                        showChevron = false,
                        trailingContent = {
                            PrecisionSwitch(
                                checked = g.showOnProfile,
                                onCheckedChange = { store.edit(show=it) }
                            )
                        }
                    )
                }
            }
            HorizontalDivider(thickness = 6.dp, color = AppColors.BgSoftField)
            Column {
                Text("新增游戏名片", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.padding(bottom = 10.dp))
                UnderlineTextField(gName, { gName = it }, "游戏名称（如：无畏契约）")
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(gArea, { gArea = it }, "大区 / 平台（如：官方国服 / QQ区）")
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(gameId, { gameId = it.take(64) }, "游戏 ID")
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(gRank, { gRank = it }, "当前段位（如：超凡 2 / 百星王者）")
                Spacer(Modifier.height(18.dp))
                PrimaryButton("保存到我的主页", pill = true, onClick = {
                    if (listOf(gName,gArea,gRank,gameId).any { it.isBlank() }) {
                        store.showToast("请补全游戏名片", ToastTone.WARN)
                    } else {
                        store.saveGame(gName.trim(),gArea.trim(),gRank.trim(),gameId.trim())
                    }
                })
            }
        }
    }
}
