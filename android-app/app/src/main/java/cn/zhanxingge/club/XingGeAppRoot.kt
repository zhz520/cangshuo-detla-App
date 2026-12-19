package cn.zhanxingge.club

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.cancelChildren
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import cn.zhanxingge.club.core.designsystem.components.AppIconSizes
import cn.zhanxingge.club.core.designsystem.components.AppImageCache
import cn.zhanxingge.club.core.designsystem.components.LocalTabActive
import cn.zhanxingge.club.core.designsystem.components.FrostedTopToastHost
import cn.zhanxingge.club.core.designsystem.components.InkDropThemeOverlay
import cn.zhanxingge.club.core.designsystem.components.KookStyleNavIcon
import cn.zhanxingge.club.core.designsystem.components.NavTabIconKind
import cn.zhanxingge.club.core.designsystem.components.RoleSwitcherSheet
import cn.zhanxingge.club.core.designsystem.components.UnifiedConfirmDialog
import cn.zhanxingge.club.core.designsystem.components.modalDepthBlur
import cn.zhanxingge.club.core.designsystem.components.tactileClickable
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.IosRoundedShape
import cn.zhanxingge.club.core.designsystem.theme.XingGeTheme
import cn.zhanxingge.club.core.model.AccountRole
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.model.DispatchSlot
import cn.zhanxingge.club.core.model.AppRoutes
import cn.zhanxingge.club.feature.boosterworkbench.BoosterEditProfileScreen
import cn.zhanxingge.club.feature.boosterworkbench.BoosterFulfillScreen
import cn.zhanxingge.club.feature.boosterworkbench.BoosterHallScreen
import cn.zhanxingge.club.feature.boosterworkbench.BoosterMessagesScreen
import cn.zhanxingge.club.feature.boosterworkbench.BoosterOnboardingScreen
import cn.zhanxingge.club.feature.boosterworkbench.BoosterOrdersScreen
import cn.zhanxingge.club.feature.boosterworkbench.BoosterProfileScreen
import cn.zhanxingge.club.feature.boosterworkbench.BoosterScheduleScreen
import cn.zhanxingge.club.feature.invitegate.ClubHomeScreen
import cn.zhanxingge.club.feature.invitegate.ClubLicenseScreen
import cn.zhanxingge.club.feature.invitegate.ClubSwitchScreen
import cn.zhanxingge.club.feature.invitegate.FirstLaunchEntryGateScreen
import cn.zhanxingge.club.feature.invitegate.InviteCodeScreen
import cn.zhanxingge.club.feature.invitegate.LoginScreen
import cn.zhanxingge.club.feature.invitegate.OAuthReturnState
import cn.zhanxingge.club.feature.invitegate.MaintenanceScreen
import cn.zhanxingge.club.feature.invitegate.OfficialExperienceScreen
import cn.zhanxingge.club.feature.invitegate.OnboardGamesScreen
import cn.zhanxingge.club.feature.invitegate.OnboardGenderScreen
import cn.zhanxingge.club.feature.invitegate.PrivacyConsentScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantCatalogScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantCreateProxyOrderScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantCsChatScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantCsScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantDashboardScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantDecorScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantFinanceScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantInviteScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantOnboardingScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantOrdersScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantPublishSkuScreen
import cn.zhanxingge.club.feature.merchantworkbench.MerchantVoicePolicyScreen
import cn.zhanxingge.club.feature.merchantworkbench.PromoterDashboardScreen
import cn.zhanxingge.club.feature.playerstore.AnnouncementDetailScreen
import cn.zhanxingge.club.feature.playerstore.AnnouncementsScreen
import cn.zhanxingge.club.feature.playerstore.CartScreen
import cn.zhanxingge.club.feature.playerstore.CashierScreen
import cn.zhanxingge.club.feature.playerstore.CategoryTabScreen
import cn.zhanxingge.club.feature.playerstore.ChatRoomScreen
import cn.zhanxingge.club.feature.playerstore.CheckoutScreen
import cn.zhanxingge.club.feature.playerstore.GameCardsScreen
import cn.zhanxingge.club.feature.playerstore.HomeTabScreen
import cn.zhanxingge.club.feature.playerstore.MessageTabScreen
import cn.zhanxingge.club.feature.playerstore.MineTabScreen
import cn.zhanxingge.club.feature.playerstore.MyOrdersScreen
import cn.zhanxingge.club.feature.playerstore.PaySuccessScreen
import cn.zhanxingge.club.feature.playerstore.PersonalProfileScreen
import cn.zhanxingge.club.feature.playerstore.PriceSheetScreen
import cn.zhanxingge.club.feature.playerstore.ProductDetailScreen
import cn.zhanxingge.club.feature.playerstore.RankingScreen
import cn.zhanxingge.club.feature.playerstore.SavedProductsScreen
import cn.zhanxingge.club.feature.playerstore.SearchScreen
import cn.zhanxingge.club.feature.playerstore.TalentProfileScreen
import cn.zhanxingge.club.feature.playerstore.TalentTabScreen
import cn.zhanxingge.club.feature.playerstore.VipPrivilegesScreen
import cn.zhanxingge.club.feature.pushsettings.AboutAppScreen
import cn.zhanxingge.club.feature.pushsettings.AccountSecurityScreen
import cn.zhanxingge.club.feature.pushsettings.EditAvatarScreen
import cn.zhanxingge.club.feature.pushsettings.EditBgScreen
import cn.zhanxingge.club.feature.pushsettings.EditBioScreen
import cn.zhanxingge.club.feature.pushsettings.EditBirthdayScreen
import cn.zhanxingge.club.feature.pushsettings.EditCityScreen
import cn.zhanxingge.club.feature.pushsettings.EditGenderScreen
import cn.zhanxingge.club.feature.pushsettings.EditProfileScreen
import cn.zhanxingge.club.feature.pushsettings.EditUsernameScreen
import cn.zhanxingge.club.feature.pushsettings.FeedbackScreen
import cn.zhanxingge.club.feature.pushsettings.PrivacyPolicyScreen
import cn.zhanxingge.club.feature.pushsettings.OrderArchiveScreen
import cn.zhanxingge.club.feature.pushsettings.PushSettingsScreen
import cn.zhanxingge.club.feature.pushsettings.SettingsScreen
import cn.zhanxingge.club.feature.pushsettings.SystemPermsScreen
import cn.zhanxingge.club.feature.pushsettings.UserAgreementScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.compose.BackHandler
import cn.zhanxingge.club.feature.invitegate.SmsCodeField
import androidx.compose.runtime.*
import cn.zhanxingge.club.core.network.*
import kotlinx.serialization.json.*

