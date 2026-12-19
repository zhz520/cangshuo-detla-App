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
    var expand by remember(store.api, url) { mutableStateOf(false) }
    val bitmap by produceState<ImageBitmap?>(null,store.api,url,expand) {
        value = null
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
    var revision by remember(store, kind, id) { mutableIntStateOf(0) }
    var rows by remember(store, kind, id, revision) { mutableStateOf<List<JsonObject>?>(null) }
    var failed by remember(store, kind, id, revision) { mutableStateOf(false) }
    var filter by remember(store, kind, id) { mutableStateOf("全部") }
    var count by remember(store, kind, id, filter) { mutableIntStateOf(3) }
    LaunchedEffect(store, kind, id, revision) {
        store.request {
            val data = store.api.get(API + "$kind/$id/reviews")
            ensureActive()
            if (data !is JsonArray || !store.api.policyActive) throw Rejected(50000)
            rows = data.rows()
        }
        failed = rows == null
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val entries = rows
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (kind == "products") "服务评价" else "玩家评价", fontWeight = FontWeight.Bold,
                fontSize = 16.sp, color = AppColors.InkPrimary, modifier = Modifier.weight(1f))
            if (!entries.isNullOrEmpty()) Text("最近 ${entries.size} 条", color = AppColors.InkMuted, fontSize = 13.sp)
        }
        if (entries == null) {
            if (failed) EmptyResult("评价加载失败", action = "重试") { revision++ }
            else InlineRegionSkeleton(count = 1)
            return@Column
        }
        if (entries.isEmpty()) {
            Text("暂无公开评价", color = AppColors.InkMuted, fontSize = 14.sp)
            return@Column
        }
        val choices = remember(entries) {
            buildList {
                add("全部")
                if (entries.any { it.values("photos").isNotEmpty() }) add("有图")
                if (entries.any { it.num("stars") == 5L }) add("五星")
                if (entries.any { it.num("stars") in 1L..3L }) add("三星及以下")
            }
        }
        if (choices.size > 1) ChoiceStrip(choices, filter) { filter = it }
        val filtered = entries.filter {
            when (filter) {
                "有图" -> it.values("photos").isNotEmpty()
                "五星" -> it.num("stars") == 5L
                "三星及以下" -> it.num("stars") in 1L..3L
                else -> true
            }
        }
        filtered.take(count).forEach { review ->
            key(review) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(review.str("nickname"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        color = AppColors.InkPrimary, modifier = Modifier.weight(1f))
                    Text("★".repeat(review.num("stars").toInt().coerceIn(0, 5)), fontSize = 13.sp, color = AppColors.GoldText)
                    Text(review.str("publishedAt").take(10), fontSize = 12.sp, color = AppColors.InkMuted,
                        modifier = Modifier.padding(start = 10.dp))
                }
                val tags = review.values("tags")
                if (tags.isNotEmpty()) Text(tags.joinToString(" · "), fontSize = 13.sp, color = AppColors.VoiceBlue)
                if (review.str("body").isNotBlank()) Text(review.str("body"), fontSize = 14.sp, lineHeight = 21.sp, color = AppColors.InkPrimary)
                val photos = review.values("photos")
                if (photos.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    photos.forEach { ServicePhoto(store, it, Modifier.size(84.dp)) }
                }
                HorizontalDivider(color = AppColors.DividerSubtle)
            }
        }
        if (filtered.size > 3) Text(if (filtered.size > count) "查看更多评价（${filtered.size - count}）" else "收起评价",
            color = AppColors.VoiceBlue, fontSize = 14.sp,
            modifier = Modifier.clickable { count = if (filtered.size > count) count + 5 else 3 }.padding(vertical = 8.dp))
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

private fun progressLabel(type: String): String = when (type) {
    "WAIT_PAY" -> "待支付"
    "WAIT_GRAB" -> "等待接单"
    "SERVING" -> "服务中"
    "WAIT_ACCEPT", "WAIT_CONFIRM", "COMPLETE" -> "等待验收"
    "COMPLETED" -> "已完成"
    "AUTO_ACCEPT" -> "自动验收"
    "PROGRESS" -> "服务进度"
    "REPLACED" -> "换人处理"
    "CANCELLED" -> "已取消"
    "REFUNDED" -> "已退款"
    "WAIT_CS_REVIEW", "PENDING_FIRST" -> "退款待初审"
    "WAIT_MANAGER_APPROVE", "PENDING_FINAL" -> "退款待复核"
    "PROCESSING_ONLINE" -> "渠道退款中"
    "SUCCEEDED", "RETURNED" -> "已退回"
    "FAILED" -> "退款失败"
    "REJECTED" -> "退款已驳回"
    else -> type
}

