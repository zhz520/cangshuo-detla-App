package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.*
import kotlinx.serialization.json.JsonObject

@Composable
internal fun StoreEntrySwitch(store: AppLiveStore) {
    val state=merchantData(store,"promoter/store-entry-switch")
    if (state.error.isNotBlank()) {
        SettingRowItem("刷新入驻入口", subtitle=state.error, onClick={state.run { state.reload() }})
    } else if (state.data.flag("canManage")) {
        Toggle("在本店「我的」显示入驻入口",state.data.flag("showPromoterJoinInMine")) { enable ->
            state.send(state.path,body("showPromoterJoinInMine" to enable),method="PUT")
        }
    }
}

internal data class IntakeAgreementHashes(val service: String, val mandate: String)

internal fun templateHashes(documents: List<JsonObject>): IntakeAgreementHashes? {
    fun hash(kind: String) = documents.singleOrNull { it.str("kind") == kind }?.str("sha256")
        ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
    return IntakeAgreementHashes(hash("service") ?: return null, hash("mandate") ?: return null)
}

// 只存于当前页面内存。查看协议后保留输入，离开页面或提交完成即清空。
internal class IntakeDraft {
    var retired by mutableStateOf(false)
        private set
    private fun <T> field(initial: T): ReadWriteProperty<IntakeDraft, T> = object : ReadWriteProperty<IntakeDraft, T> {
        private var state by mutableStateOf(initial)
        override fun getValue(thisRef: IntakeDraft, property: KProperty<*>): T = state
        override fun setValue(thisRef: IntakeDraft, property: KProperty<*>, value: T) {
            if (!retired) state = value
        }
    }
    var name by field("")
    var company by field("")
    var credit by field("")
    var settlement by field("")
    var promo by field("")
    var promoTouched by field(false)
    var initialized by field(false)
    var type by field("企业法人")
    var delegate by field(false)
    var acknowledged by field<IntakeAgreementHashes?>(null)
    var confirmWithdrawal by field(false)
    fun clear() {
        name="";company="";credit="";settlement="";promo=""
        initialized=false;promoTouched=false;type="企业法人";delegate=false;acknowledged=null;confirmWithdrawal=false
    }
    fun retire() { clear(); retired=true }

    fun startRecruitmentPicker(launch: () -> Boolean): Boolean {
        // A refused or unavailable picker is not consent to replace a manually edited value.
        if (retired || !launch() || retired) return false
        promoTouched = false
        return true
    }
}

internal fun MerchantData.canImportRecruitment(entry: MerchantData): Boolean =
    loaded && !fetching && error.isBlank() && !busy && client.policyActive && data.flag("available") &&
        data.str("state") != "PENDING_IDENTITY" && entry.loaded && !entry.fetching && entry.error.isBlank() &&
        entry.client.policyActive && entry.data.flag("canApply") && !entry.data.flag("pending")

