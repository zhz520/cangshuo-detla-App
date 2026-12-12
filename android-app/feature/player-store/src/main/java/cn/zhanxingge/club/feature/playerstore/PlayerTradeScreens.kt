package cn.zhanxingge.club.feature.playerstore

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
import cn.zhanxingge.club.core.designsystem.theme.*


@Composable
fun Workspace.Trade() {
    when (page.route) {
        "product" -> Load(STORE+"products/"+args.num("productId")) { product ->
            Photo(product.str("imageUrl"),product.str("title"),Modifier.fillMaxWidth().aspectRatio(1.65f))
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Text(product.str("title"),Modifier.weight(1f),fontSize = 23.sp,fontWeight = FontWeight.Black)
                Note("已售 "+product.num("salesCount")+" 单")
            }
            Actions { SoftTag(product.str("game")); SoftTag(product.str("platform")) }
            Text(product.str("description"),fontSize = 15.sp,lineHeight = 25.sp)
            if ("playerId" in args) SurfaceCard(accentTint = AppColors.FocusBlue) {
                Heading("指定达人 · "+args.str("playerName"))
                Note("指定加价 "+java.math.BigDecimal.valueOf(args.num("bps"),2).toPlainString()+"% · 结算页确认最终金额")
            }
            var count by remember { mutableIntStateOf(1) }
            var urgent by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Text("购买数量",Modifier.weight(1f),fontWeight = FontWeight.Bold)
                ElasticQuantityStepper(count,{ count = maxOf(1,count-1) },{ count = minOf(99,count+1) })
            }
            Toggle("加急",urgent) { urgent = it }
            Heading("选择规格")
            Rows(product.rows("skus")) { sku ->
                val id = sku.num("skuId")
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(sku.str("name"),Modifier.weight(1f),fontWeight = FontWeight.Bold)
                        Price(sku.num("priceCents").yuan()+"/"+sku.str("unit"))
                    }
                    Actions {
                        Action("立即下单") {
                            member {
                                open("quote","确认订单",body("skuId" to id,"quantity" to count,
                                    "urgent" to urgent,"playerId" to args["playerId"]))
                            }
                        }
                        if ("playerId" !in args) Link("加入购物车") { member {
                            perform {
                                val prior = api.get(API+"cart").rows().find { it.num("skuId") == id }?.num("quantity") ?: 0
                                submit(API+"cart/$id",body("quantity" to prior + count),"PUT")
                                open("cart","购物车")
                            }
                        } }
                    }
                }
            }
        }
        "cart" -> Load(API+"cart") { list ->
            val available = list.rows().filter { it.flag("available") }
            if (available.isNotEmpty()) SurfaceCard(accentTint = AppColors.Crimson) {
                Note("在售商品合计 · 按规格分别结算")
                Price(available.sumOf { it.num("priceCents") * it.num("quantity") }.yuan())
            }
            Rows(list.rows()) { item ->
                val id = item.num("skuId")
                val qty = item.num("quantity")
                Panel {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Photo(item.str("imageUrl"),item.str("title"),Modifier.size(82.dp))
                        Column(Modifier.weight(1f)) {
                            Heading(item.str("title"))
                            Note(item.str("name")+" × "+qty)
                            Price((item.num("priceCents")*qty).yuan())
                        }
                    }
                    Actions {
                        ElasticQuantityStepper(qty.toInt(),{
                            if (qty > 1) send(API+"cart/$id",body("quantity" to qty-1),"PUT")
                        },{
                            if (qty < 99) send(API+"cart/$id",body("quantity" to qty+1),"PUT")
                        })
                        Link("移除") { send(API+"cart/$id",method = "DELETE") }
                        if (item.flag("available")) Action("结算") {
                            open("quote","确认订单",body("skuId" to id,"quantity" to qty,"fromCart" to true))
                        } else Note("已下架")
                    }
                }
            }
        }
        "quote" -> Quote()
        "orders" -> Load(API+"orders") { result ->
            val filters = listOf("", "WAIT_PAY","WAIT_GRAB","SERVING","WAIT_CONFIRM","COMPLETED","REFUNDED","CANCELLED")
            val titles = filters.map { it.status().ifEmpty { "全部" } }
            var filter by remember { mutableStateOf(args.str("filter")) }
            SlidingUnderlineTabs(titles,filter.status().ifEmpty { "全部" },{ filter = filters[titles.indexOf(it)] })
            Rows(result.rows().filter { filter.isEmpty() || it.str("status") == filter }) { v -> Panel({ open("order","订单详情",v) }) { OrderSummary(v) } }
        }
        "order" -> Order()
        "payment" -> Payment()
        "refund" -> Load(API+"refunds/"+args.num("refundId")) { detail ->
            Panel {
                Heading(detail.num("amountCents").yuan()+" · "+detail.str("status").status())
                detail.rows("legs").forEach { leg ->
                    val name = when (leg.str("leg")) {
                        "CUSTOMER_REFUND" -> "原路退回"
                        "COMMISSION_RETURN" -> "退佣"
                        else -> "抵扣金退回"
                    }
                    Note(name+" "+leg.num("amountCents").yuan()+" · "+leg.str("state").status())
                }
            }
        }
    }
}

