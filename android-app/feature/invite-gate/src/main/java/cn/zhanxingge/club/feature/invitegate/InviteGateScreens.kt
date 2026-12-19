package cn.zhanxingge.club.feature.invitegate

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.CompactOrderButton
import cn.zhanxingge.club.core.designsystem.components.ElasticNumberTicker
import cn.zhanxingge.club.core.designsystem.components.GeometricPetalOnboardingWheel
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.components.UnderlineTextField
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.BrandConfig
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.model.toYuan
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject

/* ==================== P00 维护公告与紧急查单 ==================== */
@Composable
fun MaintenanceScreen(store: AppLiveStore, policy: JsonObject, refresh: () -> Unit, login: () -> Unit) {
    var showOrders by remember { mutableStateOf(false) }
    var orders by remember { mutableStateOf<List<JsonObject>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(showOrders) {
        if (showOrders) try {
            val path = if (store.demo) "demo/orders" else "orders"
            orders = store.api.get(API + path).rows()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = (e as? Rejected)?.message ?: "暂时无法查单，请重试" }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 60.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item { Client3DIcon(Client3DIconType.SHIELD, size = 76.dp) }
        item { Text("系统维护中", fontSize = 21.sp, fontWeight = FontWeight.Bold) }
        item {
            Text(policy.str("message"), fontSize = 14.sp, color = AppColors.InkSecondary,
                textAlign = TextAlign.Center, lineHeight = 21.sp)
        }
        if (policy.str("recoveryAt").isNotBlank()) item { Text("预计恢复：" + policy.str("recoveryAt"), fontSize = 13.sp) }
        item { PrimaryButton("刷新状态", onClick = refresh, pill = true) }
        item {
            OutlineButton(if (store.api.signedIn) "查询本店历史订单" else "登录查单", onClick = {
                if (!store.api.signedIn) login() else showOrders = true
            })
        }
        if (showOrders && orders.isNullOrEmpty()) item {
            Text(error.ifBlank { if (orders == null) "查询中…" else "本店暂无订单" }, fontSize = 13.sp)
        }
        items(orders.orEmpty()) { order ->
            SurfaceCard {
                Text(order.str("title"), fontWeight = FontWeight.Bold)
                Text("订单号：" + order.str("orderNo").ifBlank { order.str("orderId") }, fontSize = 12.sp)
                val state = when (order.str("status")) {
                    "WAIT_PAY" -> "待支付"
                    "WAIT_GRAB" -> "待接单"
                    "SERVING" -> "服务中"
                    "WAIT_ACCEPT", "WAIT_CONFIRM" -> "待验收"
                    "COMPLETED" -> "已完成"
                    "CANCELLED" -> "已取消"
                    "REFUNDED" -> "已退款"
                    else -> order.str("status")
                }
                Text("$state · ¥" + order.num("amountCents").toYuan(), fontSize = 13.sp)
            }
        }
    }
}

/* ==================== P01 离线协议强弹窗：不依赖会话、网络或远程素材 ==================== */
@Composable
fun PrivacyConsentScreen(
    onNavigate: (String) -> Unit, onAgree: () -> Unit, onDecline: () -> Unit,
    message: String = "", updated: Boolean = false, action: String = "同意并继续"
) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Column(Modifier.clip(IosRoundedShape(24.dp)).background(AppColors.BgCanvas)
            .verticalScroll(rememberScrollState()).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Client3DIcon(Client3DIconType.SHIELD, size = 58.dp)
            Text(if (updated) "协议与隐私政策已更新" else "协议与隐私保护",
                fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text("使用${BrandConfig.APP_NAME}前，请阅读以下协议。登录时会处理手机号，并记录本次登录的设备型号和应用版本。",
                fontSize = 14.sp, lineHeight = 21.sp, color = AppColors.InkSecondary)
            SettingRowItem("《用户服务协议》", onClick = { onNavigate(AppRoutes.P28_AGREE) })
            SettingRowItem("《隐私政策》", onClick = { onNavigate(AppRoutes.P28_PRIV) })
            if (message.isNotBlank()) Text(message, color = AppColors.Crimson, fontSize = 12.sp)
            PrimaryButton(action, onClick = onAgree, pill = true)
            Text("不同意并退出", fontSize = 13.sp, color = AppColors.InkSecondary,
                modifier = Modifier.clickable(onClick = onDecline).padding(8.dp))
        }
    }
}

private fun Throwable.authMessage(): String = when ((this as? Rejected)?.code) {
    40100 -> "手机号、密码或验证码不正确"
    50300 -> "短信服务暂未开通，请使用手机号密码登录"
    else -> (this as? Rejected)?.message ?: "连接失败，请重试"
}

