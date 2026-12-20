package cn.zhanxingge.club.feature.invitegate

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.zhanxingge.club.core.designsystem.StarBrandMark
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.BrandConfig

internal val LoginInk = Color(0xFF171821)
internal val LoginYellow = Color(0xFFFFD548)
internal val LoginMuted = Color(0xFF62636E)
internal val LoginField = Color(0xFFF5F5F7)

@Composable
internal fun LoginButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    secondary: Boolean = false,
    onClick: () -> Unit
) {
    val primary = !secondary && (enabled || loading)
    Box(
        modifier.fillMaxWidth().heightIn(min = 52.dp)
            .clip(RoundedCornerShape(50))
            .background(if (primary) LoginInk else LoginField)
            .clickable(enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(21.dp), color = LoginYellow, strokeWidth = 2.dp)
        else Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            color = if (primary) LoginYellow else if (enabled) LoginInk else LoginMuted)
    }
}

// 只渲染 APK 内置资源。首次授权前，不能依赖会话、网络图片或 SDK。
@Composable
internal fun LoginWelcome(onLogin: (() -> Unit)? = null) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(Color.White).systemBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        val compact = maxHeight < 500.dp
        val height = maxHeight
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min = height).padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(height * if (compact) 0.08f else 0.21f))
                StarBrandMark(Modifier.size(if (compact) 78.dp else 112.dp))
                Spacer(Modifier.height(12.dp))
                Text(BrandConfig.APP_NAME, color = LoginInk, fontSize = 29.sp,
                    fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            }
            if (onLogin != null) {
                LoginButton("登录", Modifier.padding(top = 36.dp, bottom = height * if (compact) 0.08f else 0.13f),
                    onClick = onLogin)
            }
        }
    }
}

// Separate focus and hit areas: inline links can overlap when the sentence wraps on a narrow phone.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgreementLinks(
    prefix: String,
    onOpen: (String) -> Unit,
    compact: Boolean = false,
    centered: Boolean = false
) {
    val font = if (compact) 13.sp else 15.sp
    val line = if (compact) 20.sp else 23.sp
    val alignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    @Composable fun document(label: String, route: String) {
        Box(Modifier.heightIn(min = 48.dp)
            .clickable(role = Role.Button) { onOpen(route) }
            .padding(horizontal = 3.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center) {
            Text(label, fontSize = font, lineHeight = line, color = LoginInk,
                fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        if (prefix.isNotEmpty()) Text(prefix, fontSize = font, lineHeight = line, color = LoginMuted)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, alignment)
        ) {
            document("《用户服务协议》", AppRoutes.P28_AGREE)
            document("《隐私政策》", AppRoutes.P28_PRIV)
        }
    }
}

@Composable
fun PrivacyConsentScreen(
    onNavigate: (String) -> Unit, onAgree: () -> Unit, onDecline: () -> Unit,
    message: String = "", updated: Boolean = false, action: String = "同意并继续"
) {
    LoginWelcome()
    Dialog(
        onDismissRequest = onDecline,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth()
                    .background(Color.White, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .navigationBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (updated) "协议与隐私政策已更新" else "个人信息保护提示",
                        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = LoginInk,
                        fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    AgreementLinks(
                        if (updated) "请重新阅读" else "欢迎使用${BrandConfig.APP_NAME}，请阅读",
                        onNavigate
                    )
                    if (updated) {
                        Text("同意后将按新版协议处理您的个人信息。不同意可退出应用。", color = LoginMuted,
                            fontSize = 15.sp, lineHeight = 24.sp)
                    } else {
                        Text("我们使用手机号注册、验证账号。为保护账号安全，登录时会记录设备型号、应用版本和登录时间。",
                            color = LoginMuted, fontSize = 15.sp, lineHeight = 24.sp)
                        Text("签约达人及防沉迷需进行实名核验。录制语音时才会申请麦克风权限，拒绝不影响登录。您可在设置中管理授权。",
                            color = LoginMuted, fontSize = 15.sp, lineHeight = 24.sp)
                    }
                    if (message.isNotBlank()) Text(message, color = AppColors.Crimson, fontSize = 14.sp)
                }
                Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LoginButton("不同意并退出", Modifier.weight(1f), secondary = true, onClick = onDecline)
                    LoginButton(action, Modifier.weight(1f), onClick = onAgree)
                }
            }
        }
    }
}

@Composable
internal fun LoginConsentDialog(
    action: String, onOpen: (String) -> Unit, onCancel: () -> Unit, onConfirm: () -> Unit
) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 28.dp)
                .background(Color.White, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("用户协议与隐私保护", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = LoginInk)
            Spacer(Modifier.height(16.dp))
            AgreementLinks("我已阅读并同意", onOpen, centered = true)
            Spacer(Modifier.height(22.dp))
            LoginButton(action, onClick = onConfirm)
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onCancel),
                contentAlignment = Alignment.Center) {
                Text("不同意", color = LoginMuted, fontSize = 15.sp)
            }
        }
    }
}