@Composable
private fun OrderTimeline(store: AppLiveStore, snapshot: JsonElement) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(progressLabel(snapshot.str("status")), color = AppColors.VoiceBlue, fontWeight = FontWeight.Bold,
            fontSize = 17.sp, modifier = Modifier.weight(1f))
        Text("¥${snapshot.num("amountCents").toYuan()}", fontWeight = FontWeight.Bold, fontSize = 17.sp)
    }
    val refunds = snapshot.rows("refunds")
    if (refunds.isNotEmpty()) {
        Text(if (store.demo) "模拟退款记录" else "原路退款记录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        refunds.forEach { refund ->
            Row(Modifier.fillMaxWidth()) {
                Text(progressLabel(refund.str("status")), color = AppColors.InkSecondary,
                    modifier = Modifier.weight(1f), fontSize = 14.sp)
                Text("¥${refund.num("amountCents").toYuan()}", fontSize = 14.sp, color = AppColors.Crimson)
            }
        }
        HorizontalDivider(color = AppColors.DividerSubtle)
    }
    val events = snapshot.rows("progress")
    if (events.isEmpty() && snapshot.str("paidAt").isBlank())
        Text("暂无服务记录", fontSize = 14.sp, color = AppColors.InkMuted)
    Column {
        events.asReversed().forEachIndexed { index, event ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.width(12.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.size(10.dp).background(if (index == 0) AppColors.VoiceBlue else AppColors.BorderHairline,
                        androidx.compose.foundation.shape.CircleShape))
                    if (index < events.lastIndex) Box(Modifier.width(1.dp).weight(1f).background(AppColors.BorderHairline))
                }
                Column(Modifier.weight(1f).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(progressLabel(event.str("type")), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(event.str("createdAt").take(19).replace("T", " "), fontSize = 12.sp, color = AppColors.InkMuted)
                    if (event.str("detail").isNotBlank()) Text(event.str("detail"), fontSize = 14.sp, lineHeight = 21.sp)
                    ServicePhoto(store, event.str("imageUrl"), Modifier.fillMaxWidth().height(148.dp))
                }
            }
        }
    }
    val paid = snapshot.str("paidAt")
    if (paid.isNotBlank()) Text("支付时间  " + paid.take(19).replace("T", " "), fontSize = 13.sp, color = AppColors.InkSecondary)
}

