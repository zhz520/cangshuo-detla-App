package cn.zhanxingge.club

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.OutlineButton
import cn.zhanxingge.club.core.designsystem.components.PrimaryButton
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.designsystem.theme.XingGeTheme
import cn.zhanxingge.club.core.network.AndroidRelease
import cn.zhanxingge.club.core.network.AgreementWrites
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import cn.zhanxingge.club.core.network.AppAgreement
import cn.zhanxingge.club.core.network.PolicyUnavailable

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
    XingGeTheme {
        Column(Modifier.fillMaxSize().background(AppColors.BgCanvas).systemBarsPadding()
            .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("请先更新应用", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary)
            val target = if (release.minimumCode > BuildConfig.VERSION_CODE)
                "更新至构建号 ${release.minimumCode} 或更高版本。" else "安装可用的新版本后重试。"
            Text("当前版本 ${BuildConfig.VERSION_NAME}（构建号 ${BuildConfig.VERSION_CODE}）。请通过原安装渠道$target",
                color = AppColors.InkSecondary, lineHeight = 22.sp)
            if (release.eligible && release.notes.isNotBlank()) {
                Text("新版 ${release.latestName}", color = AppColors.InkPrimary, fontWeight = FontWeight.Bold)
                Text(release.notes, color = AppColors.InkSecondary, lineHeight = 22.sp)
            }
            PrimaryButton("重新检查", retry, modifier = Modifier.fillMaxWidth())
            OutlineButton("退出应用", exit, modifier = Modifier.fillMaxWidth())
        }
    }
}
