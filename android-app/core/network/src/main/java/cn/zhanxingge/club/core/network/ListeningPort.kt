package cn.zhanxingge.club.core.network

import java.lang.ref.WeakReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * One explicit, main-thread service run. A foreground rotation can transfer the stop
 * handle, never a session client. This is an in-process capability, not a new token.
 */
class ListeningPort internal constructor(
    source: PolicyLease, private val proof: ListeningProof, private val identity: Any,
    private val elapsed: () -> Long, private var channel: LockedTransport?
) {
    companion object {
        const val MAX_SESSION_MS = 6 * 60 * 60 * 1000L
        internal fun budget(started: Long, checked: Long, dutyUntil: Long?, now: Long): Long {
            if (now < checked || checked < started) return 0
            return minOf(MAX_SESSION_MS - (now - started), PolicyLease.LIFETIME_MS - (now - checked),
                dutyUntil?.minus(now) ?: Long.MAX_VALUE).coerceAtLeast(0)
        }
    }
    class Signal internal constructor(val assigned: Boolean?, val wakeMs: Long, val speechMs: Long)

    private val window = DispatchWindow()
    private val started = elapsed()
    private var checked = started
    private var dutyUntil: Long? = null
    private var foreground: WeakReference<PolicyLease>? = WeakReference(source)
    private var polling = false

    /** Expiry uses elapsed time including suspend, never wall time or a renewed service start. */
    val remaining: Long get() {
        val authority = foreground
        if (channel == null || authority != null && authority.get()?.invalidated() != false) return 0
        return budget(started, checked, dutyUntil, elapsed())
    }

    internal fun detach(source: PolicyLease, owner: Any): Boolean {
        if (identity !== owner || foreground?.get() !== source || dutyUntil == null || remaining <= 0) return false
        foreground = null
        return true
    }

    internal fun adopt(next: PolicyLease, owner: Any, club: Long): Boolean {
        if (foreground != null || identity !== owner || remaining <= 0 || next.listeningProof(club) != proof) return false
        foreground = WeakReference(next)
        return true
    }

    fun close() {
        foreground = null
        channel = null
    }

    fun deny() = deny(false)
    private fun deny(upgrade: Boolean) {
        val source = foreground?.get()
        close()
        if (upgrade) source?.blockBuild() else source?.revoke()
    }

    /** Serial, fail-closed polls. Neither an initial nor a rolling check can extend the foreground. */
    suspend fun next(): Signal? {
        val wire = channel ?: return null
        if (polling) return null
        polling = true
        try {
            if (remaining <= 0) throw PolicyUnavailable()
            val began = elapsed()
            val renew = dutyUntil == null || began - checked >= PolicyLease.LIFETIME_MS - PolicyLease.RENEW_MS
            val duty = wire.duty()
            currentCoroutineContext().ensureActive()
            if (channel !== wire || remaining <= 0 || elapsed() - began !in 0L until duty.remainingMs)
                throw PolicyUnavailable()
            if (renew && !wire.policyMatches()) throw PolicyUnavailable()
            currentCoroutineContext().ensureActive()
            val now = elapsed()
            if (channel !== wire || remaining <= 0 || now - began !in 0L..10_500L || now - began >= duty.remainingMs)
                throw PolicyUnavailable()
            if (renew) checked = began
            dutyUntil = began + duty.remainingMs
            val action = window.accept(true, remaining, 0, duty.offers)
            if (!action.keepListening) throw PolicyUnavailable()
            return Signal(action.assigned, action.wakeMs, action.speechMs)
        } catch (e: Exception) {
            if (channel === wire) deny(e is Rejected && e.code == 42600)
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            return null
        } finally {
            polling = false
        }
    }
}
