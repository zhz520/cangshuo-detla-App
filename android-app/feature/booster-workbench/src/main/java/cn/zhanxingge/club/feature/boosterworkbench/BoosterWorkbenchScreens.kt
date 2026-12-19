package cn.zhanxingge.club.feature.boosterworkbench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppBottomSheet
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.ChoiceStrip
import cn.zhanxingge.club.core.designsystem.components.EmptyResult
import cn.zhanxingge.club.core.designsystem.components.SearchPillField
import cn.zhanxingge.club.core.designsystem.components.OnDemandRefreshBox
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.RoleSwitchCapsule
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.ChatTarget
import cn.zhanxingge.club.core.model.toYuan
import cn.zhanxingge.club.core.model.AppRoutes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* ==================== W0 达人 18+ 认证入驻 ==================== */
@Composable
fun BoosterOnboardingScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("达人认证入驻", onBack = onBack, grayBg = true)
        ApplicationForm(store)
    }
}

/* ==================== W1 达人接单大厅 ==================== */
@Composable
fun BoosterHallScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val dispatch = rememberDispatch(store)
    var sort by remember(store) { mutableStateOf("默认顺序") }
    val matches = store.hallOrders.filter {
        when (store.w1Filter) {
            "加急单" -> it.urgent
            "高价大单" -> it.id in dispatch.high
            "指定单" -> it.assigned
            else -> true
        }
    }
    val list = when (sort) {
        "金额优先" -> matches.sortedByDescending { it.price }
        "加急优先" -> matches.sortedByDescending { it.urgent }
        else -> matches
    }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = "接单大厅",
            largeTitle = true,
            grayBg = true,
            trailing = {
                RoleSwitchCapsule(currentRole = store.accountRole, onClick = { store.showRoleSwitcherSheet = true })
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, "听单与排班", tint = AppColors.InkPrimary,
                    modifier = Modifier.size(44.dp).clickable { onNavigate(AppRoutes.W13) }.padding(10.dp))
            }
        )
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; store.work(); delay(680); refreshing = false } },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item(key = "w1_duty") {
                    (dispatch.online ?: store.talentOnline)?.let { online ->
                        SettingRowItem(if (online) "接单中" else "已下班", subtitle = store.clubProfile.name,
                            titleColor = if (online) AppColors.EmeraldText else AppColors.InkPrimary,
                            showChevron = false, trailingContent = { PrecisionSwitch(online, dispatch::switch) })
                    }
                }
                item(key = "w1_listening") { LockedListeningControl(store, dispatch) }
                item(key = "w1_kpi") {
                    SurfaceCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            listOf("待抢" to "${store.hallOrders.size}", "进行中" to store.myTalentOrders.count { it.status == "履约中" }.toString(),
                                "可提现" to if (store.demo || store.talentOnline == null) "—" else "¥${store.talentBalance.toYuan()}").forEach { (k, v) ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(v, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    Text(k, fontSize = 11.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 2.dp))
                                }
                            }
                        }
                    }
                }
                item(key = "w1_filter") {
                    ChoiceStrip(listOf("全部", "加急单", "高价大单", "指定单"), store.w1Filter) { store.w1Filter = it }
                }
                item(key = "w1_sort") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("可选订单 · ${list.size}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        val choices = listOf("默认顺序", "金额优先", "加急优先")
                        OutlineButton("排序：$sort", { sort = choices[(choices.indexOf(sort) + 1) % choices.size] }, compact = true)
                    }
                }
                if (list.isEmpty()) item {
                    if (store.w1Filter != "全部") EmptyResult("没有匹配的订单", action = "查看全部") { store.w1Filter = "全部" }
                    else EmptyResult("暂无可接订单", action = "刷新大厅") { store.work() }
                }
                items(list, key = { it.id }) { o ->
                SurfaceCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (o.urgent) SoftTag("加急", bg = AppColors.TintRed, fg = AppColors.Crimson)
                            if (o.id in dispatch.high) SoftTag("高价", bg = AppColors.TintAmber, fg = AppColors.AmberText)
                            if (o.assigned) SoftTag("指定", bg = AppColors.TintBlue, fg = AppColors.VoiceBlue)
                            SoftTag(o.game)
                        }
                        Text("¥${o.price.toYuan()}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                    }
                    Text(o.title, fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(vertical = 9.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if(store.demo) "模拟单 · 不结算" else "待接单", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.EmeraldText)
                        PrimaryButton("抢单", compact = true, onClick = {
                            store.grab(o.id){onNavigate(AppRoutes.W3)}
                        })
                    }
                    }
                }
            }
        }
    }
}

