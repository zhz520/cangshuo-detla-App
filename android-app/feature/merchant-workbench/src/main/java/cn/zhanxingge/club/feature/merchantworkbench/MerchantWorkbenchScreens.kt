package cn.zhanxingge.club.feature.merchantworkbench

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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Storefront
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppBottomSheet
import cn.zhanxingge.club.core.designsystem.components.AppImage
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.Client3DIcon
import cn.zhanxingge.club.core.designsystem.components.Client3DIconType
import cn.zhanxingge.club.core.designsystem.components.InlineRegionSkeleton
import cn.zhanxingge.club.core.designsystem.components.OnDemandRefreshBox
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.RoleSwitchCapsule
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SoftTextArea
import cn.zhanxingge.club.core.designsystem.components.SoftTextField
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.components.UnderlineTextField
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppMockStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.ChatMessage
import cn.zhanxingge.club.core.model.ImageKey
import cn.zhanxingge.club.core.model.OrderItem
import cn.zhanxingge.club.core.model.ServiceItem
import cn.zhanxingge.club.core.model.TalentItem
import cn.zhanxingge.club.core.model.ToastTone
import cn.zhanxingge.club.core.model.toYuan
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* ==================== M0 商家入驻 ==================== */
@Composable
fun MerchantOnboardingScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("商家入驻", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp)) {
            SurfaceCard {
                SettingRowItem("营业执照 OCR", showChevron = false, trailingContent = { SoftTag("已通过", bg = AppColors.TintGreen, fg = AppColors.EmeraldText) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("腾讯电子签", showChevron = false, trailingContent = { SoftTag("已签署", bg = AppColors.TintGreen, fg = AppColors.EmeraldText) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("微信服务商分账", showChevron = false, trailingContent = { SoftTag("已激活", bg = AppColors.TintBlue, fg = AppColors.VoiceBlue) })
                Spacer(Modifier.height(14.dp))
                PrimaryButton("进入商家工作台", onClick = { onNavigate(AppRoutes.M1) })
            }
        }
    }
}

/* ==================== M1 商家工作台（纯白概览卡，零黑底厚块） ==================== */
@Composable
fun MerchantDashboardScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = "工作台",
            largeTitle = true,
            grayBg = true,
            trailing = {
                RoleSwitchCapsule(currentRole = store.accountRole, onClick = { store.showRoleSwitcherSheet = true })
                Spacer(Modifier.width(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (store.staffDutyOnline) "在线" else "离线", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    PrecisionSwitch(store.staffDutyOnline, { store.staffDutyOnline = it })
                }
            }
        )
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(store.clubProfile.name, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    SoftTag("分账正常", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                }
                HorizontalDivider(thickness = 0.8.dp, color = AppColors.BorderHairline, modifier = Modifier.padding(vertical = 11.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(
                        Triple("¥12,860", "今日实收", AppColors.InkPrimary),
                        Triple("126", "有效单", AppColors.InkPrimary),
                        Triple("4/18", "在岗", AppColors.EmeraldText),
                        Triple("${store.merchantRefunds.size}", "待审", AppColors.Crimson)
                    ).forEach { (v, l, col) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                            Text(v, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = col)
                            Text(l, fontSize = 11.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
            SurfaceCard {
                val tools = listOf(
                    Triple(Icons.Rounded.QrCode2, "邀请码", AppRoutes.M1_2),
                    Triple(Icons.AutoMirrored.Rounded.VolumeUp, "阶梯语音", AppRoutes.M1_5),
                    Triple(Icons.Rounded.Edit, "门店装修", AppRoutes.M1_3),
                    Triple(Icons.Rounded.Lock, "5h 锁客", AppRoutes.M3),
                    Triple(Icons.Rounded.BarChart, "业绩榜", AppRoutes.M3),
                    Triple(Icons.Rounded.Storefront, "预览主页", AppRoutes.P07)
                )
                tools.chunked(3).forEachIndexed { idx, row ->
                    if (idx > 0) Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        row.forEach { (ico, lbl, dest) ->
                            Column(
                                modifier = Modifier.weight(1f).clickable {
                                    if (lbl == "5h 锁客") store.m3Tab = "5h 锁客"
                                    if (lbl == "业绩榜") store.m3Tab = "业绩榜"
                                    onNavigate(dest)
                                },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(ico, lbl, tint = AppColors.InkPrimary, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.height(5.dp))
                                Text(lbl, fontSize = 11.sp, color = AppColors.InkSecondary)
                            }
                        }
                    }
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem("${store.merchantRefunds.size} 笔原路退待终审", showChevron = false, trailingContent = { SoftTag("处理 ›", bg = AppColors.TintRed, fg = AppColors.Crimson) }, onClick = { store.m2Tab = "原路退款"; onNavigate(AppRoutes.M2) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("${store.csQueue.size} 位老板待接待", showChevron = false, trailingContent = { SoftTag("接待 ›", bg = AppColors.TintBlue, fg = AppColors.VoiceBlue) }, onClick = { store.m3Tab = "接待队列"; onNavigate(AppRoutes.M3) })
            }
            SurfaceCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("近 7 日成交趋势", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    SoftTag("周环比 +18.4%", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                }
                Spacer(Modifier.height(14.dp))
                val dailySales = listOf(
                    "一" to 0.56f, "二" to 0.72f, "三" to 0.64f, "四" to 0.85f,
                    "五" to 0.78f, "六" to 0.94f, "日" to 1.0f
                )
                Row(
                    modifier = Modifier.fillMaxWidth().height(92.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    dailySales.forEachIndexed { idx, (day, ratio) ->
                        val isToday = idx == dailySales.lastIndex
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(18.dp)
                                    .height((64 * ratio).dp)
                                    .clip(IosRoundedShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                                    .background(if (isToday) AppColors.Obsidian else Color(0xFFDDE3EC))
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                day,
                                fontSize = 11.sp,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                                color = if (isToday) AppColors.InkPrimary else AppColors.InkMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ==================== M1-2 邀请码与海报 ==================== */
@Composable
fun MerchantInviteScreen(store: AppMockStore, onBack: () -> Unit) {
    var code by remember { mutableStateOf(store.clubProfile.inviteCode) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("邀请码与海报", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp)) {
            SurfaceCard {
                Text("俱乐部专属邀请码", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(code, { code = it }, "邀请码", trailing = {
                    PrimaryButton("保存", compact = true, onClick = {
                        store.clubProfile = store.clubProfile.copy(inviteCode = code.trim().ifBlank { "XINGGE88" })
                        store.showToast("邀请码已保存", ToastTone.SUCCESS)
                    })
                })
                Spacer(Modifier.height(10.dp))
                Box(modifier = Modifier.fillMaxWidth().clip(IosRoundedShape(10.dp)).background(AppColors.BgCanvas).padding(10.dp)) {
                    Text("https://m.zhanxingge.cn/s/${store.clubProfile.inviteCode}", fontSize = 12.sp, color = AppColors.InkSecondary)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineButton("复制链接", compact = true, modifier = Modifier.weight(1f), onClick = { store.showToast("已复制专属链接", ToastTone.SUCCESS) })
                    PrimaryButton("生成海报", compact = true, modifier = Modifier.weight(1f), onClick = { store.showToast("已生成招客海报", ToastTone.SUCCESS) })
                }
            }
        }
    }
}

/* ==================== M1-3 门店装修 ==================== */
@Composable
fun MerchantDecorScreen(store: AppMockStore, onBack: () -> Unit) {
    var name by remember { mutableStateOf(store.clubProfile.name) }
    var hours by remember { mutableStateOf(store.clubProfile.hours) }
    var notice by remember { mutableStateOf(store.clubProfile.notice) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("门店装修", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp)) {
            SurfaceCard {
                Text("俱乐部名称", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(name, { name = it }, "俱乐部名称")
                Spacer(Modifier.height(10.dp))
                Text("营业时段", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(hours, { hours = it }, "营业时段")
                Spacer(Modifier.height(10.dp))
                SoftTextArea(notice, { notice = it }, "门店公告")
                Spacer(Modifier.height(14.dp))
                PrimaryButton("保存并同步前台", onClick = {
                    store.clubProfile = store.clubProfile.copy(name = name.ifBlank { store.clubProfile.name }, hours = hours, notice = notice)
                    store.showToast("门店装修已保存", ToastTone.SUCCESS)
                    onBack()
                })
            }
        }
    }
}

/* ==================== M1-5 阶梯语音策略 ==================== */
@Composable
fun MerchantVoicePolicyScreen(store: AppMockStore, onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("阶梯语音策略", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp)) {
            SurfaceCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    if (store.m15Mode == "tiered") PrimaryButton("阶梯优先", compact = true, modifier = Modifier.weight(1f), onClick = {})
                    else OutlineButton("阶梯优先", compact = true, modifier = Modifier.weight(1f), onClick = { store.m15Mode = "tiered" })
                    if (store.m15Mode == "all") PrimaryButton("全员秒推", compact = true, modifier = Modifier.weight(1f), onClick = {})
                    else OutlineButton("全员秒推", compact = true, modifier = Modifier.weight(1f), onClick = { store.m15Mode = "all" })
                }
                SettingRowItem("T+0s 锁客客服优先", showChevron = false, trailingContent = { PrecisionSwitch(store.m15T0, { store.m15T0 = it }) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("T+30s 在岗全员广播", showChevron = false, trailingContent = { PrecisionSwitch(store.m15T30, { store.m15T30 = it }) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("T+60s 店长兜底提醒", showChevron = false, trailingContent = { PrecisionSwitch(store.m15T60, { store.m15T60 = it }) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("高价单阈值 (¥)", showChevron = false, trailingContent = {
                    SoftTextField(store.m15HighThreshold, { store.m15HighThreshold = it }, "300", modifier = Modifier.width(86.dp))
                })
                Spacer(Modifier.height(12.dp))
                PrimaryButton("保存并试听", onClick = { store.showToast("语音推送策略已保存", ToastTone.SUCCESS) })
            }
        }
    }
}

/* ==================== M2 订单与原路退款 ==================== */
@Composable
fun MerchantOrdersScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("订单与售后", largeTitle = true, bordered = true, trailing = {
            PrimaryButton("+ 代客建单", compact = true, onClick = { onNavigate(AppRoutes.M2_NEW) })
        })
        Box(modifier = Modifier.background(AppColors.BgSurface)) {
            SlidingUnderlineTabs(listOf("原路退款", "全部订单"), store.m2Tab, { store.m2Tab = it }, showBottomDivider = true)
        }
        OnDemandRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; delay(680); refreshing = false } },
            modifier = Modifier.weight(1f)
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (store.m2Tab == "原路退款") {
                items(store.merchantRefunds, key = { it.id }) { r ->
                    SurfaceCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            SoftTag("待异人终审", bg = AppColors.TintRed, fg = AppColors.Crimson)
                            Text("¥${r.amount.toYuan()}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                        }
                        Text(r.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        Text("ID ${r.bossId} · ${r.reason}", fontSize = 11.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp, bottom = 10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineButton("驳回", compact = true, modifier = Modifier.weight(1f), onClick = {
                                store.showConfirm("确认驳回退款申请？", "驳回后订单将继续保持履约状态，并通知老板审核结果。", "确认驳回", danger = true, onConfirm = {
                                    store.merchantRefunds.remove(r); store.showToast("已驳回退款申请")
                                })
                            })
                            PrimaryButton("同意原路退", compact = true, modifier = Modifier.weight(1.2f), onClick = {
                                store.showConfirm("确认同意微信原路退款？", "确认后将通过微信服务商通道原路退回 ¥${r.amount.toYuan()} 至老板账户，不可撤回。", "确认原路退", onConfirm = {
                                    store.merchantRefunds.remove(r); store.showToast("已同意微信原路退", ToastTone.SUCCESS)
                                })
                            })
                        }
                    }
                }
            } else {
                items(store.orders, key = { it.id }) { o ->
                    SurfaceCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            SoftTag(o.status, bg = AppColors.TintBlue, fg = AppColors.VoiceBlue)
                            Text("¥${o.amount.toYuan()}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.Crimson)
                        }
                        Text(o.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        Text("达人 ${o.talent} · 客服 ${o.csOwner}", fontSize = 11.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 3.dp, bottom = 10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            OutlineButton("换人", compact = true, onClick = {
                                val idx = store.orders.indexOf(o)
                                val nextT = if (o.talent == "晚白夜") "雾雾" else "晚白夜"
                                if (idx >= 0) store.orders[idx] = o.copy(talent = nextT)
                                store.showToast("已更换达人：$nextT", ToastTone.SUCCESS)
                            })
                            Spacer(Modifier.width(8.dp))
                            OutlineButton("改归属", compact = true, onClick = {
                                val idx = store.orders.indexOf(o)
                                val nextC = if (o.csOwner == "林夏") "陈默" else "林夏"
                                if (idx >= 0) store.orders[idx] = o.copy(csOwner = nextC)
                                store.showToast("已改归属：$nextC", ToastTone.SUCCESS)
                            })
                        }
                        }
                    }
                }
            }
        }
    }
}

/* ==================== M2-NEW 人工代客建单（独立页） ==================== */
@Composable
fun MerchantCreateProxyOrderScreen(store: AppMockStore, onBack: () -> Unit) {
    var bossId by remember { mutableStateOf("8842109") }
    var title by remember { mutableStateOf("三角洲 · 绝密航天双护局") }
    var price by remember { mutableStateOf("128") }
    var talent by remember { mutableStateOf("雾雾") }
    var note by remember { mutableStateOf("官方服 · 20:00 准时发车") }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("人工代客建单", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard {
                Text("老板短 ID", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(bossId, { bossId = it }, "输入老板短 ID")
                Spacer(Modifier.height(10.dp))
                Text("服务内容与规格", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(title, { title = it }, "填写服务名称与要求")
                Spacer(Modifier.height(10.dp))
                Text("订单金额 (¥)", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(price, { price = it }, "输入实付金额")
                Spacer(Modifier.height(10.dp))
                Text("指派达人", fontSize = 11.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    store.talents.forEach { t ->
                        SoftTag(t.name, bg = if (talent == t.name) AppColors.Obsidian else AppColors.BgInput, fg = if (talent == t.name) Color.White else AppColors.InkSecondary, modifier = Modifier.clickable { talent = t.name })
                    }
                }
                Spacer(Modifier.height(12.dp))
                SoftTextArea(note, { note = it }, "补充区服、上号时间或特殊要求...")
            }
            PrimaryButton("生成代客支付单并推送老板", onClick = {
                val pVal = price.toDoubleOrNull() ?: 128.0
                store.showConfirm("确认发送代客支付单？", "将为老板 #$bossId 生成「$title」（¥${pVal.toYuan()}），指派达人「$talent」。", "确认建单", onConfirm = {
                    store.orders.add(0, OrderItem("XG${System.currentTimeMillis().toString().takeLast(8)}", "代客 · $title", "人工定制", talent, "林夏", pVal, "待支付", "待老板支付", ImageKey.GAME_PEACE))
                    store.m2Tab = "全部订单"
                    store.showToast("代客建单成功，已推送给老板", ToastTone.SUCCESS)
                    onBack()
                })
            })
        }
    }
}

/* ==================== M3 客服与锁客 ==================== */
@Composable
fun MerchantCsScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    var bossInput by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("客服与锁客", largeTitle = true, bordered = true)
        Box(modifier = Modifier.background(Color.White)) {
            SlidingUnderlineTabs(listOf("接待队列", "5h 锁客", "业绩榜"), store.m3Tab, { store.m3Tab = it }, showBottomDivider = true)
        }
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (store.m3Tab) {
                "接待队列" -> items(store.csQueue, key = { it.bossId }) { q ->
                    SurfaceCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            SoftTag(q.type, bg = if (q.type == "售后") AppColors.TintRed else AppColors.TintBlue, fg = if (q.type == "售后") AppColors.Crimson else AppColors.VoiceBlue)
                            Text(q.wait, fontSize = 11.sp, color = AppColors.InkMuted)
                        }
                        Text("${q.bossName} #${q.bossId}", fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        Text(q.intent, fontSize = 12.sp, color = AppColors.InkSecondary, modifier = Modifier.padding(top = 3.dp, bottom = 10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            OutlineButton("5h 锁客", compact = true, onClick = { store.lockBossId(q.bossId, q.bossName) })
                            Spacer(Modifier.width(8.dp))
                            PrimaryButton("接入", compact = true, onClick = { store.activeCsBossId = q.bossId; onNavigate(AppRoutes.M3_2) })
                        }
                    }
                }
                "5h 锁客" -> item {
                    SurfaceCard {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            SoftTextField(bossInput, { bossInput = it }, "输入老板短 ID", modifier = Modifier.weight(1f))
                            PrimaryButton("锁客", compact = true, onClick = { store.lockBossId(bossInput.trim().ifBlank { "8842109" }, "新老板"); bossInput = "" })
                        }
                        Spacer(Modifier.height(10.dp))
                        store.lockedBosses.forEachIndexed { idx, b ->
                            if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                            SettingRowItem("${b.name} #${b.id}", subtitle = "归属 ${b.cs}", showChevron = false, trailingContent = { SoftTag(b.remain, bg = AppColors.TintGreen, fg = AppColors.EmeraldText) })
                        }
                    }
                }
                else -> item {
                    val mult = when (store.m3PerfPeriod) { "日榜" -> 0.14; "周榜" -> 0.45; else -> 1.0 }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                        listOf("日榜", "周榜", "月榜").forEach { p ->
                            SoftTag(p, bg = if (store.m3PerfPeriod == p) AppColors.Obsidian else Color.White, fg = if (store.m3PerfPeriod == p) Color.White else AppColors.InkSecondary, modifier = Modifier.clickable { store.m3PerfPeriod = p })
                        }
                    }
                    SurfaceCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("客服业绩榜（内部独占）", fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                            SoftTag("导出", bg = AppColors.Obsidian, fg = Color.White, modifier = Modifier.clickable { store.showToast("已导出提成表 CSV", ToastTone.SUCCESS) })
                        }
                        Spacer(Modifier.height(8.dp))
                        listOf(
                            Triple("林夏", ImageKey.AVATAR_PRO_1, (42800 * mult).toInt()),
                            Triple("陈默", ImageKey.AVATAR_PRO_2, (36150 * mult).toInt()),
                            Triple("小鱼", ImageKey.AVATAR_PRO_3, (24900 * mult).toInt())
                        ).forEachIndexed { i, (n, av, gmv) ->
                            if (i > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                            SettingRowItem("${i + 1}. $n", leading = { AppImage(av, n, modifier = Modifier.size(32.dp).clip(CircleShape)) }, trailingText = "¥$gmv", trailingColor = AppColors.Crimson, showChevron = false)
                        }
                    }
                }
            }
        }
    }
}

/* ==================== M3-2 客服接待台 ==================== */
@Composable
fun MerchantCsChatScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val boss = store.csQueue.find { it.bossId == store.activeCsBossId } ?: store.csQueue.first()
    val locked = store.lockedBosses.any { it.id == boss.bossId }
    var input by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(boss.bossName, onBack = onBack, bordered = true, trailing = {
            if (locked) SoftTag("已锁客 5h", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
            else PrimaryButton("一键锁客", compact = true, onClick = { store.lockBossId(boss.bossId, boss.bossName) })
        })
        Row(
            modifier = Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("ID ${boss.bossId} · 历史消费 ${boss.history}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            OutlineButton("代客建单", compact = true, onClick = { onNavigate(AppRoutes.M2_NEW) })
        }
        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(store.m32Messages) { m ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromMe) Arrangement.End else Arrangement.Start) {
                    Box(modifier = Modifier.clip(IosRoundedShape(14.dp)).background(if (m.fromMe) AppColors.Obsidian else Color.White).padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Text(m.text, fontSize = 13.sp, color = if (m.fromMe) Color.White else AppColors.InkPrimary)
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SoftTextField(input, { input = it }, "回复老板...", modifier = Modifier.weight(1f))
            PrimaryButton("发送", compact = true, onClick = {
                if (input.isNotBlank()) { store.m32Messages.add(ChatMessage(true, input.trim())); input = "" }
            })
        }
    }
}

/* ==================== M4 商品与达人管理 ==================== */
@Composable
fun MerchantCatalogScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("商品与达人", largeTitle = true, bordered = true, trailing = {
            PrimaryButton("+ 上架", compact = true, onClick = { onNavigate(AppRoutes.M4_NEW) })
        })
        Box(modifier = Modifier.background(Color.White)) {
            SlidingUnderlineTabs(listOf("商品", "达人", "审核"), store.m4Tab, { store.m4Tab = it }, showBottomDivider = true)
        }
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (store.m4Tab) {
                "商品" -> {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineButton("全上架", compact = true, onClick = {
                                store.showConfirm("确认全部上架？", "将把店内所有服务商品同步上架至前台。", "确认执行", onConfirm = {
                                    for (i in store.services.indices) store.services[i] = store.services[i].copy(onSale = true)
                                    store.showToast("已全部上架", ToastTone.SUCCESS)
                                })
                            })
                            OutlineButton("批量下架", compact = true, onClick = {
                                store.showConfirm("确认批量下架商品？", "下架后前台玩家将无法看到除首项外的商品。", "确认下架", danger = true, onConfirm = {
                                    for (i in 1 until store.services.size) store.services[i] = store.services[i].copy(onSale = false)
                                    store.showToast("批量下架完成")
                                })
                            })
                            OutlineButton("立减 ¥2", compact = true, onClick = {
                                store.showConfirm("确认全店服务立减 ¥2？", "所有在售商品起步价将统一立减 ¥2（最低 ¥8）。", "确认调价", onConfirm = {
                                    for (i in store.services.indices) store.services[i] = store.services[i].copy(price = (store.services[i].price - 2.0).coerceAtLeast(8.0))
                                    store.showToast("批量调价完成", ToastTone.SUCCESS)
                                })
                            })
                        }
                    }
                    item {
                        SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                            store.services.forEachIndexed { idx, s ->
                                if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                                SettingRowItem(s.title, subtitle = "¥${s.price.toYuan()}", showChevron = false, trailingContent = {
                                    PrecisionSwitch(s.onSale, { store.services[idx] = s.copy(onSale = it) })
                                })
                            }
                        }
                    }
                }
                "达人" -> item {
                    SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                        store.talents.forEachIndexed { idx, t ->
                            if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                            SettingRowItem(t.name, subtitle = "分账 ${t.sharePercent}%", leading = { AppImage(t.avatar, t.name, modifier = Modifier.size(32.dp).clip(CircleShape)) }, showChevron = false, trailingContent = {
                                OutlineButton("调比例", compact = true, onClick = {
                                    val next = if (t.sharePercent >= 86) 76 else t.sharePercent + 2
                                    store.talents[idx] = t.copy(sharePercent = next)
                                    store.showToast("${t.name} 分账比例已调至 $next%", ToastTone.SUCCESS)
                                })
                            })
                        }
                    }
                }
                else -> items(store.pendingTalents, key = { it.id }) { pt ->
                    SurfaceCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(pt.name, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                            SoftTag("18+ 活体通过", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                        }
                        Text("${pt.game} · ${pt.tier}", fontSize = 11.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineButton("驳回", compact = true, modifier = Modifier.weight(1f), onClick = {
                                store.showConfirm("确认驳回该达人申请？", "驳回后将通知申请人重新核对认证材料。", "确认驳回", danger = true, onConfirm = {
                                    store.pendingTalents.remove(pt); store.showToast("已驳回入驻申请")
                                })
                            })
                            PrimaryButton("通过上架", compact = true, modifier = Modifier.weight(1.2f), onClick = {
                                store.showConfirm("确认通过达人入驻？", "通过后「${pt.name}」将正式签约并进入接单大厅。", "确认通过", onConfirm = {
                                    store.pendingTalents.remove(pt)
                                    store.talents.add(0, TalentItem("t${System.currentTimeMillis()}", pt.name, pt.avatar, "空闲", "推荐", false, pt.game, pt.tier, "清朗声线", 9, "b", 24.0, "100%", "90%", "新星", "高胜率新星", 78))
                                    store.showToast("已通过达人入驻", ToastTone.SUCCESS)
                                })
                            })
                        }
                    }
                }
            }
        }
    }
}

/* ==================== M4-NEW 发布新服务商品（独立页） ==================== */
@Composable
fun MerchantPublishSkuScreen(store: AppMockStore, onBack: () -> Unit) {
    val games = listOf("王者荣耀", "三角洲行动", "和平精英", "英雄联盟", "无畏契约")
    var game by remember { mutableStateOf("三角洲行动") }
    var title by remember { mutableStateOf("三角洲 · 机密大坝双护") }
    var desc by remember { mutableStateOf("双护清图 · 百万物资保底撤离") }
    var price by remember { mutableStateOf("48") }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("发布新服务商品", onBack = onBack, grayBg = true)
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SurfaceCard {
                Text("所属游戏类目", fontSize = 11.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    games.take(4).forEach { g ->
                        SoftTag(g, bg = if (game == g) AppColors.Obsidian else AppColors.BgInput, fg = if (game == g) Color.White else AppColors.InkSecondary, modifier = Modifier.clickable { game = g })
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("商品标题", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(title, { title = it }, "输入服务名称")
                Spacer(Modifier.height(10.dp))
                Text("核心卖点", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(desc, { desc = it }, "简短描述服务保障")
                Spacer(Modifier.height(10.dp))
                Text("起步定价 (¥)", fontSize = 11.5.sp, color = AppColors.InkMuted)
                UnderlineTextField(price, { price = it }, "输入价格")
            }
            PrimaryButton("立即发布并同步至前台", onClick = {
                val pVal = price.toDoubleOrNull() ?: 48.0
                store.showConfirm("确认发布新服务商品？", "发布「$title」（¥${pVal.toYuan()}起）后将立即同步至俱乐部前台。", "确认发布", onConfirm = {
                    store.services.add(0, ServiceItem("s${System.currentTimeMillis()}", game, "新上", title, desc, pVal, ImageKey.GAME_PEACE, true))
                    store.m4Tab = "商品"
                    store.showToast("新商品已发布并同步前台", ToastTone.SUCCESS)
                    onBack()
                })
            })
        }
    }
}

/* ==================== M5 商家财务与设置 ==================== */
@Composable
fun MerchantFinanceScreen(store: AppMockStore, onNavigate: (String) -> Unit) {
    var showBizLedger by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("财务与设置", largeTitle = true, grayBg = true, trailing = {
            RoleSwitchCapsule(currentRole = store.accountRole, onClick = { store.showRoleSwitcherSheet = true })
        })
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem("商业折扣抵扣金", trailingText = "¥1,240.00", trailingColor = AppColors.InkPrimary, onClick = { showBizLedger = true })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("达人提现待审 (${store.pendingWithdraws.size})", showChevron = false, trailingContent = {
                    if (store.pendingWithdraws.isNotEmpty()) {
                        val wd = store.pendingWithdraws.first()
                        PrimaryButton("核验打款", compact = true, onClick = {
                            store.showConfirm("确认核验并向达人放款？", "即将核验放款 ¥${wd.amountText} 至达人「${wd.name}」实名微信零钱。", "确认打款", onConfirm = {
                                store.pendingWithdraws.removeAt(0); store.showToast("已核验打款", ToastTone.SUCCESS)
                            })
                        })
                    } else SoftTag("已结清", bg = AppColors.TintGreen, fg = AppColors.EmeraldText)
                })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("月度开票申请", onClick = { store.showToast("已提交月度增值税发票申请", ToastTone.SUCCESS) })
            }
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                store.staffList.forEachIndexed { idx, sf ->
                    if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    SettingRowItem("${sf.name} · ${sf.roles}", showChevron = false, trailingContent = {
                        PrecisionSwitch(sf.online, { store.staffList[idx] = sf.copy(online = it) })
                    })
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem("分账异常告警穿透", showChevron = false, trailingContent = { PrecisionSwitch(store.alertPenetrate, { store.alertPenetrate = it }) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("闭店清退预检", titleColor = AppColors.Crimson, onClick = {
                    store.showConfirm("闭店清退预检", "当前仍有在途订单 1 笔、待审原路退 ${store.merchantRefunds.size} 笔，需全部结清后方可申请闭店。", "知道了", null)
                })
            }
        }
    }
    if (showBizLedger) {
        AppBottomSheet("商业折扣抵扣金流水", onDismiss = { showBizLedger = false }) {
            Text("当前可用抵扣金 ¥1,240.00（仅用于自动抵扣微信服务商分账手续费）", fontSize = 12.5.sp, color = AppColors.InkMuted, modifier = Modifier.padding(bottom = 10.dp))
            listOf(
                Triple("微信分账手续费抵扣 · #XG20260403109", "今天 14:22", "-¥4.80"),
                Triple("月度 GMV 阶梯返佣发放", "昨天 00:05", "+¥360.00"),
                Triple("微信分账手续费抵扣 · #XG20260402881", "昨天 19:41", "-¥6.20"),
                Triple("新店首月服务费补贴", "03-28 10:00", "+¥891.00")
            ).forEachIndexed { idx, (title, time, delta) ->
                if (idx > 0) HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem(
                    title = title,
                    subtitle = time,
                    trailingText = delta,
                    trailingColor = if (delta.startsWith("+")) AppColors.EmeraldText else AppColors.InkPrimary,
                    showChevron = false
                )
            }
        }
    }
}

/* ==================== PR1 推广员看板 ==================== */
@Composable
fun PromoterDashboardScreen(store: AppMockStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("推广员", onBack = onBack, grayBg = true, trailing = {
            RoleSwitchCapsule(currentRole = store.accountRole, onClick = { store.showRoleSwitcherSheet = true })
        })
        Box(modifier = Modifier.background(Color.White)) {
            SlidingUnderlineTabs(listOf("总览", "俱乐部", "月结发票"), store.prTab, { store.prTab = it }, showBottomDivider = true)
        }
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (store.prTab) {
                "总览" -> {
                    Box(modifier = Modifier.fillMaxWidth().clip(IosRoundedShape(16.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF272B35), Color(0xFF13151A)))).padding(16.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("战略合作伙伴 · 终身抽佣", fontSize = 12.sp, color = AppColors.GoldSoft)
                                Text("¥18,940.00", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 4.dp))
                            }
                            Client3DIcon(Client3DIconType.CROWN, 38.dp)
                        }
                    }
                    SurfaceCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("PARTNER-XG88", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            PrimaryButton("复制招商码", compact = true, onClick = { store.showToast("已复制专属招商码", ToastTone.SUCCESS) })
                        }
                    }
                }
                "俱乐部" -> SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                    SettingRowItem("星阁电竞俱乐部", trailingText = "+¥4,368", trailingColor = AppColors.Crimson, showChevron = false)
                    HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                    SettingRowItem("星河电竞俱乐部", trailingText = "+¥2,240", trailingColor = AppColors.Crimson, showChevron = false)
                }
                else -> SurfaceCard {
                    SettingRowItem("2026-03 实发净分润", trailingText = "¥6,608.00", trailingColor = AppColors.Crimson, showChevron = false)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineButton("上传发票", compact = true, modifier = Modifier.weight(1f), onClick = { store.showToast("已上传市场推广服务费电子发票", ToastTone.SUCCESS) })
                        PrimaryButton("打款凭证", compact = true, modifier = Modifier.weight(1f), onClick = {
                            store.showConfirm("2026-03 月结打款凭证", "净分润 ¥6,608.00 · 增值税电子普票 051002600311 · 招商银行公对公回单已归档。", "关闭", null)
                        })
                    }
                }
            }
        }
    }
}
