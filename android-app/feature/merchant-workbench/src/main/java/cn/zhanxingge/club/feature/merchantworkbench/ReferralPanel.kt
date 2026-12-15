package cn.zhanxingge.club.feature.merchantworkbench

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val shanghai = ZoneId.of("Asia/Shanghai")
private val day = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(shanghai)
private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(shanghai)

private fun ReferralSource.binding(): String {
    val until = expires ?: return "终身有效"
    val now = Instant.now()
    val months = ChronoUnit.MONTHS.between(now.atZone(shanghai), until.atZone(shanghai))
    val left = when {
        until <= now -> "请刷新有效期"
        months == 0L -> "剩余不足 1 个月"
        else -> "剩余约 $months 个月"
    }
    return "$left · 截至 ${dateTime.format(until)}"
}

private sealed interface ReferralPanel {
    data class Summary(val value: ReferralSummary) : ReferralPanel
    data class Sources(val value: ReferralPage) : ReferralPanel
    data class History(val value: ReferralHistory) : ReferralPanel
    data class Application(val value: ReferralApplications) : ReferralPanel
}

@Composable
fun PromoterDashboardScreen(store: AppLiveStore, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val api = store.api
    if (!api.signedIn || api.club <= 0 || !api.policyActive || !store.allows(AccountRole.PROMOTER)) {
        AppTopBar("推广员中心", onBack = onBack)
        return
    }
    val scope = rememberCoroutineScope()
    // Root ClubApi is the identity of this entire generation, independent of the selected tab.
    val state = remember(store, api) { MerchantData(store, api, "", scope) }
    val tab = store.prTab
    var section by remember(state) { mutableStateOf("月结明细") }
    var cursor by remember(state, tab, section) { mutableStateOf(listOf(0L)) }
    var statementPage by remember(state) { mutableIntStateOf(1) }
    var requestPage by remember(state) { mutableIntStateOf(1) }
    var refresh by remember(state) { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        AppTopBar("推广员中心", onBack = onBack, trailing = {
            RoleSwitchCapsule(store.accountRole, { store.showRoleSwitcherSheet = true })
        })
        SlidingUnderlineTabs(listOf("总览", "俱乐部", "月结发票"), tab, { if (!state.busy) store.prTab = it })
        if (tab == "月结发票") {
            Box(Modifier.padding(horizontal = 14.dp)) {
                Options(listOf("月结明细", "申请回单", "提交申请"), section) { if (!state.busy) section = it }
            }
        }
        key(state, tab, section, cursor, statementPage, requestPage, refresh) {
            var panel by remember { mutableStateOf<ReferralPanel?>(null) }
            var failure by remember { mutableStateOf("") }
            val after = cursor.last()
            LaunchedEffect(Unit) {
                try {
                    val data = when {
                        tab == "总览" -> ReferralPanel.Summary(state.client.referralSummary())
                        tab == "俱乐部" -> ReferralPanel.Sources(state.client.referralSources(after))
                        section == "提交申请" -> ReferralPanel.Application(state.client.referralApplications(after))
                        else -> ReferralPanel.History(state.client.referralHistory(statementPage, requestPage))
                    }
                    ensureActive()
                    if (state.client.policyActive && store.allows(AccountRole.PROMOTER)) panel = data
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    failure = when ((e as? Rejected)?.code) {
                        40100 -> "登录已失效，请重新登录"
                        40301, 40302 -> "当前身份、店铺或认证状态不支持查看"
                        40907 -> "当前数据无法核对，请重新加载"
                        else -> "推广数据读取失败，请重试"
                    }
                }
            }
            fun reload() { if (!state.busy) refresh++ }
            fun backPage() { if (!state.busy && cursor.size > 1) cursor = cursor.dropLast(1) }
            fun nextPage(value: Long) { if (!state.busy && value > cursor.last()) cursor = cursor + value }
            OnDemandRefreshBox(false, { reload() }, Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (val view = panel) {
                        null -> item {
                            if (failure.isBlank()) InlineRegionSkeleton()
                            else SurfaceCard { SettingRowItem(failure, trailingText = "重试", onClick = { reload() }) }
                        }
                        is ReferralPanel.Summary -> item {
                            ReferralOverview(view.value, state.client) {
                                store.accountRole == AccountRole.PROMOTER && store.allows(AccountRole.PROMOTER)
                            }
                        }
                        is ReferralPanel.Sources -> {
                            item { Caption("只显示当前有效的引荐关系。日期按北京时间显示。") }
                            if (view.value.sources.isEmpty()) item { Caption("本页暂无有效俱乐部") }
                            items(view.value.sources, key = { it.id }) { source ->
                                SurfaceCard {
                                    Heading(source.name)
                                    Caption("入驻日期 · " + (source.opened?.let { day.format(it) } ?: "暂无可核验记录"))
                                    Caption("抽佣状态 · " + source.binding())
                                    VerifiedCashForDay(state.client, source) {
                                        store.accountRole == AccountRole.PROMOTER && store.allows(AccountRole.PROMOTER)
                                    }
                                }
                            }
                            item { Pages(cursor.size, view.value.next != null, { backPage() }, { view.value.next?.let { nextPage(it) } }) }
                        }
                        is ReferralPanel.History -> {
                            val history = view.value
                            if (section == "月结明细") {
                                if (history.statements.isEmpty()) item { Caption("本页暂无月结账单") }
                                items(history.statements, key = { it.id }) { MonthlyBill(it) }
                                item { Pages(statementPage, history.moreStatements, { if (statementPage > 1) statementPage-- }, { if (statementPage < 10000) statementPage++ }) }
                            } else {
                                item { Caption("核验状态来自平台审核与给付记录，不等同于银行到账或税务机关完税凭证。") }
                                if (history.requests.isEmpty()) item { Caption("本页暂无申请记录") }
                                items(history.requests, key = { it.id }) { Receipt(it) }
                                item { Pages(requestPage, history.moreRequests, { if (requestPage > 1) requestPage-- }, { if (requestPage < 10000) requestPage++ }) }
                            }
                        }
                        is ReferralPanel.Application -> {
                            item { Caption("仅展示当前有效来源的已封账可申请额。提交后须经平台审核，不会直接打款。") }
                            if (view.value.items.isEmpty()) item { Caption("本页暂无可申请的来源俱乐部") }
                            items(view.value.items, key = { it.source.id }) { form ->
                                ApplyForSettlement(state, form) {
                                    requestPage = 1
                                    section = "申请回单"
                                    refresh++
                                }
                            }
                            item { Pages(cursor.size, view.value.next != null, { backPage() }, { view.value.next?.let { nextPage(it) } }) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerifiedCashForDay(api: ClubApi, source: ReferralSource, visible: () -> Boolean) {
    val context = LocalContext.current
    val stillVisible by rememberUpdatedState(visible)
    var expanded by remember(api, source.id) { mutableStateOf(false) }
    var selected by remember(api, source.id) { mutableStateOf<LocalDate?>(null) }
    var request by remember(api, source.id) { mutableStateOf<Pair<LocalDate, Int>?>(null) }
    var sequence by remember(api, source.id) { mutableIntStateOf(0) }
    val active = rememberCoroutineScope()
    var picker by remember(api, source.id) { mutableStateOf<DatePickerDialog?>(null) }
    DisposableEffect(api, source.id) { onDispose { picker?.dismiss() } }
    OutlineButton(if (expanded) "收起单日核验" else "查看单日核验数据", {
        expanded = !expanded
        if (!expanded) { request = null; selected = null }
    }, compact = true)
    if (!expanded) return

    Caption("请选择最近 31 天内一个已结束的北京时间日期。仅核验该日期内可核验的已快照订单，不代表整店或全月。")
    SettingRowItem("选择日期", trailingText = selected?.toString() ?: "未选择", onClick = {
        val today = LocalDate.now(shanghai)
        val last = today.minusDays(1)
        val initial = selected?.takeIf { it >= today.minusDays(31) && it <= last } ?: last
        picker?.dismiss()
        picker = DatePickerDialog(context, { _, y, m, d ->
            if (active.isActive && expanded && api.policyActive && stillVisible()) {
                selected = referralBusinessDate(LocalDate.of(y, m + 1, d).toString())
                request = null
            }
        }, initial.year, initial.monthValue - 1, initial.dayOfMonth).apply {
            // Native calendar bounds are interpreted in the device's zone, while the business date is Shanghai's.
            val deviceZone = ZoneId.systemDefault()
            datePicker.maxDate = last.atStartOfDay(deviceZone).toInstant().toEpochMilli()
            datePicker.minDate = today.minusDays(31).atStartOfDay(deviceZone).toInstant().toEpochMilli()
            show()
        }
    })
    OutlineButton("核验所选日期", {
        selected?.let { choice -> if (api.policyActive && stillVisible()) { sequence++; request = choice to sequence } }
    }, compact = true)

    val query = request ?: return
    key(api, source.id, query) {
        var data by remember { mutableStateOf<ReferralCashDay?>(null) }
        var error by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            try {
                val result = api.referralCashDay(source.id, query.first)
                ensureActive()
                if (request == query && stillVisible() && result.matches(api, source.id, query.first)) data = result
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (request == query && stillVisible() && api.policyActive) error = when ((e as? Rejected)?.code) {
                    40000 -> "该日期不在可核验范围内"
                    40100, 40301, 40302, 40400 -> "当前身份或引荐关系不可查询，请刷新俱乐部列表"
                    else -> "核验结果读取失败，请重试"
                }
            }
        }
        val result = data?.takeIf { it.matches(api, source.id, query.first) && stillVisible() }
        val amounts = result?.amounts
        when {
            amounts != null -> {
                Heading("${query.first} · 已核验 ${amounts.orders} 笔")
                Caption("有效流水 ¥${amounts.effectiveSalesCents.toYuan()}")
                Caption("实收净服务费贡献 ¥${amounts.netCashContributionCents.toYuan()}")
            }
            result != null -> Caption("${query.first} · 缺少可核验的订单、原支付或对账证据，未展示金额。")
            error.isNotBlank() -> Caption(error)
            else -> Caption("正在核验 ${query.first}…")
        }
    }
}

@Composable
private fun Pages(page: Int, more: Boolean, previous: () -> Unit, next: () -> Unit) {
    if (page == 1 && !more) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        if (page > 1) OutlineButton("上一页", previous, compact = true)
        Caption("第 $page 页")
        if (more) OutlineButton("下一页", next, compact = true)
    }
}

@Composable
private fun ReferralOverview(data: ReferralSummary, api: ClubApi, stillVisible: () -> Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val payload = remember(data.code, data.codeEnabled) { if (data.codeEnabled) recruitmentQrPayload(data.code) else null }
    var show by remember(api, data) { mutableStateOf(false) }
    var checking by remember(api, data) { mutableStateOf(false) }
    var unavailable by remember(api, data) { mutableStateOf("") }
    SurfaceCard {
        Heading(data.levelName + if (data.lifetime) " · 终身抽佣" else " · 按绑定有效期")
        Caption("平台实收净服务费分润比例 ${data.shareBps.toInt().bpsText()} · 当前有效俱乐部 ${data.activeClubs} 家")
        Heading("${data.month} 预估分润 · " + (data.estimateCents?.let { "¥" + it.toYuan() } ?: "暂无账本分录"))
        Caption("按当月分录估算，不代表已结算或已领取。")
        Heading("累计核验净给付 · " + when {
            data.verifiedNetCents != null -> "¥" + requireNotNull(data.verifiedNetCents).toYuan()
            data.noPayouts -> "尚无给付记录"
            else -> "暂无法核验"
        })
        Caption("仅计入审核与付款证据均完整的记录，不含抵扣金。")
        if (!data.codeEnabled || unavailable.isNotEmpty()) {
            Caption(unavailable.ifEmpty { "招商码已停用，历史账期仍可查看。" })
            return@SurfaceCard
        }
        Heading("招商码  " + data.code)
        val options = listOfNotNull("复制招商码", payload?.let { if (show) "收起海报" else "生成招商海报二维码" })
        Options(options) { action ->
            if (action == "收起海报") { show = false; return@Options }
            if (checking || !api.policyActive || !stillVisible()) return@Options
            checking = true
            scope.launch {
                try {
                    val latest = api.referralSummary()
                    ensureActive()
                    if (!api.policyActive || !stillVisible()) return@launch
                    if (!latest.codeEnabled || latest.code != data.code) {
                        show = false
                        unavailable = "招商码已更改或停用，请刷新。"
                    } else if (action == "复制招商码") {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("招商码", latest.code))
                    } else show = true
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    show = false
                    unavailable = "暂时无法核对招商码，请刷新后重试。"
                } finally { checking = false }
            }
        }
        if (checking) Caption("正在核对招商码…")
        if (show && payload != null) {
            val qr = remember(payload) {
                QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 1, 1, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
            }
            Column(Modifier.fillMaxWidth().background(Color.White).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(BrandConfig.APP_NAME + " · 招商邀请", fontSize = 17.sp, color = Color.Black, fontWeight = FontWeight.Bold)
                Canvas(Modifier.size(188.dp)) {
                    val side = kotlin.math.floor(size.minDimension / qr.width)
                    val inset = (size.minDimension - side * qr.width) / 2
                    for (y in 0 until qr.height) for (x in 0 until qr.width) if (qr[x, y]) {
                        drawRect(Color.Black, Offset(inset + side * x, inset + side * y), Size(side, side))
                    }
                }
                Text(data.code, color = Color.Black, fontWeight = FontWeight.Bold)
                Text("在本 App 入驻页扫码预填招商码，不会自动提交。", color = Color.Black, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun MonthlyBill(item: ReferralMonth) {
    SurfaceCard {
        Heading("${item.month} · " + (item.name ?: "历史归属"))
        val amount = item.verified ?: item.web?.amounts
        if (amount == null) Caption("缺少可核对的封账记录，不展示金额。")
        else {
            Heading("净分润 ¥" + amount.net.toYuan())
            Caption("计提 ¥${amount.earned.toYuan()} · 线上退款扣减 ¥${amount.refunded.toYuan()}")
            Caption("扣回 ¥${amount.withheld.toYuan()} · 重叠释放 ¥${amount.released.toYuan()}")
            item.sealedAt?.let { Caption("已核验封账 · ${dateTime.format(it)}") }
            item.web?.let { Caption("平台复核封账 · ${dateTime.format(it.sealedAt)}") }
        }
    }
}

@Composable
private fun Receipt(item: ReferralReceipt) {
    val kind = when (item.kind) {
        "WITHHOLD" -> "代扣月结"
        "REBATE" -> "商业折扣抵扣金"
        else -> "对公结算"
    }
    SurfaceCard {
        Heading("${item.month ?: "历史申请"} · " + (item.name ?: "历史归属"))
        Caption("$kind · 申请额 ¥${item.gross.toYuan()}")
        Heading(when (item.check) {
            ReferralCheck.PENDING -> "待审核"
            ReferralCheck.REVIEW_VERIFIED -> "审核已核验，待后续处理"
            ReferralCheck.REBATE_POSTED -> "抵扣金已入账，不是现金给付"
            ReferralCheck.PAY_VERIFIED -> "平台净给付已核验 · ¥" + requireNotNull(item.paidNet).toYuan()
            ReferralCheck.REJECTED -> "申请已驳回"
            ReferralCheck.NOT_VERIFIABLE -> when {
                item.web == null -> "缺少完整证据，暂无法核验"
                item.web?.paidNet == null -> "平台已审核，尚未登记给付"
                else -> "平台已核对线下凭证 · ¥" + requireNotNull(item.web?.paidNet).toYuan()
            }
        })
        (item.tax ?: item.web?.tax)?.takeIf { item.kind == "WITHHOLD" }?.let { Caption("审核代扣税额 ¥${it.toYuan()}") }
        item.web?.verifiedAt?.let { Caption("线下凭证复核 · " + dateTime.format(it)) }
        item.paidAt?.let { Caption("给付记录时间 · " + dateTime.format(it)) }
        Caption("申请编号 ${item.id}")
    }
}

@Composable
private fun ApplyForSettlement(state: MerchantData, form: ReferralApplication, completed: () -> Unit) {
    val store = state.store
    val active = rememberCoroutineScope()
    SurfaceCard {
        Heading(form.source.name + " · 可申请 ¥" + form.payable.toYuan())
        Caption("审核中 ¥${form.held.toYuan()} · 冻结 ¥${form.frozen.toYuan()} · 待追回 ¥${form.recovery.toYuan()}")
        val pending = form.pendingAmount
        if (pending != null) {
            Caption("上次 ¥${pending.toYuan()} 的提交结果未知。请核对本人回单，或使用原请求确认，不会重新创建另一笔。")
            OutlineButton(if (state.busy) "正在核对" else "用原请求核对", {
                state.run {
                    val id = form.retry(state.client) {
                        active.isActive && state.client.policyActive && store.accountRole == AccountRole.PROMOTER &&
                            store.allows(AccountRole.PROMOTER)
                    }
                    store.showToast("申请编号 $id 已提交审核")
                    completed()
                }
            })
        } else if (form.payable > 0) {
            val value = FormField("本次申请金额（元）")
            val amount = value.takeIf { it.matches(Regex("[0-9]{1,17}([.][0-9]{1,2})?")) }?.cents()
            val invoice = if (form.personal) null else MerchantImageField(state, "上传增值税发票", privateFile = true)
            val label = if (form.personal) "申请代扣月结" else "申请对公结算"
            PrimaryButton(if (state.busy) "正在处理" else label, {
                when {
                    state.busy -> Unit
                    amount == null || amount <= 0 || amount > form.payable -> store.showToast("请填写不超过可申请额的正数金额")
                    !form.personal && invoice == null -> store.showToast("请先上传发票")
                    else -> store.showConfirm("提交结算申请？", "${form.source.name} · $label ¥${amount.toYuan()}，仅提交审核。", onConfirm = {
                        state.run {
                            val id = form.submit(state.client, amount, invoice) {
                                active.isActive && state.client.policyActive && store.accountRole == AccountRole.PROMOTER &&
                                    store.allows(AccountRole.PROMOTER)
                            }
                            store.showToast("申请编号 $id 已提交审核")
                            completed()
                        }
                    })
                }
            }, modifier = Modifier.fillMaxWidth())
        }
    }
}
