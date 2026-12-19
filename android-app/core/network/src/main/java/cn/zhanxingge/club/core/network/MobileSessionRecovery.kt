package cn.zhanxingge.club.core.network

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

data class MobileCredentials(val accessToken: String = "", val refreshToken: String = "") {
    override fun toString() = "MobileCredentials([REDACTED])"
}

internal val mobileRefreshFormat = Regex("drt_[A-Za-z0-9_-]{43}")
private val accessFormat = Regex("[A-Za-z0-9_-]+[.][A-Za-z0-9_-]+[.][A-Za-z0-9_-]+")

internal fun MobileCredentials.completeRotation(previous: String): Boolean =
    accessToken.length in 5..8192 && accessToken.matches(accessFormat) &&
        refreshToken != previous && refreshToken.matches(mobileRefreshFormat)

enum class SessionRecoveryResult { ROTATED, SIGNED_OUT, RETRY, STORAGE_FAILED, SUPERSEDED, UPDATE_REQUIRED }

/**
 * Main-thread coordinator owned by the account root, not a workspace generation. Awaiter cancellation
 * cannot lose a committed rotation; an explicit logout or account replacement always wins.
 */
class MobileSessionRecovery(
    private val owner: CoroutineScope,
    private val current: () -> MobileCredentials,
    private val persist: (MobileCredentials) -> Boolean,
    private val exchange: suspend (String) -> MobileCredentials,
    private val revokeDiscarded: suspend (String) -> Unit = {}
) {
    private class Flight(val expected: MobileCredentials, val result: Deferred<SessionRecoveryResult>) {
        var explicitExit = false
    }
    private var running: Flight? = null

    fun markExplicitExit(expected: MobileCredentials) {
        running?.takeIf { it.expected === expected }?.explicitExit = true
    }

    fun recover(expected: MobileCredentials): Deferred<SessionRecoveryResult> {
        if (current() !== expected) return CompletableDeferred(SessionRecoveryResult.SUPERSEDED)
        running?.takeIf { it.expected === expected }?.let { return it.result }
        lateinit var flight: Flight
        val job = owner.async(start = CoroutineStart.LAZY) {
            try {
                val next = if (!expected.refreshToken.matches(mobileRefreshFormat)) MobileCredentials() else {
                    try {
                        val pair = exchange(expected.refreshToken)
                        if (!pair.completeRotation(expected.refreshToken)) return@async SessionRecoveryResult.RETRY
                        pair
                    } catch (e: CancellationException) { throw e }
                    catch (e: Rejected) {
                        if (current() !== expected) return@async SessionRecoveryResult.SUPERSEDED
                        when (e.code) {
                            40100 -> MobileCredentials()
                            42600 -> return@async SessionRecoveryResult.UPDATE_REQUIRED
                            else -> return@async SessionRecoveryResult.RETRY
                        }
                    } catch (_: IOException) {
                        return@async if (current() === expected) SessionRecoveryResult.RETRY else SessionRecoveryResult.SUPERSEDED
                    } catch (_: IllegalArgumentException) {
                        return@async SessionRecoveryResult.RETRY
                    }
                }
                if (current() !== expected) {
                    if (flight.explicitExit && next.refreshToken.isNotEmpty()) revokeDiscarded(next.refreshToken)
                    return@async SessionRecoveryResult.SUPERSEDED
                }
                if (!persist(next)) {
                    if (next.refreshToken.isNotEmpty()) revokeDiscarded(next.refreshToken)
                    return@async SessionRecoveryResult.STORAGE_FAILED
                }
                if (next.accessToken.isEmpty()) SessionRecoveryResult.SIGNED_OUT else SessionRecoveryResult.ROTATED
            } finally {
                if (running === flight) running = null
            }
        }
        flight = Flight(expected, job)
        running = flight
        job.start()
        return job
    }
}