private const val SHELL_PLAYER = "shell_player"
private const val SHELL_TALENT = "shell_talent"
private const val SHELL_MERCHANT = "shell_merchant"

@Composable
fun XingGeAppRoot(
    invitation: String?, consumeInvitation: (String) -> Unit,
    onDecline: () -> Unit, onUpdateStatusBarLightContent: (Boolean) -> Unit
) {
    val app = LocalContext.current.applicationContext
    val prefs = remember { app.getSharedPreferences("privacy.v1", android.content.Context.MODE_PRIVATE) }
    // A pending re-sign must survive process death without contacting the service before consent.
    val cached = remember { prefs.savedAgreement() }
    var required by remember { mutableStateOf(cached ?: AppAgreement.bundledCopy) }
    var accepted by remember { mutableStateOf(prefs.getString("accepted", null)?.takeIf { cached != null }) }
    var justAccepted by remember { mutableStateOf(false) }
    var pendingChange by remember { mutableStateOf(false) }
    DevicePush.WatchPermission()
    if (accepted != required.version) {
        LaunchedEffect(Unit) { DevicePush.reset(app) }
        // 不构建 TokenVault、ClubApi、AppLiveStore 或图片加载器，协议全文也只来自本地。
        var document by remember { mutableStateOf("") }
        var error by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        val writes = remember(required) { AgreementWrites(required, pendingChange) }
        var saving by remember(required) { mutableStateOf(pendingChange) }
        suspend fun save(sign: Boolean) {
            val command = writes.begin(sign) ?: return
            saving = true
            val success = prefs.persistAgreement(command)
            if (writes.finish(command, success)) {
                justAccepted = true
                accepted = command.agreement.version
            }
            pendingChange = writes.needsStaging
            error = if (success) "" else "无法保存协议状态，请检查存储空间后重试"
            saving = false
        }
        LaunchedEffect(required) { if (pendingChange) save(false) }
        val closeDoc = { document = "" }
        BackHandler(enabled = document.isNotBlank(), onBack = closeDoc)
        XingGeTheme {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                when (document) {
                    AppRoutes.P28_AGREE -> UserAgreementScreen(closeDoc, required)
                    AppRoutes.P28_PRIV -> PrivacyPolicyScreen(closeDoc, required)
                    else -> PrivacyConsentScreen({ if (!saving) document = it }, onAgree = {
                        if (!saving) {
                            saving = true
                            scope.launch { save(!pendingChange) }
                        }
                    }, onDecline = { if (!saving) onDecline() }, message = error,
                        updated = !required.bundled, action = when {
                            saving -> "正在保存"
                            pendingChange -> "重试保存协议"
                            else -> "同意并继续"
                        })
                }
            }
        }
        return
    }
    SessionRoot(onUpdateStatusBarLightContent, justAccepted, invitation, consumeInvitation, required, onDecline) { next ->
        DevicePush.reset(app)
        pendingChange = true
        required = next
        accepted = null
    }
}

