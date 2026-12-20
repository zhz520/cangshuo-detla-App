package cn.zhanxingge.club.core.network

import java.net.URI
import java.text.Normalizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private fun isInvite(value: String): Boolean {
    if (value.codePointCount(0, value.length) !in 2..16) return false
    return value.codePoints().allMatch { point ->
        point in 'a'.code..'z'.code || point in 'A'.code..'Z'.code || point in '0'.code..'9'.code ||
            Character.UnicodeScript.of(point) == Character.UnicodeScript.HAN
    }
}

/** No URL is fetched. Only the same customer token accepted by resolve-invite leaves the device. */
fun invitationCode(raw: String, linkOnly: Boolean = false): String? {
    if (raw.length !in 2..256 || raw.any { it.isISOControl() }) return null
    val text = raw.trim()
    val value = when {
        text.startsWith("https://", ignoreCase = true) -> {
            val uri = runCatching { URI(text) }.getOrNull() ?: return null
            if (!uri.rawAuthority.equals("club.idcgov.cn", ignoreCase = true) ||
                uri.rawQuery != null || uri.rawFragment != null ||
                !uri.rawPath.orEmpty().startsWith("/s/")) return null
            uri.path.removePrefix("/s/")
        }
        linkOnly -> return null
        else -> text.removePrefix("/s/")
    }
    if (value.any { it.isISOControl() }) return null
    return Normalizer.normalize(value, Normalizer.Form.NFKC)
        .filterNot { it.isWhitespace() }
        .takeIf(::isInvite)
}

fun JsonElement.officialVisit(club: Long) = club > 0L && club == num("officialExperienceClubId") &&
    club == num("lastActiveClubId") && ((this as? JsonObject)?.get("clubs") as? JsonArray)?.isEmpty() == true

fun JsonElement.canRefer(club: Long, signedIn: Boolean) = signedIn && club > 0L &&
    club == num("lastActiveClubId") && (this as? JsonObject)?.get("externalPromoter") == JsonPrimitive(true)

// A public bootstrap (including its demo id) never establishes a logged-in app session.
fun JsonElement.authenticatedBootstrap() = (this as? JsonObject)?.get("identities") is JsonArray

fun JsonElement.demoTitleFor(club: Long): String? {
    if (!authenticatedBootstrap() || !officialVisit(club)) return null
    val config = child("entryConfig")
    val card = config.child("officialDemoCard")
    if (config["officialDemoEnabled"] != JsonPrimitive(true) || card.num("clubId") != club) return null
    return card.str("name").trim().takeIf(String::isNotBlank)
}
