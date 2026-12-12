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


@Composable
fun Workspace.Trade() {
    when (page.route) {
        "product" -> Load(STORE+"products/"+args.num("productId")) { product ->
            Panel {
                Photo(product.str("imageUrl"),product.str("title"),Modifier.fillMaxWidth().height(180.dp))
                Heading(product.str("title"))
                Text(product.str("description"))
                Note(product.str("game")+" · "+product.str("platform"))
            }
            var count by remember { mutableIntStateOf(1) }
            var urgent by remember { mutableStateOf(false) }
            Actions {
                Link("−") { count = maxOf(1,count - 1) }
                Text(count.toString())
                Link("+") { count = minOf(99,count + 1) }
                FilterChip(urgent,{ urgent = !urgent },{ Text("加急") })
            }
            Rows(product.rows("skus")) { sku ->
                val id = sku.num("skuId")
                Panel {
                    Heading(sku.str("name")+" · "+sku.num("priceCents").yuan()+"/"+sku.str("unit"))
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
            Rows(list.rows()) { item ->
                val id = item.num("skuId")
                val qty = item.num("quantity")
                Panel {
                    Heading(item.str("title")+" · "+item.str("name"))
                    Text((item.num("priceCents")*qty).yuan())
                    Actions {
                        if (qty > 1) Link("−") { send(API+"cart/$id",body("quantity" to qty-1),"PUT") }
                        Text(qty.toString())
                        if (qty < 99) Link("+") { send(API+"cart/$id",body("quantity" to qty+1),"PUT") }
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
            Rows(result.rows()) { v -> Panel({ open("order","订单详情",v) }) { OrderSummary(v) } }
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
        Text("应付 "+q.num("payAmountCents").yuan(),fontWeight = FontWeight.Bold)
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
            Heading(attempt.num("amountCents").yuan())
            Text(attempt.str("attemptState").status())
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
