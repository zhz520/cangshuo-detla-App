package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppBottomSheet
import cn.zhanxingge.club.core.designsystem.components.EmptyResult
import cn.zhanxingge.club.core.designsystem.components.SearchPillField
import androidx.compose.ui.platform.LocalFocusManager
import cn.zhanxingge.club.core.designsystem.components.AppIconSizes
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.CompactOrderButton
import cn.zhanxingge.club.core.designsystem.components.ElasticNumberTicker
import cn.zhanxingge.club.core.designsystem.components.ElasticQuantityStepper
import cn.zhanxingge.club.core.designsystem.components.FocusBlockPressCard
import cn.zhanxingge.club.core.designsystem.components.FocusExpandEntrance
import cn.zhanxingge.club.core.designsystem.components.GridListMorphToggle
import cn.zhanxingge.club.core.designsystem.components.InlineRegionSkeleton
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.OnDemandRefreshBox
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.ServiceFilterSortBar
import cn.zhanxingge.club.core.designsystem.components.serviceMorphRows
import cn.zhanxingge.club.core.designsystem.components.rememberProductLimit
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SoftTextArea
import cn.zhanxingge.club.core.designsystem.components.SoftTextField
import cn.zhanxingge.club.core.designsystem.components.SpringStarRating
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.components.UserAvatar
import cn.zhanxingge.club.core.designsystem.components.filterAndSortServices
import cn.zhanxingge.club.core.designsystem.components.pagerParallax
import cn.zhanxingge.club.core.designsystem.components.parallaxHeader
import cn.zhanxingge.club.core.designsystem.components.scrollReveal
import cn.zhanxingge.club.core.designsystem.components.tactileClickable
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AccountRole
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.CartItem
import cn.zhanxingge.club.core.model.ChatMessage
import cn.zhanxingge.club.core.model.CheckoutDraft
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.OrderItem
import cn.zhanxingge.club.core.model.RankingSnapshot
import cn.zhanxingge.club.core.designsystem.components.ChoiceStrip
import cn.zhanxingge.club.core.model.ServiceItem
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.model.toYuan
import cn.zhanxingge.club.core.network.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.zhanxingge.club.core.network.WeChatCashier.Phase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* ==================== P09 一页价目表（全量真实商品 + 多维筛选排序 + 网格/列表重排） ==================== */
@Composable
fun PriceSheetScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val games = store.categories
    var showSkus by remember(store) { mutableStateOf(true) }
    var revision by remember(store) { mutableIntStateOf(0) }
    var prices by remember(store) { mutableStateOf<List<SheetPrice>?>(null) }
    var failed by remember(store) { mutableStateOf(false) }
    var pending by remember(store) { mutableStateOf<ServiceItem?>(null) }
    LaunchedEffect(store, revision) {
        prices = null
        failed = false
        store.request { prices = store.api.priceSheet() }
        failed = prices == null
    }
    val products = store.services.toList()
    val options = remember(showSkus, products, prices) {
        if (!showSkus) products else {
            val byId = products.associateBy { it.id }
            // The price sheet is authoritative. A slow catalog only delays filter metadata and thumbnails.
            prices.orEmpty().map { line ->
                val product = byId[line.productId]
                ServiceItem(id = line.productId, game = product?.game.orEmpty(), tag = product?.tag.orEmpty(),
                    title = line.title, desc = line.name, price = line.cents, skuId = line.skuId, unit = line.unit,
                    platform = product?.platform.orEmpty(), salesCount = product?.salesCount ?: 0,
                    image = product?.image ?: ImageKey.HERO_OFFICIAL, imageUrl = product?.imageUrl.orEmpty())
            }
        }
    }
    var priceBracket by remember { mutableStateOf("不限") }
    val list = remember(
        options,
        store.p09Game,
        store.p09PlatformFilter,
        priceBracket,
        store.p09SortMode
    ) {
        filterAndSortServices(
            all = options.filter { it.onSale },
            category = store.p09Game,
            platform = store.p09PlatformFilter,
            priceBracket = priceBracket,
            sortMode = store.p09SortMode
        )
    }
    val productLimit = rememberProductLimit(list)
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(store, pending) {
        val selected = pending ?: return@LaunchedEffect
        try {
            store.request {
                when (store.api.get(API + "checkout/${selected.skuId}").str("purchaseMode")) {
                    "NORMAL" -> {
                        store.checkout = CheckoutDraft(selected.title, selected.desc, selected.image, selected.price,
                            talentName = "系统派单", imageUrl = selected.imageUrl, skuId = selected.skuId)
                        onNavigate(AppRoutes.P13)
                    }
                    "CONSULT" -> {
                        store.chatTarget = ChatTarget.Presale
                        store.contactCard = "productId" to selected.id.toLong()
                        onNavigate(AppRoutes.P22)
                    }
                    else -> store.showToast("此规格暂停接单", ToastTone.WARN)
                }
            }
        } finally { pending = null }
    }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar(
            title = "一页价目表",
            onBack = onBack,
            trailing = {
                Text(if (showSkus) "商品浏览" else "规格报价", fontSize = 14.sp, color = AppColors.VoiceBlue,
                    modifier = Modifier.clickable(enabled = pending == null) { showSkus = !showSkus }.padding(8.dp))
            }
        )
        SlidingUnderlineTabs(games, store.p09Game, { store.p09Game = it }, showBottomDivider = true)
        ServiceFilterSortBar(
            sortMode = store.p09SortMode,
            onSortChange = { store.p09SortMode = it },
            platform = store.p09PlatformFilter,
            onPlatformChange = { store.p09PlatformFilter = it },
            priceBracket = priceBracket,
            onPriceBracketChange = { priceBracket = it },
            resultCount = list.size,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            trailing = { if (!showSkus) GridListMorphToggle(isGrid = store.p09GridMode, onToggle = { store.p09GridMode = it }) }
        )
        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; revision++; store.refresh(); delay(680); refreshing = false } },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                if (store.storefrontFailed) item(key = "retry_store") {
                    Text("门店信息加载失败，点击重试", color = AppColors.VoiceBlue,
                        modifier = Modifier.clickable { store.refreshStorefront() }.padding(vertical = 10.dp))
                }
                if (store.clubProfile.hours.isNotBlank()) item(key = "hours") {
                    Text("营业时间  ${store.clubProfile.hours}", fontSize = 14.sp, color = AppColors.InkSecondary)
                }
                if (store.clubProfile.priceListUrl.isNotBlank()) item(key = "poster") {
                    StorePricePoster(store, store.clubProfile.priceListUrl)
                }
                if (showSkus && prices == null) {
                    item(key = "prices_status") {
                        Text(if (failed) "规格报价加载失败，点击重试" else "正在读取规格报价…",
                            color = AppColors.InkSecondary, modifier = Modifier.clickable(enabled = failed) { revision++ }.padding(vertical = 10.dp))
                    }
                } else if (showSkus && list.isNotEmpty()) {
                    items(list, key = { it.skuId }) { sku ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = pending == null) { pending = sku }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(sku.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text(sku.desc, color = AppColors.InkMuted, fontSize = 13.sp)
                            }
                            Text(if (pending?.skuId == sku.skuId) "核对中…" else "¥${sku.price.toYuan()}/${sku.unit}",
                                color = AppColors.Crimson, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else if (list.isNotEmpty()) {
                    serviceMorphRows(
                        savedIds = store.likedServices,
                        services = list,
                        limit = productLimit,
                        isGrid = store.p09GridMode,
                        onServiceClick = { s ->
                            store.currentProductId = s.id
                            store.p11BasePrice = s.price
                            onNavigate(AppRoutes.P11)
                        },
                        onSwipeToggle = { store.p09GridMode = it }
                    )
                } else {
                    item(key = "p09_empty") {
                        EmptyResult("没有匹配的商品", action = "重置筛选") {
                            store.p09Game = "全部"
                            store.p09PlatformFilter = "全部端"
                            store.p09SortMode = cn.zhanxingge.club.core.model.ServiceSortMode.RECOMMEND
                            priceBracket = "不限"
                        }
                    }
                }
            }
        }
    }
}