@Composable
private fun SessionRoot(
    onUpdateStatusBarLightContent: (Boolean) -> Unit,
    showFirstLogin: Boolean,
    invitation: String?,
    consumeInvitation: (String) -> Unit,
    agreement: AppAgreement,
    exit: () -> Unit,
    renewConsent: (AppAgreement) -> Unit
) {
    val context = LocalContext.current
    val vault = remember { TokenVault(context.applicationContext) }
    var sessionPair by remember { mutableStateOf(vault.loadSession()) }
    val presented = sessionPair
    val token = presented.accessToken
    var enteredDemoFromGate by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var updateRequested by remember { mutableStateOf(false) }
    var clearFailed by remember { mutableStateOf(false) }
    var pendingInvite by remember { mutableStateOf<String?>(null) }
    var fromLogin by remember { mutableStateOf<String?>(null) }
    var optionalUpdate by remember { mutableStateOf<AndroidRelease?>(null) }
    var offerRecoveryLogin by remember { mutableStateOf(false) }
    val revocationScope = rememberCoroutineScope()
    val guest = remember(agreement) {
        ClubApi(BuildConfig.API_BASE_URL, BuildConfig.VERSION_NAME, buildCode = BuildConfig.VERSION_CODE)
    }
    DisposableEffect(guest) { onDispose { guest.close() } }
    suspend fun revokeRefreshQuietly(refresh: String) {
        try { withTimeoutOrNull(3500) { guest.revokeRefresh(refresh) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Local credentials have already been erased. */ }
    }
    val recovery = remember(vault, guest) {
        MobileSessionRecovery(revocationScope, { sessionPair }, { replacement ->
            val persisted = vault.saveSession(replacement.accessToken, replacement.refreshToken)
            if (replacement.accessToken.isEmpty() || !persisted) {
                DevicePush.reset(context.applicationContext)
                offerRecoveryLogin = true
            }
            clearFailed = if (persisted) false
                else replacement.accessToken.isEmpty() || !vault.saveSession("", "")
            // Finish encrypted persistence and the in-memory swap in one main-thread turn.
            sessionPair = if (persisted) replacement else MobileCredentials()
            persisted
        }, guest::rotateSession, revokeDiscarded = { revokeRefreshQuietly(it) })
    }
    LaunchedEffect(Unit) { HotUpdateManager.guardStartup(context, BuildConfig.VERSION_CODE) }
    var offerLogin by remember { mutableStateOf(showFirstLogin && token.isBlank()) }
    // Only one account header may own a continuing, user-started listener. No foreground
    // client, store or navigation stack is transferred to another policy generation.
    val client = remember(presented, agreement) {
        ClubApi.configure(context.cacheDir)
        ClubApi(BuildConfig.API_BASE_URL, BuildConfig.VERSION_NAME, token, buildCode = BuildConfig.VERSION_CODE)
    }
    val oauth = remember(presented, agreement) { OAuthReturnState() }
    val dispatch = remember(client) { DispatchSlot() }
    DisposableEffect(dispatch) { onDispose { dispatch.stop() } }
    key(generation, presented) {
        val turn = generation
        var resumeLogin by remember { mutableStateOf(token.isBlank() && oauth.waiting) }
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        val lease = remember { PolicyLease(agreement, BuildConfig.VERSION_CODE) { android.os.SystemClock.elapsedRealtime() } }
        val scope=rememberCoroutineScope()
        var store by remember { mutableStateOf<AppLiveStore?>(null) }
        var maintenance by remember { mutableStateOf<JsonObject?>(null) }
        var requiredUpdate by remember { mutableStateOf<AndroidRelease?>(null) }
        var errorMsg by remember { mutableStateOf<String?>(null) }
        var retired by remember { mutableStateOf(false) }
        fun clearWork(rotateForeground: Boolean = false) {
            DevicePush.pause(context.applicationContext)
            store?.let { AppImageCache.release(it.api); it.close(rotateForeground) } ?: dispatch.stop()
            store = null
            scope.coroutineContext.cancelChildren()
            lease.revoke()
        }
        fun recheck(rotateForeground: Boolean = false) {
            if (turn != generation) return
            if (!retired) {
                retired = true
                if (lease.updateBlocked) updateRequested = true
                clearWork(rotateForeground && !lease.updateBlocked)
            }
            // A stopped Activity cannot create a new session. Its stale work has already been closed.
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) generation++
        }
        DisposableEffect(lifecycle) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) lease.stopped()
                if (event == androidx.lifecycle.Lifecycle.Event.ON_START &&
                    (retired || !lease.mayResume()) && requiredUpdate == null && errorMsg == null)
                    recheck(rotateForeground = true)
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                if (!retired) {
                    retired = true
                    clearWork()
                }
            }
        }
        LaunchedEffect(store) {
            if (store != null) {
                lease.awaitExpiry()
                if (!retired) recheck(rotateForeground = true)
            }
        }
        LaunchedEffect(store, lifecycle) {
            val current = store ?: return@LaunchedEffect
            if (maintenance != null || !current.api.policyCanRoll) return@LaunchedEffect
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                while (isActive && !retired && turn == generation && current.api.policyActive) {
                    val wait = lease.remaining() - PolicyLease.FOREGROUND_MS
                    if (wait > 0) { delay(wait); continue }
                    // A rolling check is not a new admission. Only a still-live, identical frame retains drafts.
                    // The independent watchdog above never waits for the network to close expired work.
                    val renewal = try {
                        withTimeoutOrNull(6500) {
                            current.api.renewVisiblePolicy {
                                turn == generation && !retired && current === store &&
                                    lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
                            }
                        } ?: PolicyRenewal.DENIED
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { PolicyRenewal.DENIED }
                    if (renewal == PolicyRenewal.DENIED) {
                        if (!retired && turn == generation) recheck()
                        return@repeatOnLifecycle
                    }
                }
            }
        }
        LaunchedEffect(Unit) {
            if (clearFailed) {
                clearFailed = !withContext(Dispatchers.IO) { vault.save("") }
                if (clearFailed) { errorMsg = "无法清除本机登录凭据，请检查存储后重试"; return@LaunchedEffect }
            }
            // 网络失败和维护页不创建 Link。先停用上次运行，当前会话复核成功后才可恢复。
            DevicePush.pause(context.applicationContext)
            var attempt = 0
            while (attempt < 2) {
                attempt++
                try {
                    withContext(Dispatchers.IO) { ClubApi.discardPrivateMedia() }
                    val init = (if (updateRequested) guest else client).get(API + "bootstrap")
                    if (turn != generation || retired) return@LaunchedEffect
                    if (lease.remaining() == 0L) { recheck(); return@LaunchedEffect }
                    val policy = init.androidPolicy()
                    if (updateRequested || policy.release.action(BuildConfig.VERSION_CODE) == ReleaseAction.REQUIRED) {
                        dispatch.stop()
                        requiredUpdate = policy.release
                        return@LaunchedEffect
                    }
                    if (policy.release.action(BuildConfig.VERSION_CODE) == ReleaseAction.OFFER &&
                        !AppUpdateManager.isDismissed(context, policy.release.latestCode)) {
                        optionalUpdate = policy.release
                    }
                    if (policy.agreement.replaces(agreement)) {
                        dispatch.stop()
                        renewConsent(policy.agreement)
                        return@LaunchedEffect
                    }
                    policy.hotUpdate.config?.let { HotUpdateManager.applyHotConfig(context, it) }
                    policy.hotUpdate.patch?.let { p -> scope.launch { HotUpdateManager.syncHotPatch(context, BuildConfig.VERSION_CODE, p) } }
                    HotUpdateManager.markStartupHealthy(context)
                    val revision = agreement.version
                    maintenance = init.child("maintenance").takeIf { it.flag("enabled") }
                    lease.bindScope(init)
                    val api = client.forSession(init.num("lastActiveClubId"), lease)
                    val modes = init.rows("identities").filter { it.num("clubId") == api.club }.map { it.str("mode") }.toSet()
                    store = AppLiveStore(context.applicationContext, api, scope, reset@{ next, nextRefresh ->
                        if (!api.permitsReset(turn == generation && !retired, next)) return@reset
                        store?.stopDispatchListening()
                        DevicePush.reset(context.applicationContext)
                        if (next != null) {
                            if (!client.signedIn && next.isNotBlank() && fromLogin != null) pendingInvite = fromLogin
                            if (next.isBlank()) { pendingInvite = null; recovery.markExplicitExit(presented) }
                            fromLogin = null
                            val refreshToSave = if (next.isBlank()) "" else nextRefresh.orEmpty()
                            val persisted = vault.saveSession(next, refreshToSave)
                            sessionPair = if (persisted) MobileCredentials(next, refreshToSave) else MobileCredentials()
                            clearFailed = !persisted && (next.isEmpty() || !vault.saveSession("", ""))
                            offerLogin = false
                            offerRecoveryLogin = false
                        }
                        recheck()
                        if (next == "" && client.signedIn) {
                            // 本地先退出。独立、限时的会话撤销不得阻塞离线退出。
                            revocationScope.launch(Dispatchers.IO) {
                                if (presented.refreshToken.isNotBlank()) revokeRefreshQuietly(presented.refreshToken)
                                else {
                                    try { withTimeoutOrNull(3500) { client.write(API + "account/logout") } }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { /* Legacy access-only session: local exit does not depend on the network. */ }
                                }
                            }
                        }
                    }, init.officialVisit(api.club), modes, dispatch).also {
                        if (maintenance == null) {
                            if (offerLogin || invitation != null || pendingInvite != null) dispatch.stop()
                            else it.restoreListening()
                            AppImageCache.bind(api)
                            it.start(init)
                            val currentStore = it
                            DevicePush.attach(currentStore)
                            scope.launch { DevicePush.restore(context.applicationContext, currentStore, revision) }
                        } else dispatch.stop()
                    }
                    return@LaunchedEffect
                } catch (e: Rejected) {
                    if (turn != generation || retired) return@LaunchedEffect
                    dispatch.stop()
                    if (e.code == 40100 && token.isNotBlank()) {
                        val result = recovery.recover(presented).await()
                        if (turn != generation || retired || sessionPair !== presented) return@LaunchedEffect
                        when (result) {
                            SessionRecoveryResult.UPDATE_REQUIRED -> {
                                updateRequested = true
                                generation++
                            }
                            SessionRecoveryResult.RETRY -> errorMsg = "暂时无法恢复登录状态，请点击重新连接"
                            SessionRecoveryResult.STORAGE_FAILED -> errorMsg = "无法保存安全登录状态，请检查存储后重试"
                            else -> Unit // An updated pair already retires the keyed workspace.
                        }
                        return@LaunchedEffect
                    }
                    errorMsg = e.message ?: "服务响应异常 (${e.code})"
                    return@LaunchedEffect
                } catch (e: PolicyUnavailable) {
                    if (turn != generation || retired) return@LaunchedEffect
                    dispatch.stop()
                    errorMsg = e.message
                    return@LaunchedEffect
                } catch (e: java.io.IOException) {
                    if (turn != generation || retired) return@LaunchedEffect
                    dispatch.stop()
                    if (attempt >= 2) {
                        errorMsg = "网络连接失败（${e.javaClass.simpleName}），请检查网络后重试"
                    } else {
                        delay(450)
                    }
                }
            }
        }
        val blocked = requiredUpdate
        if (blocked != null) {
            MandatoryReleaseScreen(blocked, retry = { updateRequested = false; generation++ }, exit = exit)
        } else store?.let { current ->
            val policy = maintenance
            val showInviteEntryGate = policy == null && !offerLogin && !resumeLogin &&
                current.demo && current.joinedClubs.isEmpty() &&
                current.entryConfig.entryMode == "INVITE_FIRST" &&
                !enteredDemoFromGate && invitation == null && pendingInvite == null
            when {
                policy != null -> EntryRoot(current, policy, agreement, oauth) { recheck() }
                offerLogin || offerRecoveryLogin || resumeLogin -> EntryRoot(current, null, agreement, oauth) {
                    offerLogin = false; offerRecoveryLogin = false; resumeLogin = false
                }
                showInviteEntryGate -> XingGeTheme {
                    FirstLaunchEntryGateScreen(
                        store = current,
                        onEnterDemo = { enteredDemoFromGate = true },
                        onNeedLogin = { offerLogin = true }
                    )
                }
                // A new Activity must start at a fresh bootstrap, never a restored account's routes.
                else -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                    LiveRoot(current, onUpdateStatusBarLightContent, agreement, oauth, reloadPolicy = { recheck() },
                        invite = invitation ?: pendingInvite, consumeInvite = {
                            pendingInvite = null
                            invitation?.let(consumeInvitation)
                        }, afterLogin = { fromLogin = it }, onOfferUpdate = { optionalUpdate = it })
                    optionalUpdate?.let { rel ->
                        OptionalUpdateDialog(rel) { ignore ->
                            if (ignore) AppUpdateManager.dismiss(context, rel.latestCode)
                            optionalUpdate = null
                        }
                    }
                }
            }
        } ?: Box(
            Modifier.fillMaxSize().background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            val err = errorMsg
            if (err != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(24.dp)) {
                    Text(err, fontSize = 13.sp, color = AppColors.InkSecondary)
                    androidx.compose.material3.TextButton(onClick = { generation++ }) { Text("重新连接") }
                }
            } else {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx -> android.view.View(ctx).apply { setBackgroundResource(R.drawable.splash_launch_bg) } },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun EntryRoot(store: AppLiveStore, policy: JsonObject?, agreement: AppAgreement, oauth: OAuthReturnState, proceed: () -> Unit) {
    var page by remember { mutableStateOf(if (policy == null) AppRoutes.P03 else AppRoutes.P00) }
    val back: () -> Unit = {
        if (page == AppRoutes.P03 && policy == null) proceed()
        else page = if (page == AppRoutes.P03) AppRoutes.P00 else AppRoutes.P03
    }
    BackHandler(enabled = page != AppRoutes.P00, onBack = back)
    XingGeTheme {
        Box(Modifier.fillMaxSize().background(Color.White)) {
            when (page) {
                AppRoutes.P28_AGREE -> UserAgreementScreen(back, agreement)
                AppRoutes.P28_PRIV -> PrivacyPolicyScreen(back, agreement)
                AppRoutes.P03 -> LoginScreen(store, back, {
                    if (it == AppRoutes.T1 && policy == null) proceed() else page = it
                }, maintenance = policy != null, oauth = oauth)
                else -> if (policy != null) MaintenanceScreen(store, policy, proceed) { page = AppRoutes.P03 }
            }
            FrostedTopToastHost(toast = store.activeToast)
            LaunchedEffect(store.activeToast?.id) {
                if (store.activeToast != null) { delay(2000); store.dismissToast() }
            }
        }
    }
}

