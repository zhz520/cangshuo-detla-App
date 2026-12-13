package cn.zhanxingge.club.feature.invitegate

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.ElasticNumberTicker
import cn.zhanxingge.club.core.designsystem.components.GeometricPetalOnboardingWheel
import cn.zhanxingge.club.core.designsystem.components.CompactOrderButton
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.components.UnderlineTextField
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.BrandConfig
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.model.toYuan
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.zhanxingge.club.core.network.*
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.*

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
    message: String = "", preview: Boolean = false
) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Column(Modifier.clip(IosRoundedShape(24.dp)).background(AppColors.BgCanvas)
            .verticalScroll(rememberScrollState()).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Client3DIcon(Client3DIconType.SHIELD, size = 58.dp)
            Text("协议与隐私保护", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text("使用${BrandConfig.APP_NAME}前，请阅读以下协议。登录时会处理手机号或短 ID，并记录本次登录的设备型号和应用版本。",
                fontSize = 14.sp, lineHeight = 21.sp, color = AppColors.InkSecondary)
            SettingRowItem("《用户服务协议》", onClick = { onNavigate(AppRoutes.P28_AGREE) })
            SettingRowItem("《隐私政策》", onClick = { onNavigate(AppRoutes.P28_PRIV) })
            if (message.isNotBlank()) Text(message, color = AppColors.Crimson, fontSize = 12.sp)
            PrimaryButton("同意并继续", onClick = onAgree, pill = true)
            Text(if (preview) "返回" else "不同意并退出", fontSize = 13.sp, color = AppColors.InkSecondary,
                modifier = Modifier.clickable(onClick = onDecline).padding(8.dp))
        }
    }
}

private fun Throwable.authMessage(): String = when ((this as? Rejected)?.code) {
    40100 -> "账号、密码或短信验证码不正确，或验证码已过期"
    50300 -> "短信服务暂未开通，可切换短 ID 密码登录"
    else -> (this as? Rejected)?.message ?: "连接失败，请重试"
}

@Composable
fun SmsCodeField(store: AppLiveStore, phone: String, purpose: String, code: String, onCode: (String) -> Unit) {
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
                    val result = store.api.write(API + "auth/sms-code", data)
                    wait = result.num("retryAfter").toInt()
                    store.showToast("验证码已发送，5 分钟内有效")
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = if ((e as? Rejected)?.code == 40000) "图形验证码错误或已失效，请重新获取" else e.authMessage()
            } finally { busy = false }
        }
    }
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
    if (error.isNotBlank()) Text(error, color = AppColors.Crimson, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
}

private enum class Entry(val title: String) { SMS("短信登录"), PASSWORD("密码登录"), RESET("设置或找回密码") }

