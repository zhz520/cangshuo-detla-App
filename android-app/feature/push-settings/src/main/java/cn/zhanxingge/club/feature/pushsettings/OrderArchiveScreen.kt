package cn.zhanxingge.club.feature.pushsettings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

private fun archiveDate(row: JsonObject) = row.str("paidAt").replace('T',' ').take(16)
private fun archiveError(error: Exception) = (error as? Rejected)?.message ?: "未能取得账单，请重试"

@Composable
fun OrderArchiveScreen(store: AppLiveStore, onBack: () -> Unit, onFeedback: () -> Unit) {
    val archive = remember(store.api) { OrderArchiveApi(store.api) }
    val rows = remember(archive) { mutableStateListOf<JsonObject>() }
    var selected by remember(archive) { mutableStateOf<JsonObject?>(null) }
    var next by remember(archive) { mutableLongStateOf(0L) }
    var action by remember(archive) { mutableIntStateOf(0) }
    var loading by remember(archive) { mutableStateOf(true) }
    var error by remember(archive) { mutableStateOf("") }
    val current = selected
    LaunchedEffect(archive,action) {
        loading = true
        error = ""
        try {
            val data = archive.page(next)
            val additions = data.rows("items")
            rows.addAll(additions)
            next = data.num("nextOrderId")
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { error = archiveError(e) }
        finally { loading = false }
    }
    BackHandler(enabled = current != null) { selected = null }
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).imePadding()) {
        AppTopBar(if (current == null) "全局历史账单" else "历史账单详情",
            onBack = { if (current != null) selected = null else onBack() }, bordered = true)
        if (current == null) {
            LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    SettingRowItem("本人已付账单", subtitle = "包含已退店的结单和受限店的在途订单，不含演示订单",
                        trailingText = "刷新", onClick = { if(!loading) { rows.clear(); next=0; action++ } })
                }
                items(rows,key={it.num("orderId")}) { row ->
                    SurfaceCard(onClick={ selected = row }) {
                        Text(row.str("clubName"),color=AppColors.InkMuted,fontSize=12.sp)
                        SettingRowItem(row.str("title").ifBlank { "历史订单" }, subtitle = archiveDate(row),
                            trailingText = "¥"+row.num("paidCents").toYuan(), onClick = { selected = row })
                    }
                }
                item {
                    when {
                        loading -> InlineRegionSkeleton()
                        error.isNotEmpty() -> SettingRowItem(error,trailingText="重试",onClick={action++})
                        rows.isEmpty() -> Text("暂无已付账单",color=AppColors.InkMuted)
                        next>0L -> OutlineButton("加载更多",{action++})
                    }
                }
            }
        } else key(archive,current.num("orderId")) {
            ArchiveDetail(store,archive,current.num("clubId"),current.num("orderId"),onFeedback)
        }
    }
}

@Composable
private fun ArchiveDetail(store: AppLiveStore, api: OrderArchiveApi, club: Long, order: Long, onFeedback: () -> Unit) {
    var data by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(revision) {
        data = null
        error = ""
        try { data = api.detail(club,order).jsonObject }
        catch(e: CancellationException) { throw e }
        catch(e: Exception) { error = archiveError(e) }
    }
    val row = data
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if(row==null) item {
            if(error.isEmpty()) InlineRegionSkeleton()
            else SettingRowItem(error,trailingText="重试",onClick={revision++})
        } else {
            item {
                SurfaceCard {
                    Text(row.str("clubName"),fontWeight=FontWeight.SemiBold)
                    Text(row.str("title"),fontSize=14.sp)
                    Text("订单 "+row.str("orderNo"),fontSize=12.sp,color=AppColors.InkMuted)
                    val status=when(row.str("status")) {
                        "WAIT_GRAB" -> "待接单"
                        "SERVING" -> "服务中"
                        "WAIT_CONFIRM" -> "待确认"
                        "COMPLETED" -> "已完成"
                        "REFUNDED" -> "已退款"
                        else -> "已支付"
                    }
                    Text(status+" · "+archiveDate(row),fontSize=12.sp,color=AppColors.InkMuted)
                    SettingRowItem("实付 ¥"+row.num("paidCents").toYuan(),
                        subtitle="已退 ¥"+row.num("refundedCents").toYuan(),trailingText="刷新",onClick={revision++})
                }
            }
            items(row.rows("refunds"),key={it.num("refundId")}) { refund ->
                val label = when(refund.str("status")) {
                    "WAIT_CS_REVIEW" -> "待初审"
                    "WAIT_MANAGER_APPROVE" -> "待终审"
                    "PROCESSING_ONLINE" -> "原路退回中"
                    "SUCCEEDED" -> "原路退款成功"
                    "REJECTED" -> "未通过"
                    "FAILED" -> "退款失败"
                    else -> "待核实"
                }
                SettingRowItem(label,subtitle="退款单 "+refund.str("refundId"),showChevron=false,
                    trailingText="¥"+refund.num("amountCents").toYuan())
            }
            val complaint=row.str("complaintState")
            if(complaint.isNotEmpty()) item {
                Text(when(complaint) {
                    "CLOSED" -> when(row.str("complaintOutcome")) {
                        "REFUND_REQUESTED" -> "已结案并转入退款审核，进度以退款单为准。"
                        "NO_REFUND_REQUEST" -> "本次投诉已结案，未随结案发起退款。"
                        else -> "投诉已结案"
                    }
                    "APPEALED" -> "申诉复核中"
                    else -> "投诉处理中"
                })
            }
            item {
                when {
                    row.str("membership")=="JOINED" -> Text("仍在该店，售后请从该店「我的订单」发起。",color=AppColors.InkMuted)
                    row.flag("canApply") || row.flag("canComplain") || row.flag("canAppeal") ->
                        ArchiveActions(store,api,row) { revision++ }
                    else -> Text("此单目前只可查询或提交意见反馈。",color=AppColors.InkMuted)
                }
            }
            item {
                SettingRowItem("账单争议反馈", subtitle="超期或商家无法处理时，请填写原订单号。仅记录反馈，不代表已裁决或退款。",
                    onClick=onFeedback)
            }
        }
    }
}

