package cn.zhanxingge.club

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import cn.jiguang.api.utils.JCollectionAuth
import cn.jpush.android.api.CustomMessage
import cn.jpush.android.api.JPushInterface
import cn.jpush.android.api.NotificationMessage
import cn.jpush.android.service.JCommonService
import cn.jpush.android.service.JPushMessageReceiver
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

// 仅存在于显式渠道 Release。默认、Debug、本地包均不编译此目录。
class DeltaPushService : JCommonService()

class DeltaPushReceiver : JPushMessageReceiver() {
    override fun onMessage(context: Context, message: CustomMessage) {
        if (message.contentType in setOf("delta-bind-v1", "delta-silent-v1"))
            DevicePush.receipt(context, message.message.orEmpty())
    }

    override fun onNotifyMessageArrived(context: Context, message: NotificationMessage) {
        val receipt = runCatching { Json.parseToJsonElement(message.notificationExtras).str("delta_receipt") }
            .getOrNull() ?: return
        DevicePush.receipt(context, receipt)
    }
}

internal object DevicePush {
    private class Link(val store: AppLiveStore, val revision: String, val mode: Mode) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
    @Volatile private var link: Link? = null
    private var generation = 0
    private fun prefs(app: Context) = app.getSharedPreferences("push.optin.v1", Context.MODE_PRIVATE)
    private fun privacy(app: Context): String {
        val p = app.getSharedPreferences("privacy.v1", Context.MODE_PRIVATE)
        return p.getString("accepted", null).orEmpty().takeIf {
            it.isNotEmpty() && it == p.getString("required", "1")
        }.orEmpty()
    }
    private fun allowed(app: Context) =
        (Build.VERSION.SDK_INT < 33 || app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
            && app.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    // 在第一次 SDK 调用前持久记录。进程重建后 link 为空也必须撤授权；从未启用则不触碰 SDK。
    private fun stopSdk(context: Context): Boolean {
        val p = prefs(context)
        if (!p.getBoolean("sdkStarted", false) && !p.getBoolean("stopPending", false)) return true
        p.edit().putBoolean("stopPending", true).commit()
        val stopped = runCatching { JPushInterface.stopPush(context) }.isSuccess
        val cleared = runCatching { JPushInterface.clearAllNotifications(context) }.isSuccess
        val revoked = runCatching { JCollectionAuth.setAuth(context, false) }.isSuccess
        return stopped && cleared && revoked &&
            p.edit().remove("sdkStarted").remove("stopPending").commit()
    }

    fun reset(context: Context) {
        generation++
        val previous = link
        link = null
        previous?.scope?.cancel()
        val p = prefs(context)
        val handle = p.getLong("device", 0)
        val edit = p.edit().remove("device").remove("revision").remove("role")
        if (handle > 0) edit.putLong("revokePending", handle)
        edit.commit()
        stopSdk(context)
    }

    private suspend fun retryRevoke(app: Context, account: ClubApi) {
        val p = prefs(app)
        val handle = p.getLong("revokePending", 0)
        if (handle <= 0 || !account.signedIn || account.club <= 0 || privacy(app).isBlank()) return
        val api = PushContract(account, Mode.PLAYER_MODE)
        // 只处理同一登录会话所见的旧句柄；若已换账号，交给同 RID 新挑战和会话过期清理。
        if (api.status().child("route").num("deviceId") == handle) api.revoke(handle)
        if (p.getLong("revokePending", 0) == handle) p.edit().remove("revokePending").apply()
    }

    private fun start(app: Context, store: AppLiveStore, revision: String, mode: Mode): Link {
        check(store.api.signedIn && revision.isNotBlank() && privacy(app) == revision && allowed(app))
        val p = prefs(app)
        check(!p.getBoolean("stopPending", false) || stopSdk(app))
        check(p.edit().putBoolean("sdkStarted", true).commit())
        val current = Link(store, revision, mode)
        link?.scope?.cancel()
        link = current
        app.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("delta_alerts", "业务提醒", NotificationManager.IMPORTANCE_DEFAULT)
        )
        JPushInterface.setDebugMode(false)
        JPushInterface.setStatisticsEnable(false)
        JCollectionAuth.enableDynamicLoad(app, false)
        JCollectionAuth.enableAutoWakeup(app, false)
        JPushInterface.setGeofenceEnable(app, false)
        JPushInterface.setDataInsightsEnable(app, false)
        JPushInterface.init(app)
        JCollectionAuth.setAuth(app, true)
        if (JPushInterface.isPushStopped(app)) JPushInterface.resumePush(app)
        return current
    }

    private suspend fun register(app: Context, current: Link): JsonObject {
        val registration = withTimeoutOrNull(12000L) {
            var value = JPushInterface.getRegistrationID(app).orEmpty()
            while (value.isBlank()) {
                delay(400)
                check(link === current && privacy(app) == current.revision && allowed(app))
                value = JPushInterface.getRegistrationID(app).orEmpty()
            }
            value
        } ?: error("Registration unavailable")
        check(link === current && privacy(app) == current.revision && allowed(app))
        val api = current.store.api
        val contract = PushContract(api, current.mode)
        contract.register(registration, current.revision, link === current, allowed(app))
        val status = contract.status()
        val route = status.child("route")
        check(link === current && status.flag("available") && route.num("clubId") == api.club
            && route.str("roleScope") + "_MODE" == current.mode.name && route.num("deviceId") > 0
            && allowed(app) && privacy(app) == current.revision)
        prefs(app).edit().putLong("device", route.num("deviceId")).putString("role", current.mode.name)
            .putString("revision", current.revision).apply()
        return status
    }

