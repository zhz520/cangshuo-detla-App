package cn.zhanxingge.club.core.network

import java.text.Normalizer

/** Opaque first-party text; intentionally not a URI or a private club join code. */
private const val RECRUITMENT_TAG = "ZGX-REFERRAL:1:"
private fun recruitmentCode(value: String): String? {
    if (value.length !in 2..32 || value.codePointCount(0, value.length) !in 2..16 ||
        !Normalizer.isNormalized(value, Normalizer.Form.NFKC)) return null
    return value.takeIf { code -> code.codePoints().allMatch {
        it in 'a'.code..'z'.code || it in 'A'.code..'Z'.code || it in '0'.code..'9'.code ||
            Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN
    } }
}
fun recruitmentQrPayload(code: String): String? = recruitmentCode(code)?.let { RECRUITMENT_TAG + it }

fun recruitmentQrCode(raw: String): String? =
    if (raw.length <= RECRUITMENT_TAG.length + 32 && raw.startsWith(RECRUITMENT_TAG))
        recruitmentCode(raw.removePrefix(RECRUITMENT_TAG))
    else null

/** One explicit local import, scoped to the immutable account/store client and not persisted. */
class RecruitmentImport(private val owner: ClubApi, private val elapsed: () -> Long) {
    class Ticket internal constructor(internal val started: Long)
    private var ticket: Ticket? = null
    private var prepared: String? = null

    private fun current(active: ClubApi) = owner === active && active.playerSession
    fun alive(active: ClubApi, expected: Ticket): Boolean =
        current(active) && ticket === expected && elapsed() - expected.started in 0L until 30_000L

    fun begin(active: ClubApi, admitted: Boolean): Ticket? {
        if (!current(active) || !admitted) return null
        clear()
        return Ticket(elapsed()).also { ticket = it }
    }

    fun receive(active: ClubApi, expected: Ticket, raw: String?): Boolean {
        if (!alive(active, expected) || prepared != null) return false
        prepared = raw?.let(::recruitmentQrCode)
        return prepared != null
    }

    fun take(active: ClubApi, expected: Ticket, admitted: Boolean): String? {
        if (!alive(active, expected)) return null
        val result = prepared?.takeIf { admitted }
        clearIfCurrent(expected)
        return result
    }

    fun clearIfCurrent(expected: Ticket): Boolean {
        if (ticket !== expected) return false
        clear()
        return true
    }

    fun clear() { ticket = null; prepared = null }
}
