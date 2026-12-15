package cn.zhanxingge.club.core.designsystem.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.network.ClubApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

val LocalTabActive = compositionLocalOf { true }

object AppImageCache {
    // 复用同一个 Compose 位图引用，返回 Tab 时命中内存不再触发新一轮重组。
    private val memory = object : LruCache<String, ImageBitmap>(40 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().allocationByteCount
    }
    private val slots = Semaphore(5)
    private val locks = Array(64) { Mutex() }
    @Volatile private var api: ClubApi? = null

    @Synchronized fun bind(client: ClubApi?) {
        api = client
        memory.evictAll()
    }

    @Synchronized fun release(client: ClubApi) {
        if (api === client) bind(null)
    }

    @Synchronized private fun cached(client: ClubApi, url: String, size: Int): ImageBitmap? {
        if (client !== api || !client.policyActive) return null
        return memory.get("$size:$url") ?: if (size == 360) memory.get("960:$url") else null
    }

    fun preview(url: String?): ImageBitmap? {
        val client = api ?: return null
        return url?.takeIf { it.isNotBlank() }?.let { cached(client, it, 360) }
    }

    private fun decode(data: ByteArray, size: Int): Bitmap? {
        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, opt)
        if (opt.outWidth <= 0 || opt.outHeight <= 0) return null
        // Android 解码器接受 0 作为默认值，但应用内除法必须从 1 开始。
        opt.inSampleSize = 1
        val edge = maxOf(opt.outWidth, opt.outHeight)
        while (edge / opt.inSampleSize > size * 3 / 2) opt.inSampleSize *= 2
        opt.inJustDecodeBounds = false
        opt.inPreferredConfig = Bitmap.Config.RGB_565
        return BitmapFactory.decodeByteArray(data, 0, data.size, opt)?.also { it.prepareToDraw() }
    }

    suspend fun loadRemote(url: String?, size: Int): ImageBitmap? {
        if (url.isNullOrBlank()) return null
        val client = api ?: return null
        cached(client, url, size)?.let { return it }
        return locks[url.hashCode() and 63].withLock {
            if (client !== api || !client.policyActive) return@withLock null
            cached(client, url, size)?.let { return@withLock it }
            val result = slots.withPermit {
                if (client !== api || !client.policyActive) return@withPermit null
                try {
                    val start = SystemClock.elapsedRealtime()
                    val data = client.media(url)
                    val fetched = SystemClock.elapsedRealtime()
                    val bitmap = withContext(Dispatchers.Default) { decode(data, size) }
                    if (bitmap == null) {
                        Log.w("ClubImage", "Invalid image: ${data.size} bytes")
                    } else if (Log.isLoggable("ClubImage", Log.DEBUG)) {
                        Log.d("ClubImage", "bytes=${data.size} fetchMs=${fetched-start} decodeMs=${SystemClock.elapsedRealtime()-fetched}")
                    }
                    bitmap
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("ClubImage", "Image load failed: ${e.javaClass.simpleName}")
                    null
                }
            }
            // A decode finishing after logout or switch must not repopulate the next user's cache.
            synchronized(this) {
                if (client !== api || !client.policyActive || result == null) null
                else result.asImageBitmap().also { memory.put("$size:$url", it) }
            }
        }
    }
}

/**
 * 优雅的图片加载骨架屏动画（纯 GPU 扫光，零布局重排，未加载完成时替代旧占位图）
 */
@Composable
fun ShimmerImagePlaceholder(modifier: Modifier = Modifier) {
    val isDark = AppColors.darkMode
    val base = if (isDark) Color(0xFF1F2430) else Color(0xFFF1F3F6)
    val hi = if (isDark) Color(0xFF2B3242) else Color(0xFFFFFFFF)
    if (!LocalTabActive.current) return
    val inf = rememberInfiniteTransition(label = "imgShimmer")
    val shift by inf.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerShift"
    )
    Canvas(modifier = modifier) {
        val w = size.width.coerceAtLeast(1f)
        val x0 = w * shift
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(base, hi, base),
                start = Offset(x0 - w * 0.45f, 0f),
                end = Offset(x0 + w * 0.45f, size.height)
            )
        )
    }
}

@Composable
fun AppImage(
    key: ImageKey,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    imageUrl: String? = null,
    thumbnail: Boolean = false
) {
    var targetSize by remember(thumbnail) { mutableIntStateOf(if (thumbnail) 360 else 0) }
    var bitmap by remember(imageUrl) { mutableStateOf(AppImageCache.preview(imageUrl)) }
    val active = LocalTabActive.current
    LaunchedEffect(imageUrl, targetSize, active) {
        if (!active || targetSize == 0 || imageUrl.isNullOrBlank()) return@LaunchedEffect
        AppImageCache.loadRemote(imageUrl, targetSize)?.let { bitmap = it }
    }
    val sized = if (thumbnail) modifier else modifier.onSizeChanged {
        targetSize = if (maxOf(it.width, it.height) > 520) 960 else 360
    }
    Box(sized) {
        val bmp = bitmap
        if (bmp != null) Image(bmp, contentDescription, Modifier.fillMaxSize(), contentScale = contentScale)
        else if (!imageUrl.isNullOrBlank()) ShimmerImagePlaceholder(Modifier.fillMaxSize())
    }
}

@Composable
fun NicknameAvatar(nickname: String, size: Dp, modifier: Modifier = Modifier) {
    val label = nickname.substringAfterLast('-').trim().ifBlank { nickname }.take(2)
    Box(
        modifier.size(size).background(Brush.linearGradient(listOf(Color(0xFF24526B), Color(0xFF126A60)))),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.35f).sp, maxLines = 1)
    }
}

@Composable
fun UserAvatar(
    avatar: ImageKey,
    size: Dp = 48.dp,
    borderColor: Color = Color.Transparent,
    borderWidth: Dp = 0.dp,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    nickname: String = ""
) {
    if (imageUrl.isNullOrBlank() && nickname.isNotBlank()) {
        NicknameAvatar(nickname, size, modifier.clip(CircleShape))
        return
    }
    AppImage(
        key = avatar,
        contentDescription = "用户头像",
        imageUrl = imageUrl,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (borderWidth > 0.dp && borderColor != Color.Transparent) {
                    Modifier.border(borderWidth, borderColor, CircleShape)
                } else Modifier
            ),
        contentScale = ContentScale.Crop
    )
}