/* ==================== P11 商品详情（无整体放大动效 · 真实商品海报 · 规格选择） ==================== */
@Composable
fun ProductDetailScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val id = store.currentProductId
    LaunchedEffect(store, id) { store.product(id) }
    val prod = store.savedPreview?.takeIf { it.id == id }
    val detail = store.detail?.takeIf { it.id == id }
    if (prod == null || detail == null) {
        Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
            AppTopBar("服务详情", onBack = onBack)
            if (store.productFailed) EmptyResult("商品暂不可用", action = "重新加载") { store.product(id) }
            else InlineRegionSkeleton(count = 3, modifier = Modifier.padding(16.dp))
        }
        return
    }
    val gallery = detail.photos
    val pagerState = if (gallery.size > 1) rememberPagerState { gallery.size } else null
    val skus = detail.skus
    val activeSku = skus.firstOrNull { it.id == store.p11SkuId } ?: skus.first()
    val assigned = store.designatedTalent
    val compatible = assigned == null || (assigned.assignable && assigned.game == prod.game)
    val skuId = activeSku.id
    var purchaseMode by remember(store, skuId) { mutableStateOf("") }
    var retry by remember(store, skuId) { mutableIntStateOf(0) }
    LaunchedEffect(store, skuId, retry) {
        purchaseMode = ""
        store.request { purchaseMode = store.api.get(API + "checkout/$skuId").str("purchaseMode") }
        if (purchaseMode.isBlank()) purchaseMode = "FAILED"
    }
    fun support() {
        store.chatTarget=ChatTarget.Presale;store.contactCard="productId" to prod.id.toLong()
        onNavigate(AppRoutes.P22)
    }
    val extras = detail.extras.filter { it.id in store.p11Addons }
    val addonTotal = extras.sumOf { it.cents }
    val total = activeSku.cents + addonTotal
    val liked = store.likedServices.contains(prod.id)
    fun toggleFavorite() {
        if (store.api.signedIn) store.setProductFavorite(prod.id, !liked)
        else onNavigate(AppRoutes.P03)
    }
    var csTrigger by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(title = "服务详情", onBack = onBack, trailing = {
            if (store.api.signedIn) Text("购物车" + store.cart.sumOf { it.qty }.takeIf { it > 0 }?.let { " ($it)" }.orEmpty(),
                color = AppColors.VoiceBlue, fontSize = 14.sp,
                modifier = Modifier.clickable { onNavigate(AppRoutes.P12) }.padding(vertical = 10.dp))
        })
        Column(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (gallery.isNotEmpty()) Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 6.dp, bottom = 2.dp)
                    .height(220.dp)
                    .clip(IosRoundedShape(12.dp))
            ) {
                // 只有一张封面时直接展示，不在进场动画中创建并测量横向懒列表。
                if (pagerState == null) {
                    AppImage(prod.image, prod.title, Modifier.fillMaxSize(), imageUrl = gallery.firstOrNull())
                } else {
                    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                        AppImage(prod.image, prod.title, Modifier.fillMaxSize(), imageUrl = gallery.getOrNull(page))
                    }
                }
                if (gallery.size > 1) Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .clip(IosRoundedShape(999.dp))
                            .background(Color(0x9914161A))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("${(pagerState?.currentPage ?: 0) + 1}/${gallery.size}", fontSize = 11.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }

                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                            ElasticNumberTicker("¥${total.toYuan()}", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                            Text(prod.salesLabel, fontSize = 12.sp, color = AppColors.InkMuted)
                        }
                        Text(prod.title, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold,
                            color = AppColors.InkPrimary, modifier = Modifier.padding(top = 8.dp))
                        val meta = listOf(prod.game, prod.platform).filter(String::isNotBlank).distinct().joinToString(" · ")
                        if (meta.isNotEmpty()) Text(meta, color = AppColors.VoiceBlue, fontSize = 13.sp,
                            modifier = Modifier.padding(top = 6.dp))
                        if (prod.desc.isNotBlank()) Text(prod.desc, fontSize = 14.sp, lineHeight = 22.sp,
                            color = AppColors.InkSecondary, modifier = Modifier.padding(top = 10.dp))
                        if (assigned != null) Text("指定 ${assigned.name} · ${assigned.designationLabel}，以结算页报价为准",
                            fontSize = 14.sp, color = AppColors.VoiceBlue, modifier = Modifier.padding(top = 8.dp))
                        if (store.demo) Text(store.simulation, color = AppColors.Crimson, fontSize = 13.sp,
                            modifier = Modifier.padding(top = 8.dp))
                    }

                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)

                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("服务规格", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary,
                                modifier = Modifier.weight(1f))
                            if (skus.size > 1) Text("共 ${skus.size} 种", fontSize = 13.sp, color = AppColors.InkMuted)
                        }
                        skus.forEach { sku ->
                            val on = activeSku.id == sku.id
                            val diff = sku.cents - activeSku.cents
                            val shape = IosRoundedShape(12.dp)
                            Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(shape)
                                .background(if (on) AppColors.TintBlue else AppColors.BgCanvas)
                                .border(1.dp, if (on) AppColors.VoiceBlue else AppColors.BorderHairline, shape)
                                .selectable(selected = on, role = Role.RadioButton) {
                                    store.p11SkuId = sku.id
                                    store.p11SkuName = sku.name
                                    store.p11BasePrice = sku.cents
                                }.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(sku.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary)
                                    val hint = when {
                                        on -> "已选择"
                                        diff == 0L -> "与所选同价"
                                        diff > 0 -> "比所选多 ¥${diff.toYuan()}"
                                        else -> "比所选少 ¥${(-diff).toYuan()}"
                                    }
                                    if (skus.size > 1) Text(hint, fontSize = 12.sp,
                                        color = if (on) AppColors.VoiceBlue else AppColors.InkMuted)
                                }
                                Text("¥${sku.cents.toYuan()}" + sku.unit.takeIf(String::isNotBlank)?.let { "/$it" }.orEmpty(),
                                    fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                            }
                        }
                    }

                    if (detail.extras.isNotEmpty()) Column {
                        Text("加购增值服务",fontSize=15.sp,fontWeight=FontWeight.Bold)
                        detail.extras.forEachIndexed { idx, addon ->
                            val label=addon.name
                            val fee=addon.id
                            if (idx > 0) Spacer(Modifier.height(8.dp))
                            val checked = store.p11Addons.contains(fee)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(IosRoundedShape(10.dp))
                                    .background(if (checked) AppColors.TintBlue else AppColors.BgCanvas)
                                    .tactileClickable(shape = IosRoundedShape(10.dp)) {
                                        if (checked) store.p11Addons.remove(fee) else store.p11Addons.add(fee)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("$label (+¥${(addon.cents).toYuan()})", fontSize = 14.sp, fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal, color = AppColors.InkPrimary)
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(IosRoundedShape(6.dp))
                                        .background(if (checked) AppColors.Obsidian else AppColors.BgCanvas)
                                        .border(1.2.dp, if (checked) AppColors.Obsidian else Color(0xFFCBD2DC), IosRoundedShape(6.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (checked) Icon(Icons.Rounded.Check, null, tint = if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    PublishedReviews(store,"products",prod.id)
                }
            }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val extra = if (extras.isEmpty()) "" else " + 增值 ¥${addonTotal.toYuan()}"
            Text(activeSku.name + extra, fontSize = 13.sp, color = AppColors.InkSecondary,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text((if (assigned != null) "商品小计" else "合计") + " ¥${total.toYuan()}", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AppColors.Crimson)
        }
        HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgCanvas)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).clickable(
                    enabled = !store.savedProductsLoading,
                    role = Role.Button,
                    onClickLabel = when {
                        !store.api.signedIn -> "登录后收藏"
                        store.savedProductsFailed -> "重新同步收藏"
                        liked -> "取消收藏"
                        else -> "收藏商品"
                    },
                    onClick = ::toggleFavorite
                )
            ) {
                Client3DIcon(if (liked) Client3DIconType.FAV else Client3DIconType.FAV_OFF, AppIconSizes.RowLeading)
                Text(when {
                    store.savedProductsFailed -> "重试"
                    store.savedProductsLoading -> "同步中"
                    liked -> "已收藏"
                    else -> "收藏"
                }, fontSize = 10.5.sp, color = AppColors.InkSecondary)
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .widthIn(min = 44.dp)
                    .clickable(role = Role.Button, onClickLabel = "咨询该商品") {
                        csTrigger += 1
                        support()
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Client3DIcon(Client3DIconType.PRESALE, AppIconSizes.RowLeading, trigger = csTrigger)
                Spacer(Modifier.height(3.dp))
                Text("客服", fontSize = 10.5.sp, color = AppColors.InkSecondary)
            }
            when(purchaseMode) {
                "FAILED" -> Text("核对失败，重试", color = AppColors.VoiceBlue,
                    modifier = Modifier.weight(1f).clickable { retry++ }.padding(vertical = 12.dp))
                "NORMAL" -> {
                    if (assigned == null) OutlineButton("加入购物车", modifier = Modifier.weight(1f), onClick = {
                        if (!store.api.signedIn) onNavigate(AppRoutes.P03)
                        else store.putCart(skuId.toString(), 1, extras.map { it.id })
                    })
                    if (!compatible) OutlineButton("请重新选择服务", modifier = Modifier.weight(1f), onClick = onBack)
                    else PrimaryButton(if (assigned == null) "立即下单" else "指定下单", pill = true,
                        modifier = Modifier.weight(1.15f), onClick = {
                            store.checkout = CheckoutDraft(prod.title, activeSku.name, prod.image, total,
                                talentName = assigned?.name ?: "系统派单", playerId = assigned?.id?.toLong(),
                                imageUrl = prod.imageUrl, skuId = skuId, extras = extras.map { it.id })
                            onNavigate(AppRoutes.P13)
                        })
                }
                "CONSULT" -> PrimaryButton("联系售前客服下单",modifier=Modifier.weight(1f),onClick={support()})
                "PAUSED" -> Text("暂停接单",modifier=Modifier.weight(1f),color=AppColors.InkMuted,textAlign=TextAlign.Center)
                else -> Text("正在核对商品状态", modifier = Modifier.weight(1f), color=AppColors.InkMuted)
            }
        }
    }
}

