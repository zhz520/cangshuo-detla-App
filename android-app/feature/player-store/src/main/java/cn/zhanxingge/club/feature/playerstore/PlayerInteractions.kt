package cn.zhanxingge.club.feature.playerstore

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal suspend fun AppLiveStore.request(block:suspend ()->Unit) {
    try { block() }
    catch (e:CancellationException) { throw e }
    catch (e:Exception) {
        showToast(if(e is Rejected) e.message ?: "请求失败" else "连接失败，请重试",ToastTone.WARN)
    }
}
internal fun JsonElement.values(key:String) =
    ((this as? JsonObject)?.get(key) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()

// Authenticated images do not share storefront bitmap caches across account switches.
@Composable
internal fun ServicePhoto(store:AppLiveStore,url:String,modifier:Modifier) {
    if(url.isBlank())return
    var expand by remember(url) { mutableStateOf(false) }
    val bitmap by produceState<ImageBitmap?>(null,store.api,url,expand) {
        try {
            value=withContext(Dispatchers.IO) {
                val data=store.api.media(url)
                val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                BitmapFactory.decodeByteArray(data,0,data.size,opts)
                val target=if(expand)1500 else 480
                opts.inJustDecodeBounds=false
                while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>target*2)
                    opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
                BitmapFactory.decodeByteArray(data,0,data.size,opts)?.asImageBitmap()
            }
        } catch(e:CancellationException){throw e} catch(_:Exception){value=null}
    }
    Box(modifier.clip(IosRoundedShape(9.dp)).clickable { expand=true },contentAlignment=Alignment.Center) {
        bitmap?.let { Image(it,"查看图片",Modifier.fillMaxSize()) } ?: Text("图片",color=AppColors.InkMuted)
    }
    if(expand) Dialog(onDismissRequest={expand=false}) {
        bitmap?.let { Image(it,"查看图片",Modifier.fillMaxWidth().clickable { expand=false }) }
            ?: Text("图片不可用",Modifier.background(AppColors.BgCanvas).padding(20.dp))
    }
}

@Composable
internal fun PhotoUpload(store:AppLiveStore,scopeName:String,label:String,done:(JsonElement)->Unit) {
    val resolver=LocalContext.current.contentResolver
    val scope=rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    val onDone by rememberUpdatedState(done)
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null && !working) scope.launch {
            working=true
            try {
                store.request {
                    val file=withContext(Dispatchers.IO) {
                        val mime=resolver.getType(uri).orEmpty()
                        if(mime !in setOf("image/jpeg","image/png"))throw Rejected(40000)
                        val bytes=resolver.openInputStream(uri)?.use { input ->
                            val out=java.io.ByteArrayOutputStream()
                            val buffer=ByteArray(16384)
                            while(true) {
                                val n=input.read(buffer)
                                if(n<0)break
                                if(out.size()+n>5242880)throw Rejected(41300)
                                out.write(buffer,0,n)
                            }
                            out.toByteArray()
                        } ?: throw Rejected(40000)
                        store.api.upload(bytes,mime,scope=scopeName)
                    }
                    onDone(file)
                }
            } finally {working=false}
        }
    }
    Text(if(working)"上传中…" else label,fontSize=14.sp,color=AppColors.VoiceBlue,
        modifier=Modifier.clickable(enabled=!working){picker.launch("image/*")}.padding(vertical=8.dp))
}

@Composable
internal fun PublishedReviews(store:AppLiveStore,kind:String,id:String) {
    var rows by remember(kind,id) { mutableStateOf<List<JsonObject>?>(null) }
    var count by remember(kind,id) { mutableIntStateOf(3) }
    LaunchedEffect(kind,id) {store.request { rows=store.api.get(API+"$kind/$id/reviews").rows() }}
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if(kind=="products") Text("服务评价",fontWeight=FontWeight.Bold,fontSize=15.sp)
        val entries=rows ?: return@Column
        if(entries.isEmpty()) Text("暂无评价",color=AppColors.InkMuted,fontSize=13.sp)
        entries.take(count).forEach { review ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(review.str("nickname"),fontSize=13.sp,color=AppColors.InkSecondary)
                Text("★".repeat(review.num("stars").toInt().coerceIn(1,5)),color=AppColors.Crimson)
            }
            if(review.values("tags").isNotEmpty()) Text(review.values("tags").joinToString(" · "),fontSize=12.sp,color=AppColors.VoiceBlue)
            if(review.str("body").isNotBlank()) Text(review.str("body"),fontSize=14.sp)
            if(review.values("photos").isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                review.values("photos").forEach { ServicePhoto(store,it,Modifier.size(76.dp)) }
            }
            HorizontalDivider(color=AppColors.DividerSubtle)
        }
        if(entries.size>count)Text("查看更多",color=AppColors.VoiceBlue,modifier=Modifier.clickable { count+=5 })
    }
}

