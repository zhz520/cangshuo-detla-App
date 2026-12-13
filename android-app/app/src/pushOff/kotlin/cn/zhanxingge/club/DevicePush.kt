package cn.zhanxingge.club

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.Mode

// 普通构建没有推送依赖、后台组件、通知权限请求或注册请求。
internal object DevicePush {
    fun reset(context: Context) = Unit
    fun pause(context: Context) = Unit
    fun attach(store: AppLiveStore) = Unit
    fun preference(app: Context, store: AppLiveStore, mode: Mode, enabled: Boolean) = Unit
    @Composable fun WatchPermission() = Unit
    suspend fun restore(context: Context, store: AppLiveStore, privacy: String) = Unit

    @Composable
    fun Controls(store: AppLiveStore, mode: Mode, enabled: Boolean) {
        Text("此安装包不含离线推送。设置保存在当前俱乐部，不代表已开通系统通知。",
            color = AppColors.InkMuted, fontSize = 13.sp)
    }
}
