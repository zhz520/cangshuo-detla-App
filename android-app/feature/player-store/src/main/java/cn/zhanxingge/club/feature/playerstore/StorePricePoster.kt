package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppImageCache
import cn.zhanxingge.club.core.designsystem.components.ShimmerImagePlaceholder
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore

@Composable
internal fun StorePricePoster(store: AppLiveStore, url: String) = key(store, url) {
    var retry by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    var poster by remember { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(retry) {
        failed = false
        poster = AppImageCache.loadRemote(url, 2160)
        failed = poster == null
    }
    val bitmap = poster
    when {
        bitmap != null -> Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
            Text(if (expanded) "收起价目图" else "查看完整价目图", fontSize = 13.sp, color = AppColors.VoiceBlue)
            val box = Modifier.fillMaxWidth().padding(top = 6.dp)
            Image(bitmap, "门店价目图", if (expanded) box.aspectRatio(bitmap.width.toFloat() / bitmap.height) else box.height(140.dp),
                contentScale = ContentScale.Fit)
        }
        failed -> Text("价目图加载失败，点击重试", color = AppColors.VoiceBlue,
            modifier = Modifier.clickable { retry++ }.padding(vertical = 10.dp))
        else -> ShimmerImagePlaceholder(Modifier.fillMaxWidth().height(140.dp))
    }
}
