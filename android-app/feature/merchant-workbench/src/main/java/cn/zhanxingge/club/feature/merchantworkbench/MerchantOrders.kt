package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
fun MerchantOrdersScreen(store:AppLiveStore,onNavigate:(String)->Unit) {
    val tab=if(store.demo && store.m2Tab !in listOf("投诉","换人接力"))"原路退款" else store.m2Tab
    val path=when(tab) {
        "全部订单" -> "orders"
        "换人接力" -> if(store.demo)"demo/replacements" else "replacements"
        "投诉" -> if(store.demo)"demo/complaints" else "complaints"
        else -> if(store.demo)"demo/refunds" else "refunds"
    }
    val state=merchantData(store,path)
    MerchantPage(state,if(store.demo)"模拟退款审核" else "订单与售后",trailing={
        if(!store.demo) PrimaryButton("+ 代客建单",{onNavigate(AppRoutes.M2_NEW)},compact=true)
    },tabs={
        SlidingUnderlineTabs(if(store.demo)listOf("原路退款","换人接力","投诉") else listOf("原路退款","全部订单","换人接力","投诉"),tab,{store.m2Tab=it})
    }) {
        val rows=state.data.rows()
        if(rows.isEmpty()) item { Caption("暂无记录") }
        items(rows,key={it.str("refundId").ifBlank { it.str("requestId").ifBlank { it.str("orderId") } }}) { row ->
            SurfaceCard {
                val id=row.str("orderId")
                Heading(row.str("title").ifBlank{"订单 "+id})
                if(row.str("title").isNotEmpty()) Caption("订单 "+id)
                val status=row.str("status")
                when(tab) {
                    "原路退款" -> {
                        val first=status in listOf("WAIT_CS_REVIEW","PENDING_FIRST")
                        val last=status in listOf("WAIT_MANAGER_APPROVE","PENDING_FINAL")
                        val label=when {
                            first -> "待初审"
                            last -> "待异人终审"
                            status=="REJECTED" -> "已驳回"
                            status=="SUCCEEDED" -> "已原路退回"
                            else -> status
                        }
                        Caption(label+" · ¥"+row.num("amountCents").toYuan()+" · "+row.str("reason"))
                        var responsible:Long?=null
                        var note:String?=null
                        var entered=false
                        val rule=row.str("recoveryRule")
                        val team=rule=="TEAM_CONFIRMED"
                        val recovery=when(rule) {
                            "SOLO_AUTO" -> "单人履约：退款成功后按本次退款比例自动冲回达人收益，余额不足部分记为追偿欠款。"
                            "TEAM_CONFIRMED" -> "团队或接力：仅在初审、终审独立确认同一责任人后，才冲回该达人对应收益。责任未明不影响原路退款。"
                            else -> "尚未计入达人收益，本次不扣回已结算收益。"
                        }
                        if(!store.demo && (first || last)) {
                            Caption(recovery)
                            if(row.str("participants").isNotBlank()) Caption("履约人："+row.str("participants"))
                        }
                        if(first && team && row.str("participants").isNotBlank()) {
                            val raw=FormField("责任达人 ID · 责任未明时留空")
                            entered=raw.isNotBlank()
                            responsible=raw.toLongOrNull()
                            if(entered)note=FormField("责任认定依据")
                        }
                        if(last && team && row.num("responsiblePlayerId")>0) {
                            var confirmed by remember(row) { mutableStateOf(false) }
                            Caption("初审认定："+row.str("responsibleName")+" #"+row.str("responsiblePlayerId")+" · "+row.str("responsibilityReason"))
                            Toggle("独立复核并确认责任人",confirmed){confirmed=it}
                            if(confirmed) responsible=row.num("responsiblePlayerId")
                            else Caption("不确认责任时仍可原路退款，不向团队成员追偿。")
                        }
                        if(first || last) Options(listOf("驳回",if(first)"通过初审" else "通过终审")) { choice ->
                            val approve=choice!="驳回"
                            val step=if(first)"cs-review" else "approve-online"
                            if(approve && entered && (responsible==null || note.isNullOrBlank()))store.showToast("请核对责任达人与依据")
                            else store.showConfirm(choice+"？",when {
                                store.demo -> store.simulation
                                !approve -> "驳回这笔退款申请，不会出款。"
                                first -> "通过后还需要另一位授权员工终审，不会立即退款。"+recovery
                                else -> "微信原路退回 ¥"+row.num("amountCents").toYuan()+"，以渠道确认为准。"+
                                    if(!team) recovery else if(responsible==null)"未确认责任，不向团队成员追偿。"
                                    else "仅冲回 "+row.str("responsibleName")+" 对应的收益。"
                            },onConfirm={
                                state.send(path+"/"+row.str("refundId")+"/"+step,body("approve" to approve,"responsiblePlayerId" to responsible,"reason" to note),success="审核已提交"){store.reviews()}
                            })
                        }
                    }
                    "换人接力" -> {
                        Caption(row.str("kind")+" · "+row.str("reason"))
                        Caption("保留份额（基点）"+row.str("retainedBps")+" · 接手人 "+row.str("targetId").ifBlank{"待重派"})
                        val reason=FormField("审批意见")
                        Options(listOf("驳回","批准")) { option ->
                            store.showConfirm(option+"交接？","通过后按审核份额保留原有履约记录。",onConfirm={
                                state.send(path+"/"+row.str("requestId")+"/review",body("reason" to reason,"approve" to (option=="批准")))
                            })
                        }
                    }
                    "投诉" -> {
                        Caption(row.str("state")+" · "+row.str("reason"))
                        if(row.num("evidenceId")>0) MerchantEvidence(state,MERCHANT+path+"/"+id+"/evidence")
                        val reason=FormField("裁决说明")
                        val amount=FormField(if(store.demo)"模拟退回金额 · 不退留空" else "发起原路退款金额（元）· 不退款留空")
                        PrimaryButton("提交裁决",{
                            if(amount.isNotBlank() && amount.cents()==null)store.showToast("请检查退款金额")
                            else store.showConfirm("确认裁决？",if(amount.isBlank())"关闭投诉，不发起退款。" else if(store.demo)store.simulation else "关闭投诉并提交原路退款双审。",onConfirm={
                                state.send(path+"/"+id+"/resolve",body("reason" to reason,"refundCents" to amount.cents()))
                            })
                        })
                    }
                    else -> OrderActions(state,row)
                }
            }
        }
    }
}