@Composable
internal fun LoginSoftField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFF5F6F8))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (leading != null) leading()
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, fontSize = 15.sp, color = Color(0xFF9EA5B2))
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 15.sp,
                    color = Color(0xFF14161A),
                    fontWeight = FontWeight.Normal
                ),
                cursorBrush = SolidColor(Color(0xFF14161A)),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (trailing != null) trailing()
    }
}

@Composable
private fun SocialLoginIconButton(provider: SocialProvider, onClick: () -> Unit) {
    val iconRes = when (provider) {
        SocialProvider.WECHAT -> R.drawable.ic_oauth_wechat
        SocialProvider.QQ -> R.drawable.ic_oauth_qq
        SocialProvider.APPLE -> return
    }
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.White)
            .border(0.8.dp, Color(0xFFE6E8EE), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = provider.label,
            modifier = Modifier.size(26.dp)
        )
    }
}

@Composable
fun SmsCodeField(
    store: AppLiveStore,
    phone: String,
    purpose: String,
    code: String,
    onCode: (String) -> Unit,
    pillStyle: Boolean = false,
    bindSender: (suspend (JsonObject) -> kotlinx.serialization.json.JsonElement)? = null
) {
    val scope = rememberCoroutineScope()
    var wait by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<ImageBitmap?>(null) }
    var challengeId by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    LaunchedEffect(wait > 0) {
        while (wait > 0) { delay(1000); wait-- }
    }
    fun request() {
        if (wait > 0 || busy) return
        if (!phone.matches(Regex("1[3-9][0-9]{9}"))) {
            error = "请先填写 11 位手机号"
            return
        }
        if (captcha != null && answer.length != 5) {
            error = "请输入 5 位图形验证码"
            return
        }
        error = ""
        busy = true
        val recipient = phone
        scope.launch {
            try {
                if (captcha == null) {
                    val response = store.api.get(API + "auth/challenge")
                    challengeId = response.str("challengeId")
                    captcha = withContext(Dispatchers.Default) {
                        val bytes = android.util.Base64.decode(response.str("imageBase64"), android.util.Base64.DEFAULT)
                        requireNotNull(android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)).asImageBitmap()
                    }
                } else {
                    val data = body("phone" to recipient, "purpose" to purpose, "challengeId" to challengeId, "answer" to answer)
                    captcha = null
                    answer = ""
                    val result = if (purpose == "OAUTH_BIND") requireNotNull(bindSender)(data)
                        else store.api.write(API + "auth/sms-code", data)
                    wait = result.num("retryAfter").toInt()
                    store.showToast("验证码已发送，5 分钟内有效")
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = if ((e as? Rejected)?.code == 40000) "图形验证码错误或已失效，请重新获取" else e.authMessage()
            } finally { busy = false }
        }
    }
    if (pillStyle) {
        captcha?.let { image ->
            LoginSoftField(
                value = answer,
                onValueChange = { answer = it.filter(Char::isDigit).take(5) },
                placeholder = "请输入 5 位图形验证码",
                keyboardType = KeyboardType.Number,
                trailing = {
                    Image(
                        image,
                        "验证码，点击换一张",
                        modifier = Modifier
                            .width(104.dp)
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !busy) { captcha = null; answer = ""; request() }
                    )
                }
            )
        }
        LoginSoftField(
            value = code,
            onValueChange = { onCode(it.filter(Char::isDigit).take(6)) },
            placeholder = "请输入 6 位验证码",
            keyboardType = KeyboardType.Number,
            trailing = {
                Text(
                    text = when {
                        busy -> "发送中…"
                        wait > 0 -> "${wait}s"
                        captcha != null -> "确认发送"
                        else -> "获取验证码"
                    },
                    color = if (wait == 0 && !busy) Color(0xFF165DFF) else Color(0xFF9EA5B2),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clickable(enabled = wait == 0 && !busy) { request() }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                )
            }
        )
    } else {
        captcha?.let { image ->
            UnderlineTextField(answer, { answer = it.filter(Char::isDigit).take(5) }, "图形验证码", trailing = {
                Image(image, "验证码，点击换一张", modifier = Modifier.width(114.dp).height(42.dp)
                    .clickable(enabled = !busy) { captcha = null; answer = ""; request() })
            })
        }
        UnderlineTextField(code, { onCode(it.filter(Char::isDigit).take(6)) }, "短信验证码", trailing = {
            Text(when {
                busy -> "处理中…"
                wait > 0 -> "${wait}s 后重发"
                captcha != null -> "确认发送"
                else -> "获取验证码"
            }, color = AppColors.VoiceBlue, fontSize = 13.sp,
                modifier = Modifier.clickable(enabled = wait == 0 && !busy) { request() }.padding(vertical = 12.dp))
        })
    }
    if (error.isNotBlank()) Text(error, color = AppColors.Crimson, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
}

