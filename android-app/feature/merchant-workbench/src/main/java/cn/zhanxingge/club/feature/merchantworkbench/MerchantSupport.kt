package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.JsonObject

// 只在前台接收增量通知。合并突发信号，重连后从 HTTP 游标追回间隙，不信任帧内数据。
private suspend fun observeSupport(client: ClubApi, room: Long?, wake: Channel<Unit>,
                                   refresh: suspend () -> Unit): Unit = coroutineScope {
    launch {
        var retry = 1000L
        while (isActive) {
            try {
                client.supportSignals(room).conflate().collect {
                    retry = 1000L
                    wake.trySend(Unit)
                }
            } catch (denied: Rejected) { throw denied }
            catch (_: IOException) { /* HTTP 恢复仍可用 */ }
            delay(retry)
            retry = (retry * 2).coerceAtMost(30000L)
        }
    }
    launch {
        while (isActive) {
            wake.trySend(Unit)
            delay(30000)
        }
    }
    for (signal in wake) refresh()
}

@Composable
internal fun SupportQueue(state: MerchantData): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var ready by remember(state) { mutableStateOf(false) }
    LaunchedEffect(state, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                observeSupport(state.client, null, Channel(Channel.CONFLATED)) {
                    snapshotFlow { state.fetching }.first { !it }
                    state.reload()
                    ready = state.error.isEmpty()
                    if (!ready) state.data = body()
                }
            } catch (e: Rejected) {
                state.error = "请确认当前店铺、接待权限及上班状态"
            } finally {
                ready = false
                state.data = body()
            }
        }
    }
    return ready
}

private class SupportRoom(val state: MerchantData, val id: Long) {
    val feed = SupportFeed(state.client, id)
    val wake = Channel<Unit>(Channel.CONFLATED)
    var draft by mutableStateOf("")
    var ready by mutableStateOf(false)
    var denied by mutableStateOf(false)
    var issue by mutableStateOf("")
    var candidates by mutableStateOf<List<JsonObject>?>(null)
    var recent by mutableStateOf<List<JsonObject>>(emptyList())
    var older by mutableStateOf<List<JsonObject>?>(null)
    private var cursor: Long? = null
    private var retry: Pair<String,String>? = null

    fun detach() {
        denied = true
        draft = ""
        retry = null
        clear()
        if (state.store.activeCsBossId.split(':').getOrNull(1) == id.toString()) state.store.activeCsBossId = ""
    }

    fun clear() {
        ready = false
        candidates = null
        recent = emptyList()
        older = null
        cursor = null
    }

    suspend fun refresh() {
        try {
            if (denied) return
            val more = feed.catchUp(cursor) { page ->
                recent = (recent + page).takeLast(300)
                cursor = page.last().num("messageId")
            }
            if (cursor == null) cursor = 0L
            ready = true
            issue = ""
            if (more) {
                delay(1000)
                wake.trySend(Unit)
            }
        } catch (e: Rejected) {
            if (e.code in setOf(40100,40301,40302,40400)) throw e
            issue = e.message.orEmpty()
        } catch (_: IOException) { issue = "连接中断，正在重试" }
    }

    fun earlier() {
        val before = (older ?: recent).firstOrNull()?.num("messageId") ?: return
        state.run {
            try {
                val page = feed.older(before)
                if (ready && !denied && page.isNotEmpty()) older = page
            } catch (e: Rejected) {
                if (e.code in setOf(40100,40301,40302,40400)) detach()
                throw e
            }
        }
    }

    fun send() {
        val text = draft.trim()
        if (!ready || denied || text.isEmpty()) return
        state.run {
            val key = retry?.takeIf { it.first == text }?.second ?: UUID.randomUUID().toString()
            retry = text to key
            try {
                feed.reply(text, key)
                if (draft.trim() == text) draft = ""
                retry = null
                older = null
                wake.trySend(Unit)
            } catch (e: Rejected) {
                if (e.code in setOf(40100,40301,40302,40400,40907)) detach()
                throw e
            }
        }
    }
}

