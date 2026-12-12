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
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/**
 * 全部 ImageKey 统一映射至 https://chuan742.idcgov.cn/ 真实线上图片（旧本地占位图已彻底删除）。
 */
fun ImageKey.toDefaultRemoteUrl(): String = when (this) {
    ImageKey.AVATAR_DOODLE,
    ImageKey.AVATAR_PRO_1 -> "https://chuan742.idcgov.cn/file/742/2026/11/13/07ce5592a4de47b883f556d9959691ee.jpg"
    ImageKey.AVATAR_PRO_2 -> "https://chuan742.idcgov.cn/file/742/2026/11/13/b09f08c4129746c4bfcbbd4e6428aba2.jpg"
    ImageKey.AVATAR_PRO_3 -> "https://chuan742.idcgov.cn/file/742/2026/11/13/5e499450e6874ebaa5c9982e9b5813c9.jpg"
    ImageKey.GAME_HOK -> "https://chuan742.idcgov.cn/file/742/2026/11/29/18dd8421436a46f4b2ea9a441d815e72.jpg"
    ImageKey.GAME_HOK_2 -> "https://chuan742.idcgov.cn/file/742/2026/11/29/2a3c5a10b8fd4fb6bd2a23e9db4086b5.jpg"
    ImageKey.GAME_PEACE -> "https://chuan742.idcgov.cn/file/742/2026/12/03/b4f092b2f73b4b13a25f6b512797a502.jpg"
    ImageKey.HERO_SEASON -> "https://chuan742.idcgov.cn/file/742/2026/12/06/5543a983ece746749a0f8843425941ef.jpg"
    ImageKey.HERO_OFFICIAL -> "https://chuan742.idcgov.cn/file/742/2026/12/06/b28df47f9be242ccacfab6ff69088b6a.jpg"
}

/**
 * 零第三方依赖的远端 HTTPS 图片加载器与内存 LruCache：
 * - 自动识别并解压 CDN 返回的 GZIP 响应（同时校验 Content-Encoding 与 0x1F8B 魔数）
 * - 6 路并发限流 + 自动降采样 + RGB_565 低内存解码
 * - 加载完成通知 remoteRevision 供 Canvas 舞台实时刷新，未就绪时统一呈现骨架微光动效
 */
object AppImageCache {
    private val remoteCache = LruCache<String, ImageBitmap>(160)
    private val failedUrls = ConcurrentHashMap.newKeySet<String>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val netPermits = Semaphore(8)

    var remoteRevision by mutableIntStateOf(0)
        private set

    fun getRemoteOrNull(url: String?): ImageBitmap? {
        if (url.isNullOrBlank()) return null
        return synchronized(remoteCache) { remoteCache.get(url) }
    }

    suspend fun loadRemote(url: String?, maxDimPx: Int = 520): ImageBitmap? {
        if (url.isNullOrBlank() || !url.startsWith("https://")) return null
        getRemoteOrNull(url)?.let { return it }
        if (failedUrls.contains(url)) return null
        if (!inFlight.add(url)) {
            repeat(12) {
                delay(120)
                getRemoteOrNull(url)?.let { return it }
                if (!inFlight.contains(url)) return getRemoteOrNull(url)
            }
            return getRemoteOrNull(url)
        }
        return try {
            withContext(Dispatchers.IO) {
                netPermits.withPermit {
                    getRemoteOrNull(url)?.let { return@withPermit it }
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000
                        readTimeout = 9000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) XingGeClub/2.0")
                        setRequestProperty("Accept", "image/webp,image/jpeg,image/png,*/*")
                        setRequestProperty("Accept-Encoding", "gzip")
                    }
                    try {
                        if (conn.responseCode !in 200..299) {
                            failedUrls.add(url)
                            return@withPermit null
                        }
                        val rawBytes = conn.inputStream.use { it.readBytes() }
                        val isGzipHeader = conn.contentEncoding?.contains("gzip", ignoreCase = true) == true
                        val isGzipMagic = rawBytes.size >= 2 &&
                            rawBytes[0] == 0x1f.toByte() &&
                            rawBytes[1] == 0x8b.toByte()
                        val bytes = if (isGzipHeader || isGzipMagic) {
                            GZIPInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() }
                        } else {
                            rawBytes
                        }
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        var sample = 1
                        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                        while (maxSide / (sample * 2) >= maxDimPx) {
                            sample *= 2
                        }
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.RGB_565
                        }
                        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                        if (decoded != null) {
                            val img = decoded.asImageBitmap()
                            synchronized(remoteCache) { remoteCache.put(url, img) }
                            withContext(Dispatchers.Main) { remoteRevision += 1 }
                            img
                        } else {
                            failedUrls.add(url)
                            null
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
            }
        } catch (_: Throwable) {
            failedUrls.add(url)
            null
        } finally {
            inFlight.remove(url)
        }
    }

    suspend fun preloadAll(@Suppress("UNUSED_PARAMETER") resources: Resources) = withContext(Dispatchers.IO) {
        val criticalUrls = listOf(
            ImageKey.HERO_SEASON.toDefaultRemoteUrl(),
            ImageKey.HERO_OFFICIAL.toDefaultRemoteUrl(),
            ImageKey.AVATAR_PRO_1.toDefaultRemoteUrl(),
            ImageKey.GAME_HOK.toDefaultRemoteUrl(),
            ImageKey.GAME_HOK_2.toDefaultRemoteUrl(),
            ImageKey.GAME_PEACE.toDefaultRemoteUrl()
        )
        for (u in criticalUrls) {
            runCatching { loadRemote(u, maxDimPx = 720) }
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
    val resolvedUrl = imageUrl?.takeIf { it.startsWith("https://") } ?: key.toDefaultRemoteUrl()
    var bitmap by remember(resolvedUrl) { mutableStateOf(AppImageCache.getRemoteOrNull(resolvedUrl)) }

    if (bitmap == null) {
        LaunchedEffect(resolvedUrl) {
            AppImageCache.loadRemote(resolvedUrl, maxDimPx = 720)?.let { bitmap = it }
        }
    }

    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale
        )
    } else {
        ShimmerImagePlaceholder(modifier = modifier)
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
