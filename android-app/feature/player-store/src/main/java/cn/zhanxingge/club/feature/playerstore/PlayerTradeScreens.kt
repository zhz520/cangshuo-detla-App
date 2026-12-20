package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cn.zhanxingge.club.core.designsystem.StarBrandMark
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.HeadsetMic
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
import cn.zhanxingge.club.core.designsystem.components.NicknameAvatar
import cn.zhanxingge.club.core.designsystem.components.NobleInlineRibbonBadge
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

@Composable
private fun CenteredPageTopBar(
    title: String,
    onBack: () -> Unit,
    trailing: @Composable () -> Unit = {}
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.BgSurface)
            .statusBarsPadding()
            .height(52.dp)
            .padding(horizontal = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(44.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = AppColors.InkPrimary, modifier = Modifier.size(26.dp))
        }
        Text(
            text = title,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = AppColors.InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center)
        )
        Box(
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            trailing()
        }
    }
}

@Composable
private fun YellowCheckCircle(
    checked: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(21.dp)
            .clip(CircleShape)
            .background(if (checked) AppColors.Gold else Color.Transparent)
            .then(
                if (!checked) Modifier.border(1.5.dp, Color(0xFFCBD2DC), CircleShape) else Modifier
            )
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(Icons.Rounded.Check, null, tint = AppColors.ObsidianOnDark, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun CompactPillStepper(
    quantity: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    minValue: Int = 1
) {
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AppColors.BgSoftField)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(enabled = quantity > minValue || minValue == 0, role = Role.Button, onClick = onDecrement),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Remove,
                "减少",
                tint = if (quantity > minValue || minValue == 0) AppColors.InkPrimary else AppColors.InkMuted.copy(alpha = 0.45f),
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = quantity.toString(),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = AppColors.InkPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 28.dp)
        )
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = onIncrement),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Add, "增加", tint = AppColors.InkPrimary, modifier = Modifier.size(15.dp))
        }
    }
}

