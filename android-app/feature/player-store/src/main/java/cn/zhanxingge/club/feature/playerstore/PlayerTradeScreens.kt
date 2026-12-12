package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppBottomSheet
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
import cn.zhanxingge.club.core.designsystem.components.HeartParticleBurstButton
import cn.zhanxingge.club.core.designsystem.components.InlineRegionSkeleton
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.OnDemandRefreshBox
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.SearchPillField
import cn.zhanxingge.club.core.designsystem.components.ServiceFilterSortBar
import cn.zhanxingge.club.core.designsystem.components.ServiceGridListMorphStage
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
import cn.zhanxingge.club.core.model.AppMockStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.CartItem
import cn.zhanxingge.club.core.model.ChatMessage
import cn.zhanxingge.club.core.model.Chuan742CatalogData
import cn.zhanxingge.club.core.model.CheckoutDraft
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.OrderItem
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.model.toYuan
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* ==================== P09 一页价目表（全量真实商品 + 多维筛选排序 + 网格/列表重排） ==================== */
@Composable
fun PriceSheetScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val games = remember { Chuan742CatalogData.categories }
    var priceBracket by remember { mutableStateOf("不限") }
    val list = remember(
        store.services.toList(),
        store.p09Game,
        store.p09PlatformFilter,
        priceBracket,
        store.p09SortMode
    ) {
        filterAndSortServices(
            all = store.services.filter { it.onSale },
            category = store.p09Game,
            platform = store.p09PlatformFilter,
            priceBracket = priceBracket,
            sortMode = store.p09SortMode
        )
    }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar(
            title = "一页价目表",
            onBack = onBack,
            trailing = { GridListMorphToggle(isGrid = store.p09GridMode, onToggle = { store.p09GridMode = it }) }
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
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )
        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; delay(680); refreshing = false } },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                if (list.isNotEmpty()) {
                    item(key = "p09_morph_stage") {
                        ServiceGridListMorphStage(
                            services = list,
                            isGrid = store.p09GridMode,
                            onServiceClick = { s ->
                                store.currentProductId = s.id
                                store.p11BasePrice = s.price
                                onNavigate(AppRoutes.P11)
                            },
                            onSwipeToggle = { store.p09GridMode = it }
                        )
                    }
                } else {
                    item(key = "p09_empty") {
                        Text(
                            "当前筛选条件下暂无匹配商品，试试切换端游/手游或价位区间",
                            fontSize = 13.5.sp,
                            color = AppColors.InkMuted,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

/* ==================== P10 店内搜索（多维筛选排序 + 网格/列表重排） ==================== */
@Composable
fun SearchScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val q = store.searchQuery.trim()
    var priceBracket by remember { mutableStateOf("不限") }
    val results = remember(
        store.services.toList(),
        q,
        store.p10PlatformFilter,
        priceBracket,
        store.p10SortMode
    ) {
        filterAndSortServices(
            all = store.services.filter { it.onSale },
            category = "全部",
            platform = store.p10PlatformFilter,
            priceBracket = priceBracket,
            sortMode = store.p10SortMode,
            keyword = q
        )
    }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgCanvas)
                .statusBarsPadding()
                .padding(top = 8.dp, bottom = 10.dp, start = 12.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .tactileClickable(shape = CircleShape, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = AppColors.InkPrimary, modifier = Modifier.size(26.dp))
            }
            SearchPillField(
                value = store.searchQuery,
                onValueChange = { store.searchQuery = it },
                placeholder = "搜保底单、趣味单、手游/端游...",
                modifier = Modifier.weight(1f)
            )
            GridListMorphToggle(isGrid = store.p10GridMode, onToggle = { store.p10GridMode = it })
        }
        HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
        ServiceFilterSortBar(
            sortMode = store.p10SortMode,
            onSortChange = { store.p10SortMode = it },
            platform = store.p10PlatformFilter,
            onPlatformChange = { store.p10PlatformFilter = it },
            priceBracket = priceBracket,
            onPriceBracketChange = { priceBracket = it },
            resultCount = results.size,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )
        HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; delay(680); refreshing = false } },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                item(key = "hot_kw") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("新人福利单", "保1000w", "保1个亿", "双红出击", "3×3").forEach { kw ->
                            SoftTag(
                                kw,
                                bg = AppColors.BgSoftField,
                                modifier = Modifier.tactileClickable(shape = IosRoundedShape(999.dp)) { store.searchQuery = kw }
                            )
                        }
                    }
                }
                if (results.isNotEmpty()) {
                    item(key = "p10_morph_stage") {
                        ServiceGridListMorphStage(
                            services = results,
                            isGrid = store.p10GridMode,
                            onServiceClick = { s ->
                                store.currentProductId = s.id
                                store.p11BasePrice = s.price
                                onNavigate(AppRoutes.P11)
                            },
                            onSwipeToggle = { store.p10GridMode = it }
                        )
                    }
                } else {
                    item(key = "p10_empty") {
                        Text(
                            "未找到与「$q」相关的服务商品",
                            fontSize = 13.5.sp,
                            color = AppColors.InkMuted,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

/* ==================== P11 商品详情（无整体放大动效 · 真实商品海报 · 规格选择） ==================== */
@Composable
fun ProductDetailScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val prod = store.services.find { it.id == store.currentProductId } ?: store.services.first()
    val gallery = remember(prod.id) { listOf(prod.image, ImageKey.HERO_SEASON, ImageKey.HERO_OFFICIAL) }
    val pagerState = rememberPagerState(pageCount = { gallery.size })
    val skus = remember(prod.id, prod.price) {
        listOf(
            "${prod.platform}标准单" to prod.price,
            "${prod.platform}双护加急版" to (prod.price + 40.0),
            "全程保底尊享版" to (prod.price + 88.0)
        )
    }
    var selectedSkuIdx by remember(prod.id) { mutableIntStateOf(0) }
    val activeSku = skus.getOrElse(selectedSkuIdx) { skus.first() }
    val total = activeSku.second + store.p11Addons.sum()
    val liked = store.likedServices.contains(prod.id)
    var csTrigger by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = "服务详情",
            onBack = onBack,
            trailing = {
                HeartParticleBurstButton(
                    liked = liked,
                    iconSize = 24.dp,
                    onToggle = {
                        if (liked) store.likedServices.remove(prod.id) else store.likedServices.add(prod.id)
                        store.showToast(if (liked) "已取消收藏" else "已收藏服务", ToastTone.SUCCESS)
                    }
                )
            }
        )
        Column(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 6.dp, bottom = 2.dp)
                    .height(220.dp)
                    .clip(IosRoundedShape(12.dp))
            ) {
                HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                    AppImage(
                        gallery[page],
                        prod.title,
                        imageUrl = if (page == 0) prod.imageUrl.ifBlank { null } else null,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .clip(IosRoundedShape(999.dp))
                            .background(Color(0x9914161A))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("${pagerState.currentPage + 1}/${gallery.size}", fontSize = 11.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }

                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                            ElasticNumberTicker("¥${total.toYuan()}", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                            Text(prod.salesLabel, fontSize = 12.sp, color = AppColors.InkMuted)
                        }
                        Text(prod.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.padding(top = 8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .clip(IosRoundedShape(10.dp))
                                .background(AppColors.BgSoftField)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("✓ 官方实名认证", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = AppColors.GoldText)
                            Text("✓ 微信直连分账", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = AppColors.EmeraldText)
                            Text("✓ 掉星包赔", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = AppColors.VoiceBlue)
                        }
                    }

                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)

                    Column {
                        Text("选择服务规格", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.padding(bottom = 10.dp))
                        skus.forEachIndexed { idx, (name, price) ->
                            if (idx > 0) Spacer(Modifier.height(8.dp))
                            val on = selectedSkuIdx == idx
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(IosRoundedShape(10.dp))
                                    .background(if (on) AppColors.TintGold else AppColors.BgSoftField)
                                    .tactileClickable(shape = IosRoundedShape(10.dp)) {
                                        selectedSkuIdx = idx
                                        store.p11SkuName = name
                                        store.p11BasePrice = price
                                    }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(name, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = AppColors.InkPrimary)
                                    if (on) SoftTag("已选", bg = AppColors.Obsidian, fg = if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White)
                                }
                                Text("¥${price.toYuan()}", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)

                    Column {
                        Text("加购增值服务", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.padding(bottom = 10.dp))
                        listOf("加急优先发车" to 20, "全程高清录屏" to 10).forEachIndexed { idx, (label, fee) ->
                            if (idx > 0) Spacer(Modifier.height(8.dp))
                            val checked = store.p11Addons.contains(fee)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(IosRoundedShape(10.dp))
                                    .background(if (checked) AppColors.TintBlue else AppColors.BgSoftField)
                                    .tactileClickable(shape = IosRoundedShape(10.dp)) {
                                        if (checked) store.p11Addons.remove(fee) else store.p11Addons.add(fee)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("$label (+¥$fee)", fontSize = 14.sp, fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal, color = AppColors.InkPrimary)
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
                }
            }

        // Native E-commerce Sticky Bottom Action Bar (HeartParticleBurst + CS + Add Cart + Buy Now)
        HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgCanvas)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 2.dp)) {
                HeartParticleBurstButton(
                    liked = liked,
                    iconSize = AppIconSizes.RowLeading,
                    onToggle = {
                        if (liked) store.likedServices.remove(prod.id) else store.likedServices.add(prod.id)
                        store.showToast(if (liked) "已取消收藏" else "已收藏服务", ToastTone.SUCCESS)
                    }
                )
                Text("收藏", fontSize = 10.5.sp, color = AppColors.InkSecondary)
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .tactileClickable(shape = IosRoundedShape(10.dp), pressedScale = 0.92f) {
                        csTrigger += 1
                        store.chatTarget = "售前客服"
                        onNavigate(AppRoutes.P22)
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Client3DIcon(Client3DIconType.PRESALE, AppIconSizes.RowLeading, trigger = csTrigger)
                Spacer(Modifier.height(3.dp))
                Text("客服", fontSize = 10.5.sp, color = AppColors.InkSecondary)
            }
            OutlineButton("加入购物车", modifier = Modifier.weight(1f), onClick = {
                store.cart.add(CartItem("c${System.currentTimeMillis()}", prod.id, prod.title, activeSku.first, total, 1, true, prod.image, prod.imageUrl))
                store.showToast("已加入购物车", ToastTone.SUCCESS)
            })
            PrimaryButton("立即下单", pill = true, modifier = Modifier.weight(1.15f), onClick = {
                store.checkout = CheckoutDraft(prod.title, activeSku.first, prod.image, total, store.p11Addons.contains(20), 10.0, "系统秒派", "${prod.game} · ${prod.platform}", prod.imageUrl, 0)
                onNavigate(AppRoutes.P13)
            })
        }
    }
}

