package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class AndroidPolicyTest {
    private val revision = "policy-2-0123456789abcdef"
    private val published = body("version" to revision, "terms" to "用户条款\n全文", "privacy" to "隐私正文")
    private val bundled = body("latestCode" to "1", "latestName" to "2.0.4")

    private fun bootstrap(release: JsonObject = bundled, version: String = "1", agreement: JsonObject? = null) =
        body("privacyVersion" to version, "version" to release, "agreement" to agreement)

    private fun governed(latest: Int, eligible: Any, minimum: Int = 2) = body("latestCode" to latest,
        "latestName" to "2.1", "notes" to "变更说明", "minimumCode" to minimum, "eligible" to eligible)

    @Test fun legacyBootstrapAndBothPublishedDocumentsAreVettedBeforeUse() {
        val initial = bootstrap().androidPolicy()
        assertTrue(initial.agreement.bundled)
        assertEquals(ReleaseAction.CURRENT, initial.release.action(1))
        val current = bootstrap(version = revision, agreement = published).androidPolicy().agreement
        assertTrue(current.replaces(initial.agreement))
        assertFalse(current.replaces(current))
        assertEquals("用户条款\n全文", current.terms)
        assertEquals("隐私正文", current.privacy)
        assertTrue(runCatching { initial.agreement.replaces(current) }.exceptionOrNull() is PolicyUnavailable)
        val altered = AppAgreement.published(revision, current.terms, "被替换")
        assertTrue(runCatching { altered.replaces(current) }.exceptionOrNull() is PolicyUnavailable)
        val reused = AppAgreement.published("policy-2-abcdef0123456789", current.terms, current.privacy)
        assertTrue(runCatching { reused.replaces(current) }.exceptionOrNull() is PolicyUnavailable)
    }

    @Test fun eligibleUpdatesNeverOverrideTheMandatoryFloorAndUnknownRolloutStaysClosed() {
        val normal = bootstrap(governed(5, true)).androidPolicy().release
        assertEquals(ReleaseAction.REQUIRED, normal.action(1))
        assertEquals(ReleaseAction.OFFER, normal.action(2))
        assertEquals(ReleaseAction.CURRENT, normal.action(5))
        assertEquals(ReleaseAction.CURRENT, normal.action(7))
        val excluded = bootstrap(governed(5, false)).androidPolicy().release
        assertEquals(ReleaseAction.REQUIRED, excluded.action(1))
        assertEquals(ReleaseAction.OUTSIDE_ROLLOUT, excluded.action(2))
        assertEquals(2, excluded.latestCode)
        assertEquals("", excluded.notes)
        assertEquals("", excluded.latestName)
        val limited = body("latestCode" to 0, "latestName" to "", "minimumCode" to 0, "eligible" to false, "notes" to "")
        assertEquals(ReleaseAction.OUTSIDE_ROLLOUT, bootstrap(limited).androidPolicy().release.action(1))
    }

    @Test fun archiveVersionMustEqualTheAdvertisedBuildWithoutTruncation() {
        val update = bootstrap(governed(5, true)).androidPolicy().release
        assertTrue(update.matchesArchiveVersion(5L))
        listOf(4L, 6L, 0L, -1L, (1L shl 32) + 5L, Long.MAX_VALUE).forEach {
            assertFalse(update.matchesArchiveVersion(it))
        }
        val noOffer = bootstrap(governed(5, true)).androidPolicy().release.copy(latestCode = 0)
        assertFalse(noOffer.matchesArchiveVersion(0L))
    }

    @Test fun partialPolicyMalformedMinimumAndStringEligibilityAreNotTrusted() {
        val blank = body("version" to revision, "terms" to " ", "privacy" to "正文")
        listOf(bootstrap(version = revision), bootstrap(agreement = published),
            bootstrap(version = revision, agreement = blank), bootstrap(governed(2, "true")),
            bootstrap(governed(1, true)), bootstrap(governed(4, true, -1)),
            bootstrap(body("latestCode" to 2, "minimumCode" to 2, "latestName" to "2.0")),
            bootstrap(body("latestCode" to "3000000000", "latestName" to "2.0"))
        ).forEach { assertTrue(runCatching { it.androidPolicy() }.exceptionOrNull() is PolicyUnavailable) }
    }
}
