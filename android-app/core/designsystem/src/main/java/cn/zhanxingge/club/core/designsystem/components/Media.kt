package cn.zhanxingge.club.core.designsystem.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.network.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*

import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext

@Composable
fun Shimmer(modifier: Modifier) {
    val shift by rememberInfiniteTransition(label = "loading").animateFloat(-0.6f,1.6f,
        infiniteRepeatable(tween(1150,easing = LinearEasing)), label = "sweep")
    val base = MaterialTheme.colorScheme.surfaceVariant
    val hi = MaterialTheme.colorScheme.surface
    Canvas(modifier.clip(RoundedCornerShape(14.dp))) {
        val w = size.width
        drawRect(Brush.linearGradient(listOf(base,hi,base),Offset(w*(shift-.45f),0f),Offset(w*(shift+.45f),size.height)))
    }
}

val LocalWorkspace = staticCompositionLocalOf<Workspace> { error("Session missing") }

internal suspend fun Workspace.bitmap(url: String, maxSize: Int): androidx.compose.ui.graphics.ImageBitmap {
    val bytes = api.media(url)
    return withContext(Dispatchers.Default) {
        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,opt)
        opt.inJustDecodeBounds = false
        while (maxOf(opt.outWidth,opt.outHeight) / opt.inSampleSize.coerceAtLeast(1) > maxSize)
            opt.inSampleSize = opt.inSampleSize.coerceAtLeast(1) * 2
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,opt).asImageBitmap()
    }
}

@Composable
fun Workspace.Photo(url: String, label: String, modifier: Modifier = Modifier.size(72.dp)) {
    if (url.isBlank()) return
    var bitmap by remember(api,url) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var error by remember(api,url) { mutableStateOf(false) }
    LaunchedEffect(api,url,revision) {
        if (bitmap == null) try {
            bitmap = this@Photo.bitmap(url, 1200)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = true
        }
    }
    val image = bitmap
    when {
        image != null -> Image(image,label,modifier.clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
        !error -> Shimmer(modifier)
        else -> Note("图片加载失败")
    }
}

private class Audio(private val bytes: ByteArray) : MediaDataSource() {
    override fun close() {}
    override fun getSize() = bytes.size.toLong()
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position !in 0 until bytes.size.toLong()) return -1
        val length = minOf(bytes.size - position.toInt(),size)
        bytes.copyInto(buffer,offset,position.toInt(),position.toInt() + length)
        return length
    }
}

@Composable
fun Workspace.Voice(url: String, seconds: Int = 0) {
    if (url.isBlank()) return
    val scope = rememberCoroutineScope()
    val player = remember(api,url) { MediaPlayer() }
    var playing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    DisposableEffect(player) { onDispose { player.release() } }
    if (loading) Shimmer(Modifier.size(96.dp,38.dp)) else NaturalVoiceBar(seconds, playing, compact = true,
        label = if (seconds == 0) (if (playing) "停止" else "语音") else null, onClick = {
        if (playing) { player.stop(); playing = false }
        else scope.launch {
            loading = true
            try {
                val audio = Audio(api.media(url))
                player.reset()
                player.setDataSource(audio)
                player.setOnPreparedListener { loading = false; playing = true; it.start() }
                player.setOnCompletionListener { playing = false }
                player.setOnErrorListener { _,_,_ -> loading = false; playing = false; show("语音播放失败"); true }
                player.prepareAsync()
            } catch (e: Exception) { loading = false; failure(e) }
        }
    })
}

@Composable
fun Workspace.Upload(label: String, avatar: Boolean = false, allowVoice: Boolean = false, receive: (Long) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform {
            val type = when(val mime = resolver.getType(uri)) {
                "audio/x-wav", "audio/wav" -> "audio/wav"
                "image/png", "image/jpeg" -> mime
                else -> throw Rejected(40000)
            }
            val bytes = withContext(Dispatchers.IO) {
                resolver.openInputStream(uri)!!.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > 5*1024*1024) throw Rejected(41300)
                        out.write(buf,0,n)
                    }
                    out.toByteArray()
                }
            }
            receive(api.upload(bytes,type,avatar).num("mediaId"))
        }
    }
    Link(label) {
        val types = arrayOf("image/png","image/jpeg")
        pick.launch(if (allowVoice) types + arrayOf("audio/wav","audio/x-wav") else types)
    }
}
