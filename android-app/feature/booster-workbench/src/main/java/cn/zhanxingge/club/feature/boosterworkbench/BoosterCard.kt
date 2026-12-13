package cn.zhanxingge.club.feature.boosterworkbench

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.*
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonElement

@Composable
private fun HintLine(value: String) {
    Text(value, color = AppColors.InkMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 5.dp))
}

@Composable
fun BoosterEditProfileScreen(store: AppLiveStore, onBack: () -> Unit) {
    val live = rememberBooster(store)
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("我的达人主页", onBack = onBack, trailing = {
            OutlineButton("刷新", { if (!live.busy) live.revision++ }, compact = true)
        })
        key(live, live.revision) {
            val info = loadBooster(live, "profile")
            if (info != null) CardDetails(live, info)
        }
    }
}

@Composable
private fun CardDetails(live: BoosterLive, info: JsonElement) {
    val current = info.child("current")
    val history = info.rows("history")
    val latest = history.firstOrNull()
    val pending = latest?.str("state") in setOf("WAIT_SCAN", "WAIT_OWNER")
    val rev = latest?.num("revision") ?: 0L
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SurfaceCard {
            HintLine("顾客当前看到的主页")
            Text(current.str("name"), color = AppColors.InkPrimary, fontSize = 17.sp)
            listOf("specialty", "bio").forEach { field ->
                val value = current.str(field)
                if (value.isNotBlank()) HintLine(value)
            }
            if (pending) {
                HintLine("新资料尚未发布。提交后 24 小时内未完成审核会自动失效。")
                OutlineButton("撤回本次修改", {
                    live.store.showConfirm("撤回修改？", "待审录音将一并删除，当前主页不变。", onConfirm = {
                        live.submit("profile/revisions/$rev/withdraw")
                    })
                }, compact = true)
            }
        }
        if (!pending) {
            if (info.flag("editable")) CardEditor(live, current, rev, info.flag("machineConfigured"))
            else HintLine(if (info.flag("machineConfigured")) "店主不能审核自己的主页修改。" else "机审服务尚未接通，暂不能提交修改。")
        }
        if (history.isNotEmpty()) SurfaceCard {
            Text("最近修改", color = AppColors.InkPrimary)
            history.forEach { row ->
                val state = when (row.str("state")) {
                    "WAIT_SCAN" -> "待机审"
                    "WAIT_OWNER" -> "待店主复核"
                    "REJECTED" -> "未通过"
                    "PUBLISHED" -> "已发布"
                    "WITHDRAWN" -> "已撤回"
                    "EXPIRED" -> "已失效"
                    else -> "请刷新"
                }
                HintLine("#" + row.str("revision") + " · " + state + " · " + row.str("createdAt").take(10))
                Text(listOf(row.str("name"), row.str("specialty"), row.str("bio")).filter { it.isNotBlank() }.joinToString(" · "),
                    color = AppColors.InkPrimary, fontSize = 14.sp)
                if (row.num("voiceSec") > 0) HintLine("重录语音 " + row.str("voiceSec") + " 秒")
                if (row.str("reason").isNotBlank()) HintLine("审核意见：" + row.str("reason"))
            }
        }
        SurfaceCard {
            Text("顾客评价", color = AppColors.InkPrimary)
            val reviews = info.rows("reviews")
            if (reviews.isEmpty()) HintLine("暂无公开评价")
            reviews.forEach { review ->
                HintLine(review.str("stars") + " 星 · " + review.str("publishedAt").take(10))
                Text(review.str("body"), color = AppColors.InkPrimary, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun CardEditor(live: BoosterLive, current: JsonElement, rev: Long, configured: Boolean) {
    var name by remember { mutableStateOf(current.str("name")) }
    var tag by remember { mutableStateOf(current.str("specialty")) }
    var bio by remember { mutableStateOf(current.str("bio")) }
    var clip by remember { mutableStateOf<ByteArray?>(null) }
    var capture by remember { mutableStateOf<Job?>(null) }
    var requested by remember { mutableStateOf(false) }
    val stop = remember { AtomicBoolean() }
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val visible = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val start = requested && visible && granted && !live.busy && capture == null
        if (requested && !granted) live.store.showToast("未授予麦克风权限，仍可修改文字")
        if (requested && granted && !visible) live.store.showToast("麦克风已授权，请返回页面后再次轻点录制")
        requested = false
        if (start) {
            stop.set(false)
            live.store.playingVoiceId?.let { live.store.toggleVoice(it) }
            clip = null
            capture = scope.launch {
                try { clip = voice(stop::get) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { live.store.showToast("请检查麦克风，录制至少半秒") }
                finally { capture = null }
            }
        }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                stop.set(true)
                capture?.cancel()
                clip = null
            }
            if (event == Lifecycle.Event.ON_STOP) requested = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            requested = false
            stop.set(true)
            capture?.cancel()
            clip = null
            owner.lifecycle.removeObserver(observer)
        }
    }
    SurfaceCard {
        Text("修改展示资料", color = AppColors.InkPrimary)
        HintLine("仅修改本店展示，不影响实名、价格和接单资格。")
        UnderlineTextField(name, { if (it.length <= 64) name = it }, "艺名 · 必填")
        UnderlineTextField(tag, { if (it.length <= 32) tag = it }, "擅长标签 · 最多 32 字")
        SoftTextArea(bio, { if (it.length <= 128) bio = it.replace(Regex("[\\r\\n\\t]"), " ") }, "个人简介 · 最多 128 字")
        HintLine("语音介绍 · 最长 9 秒。仅在提交时上传；不重录则保留原语音。")
        val voiceUrl = current.str("voiceUrl")
        if (capture == null && !requested) {
            if (voiceUrl.isNotBlank()) CardVoicePreview(live.store, voiceUrl, "试听现有语音") {
                val player = live.client.at(live.client.club)
                try { player.media(voiceUrl) } finally { player.close() }
            }
            clip?.let { bytes ->
                CardVoicePreview(live.store, bytes, "试听新录音") { bytes }
                OutlineButton("舍弃新录音", { if (!live.busy) clip = null }, compact = true)
            }
        }
        OutlineButton(if (capture != null) "停止录音" else "重新录制", {
            if (capture != null) stop.set(true)
            else if (!requested && !live.busy && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                requested = true
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }, compact = true)
        if (!configured) HintLine("本地未接通机审，仅可提交待审或撤回，不能发布。")
        else HintLine("机审通过后交店主复核。通过前继续展示原资料。")
        val draft = body("name" to name.trim(), "specialty" to tag.trim(), "bio" to bio.trim(), "expected" to rev)
        val bytes = clip
        val requestKey = remember(draft, bytes) { UUID.randomUUID().toString() }
        PrimaryButton(if (live.busy) "提交中…" else "提交审核", {
            when {
                capture != null || requested -> live.store.showToast("请先完成录音")
                name.isBlank() -> live.store.showToast("请输入艺名")
                bytes == null && listOf("name", "specialty", "bio").all { draft.str(it) == current.str(it) } ->
                    live.store.showToast("资料没有变化")
                else -> live.perform {
                    live.client.submitCard(draft, bytes, requestKey)
                    currentCoroutineContext().ensureActive()
                    clip = null
                    live.revision++
                    live.store.showToast("已提交，等待机审")
                }
            }
        }, modifier = Modifier.fillMaxWidth())
    }
}
