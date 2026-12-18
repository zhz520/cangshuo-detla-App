package cn.zhanxingge.club.core.network

import java.io.IOException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class PolicyUnavailable : IOException("无法核验当前协议或版本要求，请重试")

/** Revision 1 ships inside the APK. A published revision must carry both complete plain-text documents. */
@ConsistentCopyVisibility
data class AppAgreement private constructor(val version: String, val terms: String, val privacy: String) {
    val bundled get() = version == "1"
    private val sequence get() = if (bundled) 0L else version.substringAfter('-').substringBefore('-').toLong()

    fun replaces(previous: AppAgreement): Boolean {
        if (this == previous) return false
        if (sequence <= previous.sequence) throw PolicyUnavailable()
        return true
    }

    companion object {
        val bundledCopy = AppAgreement("1", "", "")
        fun published(version: String, terms: String, privacy: String): AppAgreement {
            if (!version.matches(Regex("policy-[1-9][0-9]{0,18}-[0-9a-f]{16}")) ||
                version.substringAfter('-').substringBefore('-').toLongOrNull() == null ||
                terms.isBlank() || privacy.isBlank() || terms.length > 7500 || privacy.length > 7500)
                throw PolicyUnavailable()
            return AppAgreement(version, terms, privacy)
        }
    }
}

enum class ReleaseAction { REQUIRED, OFFER, CURRENT, OUTSIDE_ROLLOUT }

data class AndroidRelease(
    val minimumCode: Int, val latestCode: Int, val latestName: String, val notes: String, val eligible: Boolean,
    val updateRequired: Boolean = false,
    val updateMode: String = if (updateRequired || minimumCode > 0) "MANDATORY" else "OPTIONAL",
    val downloadUrl: String = "",
    val apkSha256: String = "",
    val apkBytes: Long = 0L
) {
    fun action(installed: Int): ReleaseAction = when {
        updateRequired || installed < minimumCode -> ReleaseAction.REQUIRED
        !eligible -> ReleaseAction.OUTSIDE_ROLLOUT
        installed < latestCode -> ReleaseAction.OFFER
        else -> ReleaseAction.CURRENT
    }
    fun matchesArchiveVersion(archiveVersionCode: Long): Boolean =
        latestCode > 0 && archiveVersionCode == latestCode.toLong()

    val hasDirectPackage: Boolean
        get() = downloadUrl.startsWith("https://") && apkSha256.matches(Regex("[0-9a-f]{64}"))
}

data class HotConfig(
    val patchVersion: Int,
    val configJson: JsonObject,
    val notes: String = ""
)

data class HotPatch(
    val baseVersionCode: Int,
    val patchVersion: Int,
    val downloadUrl: String,
    val patchSha256: String,
    val patchSignature: String = "",
    val patchBytes: Long = 0L,
    val notes: String = ""
)

data class HotUpdatePolicy(
    val config: HotConfig? = null,
    val patch: HotPatch? = null
)

data class AndroidPolicy(
    val agreement: AppAgreement,
    val release: AndroidRelease,
    val hotUpdate: HotUpdatePolicy = HotUpdatePolicy()
)

private fun JsonObject.textValue(key: String): String =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw PolicyUnavailable()

private fun JsonObject.optText(key: String): String =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

private fun JsonObject.optLong(key: String): Long =
    str(key).toLongOrNull()?.takeIf { it >= 0L } ?: 0L

private fun JsonObject.buildNumber(key: String): Int =
    str(key).toIntOrNull()?.takeIf { it >= 0 } ?: throw PolicyUnavailable()

