package cn.zhanxingge.club.feature.playerstore

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.IosShapes
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.ChatTarget
import cn.zhanxingge.club.core.network.STORE
import cn.zhanxingge.club.core.network.flag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
private fun StoreHeader(
    title: String,
    onTitle: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(min = 52.dp)
            .padding(start = StoreLayout.inset, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = StoreLayout.pageTitle,
                color = AppColors.InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(if (onTitle != null) Modifier.clickable(role = Role.Button, onClick = onTitle) else Modifier)
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = actions
        )
    }
}

@Composable
private fun HeaderIconAction(
    contentDescription: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
private fun SearchIconAction(store: AppLiveStore, onNavigate: (String) -> Unit, players: Boolean = false) {
    HeaderIconAction(if (players) "搜索达人" else "搜索", {
        store.beginSearch(players)
        onNavigate(AppRoutes.P10)
    }) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = if (players) "搜索达人" else "搜索",
            tint = AppColors.InkPrimary,
            modifier = Modifier.size(AppIconSizes.TopBar)
        )
    }
}

/* ============================================================================
   T1 首页（奶油黄渐变顶栏 + 2.2:1 轮播 + 5 金刚区白卡 + 热门服务白卡）
   ============================================================================ */

@Composable
fun HomeTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit, homeList: LazyListState) {
    val active = LocalTabActive.current
    val visible by rememberUpdatedState(active)
    val scope = rememberCoroutineScope()
    var openingPromotion by remember(store) { mutableStateOf(false) }

    fun openPromotion(id: String) {
        if (openingPromotion || !visible) return
        openingPromotion = true
        scope.launch {
            try {
                store.openHomeProduct(id, { visible && store.api.policyActive }) { onNavigate(AppRoutes.P11) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (visible && store.api.policyActive) store.showToast("该商品当前不可用")
            } finally {
                openingPromotion = false
            }
        }
    }

    fun openProduct(item: ServiceItem) {
        store.currentProductId = item.id
        store.p11BasePrice = item.price
        onNavigate(AppRoutes.P11)
    }

    val services = store.services.toList()
    val onSale = remember(services) { services.filter { it.onSale } }
    val hotProducts = remember(onSale) {
        val hot = onSale.filter { it.hot }
        if (hot.isNotEmpty()) hot else onSale
    }
    val slides = remember(store.banners, onSale) {
        val configured = store.banners.filter { it.imageUrl.isNotBlank() }
            .map { StoreSlide(it.title, it.imageUrl, it.productId) }
        val linked = configured.mapTo(mutableSetOf()) { it.productId }
        val featured = onSale.asSequence()
            .filter { it.hot && it.imageUrl.isNotBlank() && it.id !in linked }
            .distinctBy { it.id }.take(4).map { it.slide() }.toList()
        if (configured.isEmpty() && featured.size < 2) emptyList() else configured + featured
    }

    val clubName = store.clubProfile.name.ifBlank {
        if (store.demo) store.entryConfig.officialDemoCardTitle else "俱乐部"
    }

    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(AppColors.BgCreamTop, AppColors.BgCreamMid))
                )
        ) {
            StoreHeader(
                title = clubName,
                onTitle = { onNavigate(AppRoutes.P07) }
            ) {
                SearchIconAction(store, onNavigate)
                HeaderIconAction("通知", { onNavigate(AppRoutes.P23) }) {
                    Icon(
                        imageVector = Icons.Outlined.Notifications,
                        contentDescription = "通知",
                        tint = AppColors.InkPrimary,
                        modifier = Modifier.size(AppIconSizes.TopBar)
                    )
                }
            }
        }

        StoreRefreshBox(
            refreshing = store.catalogLoading || openingPromotion,
            onRefresh = { store.refresh() },
            modifier = Modifier.weight(1f),
            loadingAt = if (openingPromotion || services.isEmpty()) Alignment.Center else null,
            headerColor = AppColors.BgCreamMid
        ) {
            LazyColumn(
                state = homeList,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                // Smooth top cream-to-gray transition behind banner
                item(key = "homeTopHero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    0f to AppColors.BgCreamMid,
                                    0.45f to AppColors.BgCanvas,
                                    1f to AppColors.BgCanvas
                                )
                            )
                            .padding(top = 6.dp)
                    ) {
                        if (slides.isNotEmpty()) {
                            key(slides) {
                                StoreCarousel(slides, homeList) { slide ->
                                    openPromotion(slide.productId)
                                }
                            }
                            Spacer(Modifier.height(StoreLayout.gap))
                        }
                        StoreShortcuts(store, onNavigate, ::openPromotion)
                        HomeNotice(store, homeList, onNavigate)
                    }
                }

                // 热门服务 section header
                item(key = "hotServicesHeader") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = StoreLayout.inset,
                                end = StoreLayout.inset,
                                top = StoreLayout.moduleGap,
                                bottom = StoreLayout.gap
                            ),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "热门服务",
                            style = StoreLayout.sectionTitle,
                            color = AppColors.InkPrimary
                        )
                        Row(
                            modifier = Modifier
                                .clickable(role = Role.Button) { onNavigate(AppRoutes.T2) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("查看全部", fontSize = 13.sp, color = AppColors.InkMuted)
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = AppColors.InkMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (!store.catalogLoading && (store.catalogFailed || hotProducts.isEmpty())) {
                    item(key = "homeCatalogState") {
                        Box(Modifier.padding(horizontal = StoreLayout.inset)) {
                            StoreWhiteCard {
                                when {
                                    store.catalogFailed -> EmptyResult("商品未能更新", action = "重试") { store.refreshCatalog() }
                                    else -> EmptyResult("暂无在售服务", action = "刷新") { store.refreshCatalog() }
                                }
                            }
                        }
                    }
                } else if (hotProducts.isNotEmpty()) {
                    item(key = "hotServicesCard") {
                        StoreWhiteCard(
                            modifier = Modifier.padding(horizontal = StoreLayout.inset),
                            padding = PaddingValues(horizontal = StoreLayout.cardPadding, vertical = 4.dp)
                        ) {
                            hotProducts.forEachIndexed { idx, item ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = AppColors.DividerSubtle
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { openProduct(item) }
                                        .padding(vertical = StoreLayout.cardPadding)
                                ) {
                                    ProductListRowContent(
                                        item = item,
                                        saved = item.id in store.likedServices,
                                        onConsult = { openProduct(item) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ============================================================================
   T2 分类（奶油黄渐变顶栏 + 搜索入口 + 分类 Tab 与联系客服 + 筛选栏 + 1:1 双列白卡）
   ============================================================================ */

@Composable
fun CategoryTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var categoryPrice by rememberSaveable { mutableStateOf("不限") }
    val grid = store.t2GridMode
    val game = store.t2Game
    val platform = store.t2PlatformFilter
    val sort = store.t2SortMode
    val services = store.services.toList()
    val products = remember(services, game, platform, categoryPrice, sort) {
        filterAndSortServices(services.filter { it.onSale }, game, platform, categoryPrice, sort)
    }
    val motion = rememberResultMotion(game, platform, categoryPrice, sort, grid)

    fun openProduct(item: ServiceItem) {
        store.currentProductId = item.id
        store.p11BasePrice = item.price
        onNavigate(AppRoutes.P11)
    }

    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        // Creamy-yellow gradient top area covering header, search, tabs & filters
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(creamTopBrush())
        ) {
            StoreHeader("分类") {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onNavigate(AppRoutes.P09) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.FormatListBulleted,
                        contentDescription = null,
                        tint = AppColors.InkPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text("价目表", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.InkPrimary)
                }
            }

            Spacer(Modifier.height(4.dp))
            StoreSearchPlaceholderBar(
                hint = "搜索游戏或服务",
                onClick = {
                    store.beginSearch(false)
                    onNavigate(AppRoutes.P10)
                },
                modifier = Modifier.padding(horizontal = StoreLayout.inset)
            )
            Spacer(Modifier.height(6.dp))

            StoreTabs(
                labels = store.categories,
                selected = game,
                modifier = Modifier.fillMaxWidth()
            ) { next ->
                store.t2Game = next
                scope.launch { list.scrollToItem(0) }
            }

            StoreFilters(
                sort = sort,
                platform = platform,
                price = categoryPrice,
                grid = grid,
                onSort = { store.t2SortMode = it },
                onPlatform = { store.t2PlatformFilter = it },
                onPrice = { categoryPrice = it },
                onGrid = { store.t2GridMode = it }
            )
        }

        StoreRefreshBox(
            refreshing = store.catalogLoading,
            onRefresh = { store.refresh() },
            modifier = Modifier.weight(1f),
            loadingAt = if (services.isEmpty()) Alignment.Center else null
        ) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 20.dp)
            ) {
                if (!store.catalogLoading && (store.catalogFailed || products.isEmpty())) {
                    item(key = "catalogState") {
                        Box(Modifier.padding(horizontal = StoreLayout.inset)) {
                            StoreWhiteCard {
                                when {
                                    store.catalogFailed -> EmptyResult("商品未能更新", action = "重试") { store.refreshCatalog() }
                                    services.none { it.onSale } -> EmptyResult("暂无在售商品", action = "刷新") { store.refreshCatalog() }
                                    else -> EmptyResult("没有符合条件的商品", action = "重置筛选") {
                                        store.t2Game = "全部"
                                        store.t2PlatformFilter = "全部端"
                                        categoryPrice = "不限"
                                        store.t2SortMode = ServiceSortMode.RECOMMEND
                                    }
                                }
                            }
                        }
                    }
                }
                storeProductRows(
                    products = products,
                    savedIds = store.likedServices,
                    grid = grid,
                    motion = motion,
                    onConsult = ::openProduct,
                    open = ::openProduct
                )
            }
        }
    }
}

private data class StoreSlide(
    val title: String,
    val imageUrl: String,
    val productId: String,
    val product: ServiceItem? = null
)

private fun ServiceItem.slide() = StoreSlide(title, imageUrl, id, this)

@Composable
private fun StoreCarousel(slides: List<StoreSlide>, list: LazyListState, onOpen: (StoreSlide) -> Unit) {
    val looping = slides.size > 1
    val count = if (looping) slides.size * 1000 else 1
    val pager = rememberPagerState(initialPage = count / 2, pageCount = { count })
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val play = looping && LocalTabActive.current && lifecycle == Lifecycle.State.RESUMED && !dragged
    LaunchedEffect(play, pager) {
        if (!play) return@LaunchedEffect
        while (currentCoroutineContext().isActive) {
            delay(4800)
            if (list.isScrollInProgress || list.firstVisibleItemIndex != 0 || pager.isScrollInProgress) continue
            try {
                if (pager.currentPage == count - 1) pager.scrollToPage(count / 2 - 1)
                pager.animateScrollToPage(pager.currentPage + 1, animationSpec = tween(480))
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = StoreLayout.inset)
            .aspectRatio(2.2f)
            .clip(StoreLayout.corner)
    ) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = looping
        ) { page ->
            val slide = slides[page % slides.size]
            val action = if (slide.productId.isBlank()) Modifier else Modifier.clickable(role = Role.Button) { onOpen(slide) }
            StoreArtwork(slide.imageUrl, Modifier.fillMaxSize().then(action), slide.title, size = 960)
        }
        if (looping) {
            val selected = pager.currentPage % slides.size
            if (slides.size <= 10) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(slides.size) { page ->
                        val current = page == selected
                        Box(
                            Modifier
                                .size(if (current) 7.dp else 6.dp)
                                .background(
                                    if (current) Color.White else Color.White.copy(alpha = 0.45f),
                                    CircleShape
                                )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreShortcuts(store: AppLiveStore, onNavigate: (String) -> Unit, openProduct: (String) -> Unit) {
    if (store.homeShortcuts.isEmpty()) return
    StoreWhiteCard(
        modifier = Modifier.padding(horizontal = StoreLayout.inset),
        padding = PaddingValues(horizontal = 4.dp, vertical = 12.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            store.homeShortcuts.take(5).forEach { item ->
                val icon = when (item.iconKey.uppercase()) {
                    "ORDER" -> Client3DIconType.ORDER
                    "RANK" -> Client3DIconType.RANK
                    "PRESALE" -> Client3DIconType.PRESALE
                    "AFTERSALE" -> Client3DIconType.AFTERSALE
                    "TALENT" -> Client3DIconType.CROWN
                    "INVITE" -> Client3DIconType.CLUB
                    "NOTICE" -> Client3DIconType.BELL
                    else -> Client3DIconType.PRICE
                }
                StoreShortcut(icon, item.title) {
                    when (item.actionType) {
                        "PRICE_SHEET" -> onNavigate(AppRoutes.P09)
                        "CATEGORY" -> onNavigate(AppRoutes.T2)
                        "RANKING" -> onNavigate(AppRoutes.P24)
                        "PRESALE_CS" -> { store.chatTarget = ChatTarget.Presale; onNavigate(AppRoutes.P22) }
                        "AFTERSALE_CS" -> { store.chatTarget = ChatTarget.Aftersale; onNavigate(AppRoutes.P22) }
                        "TALENTS" -> onNavigate(AppRoutes.T3)
                        "INVITE" -> onNavigate(AppRoutes.P05)
                        "NOTICE" -> onNavigate(AppRoutes.P23)
                        "CLUB_HOME" -> onNavigate(AppRoutes.P07)
                        "PRODUCT" -> openProduct(item.actionTarget)
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeNotice(store: AppLiveStore, list: LazyListState, onNavigate: (String) -> Unit) {
    val notices = store.announcements.toList()
    if (notices.isEmpty()) return
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = LocalTabActive.current && lifecycle == Lifecycle.State.RESUMED
    var index by remember(notices) { mutableIntStateOf(0) }
    LaunchedEffect(active, notices) {
        while (active && notices.size > 1) {
            delay(5600)
            if (!list.isScrollInProgress && list.firstVisibleItemIndex == 0) index = (index + 1) % notices.size
        }
    }
    val notice = notices[index]
    Spacer(Modifier.height(StoreLayout.gap))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = StoreLayout.inset)
            .clip(StoreLayout.corner)
            .background(AppColors.BgSurface)
            .clickable {
                store.currentAnnouncementId = notice.id
                onNavigate(AppRoutes.P23_DETAIL)
            }
            .heightIn(min = 42.dp)
            .padding(horizontal = StoreLayout.cardPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Rounded.Campaign, "公告", Modifier.size(18.dp), tint = AppColors.GoldText)
        Crossfade(notice.title, modifier = Modifier.weight(1f), animationSpec = tween(300), label = "notice") {
            Text(it, fontSize = 13.sp, color = AppColors.InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = AppColors.InkMuted)
    }
}

/* ============================================================================
   T3 达人（奶油黄渐变顶栏 + 分组 Tab + 筛选栏 + 白色圆角卡片 72dp 头像达人列表）
   ============================================================================ */

@Composable
fun TalentTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit, preparedRows: Int) {
    val allTalents = store.talents.toList()
    val filters = remember(allTalents, store.api.signedIn) {
        val top = if (store.api.signedIn) listOf("全部", "已关注") else listOf("全部")
        (top + allTalents.map { it.group }.filter { it.isNotBlank() }).distinct()
    }
    LaunchedEffect(filters) { if (store.t3Filter !in filters) store.t3Filter = "全部" }

    var onlineOnly by rememberSaveable { mutableStateOf(false) }
    var selectedPosition by rememberSaveable { mutableStateOf("全部") }
    var talentSort by rememberSaveable { mutableStateOf("综合排序") }

    val positions = remember(allTalents) {
        val tokens = allTalents.flatMap { splitTalentTags(it.specialty) }
        (listOf("全部") + tokens).distinct()
    }
    LaunchedEffect(positions) { if (selectedPosition !in positions) selectedPosition = "全部" }

    val list = remember(allTalents, store.likedTalents.toList(), store.t3Filter, onlineOnly, selectedPosition, talentSort) {
        val filtered = allTalents.filter { t ->
            val matchTab = when (store.t3Filter) {
                "全部" -> true
                "已关注" -> t.id in store.likedTalents
                else -> t.group == store.t3Filter
            }
            val matchOnline = !onlineOnly || t.assignable
            val matchPos = selectedPosition == "全部" || selectedPosition in splitTalentTags(t.specialty)
            matchTab && matchOnline && matchPos
        }
        when (talentSort) {
            "接单最多" -> filtered.sortedByDescending { it.orders.filter(Char::isDigit).toIntOrNull() ?: 0 }
            "免指定费" -> filtered.sortedBy { it.designationBps }
            else -> filtered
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
    val motion = rememberResultMotion(store.t3Filter, onlineOnly, selectedPosition, talentSort)
    val loading = store.rosterLoading || (following && store.favoritesLoading)
    LaunchedEffect(store.t3Filter, onlineOnly, selectedPosition, talentSort) { feedState.scrollToItem(0) }
    var assigningTalent by remember(store) { mutableStateOf<TalentItem?>(null) }

    Box(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        Column(Modifier.fillMaxSize()) {
            // Creamy-yellow top area with header, tabs, and filter bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(creamTopBrush())
            ) {
                StoreHeader("达人") {
                    SearchIconAction(store, onNavigate, players = true)
                }

                StoreTabs(filters, store.t3Filter) { store.t3Filter = it }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = StoreLayout.inset, end = 12.dp, top = 4.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Online toggle chip
                    Row(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(CircleShape)
                            .background(
                                if (onlineOnly) AppColors.GoldSoft
                                else if (AppColors.darkMode) Color(0xFF1F232C) else Color(0xFFFFF5D6)
                            )
                            .then(
                                if (onlineOnly) Modifier.border(1.dp, AppColors.Gold, CircleShape)
                                else Modifier
                            )
                            .clickable(role = Role.Button) { onlineOnly = !onlineOnly }
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(AppColors.Emerald))
                        Text(
                            text = "在线可约",
                            fontSize = 12.5.sp,
                            fontWeight = if (onlineOnly) FontWeight.SemiBold else FontWeight.Medium,
                            color = AppColors.InkPrimary
                        )
                    }

                    FilterMenu(
                        value = selectedPosition,
                        choices = positions,
                        default = "全部",
                        title = "擅长位置",
                        modifier = Modifier.weight(1f),
                        onSelect = { selectedPosition = it }
                    ) { if (it == "全部") "全部位置" else it }

                    FilterMenu(
                        value = talentSort,
                        choices = listOf("综合排序", "接单最多", "免指定费"),
                        default = "综合排序",
                        title = "综合排序",
                        modifier = Modifier.weight(1f),
                        onSelect = { talentSort = it }
                    ) { it }

                    val hasExtraFilter = onlineOnly || selectedPosition != "全部" || talentSort != "综合排序"
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = "重置筛选") {
                                if (hasExtraFilter) {
                                    onlineOnly = false
                                    selectedPosition = "全部"
                                    talentSort = "综合排序"
                                    store.showToast("已重置筛选")
                                } else {
                                    onlineOnly = true
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = "筛选",
                            tint = if (hasExtraFilter) AppColors.InkPrimary else AppColors.InkSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            StoreRefreshBox(
                refreshing = loading,
                onRefresh = {
                    store.refreshTalents()
                    store.favorites()
                },
                modifier = Modifier.weight(1f),
                loadingAt = if (list.isEmpty()) Alignment.Center else null
            ) {
                LazyColumn(
                    state = feedState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)
                ) {
                    if (!loading && following && store.favoritesFailed) {
                        item(key = "favFail") {
                            Box(Modifier.padding(horizontal = StoreLayout.inset)) {
                                StoreWhiteCard {
                                    EmptyResult("关注列表未能更新", action = "重试") { store.favorites() }
                                }
                            }
                        }
                    } else if (!loading && list.isEmpty()) {
                        item(key = "talentEmpty") {
                            Box(Modifier.padding(horizontal = StoreLayout.inset)) {
                                StoreWhiteCard {
                                    when {
                                        store.rosterFailed -> EmptyResult("达人加载失败", action = "重试") { store.refreshTalents() }
                                        following -> EmptyResult(
                                            if (store.likedTalents.isEmpty()) "还没有关注达人" else "暂无可见的关注达人",
                                            action = "查看全部"
                                        ) { store.t3Filter = "全部" }
                                        store.t3Filter != "全部" || onlineOnly || selectedPosition != "全部" ->
                                            EmptyResult("暂无匹配达人", action = "重置筛选") {
                                                store.t3Filter = "全部"
                                                onlineOnly = false
                                                selectedPosition = "全部"
                                                talentSort = "综合排序"
                                            }
                                        else -> EmptyResult("暂无达人", action = "刷新") { store.refreshTalents() }
                                    }
                                }
                            }
                        }
                    } else if (rowCount > 0) {
                        items(rowCount, key = { list[it].id }) { idx ->
                            val t = list[idx]
                            val liked = store.likedTalents.contains(t.id)
                            val isFirst = idx == 0
                            val isLast = idx == rowCount - 1
                            val itemShape = RoundedCornerShape(
                                topStart = if (isFirst) 14.dp else 0.dp,
                                topEnd = if (isFirst) 14.dp else 0.dp,
                                bottomStart = if (isLast) 14.dp else 0.dp,
                                bottomEnd = if (isLast) 14.dp else 0.dp
                            )
                            Column(
                                modifier = motion
                                    .fillMaxWidth()
                                    .padding(horizontal = StoreLayout.inset)
                                    .clip(itemShape)
                                    .background(AppColors.BgSurface)
                            ) {
                                TalentFeedRow(
                                    t = t,
                                    liked = liked,
                                    playing = store.playingVoiceId == "t3-${t.id}",
                                    onToggleLike = {
                                        if (store.api.signedIn) store.favorite(t.id) else onNavigate(AppRoutes.P03)
                                    },
                                    onToggleVoice = { store.toggleVoice("t3-${t.id}") },
                                    onOpenProfile = {
                                        store.currentTalentId = t.id
                                        onNavigate(AppRoutes.P18)
                                    },
                                    onAssign = {
                                        store.currentTalentId = t.id
                                        if (store.services.any { it.tag == t.game && it.onSale && it.skuId > 0 }) assigningTalent = t
                                        else onNavigate(AppRoutes.P18)
                                    }
                                )
                                if (!isLast) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = AppColors.DividerSubtle,
                                        modifier = Modifier.padding(horizontal = StoreLayout.cardPadding)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        assigningTalent?.let { selected ->
            val target = store.talents.find { it.id == selected.id && it.assignable } ?: return@let
            AssignTalentServicePickerSheet(
                talent = target,
                services = store.services.filter { it.onSale && it.tag == target.game && it.skuId > 0 },
                onDismiss = { assigningTalent = null },
                onSelectService = { s ->
                    assigningTalent = null
                    store.designate(target, s)
                    onNavigate(AppRoutes.P11)
                }
            )
        }
    }
}

private fun splitTalentTags(raw: String): List<String> =
    raw.split('·', '/', '、', ',', '，', ' ')
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()

@Composable
private fun TalentFeedRow(
    t: TalentItem,
    liked: Boolean,
    playing: Boolean,
    onToggleLike: () -> Unit,
    onToggleVoice: () -> Unit,
    onOpenProfile: () -> Unit,
    onAssign: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenProfile)
            .padding(StoreLayout.cardPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StoreLayout.gap)
    ) {
        // 72dp rounded square avatar
        Box(
            Modifier
                .size(StoreLayout.talentAvatar)
                .clip(RoundedCornerShape(12.dp))
        ) {
            if (t.avatarUrl.isBlank()) NicknameAvatar(t.name, StoreLayout.talentAvatar)
            else StoreArtwork(t.avatarUrl, Modifier.fillMaxSize(), t.name)
            if (t.voiceSec > 0 && t.voiceUrl.isNotBlank()) {
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(22.dp)
                        .background(AppColors.ObsidianOnDark.copy(alpha = 0.72f))
                        .clickable(role = Role.Button, onClick = onToggleVoice),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (playing) "暂停" else "试听",
                        Modifier.size(13.dp),
                        tint = AppColors.Gold
                    )
                    Text(if (playing) "播放中" else "${t.voiceSec}s", fontSize = 10.5.sp, color = Color.White)
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = StoreLayout.talentAvatar),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Row 1: Name + verified + online dot status + right heart
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = t.name,
                        style = StoreLayout.title,
                        color = AppColors.InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (t.verified) TwitterBlueVerifiedBadge(size = 14.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (t.assignable) AppColors.Emerald else AppColors.InkMuted)
                        )
                        Text(
                            text = if (t.assignable) "在线可约" else t.status,
                            fontSize = 12.sp,
                            color = if (t.assignable) AppColors.EmeraldText else AppColors.InkMuted,
                            maxLines = 1
                        )
                    }
                }
                HeartParticleBurstButton(liked = liked, iconSize = 19.dp, onToggle = onToggleLike)
            }

            // Row 2: Tier / group yellow pill + specialty gray pills
            val groupLabel = t.group.ifBlank { t.badgeTier }
            val extraTags = (splitTalentTags(t.specialty) + listOf(t.tier).filter(String::isNotBlank))
                .filter { it != groupLabel }
                .distinct()
                .take(2)
            if (groupLabel.isNotBlank() || extraTags.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (groupLabel.isNotBlank()) {
                        SoftTagChip(
                            text = groupLabel,
                            bg = if (AppColors.darkMode) Color(0xFF2B2616) else Color(0xFFFFF5D1),
                            fg = if (AppColors.darkMode) Color(0xFFFFE68A) else Color(0xFF6B5310)
                        )
                    }
                    extraTags.forEach { tag ->
                        SoftTagChip(text = tag)
                    }
                }
            }

            // Row 3: Designation fee + orders count + yellow capsule "指定" button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val orders = t.orders.let {
                    when {
                        it.isBlank() -> "0单"
                        it.endsWith("单") -> it
                        else -> "${it}单"
                    }
                }
                Text(
                    text = listOf(t.designationLabel, orders).filter(String::isNotBlank).joinToString(" · "),
                    style = StoreLayout.meta,
                    color = AppColors.InkMuted,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (t.assignable) {
                    BrandActionPill(text = "指定", onClick = onAssign)
                }
            }
        }
    }
}

/* ============================================================================
   T4 消息（奶油黄渐变顶栏 + 搜索条 + 3列快捷白卡 + 会话白卡与空态插画）
   ============================================================================ */

@Composable
fun MessageTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val active = LocalTabActive.current
    val signedIn = store.api.signedIn
    var query by remember(store) { mutableStateOf("") }
    var tab by remember(store) { mutableStateOf("全部") }
    val state = rememberLazyListState()
    val chats = store.recentChats.toList()
    val term = query.trim()
    val unread = chats.sumOf { it.unreadCount.toLong() }
    val results = remember(chats, tab, term) {
        chats.filter { chat ->
            val matches = when (tab) {
                "未读" -> chat.unreadCount > 0
                "订单群" -> chat.channel == "ORDER"
                "客服" -> chat.channel in setOf("PRESALE", "AFTERSALE")
                "私聊" -> chat.channel == "DIRECT"
                else -> true
            }
            matches && (term.isEmpty() || listOf(chat.name, chat.preview, chat.orderId).any { it.contains(term, true) })
        }
    }
    LaunchedEffect(active, store, signedIn) { if (active && signedIn && !store.inboxLoading) store.inbox() }
    LaunchedEffect(tab, term) { state.scrollToItem(0) }
    val motion = rememberResultMotion(tab)

    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).imePadding()) {
        // Creamy-yellow gradient top zone
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(creamTopBrush())
                .padding(bottom = 12.dp)
        ) {
            StoreHeader(if (unread > 0) "消息（$unread）" else "消息") {
                if (signedIn) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(role = Role.Button) {
                                if (unread > 0) {
                                    store.showConfirm("将本店所有会话标为已读？", "包括筛选外的会话。", confirmText = "全部已读") {
                                        store.markAllRead()
                                    }
                                } else {
                                    store.showToast("暂无未读消息")
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = null,
                            tint = AppColors.InkPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text("全部已读", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = AppColors.InkPrimary)
                    }
                }
            }
            if (signedIn) {
                Spacer(Modifier.height(4.dp))
                StoreSearchField(
                    query = query,
                    edit = { query = it.take(64) },
                    hint = "搜索会话、消息或订单号",
                    surfaceColor = AppColors.BgSurface,
                    cornerRadius = 20.dp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = StoreLayout.inset)
                )
            }
        }

        StoreRefreshBox(
            refreshing = signedIn && store.inboxLoading,
            onRefresh = { if (signedIn) store.inbox() else store.refreshCatalog() },
            modifier = Modifier.weight(1f),
            loadingAt = if (chats.isEmpty()) Alignment.Center else null
        ) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                // 3-column horizontal quick-entry white card
                item(key = "msgQuickEntry") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = StoreLayout.inset)
                            .clip(StoreLayout.corner)
                            .background(AppColors.BgSurface)
                            .height(52.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MessageQuickAction(
                            icon = Client3DIconType.MSG_CS,
                            label = "售前客服",
                            unread = chats.any { it.channel == "PRESALE" && !it.closed && it.unreadCount > 0 },
                            modifier = Modifier.weight(1f)
                        ) {
                            store.chatTarget = ChatTarget.Presale
                            onNavigate(AppRoutes.P22)
                        }
                        Box(Modifier.width(0.6.dp).height(18.dp).background(AppColors.DividerSubtle))
                        MessageQuickAction(
                            icon = Client3DIconType.MSG_GUARD,
                            label = "售后客服",
                            unread = chats.any { it.channel == "AFTERSALE" && !it.closed && it.unreadCount > 0 },
                            modifier = Modifier.weight(1f)
                        ) {
                            store.chatTarget = ChatTarget.Aftersale
                            onNavigate(AppRoutes.P22)
                        }
                        Box(Modifier.width(0.6.dp).height(18.dp).background(AppColors.DividerSubtle))
                        MessageQuickAction(
                            icon = Client3DIconType.MSG_NOTICE,
                            label = "公告",
                            unread = false,
                            modifier = Modifier.weight(1f)
                        ) {
                            onNavigate(AppRoutes.P23)
                        }
                    }
                    Spacer(Modifier.height(StoreLayout.gap))
                }

                // Conversations card header with evenly distributed 5 tabs
                item(key = "msgTabsCardTop") {
                    val tabs = listOf("全部", "未读", "订单群", "客服", "私聊")
                    val hasBody = !signedIn || results.isNotEmpty() || store.inboxFailed || !store.inboxLoading
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = StoreLayout.inset)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 14.dp,
                                    topEnd = 14.dp,
                                    bottomStart = if (hasBody) 0.dp else 14.dp,
                                    bottomEnd = if (hasBody) 0.dp else 14.dp
                                )
                            )
                            .background(AppColors.BgSurface)
                    ) {
                        if (signedIn) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectableGroup()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                tabs.forEach { label ->
                                    val checked = label == tab
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .selectable(checked, role = Role.Tab) { tab = label }
                                            .heightIn(min = 42.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 14.5.sp,
                                            fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal,
                                            color = if (checked) AppColors.InkPrimary else AppColors.InkSecondary,
                                            maxLines = 1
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
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = AppColors.DividerSubtle,
                                modifier = Modifier.padding(horizontal = StoreLayout.cardPadding)
                            )
                        }
                    }
                }

                if (!signedIn) {
                    item(key = "msgGuest") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = StoreLayout.inset)
                                .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                                .background(AppColors.BgSurface)
                                .padding(vertical = 48.dp)
                        ) {
                            EmptyResult("登录后查看本店会话", action = "登录") { onNavigate(AppRoutes.P03) }
                        }
                    }
                } else {
                    if (store.inboxFailed && !store.inboxLoading) {
                        item(key = "msgFail") {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = StoreLayout.inset)
                                    .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                                    .background(AppColors.BgSurface)
                                    .padding(vertical = 44.dp)
                            ) {
                                EmptyResult("会话未能更新", action = "重试") { store.inbox() }
                            }
                        }
                    } else if (results.isEmpty() && !store.inboxLoading) {
                        item(key = "msgEmpty") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = StoreLayout.inset)
                                    .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                                    .background(AppColors.BgSurface)
                                    .padding(horizontal = 24.dp, vertical = 68.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                MessageEmptyIllustration(Modifier.size(104.dp))
                                Spacer(Modifier.height(16.dp))
                                val emptyTitle = when {
                                    tab == "未读" && term.isEmpty() -> "没有未读消息"
                                    term.isNotEmpty() || tab != "全部" -> "暂无匹配会话"
                                    else -> "暂无会话"
                                }
                                Text(
                                    text = emptyTitle,
                                    style = StoreLayout.sectionTitle,
                                    color = AppColors.InkPrimary
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "订单和咨询消息会显示在这里",
                                    fontSize = 13.sp,
                                    color = AppColors.InkMuted
                                )
                                Spacer(Modifier.height(22.dp))
                                if (term.isNotEmpty() || tab != "全部") {
                                    BrandActionPill(
                                        text = "查看全部",
                                        onClick = { query = ""; tab = "全部" },
                                        modifier = Modifier.height(38.dp).widthIn(min = 136.dp)
                                    )
                                } else {
                                    BrandActionPill(
                                        text = "咨询售前",
                                        onClick = {
                                            store.chatTarget = ChatTarget.Presale
                                            onNavigate(AppRoutes.P22)
                                        },
                                        modifier = Modifier.height(38.dp).widthIn(min = 144.dp)
                                    )
                                }
                            }
                        }
                    }

                    itemsIndexed(results, key = { _, it -> it.id }) { idx, c ->
                        val isLast = idx == results.lastIndex
                        Column(
                            modifier = motion
                                .fillMaxWidth()
                                .padding(horizontal = StoreLayout.inset)
                                .clip(
                                    RoundedCornerShape(
                                        bottomStart = if (isLast) 14.dp else 0.dp,
                                        bottomEnd = if (isLast) 14.dp else 0.dp
                                    )
                                )
                                .background(AppColors.BgSurface)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        store.chatTarget = ChatTarget.Existing(c.id.toLong(), c.name)
                                        onNavigate(AppRoutes.P22)
                                    }
                                    .padding(horizontal = StoreLayout.cardPadding, vertical = StoreLayout.cardPadding),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                when (c.channel) {
                                    "PRESALE" -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                        Client3DIcon(Client3DIconType.MSG_CS, 26.dp)
                                    }
                                    "AFTERSALE" -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                        Client3DIcon(Client3DIconType.MSG_GUARD, 26.dp)
                                    }
                                    "ORDER" -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                        Client3DIcon(Client3DIconType.ORDER, 26.dp)
                                    }
                                    else -> if (c.avatarUrl.isBlank()) NicknameAvatar(c.name, 44.dp, Modifier.clip(CircleShape))
                                    else StoreArtwork(c.avatarUrl, Modifier.size(44.dp).clip(CircleShape), c.name)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = c.name,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AppColors.InkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(c.time, fontSize = 12.sp, color = AppColors.InkMuted)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val prefix = when {
                                            c.closed && c.channel == "ORDER" -> "已归档 · "
                                            c.closed -> "已结束 · "
                                            c.channel == "ORDER" && c.orderId.isNotBlank() -> "订单 ${c.orderId.takeLast(6)} · "
                                            else -> ""
                                        }
                                        Text(
                                            text = prefix + c.preview.ifBlank { "暂无消息" },
                                            fontSize = 13.sp,
                                            color = if (c.unreadCount > 0) AppColors.InkPrimary else AppColors.InkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        )
                                        if (c.unreadCount > 0) {
                                            Text(
                                                text = if (c.unreadCount > 99) "99+" else c.unreadCount.toString(),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                modifier = Modifier
                                                    .background(AppColors.Crimson, IosShapes.Pill)
                                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (!isLast) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = AppColors.DividerSubtle,
                                    modifier = Modifier.padding(start = 70.dp, end = StoreLayout.cardPadding)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageQuickAction(
    icon: Client3DIconType,
    label: String,
    unread: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxHeight()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            Client3DIcon(icon, size = 20.dp)
            if (unread) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-1).dp)
                        .size(7.dp)
                        .background(AppColors.Crimson, CircleShape)
                )
            }
        }
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = AppColors.InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MessageEmptyIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f

        // Soft ambient glow behind mascot
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0x33FFDA38), Color.Transparent),
                center = Offset(cx, h * 0.54f),
                radius = w * 0.44f
            ),
            radius = w * 0.44f,
            center = Offset(cx, h * 0.54f)
        )

        // Envelope back
        drawRoundRect(
            color = Color(0xFFEAECEF),
            topLeft = Offset(w * 0.22f, h * 0.50f),
            size = Size(w * 0.56f, h * 0.34f),
            cornerRadius = CornerRadius(w * 0.08f)
        )

        // Star mascot head peeking out
        val headCy = h * 0.45f
        val starR = w * 0.22f
        val star = Path().apply {
            moveTo(cx, headCy - starR)
            cubicTo(cx + starR * 0.35f, headCy - starR * 0.9f, cx + starR * 0.95f, headCy - starR * 0.3f, cx + starR * 0.92f, headCy + starR * 0.25f)
            cubicTo(cx + starR * 0.85f, headCy + starR * 0.9f, cx - starR * 0.85f, headCy + starR * 0.9f, cx - starR * 0.92f, headCy + starR * 0.25f)
            cubicTo(cx - starR * 0.95f, headCy - starR * 0.3f, cx - starR * 0.35f, headCy - starR * 0.9f, cx, headCy - starR)
            close()
        }
        drawPath(
            star,
            Brush.verticalGradient(listOf(Color(0xFFFFEE85), Color(0xFFFFDA38), Color(0xFFF5B800)))
        )

        // Cute headset arc + earcups
        drawArc(
            color = Color(0xFF2B2F3A),
            startAngle = 195f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(cx - starR * 1.05f, headCy - starR * 1.02f),
            size = Size(starR * 2.1f, starR * 1.8f),
            style = Stroke(width = w * 0.038f, cap = StrokeCap.Round)
        )
        drawRoundRect(Color(0xFF2B2F3A), Offset(cx - starR * 1.15f, headCy - starR * 0.15f), Size(w * 0.08f, h * 0.14f), CornerRadius(w * 0.04f))
        drawRoundRect(Color(0xFF2B2F3A), Offset(cx + starR * 0.82f, headCy - starR * 0.15f), Size(w * 0.08f, h * 0.14f), CornerRadius(w * 0.04f))

        // Happy eyes & smile
        val eyeStroke = Stroke(width = w * 0.024f, cap = StrokeCap.Round)
        drawArc(Color(0xFF3A2906), 195f, 150f, false, Offset(cx - w * 0.10f, headCy - h * 0.03f), Size(w * 0.06f, h * 0.05f), style = eyeStroke)
        drawArc(Color(0xFF3A2906), 195f, 150f, false, Offset(cx + w * 0.04f, headCy - h * 0.03f), Size(w * 0.06f, h * 0.05f), style = eyeStroke)
        drawArc(Color(0xFF3A2906), 15f, 150f, false, Offset(cx - w * 0.04f, headCy + h * 0.01f), Size(w * 0.08f, h * 0.05f), style = eyeStroke)

        // Front white envelope
        drawRoundRect(
            color = Color(0xFFF9FAFB),
            topLeft = Offset(w * 0.20f, h * 0.56f),
            size = Size(w * 0.60f, h * 0.30f),
            cornerRadius = CornerRadius(w * 0.07f)
        )
        drawRoundRect(
            color = Color(0xFFE5E7EB),
            topLeft = Offset(w * 0.20f, h * 0.56f),
            size = Size(w * 0.60f, h * 0.30f),
            cornerRadius = CornerRadius(w * 0.07f),
            style = Stroke(width = 1.dp.toPx())
        )
        // Small yellow emblem on envelope
        drawCircle(Color(0xFFFFDA38), w * 0.045f, Offset(cx, h * 0.72f))

        // Floating speech bubble top-right
        drawRoundRect(
            color = Color(0xFFF3F4F6),
            topLeft = Offset(w * 0.67f, h * 0.16f),
            size = Size(w * 0.22f, h * 0.15f),
            cornerRadius = CornerRadius(w * 0.075f)
        )
        drawCircle(Color(0xFF9CA3AF), w * 0.015f, Offset(w * 0.73f, h * 0.235f))
        drawCircle(Color(0xFF9CA3AF), w * 0.015f, Offset(w * 0.78f, h * 0.235f))
        drawCircle(Color(0xFF9CA3AF), w * 0.015f, Offset(w * 0.83f, h * 0.235f))

        // Small golden sparkles
        fun sparkle(sx: Float, sy: Float, r: Float) {
            val sp = Path().apply {
                moveTo(sx, sy - r)
                quadraticTo(sx + r * 0.25f, sy - r * 0.25f, sx + r, sy)
                quadraticTo(sx + r * 0.25f, sy + r * 0.25f, sx, sy + r)
                quadraticTo(sx - r * 0.25f, sy + r * 0.25f, sx - r, sy)
                quadraticTo(sx - r * 0.25f, sy - r * 0.25f, sx, sy - r)
                close()
            }
            drawPath(sp, Color(0xFFFFDA38))
        }
        sparkle(w * 0.16f, h * 0.42f, w * 0.045f)
        sparkle(w * 0.83f, h * 0.48f, w * 0.036f)
    }
}

