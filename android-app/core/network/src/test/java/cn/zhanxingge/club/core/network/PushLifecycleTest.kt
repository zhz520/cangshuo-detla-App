package cn.zhanxingge.club.core.network

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.*

class PushLifecycleTest {
    private class InertDevice(var started: Boolean, var pendingStop: Boolean = false) : PushLifecycle.Device {
        var detached = 0
        var consent = started
        var retryRevoke = false
        val calls = mutableListOf<String>()
        var failStop = false
        override fun detach() { detached++ }
        override fun forgetBinding() { if (consent) retryRevoke = true; consent = false }
        override val startedOrPending get() = started || pendingStop
        override fun pending() { pendingStop = true }
        override fun stop() { check(pendingStop); calls += "stop"; check(!failStop) }
        override fun clearNotifications() { calls += "clear" }
        override fun withdraw() { calls += "withdraw" }
        override fun stopped(): Boolean { started = false; pendingStop = false; return true }
    }

    @Test fun firstLaunchOrDeniedPermissionNeverTouchesAnUnstartedChannel() {
        val device = InertDevice(false)
        assertTrue(PushLifecycle.suspendDevice(device, revoke = false))
        assertTrue(PushLifecycle.suspendDevice(device, revoke = true))
        assertTrue(device.calls.isEmpty())
        assertFalse(device.retryRevoke)
    }

    @Test fun pauseBeforeBootstrapKeepsOfflineAndMaintenanceSilentAndDetachIsRepeatable() {
        val device = InertDevice(true)
        assertTrue(PushLifecycle.suspendDevice(device, revoke = false))
        assertFalse(device.started)
        assertTrue(device.consent)
        assertTrue(PushLifecycle.suspendDevice(device, revoke = false))
        assertEquals(2, device.detached)
        assertEquals(listOf("stop", "clear", "withdraw"), device.calls)
    }

    @Test fun logoutOrPermissionLossForgetsConsentAndFailedStopSurvivesRecreation() {
        val first = InertDevice(true).apply { failStop = true }
        assertFalse(PushLifecycle.suspendDevice(first, revoke = true))
        assertEquals(listOf("stop", "clear", "withdraw"), first.calls)
        assertTrue(first.retryRevoke)
        assertFalse(first.consent)
        assertTrue(first.pendingStop)
        val next = InertDevice(false, first.pendingStop)
        assertTrue(PushLifecycle.suspendDevice(next, revoke = false))
        assertFalse(next.pendingStop)
        assertEquals(listOf("stop", "clear", "withdraw"), next.calls)
    }

    @Test fun sameShopDifferentSessionUnverifiedOrChangedIdentityCannotRestore() {
        fun status(handle: Long, verified: Boolean = true) = body("available" to true, "route" to
            body("deviceId" to handle.toString(), "clubId" to 2, "roleScope" to "MERCHANT", "verified" to verified))
        val role = Mode.MERCHANT_MODE.name
        assertEquals(Mode.MERCHANT_MODE, PushLifecycle.verifiedMode(status(17), 17, 2, role))
        assertNull(PushLifecycle.verifiedMode(status(18), 17, 2, role))
        assertNull(PushLifecycle.verifiedMode(body("available" to true), 17, 2, role))
        assertNull(PushLifecycle.verifiedMode(status(17, false), 17, 2, role))
        assertNull(PushLifecycle.verifiedMode(status(17), 17, 3, role))
        assertNull(PushLifecycle.verifiedMode(status(17), 17, 2, Mode.PLAYER_MODE.name))
    }

    @Test fun lateEnabledPreferenceCannotReopenAfterDisableOrDetach() = runBlocking {
        val first = Any()
        val other = Any()
        val openings = PushLifecycle.Openings()
        val mode = Mode.PLAYER_MODE
        openings.attach(first, 2)
        val otherRole = openings.ticket(first, 2, Mode.MERCHANT_MODE)
        var starts = 0
        suspend fun delayedRead(invalidate: () -> Unit) {
            val stale = openings.ticket(first, 2, mode)
            assertNotNull(stale)
            val response = CompletableDeferred<Boolean>()
            val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
                if (response.await() && openings.valid(mode, stale, isActive)) starts++
            }
            invalidate()
            response.complete(true)
            waiter.join()
        }
        delayedRead {
            assertFalse(openings.preference(other, 2, mode, false))
            assertFalse(openings.preference(first, 3, mode, false))
            assertTrue(openings.preference(first, 2, mode, false))
            assertNull(openings.ticket(first, 2, mode))
            assertTrue(openings.preference(first, 2, mode, true))
        }
        assertTrue(openings.valid(Mode.MERCHANT_MODE, otherRole, true))
        delayedRead { openings.detach() }
        assertEquals(0, starts)
        assertFalse(openings.valid(Mode.MERCHANT_MODE, otherRole, true))
    }

    @Test fun staleConfirmationCannotLaunchPermissionAfterClosingPageOrSwitchingAccount() {
        val openings = PushLifecycle.Openings()
        val mode = Mode.BOOSTER_MODE
        val first = Any()
        openings.attach(first, 2)
        val consent = openings.ticket(first, 2, mode)
        assertTrue(openings.valid(mode, consent, true))
        assertFalse(openings.valid(mode, consent, false))
        openings.attach(Any(), 2)
        assertFalse(openings.valid(mode, consent, true))
        assertNull(openings.ticket(first, 2, mode))
    }
}
