
package cn.zhanxingge.club.feature.boosterworkbench

import org.junit.Assert.*
import org.junit.Test

class DispatchLeaseTest {
    private fun offer(id: String, eligible: Boolean = true, assigned: Boolean = false) =
        DispatchWindow.Offer(id, eligible, assigned)

    @Test fun onlyEligibleNewOffersSpeakAndNeverReplay() {
        val window = DispatchWindow()
        assertNull(window.accept(true, 60000, 10, listOf(offer("old"))).assigned)
        val fresh = window.accept(true, 1000, 100, listOf(offer("old"), offer("new", assigned = true), offer("muted", false)))
        assertEquals(true, fresh.assigned)
        assertEquals(750L, fresh.speechMs)
        assertEquals(900L, fresh.wakeMs)
        assertEquals(11_000L, window.accept(true, 60000, 10, emptyList()).wakeMs)
        window.accept(true, 60000, 10, emptyList())
        assertNull(window.accept(true, 60000, 10, listOf(offer("new"), offer("muted"))).assigned)
    }

    @Test fun lostLinkReprimesAndExpiredOrRevokedScopeCannotSpeak() {
        val window = DispatchWindow()
        window.accept(true, 5000, 10, emptyList())
        val discarded = window.accept(false, 5000, 10, listOf(offer("revoked")))
        assertFalse(discarded.keepListening)
        assertEquals(0L, discarded.wakeMs)
        assertFalse(window.accept(true, 1000, 1000, listOf(offer("expired"))).keepListening)
        window.disconnect()
        assertNull(window.accept(true, 5000, 10, listOf(offer("during-outage"))).assigned)
        assertEquals(false, window.accept(true, 5000, 10, listOf(offer("after-outage"))).assigned)
    }

    @Test fun staleNetworkOrNotificationActionCannotAffectReopenedOwnership() {
        val ownership = DispatchOwner<Any>()
        val a = Any()
        val generationA = requireNotNull(ownership.start(a))
        assertNull(ownership.start(Any()))
        assertSame(a, ownership.take(generationA))
        val b = Any()
        val generationB = requireNotNull(ownership.start(b))
        assertNull(ownership.get(generationA))
        assertNull(ownership.take(generationA))
        assertSame(b, ownership.get(generationB))
        assertSame(b, ownership.take(generationB))
        assertNull(ownership.generation)
    }
}
