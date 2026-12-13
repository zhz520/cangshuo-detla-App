package cn.zhanxingge.club.core.designsystem.components

import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import java.util.WeakHashMap

// 只在主线程的 DisposableEffect 内持有。交叉淡入淡出时两个页面可能同时需要保护。
private class Holds(val previouslySecure: Boolean, var count: Int=0)
private val secureWindows=WeakHashMap<Window,Holds>()

@Composable
fun SecureDocument(content: @Composable () -> Unit) {
    val window=LocalActivity.current?.window
    if (window==null) {
        Text("当前窗口无法安全展示证照")
        return
    }
    var secured by remember(window) { mutableStateOf(false) }
    DisposableEffect(window) {
        val holds=secureWindows.getOrPut(window){ Holds((window.attributes.flags and FLAG_SECURE)!=0) }
        holds.count++
        window.addFlags(FLAG_SECURE)
        secured=(window.attributes.flags and FLAG_SECURE)!=0
        onDispose {
            holds.count--
            if (holds.count==0) {
                secureWindows.remove(window)
                if (!holds.previouslySecure) window.clearFlags(FLAG_SECURE)
            }
        }
    }
    if (secured) content()
}
