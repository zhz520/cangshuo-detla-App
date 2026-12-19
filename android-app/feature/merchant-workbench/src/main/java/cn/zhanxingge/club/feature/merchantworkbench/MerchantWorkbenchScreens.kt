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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.AppTopBar
import cn.zhanxingge.club.core.designsystem.components.ChoiceStrip
import cn.zhanxingge.club.core.designsystem.components.EmptyResult
import cn.zhanxingge.club.core.designsystem.components.InlineRegionSkeleton
import cn.zhanxingge.club.core.designsystem.components.SearchPillField
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrecisionSwitch
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.components.RoleSwitchCapsule
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SlidingUnderlineTabs
import cn.zhanxingge.club.core.designsystem.components.SoftTag
import cn.zhanxingge.club.core.designsystem.components.SoftTextArea
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.core.model.toYuan
import cn.zhanxingge.club.core.network.*
import kotlinx.serialization.json.*

/* ==================== M1 商家工作台（纯白概览卡，零黑底厚块） ==================== */
@Composable
fun MerchantDashboardScreen(store: AppLiveStore, onNavigate: (String) -> Unit) {
    val summary=merchantData(store,if(store.demo)"demo/refunds" else "dashboard")
    val scope=rememberCoroutineScope()
    val ready=summary.loaded && summary.error.isBlank()
    val rows=if(ready && !store.demo) summary.data.rows("days") else emptyList()
    val today=rows.lastOrNull()
    val pending=if(!ready) null else if(store.demo) store.merchantRefunds.size.toLong() else summary.data.str("pending").toLongOrNull()
    Column(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar(
            title = "工作台",
            largeTitle = true,
            grayBg = true,
            trailing = {
                RoleSwitchCapsule(currentRole = store.accountRole, onClick = { store.showRoleSwitcherSheet = true })
                Spacer(Modifier.width(6.dp))
                store.staffDutyOnline?.let { online ->
                    Text(if (online) "在线" else "离线", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    PrecisionSwitch(online, { store.duty(it,true) })
                }
            }
        )
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (summary.error.isNotEmpty()) {
                EmptyResult("门店数据暂不可用", summary.error, "重新加载") { scope.launch { summary.reload() } }
            } else if (!ready) InlineRegionSkeleton()
            else SurfaceCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(store.clubProfile.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (store.demo) SoftTag("模拟单不结算", bg = AppColors.TintBlue, fg = AppColors.VoiceBlue)
                    else OutlineButton(if (summary.fetching) "更新中" else "刷新", { scope.launch { summary.reload() } }, compact = true)
                }
                HorizontalDivider(thickness = 0.8.dp, color = AppColors.BorderHairline, modifier = Modifier.padding(vertical = 11.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(
                    Triple(today?.str("netCents")?.toLongOrNull()?.toYuan()?:"—","今日净额",AppColors.InkPrimary),
                    Triple(today?.str("paid")?:"—","有效单",AppColors.InkPrimary),
                    Triple(summary.data.str("onDuty").ifBlank { "—" },"在岗",AppColors.EmeraldText),
                        Triple(pending?.toString() ?: "—", "待审", AppColors.Crimson)
                    ).forEach { (v, l, col) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                            Text(v, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = col)
                            Text(l, fontSize = 11.sp, color = AppColors.InkMuted, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
            if (!store.demo && ready) DailySales(rows)
            MerchantReminderInbox(store)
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
                                Icon(ico, null, tint = AppColors.VoiceBlue, modifier = Modifier.size(24.dp))
                                Spacer(Modifier.height(5.dp))
                                Text(lbl, fontSize = 13.sp, color = AppColors.InkPrimary)
                            }
                        }
                    }
                }
            }
            SurfaceCard(padding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
                SettingRowItem("入驻协议与授权委托书", onClick = { onNavigate(AppRoutes.M0) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem(if (store.demo) "模拟退款" else "原路退款",
                    trailingText = pending?.let { "$it 笔待审" }, trailingColor = AppColors.Crimson,
                    onClick = { store.m2Tab = "原路退款"; onNavigate(AppRoutes.M2) })
                HorizontalDivider(thickness = 0.6.dp, color = AppColors.DividerSubtle)
                SettingRowItem("接待队列", trailingColor = AppColors.VoiceBlue,
                    trailingText = if (ready) summary.data.str("chats").toLongOrNull()?.let { "$it 位待接待" } else null,
                    onClick = { store.m3Tab = "接待队列"; onNavigate(AppRoutes.M3) })
            }
        }
    }
}

@Composable
private fun DailySales(rows: List<JsonObject>) {
    var metric by remember { mutableStateOf("净额") }
    var selected by remember(rows) { mutableStateOf(rows.lastIndex) }
    val money = metric == "净额"
    val values = rows.map { it.str(if (money) "netCents" else "paid").toLongOrNull() }
    SurfaceCard {
        Text("近 7 日经营", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        ChoiceStrip(listOf("净额", "有效订单"), metric) { metric = it }
        if (rows.size != 7 || values.any { it == null || it < 0 } || rows.any { it.str("dayLabel").isBlank() }) {
            Caption("暂无完整的七日数据")
            return@SurfaceCard
        }
        val amounts = values.filterNotNull()
        fun label(i: Int) = rows[i].str("dayLabel") + "  " +
            if (money) "¥" + amounts[i].toYuan() else amounts[i].toString() + " 单"
        Text(label(selected), fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 10.dp))
        val peak = amounts.max().coerceAtLeast(1L)
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.Bottom) {
            rows.forEachIndexed { i, day ->
                val active = i == selected
                // Only pixel height is scaled. The selected value always uses the original integer.
                val pixels = java.math.BigInteger.valueOf(amounts[i]).multiply(java.math.BigInteger.valueOf(64))
                    .divide(java.math.BigInteger.valueOf(peak)).toInt()
                Column(Modifier.weight(1f).height(96.dp)
                    .selectable(active, role = Role.RadioButton) { selected = i }
                    .semantics { contentDescription = label(i) },
                    verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(18.dp).height(pixels.dp)
                        .clip(IosRoundedShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                        .background(if (active) AppColors.VoiceBlue else AppColors.FocusBlue.copy(alpha = 0.23f)))
                    Text(day.str("dayLabel"), maxLines = 1, fontSize = 11.sp,
                        color = if (active) AppColors.VoiceBlue else AppColors.InkSecondary,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

@Composable
fun MerchantInviteScreen(store:AppLiveStore,onBack:()->Unit) {
    val state=merchantData(store,"invite-codes")
    var selected by remember(state) { mutableStateOf<JsonObject?>(null) }
    var query by remember(state) { mutableStateOf("") }
    var filter by remember(state) { mutableStateOf("全部") }
    val matches=state.data.rows().filter { row ->
        val text=query.trim()
        (row.str("channel").contains(text,true) || row.str("code").contains(text,true)) &&
            when(filter) {
                "可用" -> row.flag("usable")
                "已失效" -> !row.flag("usable")
                "招募码" -> row.str("target")=="BOOSTER"
                else -> true
            }
    }
    MerchantPage(state,"邀请码与招募码",onBack) {
        item { key(selected) {
            SurfaceCard {
                val edit=selected
                val code=FormField("邀请码 · 2 至 16 个汉字、字母或数字",edit?.str("code").orEmpty())
                val channel=FormField("渠道名称",edit?.str("channel")?:"默认渠道")
                val max=FormField("人数上限 · 0 不限",edit?.str("maxUses")?:"0")
                val days=FormField("有效天数 · 0 永久，自保存时重新计算","0")
                var recruit by remember { mutableStateOf(edit?.str("target")=="BOOSTER") }
                Toggle("达人招募码",recruit){recruit=it}
                if(edit!=null) OutlineButton("取消编辑",{selected=null},compact=true)
                PrimaryButton(if(edit==null)"新建" else "保存并启用",{
                    val limit=max.toIntOrNull()
                    val validity=days.toIntOrNull()
                    if(limit==null || validity==null) store.showToast("请输入有效的上限和天数")
                    else state.send("invite-codes"+(edit?.let{"/"+it.str("codeId")}?:""),body(
                        "code" to code,"channel" to channel,"target" to if(recruit)"BOOSTER" else "CUSTOMER",
                        "maxUses" to limit,"validDays" to validity,"active" to true),if(edit==null)"POST" else "PUT") {selected=null}
                })
            }
        } }
        item {
            SearchPillField(query, { query=it.take(64) }, "搜索邀请码、招募码或渠道", {})
            Spacer(Modifier.height(8.dp))
            ChoiceStrip(listOf("全部","可用","已失效","招募码"),filter) { filter=it }
        }
        if(matches.isEmpty()) item {
            if(query.isBlank() && filter=="全部") EmptyResult("暂无邀请码")
            else EmptyResult("没有匹配的邀请码", action="清除筛选") { query="";filter="全部" }
        }
        items(matches,key={it.str("codeId")}) { row ->
            SurfaceCard {
                Heading(row.str("code")+" · "+if(row.str("target")=="BOOSTER")"达人招募" else "顾客邀请")
                Caption(row.str("channel")+" · 已加入 "+row.str("joined")+" 人"+if(row.flag("usable"))"" else " · 已失效")
                if(row.flag("usable")) ShareCode(if(row.str("target")=="BOOSTER")row.str("code") else "/s/"+row.str("code"))
                Options(if(row.flag("active"))listOf("编辑","停用") else listOf("编辑")) {
                    if(it=="编辑")selected=row else store.showConfirm("停用邀请码？","已加入的成员不会退出。",onConfirm={
                        state.send("invite-codes/"+row.str("codeId"),method="DELETE")
                    })
                }
            }
        }
    }
}

@Composable
fun MerchantDecorScreen(store:AppLiveStore,onBack:()->Unit) {
    cn.zhanxingge.club.core.designsystem.components.SecureDocument { MerchantDecorContent(store,onBack) }
}

@Composable
private fun MerchantDecorContent(store:AppLiveStore,onBack:()->Unit) {
    var tab by remember { mutableStateOf("门店") }
    val state=merchantData(store,if(tab=="门店")"storefront" else "catalog")
    val d=state.data
    MerchantPage(state,"门店装修",onBack,tabs={
        SlidingUnderlineTabs(listOf("门店","轮播","公告"),tab,{tab=it})
    }) {
        if(tab=="门店") item {
            LicensePublisher(store)
            Spacer(Modifier.height(10.dp))
            SurfaceCard {
                val name=FormField("俱乐部名称",d.str("name"))
                val hours=FormField("营业时段",d.str("hours"))
                val notice=FormField("门店公告",d.str("notice"))
                val license=MerchantImageField(state,"执照原件留档 · 不对外公示",d.num("licenseId"),privateFile=true)
                val price=MerchantImageField(state,"一页价目表",d.num("priceListId"))
                PrimaryButton("同步到门店",{
                    state.send("storefront",body("name" to name,"hours" to hours,"notice" to notice,
                        "licenseId" to license,"priceListId" to price),"PUT") {store.refresh()}
                })
            }
        } else {
            val banner=tab=="轮播"
            val key=if(banner)"bannerId" else "announcementId"
            val path=if(banner)"banners" else "announcements"
            items(listOf(body())+d.rows(path),key={it.str(key).ifBlank{"new"}}) { row ->
                SurfaceCard {
                    var edit by remember { mutableStateOf(false) }
                    SettingRowItem(row.str("title").ifBlank { "+ 新建"+tab },onClick={edit=!edit})
                    if(edit) {
                        val title=FormField("标题",row.str("title"))
                        var enabled by remember { mutableStateOf(row.isEmpty() || row.flag(if(banner)"active" else "published")) }
                        val payload=if(banner) {
                            val media=MerchantImageField(state,"轮播图",row.num("mediaId"))
                            val product=FormField("跳转商品 ID",row.str("productId"))
                            val sort=FormField("排序",row.str("sortOrder").ifBlank{"0"})
                            body("title" to title,key to row.str(key).toLongOrNull(),"productId" to product.toLongOrNull(),
                                "mediaId" to media,"active" to enabled,"sortOrder" to sort.toIntOrNull())
                        } else {
                            val summary=FormField("摘要",row.str("summary"))
                            var content by remember { mutableStateOf(row.str("body")) }
                            var pinned by remember { mutableStateOf(row.flag("pinned")) }
                            SoftTextArea(content,{content=it},"公告正文")
                            Toggle("置顶",pinned){pinned=it}
                            body("title" to title,key to row.str(key).toLongOrNull(),"summary" to summary,
                                "body" to content,"pinned" to pinned,"published" to enabled)
                        }
                        Toggle("发布",enabled){enabled=it}
                        PrimaryButton("保存",{state.send(path,payload,"PUT"){edit=false;store.refresh()}})
                    }
                }
            }
        }
    }
}

@Composable
fun MerchantVoicePolicyScreen(store:AppLiveStore,onBack:()->Unit) {
    val state=merchantData(store,"dispatch-push-policy")
    MerchantPage(state,"阶梯语音策略",onBack) {
        item {
            val d=state.data
            SurfaceCard {
                var tiered by remember { mutableStateOf(d.str("mode")=="TIERED_PRIORITY") }
                var urgent by remember { mutableStateOf(d.flag("urgent")) }
                var high by remember { mutableStateOf(d.flag("highValue")) }
                Options(listOf("阶梯优先","全员秒推"),if(tiered)"阶梯优先" else "全员秒推"){tiered=it=="阶梯优先"}
                val levels=FormField("依次开放的等级 ID · 逗号分隔",d.str("tiers").values().joinToString(","))
                val seconds=FormField("逐级等待秒数 · 5 至 3600",d.str("escalateSeconds"))
                Toggle("加急单强提醒",urgent){urgent=it}
                Toggle("高价单强提醒",high){high=it}
                val amount=FormField("高价阈值（元）",d.num("highValueCents").toYuan())
                var voice by remember { mutableStateOf(d.str("voiceTemplate")) }
                SoftTextArea(voice,{voice=it},"播报模板")
                Caption("变量：{clubName}、{gameName}、{amountYuan}。下班或免打扰期间不播报。")
                PrimaryButton("保存策略",{
                    val tiers=levels.values().mapNotNull { it.toLongOrNull() }
                    if(tiers.size!=levels.values().size || amount.cents()==null || seconds.toIntOrNull()==null)
                        store.showToast("请检查时间、金额与等级 ID")
                    else state.send("dispatch-push-policy",body("mode" to if(tiered)"TIERED_PRIORITY" else "ALL_INSTANT",
                        "escalateSeconds" to seconds.toInt(),"tiers" to tiers.ids(),"urgent" to urgent,
                        "highValue" to high,"highValueCents" to amount.cents(),"voiceTemplate" to voice),"PUT")
                })
            }
        }
    }
}
