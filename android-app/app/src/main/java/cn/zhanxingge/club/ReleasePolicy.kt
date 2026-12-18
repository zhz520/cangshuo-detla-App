package cn.zhanxingge.club

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.XingGeTheme
import cn.zhanxingge.club.core.network.AgreementWrites
import cn.zhanxingge.club.core.network.AndroidRelease
import cn.zhanxingge.club.core.network.AppAgreement
import cn.zhanxingge.club.core.network.PolicyUnavailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun SharedPreferences.savedAgreement(): AppAgreement? {
    val version = getString("required", null) ?: return AppAgreement.bundledCopy
    if (version == AppAgreement.bundledCopy.version) return AppAgreement.bundledCopy
    return try {
        AppAgreement.published(version, getString("terms", null).orEmpty(), getString("privacy", null).orEmpty())
    } catch (_: PolicyUnavailable) { null }
}

internal fun SharedPreferences.Editor.storeAgreement(doc: AppAgreement): SharedPreferences.Editor =
    putString("required", doc.version).putString("terms", doc.terms).putString("privacy", doc.privacy)

internal suspend fun SharedPreferences.persistAgreement(command: AgreementWrites.Command): Boolean =
    withContext(Dispatchers.IO) {
        synchronized(this@persistAgreement) {
            val edit = edit().storeAgreement(command.agreement)
            if (command.sign) edit.putString("accepted", command.agreement.version) else edit.remove("accepted")
            val stored = runCatching { edit.commit() }.getOrDefault(false)
            // A failed commit may already be visible to another Activity in this process.
            if (!stored) runCatching { this@persistAgreement.edit().remove("accepted").commit() }
            stored
        }
    }

