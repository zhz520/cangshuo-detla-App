package cn.zhanxingge.club.feature.boosterworkbench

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
fun Workspace.BoosterDesk() {
    Load(BOOSTER+"me") { me ->
        val working = me.str("status") == "ON_DUTY"
        Panel {
            Heading(me.str("name")+" · "+me.str("status").status())
            Text("可提现 "+me.num("availableCents").yuan()+" · 冻结 "+me.num("frozenCents").yuan())
            if (me.num("recoveryCents") > 0) Note("待追回 "+me.num("recoveryCents").yuan())
            Actions {
                Action(if (working) "下班" else "上班") {
                    send(BOOSTER+"duty-status",body("status" to if (working) "OFF_DUTY" else "ON_DUTY"),"PUT")
                }
                Link("提现") { open("withdraw","申请提现") }
            }
        }
    }
    when (page.route) {
        "withdraw" -> {
            var amount by remember { mutableStateOf("") }
            Panel {
                Field("金额（元）",amount) { amount = it }
                if ((amount.cents() ?: 0) > 0) Confirm("申请提现","确认申请提现 "+amount.cents()!!.yuan()+"？") {
                    send(BOOSTER+"withdraws",body("amountCents" to amount.cents())) { amount = ""; refresh() }
                }
            }
            Load(BOOSTER+"withdraws") { data ->
                Rows(data.rows()) { w -> Panel { Text(w.num("amountCents").yuan()+" · "+w.str("status").status()); Note(w.str("createdAt")) } }
            }
        }
        else -> {
            var hall by remember { mutableStateOf(true) }
            Actions {
                FilterChip(hall,{ hall = true },{ Text("抢单大厅") })
                FilterChip(!hall,{ hall = false },{ Text("我的订单") })
            }
            Load(BOOSTER+if (hall) "hall/orders" else "orders") { list ->
                Rows(list.rows()) { v ->
                    val id = v.num("orderId")
                    Panel {
                        OrderSummary(v)
                        if (hall) Action(if (v.flag("urgent")) "接加急单" else "抢单",!busy) {
                            send(BOOSTER+"hall/orders/$id/grab") { hall = false; refresh() }
                        }
                        else if (v.str("status") == "SERVING") {
                            var detail by remember { mutableStateOf("") }
                            Field("履约记录",detail) { detail = it }
                            Actions {
                                Action("上报进度",detail.isNotBlank() && !busy) {
                                    send(BOOSTER+"orders/$id/progress",body("detail" to detail)) { detail = ""; refresh() }
                                }
                                if (detail.isNotBlank()) Confirm("提交验收","确认已完成服务？") {
                                    send(BOOSTER+"orders/$id/complete",body("detail" to detail))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