@Composable
internal fun ServiceSheet(store:AppLiveStore,order:OrderItem,onDismiss:()->Unit,onNavigate:(String)->Unit) {
    val path=API+(if(store.demo)"demo/" else "")+"orders/${order.id}"
    var refresh by remember { mutableIntStateOf(0) }
    var details by remember(store.api, order.id, refresh) { mutableStateOf<JsonElement?>(null) }
    var service by remember(store.api, order.id, refresh) { mutableStateOf<JsonElement?>(null) }
    var loadFailed by remember(store.api, order.id, refresh) { mutableStateOf(false) }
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
            val snapshot = store.api.get(path)
            if (snapshot.str("orderId") != order.id) throw Rejected(40301)
            val state = store.api.get("$path/service")
            ensureActive()
            if (!store.api.policyActive || snapshot.str("status") != state.str("status")) throw Rejected(40907)
            details = snapshot
            service = state
        }
        loadFailed = details == null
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
            Text(order.title, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = AppColors.InkPrimary)
            if (order.sku.isNotBlank()) Text(order.sku, color = AppColors.InkSecondary, fontSize = 14.sp)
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
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text("订单号  ${order.orderNo.ifBlank { order.id }}", color = AppColors.InkMuted, fontSize = 13.sp)
                    }
                    if (store.demo) Text(store.simulation, color = AppColors.Crimson, fontSize = 13.sp)
                    val snapshot = details
                    if (snapshot == null) {
                        if (loadFailed) EmptyResult("订单信息未更新", action = "重新查询") { refresh++ }
                        else InlineRegionSkeleton(count = 2)
                        return@Column
                    }
                    if (!store.demo && store.accountRole == AccountRole.PLAYER) {
                        details?.let { OrderPaymentRecord(store, order, it) }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text("服务进度",fontWeight=FontWeight.Bold)
                        Text("刷新",color=AppColors.VoiceBlue,modifier=Modifier.clickable { refresh++ })
                    }
                    OrderTimeline(store, snapshot)
                    service?.let { state->
                        if(state.str("status")=="SERVING" && state.num("held") == 0L) {
                            if(state.child("replacement").isNotEmpty()) Text("换人申请审核中")
                            else SettingRowItem("申请换人",onClick={ step="replace" })
                        }
                        if(state.str("status")=="COMPLETED") {
                            if(state.flag("reviewed")) Text("已评价")
                            else if (state.str("paidAt").isNotBlank() && state.num("held") == 0L)
                                SettingRowItem("评价本次服务",onClick={step="reviews"})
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
    var syncing by mutableStateOf(false)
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
        syncing = true
        issue = ""
        try {
            syncMessages()
        } finally {
            if (currentCoroutineContext().isActive) syncing = false
        }
    }
    private suspend fun syncMessages() {
        var success = false
        authorized {
            val snapshot = store.api.get(path)
            currentCoroutineContext().ensureActive()
            if (snapshot.str("channel") !in setOf("ORDER", "DIRECT", "PRESALE", "AFTERSALE")) throw Rejected(40907)
            info = snapshot
            val before=messages.lastOrNull()?.num("messageId") ?: 0L
            var cursor=before
            do {
                val data = store.api.get("$path/messages?after=$cursor")
                currentCoroutineContext().ensureActive()
                if (data !is JsonArray || !store.api.policyActive) throw Rejected(40301)
                val batch = data.rows()
                if(batch.isNotEmpty()){
                    if (batch.first().num("messageId") <= cursor || batch.zipWithNext().any { (a, b) ->
                            a.num("messageId") >= b.num("messageId")
                        }) throw Rejected(40907)
                    cursor=batch.last().num("messageId")
                    messages.addAll(batch)
                }
            } while(batch.size==100)
            if(cursor>0 && (cursor>before || store.recentChats.any {it.id==id && it.unreadCount>0})) {
                store.api.write("$path/read",body("messageId" to cursor),key="read-$id-$cursor")
                store.inbox()
            }
            success = true
        }
        if (!success && issue.isBlank()) issue = "消息同步失败"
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
    var tab by remember(room) { mutableStateOf(if (room.service) "我的订单" else "本店商品") }
    var query by remember(room, tab) { mutableStateOf("") }
    val term = query.trim()
    val orders = store.orders.filter { it.title.contains(term, true) || it.orderNo.contains(term, true) || it.id.contains(term) }
    val products = store.services.filter { it.title.contains(term, true) || it.tag.contains(term, true) }
    LaunchedEffect(room) { if (room.service) store.loadOrders() }
    AppBottomSheet("发送卡片",onDismiss=close) {
        if (room.service) ChoiceStrip(listOf("我的订单", "本店商品"), tab) { tab = it }
        SearchPillField(query, { query = it.take(64) }, if (tab == "我的订单") "搜索订单号或商品" else "搜索商品或游戏", {},
            modifier = Modifier.padding(vertical = 8.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).imePadding()) {
            if (room.service && tab == "我的订单") {
                if (orders.isEmpty()) item {
                    when {
                        store.ordersLoading -> InlineRegionSkeleton(count = 2)
                        store.ordersFailed -> EmptyResult("订单加载失败", action = "重试") { store.loadOrders() }
                        else -> EmptyResult("暂无匹配订单")
                    }
                }
                items(orders,key={"order"+it.id}) { order->
                    SettingRowItem(order.title,subtitle="${order.status} · ${order.orderNo.ifBlank { order.id }}",onClick={
                        scope.launch { room.act("messages",body("orderId" to order.id.toLong()),close) }
                    })
                }
            } else {
                if (products.isEmpty()) item {
                    when {
                        store.catalogLoading -> InlineRegionSkeleton(count = 2)
                        store.catalogFailed -> EmptyResult("商品加载失败", action = "重试") { store.refreshCatalog() }
                        else -> EmptyResult("暂无匹配商品")
                    }
                }
                items(products,key={"product"+it.id}) { p->
                    SettingRowItem(p.title,subtitle="¥${p.price.toYuan()}",onClick={
                        scope.launch {room.act("messages",body("productId" to p.id.toLong()),close)}
                    })
                }
            }
        }
    }
}
