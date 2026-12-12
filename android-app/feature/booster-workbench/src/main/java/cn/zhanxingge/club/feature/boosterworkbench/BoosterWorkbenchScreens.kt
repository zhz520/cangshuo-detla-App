package cn.zhanxingge.club.feature.boosterworkbench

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChatBubbleOutline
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppBottomSheet
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.InlineRegionSkeleton
import cn.zhanxingge.club.core.designsystem.components.NaturalVoiceBar
import cn.zhanxingge.club.core.designsystem.components.OnDemandRefreshBox
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.RoleSwitchCapsule
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SoftTextArea
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.components.UnderlineTextField
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppMockStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.TalentOrder
import cn.zhanxingge.club.core.model.ToastTone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* ==================== W0 达人 18+ 认证入驻 ==================== */
@Composable
fun BoosterOnboardingScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var code by remember { mutableStateOf("XG-PRO-2026") }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("达人认证入驻", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard {
                Text("俱乐部招募码", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 4.dp))
                UnderlineTextField(code, { code = it }, "输入俱乐部招募码", trailing = {
                    PrimaryButton("核验", compact = true, onClick = { store.showToast("已匹配：${store.clubProfile.name}", ToastTone.SUCCESS) })
                })
            }
            SurfaceCard {
                SettingRowItem("身份证 18+ OCR", showChevron = false, trailingContent = { SoftTag("已通过", bg = AppColors.TintGreen, fg = AppColors.EmeraldText) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("活体人脸核身", showChevron = false, trailingContent = { SoftTag("已通过", bg = AppColors.TintGreen, fg = AppColors.EmeraldText) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("达人主页与 9s 语音", trailingText = "去完善", trailingColor = AppColors.VoiceBlue, onClick = { onNavigate(AppRoutes.W8) })
                Spacer(Modifier.height(14.dp))
                PrimaryButton("进入接单大厅", onClick = { onNavigate(AppRoutes.W1) })
            }
        }
    }
}

/* ==================== W1 达人接单大厅 ==================== */
@Composable
fun BoosterHallScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    val list = store.hallOrders.filter {
        when (store.w1Filter) {
            "加急单" -> it.urgent
            "高价大单" -> it.price >= 100.0
            "指定单" -> it.assigned
            else -> true
        }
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
                Spacer(Modifier.width(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (store.talentOnline) "上班" else "下班", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    PrecisionSwitch(store.talentOnline, { store.talentOnline = it })
                }
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, "听单设置", tint = AppColors.InkPrimary, modifier = Modifier.size(20.dp).clickable { onNavigate(AppRoutes.W13) })
            }
        )
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; delay(680); refreshing = false } },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "w1_kpi") {
                    SurfaceCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            listOf("待抢" to "${store.hallOrders.size}", "进行中" to "${store.myTalentOrders.size}", "今日收益" to "¥860").forEach { (k, v) ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(v, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    Text(k, fontSize = 11.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 2.dp))
                                }
                            }
                        }
                    }
                }
                item(key = "w1_filter") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("全部", "加急单", "高价大单", "指定单").forEach { f ->
                            val active = store.w1Filter == f
                            SoftTag(f, bg = if (active) AppColors.Obsidian else AppColors.BgSurface, fg = if (active) (if (AppColors.darkMode) AppColors.ObsidianOnDark else Color.White) else AppColors.InkSecondary, modifier = Modifier.clickable { store.w1Filter = f })
                        }
                    }
                }
                items(list, key = { it.id }) { o ->
                SurfaceCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (o.urgent) SoftTag("加急", bg = AppColors.TintRed, fg = AppColors.Crimson)
                            if (o.price >= 100.0) SoftTag("高价", bg = AppColors.TintAmber, fg = AppColors.AmberText)
                            if (o.assigned) SoftTag("指定", bg = AppColors.TintBlue, fg = AppColors.VoiceBlue)
                            SoftTag(o.game)
                        }
                        Text("¥${String.format("%.2f", o.price)}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                    }
                    Text(o.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle, modifier = Modifier.padding(vertical = 9.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("预计到手 ¥${String.format("%.2f", o.earn)}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.EmeraldText)
                        PrimaryButton("抢单", compact = true, onClick = {
                            store.hallOrders.remove(o)
                            val nw = TalentOrder("XG${System.currentTimeMillis().toString().takeLast(8)}", o.title, o.earn, false, emptyList(), "待开始")
                            store.myTalentOrders.add(0, nw)
                            store.currentW3Id = nw.id
                            store.showToast("抢单成功", ToastTone.SUCCESS)
                            onNavigate(AppRoutes.W3)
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
fun BoosterOrdersScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    val tabs = listOf("进行中", "待验收", "协同邀请", "已完成")
    val list = store.myTalentOrders.filter {
        when (store.w2Tab) {
            "进行中" -> it.status == "履约中" || it.status == "待开始"
            "待验收" -> it.status == "已提验收"
            "已完成" -> it.status == "已完成"
            else -> false
        }
    }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("我的接单", largeTitle = true, bordered = true)
        Box(modifier = Modifier.background(Color.White)) {
            SlidingUnderlineTabs(tabs, store.w2Tab, { store.w2Tab = it }, showBottomDivider = true)
        }
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (store.w2Tab == "协同邀请") {
                items(store.coopInvites) { c ->
                    SurfaceCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            SoftTag("${c.from} 邀请", bg = AppColors.TintBlue, fg = AppColors.VoiceBlue)
                            Text("¥${String.format("%.2f", c.shareEarn)}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                        }
                        Text(c.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineButton("婉拒", compact = true, modifier = Modifier.weight(1f), onClick = {
                                store.showConfirm("确认婉拒协同邀请？", "婉拒后该协同单将释放给其他在岗队友。", "确认婉拒", onConfirm = {
                                    store.coopInvites.remove(c)
                                    store.showToast("已婉拒协同邀请")
                                })
                            })
                            PrimaryButton("接受", compact = true, modifier = Modifier.weight(1.2f), onClick = {
                                store.coopInvites.remove(c)
                                store.showToast("已接受协同邀请", ToastTone.SUCCESS)
                            })
                        }
                    }
                }
            } else {
                items(list) { o ->
                    SurfaceCard(onClick = { store.currentW3Id = o.id; onNavigate(AppRoutes.W3) }) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            SoftTag(o.status, bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                            Text("¥${String.format("%.2f", o.earn)}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                        }
                        Text(o.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        Text("战绩截图 ${o.proofs.size}/3 ›", fontSize = 11.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

/* ==================== W3 履约详情 ==================== */
@Composable
fun BoosterFulfillScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val idx = store.myTalentOrders.indexOfFirst { it.id == store.currentW3Id }.coerceAtLeast(0)
    val o = store.myTalentOrders.getOrNull(idx) ?: return
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("履约详情", onBack = onBack, grayBg = true, trailing = {
            Icon(Icons.Rounded.ChatBubbleOutline, "联系老板", tint = AppColors.InkPrimary, modifier = Modifier.size(20.dp).clickable { store.chatTarget = "林星晚"; onNavigate(AppRoutes.P22) })
        })
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SoftTag(o.status, bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                    Text("¥${String.format("%.2f", o.earn)}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                }
                Text(o.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            }
            SurfaceCard {
                SettingRowItem("开始服务", showChevron = false, trailingContent = {
                    if (o.started) SoftTag("已开始", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                    else PrimaryButton("开始", compact = true, onClick = {
                        store.myTalentOrders[idx] = o.copy(started = true, status = "履约中")
                        store.showToast("已开始服务", ToastTone.SUCCESS)
                    })
                })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("队友分成", showChevron = false, trailingContent = {
                    OutlineButton(if (o.teammate.isNotEmpty()) "${o.teammate} ${o.splitRatio}" else "邀队友", compact = true, onClick = {
                        store.myTalentOrders[idx] = o.copy(teammate = if (o.teammate.isEmpty()) "雾雾" else "")
                    })
                })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("接力换人", showChevron = false, trailingContent = {
                    OutlineButton("申请", compact = true, onClick = { store.showToast("已通知派单客服协调换人") })
                })
            }
            SurfaceCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("进度截图 (${o.proofs.size}/3)", fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                    OutlineButton("上传截图", compact = true, onClick = {
                        if (o.proofs.size < 3) {
                            val nextImg = listOf(ImageKey.GAME_HOK, ImageKey.GAME_HOK_2, ImageKey.GAME_PEACE)[o.proofs.size]
                            store.myTalentOrders[idx] = o.copy(proofs = o.proofs + nextImg)
                            store.showToast("已上传战绩截图", ToastTone.SUCCESS)
                        }
                    })
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0..2).forEach { i ->
                        Box(
                            modifier = Modifier.weight(1f).height(76.dp).clip(IosRoundedShape(10.dp)).background(AppColors.BgCanvas).border(1.dp, AppColors.BorderHairline, IosRoundedShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (i < o.proofs.size) AppImage(o.proofs[i], "截图", modifier = Modifier.fillMaxSize())
                            else Text("+ 第${i + 1}局", fontSize = 11.sp, color = AppColors.InkMuted)
                        }
                    }
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().padding(14.dp)) {
            PrimaryButton("提交验收", onClick = {
                store.showConfirm(
                    title = "确认提交订单验收？",
                    description = "已上传 ${o.proofs.size}/3 张进度截图，提交后将即时通知老板确认验收。",
                    cancelText = "再检查",
                    confirmText = "确认提交",
                    onConfirm = {
                        store.myTalentOrders[idx] = o.copy(status = "已提验收")
                        store.showToast("已提交验收", ToastTone.SUCCESS)
                    }
                )
            })
        }
    }
}

/* ==================== W6 达人消息 ==================== */
@Composable
fun BoosterMessagesScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
        AppTopBar("消息", largeTitle = true, bordered = true, trailing = {
            Icon(Icons.AutoMirrored.Rounded.VolumeUp, "听单语音", modifier = Modifier.size(20.dp).clickable { onNavigate(AppRoutes.W13) })
        })
        Column(modifier = Modifier.padding(horizontal = 15.dp)) {
            SettingRowItem("新单语音播报", subtitle = "加急单 ¥78.00 待抢", trailingText = "刚刚", leading = { Icon(Icons.Rounded.Bolt, null, tint = AppColors.Amber, modifier = Modifier.size(20.dp)) }, onClick = { onNavigate(AppRoutes.W1) })
            HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
            SettingRowItem("林星晚", subtitle = "大厅房号 88321，已就位", trailingText = "09:41", leading = { Icon(Icons.Rounded.ChatBubbleOutline, null, tint = AppColors.VoiceBlue, modifier = Modifier.size(20.dp)) }, onClick = { store.chatTarget = "林星晚"; onNavigate(AppRoutes.P22) })
        }
    }
}

/* ==================== W7 达人中心 ==================== */
@Composable
fun BoosterProfileScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    val me = store.talents.first()
    var showLedger by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("达人中心", largeTitle = true, grayBg = true, trailing = {
            RoleSwitchCapsule(currentRole = store.accountRole, onClick = { store.showRoleSwitcherSheet = true })
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Rounded.Settings, "排班设置", modifier = Modifier.size(22.dp).clickable { onNavigate(AppRoutes.W13) })
        })
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard(onClick = { onNavigate(AppRoutes.W8) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppImage(me.avatar, me.name, imageUrl = me.avatarUrl.ifBlank { null }, modifier = Modifier.size(52.dp).clip(CircleShape))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(me.name, fontSize = 16.5.sp, fontWeight = FontWeight.Bold)
                        Text("${me.game} · 分账 ${me.sharePercent}%", fontSize = 12.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp))
                    }
                    Text("编辑主页 ›", fontSize = 12.5.sp, color = AppColors.InkMuted)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(IosRoundedShape(16.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF272B35), Color(0xFF13151A))))
                    .padding(18.dp)
            ) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("可提现收益", fontSize = 12.sp, color = Color.White.copy(alpha = 0.72f))
                            Text("¥${String.format("%.2f", store.talentBalance)}", fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.GoldSoft)
                        }
                        PrimaryButton("提现", compact = true, bgColor = AppColors.GoldSoft, contentColor = AppColors.Obsidian, onClick = {
                            store.showConfirm(
                                title = "确认发起收益提现？",
                                description = "将直连结算至您实名绑定的微信零钱，免手续费。",
                                confirmText = "确认提现",
                                onConfirm = { store.talentBalance = 0.0; store.showToast("提现申请已受理", ToastTone.SUCCESS) }
                            )
                        })
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("待结算 ¥286", fontSize = 12.sp, color = Color.White.copy(alpha = 0.8f))
                        Text("服务押金 ¥200", fontSize = 12.sp, color = Color.White.copy(alpha = 0.8f))
                        Text("收支流水 ›", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.GoldSoft, modifier = Modifier.clickable { showLedger = true })
                    }
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                SettingRowItem("达人主页与 9s 语音", onClick = { onNavigate(AppRoutes.W8) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("听单语音与排班", onClick = { onNavigate(AppRoutes.W13) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("切换其他身份 / 工作台", trailingText = "一键切换", onClick = { store.showRoleSwitcherSheet = true })
            }
        }
    }

    if (showLedger) {
        AppBottomSheet("达人收支流水", onDismiss = { showLedger = false }) {
            SettingRowItem("微信直连分账 · 王者国服冲分", subtitle = "今天 09:42", trailingText = "+¥62.40", trailingColor = AppColors.EmeraldText, showChevron = false)
            HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
            SettingRowItem("微信直连分账 · 绝密航天护航", subtitle = "昨天 22:18", trailingText = "+¥102.40", trailingColor = AppColors.EmeraldText, showChevron = false)
            HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
            SettingRowItem("提现至实名微信零钱", subtitle = "04-16 14:05", trailingText = "-¥500.00", trailingColor = AppColors.InkPrimary, showChevron = false)
        }
    }
}

/* ==================== W8 编辑达人主页 ==================== */
@Composable
fun BoosterEditProfileScreen(store: AppMockStore, onBack: () -> Unit) {
    val me = store.talents.first()
    var name by remember { mutableStateOf(me.name) }
    var tier by remember { mutableStateOf(me.tier) }
    var timbre by remember { mutableStateOf(me.timbre) }
    var price by remember { mutableStateOf(me.price.toInt().toString()) }
    var bio by remember { mutableStateOf(me.bio) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("编辑达人主页", onBack = onBack, grayBg = true, trailing = {
            Text("保存", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AppColors.VoiceBlue, modifier = Modifier.clickable {
                store.talents[0] = me.copy(name = name.ifBlank { me.name }, tier = tier, timbre = timbre, price = price.toDoubleOrNull() ?: me.price, bio = bio)
                store.showToast("已同步达人主页", ToastTone.SUCCESS)
                onBack()
            })
        })
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard {
                Text("达人艺名", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(name, { name = it }, "艺名")
                Spacer(Modifier.height(10.dp))
                Text("最高段位", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(tier, { tier = it }, "段位")
                Spacer(Modifier.height(10.dp))
                Text("声线标签", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(timbre, { timbre = it }, "音色")
                Spacer(Modifier.height(10.dp))
                Text("起步单价 (¥)", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(price, { price = it }, "单价")
                Spacer(Modifier.height(10.dp))
                SoftTextArea(bio, { bio = it }, "简介")
            }
            SurfaceCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("9s 语音名片", fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                    OutlineButton("重录", compact = true, onClick = { store.showToast("已重录 9s 语音名片", ToastTone.SUCCESS) })
                }
                Spacer(Modifier.height(10.dp))
                NaturalVoiceBar(me.voiceSec, store.playingVoiceId == "w8", onClick = { store.toggleVoice("w8") }, large = true, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/* ==================== W13 听单与排班 ==================== */
@Composable
fun BoosterScheduleScreen(store: AppMockStore, onBack: () -> Unit) {
    val days = listOf("一", "二", "三", "四", "五", "六", "日")
    val games = listOf("王者荣耀", "和平精英", "三角洲行动", "英雄联盟", "无畏契约")
    val modes = listOf("语音播报", "响铃震动", "静默通知", "关闭")
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("听单与排班", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard {
                SettingRowItem("定时上下班 (14:00–02:00)", showChevron = false, trailingContent = { PrecisionSwitch(store.w13Auto, { store.w13Auto = it }) })
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    days.forEachIndexed { i, d ->
                        val on = store.w13Days.contains(i)
                        Box(
                            modifier = Modifier.size(34.dp).clip(IosRoundedShape(8.dp))
                                .background(if (on) AppColors.Obsidian else AppColors.BgInput)
                                .clickable { if (on) store.w13Days.remove(i) else store.w13Days.add(i) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(d, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (on) Color.White else AppColors.InkSecondary)
                        }
                    }
                }
            }
            SurfaceCard {
                SettingRowItem("语音播报听单", showChevron = false, trailingContent = { PrecisionSwitch(store.w13Voice, { store.w13Voice = it }) })
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    games.take(4).forEach { g ->
                        val on = store.w13Games.contains(g)
                        SoftTag(g, bg = if (on) AppColors.Obsidian else AppColors.BgInput, fg = if (on) Color.White else AppColors.InkSecondary, modifier = Modifier.clickable {
                            if (on) store.w13Games.remove(g) else store.w13Games.add(g)
                        })
                    }
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                listOf("hall" to "大厅新单", "assign" to "指定单", "coop" to "协同邀请", "accept" to "验单提醒", "income" to "收益到账").forEachIndexed { idx, (k, n) ->
                    if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    val cur = store.w13EventModes[k] ?: "语音播报"
                    SettingRowItem(n, showChevron = false, trailingContent = {
                        SoftTag("$cur ↻", modifier = Modifier.clickable { store.w13EventModes[k] = modes[(modes.indexOf(cur) + 1) % modes.size] })
                    })
                }
            }
        }
    }
}