@Composable
internal fun MerchantIntakePanel(state:MerchantData,entry:MerchantData,draft:IntakeDraft,
    currentDocuments: () -> List<JsonObject>, launchQr: (camera: Boolean, permitted: Boolean) -> Boolean) {
    if (draft.retired) return
    val displayed = templateHashes(currentDocuments())
    val pending=state.data.str("state")=="PENDING_IDENTITY"
    LaunchedEffect(displayed) {
        val signed = draft.acknowledged
        if (signed != null && displayed != null && signed != displayed) {
            draft.acknowledged = null
            if (!draft.retired) state.store.showToast("协议模板已更新，请阅读后重新确认")
        }
    }
    LaunchedEffect(state.data) { draft.confirmWithdrawal=false }
    LaunchedEffect(entry.data,pending,draft) {
        if (!pending && !draft.initialized && entry.loaded) {
            draft.promo=entry.data.str("code")
            draft.initialized=true
        }
    }
    SurfaceCard {
        if(state.error.isBlank() && state.loaded) when(state.data.str("lastDecision")) {
            "OPENED" -> Caption("上次申请已通过，可在身份切换中查看新店。未开通收款。")
            "REJECTED" -> Caption("上次申请未通过。可核对资料后重新申请。")
        }
        when {
            state.error.isNotBlank() -> SettingRowItem("重新查询预申请",subtitle=state.error,onClick={state.run{state.reload()}})
            !state.loaded -> InlineRegionSkeleton()
            pending -> {
                Heading(when(state.data.str("verificationStage")) {
                    "PENDING_MANDATE" -> "待法人与受托人签署授权委托书"
                    "PENDING_SERVICE" -> "待签署技术服务协议"
                    "PENDING_REVIEW" -> "签署凭证已核验 · 待初审"
                    "PENDING_FINAL" -> "初审通过 · 待独立终审"
                    else -> "预申请 · 待主体核验"
                })
                Caption("申请号 "+state.data.str("applicationId"))
                Caption("尚未开店，未开通收款。")
                if(state.data.str("verificationStage").isBlank() && state.data.flag("declaredDelegate"))
                    Caption("受托经办须另行核验法人授权委托书。")
                if(!state.busy && !draft.confirmWithdrawal) OutlineButton("刷新进度",{state.run { state.reload() }})
                Caption("有效至 "+state.data.str("expiresAt").replace("T"," ").replace("Z"," UTC"))
                if (!state.busy && !draft.confirmWithdrawal) OutlineButton("撤回并清除资料",{draft.confirmWithdrawal=true})
                if (!state.busy && draft.confirmWithdrawal) {
                    Caption("撤回会清除已提交的主体资料，无法恢复。")
                    OutlineButton("取消",{draft.confirmWithdrawal=false})
                    PrimaryButton("确认撤回",{
                        draft.confirmWithdrawal=false
                        state.send("account/merchant-intake/"+state.data.str("applicationId")+"/withdraw",success="已撤回") {
                            draft.clear()
                            entry.run { entry.reload() }
                        }
                    })
                }
            }
            !state.data.flag("available") -> Caption("预申请服务暂不可用，仍可查阅协议。")
            entry.error.isNotBlank() -> SettingRowItem("重新检查入驻入口",subtitle=entry.error,onClick={entry.run{entry.reload()}})
            !entry.loaded -> InlineRegionSkeleton()
            !entry.data.flag("canApply") ->
                Caption("本店未开放入驻入口")
            else -> {
                Heading("入驻预申请")
                Caption("资料仅用于主体核验准备，24 小时有效，撤回即清除主体资料。无需填写身份证号、银行卡号或上传证件。")
                Options(listOf("企业法人","个体工商户"),draft.type) { draft.type=it }
                Input("拟开俱乐部名称",draft.name,64){draft.name=it}
                Input("营业执照主体全称",draft.company,128){draft.company=it}
                Input("统一社会信用代码",draft.credit,18){draft.credit=it.uppercase()}
                Input("同名结算户名称",draft.settlement,128){draft.settlement=it}
                Input("招商码（选填）",draft.promo,32){draft.promo=it;draft.promoTouched=true}
                if (state.canImportRecruitment(entry)) {
                    Caption("本 App 招商二维码只用于预填，不会自动提交。其他俱乐部邀请码请勿扫描。")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineButton("拍摄招商码", {
                            draft.startRecruitmentPicker { launchQr(true, state.canImportRecruitment(entry)) }
                        }, modifier=Modifier.weight(1f), compact=true)
                        OutlineButton("从相册选图", {
                            draft.startRecruitmentPicker { launchQr(false, state.canImportRecruitment(entry)) }
                        }, modifier=Modifier.weight(1f), compact=true)
                    }
                }
                Toggle("由受托人经办",draft.delegate){draft.delegate=it; draft.acknowledged=null}
                if (draft.delegate) Caption("另需授权委托书；最终以核身结果为准。")
                Toggle("已阅读适用模板，同意提交预申请", displayed != null && draft.acknowledged == displayed) { checked ->
                    val fresh = templateHashes(currentDocuments())
                    draft.acknowledged = if (checked && fresh == displayed) displayed else null
                    if (checked && draft.acknowledged == null && !draft.retired)
                        state.store.showToast("请刷新并阅读当前协议模板后确认")
                }
                Caption("阅读不等于电子签约，资料未核验前不会创建门店。若离开页面时提交结果未明，回来请先核对本人的申请状态，不会自动重提。")
                Spacer(Modifier.height(8.dp))
                if (state.busy) Caption("正在提交…") else PrimaryButton("提交预申请",{
                    val fresh = templateHashes(currentDocuments())
                    when {
                        draft.retired -> Unit
                        fresh == null || draft.acknowledged != fresh -> {
                            draft.acknowledged = null
                            state.store.showToast("请阅读并确认当前版本的协议模板后提交")
                        }
                        draft.name.isBlank() || draft.company.isBlank() || draft.credit.length!=18 -> state.store.showToast("请完整填写主体信息及 18 位信用代码")
                        draft.company.trim()!=draft.settlement.trim() -> state.store.showToast("结算户名称须与执照主体一致")
                        else -> {
                            val delegate = draft.delegate
                            state.sendChecked("club/merchant-intake",body(
                            "clubName" to draft.name.trim(),"companyName" to draft.company.trim(),
                            "licenseType" to if(draft.type=="企业法人")"ENTERPRISE" else "INDIVIDUAL",
                            "creditCode" to draft.credit,"settlementName" to draft.settlement.trim(),
                            "promoCode" to draft.promo.trim().ifBlank { null },"consent" to true,
                            "declaredDelegate" to delegate,"serviceSha256" to fresh.service,
                            "mandateSha256" to if(delegate)fresh.mandate else null), success="", approved={
                                val valid = !draft.retired && draft.delegate == delegate &&
                                    draft.acknowledged == fresh && templateHashes(currentDocuments()) == fresh
                                if (!valid && !draft.retired) {
                                    draft.acknowledged = null
                                    state.store.showToast("协议模板或适用条件已变化，请重新确认")
                                }
                                valid
                            }) { receipt ->
                                draft.clear()
                                state.store.showToast(if(receipt.str("state")=="PENDING_IDENTITY")"已提交，待核验" else "申请状态已更新")
                            }
                        }
                    }
                })
            }
        }
    }
}

@Composable
private fun Input(label:String,text:String,limit:Int,change:(String)->Unit) {
    Caption(label)
    SoftTextField(text,{change(it.take(limit))},label,modifier=Modifier.fillMaxWidth())
}
