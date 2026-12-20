package cn.zhanxingge.club.feature.playerstore

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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
    logoUrl: String = "",
    onTitle: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit
) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 58.dp).padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f)
            .then(if (onTitle == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onTitle))
            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (logoUrl.isNotBlank()) {
                StoreArtwork(logoUrl, Modifier.size(30.dp).clip(CircleShape))
                Spacer(Modifier.width(8.dp))
            }
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (onTitle != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
                Modifier.size(20.dp), tint = AppColors.InkMuted)
        }
        actions()
    }
}

@Composable
private fun SearchButton(store: AppLiveStore, onNavigate: (String) -> Unit, players: Boolean = false) {
    Icon(Icons.Rounded.Search, if (players) "搜索达人" else "搜索",
        Modifier.size(48.dp).clickable(role = Role.Button) {
            store.beginSearch(players)
            onNavigate(AppRoutes.P10)
        }.padding(11.dp), tint = AppColors.InkPrimary)
}

@Composable
fun HomeTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit, homeList: LazyListState) {
    StoreCatalog(store, onNavigate, homeList, home = true)
}

@Composable
fun CategoryTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    StoreCatalog(store, onNavigate, rememberLazyListState(), home = false)
}

@Composable
private fun StoreCatalog(
    store: AppLiveStore, onNavigate: (String) -> Unit, list: LazyListState, home: Boolean
) {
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

    var categoryPrice by rememberSaveable { mutableStateOf("不限") }
    val grid = if (home) store.homeGridMode else store.t2GridMode
    val game = if (home) store.homeGameFilter else store.t2Game
    val platform = if (home) store.homePlatformFilter else store.t2PlatformFilter
    val price = if (home) store.homePriceFilter else categoryPrice
    val sort = if (home) store.homeSortMode else store.t2SortMode
    val services = store.services.toList()
    val products = remember(services, game, platform, price, sort) {
        filterAndSortServices(services.filter { it.onSale }, game, platform, price, sort)
    }
    val motion = rememberResultMotion(game, platform, price, sort, grid)

    fun changeCategory(next: String) {
        if (home) store.homeGameFilter = next else {
            store.t2Game = next
            scope.launch { list.scrollToItem(0) }
        }
    }
    fun changeSort(next: ServiceSortMode) {
        if (home) store.homeSortMode = next else store.t2SortMode = next
    }
    fun changePlatform(next: String) {
        if (home) store.homePlatformFilter = next else store.t2PlatformFilter = next
    }
    fun changePrice(next: String) {
        if (home) store.homePriceFilter = next else categoryPrice = next
    }

    val slides = if (home) remember(store.banners, services) {
        val configured = store.banners.filter { it.imageUrl.isNotBlank() }
            .map { StoreSlide(it.title, it.imageUrl, it.productId) }
        val linked = configured.mapTo(mutableSetOf()) { it.productId }
        val featured = services.asSequence()
            .filter { it.hot && it.onSale && it.imageUrl.isNotBlank() && it.id !in linked }
            .distinctBy { it.id }.take(4).map { it.slide() }.toList()
        if (configured.isEmpty() && featured.size < 2) emptyList() else configured + featured
    } else remember(products, store.showT2Recommendations) {
        if (!store.showT2Recommendations) emptyList()
        else products.asSequence().filter { it.imageUrl.isNotBlank() }.take(4).map { it.slide() }.toList()
    }

    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        if (home) {
            val club = store.clubProfile.name.ifBlank {
                if (store.demo) store.entryConfig.officialDemoCardTitle else "俱乐部"
            }
            StoreHeader(club, logoUrl = store.clubProfile.logoUrl, onTitle = { onNavigate(AppRoutes.P07) }) {
                SearchButton(store, onNavigate)
                Icon(Icons.Outlined.Notifications, "通知",
                    Modifier.size(48.dp).clickable(role = Role.Button) { onNavigate(AppRoutes.P23) }
                        .padding(12.dp), tint = AppColors.InkPrimary)
            }
        } else {
            StoreHeader("分类") {
                Text(if (store.demo) "加入门店" else "切换门店", fontSize = 14.sp, color = AppColors.InkPrimary,
                    modifier = Modifier.clickable { onNavigate(if (store.demo) AppRoutes.P05 else AppRoutes.P06) }
                        .padding(10.dp))
                Text("价目表", fontSize = 14.sp, color = AppColors.InkPrimary,
                    modifier = Modifier.clickable { onNavigate(AppRoutes.P09) }.padding(12.dp))
                SearchButton(store, onNavigate)
            }
            StoreTabs(store.categories, game, ::changeCategory)
        }
        StoreRefreshBox(store.catalogLoading || openingPromotion, { store.refresh() }, Modifier.weight(1f),
            loadingAt = if (openingPromotion || services.isEmpty()) Alignment.Center else Alignment.TopCenter) {
            LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                item(key = "storeHighlights") {
                    Column {
                        if (slides.isNotEmpty()) {
                            if (!home) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("推荐", color = AppColors.InkPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f))
                                Icon(Icons.Rounded.Close, "收起推荐",
                                    Modifier.size(44.dp).clickable { store.showT2Recommendations = false }
                                        .padding(13.dp), tint = AppColors.InkMuted)
                            }
                            key(slides) {
                                StoreCarousel(slides, list) { slide ->
                                    if (home) openPromotion(slide.productId) else slide.product?.let(::openProduct)
                                }
                            }
                        }
                        if (home) {
                            StoreShortcuts(store, onNavigate, ::openPromotion)
                            HomeNotice(store, list, onNavigate)
                        }
                    }
                }
                item(key = "catalogFilters") {
                    Column {
                        if (home) StoreTabs(store.categories, game, ::changeCategory)
                        StoreFilters(sort, platform, price, grid, ::changeSort, ::changePlatform, ::changePrice) {
                            if (home) store.homeGridMode = it else store.t2GridMode = it
                        }
                    }
                }
                if (!store.catalogLoading && (store.catalogFailed || products.isEmpty())) item(key = "catalogState") {
                    when {
                        store.catalogFailed -> EmptyResult("商品未能更新", action = "重试") { store.refreshCatalog() }
                        services.none { it.onSale } -> EmptyResult("暂无在售商品", action = "刷新") { store.refreshCatalog() }
                        else -> EmptyResult("没有符合条件的商品", action = "重置筛选") {
                            changeCategory("全部")
                            changePlatform("全部端")
                            changePrice("不限")
                            changeSort(ServiceSortMode.RECOMMEND)
                        }
                    }
                }
                storeProductRows(products, store.likedServices, grid, motion, open = ::openProduct)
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
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 164.dp)
                .aspectRatio(2.65f).clip(RoundedCornerShape(16.dp)),
            pageSpacing = 12.dp,
            userScrollEnabled = looping
        ) { page ->
            val slide = slides[page % slides.size]
            val product = slide.product
            val action = if (slide.productId.isBlank()) Modifier else Modifier.clickable(role = Role.Button) { onOpen(slide) }
            if (product == null) {
                StoreArtwork(slide.imageUrl, Modifier.fillMaxSize().then(action), slide.title, size = 960)
            } else {
                Row(Modifier.fillMaxSize().then(action), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    StoreArtwork(slide.imageUrl, Modifier.fillMaxHeight().aspectRatio(1.08f)
                        .clip(RoundedCornerShape(16.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val meta = listOf(product.platform, product.game).filter(String::isNotBlank).distinct()
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), fontSize = 13.sp, color = AppColors.InkMuted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(slide.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("¥${product.price.toYuan()}", fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, fontSize = 18.sp)
                    }
                }
            }
        }
        if (looping) {
            val selected = pager.currentPage % slides.size
            if (slides.size <= 10) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(slides.size) { page ->
                    val current = page == selected
                    Box(Modifier.size(if (current) 14.dp else 5.dp, 4.dp)
                        .background(if (current) AppColors.Gold else AppColors.InkPrimary.copy(alpha = 0.13f), CircleShape))
                }
            } else Text("${selected + 1} / ${slides.size}", fontSize = 12.sp, color = AppColors.InkMuted)
        }
    }
}