/* ==================== P12 购物车（清空二次确认） ==================== */
@Composable
fun CartScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val selected = store.cart.filter { it.checked }
    val total = selected.sumOf { it.price * it.qty }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = "购物车 (${store.cart.size})",
            onBack = onBack,
            grayBg = true,
            trailing = {
                Text("清空", fontSize = 13.5.sp, color = AppColors.InkMuted, modifier = Modifier.clickable {
                    if (store.cart.isEmpty()) store.showToast("购物车已经是空的")
                    else store.showConfirm(
                        title = "确认清空购物车？",
                        description = "清空后当前已加入的 ${store.cart.size} 项服务将被全部移除。",
                        confirmText = "确认清空",
                        danger = true,
                        onConfirm = { store.cart.clear(); store.showToast("购物车已清空") }
                    )
                })
            }
        )
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            if (store.cart.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "购物车空空如也，去挑选心仪服务吧~",
                        fontSize = 14.sp,
                        color = AppColors.InkMuted,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
            items(store.cart.indices.toList(), key = { store.cart[it].uid }) { idx ->
                val item = store.cart[idx]
                Column(modifier = Modifier.scrollReveal(key = item.uid, index = idx)) {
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
                                .tactileClickable(shape = IosRoundedShape(6.dp), pressedScale = 0.88f) {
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
                            Text(item.sku, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 2.dp))
                            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                ElasticNumberTicker("¥${(item.price * item.qty).toYuan()}", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                                ElasticQuantityStepper(
                                    quantity = item.qty,
                                    onDecrement = {
                                        val i = store.cart.indexOf(item)
                                        if (i >= 0) {
                                            if (item.qty <= 1) store.cart.removeAt(i)
                                            else store.cart[i] = item.copy(qty = item.qty - 1)
                                        }
                                    },
                                    onIncrement = {
                                        val i = store.cart.indexOf(item)
                                        if (i >= 0) store.cart[i] = item.copy(qty = item.qty + 1)
                                    }
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                }
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgCanvas)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ElasticNumberTicker("合计 ¥${total.toYuan()}", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
            PrimaryButton("去结算 (${selected.size})", compact = true, onClick = {
                if (selected.isEmpty()) store.showToast("请先勾选商品", ToastTone.WARN)
                else {
                    store.checkout = CheckoutDraft(selected.first().title, selected.first().sku, selected.first().image, total, false, 10.0, "系统秒派", "购物车下单")
                    onNavigate(AppRoutes.P13)
                }
            })
        }
    }
}

/* ==================== P13 确认下单（真实原生 ModalBottomSheet 选择达人/优惠券） ==================== */
@Composable
fun CheckoutScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val c = store.checkout
    val finalPrice = (c.basePrice + (if (c.rush) 20.0 else 0.0) - c.coupon).coerceAtLeast(0.01)
    var showTalentSheet by remember { mutableStateOf(false) }
    var showCouponSheet by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("确认下单", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppImage(c.image, c.title, imageUrl = c.imageUrl.ifBlank { null }, modifier = Modifier.size(62.dp).clip(IosRoundedShape(11.dp)))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(c.title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(c.sku, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                        Text("¥${c.basePrice.toYuan()}", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                SettingRowItem("指定达人", trailingText = c.talentName, onClick = { showTalentSheet = true })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("加急派单 (+¥20)", showChevron = false, trailingContent = {
                    PrecisionSwitch(c.rush, onCheckedChange = { store.checkout = c.copy(rush = it) })
                })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("优惠券", trailingText = if (c.coupon > 0) "-¥${c.coupon.toYuan(false)}" else "不使用", trailingColor = AppColors.Crimson, onClick = { showCouponSheet = true })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("实付金额", showChevron = false, trailingContent = {
                    ElasticNumberTicker("¥${finalPrice.toYuan()}", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                })
            }
            SurfaceCard {
                Text("区服与对局备注", fontSize = 13.sp, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 8.dp))
                SoftTextField(c.note, { store.checkout = c.copy(note = it) }, "输入区服、段位或发车时间")
            }
        }
        Box(modifier = Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().padding(16.dp)) {
            PrimaryButton("提交订单 ¥${finalPrice.toYuan()}", pill = true, onClick = {
                store.lastPayAmount = finalPrice
                store.lastOrderNo = "XG${System.currentTimeMillis().toString().takeLast(10)}"
                onNavigate(AppRoutes.P14)
            })
        }
    }

    if (showTalentSheet) {
        AppBottomSheet("选择指定达人", onDismiss = { showTalentSheet = false }) {
            SettingRowItem("系统秒派（最快 30s 接单）", trailingText = if (c.talentName == "系统秒派") "已选" else null, showChevron = false, onClick = {
                store.checkout = c.copy(talentName = "系统秒派"); showTalentSheet = false
            })
            store.talents.forEach { t ->
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem(
                    title = t.name,
                    subtitle = "${t.badgeTier} · ${if (t.priceIncreaseRate > 0) "指定 +${t.priceIncreaseRate}%" else "免指定费"}",
                    leading = { UserAvatar(t.avatar, size = 34.dp, imageUrl = t.avatarUrl.ifBlank { null }) },
                    trailingText = if (c.talentName == t.name) "已选" else null,
                    trailingColor = AppColors.EmeraldText,
                    showChevron = false,
                    onClick = { store.checkout = c.copy(talentName = t.name, talentSurchargeRate = t.priceIncreaseRate); showTalentSheet = false }
                )
            }
        }
    }

    if (showCouponSheet) {
        AppBottomSheet("选择优惠券", onDismiss = { showCouponSheet = false }) {
            listOf(10.0 to "满 ¥50 减 ¥10（通用券）", 20.0 to "S38 赛季满 ¥68 减 ¥20", 0.0 to "不使用优惠券").forEachIndexed { i, (amt, label) ->
                if (i > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem(
                    title = label,
                    trailingText = if (c.coupon == amt) "已选" else null,
                    trailingColor = AppColors.Crimson,
                    showChevron = false,
                    onClick = { store.checkout = c.copy(coupon = amt); showCouponSheet = false }
                )
            }
        }
    }
}

/* ==================== P14 微信收银台（实时倒计时） ==================== */
@Composable
fun CashierScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var remainSec by remember { mutableIntStateOf(898) }
    LaunchedEffect(Unit) {
        while (remainSec > 0) {
            delay(1000)
            remainSec -= 1
        }
    }
    val mm = (remainSec / 60).toString().padStart(2, '0')
    val ss = (remainSec % 60).toString().padStart(2, '0')

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("收银台", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.weight(1f).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("剩余支付时间", fontSize = 13.sp, color = AppColors.Crimson, fontWeight = FontWeight.SemiBold)
                ElasticNumberTicker("$mm:$ss", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
            }
            Text("¥${store.lastPayAmount.toYuan()}", fontSize = 38.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp, bottom = 26.dp))
            SurfaceCard {
                SettingRowItem(
                    title = "微信支付（服务商直连分账）",
                    subtitle = "安全合规 · 未开局支持原路退回",
                    leading = { Client3DIcon(Client3DIconType.SHIELD, 28.dp) },
                    showChevron = false,
                    trailingContent = { Icon(Icons.Rounded.CheckCircle, null, tint = AppColors.Emerald, modifier = Modifier.size(22.dp)) }
                )
            }
        }
        Box(modifier = Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().padding(16.dp)) {
            PrimaryButton("微信支付 ¥${store.lastPayAmount.toYuan()}", pill = true, onClick = {
                store.orders.add(
                    0,
                    OrderItem(store.lastOrderNo, store.checkout.title, store.checkout.sku, store.checkout.talentName, "林夏", store.lastPayAmount, "进行中", "待开局", store.checkout.image)
                )
                onNavigate(AppRoutes.P15)
            })
        }
    }
}