/* ==================== P09 一页价目表（洁净三列白卡表 + 多维筛选排序 + 商品浏览切换） ==================== */
@Composable
fun PriceSheetScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val games = store.categories
    var showSkus by remember(store) { mutableStateOf(true) }
    var revision by remember(store) { mutableIntStateOf(0) }
    var prices by remember(store) { mutableStateOf<List<SheetPrice>?>(null) }
    var failed by remember(store) { mutableStateOf(false) }
    var pending by remember(store) { mutableStateOf<ServiceItem?>(null) }
    var morePriceExpanded by remember { mutableStateOf(false) }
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
            prices.orEmpty().map { line ->
                val product = byId[line.productId]
                ServiceItem(
                    id = line.productId,
                    game = product?.game.orEmpty(),
                    tag = product?.tag.orEmpty(),
                    title = line.title,
                    desc = line.name,
                    price = line.cents,
                    skuId = line.skuId,
                    unit = line.unit,
                    platform = product?.platform.orEmpty(),
                    salesCount = product?.salesCount ?: 0,
                    image = product?.image ?: ImageKey.HERO_OFFICIAL,
                    imageUrl = product?.imageUrl.orEmpty()
                )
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
                        store.checkout = CheckoutDraft(
                            selected.title, selected.desc, selected.image, selected.price,
                            talentName = "系统派单", imageUrl = selected.imageUrl, skuId = selected.skuId
                        )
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
        } finally {
            pending = null
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        // Pure white top bar + tabs + sort + price chips
        Column(modifier = Modifier.fillMaxWidth().background(AppColors.BgSurface)) {
            CenteredPageTopBar(
                title = "一页价目表",
                onBack = onBack,
                trailing = {
                    Text(
                        text = if (showSkus) "商品浏览" else "规格报价",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = AppColors.GoldText,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = pending == null) { showSkus = !showSkus }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StoreTabs(games, store.p09Game, modifier = Modifier.weight(1f)) { store.p09Game = it }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button) {
                            store.chatTarget = ChatTarget.Presale
                            onNavigate(AppRoutes.P22)
                        }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Client3DIcon(Client3DIconType.PRESALE, size = 18.dp)
                    Text("联系下单", fontSize = 13.5.sp, color = AppColors.InkPrimary)
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

            // Sort row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(26.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isPrice = store.p09SortMode == cn.zhanxingge.club.core.model.ServiceSortMode.PRICE_ASC ||
                        store.p09SortMode == cn.zhanxingge.club.core.model.ServiceSortMode.PRICE_DESC
                    listOf(
                        Triple("综合", store.p09SortMode == cn.zhanxingge.club.core.model.ServiceSortMode.RECOMMEND) {
                            store.p09SortMode = cn.zhanxingge.club.core.model.ServiceSortMode.RECOMMEND
                        },
                        Triple("销量", store.p09SortMode == cn.zhanxingge.club.core.model.ServiceSortMode.SALES) {
                            store.p09SortMode = cn.zhanxingge.club.core.model.ServiceSortMode.SALES
                        },
                        Triple(
                            when (store.p09SortMode) {
                                cn.zhanxingge.club.core.model.ServiceSortMode.PRICE_ASC -> "价格 ↑"
                                cn.zhanxingge.club.core.model.ServiceSortMode.PRICE_DESC -> "价格 ↓"
                                else -> "价格 ⇅"
                            },
                            isPrice
                        ) {
                            store.p09SortMode =
                                if (store.p09SortMode == cn.zhanxingge.club.core.model.ServiceSortMode.PRICE_ASC)
                                    cn.zhanxingge.club.core.model.ServiceSortMode.PRICE_DESC
                                else cn.zhanxingge.club.core.model.ServiceSortMode.PRICE_ASC
                        },
                        Triple("最新", store.p09SortMode == cn.zhanxingge.club.core.model.ServiceSortMode.NEWEST) {
                            store.p09SortMode = cn.zhanxingge.club.core.model.ServiceSortMode.NEWEST
                        }
                    ).forEach { (lbl, active, click) ->
                        Text(
                            text = lbl,
                            fontSize = 14.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) AppColors.InkPrimary else AppColors.InkSecondary,
                            modifier = Modifier.clickable(role = Role.Button, onClick = click)
                        )
                    }
                }
                if (!showSkus) {
                    GridListMorphToggle(isGrid = store.p09GridMode, onToggle = { store.p09GridMode = it })
                } else {
                    val platforms = listOf("全部端", "手游", "端游")
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "切换平台筛选",
                        tint = if (store.p09PlatformFilter == "全部端") AppColors.InkPrimary else AppColors.GoldText,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable(role = Role.Button) {
                                val nextIdx = (platforms.indexOf(store.p09PlatformFilter) + 1) % platforms.size
                                store.p09PlatformFilter = platforms[nextIdx]
                                store.showToast("当前平台：${if (platforms[nextIdx] == "全部端") "全部" else platforms[nextIdx]}")
                            }
                    )
                }
            }

            // Price bracket pill chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                @Composable
                fun BracketPill(text: String, active: Boolean, chevron: Boolean = false, onClick: () -> Unit) {
                    Row(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) AppColors.GoldSoft else AppColors.BgSoftField)
                            .clickable(role = Role.Button, onClick = onClick)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = text,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) AppColors.GoldText else AppColors.InkSecondary
                        )
                        if (chevron) {
                            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = AppColors.InkMuted, modifier = Modifier.size(15.dp))
                        }
                    }
                }
                BracketPill("全价位", priceBracket == "不限") { priceBracket = "不限" }
                BracketPill("¥100 以内", priceBracket == "¥100内") { priceBracket = "¥100内" }
                Box {
                    val moreActive = priceBracket == "¥100-300" || priceBracket == "¥300+"
                    BracketPill(
                        text = if (moreActive) priceBracket else "更多价位",
                        active = moreActive,
                        chevron = true
                    ) { morePriceExpanded = true }
                    DropdownMenu(
                        expanded = morePriceExpanded,
                        onDismissRequest = { morePriceExpanded = false },
                        shape = RoundedCornerShape(12.dp),
                        containerColor = AppColors.BgSurface
                    ) {
                        listOf("不限" to "全部价位", "¥100-300" to "¥100 - ¥300", "¥300+" to "¥300 以上").forEach { (key, lbl) ->
                            DropdownMenuItem(
                                text = { Text(lbl, fontSize = 14.sp, color = AppColors.InkPrimary) },
                                onClick = { priceBracket = key; morePriceExpanded = false }
                            )
                        }
                    }
                }
            }
        }

        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; revision++; store.refresh(); delay(680); refreshing = false } },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (store.storefrontFailed) item(key = "retry_store") {
                    Text(
                        "门店信息加载失败，点击重试",
                        color = AppColors.GoldText,
                        fontSize = 13.5.sp,
                        modifier = Modifier.clickable { store.refreshStorefront() }.padding(vertical = 6.dp)
                    )
                }
                if (store.clubProfile.priceListUrl.isNotBlank()) item(key = "poster") {
                    StorePricePoster(store, store.clubProfile.priceListUrl)
                }
                if (showSkus && prices == null) {
                    item(key = "prices_status") {
                        StoreWhiteCard {
                            Text(
                                if (failed) "规格报价加载失败，点击重试" else "正在读取规格报价…",
                                color = AppColors.InkSecondary,
                                fontSize = 14.sp,
                                modifier = Modifier.clickable(enabled = failed) { revision++ }.padding(vertical = 8.dp)
                            )
                        }
                    }
                } else if (showSkus && list.isNotEmpty()) {
                    item(key = "price_table_card") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppColors.BgSurface)
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            // 3-column table header
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("服务名称", fontSize = 12.5.sp, color = AppColors.InkMuted, modifier = Modifier.weight(1.45f))
                                Text("平台", fontSize = 12.5.sp, color = AppColors.InkMuted, textAlign = TextAlign.Center, modifier = Modifier.weight(0.65f))
                                Text("单价", fontSize = 12.5.sp, color = AppColors.InkMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.9f))
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                            list.forEachIndexed { idx, sku ->
                                if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = pending == null) { pending = sku }
                                        .padding(vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1.45f).padding(end = 8.dp)) {
                                        Text(
                                            text = sku.title,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AppColors.InkPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val extraDesc = sku.desc.takeIf {
                                            it.isNotBlank() && it != sku.title && it != sku.platform
                                        }
                                        if (extraDesc != null) {
                                            Text(extraDesc, fontSize = 12.sp, color = AppColors.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                                        }
                                    }
                                    Box(modifier = Modifier.weight(0.65f), contentAlignment = Alignment.Center) {
                                        val plat = sku.platform.ifBlank { sku.game.ifBlank { "通用" } }
                                        SoftTagChip(plat)
                                    }
                                    Row(
                                        modifier = Modifier.weight(0.9f),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        if (pending?.skuId == sku.skuId) {
                                            Text("核对中…", fontSize = 13.sp, color = AppColors.InkMuted)
                                        } else {
                                            Text(
                                                text = "¥${sku.price.toYuan()}",
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppColors.Crimson
                                            )
                                            Text(
                                                text = " /${sku.unit.ifBlank { "单" }}",
                                                fontSize = 12.sp,
                                                color = AppColors.InkMuted,
                                                modifier = Modifier.padding(bottom = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "price_footer_note") {
                        Text(
                            text = "下单请与客服联系",
                            fontSize = 13.sp,
                            color = AppColors.InkMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    store.chatTarget = ChatTarget.Presale
                                    onNavigate(AppRoutes.P22)
                                }
                                .padding(vertical = 12.dp)
                        )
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
                        StoreWhiteCard {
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
}

/* ==================== P11 服务详情（卡片式层次 + 底部规格选择抽屉） ==================== */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductDetailScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val id = store.currentProductId
    LaunchedEffect(store, id) { store.product(id) }
    val prod = store.savedPreview?.takeIf { it.id == id }
    val detail = store.detail?.takeIf { it.id == id }
    if (prod == null || detail == null) {
        Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
            CenteredPageTopBar("服务详情", onBack = onBack)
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
    var quantity by remember(store, id) { mutableIntStateOf(1) }
    var skuSheetMode by remember { mutableStateOf<String?>(null) } // null | "ORDER" | "CART"
    var showRulesSheet by remember { mutableStateOf(false) }
    var showReviewsSheet by remember { mutableStateOf(false) }
    var previewPhoto by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(store, skuId, retry) {
        purchaseMode = ""
        store.request { purchaseMode = store.api.get(API + "checkout/$skuId").str("purchaseMode") }
        if (purchaseMode.isBlank()) purchaseMode = "FAILED"
    }

    fun support() {
        store.chatTarget = ChatTarget.Presale
        store.contactCard = "productId" to prod.id.toLong()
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
    val cartCount = store.cart.sumOf { it.qty }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        CenteredPageTopBar(
            title = "服务详情",
            onBack = onBack,
            trailing = {
                if (store.api.signedIn) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onNavigate(AppRoutes.P12) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.ShoppingCart, "购物车", tint = AppColors.InkPrimary, modifier = Modifier.size(22.dp))
                        if (cartCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.Crimson)
                            )
                        }
                    }
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card 1: Hero image + price + title + guarantee
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppColors.BgSurface)
            ) {
                if (gallery.isNotEmpty()) {
                    val activePhoto = gallery.getOrNull(pagerState?.currentPage ?: 0)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(242.dp)
                            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                            .clickable { previewPhoto = activePhoto }
                    ) {
                        if (pagerState == null) {
                            AppImage(prod.image, prod.title, Modifier.fillMaxSize(), imageUrl = gallery.firstOrNull())
                        } else {
                            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                                AppImage(prod.image, prod.title, Modifier.fillMaxSize(), imageUrl = gallery.getOrNull(page))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color(0x8814161A))
                                .clickable { previewPhoto = activePhoto },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Fullscreen, "查看大图", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        if (gallery.size > 1) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x8814161A))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("${(pagerState?.currentPage ?: 0) + 1}/${gallery.size}", fontSize = 11.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("¥", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.padding(bottom = 2.dp))
                            ElasticNumberTicker(total.toYuan(), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                            Text(
                                text = " / ${activeSku.unit.ifBlank { "单" }}",
                                fontSize = 13.sp,
                                color = AppColors.InkMuted,
                                modifier = Modifier.padding(bottom = 3.dp)
                            )
                        }
                        Text(
                            text = prod.salesLabel.ifBlank { "已售 ${prod.salesCount}" },
                            fontSize = 12.sp,
                            color = AppColors.InkMuted
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = prod.title,
                            fontSize = 17.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.InkPrimary,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val gameTag = prod.tag.ifBlank { prod.game }.takeIf { it.isNotBlank() && it != prod.title }
                        if (gameTag != null) SoftTagChip(gameTag)
                    }
                    if (assigned != null) {
                        Text(
                            text = "指定 ${assigned.name} · ${assigned.designationLabel}，以结算页报价为准",
                            fontSize = 13.sp,
                            color = AppColors.GoldText,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = AppColors.DividerSubtle,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.VerifiedUser, null, tint = AppColors.InkSecondary, modifier = Modifier.size(16.dp))
                        Text(
                            text = if (store.demo) store.simulation else "官方认证服务保障 · 透明计费",
                            fontSize = 13.sp,
                            color = AppColors.InkSecondary
                        )
                    }
                }
            }

            // Card 2: Specs / Rules / Reviews rows
            StoreWhiteCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem(
                    title = "已选规格",
                    trailingText = "${activeSku.name} × $quantity",
                    trailingColor = AppColors.InkPrimary,
                    onClick = { skuSheetMode = "ORDER" }
                )
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem(
                    title = "玩法规则",
                    trailingText = "查看规则",
                    trailingColor = AppColors.InkMuted,
                    onClick = { showRulesSheet = true }
                )
                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                SettingRowItem(
                    title = "服务评价",
                    trailingText = "查看评价",
                    trailingColor = AppColors.InkMuted,
                    onClick = { showReviewsSheet = true }
                )
            }

            // Card 3: Club Store Card
            val clubName = store.clubProfile.name.ifBlank {
                if (store.demo) store.entryConfig.officialDemoCardTitle else "俱乐部"
            }
            StoreWhiteCard(padding = PaddingValues(14.dp), onClick = { onNavigate(AppRoutes.P07) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (store.clubProfile.logoUrl.isBlank()) Color(0xFF11131A) else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        if (store.clubProfile.logoUrl.isNotBlank()) {
                            AppImage(ImageKey.HERO_OFFICIAL, clubName, imageUrl = store.clubProfile.logoUrl, modifier = Modifier.fillMaxSize())
                        } else {
                            StarBrandMark(Modifier.size(32.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(clubName, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = store.clubProfile.hours.ifBlank { if (store.demo) "官方直营体验" else "点击查看门店主页" }
                        Text(sub, fontSize = 12.sp, color = AppColors.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(CircleShape)
                            .background(AppColors.BgSoftField)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("进店", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = AppColors.InkPrimary)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // Bottom Sticky Dock
        HorizontalDivider(thickness = 0.5.dp, color = AppColors.BorderHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgSurface)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .widthIn(min = 44.dp)
                    .clickable(enabled = !store.savedProductsLoading, role = Role.Button, onClick = ::toggleFavorite)
            ) {
                Client3DIcon(if (liked) Client3DIconType.FAV else Client3DIconType.FAV_OFF, 20.dp)
                Spacer(Modifier.height(2.dp))
                Text(
                    when {
                        store.savedProductsFailed -> "重试"
                        store.savedProductsLoading -> "同步中"
                        liked -> "已收藏"
                        else -> "收藏"
                    },
                    fontSize = 11.sp,
                    color = AppColors.InkSecondary
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .widthIn(min = 44.dp)
                    .clickable(role = Role.Button) {
                        csTrigger += 1
                        support()
                    }
            ) {
                Client3DIcon(Client3DIconType.PRESALE, 20.dp, trigger = csTrigger)
                Spacer(Modifier.height(2.dp))
                Text("客服", fontSize = 11.sp, color = AppColors.InkSecondary)
            }
            when (purchaseMode) {
                "FAILED" -> Text(
                    "核对失败，重试",
                    color = AppColors.GoldText,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f).clickable { retry++ }.padding(vertical = 10.dp),
                    textAlign = TextAlign.Center
                )
                "NORMAL" -> {
                    if (!compatible) {
                        OutlineButton("请重新选择服务", modifier = Modifier.weight(1f), onClick = onBack)
                    } else if (assigned == null) {
                        // Split dual-tone capsule: 加入购物车 | 立即下单
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(CircleShape)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .background(if (AppColors.darkMode) Color(0xFF332D19) else Color(0xFFFFF1B8))
                                    .clickable(role = Role.Button) {
                                        if (!store.api.signedIn) onNavigate(AppRoutes.P03)
                                        else skuSheetMode = "CART"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "加入购物车",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (AppColors.darkMode) Color(0xFFFFE68A) else Color(0xFF473608)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .background(AppColors.Gold)
                                    .clickable(role = Role.Button) { skuSheetMode = "ORDER" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "立即下单",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppColors.ObsidianOnDark
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(CircleShape)
                                .background(AppColors.Gold)
                                .clickable(role = Role.Button) { skuSheetMode = "ORDER" },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("指定下单", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.ObsidianOnDark)
                        }
                    }
                }
                "CONSULT" -> Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(AppColors.Gold)
                        .clickable(role = Role.Button, onClick = ::support),
                    contentAlignment = Alignment.Center
                ) {
                    Text("联系售前客服下单", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.ObsidianOnDark)
                }
                "PAUSED" -> Text("暂停接单", modifier = Modifier.weight(1f), color = AppColors.InkMuted, textAlign = TextAlign.Center)
                else -> Text("正在核对商品状态", modifier = Modifier.weight(1f), color = AppColors.InkMuted, textAlign = TextAlign.Center)
            }
        }
    }

    // SKU Selection Bottom Sheet (Screenshot 6)
    skuSheetMode?.let { mode ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { skuSheetMode = null },
            sheetState = sheetState,
            containerColor = AppColors.BgSurface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 16.dp)
            ) {
                // Header: thumbnail + title + price + close button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppImage(
                        prod.image,
                        prod.title,
                        imageUrl = gallery.firstOrNull() ?: prod.imageUrl.ifBlank { null },
                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp))
                    )
                    Column(modifier = Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(prod.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("¥", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.padding(bottom = 2.dp))
                            Text(total.toYuan(), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                            Text(" / ${activeSku.unit.ifBlank { "单" }}", fontSize = 12.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 2.dp))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(AppColors.BgSoftField)
                            .clickable(role = Role.Button) { skuSheetMode = null },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Close, "关闭", tint = AppColors.InkSecondary, modifier = Modifier.size(16.dp))
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(vertical = 16.dp))

                // Service SKU chips
                Text("服务规格", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    skus.forEach { sku ->
                        val on = activeSku.id == sku.id
                        Row(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (on) AppColors.GoldSoft.copy(alpha = 0.55f) else AppColors.BgSoftField)
                                .then(
                                    if (on) Modifier.border(1.2.dp, AppColors.Gold, RoundedCornerShape(10.dp))
                                    else Modifier
                                )
                                .selectable(selected = on, role = Role.RadioButton) {
                                    store.p11SkuId = sku.id
                                    store.p11SkuName = sku.name
                                    store.p11BasePrice = sku.cents
                                }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (on) {
                                Box(
                                    modifier = Modifier.size(16.dp).clip(CircleShape).background(AppColors.Gold),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Check, null, tint = AppColors.ObsidianOnDark, modifier = Modifier.size(11.dp))
                                }
                            }
                            Text(
                                text = if (skus.size > 1) "${sku.name} ¥${sku.cents.toYuan()}" else sku.name,
                                fontSize = 13.5.sp,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                color = AppColors.InkPrimary
                            )
                        }
                    }
                }

                if (detail.extras.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text("加购增值服务", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                    Spacer(Modifier.height(8.dp))
                    detail.extras.forEach { addon ->
                        val checked = store.p11Addons.contains(addon.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (checked) AppColors.GoldSoft.copy(alpha = 0.45f) else AppColors.BgSoftField)
                                .clickable {
                                    if (checked) store.p11Addons.remove(addon.id) else store.p11Addons.add(addon.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${addon.name} (+¥${addon.cents.toYuan()})", fontSize = 13.5.sp, color = AppColors.InkPrimary)
                            YellowCheckCircle(checked = checked) {
                                if (checked) store.p11Addons.remove(addon.id) else store.p11Addons.add(addon.id)
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(vertical = 16.dp))

                // Quantity row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("购买数量", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                    CompactPillStepper(
                        quantity = quantity,
                        onDecrement = { if (quantity > 1) quantity-- },
                        onIncrement = { if (quantity < 99) quantity++ }
                    )
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.VerifiedUser, null, tint = AppColors.InkMuted, modifier = Modifier.size(15.dp))
                    Text(
                        text = if (store.demo) store.simulation else "下单后由门店快速安排服务",
                        fontSize = 12.5.sp,
                        color = AppColors.InkMuted
                    )
                }

                Spacer(Modifier.height(18.dp))
                val grandTotal = total * quantity
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(CircleShape)
                        .background(AppColors.Gold)
                        .clickable(role = Role.Button) {
                            skuSheetMode = null
                            if (mode == "CART") {
                                if (!store.api.signedIn) onNavigate(AppRoutes.P03)
                                else store.putCart(skuId.toString(), quantity, extras.map { it.id })
                            } else {
                                store.checkout = CheckoutDraft(
                                    prod.title,
                                    activeSku.name,
                                    prod.image,
                                    total,
                                    talentName = assigned?.name ?: "系统派单",
                                    playerId = assigned?.id?.toLong(),
                                    imageUrl = prod.imageUrl,
                                    skuId = skuId,
                                    qty = quantity,
                                    extras = extras.map { it.id }
                                )
                                onNavigate(AppRoutes.P13)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (mode == "CART") "确认加入购物车 ¥${grandTotal.toYuan()}" else "确认下单 ¥${grandTotal.toYuan()}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.ObsidianOnDark
                    )
                }
            }
        }
    }

    if (showRulesSheet) {
        AppBottomSheet(title = "玩法规则与说明", onDismiss = { showRulesSheet = false }) {
            Text(
                text = prod.desc.ifBlank { "下单前可先联系售前客服确认具体要求与排单时间。" },
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = AppColors.InkPrimary
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showReviewsSheet) {
        AppBottomSheet(title = "服务评价", onDismiss = { showReviewsSheet = false }) {
            PublishedReviews(store, "products", prod.id)
            Spacer(Modifier.height(16.dp))
        }
    }

    previewPhoto?.let { url ->
        Dialog(
            onDismissRequest = { previewPhoto = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xEE000000))
                    .clickable { previewPhoto = null },
                contentAlignment = Alignment.Center
            ) {
                AppImage(prod.image, prod.title, imageUrl = url, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
            }
        }
    }
}

