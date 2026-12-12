package cn.zhanxingge.club.feature.merchantworkbench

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
fun Workspace.MerchantDesk() {
    Load(MERCHANT+"me") { me ->
        val grants = me.jsonObject.getValue("permissions").jsonArray.map { it.jsonPrimitive.content }.toSet()
        when (page.route) {
            "work" -> {
                val working = me.str("status") == "ON_DUTY"
                DeskHeader(me.str("name"),me.str("status").status(),"已授权 "+grants.size+" 项权限",Client3DIconType.CLUB)
                Row {
                    if ("staff.duty" in grants) Action(if (working) "下班" else "上班") {
                        send(MERCHANT+"staff/me/duty-status",body("status" to if (working) "OFF_DUTY" else "ON_DUTY"),"PUT")
                    }
                }
                val menu = listOf(
                    Triple("orders.read","orders","订单管理"),Triple("orders.read","refunds","退款审核"),
                    Triple("cs.lock","cs","客服锁客"),Triple("cs.rank","performance","客服业绩"),
                    Triple("withdraw.approve","withdraws","提现审批"),Triple("catalog.read","catalog","商品与内容"),
                    Triple("dispatch.write","policy","派单策略"),Triple("rbac.manage","staff","员工与角色"))
                Heading("常用功能")
                val icons = listOf(Client3DIconType.ORDER,Client3DIconType.AFTERSALE,Client3DIconType.MSG_CS,
                    Client3DIconType.RANK,Client3DIconType.SHIELD,Client3DIconType.PRICING_TAG,
                    Client3DIconType.BELL,Client3DIconType.SETTINGS)
                menu.zip(icons).filter { it.first.first in grants }.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { (item,icon) ->
                            SurfaceCard(Modifier.weight(1f),accentTint = Color(0xFF5FA9CB),
                                onClick = { open(item.second,item.third) }) {
                                Client3DIcon(icon,30.dp)
                                Heading(item.third)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            "orders" -> Load(MERCHANT+"orders") { list -> Rows(list.rows()) { Panel { OrderSummary(it) } } }
            "refunds","withdraws" -> Reviews(me,grants)
            "cs" -> Locks()
            "performance" -> {
                var period by remember { mutableStateOf("ALL") }
                Actions {
                    mapOf("DAY" to "今天","WEEK" to "本周","MONTH" to "本月","ALL" to "全部").forEach { (id,title) ->
                        FilterChip(period == id,{ period = id },{ Text(title) })
                    }
                }
                Load(MERCHANT+"rankings/cs-performance?period=$period") { list ->
                    Rows(list.rows()) { v -> Panel {
                        Heading(v.str("name"))
                        Text(v.num("orders").toString()+" 单 · 净业绩 "+v.num("netCents").yuan())
                    } }
                }
            }
            "policy" -> Policy()
            "staff","role","employee" -> Staff(grants)
            "catalog","editor" -> CatalogAdmin("catalog.write" in grants)
        }
    }
}

@Composable
private fun Workspace.Reviews(me: JsonElement, grants: Set<String>) {
    val refund = page.route == "refunds"
    val path = MERCHANT + page.route
    Load(path) { list ->
        Rows(list.rows()) { row ->
            val state = row.str("status")
            val action = when {
                refund && state == "WAIT_CS_REVIEW" && "refund.review" in grants -> "cs-review"
                refund && state == "WAIT_MANAGER_APPROVE" && "refund.approve" in grants &&
                    row.num("reviewerId") != me.num("staffId") -> "approve-online"
                !refund && state == "PENDING_AUDIT" -> "approve"
                else -> null
            }
            val id = row.num(if (refund) "refundId" else "withdrawId")
            Panel {
                Heading(row.num("amountCents").yuan()+" · "+state.status())
                Note(if (refund) "订单 "+row.num("orderId") else "达人 "+row.num("playerId"))
                Text(row.str("reason"))
                if (action != null) Actions {
                    val pass = when (action) {
                        "cs-review" -> "初审通过"
                        "approve-online" -> "终审并原路退款"
                        else -> "批准自动提现"
                    }
                    Confirm(pass,"确认"+pass+" "+row.num("amountCents").yuan()+"？") {
                        send("$path/$id/$action",body("approve" to true))
                    }
                    Confirm("驳回","确认驳回该申请？") { send("$path/$id/$action",body("approve" to false)) }
                }
            }
        }
    }
}

@Composable
private fun Workspace.Locks() {
    val path = MERCHANT+"cs-locks"
    var shortId by remember { mutableStateOf("") }
    var boss by remember { mutableStateOf<JsonElement?>(null) }
    Panel {
        Field("老板短 ID",shortId) { shortId = it.filter(Char::isDigit).take(8); boss = null }
        Action("查询",shortId.length in 7..8 && !busy) {
            perform { boss = api.get("$path/lookup-boss?bossShortId=$shortId") }
        }
        boss?.takeIf { it.str("bossShortId") == shortId }?.let { person ->
            Confirm("锁定 "+person.str("nickname"),"锁定该客户 5 小时？") {
                send(path,body("bossShortId" to shortId)) { shortId = ""; boss = null; refresh() }
            }
        }
    }
    Heading("当前锁客")
    Load("$path/my-active") { list ->
        Rows(list.rows()) { v ->
            Panel {
                Text("ID "+v.str("bossShortId")+" · 剩余 "+v.num("remainingSeconds")/60+" 分钟")
                Note(v.num("orders").toString()+" 单 · "+v.num("netCents").yuan())
            }
        }
    }
}

private fun ids(text: String) = JsonArray(text.split(',', '，').mapNotNull { it.trim().toLongOrNull() }.map { JsonPrimitive(it) })

@Composable
private fun Workspace.Policy() {
    val path = MERCHANT+"dispatch-push-policy"
    Load(path) { p ->
        var tiered by remember { mutableStateOf(p.str("mode") == "TIERED_PRIORITY") }
        var tiers by remember { mutableStateOf(p.str("tiers").trim('[',']')) }
        var seconds by remember { mutableStateOf(p.str("escalateSeconds")) }
        var amount by remember { mutableStateOf(p.num("highValueCents").yuan().removePrefix("¥")) }
        var text by remember { mutableStateOf(p.str("voiceTemplate")) }
        var urgent by remember { mutableStateOf(p.flag("urgent")) }
        var high by remember { mutableStateOf(p.flag("highValue")) }
        Panel {
            Toggle("阶梯派单",tiered) { tiered = it }
            if (tiered) Field("优先层级，逗号分隔",tiers) { tiers = it }
            Field("升级等待秒数",seconds) { seconds = it }
            Toggle("加急提醒",urgent) { urgent = it }
            Toggle("高价提醒",high) { high = it }
            Field("高价门槛（元）",amount) { amount = it }
            Field("语音模板",text) { text = it }
            Action("保存",amount.cents() != null && !busy) {
                send(path,body("mode" to if (tiered) "TIERED_PRIORITY" else "ALL_INSTANT",
                    "tiers" to ids(tiers),"highValueCents" to amount.cents(),"escalateSeconds" to seconds.toIntOrNull(),
                    "urgent" to urgent,"highValue" to high,"voiceTemplate" to text),"PUT") { back() }
            }
        }
    }
}

@Composable
private fun Workspace.Staff(grants: Set<String>) {
    val path = MERCHANT+"staff"
    val roles = MERCHANT+"rbac/roles"
    when (page.route) {
        "staff" -> {
            Actions {
                Link("新增员工") { open("employee","新增员工") }
                Link("新增角色") { open("role","新增角色") }
            }
            Load(roles) { list -> Rows(list.rows()) { v ->
                Panel({ open("role","修改角色",v) }) { Heading(v.str("name")); Note(v.str("permissions")) }
            } }
            Heading("员工")
            Load(path) { list -> Rows(list.rows()) { v ->
                Panel {
                    Text(v.str("name")+" · "+v.str("status").status()+" · "+v.str("dutyStatus").status())
                    if (v.str("status") == "ACTIVE") Actions {
                        Link("分配角色") { open("employee","分配角色",v) }
                        Confirm("停用","停用该员工？") { send(path+"/"+v.num("staffId"),method = "DELETE") }
                    }
                }
            } }
        }
        "role" -> {
            var name by remember { mutableStateOf(args.str("name")) }
            var selected by remember { mutableStateOf(args.str("permissions").takeIf { it.isNotBlank() }
                ?.let { Json.parseToJsonElement(it).jsonArray.map { x -> x.jsonPrimitive.content }.toSet() } ?: emptySet()) }
            val id = args.num("roleId")
            Panel {
                Field("角色名",name) { name = it }
                grants.forEach { permission ->
                    Toggle(permission,permission in selected) { selected = if (it) selected + permission else selected - permission }
                }
                Action("保存",!busy && name.isNotBlank() && selected.isNotEmpty()) {
                    val data = body("name" to name,"permissions" to JsonArray(selected.map { JsonPrimitive(it) }))
                    send(if (id == 0L) roles else "$roles/$id",data,if (id == 0L) "POST" else "PUT") { back() }
                }
            }
        }
        "employee" -> {
            val id = args.num("staffId")
            var name by remember { mutableStateOf("") }
            var shortId by remember { mutableStateOf("") }
            var selected by remember { mutableStateOf(args.str("roleIds").split(',').mapNotNull { it.toLongOrNull() }.toSet()) }
            Panel {
                if (id == 0L) {
                    Field("老板短 ID",shortId) { shortId = it }
                    Field("员工姓名",name) { name = it }
                }
                Load(roles) { data -> data.rows().forEach { row ->
                    val rid = row.num("roleId")
                    Toggle(row.str("name"),rid in selected) { selected = if (it) selected + rid else selected - rid }
                } }
                Action("保存",!busy && selected.isNotEmpty()) {
                    val roleIds = JsonArray(selected.map { JsonPrimitive(it) })
                    if (id == 0L) send(path,body("name" to name,"bossShortId" to shortId,"roleIds" to roleIds)) { back() }
                    else send("$path/$id/roles",body("roleIds" to roleIds),"PUT") { back() }
                }
            }
        }
    }
}
