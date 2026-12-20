package cn.zhanxingge.club.feature.invitegate

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.CompactOrderButton
import cn.zhanxingge.club.core.designsystem.components.EmptyResult
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.SearchPillField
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

private val LoginPhone = Regex("1[3-9][0-9]{9}")

private fun Throwable.authMessage(): String = when ((this as? Rejected)?.code) {
    40100 -> "手机号、密码或验证码不正确"
    50300 -> "暂时无法验证，请稍后重试或更换登录方式"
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
    trailing: (@Composable () -> Unit)? = null,
    onDone: (() -> Unit)? = null
) {
    BasicTextField(
        value = value, onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(LoginField)
            .semantics { contentDescription = placeholder },
        enabled = enabled, singleLine = true,
        textStyle = TextStyle(fontSize = 17.sp, color = LoginInk),
        cursorBrush = SolidColor(LoginInk),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType,
            imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        decorationBox = { input ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 18.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                leading?.invoke()
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, color = LoginMuted, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
                trailing?.invoke()
            }
        }
    )
}

@Composable
private fun SocialLoginIconButton(provider: SocialProvider, enabled: Boolean, onClick: () -> Unit) {
    val iconRes = when (provider) {
        SocialProvider.WECHAT -> R.drawable.ic_oauth_wechat
        SocialProvider.QQ -> R.drawable.ic_oauth_qq
        SocialProvider.APPLE -> return
    }
    Image(
        painter = painterResource(iconRes), contentDescription = "${provider.label}登录",
        modifier = Modifier.size(52.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(11.dp)
    )
}

@Composable
fun SmsCodeField(
    store: AppLiveStore,
    phone: String,
    purpose: String,
    code: String,
    onCode: (String) -> Unit,
    pillStyle: Boolean = false,
    bindSender: (suspend (JsonObject) -> kotlinx.serialization.json.JsonElement)? = null,
    enabled: Boolean = true,
    onSending: (Boolean) -> Unit = {},
    onCodeDone: (() -> Unit)? = null,
    authorize: ((() -> Unit) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    var wait by remember(store, phone, purpose) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(phone, purpose) { mutableStateOf("") }
    var captcha by remember(phone, purpose) { mutableStateOf<ImageBitmap?>(null) }
    var challengeId by remember(phone, purpose) { mutableStateOf("") }
    var answer by remember(phone, purpose) { mutableStateOf("") }
    LaunchedEffect(wait > 0) {
        while (wait > 0) { delay(1000); wait-- }
    }
    fun send(refresh: Boolean) {
        if (busy || wait > 0 || !enabled || !store.api.policyActive) return
        if (refresh) { captcha = null; answer = "" }
        error = ""
        busy = true
        onSending(true)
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
                    val data = body("phone" to phone, "purpose" to purpose, "challengeId" to challengeId, "answer" to answer)
                    captcha = null
                    answer = ""
                    val result = if (purpose == "OAUTH_BIND") requireNotNull(bindSender)(data)
                        else store.api.write(API + "auth/sms-code", data)
                    wait = result.num("retryAfter").toInt()
                    onCode("")
                    store.showToast("验证码已发送，5 分钟内有效")
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = when ((e as? Rejected)?.code) {
                    40000 -> "图形验证码错误或已失效，请重新获取"
                    50300 -> "暂时无法发送短信，请稍后再试"
                    else -> e.authMessage()
                }
            } finally {
                busy = false
                onSending(false)
            }
        }
    }
    fun request(refresh: Boolean = false) {
        if (wait > 0 || busy || !enabled) return
        if (!phone.matches(LoginPhone)) {
            error = "请先填写 11 位手机号"
            return
        }
        if (!refresh && captcha != null && answer.length != 5) {
            error = "请输入 5 位图形验证码"
            return
        }
        // 登录和找回密码从首张图形验证码就需要确认；绑定、注销分别由授权流程和已登录账号发起。
        when (purpose) {
            "LOGIN", "RESET" -> authorize?.invoke { send(refresh) }
            "OAUTH_BIND" -> if (bindSender != null) send(refresh)
            "DELETE" -> if (store.api.signedIn) send(refresh)
        }
    }
    val active = enabled && !busy
    val label = when {
        busy -> "加载中"
        wait > 0 -> "${wait}s 后重发"
        captcha != null -> "发送短信"
        else -> "获取验证码"
    }
    val changeAnswer: (String) -> Unit = { answer = it.filter { c -> c in '0'..'9' }.take(5) }
    val changeCode: (String) -> Unit = { onCode(it.filter { c -> c in '0'..'9' }.take(6)) }
    val sendButton: @Composable () -> Unit = {
        Text(label, color = if (active && wait == 0) LoginInk else LoginMuted,
            fontSize = 14.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clickable(enabled = active && wait == 0, role = Role.Button) { request() }
                .padding(horizontal = 6.dp, vertical = 14.dp))
    }
    captcha?.let { image ->
        val picture: @Composable () -> Unit = {
            Image(image, "图形验证码，点击换一张", modifier = Modifier.width(104.dp).height(44.dp)
                .clickable(enabled = active, role = Role.Button) { request(refresh = true) })
        }
        if (pillStyle) {
            LoginSoftField(answer, changeAnswer, "图形验证码", enabled = active, keyboardType = KeyboardType.Number,
                trailing = picture, onDone = { request() })
        } else {
            UnderlineTextField(answer, changeAnswer, "图形验证码", trailing = picture)
        }
    }
    if (pillStyle) {
        LoginSoftField(code, changeCode, "短信验证码", enabled = active, keyboardType = KeyboardType.Number,
            trailing = sendButton, onDone = onCodeDone)
    } else {
        UnderlineTextField(code, changeCode, "短信验证码", trailing = sendButton)
    }
    if (error.isNotBlank()) Text(error, color = AppColors.Crimson, fontSize = 13.sp,
        modifier = Modifier.padding(start = 4.dp))
}