/* ==================== W2 我的接单 ==================== */
@Composable
fun BoosterOrdersScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val tabs = listOf("进行中", "待验收", "协同邀请", "已完成")
    var query by remember(store, store.w2Tab) { mutableStateOf("") }
    val list = store.myTalentOrders.filter {
        (it.title.contains(query.trim(), true) || it.id.contains(query.trim())) && when (store.w2Tab) {
            "进行中" -> it.status == "履约中" || it.status == "待开始"
            "待验收" -> it.status == "已提验收"
            "已完成" -> it.status == "已完成"
            else -> false
        }
    }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("我的接单", largeTitle = true, bordered = true)
        Box(modifier = Modifier.background(AppColors.BgCanvas)) {
            SlidingUnderlineTabs(tabs, store.w2Tab, { store.w2Tab = it }, showBottomDivider = true)
        }
        if (store.w2Tab != "协同邀请") {
            SearchPillField(query, { query = it.take(64) }, "在当前列表搜索服务或订单 ID", {},
                Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (store.w2Tab == "协同邀请") {
                item { Invitations(store) }
            } else {
                if (list.isEmpty()) item {
                    if (query.isNotBlank()) EmptyResult("没有匹配的接单", action = "清除搜索") { query = "" }
                    else EmptyResult("暂无${store.w2Tab}订单", action = "刷新") { store.work() }
                }
                items(list, key = { it.id }) { o ->
                    SurfaceCard(onClick = { store.currentW3Id = o.id; onNavigate(AppRoutes.W3) }) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            SoftTag(o.status, bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                            Text("${if(store.demo) "模拟单" else "订单"} ¥${o.amountCents.toYuan()}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                        }
                        Text(o.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        Text("订单 ID  ${o.id}", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}

/* ==================== W3 履约详情 ==================== */
@Composable
fun BoosterFulfillScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val o = store.myTalentOrders.find { it.id == store.currentW3Id }
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("履约详情", onBack = onBack, grayBg = true)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (o == null) {
                SettingRowItem("正在同步订单", trailingText = "刷新", onClick = { store.work() })
            } else {
                SurfaceCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        SoftTag(o.status, bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                        Text((if (store.demo) "模拟单" else "订单") + " ¥" + o.amountCents.toYuan(),
                            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                    }
                    Text(o.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                }
                if (o.status == "履约中") Collaboration(store, o.id)
            }
        }
    }
}

/* ==================== W6 达人消息 ==================== */
@Composable
fun BoosterMessagesScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    var filter by remember(store) { mutableStateOf("全部") }
    val visible = store.recentChats.filter { filter == "全部" || it.unreadCount > 0 }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("消息", largeTitle = true, bordered = true, trailing = {
            if (store.recentChats.any { it.unreadCount > 0 }) OutlineButton("全部已读", {
                store.showConfirm("将本店所有会话标为已读？", "包括筛选外的会话。", confirmText = "全部已读") {
                    store.markAllRead()
                }
            }, compact = true)
            Icon(Icons.AutoMirrored.Rounded.VolumeUp, "听单语音", modifier = Modifier.size(44.dp).clickable { onNavigate(AppRoutes.W13) }.padding(10.dp))
        })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item { ChoiceStrip(listOf("全部", "未读"), filter) { filter = it } }
            if (filter == "全部") store.hallOrders.firstOrNull()?.let { order ->
                item { SettingRowItem("新单语音播报", subtitle = order.title, onClick = { onNavigate(AppRoutes.W1) }) }
            }
            if (store.inboxFailed) item { EmptyResult("消息同步失败", action = "重试") { store.inbox() } }
            else if (visible.isEmpty() && !store.inboxLoading) item {
                EmptyResult(if (filter == "未读") "没有未读消息" else "暂无会话", action = "刷新") { store.inbox() }
            }
            items(visible, key = { it.id }) { c ->
                SettingRowItem(c.name, subtitle = c.preview, trailingText = c.unreadCount.takeIf { it > 0 }?.let { "$it 条未读" },
                    trailingColor = AppColors.VoiceBlue, onClick = {
                        store.chatTarget = ChatTarget.Existing(c.id.toLong(), c.name)
                        onNavigate(AppRoutes.P22)
                    })
                HorizontalDivider(color = AppColors.DividerSubtle)
            }
        }
    }
}

/* ==================== W7 达人中心 ==================== */
@Composable
fun BoosterProfileScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val me = store.boosterCard
    var showLedger by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("达人中心", largeTitle = true, grayBg = true, trailing = {
            RoleSwitchCapsule(currentRole = store.accountRole, onClick = { store.showRoleSwitcherSheet = true })
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Rounded.Settings, "排班设置", modifier = Modifier.size(44.dp).clickable { onNavigate(AppRoutes.W13) }.padding(10.dp))
        })
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard(onClick = { onNavigate(AppRoutes.W8) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppImage(me?.avatar ?: store.userProfile.avatar, store.boosterName, imageUrl = (me?.avatarUrl ?: store.userProfile.avatarUrl).ifBlank { null }, modifier = Modifier.size(52.dp).clip(CircleShape))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(store.boosterName, fontSize = 16.5.sp, fontWeight = FontWeight.Bold)
                        if (store.demo || store.boosterShare.isNotBlank()) {
                            Text(if (store.demo) "模拟单不结算" else "分账 ${store.boosterShare}", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                    Text("编辑主页 ›", fontSize = 12.5.sp, color = AppColors.InkMuted)
                }
            }
            SurfaceCard {
                if (store.demo) Text(store.simulation, color = AppColors.InkSecondary, fontSize = 13.sp)
                else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("可提现收益", fontSize = 13.sp, color = AppColors.InkSecondary)
                        Text(if (store.talentOnline == null) "—" else "¥${store.talentBalance.toYuan()}",
                            fontSize = 27.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
                    }
                    PrimaryButton("提现", compact = true, onClick = { showLedger = true })
                }
                SettingRowItem("收支流水", onClick = { showLedger = true })
            }
            SurfaceCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                SettingRowItem("达人主页与语音", onClick = { onNavigate(AppRoutes.W8) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("听单语音与排班", onClick = { onNavigate(AppRoutes.W13) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("切换其他身份 / 工作台", trailingText = "一键切换", onClick = { store.showRoleSwitcherSheet = true })
            }
        }
    }

    if (showLedger) {
        AppBottomSheet("达人收支流水", onDismiss = { showLedger = false }) {
            BoosterLedger(store)
        }
    }
}

/* ==================== W13 听单与排班 ==================== */
@Composable
fun BoosterScheduleScreen(store: AppLiveStore, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("听单与排班", onBack = onBack, grayBg = true)
        ShiftSettings(store, onBack)
    }
}
