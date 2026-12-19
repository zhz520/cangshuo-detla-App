package cn.zhanxingge.club.feature.playerstore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.EmptyResult
import cn.zhanxingge.club.core.designsystem.components.InlineRegionSkeleton
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.toYuan
import cn.zhanxingge.club.core.network.SavedProduct

@Composable
fun SavedProductsScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    LaunchedEffect(store) {
        store.refreshSavedProducts()
        store.favorites()
    }
    val products = store.savedProducts.values.toList()
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("本店收藏", onBack, trailing = {
            Text("刷新", color = AppColors.FocusBlue, fontSize = 14.sp,
                modifier = Modifier.clickable(enabled = !store.savedProductsLoading) {
                    store.refreshSavedProducts()
                    store.favorites()
                }.padding(8.dp))
        })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("商品", modifier = Modifier.weight(1f), color = AppColors.InkPrimary,
                        fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(if (store.favoritesFailed) "重试同步关注" else if (store.favoritesLoading) "同步中…" else "关注达人 ${store.likedTalents.size} ›", color = AppColors.FocusBlue, fontSize = 14.sp,
                        modifier = Modifier.clickable {
                            if (store.favoritesFailed) store.favorites() else {
                                store.t3Filter = "已关注"
                                onNavigate(AppRoutes.T3)
                            }
                        }.padding(vertical = 10.dp))
                }
            }
            if (products.isEmpty()) item {
                when {
                    store.savedProductsLoading -> InlineRegionSkeleton(count = 2)
                    store.savedProductsFailed -> EmptyResult("收藏加载失败", action = "重试") { store.refreshSavedProducts() }
                    else -> EmptyResult("暂无在售的收藏商品", action = "去选服务") { onNavigate(AppRoutes.T2) }
                }
            }
            items(products, key = { it.id }) { SavedProductRow(store, it, onNavigate) }
        }
    }
}

@Composable
internal fun SavedProductRow(store: AppLiveStore, item: SavedProduct, onNavigate: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable {
            scope.launch {
                store.request { store.openSavedProduct(item.id) { onNavigate(AppRoutes.P11) } }
            }
        }.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppImage(ImageKey.AVATAR_DOODLE, item.title, Modifier.size(64.dp).clip(IosRoundedShape(10.dp)),
                imageUrl = item.imageUrl, thumbnail = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, fontSize = 15.sp, color = AppColors.InkPrimary, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("¥${item.cents.toYuan()} 起", fontSize = 14.sp, color = AppColors.Crimson)
            }
        }
        Text("取消收藏", fontSize = 13.sp, color = AppColors.InkSecondary,
            modifier = Modifier.clickable(enabled = !store.savedProductsLoading) {
                store.setProductFavorite(item.id, false)
            }.padding(start = 12.dp, top = 14.dp, bottom = 14.dp))
    }
}