private enum class Entry { PASSWORD, SMS, RESET }

private class LoginAction(val label: String, val proceed: () -> Unit)

@Composable
fun LoginScreen(
    store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit, resetOnly: Boolean = false,
    maintenance: Boolean = false, oauth: OAuthReturnState? = null
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val state = oauth ?: remember(store) { OAuthReturnState() }
    var form by remember(store) { mutableStateOf(resetOnly || maintenance || state.waiting) }
    var mode by remember(store) { mutableStateOf(if (resetOnly) Entry.RESET else Entry.PASSWORD) }
    var phone by remember(store) { mutableStateOf("") }
    // 表单只驻留在当前组合中，不写入系统状态或磁盘。协议正文由上层覆盖显示。
    var password by remember(phone) { mutableStateOf("") }
    var newPassword by remember(phone, mode) { mutableStateOf("") }
    var repeat by remember(phone, mode) { mutableStateOf("") }
    var showPassword by remember(phone, mode) { mutableStateOf(false) }
    var loginCode by remember(phone) { mutableStateOf("") }
    var resetCode by remember(phone, mode) { mutableStateOf("") }
    val code = if (mode == Entry.RESET) resetCode else loginCode
    var error by remember(phone, mode) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var pending by remember(store) { mutableStateOf<LoginAction?>(null) }
    var smsConsent by remember(store, phone, mode) { mutableStateOf(false) }
    var provider by remember(store) { mutableStateOf<SocialProvider?>(null) }
    val startOAuth = rememberOAuthLogin(
        store, state, agreed = provider != null || state.waiting, busy = busy || sending,
        setBusy = { busy = it; if (!it) provider = null }, report = { error = it }
    )
    // 只在确认后启动新授权。浏览器返回的同一笔授权仅恢复回执，不重发 START。
    LaunchedEffect(provider) {
        provider?.let {
            if (!state.waiting && store.api.policyActive) startOAuth(it) else provider = null
        }
    }
    val locked = busy || sending || provider != null
    fun navigateBack() {
        if (locked) return
        focus.clearFocus()
        error = ""
        when {
            resetOnly -> onBack()
            mode == Entry.RESET -> mode = Entry.PASSWORD
            maintenance -> onBack()
            else -> {
                form = false
                password = ""
                loginCode = ""
                showPassword = false
                smsConsent = false
                mode = Entry.PASSWORD
            }
        }
    }
    BackHandler(enabled = form) { navigateBack() }
    fun openDocument(route: String) {
        if (locked) return
        focus.clearFocus()
        pending = null
        onNavigate(route)
    }
    fun confirm(label: String, proceed: () -> Unit) {
        if (busy || sending || provider != null || pending != null || !store.api.policyActive) return
        focus.clearFocus()
        error = ""
        pending = LoginAction(label, proceed)
    }
    fun submit() {
        if (busy || sending || !store.api.policyActive) return
        busy = true
        error = ""
        scope.launch {
            try {
                val api = store.api
                val device = android.os.Build.MODEL.take(64).ifBlank { "Android" }
                if (mode == Entry.RESET) {
                    api.write(API + "auth/reset-password",
                        body("phone" to phone, "code" to code, "newPassword" to newPassword))
                    ensureActive()
                    if (resetOnly) store.logout() else {
                        password = ""
                        loginCode = ""
                        mode = Entry.PASSWORD
                        store.showToast("密码已更新，请重新登录", ToastTone.SUCCESS)
                    }
                } else {
                    val res = if (mode == Entry.PASSWORD) {
                        api.write(API + "auth/password-login",
                            body("phone" to phone, "password" to password, "deviceName" to device))
                    } else {
                        api.write(API + "auth/sms-login",
                            body("phone" to phone, "code" to code, "deviceName" to device))
                    }
                    ensureActive()
                    if (api.policyActive) store.acceptLogin(res.str("accessToken"), res.str("refreshToken"))
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.authMessage() }
            finally { busy = false }
        }
    }
    fun requestSubmit() {
        if (locked || pending != null) return
        error = when {
            !phone.matches(LoginPhone) -> "请输入正确的 11 位手机号"
            mode == Entry.PASSWORD && password.isBlank() -> "请输入登录密码"
            mode != Entry.PASSWORD && code.length != 6 -> "请输入 6 位短信验证码"
            mode == Entry.RESET && (newPassword.isBlank() || newPassword.length < 8) -> "新密码至少 8 位"
            mode == Entry.RESET && newPassword.toByteArray().size > 72 -> "新密码过长，请缩短后重试"
            mode == Entry.RESET && newPassword != repeat -> "两次输入的密码不一致"
            else -> ""
        }
        if (error.isNotEmpty()) return
        focus.clearFocus()
        if (smsConsent && mode != Entry.PASSWORD) submit()
        else confirm(if (mode == Entry.RESET) "同意并重置" else "同意并登录") { submit() }
    }

    Crossfade(form, animationSpec = tween(330), label = "login") { showForm ->
        if (!showForm) {
            LoginWelcome { form = true }
            return@Crossfade
        }
        val enabled = form && !locked
        Column(
            Modifier.fillMaxSize().background(Color.White).systemBarsPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "返回", tint = LoginInk,
                    modifier = Modifier.size(48.dp).clickable(enabled = enabled, role = Role.Button) { navigateBack() }
                        .padding(9.dp)
                )
            }
            Column(
                Modifier.widthIn(max = 490.dp).fillMaxWidth().weight(1f)
                    .verticalScroll(rememberScrollState()).padding(horizontal = 26.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(if (mode == Entry.RESET) "重置密码" else "登录${BrandConfig.APP_NAME}",
                    fontSize = 27.sp, fontWeight = FontWeight.Bold, color = LoginInk)
                if (maintenance) Text("维护期间仅支持已注册账号登录查单", fontSize = 14.sp, color = LoginMuted)
                Spacer(Modifier.height(16.dp))
                LoginSoftField(
                    value = phone,
                    onValueChange = { phone = it.filter { c -> c in '0'..'9' }.take(11) },
                    placeholder = "请输入手机号", enabled = enabled, keyboardType = KeyboardType.Phone,
                    leading = {
                        Text("+86", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LoginInk)
                        Box(Modifier.width(1.dp).height(16.dp).background(Color(0xFFDADAE0)))
                    }
                )
                if (mode == Entry.PASSWORD) {
                    LoginSoftField(
                        value = password, onValueChange = { error = ""; password = it.take(72) },
                        placeholder = "请输入密码", enabled = enabled, password = !showPassword,
                        keyboardType = KeyboardType.Password, onDone = { requestSubmit() },
                        trailing = {
                            Icon(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                                tint = LoginMuted, modifier = Modifier.size(48.dp)
                                    .clickable(enabled = enabled, role = Role.Button) { showPassword = !showPassword }
                                    .padding(13.dp))
                        }
                    )
                } else {
                    androidx.compose.runtime.key(mode) {
                        SmsCodeField(
                            store, phone, if (mode == Entry.RESET) "RESET" else "LOGIN", code,
                            onCode = {
                                if (mode == Entry.RESET) resetCode = it else loginCode = it
                                error = ""
                            }, pillStyle = true, enabled = enabled,
                            onSending = { sending = it },
                            onCodeDone = if (mode == Entry.SMS) ::requestSubmit else null,
                            authorize = { send ->
                                if (smsConsent) send() else confirm("同意并获取验证码") {
                                    smsConsent = true
                                    send()
                                }
                            }
                        )
                    }
                    if (mode == Entry.RESET) {
                        LoginSoftField(newPassword, { error = ""; newPassword = it.take(72) },
                            "新密码（至少 8 位）", enabled = enabled, password = true, keyboardType = KeyboardType.Password)
                        LoginSoftField(repeat, { error = ""; repeat = it.take(72) },
                            "再次输入新密码", enabled = enabled, password = true, keyboardType = KeyboardType.Password,
                            onDone = { requestSubmit() })
                    } else if (!maintenance) {
                        Text("未注册的手机号验证后将自动创建账号", fontSize = 13.sp, color = LoginMuted)
                    }
                }
                if (error.isNotBlank()) Text(error, fontSize = 14.sp, color = AppColors.Crimson)
                Spacer(Modifier.height(2.dp))
                AgreementLinks("", ::openDocument, compact = true)
                val ready = phone.length == 11 && when (mode) {
                    Entry.PASSWORD -> password.isNotBlank()
                    Entry.SMS -> code.length == 6
                    Entry.RESET -> code.length == 6 && newPassword.isNotEmpty() && repeat.isNotEmpty()
                }
                LoginButton(if (mode == Entry.RESET) "确认重置" else "登录",
                    enabled = enabled && ready, loading = busy && provider == null, onClick = ::requestSubmit)
                if (!resetOnly && mode != Entry.RESET) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (mode == Entry.SMS) "密码登录" else "验证码登录",
                            color = LoginInk, fontSize = 14.sp,
                            modifier = Modifier.clickable(enabled = enabled, role = Role.Button) {
                                focus.clearFocus()
                                mode = if (mode == Entry.SMS) Entry.PASSWORD else Entry.SMS
                            }.padding(vertical = 13.dp))
                        if (mode == Entry.PASSWORD) {
                            Text("忘记密码", color = LoginMuted, fontSize = 14.sp,
                                modifier = Modifier.clickable(enabled = enabled, role = Role.Button) {
                                    focus.clearFocus()
                                    mode = Entry.RESET
                                }.padding(vertical = 13.dp))
                        }
                    }
                    Row(
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(26.dp)
                    ) {
                        listOf(SocialProvider.WECHAT, SocialProvider.QQ).forEach { social ->
                            SocialLoginIconButton(social, enabled) {
                                confirm("同意并使用${social.label}登录") { provider = social }
                            }
                        }
                    }
                }
            }
        }
    }

    pending?.let { action ->
        LoginConsentDialog(action.label, onOpen = ::openDocument, onCancel = { pending = null }) {
            if (pending === action && !busy && !sending && store.api.policyActive) {
                pending = null
                action.proceed()
            }
        }
    }
}