@Composable
private fun OrderActions(state:MerchantData,row:JsonObject) {
    var candidates by remember { mutableStateOf<List<JsonObject>?>(null) }
    var adjust by remember { mutableStateOf(false) }
    val path="orders/"+row.str("orderId")
    Caption(row.str("status")+" · ¥"+row.num("amountCents").toYuan())
    if(row.str("status")=="WAIT_GRAB") {
        OutlineButton("查看空闲达人",{
            state.run { candidates=state.client.get(MERCHANT+path+"/eligible").rows() }
        },compact=true)
        if(candidates?.isEmpty()==true)Caption("暂无符合条件的空闲达人")
        candidates?.forEach { p ->
            SettingRowItem(p.str("name"),trailingText="指派",onClick={
                state.store.showConfirm("确认指派？",p.str("name")+" · "+row.str("title"),onConfirm={
                    state.send(path+"/assign",body("playerId" to p.num("playerId"))){ candidates=null }
                })
            })
        }
    }
    if(row.str("paidAt").isNotBlank()) {
        OutlineButton("补录或改判归属",{adjust=!adjust},compact=true)
        if(adjust) {
            val staff=FormField("客服员工 ID")
            val reason=FormField("改判原因 · 必填")
            PrimaryButton("确认改判",{
                state.store.showConfirm("确认冲正业绩？","原归属与净额变动将写入不可修改的审计流水。",onConfirm={
                    state.send(path+"/cs-attribution-override",body("staffId" to staff.toLongOrNull(),"reason" to reason)){adjust=false}
                })
            })
        }
    }
}