@Composable
private fun RowScope.StoreShortcut(
    icon: Client3DIconType,
    title: String,
    unread: Boolean = false,
    count: Int = 0,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Client3DIcon(icon, AppIconSizes.Shortcut)
            if (count > 0) {
                Text(
                    text = if (count > 99) "99+" else count.toString(),
                    color = Color.White,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 7.dp, y = (-3).dp)
                        .background(AppColors.Crimson, IosShapes.Pill)
                        .padding(horizontal = 4.dp)
                )
            } else if (unread) {
                Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(AppColors.Crimson, CircleShape))
            }
        }
        Text(
            text = title,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = AppColors.InkPrimary,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/* ============================================================================
   T5 我的（奶油黄渐变顶栏 + 资料与3列统计 + 黑金会员卡 + 订单/工具/菜单白卡）
   ============================================================================ */

@Composable
fun MineTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val u = store.userProfile
    val mineActive = LocalTabActive.current
    var merchantEntry by remember(store.api) { mutableStateOf("") }
    val refreshing = store.cartLoading || store.catalogLoading || store.ordersLoading || store.savedProductsLoading || store.favoritesLoading
    LaunchedEffect(store.api, mineActive, refreshing) {
        merchantEntry = ""
        if (store.api.signedIn && mineActive && !refreshing) {
            try {
                val gate = store.api.get(STORE + "merchant-entry")
                merchantEntry = when {
                    gate.flag("pending") -> "商家预申请进度"
                    gate.flag("showPromoterJoinInMine") -> "商家入驻"
                    else -> ""
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                merchantEntry = ""
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        // Creamy-yellow top bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(AppColors.BgCreamTop, AppColors.BgCreamMid)))
        ) {
            StoreHeader("我的") {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button) {
                            if (store.api.signedIn) store.showRoleSwitcherSheet = true else onNavigate(AppRoutes.P03)
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(store.accountRole.label, color = AppColors.InkPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Icon(Icons.Rounded.SwapHoriz, "切换身份与工作台", Modifier.size(18.dp), tint = AppColors.InkPrimary)
                }
                HeaderIconAction("设置", { onNavigate(AppRoutes.P28) }) {
                    Client3DIcon(Client3DIconType.SETTINGS, AppIconSizes.TopBar)
                }
            }
        }

        StoreRefreshBox(
            refreshing = refreshing,
            onRefresh = { store.refresh() },
            modifier = Modifier.weight(1f),
            loadingAt = if (store.userProfile.shortId.isEmpty()) Alignment.Center else null,
            headerColor = AppColors.BgCreamMid
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppColors.BgCanvas)
                    .verticalScroll(rememberScrollState())
            ) {
                // Soft cream-to-canvas header section with profile & 3-column stats
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to AppColors.BgCreamMid,
                                0.72f to AppColors.BgCanvas,
                                1f to AppColors.BgCanvas
                            )
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigate(AppRoutes.P26) }
                            .padding(horizontal = StoreLayout.inset, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (u.avatarUrl.isBlank()) NicknameAvatar(u.nick.ifBlank { "用户" }, 64.dp, Modifier.clip(CircleShape))
                        else StoreArtwork(u.avatarUrl, Modifier.size(64.dp).clip(CircleShape), "个人头像")
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (store.api.signedIn) u.nick else "点击登录",
                                    fontSize = 19.sp,
                                    lineHeight = 25.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, false)
                                )
                                if (store.api.signedIn) {
                                    NobleInlineRibbonBadge(
                                        level = store.level,
                                        text = if (store.level > 0) "Lv.${store.level} ${store.memberTitle}".trim() else "Lv.0 ${store.memberTitle.ifBlank { "普通会员" }}",
                                        iconUrl = store.levelIconUrl,
                                        onClick = { onNavigate(AppRoutes.P25_VIP) }
                                    )
                                }
                            }
                            PrettyIdBadge(store, minimal = true)
                        }
                        if (store.api.signedIn) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("个人主页", fontSize = 13.sp, color = AppColors.InkSecondary)
                                Icon(
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = AppColors.InkMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // 3-column stats row (购物车 / 收藏与关注 / 近期订单) with hairline dividers
                    val statItems = listOf(
                        Triple(if (store.cartReady) store.cart.sumOf { it.qty }.toString() else "—", "购物车", AppRoutes.P12),
                        Triple(
                            if (store.savedProductsFailed || store.favoritesFailed || store.savedProductsLoading || store.favoritesLoading) "—"
                            else (store.likedTalents.size + store.likedServices.size).toString(),
                            "收藏与关注",
                            AppRoutes.P26_FAV
                        ),
                        Triple(if (store.ordersFailed || store.ordersLoading) "—" else store.orders.size.toString(), "近期订单", AppRoutes.P17)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = StoreLayout.inset, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        statItems.forEachIndexed { idx, (num, lbl, dest) ->
                            if (idx > 0) {
                                Box(Modifier.width(0.6.dp).height(24.dp).background(AppColors.DividerSubtle))
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        if (dest == AppRoutes.P17) store.p17Tab = "全部"
                                        onNavigate(dest)
                                    }
                                    .padding(vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (store.api.signedIn) num else "—",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.InkPrimary
                                )
                                Text(
                                    text = lbl,
                                    fontSize = 12.sp,
                                    color = AppColors.InkSecondary,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Membership Dark-Gold Banner Card
                if (store.api.signedIn) {
                    NobleVipBannerCard(
                        currentLevel = store.level,
                        currentExp = store.points,
                        title = store.memberTitle,
                        nextLevelExp = store.nextLevel,
                        iconUrl = store.levelIconUrl,
                        nextTierNameOverride = store.nextLevelTitle,
                        nextTierIconUrl = store.tierIconUrl((store.level + 1).coerceIn(1, 7)),
                        modifier = Modifier.padding(horizontal = StoreLayout.inset),
                        onClick = { onNavigate(AppRoutes.P25_VIP) }
                    )
                    Spacer(Modifier.height(StoreLayout.gap))
                }

                // 我的订单 White Card
                StoreWhiteCard(
                    modifier = Modifier.padding(horizontal = StoreLayout.inset),
                    padding = PaddingValues(StoreLayout.cardPadding)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("我的订单", style = StoreLayout.sectionTitle, color = AppColors.InkPrimary)
                        Row(
                            modifier = Modifier
                                .clickable {
                                    store.p17Tab = "全部"
                                    onNavigate(AppRoutes.P17)
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("全部订单", fontSize = 12.5.sp, color = AppColors.InkMuted)
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = AppColors.InkMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            Triple(Client3DIconType.ORD_PAY, "待支付", "待支付"),
                            Triple(Client3DIconType.ORD_RUN, "进行中", "进行中"),
                            Triple(Client3DIconType.ORD_CHECK, "待验收", "待验收"),
                            Triple(Client3DIconType.ORD_RATE, "已完成", "已完成"),
                            Triple(Client3DIconType.ORD_REFUND, "售后", "售后")
                        ).forEach { (ico, lbl, tab) ->
                            val count = if (tab == "已完成") 0 else store.orders.count { it.inTab(tab) }
                            StoreShortcut(ico, lbl, count = count) {
                                store.p17Tab = tab
                                onNavigate(AppRoutes.P17)
                            }
                        }
                    }
                    val pending = store.orders.firstOrNull { it.status == "待支付" || it.status == "待验收" }
                        ?: store.orders.firstOrNull { it.status == "进行中" }
                    if (store.ordersFailed) {
                        HorizontalDivider(color = AppColors.DividerSubtle, modifier = Modifier.padding(top = 12.dp))
                        Text(
                            "订单未更新，点击重试",
                            color = AppColors.InkPrimary,
                            fontSize = 13.5.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { store.loadOrders() }
                                .padding(top = 12.dp)
                        )
                    } else if (pending != null) {
                        HorizontalDivider(color = AppColors.DividerSubtle, modifier = Modifier.padding(top = 12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    store.p17Tab = pending.status
                                    store.orderFocus = pending.id
                                    onNavigate(AppRoutes.P17)
                                }
                                .padding(top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    pending.title,
                                    color = AppColors.InkPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOf(pending.sku, "¥${pending.amount.toYuan()}").filter(String::isNotBlank).joinToString(" · "),
                                    fontSize = 12.sp,
                                    color = AppColors.InkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text("${pending.progress} ›", color = AppColors.InkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                Spacer(Modifier.height(StoreLayout.gap))

                // 常用工具 White Card
                StoreWhiteCard(
                    modifier = Modifier.padding(horizontal = StoreLayout.inset),
                    padding = PaddingValues(StoreLayout.cardPadding)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("常用工具", style = StoreLayout.sectionTitle, color = AppColors.InkPrimary)
                        if (store.clubProfile.name.isNotBlank()) {
                            Text(
                                text = store.clubProfile.name + " ›",
                                fontSize = 12.sp,
                                color = AppColors.InkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clickable(role = Role.Button) { onNavigate(AppRoutes.P07) }
                                    .padding(vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            Triple(Client3DIconType.GAME_CARD, "游戏名片", AppRoutes.P26_GAME),
                            Triple(Client3DIconType.RANK, "排行榜", AppRoutes.P24),
                            Triple(Client3DIconType.CLUB, "切换门店", AppRoutes.P06),
                            Triple(Client3DIconType.MSG_CS, "在线客服", AppRoutes.P22),
                            if (store.allows(AccountRole.TALENT)) Triple(Client3DIconType.JOIN, "达人工作台", AppRoutes.W1)
                            else Triple(Client3DIconType.JOIN, "达人入驻", AppRoutes.W0)
                        ).forEach { (ico, lbl, dest) ->
                            StoreShortcut(ico, lbl) {
                                if (dest == AppRoutes.P22) store.chatTarget = ChatTarget.Presale
                                onNavigate(dest)
                            }
                        }
                    }
                }

                if (merchantEntry.isNotBlank()) {
                    Spacer(Modifier.height(StoreLayout.gap))
                    StoreWhiteCard(
                        modifier = Modifier.padding(horizontal = StoreLayout.inset),
                        padding = PaddingValues(horizontal = StoreLayout.cardPadding, vertical = 2.dp)
                    ) {
                        SettingRowItem(
                            title = merchantEntry,
                            leading = { Client3DIcon(Client3DIconType.CLUB, AppIconSizes.RowLeading) },
                            onClick = { onNavigate(AppRoutes.M0) }
                        )
                    }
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
                .padding(horizontal = StoreLayout.inset, vertical = StoreLayout.gap),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StoreWhiteCard {
                Text(
                    "已绑定名片（${store.userGames.size} 个）",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.InkPrimary,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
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
                                onCheckedChange = { store.edit(show = it) }
                            )
                        }
                    )
                }
            }
            StoreWhiteCard {
                Text(
                    "新增游戏名片",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.InkPrimary,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                UnderlineTextField(gName, { gName = it }, "游戏名称（如：无畏契约）")
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(gArea, { gArea = it }, "大区 / 平台（如：官方国服 / QQ区）")
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(gameId, { gameId = it.take(64) }, "游戏 ID")
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(gRank, { gRank = it }, "当前段位（如：超凡 2 / 百星王者）")
                Spacer(Modifier.height(StoreLayout.inset))
                PrimaryButton("保存到我的主页", pill = true, onClick = {
                    if (listOf(gName, gArea, gRank, gameId).any { it.isBlank() }) {
                        store.showToast("请补全游戏名片", ToastTone.WARN)
                    } else {
                        store.saveGame(gName.trim(), gArea.trim(), gRank.trim(), gameId.trim())
                    }
                })
            }
        }
    }
}
