package cn.zhanxingge.club.feature.merchantworkbench

import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.*

@Composable
fun MerchantOnboardingScreen(store: AppLiveStore, onBack: () -> Unit) {
    SecureDocument {
        val owner = LocalLifecycleOwner.current
        var visible by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
        DisposableEffect(owner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) visible = false
                if (event == Lifecycle.Event.ON_START) visible = true
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
        // 退到后台、离开页面、换店或换账号时整个会话（含重试请求）均释放，不恢复个人信息。
        if (visible) key(store.api) { MerchantIntakePage(store,onBack) }
    }
}

@Composable
private fun MerchantIntakePage(store: AppLiveStore, onBack: () -> Unit) {
    val state = merchantData(store,"merchant-agreements",player=true)
    val intake = merchantData(store,"account/merchant-intake",player=true)
    val entry = merchantData(store,"club/merchant-entry",player=true)
    val draft = remember(intake,state.data) { IntakeDraft() }
    DisposableEffect(draft) { onDispose { draft.clear() } }
    var selected by remember(state) { mutableStateOf("") }
    val document = state.data.rows().firstOrNull { it.str("kind") == selected }
    val back: () -> Unit = { if (selected.isBlank()) onBack() else selected = "" }
    BackHandler(selected.isNotBlank()) { selected = "" }
    key(selected) {
        MerchantPage(state, when (selected) {
            "service" -> "入驻及技术服务合作协议"
            "mandate" -> "入驻授权委托书"
            else -> "商家入驻"
        }, back) {
            if (document == null) {
                items(state.data.rows(),key = { it.str("kind") }) { row ->
                    SurfaceCard {
                        val service = row.str("kind") == "service"
                        SettingRowItem(if(service)"入驻及技术服务合作协议" else "收款、分账与运营授权委托书",
                            subtitle = if(service)"所有入驻俱乐部须签署" else "非法人经办另须法人核身电签或企业电子公章",
                            trailingText = row.str("version"), onClick = { selected = row.str("kind") })
                    }
                }
                item { MerchantIntakePanel(intake,entry,draft,state.data.rows()) }
            } else {
                item { Caption(document.str("version") + " · 未签署模板，双花括号内为签约时填写的字段") }
                items(document.str("body").lines().filter { it.isNotBlank() }) { paragraph ->
                    SelectionContainer {
                        Text(paragraph,fontSize=15.sp,lineHeight=24.sp,color=AppColors.InkPrimary,
                            modifier=Modifier.fillMaxWidth().padding(horizontal=3.dp))
                    }
                }
                item { Caption("文本 SHA-256：" + document.str("sha256")) }
            }
        }
    }
}
