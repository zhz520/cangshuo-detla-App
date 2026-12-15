
package cn.zhanxingge.club.core.network

import org.junit.Assert.*
import org.junit.Test

class DispatchWindowTest {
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
}
