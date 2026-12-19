package cn.zhanxingge.club.feature.invitegate

import android.content.Intent
import android.net.Uri
import android.os.SystemClock.elapsedRealtime
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*

private fun oauthProblem(error: Exception, name: String) = when ((error as? Rejected)?.code) {
    50301 -> "${name}登录尚未配置，请使用短信或账号密码登录"
    40101 -> "回执无效、已使用或已过期，请核对或重新授权"
    40908 -> "账号已有其他绑定，本次未更改，请用原方式登录"
    40100 -> "短信验证码不正确或已过期，请重新验证"
    50300 -> "当前无法绑定手机号，请稍后重试"
    else -> (error as? Rejected)?.message ?: "无法完成授权，请检查网络和浏览器后重试"
}

@Composable
internal fun rememberOAuthLogin(
    store: AppLiveStore, state: OAuthReturnState, agreed: Boolean, busy: Boolean,
    setBusy: (Boolean) -> Unit, report: (String) -> Unit
): (SocialProvider) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val consent by rememberUpdatedState(agreed)
    val inProgress by rememberUpdatedState(busy)
    var launching by remember(store) { mutableStateOf(false) }
    var pending by remember(store) { mutableStateOf(state.pending) }
    fun clear() {
        if (state.pending === pending) state.pending = null
        pending = null
    }

    pending?.let { flow ->
        OAuthDialog(store, flow, active = { consent && pending === flow && store.api.policyActive }, dismiss = { problem ->
            clear()
            if (problem.isNotBlank()) report(problem)
        })
    }

    return start@{ provider ->
        if (inProgress || launching || pending != null) return@start
        if (!consent) {
            report("请先阅读并同意《用户协议》和《隐私政策》")
            return@start
        }
        launching = true
        setBusy(true)
        report("")
        scope.launch {
            try {
                val (flow, url) = OAuthAttempt.start(store.api, provider, elapsedRealtime())
                ensureActive()
                if (!consent || !store.api.policyActive) return@launch
                state.pending = flow
                pending = flow
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                clear()
                report(oauthProblem(e, provider.label))
            } finally {
                launching = false
                setBusy(false)
            }
        }
    }
}

@Composable
private fun OAuthDialog(store: AppLiveStore, flow: OAuthAttempt, active: () -> Boolean, dismiss: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(active)
    val name = flow.provider.label
    var binding by remember(flow) { mutableStateOf(flow.binding) }
    var phone by remember(flow) { mutableStateOf("") }
    var code by remember(phone) { mutableStateOf("") }
    var receipt by remember(flow) { mutableStateOf("") }
    var busy by remember(flow) { mutableStateOf(false) }
    var error by remember(flow) { mutableStateOf("") }
    val expired = "授权已过期，请重新点击${name}登录"
    LaunchedEffect(flow, binding) {
        while (isActive && flow.deadline > elapsedRealtime()) delay(minOf(1_000L, flow.deadline - elapsedRealtime()))
        dismiss(expired)
    }
    fun submit() {
        if (busy || !current()) return
        if (elapsedRealtime() >= flow.deadline) { dismiss(expired); return }
        val device = android.os.Build.MODEL.take(64).ifBlank { "Android" }
        val input = if (binding) flow.bind(phone, code, device) else flow.finish(receipt, device)
        busy = true
        error = ""
        scope.launch {
            try {
                val response = store.api.write(flow.provider.path, input)
                ensureActive()
                if (!current()) return@launch
                if (elapsedRealtime() >= flow.deadline) { dismiss(expired); return@launch }
                if (!binding && response.str("status") == "PHONE_BINDING_REQUIRED") {
                    flow.awaitPhone(elapsedRealtime())
                    receipt = ""
                    binding = true
                } else {
                    val token = response.str("accessToken")
                    val refresh = response.str("refreshToken")
                    check(token.isNotBlank())
                    dismiss("")
                    store.acceptLogin(token, refresh)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = oauthProblem(e, name) }
            finally { busy = false }
        }
    }

    Dialog(onDismissRequest = { if (!busy) dismiss("") },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
        Column(
            modifier = Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(if (binding) "绑定手机号" else "${name}授权", fontSize = 21.sp,
                fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
            Text(if (binding) "确认将本次授权的${name}身份绑定到下方手机号。未注册的手机号将创建账号。"
                else "完成浏览器授权后，输入页面上的 8 位回执。若取消授权或浏览器提示失败，请返回并重新登录。",
                color = Color(0xFF64748B), fontSize = 13.sp, lineHeight = 20.sp)
            if (binding) {
                LoginSoftField(value = phone, onValueChange = { phone = it.filter { c -> c in '0'..'9' }.take(11) },
                    placeholder = "请输入手机号", enabled = !busy, keyboardType = KeyboardType.Phone)
                SmsCodeField(store, phone, "OAUTH_BIND", code, { if (!busy) code = it }, pillStyle = true,
                    bindSender = { challenge ->
                        check(current() && !busy && elapsedRealtime() < flow.deadline)
                        store.api.write(flow.provider.path, flow.send(challenge))
                    })
            } else {
                LoginSoftField(value = receipt, onValueChange = { receipt = it.filter { c -> c in '0'..'9' }.take(8) },
                    placeholder = "输入 8 位授权回执", enabled = !busy, keyboardType = KeyboardType.Number)
            }
            if (error.isNotBlank()) Text(error, color = Color(0xFFBE123C), fontSize = 13.sp)
            val valid = !busy && if (binding) phone.matches(Regex("1[3-9][0-9]{9}")) && code.length == 6 else receipt.length == 8
            Box(modifier = Modifier.fillMaxWidth().background(if (valid) Color(0xFF111827) else Color(0xFF94A3B8),
                RoundedCornerShape(16.dp)).clickable(enabled = valid) { submit() }.padding(15.dp), contentAlignment = Alignment.Center) {
                Text(if (busy) "验证中…" else if (binding) "确认绑定并登录" else "验证回执", color = Color.White, fontSize = 15.sp)
            }
            Text("取消并返回", color = Color(0xFF475569), fontSize = 14.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).clickable(enabled = !busy) { dismiss("") }.padding(8.dp))
        }
    }
}
