package cn.zhanxingge.club.feature.playerstore

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.StarLoading
import cn.zhanxingge.club.core.designsystem.components.AppImageCache
import cn.zhanxingge.club.core.designsystem.components.GridListMorphToggle
import cn.zhanxingge.club.core.designsystem.components.LocalTabActive
import cn.zhanxingge.club.core.designsystem.components.OnDemandRefreshBox
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.ServiceItem
import cn.zhanxingge.club.core.model.ServiceSortMode
import cn.zhanxingge.club.core.model.toYuan

// Unified visual tokens for all 5 player tabs:
// Page margin 16dp, card spacing 12dp, card inner padding 14dp, radius 14dp, module spacing 20dp.
internal object StoreLayout {
    val inset = 16.dp
    val gap = 12.dp
    val cardPadding = 14.dp
    val moduleGap = 20.dp
    val thumbnail = 86.dp
    val talentAvatar = 72.dp
    val buttonHeight = 32.dp
    val corner = RoundedCornerShape(14.dp)
    val mediaCorner = RoundedCornerShape(10.dp)
    val chipCorner = RoundedCornerShape(6.dp)
    val pageTitle = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
    val sectionTitle = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
    val title = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
    val body = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal)
    val meta = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
    val price = TextStyle(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun creamTopBrush(): Brush = Brush.verticalGradient(
    colors = listOf(AppColors.BgCreamTop, AppColors.BgCreamMid, AppColors.BgCanvas)
)

@Composable
internal fun BrandActionPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .height(StoreLayout.buttonHeight)
            .clip(shape)
            .background(AppColors.Gold)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = TextStyle(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.ObsidianOnDark,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun SoftTagChip(
    text: String,
    bg: Color = if (AppColors.darkMode) Color(0xFF252A36) else Color(0xFFF2F3F5),
    fg: Color = AppColors.InkSecondary,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(StoreLayout.chipCorner)
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = TextStyle(
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Normal,
                color = fg,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun PriceText(cents: Long, modifier: Modifier = Modifier) {
    val yuan = cents.toYuan()
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold)) {
                append("¥ ")
            }
            withStyle(SpanStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)) {
                append(yuan)
            }
        },
        color = AppColors.InkPrimary,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
    )
}

@Composable
internal fun StoreWhiteCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(StoreLayout.cardPadding),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(StoreLayout.corner)
            .background(AppColors.BgSurface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content
    )
}

// 只有手势触发的请求才拉开刷新头。首屏加载和后台轮询不能推走已有内容。
@Composable
internal fun StoreRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier,
    loadingAt: Alignment?,
    headerColor: Color = AppColors.BgCanvas,
    content: @Composable BoxScope.() -> Unit
) {
    val active = LocalTabActive.current
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(active, refreshing, pulled) {
        if (pulled && (!active || !refreshing)) pulled = false
    }
    OnDemandRefreshBox(
        isRefreshing = active && pulled && refreshing,
        onRefresh = {
            if (active && !refreshing && !pulled) {
                pulled = true
                onRefresh()
            }
        },
        modifier = modifier.fillMaxWidth(),
        headerBackgroundColor = headerColor,
        showHeaderDivider = false
    ) {
        content()
        if (active && refreshing && !pulled && loadingAt != null) {
            StarLoading(Modifier.align(loadingAt).padding(vertical = StoreLayout.gap))
        }
    }
}

// 一次操作只驱动当前可见的结果行，不因初次组合、滚动、刷新或切换底部 Tab 重播。
@Composable
internal fun rememberResultMotion(vararg selection: Any?): Modifier {
    val active = LocalTabActive.current
    val progress = remember { Animatable(1f) }
    val keys = selection.toList()
    var previous by remember { mutableStateOf(keys) }
    LaunchedEffect(active, keys) {
        val changed = previous != keys
        previous = keys
        if (changed && active) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(280))
        } else {
            progress.snapTo(1f)
        }
    }
    return Modifier.graphicsLayer {
        translationX = 10.dp.toPx() * (1f - progress.value)
        alpha = 0.28f + 0.72f * progress.value
    }
}

@Composable
internal fun StoreTabs(
    labels: List<String>,
    selected: String,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
    onSelect: (String) -> Unit
) {
    val index = labels.indexOf(selected).coerceAtLeast(0)
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = index)
    LaunchedEffect(index) {
        val info = scroll.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null || item.offset < info.viewportStartOffset || item.offset + item.size > info.viewportEndOffset) {
            scroll.animateScrollToItem(index)
        }
    }
    LazyRow(
        state = scroll,
        modifier = modifier.selectableGroup(),
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        itemsIndexed(labels) { _, label ->
            val checked = label == selected
            Column(
                Modifier
                    .selectable(checked, role = Role.Tab) { if (!checked) onSelect(label) }
                    .heightIn(min = 40.dp)
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    label,
                    fontSize = 15.sp,
                    maxLines = 1,
                    fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal,
                    color = if (checked) AppColors.InkPrimary else AppColors.InkSecondary
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .size(width = 20.dp, height = 3.dp)
                        .background(
                            if (checked) AppColors.Gold else Color.Transparent,
                            CircleShape
                        )
                )
            }
        }
    }
}