@Composable
fun LoginScreen(
    store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit, resetOnly: Boolean = false,
    maintenance: Boolean = false
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(if (resetOnly) Entry.RESET else Entry.SMS) }
    var phone by remember { mutableStateOf("") }
    var shortId by remember { mutableStateOf("") }
    var password by remember(mode) { mutableStateOf("") }
    var repeat by remember(mode) { mutableStateOf("") }
    var code by remember(phone, mode) { mutableStateOf("") }
    var error by remember(mode) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun submit() {
        if (busy) return
        error = when {
            mode == Entry.PASSWORD && (!shortId.matches(Regex("[0-9]{7,8}")) || password.isBlank()) -> "请填写短 ID 和密码"
            mode != Entry.PASSWORD && (!phone.matches(Regex("1[3-9][0-9]{9}")) || code.length != 6) -> "请填写手机号和 6 位短信验证码"
            mode == Entry.RESET && (password.isBlank() || password.length < 8 || password.toByteArray().size > 72) -> "新密码至少 8 个字符，最多 72 字节"
            mode == Entry.RESET && password != repeat -> "两次密码不一致"
            else -> ""
        }
        if (error.isNotEmpty()) return
        busy = true
        scope.launch {
            try {
                val label = android.os.Build.MODEL.take(64)
                val api = store.api
                when (mode) {
                    Entry.PASSWORD -> store.acceptLogin(api.write(API + "auth/password-login",
                        body("bossShortId" to shortId, "password" to password, "deviceName" to label)).str("accessToken"))
                    Entry.SMS -> store.acceptLogin(api.write(API + "auth/sms-login",
                        body("phone" to phone, "code" to code, "deviceName" to label)).str("accessToken"))
                    Entry.RESET -> {
                        shortId = api.write(API + "auth/reset-password",
                            body("phone" to phone, "code" to code, "newPassword" to password)).str("bossShortId")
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
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding().imePadding()) {
        AppTopBar(title = "", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(mode.title, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            if (mode == Entry.PASSWORD) {
                UnderlineTextField(shortId, { if (!busy) shortId = it.filter(Char::isDigit).take(8) }, "7 至 8 位短 ID",
                    leading = { Icon(Icons.Rounded.PhoneAndroid, null, tint = AppColors.InkSecondary, modifier = Modifier.size(20.dp)) })
                UnderlineTextField(password, { if (!busy) password = it.take(72) }, "请输入密码", password = true)
            } else {
                if (mode == Entry.SMS) Text(if (maintenance) "维护期间仅支持已注册账号登录查单" else "首次验证通过将自动注册，无需设置密码",
                    fontSize = 13.sp, color = AppColors.InkMuted)
                UnderlineTextField(phone, { if (!busy) phone = it.filter(Char::isDigit).take(11) }, "请输入手机号")
                androidx.compose.runtime.key(mode) {
                    SmsCodeField(store, phone, if (mode == Entry.RESET) "RESET" else "LOGIN", code) { code = it }
                }
                if (mode == Entry.RESET) {
                    UnderlineTextField(password, { password = it.take(72) }, "新密码，至少 8 位", password = true)
                    UnderlineTextField(repeat, { repeat = it.take(72) }, "再次输入新密码", password = true)
                    Text("验证成功后所有设备会退出登录。", fontSize = 12.sp, color = AppColors.InkMuted)
                }
            }
            if (error.isNotBlank()) Text(error, fontSize = 12.sp, color = AppColors.Crimson)
            PrimaryButton(when {
                busy -> "处理中…"
                mode == Entry.RESET -> "确认重置"
                mode == Entry.SMS && !maintenance -> "登录 / 自动注册"
                else -> "登录"
            }, onClick = { submit() }, pill = true)
            if (!resetOnly) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (mode == Entry.PASSWORD) "短信登录" else "短 ID 密码登录",
                        color = AppColors.VoiceBlue, fontSize = 13.sp,
                        modifier = Modifier.clickable(enabled = !busy) { mode = if (mode == Entry.PASSWORD) Entry.SMS else Entry.PASSWORD }.padding(vertical = 8.dp))
                    Text(if (mode == Entry.RESET) "短信登录" else "忘记密码？", fontSize = 13.sp,
                        modifier = Modifier.clickable(enabled = !busy) { mode = if (mode == Entry.RESET) Entry.SMS else Entry.RESET }.padding(vertical = 8.dp))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Text("已同意 ", fontSize = 12.sp, color = AppColors.InkMuted)
                    Text("《用户服务协议》", fontSize = 12.sp, color = AppColors.VoiceBlue, modifier = Modifier.clickable { onNavigate(AppRoutes.P28_AGREE) })
                    Text(" 与 ", fontSize = 12.sp, color = AppColors.InkMuted)
                    Text("《隐私政策》", fontSize = 12.sp, color = AppColors.VoiceBlue, modifier = Modifier.clickable { onNavigate(AppRoutes.P28_PRIV) })
                }
                if (!maintenance) OutlineButton("浏览门店", onClick = { onNavigate(AppRoutes.T1) })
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
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("加入俱乐部", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard {
                Text("输入邀请码", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                UnderlineTextField(
                    value = store.inviteInput,
                    onValueChange = { store.inviteInput = it },
                    placeholder = "支持汉字 / 字母 / 数字",
                    trailing = {
                        PrimaryButton("识别", compact = true, onClick = {
                            store.resolve()
                        })
                    }
                )
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(IosRoundedShape(12.dp))
                        .background(AppColors.BgCanvas)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(store.invitePreviewName, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(store.invitePreviewMeta, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                    }
                    SoftTag("以公示为准", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                }
                Spacer(Modifier.height(16.dp))
                PrimaryButton("进入俱乐部", pill = true, onClick = {
                    if(store.api.signedIn)store.join() else onNavigate(AppRoutes.P03)
                })
            }
            SurfaceCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                SettingRowItem("前往官方直营体验空间", onClick = { onNavigate(AppRoutes.T1_OFF) })
            }
        }
    }
}

/* ==================== P06 切换/管理俱乐部（独立页） ==================== */
@Composable
fun ClubSwitchScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar(
            title = "切换俱乐部",
            onBack = onBack,
            grayBg = true,
            trailing = {
                Text("+ 加入", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.VoiceBlue, modifier = Modifier.clickable { onNavigate(AppRoutes.P05) })
            }
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                Text("已加入的私域俱乐部（数据严格物理隔离）", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(horizontal = 2.dp))
            }
            items(store.joinedClubs, key = { it.code }) { club ->
                val isCur = store.api.club.toString() == club.code
                SurfaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Client3DIcon(Client3DIconType.CLUB, 38.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(club.name, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (isCur) SoftTag("当前", bg = AppColors.TintGold, fg = AppColors.GoldText)
                                else SoftTag(club.badge)
                            }
                            Text(club.onlineDesc, fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlineButton("查看主页", compact = true, modifier = Modifier.weight(1f), onClick = {
                            if(isCur)onNavigate(AppRoutes.P07) else store.switchClub(club.code)
                        })
                        if (isCur) {
                            OutlineButton("留在当前", compact = true, modifier = Modifier.weight(1.2f), onClick = { onNavigate(AppRoutes.T1) })
                        } else {
                            PrimaryButton("切换至此店", compact = true, modifier = Modifier.weight(1.2f), onClick = {
                                store.showConfirm(
                                    title = "确认切换俱乐部？",
                                    description = "即将切换至「${club.name}」。各私域俱乐部订单与服务数据相互隔离，切换后将加载新门店内容。",
                                    confirmText = "确认切换",
                                    onConfirm = {
                                        store.switchClub(club.code)
                                    }
                                )
                            })
                        }
                    }
                }
            }
            item(key = "actions") {
                Spacer(Modifier.height(4.dp))
                PrimaryButton("输入邀请码 / 扫码加入新俱乐部", onClick = { onNavigate(AppRoutes.P05) })
                Spacer(Modifier.height(10.dp))
                OutlineButton("前往官方直营体验空间", modifier = Modifier.fillMaxWidth(), onClick = { onNavigate(AppRoutes.T1_OFF) })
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
            Box(modifier = Modifier.fillMaxWidth()) {
                AppImage(ImageKey.HERO_OFFICIAL, "俱乐部主页", modifier = Modifier.matchParentSize())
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
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(IosRoundedShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), IosRoundedShape(999.dp))
                                    .clickable { onNavigate(AppRoutes.P06) }
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, null, tint = Color.White, modifier = Modifier.size(17.dp))
                                Text("切换俱乐部", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                    .clickable { store.unavailable() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Share, "分享", tint = Color.White, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(26.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(store.clubProfile.name, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                        SoftTag("官方认证", bg = AppColors.Gold.copy(alpha = 0.28f), fg = AppColors.GoldSoft)
                    }
                    Text(
                        store.clubProfile.intro,
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.84f),
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(top = 14.dp)) {
                        Text("${store.clubProfile.score} 评分", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("${store.clubProfile.served} 服务单", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("${store.clubProfile.onlineCount} 在岗达人", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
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
                        AppImage(s.image, s.title, modifier = Modifier.size(66.dp).clip(IosRoundedShape(12.dp)))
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
                        AppImage(t.avatar, t.name, modifier = Modifier.size(52.dp).clip(CircleShape))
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
                        Text("¥${t.price.toYuan()}/局", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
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

/* ==================== P07-LIC 电子营业执照公示（纯白权威证照卡） ==================== */
@Composable
fun ClubLicenseScreen(store: AppLiveStore, onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas).navigationBarsPadding()) {
        AppTopBar("资质与证照公示", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard(padding = PaddingValues(18.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(bottom = 14.dp)
                ) {
                    Client3DIcon(Client3DIconType.SHIELD, 40.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("门店经营主体", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            SoftTag(if (store.demo) "体验空间" else "门店信息")
                        }
                        Text("电子证照暂未开放在线查验", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                    }
                }
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
                SettingRowItem("主体名称", trailingText = store.company, trailingColor = AppColors.InkPrimary, showChevron = false)
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("信用代码", trailingText = store.credit, trailingColor = AppColors.InkPrimary, showChevron = false)
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("经营门店", trailingText = store.clubProfile.name, trailingColor = AppColors.InkPrimary, showChevron = false)
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("结算通道", trailingText = if(store.demo)"模拟单" else "微信支付分账（待开通）", trailingColor = AppColors.InkPrimary, showChevron = false)
            }
            if(store.demo)Text(store.simulation,fontSize=13.sp)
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
                    AppImage(ImageKey.HERO_OFFICIAL, "官方体验区", modifier = Modifier.fillMaxSize())
                    Box(modifier = Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xEB101219), Color(0x55101219)))))
                    Column(modifier = Modifier.align(Alignment.CenterStart).padding(18.dp)) {
                        Text("官方直营体验区", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("输入邀请码解锁私域认证俱乐部", fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.padding(top = 5.dp))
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
                                modifier = Modifier.weight(1f).clickable { onNavigate(route) }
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
                        AppImage(s.image, s.title, modifier = Modifier.size(66.dp).clip(IosRoundedShape(12.dp)))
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