/* ==================== P12 购物车（清空二次确认） ==================== */
@Composable
fun CartScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val rows = store.cart.toList()
    val ready = store.cartReady
    val selected = rows.filter { it.checked }
    val total = selected.sumOf { it.price * it.qty }
    val invalid = selected.any { store.cartDetails[it.uid]?.flag("available") != true }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = if (ready) "购物车 (${rows.size})" else "购物车",
            onBack = onBack,
            grayBg = true,
            trailing = {
                if (ready && rows.isNotEmpty()) Text("清空", fontSize = 14.sp, color = AppColors.Crimson,
                    modifier = Modifier.clickable {
                        store.showConfirm("确认清空购物车？", "将移除本店购物车内的 ${rows.size} 项服务。",
                            confirmText = "确认清空", danger = true) { store.clearCart(rows) }
                    }.padding(10.dp))
            }
        )
        OnDemandRefreshBox(isRefreshing = store.cartLoading && rows.isNotEmpty(), onRefresh = { store.loadCart() },
            modifier = Modifier.weight(1f)) {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            if (store.cartLoading && rows.isEmpty()) {
                item { InlineRegionSkeleton(count = 3) }
            } else if (store.cartError.isNotBlank()) {
                item { EmptyResult(store.cartError, action = "重新加载") { store.loadCart() } }
            } else if (rows.isEmpty() && ready) {
                item(key = "empty") {
                    EmptyResult("购物车还没有商品", action = "去选服务") { onNavigate(AppRoutes.T2) }
                }
            }
            items(rows, key = { it.uid }) { item ->
                val available = store.cartDetails[item.uid]?.flag("available") == true
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(IosRoundedShape(6.dp))
                                .background(if (item.checked) AppColors.Obsidian else AppColors.BgCanvas)
                                .border(1.5.dp, if (item.checked) AppColors.Obsidian else Color(0xFFCBD2DC), IosRoundedShape(6.dp))
                                .selectable(selected = item.checked, enabled = ready && available, role = Role.Checkbox) {
                                    val i = store.cart.indexOf(item)
                                    if (i >= 0) store.cart[i] = item.copy(checked = !item.checked)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (item.checked) Icon(Icons.Rounded.Check, null, tint = if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White, modifier = Modifier.size(14.dp))
                        }
                        AppImage(item.image, item.title, imageUrl = item.imageUrl.ifBlank { null }, modifier = Modifier.size(64.dp).clip(IosRoundedShape(8.dp)))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!available) {
                                val consult=store.cartDetails[item.uid]?.str("purchaseMode")=="CONSULT"
                                Text(if(consult)"需联系售前客服" else "暂不可购买",fontSize=12.sp,color=AppColors.Crimson,
                                    modifier=Modifier.clickable(enabled=consult && ready) {
                                        store.chatTarget=ChatTarget.Presale;store.contactCard="productId" to item.serviceId.toLong();onNavigate(AppRoutes.P22)
                                    })
                            }
                            Text(item.sku, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 2.dp))
                            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                ElasticNumberTicker("¥${(item.price * item.qty).toYuan()}", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                                if (ready && available) ElasticQuantityStepper(
                                    quantity = item.qty,
                                    onDecrement = { store.putCart(item.uid, item.qty - 1) },
                                    onIncrement = { store.putCart(item.uid, item.qty + 1) }
                                ) else if (ready) Text("移除", color = AppColors.Crimson, fontSize = 14.sp,
                                    modifier = Modifier.clickable { store.putCart(item.uid, 0) }.padding(8.dp))
                                else Text("× ${item.qty}", color = AppColors.InkMuted)
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                }
            }
        }
        }
        HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val hint = when {
                store.cartWriting -> "正在更新购物车…"
                store.cartLoading -> "正在核对商品…"
                !ready -> "请刷新购物车"
                selected.isEmpty() -> "请选择商品"
                invalid -> "请移除失效商品"
                selected.size > 30 -> "每批最多 30 项"
                else -> ""
            }
            Text(if (ready && !invalid) "合计 ¥${total.toYuan()}" else "合计 —", fontSize = 18.sp,
                fontWeight = FontWeight.Bold, color = AppColors.Crimson, modifier = Modifier.weight(1f))
            if (hint.isNotBlank()) Text(hint, fontSize = 14.sp, color = AppColors.InkMuted)
            else PrimaryButton("去结算 (${selected.size})", compact = true, onClick = {
                if (store.cartReady && rows == store.cart.toList()) {
                    store.basket=selected.map { x->
                        val extras=store.cartDetails[x.uid]?.values("addonIds").orEmpty().mapNotNull { it.toLongOrNull() }
                        CheckoutDraft(x.title,x.sku,x.image,x.price,talentName="系统秒派",skuId=x.uid.toLong(),
                            qty=x.qty,cart=true,imageUrl=x.imageUrl,extras=extras)
                    }
                    store.checkout=store.basket.first()
                    onNavigate(AppRoutes.P13)
                }
            })
        }
    }
}