@Composable
private fun ArchiveActions(store: AppLiveStore, api: OrderArchiveApi, row: JsonObject, reload: () -> Unit) {
    val order=row.num("orderId")
    val club=row.num("clubId")
    val maximum=row.num("paidCents")-row.num("refundedCents")
    val scope=rememberCoroutineScope()
    val context=LocalContext.current
    var busy by remember { mutableStateOf(false) }
    val options=buildList {
        if(row.flag("canApply")) add("原路退款")
        if(row.flag("canComplain")) add("订单投诉")
        if(row.flag("canAppeal")) add("申请复核")
    }
    if(options.isEmpty()) return
    var mode by remember(options) { mutableStateOf(options.first()) }
    var amount by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var file by remember { mutableStateOf<Pair<ByteArray,String>?>(null) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null && !busy) {
            busy=true
            scope.launch {
                try {
                    file=withContext(Dispatchers.IO) {
                        val resolver=context.contentResolver
                        val mime=requireNotNull(resolver.getType(uri))
                        require(mime=="image/jpeg" || mime=="image/png")
                        val bytes=requireNotNull(resolver.openInputStream(uri)).use { input ->
                            val out=java.io.ByteArrayOutputStream()
                            val buf=ByteArray(8192)
                            while(true) {
                                val count=input.read(buf)
                                if(count<0)break
                                require(out.size()+count<=5*1024*1024)
                                out.write(buf,0,count)
                            }
                            out.toByteArray()
                        }
                        bytes to mime
                    }
                } catch(e: CancellationException) { throw e }
                catch(_: Exception) { store.showToast("请选择不超过 5 MB 的 PNG 或 JPG 图片") }
                finally { busy=false }
            }
        }
    }
    val requestKey=remember(mode,amount,reason,file) { UUID.randomUUID().toString() }
    SurfaceCard {
        if(busy) { Text("处理中…"); return@SurfaceCard }
        if(options.size>1) SlidingUnderlineTabs(options,mode,{mode=it}) else Text(mode)
        if(mode=="原路退款") UnderlineTextField(amount,{amount=it.take(18)},"退款金额（最多 ¥"+maximum.toYuan()+"）")
        if(mode!="申请复核") SoftTextArea(reason,{reason=it.take(500)},"请说明申请原因")
        if(mode=="订单投诉") SettingRowItem("私密图片证据",trailingText=if(file==null)"选填" else "移除",
            onClick={ if(file==null) picker.launch("image/*") else file=null })
        val explanation=when(mode) {
            "原路退款" -> "仅提交审核，初审和终审通过后按原支付路径退款。"
            "订单投诉" -> "将提交原订单及投诉材料，不会重新入店。"
            else -> "按原投诉材料申请一次复核，不会修改已有证据。"
        }
        Text(explanation,color=AppColors.InkMuted,fontSize=12.sp,modifier=Modifier.padding(vertical=10.dp))
        PrimaryButton("提交"+mode,{
            val cents=if(amount.matches(Regex("[0-9]{1,15}([.][0-9]{1,2})?")))
                amount.toBigDecimal().movePointRight(2).longValueExact() else 0L
            val action=mode
            val text=reason.trim()
            val proof=file
            when {
                action=="原路退款" && cents !in 1L..maximum -> store.showToast("请核对金额，最多两位小数")
                action!="申请复核" && text.isEmpty() -> store.showToast("请填写申请原因")
                else -> store.showConfirm("提交"+action+"？",
                    (if(action=="原路退款")"¥"+cents.toYuan()+"。" else "")+explanation,onConfirm={
                        if(!busy && scope.isActive) {
                            busy=true
                            scope.launch {
                                try {
                                    when(action) {
                                        "原路退款" -> api.refund(club,order,cents,text,requestKey)
                                        "订单投诉" -> api.complain(club,order,text,proof?.first,proof?.second.orEmpty(),requestKey)
                                        else -> api.appeal(club,order,requestKey)
                                    }
                                    store.showToast("已提交，等待审核")
                                    reload()
                                } catch(e: CancellationException) { throw e }
                                catch(e: Rejected) { store.showToast(e.message ?: "申请未提交") }
                                catch(_: Exception) { store.showToast("结果未确认，请刷新原单核对") }
                                finally { busy=false }
                            }
                        }
                    })
            }
        })
    }
}