/* ==================== P15 支付成功 ==================== */
@Composable
fun PaySuccessScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.CheckCircle, null, tint = AppColors.Emerald, modifier = Modifier.size(82.dp))
        Spacer(Modifier.height(16.dp))
        Text("支付成功", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("¥${store.lastPayAmount.toYuan()} · ${store.lastOrderNo}", fontSize = 13.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(30.dp))
        PrimaryButton("查看订单", pill = true, onClick = { onNavigate(AppRoutes.P17) })
        Spacer(Modifier.height(12.dp))
        OutlineButton("返回首页", modifier = Modifier.fillMaxWidth(), onClick = { onNavigate(AppRoutes.T1) })
    }
}

/* ==================== P17 我的订单（验收/原路退款二次确认 + 评价底部抽屉） ==================== */
@Composable
fun MyOrdersScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit = {}) {
    val tabs = remember { listOf("全部", "待支付", "进行中", "待验收", "已完成", "售后") }
    val list = remember(store.orders.toList(), store.p17Tab) {
        store.orders.filter { store.p17Tab == "全部" || it.status.contains(store.p17Tab) || (store.p17Tab == "售后" && it.status.contains("退款")) }
    }
    var reviewOrder by remember { mutableStateOf<OrderItem?>(null) }
    var reviewStars by remember { mutableIntStateOf(5) }
    var reviewText by remember { mutableStateOf("") }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("我的订单", onBack = onBack, bordered = true)
        Box(modifier = Modifier.background(AppColors.BgSurface)) {
            SlidingUnderlineTabs(tabs, store.p17Tab, { store.p17Tab = it }, showBottomDivider = true)
        }
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; delay(680); refreshing = false } },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                items(list.indices.toList(), key = { list[it].id }) { idx ->
                    val o = list[idx]
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .scrollReveal(key = o.id, index = idx)
                            .padding(vertical = 14.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(o.id, fontSize = 12.sp, color = AppColors.InkMuted)
                            SoftTag(
                                o.status,
                                bg = if (o.status == "已完成") AppColors.TintGreen else if (o.status.contains("退款")) AppColors.TintRed else AppColors.TintBlue,
                                fg = if (o.status == "已完成") AppColors.EmeraldText else if (o.status.contains("退款")) AppColors.Crimson else AppColors.VoiceBlue
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppImage(o.image, o.title, imageUrl = o.imageUrl.ifBlank { null }, modifier = Modifier.size(64.dp).clip(IosRoundedShape(8.dp)))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(o.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                Text("达人 ${o.talent} · ${o.progress}", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 4.dp))
                            }
                            Text("¥${o.amount.toYuan()}", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.Crimson)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (o.status == "进行中" || o.status == "待验收") {
                                OutlineButton("申请原路退", compact = true, onClick = {
                                    store.showConfirm(
                                        title = "申请微信原路退款？",
                                        description = "提交后将进入商家异人审核，通过后 ¥${o.amount.toYuan()} 原路退回至您的微信支付账户。",
                                        confirmText = "提交申请",
                                        danger = true,
                                        onConfirm = {
                                            val i = store.orders.indexOf(o)
                                            if (i >= 0) store.orders[i] = o.copy(status = "退款审核中", progress = "原路退审中")
                                            store.showToast("已提交原路退款申请")
                                        }
                                    )
                                })
                                Spacer(Modifier.width(8.dp))
                                PrimaryButton("确认验收", compact = true, onClick = {
                                    store.showConfirm(
                                        title = "确认验收该订单？",
                                        description = "验收「${o.title}」后，款项将通过微信直连分账结算给达人，无法撤销。",
                                        confirmText = "确认验收",
                                        onConfirm = {
                                            val i = store.orders.indexOf(o)
                                            if (i >= 0) store.orders[i] = o.copy(status = "已完成", progress = "已验收")
                                            store.showToast("验收成功", ToastTone.SUCCESS)
                                        }
                                    )
                                })
                            } else if (o.status == "已完成") {
                                OutlineButton("评价达人", compact = true, onClick = { reviewOrder = o; reviewStars = 5; reviewText = "" })
                                Spacer(Modifier.width(8.dp))
                                PrimaryButton("再来一单", compact = true, onClick = {
                                    store.checkout = CheckoutDraft(o.title, o.sku, o.image, o.amount, false, 10.0, o.talent, "复购订单")
                                    onNavigate(AppRoutes.P13)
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
        AppBottomSheet("评价本次服务", onDismiss = { reviewOrder = null }) {
            Text("${ro.title} · 达人 ${ro.talent}", fontSize = 13.5.sp, color = AppColors.InkSecondary)
            Spacer(Modifier.height(14.dp))
            SpringStarRating(
                rating = reviewStars,
                onRatingChange = { reviewStars = it },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            SoftTextArea(reviewText, { reviewText = it }, "说说打手技术、沟通体验或上分效率...", minHeight = 88.dp)
            Spacer(Modifier.height(14.dp))
            PrimaryButton("提交 ${reviewStars} 星评价", onClick = {
                reviewOrder = null
                store.showToast("已发布 ${reviewStars} 星评价，感谢反馈", ToastTone.SUCCESS)
            })
        }
    }
}

/* ==================== P18 达人主页（与用户个人主页共用统一旗舰主页系统 + 私聊/指定底栏） ==================== */
@Composable
fun TalentProfileScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    UnifiedProfileScreen(
        store = store,
        isTalent = true,
        onBack = onBack,
        onNavigate = onNavigate
    )
}

/* ==================== P22 聊天室（支持键盘 imePadding） ==================== */
@Composable
fun ChatRoomScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).imePadding()) {
        AppTopBar(
            title = store.chatTarget,
            onBack = onBack,
            bordered = true,
            trailing = {
                SoftTag("下单", bg = AppColors.Obsidian, fg = Color.White, modifier = Modifier.clickable { onNavigate(AppRoutes.P13) })
            }
        )
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(store.chatMessages.indices.toList(), key = { it }) { idx ->
                val m = store.chatMessages[idx]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (m.fromMe) Arrangement.End else Arrangement.Start,
                    verticalAlignment = Alignment.Top
                ) {
                    if (!m.fromMe) {
                        Client3DIcon(Client3DIconType.PRESALE, 30.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Box(
                        modifier = Modifier
                            .clip(IosRoundedShape(14.dp))
                            .background(if (m.fromMe) AppColors.Obsidian else AppColors.BgSoftField)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(m.text, fontSize = 14.sp, color = if (m.fromMe) (if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White) else AppColors.InkPrimary)
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = AppColors.BorderHairline)
        Row(modifier = Modifier.fillMaxWidth().background(AppColors.BgCanvas).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("我的短ID：6391842", "现在能发车吗？").forEach { quick ->
                SoftTag(quick, bg = AppColors.TintBlue, fg = AppColors.VoiceBlue, modifier = Modifier.tactileClickable(shape = IosRoundedShape(999.dp)) { store.chatMessages.add(ChatMessage(true, quick)) })
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().background(AppColors.BgCanvas).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SoftTextField(input, { input = it }, "发送消息...", modifier = Modifier.weight(1f))
            PrimaryButton("发送", compact = true, onClick = {
                if (input.isNotBlank()) { store.chatMessages.add(ChatMessage(true, input.trim())); input = "" }
            })
        }
    }
}

/* ==================== P23 公告箱（支持分类筛选 + 点击进入独立公告详情页） ==================== */
@Composable
fun AnnouncementsScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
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
                        AppImage(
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
                            text = "${ann.author} · 阅读 ${ann.views}",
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
fun AnnouncementDetailScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ann = store.announcements.find { it.id == store.currentAnnouncementId } ?: store.announcements.first()
    val scrollState = rememberScrollState()

    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(title = "公告详情", onBack = onBack, bordered = true)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
        ) {
            // Parallax Hero Banner
            Box(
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
                    if (ann.pinned) SoftTag("官方置顶", bg = AppColors.Crimson, fg = Color.White)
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
                        text = "${ann.author} · ${ann.publishedAt}",
                        fontSize = 12.sp,
                        color = AppColors.InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 10.dp)
                    )
                    Text(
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

                // Summary callout
                Text(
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
                        Text(heading, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                        Text(body, fontSize = 13.5.sp, lineHeight = 22.sp, color = AppColors.InkSecondary)
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }

        // Bottom CTA Dock
        val ctaText = ann.ctaLabel
        val ctaTarget = ann.ctaRoute
        if (!ctaText.isNullOrBlank() && !ctaTarget.isNullOrBlank()) {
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
                PrimaryButton(ctaText, pill = true, modifier = Modifier.weight(1.35f), onClick = {
                    if (ctaTarget == AppRoutes.P22) store.chatTarget = "售前客服"
                    onNavigate(ctaTarget)
                })
            }
        }
    }
}

/* ==================== P24 排行榜（老板榜 + 打手接单/好评双子榜 + 日/周/月/总榜） ==================== */
@Composable
fun RankingScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val isBoss = store.p24Tab == "老板榜"
    val mult = when (store.p24Period) {
        "日榜" -> 0.12; "周榜" -> 0.42; "月榜" -> 1.0; else -> 3.6
    }
    val rows = remember(isBoss, store.p24Period, store.p24TalentSub) {
        if (isBoss) listOf(
            Triple("顾言深", ImageKey.AVATAR_PRO_2, "¥${(16800 * mult).toInt()}"),
            Triple("陆沉舟", ImageKey.AVATAR_PRO_3, "¥${(12400 * mult).toInt()}"),
            Triple("云起时", ImageKey.AVATAR_PRO_1, "¥${(9850 * mult).toInt()}"),
            Triple("沈清欢", ImageKey.AVATAR_PRO_2, "¥${(6200 * mult).toInt()}"),
            Triple("江屿白", ImageKey.AVATAR_PRO_3, "¥${(5420 * mult).toInt()}"),
            Triple("林知许", ImageKey.AVATAR_PRO_1, "¥${(4890 * mult).toInt()}"),
            Triple("周叙白", ImageKey.AVATAR_PRO_2, "¥${(4120 * mult).toInt()}"),
            Triple("程星野", ImageKey.AVATAR_PRO_3, "¥${(3680 * mult).toInt()}"),
            Triple("温书意", ImageKey.AVATAR_PRO_1, "¥${(3150 * mult).toInt()}"),
            Triple("季明川", ImageKey.AVATAR_PRO_2, "¥${(2740 * mult).toInt()}")
        ) else if (store.p24TalentSub == "好评") listOf(
            Triple("晚白夜", ImageKey.AVATAR_PRO_1, "99.6% 好评"),
            Triple("Ms-风铃", ImageKey.AVATAR_PRO_2, "99.5% 好评"),
            Triple("星辞", ImageKey.AVATAR_PRO_3, "99.4% 好评"),
            Triple("雾雾", ImageKey.AVATAR_PRO_2, "99.2% 好评"),
            Triple("果酱ovo", ImageKey.AVATAR_PRO_1, "99.1% 好评"),
            Triple("阿川", ImageKey.AVATAR_PRO_3, "98.9% 好评"),
            Triple("鱼鱼", ImageKey.AVATAR_PRO_1, "98.8% 好评"),
            Triple("屿阿", ImageKey.AVATAR_PRO_3, "98.7% 好评"),
            Triple("小k神", ImageKey.AVATAR_PRO_2, "98.6% 好评"),
            Triple("苏眠", ImageKey.AVATAR_PRO_1, "98.5% 好评")
        ) else listOf(
            Triple("晚白夜", ImageKey.AVATAR_PRO_1, "${(342 * mult).toInt().coerceAtLeast(12)} 单"),
            Triple("雾雾", ImageKey.AVATAR_PRO_2, "${(296 * mult).toInt().coerceAtLeast(10)} 单"),
            Triple("阿川", ImageKey.AVATAR_PRO_3, "${(254 * mult).toInt().coerceAtLeast(8)} 单"),
            Triple("Ms-风铃", ImageKey.AVATAR_PRO_2, "${(238 * mult).toInt().coerceAtLeast(7)} 单"),
            Triple("星辞", ImageKey.AVATAR_PRO_1, "${(216 * mult).toInt().coerceAtLeast(6)} 单"),
            Triple("果酱ovo", ImageKey.AVATAR_PRO_1, "${(198 * mult).toInt().coerceAtLeast(6)} 单"),
            Triple("屿阿", ImageKey.AVATAR_PRO_3, "${(182 * mult).toInt().coerceAtLeast(5)} 单"),
            Triple("鱼鱼", ImageKey.AVATAR_PRO_1, "${(165 * mult).toInt().coerceAtLeast(5)} 单"),
            Triple("小k神", ImageKey.AVATAR_PRO_2, "${(148 * mult).toInt().coerceAtLeast(4)} 单"),
            Triple("苏眠", ImageKey.AVATAR_PRO_1, "${(132 * mult).toInt().coerceAtLeast(4)} 单")
        )
    }

    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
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
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("日榜", "周榜", "月榜", "总榜").forEach { p ->
                    val active = store.p24Period == p
                    SoftTag(
                        p,
                        bg = if (active) AppColors.Obsidian else AppColors.BgSoftField,
                        fg = if (active) (if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White) else AppColors.InkSecondary,
                        modifier = Modifier.tactileClickable(shape = IosRoundedShape(999.dp)) { store.p24Period = p }
                    )
                }
            }
            if (!isBoss) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("接单", "好评").forEach { sub ->
                        val on = store.p24TalentSub == sub
                        SoftTag(
                            sub,
                            bg = if (on) AppColors.TintGold else AppColors.BgSoftField,
                            fg = if (on) AppColors.GoldText else AppColors.InkMuted,
                            modifier = Modifier.tactileClickable(shape = IosRoundedShape(999.dp)) { store.p24TalentSub = sub }
                        )
                    }
                }
            }
        }
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; delay(680); refreshing = false } },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
                item(key = "podium") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = 14.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            listOf(1 to rows[1], 0 to rows[0], 2 to rows[2]).forEach { (rankIdx, r) ->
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
                                        avatar = r.second,
                                        size = if (isFirst) 62.dp else 48.dp
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(r.first, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                                    ElasticNumberTicker(r.third, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson, modifier = Modifier.padding(top = 2.dp))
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
                    items(rows.indices.toList(), key = { "row_$it" }) { idx ->
                        val r = rows[idx]
                        Column(modifier = Modifier.scrollReveal(key = "rank_${store.p24Tab}_${store.p24Period}_$idx", index = idx)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    "${idx + 1}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (idx < 3) AppColors.GoldText else AppColors.InkMuted,
                                    modifier = Modifier.width(24.dp),
                                    textAlign = TextAlign.Center
                                )
                                UserAvatar(r.second, size = 40.dp)
                                Text(r.first, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.weight(1f))
                                ElasticNumberTicker(r.third, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = AppColors.DividerSubtle)
                        }
                    }
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
        Row(
            modifier = Modifier.fillMaxWidth().background(AppColors.BgCanvas).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("14", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                UserAvatar(store.userProfile.avatar, size = 38.dp)
                Column {
                    Text(if (store.userProfile.hideWealth) "神秘老板（已隐身）" else store.userProfile.nick, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                    Text("距上一名差 ${(320 * mult).toInt().coerceAtLeast(28)}", fontSize = 11.5.sp, color = AppColors.InkMuted)
                }
            }
            PrimaryButton("冲榜", compact = true, onClick = { onNavigate(AppRoutes.T2) })
        }
    }
}