/* ==================== P12 购物车（白卡分店勾选 + 你可能还喜欢 + 品牌黄结算栏） ==================== */
@Composable
fun CartScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val rows = store.cart.toList()
    val ready = store.cartReady
    val selected = rows.filter { it.checked }
    val total = selected.sumOf { it.price * it.qty }
    val invalid = selected.any { store.cartDetails[it.uid]?.flag("available") != true }
    val availableRows = rows.filter { store.cartDetails[it.uid]?.flag("available") == true }
    val allChecked = availableRows.isNotEmpty() && availableRows.all { it.checked }

    fun toggleAll() {
        if (!ready || availableRows.isEmpty()) return
        val next = !allChecked
        rows.forEachIndexed { idx, item ->
            if (store.cartDetails[item.uid]?.flag("available") == true) {
                store.cart[idx] = item.copy(checked = next)
            }
        }
    }

    val recommendations = remember(store.services.toList(), rows) {
        val inCartIds = rows.mapTo(mutableSetOf()) { it.serviceId }
        val pool = store.services.filter { it.onSale }
        (pool.filter { it.id !in inCartIds } + pool.filter { it.id in inCartIds }).distinctBy { it.id }.take(6)
    }

    val clubName = store.clubProfile.name.ifBlank {
        if (store.demo) store.entryConfig.officialDemoCardTitle else "当前俱乐部"
    }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        CenteredPageTopBar(
            title = if (ready) "购物车 (${rows.size})" else "购物车",
            onBack = onBack,
            trailing = {
                if (ready && rows.isNotEmpty()) {
                    Text(
                        text = "清空",
                        fontSize = 14.sp,
                        color = AppColors.InkSecondary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                store.showConfirm(
                                    "确认清空购物车？",
                                    "将移除本店购物车内的 ${rows.size} 项服务。",
                                    confirmText = "确认清空",
                                    danger = true
                                ) { store.clearCart(rows) }
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        )
        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

        OnDemandRefreshBox(
            isRefreshing = store.cartLoading && rows.isNotEmpty(),
            onRefresh = { store.loadCart() },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                if (store.cartLoading && rows.isEmpty()) {
                    item(key = "cart_skel") { InlineRegionSkeleton(count = 3, modifier = Modifier.padding(16.dp)) }
                } else if (store.cartError.isNotBlank()) {
                    item(key = "cart_err") {
                        Box(Modifier.padding(16.dp)) {
                            StoreWhiteCard { EmptyResult(store.cartError, action = "重新加载") { store.loadCart() } }
                        }
                    }
                } else if (rows.isEmpty() && ready) {
                    item(key = "empty") {
                        Box(Modifier.padding(16.dp)) {
                            StoreWhiteCard { EmptyResult("购物车还没有商品", action = "去选服务") { onNavigate(AppRoutes.T2) } }
                        }
                    }
                } else if (rows.isNotEmpty()) {
                    item(key = "cart_items_card") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.BgSurface)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            // Store header row
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                YellowCheckCircle(checked = allChecked, enabled = ready && availableRows.isNotEmpty(), onClick = ::toggleAll)
                                Row(
                                    modifier = Modifier.clickable { onNavigate(AppRoutes.P07) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (store.clubProfile.logoUrl.isBlank()) Color(0xFF11131A) else Color.Transparent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (store.clubProfile.logoUrl.isNotBlank()) {
                                            AppImage(ImageKey.HERO_OFFICIAL, clubName, imageUrl = store.clubProfile.logoUrl, modifier = Modifier.fillMaxSize())
                                        } else {
                                            StarBrandMark(Modifier.size(16.dp))
                                        }
                                    }
                                    Text(clubName, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = AppColors.InkMuted, modifier = Modifier.size(16.dp))
                                }
                            }

                            rows.forEachIndexed { idx, item ->
                                val available = store.cartDetails[item.uid]?.flag("available") == true
                                if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(vertical = 4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    YellowCheckCircle(
                                        checked = item.checked,
                                        enabled = ready && available
                                    ) {
                                        val i = store.cart.indexOf(item)
                                        if (i >= 0) store.cart[i] = item.copy(checked = !item.checked)
                                    }
                                    AppImage(
                                        item.image,
                                        item.title,
                                        imageUrl = item.imageUrl.ifBlank { null },
                                        modifier = Modifier
                                            .size(76.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                store.currentProductId = item.serviceId
                                                store.p11BasePrice = item.price
                                                onNavigate(AppRoutes.P11)
                                            }
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f).heightIn(min = 76.dp),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(
                                                text = item.title,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppColors.InkPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (item.sku.isNotBlank()) {
                                                SoftTagChip(item.sku)
                                            }
                                            if (!available) {
                                                val consult = store.cartDetails[item.uid]?.str("purchaseMode") == "CONSULT"
                                                Text(
                                                    text = if (consult) "需联系售前客服" else "暂不可购买",
                                                    fontSize = 12.sp,
                                                    color = AppColors.Crimson,
                                                    modifier = Modifier.clickable(enabled = consult && ready) {
                                                        store.chatTarget = ChatTarget.Presale
                                                        store.contactCard = "productId" to item.serviceId.toLong()
                                                        onNavigate(AppRoutes.P22)
                                                    }
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "¥${(item.price * item.qty).toYuan()}",
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFE53E3E)
                                            )
                                            if (ready && available) {
                                                CompactPillStepper(
                                                    quantity = item.qty,
                                                    minValue = 0,
                                                    onDecrement = { store.putCart(item.uid, item.qty - 1) },
                                                    onIncrement = { store.putCart(item.uid, item.qty + 1) }
                                                )
                                            } else if (ready) {
                                                Text(
                                                    "移除",
                                                    color = AppColors.Crimson,
                                                    fontSize = 13.sp,
                                                    modifier = Modifier.clickable { store.putCart(item.uid, 0) }.padding(6.dp)
                                                )
                                            } else {
                                                Text("× ${item.qty}", fontSize = 13.sp, color = AppColors.InkMuted)
                                            }
                                        }
                                    }
                                }
                            }

                            if (store.demo) {
                                HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(top = 8.dp, bottom = 10.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Outlined.Info, null, tint = AppColors.InkMuted, modifier = Modifier.size(15.dp))
                                    Text(store.simulation, fontSize = 12.5.sp, color = AppColors.InkMuted)
                                }
                            }
                        }
                    }
                }

                // 你可能还喜欢 2-column recommendations
                if (recommendations.isNotEmpty()) {
                    item(key = "cart_rec_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("✦", fontSize = 12.sp, color = AppColors.Gold)
                            Spacer(Modifier.width(8.dp))
                            Text("你可能还喜欢", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("✦", fontSize = 12.sp, color = AppColors.Gold)
                        }
                    }
                    val pairs = recommendations.chunked(2)
                    items(pairs.size, key = { "rec_row_$it" }) { rowIdx ->
                        val pair = pairs[rowIdx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            pair.forEach { s ->
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(AppColors.BgSurface)
                                        .clickable {
                                            store.currentProductId = s.id
                                            store.p11BasePrice = s.price
                                            onNavigate(AppRoutes.P11)
                                        }
                                ) {
                                    StoreArtwork(
                                        url = s.imageUrl,
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                        description = s.title
                                    )
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = s.title,
                                                fontSize = 14.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppColors.InkPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            val plat = s.platform.ifBlank { s.game }
                                            if (plat.isNotBlank()) {
                                                Text(plat, fontSize = 12.sp, color = AppColors.InkMuted)
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "¥${s.price.toYuan()}",
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFE53E3E)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(AppColors.Gold)
                                                    .clickable(role = Role.Button) {
                                                        if (s.skuId > 0L) {
                                                            store.putCart(s.skuId.toString(), 1)
                                                        } else {
                                                            store.currentProductId = s.id
                                                            store.p11BasePrice = s.price
                                                            onNavigate(AppRoutes.P11)
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.Add, "加入购物车", tint = AppColors.ObsidianOnDark, modifier = Modifier.size(17.dp))
                                            }
                                        }
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Bottom Sticky Checkout Bar
        HorizontalDivider(thickness = 0.5.dp, color = AppColors.BorderHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgSurface)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.clickable(enabled = ready && availableRows.isNotEmpty(), role = Role.Checkbox, onClick = ::toggleAll),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                YellowCheckCircle(checked = allChecked, enabled = ready && availableRows.isNotEmpty(), onClick = ::toggleAll)
                Text("全选", fontSize = 14.sp, color = AppColors.InkPrimary)
            }

            val hint = when {
                store.cartWriting -> "正在更新…"
                store.cartLoading -> "核对中…"
                !ready -> "请刷新"
                invalid -> "含失效商品"
                selected.size > 30 -> "每批最多 30 项"
                else -> ""
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.Bottom
            ) {
                Text("合计 ", fontSize = 13.sp, color = AppColors.InkSecondary, modifier = Modifier.padding(bottom = 2.dp))
                Text(
                    text = if (ready && !invalid) "¥${total.toYuan()}" else "—",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFE53E3E)
                )
            }

            val canCheckout = hint.isEmpty() && selected.isNotEmpty()
            Box(
                modifier = Modifier
                    .height(42.dp)
                    .clip(CircleShape)
                    .background(if (canCheckout) AppColors.Gold else AppColors.BgSoftField)
                    .clickable(enabled = canCheckout, role = Role.Button) {
                        if (store.cartReady && rows == store.cart.toList()) {
                            store.basket = selected.map { x ->
                                val extras = store.cartDetails[x.uid]?.values("addonIds").orEmpty().mapNotNull { it.toLongOrNull() }
                                CheckoutDraft(
                                    x.title, x.sku, x.image, x.price, talentName = "系统秒派", skuId = x.uid.toLong(),
                                    qty = x.qty, cart = true, imageUrl = x.imageUrl, extras = extras
                                )
                            }
                            store.checkout = store.basket.first()
                            onNavigate(AppRoutes.P13)
                        }
                    }
                    .padding(horizontal = 22.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (hint.isNotEmpty()) hint else "去结算 (${selected.size})",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canCheckout) AppColors.ObsidianOnDark else AppColors.InkMuted
                )
            }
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
        Column(modifier = Modifier.fillMaxWidth().background(AppColors.BgSurface)) {
            AppTopBar("公告箱", onBack = onBack, bordered = false)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                categories.forEach { cat ->
                    val selected = cat == selectedCat
                    Column(
                        modifier = Modifier
                            .clickable(role = Role.Tab) { selectedCat = cat }
                            .padding(top = 6.dp, bottom = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = cat,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) AppColors.InkPrimary else AppColors.InkSecondary
                        )
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(if (selected) AppColors.Gold else Color.Transparent)
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (filtered.isEmpty()) {
                item {
                    EmptyResult("暂无公告", action = "刷新") { store.refresh() }
                }
            }
            items(filtered.indices.toList(), key = { filtered[it].id }) { idx ->
                val ann = filtered[idx]
                val featured = (idx == 0 || ann.pinned) && ann.coverUrl.isNotBlank()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AppColors.BgSurface)
                        .clickable(role = Role.Button) {
                            store.currentAnnouncementId = ann.id
                            onNavigate(AppRoutes.P23_DETAIL)
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    // Top meta row: category tag + date on left, eye icon + views on right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(AppColors.GoldSoft)
                                    .padding(horizontal = 8.dp, vertical = 2.5.dp)
                            ) {
                                Text(
                                    text = ann.category,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AppColors.GoldText
                                )
                            }
                            if (ann.pinned) {
                                SoftTag("置顶", bg = AppColors.TintRed, fg = AppColors.Crimson)
                            }
                            Text(
                                text = ann.publishedAt,
                                fontSize = 12.sp,
                                color = AppColors.InkMuted,
                                maxLines = 1
                            )
                        }
                        if (ann.views.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Visibility,
                                    contentDescription = null,
                                    tint = AppColors.InkMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = ann.views,
                                    fontSize = 12.sp,
                                    color = AppColors.InkMuted
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (featured) {
                        AppImage(
                            key = ann.coverImage,
                            contentDescription = ann.title,
                            imageUrl = ann.coverUrl.ifBlank { null },
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2.2f)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = ann.title,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 23.sp,
                            color = AppColors.InkPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (ann.summary.isNotBlank()) {
                            Text(
                                text = ann.summary,
                                fontSize = 13.5.sp,
                                color = AppColors.InkSecondary,
                                lineHeight = 20.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ann.title,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 22.sp,
                                    color = AppColors.InkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (ann.summary.isNotBlank()) {
                                    Text(
                                        text = ann.summary,
                                        fontSize = 13.sp,
                                        color = AppColors.InkSecondary,
                                        lineHeight = 19.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }
                            }
                            if (ann.coverUrl.isNotBlank()) {
                                AppImage(
                                    key = ann.coverImage,
                                    contentDescription = ann.title,
                                    imageUrl = ann.coverUrl.ifBlank { null },
                                    modifier = Modifier
                                        .size(80.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "阅读全文",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.InkPrimary
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = AppColors.InkMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (filtered.isNotEmpty()) {
                item(key = "end_hint") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 36.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                        Text("已显示全部公告", fontSize = 12.sp, color = AppColors.InkMuted)
                        HorizontalDivider(modifier = Modifier.weight(1f), thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    }
                }
            }
        }
    }
}

/* ==================== P23-DETAIL 公告详情独立展示页 ==================== */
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
        Column(Modifier.fillMaxSize().background(AppColors.BgSurface)) {
            AppTopBar(title = "公告详情", onBack = onBack, bordered = true)
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (failed) "公告可能已撤回，或网络暂不可用" else "加载中…", color = AppColors.InkSecondary)
                if (failed) OutlineButton("重新加载", onClick = { retry++ })
            }
        }
        return
    }
    val ann = remember(loaded) { store.announcement(loaded.item) }
    val structuredBlocks = remember(ann.sections) {
        val out = mutableListOf<Pair<String, MutableList<String>>>()
        ann.sections.forEach { (rawHeading, rawBody) ->
            val trimmed = rawBody.trim()
            if (rawHeading.isNotBlank()) {
                out.add(rawHeading.trim() to mutableListOf(trimmed))
            } else {
                val colonIdx = trimmed.indexOfFirst { it == '：' || it == ':' }
                val shortHeading = if (colonIdx in 2..12) trimmed.substring(0, colonIdx).trim() else ""
                val rest = if (shortHeading.isNotEmpty()) trimmed.substring(colonIdx + 1).trim() else ""
                val looksLikeTitle = trimmed.length in 2..14 &&
                    !trimmed.endsWith("。") && !trimmed.endsWith("！") && !trimmed.endsWith("？") &&
                    !trimmed.contains("，") && !trimmed.contains("。")
                when {
                    shortHeading.isNotEmpty() && rest.isNotEmpty() -> {
                        out.add(shortHeading to mutableListOf(rest))
                    }
                    looksLikeTitle -> {
                        out.add(trimmed to mutableListOf())
                    }
                    out.isNotEmpty() -> {
                        out.last().second.add(trimmed)
                    }
                    else -> {
                        out.add("" to mutableListOf(trimmed))
                    }
                }
            }
        }
        out
    }
    val scrollState = rememberScrollState()

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgSurface)) {
        AppTopBar(title = "公告详情", onBack = onBack, bordered = true)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = ann.title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 30.sp,
                color = AppColors.InkPrimary
            )

            // Meta row: category yellow pill + date on left, eye icon + views on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(AppColors.GoldSoft)
                            .padding(horizontal = 8.dp, vertical = 2.5.dp)
                    ) {
                        Text(
                            text = ann.category,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.GoldText
                        )
                    }
                    if (ann.pinned) SoftTag("置顶", bg = AppColors.TintRed, fg = AppColors.Crimson)
                    Text(
                        text = ann.publishedAt,
                        fontSize = 12.5.sp,
                        color = AppColors.InkMuted
                    )
                }
                if (ann.views.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Visibility,
                            contentDescription = null,
                            tint = AppColors.InkMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = ann.views,
                            fontSize = 12.5.sp,
                            color = AppColors.InkMuted
                        )
                    }
                }
            }

            if (ann.coverUrl.isNotBlank()) {
                AppImage(
                    key = ann.coverImage,
                    contentDescription = ann.title,
                    imageUrl = ann.coverUrl.ifBlank { null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2.2f)
                        .clip(RoundedCornerShape(12.dp))
                )
            }

            if (ann.highlights.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.BgCanvas)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    ann.highlights.forEach { hi ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text("✓", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.EmeraldText)
                            Text(hi, fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = AppColors.InkPrimary)
                        }
                    }
                }
            }

            if (ann.summary.isNotBlank() && structuredBlocks.isEmpty()) {
                Text(
                    text = ann.summary,
                    fontSize = 14.5.sp,
                    lineHeight = 23.sp,
                    color = AppColors.InkPrimary
                )
            }

            // Structured sections with vertical yellow accent bar
            structuredBlocks.forEach { (heading, lines) ->
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (heading.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.5.dp)
                                    .height(16.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.Gold)
                            )
                            Text(
                                text = heading,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppColors.InkPrimary
                            )
                        }
                    }
                    lines.forEach { para ->
                        Text(
                            text = para,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            color = AppColors.InkSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

            // Club Attribution Block
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (store.clubProfile.logoUrl.isNotBlank()) Color.Transparent else Color(0xFF11131A)),
                    contentAlignment = Alignment.Center
                ) {
                    if (store.clubProfile.logoUrl.isNotBlank()) {
                        AppImage(ImageKey.HERO_OFFICIAL, store.clubProfile.name, imageUrl = store.clubProfile.logoUrl, modifier = Modifier.fillMaxSize())
                    } else {
                        StarBrandMark(Modifier.size(28.dp))
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = store.clubProfile.name.ifBlank { "俱乐部公告" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.InkPrimary
                    )
                    Text(
                        text = ann.author.ifBlank { if (store.demo) "官方直营体验空间" else "俱乐部官方发布" },
                        fontSize = 12.sp,
                        color = AppColors.InkMuted
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Sticky Bottom Bar
        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
        val ctaText = ann.ctaLabel
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgSurface)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!ctaText.isNullOrBlank() && loaded.linked) {
                OutlineButton("返回公告箱", modifier = Modifier.weight(0.85f), onClick = onBack)
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .weight(1.35f)
                        .height(42.dp)
                        .clip(CircleShape)
                        .background(AppColors.Gold)
                        .clickable(role = Role.Button) {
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
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (opening) "加载中…" else ctaText,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.ObsidianOnDark
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.HeadsetMic,
                        contentDescription = null,
                        tint = AppColors.InkPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "对权益有疑问?",
                        fontSize = 13.5.sp,
                        color = AppColors.InkSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(CircleShape)
                        .background(AppColors.Gold)
                        .clickable(role = Role.Button) {
                            store.chatTarget = ChatTarget.Presale
                            onNavigate(AppRoutes.P22)
                        }
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "联系客服",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.ObsidianOnDark
                    )
                }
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

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgSurface)) {
        // Warm Golden-Yellow Header matching Screenshot 1
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFFFFE570), Color(0xFFFFF0A8), Color(0xFFFFF8D6))
                    )
                )
        ) {
            // Subtle decorative trophy glow on right
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0x45FFB800), Color.Transparent),
                        center = Offset(size.width * 0.82f, size.height * 0.85f),
                        radius = size.width * 0.28f
                    ),
                    radius = size.width * 0.28f,
                    center = Offset(size.width * 0.82f, size.height * 0.85f)
                )
            }
            Icon(
                imageVector = Icons.Outlined.EmojiEvents,
                contentDescription = null,
                tint = Color(0x42D98B00),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 8.dp)
                    .size(72.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(bottom = 24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = "返回", onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "返回",
                            tint = AppColors.ObsidianOnDark,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "排行榜",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.ObsidianOnDark,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onNavigate(AppRoutes.P28) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = AppColors.ObsidianOnDark,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (store.userProfile.hideWealth) "已隐身" else "隐私",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.ObsidianOnDark
                        )
                    }
                }

                // Big Main Tabs (老板榜 / 打手榜)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(34.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("老板榜", "打手榜").forEach { tab ->
                        val active = store.p24Tab == tab
                        Column(
                            modifier = Modifier
                                .clickable(role = Role.Tab) { store.p24Tab = tab }
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = tab,
                                fontSize = if (active) 19.sp else 16.sp,
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (active) AppColors.ObsidianOnDark else Color(0xFF6B5D32)
                            )
                            Box(
                                modifier = Modifier
                                    .width(22.dp)
                                    .height(3.dp)
                                    .clip(CircleShape)
                                    .background(if (active) AppColors.ObsidianOnDark else Color.Transparent)
                            )
                        }
                    }
                }
            }
        }

        // Rounded White Sheet overlapping the warm header
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .offset(y = (-14).dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(AppColors.BgSurface)
        ) {
            // Segmented Period Pill (日榜 | 周榜 | 月榜 | 总榜)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.BgCanvas)
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("日榜", "周榜", "月榜", "总榜").forEach { period ->
                    val selected = store.p24Period == period
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .then(
                                if (selected) Modifier
                                    .shadow(2.dp, RoundedCornerShape(8.dp), ambientColor = Color(0x14000000), spotColor = Color(0x14000000))
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AppColors.BgSurface)
                                else Modifier.clip(RoundedCornerShape(8.dp))
                            )
                            .clickable(role = Role.Tab) { store.p24Period = period },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = period,
                            fontSize = 13.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) AppColors.InkPrimary else AppColors.InkSecondary
                        )
                    }
                }
            }

            // Sub-tabs row + update time
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isBoss) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        listOf("接单", "好评").forEach { sub ->
                            val selected = store.p24TalentSub == sub
                            Column(
                                modifier = Modifier.clickable(role = Role.Tab) { store.p24TalentSub = sub },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = sub,
                                    fontSize = 14.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) AppColors.InkPrimary else AppColors.InkSecondary
                                )
                                Box(
                                    modifier = Modifier
                                        .width(18.dp)
                                        .height(3.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) AppColors.Gold else Color.Transparent)
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "消费排行",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.InkPrimary,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                if (snapshot != null) {
                    Text(
                        text = "${snapshot.updatedAt} 更新",
                        fontSize = 12.sp,
                        color = AppColors.InkMuted,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)

            // 3-Column Table Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("排名", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.width(44.dp))
                Text(if (isBoss) "老板" else "打手", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.weight(1f))
                Text(
                    text = if (isBoss) "消费金额" else if (store.p24TalentSub == "好评") "公开好评数" else "完成订单数",
                    fontSize = 12.sp,
                    color = AppColors.InkMuted
                )
            }

            OnDemandRefreshBox(
                isRefreshing = state.loading && snapshot != null,
                onRefresh = { state.refresh() },
                headerBackgroundColor = AppColors.BgSurface,
                showHeaderDivider = false,
                modifier = Modifier.weight(1f)
            ) {
                LazyColumn(
                    state = list,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    if (state.error.isNotEmpty()) {
                        item {
                            EmptyResult(state.error, action = "重试") { state.refresh() }
                        }
                    } else if (snapshot == null) {
                        item {
                            InlineRegionSkeleton(count = 3)
                        }
                    } else if (rows.isEmpty()) {
                        item {
                            RankingEmptyIllustration(
                                isBoss = isBoss,
                                onRefresh = { state.refresh() }
                            )
                        }
                    }

                    if (rows.any { it.position <= 3L }) {
                        item(key = "podium") {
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
                                    val pedestalH = when (rankIdx) { 0 -> 46.dp; 1 -> 34.dp; else -> 26.dp }
                                    val pedestalCol = when (rankIdx) {
                                        0 -> Color(0x38FFDA38)
                                        1 -> Color(0x1E60A5FA)
                                        else -> Color(0x22D97706)
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                                        if (isFirst) Client3DIcon(Client3DIconType.CROWN, 20.dp)
                                        UserAvatar(
                                            avatar = ImageKey.AVATAR_DOODLE,
                                            imageUrl = r.avatarUrl,
                                            size = if (isFirst) 54.dp else 44.dp,
                                            nickname = r.name
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = r.name,
                                            fontSize = 13.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = FontWeight.Bold,
                                            color = AppColors.InkPrimary
                                        )
                                        if (isBoss && r.level > 0) {
                                            Spacer(Modifier.height(3.dp))
                                            NobleInlineRibbonBadge(
                                                level = r.level,
                                                text = "Lv.${r.level}",
                                                iconUrl = r.levelIconUrl
                                            )
                                        }
                                        Text(
                                            text = r.score,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AppColors.Crimson,
                                            modifier = Modifier.padding(top = 3.dp)
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 6.dp)
                                                .height(pedestalH)
                                                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                                                .background(pedestalCol),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "NO.${rankIdx + 1}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (isFirst) AppColors.GoldText else AppColors.InkSecondary
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                        }
                    }

                    items(rows.filter { it.position > 3L }, key = { it.position }) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = row.position.toString(),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AppColors.InkMuted,
                                modifier = Modifier.width(34.dp),
                                textAlign = TextAlign.Center
                            )
                            UserAvatar(ImageKey.AVATAR_DOODLE, imageUrl = row.avatarUrl, size = 40.dp, nickname = row.name)
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = row.name,
                                    fontSize = 14.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AppColors.InkPrimary,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isBoss && row.level > 0) {
                                    NobleInlineRibbonBadge(
                                        level = row.level,
                                        text = "Lv.${row.level}",
                                        iconUrl = row.levelIconUrl
                                    )
                                }
                            }
                            Text(row.score, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                    }
                }
            }
        }

        // Sticky Bottom User Bar
        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgSurface)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val mine = snapshot?.mine
            val u = store.userProfile
            if (store.api.signedIn) {
                UserAvatar(
                    avatar = u.avatar,
                    imageUrl = (mine?.avatarUrl ?: u.avatarUrl).ifBlank { null },
                    size = 40.dp,
                    nickname = u.nick.ifBlank { "用户" }
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (store.api.signedIn) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = u.nick.ifBlank { "当前用户" },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppColors.InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (store.level > 0) {
                            NobleInlineRibbonBadge(
                                level = store.level,
                                text = "Lv.${store.level}",
                                iconUrl = store.levelIconUrl
                            )
                        }
                    }
                }
                Text(
                    text = when {
                        !store.api.signedIn -> "登录后查看我的排名"
                        hidden -> "已隐身，不参与老板榜"
                        snapshot == null -> if (state.loading) "加载中…" else "排名未更新"
                        mine == null -> "本期暂未上榜"
                        else -> "第 ${mine.position} 名 · ${mine.score}"
                    },
                    color = AppColors.InkMuted,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(CircleShape)
                    .background(AppColors.Gold)
                    .clickable(role = Role.Button) { onNavigate(AppRoutes.T2) }
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "冲榜",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.ObsidianOnDark
                )
            }
        }
    }
}