/* ==================== P13 确认下单（真实原生 ModalBottomSheet 选择达人/优惠券） ==================== */
@Composable
fun CheckoutScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val c = store.checkout
    val scope=rememberCoroutineScope()
    val form=remember(store,c.skuId,c.cart){BasketForm(if(c.cart)store.basket else listOf(c))}
    LaunchedEffect(c,form.coupon,form.reload) { form.price(store,c) }
    val finalPrice=form.quote?.num("payAmountCents")
    var showTalentSheet by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("确认下单", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            form.lines.forEach { line->
                SurfaceCard {
                    Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                        AppImage(line.image,line.title,imageUrl=line.imageUrl.ifBlank { null },modifier=Modifier.size(62.dp).clip(IosRoundedShape(11.dp)))
                        Column(modifier=Modifier.weight(1f)) {
                            Text(line.title,fontSize=15.sp,fontWeight=FontWeight.Bold)
                            Text(line.sku+" × "+line.qty,fontSize=12.sp,color=AppColors.InkMuted,modifier=Modifier.padding(top=3.dp))
                            Text("¥"+(line.basePrice*line.qty).toYuan(),fontSize=15.5.sp,fontWeight=FontWeight.Bold,color=AppColors.Crimson,modifier=Modifier.padding(top=5.dp))
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    CheckoutFields(store,form,line)
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                if(form.lines.size==1) SettingRowItem("指定达人", trailingText = c.talentName, onClick = { showTalentSheet = true })
                else Text("共 "+form.lines.size+" 项，分别派单",fontSize=13.sp)
                CouponPicker(store,form)
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("加急派单", showChevron = false, trailingContent = {
                    PrecisionSwitch(c.rush, onCheckedChange = { store.checkout = c.copy(rush = it) })
                })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)

                SettingRowItem("实付金额", showChevron = false, trailingContent = {
                    ElasticNumberTicker(finalPrice?.let { "¥${it.toYuan()}" } ?: "—", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                })
            }
            if(store.demo) Text(store.simulation,color=AppColors.Crimson)
        }
        Box(modifier = Modifier.fillMaxWidth().background(AppColors.BgCanvas).navigationBarsPadding().padding(16.dp)) {
            val consult=form.options.values.any { it.str("purchaseMode")=="CONSULT" }
            val label=when {
                form.submitting->"正在提交…"
                consult->"联系售前客服"
                finalPrice!=null->"提交订单 ¥"+finalPrice.toYuan()
                else->"重新报价"
            }
            PrimaryButton(label,pill=true,onClick={
                if(consult){store.chatTarget=ChatTarget.Presale;onNavigate(AppRoutes.P22)}
                else if(finalPrice==null)form.reload++
                else scope.launch { form.submit(store,c) { onNavigate(AppRoutes.P14) } }
            })
        }
    }

    if (showTalentSheet) {
        AppBottomSheet("选择指定达人", onDismiss = { showTalentSheet = false }) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
            SettingRowItem("系统派单", trailingText = if (c.playerId == null) "已选" else null, showChevron = false, onClick = {
                store.checkout = c.copy(talentName = "系统秒派",playerId=null); showTalentSheet = false
            })
            store.talents.filter { it.assignable && it.game==form.options[c.skuId]?.str("game") }.forEach { t ->
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem(
                    title = t.name,
                    subtitle = "${t.badgeTier} · ${t.designationLabel}",
                    leading = { UserAvatar(t.avatar, size = 34.dp, imageUrl = t.avatarUrl, nickname = t.name) },
                    trailingText = if (c.playerId == t.id.toLong()) "已选" else null,
                    trailingColor = AppColors.EmeraldText,
                    showChevron = false,
                    onClick = { store.checkout = c.copy(talentName = t.name,playerId=t.id.toLong()); showTalentSheet = false }
                )
            }
            }
        }
    }


}

/* ==================== P14 微信收银台 ==================== */
@Composable
fun CashierScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit, lab: WxLabIdentity?) {
    val selected = store.cashier
    if (selected == null || !selected.belongsTo(store.api) || store.accountRole != AccountRole.PLAYER) {
        MissingReceipt(onNavigate)
        return
    }
    val scope = rememberCoroutineScope()
    val life = LocalLifecycleOwner.current.lifecycle
    val active = { scope.isActive && life.currentState == Lifecycle.State.RESUMED &&
        store.cashier === selected && store.accountRole == AccountRole.PLAYER && selected.belongsTo(store.api) }
    val cashier = remember(selected, life, lab) {
        if (store.demo) null else WeChatCashier(selected, lab, active)
    }
    var state by remember(selected) { mutableStateOf<WeChatCashier.Snapshot?>(null) }
    var submitting by remember(selected) { mutableStateOf(false) }
    var error by remember(selected) { mutableStateOf<String?>(null) }
    var wake by remember(selected) { mutableIntStateOf(0) }
    var returned by remember(selected) { mutableStateOf<(() -> Unit)?>(null) }

    // Returning from another app or a temporary disconnect never replays the payment instruction.
    LaunchedEffect(cashier, wake) {
        if (cashier == null) return@LaunchedEffect
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            state = null
            error = null
            while (active()) {
                val fresh = try { cashier.refresh() }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    error = (e as? Rejected)?.message ?: "暂时无法确认支付结果，请查询原订单"
                    state = null
                    return@repeatOnLifecycle
                }
                if (!active()) return@repeatOnLifecycle
                if (store.confirmed(selected, fresh)) {
                    onNavigate(AppRoutes.P15)
                    return@repeatOnLifecycle
                }
                state = fresh
                if (fresh.phase != Phase.PENDING) {
                    returned = null
                    return@repeatOnLifecycle
                }
                delay(fresh.pollMillis)
            }
        }
    }

    val shown = state
    val target = if (store.demo) selected else shown?.target
    val message = when {
        submitting -> "正在提交…"
        error != null -> error.orEmpty()
        store.demo -> store.simulation
        shown == null -> "正在核对订单…"
        shown.phase == Phase.PENDING -> "支付结果正在确认中，请勿重复支付"
        shown.phase == Phase.REVIEW -> "这笔交易待平台核验，请勿重复支付"
        shown.phase == Phase.CLOSED -> "订单已不可支付，请查看订单详情"
        cashier?.sandbox != true -> "当前安装包未开通微信支付"
        else -> "仅限本地联调，不产生真实扣款"
    }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("收银台", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(20.dp))
            if (target != null) {
                Text(if (target.batchId != null) "合并支付 · ${target.orders.size} 笔订单" else "订单 ${target.orderId}",
                    fontSize = 13.sp, color = AppColors.InkMuted)
                Text("¥${target.amountCents.toYuan()}", fontSize = 38.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 26.dp))
            }
            SurfaceCard {
                SettingRowItem(
                    title = when {
                        store.demo -> "官方体验模拟支付"
                        cashier?.sandbox == true -> "微信支付 · 本地沙箱"
                        else -> "微信支付"
                    },
                    subtitle = message,
                    leading = { Client3DIcon(Client3DIconType.SHIELD, 28.dp) },
                    showChevron = false
                )
            }
        }
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            when {
                submitting -> Unit
                store.demo -> PrimaryButton("一键模拟支付确认", pill = true, onClick = {
                    if (active() && !submitting) {
                        submitting = true
                        scope.launch {
                            try { store.request { if (store.confirmDemo(selected)) onNavigate(AppRoutes.P15) } }
                            finally { submitting = false }
                        }
                    }
                })
                error != null || shown?.phase == Phase.REVIEW ->
                    OutlineButton("查询原订单", onClick = { wake++ })
                shown == null -> Unit
                shown.phase == Phase.PENDING -> {
                    val signal = returned
                    if (signal != null) OutlineButton("沙箱返回并查单", onClick = { returned = null; signal() })
                }
                cashier != null && cashier.sandbox && shown.phase in setOf(Phase.READY, Phase.RETRY) ->
                    PrimaryButton(if (shown.phase == Phase.RETRY) "沙箱重新支付" else "发起沙箱支付", pill = true, onClick = {
                        if (active() && !submitting && shown === state) {
                            submitting = true
                            state = null
                            scope.launch {
                                try {
                                    store.request {
                                        // A local handoff exposes only a wake-up signal, not the PayReq or a result code.
                                        cashier.submit(shown, launch = { _, signal -> returned = signal }, synchronize = { wake++ })
                                    }
                                } finally {
                                    submitting = false
                                    wake++
                                }
                            }
                        }
                    })
                else -> OutlineButton("查看订单", onClick = { onNavigate(AppRoutes.P17) })
            }
        }
    }
}