/* ==================== P03-B 快速设置 · 本次浏览偏好 ==================== */
@Composable
fun OnboardGamesScreen(store: AppLiveStore, onBack: () -> Unit, onFinish: () -> Unit) {
    val games = store.services.filter { it.onSale && it.tag.isNotBlank() }.distinctBy { it.tag }
    var selected by remember(store) { mutableStateOf(store.onboardGames.toSet()) }
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("游戏偏好", onBack = onBack, trailing = {
            Text("跳过", color = AppColors.VoiceBlue, modifier = Modifier.clickable(onClick = onFinish).padding(vertical = 12.dp))
        })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) {
            item {
                Text("常玩的游戏  ${selected.size}/5", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("本次浏览时，在俱乐部主页优先展示。", fontSize = 13.sp, color = AppColors.InkSecondary)
                Spacer(Modifier.height(12.dp))
            }
            if (games.isEmpty()) item { EmptyResult("本店暂无可选游戏", "可以跳过此步") }
            items(games, key = { it.tag }) { game ->
                val picked = game.tag in selected
                SettingRowItem(game.tag, leading = {
                    AppImage(game.image, null, imageUrl = game.imageUrl, modifier = Modifier.size(48.dp).clip(IosRoundedShape(12.dp)))
                }, trailingText = if (picked) "已选择" else "选择", showChevron = false,
                    trailingColor = if (picked) AppColors.VoiceBlue else AppColors.InkSecondary,
                    onClick = {
                        if (picked) selected = selected - game.tag
                        else if (selected.size < 5) selected = selected + game.tag
                        else store.showToast("最多选择 5 个游戏", ToastTone.WARN)
                    })
                HorizontalDivider(color = AppColors.DividerSubtle)
            }
        }
        PrimaryButton("完成", modifier = Modifier.fillMaxWidth().padding(16.dp), onClick = {
            store.onboardGames.clear()
            store.onboardGames.addAll(selected)
            onFinish()
        })
    }
}

