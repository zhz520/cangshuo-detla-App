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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.KeyboardArrowDown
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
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

// Shared rhythm for the storefront, talent directory, inbox and account.
internal object StoreLayout {
    val inset = 16.dp
    val gap = 12.dp
    val thumbnail = 96.dp
    val corner = RoundedCornerShape(12.dp)
    val title = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val meta = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val price = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
}

// 只有手势触发的请求才拉开刷新头。首屏加载和后台轮询不能推走已有内容。
@Composable
internal fun StoreRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier,
    loadingAt: Alignment?,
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
        modifier = modifier.fillMaxWidth()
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
            progress.animateTo(1f, tween(320))
        } else {
            progress.snapTo(1f)
        }
    }
    return Modifier.graphicsLayer {
        translationX = 12.dp.toPx() * (1f - progress.value)
        alpha = 0.24f + 0.76f * progress.value
    }
}

@Composable
internal fun StoreTabs(labels: List<String>, selected: String, onSelect: (String) -> Unit) {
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
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        itemsIndexed(labels) { _, label ->
            val checked = label == selected
            Box(
                Modifier.selectable(checked, role = Role.Tab) { if (!checked) onSelect(label) }
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, fontSize = 16.sp, maxLines = 1,
                    fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                    color = if (checked) AppColors.InkPrimary else AppColors.InkMuted)
                if (checked) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp)
                    .size(width = 22.dp, height = 4.dp).background(AppColors.Gold, RoundedCornerShape(2.dp)))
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
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterMenu(sort, ServiceSortMode.entries, ServiceSortMode.RECOMMEND, "综合排序",
            Modifier.weight(1.1f), onSort) {
            when (it) {
                ServiceSortMode.PRICE_ASC -> "价格升序"
                ServiceSortMode.PRICE_DESC -> "价格降序"
                else -> it.label
            }
        }
        FilterMenu(platform, listOf("全部端", "手游", "端游"), "全部端", "平台",
            Modifier.weight(0.85f), onPlatform) { if (it == "全部端") "全部平台" else it }
        FilterMenu(price, listOf("不限", "¥100内", "¥100-300", "¥300+"), "不限", "价格",
            Modifier.weight(1.2f), onPrice) {
            when (it) {
                "不限" -> "不限价格"
                "¥100内" -> "¥100 以内"
                "¥300+" -> "超过 ¥300"
                else -> it
            }
        }
        GridListMorphToggle(grid, onGrid, Modifier.size(48.dp).semantics {
            contentDescription = if (grid) "切换到列表" else "切换到双列"
        })
    }
}

@Composable
private fun <T> FilterMenu(
    value: T, choices: List<T>, default: T, title: String,
    modifier: Modifier, onSelect: (T) -> Unit, label: (T) -> String
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { expanded = true }
            .padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (value == default) title else label(value), fontSize = 14.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                color = if (value == default) AppColors.InkSecondary else AppColors.InkPrimary,
                fontWeight = if (value == default) FontWeight.Normal else FontWeight.SemiBold)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = AppColors.InkMuted)
        }
        DropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(16.dp), containerColor = AppColors.BgSurface
        ) {
            choices.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option), fontSize = 15.sp, color = AppColors.InkPrimary) },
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
    query: String, edit: (String) -> Unit, hint: String, modifier: Modifier,
    focusOnEntry: Boolean = false, onSearch: () -> Unit = {}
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
        textStyle = TextStyle(fontSize = 15.sp, color = AppColors.InkPrimary),
        cursorBrush = SolidColor(AppColors.InkPrimary),
        decorationBox = { input ->
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                .background(AppColors.BgSoftField, RoundedCornerShape(24.dp)).padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = AppColors.InkMuted)
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, fontSize = 14.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = AppColors.InkMuted)
                    input()
                }
                if (query.isNotEmpty()) Icon(Icons.Rounded.Close, "清除输入",
                    modifier = Modifier.size(42.dp).clickable { edit(""); focus.requestFocus() }.padding(12.dp),
                    tint = AppColors.InkMuted)
            }
        }
    )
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
    open: (ServiceItem) -> Unit
) {
    val columns = if (grid) 2 else 1
    items(
        count = (products.size + columns - 1) / columns,
        key = { "products:$columns:${products[it * columns].id}" },
        contentType = { columns }
    ) { row ->
        if (grid) {
            Row(motion.fillMaxWidth().padding(horizontal = inset, vertical = StoreLayout.gap),
                horizontalArrangement = Arrangement.spacedBy(StoreLayout.gap)) {
                repeat(2) { column ->
                    val item = products.getOrNull(row * 2 + column)
                    if (item == null) Spacer(Modifier.weight(1f))
                    else Column(Modifier.weight(1f).clickable { open(item) }) {
                        StoreArtwork(item.imageUrl,
                            Modifier.fillMaxWidth().aspectRatio(1.26f).clip(StoreLayout.corner))
                        ProductSummary(item, item.id in savedIds, compact = true)
                    }
                }
            }
        } else {
            val item = products[row]
            Row(motion.fillMaxWidth().clickable { open(item) }.padding(horizontal = inset, vertical = StoreLayout.gap),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(StoreLayout.gap)) {
                StoreArtwork(item.imageUrl,
                    Modifier.size(StoreLayout.thumbnail).clip(StoreLayout.corner))
                Column(Modifier.weight(1f)) {
                    ProductSummary(item, item.id in savedIds, compact = false)
                }
            }
            if (row < products.lastIndex) HorizontalDivider(Modifier.padding(start = inset + StoreLayout.thumbnail + StoreLayout.gap, end = inset),
                thickness = 0.5.dp, color = AppColors.DividerSubtle)
        }
    }
}

@Composable
private fun ProductSummary(item: ServiceItem, saved: Boolean, compact: Boolean) {
    Text(item.title, style = StoreLayout.title, color = AppColors.InkPrimary,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = if (compact) 8.dp else 0.dp))
    val meta = listOf(item.platform, item.game).filter { it.isNotBlank() && it != item.title }.distinct()
    if (saved || meta.isNotEmpty()) Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        if (saved) Text("已收藏", color = AppColors.InkPrimary, fontSize = 11.sp,
            modifier = Modifier.background(AppColors.Gold.copy(alpha = 0.26f), RoundedCornerShape(5.dp))
                .padding(horizontal = 5.dp, vertical = 1.dp))
        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = StoreLayout.meta,
            color = AppColors.InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (!compact && item.desc.isNotBlank() && item.desc != item.title) {
        Text(item.desc, color = AppColors.InkMuted, style = StoreLayout.meta, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("¥${item.price.toYuan()}", color = AppColors.InkPrimary, style = StoreLayout.price, maxLines = 1)
        if (item.salesCount > 0) Text("已售 ${item.salesCount}", color = AppColors.InkMuted,
            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