@Composable
private fun MissingReceipt(onNavigate: (String) -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        OutlineButton("返回我的订单", onClick = { onNavigate(AppRoutes.P17) })
    }
}

/* ==================== P15 支付成功 ==================== */
@Composable
fun PaySuccessScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val receipt = store.receipt
    if (receipt == null || !receipt.belongsTo(store.api) || store.accountRole != AccountRole.PLAYER) {
        MissingReceipt(onNavigate)
        return
    }
    Column(
        modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).statusBarsPadding().navigationBarsPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.CheckCircle, null, tint = AppColors.Emerald, modifier = Modifier.size(82.dp))
        Spacer(Modifier.height(16.dp))
        Text(when { store.demo -> "模拟支付确认成功"; receipt.local -> "本地沙箱已确认"; else -> "支付成功" }, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("¥${receipt.amountCents.toYuan()} · " + (receipt.batchId?.let { "合并 ${receipt.orders.size} 笔" } ?: receipt.orderId.toString()), fontSize = 13.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(30.dp))
        PrimaryButton("查看订单", pill = true, onClick = {
            store.orderFocus = receipt.orders.singleOrNull()?.toString().orEmpty()
            store.p17Tab = "全部"
            onNavigate(AppRoutes.P17)
        })
        Spacer(Modifier.height(12.dp))
        OutlineButton("返回首页", modifier = Modifier.fillMaxWidth(), onClick = { onNavigate(AppRoutes.T1) })
    }
}

/* ==================== P17 我的订单（验收/原路退款二次确认 + 评价底部抽屉） ==================== */
@Composable
fun MyOrdersScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit = {}) {
    val tabs = remember { listOf("全部", "待支付", "进行中", "待验收", "已完成", "售后") }
    var query by remember(store) { mutableStateOf("") }
    val term = query.trim()
    val list = remember(store.orders.toList(), store.p17Tab, term) {
        store.orders.filter { order ->
            order.inTab(store.p17Tab) && (term.isEmpty() || listOf(order.id, order.orderNo, order.title,
                order.sku, order.talent).any { it.contains(term, ignoreCase = true) })
        }
    }
    var reviewOrder by remember(store) { mutableStateOf<OrderItem?>(null) }
    val focus = store.orderFocus
    LaunchedEffect(store, focus) {
        if (focus.isBlank()) return@LaunchedEffect
        try {
            store.request {
                val row = store.orders.find { it.id == focus } ?: store.orderForCard(focus)
                if (store.orderFocus == focus) reviewOrder = row
            }
        } finally {
            if (store.orderFocus == focus) store.orderFocus = ""
        }
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(store.p17Tab, term) { scroll.scrollToItem(0) }

    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding().imePadding()) {
        AppTopBar("我的订单", onBack = onBack, trailing = {
            if (!store.demo) Text("历史档案", color = AppColors.VoiceBlue, fontSize = 14.sp,
                modifier = Modifier.clickable { onNavigate(AppRoutes.P28_ARCHIVE) }.padding(vertical = 10.dp))
        })
        SearchPillField(query, { query = it.take(64) }, "搜索近期订单号、商品或规格", {},
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        SlidingUnderlineTabs(tabs, store.p17Tab, { store.p17Tab = it }, showBottomDivider = true)
        OnDemandRefreshBox(
            isRefreshing = store.ordersLoading && store.orders.isNotEmpty(),
            onRefresh = { store.loadOrders() }, modifier = Modifier.weight(1f)
        ) {
            LazyColumn(state = scroll, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                if (list.isEmpty()) item {
                    when {
                        store.ordersLoading -> InlineRegionSkeleton(count = 3)
                        store.ordersFailed -> EmptyResult("订单加载失败", action = "重新加载") { store.loadOrders() }
                        term.isNotEmpty() -> EmptyResult("没有匹配的订单", action = "清空搜索") { query = "" }
                        store.p17Tab != "全部" -> EmptyResult("暂无此类订单", action = "查看全部") { store.p17Tab = "全部" }
                        else -> EmptyResult("暂无订单", action = "去选服务") { onNavigate(AppRoutes.T2) }
                    }
                }
                items(list.indices.toList(), key = { list[it].id }) { idx ->
                    val o = list[idx]
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(o.orderNo.ifBlank { o.id }, fontSize = 13.sp, color = AppColors.InkMuted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).clickable { reviewOrder = o })
                            SoftTag(
                                o.progress,
                                bg = if (o.status == "已完成") AppColors.TintGreen else if (o.status.contains("退款")) AppColors.TintRed else AppColors.TintBlue,
                                fg = if (o.status == "已完成") AppColors.EmeraldText else if (o.status.contains("退款")) AppColors.Crimson else AppColors.VoiceBlue
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth().clickable { reviewOrder = o }.padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (o.imageUrl.isNotBlank()) AppImage(o.image, o.title, imageUrl = o.imageUrl.ifBlank { null }, modifier = Modifier.size(64.dp).clip(IosRoundedShape(8.dp)))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(o.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                val meta = listOf(o.sku, o.talent, o.paidAt.take(16).replace("T", " ")).filter(String::isNotBlank)
                                if (meta.isNotEmpty()) Text(meta.joinToString(" · "), fontSize = 13.sp,
                                    color = AppColors.InkMuted, modifier = Modifier.padding(top = 4.dp))
                                if (store.demo) Text(store.simulation, fontSize = 12.sp, color = AppColors.Crimson)
                            }
                            Text("¥${o.amount.toYuan()}", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                        }
                        SettingRowItem(if(o.status=="已完成")"服务详情与评价" else "服务进度与售后",onClick={reviewOrder=o})
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.End) {
                            if(o.status=="待支付"){
                                OutlineButton("取消订单", compact = true, onClick = {
                                    store.showConfirm("取消此订单？", o.title, confirmText = "取消订单", danger = true) {
                                        store.action(o, "cancel")
                                    }
                                })
                                Spacer(Modifier.width(8.dp))
                                PrimaryButton("查看收银台", compact = true, onClick = {
                                    if (store.resumeCashier(o)) onNavigate(AppRoutes.P14)
                                    else store.showToast("请切回玩家身份并刷新订单")
                                })
                            }
                            if (o.refundable) {
                                OutlineButton(if(store.demo) "申请模拟退回" else "申请原路退", compact = true, onClick = {
                                    store.showConfirm(
                                        title = if(store.demo)"申请模拟原路退款？" else "申请微信原路退款？",
                                        description = if(store.demo)store.simulation else "提交后将进入商家异人审核，通过后 ¥${o.amount.toYuan()} 原路退回至您的微信支付账户。",
                                        confirmText = "提交申请",
                                        danger = true,
                                        onConfirm = {
                                            store.action(o, "refunds")
                                        }
                                    )
                                })
                                Spacer(Modifier.width(8.dp))
                            }
                            if(o.status=="待验收") PrimaryButton("确认验收", compact = true, onClick = {
                                    store.showConfirm(
                                        title = "确认验收该订单？",
                                        description = if(store.demo)store.simulation else "验收「${o.title}」后将进入结算流程，无法撤销。",
                                        confirmText = "确认验收",
                                        onConfirm = {
                                            store.action(o, "accept")
                                        }
                                    )
                                })
                            if (o.status == "已完成") {
                                PrimaryButton("再来一单", compact = true, onClick = {
                                    onNavigate(AppRoutes.T2)
                                })
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    }
                }
            }
        }
    }

    reviewOrder?.let { ro ->
        ServiceSheet(store,ro,onDismiss={reviewOrder=null},onNavigate=onNavigate)
    }
}

/* ==================== P18 达人主页（与用户个人主页共用统一旗舰主页系统 + 私聊/指定底栏） ==================== */
@Composable
fun TalentProfileScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    UnifiedProfileScreen(
        store = store,
        isTalent = true,
        onBack = onBack,
        onNavigate = onNavigate
    )
}