@Composable
internal fun StoreFilters(
    sort: ServiceSortMode,
    platform: String,
    price: String,
    grid: Boolean,
    onSort: (ServiceSortMode) -> Unit,
    onPlatform: (String) -> Unit,
    onPrice: (String) -> Unit,
    onGrid: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterMenu(
            value = sort,
            choices = listOf(ServiceSortMode.RECOMMEND, ServiceSortMode.SALES, ServiceSortMode.NEWEST),
            default = ServiceSortMode.RECOMMEND,
            title = "综合排序",
            modifier = Modifier.weight(1.05f),
            onSelect = onSort
        ) {
            when (it) {
                ServiceSortMode.RECOMMEND -> "综合排序"
                ServiceSortMode.SALES -> "销量优先"
                ServiceSortMode.NEWEST -> "最新上架"
                else -> it.label
            }
        }
        FilterMenu(
            value = platform,
            choices = listOf("全部端", "手游", "端游"),
            default = "全部端",
            title = "平台",
            modifier = Modifier.weight(0.85f),
            onSelect = onPlatform
        ) { if (it == "全部端") "全部平台" else it }
        // Price toggle / bracket menu
        val priceSortActive = sort == ServiceSortMode.PRICE_ASC || sort == ServiceSortMode.PRICE_DESC
        val priceLabel = when {
            sort == ServiceSortMode.PRICE_ASC -> "价格 ↑"
            sort == ServiceSortMode.PRICE_DESC -> "价格 ↓"
            price != "不限" -> price
            else -> "价格"
        }
        Row(
            Modifier
                .weight(0.95f)
                .heightIn(min = 40.dp)
                .clickable(role = Role.Button) {
                    val next = if (sort == ServiceSortMode.PRICE_ASC) ServiceSortMode.PRICE_DESC else ServiceSortMode.PRICE_ASC
                    onPrice("不限")
                    onSort(next)
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = priceLabel,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (priceSortActive || price != "不限") AppColors.InkPrimary else AppColors.InkSecondary,
                fontWeight = if (priceSortActive || price != "不限") FontWeight.SemiBold else FontWeight.Normal
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                Icons.Rounded.SwapVert,
                contentDescription = "价格排序",
                modifier = Modifier.size(15.dp),
                tint = if (priceSortActive) AppColors.InkPrimary else AppColors.InkMuted
            )
        }
        GridListMorphToggle(
            isGrid = grid,
            onToggle = onGrid,
            modifier = Modifier
                .size(40.dp)
                .semantics { contentDescription = if (grid) "切换到列表" else "切换到双列" }
        )
    }
}

@Composable
internal fun <T> FilterMenu(
    value: T, choices: List<T>, default: T, title: String,
    modifier: Modifier, onSelect: (T) -> Unit, label: (T) -> String
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clickable(role = Role.Button) { expanded = true },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (value == default) title else label(value),
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
                color = if (value == default) AppColors.InkSecondary else AppColors.InkPrimary,
                fontWeight = if (value == default) FontWeight.Normal else FontWeight.SemiBold
            )
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = AppColors.InkMuted)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = StoreLayout.corner,
            containerColor = AppColors.BgSurface
        ) {
            choices.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option), fontSize = 14.sp, color = AppColors.InkPrimary) },
                    trailingIcon = {
                        if (value == option) Icon(Icons.Rounded.Check, "已选", Modifier.size(18.dp), tint = AppColors.InkPrimary)
                    },
                    onClick = { expanded = false; onSelect(option) }
                )
            }
        }
    }
}

@Composable
internal fun StoreSearchField(
    query: String,
    edit: (String) -> Unit,
    hint: String,
    modifier: Modifier,
    focusOnEntry: Boolean = false,
    surfaceColor: Color = AppColors.BgSoftField,
    cornerRadius: Dp = 20.dp,
    onSearch: () -> Unit = {}
) {
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (focusOnEntry) focus.requestFocus() }
    BasicTextField(
        value = query,
        onValueChange = edit,
        singleLine = true,
        modifier = modifier.focusRequester(focus),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { manager.clearFocus(); onSearch() }),
        textStyle = TextStyle(fontSize = 14.sp, color = AppColors.InkPrimary),
        cursorBrush = SolidColor(AppColors.InkPrimary),
        decorationBox = { input ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(cornerRadius))
                    .background(surfaceColor)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = AppColors.InkMuted)
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(
                        hint,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = AppColors.InkMuted
                    )
                    input()
                }
                if (query.isNotEmpty()) Icon(
                    Icons.Rounded.Close,
                    "清除输入",
                    modifier = Modifier.size(38.dp).clickable { edit(""); focus.requestFocus() }.padding(10.dp),
                    tint = AppColors.InkMuted
                )
            }
        }
    )
}

