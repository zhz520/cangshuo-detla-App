package cn.zhanxingge.club.core.designsystem.components

import android.media.MediaDataSource
import android.media.MediaPlayer
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.zhanxingge.club.core.model.AppLiveStore
import kotlinx.coroutines.*

// Drafts and owner review audio never touch the app's public media cache or a temporary WAV.
private class PrivateClip(private val sample: ByteArray) : MediaDataSource() {
    override fun getSize() = sample.size.toLong()
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position < 0 || position >= sample.size) return -1
        val count = minOf(size, sample.size - position.toInt())
        sample.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }
    override fun close() { sample.fill(0) }
}

private class ClipPlayback {
    // Buttons and media callbacks run on the main thread. Never mix two private previews.
    companion object { private var active: ClipPlayback? = null }
    var playing by mutableStateOf(false)
    private var job: Job? = null
    private var player: MediaPlayer? = null

    fun stop() {
        if (active === this) active = null
        job?.cancel()
        job = null
        playing = false
        player?.release()
        player = null
    }

    fun play(scope: CoroutineScope, store: AppLiveStore, load: suspend () -> ByteArray) {
        if (playing) { stop(); return }
        store.playingVoiceId?.let { store.toggleVoice(it) }
        active?.stop()
        active = this
        playing = true
        job = scope.launch {
            try {
                val bytes = load()
                ensureActive()
                require(bytes.size in 46..864044)
                val engine = MediaPlayer()
                player = engine
                engine.setDataSource(PrivateClip(bytes.copyOf()))
                engine.setOnPreparedListener { if (player === it) it.start() }
                engine.setOnCompletionListener { if (player === it) stop() }
                engine.setOnErrorListener { failed, _, _ ->
                    if (player === failed) {
                        stop()
                        store.showToast("语音无法播放")
                    }
                    true
                }
                engine.prepareAsync()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                stop()
                store.showToast("语音已失效或加载失败")
            }
        }
    }
}

@Composable
fun CardVoicePreview(store: AppLiveStore, identity: Any, label: String, load: suspend () -> ByteArray) {
    val audio = remember(store, identity) { ClipPlayback() }
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    DisposableEffect(owner, audio) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) audio.stop() }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            audio.stop()
        }
    }
    OutlineButton(if (audio.playing) "停止试听" else label, {
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) audio.play(scope, store, load)
    }, compact = true)
}