@Composable
fun MerchantCsChatScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val parts = store.activeCsBossId.split(':')
    val id = parts.getOrNull(1)?.toLongOrNull()
    if (id == null || id <= 0) {
        AppTopBar("请从接待队列选择会话", onBack = onBack)
        return
    }
    key(store.api, id) {
        val state = merchantData(store, "")
        val room = remember(state, id) { SupportRoom(state, id) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val scroll = rememberLazyListState()
        LaunchedEffect(room, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    coroutineScope {
                        launch {
                            snapshotFlow {
                                if (room.ready && room.older == null)
                                    scroll.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long }.maxOrNull()
                                else null
                            }.distinctUntilChanged().collectLatest { visible ->
                                if (visible != null) room.feed.markRead(visible)
                            }
                        }
                        observeSupport(state.client, id, room.wake) { room.refresh() }
                    }
                } catch (_: Rejected) { room.detach() }
                finally { room.clear() }
            }
        }
        Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).imePadding()) {
            AppTopBar(if (room.ready) "老板 "+parts.first() else "客服接待", onBack = onBack, trailing = {
                if (room.ready && parts.last() == "PRESALE") LockButton(state, parts.first())
            })
            if (room.issue.isNotEmpty()) OutlineButton(room.issue+" · 重试", { room.wake.trySend(Unit) }, compact = true)
            if (!room.ready) {
                if (room.issue.isEmpty()) InlineRegionSkeleton()
                return@Column
            }
            Options(listOf("代客建单","转接","结束接待")) {
                if (it == "代客建单") onNavigate(AppRoutes.M2_NEW)
                else if (it == "转接") state.run {
                    val result = state.client.get(MERCHANT+"conversations/$id/transfer-targets").rows()
                    if (room.ready && !room.denied) room.candidates = result
                }
                else store.showConfirm("结束接待？", "当前会话将不能继续发送消息。", onConfirm = {
                    if (room.ready && !room.denied) state.send("conversations/$id/close", success = "已结束接待") { onBack() }
                })
            }
            room.candidates?.let { targets ->
                AppBottomSheet("转给本店在岗客服", onDismiss = { room.candidates = null }) {
                    LazyColumn {
                        if (targets.isEmpty()) item { Caption("暂无其他可接待的客服") }
                        items(targets, key = { it.num("staffId") }) { employee ->
                            val staff = employee.num("staffId")
                            val label = employee.str("name")+" #"+staff
                            SettingRowItem(label, onClick = {
                                room.candidates = null
                                store.showConfirm("转给 $label？", "对方将接收本会话历史。现有 5 小时业绩归属和到期时间不变。", onConfirm = {
                                    if (room.ready && !room.denied) state.send("conversations/$id/transfer",
                                        body("staffId" to staff), success = "已转接") { room.detach(); onBack() }
                                })
                            })
                        }
                    }
                }
            }
            val messages = room.older ?: room.recent
            if (room.older != null) OutlineButton("回到最新消息", { room.older = null }, compact = true)
            LaunchedEffect(room.older, messages.lastOrNull()?.num("messageId")) {
                if (messages.isNotEmpty()) scroll.scrollToItem(if (room.older == null) messages.size else 0)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, contentPadding = PaddingValues(14.dp)) {
                item(key = "earlier") {
                    if ((messages.firstOrNull()?.num("messageId") ?: 0L) > 1L)
                        OutlineButton("更早的消息", room::earlier, compact = true)
                }
                items(messages, key = { it.num("messageId") }) { msg ->
                    Caption(if (msg.flag("mine")) "我" else if (msg.str("senderLabel") == "客服") "原客服" else "老板")
                    if (msg.str("body").isNotEmpty()) Heading(msg.str("body"))
                    if (msg.str("url").isNotEmpty()) MerchantEvidence(state, msg.str("url"))
                    if (msg.num("productId") > 0) Caption("商品 "+msg.str("productId"))
                    if (msg.num("orderId") > 0) Caption("订单 "+msg.str("orderId"))
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftTextField(room.draft, { if (it.length <= 2000) room.draft = it }, "回复老板", Modifier.weight(1f))
                PrimaryButton("发送", room::send, compact = true)
            }
        }
    }
}
