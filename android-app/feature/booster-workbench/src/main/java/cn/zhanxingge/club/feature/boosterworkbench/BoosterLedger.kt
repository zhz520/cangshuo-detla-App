package cn.zhanxingge.club.feature.boosterworkbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap

internal fun String.cents(): Long? {
    if (!matches(Regex("[0-9]{1,12}([.][0-9]{1,2})?"))) return null
    return toBigDecimalOrNull()?.movePointRight(2)?.longValueExact()
}

@Composable
internal fun BoosterLedger(store: AppLiveStore) {
    val live = rememberBooster(store)
    val data = loadBooster(live, "earnings") ?: return
    val payee = data.str("maskedAccount")
    var name by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    var binding by remember { mutableStateOf(false) }
    var voucher by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val deposit = data.child("deposit")
    val status = deposit.str("status")
    Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("可提现" to "availableCents", "待结算" to "pendingCents", "冻结" to "frozenCents").forEach { (label, key) ->
                Column {
                    Text(label, color = AppColors.InkMuted, fontSize = 12.sp)
                    Text("¥" + data.num(key).toYuan())
                }
            }
        }
        if (data.num("recoveryCents") > 0) Text("待追偿 ¥" + data.num("recoveryCents").toYuan(), color = AppColors.Crimson)
        if (!store.demo) {
            SettingRowItem("实名收款账户", subtitle = "仅限已核验的本人微信账户",
                trailingText = payee.ifBlank { "绑定" }, onClick = { binding = !binding })
            if (binding) {
                UnderlineTextField(name, { name = it.take(40) }, "已认证姓名")
                UnderlineTextField(account, { account = it.take(64) }, "已认证收款账号")
                PrimaryButton("核验并绑定", {
                    live.submit("payee", body("name" to name.trim(), "account" to account.trim()), "PUT") {
                        name = ""; account = ""; binding = false
                    }
                })
            }
            val pending = data.flag("pendingWithdrawal") || data.num("frozenCents") > 0
            val minimum = data.num("minimumWithdrawCents")
            val auto = data.flag("autoWithdrawalEnabled")
            val blocked = when {
                pending -> "提现处理中，结果明确前请勿重复申请或退押"
                data.num("recoveryCents") > 0 -> "待追偿款结清后可申请提现"
                minimum <= 0 -> "暂未取得本店提现规则，请刷新"
                !data.flag("depositReady") -> "请先核实本店押金，退押期间暂停提现"
                else -> ""
            }
            if (blocked.isNotEmpty()) Text(blocked, color = AppColors.InkMuted, fontSize = 13.sp)
            if (payee.isNotBlank() && blocked.isEmpty()) {
                Text("本店最低提现 ¥" + minimum.toYuan(), color = AppColors.InkMuted, fontSize = 13.sp)
                UnderlineTextField(amount, { amount = it }, "提现金额（元）")
                SettingRowItem("申请人工打款", subtitle = when {
                        manual -> "线下打款后需由另一名财务人员核验"
                        !auto -> "自动通道未启用，可选择人工打款"
                        else -> "自动通道，处理中不可改为人工"
                    },
                    showChevron = false, trailingContent = { PrecisionSwitch(manual, { manual = it }) })
                PrimaryButton(if (live.busy) "正在提交" else "申请提现", {
                    val value = amount.cents()
                    val method = if (manual) "MANUAL" else "AUTO"
                    if (!manual && !auto) store.showToast("自动通道未启用，请确认打款方式")
                    else if (value == null || value < minimum || value > data.num("availableCents"))
                        store.showToast("请核对可提现金额")
                    else store.showConfirm("确认申请提现？", "¥" + value.toYuan() + " · 微信 " + payee, "确认申请", onConfirm = {
                        live.submit("withdraws", body("amountCents" to value,"method" to method)) {
                            amount = ""; store.work(); store.showToast("已提交审核")
                        }
                    })
                })
            }
            val paid = data.num("depositPaidCents")
            val required = data.num("depositRequiredCents")
            val depositLabel = when (status) {
                "WAIT_AUDIT" -> "退押待审核"
                "REFUNDING" -> "原路退押中"
                "REFUNDED" -> "已原路退回"
                "PAID" -> "已缴"
                "UNPAID" -> "待支付"
                else -> if (required > 0) "待缴" else "免押"
            }
            SettingRowItem("本店押金 · " + depositLabel, subtitle = deposit.str("depositId").ifBlank { null },
                trailingText = "¥" + paid.toYuan() + " / ¥" + required.toYuan(), showChevron = false)
            when {
                status == "WAIT_AUDIT" -> OutlineButton("撤销退押申请", {
                    live.submit("deposits/refunds/" + deposit.str("refundId") + "/cancel")
                })
                status == "PAID" && !pending && data.num("recoveryCents") == 0L -> OutlineButton("申请原路退押", {
                    store.showConfirm("申请原路退押？","申请期间暂停接单。","确认申请", onConfirm = {
                        live.submit("deposits/" + deposit.str("depositId") + "/refund-apply")
                    })
                })
                required > 0 && paid == 0L && status in listOf("NONE","REFUNDED","CLOSED") -> OutlineButton("缴纳押金", {
                    store.showConfirm("本店押金", "应缴 ¥" + required.toYuan() + "，仅支持原路退押。", "确认", onConfirm = {
                        live.submit("deposits/pay-prepay")
                    })
                })
            }
        }
        SettingRowItem("提现记录", trailingText = "刷新", onClick = { live.revision++ })
        data.rows("withdrawals").forEach { row ->
            val label = when (row.str("status")) {
                "PENDING_AUDIT" -> "待审核"
                "MANUAL_CLAIMED" -> "财务处理中，待独立核验"
                "MANUAL_PAID" -> "人工已打款"
                "REJECTED" -> "未通过"
                "SUCCEEDED","SUCCESS" -> "已到账"
                "PROCESSING","PROCESSING_ONLINE","UNKNOWN","AUTO_PENDING","AUTO_UNKNOWN" -> "渠道确认中"
                else -> row.str("status")
            }
            SettingRowItem("¥" + row.num("amountCents").toYuan() + " · " + label,
                subtitle = row.str("withdrawNo") + " " + row.str("transferNo") + " " + row.str("remark"),
                showChevron = row.flag("hasVoucher"), trailingText = if (row.flag("hasVoucher")) "查看凭证" else null,
                onClick = if (!row.flag("hasVoucher")) null else ({
                    live.perform {
                        val image = live.client.get(BOOSTER + "withdraws/" + row.str("withdrawId") + "/voucher")
                        voucher = withContext(Dispatchers.Default) {
                            val bytes = Base64.decode(image.str("image"), Base64.DEFAULT)
                            requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)).asImageBitmap()
                        }
                    }
                }))
        }
        voucher?.let {
            Image(it, "打款凭证", modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp))
            OutlineButton("收起凭证", { voucher = null }, compact = true)
        }
        Text("收益明细")
        if (data.rows("items").isEmpty()) Text(if (store.demo) "模拟单不产生真实收益" else "暂无收益", fontSize = 13.sp)
        data.rows("items").forEach { row ->
            val recovered = row.num("recoveredCents")
            val debt = row.num("recoveryCents")
            SettingRowItem(row.str("title"), subtitle = row.str("orderNo") + " · " +
                row.num("shareBps").toInt().bpsText() + if (recovered + debt > 0L)
                    " · 已扣 ¥" + recovered.toYuan() + " · 待追偿 ¥" + debt.toYuan() else "",
                showChevron = false, trailingText = "¥" + row.num("earnedCents").toYuan())
        }
    }
}