@Composable
private fun Workspace.Quote() {
    val input = JsonObject(args - "fromCart")
    var quote by remember { mutableStateOf<JsonElement?>(null) }
    LaunchedEffect(revision) {
        try { quote = api.write(API+"orders/quote",input) }
        catch (e: Exception) { failure(e) }
    }
    val q = quote
    if (q == null) {
        if (error.isBlank()) Shimmer(Modifier.fillMaxWidth().height(110.dp))
        else Link("重新报价") { refresh() }
        return
    }
    Panel {
        Heading(q.str("title"))
        Text(q.str("skuName")+" × "+q.num("quantity"))
        Note("单价 "+q.num("unitPriceCents").yuan())
        HorizontalDivider(color = AppColors.DividerSubtle)
        SettingRowItem("支付方式",trailingText = "微信支付",showChevron = false,
            leading = { Client3DIcon(Client3DIconType.SHIELD,22.dp) })
        Price("应付 "+q.num("payAmountCents").yuan())
        Action("提交订单",!busy) {
            perform {
                val order = submit(API+"orders",JsonObject(input + body("expectedCents" to q.num("payAmountCents"),
                    "fromCart" to args.flag("fromCart"))))
                back()
                open("order","订单详情",order.jsonObject)
            }
        }
    }
}

@Composable
private fun Workspace.Order() {
    val id = args.num("orderId")
    val path = API+"orders/$id"
    Load(path) { order ->
        Panel {
            OrderSummary(order)
            when (order.str("status")) {
                "WAIT_PAY" -> {
                    val attempt = order.child("attempt")
                    if (attempt.str("state") == "PENDING_CONFIRM") {
                        Action("查看支付状态") { open("payment","支付状态",attempt) }
                    } else {
                        Action("微信支付",!busy) {
                            send(API+"pay/prepay",body("orderId" to id)) { open("payment","支付状态",it.jsonObject) }
                        }
                        Confirm("取消订单","确认取消此订单？") { send("$path/cancel") }
                    }
                }
                "WAIT_CONFIRM" -> Confirm("验收","确认服务已完成并结算？") { send("$path/accept") }
            }
        }
        order.rows("progress").forEach { Panel { Text(it.str("detail")); Note(it.str("createdAt")) } }
        if (order.flag("refundable") && order.num("amountCents") > 0) {
            var amount by remember { mutableStateOf("") }
            var reason by remember { mutableStateOf("") }
            Panel {
                Heading("原路退款")
                Field("退款金额（元）",amount) { amount = it }
                Field("原因",reason) { reason = it }
                val cents = amount.cents()
                Action("提交申请",cents != null && cents in 1..order.num("amountCents") && reason.isNotBlank() && !busy) {
                    send("$path/refunds",body("amountCents" to cents,"reason" to reason)) {
                        amount = ""; reason = ""; refresh()
                    }
                }
            }
        }
        order.rows("refunds").forEach { r ->
            Link("退款 "+r.num("amountCents").yuan()+" · "+r.str("status").status()) { open("refund","退款进度",r) }
        }
    }
}

@Composable
private fun Workspace.Payment() {
    val id = args.str("paymentAttemptId")
    Load(API+"pay/attempts/$id") { attempt ->
        Panel {
            Column(Modifier.fillMaxWidth().padding(vertical = 18.dp),horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Client3DIcon(Client3DIconType.SHIELD,38.dp)
                Note("微信支付")
                Text(attempt.num("amountCents").yuan(),fontSize = 32.sp,fontWeight = FontWeight.Black)
                Text(attempt.str("attemptState").status())
            }
            if (attempt.str("attemptState") == "PENDING_CONFIRM") {
                LaunchedEffect(revision) { delay(attempt.num("nextPollAfterMs").coerceAtLeast(2000)); refresh() }
                if (local && attempt.flag("localConfirmation")) {
                    Confirm("本地联调确认","仅模拟支付，不扣款。确认继续？") {
                        send(API+"local/pay/$id/confirm",body("state" to "PAID_CONFIRMED","amountCents" to attempt.num("amountCents")))
                    }
                }
            }
            if (attempt.flag("canRetryPay")) Link("重新支付") {
                send(API+"pay/prepay",body("orderId" to attempt.num("orderId"))) {
                    back(); open("payment","支付状态",it.jsonObject)
                }
            }
            Link("返回订单") { back() }
        }
    }
}
