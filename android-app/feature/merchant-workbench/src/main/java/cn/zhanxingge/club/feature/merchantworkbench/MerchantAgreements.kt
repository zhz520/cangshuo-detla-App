package cn.zhanxingge.club.feature.merchantworkbench

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.AccountRole
import cn.zhanxingge.club.core.network.*
import cn.zhanxingge.club.feature.invitegate.rememberLocalQrPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

@Composable
fun MerchantOnboardingScreen(store: AppLiveStore, onBack: () -> Unit) {
    SecureDocument {
        val api = store.api
        val reader = remember(api) { RecruitmentImport(api) { SystemClock.elapsedRealtime() } }
        var ticket by remember(reader) { mutableStateOf<RecruitmentImport.Ticket?>(null) }
        var readyTicket by remember(reader) { mutableStateOf<RecruitmentImport.Ticket?>(null) }
        fun cancelIfCurrent(expected: RecruitmentImport.Ticket) {
            if (ticket !== expected) return
            reader.clearIfCurrent(expected)
            ticket = null
            if (readyTicket === expected) readyTicket = null
        }
        val picker = rememberLocalQrPicker<RecruitmentImport.Ticket>(canRead = { started ->
            store.accountRole == AccountRole.PLAYER && ticket === started && reader.alive(api, started)
        }, result = scanned@{ pending, raw ->
            if (ticket !== pending) return@scanned
            if (store.accountRole == AccountRole.PLAYER && reader.receive(api, pending, raw)) readyTicket = pending
            else {
                if (raw != null && reader.alive(api, pending) && store.accountRole == AccountRole.PLAYER)
                    store.showToast("这不是可在入驻页使用的招商二维码")
                cancelIfCurrent(pending)
            }
        })
        LaunchedEffect(ticket) {
            val pending = ticket ?: return@LaunchedEffect
            delay(30_000)
            cancelIfCurrent(pending)
        }
        LaunchedEffect(store.accountRole) { if (store.accountRole != AccountRole.PLAYER) ticket?.let(::cancelIfCurrent) }
        DisposableEffect(reader) { onDispose { reader.clear() } }
        val owner = LocalLifecycleOwner.current
        val epoch = remember(owner, api) { IntakeEpoch(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
        DisposableEffect(owner, epoch) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) epoch.stop()
                if (event == Lifecycle.Event.ON_START) epoch.start()
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer); epoch.stop() }
        }
        // STOP already revoked the outgoing draft and all three local request scopes. Do not depend on a rendered
        // intermediate "hidden" frame: START can arrive before recomposition, but can never reuse that epoch.
        if (epoch.foreground) key(api, epoch, epoch.value) {
            val launched = ticket
            MerchantIntakePage(store, onBack, readyTicket, reader, epoch, epoch.value,
                cancelDisplayedQr = { launched?.let(::cancelIfCurrent) }, cancelIfCurrent = ::cancelIfCurrent,
                launchQr = launch@{ camera, permitted ->
                    if (ticket != null || store.accountRole != AccountRole.PLAYER) return@launch false
                    val started = reader.begin(api, permitted) ?: return@launch false
                    ticket = started
                    val opened = picker(camera, started)
                    if (!opened) cancelIfCurrent(started)
                    opened
                })
        }
    }
}