internal class BasketForm(val lines:List<CheckoutDraft>) {
    val options=mutableStateMapOf<Long,JsonObject>()
    val fields=mutableStateMapOf<Long,Map<String,String>>()
    var coupons by mutableStateOf<List<JsonObject>>(emptyList())
    var coupon by mutableStateOf<Long?>(null)
    var quote by mutableStateOf<JsonElement?>(null)
    var submitting by mutableStateOf(false)
    var reload by mutableIntStateOf(0)
    private var request:JsonObject?=null
    private var key=UUID.randomUUID().toString()

    private fun input(c:CheckoutDraft,price:JsonElement?=null):JsonObject {
        val items=lines.mapIndexed { i,item ->
            val draft=if(i==0)c else item
            val values=fields[item.skuId].orEmpty()
            body("skuId" to item.skuId,"quantity" to item.qty,"fromCart" to item.cart,"urgent" to c.rush,
                "playerId" to draft.playerId,"addonIds" to JsonArray(item.extras.map { JsonPrimitive(it) }),
                "fields" to buildJsonObject {values.forEach { (key,value)->put(key,value.trim()) }},
                "expectedCents" to price?.child("prices")?.num(item.skuId.toString()))
        }
        return body("items" to JsonArray(items),"couponId" to coupon,"expectedCents" to price?.num("payAmountCents"))
    }
    suspend fun price(store:AppLiveStore,c:CheckoutDraft) {
        quote=null
        store.request { quote=store.api.write(API+"checkout/quote",input(c)) }
    }
    suspend fun submit(store:AppLiveStore,c:CheckoutDraft,done:()->Unit) {
        val priced=quote ?: return
        if(submitting)return
        for(line in lines) {
            val schema=options[line.skuId] ?: return store.showToast("请等待商品信息加载完成")
            if(schema.flag("required") && schema.values("fields").any { it!="NOTE" && fields[line.skuId]?.get(it).isNullOrBlank() })
                return store.showToast("请补全「${line.title}」的游戏信息")
        }
        val current=input(c,priced)
        if(request!=current){ request=current;key=UUID.randomUUID().toString() }
        submitting=true
        try {
            store.request {
                val result=store.api.write(API+"checkout/batch",current,key=key)
                val orders=result.values("orderIds")
                check(orders.size==lines.size && result.str("channel")==if(store.demo)"DEMO_SIMULATED" else "WECHAT_ISV_PS")
                currentCoroutineContext().ensureActive()
                check(result.num("payAmountCents") == priced.num("payAmountCents"))
                store.openCashier(PaymentTarget.checkout(store.api, orders.map { it.toLong() },
                    result.num("payAmountCents"), result.num("batchId").takeIf { orders.size > 1 }))
                store.loadCart();store.loadOrders()
                done()
            }
        } finally { submitting=false }
    }
}

@Composable
internal fun CheckoutFields(store:AppLiveStore,form:BasketForm,line:CheckoutDraft) {
    val scope=rememberCoroutineScope()
    LaunchedEffect(line.skuId,form.reload) {
        store.request { form.options[line.skuId]=store.api.get(API+"checkout/${line.skuId}").jsonObject }
    }
    val schema=form.options[line.skuId] ?: return
    val fields=schema.values("fields")
    if(fields.isEmpty())return
    val labels=mapOf("REGION" to "游戏大区","GAME_ID" to "游戏 ID","TIER" to "当前段位","NOTE" to "备注")
    val data=form.fields[line.skuId].orEmpty()
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(schema.str("game"),fontWeight=FontWeight.Bold)
            Text("填入游戏名片",color=AppColors.VoiceBlue,modifier=Modifier.clickable {
                scope.launch {
                    store.request {
                        val card=store.api.get(API+"game-cards").rows().firstOrNull { it.str("game")==schema.str("game") }
                        if(card==null)store.showToast("请先添加该游戏的名片")
                        else {
                            val fill=mapOf("GAME_ID" to card.str("nickname"),"REGION" to card.str("region"),"TIER" to card.str("tier"))
                            form.fields[line.skuId]=form.fields[line.skuId].orEmpty()+fill.filter { (key,v)->key in fields && v.isNotBlank() }
                        }
                    }
                }
            })
        }
        fields.forEach { field ->
            val title=labels[field].orEmpty()+if(field!="NOTE" && schema.flag("required"))" *" else ""
            SoftTextField(data[field].orEmpty(),{ value->
                form.fields[line.skuId]=data+(field to value.take(if(field=="NOTE")500 else 64))
            },title)
        }
    }
}