/* ==================== P22 聊天室（支持键盘 imePadding） ==================== */
@Composable
fun ChatRoomScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val room=remember(store,store.chatTarget){Room(store,store.chatTarget)}
    val scope=rememberCoroutineScope()
    val scroll=rememberLazyListState()
    var input by remember(room){mutableStateOf("")}
    var cards by remember(room) {mutableStateOf(false)}
    var score by remember(room) {mutableIntStateOf(5)}
    var previousCount by remember(room) { mutableIntStateOf(0) }
    var pendingMessages by remember(room) { mutableIntStateOf(0) }
    val suggestion=remember(room){store.contactCard}
    var suggested by remember(room){mutableStateOf(suggestion!=null)}
    LaunchedEffect(room){store.contactCard=null;room.connect()}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(room,room.id,store.chatRevision,room.revision,lifecycle){
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                room.update()
                if(!room.group || room.closed)break
                delay(10000)
            } while(room.id.isNotBlank())
        }
    }
    LaunchedEffect(room, room.messages.size) {
        val count = room.messages.size
        val lastVisible = scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        if (count > previousCount) {
            if (previousCount == 0 || lastVisible >= previousCount - 1 || room.messages.last().flag("mine")) {
                scroll.scrollToItem(count - 1)
                pendingMessages = 0
            } else pendingMessages += count - previousCount
        }
        previousCount = count
    }
    val atBottom = !scroll.canScrollForward
    LaunchedEffect(atBottom) { if (atBottom) pendingMessages = 0 }
    Column(modifier=Modifier.fillMaxSize().background(AppColors.BgCanvas).imePadding()) {
        AppTopBar(title=room.name,onBack=onBack,bordered=true,trailing={
            if(room.service && !room.closed) Text("结束会话",color=AppColors.InkSecondary,modifier=Modifier.clickable {
                store.showConfirm("结束客服会话？","结束后可以评价本次服务。",onConfirm={scope.launch {room.act("close")}})
            })
            else if(!room.group) SoftTag("下单",bg=AppColors.Obsidian,fg=Color.White,modifier=Modifier.clickable {onNavigate(AppRoutes.T2)})
        })
        if (room.issue.isNotBlank()) {
            EmptyResult(room.issue, action = "重试") {
                if (room.id.isNotBlank()) room.revision++ else scope.launch { room.connect() }
            }
        } else if (room.info == null || (room.syncing && room.messages.isEmpty())) {
            InlineRegionSkeleton(count = 2, modifier = Modifier.padding(16.dp))
        } else if (room.messages.isEmpty() && !room.closed) {
            Text("还没有消息", color = AppColors.InkMuted, fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().padding(16.dp), textAlign = TextAlign.Center)
        }
        val groupOrder = room.info?.str("orderId").orEmpty()
        if (room.group && groupOrder.isNotBlank()) Text("关联订单 · ${groupOrder.takeLast(6)}   查看进度 ›",
            fontSize = 14.sp, color = AppColors.VoiceBlue, modifier = Modifier.fillMaxWidth().clickable {
                store.orderFocus = groupOrder
                store.p17Tab = "全部"
                onNavigate(AppRoutes.P17)
            }.padding(horizontal = 16.dp, vertical = 10.dp))
        LazyColumn(state=scroll,modifier=Modifier.weight(1f),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            items(room.messages.size, key = { room.messages[it].num("messageId") }) { index ->
                val m = room.messages[index]
                val time = m.str("sentAt").take(16).replace("T", " ")
                if (time.isNotEmpty() && (index == 0 || room.messages[index - 1].str("sentAt").take(16) != m.str("sentAt").take(16))) {
                    Text(time, fontSize = 12.sp, color = AppColors.InkMuted, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }
                val mine=m.flag("mine")
                val product=m.str("productId")
                val order=m.str("orderId")
                Row(modifier=Modifier.fillMaxWidth(),horizontalArrangement=if(mine)Arrangement.End else Arrangement.Start,verticalAlignment=Alignment.Top) {
                    if(!mine) {
                        if(room.group) Text(m.str("senderLabel").take(10),fontSize=12.sp,color=AppColors.InkMuted)
                        else if (room.service) Client3DIcon(Client3DIconType.PRESALE,30.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    if(m.str("url").isNotBlank()) ServicePhoto(store,m.str("url"),Modifier.size(156.dp))
                    else Column(Modifier.widthIn(max = 280.dp).clip(IosRoundedShape(14.dp))
                        .background(if(mine)AppColors.Obsidian else AppColors.BgSoftField)
                        .clickable(enabled=product.isNotBlank() || order.isNotBlank()){
                            if(product.isNotBlank()){store.currentProductId=product;onNavigate(AppRoutes.P11)}
                            else{store.orderFocus=order;store.p17Tab="全部";onNavigate(AppRoutes.P17)}
                        }.padding(horizontal=14.dp,vertical=10.dp)) {
                        val color=if(mine)(if(AppColors.darkMode)AppColors.ObsidianOnDark else Color.White) else AppColors.InkPrimary
                        Text(m.str("body"),fontSize=14.sp,color=color)
                        if(order.isNotBlank()) Text("查看订单 · ${order.takeLast(6)}  ›",fontSize=12.sp,color=color)
                        if(product.isNotBlank()) Text("查看商品  ›",fontSize=12.sp,color=color)
                    }
                }
            }
        }
        if (pendingMessages > 0 && !atBottom) Text("${pendingMessages} 条新消息 ↓",
            modifier = Modifier.fillMaxWidth().clickable {
                scope.launch { if (room.messages.isNotEmpty()) scroll.scrollToItem(room.messages.lastIndex) }
            }.padding(10.dp), fontSize = 14.sp, color = AppColors.VoiceBlue, textAlign = TextAlign.Center)
        HorizontalDivider(thickness=0.5.dp,color=AppColors.BorderHairline)
        if(room.closed && !room.service) {
            Text("订单已归档，仅可查看历史消息",color=AppColors.InkMuted,modifier=Modifier.navigationBarsPadding().padding(16.dp))
        } else if(room.closed) {
            Column(Modifier.navigationBarsPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                val rating=room.info?.num("rating") ?: 0
                if(rating>0) Text("会话已结束 · 已评 $rating 星")
                else {
                    Text("本次客服服务体验如何？")
                    SpringStarRating(rating=score,onRatingChange={score=it.coerceIn(1,5)},modifier=Modifier.fillMaxWidth())
                    PrimaryButton("提交评价",onClick={ scope.launch {room.act("rating",body("stars" to score))} })
                }
            }
        } else if(room.info!=null) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=14.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                PhotoUpload(store,"CHAT","图片"){file->scope.launch {room.act("messages",body("mediaId" to file.num("mediaId")))}}
                Text("卡片",color=AppColors.VoiceBlue,modifier=Modifier.clickable {cards=true})
                if(!room.group && suggested && suggestion!=null) Text(if(suggestion.first=="orderId")"发送该订单" else "发送该商品",
                    color=AppColors.VoiceBlue,modifier=Modifier.clickable {
                        scope.launch {room.act("messages",body(suggestion)){suggested=false}}
                    })
                listOfNotNull(store.userProfile.shortId.takeIf { it.isNotBlank() }?.let { "我的短ID：$it" },
                    "现在能发车吗？").forEach { quick->
                    SoftTag(quick,bg=AppColors.TintBlue,fg=AppColors.VoiceBlue,modifier=Modifier.clickable {
                        scope.launch {room.act("messages",body("body" to quick))}
                    })
                }
            }
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=14.dp,vertical=10.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                SoftTextField(input,{input=it.take(2000)},"发送消息...",modifier=Modifier.weight(1f))
                PrimaryButton(if(room.working)"发送中" else "发送",compact=true,onClick={
                    val sent=input
                    if(sent.isNotBlank())scope.launch {room.act("messages",body("body" to sent.trim())){if(input==sent)input=""}}
                })
            }
        }
        if(cards && room.info!=null && !room.closed)RoomCards(store,room){cards=false}
    }
}

