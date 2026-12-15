package cn.zhanxingge.club.core.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RecruitmentImportTest {
    @Test fun untrustedQrHasExactlyOneVersionedBoundedField() {
        assertEquals("ZGX-REFERRAL:1:暮色aA22", recruitmentQrPayload("暮色aA22"))
        assertEquals("暮色aA22", recruitmentQrCode("ZGX-REFERRAL:1:暮色aA22"))
        assertNull(recruitmentQrPayload("a".repeat(17)))
        for (value in listOf("ZGX-REFERRAL:1:x", "ZGX-REFERRAL:1:A%38", "ZGX-REFERRAL:1:AB?c=88",
            " ZGX-REFERRAL:1:AB", "ZGX-REFERRAL:1:AB\n", "ZGX-REFERRAL:1:AB/CD", "zgx-referral:1:AB")) {
            assertNull(recruitmentQrCode(value))
        }
    }

    @Test fun onlyCurrentAdmittedAccountAndStoreCanConsumeAnExplicitLocalScan() {
        val guest = ClubApi("http://127.0.0.1:40531/", "local", club = 2)
        val current = ClubApi("http://127.0.0.1:40531/", "local", "synthetic", 2)
        val other = current.at(3)
        val returned = other.at(2)
        val roleChanged = current.at(2, Mode.MERCHANT_MODE)
        val payload = "ZGX-REFERRAL:1:PL09"
        var clock = 50L
        val scan = RecruitmentImport(current) { clock }
        try {
            assertNull(RecruitmentImport(guest) { clock }.begin(guest, true))
            assertNull(RecruitmentImport(roleChanged) { clock }.begin(roleChanged, true))
            assertNull(scan.begin(current, false))
            val original = requireNotNull(scan.begin(current, true))
            assertFalse(scan.receive(other, original, payload))
            assertFalse(scan.receive(returned, original, payload))
            assertTrue(scan.receive(current, original, payload))
            assertNull(scan.take(current, original, false))
            assertNull(scan.take(current, original, true))
            val next = requireNotNull(scan.begin(current, true))
            assertFalse(scan.receive(current, original, payload))
            assertFalse(scan.receive(current, next, "/s/PL09"))
            assertTrue(scan.receive(current, next, payload))
            clock += 30_000
            assertNull(scan.take(current, next, true))
            val confirmed = requireNotNull(scan.begin(current, true))
            assertTrue(scan.receive(current, confirmed, payload))
            assertFalse(scan.receive(current, confirmed, "ZGX-REFERRAL:1:ZZ99"))
            assertEquals("PL09", scan.take(current, confirmed, true))
            assertNull(scan.take(current, confirmed, true))
            val revoked = requireNotNull(scan.begin(current, true))
            assertTrue(scan.receive(current, revoked, payload))
            current.close()
            assertNull(scan.take(current, revoked, true))
        } finally {
            listOf(guest, current, other, returned, roleChanged).forEach { it.close() }
        }
    }

    @Test fun lateEligibilitySuccessOrCancellationCannotConsumeOrClearTheReplacementInTheSamePage() = runBlocking {
        val api = ClubApi("http://127.0.0.1:40532/", "local", "synthetic", 2)
        var clock = 0L
        val scan = RecruitmentImport(api) { clock }
        try {
            val pending = requireNotNull(scan.begin(api, true))
            assertTrue(scan.receive(api, pending, "ZGX-REFERRAL:1:OLD09"))
            val oldResponse = CompletableDeferred<Boolean>()
            val caller = async(start = CoroutineStart.UNDISPATCHED) {
                // Suspend between receiving a valid raster and the old eligibility response.
                try { scan.take(api, pending, oldResponse.await()) }
                finally { assertFalse(scan.clearIfCurrent(pending)) }
            }
            clock += 30_000
            assertTrue(scan.clearIfCurrent(pending))
            val replacement = requireNotNull(scan.begin(api, true))
            assertTrue(scan.receive(api, replacement, "ZGX-REFERRAL:1:NEW91"))
            assertNull(scan.begin(api, false))
            oldResponse.complete(true)
            assertNull(caller.await())
            assertTrue(scan.alive(api, replacement))
            assertEquals("NEW91", scan.take(api, replacement, true))
            assertFalse(scan.clearIfCurrent(replacement))

            val abandoned = requireNotNull(scan.begin(api, true))
            assertTrue(scan.receive(api, abandoned, "ZGX-REFERRAL:1:ABC77"))
            val cancelled = async(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() }
                finally { assertFalse(scan.clearIfCurrent(abandoned)) }
            }
            clock += 30_000
            val newest = requireNotNull(scan.begin(api, true))
            assertTrue(scan.receive(api, newest, "ZGX-REFERRAL:1:XYZ88"))
            cancelled.cancelAndJoin()
            assertEquals("XYZ88", scan.take(api, newest, true))
        } finally { api.close() }
    }
}