private enum class Entry(val title: String) {
    PASSWORD("手机号密码登录"),
    SMS("短信验证码登录"),
    RESET("重置登录密码")
}

@Composable
fun LoginScreen(
    store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit, resetOnly: Boolean = false,
    maintenance: Boolean = false, oauth: OAuthReturnState? = null
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(if (resetOnly) Entry.RESET else Entry.PASSWORD) }
    var phone by remember { mutableStateOf("") }
    var password by remember(mode) { mutableStateOf("") }
    var repeat by remember(mode) { mutableStateOf("") }
    var showPassword by remember(mode) { mutableStateOf(false) }
    var code by remember(phone, mode) { mutableStateOf("") }
    var agreed by remember { mutableStateOf(true) }
    var error by remember(mode) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val state = oauth ?: remember(store) { OAuthReturnState() }
    val startOAuth = rememberOAuthLogin(store, state, agreed, busy, { busy = it }, { error = it })
    fun submit() {
        if (busy) return
        if (!resetOnly && !agreed) {
            error = "请先阅读并同意《用户协议》和《隐私政策》"
            return
        }
        error = when {
            !phone.matches(Regex("1[3-9][0-9]{9}")) -> "请输入 11 位手机号"
            mode == Entry.PASSWORD && password.isBlank() -> "请输入登录密码"
            mode != Entry.PASSWORD && code.length != 6 -> "请输入 6 位短信验证码"
            mode == Entry.RESET && (password.isBlank() || password.length < 8 || password.toByteArray().size > 72) -> "新密码至少 8 位"
            mode == Entry.RESET && password != repeat -> "两次输入的密码不一致"
            else -> ""
        }
        if (error.isNotEmpty()) return
        busy = true
        scope.launch {
            try {
                val label = android.os.Build.MODEL.take(64)
                val api = store.api
                when (mode) {
                    Entry.PASSWORD -> {
                        val res = api.write(API + "auth/password-login", body("phone" to phone, "password" to password, "deviceName" to label))
                        store.acceptLogin(res.str("accessToken"), res.str("refreshToken"))
                    }
                    Entry.SMS -> {
                        val res = api.write(API + "auth/sms-login", body("phone" to phone, "code" to code, "deviceName" to label))
                        store.acceptLogin(res.str("accessToken"), res.str("refreshToken"))
                    }
                    Entry.RESET -> {
                        api.write(API + "auth/reset-password",
                            body("phone" to phone, "code" to code, "newPassword" to password))
                        if (resetOnly) store.logout() else {
                            mode = Entry.PASSWORD
                            store.showToast("密码已更新，请重新登录", ToastTone.SUCCESS)
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.authMessage() }
            finally { busy = false }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = "返回",
                    tint = Color(0xFF14161A),
                    modifier = Modifier.size(26.dp)
                )
            }
            if (!resetOnly && !maintenance) {
                Text(
                    "先逛逛",
                    fontSize = 14.sp,
                    color = Color(0xFF555C69),
                    modifier = Modifier
                        .clickable { onNavigate(AppRoutes.T1) }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(Modifier.height(24.dp))
            Text(
                BrandConfig.APP_NAME,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF8E96A4)
            )
            Text(
                mode.title,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF14161A),
                letterSpacing = (-0.4).sp
            )
            if (maintenance) {
                Text("维护期间仅支持已注册账号登录查单", fontSize = 13.sp, color = Color(0xFF8E96A4))
            }
            Spacer(Modifier.height(14.dp))
            LoginSoftField(
                value = phone,
                onValueChange = { if (!busy) phone = it.filter(Char::isDigit).take(11) },
                placeholder = "请输入手机号",
                enabled = !busy,
                keyboardType = KeyboardType.Phone,
                leading = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("+86", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFF14161A))
                        Box(Modifier.width(1.dp).height(16.dp).background(Color(0xFFDCDFE6)))
                    }
                }
            )
            if (mode == Entry.PASSWORD) {
                LoginSoftField(
                    value = password,
                    onValueChange = { if (!busy) password = it.take(72) },
                    placeholder = "请输入密码",
                    enabled = !busy,
                    password = !showPassword,
                    trailing = {
                        Icon(
                            if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                            tint = Color(0xFF8E96A4),
                            modifier = Modifier
                                .size(20.dp)
                                .clickable { showPassword = !showPassword }
                        )
                    }
                )
            } else {
                androidx.compose.runtime.key(mode) {
                    SmsCodeField(
                        store = store,
                        phone = phone,
                        purpose = if (mode == Entry.RESET) "RESET" else "LOGIN",
                        code = code,
                        onCode = { code = it },
                        pillStyle = true
                    )
                }
                if (mode == Entry.RESET) {
                    LoginSoftField(
                        value = password,
                        onValueChange = { password = it.take(72) },
                        placeholder = "新密码（至少 8 位）",
                        password = true
                    )
                    LoginSoftField(
                        value = repeat,
                        onValueChange = { repeat = it.take(72) },
                        placeholder = "再次输入新密码",
                        password = true
                    )
                }
            }
            if (error.isNotBlank()) {
                Text(error, fontSize = 12.5.sp, color = AppColors.Crimson, modifier = Modifier.padding(start = 2.dp))
            }
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (busy) Color(0xFF6B7280) else Color(0xFF14161A))
                    .clickable(enabled = !busy) { submit() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        busy -> "处理中…"
                        mode == Entry.RESET -> "确认重置"
                        mode == Entry.SMS && !maintenance -> "登录 / 注册"
                        else -> "登录"
                    },
                    color = Color.White,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (!resetOnly) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (mode == Entry.PASSWORD) "短信验证码登录" else "手机号密码登录",
                        color = Color(0xFF555C69),
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clickable(enabled = !busy) {
                                mode = if (mode == Entry.PASSWORD) Entry.SMS else Entry.PASSWORD
                            }
                            .padding(vertical = 6.dp)
                    )
                    Text(
                        if (mode == Entry.RESET) "返回密码登录" else "忘记密码",
                        color = Color(0xFF8E96A4),
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clickable(enabled = !busy) {
                                mode = if (mode == Entry.RESET) Entry.PASSWORD else Entry.RESET
                            }
                            .padding(vertical = 6.dp)
                    )
                }
                Spacer(Modifier.weight(1f, fill = true))
                Spacer(Modifier.height(24.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(Modifier.width(32.dp).height(0.5.dp).background(Color(0xFFE5E7EB)))
                        Text("其他登录方式", fontSize = 12.sp, color = Color(0xFF9EA5B2))
                        Box(Modifier.width(32.dp).height(0.5.dp).background(Color(0xFFE5E7EB)))
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(SocialProvider.WECHAT, SocialProvider.QQ).forEach { provider ->
                            SocialLoginIconButton(provider = provider) { startOAuth(provider) }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (agreed) Color(0xFF14161A) else Color.White)
                            .border(1.dp, if (agreed) Color(0xFF14161A) else Color(0xFFCBD5E1), RoundedCornerShape(4.dp))
                            .clickable { agreed = !agreed; if (agreed && error.contains("同意")) error = "" },
                        contentAlignment = Alignment.Center
                    ) {
                        if (agreed) {
                            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                    }
                    Spacer(Modifier.width(7.dp))
                    Text("已阅读并同意 ", fontSize = 12.sp, color = Color(0xFF8E96A4))
                    Text("《用户协议》", fontSize = 12.sp, color = Color(0xFF165DFF), modifier = Modifier.clickable { onNavigate(AppRoutes.P28_AGREE) })
                    Text("《隐私政策》", fontSize = 12.sp, color = Color(0xFF165DFF), modifier = Modifier.clickable { onNavigate(AppRoutes.P28_PRIV) })
                }
            }
        }
    }
}

