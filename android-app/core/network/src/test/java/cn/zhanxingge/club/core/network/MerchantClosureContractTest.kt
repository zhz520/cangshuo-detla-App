package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class MerchantClosureContractTest {
    @Test fun mustMatchClubAndShowActualObligationsBeforeStop() {
        val value=body("state" to "ACTIVE", "clubId" to 12L, "expiringRebateCents" to 87L,
            "blockers" to buildJsonArray { add("refunds"); add("splits") })
        val preview=MerchantClosure.parse(12,value)
        assertEquals(listOf("refunds","splits"),preview.blockers)
        assertEquals(87L,preview.expiringCents)
        assertEquals(body("clubId" to 12L,"stopNewOrders" to true),preview.confirmStop(12))
        assertTrue(runCatching { preview.confirmStop(13) }.isFailure)
        assertTrue(runCatching { MerchantClosure.parse(13,value) }.isFailure)
        assertTrue(runCatching { MerchantClosure.parse(12,JsonObject(value-"blockers")) }.isFailure)
        val active=MerchantClosure.parse(12,JsonObject(value+("state" to JsonPrimitive("SETTLING"))))
        assertTrue(active.settling)
        assertTrue(runCatching { active.confirmStop(12) }.isFailure)
    }
}
