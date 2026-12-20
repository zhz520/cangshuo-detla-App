package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    val bracket = store.p10PriceFilter
    val playerFilter = store.p10PlayerFilter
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
            StoreSearchField(store.searchQuery, ::edit, "搜商品、游戏或达人", Modifier.weight(1f),
                focusOnEntry = store.searchQuery.isEmpty()) { submit(store.searchQuery) }
            Text("搜索", fontSize = 15.sp, color = AppColors.InkPrimary, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { submit(store.searchQuery) }.padding(12.dp))
        }
        val term = store.searchQuery.trim()
        val sort = store.p10SortMode
        val platform = store.p10PlatformFilter
        val motion = rememberResultMotion(sort, platform, bracket, store.p10GridMode, store.searchPlayers, playerFilter)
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
            fun current() = scope.isActive && revision == activeRevision && store.p10PriceFilter == activeBracket &&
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
                    val batch = result.products.map { item ->
                        ServiceItem(item.str("productId"), item.str("game"), item.str("platform"), item.str("title"),
                            item.str("description"), item.num("priceCents"), ImageKey.AVATAR_DOODLE,
                            platform = item.str("platform"), imageUrl = item.str("imageUrl"))
                    }
                    products = (if (page == 1) batch else products + batch).distinctBy { it.id }
                    players = (if (page == 1) result.players else players + result.players).distinctBy { it.str("playerId") }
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
                if (!current() || opening || loading || !store.api.policyActive) return
                opening = true
                focus.clearFocus()
                scope.launch {
                    try {
                        if (player) store.openSearchTalent(id) {
                            if (current() && store.searchPlayers && store.p10PlayerFilter == playerFilter) onNavigate(AppRoutes.P18)
                        }
                        else store.openSearchProduct(id) { if (current() && !store.searchPlayers) onNavigate(AppRoutes.P11) }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (e: Exception) {
                        ensureActive()
                        if (e is Rejected && e.code in setOf(40100, 40301, 40302, 40907, 50300)) {
                            discard()
                            error = e.message
                        } else store.showToast((e as? Rejected)?.message ?: "详情暂不可用", ToastTone.WARN)
                    } finally { opening = false }
                }
            }

            val showingPlayers = store.searchPlayers
            val visiblePlayers = remember(players, playerFilter) {
                // The search API pages both sections together. Never filter the paging source itself.
                players.filter { player ->
                    when (playerFilter) {
                        "在线" -> player.str("status") == "IDLE"
                        "忙碌" -> player.str("status") == "BUSY"
                        "离线" -> player.str("status") == "OFF_DUTY"
                        else -> true
                    }
                }
            }
            val filtered = platform != "全部端" || bracket != "不限" || sort != ServiceSortMode.RECOMMEND
            fun resetFilters() {
                if (showingPlayers) store.p10PlayerFilter = "全部"
                else {
                    store.p10PlatformFilter = "全部端"
                    store.p10SortMode = ServiceSortMode.RECOMMEND
                    store.p10PriceFilter = "不限"
                }
            }
            fun label(name: String, size: Int, more: Boolean) =
                if (historyScope == null) name else "$name $size" + if (more) "+" else ""
            val tabs = listOf(label("商品", products.size, moreProducts), label("达人", players.size, morePlayers))
            StoreTabs(tabs, if (showingPlayers) tabs.last() else tabs.first()) {
                store.searchPlayers = it == tabs.last()
            }
            if (showingPlayers) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    ChoiceStrip(listOf("全部", "在线", "忙碌", "离线"), playerFilter) { store.p10PlayerFilter = it }
                }
            } else {
                StoreFilters(sort, platform, bracket, store.p10GridMode,
                    onSort = { store.p10SortMode = it },
                    onPlatform = { store.p10PlatformFilter = it },
                    onPrice = { store.p10PriceFilter = it },
                    onGrid = { store.p10GridMode = it })
            }
            StoreRefreshBox(
                refreshing = loading || opening,
                onRefresh = {
                    // Keep the current results and scroll position under the pull header.
                    loading = true
                    page = 1
                    retry++
                },
                modifier = Modifier.weight(1f),
                loadingAt = if (opening) Alignment.Center else if (page > 1) Alignment.BottomCenter else Alignment.Center
            ) {
                val namespace = historyScope
                key(showingPlayers, playerFilter) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        if (term.isEmpty() && namespace != null && (history.isNotEmpty() || historyError)) {
                            item {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (historyError) "历史不可用" else "最近搜索", fontWeight = FontWeight.SemiBold,
                                        color = AppColors.InkPrimary, modifier = Modifier.weight(1f))
                                    Text("清空", color = AppColors.InkMuted, fontSize = 13.sp,
                                        modifier = Modifier.clickable {
                                            store.showConfirm("清空本店搜索历史？", "只清除当前账号在本机的本店记录。",
                                                confirmText = "清空", danger = true) {
                                                if (current()) scope.launch { local { store.searchHistory.clear(namespace) } }
                                            }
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
                        val games = (products.map { it.game } + players.map { it.str("game") })
                            .filter { it.isNotBlank() && validSearchTerm(it) }.distinct().take(8)
                        if (term.isEmpty() && games.isNotEmpty()) item {
                            Text("本店游戏", modifier = Modifier.padding(top = 10.dp, bottom = 4.dp), fontSize = 15.sp, color = AppColors.InkPrimary, fontWeight = FontWeight.Bold)
                            ChoiceStrip(games, "") { submit(it) }
                        }
                        if (!showingPlayers && filtered) item {
                            Text("重置筛选", fontSize = 14.sp, color = AppColors.InkPrimary,
                                modifier = Modifier.clickable { resetFilters() }.padding(vertical = 6.dp))
                        }
                        val playerHints = visiblePlayers.take(3).map { true to it.str("name") }
                        val productHints = products.take(3).map { false to it.title }
                        val hints = (if (showingPlayers) playerHints + productHints else productHints + playerHints)
                            .distinct().filter { it.second != term && validSearchTerm(it.second) }
                        if (term.isNotEmpty() && hints.isNotEmpty()) item {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                hints.forEach { (player, name) ->
                                    Text((if (player) "达人 · " else "商品 · ") + name, fontSize = 13.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = AppColors.InkPrimary,
                                        modifier = Modifier.widthIn(max = 200.dp).clickable {
                                            store.searchPlayers = player
                                            submit(name)
                                        }.padding(vertical = 9.dp))
                                }
                            }
                        }
                        if (showingPlayers) items(visiblePlayers, key = { it.str("playerId") }) { player ->
                            SearchPlayerRow(player, motion) { open(player.str("playerId"), true) }
                        } else storeProductRows(products, store.likedServices, store.p10GridMode, motion, inset = 0.dp) {
                            open(it.id, false)
                        }
                        val more = if (showingPlayers) morePlayers else moreProducts
                        val empty = if (showingPlayers) visiblePlayers.isEmpty() else products.isEmpty()
                        val narrowed = if (showingPlayers) playerFilter != "全部" else filtered
                        item {
                            if (loading || opening) return@item
                            if (empty && !more && error == null) {
                                EmptyResult(if (showingPlayers) "本店暂无匹配达人" else "本店暂无匹配商品",
                                    action = if (narrowed) "重置筛选" else if (term.isNotEmpty()) "清空关键词" else "刷新") {
                                    if (narrowed) resetFilters() else submit("")
                                }
                                return@item
                            }
                            val hint = when {
                                error != null -> error + "，点此重试"
                                more && page == 100 -> "匹配较多，请增加关键词"
                                empty && more -> "继续查找"
                                more -> "查看更多"
                                else -> null
                            }
                            if (hint != null) Text(hint, fontSize = 14.sp, color = AppColors.InkMuted,
                                modifier = Modifier.fillMaxWidth().clickable(
                                    enabled = error != null || (more && page < 100)) {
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
private fun SearchPlayerRow(player: JsonObject, modifier: Modifier, open: () -> Unit) {
    Row(modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val avatar = player.str("avatarUrl")
        if (avatar.isBlank()) NicknameAvatar(player.str("name"), 52.dp, Modifier.clip(CircleShape))
        else StoreArtwork(avatar, Modifier.size(52.dp).clip(CircleShape), player.str("name"))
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
        Text(status, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            color = if (player.str("status") == "IDLE") AppColors.EmeraldText else AppColors.InkSecondary)
    }
}