@Composable
fun MerchantCreateProxyOrderScreen(store:AppLiveStore,onBack:()->Unit) {
    val state=merchantData(store,"catalog")
    MerchantPage(state,"代客建单",onBack) {
        item {
            SurfaceCard {
                val boss=FormField("老板短 ID",store.activeCsBossId.substringBefore(':'))
                val products=state.data.rows("products").filter { it.flag("onSale") && it.str("purchaseMode")=="NORMAL" }.associateBy { it.num("productId") }
                val skus=state.data.rows("skus").filter { it.flag("approved") && it.flag("onSale") && it.num("productId") in products }
                var choice by remember { mutableLongStateOf(0L) }
                val selected=skus.find { it.num("skuId")==choice }
                if(skus.isEmpty()) Caption("暂无可销售的合规规格")
                skus.forEach { sku ->
                    val title=products[sku.num("productId")]?.str("title").orEmpty()
                    SettingRowItem(title+" · "+sku.str("name"),subtitle="¥"+sku.num("priceCents").toYuan(),
                        trailingText=if(sku==selected)"已选" else "选择",onClick={choice=sku.num("skuId")})
                }
                if(selected!=null) {
                    val quantity=FormField("数量","1").toIntOrNull()?.takeIf { it in 1..99 }
                    val total=(quantity?:0)*selected.num("priceCents")
                    var urgent by remember { mutableStateOf(false) }
                    Toggle("加急",urgent){urgent=it}
                    val product=products[selected.num("productId")]
                    val category=state.data.rows("categories").find { it.num("categoryId")==product?.num("categoryId") }
                    val fields=mutableMapOf<String,JsonElement>()
                    category?.str("orderFields")?.values()?.forEach { name ->
                        key(name,choice) {
                            val value=FormField(when(name){"REGION"->"游戏区服";"GAME_ID"->"游戏 ID";"TIER"->"段位";else->"备注"})
                            if(value.isNotBlank())fields[name]=JsonPrimitive(value)
                        }
                    }
                    PrimaryButton("创建待支付订单 · ¥"+total.toYuan(),{
                        if(quantity==null)store.showToast("请填写 1 至 99 的数量")
                        else store.showConfirm("为 "+boss+" 建单？","仅生成待支付订单，由老板本人确认支付。",onConfirm={
                            state.send("orders/proxy",body("bossShortId" to boss,"item" to body("skuId" to choice,"quantity" to quantity,
                                "fields" to JsonObject(fields),"urgent" to urgent,"expectedCents" to total)),success="已创建待支付订单"){onBack()}
                        })
                    })
                }
            }
        }
    }
}

@Composable
fun MerchantCsScreen(store:AppLiveStore,onNavigate:(String)->Unit) {
    val tab=store.m3Tab
    val periods=mapOf("日榜" to "DAY","周榜" to "WEEK","月榜" to "MONTH","全部" to "ALL")
    val state=merchantData(store,when(tab) {
        "业绩榜" -> "rankings/cs-performance?period="+(periods[store.m3PerfPeriod]?:"ALL")
        "5h 锁客" -> "cs-locks/my-active"
        else -> "conversations"
    })
    MerchantPage(state,"客服与业绩",tabs={
        SlidingUnderlineTabs(listOf("接待队列","5h 锁客","业绩榜"),tab,{store.m3Tab=it})
    }) {
        when(tab) {
            "业绩榜" -> {
                item { Options(periods.keys.toList(),store.m3PerfPeriod){store.m3PerfPeriod=it} }
                itemsIndexed(state.data.rows(),key={_,it->it.str("staffId")}) { index,row ->
                    SurfaceCard { SettingRowItem((index+1).toString()+"  "+row.str("name"),
                        subtitle="净单数 "+row.str("orders"),trailingText="¥"+row.num("netCents").toYuan(),showChevron=false) }
                }
            }
            "5h 锁客" -> {
                item {
                    SurfaceCard {
                        val id=FormField("老板短 ID")
                        var lookup by remember(id) { mutableStateOf<JsonElement?>(null) }
                        OutlineButton("查找",{
                            if(!id.matches(Regex("[0-9]{7,8}")))store.showToast("请填写 7 至 8 位数字")
                            else state.run { lookup=state.client.get(MERCHANT+"cs-locks/lookup-boss?bossShortId="+id) }
                        },compact=true)
                        lookup?.let { boss ->
                            Heading(boss.str("nickname"))
                            if(boss.num("cooldownSeconds")>0) Caption("未成交冷却中，剩余约 "+((boss.num("cooldownSeconds")+59)/60)+" 分钟")
                            else LockButton(state,id)
                        }
                    }
                }
                items(state.data.rows(),key={it.str("lockId")}) { lock ->
                    SurfaceCard {
                        Heading(lock.str("bossShortId")+" · 已成交 "+lock.str("orders")+" 单")
                        var remains by remember(lock){mutableLongStateOf(lock.num("remainingSeconds"))}
                        LaunchedEffect(lock) {
                            val end=android.os.SystemClock.elapsedRealtime()+remains*1000
                            while(remains>0) {
                                delay(1000)
                                remains=((end-android.os.SystemClock.elapsedRealtime())/1000).coerceAtLeast(0L)
                            }
                            state.reload()
                        }
                        Caption("剩余 %02d:%02d:%02d  ·  ¥%s".format(remains/3600,(remains/60)%60,remains%60,lock.num("netCents").toYuan()))
                    }
                }
            }
            else -> items(state.data.rows(),key={it.str("conversationId")}) { chat ->
                SurfaceCard {
                    Heading(chat.str("name")+" · "+chat.str("bossShortId"))
                    Caption(chat.str("preview"))
                    if(chat.flag("closed"))Caption("已结束") else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(chat.str("channel")=="PRESALE")LockButton(state,chat.str("bossShortId"))
                        PrimaryButton("接入",{
                            store.activeCsBossId=chat.str("bossShortId")+":"+chat.str("conversationId")+":"+chat.str("channel")
                            onNavigate(AppRoutes.M3_2)
                        },compact=true)
                    }
                }
            }
        }
        if(state.data.rows().isEmpty())item{Caption("暂无记录")}
    }
}

