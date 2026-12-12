package cn.zhanxingge.club.core.designsystem.components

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
import cn.zhanxingge.club.core.network.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*

import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import java.util.UUID
import cn.zhanxingge.club.core.designsystem.theme.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip

data class Page(val route: String, val title: String, val args: JsonObject = body())

class Workspace(
    val api: ClubApi, val bootstrap: JsonElement, val local: Boolean, private val scope: CoroutineScope,
    val enter: (String?) -> Unit, val switch: (Long, Mode) -> Unit
) {
    private val stack = mutableStateListOf(Page("home", "首页"))
    val page get() = stack.last()
    val nested get() = stack.size > 1
    val args get() = page.args
    var error by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var refreshing by mutableStateOf(false)
    private val pending = mutableMapOf<Triple<String,String,JsonObject>,String>()
    fun clear() { error = "" }
    fun show(text: String) { error = text }
    fun refresh() { clear(); revision++ }
    fun back() { if (nested) stack.removeAt(stack.lastIndex); clear() }
    fun tab(route: String, title: String) {
        clear()
        stack.clear()
        stack.add(Page(route,title))
    }
    fun open(route: String, title: String, args: JsonObject = body()) {
        clear()
        stack.add(Page(route,title,args))
    }
    fun member(action: () -> Unit) {
        if (api.signedIn) action() else open("login","登录")
    }
    fun failure(e: Exception) {
        if (e is CancellationException) throw e
        if (e is Rejected && e.code == 40100 && api.signedIn) { enter(""); return }
        error = when (e) {
            is Rejected -> e.message.orEmpty()
            is IllegalArgumentException -> "请检查输入内容"
            else -> "连接失败，请重试或刷新确认状态"
        }
    }
    fun perform(task: suspend () -> Unit) {
        if (busy) return
        busy = true
        clear()
        scope.launch {
            try { task() } catch (e: Exception) { failure(e) } finally { busy = false }
        }
    }
    // 仅网络结果不明时保留原键，重试不会重复发起资金操作。
    suspend fun submit(path: String, data: JsonObject = body(), method: String = "POST"): JsonElement {
        val operation = Triple(path,method,data)
        val key = pending.getOrPut(operation) { UUID.randomUUID().toString() }
        return try {
            api.write(path,data,method,key).also { pending.remove(operation) }
        } catch (e: Rejected) {
            if (e.code < 50000) pending.remove(operation)
            throw e
        }
    }
    fun send(path: String, data: JsonObject = body(), method: String = "POST", then: (JsonElement) -> Unit = { refresh() }) {
        perform { then(submit(path,data,method)) }
    }
}

@Composable
fun Workspace.Load(path: String, content: @Composable (JsonElement) -> Unit) {
    var data by remember(api,path) { mutableStateOf<JsonElement?>(null) }
    var failed by remember(api,path) { mutableStateOf(false) }
    LaunchedEffect(api,path,revision) {
        failed = false
        refreshing = data != null
        try { data = api.get(path) }
        catch (e: Exception) {
            if (e is Rejected && e.code in setOf(40301,40302,40318)) data = null
            failed = true
            failure(e)
        }
        finally { refreshing = false }
    }
    val snapshot = data
    if (snapshot != null) content(snapshot)
    else if (failed) Link("重试") { refresh() }
    else repeat(3) { Shimmer(Modifier.fillMaxWidth().height(82.dp)) }
}

@Composable
fun Heading(title: String) {
    Text(title, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = AppColors.InkPrimary, modifier = Modifier.padding(top = 6.dp))
}

@Composable
fun Note(text: String) {
    if (text.isNotBlank()) Text(text,fontSize = 12.sp,lineHeight = 18.sp,color = AppColors.InkSecondary)
}

@Composable
fun Panel(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    SurfaceCard(Modifier.border(0.6.dp, AppColors.DividerSubtle, IosShapes.Card), onClick = onClick) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
    }
}

@Composable
fun DeskHeader(name: String, status: String, detail: String, icon: Client3DIconType) {
    Box(Modifier.fillMaxWidth().clip(IosShapes.Card)
        .background(Brush.linearGradient(listOf(Color(0xFF121725), Color(0xFF283A57), Color(0xFF23515B))))
        .padding(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(end = 58.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, fontSize = 23.sp, fontWeight = FontWeight.Black, color = Color.White)
            Text(status, color = Color(0xFF84EDC5), fontSize = 13.sp)
            Text(detail, color = Color.White, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp)
        }
        Box(Modifier.align(Alignment.CenterEnd)) { Client3DIcon(icon, 48.dp) }
    }
}

@Composable
fun Actions(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,content = content)
}

@Composable
fun Link(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(text, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun Action(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    if (enabled) PrimaryButton(text, onClick, compact = true)
    else OutlinedButton(onClick = {},enabled = false) { Text(text) }
}

@Composable
fun Confirm(text: String, question: String, onClick: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Link(text) { confirm = true }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, text = { Text(question) },
        confirmButton = { Action("确认") { confirm = false; onClick() } },
        dismissButton = { Link("取消") { confirm = false } })
}

@Composable
fun Field(label: String, value: String, secret: Boolean = false, change: (String) -> Unit) {
    if (!secret) SoftTextField(value,change,label)
    else OutlinedTextField(value,change,Modifier.fillMaxWidth(),singleLine = true,label = { Text(label) },
        shape = RoundedCornerShape(14.dp),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}

@Composable
fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        PrecisionSwitch(value,change)
    }
}

fun Long.yuan() = (if (this < 0) "−" else "") + "¥" +
    java.math.BigDecimal.valueOf(this,2).abs().toPlainString()

fun String.cents() = toBigDecimalOrNull()?.let {
    try { it.movePointRight(2).longValueExact().takeIf { n -> n >= 0 } } catch (_: ArithmeticException) { null }
}
fun String.status() = when (this) {
    "WAIT_PAY" -> "待付款"
    "WAIT_GRAB" -> "待接单"
    "SERVING" -> "服务中"
    "WAIT_CONFIRM" -> "待验收"
    "COMPLETED" -> "已完成"
    "CANCELLED" -> "已取消"
    "REFUNDED" -> "已退款"
    "IDLE", "ON_DUTY" -> "在线"
    "BUSY" -> "服务中"
    "OFF_DUTY" -> "休息中"
    "PENDING_AUDIT", "WAIT_CS_REVIEW" -> "待初审"
    "WAIT_MANAGER_APPROVE" -> "待终审"
    "AUTO_PENDING", "PROCESSING_ONLINE", "PENDING_CONFIRM" -> "渠道确认中"
    "SUCCEEDED", "SUCCESS", "PAID_CONFIRMED" -> "成功"
    "FAILED", "FAILED_PRE_SEND" -> "失败"
    "CLOSED_UNPAID" -> "未支付已关闭"
    "REJECTED" -> "已驳回"
    "ACTIVE" -> "在职"
    "INACTIVE" -> "已停用"
    else -> this
}

@Composable
fun OrderSummary(item: JsonElement) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
        Note(item.str("orderNo"))
        SoftTag(item.str("status").status(),Color(0xFFE7F8F6),Color(0xFF0B796F))
    }
    Text(item.str("title") + " · " + item.str("skuName"),fontWeight = FontWeight.SemiBold)
    Text(item.num("amountCents").yuan(),color = AppColors.Crimson,fontSize = 19.sp,fontWeight = FontWeight.Bold)
}

@Composable
fun Rows(rows: List<JsonObject>, content: @Composable (JsonObject) -> Unit) {
    if (rows.isEmpty()) Note("暂无记录")
    rows.forEach { row -> key(row) { content(row) } }
}
