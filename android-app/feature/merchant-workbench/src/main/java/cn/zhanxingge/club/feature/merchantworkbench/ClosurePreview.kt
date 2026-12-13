package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.runtime.*
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.toYuan
import cn.zhanxingge.club.core.network.MerchantClosure

private fun reason(code:String) = when(code) {
    "orders","assignments","replacements" -> "订单或交接未完成"
    "activeSupport" -> "请结束接待并等待客服锁客到期"
    "sending" -> "仍有消息正在投递"
    "PHASE_ONE_PREPAID_DISABLED" -> "预存余额、总池或历史充消需先核查"
    "refunds" -> "退款尚未结清"
    "originalRefundWindow" -> "仍有订单处于原路退款期内"
    "splits" -> "分账或回退处理中"
    "complaints" -> "存在未决投诉"
    "paymentEvidence","outstanding" -> "渠道结果待核实"
    "withdrawals" -> "达人余额或提现尚未结清"
    "deposits" -> "押金未退清"
    "recovery" -> "追偿欠款未结清"
    "promotion" -> "推广费用尚未结清"
    "reserved" -> "抵扣金仍有占用"
    "missingBill","billConflict","reconciliation","openDispute" -> "账单或差错待核对"
    else -> "财务巡检有待确认的项目"
}

@Composable
internal fun ClosurePreview(store:AppLiveStore) {
    var expanded by remember(store.api) { mutableStateOf(false) }
    SurfaceCard {
        if(!expanded) {
            SettingRowItem("闭店清偿预检",subtitle="先核对待办，查看不会停单",onClick={expanded=true})
        } else {
            val state=merchantData(store,MerchantClosure.PREVIEW)
            val preview=remember(state,state.data) {
                runCatching { MerchantClosure.parse(state.client.club,state.data) }.getOrNull()
            }
            var confirm by remember(state,preview){mutableStateOf(false)}
            when {
                state.busy || state.fetching -> InlineRegionSkeleton()
                state.error.isNotBlank() || preview==null -> SettingRowItem(
                    "重新核对清偿状态",subtitle=state.error,onClick={state.run { state.reload() }})
                else -> {
                    Heading(if(preview.settling)"已停接新单 · 清偿中" else "闭店清偿预检")
                    Caption(store.clubProfile.name+" · 店号 "+preview.clubId)
                    if(preview.blockers.isEmpty()) Caption("当前无未结事项，正式闭店仍需平台双人复核。")
                    else preview.blockers.map(::reason).distinct().forEach { Caption("· "+it) }
                    Caption("正式闭店时，剩余抵扣金将作废。当前 ¥"+preview.expiringCents.toYuan())
                    if(preview.settling) OutlineButton("刷新清偿状态",{state.run { state.reload() }})
                    else if(!confirm) OutlineButton("申请停单清偿",{confirm=true})
                    else {
                        Caption("确认后本店立即停止接收新单，不可自行撤回。旧单售后、退押和提现继续处理。")
                        OutlineButton("取消",{confirm=false})
                        PrimaryButton("确认停接新单",{
                            confirm=false
                            if(store.api.club==state.client.club)
                                state.send(MerchantClosure.APPLY,preview.confirmStop(store.api.club),success="已申请停单清偿")
                        })
                    }
                }
            }
        }
    }
}