@Composable
internal fun MandatoryReleaseScreen(release: AndroidRelease, retry: () -> Unit, exit: () -> Unit) {
    BackHandler(onBack = exit)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember(release) { mutableStateOf<ApkDownloadState>(ApkDownloadState.Idle) }
    var permHint by remember { mutableStateOf(false) }
    var checkingReady by remember(release) { mutableStateOf(false) }

    fun startDownload() {
        if (!release.hasDirectPackage) return
        permHint = false
        state = ApkDownloadState.Downloading(0L, release.apkBytes)
        scope.launch {
            state = try {
                val apk = AppUpdateManager.downloadAndVerifyApk(context, release) { cur, tot ->
                    state = ApkDownloadState.Downloading(cur, tot)
                }
                val launched = AppUpdateManager.installApk(context, apk, release)
                permHint = !launched
                ApkDownloadState.Ready(apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApkDownloadState.Failed(e.message ?: "下载失败，请重试")
            }
        }
    }

    fun installReady(file: java.io.File) {
        if (checkingReady) return
        checkingReady = true
        scope.launch {
            try {
                permHint = !AppUpdateManager.installApk(context, file, release)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = ApkDownloadState.Failed(e.message ?: "安装包校验失败")
            } finally {
                checkingReady = false
            }
        }
    }

    XingGeTheme {
        Column(
            Modifier.fillMaxSize().background(AppColors.BgCanvas).systemBarsPadding()
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("发现重要更新", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
            val sizeLabel = AppUpdateManager.formatBytes(release.apkBytes).let { if (it.isNotEmpty()) " · $it" else "" }
            val nextInfo = if (release.latestName.isNotBlank()) "v${release.latestName}$sizeLabel" else "Build ${release.minimumCode}"
            Text("当前版本 v${BuildConfig.VERSION_NAME}，需升级至 $nextInfo 后继续使用。", color = AppColors.InkSecondary, lineHeight = 22.sp)
            if (release.eligible && release.notes.isNotBlank()) {
                Text(release.notes, color = AppColors.InkSecondary, lineHeight = 22.sp)
            }

            when (val s = state) {
                is ApkDownloadState.Downloading -> {
                    val progress = if (s.total > 0L) (s.downloaded.toFloat() / s.total).coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("下载中 ${(progress * 100).toInt()}%", fontSize = 13.sp, color = AppColors.InkMuted)
                }
                is ApkDownloadState.Ready -> {
                    if (permHint) Text("请先在系统设置允许本应用安装未知应用，然后点击立即安装。", fontSize = 13.sp, color = AppColors.InkSecondary)
                    PrimaryButton(if (checkingReady) "正在校验" else "立即安装", { installReady(s.file) }, modifier = Modifier.fillMaxWidth())
                }
                is ApkDownloadState.Failed -> {
                    Text(s.message, fontSize = 13.sp, color = AppColors.Crimson)
                    PrimaryButton("重新下载", { startDownload() }, modifier = Modifier.fillMaxWidth())
                }
                ApkDownloadState.Idle -> {
                    if (release.hasDirectPackage) {
                        PrimaryButton("立即更新", { startDownload() }, modifier = Modifier.fillMaxWidth())
                    } else {
                        PrimaryButton("重新检查", retry, modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            if (release.downloadUrl.startsWith("https://")) {
                OutlineButton("浏览器下载安装包", { AppUpdateManager.openFallbackBrowser(context, release.downloadUrl) }, modifier = Modifier.fillMaxWidth())
            }
            OutlineButton("退出应用", exit, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun OptionalUpdateDialog(release: AndroidRelease, onDismiss: (ignoreVersion: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember(release) { mutableStateOf<ApkDownloadState>(ApkDownloadState.Idle) }
    var permHint by remember { mutableStateOf(false) }
    var checkingReady by remember(release) { mutableStateOf(false) }

    fun startDownload() {
        if (!release.hasDirectPackage) {
            AppUpdateManager.openFallbackBrowser(context, release.downloadUrl)
            return
        }
        permHint = false
        state = ApkDownloadState.Downloading(0L, release.apkBytes)
        scope.launch {
            state = try {
                val apk = AppUpdateManager.downloadAndVerifyApk(context, release) { cur, tot ->
                    state = ApkDownloadState.Downloading(cur, tot)
                }
                val launched = AppUpdateManager.installApk(context, apk, release)
                permHint = !launched
                ApkDownloadState.Ready(apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApkDownloadState.Failed(e.message ?: "下载失败")
            }
        }
    }

    fun installReady(file: java.io.File) {
        if (checkingReady) return
        checkingReady = true
        scope.launch {
            try {
                permHint = !AppUpdateManager.installApk(context, file, release)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = ApkDownloadState.Failed(e.message ?: "安装包校验失败")
            } finally {
                checkingReady = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (state !is ApkDownloadState.Downloading) onDismiss(false) },
        title = {
            val sizeLabel = AppUpdateManager.formatBytes(release.apkBytes).let { if (it.isNotEmpty()) " ($it)" else "" }
            Text("发现新版本 v${release.latestName}$sizeLabel", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (release.notes.isNotBlank()) Text(release.notes, lineHeight = 20.sp, color = AppColors.InkSecondary)
                when (val s = state) {
                    is ApkDownloadState.Downloading -> {
                        val progress = if (s.total > 0L) (s.downloaded.toFloat() / s.total).coerceIn(0f, 1f) else 0f
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text("正在下载 ${(progress * 100).toInt()}%", fontSize = 12.sp, color = AppColors.InkMuted)
                    }
                    is ApkDownloadState.Ready -> {
                        if (permHint) Text("请授权安装权限后再次点击安装。", fontSize = 12.sp, color = AppColors.InkSecondary)
                    }
                    is ApkDownloadState.Failed -> Text(s.message, fontSize = 12.sp, color = AppColors.Crimson)
                    ApkDownloadState.Idle -> {}
                }
            }
        },
        confirmButton = {
            when (val s = state) {
                is ApkDownloadState.Downloading -> {}
                is ApkDownloadState.Ready -> PrimaryButton(if (checkingReady) "正在校验" else "立即安装", { installReady(s.file) })
                is ApkDownloadState.Failed -> PrimaryButton("重试", { startDownload() })
                ApkDownloadState.Idle -> PrimaryButton("立即更新", { startDownload() })
            }
        },
        dismissButton = {
            if (state !is ApkDownloadState.Downloading) {
                OutlineButton("暂不更新", { onDismiss(true) })
            }
        }
    )
}
