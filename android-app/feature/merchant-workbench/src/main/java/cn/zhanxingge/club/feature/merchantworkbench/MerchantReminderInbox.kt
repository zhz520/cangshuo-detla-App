package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.zhanxingge.club.core.designsystem.components.SettingRowItem
import cn.zhanxingge.club.core.designsystem.components.SurfaceCard
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.AppLiveStore
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*

// Private, foreground-only inbox. Reading a notice never performs the business
// action. Do not persist it across an account, club or workspace change.
@Composable
internal fun MerchantReminderInbox(store: AppLiveStore) {
    val current=store.api
    if(store.demo || !current.signedIn || current.club<=0 || store.staffDutyOnline==false) return
    key(current,store.staffDutyOnline) {
        val client=remember { current.at(current.club,Mode.MERCHANT_MODE) }
        val feed=remember { MerchantReminderFeed(client) }
        val lifecycle=LocalLifecycleOwner.current.lifecycle
        val scope=rememberCoroutineScope()
        var unread by remember { mutableStateOf<List<MerchantReminderFeed.Notice>?>(null) }
        var failed by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var revision by remember { mutableIntStateOf(0) }
        DisposableEffect(client) { onDispose { client.close() } }
        LaunchedEffect(lifecycle,revision) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    while(isActive) {
                        try {
                            unread=feed.unread()
                            failed=false
                        } catch(e: CancellationException) { throw e }
                        catch(_: Exception) { unread=null;failed=true }
                        delay(60_000)
                    }
                } finally { unread=null;failed=false }
            }
        }
        if(failed) {
            SettingRowItem("在岗提醒暂不可用",trailingText="重试",onClick={ revision++ })
        } else unread?.takeIf { it.isNotEmpty() }?.let { items ->
            SurfaceCard {
                Text("在岗提醒",fontSize=14.sp,color=AppColors.InkPrimary)
                items.take(5).forEach { item ->
                    val label=when(item.category) {
                        "TEAM" -> "组队超时，请查看派单"
                        "LOCK" -> "锁客即将到期，请跟进"
                        else -> "有提现申请待审核"
                    }
                    SettingRowItem(label,subtitle=item.time,trailingText="标为已读",showChevron=false,
                        onClick={
                            if(!busy && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                busy=true
                                scope.launch {
                                    try { feed.markRead(item) }
                                    catch(e: CancellationException) { throw e }
                                    catch(e: Exception) {
                                        store.showToast((e as? Rejected)?.message ?: "未确认已读，正在刷新")
                                    } finally { busy=false;revision++ }
                                }
                            }
                        })
                }
                if(items.size>5) Text("处理后显示更多未读提醒",fontSize=12.sp,color=AppColors.InkMuted)
            }
        }
    }
}
