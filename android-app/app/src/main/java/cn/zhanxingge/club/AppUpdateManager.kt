package cn.zhanxingge.club

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import cn.zhanxingge.club.core.network.AndroidRelease
import cn.zhanxingge.club.core.network.HotConfig
import cn.zhanxingge.club.core.network.HotPatch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

sealed interface ApkDownloadState {
    data object Idle : ApkDownloadState
    data class Downloading(val downloaded: Long, val total: Long) : ApkDownloadState
    data class Ready(val file: File) : ApkDownloadState
    data class Failed(val message: String) : ApkDownloadState
}

object AppUpdateManager {
    private const val PREF_NAME = "app_update_state"
    private const val KEY_DISMISSED_CODE = "dismissed_version_code"

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isDismissed(context: Context, versionCode: Int): Boolean =
        prefs(context).getInt(KEY_DISMISSED_CODE, 0) == versionCode

    fun dismiss(context: Context, versionCode: Int) {
        prefs(context).edit().putInt(KEY_DISMISSED_CODE, versionCode).apply()
    }

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        release: AndroidRelease,
        onProgress: (Long, Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        require(release.hasDirectPackage) { "未配置有效的 HTTPS 安装包与 SHA-256 摘要" }
        val dir = File(context.applicationContext.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "${release.apkSha256}.apk")
        val part = File(dir, "${release.apkSha256}.part")

        if (target.isFile && sha256(target) == release.apkSha256) {
            verifyApkIdentity(context, target, release)
            return@withContext target
        }

        val conn = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = false
            requestMethod = "GET"
        }
        try {
            val status = conn.responseCode
            if (status != 200) throw IOException("下载失败（HTTP $status）")
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                    out.flush()
                }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (actualSha != release.apkSha256) {
                part.delete()
                throw SecurityException("安装包 SHA-256 校验失败，已终止安装")
            }
            if (release.apkBytes > 0L && downloaded != release.apkBytes) {
                part.delete()
                throw IOException("安装包大小不匹配，请重试")
            }
            verifyApkIdentity(context, part, release)
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) throw IOException("保存安装包失败")
            // Clean up older cached APKs
            dir.listFiles()?.filter { it.name != target.name }?.forEach { it.delete() }
            target
        } catch (t: Throwable) {
            part.delete()
            throw t
        } finally {
            conn.disconnect()
        }
    }

    private fun verifyApkIdentity(context: Context, apk: File, release: AndroidRelease) {
        val pm = context.applicationContext.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0
        @Suppress("DEPRECATION")
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw SecurityException("无法解析安装包信息")
        if (archive.packageName != context.packageName) {
            throw SecurityException("安装包应用标识不匹配")
        }
        if (!release.matchesArchiveVersion(PackageInfoCompat.getLongVersionCode(archive))) {
            throw SecurityException("安装包版本码与已发布版本不一致，已终止安装")
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val currentSigs = installed.signingInfo?.apkContentsSigners?.map { sha256Bytes(it.toByteArray()) }?.toSet().orEmpty()
            val nextSigs = archive.signingInfo?.apkContentsSigners?.map { sha256Bytes(it.toByteArray()) }?.toSet().orEmpty()
            if (currentSigs.isNotEmpty() && nextSigs.isNotEmpty() && currentSigs != nextSigs) {
                throw SecurityException("安装包签名证书与当前应用不一致")
            }
        }
    }

    /** Returns true if system installer was launched, false if user was redirected to unknown-source permission settings. */
    suspend fun installApk(context: Context, apk: File, release: AndroidRelease): Boolean {
        // Recheck the immutable advertised version even on retry after an installer permission prompt.
        withContext(Dispatchers.IO) { verifyApkIdentity(context, apk, release) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val perm = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(perm)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        return true
    }

    fun openFallbackBrowser(context: Context, url: String) {
        if (!url.startsWith("https://")) return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    internal fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256Bytes(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

/**
 * L1 远程配置热更新 + L2 原生热修复补丁管理器（含版本清理与连续启动崩溃熔断保护）。
 */
object HotUpdateManager {
    private const val PREF_NAME = "hot_update_state"
    private const val KEY_CFG_VER = "hot_config_version"
    private const val KEY_CFG_JSON = "hot_config_json"
    private const val KEY_BASE_CODE = "patch_base_code"
    private const val KEY_STAGED_VER = "patch_staged_version"
    private const val KEY_STAGED_FILE = "patch_staged_file"
    private const val KEY_CRASH_COUNT = "patch_boot_crash_count"
    private const val KEY_BLOCKED_VER = "patch_blocked_version"

    private val _configVersion = MutableStateFlow(0)
    val configVersion: StateFlow<Int> = _configVersion
    private val _config = MutableStateFlow(JsonObject(emptyMap()))
    val config: StateFlow<JsonObject> = _config
    private val _stagedPatchVersion = MutableStateFlow(0)
    val stagedPatchVersion: StateFlow<Int> = _stagedPatchVersion

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** 启动阶段调用：清理跨版本旧补丁，若同一补丁连续 2 次未完成健康启动则自动熔断回滚。 */
    fun guardStartup(context: Context, currentVersionCode: Int) {
        val p = prefs(context)
        val savedBase = p.getInt(KEY_BASE_CODE, 0)
        val dir = File(context.applicationContext.filesDir, "hotpatches")
        if (savedBase != 0 && savedBase != currentVersionCode) {
            dir.deleteRecursively()
            p.edit()
                .putInt(KEY_BASE_CODE, currentVersionCode)
                .remove(KEY_STAGED_VER).remove(KEY_STAGED_FILE)
                .putInt(KEY_CRASH_COUNT, 0).remove(KEY_BLOCKED_VER)
                .apply()
        } else if (savedBase == 0) {
            p.edit().putInt(KEY_BASE_CODE, currentVersionCode).apply()
        }

        // Load persisted L1 hot config immediately
        _configVersion.value = p.getInt(KEY_CFG_VER, 0)
        runCatching {
            val raw = p.getString(KEY_CFG_JSON, null)
            if (!raw.isNullOrBlank()) _config.value = Json.parseToJsonElement(raw) as JsonObject
        }

        val staged = p.getInt(KEY_STAGED_VER, 0)
        if (staged > 0) {
            val crashes = p.getInt(KEY_CRASH_COUNT, 0) + 1
            if (crashes >= 2) {
                // Circuit breaker: roll back and blacklist faulty patch
                dir.deleteRecursively()
                p.edit()
                    .remove(KEY_STAGED_VER).remove(KEY_STAGED_FILE)
                    .putInt(KEY_CRASH_COUNT, 0)
                    .putInt(KEY_BLOCKED_VER, staged)
                    .apply()
                _stagedPatchVersion.value = 0
            } else {
                p.edit().putInt(KEY_CRASH_COUNT, crashes).apply()
                _stagedPatchVersion.value = staged
            }
        }
    }

    /** 首帧稳定渲染后调用，清除崩溃计数。 */
    fun markStartupHealthy(context: Context) {
        prefs(context).edit().putInt(KEY_CRASH_COUNT, 0).apply()
    }

    /** 立即生效 L1 远程热配置（零重启）。 */
    fun applyHotConfig(context: Context, hot: HotConfig) {
        val p = prefs(context)
        if (hot.patchVersion >= p.getInt(KEY_CFG_VER, 0)) {
            p.edit()
                .putInt(KEY_CFG_VER, hot.patchVersion)
                .putString(KEY_CFG_JSON, hot.configJson.toString())
                .apply()
            _configVersion.value = hot.patchVersion
            _config.value = hot.configJson
        }
    }

    /** 后台静默下载并校验 L2 原生热修复补丁，校验通过后暂存供下次冷启加载。 */
    suspend fun syncHotPatch(context: Context, currentVersionCode: Int, patch: HotPatch) = withContext(Dispatchers.IO) {
        if (patch.baseVersionCode != currentVersionCode) return@withContext
        val p = prefs(context)
        if (p.getInt(KEY_BLOCKED_VER, 0) == patch.patchVersion) return@withContext
        if (p.getInt(KEY_STAGED_VER, 0) >= patch.patchVersion) return@withContext

        val dir = File(context.applicationContext.filesDir, "hotpatches").apply { mkdirs() }
        val part = File(dir, "v${patch.baseVersionCode}_p${patch.patchVersion}.part")
        val target = File(dir, "v${patch.baseVersionCode}_p${patch.patchVersion}.patch")
        val conn = (URL(patch.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = false
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode != 200) return@withContext
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        downloaded += read
                    }
                    out.flush()
                }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (actualSha != patch.patchSha256 || (patch.patchBytes > 0L && downloaded != patch.patchBytes)) {
                part.delete()
                return@withContext
            }
            if (target.exists()) target.delete()
            if (part.renameTo(target)) {
                dir.listFiles()?.filter { it.name != target.name }?.forEach { it.delete() }
                p.edit()
                    .putInt(KEY_BASE_CODE, currentVersionCode)
                    .putInt(KEY_STAGED_VER, patch.patchVersion)
                    .putString(KEY_STAGED_FILE, target.absolutePath)
                    .putInt(KEY_CRASH_COUNT, 0)
                    .apply()
                _stagedPatchVersion.value = patch.patchVersion
            }
        } catch (_: Throwable) {
            part.delete()
        } finally {
            conn.disconnect()
        }
    }

    fun statusSummary(context: Context): String {
        val p = prefs(context)
        val cfg = p.getInt(KEY_CFG_VER, 0)
        val patch = p.getInt(KEY_STAGED_VER, 0)
        return when {
            cfg > 0 && patch > 0 -> "配置 #$cfg · 补丁 #$patch"
            cfg > 0 -> "热配置 #$cfg"
            patch > 0 -> "热修复 #$patch（重启生效）"
            else -> "未应用补丁"
        }
    }
}
