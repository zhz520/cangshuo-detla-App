package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject

// P10: only a live, foreground player session may display results or read this club's terms.
@Composable
fun SearchScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by lifecycle.currentStateAsState()
    if (state != Lifecycle.State.RESUMED || store.accountRole != AccountRole.PLAYER) return
    val focus = LocalFocusManager.current
    var bracket by remember(store) { mutableStateOf("不限") }
    var revision by remember(store) { mutableIntStateOf(0) }
    var submitted by remember(store) { mutableStateOf<String?>(null) }
    fun submit(value: String) {
        focus.clearFocus()
        store.searchQuery = value.trim()
        submitted = store.searchQuery.takeIf { it.isNotEmpty() }
        revision++
    }
    fun edit(value: String) {
        if (!validSearchTerm(value)) return store.showToast("请缩短搜索词或移除特殊字符")
        submitted = null
        store.searchQuery = value
    }

    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回",
                Modifier.clickable(onClick = onBack).padding(8.dp).size(26.dp), tint = AppColors.InkPrimary)
            SearchPillField(store.searchQuery, ::edit, "搜本店商品、游戏或达人", { submit(store.searchQuery) },
                modifier = Modifier.weight(1f), trailing = {
                    if (store.searchQuery.isNotEmpty()) Icon(Icons.Rounded.Close, "清除输入",
                        Modifier.clickable { edit("") }.padding(6.dp).size(18.dp), tint = AppColors.InkMuted)
                })
            Text("搜索", fontSize = 15.sp, color = AppColors.VoiceBlue,
                modifier = Modifier.clickable { submit(store.searchQuery) }.padding(10.dp))
        }
        val term = store.searchQuery.trim()
        val sort = store.p10SortMode
        val platform = store.p10PlatformFilter
        // Changing the request discards the old list immediately and cancels paging and detail navigation.
        val activeRevision = revision
        val activeBracket = bracket
        key(store, term, sort, platform, activeBracket, activeRevision) {
            var products by remember { mutableStateOf(emptyList<ServiceItem>()) }
            var players by remember { mutableStateOf(emptyList<JsonObject>()) }
            var moreProducts by remember { mutableStateOf(false) }
            var morePlayers by remember { mutableStateOf(false) }
            var page by remember { mutableIntStateOf(1) }
            var retry by remember { mutableIntStateOf(0) }
            var loading by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf<String?>(null) }
            var historyScope by remember { mutableStateOf<String?>(null) }
            var history by remember { mutableStateOf(emptyList<String>()) }
            var historyError by remember { mutableStateOf(false) }
            var opening by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            fun current() = scope.isActive && revision == activeRevision && bracket == activeBracket &&
                lifecycle.currentState == Lifecycle.State.RESUMED &&
                store.accountRole == AccountRole.PLAYER && store.searchQuery.trim() == term &&
                store.p10SortMode == sort && store.p10PlatformFilter == platform

            suspend fun local(action: suspend () -> List<String>) {
                try {
                    history = action()
                    historyError = false
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    history = emptyList()
                    historyError = true
                    store.showToast("本机搜索历史不可用", ToastTone.WARN)
                }
            }
            fun discard() {
                historyScope = null
                history = emptyList()
                players = emptyList()
                products = emptyList()
                morePlayers = false
                moreProducts = false
            }
            LaunchedEffect(page, retry) {
                loading = true
                error = null
                try {
                    if (term.isNotEmpty() && submitted == null && page == 1 && retry == 0) delay(400)
                    val range = when (bracket) {
                        "¥100内" -> 0L to 10000L
                        "¥100-300" -> 10001L to 30000L
                        "¥300+" -> 30001L to null
                        else -> 0L to null
                    }
                    val result = store.api.searchStore(term, page, sort = sort.name,
                        platform = platform.takeUnless { it == "全部端" }, minCents = range.first, maxCents = range.second)
                    ensureActive()
                    if (!current()) return@LaunchedEffect
                    if (historyScope != null && historyScope != result.historyScope) throw Rejected(40301)
                    historyScope = result.historyScope
                    if (page == 1 && term.isEmpty()) local { store.searchHistory.read(result.historyScope) }
                    if (page == 1 && submitted == term) {
                        submitted = null
                        local { store.searchHistory.add(result.historyScope, term) }
                    }
                    ensureActive()
                    if (!current()) return@LaunchedEffect
                    products = (products + result.products.map { item ->
                        ServiceItem(item.str("productId"), item.str("game"), item.str("platform"), item.str("title"),
                            item.str("description"), item.num("priceCents"), ImageKey.AVATAR_DOODLE,
                            imageUrl = item.str("imageUrl"))
                    }).distinctBy { it.id }
                    players = (players + result.players).distinctBy { it.str("playerId") }
                    morePlayers = result.morePlayers
                    moreProducts = result.moreProducts
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Exception) {
                    ensureActive()
                    if (e is Rejected && e.code in setOf(40100, 40301, 40302, 40907, 50300)) discard()
                    error = (e as? Rejected)?.message ?: "搜索失败"
                } finally {
                    if (isActive) loading = false
                }
            }
            fun open(id: String, player: Boolean) {
                if (!current() || opening || loading) return
                opening = true
                focus.clearFocus()
                scope.launch {
                    try {
                        if (player) store.openSearchTalent(id) { if (current() && store.searchPlayers) onNavigate(AppRoutes.P18) }
                        else store.openSearchProduct(id) { if (current() && !store.searchPlayers) onNavigate(AppRoutes.P11) }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (e: Exception) {
                        ensureActive()
                        discard()
                        error = (e as? Rejected)?.message ?: "详情暂不可用"
                    } finally { opening = false }
                }
            }

            val showingPlayers = store.searchPlayers
            fun label(name: String, size: Int, more: Boolean) =
                if (historyScope == null) name else "$name $size" + if (more) "+" else ""
            val tabs = listOf(label("商品", products.size, moreProducts), label("达人", players.size, morePlayers))
            SlidingUnderlineTabs(tabs, if (showingPlayers) tabs.last() else tabs.first(),
                { store.searchPlayers = it == tabs.last() }, showBottomDivider = true)
            if (!showingPlayers) ServiceFilterSortBar(
                sortMode = sort, onSortChange = { store.p10SortMode = it },
                platform = platform, onPlatformChange = { store.p10PlatformFilter = it },
                priceBracket = bracket, onPriceBracketChange = { bracket = it }, resultCount = products.size,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                trailing = { GridListMorphToggle(store.p10GridMode, onToggle = { store.p10GridMode = it }) }
            )
            OnDemandRefreshBox(isRefreshing = loading && revision > 0 && page == 1,
                onRefresh = { revision++ }, modifier = Modifier.weight(1f)) {
                val limit = remember(products.size) { mutableIntStateOf(products.size) }
                val namespace = historyScope
                key(showingPlayers) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (term.isEmpty() && namespace != null && (history.isNotEmpty() || historyError)) {
                            item {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (historyError) "历史不可用" else "最近搜索", fontWeight = FontWeight.SemiBold,
                                        color = AppColors.InkPrimary, modifier = Modifier.weight(1f))
                                    Text("清空", color = AppColors.InkMuted, fontSize = 13.sp,
                                        modifier = Modifier.clickable {
                                            scope.launch { local { store.searchHistory.clear(namespace) } }
                                        }.padding(8.dp))
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                                    history.forEach { value ->
                                        Text(value, fontSize = 14.sp, color = AppColors.InkSecondary, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 170.dp).clickable { submit(value) }.padding(vertical = 8.dp))
                                        Icon(Icons.Rounded.Close, "移除该搜索词", tint = AppColors.InkMuted,
                                            modifier = Modifier.clickable {
                                                scope.launch { local { store.searchHistory.remove(namespace, value) } }
                                            }.padding(10.dp).size(15.dp))
                                        Spacer(Modifier.width(12.dp))
                                    }
                                }
                            }
                        }
                        val playerHints = players.take(3).map { true to it.str("name") }
                        val productHints = products.take(3).map { false to it.title }
                        val hints = (if (showingPlayers) playerHints + productHints else productHints + playerHints)
                            .distinct().filter { it.second != term && validSearchTerm(it.second) }
                        if (hints.isNotEmpty()) item {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                hints.forEach { (player, name) ->
                                    Text((if (player) "达人 · " else "商品 · ") + name, fontSize = 13.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = AppColors.VoiceBlue,
                                        modifier = Modifier.widthIn(max = 200.dp).clickable {
                                            store.searchPlayers = player
                                            submit(name)
                                        }.padding(vertical = 9.dp))
                                }
                            }
                        }
                        if (showingPlayers) items(players, key = { it.str("playerId") }) { player ->
                            SearchPlayerRow(player) { open(player.str("playerId"), true) }
                        } else serviceMorphRows(products, limit, store.p10GridMode,
                            onServiceClick = { open(it.id, false) }, savedIds = store.likedServices,
                            onSwipeToggle = { store.p10GridMode = it })
                        val more = if (showingPlayers) morePlayers else moreProducts
                        val empty = if (showingPlayers) players.isEmpty() else products.isEmpty()
                        item {
                            val hint = when {
                                opening -> "正在核对详情…"
                                loading -> "正在搜索…"
                                error != null -> error + "，点此重试"
                                empty -> if (showingPlayers) "本店暂无匹配达人" else "本店暂无匹配商品"
                                more && page == 100 -> "匹配较多，请增加关键词"
                                more -> "查看更多"
                                else -> null
                            }
                            if (hint != null) Text(hint, fontSize = 14.sp, color = AppColors.InkMuted,
                                modifier = Modifier.fillMaxWidth().clickable(
                                    enabled = !opening && !loading && (error != null || (more && page < 100))) {
                                    if (error != null && historyScope == null) revision++
                                    else if (error != null) retry++
                                    else { loading = true; page++ }
                                }.padding(vertical = 14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchPlayerRow(player: JsonObject, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        UserAvatar(ImageKey.AVATAR_DOODLE, imageUrl = player.str("avatarUrl"), nickname = player.str("name"))
        Column(Modifier.weight(1f)) {
            Text(player.str("name"), color = AppColors.InkPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(listOf(player.str("game"), player.str("specialty")).filter { it.isNotBlank() }.joinToString(" · "),
                color = AppColors.InkMuted, fontSize = 13.sp)
        }
        val status = when (player.str("status")) {
            "IDLE" -> "在线"
            "BUSY" -> "忙碌"
            "OFF_DUTY" -> "离线"
            else -> "暂不可约"
        }
        Text(status, fontSize = 13.sp, color = AppColors.InkSecondary)
    }
}