/* ==================== P03-A 首次引导① 几何花瓣环绕引导轮盘 + 性别选择 ==================== */
@Composable
fun OnboardGenderScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var styleIdx by remember { mutableIntStateOf(0) }
    val styles = remember { listOf("冲分上星", "娱乐开黑", "语音陪练", "教学复盘") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF202636), AppColors.BgDarkHero, AppColors.BgDarkDeep)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = Color.White, modifier = Modifier.size(26.dp))
            }
            Text("跳过", fontSize = 14.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.clickable { onNavigate(AppRoutes.P03_B) }.padding(8.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text("定制你的开黑偏好", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text("选择你的开黑方式，为你匹配更合拍的队友", fontSize = 13.sp, color = Color.White.copy(alpha = 0.68f), modifier = Modifier.padding(top = 5.dp))
        Spacer(Modifier.height(16.dp))
        GeometricPetalOnboardingWheel(
            activeIndex = styleIdx,
            labels = styles,
            onSelect = { styleIdx = it }
        )
        Spacer(Modifier.height(22.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("男" to ImageKey.AVATAR_PRO_2, "女" to ImageKey.AVATAR_PRO_1).forEach { (gender, img) ->
                val active = store.userProfile.gender == gender
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(IosRoundedShape(18.dp))
                        .background(if (active) AppColors.Gold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.07f))
                        .border(1.5.dp, if (active) AppColors.Gold else Color.White.copy(alpha = 0.12f), IosRoundedShape(18.dp))
                        .clickable {
                            store.userProfile = store.userProfile.copy(gender = gender)
                            onNavigate(AppRoutes.P03_B)
                        }
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AppImage(img, gender, modifier = Modifier.fillMaxWidth().height(136.dp).clip(IosRoundedShape(12.dp)))
                    Spacer(Modifier.height(10.dp))
                    Text(if (gender == "男") "男生" else "女生", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}

/* ==================== P03-B 首次引导② 选择兴趣游戏 ==================== */
@Composable
fun OnboardGamesScreen(store: AppLiveStore, onBack: () -> Unit, onFinish: () -> Unit) {
    val allGames=store.services.distinctBy{it.tag}.map{it.tag to it.image}
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF202636), AppColors.BgDarkHero, AppColors.BgDarkDeep)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = Color.White, modifier = Modifier.size(26.dp))
            }
            Text("跳过", fontSize = 14.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.clickable(onClick = onFinish).padding(8.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("你喜欢玩哪些游戏", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text("最多选择 5 个感兴趣的游戏（已选 ${store.onboardGames.size}/5）", fontSize = 13.sp, color = Color.White.copy(alpha = 0.68f), modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            allGames.chunked(3).forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowItems.forEach { (name, img) ->
                        val picked = store.onboardGames.contains(name)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(106.dp)
                                .clip(IosRoundedShape(14.dp))
                                .border(1.5.dp, if (picked) AppColors.Gold else Color.White.copy(alpha = 0.1f), IosRoundedShape(14.dp))
                                .clickable {
                                    if (picked) store.onboardGames.remove(name)
                                    else if (store.onboardGames.size < 5) store.onboardGames.add(name)
                                    else store.showToast("最多选择 5 个游戏", ToastTone.WARN)
                                }
                        ) {
                            AppImage(img, name, modifier = Modifier.fillMaxSize())
                            Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD0C101A)))))
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(7.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(if (picked) AppColors.Gold else Color(0x70000000)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (picked) Icon(Icons.Rounded.Check, null, tint = AppColors.Obsidian, modifier = Modifier.size(13.dp))
                            }
                            Text(
                                text = name,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(7.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        PrimaryButton(
            text = "开启${BrandConfig.APP_NAME}",
            onClick = {
                onFinish()
                store.showConfirm(
                    title = "${BrandConfig.APP_NAME}未成年人模式",
                    description = "为呵护未成年人健康成长，平台推出未成年人模式。该模式下消费支付与部分功能将受限，请监护人主动选择并设置监护密码。",
                    cancelText = "开启未成年人模式",
                    confirmText = "我知道了"
                )
            },
            pill = true,
            bgColor = AppColors.Gold,
            contentColor = AppColors.Obsidian,
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
        )
    }
}

/* ==================== P05 邀请码进店 ==================== */
@Composable
fun InviteCodeScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding().imePadding()) {
        AppTopBar("加入俱乐部", onBack = onBack, grayBg = true)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SurfaceCard {
                Text("输入邀请码", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(
                    value = store.inviteInput,
                    onValueChange = { store.inviteInput = it },
                    placeholder = "汉字、数字或字母，不区分大小写",
                    trailing = { PrimaryButton("识别", compact = true, onClick = store::resolve) }
                )
                Spacer(Modifier.height(12.dp))
                Text("也可以拍摄或选择邀请二维码。图片只在本机识别，不会上传。",
                    fontSize = 12.sp, color = AppColors.InkMuted)
                Spacer(Modifier.height(10.dp))
                InvitationReader(store)
            }
            if (store.resolvedInvite != null) {
                SurfaceCard {
                    Text(store.invitePreviewName, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(store.invitePreviewMeta, fontSize = 12.sp, color = AppColors.InkMuted,
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                    PrimaryButton(if (store.api.signedIn) "确认加入并进入" else "登录后确认加入", pill = true, onClick = {
                        if (store.api.signedIn) store.join() else onNavigate(AppRoutes.P03)
                    })
                }
            }
            if (store.demo) OutlineButton("返回官方体验空间", modifier = Modifier.fillMaxWidth(),
                onClick = { onNavigate(AppRoutes.T1) })
        }
    }
}

/* ==================== 首次进入运行模式门禁（邀请码进店 / 官方演示站列表） ==================== */
@Composable
fun FirstLaunchEntryGateScreen(
    store: AppLiveStore,
    onEnterDemo: () -> Unit,
    onNeedLogin: () -> Unit
) {
    var showDemoList by remember { mutableStateOf(false) }
    val cfg = store.entryConfig
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!showDemoList) {
            Spacer(Modifier.height(16.dp))
            Text(cfg.inviteGateTitle, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
            if (cfg.inviteGateSubtitle.isNotBlank()) {
                Text(cfg.inviteGateSubtitle, fontSize = 13.5.sp, color = AppColors.InkSecondary, lineHeight = 20.sp)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .border(1.dp, AppColors.BorderHairline, RoundedCornerShape(14.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("俱乐部邀请码", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                UnderlineTextField(
                    value = store.inviteInput,
                    onValueChange = { store.inviteInput = it },
                    placeholder = "汉字、数字或字母，不区分大小写",
                    trailing = { PrimaryButton("识别", compact = true, onClick = store::resolve) }
                )
                InvitationReader(store)
            }
            if (store.resolvedInvite != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .border(1.dp, AppColors.BorderHairline, RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(store.invitePreviewName, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                    Text(store.invitePreviewMeta, fontSize = 12.sp, color = AppColors.InkMuted)
                    PrimaryButton(
                        text = if (store.api.signedIn) "确认加入并进入" else "登录后确认加入",
                        pill = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { if (store.api.signedIn) store.join() else onNeedLogin() }
                    )
                }
            }
            if (cfg.officialDemoEnabled) {
                Spacer(Modifier.height(8.dp))
                OutlineButton(
                    text = "暂不输入，浏览官方体验站",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showDemoList = true }
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("体验空间", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary)
                Text(
                    "输入邀请码",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = AppColors.FocusBlue,
                    modifier = Modifier.clickable { showDemoList = false }.padding(vertical = 8.dp, horizontal = 4.dp)
                )
            }
            // Strictly show ONLY the platform-configured Official Demo space (never expose private clubs)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .border(1.dp, AppColors.BorderHairline, RoundedCornerShape(14.dp))
                    .clickable(onClick = onEnterDemo)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(cfg.officialDemoCardTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, modifier = Modifier.weight(1f))
                    SoftTag("官方体验", bg = AppColors.TintBlue, fg = AppColors.FocusBlue)
                }
                if (cfg.officialDemoCardDesc.isNotBlank()) {
                    Text(cfg.officialDemoCardDesc, fontSize = 13.sp, color = AppColors.InkSecondary, lineHeight = 19.sp)
                }
                PrimaryButton("进入体验空间", pill = true, modifier = Modifier.fillMaxWidth(), onClick = onEnterDemo)
            }
        }
    }
}

/* ==================== P06 切换/管理俱乐部 ==================== */
@Composable
fun ClubSwitchScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var settings by remember(store) { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    fun checkLeave(id: Long, name: String) {
        scope.launch {
            try {
                val status = store.checkDeparture(id)
                if (settings != id) return@launch
                if (status.blockers.isNotEmpty()) {
                    val reasons = status.blockers.joinToString("、") {
                        when (it) {
                            "openOrder" -> "进行中的订单"
                            "afterSales" -> "未完成的退款或投诉"
                            "playerFunds" -> "达人资金或保证金"
                            "wallet" -> "店内钱包余额"
                            else -> "其他未结事项"
                        }
                    }
                    store.showConfirm("暂时无法退出「$name」", "请先处理：$reasons。", "知道了", null)
                } else {
                    store.showConfirm("退出「$name」？",
                        "退出后仍可通过历史账单查单和处理售后。再次加入须提供有效邀请码。",
                        "确认退出", danger = true, onConfirm = { store.leaveClub(status) })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.showToast((e as? Rejected)?.message ?: "暂时无法核验退店条件，请重试", ToastTone.WARN)
            }
        }
    }
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("切换俱乐部", onBack = onBack, grayBg = true, trailing = {
            if (store.api.signedIn) Text("历史账单", color = AppColors.VoiceBlue, fontSize = 14.sp,
                modifier = Modifier.clickable { onNavigate(AppRoutes.P28_ARCHIVE) }.padding(10.dp))
        })
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (store.joinedClubs.isEmpty()) item {
                Text("尚未加入私域俱乐部", fontSize = 14.sp, color = AppColors.InkMuted)
            }
            items(store.joinedClubs, key = { it.id }) { club ->
                val current = store.api.club == club.id
                val nickname = if (current) store.userProfile.nick.ifBlank { club.nickname } else club.nickname
                SurfaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Client3DIcon(Client3DIconType.CLUB, 36.dp)
                        Column(Modifier.weight(1f).clickable {
                            when {
                                !club.active -> store.showToast("该门店暂不可进入")
                                current -> onNavigate(AppRoutes.P07)
                                else -> store.switchClub(club.id)
                            }
                        }) {
                            Text(club.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(nickname.takeIf { it.isNotBlank() }, club.memberLevel.takeIf { it.isNotBlank() },
                                if (club.booster) "签约达人" else "玩家", if (club.merchant) "商家" else null)
                                .joinToString(" · "), fontSize = 12.sp, color = AppColors.InkMuted,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (club.pinned) SoftTag("置顶")
                        if (current) SoftTag("当前", bg = AppColors.TintGold, fg = AppColors.GoldText)
                        Text(if (settings == club.id) "收起" else "管理", color = AppColors.VoiceBlue, fontSize = 13.sp,
                            modifier = Modifier.clickable { settings = if (settings == club.id) null else club.id }
                                .padding(vertical = 12.dp, horizontal = 6.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                    if (!club.active) Text("门店暂停服务", fontSize = 12.sp, color = AppColors.InkMuted)
                    else if (current) OutlineButton("查看门店主页", compact = true,
                        modifier = Modifier.fillMaxWidth(), onClick = { onNavigate(AppRoutes.P07) })
                    else OutlineButton("切换至此店", compact = true, modifier = Modifier.fillMaxWidth(),
                        onClick = { store.switchClub(club.id) })
                    if (settings == club.id) {
                        SettingRowItem(if (club.pinned) "取消置顶" else "置顶此店",
                            onClick = { store.updateClub(club.id, pinned = !club.pinned) })
                        SettingRowItem(if (club.muted) "关闭本店免打扰" else "开启本店免打扰",
                            onClick = { store.updateClub(club.id, muted = !club.muted) })
                        if (current && club.active) SettingRowItem("修改本店昵称",
                            trailingText = nickname, onClick = { onNavigate(AppRoutes.P28_U) })
                        SettingRowItem("退出俱乐部", trailingText = "先核验结清状态",
                            onClick = { checkLeave(club.id, club.name) })
                    }
                }
            }
        }
        PrimaryButton("输入邀请码 / 扫码加入新俱乐部", modifier = Modifier.fillMaxWidth().padding(16.dp),
            onClick = { onNavigate(AppRoutes.P05) })
    }
}

/* ==================== P07 俱乐部主页（充足顶部安全留白 + 自适应高度） ==================== */
@Composable
fun ClubHomeScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item(key = "hero") {
            Box(modifier = Modifier.fillMaxWidth()) {
                AppImage(ImageKey.HERO_OFFICIAL, null, modifier = Modifier.matchParentSize(),
                    imageUrl = store.banners.firstOrNull()?.imageUrl)
                Box(modifier = Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x700C101A), Color(0x9E0C101A), Color(0xE80C101A)))))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 12.dp, start = 16.dp, end = 16.dp, bottom = 22.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.22f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .clickable(onClick = onBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(IosRoundedShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), IosRoundedShape(999.dp))
                                    .clickable { onNavigate(AppRoutes.P07_LIC) }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("经营者亮照", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Row(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(IosRoundedShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), IosRoundedShape(999.dp))
                                    .clickable { onNavigate(AppRoutes.P06) }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Text("切换", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text("价目表", color = Color.White, fontSize = 13.5.sp,
                                modifier = Modifier.clickable { onNavigate(AppRoutes.P09) }.padding(6.dp))
                        }
                    }
                    Spacer(Modifier.height(26.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(store.clubProfile.name, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White,
                            modifier = Modifier.weight(1f, fill = false))
                        if (store.demo) SoftTag("官方体验", bg = AppColors.Gold.copy(alpha = 0.28f), fg = AppColors.GoldSoft)
                    }
                    if (store.clubProfile.intro.isNotBlank()) Text(
                        store.clubProfile.intro,
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.84f),
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    if (store.clubProfile.hours.isNotBlank()) Text("营业时间  ${store.clubProfile.hours}",
                        fontSize = 14.sp, color = Color.White, modifier = Modifier.padding(top = 12.dp))
                    if (store.storefrontFailed) Text("门店信息加载失败，点击重试", fontSize = 14.sp, color = Color.White,
                        modifier = Modifier.clickable { store.refreshStorefront() }.padding(vertical = 10.dp))
                    if (store.clubProfile.score.isNotBlank()) Text("评分 ${store.clubProfile.score}",
                        fontSize = 13.sp, color = Color.White, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }

        item(key = "tabs") {
            Box(modifier = Modifier.fillMaxWidth().background(AppColors.BgCanvas).padding(top = 4.dp)) {
                SlidingUnderlineTabs(
                    tabs = listOf("热门服务", "认证达人", "资质牌照"),
                    selectedTab = store.p07Tab,
                    onSelect = { store.p07Tab = it },
                    showBottomDivider = true
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        when (store.p07Tab) {
            "热门服务" -> items(store.services.filter { it.onSale }.take(5), key = { it.id }) { s ->
                SurfaceCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    padding = PaddingValues(12.dp),
                    onClick = {
                        store.currentProductId = s.id
                        store.p11BasePrice = s.price
                        onNavigate(AppRoutes.P11)
                    }
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppImage(s.image, s.title, imageUrl = s.imageUrl, modifier = Modifier.size(66.dp).clip(IosRoundedShape(12.dp)))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.desc, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("¥${s.price.toYuan()}起", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                                CompactOrderButton("去下单", onClick = {
                                    store.currentProductId = s.id
                                    store.p11BasePrice = s.price
                                    onNavigate(AppRoutes.P11)
                                })
                            }
                        }
                    }
                }
            }
            "认证达人" -> items(store.talents, key = { it.id }) { t ->
                SurfaceCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    padding = PaddingValues(14.dp),
                    onClick = {
                        store.currentTalentId = t.id
                        onNavigate(AppRoutes.P18)
                    }
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppImage(t.avatar, t.name, imageUrl = t.avatarUrl, modifier = Modifier.size(52.dp).clip(CircleShape))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(t.name, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                SoftTag(t.tier)
                            }
                            Spacer(Modifier.height(7.dp))
                            NaturalVoiceBar(
                                seconds = t.voiceSec,
                                playing = store.playingVoiceId == "p07-${t.id}",
                                onClick = { store.toggleVoice("p07-${t.id}") }
                            )
                        }
                        if (t.price > 0L) {
                            Text("¥${t.price.toYuan()}/局", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                        } else {
                            SoftTag(t.designationLabel.ifBlank { "在线可约" })
                        }
                    }
                }
            }
            else -> item(key = "lic") {
                SurfaceCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    onClick = { onNavigate(AppRoutes.P07_LIC) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Client3DIcon(Client3DIconType.SHIELD, 38.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("门店主体与证照信息", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(store.company.ifBlank { store.clubProfile.name }, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                        }
                        SoftTag("查看 ›", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                    }
                }
            }
        }
    }
}

/* ==================== T1-OFF 官方直营体验空间 ==================== */
@Composable
fun OfficialExperienceScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = "官方直营体验空间",
            largeTitle = true,
            trailing = {
                SoftTag("邀请码进店", bg = AppColors.Obsidian, fg = Color.White, modifier = Modifier.clickable { onNavigate(AppRoutes.P05) })
            }
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "banner") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(IosRoundedShape(16.dp))
                        .clickable { onNavigate(AppRoutes.P05) }
                ) {
                    AppImage(ImageKey.HERO_OFFICIAL, null, imageUrl = store.banners.firstOrNull()?.imageUrl, modifier = Modifier.fillMaxSize())
                    Box(modifier = Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xEB101219), Color(0x55101219)))))
                    Column(modifier = Modifier.align(Alignment.CenterStart).padding(18.dp)) {
                        Text("官方直营体验区", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        if (store.clubProfile.hours.isNotBlank()) Text("营业时间  ${store.clubProfile.hours}", fontSize = 12.5.sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
            item(key = "icons") {
                SurfaceCard(padding = PaddingValues(vertical = 14.dp, horizontal = 8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(
                            Triple(Client3DIconType.PRICE, "价目表", AppRoutes.P09),
                            Triple(Client3DIconType.ORDER, "自助下单", AppRoutes.T2),
                            Triple(Client3DIconType.RANK, "排行榜", AppRoutes.P24),
                            Triple(Client3DIconType.PRESALE, "售前客服", AppRoutes.P22)
                        ).forEach { (ico, lbl, route) ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f).clickable {
                                    if (route == AppRoutes.P22) store.chatTarget = ChatTarget.Presale
                                    onNavigate(route)
                                }
                            ) {
                                Client3DIcon(ico, 44.dp)
                                Spacer(Modifier.height(6.dp))
                                Text(lbl, fontSize = 12.sp, color = AppColors.InkSecondary)
                            }
                        }
                    }
                }
            }
            item(key = "sec") {
                Text("体验示例服务", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            items(store.services.take(3), key = { it.id }) { s ->
                SurfaceCard(padding = PaddingValues(12.dp), onClick = {
                    store.currentProductId = s.id
                    onNavigate(AppRoutes.P11)
                }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppImage(s.image, s.title, imageUrl = s.imageUrl, modifier = Modifier.size(66.dp).clip(IosRoundedShape(12.dp)))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(s.desc, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("¥${s.price.toYuan()}起", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                                CompactOrderButton("去下单", onClick = {
                                    store.currentProductId = s.id
                                    onNavigate(AppRoutes.P11)
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}
