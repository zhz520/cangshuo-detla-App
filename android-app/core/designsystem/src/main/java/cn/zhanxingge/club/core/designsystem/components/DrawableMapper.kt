package cn.zhanxingge.club.core.designsystem.components

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.ImageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import cn.zhanxingge.club.core.network.ClubApi
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import java.util.concurrent.ConcurrentHashMap

object AppImageCache {
    private val memory = LruCache<String, ImageBitmap>(180)
    private val failedUntil = ConcurrentHashMap<String, Long>()
    private val slots = Semaphore(12)
    private val locks = Array(32) { Mutex() }
    private var api: ClubApi? = null
    var remoteRevision by mutableIntStateOf(0)
        private set
    fun bind(client: ClubApi?) {
        api = client
        memory.evictAll()
        failedUntil.clear()
        remoteRevision++
    }
    fun getRemoteOrNull(url: String?, size: Int = 360): ImageBitmap? =
        if (url.isNullOrBlank()) null else (memory.get("$size:$url") ?: memory.get("960:$url") ?: memory.get("360:$url"))
    suspend fun loadRemote(url: String?, maxDimPx: Int): ImageBitmap? {
        if (url.isNullOrBlank()) return null
        val client = api ?: return null
        val size = if (maxDimPx > 480) 960 else 360
        memory.get("$size:$url")?.let { return it }
        if (size <= 360) memory.get("960:$url")?.let { return it }
        val failKey = "$size:$url"
        val now = System.currentTimeMillis()
        val cooldown = failedUntil[failKey]
        if (cooldown != null && now < cooldown) return null
        return locks[url.hashCode() and 31].withLock {
            memory.get(failKey)?.let { return@withLock it }
            if (size <= 360) memory.get("960:$url")?.let { return@withLock it }
            slots.withPermit {
                val result = try {
                    val data = client.media(url)
                    withContext(Dispatchers.Default) {
                        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(data, 0, data.size, opt)
                        while (maxOf(opt.outWidth, opt.outHeight) / opt.inSampleSize > size * 3 / 2) opt.inSampleSize *= 2
                        opt.inJustDecodeBounds = false
                        opt.inPreferredConfig = Bitmap.Config.RGB_565
                        BitmapFactory.decodeByteArray(data, 0, data.size, opt)?.asImageBitmap()
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (client !== api) return@withPermit null
                if (result != null) {
                    failedUntil.remove(failKey)
                    memory.put(failKey, result)
                    remoteRevision++
                } else {
                    failedUntil[failKey] = System.currentTimeMillis() + 15_000L
                }
                result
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
    imageUrl: String? = null
) {
    // Start loading immediately on frame 0 (default 360px, upgrade to 960px only if measured wide hero banner)
    var targetSize by remember(imageUrl) { mutableIntStateOf(360) }
    var bitmap by remember(imageUrl) { mutableStateOf(AppImageCache.getRemoteOrNull(imageUrl, 360)) }
    LaunchedEffect(imageUrl, targetSize) {
        if (imageUrl.isNullOrBlank()) return@LaunchedEffect
        val loaded = AppImageCache.loadRemote(imageUrl, targetSize)
        if (loaded != null) bitmap = loaded
    }
    Box(modifier.onSizeChanged {
        val desired = if (maxOf(it.width, it.height) > 520) 960 else 360
        if (desired > targetSize) targetSize = desired
    }) {
        val bmp = bitmap
        if (bmp != null) Image(bmp, contentDescription, Modifier.fillMaxSize(), contentScale = contentScale)
        else if (!imageUrl.isNullOrBlank()) ShimmerImagePlaceholder(Modifier.fillMaxSize())
    }
}

@Composable
fun UserAvatar(
    avatar: ImageKey,
    size: Dp = 48.dp,
    borderColor: Color = Color.Transparent,
    borderWidth: Dp = 0.dp,
    modifier: Modifier = Modifier,
    imageUrl: String? = null
) {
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