/** Only bootstrap can supply these policies. No arbitrary HTTP URL or client-side rollout calculation. */
fun JsonElement.androidPolicy(): AndroidPolicy {
    val bootstrap = this as? JsonObject ?: throw PolicyUnavailable()
    val version = bootstrap.textValue("privacyVersion")
    val agreement = if ("agreement" !in bootstrap && version == "1") AppAgreement.bundledCopy else {
        val value = bootstrap["agreement"] as? JsonObject ?: throw PolicyUnavailable()
        if (value.textValue("version") != version) throw PolicyUnavailable()
        AppAgreement.published(version, value.textValue("terms"), value.textValue("privacy"))
    }
    val release = bootstrap["version"] as? JsonObject ?: throw PolicyUnavailable()
    val latest = release.buildNumber("latestCode")
    // Until the first A10 release, the server supplies just the configured latest code and name.
    val governed = listOf("minimumCode", "eligible", "notes", "updateRequired").any { it in release }
    val minimum = if (governed) release.buildNumber("minimumCode") else 0
    val eligible = if (!governed) true else when (release["eligible"]) {
        JsonPrimitive(true) -> true
        JsonPrimitive(false) -> false
        else -> throw PolicyUnavailable()
    }
    val name = release.textValue("latestName")
    val notes = if (governed) release.textValue("notes") else ""
    if (minimum > latest || notes.length > 600 || name.length > 31 ||
        (eligible && (latest == 0 || name.isBlank() || (governed && notes.isBlank())))) throw PolicyUnavailable()
    val blocked = when (release["updateRequired"]) {
        null, JsonPrimitive(false) -> false
        JsonPrimitive(true) -> true
        else -> throw PolicyUnavailable()
    }
    val rawUrl = release.optText("downloadUrl")
    val rawSha = release.optText("apkSha256").lowercase()
    val safeUrl = if (rawUrl.startsWith("https://") && rawUrl.length <= 512) rawUrl else ""
    val safeSha = if (rawSha.matches(Regex("[0-9a-f]{64}"))) rawSha else ""
    val apkBytes = release.optLong("apkBytes")
    val mode = release.optText("updateMode").ifBlank { if (blocked || minimum > 0) "MANDATORY" else "OPTIONAL" }
    val visible = if (eligible) AndroidRelease(minimum, latest, name, notes, true, blocked, mode, safeUrl, safeSha, apkBytes)
        else AndroidRelease(minimum, minimum, "", "", false, blocked, mode)

    val hotObj = bootstrap["hotUpdate"] as? JsonObject
    val hotConfig = (hotObj?.get("config") as? JsonObject)?.let { c ->
        val pv = c.str("patchVersion").toIntOrNull()?.takeIf { it >= 1 } ?: return@let null
        val cj = c["configJson"] as? JsonObject ?: JsonObject(emptyMap())
        HotConfig(pv, cj, c.optText("notes"))
    }
    val hotPatch = (hotObj?.get("patch") as? JsonObject)?.let { p ->
        val base = p.str("baseVersionCode").toIntOrNull()?.takeIf { it >= 1 } ?: return@let null
        val pv = p.str("patchVersion").toIntOrNull()?.takeIf { it >= 1 } ?: return@let null
        val pUrl = p.optText("downloadUrl")
        val pSha = p.optText("patchSha256").lowercase()
        if (!pUrl.startsWith("https://") || !pSha.matches(Regex("[0-9a-f]{64}"))) return@let null
        HotPatch(base, pv, pUrl, pSha, p.optText("patchSignature"), p.optLong("patchBytes"), p.optText("notes"))
    }
    return AndroidPolicy(agreement, visible, HotUpdatePolicy(hotConfig, hotPatch))
}

/** A pending update is durable before it can be signed. Do not promote old or failed completions. */
class AgreementWrites(private val document: AppAgreement, pending: Boolean) {
    class Command internal constructor(val agreement: AppAgreement, val sign: Boolean)
    private var running: Command? = null
    var needsStaging = pending
        private set

    @Synchronized fun begin(sign: Boolean): Command? {
        if (running != null || sign == needsStaging) return null
        return Command(document, sign).also { running = it }
    }

    @Synchronized fun finish(command: Command, stored: Boolean): Boolean {
        if (running !== command) return false
        running = null
        if (stored && !command.sign) needsStaging = false
        return stored && command.sign
    }
}