@Composable
internal fun CouponPicker(store:AppLiveStore,form:BasketForm) {
    val scope=rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(store) {store.request { form.coupons=store.api.get(API+"coupons").rows() }}
    SettingRowItem("本店优惠券",trailingText=form.coupons.find { it.num("couponId")==form.coupon }?.str("title")
        ?: if(form.coupons.isEmpty())"暂无可用" else "领取或选择",onClick={open=true})
    if(open)AppBottomSheet("本店优惠券 · 单项达标可用",onDismiss={open=false}) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SettingRowItem("不使用",onClick={form.coupon=null;form.quote=null;open=false})
            form.coupons.forEach { c->
                val id=c.num("couponId")
                SettingRowItem(c.str("title"),subtitle="满 ¥${c.num("thresholdCents").toYuan()} 减 ¥${c.num("discountCents").toYuan()}",
                    trailingText=if(c.flag("claimed"))"使用" else "领取",onClick={
                        scope.launch {
                            store.request {
                                if(!c.flag("claimed")) {
                                    store.api.write(API+"coupons/$id/claim")
                                    form.coupons=store.api.get(API+"coupons").rows()
                                }
                                form.quote=null;form.coupon=id;form.reload++;open=false
                            }
                        }
                    })
            }
        }
    }
}

@Composable
private fun OrderPaymentRecord(store: AppLiveStore, order: OrderItem, detail: JsonElement) {
    val history = remember(store.api, order.id, detail) {
        order.id.toLongOrNull()?.let { PaymentHistory.forDetail(store.api, it, detail) }
    } ?: return
    key(history) {
        val scope = rememberCoroutineScope()
        val life = LocalLifecycleOwner.current.lifecycle
        var checking by remember { mutableStateOf(false) }
        var note by remember { mutableStateOf<String?>(null) }
        val active = { life.currentState == Lifecycle.State.RESUMED && store.accountRole == AccountRole.PLAYER }
        SettingRowItem(
            title = if (checking) "正在查询支付记录…" else if (note == null) "查看支付记录" else "刷新支付记录",
            subtitle = note, showChevron = false, onClick = {
                if (!checking && active()) {
                    checking = true
                    note = null
                    scope.launch {
                        try {
                            val record = history.read(active)
                            val state = when (record.state) {
                                PaymentHistory.State.REVIEW -> "待平台复核，请勿重复支付"
                                PaymentHistory.State.PAID -> "原支付已确认"
                                PaymentHistory.State.UNPAID -> "原支付未完成"
                            }
                            val group = if (record.count > 1) "合并 ${record.count} 笔" else "原单"
                            note = "$state · $group ¥${record.originalCents.toYuan()}"
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { if (active()) note = "暂时无法核对，请重新查询" }
                        finally { checking = false }
                    }
                }
            })
    }
}

@Composable
internal fun ServiceSheet(store:AppLiveStore,order:OrderItem,onDismiss:()->Unit,onNavigate:(String)->Unit) {
    val path=API+(if(store.demo)"demo/" else "")+"orders/${order.id}"
    var refresh by remember { mutableIntStateOf(0) }
    var details by remember(store.api, order.id, refresh) { mutableStateOf<JsonElement?>(null) }
    var service by remember(order.id){mutableStateOf<JsonElement?>(null)}
    var step by remember {mutableStateOf("")}
    val scope=rememberCoroutineScope()
    var busy by remember {mutableStateOf(false)}
    var reason by remember(step) { mutableStateOf("") }
    var evidence by remember(step) { mutableStateOf<JsonElement?>(null) }
    var stars by remember {mutableIntStateOf(5)}
    var anonymous by remember { mutableStateOf(true) }
    val tags=remember { mutableStateListOf<String>() }
    val images=remember { mutableStateListOf<JsonElement>() }
    val key=remember(step){UUID.randomUUID().toString()}

    LaunchedEffect(store.api,order.id,refresh) {
        store.request {
            details=store.api.get(path)
            service=store.api.get("$path/service")
        }
    }
    fun submit(data:JsonObject) {
        if(busy)return
        val action=step
        busy=true
        scope.launch {
            try {
                store.request {
                    store.api.write("$path/$action",data,key=key)
                    store.loadOrders()
                    store.showToast("提交成功")
                    onDismiss()
                }
            } finally {busy=false}
        }
    }
    val title=when(step) { "reviews"->"评价本次服务";"complaints"->"投诉维权";"replace"->"申请换人";else->"订单详情" }
    AppBottomSheet(title,onDismiss={if(!busy)onDismiss()}) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(order.title+" · "+order.status,fontWeight=FontWeight.Bold)
            if(step.isNotEmpty()) Text("返回订单详情",color=AppColors.VoiceBlue,modifier=Modifier.clickable(enabled=!busy){step=""})
            when(step) {
                "reviews" -> {
                    SpringStarRating(rating=stars,onRatingChange={stars=it.coerceIn(1,5)},modifier=Modifier.fillMaxWidth())
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        listOf("技术好","沟通顺畅","准时","耐心","响应慢","有待改进").forEach { tag->
                            Text(if(tag in tags)"✓ $tag" else tag,color=if(tag in tags)AppColors.VoiceBlue else AppColors.InkSecondary,
                                modifier=Modifier.clickable {if(tag in tags)tags.remove(tag) else tags.add(tag)}.padding(vertical=6.dp))
                        }
                    }
                    SoftTextArea(reason,{reason=it.take(500)},"说说服务体验…",minHeight=88.dp)
                    if(images.size<6) PhotoUpload(store,"REVIEW","添加晒图（${images.size}/6）"){images.add(it)}
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        images.forEach { pic->
                            Column {
                                ServicePhoto(store,pic.str("url"),Modifier.size(72.dp))
                                Text("移除",fontSize=12.sp,modifier=Modifier.clickable {images.remove(pic)})
                            }
                        }
                    }
                    SettingRowItem("匿名评价",showChevron=false,trailingContent={PrecisionSwitch(anonymous,onCheckedChange={anonymous=it})})
                    PrimaryButton(if(busy)"正在提交…" else "提交 $stars 星评价",onClick={
                        submit(body("stars" to stars,"body" to reason,"anonymous" to anonymous,
                            "tags" to JsonArray(tags.map { JsonPrimitive(it) }),
                            "mediaIds" to JsonArray(images.map { JsonPrimitive(it.num("mediaId")) })))
                    })
                }
                "complaints","replace" -> {
                    SoftTextArea(reason,{reason=it.take(500)},"请填写原因",minHeight=90.dp)
                    if(step=="complaints") {
                        PhotoUpload(store,"EVIDENCE",if(evidence==null)"上传私密证据" else "替换证据"){evidence=it}
                        evidence?.let { ServicePhoto(store,it.str("url"),Modifier.size(108.dp)) }
                    }
                    PrimaryButton(if(busy)"正在提交…" else "提交申请",onClick={
                        if(reason.isBlank())store.showToast("请填写原因")
                        else submit(body("reason" to reason,"evidenceMediaId" to evidence?.num("mediaId")))
                    })
                }
                else -> {
                    Text("订单号  ${order.id}",color=AppColors.InkMuted,fontSize=12.sp)
                    if (!store.demo && store.accountRole == AccountRole.PLAYER) {
                        details?.let { OrderPaymentRecord(store, order, it) }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text("服务进度",fontWeight=FontWeight.Bold)
                        Text("刷新",color=AppColors.VoiceBlue,modifier=Modifier.clickable { refresh++ })
                    }
                    val events=details?.rows("progress").orEmpty()
                    if(details!=null && events.isEmpty()) Text("暂无进度记录",fontSize=14.sp,color=AppColors.InkMuted)
                    val names=mapOf("WAIT_PAY" to "已下单","WAIT_GRAB" to "等待接单","SERVING" to "已接单",
                        "WAIT_ACCEPT" to "等待验收","COMPLETED" to "已验收","CANCELLED" to "已取消","PROGRESS" to "服务进度",
                        "COMPLETE" to "提交验收","PENDING_FIRST" to "退款申请","PENDING_FINAL" to "退款复核",
                        "RETURNED" to "已退回","REJECTED" to "申请驳回")
                    events.forEach { e ->
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text("●",color=AppColors.VoiceBlue,fontSize=11.sp)
                            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Text((names[e.str("type")] ?: e.str("type"))+"  "+e.str("createdAt").take(16).replace("T"," "),fontSize=13.sp,color=AppColors.InkSecondary)
                                if(e.str("detail").isNotBlank()) Text(e.str("detail"),fontSize=14.sp)
                                ServicePhoto(store,e.str("imageUrl"),Modifier.fillMaxWidth().height(148.dp))
                            }
                        }
                    }
                    service?.let { state->
                        if(state.str("status")=="SERVING") {
                            if(state.child("replacement").isNotEmpty()) Text("换人申请审核中")
                            else SettingRowItem("申请换人",onClick={ step="replace" })
                        }
                        if(state.str("status")=="COMPLETED") {
                            if(state.flag("reviewed")) Text("已评价")
                            else SettingRowItem("评价本次服务",onClick={step="reviews"})
                        }
                        if(state.str("paidAt").isNotBlank()) {
                            val complaint=state.child("complaint")
                            if(complaint.isEmpty()) SettingRowItem("投诉维权",onClick={step="complaints"})
                            else Text("投诉"+when(complaint.str("state")){"CLOSED"->"已结案";"APPEALED"->"申诉中";else->"处理中"})
                        }
                    }
                    SettingRowItem("订单协同群",onClick={
                        store.chatTarget=ChatTarget.Order(order.id.toLong())
                        onDismiss();onNavigate(AppRoutes.P22)
                    })
                    OutlineButton("联系售后",modifier=Modifier.fillMaxWidth(),onClick={
                        store.chatTarget=ChatTarget.Aftersale;store.contactCard="orderId" to order.id.toLong()
                        onDismiss();onNavigate(AppRoutes.P22)
                    })
                }
            }
        }
    }
}

