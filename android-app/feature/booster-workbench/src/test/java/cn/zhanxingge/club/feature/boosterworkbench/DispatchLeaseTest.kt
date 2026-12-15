
package cn.zhanxingge.club.feature.boosterworkbench

import org.junit.Assert.*
import org.junit.Test

class DispatchLeaseTest {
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
