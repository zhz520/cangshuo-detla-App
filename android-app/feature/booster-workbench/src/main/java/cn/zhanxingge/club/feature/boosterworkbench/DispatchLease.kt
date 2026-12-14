
package cn.zhanxingge.club.feature.boosterworkbench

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

/** Main-thread identity handoff; Intents carry only a disposable generation, never a credential. */
internal class DispatchOwner<T : Any> {
    private var last = 0
    var generation: Int? = null
        private set
    private var value: T? = null

    fun start(entry: T): Int? {
        if (generation != null) return null
        val id = ++last
        value = entry
        generation = id
        return id
    }

    fun get(id: Int): T? = value.takeIf { id == generation }

    fun take(id: Int): T? {
        val previous = get(id) ?: return null
        value = null
        generation = null
        return previous
    }
}