internal class Room(private val store:AppLiveStore,private val target:ChatTarget?) {
    var id by mutableStateOf("")
    val name = target?.title ?: "会话"
    var info by mutableStateOf<JsonElement?>(null)
    var issue by mutableStateOf("")
    var revision by mutableIntStateOf(0)
    var working by mutableStateOf(false)
    val messages=mutableStateListOf<JsonObject>()
    private val base=API+"conversations"
    private val key=UUID.randomUUID().toString()
    val group get()=info?.str("channel")=="ORDER"
    val service get()=info?.str("channel") in listOf("PRESALE","AFTERSALE")
    val closed get()=info?.flag("closed")==true
    private val path get()="$base/$id"
    suspend fun connect() {
        issue=""
        try {
            if(target==null) {
                issue="会话不可用，请从消息列表进入"
                return
            }
            id=store.api.openConversation(target,key).toString()
        } catch(e:CancellationException){throw e}
          catch(e:Exception){issue=if(e is Rejected && e.code==50300)"当前没有在线客服" else "暂时无法进入会话"}
    }
    private suspend fun authorized(work:suspend ()->Unit) {
        store.request {
            try { work() }
            catch(e:Rejected) {
                if(e.code !in setOf(40100,40301,40302,40400)) throw e
                messages.clear()
                info=null
                id=""
                issue="你已不在当前会话中"
                store.inbox()
            }
        }
    }
    suspend fun update() {
        if(id.isBlank())return
        authorized {
            info=store.api.get(path)
            val before=messages.lastOrNull()?.num("messageId") ?: 0L
            var cursor=before
            do {
                val batch=store.api.get("$path/messages?after=$cursor").rows()
                if(batch.isNotEmpty()){
                    cursor=batch.last().num("messageId")
                    messages.addAll(batch)
                }
            } while(batch.size==100)
            if(cursor>0 && (cursor>before || store.recentChats.any {it.id==id && it.unreadCount>0})) {
                store.api.write("$path/read",body("messageId" to cursor),key="read-$id-$cursor")
                store.inbox()
            }
        }
    }
    suspend fun act(step:String,data:JsonObject=body(),done:()->Unit={}) {
        if(id.isBlank() || working)return
        working=true
        try {
            authorized {
                val message=if(step=="messages") JsonObject(data+("clientMessageId" to JsonPrimitive(UUID.randomUUID().toString()))) else data
                store.api.write("$path/$step",message)
                done()
                revision++;store.inbox()
            }
        } finally {working=false}
    }
}

@Composable
internal fun RoomCards(store:AppLiveStore,room:Room,close:()->Unit) {
    val scope=rememberCoroutineScope()
    AppBottomSheet("发送卡片",onDismiss=close) {
        LazyColumn {
            if(room.service) {
                item {Text("我的订单",fontWeight=FontWeight.Bold)}
                items(store.orders,key={"order"+it.id}) { order->
                    SettingRowItem(order.title,subtitle="${order.status} · ${order.id}",onClick={
                        scope.launch { room.act("messages",body("orderId" to order.id.toLong()),close) }
                    })
                }
            }
            item { Text("本店商品",fontWeight=FontWeight.Bold) }
            items(store.services,key={"product"+it.id}) { p->
                SettingRowItem(p.title,subtitle="¥${p.price.toYuan()}",onClick={
                    scope.launch {room.act("messages",body("productId" to p.id.toLong()),close)}
                })
            }
        }
    }
}