@Composable
private fun RankingEmptyIllustration(
    isBoss: Boolean,
    onRefresh: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 46.dp, bottom = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Minimal Star Mascot on Podium
        Box(
            modifier = Modifier.size(136.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
            ) {
                StarBrandMark(Modifier.size(72.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(topStart = 10.dp, bottomStart = 6.dp))
                        .background(Color(0xFFF3F4F7))
                )
                Box(
                    modifier = Modifier
                        .weight(1.25f)
                        .height(56.dp)
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                        .background(Color(0xFFECEEF3)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EmojiEvents,
                        contentDescription = null,
                        tint = AppColors.Gold,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 6.dp))
                        .background(Color(0xFFF3F4F7))
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "本期暂无上榜记录",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = AppColors.InkPrimary
        )
        Text(
            text = if (isBoss) "有老板完成订单后，排名会显示在这里" else "有打手完成订单后，排名会显示在这里",
            fontSize = 13.sp,
            color = AppColors.InkMuted,
            modifier = Modifier.padding(top = 6.dp)
        )
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .border(0.8.dp, AppColors.DividerSubtle, CircleShape)
                .clickable(role = Role.Button, onClick = onRefresh)
                .padding(horizontal = 22.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                tint = AppColors.InkPrimary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "刷新",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = AppColors.InkPrimary
            )
        }
    }
}