/* ==================== P23 公告箱（支持分类筛选 + 点击进入独立公告详情页） ==================== */
@Composable
fun AnnouncementsScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val categories = remember(store.announcements.toList()) {
        listOf("全部") + store.announcements.map { it.category }.distinct()
    }
    var selectedCat by remember { mutableStateOf("全部") }
    val filtered = remember(store.announcements.toList(), selectedCat) {
        store.announcements.filter { selectedCat == "全部" || it.category == selectedCat }
    }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("公告箱", onBack = onBack, bordered = true)
        SlidingUnderlineTabs(
            tabs = categories,
            selectedTab = selectedCat,
            onSelect = { selectedCat = it },
            goldGradient = true,
            showBottomDivider = true
        )
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            items(filtered.indices.toList(), key = { filtered[it].id }) { idx ->
                val ann = filtered[idx]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactileClickable(shape = IosRoundedShape(10.dp)) {
                            store.currentAnnouncementId = ann.id
                            onNavigate(AppRoutes.P23_DETAIL)
                        }
                        .padding(vertical = 13.dp, horizontal = 2.dp)
                ) {
                    // Top full-width meta row: tags on left, publish date cleanly right-aligned (never crowds!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (ann.pinned) {
                                SoftTag("置顶", bg = AppColors.TintRed, fg = AppColors.Crimson)
                            }
                            SoftTag(ann.category, bg = AppColors.BgSoftField, fg = AppColors.InkSecondary)
                        }
                        Text(
                            text = ann.publishedAt,
                            fontSize = 11.sp,
                            color = AppColors.InkMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Middle content row: title + summary on left, crisp 76dp cover on right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ann.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 21.sp,
                                color = AppColors.InkPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = ann.summary,
                                fontSize = 12.5.sp,
                                color = AppColors.InkSecondary,
                                lineHeight = 18.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 5.dp)
                            )
                        }
                        if (ann.coverUrl.isNotBlank()) AppImage(
                            key = ann.coverImage,
                            contentDescription = ann.title,
                            imageUrl = ann.coverUrl.ifBlank { null },
                            modifier = Modifier.size(76.dp).clip(IosRoundedShape(8.dp))
                        )
                    }
                    // Bottom full-width footer: author & views safely ellipsized on left, "查看全文 ›" anchored cleanly on right
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = listOf(ann.author, ann.views.takeIf { it.isNotBlank() }?.let { "阅读 $it" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                            fontSize = 11.sp,
                            color = AppColors.InkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 12.dp)
                        )
                        Text(
                            text = "查看全文 ›",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.VoiceBlue,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                }
            }
        }
    }
}

