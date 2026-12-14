
package cn.zhanxingge.club.feature.boosterworkbench

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.BOOSTER
import cn.zhanxingge.club.core.network.ClubApi
import cn.zhanxingge.club.core.network.Mode
import cn.zhanxingge.club.core.network.Rejected
import cn.zhanxingge.club.core.network.flag
import cn.zhanxingge.club.core.network.num
import cn.zhanxingge.club.core.network.rows
import cn.zhanxingge.club.core.network.str
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object LockScreenListening {
    const val CHANNEL = "booster_listening"
    const val NOTICE = 1008
    const val STOP = "cn.zhanxingge.club.STOP_LOCKED_DISPATCH"
    const val RUN_ID = "dispatch_generation"
    const val MAX_SESSION_MS = 6 * 60 * 60 * 1000L
    private val owner = DispatchOwner<Run>()
    private val current = MutableStateFlow<Int?>(null)
    val active = current.asStateFlow()

    class Run(val api: ClubApi, val store: AppLiveStore, val revision: Int) {
        var release: (() -> Unit)? = null
    }

    // Controller and Service run on the main thread, so invalidation beats late HTTP/TTS callbacks.
    fun isListening(store: AppLiveStore): Boolean = current.value?.let { owner.get(it)?.store === store } ?: false
    fun find(id: Int) = owner.get(id)

    fun noticeAvailable(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "锁屏听单", NotificationManager.IMPORTANCE_LOW))
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun start(context: Context, store: AppLiveStore, revision: Int): Boolean {
        if (!noticeAvailable(context) || current.value != null) return false
        val run = Run(store.api.at(store.api.club, Mode.BOOSTER_MODE), store, revision)
        val id = owner.start(run) ?: return false
        if (!store.bindDispatchListening(revision) { stop(id) }) {
            owner.take(id)
            run.api.close()
            return false
        }
        current.value = id
        return try {
            context.startForegroundService(Intent(context, LockedDispatchService::class.java).putExtra(RUN_ID, id))
            true
        } catch (_: RuntimeException) {
            stop(id)
            false
        }
    }

    fun stop(store: AppLiveStore) {
        current.value?.takeIf { owner.get(it)?.store === store }?.let { stop(it) }
    }

    fun stop(id: Int) {
        val run = owner.take(id) ?: return
        current.value = null
        try { run.release?.invoke() }
        finally {
            run.release = null
            run.api.close()
            run.store.finishDispatchListening(run.revision)
        }
    }
}

class LockedDispatchService : Service() {
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: Job? = null
    private var speechEnd: Job? = null
    private var id: Int? = null
    private var lastStartId = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var engine: TextToSpeech? = null
    private var ready = false
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val generation = intent?.getIntExtra(LockScreenListening.RUN_ID, -1) ?: -1
        if (intent?.action == LockScreenListening.STOP) {
            LockScreenListening.stop(generation)
            if (id == null) stopSelf(startId)
            return START_NOT_STICKY
        }

        val run = LockScreenListening.find(generation)
        if (run == null) {
            if (id == null) {
                // A stop may beat service delivery. Still acknowledge the FGS start, with no client
                // or voice attached, and remove the generic notification immediately.
                if (intent != null) try {
                    foreground(notification(generation, "已停止"))
                } catch (_: RuntimeException) {
                    // Notification/system permission may have changed after the original opt-in.
                } finally { stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        if (id == generation) return START_NOT_STICKY
        try {
            id = generation
            run.release = {
                val stopId = lastStartId
                release()
                stopSelf(stopId)
            }
            foreground(notification(generation, "正在核验上班状态"))
            prepareSpeech(generation)
            running = work.launch {
                withTimeoutOrNull(LockScreenListening.MAX_SESSION_MS) { poll(run, generation) }
            }
        } catch (_: RuntimeException) {
            LockScreenListening.stop(generation)
        }
        return START_NOT_STICKY
    }

    private fun foreground(notice: Notification) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(LockScreenListening.NOTICE, notice,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(LockScreenListening.NOTICE, notice)
    }

    private fun notification(generation: Int, status: String): Notification {
        val stop = PendingIntent.getService(this, generation,
            Intent(this, LockedDispatchService::class.java).setAction(LockScreenListening.STOP)
                .putExtra(LockScreenListening.RUN_ID, generation), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, LockScreenListening.CHANNEL)
            .setSmallIcon(R.drawable.ic_listening_status)
            .setContentTitle("锁屏听单")
            .setContentText(status)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "停止听单", stop).build())
            .build()
    }

