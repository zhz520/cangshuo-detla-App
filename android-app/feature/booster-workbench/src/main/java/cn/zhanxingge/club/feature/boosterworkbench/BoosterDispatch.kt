package cn.zhanxingge.club.feature.boosterworkbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

internal class DispatchFeed(private val live: BoosterLive) {
    val busy get() = live.busy
    var high by mutableStateOf(emptySet<String>())
    var online by mutableStateOf<Boolean?>(null)
    var generation by mutableIntStateOf(0)
    var engine: TextToSpeech? = null
    var ready = false
    var endSpeech: Job? = null

    fun silence() {
        endSpeech?.cancel()
        engine?.stop()
    }

    fun switch(on: Boolean) {
        if (live.busy) return
        // Invalidate any in-flight hall response synchronously, before even starting the HTTP write.
        generation++
        live.store.stopDispatchListening()
        silence()
        online = false
        live.store.talentOnline = false
        live.store.hallOrders.clear()
        live.perform {
            try {
                val response = live.client.write(BOOSTER + "duty-status", body("status" to if (on) "ON_DUTY" else "OFF_DUTY"), "PUT")
                online = response.str("status") == "ON_DUTY"
                live.store.talentOnline = online
            } finally { generation++ }
        }
    }
}

@Composable
internal fun rememberDispatch(store: AppLiveStore): DispatchFeed {
    val live = rememberBooster(store)
    val feed = remember(live) { DispatchFeed(live) }
    val context = LocalContext.current.applicationContext
    val life = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(feed) {
        onDispose {
            feed.silence()
            feed.engine?.shutdown()
            feed.engine = null
            feed.ready = false
        }
    }
    val listening by LockScreenListening.active.collectAsState()
    val localRevision = store.dispatchRevision
    // Both paths use the same server data, but only one may own speech at any instant.
    LaunchedEffect(feed, life, feed.generation, live.busy, listening, store.accountRole, localRevision) {
        if (live.busy || store.accountRole != AccountRole.TALENT) return@LaunchedEffect
        val generation = feed.generation
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var seen: Set<String>? = null
            try {
                while (isActive) {
                    try {
                        val began = SystemClock.elapsedRealtime()
                        val data = live.client.boosterAnnouncements()
                        ensureActive()
                        if (generation != feed.generation || store.accountRole != AccountRole.TALENT ||
                            localRevision != store.dispatchRevision) return@repeatOnLifecycle
                        val lease = data.num("remainingMs") - (SystemClock.elapsedRealtime() - began)
                        val on = data.flag("on") && lease > 0
                        feed.online = on
                        store.talentOnline = on
                        val offers = if (on) data.rows("offers") else emptyList()
                        val items = offers.map { row ->
                            HallOrder(row.str("orderId"), row.str("gameName"), row.flag("urgent"), row.num("playerId") > 0,
                                row.str("title"), row.num("amountCents"))
                        }
                        if (store.hallOrders != items) {
                            store.hallOrders.clear()
                            store.hallOrders.addAll(items)
                        }
                        feed.high = offers.filter { it.flag("highValue") }.map { it.str("orderId") }.toSet()
                        if (!on || LockScreenListening.isListening(store)) {
                            feed.silence()
                            if (!on && LockScreenListening.isListening(store)) store.stopDispatchListening()
                            seen = null
                        } else {
                            if (feed.engine == null) {
                                feed.engine = TextToSpeech(context) { code ->
                                    if (code == TextToSpeech.SUCCESS) feed.engine?.let { engine ->
                                        val localVoice = engine.voices?.firstOrNull {
                                            it.locale.language == "zh" && !it.isNetworkConnectionRequired
                                        }
                                        feed.ready = localVoice != null && engine.setVoice(localVoice) == TextToSpeech.SUCCESS
                                    }
                                }
                            }
                            val fresh = offers.firstOrNull {
                                it.str("voice").isNotBlank() && seen?.contains(it.str("orderId")) == false
                            }
                            if (fresh != null && feed.ready && lease > 300 && generation == feed.generation &&
                                store.talentOnline == true && life.currentState == Lifecycle.State.RESUMED &&
                                store.accountRole == AccountRole.TALENT && localRevision == store.dispatchRevision &&
                                !LockScreenListening.isListening(store)) {
                                feed.silence()
                                feed.engine?.speak(fresh.str("voice"), TextToSpeech.QUEUE_FLUSH, null, fresh.str("orderId"))
                                feed.endSpeech = launch { delay((lease - 150).coerceAtMost(15000L)); feed.engine?.stop() }
                            }
                            seen = items.map { it.id }.toSet()
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (error: Exception) {
                        feed.silence()
                        if (error is Rejected && error.code in setOf(40100, 40301, 40302, 40318, 40319, 42600) &&
                            LockScreenListening.isListening(store)) store.stopDispatchListening()
                        seen = null
                        feed.online = null
                        store.hallOrders.clear()
                    }
                    delay(4500L)
                }
            } finally { feed.silence() }
        }
    }
    return feed
}

@Composable
internal fun LockedListeningControl(store: AppLiveStore, dispatch: DispatchFeed) {
    val app = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    val visible = LocalTabActive.current
    val active by LockScreenListening.active.collectAsState()
    var pending by remember(store) { mutableStateOf<Int?>(null) }
    var grantedRevision by remember(store) { mutableStateOf<Int?>(null) }
    val ours = active != null && LockScreenListening.isListening(store)
    fun start(revision: Int) {
        if (dispatch.busy || !visible || owner.lifecycle.currentState != Lifecycle.State.RESUMED) return
        dispatch.silence()
        if (!LockScreenListening.start(app, store, revision)) {
            store.showToast("未开启锁屏听单，请核对上班状态和通知权限", ToastTone.WARN)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val revision = pending
        pending = null
        if (granted) grantedRevision = revision
        else store.showToast("锁屏听单需要显示通知，未开启", ToastTone.WARN)
    }
    LaunchedEffect(grantedRevision, visible, owner) {
        val revision = grantedRevision ?: return@LaunchedEffect
        if (!visible) { grantedRevision = null; return@LaunchedEffect }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (grantedRevision == revision) {
                grantedRevision = null
                start(revision)
            }
        }
    }
    if (ours || store.talentOnline == true) {
        SurfaceCard {
            SettingRowItem(
                "锁屏听单",
                subtitle = if (ours) "每次最多 6 小时，通知栏可停止" else "需通知与离线中文语音；锁屏只播报新单",
                showChevron = false,
                trailingContent = {
                    PrecisionSwitch(ours, { enable ->
                        if (!enable) LockScreenListening.stop(store)
                        else if (!dispatch.busy && pending == null && visible &&
                            owner.lifecycle.currentState == Lifecycle.State.RESUMED) {
                            val revision = store.dispatchRevision
                            if (Build.VERSION.SDK_INT >= 33 &&
                                app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                pending = revision
                                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else start(revision)
                        }
                    })
                }
            )
        }
    }
}

@Composable
internal fun ShiftSettings(store: AppLiveStore, onBack: () -> Unit) {
    val live = rememberBooster(store)
    val plan = loadBooster(live, "schedule") ?: return
    val prefs = loadBooster(live, "push-preferences") as? JsonObject ?: return
    var enabled by remember(plan) { mutableStateOf(plan.flag("enabled")) }
    var start by remember(plan) { mutableStateOf(plan.str("start")) }
    var end by remember(plan) { mutableStateOf(plan.str("end")) }
    var days by remember(plan) { mutableStateOf(plan.jsonObject["days"]!!.jsonArray.map { it.jsonPrimitive.int }.toSet()) }
    var voice by remember(prefs) { mutableStateOf(prefs.flag("voice")) }
    var minimum by remember(prefs) { mutableStateOf(prefs.num("minCents").toYuan()) }
    var games by remember(prefs) { mutableStateOf(prefs["games"]?.jsonArray?.joinToString("，") { it.jsonPrimitive.content }.orEmpty()) }
    var modes by remember(prefs) { mutableStateOf(prefs.child("categories")) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SurfaceCard {
            SettingRowItem("自动排班", subtitle = "北京时间，跨夜班按开始日计算", showChevron = false,
                trailingContent = { PrecisionSwitch(enabled, { enabled = it }) })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("一","二","三","四","五","六","日").forEachIndexed { index, label ->
                    val day = index + 1
                    val active = day in days
                    Text(label, color = if (active) AppColors.VoiceBlue else AppColors.InkMuted,
                        modifier = Modifier.clickable { days = if (active) days - day else days + day }.padding(9.dp))
                }
            }
            UnderlineTextField(start, { start = it.take(5) }, "上班 HH:mm")
            UnderlineTextField(end, { end = it.take(5) }, "下班 HH:mm")
        }
        SurfaceCard {
            SettingRowItem("听单语音播报", subtitle = "使用设备离线中文语音；锁屏听单需另行开启", showChevron = false,
                trailingContent = { PrecisionSwitch(voice, { voice = it }) })
            UnderlineTextField(minimum, { minimum = it }, "最低金额（元）")
            UnderlineTextField(games, { games = it }, "游戏名用逗号分隔，留空听全部")
            listOf("hall" to "大厅新单", "assign" to "指定单").forEach { (key, label) ->
                val speak = modes.str(key).ifBlank { "VOICE_TTS" } == "VOICE_TTS"
                SettingRowItem(label, showChevron = false, trailingContent = {
                    PrecisionSwitch(speak, { value ->
                        modes = JsonObject(modes + (key to JsonPrimitive(if (value) "VOICE_TTS" else "OFF")))
                    })
                })
            }
        }
        PrimaryButton(if (live.busy) "正在保存" else "保存设置", {
            val amount = minimum.cents()
            val pattern = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")
            if (amount == null || !pattern.matches(start) || !pattern.matches(end) || enabled && (start == end || days.isEmpty())) {
                store.showToast("请选择排班日并核对时间和金额")
            } else {
                store.stopDispatchListening()
                live.perform {
                    val next = body("enabled" to enabled,"days" to JsonArray(days.sorted().map { JsonPrimitive(it) }),
                        "start" to start,"end" to end)
                    val fields = body("voice" to voice,"minCents" to amount,"categories" to modes,
                        "games" to JsonArray(games.split('，', ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().map { JsonPrimitive(it) }))
                    live.client.write(BOOSTER + "push-preferences", JsonObject(prefs + fields), "PUT")
                    live.client.write(BOOSTER + "schedule", next, "PUT")
                    store.work()
                    store.showToast("已保存", ToastTone.SUCCESS)
                    onBack()
                }
            }
        })
    }
}