/* ==================== P23-DETAIL 公告详情独立展示页（视差头图 + 结构化正文 + 权益亮点 + 底部直达） ==================== */
@Composable
fun AnnouncementDetailScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val id = store.currentAnnouncementId
    var retry by remember(store, id) { mutableIntStateOf(0) }
    var failed by remember(store, id, retry) { mutableStateOf(false) }
    var notice by remember(store, id, retry) { mutableStateOf<StoreNotice?>(null) }
    var opening by remember(store, id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(store, id, retry) {
        try {
            val result = store.api.readNotice(id)
            if (isActive && id == store.currentAnnouncementId) notice = result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val loaded = notice
    if (loaded == null) {
        Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
            AppTopBar(title = "公告详情", onBack = onBack, bordered = true)
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (failed) "公告可能已撤回，或网络暂不可用" else "正在读取本店公告", color = AppColors.InkSecondary)
                if (failed) OutlineButton("重新加载", onClick = { retry++ })
            }
        }
        return
    }
    val ann = remember(loaded) { store.announcement(loaded.item) }
    val scrollState = rememberScrollState()

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(title = "公告详情", onBack = onBack, bordered = true)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
        ) {
            if (ann.coverUrl.isNotBlank()) Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(186.dp)
                    .parallaxHeader({ scrollState.value.toFloat() }, factor = 0.35f)
            ) {
                AppImage(
                    key = ann.coverImage,
                    contentDescription = ann.title,
                    imageUrl = ann.coverUrl.ifBlank { null },
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color(0x18000000), Color(0x880D111A))
                            )
                        )
                )
                Row(
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (ann.pinned) SoftTag("置顶", bg = AppColors.Crimson, fg = Color.White)
                    SoftTag(ann.category, bg = Color(0xCC141822), fg = Color.White)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.BgCanvas)
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (ann.coverUrl.isBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (ann.pinned) SoftTag("置顶", bg = AppColors.Crimson, fg = Color.White)
                        SoftTag(ann.category, bg = Color(0xCC141822), fg = Color.White)
                    }
                }
                Text(
                    text = ann.title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 28.sp,
                    color = AppColors.InkPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = listOf(ann.author, ann.publishedAt).filter { it.isNotBlank() }.joinToString(" · "),
                        fontSize = 12.sp,
                        color = AppColors.InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 10.dp)
                    )
                    if (ann.views.isNotBlank()) Text(
                        text = "阅读 ${ann.views}",
                        fontSize = 12.sp,
                        color = AppColors.InkMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // Highlights checklist (vertical breathable stack — zero horizontal squashing or 1-char vertical wrap!)
                if (ann.highlights.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(IosRoundedShape(10.dp))
                            .background(AppColors.BgSoftField)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        ann.highlights.forEach { hi ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text(
                                    text = "✓",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = AppColors.EmeraldText
                                )
                                Text(
                                    text = hi,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AppColors.InkPrimary
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

                if (ann.summary.isNotBlank()) Text(
                    text = ann.summary,
                    fontSize = 14.5.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                    color = AppColors.InkPrimary
                )

                // Structured sections
                ann.sections.forEachIndexed { idx, (heading, body) ->
                    Column(
                        modifier = Modifier.scrollReveal("ann_sec_$idx", idx),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (heading.isNotBlank()) Text(heading, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                        Text(body, fontSize = 13.5.sp, lineHeight = 22.sp, color = AppColors.InkSecondary)
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }

        // Bottom CTA Dock
        val ctaText = ann.ctaLabel
        if (!ctaText.isNullOrBlank() && loaded.linked) {
            HorizontalDivider(thickness = 0.5.dp, color = AppColors.BorderHairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.BgCanvas)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlineButton("返回公告箱", modifier = Modifier.weight(0.85f), onClick = onBack)
                PrimaryButton(if (opening) "正在核对商品" else ctaText, pill = true, modifier = Modifier.weight(1.35f), onClick = {
                    if (!opening) {
                        opening = true
                        scope.launch {
                            try {
                                store.openNoticeProduct(loaded) { onNavigate(AppRoutes.P11) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                if (isActive && store.currentAnnouncementId == id)
                                    store.showToast("关联商品当前不可用，请刷新公告后重试", ToastTone.WARN)
                            } finally {
                                opening = false
                            }
                        }
                    }
                })
            }
        }
    }
}

internal class RankingState {
    var snapshot by mutableStateOf<RankingSnapshot?>(null)
    var error by mutableStateOf("")
    var loading by mutableStateOf(true)
    var revision by mutableIntStateOf(0)
    fun refresh() {
        if (!loading) {
            loading = true
            error = ""
            revision++
        }
    }
}

// The VIP preview owns a separate request even when both destinations are composed.
@Composable
internal fun rememberRanking(store: AppLiveStore, boss: Boolean, period: String, positive: Boolean): RankingState {
    val state = remember(store, boss, period, positive, boss && store.userProfile.hideWealth) { RankingState() }
    LaunchedEffect(state, state.revision) {
        try {
            state.snapshot = store.rank(boss, period, positive)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.snapshot = null
            state.error = (e as? Rejected)?.message ?: "榜单更新失败"
        } finally {
            if (isActive) state.loading = false
        }
    }
    return state
}

/* ==================== P24 排行榜（老板榜 + 打手接单/好评双子榜 + 日/周/月/总榜） ==================== */
@Composable
fun RankingScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val isBoss = store.p24Tab == "老板榜"
    val hidden = isBoss && store.userProfile.hideWealth
    val state = rememberRanking(store, isBoss, store.p24Period, !isBoss && store.p24TalentSub == "好评")
    val snapshot = state.snapshot
    val rows = snapshot?.rows.orEmpty()
    val list = rememberLazyListState()
    LaunchedEffect(state) { list.scrollToItem(0) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = "排行榜",
            onBack = onBack,
            bordered = true,
            trailing = {
                SoftTag(
                    if (store.userProfile.hideWealth) "已隐身" else "隐私",
                    modifier = Modifier.tactileClickable(shape = IosRoundedShape(999.dp)) { onNavigate(AppRoutes.P28) }
                )
            }
        )
        Box(modifier = Modifier.background(AppColors.BgCanvas)) {
            SlidingUnderlineTabs(listOf("老板榜", "打手榜"), store.p24Tab, { store.p24Tab = it }, showBottomDivider = true)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceStrip(listOf("日榜", "周榜", "月榜", "总榜"), store.p24Period) { store.p24Period = it }
            if (!isBoss) ChoiceStrip(listOf("接单", "好评"), store.p24TalentSub) { store.p24TalentSub = it }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (isBoss) "消费金额" else if (store.p24TalentSub == "好评") "公开好评数" else "完成订单数",
                    color = AppColors.InkSecondary, fontSize = 13.sp)
                if (snapshot != null) Text("更新于 ${snapshot.updatedAt}", color = AppColors.InkMuted, fontSize = 12.sp)
            }
        }
        OnDemandRefreshBox(
            isRefreshing = state.loading && snapshot != null,
            onRefresh = { state.refresh() },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
                if (state.error.isNotEmpty()) item {
                    EmptyResult(state.error, action = "重试") { state.refresh() }
                } else if (snapshot == null) item {
                    InlineRegionSkeleton(count = 3)
                } else if (rows.isEmpty()) item {
                    EmptyResult("本期暂无上榜记录", action = "刷新") { state.refresh() }
                }
                if (rows.any { it.position <= 3L }) item(key = "podium") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = 14.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            listOf(2L, 1L, 3L).mapNotNull { pos -> rows.find { it.position == pos } }.forEach { r ->
                                val rankIdx = r.position.toInt() - 1
                                val isFirst = rankIdx == 0
                                val pedestalH = when (rankIdx) { 0 -> 46.dp; 1 -> 32.dp; else -> 24.dp }
                                val pedestalCol = when (rankIdx) {
                                    0 -> Color(0x2AE5C07B)
                                    1 -> Color(0x1E60A5FA)
                                    else -> Color(0x1ED97706)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                                    if (isFirst) Client3DIcon(Client3DIconType.CROWN, 22.dp)
                                    UserAvatar(
                                        avatar = ImageKey.AVATAR_DOODLE, imageUrl = r.avatarUrl,
                                        size = if (isFirst) 54.dp else 44.dp,
                                        nickname = r.name
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(r.name, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                    Text(r.score, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson, modifier = Modifier.padding(top = 2.dp))
                                    Spacer(Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp)
                                            .height(pedestalH)
                                            .clip(IosRoundedShape(topStart = 10.dp, topEnd = 10.dp))
                                            .background(pedestalCol),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("NO.${rankIdx + 1}", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = if (isFirst) AppColors.GoldText else AppColors.InkSecondary)
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
                    }
                items(rows.filter { it.position > 3L }, key = { it.position }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(row.position.toString(), fontSize = 15.sp, color = AppColors.InkMuted, modifier = Modifier.width(28.dp))
                        UserAvatar(ImageKey.AVATAR_DOODLE, imageUrl = row.avatarUrl, size = 40.dp, nickname = row.name)
                        Text(row.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary, modifier = Modifier.weight(1f))
                        Text(row.score, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                    }
                    HorizontalDivider(color = AppColors.DividerSubtle)
                }
            }
        }
        HorizontalDivider(color = AppColors.BorderHairline)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val mine = snapshot?.mine
            if (!hidden && mine != null) UserAvatar(ImageKey.AVATAR_DOODLE, imageUrl = mine.avatarUrl, size = 38.dp, nickname = mine.name)
            Text(when {
                !store.api.signedIn -> "登录后查看我的排名"
                hidden -> "已隐身，不参与老板榜"
                snapshot == null -> if (state.loading) "正在查询排名…" else "排名未更新"
                mine == null -> "本期暂未上榜"
                else -> "我的排名  第 ${mine.position} 名 · ${mine.score}"
            }, modifier = Modifier.weight(1f), color = AppColors.InkPrimary, fontSize = 14.sp)
            PrimaryButton("冲榜", compact = true, onClick = { onNavigate(AppRoutes.T2) })
        }
    }
}