@Composable
private fun LiveRoot(
    store: AppLiveStore, onUpdateStatusBarLightContent: (Boolean) -> Unit,
    agreement: AppAgreement, oauth: OAuthReturnState, reloadPolicy: () -> Unit,
    invite: String?, consumeInvite: () -> Unit, afterLogin: (String?) -> Unit,
    onOfferUpdate: (AndroidRelease) -> Unit = {}
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val initialShell = remember(store) { if (store.accountRole == AccountRole.TALENT) SHELL_TALENT else SHELL_PLAYER }
    val currentRoute = backStackEntry?.destination?.route ?: initialShell

    // 工作台分别保留当前页和滚动状态。
    var activePlayerTab by remember { mutableStateOf(AppRoutes.T1) }
    var activeTalentTab by remember { mutableStateOf(AppRoutes.W1) }
    var activeMerchantTab by remember { mutableStateOf(AppRoutes.M1) }

    val visitedPlayerTabs = remember { mutableStateMapOf(AppRoutes.T1 to true) }
    val visitedTalentTabs = remember { mutableStateMapOf(AppRoutes.W1 to true) }
    val visitedMerchantTabs = remember { mutableStateMapOf(AppRoutes.M1 to true) }

    // 普通详情和商店的系统栏样式相同，切换路由时无需重设窗口边衬。
    val lightContent = store.isDarkTheme || currentRoute in AppRoutes.IMMERSIVE_ROUTES
    LaunchedEffect(lightContent) { onUpdateStatusBarLightContent(lightContent) }

    LaunchedEffect(store.activeToast?.id) {
        if (store.activeToast != null) {
            delay(2000)
            store.dismissToast()
        }
    }

    // Stable remembered navigation callbacks (ZERO lambda reallocation -> visited tabs NEVER recompose on switch!)
    val navigateTo: (String) -> Unit = remember(navController, store) {
        nav@{ route ->
            val work=route.startsWith("W") && route!=AppRoutes.W0
            val staff=route.startsWith("M") && route!=AppRoutes.M0
            if (!store.api.signedIn && (work || staff || route in setOf(AppRoutes.W0,AppRoutes.M0,AppRoutes.PR1,AppRoutes.P12,AppRoutes.P13,AppRoutes.P14,AppRoutes.P15,AppRoutes.P17,AppRoutes.P22,AppRoutes.P25_VIP,AppRoutes.P26,AppRoutes.P26_GAME,AppRoutes.P26_FAV) || route.startsWith("P28-") && route !in setOf(AppRoutes.P28_AGREE,AppRoutes.P28_PRIV))) {
                navController.navigate(AppRoutes.P03){launchSingleTop=true};return@nav
            }
            if (work && !store.allows(AccountRole.TALENT) || staff && !store.allows(AccountRole.MERCHANT) ||
                route == AppRoutes.PR1 && !store.allows(AccountRole.PROMOTER) ||
                route == AppRoutes.T1_OFF && !store.demo) {
                store.showToast("当前门店未开通该身份");return@nav
            }
            if(work)store.work()
            if(staff)store.reviews()
            if(route==AppRoutes.P17)store.loadOrders()
            if(route==AppRoutes.P12)store.loadCart()
            val curRoute = navController.currentBackStackEntry?.destination?.route ?: SHELL_PLAYER
            when (route) {
                in AppRoutes.PLAYER_TABS -> {
                    store.accountRole = AccountRole.PLAYER
                    activePlayerTab = route
                    visitedPlayerTabs[route] = true
                    if (curRoute != SHELL_PLAYER) {
                        navController.navigate(SHELL_PLAYER) {
                            popUpTo(SHELL_PLAYER) { inclusive = false }
                            launchSingleTop = true
                        }
                    }
                }
                in AppRoutes.TALENT_TABS -> {
                    store.accountRole = AccountRole.TALENT
                    activeTalentTab = route
                    visitedTalentTabs[route] = true
                    if (curRoute != SHELL_TALENT) {
                        navController.navigate(SHELL_TALENT) {
                            launchSingleTop = true
                        }
                    }
                }
                in AppRoutes.MERCHANT_TABS -> {
                    store.accountRole = AccountRole.MERCHANT
                    activeMerchantTab = route
                    visitedMerchantTabs[route] = true
                    if (curRoute != SHELL_MERCHANT) {
                        navController.navigate(SHELL_MERCHANT) {
                            launchSingleTop = true
                        }
                    }
                }
                else -> {
                    if (route == AppRoutes.PR1) store.accountRole = AccountRole.PROMOTER
                    if (route != curRoute) {
                        navController.navigate(route) {
                            launchSingleTop = true
                            // Returning from a pending payment must not recreate the submitted basket.
                            if ((route == AppRoutes.P14 && curRoute == AppRoutes.P13) ||
                                (curRoute == AppRoutes.P14 && route in setOf(AppRoutes.P15, AppRoutes.P17)) ||
                                (curRoute == AppRoutes.P15 && route == AppRoutes.P17)) {
                                popUpTo(curRoute) { inclusive = true }
                            }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(store) {
        if (invite == null && !store.demo && store.joinedClubs.none { it.id == store.api.club && it.active }) {
            navigateTo(AppRoutes.P06)
        }
    }
    LaunchedEffect(store, invite) {
        if (invite != null) {
            // Both cold and warm links only prefill. Never preserve a previous preview as consent.
            store.inviteInput = ""
            store.inviteInput = invite
            consumeInvite()
            navigateTo(AppRoutes.P05)
        }
    }

    // Restoring a back stack must not skip the same menu gates as an ordinary tap.
    fun androidx.navigation.NavGraphBuilder.workspace(
        route: String, role: AccountRole?, page: @Composable () -> Unit
    ) {
        composable(route) {
            if (role?.let(store::allows) ?: store.demo) page()
            else LaunchedEffect(route) { navigateTo(AppRoutes.T1) }
        }
    }
    LaunchedEffect(currentRoute) {
        when (currentRoute) {
            SHELL_PLAYER -> store.accountRole = AccountRole.PLAYER
            SHELL_TALENT -> if (store.allows(AccountRole.TALENT)) store.accountRole = AccountRole.TALENT
            SHELL_MERCHANT -> if (store.allows(AccountRole.MERCHANT)) store.accountRole = AccountRole.MERCHANT
            AppRoutes.PR1 -> if (store.allows(AccountRole.PROMOTER)) store.accountRole = AccountRole.PROMOTER
        }
    }

    val goBack: () -> Unit = remember(navController, navigateTo) {
        {
            if (!navController.popBackStack()) {
                navigateTo(AppRoutes.T1)
            }
        }
    }

    XingGeTheme(darkTheme = store.isDarkTheme) {
    Box(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        // 导航只覆盖玩家页，不在详情返回时重建所有已访问的 LazyColumn。
        val inStore = currentRoute == SHELL_PLAYER
        val visibleEntries by navController.visibleEntries.collectAsState()
        val placeStore = inStore || visibleEntries.any { it.destination.route == SHELL_PLAYER }
        Box(Modifier.fillMaxSize().modalDepthBlur(store.activeDialog != null)) {
            // 详情完全覆盖后只隐藏渲染层。取消放置会使 LazyColumn 返回时重跑子组合和绘制。
            val visibility = if (inStore) Modifier else Modifier.clearAndSetSemantics {}
            Column(Modifier.fillMaxSize().then(visibility).graphicsLayer {
                alpha = if (placeStore) 1f else 0f
            }) {
                val homeList = rememberLazyListState()
                var preparedTalents by remember { mutableIntStateOf(0) }
                val ready = store.services.isNotEmpty() && store.talents.isNotEmpty()
                LaunchedEffect(ready, activePlayerTab, inStore) {
                    if (activePlayerTab == AppRoutes.T3) {
                        preparedTalents = Int.MAX_VALUE
                        return@LaunchedEffect
                    }
                    if (!inStore || !ready || activePlayerTab != AppRoutes.T1) return@LaunchedEffect
                    // 列表静止后再分批准备首访；用户开始拖动或惯性滚动时立即取消。
                    snapshotFlow { homeList.isScrollInProgress }.collectLatest { scrolling ->
                        if (scrolling) return@collectLatest
                        for (tab in listOf(AppRoutes.T2, AppRoutes.T3, AppRoutes.T4, AppRoutes.T5)) {
                            if (visitedPlayerTabs[tab] != true) {
                                delay(520)
                                visitedPlayerTabs[tab] = true
                            }
                            // 首次隐藏准备只逐帧填充一屏；滚动时暂停，真正切入时始终提供全量列表。
                            if (tab == AppRoutes.T3) {
                                while (preparedTalents < minOf(store.talents.size, 6)) {
                                    withFrameNanos { preparedTalents++ }
                                }
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    PersistentTabContainer(
                        activeTab = activePlayerTab,
                        visited = visitedPlayerTabs,
                        foreground = inStore,
                        tabs = listOf(AppRoutes.T1, AppRoutes.T2, AppRoutes.T3, AppRoutes.T4, AppRoutes.T5)
                    ) { tab ->
                        when (tab) {
                            AppRoutes.T1 -> HomeTabScreen(store, navigateTo, homeList)
                            AppRoutes.T2 -> CategoryTabScreen(store, navigateTo)
                            AppRoutes.T3 -> TalentTabScreen(store, navigateTo, preparedTalents)
                            AppRoutes.T4 -> MessageTabScreen(store, navigateTo)
                            AppRoutes.T5 -> MineTabScreen(store, navigateTo)
                        }
                    }
                }
                StoreBottomBar(activePlayerTab, store.unreadMsg, navigateTo)
            }
        }
        // 过渡期间挡住触摸，防止事件穿透到下层商品。
        val guard = if (inStore) Modifier else Modifier.pointerInput(Unit) {}
        Column(modifier = Modifier.fillMaxSize().then(guard).modalDepthBlur(store.activeDialog != null)) {
            val navEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }
            NavHost(
                navController = navController,
                startDestination = initialShell,
                modifier = Modifier.weight(1f),
                // 100% opaque layered horizontal slide (ZERO alpha dip / white flash / overall refresh feel!)
                enterTransition = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Left,
                        tween(260, easing = navEase)
                    )
                },
                exitTransition = {
                    slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.Left,
                        tween(260, easing = navEase),
                        targetOffset = { it / 4 }
                    )
                },
                popEnterTransition = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Right,
                        tween(240, easing = navEase),
                        initialOffset = { it / 4 }
                    )
                },
                popExitTransition = {
                    slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.Right,
                        tween(240, easing = navEase)
                    )
                }
            ) {
                composable(SHELL_PLAYER) { Spacer(Modifier.fillMaxSize()) }

                // ===== 持久化 4 Tab 达人工作台外壳 =====
                workspace(SHELL_TALENT, AccountRole.TALENT) {
                    PersistentTabContainer(
                        activeTab = activeTalentTab,
                        visited = visitedTalentTabs,
                        tabs = listOf(AppRoutes.W1, AppRoutes.W2, AppRoutes.W6, AppRoutes.W7)
                    ) { tab ->
                        when (tab) {
                            AppRoutes.W1 -> BoosterHallScreen(store, navigateTo)
                            AppRoutes.W2 -> BoosterOrdersScreen(store, navigateTo)
                            AppRoutes.W6 -> BoosterMessagesScreen(store, navigateTo)
                            AppRoutes.W7 -> BoosterProfileScreen(store, navigateTo)
                        }
                    }
                }

                // ===== 持久化 5 Tab 商家工作台外壳 =====
                workspace(SHELL_MERCHANT, AccountRole.MERCHANT) {
                    PersistentTabContainer(
                        activeTab = activeMerchantTab,
                        visited = visitedMerchantTabs,
                        tabs = listOf(AppRoutes.M1, AppRoutes.M2, AppRoutes.M3, AppRoutes.M4, AppRoutes.M5)
                    ) { tab ->
                        when (tab) {
                            AppRoutes.M1 -> MerchantDashboardScreen(store, navigateTo)
                            AppRoutes.M2 -> MerchantOrdersScreen(store, navigateTo)
                            AppRoutes.M3 -> MerchantCsScreen(store, navigateTo)
                            AppRoutes.M4 -> MerchantCatalogScreen(store, navigateTo)
                            AppRoutes.M5 -> MerchantFinanceScreen(store, navigateTo)
                        }
                    }
                }

                // 启动与引导 + 俱乐部
                composable(AppRoutes.P03) {
                    LoginScreen(store, { afterLogin(null); goBack() }, { route ->
                        if (route == AppRoutes.T1) afterLogin(null)
                        navigateTo(route)
                    }, oauth = oauth)
                }
                composable(AppRoutes.P03_A) { OnboardGenderScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P03_B) { OnboardGamesScreen(store, goBack) { navigateTo(AppRoutes.T1) } }
                composable(AppRoutes.P05) {
                    LaunchedEffect(Unit) { afterLogin(null) }
                    InviteCodeScreen(store, goBack) { route ->
                        if (route == AppRoutes.P03) afterLogin(store.resolvedInvite)
                        navigateTo(route)
                    }
                }
                composable(AppRoutes.P06) { ClubSwitchScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P07) { ClubHomeScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P07_LIC) { ClubLicenseScreen(store, goBack) }
                workspace(AppRoutes.T1_OFF, null) { OfficialExperienceScreen(store, navigateTo) }

                // 玩家端二级交易与详情页
                composable(AppRoutes.P09) { PriceSheetScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P10) { SearchScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P11) { ProductDetailScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P12) { CartScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P13) { CheckoutScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P14) { CashierScreen(store, goBack, navigateTo, paymentLab) }
                composable(AppRoutes.P15) { PaySuccessScreen(store, navigateTo) }
                composable(AppRoutes.P17) { MyOrdersScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P18) { TalentProfileScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P22) { ChatRoomScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P23) { AnnouncementsScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P23_DETAIL) { AnnouncementDetailScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P24) { RankingScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P25_VIP) { VipPrivilegesScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P26) { PersonalProfileScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P26_GAME) { GameCardsScreen(store, goBack) }
                composable(AppRoutes.P26_FAV) { SavedProductsScreen(store, goBack, navigateTo) }

                // 设置 / 资料逐项独立子页 / 合规独立页
                composable(AppRoutes.P28) { SettingsScreen(store, goBack, navigateTo, BuildConfig.VERSION_NAME) }
                composable(AppRoutes.P28_E) { EditProfileScreen(store, goBack, navigateTo) }
                composable(AppRoutes.P28_AV) { EditAvatarScreen(store, goBack) }
                composable(AppRoutes.P28_BG) { EditBgScreen(store, goBack) }
                composable(AppRoutes.P28_U) { EditUsernameScreen(store, goBack) }
                composable(AppRoutes.P28_SEX) { EditGenderScreen(store, goBack) }
                composable(AppRoutes.P28_BDAY) { EditBirthdayScreen(store, goBack) }
                composable(AppRoutes.P28_CITY) { EditCityScreen(store, goBack) }
                composable(AppRoutes.P28_BIO) { EditBioScreen(store, goBack) }
                composable(AppRoutes.P28_ARCHIVE) { OrderArchiveScreen(store, goBack) { navigateTo(AppRoutes.P28_FB) } }
                composable(AppRoutes.P28_G) {
                    val app = LocalContext.current.applicationContext
                    PushSettingsScreen(store, goBack, { mode, enabled ->
                        DevicePush.preference(app, store, mode, enabled)
                    }) { mode, enabled ->
                        DevicePush.Controls(store, mode, enabled)
                    }
                }
                composable(AppRoutes.P28_F) {
                    AccountSecurityScreen(store, goBack, { navigateTo("account_reset") }) { phone, code, update ->
                        SmsCodeField(store, phone, "DELETE", code, update)
                    }
                }
                composable("account_reset") { LoginScreen(store, goBack, navigateTo, resetOnly = true) }
                composable(AppRoutes.P28_PERM) { SystemPermsScreen(store, goBack) }
                composable(AppRoutes.P28_FB) { FeedbackScreen(store, goBack) }
                composable(AppRoutes.P28_ABOUT) {
                    val ctx = LocalContext.current
                    AboutAppScreen(store, goBack, navigateTo, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
                        agreement, reloadPolicy, onOfferUpdate = onOfferUpdate,
                        hotUpdateStatus = HotUpdateManager.statusSummary(ctx))
                }
                composable(AppRoutes.P28_AGREE) { UserAgreementScreen(goBack, agreement) }
                composable(AppRoutes.P28_PRIV) { PrivacyPolicyScreen(goBack, agreement) }

                // 达人工作台二级页
                composable(AppRoutes.W0) { BoosterOnboardingScreen(store, goBack, navigateTo) }
                workspace(AppRoutes.W3, AccountRole.TALENT) { BoosterFulfillScreen(store, goBack, navigateTo) }
                workspace(AppRoutes.W8, AccountRole.TALENT) { BoosterEditProfileScreen(store, goBack) }
                workspace(AppRoutes.W13, AccountRole.TALENT) { BoosterScheduleScreen(store, goBack) }

                // 商家工作台二级页 + 推广员
                composable(AppRoutes.M0) { MerchantOnboardingScreen(store, goBack) }
                workspace(AppRoutes.M1_2, AccountRole.MERCHANT) { MerchantInviteScreen(store, goBack) }
                workspace(AppRoutes.M1_3, AccountRole.MERCHANT) { MerchantDecorScreen(store, goBack) }
                workspace(AppRoutes.M1_5, AccountRole.MERCHANT) { MerchantVoicePolicyScreen(store, goBack) }
                workspace(AppRoutes.M2_NEW, AccountRole.MERCHANT) { MerchantCreateProxyOrderScreen(store, goBack) }
                workspace(AppRoutes.M3_2, AccountRole.MERCHANT) { MerchantCsChatScreen(store, goBack, navigateTo) }
                workspace(AppRoutes.M4_NEW, AccountRole.MERCHANT) { MerchantPublishSkuScreen(store, goBack) }
                workspace(AppRoutes.PR1, AccountRole.PROMOTER) { PromoterDashboardScreen(store, goBack, navigateTo) }
            }

            // Three-Mode Native Bottom Bar:
            // - Player Side: Bespoke 3D Glossy Tab Icons + Per-Tab Click Micro-Animations + Clean Halo Badge
            // - Talent / Merchant Backends: Clean Minimalist Linear Icons
            when (currentRoute) {
                AppRoutes.T1_OFF -> {
                    StoreBottomBar(AppRoutes.T1, store.unreadMsg, navigateTo)
                }
                SHELL_TALENT -> {
                    WorkbenchBottomBar(
                        items = listOf(
                            WorkbenchTabItem(AppRoutes.W1, "大厅", Icons.Rounded.Bolt, Icons.Rounded.Bolt, store.hallOrders.size.takeIf { it > 0 }?.toString()),
                            WorkbenchTabItem(AppRoutes.W2, "订单", Icons.AutoMirrored.Rounded.ListAlt, Icons.AutoMirrored.Rounded.ListAlt),
                            WorkbenchTabItem(AppRoutes.W6, "消息", Icons.Rounded.ChatBubble, Icons.Outlined.ChatBubbleOutline),
                            WorkbenchTabItem(AppRoutes.W7, "我的", Icons.Rounded.Person, Icons.Outlined.Person)
                        ),
                        activeRoute = activeTalentTab,
                        onSelect = navigateTo
                    )
                }
                SHELL_MERCHANT -> {
                    WorkbenchBottomBar(
                        items = listOf(
                            WorkbenchTabItem(AppRoutes.M1, "工作台", Icons.Rounded.Storefront, Icons.Rounded.Storefront),
                            WorkbenchTabItem(AppRoutes.M2, "订单", Icons.AutoMirrored.Rounded.ListAlt, Icons.AutoMirrored.Rounded.ListAlt, store.merchantRefunds.size.takeIf { it > 0 }?.toString()),
                            WorkbenchTabItem(AppRoutes.M3, "客服", Icons.Rounded.HeadsetMic, Icons.Rounded.HeadsetMic, store.csQueue.size.takeIf { it > 0 }?.toString()),
                            WorkbenchTabItem(AppRoutes.M4, "商品", Icons.Rounded.Inventory2, Icons.Rounded.Inventory2),
                            WorkbenchTabItem(AppRoutes.M5, "我的", Icons.Rounded.Dashboard, Icons.Rounded.Dashboard)
                        ),
                        activeRoute = activeMerchantTab,
                        onSelect = navigateTo
                    )
                }
            }
        }

        // Global Frosted-White Top Toast Overlay
        FrostedTopToastHost(toast = store.activeToast)

        // Global Blur-Scale Modal Dialog (1:1 blur-scale-modal-dialog.tsx)
        UnifiedConfirmDialog(state = store.activeDialog, onDismiss = { store.dismissDialog() })

        // Global Unified 1-Tap Role & Workspace Switcher Sheet
        if (store.showRoleSwitcherSheet) {
            RoleSwitcherSheet(
                currentRole = store.accountRole,
                allowed = store::allows,
                onDismiss = { store.showRoleSwitcherSheet = false },
                onSelectRole = { role, targetRoute ->
                    navigateTo(targetRoute)
                }
            )
        }

        // Global Ink Drop Circular Theme Flip Overlay (1:1 ink-drop-circular-theme-flip.tsx)
        InkDropThemeOverlay(
            triggerSeq = store.themeFlipSeq,
            originX = store.themeFlipOriginX.toFloat(),
            originY = store.themeFlipOriginY.toFloat(),
            targetDark = !store.isDarkTheme,
            onApplyTheme = { store.isDarkTheme = !store.isDarkTheme }
        )
    }
    }
}

private class TabDirectionTracker(var lastTab: String, var lastIdx: Int, var dir: Float = 1f)

/**
 * 持久化多 Tab 渲染容器（100% 不透明 GPU 层级水平切换 · 零闪白 · 零整页刷新感）：
 * - 已访问的 Tab 常驻内存且保持滚动位置，不重建；
 * - 切换时旧页保持 alpha=1 在下层微移，新页 100% 不透明在上层顺滑滑入（彻底消除白底半透明闪烁）；
 * - 动画进度仅在 graphicsLayer 绘制阶段读取，切换全程 0 重组。
 */
@Composable
private fun PersistentTabContainer(
    activeTab: String,
    visited: Map<String, Boolean>,
    foreground: Boolean = true,
    tabs: List<String>,
    content: @Composable (String) -> Unit
) {
    val activeIdx = tabs.indexOf(activeTab).coerceAtLeast(0)
    val tracker = remember { TabDirectionTracker(activeTab, activeIdx) }
    var previousTab by remember { mutableStateOf<String?>(null) }
    var animStartedForTab by remember { mutableStateOf(activeTab) }
    val transitionAnim = remember { Animatable(1f) }
    val smoothEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }

    if (activeTab != tracker.lastTab) {
        previousTab = tracker.lastTab
        tracker.dir = if (activeIdx >= tracker.lastIdx) 1f else -1f
        tracker.lastTab = activeTab
        tracker.lastIdx = activeIdx
    }

    LaunchedEffect(activeTab) {
        if (previousTab != null) {
            transitionAnim.snapTo(0f)
            animStartedForTab = activeTab
            transitionAnim.animateTo(1f, tween(durationMillis = 220, easing = smoothEase))
            previousTab = null
        } else {
            animStartedForTab = activeTab
        }
    }

    val navDir = tracker.dir
    val density = LocalDensity.current
    val enterSlidePx = with(density) { 26.dp.toPx() }
    val exitSlidePx = with(density) { 14.dp.toPx() }

    Box(modifier = Modifier.fillMaxSize().background(AppColors.BgCanvas)) {
        tabs.forEach { tab ->
            if (visited[tab] == true) {
                key(tab) {
                    val isSelected = tab == activeTab
                    val isOutgoing = tab == previousTab && !isSelected
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(if (isSelected) 2f else if (isOutgoing) 1f else 0f)
                            .graphicsLayer {
                                val p = if ((isSelected || isOutgoing) && animStartedForTab == activeTab) transitionAnim.value else 0f
                                when {
                                    isSelected -> {
                                        alpha = 1f
                                        translationX = if (previousTab != null) navDir * (1f - p) * enterSlidePx else 0f
                                    }
                                    isOutgoing -> {
                                        alpha = 1f
                                        translationX = -navDir * p * exitSlidePx
                                    }
                                    else -> {
                                        alpha = 0f
                                        translationX = 100_000f
                                    }
                                }
                            }
                    ) {
                        CompositionLocalProvider(LocalTabActive provides (foreground && isSelected)) {
                            content(tab)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreBottomBar(activePlayerTab: String, unread: Boolean, navigateTo: (String) -> Unit) {
    Player3DBottomBar(
        items = listOf(
            Player3DTabItem(AppRoutes.T1, "首页", NavTabIconKind.HOME),
            Player3DTabItem(AppRoutes.T2, "分类", NavTabIconKind.CATEGORY),
            Player3DTabItem(AppRoutes.T3, "达人", NavTabIconKind.TALENT),
            Player3DTabItem(AppRoutes.T4, "消息", NavTabIconKind.MESSAGE, if (unread) "1" else null),
            Player3DTabItem(AppRoutes.T5, "我的", NavTabIconKind.MINE)
        ),
        activeRoute = activePlayerTab,
        onSelect = navigateTo
    )
}

private data class Player3DTabItem(
    val route: String,
    val label: String,
    val kind: NavTabIconKind,
    val badge: String? = null
)

@Composable
private fun Player3DBottomBar(
    items: List<Player3DTabItem>,
    activeRoute: String,
    onSelect: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val tapTriggers = remember { mutableStateMapOf<String, Int>() }

    Column(modifier = Modifier.fillMaxWidth().background(AppColors.BgCanvas).navigationBarsPadding()) {
        HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val active = item.route == activeRoute
                val trigger = tapTriggers[item.route] ?: 0
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .tactileClickable(
                            shape = IosRoundedShape(12.dp),
                            pressedScale = 1f,
                            hapticEnabled = false
                        ) {
                            tapTriggers[item.route] = trigger + 1
                            if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(item.route)
                        }
                        .padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    // Generous 48dp icon slot so badge NEVER overlaps/sticks onto the nav icon!
                    Box(
                        modifier = Modifier.width(48.dp).height(30.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        KookStyleNavIcon(
                            kind = item.kind,
                            active = active,
                            trigger = trigger,
                            size = AppIconSizes.NavTab,
                            darkMode = AppColors.darkMode
                        )
                        if (!item.badge.isNullOrBlank()) {
                            TabBadgePill(
                                text = item.badge,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = (-3).dp, y = (-2).dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        fontSize = 10.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) AppColors.InkPrimary else AppColors.InkMuted
                    )
                }
            }
        }
    }
}

private data class WorkbenchTabItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badge: String? = null
)

@Composable
private fun WorkbenchBottomBar(
    items: List<WorkbenchTabItem>,
    activeRoute: String,
    onSelect: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Column(modifier = Modifier.fillMaxWidth().background(AppColors.BgCanvas).navigationBarsPadding()) {
        HorizontalDivider(thickness = 0.6.dp, color = AppColors.BorderHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val active = item.route == activeRoute
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .tactileClickable(
                            shape = IosRoundedShape(12.dp),
                            pressedScale = 0.92f,
                            hapticEnabled = false
                        ) {
                            if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(item.route)
                        }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier.width(46.dp).height(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (active) item.selectedIcon else item.unselectedIcon,
                            contentDescription = item.label,
                            tint = if (active) AppColors.InkPrimary else AppColors.InkMuted,
                            modifier = Modifier.size(AppIconSizes.NavTab)
                        )
                        if (!item.badge.isNullOrBlank()) {
                            TabBadgePill(
                                text = item.badge,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = (-3).dp, y = (-2).dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        fontSize = 10.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) AppColors.InkPrimary else AppColors.InkMuted
                    )
                }
            }
        }
    }
}

/**
 * 大厂规范未读红点徽章：自带 1.5dp 纯白描边隔离圈 + 零字体上下留白偏移，绝不与底栏图标粘连。
 */
@Composable
private fun TabBadgePill(
    text: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .widthIn(min = 17.dp)
            .height(17.dp)
            .clip(CircleShape)
            .background(AppColors.Crimson)
            .border(1.5.dp, AppColors.BgSurface, CircleShape)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = TextStyle(
                fontSize = 9.5.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1
        )
    }
}