@Composable
private fun LockButton(state:MerchantData,boss:String) {
    OutlineButton("5h 锁客",{state.send("cs-locks",body("bossShortId" to boss),success="已锁定 5 小时")},compact=true)
}

@Composable
fun MerchantCsChatScreen(store:AppLiveStore,onBack:()->Unit,onNavigate:(String)->Unit) {
    val parts=store.activeCsBossId.split(':')
    val id=parts.getOrNull(1)?.toLongOrNull()
    if(id==null) {AppTopBar("请从接待队列选择会话",onBack=onBack);return}
    val path="conversations/"+id
    val state=merchantData(store,path+"/messages")
    var input by remember(id){ mutableStateOf("") }
    var messageId by remember(id){ mutableStateOf(java.util.UUID.randomUUID().toString()) }
    LaunchedEffect(state) {
        while(isActive) {delay(5000);if(!state.busy)state.reload()}
    }
    Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).imePadding()) {
        AppTopBar("老板 "+parts.first(),onBack=onBack,trailing={
            if(parts.last()=="PRESALE") LockButton(state,parts.first())
        })
        Options(listOf("代客建单","结束接待")) {
            if(it=="代客建单")onNavigate(AppRoutes.M2_NEW) else store.showConfirm("结束接待？","当前会话将不能继续发送消息。",onConfirm={
                state.send(path+"/close",success="已结束接待"){onBack()}
            })
        }
        if(state.error.isNotEmpty())Caption(state.error)
        val scroll=rememberLazyListState()
        val messages=state.data.rows()
        LaunchedEffect(messages.lastOrNull()?.num("messageId")) {if(messages.isNotEmpty())scroll.scrollToItem(messages.lastIndex)}
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll,contentPadding=PaddingValues(14.dp)) {
            items(messages,key={it.str("messageId")}) { msg ->
                Caption(if(msg.flag("mine"))"我" else "老板")
                if(msg.str("body").isNotEmpty()) Heading(msg.str("body"))
                if(msg.str("url").isNotEmpty()) MerchantEvidence(state,msg.str("url"))
                if(msg.num("productId")>0) Caption("商品 "+msg.str("productId"))
                if(msg.num("orderId")>0) Caption("订单 "+msg.str("orderId"))
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            SoftTextField(input,{input=it},"回复老板",Modifier.weight(1f))
            PrimaryButton("发送",{
                if(input.isNotBlank()) state.send(path+"/messages",body("body" to input.trim(),"clientMessageId" to messageId),success=""){
                    input="";messageId=java.util.UUID.randomUUID().toString()
                }
            },compact=true)
        }
    }
}