/* ==================== P05 邀请码进店 ==================== */
@Composable
fun InviteCodeScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.BgSurface)
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Centered clean white header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(52.dp)
                .padding(horizontal = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = AppColors.InkPrimary, modifier = Modifier.size(26.dp))
            }
            Text(
                text = "加入俱乐部",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = AppColors.InkPrimary,
                modifier = Modifier.align(Alignment.Center)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        store.showConfirm(
                            "如何获取邀请码？",
                            "请联系目标俱乐部客服或主理人获取专属邀请码、口令或店铺二维码。",
                            confirmText = "知道了",
                            cancelText = null
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Outlined.HelpOutline, "帮助", tint = AppColors.InkPrimary, modifier = Modifier.size(21.dp))
            }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp)
        ) {
            InvitationPanel(store) { onNavigate(AppRoutes.P03) }
        }
    }
}

@Composable
private fun InvitationPanel(store: AppLiveStore, onNeedLogin: () -> Unit) {
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    LaunchedEffect(store.resolvedInvite) {
        if (store.resolvedInvite != null) focus.clearFocus()
    }
    Text(
        text = "输入俱乐部邀请码",
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        color = AppColors.InkPrimary
    )
    Text(
        text = "支持汉字、数字或字母",
        fontSize = 13.sp,
        color = AppColors.InkMuted,
        modifier = Modifier.padding(top = 6.dp)
    )
    Spacer(Modifier.height(26.dp))
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (store.inviteInput.isEmpty()) {
                Text("请输入邀请码", fontSize = 16.sp, color = AppColors.InkMuted)
            }
            BasicTextField(
                value = store.inviteInput,
                onValueChange = { store.inviteInput = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (store.inviteInput.isNotBlank()) {
                        focus.clearFocus()
                        store.resolve()
                    }
                }),
                textStyle = TextStyle(fontSize = 16.sp, color = AppColors.InkPrimary, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(AppColors.Gold),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(
            text = "粘贴口令",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = AppColors.GoldText,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button) {
                    focus.clearFocus()
                    pasteInviteFromClipboard(context, store)
                }
                .padding(horizontal = 6.dp, vertical = 6.dp)
        )
    }
    HorizontalDivider(thickness = 1.5.dp, color = AppColors.Gold)
    Spacer(Modifier.height(24.dp))
    val ready = store.inviteInput.isNotBlank()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(CircleShape)
            .background(if (ready) AppColors.Gold else if (AppColors.darkMode) Color(0xFF332D19) else Color(0xFFFFF0B3))
            .clickable(role = Role.Button) {
                if (!ready) store.showToast("请输入邀请码")
                else {
                    focus.clearFocus()
                    store.resolve()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "识别邀请码",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (ready) AppColors.ObsidianOnDark else if (AppColors.darkMode) Color(0xFFD9C782) else Color(0xFF6B5B2A)
        )
    }
    if (store.resolvedInvite != null) {
        Spacer(Modifier.height(18.dp))
        SurfaceCard(accentTint = AppColors.Gold) {
            Text(store.invitePreviewName, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
            Spacer(Modifier.height(12.dp))
            PrimaryButton(
                text = if (store.api.signedIn) "确认加入并进入" else "登录后确认加入",
                pill = true,
                bgColor = AppColors.Gold,
                contentColor = AppColors.ObsidianOnDark,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (store.api.signedIn) store.join() else onNeedLogin()
                }
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    InvitationReader(store)
}

/* ==================== P06 切换/管理俱乐部 ==================== */
@Composable
fun ClubSwitchScreen(
    store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit, entry: Boolean = false
) {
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
                    store.showConfirm(
                        "退出「$name」？",
                        "退出后仍可通过历史账单查单和处理售后。再次加入须提供有效邀请码。",
                        "确认退出",
                        danger = true,
                        onConfirm = { store.leaveClub(status) }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.showToast((e as? Rejected)?.message ?: "暂时无法核验退店条件，请重试", ToastTone.WARN)
            }
        }
    }
    var query by remember(store) { mutableStateOf("") }
    val clubs = store.joinedClubs.filter {
        it.name.contains(query.trim(), ignoreCase = true) || it.nickname.contains(query.trim(), ignoreCase = true)
    }

    Box(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        // Soft creamy-yellow top backdrop with subtle orbital star watermark
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(
                    Brush.verticalGradient(
                        0f to AppColors.BgCreamTop,
                        0.48f to AppColors.BgCreamMid,
                        1f to AppColors.BgCanvas
                    )
                )
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.84f
                val cy = size.height * 0.44f
                val r = size.width * 0.16f
                val star = Path().apply {
                    moveTo(cx, cy - r)
                    quadraticTo(cx + r * 0.22f, cy - r * 0.22f, cx + r, cy)
                    quadraticTo(cx + r * 0.22f, cy + r * 0.22f, cx, cy + r)
                    quadraticTo(cx - r * 0.22f, cy + r * 0.22f, cx - r, cy)
                    quadraticTo(cx - r * 0.22f, cy - r * 0.22f, cx, cy - r)
                    close()
                }
                drawPath(star, Color(0x38F2C94C))
                rotate(-24f, pivot = Offset(cx, cy)) {
                    drawOval(
                        color = Color.White.copy(alpha = 0.65f),
                        topLeft = Offset(cx - r * 2.1f, cy - r * 0.72f),
                        size = Size(r * 4.2f, r * 1.44f),
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }
                drawCircle(Color(0xBBFFDA38), 3.5.dp.toPx(), Offset(cx - r * 0.88f, cy + r * 0.75f))
                val sx = cx - r * 0.9f
                val sy = cy - r * 0.62f
                val sr = 6.dp.toPx()
                val mini = Path().apply {
                    moveTo(sx, sy - sr); lineTo(sx + sr * 0.28f, sy - sr * 0.28f)
                    lineTo(sx + sr, sy); lineTo(sx + sr * 0.28f, sy + sr * 0.28f)
                    lineTo(sx, sy + sr); lineTo(sx - sr * 0.28f, sy + sr * 0.28f)
                    lineTo(sx - sr, sy); lineTo(sx - sr * 0.28f, sy - sr * 0.28f); close()
                }
                drawPath(mini, Color(0xBBFFDA38))
            }
        }

        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            if (entry) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(role = Role.Button) {
                                store.showConfirm("退出当前账号？", "退出后可登录其他账号。", "退出", onConfirm = store::logout)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, null, tint = AppColors.InkPrimary, modifier = Modifier.size(18.dp))
                        Text("切换账号", color = AppColors.InkPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 22.dp)) {
                    Text(
                        text = "选择俱乐部",
                        color = AppColors.InkPrimary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "选择一个俱乐部进入",
                        color = AppColors.InkSecondary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(54.dp)
                        .padding(start = 8.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = AppColors.InkPrimary, modifier = Modifier.size(26.dp))
                    }
                    Text(
                        text = "切换俱乐部",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "历史账单",
                        color = AppColors.InkPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onNavigate(AppRoutes.P28_ARCHIVE) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
            }

            if (store.joinedClubs.size > 1 || query.isNotEmpty()) {
                SearchPillField(
                    query,
                    { query = it },
                    "搜索俱乐部或店内昵称",
                    {},
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (store.joinedClubs.isEmpty()) item {
                    if (store.demo && store.entryConfig.officialDemoEnabled) {
                        ClubChoiceRow(
                            name = store.entryConfig.officialDemoCardTitle,
                            logo = store.clubProfile.logoUrl,
                            official = true,
                            preview = { onNavigate(AppRoutes.P07) },
                            enter = { onNavigate(AppRoutes.T1) }
                        )
                    } else EmptyResult("暂无可进入的俱乐部")
                } else if (clubs.isEmpty()) item {
                    EmptyResult("没有匹配的俱乐部", action = "清空搜索") { query = "" }
                }
                items(clubs, key = { it.id }) { club ->
                    val current = store.api.club == club.id
                    val nickname = if (current) store.userProfile.nick.ifBlank { club.nickname } else club.nickname
                    ClubChoiceRow(
                        name = club.name,
                        logo = if (current) store.clubProfile.logoUrl else "",
                        available = club.active,
                        pinned = club.pinned && !entry,
                        subtitle = club.memberLevel.ifBlank { nickname },
                        memberLevelNo = club.memberLevelNo,
                        memberLevelIconUrl = club.memberLevelIconUrl,
                        manage = if (entry && club.active) null else ({
                            settings = if (settings == club.id) null else club.id
                        }),
                        preview = {
                            if (current) onNavigate(AppRoutes.P07)
                            else store.showConfirm("切换到「${club.name}」？", "切换后查看该店主页。", "切换并查看") {
                                store.switchClub(club.id, preview = true)
                            }
                        },
                        enter = {
                            if (current) onNavigate(AppRoutes.T1) else store.switchClub(club.id)
                        },
                        expandedContent = if (settings == club.id) {
                            {
                                SettingRowItem(
                                    if (club.pinned) "取消置顶" else "置顶此店",
                                    onClick = { store.updateClub(club.id, pinned = !club.pinned) }
                                )
                                SettingRowItem(
                                    if (club.muted) "关闭本店免打扰" else "开启本店免打扰",
                                    onClick = { store.updateClub(club.id, muted = !club.muted) }
                                )
                                if (current && club.active) {
                                    SettingRowItem(
                                        "修改本店昵称",
                                        trailingText = nickname,
                                        onClick = { onNavigate(AppRoutes.P28_U) }
                                    )
                                }
                                SettingRowItem(
                                    "退出俱乐部",
                                    trailingText = "先核验结清状态",
                                    onClick = { checkLeave(club.id, club.name) }
                                )
                            }
                        } else null
                    )
                }
            }

            // Bottom obsidian "+ 加入俱乐部" pill button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .height(50.dp)
                    .clip(CircleShape)
                    .background(if (AppColors.darkMode) AppColors.Gold else Color(0xFF1A1C24))
                    .clickable(role = Role.Button) { onNavigate(AppRoutes.P05) },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = if (AppColors.darkMode) AppColors.ObsidianOnDark else AppColors.Gold,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "加入俱乐部",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (AppColors.darkMode) AppColors.ObsidianOnDark else AppColors.Gold
                    )
                }
            }
        }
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
            AppTopBar("俱乐部", onBack = onBack, bordered = false, trailing = {
                Text("经营者亮照", fontSize = 14.sp, color = AppColors.InkSecondary,
                    modifier = Modifier.clickable { onNavigate(AppRoutes.P07_LIC) }.padding(vertical = 12.dp))
                Text("切换", fontSize = 14.sp, color = AppColors.VoiceBlue,
                    modifier = Modifier.clickable { onNavigate(AppRoutes.P06) }.padding(8.dp))
            })
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                store.banners.firstOrNull()?.imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    AppImage(ImageKey.HERO_OFFICIAL, null, imageUrl = url,
                        modifier = Modifier.fillMaxWidth().height(132.dp).clip(IosRoundedShape(16.dp)))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(store.clubProfile.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (store.demo) SoftTag("官方体验")
                }
                if (store.clubProfile.hours.isNotBlank()) Text(
                    "营业时间  ${store.clubProfile.hours}", fontSize = 13.sp, color = AppColors.InkSecondary
                )
                if (store.clubProfile.intro.isNotBlank()) Text(store.clubProfile.intro,
                    fontSize = 14.sp, lineHeight = 21.sp, color = AppColors.InkSecondary)
                if (store.storefrontFailed) OutlineButton("重新加载门店信息", { store.refreshStorefront() })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlineButton("价目表", { onNavigate(AppRoutes.P09) }, modifier = Modifier.weight(1f))
                    PrimaryButton("咨询客服", {
                        store.chatTarget = ChatTarget.Presale
                        onNavigate(AppRoutes.P22)
                    }, modifier = Modifier.weight(1f))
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

        val services = store.services.filter { it.onSale }.sortedByDescending {
            store.personalRec && it.tag in store.onboardGames
        }
        if (store.p07Tab == "热门服务" && store.personalRec && services.any { it.tag.isNotBlank() }) item {
            SettingRowItem("优先展示", trailingText = store.onboardGames.joinToString("、").ifBlank { "选择游戏" },
                onClick = { onNavigate(AppRoutes.P03_B) })
        }
        if (store.p07Tab == "热门服务" && services.isEmpty()) item { EmptyResult("本店暂无在售服务") }
        if (store.p07Tab == "认证达人" && store.talents.isEmpty()) item { EmptyResult("本店暂无展示中的达人") }
        when (store.p07Tab) {
            "热门服务" -> items(services, key = { it.id }) { s ->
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
                                if (t.tier.isNotBlank()) SoftTag(t.tier)
                            }
                            Spacer(Modifier.height(7.dp))
                            if (t.voiceSec > 0 && t.voiceUrl.isNotBlank()) NaturalVoiceBar(
                                seconds = t.voiceSec,
                                playing = store.playingVoiceId == "p07-${t.id}",
                                onClick = { store.toggleVoice("p07-${t.id}") }
                            )
                        }
                        if (t.price > 0L) {
                            Text("¥${t.price.toYuan()}/局", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                        } else if (t.designationLabel.isNotBlank()) {
                            SoftTag(t.designationLabel)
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
                OutlineButton("邀请码进店", { onNavigate(AppRoutes.P05) }, compact = true)
            }
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "official") {
                val cover = store.banners.firstOrNull()?.imageUrl
                if (!cover.isNullOrBlank()) {
                    AppImage(ImageKey.HERO_OFFICIAL, null, imageUrl = cover,
                        modifier = Modifier.fillMaxWidth().height(132.dp).clip(IosRoundedShape(16.dp)))
                }
                SettingRowItem(store.entryConfig.officialDemoCardTitle,
                    subtitle = store.clubProfile.hours.takeIf { it.isNotBlank() }?.let { "营业时间  $it" },
                    trailingText = "资质与服务", onClick = { onNavigate(AppRoutes.P07) })
            }
            item(key = "sec") {
                Text("体验服务", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            val available = store.services.filter { it.onSale }
            if (available.isEmpty()) item { EmptyResult("暂无在售体验服务") }
            items(available, key = { it.id }) { s ->
                SurfaceCard(padding = PaddingValues(12.dp), onClick = {
                    store.currentProductId = s.id
                    store.p11BasePrice = s.price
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
                                    store.p11BasePrice = s.price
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
