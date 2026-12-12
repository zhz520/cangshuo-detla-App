package cn.zhanxingge.club

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.network.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*

import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import cn.zhanxingge.club.core.designsystem.theme.XingGeTheme
import cn.zhanxingge.club.core.model.BrandConfig
import cn.zhanxingge.club.feature.invitegate.*
import cn.zhanxingge.club.feature.playerstore.*
import cn.zhanxingge.club.feature.boosterworkbench.*
import cn.zhanxingge.club.feature.merchantworkbench.*
import cn.zhanxingge.club.feature.pushsettings.*

@Composable
fun XingGeAppRoot(onUpdateStatusBarLightContent: (Boolean) -> Unit) {
    val dark = false
    LaunchedEffect(dark) { onUpdateStatusBarLightContent(dark) }
    XingGeTheme(dark) {
        Surface(Modifier.fillMaxSize()) {
            if (BuildConfig.API_BASE_URL.isBlank()) {
                Box(contentAlignment = Alignment.Center) { Text("未配置服务地址，请联系管理员") }
            } else SessionHost(dark)
        }
    }
}

@Composable
private fun SessionHost(dark: Boolean) {
    val context = LocalContext.current.applicationContext
    val vault = remember { TokenVault(context) }
    var token by remember { mutableStateOf(vault.load()) }
    var generation by remember { mutableIntStateOf(0) }
    var target by remember { mutableStateOf<Pair<Long, Mode>?>(null) }
    fun enter(value: String?) {
        if (value != null) { vault.save(value); token = value }
        target = null
        generation++
    }
    key(generation) {
        val base = remember { ClubApi(BuildConfig.API_BASE_URL,BuildConfig.VERSION_NAME,token) }
        var init by remember { mutableStateOf<JsonElement?>(null) }
        var failed by remember { mutableStateOf(false) }
        DisposableEffect(base) { onDispose { base.close() } }
        LaunchedEffect(base) {
            try { init = base.get(API + "bootstrap") }
            catch (e: Exception) {
                if (e is CancellationException) throw e
                if (e is Rejected && e.code == 40100 && token.isNotEmpty()) enter("") else failed = true
            }
        }
        val boot = init
        if (boot == null) {
            Column(Modifier.safeDrawingPadding().padding(24.dp),verticalArrangement = Arrangement.Center) {
                Heading(BrandConfig.APP_NAME)
                if (failed) {
                    Note("无法连接到服务")
                    Link("重试") { enter(null) }
                    if (token.isNotEmpty()) Link("退出登录") { enter("") }
                } else Shimmer(Modifier.fillMaxWidth().height(120.dp))
            }
        } else {
            val scope = rememberCoroutineScope()
            val api = remember {
                target?.let { base.at(it.first,it.second) } ?: base.at(boot.num("lastActiveClubId"))
            }
            val work = remember {
                Workspace(api,boot,BuildConfig.DEBUG,scope,::enter) { club, mode ->
                    target = if (mode == Mode.PLAYER_MODE) null else club to mode
                    generation++
                }.apply {
                    if (api.mode != Mode.PLAYER_MODE) tab("work","工作台")
                    else if (api.club == 0L) tab("clubs","俱乐部")
                }
            }
            DisposableEffect(api) { onDispose { api.close() } }
            CompositionLocalProvider(LocalWorkspace provides work) { work.Shell(dark) }
        }
    }
}

@Composable
private fun Workspace.Shell(dark: Boolean) {
    val player = api.mode == Mode.PLAYER_MODE
    val current = page
    val title = if (current.route == "work")
        (if (api.mode == Mode.BOOSTER_MODE) "达人" else "商家") + "工作台" else current.title
    BackHandler(enabled = !busy && (nested || !player || current.route != "home" && api.club != 0L)) {
        if (nested) back() else if (!player) enter(null) else tab("home","首页")
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        val immersive = current.route in setOf("player","profileView","vip")
        if (!immersive) AppTopBar(title, onBack = if (nested) ({ if (!busy) back() }) else null, largeTitle = !nested) {
            if (!player && !nested) {
                Link("推送") { if (!busy) open("push","推送偏好") }
                Link("玩家端") { if (!busy) enter(null) }
            } else if (player && !nested && current.route != "clubs") {
                if (current.route == "home") {
                    Box(Modifier.clickable { open("search","搜索") }.padding(8.dp)) { Client3DIcon(Client3DIconType.SEARCH,21.dp) }
                    Box(Modifier.clickable { open("news","公告箱") }.padding(8.dp)) { Client3DIcon(Client3DIconType.BELL,21.dp) }
                } else Link(if (api.signedIn) "切换身份" else "登录") { if (!busy) member { open("clubs","俱乐部与身份") } }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),verticalAlignment = Alignment.CenterVertically) {
            Text(error,Modifier.weight(1f),color = MaterialTheme.colorScheme.error)
            Link("知道了") { clear() }
        }
        key(current) {
            OnDemandRefreshBox(refreshing,{ refresh() },Modifier.weight(1f)) {
                if (immersive) Column(Modifier.fillMaxSize().background(Color.White)) { Store() }
                else Column(Modifier.fillMaxSize().background(Color.White).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (current.route) {
                        "login","clubs" -> InviteGate()
                        "push","profile","cards" -> Settings()
                        else -> when(api.mode) {
                            Mode.PLAYER_MODE -> Store()
                            Mode.MERCHANT_MODE -> MerchantDesk()
                            Mode.BOOSTER_MODE -> BoosterDesk()
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
        if (!nested && player && api.club != 0L) {
            HorizontalDivider(thickness = .5.dp,color = Color(0xFFF1F2F5))
            Row(Modifier.fillMaxWidth()) {
                val tabs = listOf("home" to "首页","catalog" to "分类","talent" to "达人","chat" to "消息","mine" to "我的")
                tabs.forEachIndexed { index,(route,label) ->
                    val selected = current.route == route
                    Column(Modifier.weight(1f).clickable(enabled = !busy) {
                        if (route == "chat" && !api.signedIn) open("login","登录")
                        else tab(route,label)
                    }.padding(vertical = 9.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                        KookStyleNavIcon(NavTabIconKind.entries[index],selected,0,darkMode = dark)
                        Text(label,fontSize = 12.sp,fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}
