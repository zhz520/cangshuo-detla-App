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
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

internal class BoosterLive(val store: AppLiveStore, private val ui: CoroutineScope, val client: ClubApi) {
    var busy by mutableStateOf(false)
    var revision by mutableIntStateOf(0)
    private var retry: Pair<String, String>? = null

    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        ui.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                store.showToast(when (e) {
                    is Rejected -> e.message ?: "操作未完成"
                    is IllegalArgumentException -> "请核对输入或附件格式"
                    is SecurityException -> "未授予所需权限"
                    else -> "未收到结果，请刷新核对后重试"
                }, ToastTone.WARN)
            } finally { busy = false }
        }
    }

    // Same payload after a transport timeout reuses its key rather than freezing another withdrawal.
    fun submit(path: String, payload: JsonObject = body(), method: String = "POST",
               completed: (JsonElement) -> Unit = {}) {
        val input = "$method:$path:$payload"
        perform {
            val key = retry?.takeIf { it.first == input }?.second ?: UUID.randomUUID().toString()
            retry = input to key
            val result = client.write(BOOSTER + path, payload, method, key)
            currentCoroutineContext().ensureActive()
            retry = null
            revision++
            completed(result)
        }
    }
}

@Composable
internal fun rememberBooster(store: AppLiveStore, applicant: Boolean = false): BoosterLive {
    val ui = rememberCoroutineScope()
    val live = remember(store, applicant) {
        BoosterLive(store, ui, store.api.at(store.api.club, if (applicant) Mode.PLAYER_MODE else Mode.BOOSTER_MODE))
    }
    DisposableEffect(live) { onDispose { live.client.close() } }
    return live
}

@Composable
internal fun loadBooster(live: BoosterLive, path: String): JsonElement? {
    var result by remember(live, path) { mutableStateOf<JsonElement?>(null) }
    var failed by remember(live, path) { mutableStateOf(false) }
    LaunchedEffect(live, path, live.revision) {
        failed = false
        try { result = live.client.get(BOOSTER + path) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            result = null
            failed = true
            live.store.showToast((e as? Rejected)?.message ?: "读取失败，请重试", ToastTone.WARN)
        }
    }
    if (failed) OutlineButton("重新加载", { live.revision++ }, compact = true)
    else if (result == null) Text("读取中…", color = AppColors.InkMuted, fontSize = 12.sp)
    return result
}

private fun image(bytes: ByteArray): ByteArray {
    val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
    require(info.outWidth > 0 && info.outHeight > 0)
    info.inJustDecodeBounds = false
    while (maxOf(info.outWidth, info.outHeight) / info.inSampleSize.coerceAtLeast(1) > 2048)
        info.inSampleSize = info.inSampleSize.coerceAtLeast(1) * 2
    val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info))
    try {
        return ByteArrayOutputStream().use {
            require(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it))
            it.toByteArray()
        }
    } finally { bitmap.recycle() }
}

@Composable
internal fun MediaField(live: BoosterLive, label: String, kind: String, id: Long, onChange: (Long) -> Unit) {
    val context = LocalContext.current
    val audio = kind == "VOICE"
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) live.perform {
            val bytes = withContext(Dispatchers.IO) {
                require(uri.scheme == "content")
                val raw = requireNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                    val out = ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (true) {
                        val n = stream.read(chunk)
                        if (n <= 0) break
                        require(out.size() + n <= if (audio) 1_000_000 else 16_000_000)
                        out.write(chunk, 0, n)
                    }
                    out.toByteArray()
                }
                if (audio) raw else image(raw)
            }
            onChange(live.client.upload(bytes, if (audio) "audio/wav" else "image/jpeg", scope = kind).num("mediaId"))
        }
    }
    SettingRowItem(label, trailingText = if (id > 0) "已上传 · 重选" else "选择文件", onClick = {
        if (!live.busy) picker.launch(if (audio) "audio/*" else "image/*")
    })
}

@SuppressLint("MissingPermission")
internal suspend fun voice(stop: () -> Boolean): ByteArray = withContext(Dispatchers.IO) {
    val rate = 16000
    val channels = AudioFormat.CHANNEL_IN_MONO
    val format = AudioFormat.ENCODING_PCM_16BIT
    val min = AudioRecord.getMinBufferSize(rate, channels, format)
    require(min > 0)
    val device = AudioRecord(MediaRecorder.AudioSource.MIC, rate, channels, format, maxOf(min, 4096))
    val sample = ByteArray(9 * rate * 2)
    var size = 0
    try {
        ensureActive()
        if (stop()) throw CancellationException()
        device.startRecording()
        while (!stop() && size < sample.size) {
            ensureActive()
            val n = device.read(sample, size, minOf(1600, sample.size - size))
            require(n > 0)
            size += n
        }
    } finally {
        if (device.recordingState == AudioRecord.RECORDSTATE_RECORDING) device.stop()
        device.release()
    }
    require(size >= rate)
    ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(size).put(sample, 0, size).array()
}

@Composable
internal fun VoiceRecorder(live: BoosterLive, complete: (Long) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var recording by remember { mutableStateOf<Job?>(null) }
    var clip by remember { mutableStateOf<ByteArray?>(null) }
    val stop = remember { java.util.concurrent.atomic.AtomicBoolean() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            stop.set(false)
            clip = null
            recording = scope.launch {
                try { clip = voice(stop::get) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { live.store.showToast("请检查麦克风，录制至少半秒") }
                finally { recording = null }
            }
        } else live.store.showToast("未授权麦克风，可选择已有 WAV 文件")
    }
    DisposableEffect(owner) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) recording?.cancel()
        }
        owner.lifecycle.addObserver(listener)
        onDispose { recording?.cancel(); owner.lifecycle.removeObserver(listener) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlineButton(if (recording == null) "录音 · 最长 9 秒" else "停止录音", {
            if (recording != null) stop.set(true)
            else if (!live.busy) permission.launch(Manifest.permission.RECORD_AUDIO)
        }, compact = true)
        clip?.let { data ->
            PrimaryButton("上传录音", {
                live.perform {
                    complete(live.client.upload(data, "audio/wav", scope = "VOICE").num("mediaId"))
                    clip = null
                }
            }, compact = true)
        }
    }
}