@Composable
internal fun StoreSearchPlaceholderBar(
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    surfaceColor: Color = if (AppColors.darkMode) AppColors.BgSoftField else Color(0xFFECEEF1),
    cornerRadius: Dp = 12.dp
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(cornerRadius))
            .background(surfaceColor)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = AppColors.InkMuted)
        Text(
            text = hint,
            fontSize = 14.sp,
            color = AppColors.InkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// 与 AppImage 共用当前会话的媒体缓存，不为每个封面启动常驻扫光动画。
@Composable
internal fun StoreArtwork(url: String, modifier: Modifier, description: String? = null, size: Int = 360) {
    val active = LocalTabActive.current
    var bitmap by remember(url, size) { mutableStateOf(AppImageCache.preview(url)) }
    LaunchedEffect(url, size, active) {
        if (active && url.isNotBlank()) AppImageCache.loadRemote(url, size)?.let { bitmap = it }
    }
    Box(modifier.background(AppColors.Gold.copy(alpha = 0.08f))) {
        bitmap?.let { Image(it, description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

// 数据已经按页合并进内存，LazyColumn 只组合可见行，不再对同一份数据做第二次手动分页。
internal fun LazyListScope.storeProductRows(
    products: List<ServiceItem>,
    savedIds: Set<String>,
    grid: Boolean,
    motion: Modifier,
    inset: Dp = StoreLayout.inset,
    onConsult: ((ServiceItem) -> Unit)? = null,
    open: (ServiceItem) -> Unit
) {
    val columns = if (grid) 2 else 1
    items(
        count = (products.size + columns - 1) / columns,
        key = { "products:$columns:${products[it * columns].id}" },
        contentType = { columns }
    ) { row ->
        if (grid) {
            Row(
                motion
                    .fillMaxWidth()
                    .padding(horizontal = inset)
                    .padding(top = if (row == 0) 4.dp else 0.dp, bottom = StoreLayout.gap),
                horizontalArrangement = Arrangement.spacedBy(StoreLayout.gap)
            ) {
                repeat(2) { column ->
                    val item = products.getOrNull(row * 2 + column)
                    if (item == null) Spacer(Modifier.weight(1f))
                    else ProductGridCard(
                        item = item,
                        saved = item.id in savedIds,
                        onOpen = { open(item) },
                        onConsult = { (onConsult ?: open)(item) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        } else {
            val item = products[row]
            Box(
                motion
                    .fillMaxWidth()
                    .padding(horizontal = inset)
                    .padding(top = if (row == 0) 4.dp else 0.dp, bottom = StoreLayout.gap)
            ) {
                StoreWhiteCard(onClick = { open(item) }) {
                    ProductListRowContent(
                        item = item,
                        saved = item.id in savedIds,
                        onConsult = { (onConsult ?: open)(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ProductGridCard(
    item: ServiceItem,
    saved: Boolean,
    onOpen: () -> Unit,
    onConsult: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(StoreLayout.corner)
            .background(AppColors.BgSurface)
            .clickable(onClick = onOpen)
    ) {
        StoreArtwork(
            url = item.imageUrl,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            description = item.title
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.title,
                    style = StoreLayout.title,
                    color = AppColors.InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val badge = item.platform.ifBlank { item.game }.takeIf { it.isNotBlank() && it != item.title }
                if (badge != null) {
                    SoftTagChip(badge)
                } else if (saved) {
                    SoftTagChip("已收藏", bg = AppColors.GoldSoft, fg = AppColors.GoldText)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PriceText(item.price)
                BrandActionPill(text = "下单", onClick = onConsult)
            }
        }
    }
}

@Composable
internal fun ProductListRowContent(
    item: ServiceItem,
    saved: Boolean,
    onConsult: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StoreLayout.gap)
    ) {
        StoreArtwork(
            url = item.imageUrl,
            modifier = Modifier
                .size(StoreLayout.thumbnail)
                .clip(StoreLayout.mediaCorner),
            description = item.title
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = StoreLayout.thumbnail),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = item.title,
                    style = StoreLayout.title,
                    color = AppColors.InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val badge = item.platform.ifBlank { item.game }.takeIf { it.isNotBlank() && it != item.title }
                    if (badge != null) SoftTagChip(badge)
                    if (saved) SoftTagChip("已收藏", bg = AppColors.GoldSoft, fg = AppColors.GoldText)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PriceText(item.price)
                BrandActionPill(text = "下单", onClick = onConsult)
            }
        }
    }
}