@Composable
private fun StoreShortcuts(store: AppLiveStore, onNavigate: (String) -> Unit, openProduct: (String) -> Unit) {
    if (store.homeShortcuts.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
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
            Column(
                Modifier.weight(1f).clickable(role = Role.Button) {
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
                }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Client3DIcon(icon, AppIconSizes.Shortcut)
                Text(item.title, fontSize = 12.sp, color = AppColors.InkSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    Row(Modifier.fillMaxWidth().clickable {
        store.currentAnnouncementId = notice.id
        onNavigate(AppRoutes.P23_DETAIL)
    }.heightIn(min = 42.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.Campaign, "公告", Modifier.size(18.dp), tint = AppColors.InkPrimary)
        Crossfade(notice.title, modifier = Modifier.weight(1f), animationSpec = tween(300), label = "notice") {
            Text(it, fontSize = 14.sp, color = AppColors.InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = AppColors.InkMuted)
    }
}

@Composable
fun TalentTabScreen(store: AppLiveStore, onNavigate: (String) -> Unit, preparedRows: Int) {
    val filters = remember(store.talents.toList(), store.api.signedIn) {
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
    val motion = rememberResultMotion(store.t3Filter)
    val loading = store.rosterLoading || (following && store.favoritesLoading)
    LaunchedEffect(store.t3Filter) { feedState.scrollToItem(0) }
    var assigningTalent by remember(store) { mutableStateOf<TalentItem?>(null) }
    Box(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        Column(Modifier.fillMaxSize()) {
            StoreHeader("达人") {
                Text(if (store.demo) "加入门店" else "切换门店", color = AppColors.InkPrimary, fontSize = 14.sp,
                    modifier = Modifier.clickable { onNavigate(if (store.demo) AppRoutes.P05 else AppRoutes.P06) }
                        .padding(12.dp))
                SearchButton(store, onNavigate, players = true)
            }
            StoreTabs(filters, store.t3Filter) { store.t3Filter = it }
            StoreRefreshBox(
                refreshing = loading,
                onRefresh = {
                    store.refreshTalents()
                    store.favorites()
                },
                modifier = Modifier.weight(1f),
                loadingAt = if (list.isEmpty()) Alignment.Center else Alignment.TopCenter
            ) {
                LazyColumn(
                    state = feedState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    if (!loading && following && store.favoritesFailed) item {
                        EmptyResult("关注列表未能更新", action = "重试") { store.favorites() }
                    } else if (!loading && list.isEmpty()) item {
                        when {
                            store.rosterFailed -> EmptyResult("达人加载失败", action = "重试") { store.refreshTalents() }
                            following -> EmptyResult(if (store.likedTalents.isEmpty()) "还没有关注达人" else "暂无可见的关注达人",
                                action = "查看全部") { store.t3Filter = "全部" }
                            store.t3Filter != "全部" -> EmptyResult("暂无匹配达人", action = "查看全部") { store.t3Filter = "全部" }
                            else -> EmptyResult("暂无达人", action = "刷新") { store.refreshTalents() }
                        }
                    }
                    items(rowCount, key = { list[it].id }) { idx ->
                        val t = list[idx]
                        val liked = store.likedTalents.contains(t.id)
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
                            },
                            modifier = motion
                        )
                        if (idx < list.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = AppColors.DividerSubtle,
                                modifier = Modifier.padding(start = 114.dp, end = 16.dp)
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
    Row(modifier.fillMaxWidth().clickable(onClick = onOpenProfile).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(16.dp))) {
            if (t.avatarUrl.isBlank()) NicknameAvatar(t.name, 84.dp)
            else StoreArtwork(t.avatarUrl, Modifier.fillMaxSize(), t.name)
            if (t.voiceSec > 0 && t.voiceUrl.isNotBlank()) {
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(min = 30.dp)
                    .background(AppColors.ObsidianOnDark.copy(alpha = 0.83f)).clickable(role = Role.Button, onClick = onToggleVoice),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (playing) "暂停" else "试听", Modifier.size(15.dp), tint = AppColors.Gold)
                    Text(if (playing) "播放中" else "${t.voiceSec}秒", fontSize = 12.sp, color = Color.White)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(t.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (t.verified) TwitterBlueVerifiedBadge(size = 15.dp)
                }
                Text(if (t.assignable) "在线可约" else t.status, fontSize = 12.sp,
                    color = if (t.assignable) AppColors.EmeraldText else AppColors.InkMuted)
            }
            val meta = listOf(t.badgeTier, t.tier, t.specialty).filter(String::isNotBlank).distinct()
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), fontSize = 13.sp, color = AppColors.InkSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (t.bio.isNotBlank()) Text(t.bio, fontSize = 13.sp, color = AppColors.InkMuted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val orders = t.orders.let { if (it.isBlank() || it.endsWith("单")) it else "${it}单" }
                Text(listOf(t.designationLabel, orders).filter(String::isNotBlank).joinToString(" · "),
                    fontSize = 12.sp, color = AppColors.InkSecondary, modifier = Modifier.weight(1f))
                HeartParticleBurstButton(liked = liked, iconSize = 20.dp, onToggle = onToggleLike)
                if (t.assignable) Text("指定", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Gold,
                    modifier = Modifier.clip(CircleShape).background(AppColors.ObsidianOnDark)
                        .clickable(role = Role.Button, onClick = onAssign).padding(horizontal = 15.dp, vertical = 7.dp))
            }
        }
    }
}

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
        StoreHeader(if (unread > 0) "消息（$unread）" else "消息") {
            if (signedIn && unread > 0) Text("全部已读", fontSize = 14.sp, color = AppColors.InkPrimary,
                modifier = Modifier.clickable {
                    store.showConfirm("将本店所有会话标为已读？", "包括筛选外的会话。", confirmText = "全部已读") {
                        store.markAllRead()
                    }
                }.padding(12.dp))
        }
        if (signedIn) {
            StoreSearchField(query, { query = it.take(64) }, "搜会话、消息或订单号",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            StoreTabs(listOf("全部", "未读", "订单群", "客服", "私聊"), tab) { tab = it }
        }
        StoreRefreshBox(
            refreshing = signedIn && store.inboxLoading,
            onRefresh = { if (signedIn) store.inbox() else store.refreshCatalog() },
            modifier = Modifier.weight(1f),
            loadingAt = if (chats.isEmpty()) Alignment.Center else Alignment.TopCenter
        ) {
            LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (term.isEmpty() && tab == "全部") item(key = "msg_official") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                        MessageShortcut(Client3DIconType.MSG_CS, "售前客服",
                            chats.any { it.channel == "PRESALE" && !it.closed && it.unreadCount > 0 }) {
                            store.chatTarget = ChatTarget.Presale
                            onNavigate(AppRoutes.P22)
                        }
                        MessageShortcut(Client3DIconType.MSG_GUARD, "售后客服",
                            chats.any { it.channel == "AFTERSALE" && !it.closed && it.unreadCount > 0 }) {
                            store.chatTarget = ChatTarget.Aftersale
                            onNavigate(AppRoutes.P22)
                        }
                        MessageShortcut(Client3DIconType.MSG_NOTICE, "公告", false) { onNavigate(AppRoutes.P23) }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle,
                        modifier = Modifier.padding(horizontal = 16.dp))
                }

                if (!signedIn) item {
                    EmptyResult("登录后查看本店会话", action = "登录") { onNavigate(AppRoutes.P03) }
                } else {
                    if (store.inboxFailed && !store.inboxLoading) item {
                        EmptyResult("会话未能更新", action = "重试") { store.inbox() }
                    }
                    if (results.isEmpty() && !store.inboxFailed && !store.inboxLoading) item {
                        when {
                            term.isNotEmpty() || tab != "全部" -> EmptyResult(
                                if (tab == "未读" && term.isEmpty()) "没有未读消息" else "暂无匹配会话", action = "查看全部"
                            ) { query = ""; tab = "全部" }
                            else -> EmptyResult("暂无会话", action = "咨询售前") {
                                store.chatTarget = ChatTarget.Presale
                                onNavigate(AppRoutes.P22)
                            }
                        }
                    }
                    items(results, key = { it.id }) { c ->
                        Row(motion.fillMaxWidth().clickable {
                            store.chatTarget = ChatTarget.Existing(c.id.toLong(), c.name)
                            onNavigate(AppRoutes.P22)
                        }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            when (c.channel) {
                                "PRESALE" -> Client3DIcon(Client3DIconType.MSG_CS, 44.dp)
                                "AFTERSALE" -> Client3DIcon(Client3DIconType.MSG_GUARD, 44.dp)
                                "ORDER" -> Client3DIcon(Client3DIconType.ORDER, 44.dp)
                                else -> if (c.avatarUrl.isBlank()) NicknameAvatar(c.name, 44.dp, Modifier.clip(CircleShape))
                                else StoreArtwork(c.avatarUrl, Modifier.size(44.dp).clip(CircleShape), c.name)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(c.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(c.time, fontSize = 12.sp, color = AppColors.InkMuted)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val prefix = when {
                                        c.closed && c.channel == "ORDER" -> "已归档 · "
                                        c.closed -> "已结束 · "
                                        c.channel == "ORDER" && c.orderId.isNotBlank() -> "订单 ${c.orderId.takeLast(6)} · "
                                        else -> ""
                                    }
                                    Text(prefix + c.preview.ifBlank { "暂无消息" }, fontSize = 14.sp,
                                        color = if (c.unreadCount > 0) AppColors.InkPrimary else AppColors.InkMuted,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                    if (c.unreadCount > 0) Text(if (c.unreadCount > 99) "99+" else c.unreadCount.toString(),
                                        fontSize = 12.sp, color = Color.White,
                                        modifier = Modifier.background(AppColors.Crimson, IosShapes.Pill).padding(horizontal = 7.dp, vertical = 2.dp))
                                }
                            }
                        }
                        HorizontalDivider(color = AppColors.DividerSubtle, modifier = Modifier.padding(start = 72.dp, end = 16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.MessageShortcut(
    icon: Client3DIconType,
    title: String,
    unread: Boolean,
    onClick: () -> Unit
) {
    Column(Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            Client3DIcon(icon, AppIconSizes.Shortcut)
            if (unread) Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(AppColors.Crimson, CircleShape))
        }
        Text(title, fontSize = 13.sp, color = AppColors.InkPrimary)
    }
}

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
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { merchantEntry = "" }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        StoreHeader("我的") {
            Row(Modifier.clickable(role = Role.Button) {
                if (store.api.signedIn) store.showRoleSwitcherSheet = true else onNavigate(AppRoutes.P03)
            }.padding(horizontal = 10.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(store.accountRole.label, color = AppColors.InkPrimary, fontSize = 14.sp)
                Icon(Icons.Rounded.SwapHoriz, "切换身份与工作台", Modifier.size(18.dp), tint = AppColors.InkPrimary)
            }
            Box(Modifier.size(48.dp).clickable(onClickLabel = "设置", role = Role.Button) { onNavigate(AppRoutes.P28) },
                contentAlignment = Alignment.Center) {
                Client3DIcon(Client3DIconType.SETTINGS, AppIconSizes.TopBar)
            }
        }

        StoreRefreshBox(
            refreshing = refreshing,
            onRefresh = { store.refresh() },
            modifier = Modifier.weight(1f),
            loadingAt = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppColors.BgCanvas)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(AppRoutes.P26) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (u.avatarUrl.isBlank()) NicknameAvatar(u.nick.ifBlank { "用户" }, 64.dp, Modifier.clip(CircleShape))
                    else StoreArtwork(u.avatarUrl, Modifier.size(64.dp).clip(CircleShape), "个人头像")
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (store.api.signedIn) u.nick else "点击登录", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                            if(store.level>0) NobleInlineRibbonBadge(level = store.level, text = "Lv.${store.level}")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PrettyIdBadge(store)
                            Text(
                                store.clubProfile.name,
                                modifier = Modifier.clickable { onNavigate(AppRoutes.P07) },
                                fontSize = 12.sp,
                                color = AppColors.InkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (store.api.signedIn) Text("个人主页 ›", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = AppColors.InkMuted)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    listOf(
                        Triple(if (store.cartReady) store.cart.sumOf { it.qty }.toString() else "—","购物车",AppRoutes.P12),
                        Triple(if (store.savedProductsFailed || store.favoritesFailed || store.savedProductsLoading || store.favoritesLoading) "—" else (store.likedTalents.size + store.likedServices.size).toString(),
                            "收藏与关注",AppRoutes.P26_FAV),
                        Triple(if (store.ordersFailed || store.ordersLoading) "—" else store.orders.size.toString(),"近期订单",AppRoutes.P17),
                        Triple(store.points.toString(),"成长值",AppRoutes.P25_VIP)
                    ).forEach { (num, lbl, dest) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    if (dest == AppRoutes.P17) store.p17Tab = "全部"
                                    onNavigate(dest)
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            Text(if (store.api.signedIn) num else "—", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                            Text(lbl, fontSize = 12.sp, color = AppColors.InkSecondary, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }

                if (store.api.signedIn) NobleVipBannerCard(
                    currentLevel = store.level,
                    currentExp = store.points,
                    nextLevelExp = store.nextLevel.coerceAtLeast(1),
                    modifier = Modifier
                        .padding(horizontal = 16.dp),
                    onClick = { onNavigate(AppRoutes.P25_VIP) }
                )

                Spacer(Modifier.height(18.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("我的订单", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                        Text(
                            "全部订单 ›",
                            fontSize = 12.sp,
                            color = AppColors.InkMuted,
                            modifier = Modifier
                                .clickable {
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
                            val count = store.orders.count { it.inTab(tab) }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        store.p17Tab = tab
                                        onNavigate(AppRoutes.P17)
                                    }
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                    Client3DIcon(ico, AppIconSizes.Shortcut)
                                    if (count > 0 && tab != "已完成") {
                                        Text(if (count > 99) "99+" else count.toString(),
                                            color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                            modifier = Modifier.align(Alignment.TopEnd)
                                                .background(AppColors.Crimson, IosShapes.Pill).padding(horizontal = 5.dp))
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = AppColors.InkSecondary)
                            }
                        }
                    }
                    val pending = store.orders.firstOrNull { it.status == "待支付" || it.status == "待验收" }
                        ?: store.orders.firstOrNull { it.status == "进行中" }
                    if (store.ordersFailed) {
                        Text("订单未更新，点击重试", color = AppColors.InkPrimary, fontSize = 14.sp,
                            modifier = Modifier.fillMaxWidth().clickable { store.loadOrders() }.padding(vertical = 12.dp))
                    } else if (pending != null) {
                        HorizontalDivider(color = AppColors.DividerSubtle, modifier = Modifier.padding(top = 12.dp))
                        Row(Modifier.fillMaxWidth().clickable {
                            store.p17Tab = pending.status
                            store.orderFocus = pending.id
                            onNavigate(AppRoutes.P17)
                        }.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(pending.title, color = AppColors.InkPrimary, fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOf(pending.sku, "¥${pending.amount.toYuan()}").filter(String::isNotBlank).joinToString(" · "),
                                    fontSize = 13.sp, color = AppColors.InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${pending.progress} ›", color = AppColors.InkPrimary, fontSize = 14.sp)
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = AppColors.DividerSubtle,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Text("常用工具", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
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
                                    .clickable {
                                        if (lbl == "在线客服") store.chatTarget = ChatTarget.Presale
                                        onNavigate(dest)
                                    }
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                    Client3DIcon(ico, AppIconSizes.Shortcut)
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = AppColors.InkSecondary)
                            }
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = AppColors.DividerSubtle,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    SettingRowItem(
                        title = "价目表",
                        leading = { Client3DIcon(Client3DIconType.PRICING_TAG, AppIconSizes.RowLeading) },
                        trailingText = "${store.services.size}项",
                        onClick = { onNavigate(AppRoutes.P09) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    if (merchantEntry.isNotBlank()) {
                        SettingRowItem(merchantEntry, onClick = { onNavigate(AppRoutes.M0) })
                        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    }
                    SettingRowItem(
                        title = "帮助与反馈",
                        leading = { Client3DIcon(Client3DIconType.FEEDBACK, AppIconSizes.RowLeading) },
                        onClick = { onNavigate(AppRoutes.P28_FB) }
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