    private fun prepareSpeech(generation: Int) {
        engine = TextToSpeech(applicationContext) { code ->
            main.post {
                if (code != TextToSpeech.SUCCESS || id != generation || LockScreenListening.find(generation) == null) return@post
                ready = runCatching {
                    engine?.let { tts ->
                        val voice = tts.voices?.firstOrNull { it.locale.language == "zh" && !it.isNetworkConnectionRequired }
                        tts.setAudioAttributes(android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        voice != null && tts.setVoice(voice) == TextToSpeech.SUCCESS
                    } ?: false
                }.getOrDefault(false)
            }
        }
    }

    private suspend fun poll(run: LockScreenListening.Run, generation: Int) {
        val window = DispatchWindow()
        val deadline = SystemClock.elapsedRealtime() + LockScreenListening.MAX_SESSION_MS
        val manager = getSystemService(NotificationManager::class.java)
        var retries = 0
        var status = ""
        fun show(label: String) {
            if (label != status) {
                manager.notify(LockScreenListening.NOTICE, notification(generation, label))
                status = label
            }
        }
        try {
            while (currentCoroutineContext().isActive && LockScreenListening.find(generation) === run) {
                if (!LockScreenListening.noticeAvailable(this)) return
                try {
                    val began = SystemClock.elapsedRealtime()
                    val result = withTimeout(5500) { run.api.get(BOOSTER + "announcements/locked") }
                    currentCoroutineContext().ensureActive()
                    if (LockScreenListening.find(generation) !== run) return
                    val offers = result.rows("offers").map { row ->
                        DispatchWindow.Offer(row.str("orderId"), row.flag("permitted"), row.flag("assigned"))
                    }.filter { it.id.isNotBlank() }
                    val now = SystemClock.elapsedRealtime()
                    val lease = minOf(result.num("remainingMs"), deadline - began)
                    val action = window.accept(result.flag("on"), lease, now - began, offers)
                    if (!action.keepListening) return
                    retries = 0
                    keepCpuAwake(action.wakeMs)
                    show(if (ready) "上班中 · 等待新单" else "上班中 · 等待设备离线中文语音")
                    action.assigned?.takeIf { ready }?.let { assigned ->
                        silence()
                        val spoken = engine?.speak(if (assigned) "有新的指定订单" else "有新订单",
                            TextToSpeech.QUEUE_FLUSH, null, "dispatch-" + SystemClock.elapsedRealtime())
                        if (spoken == TextToSpeech.SUCCESS)
                            speechEnd = work.launch { delay(action.speechMs); engine?.stop() }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException && e !is TimeoutCancellationException) throw e
                    if (e is Rejected && e.code in setOf(40000, 40001, 40100, 40301, 40302, 40318, 40319, 40400, 40907)) return
                    silence()
                    sleepCpu()
                    window.disconnect()
                    if (++retries >= 3) return
                    show("连接中断 · 正在复核")
                }
                delay(4_500)
            }
        } finally { LockScreenListening.stop(generation) }
    }

    // Only a fresh server lease holds the CPU. Timeout covers the next scoped poll and
    // never extends a shift. It does not disable Doze or override network/battery limits.
    private fun keepCpuAwake(durationMs: Long) {
        val lock = wakeLock ?: getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cangshuo:booster-listening")
            .also { it.setReferenceCounted(false); wakeLock = it }
        lock.acquire(durationMs)
    }

    private fun sleepCpu() {
        wakeLock?.let { lock -> runCatching { if (lock.isHeld) lock.release() } }
    }

    private fun silence() {
        speechEnd?.cancel()
        speechEnd = null
        runCatching { engine?.stop() }
    }

    private fun release() {
        id = null
        running?.cancel()
        running = null
        silence()
        sleepCpu()
        wakeLock = null
        runCatching { engine?.shutdown() }
        engine = null
        ready = false
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    // Android 15+ terminates long dataSync activity. Never restart or bypass that limit.
    override fun onTimeout(startId: Int, fgsType: Int) {
        id?.let { LockScreenListening.stop(it) }
        stopSelf(startId)
    }

    override fun onDestroy() {
        id?.let { LockScreenListening.stop(it) }
        work.cancel()
        super.onDestroy()
    }
}
