
package cn.zhanxingge.club.core.network

/** One foreground-service run. Do not announce backlog, replay, or responses after lease expiry. */
internal class DispatchWindow {
    data class Offer(val id: String, val permitted: Boolean, val assigned: Boolean)
    data class Decision(val keepListening: Boolean, val assigned: Boolean? = null,
                        val speechMs: Long = 0, val wakeMs: Long = 0)

    private val seen = mutableSetOf<String>()
    private var primed = false

    fun disconnect() { primed = false }

    fun accept(on: Boolean, remainingMs: Long, elapsedMs: Long, offers: List<Offer>): Decision {
        if (!on || elapsedMs < 0 || remainingMs <= elapsedMs) return Decision(false)
        val lease = remainingMs - elapsedMs
        val speechMs = (lease - 150L).coerceIn(0, 4_000L)
        val wakeMs = minOf(lease, 11_000L)
        val candidate = offers.firstOrNull { primed && it.permitted && it.id !in seen }
        seen.addAll(offers.map { it.id })
        // Bound memory without ever reannouncing an old offer.
        if (seen.size > 8192) return Decision(false)
        primed = true
        return if (candidate != null && speechMs >= 300) Decision(true, candidate.assigned, speechMs, wakeMs)
        else Decision(true, wakeMs = wakeMs)
    }
}