    suspend fun restore(context: Context, store: AppLiveStore, privacy: String) {
        val previous = prefs(context)
        val handle = previous.getLong("device", 0)
        if (previous.getBoolean("stopPending", false) && !stopSdk(context)) return
        if (!store.api.signedIn || store.api.club <= 0 || handle <= 0 || previous.getString("revision", null) != privacy ||
            !allowed(context) || !previous.getBoolean("sdkStarted", false)) {
            reset(context)
            try { retryRevoke(context, store.api) } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* 待下次恢复时重试 */ }
            return
        }
        val version = generation
        try {
            retryRevoke(context, store.api)
            if (version != generation) return
            val status = PushContract(store.api, Mode.PLAYER_MODE).status()
            val route = status.child("route")
            if (version != generation) return
            if (!status.flag("available") || route.num("deviceId") != handle || route.num("clubId") != store.api.club ||
                route.str("roleScope") + "_MODE" != previous.getString("role", null)) {
                reset(context)
                return
            }
            val mode = Mode.valueOf(route.str("roleScope") + "_MODE")
            check(PushContract(store.api, mode).preferences().flag("enabled"))
            if (version != generation) return
            register(context, start(context, store, privacy, mode))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (version == generation) reset(context) }
    }

    fun receipt(context: Context, proof: String) {
        val current = link ?: return
        if (!proof.matches(Regex("[1-9][0-9]{0,18}[.][0-9a-f]{64}"))) return
        current.scope.launch {
            if (link !== current || privacy(context) != current.revision || !allowed(context)) return@launch
            try {
                val ack = PushContract(current.store.api, current.mode).receipt(proof)
                if (link === current && allowed(context) && privacy(context) == current.revision && ack.flag("banner")) current.store.showToast("有新消息，请打开应用查看")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* 不将传输失败显示为已送达 */ }
        }
    }

    @Composable
    fun Controls(store: AppLiveStore, mode: Mode, enabled: Boolean) {
        val app = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        val contract = remember(store, mode) { PushContract(store.api, mode) }
        var busy by remember { mutableStateOf(false) }
        var consentGeneration by remember { mutableStateOf<Int?>(null) }
        var status by remember { mutableStateOf<JsonObject?>(null) }
        var note by remember { mutableStateOf("") }
        var reload by remember { mutableIntStateOf(0) }
        val route = status?.child("route") ?: body()
        val handle = route.num("deviceId")
        val selected = route.str("roleScope") + "_MODE" == mode.name
        val locallyEnabled = link?.mode == mode && prefs(app).getLong("device", 0) == handle && handle > 0
        LaunchedEffect(enabled, reload) {
            if (!enabled && link?.mode == mode || !allowed(app)) reset(app)
            try {
                retryRevoke(app, store.api)
                status = contract.status()
                note = ""
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { note = "未能确认本机通知状态" }
        }
        fun connect() {
            val confirmed = consentGeneration == generation
            consentGeneration = null
            if (!confirmed) { note = "请先确认单独授权"; return }
            if (busy || !enabled || !allowed(app)) { note = "请先开启系统通知权限"; return }
            scope.launch {
                busy = true
                val version = ++generation
                var saved = false
                try {
                    retryRevoke(app, store.api)
                    check(contract.status().flag("available") && version == generation)
                    check(contract.preferences().flag("enabled"))
                    check(version == generation)
                    val current = start(app, store, privacy(app), mode)
                    status = register(app, current)
                    saved = true
                    note = ""
                    for (attempt in 1..8) {
                        if (status?.child("route")?.flag("verified") == true || link !== current) break
                        delay(1500)
                        status = contract.status()
                    }
                } catch (e: CancellationException) {
                    if (generation == version && !saved) reset(app)
                    throw e
                } catch (_: Exception) {
                    if (generation == version) reset(app)
                    note = "未能完成本机验证，请稍后重试"
                } finally { busy = false }
            }
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) connect() else { consentGeneration = null; note = "未授权通知，不启用推送" }
        }
        Text(when {
            note.isNotEmpty() -> note
            status == null -> "正在核对本机通知状态…"
            status?.flag("available") != true -> "服务端暂未启用离线推送"
            !enabled -> "先保存已开启的消息提醒总开关"
            !selected || handle <= 0 -> "此身份未绑定本机"
            !allowed(app) -> "系统通知权限已关闭"
            !locallyEnabled -> "本机未启用此身份，需单独确认"
            route.flag("verified") -> "本机已验证，可接收此身份的提醒"
            else -> "等待本机回执，尚未验证"
        }, color = AppColors.InkMuted, fontSize = 13.sp)
        if (!busy && enabled && status?.flag("available") == true && (!selected || !locallyEnabled || !route.flag("verified") || !allowed(app))) {
            OutlineButton("开启此身份的本机通知", {
                store.showConfirm("单独授权本机推送",
                    app.getString(R.string.delta_push_disclosure) + "本机仅保留最后开启的身份，其他身份需重新开启。", "同意开启") {
                    consentGeneration = generation
                    if (Build.VERSION.SDK_INT >= 33 && !allowed(app)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else connect()
                }
            })
        }
        if (!busy && selected && handle > 0) {
            OutlineButton("撤销本机通知", {
                reset(app)
                scope.launch {
                    busy = true
                    try {
                        contract.revoke(handle)
                        if (prefs(app).getLong("revokePending", 0) == handle) prefs(app).edit().remove("revokePending").apply()
                        reload++
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { note = "已在本机停用，服务端撤销未确认，请重试" }
                    finally { busy = false }
                }
            })
        }
        if (!busy) OutlineButton("刷新本机状态", { reload++ }, compact = true)
    }
}