@Composable
private fun MerchantIntakePage(
    store: AppLiveStore, onBack: () -> Unit, readyTicket: RecruitmentImport.Ticket?, reader: RecruitmentImport,
    epoch: IntakeEpoch, turn: Long, cancelDisplayedQr: () -> Unit,
    cancelIfCurrent: (RecruitmentImport.Ticket) -> Unit, launchQr: (camera: Boolean, permitted: Boolean) -> Boolean
) {
    val state = merchantData(store,"merchant-agreements",player=true)
    val intake = merchantData(store,"account/merchant-intake",player=true)
    val entry = merchantData(store,"club/merchant-entry",player=true)
    val draft = remember(intake) { IntakeDraft() }
    DisposableEffect(epoch, turn, draft) {
        epoch.attach(turn) {
            draft.retire()
            state.retire()
            intake.retire()
            entry.retire()
        }
        onDispose { epoch.detach(turn) }
    }
    var selected by remember(state) { mutableStateOf("") }
    val document = state.data.rows().firstOrNull { it.str("kind") == selected }
    val back: () -> Unit = {
        if (epoch.active(turn)) {
            if (selected.isBlank()) { cancelDisplayedQr(); onBack() } else selected = ""
        }
    }
    LaunchedEffect(readyTicket, intake.loaded, entry.loaded, state.loaded, selected) {
        val expected = readyTicket ?: return@LaunchedEffect
        val api = store.api
        fun current() = epoch.active(turn) && reader.alive(api, expected) && store.accountRole == AccountRole.PLAYER
        if (!current() || !intake.loaded || !entry.loaded || !state.loaded) return@LaunchedEffect
        if (selected.isNotBlank() || draft.promoTouched || !intake.canImportRecruitment(entry)) {
            cancelIfCurrent(expected)
            return@LaunchedEffect
        }
        try {
            // Only the same picked code may use these admission results; the image never leaves the device.
            val application = intake.client.get(API + "account/merchant-intake")
            ensureActive()
            if (!current()) return@LaunchedEffect
            val availability = entry.client.get(STORE + "merchant-entry")
            ensureActive()
            if (!current()) return@LaunchedEffect
            val admitted = selected.isBlank() && !draft.promoTouched && !intake.busy &&
                application.flag("available") && application.str("state") != "PENDING_IDENTITY" &&
                availability.flag("canApply") && !availability.flag("pending")
            val code = reader.take(api, expected, admitted)
            if (code != null) {
                draft.promo = code
                draft.initialized = true
                draft.acknowledged = null
                store.showToast("已预填招商码，请核对后再提交")
            } else if (!admitted) store.showToast("当前入驻入口或申请状态已变化，未填入招商码")
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            if (current()) store.showToast("无法确认当前入驻资格，未填入招商码")
        } finally {
            if (epoch.active(turn)) cancelIfCurrent(expected)
        }
    }
    BackHandler(selected.isNotBlank()) { if (epoch.active(turn)) selected = "" }
    key(selected) {
        MerchantPage(state, when (selected) {
            "service" -> "入驻及技术服务合作协议"
            "mandate" -> "入驻授权委托书"
            else -> "商家入驻"
        }, back) {
            if (document == null) {
                items(state.data.rows(),key = { it.str("kind") }) { row ->
                    SurfaceCard {
                        val service = row.str("kind") == "service"
                        SettingRowItem(if(service)"入驻及技术服务合作协议" else "收款、分账与运营授权委托书",
                            subtitle = if(service)"所有入驻俱乐部须签署" else "非法人经办另须法人核身电签或企业电子公章",
                            trailingText = row.str("version"), onClick = { if (epoch.active(turn)) { cancelDisplayedQr(); selected = row.str("kind") } })
                    }
                }
                item {
                    MerchantIntakePanel(intake, entry, draft, currentDocuments = {
                        if (epoch.active(turn) && state.loaded && !state.fetching && state.error.isBlank()) state.data.rows()
                        else emptyList()
                    }) { camera, permitted ->
                        epoch.active(turn) && !draft.retired && launchQr(camera, permitted) && epoch.active(turn)
                    }
                }
            } else {
                item { Caption(document.str("version") + " · 未签署模板，双花括号内为签约时填写的字段") }
                items(document.str("body").lines().filter { it.isNotBlank() }) { paragraph ->
                    SelectionContainer {
                        Text(paragraph,fontSize=15.sp,lineHeight=24.sp,color=AppColors.InkPrimary,
                            modifier=Modifier.fillMaxWidth().padding(horizontal=3.dp))
                    }
                }
                item { Caption("文本 SHA-256：" + document.str("sha256")) }
            }
        }
    }
}
