package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PolicyLeaseTest {
    private var clock = 100L
    private val accepted = AppAgreement.published("policy-1-1234567890abcdef", "服务条款", "隐私条款")
    private fun lease(initial: JsonElement = bootstrap()) = PolicyLease(accepted, 7) { clock }.also { it.bindScope(initial) }
    private fun bootstrap(club: Long = 2, entitled: Boolean = true, floor: Int = 1, blocked: Boolean = false,
                          agreement: AppAgreement = accepted, maintenance: Boolean = false) = body(
        "privacyVersion" to agreement.version, "lastActiveClubId" to club,
        "agreement" to body("version" to agreement.version, "terms" to agreement.terms, "privacy" to agreement.privacy),
        "version" to body("minimumCode" to floor, "latestCode" to 8, "latestName" to "2.1",
            "eligible" to true, "notes" to "升级说明", "updateRequired" to blocked),
        "maintenance" to body("enabled" to maintenance),
        "identities" to JsonArray(if (entitled) listOf(body("clubId" to club, "mode" to "BOOSTER_MODE")) else emptyList())
    )

    @Test fun rapidResumesDoNotResetHardExpiryOrAllowDuplicateRenewals() {
        val guard = lease()
        guard.stopped()
        clock += PolicyLease.RESUME_MS - 1
        assertTrue(guard.mayResume())
        assertNull(guard.beginRenewal())
        guard.stopped()
        clock += PolicyLease.RESUME_MS
        assertFalse(guard.mayResume())
        guard.revoke()
        assertEquals(0L, guard.remaining())

        val active = lease()
        clock += PolicyLease.LIFETIME_MS - PolicyLease.RENEW_MS
        val early = requireNotNull(active.beginRenewal())
        val late = requireNotNull(active.beginRenewal())
        clock += 1500
        assertEquals(PolicyRenewal.RENEWED, active.renew(early, bootstrap(), 2))
        assertEquals(PolicyLease.LIFETIME_MS - 1500, active.remaining())
        assertEquals(PolicyRenewal.SUPERSEDED_SAME_SCOPE, active.renew(late, bootstrap(), 2))
        assertEquals(PolicyLease.LIFETIME_MS - 1500, active.remaining())
        clock += active.remaining()
        assertFalse(active.mayResume())
        assertNull(active.beginRenewal())
        assertEquals(0L, active.remaining())
    }

    @Test fun changedPolicyInactiveShiftSupersededTenantOrOldGenerationCannotResume() {
        val different = AppAgreement.published("policy-2-1234567890abcdef", "新的条款", accepted.privacy)
        for (fallback in listOf(bootstrap(club = 3), bootstrap(entitled = false), bootstrap(floor = 8),
            bootstrap(blocked = true), bootstrap(agreement = different), bootstrap(maintenance = true))) {
            val active = lease()
            clock += PolicyLease.LIFETIME_MS - 5000
            val ticket = requireNotNull(active.beginRenewal())
            assertEquals(PolicyRenewal.DENIED, active.renew(ticket, fallback, 2))
            active.revoke()
            assertEquals(PolicyRenewal.DENIED, active.renew(ticket, bootstrap(), 2))
        }
        val active = lease()
        clock += PolicyLease.LIFETIME_MS - 5000
        val late = requireNotNull(active.beginRenewal())
        clock += 5000
        assertEquals(PolicyRenewal.DENIED, active.renew(late, bootstrap(), 2))
    }

    @Test fun failedOrSupersededConsentCommitDoesNotCreateApproval() {
        val state = AgreementWrites(accepted, true)
        assertNull(state.begin(true))
        val pending = requireNotNull(state.begin(false))
        assertNull(state.begin(true))
        assertFalse(state.finish(pending, false))
        assertTrue(state.needsStaging)
        val next = requireNotNull(state.begin(false))
        assertFalse(state.finish(pending, true))
        assertTrue(state.needsStaging)
        assertFalse(state.finish(next, true))
        assertFalse(state.needsStaging)
        val failed = requireNotNull(state.begin(true))
        assertNull(state.begin(true))
        assertFalse(state.finish(failed, false))
        val acceptedNow = requireNotNull(state.begin(true))
        assertTrue(state.finish(acceptedNow, true))
        assertFalse(state.finish(acceptedNow, true))
    }

    @Test fun foregroundRetainsTheSameScopeOnlyAndCannotRenewAcrossGenerations() {
        val original = bootstrap()
        val active = lease()
        val foreign = lease()
        clock += PolicyLease.LIFETIME_MS - PolicyLease.FOREGROUND_MS
        assertNull(active.beginRenewal())
        val recheck = requireNotNull(active.beginRenewal(foreground = true))
        assertEquals(PolicyRenewal.DENIED, foreign.renew(recheck, original, 2))
        assertEquals(PolicyRenewal.DENIED, active.renew(recheck, bootstrap(entitled = false), 2))
        assertEquals(PolicyRenewal.DENIED, active.renew(recheck, bootstrap(club = 4), 2))
        assertEquals(PolicyRenewal.DENIED, active.renew(recheck, bootstrap(maintenance = true), 2))
        assertEquals(PolicyRenewal.DENIED, active.renew(recheck, bootstrap(blocked = true), 2))
        assertEquals(PolicyRenewal.RENEWED, active.renew(recheck, original, 2))
        assertEquals(PolicyLease.LIFETIME_MS, active.remaining())
        clock += PolicyLease.LIFETIME_MS - PolicyLease.RENEW_MS
        val duty = requireNotNull(active.beginRenewal())
        val visible = requireNotNull(active.beginRenewal(foreground = true))
        assertEquals(PolicyRenewal.RENEWED, active.renew(visible, original, 2))
        var revoked = false
        val delayed = active.renew(duty, original, 2)
        assertEquals(PolicyRenewal.SUPERSEDED_SAME_SCOPE, delayed)
        assertTrue(delayed.keepListening { revoked = true; active.revoke() })
        assertFalse(revoked)
        assertTrue(active.remaining() > PolicyLease.RENEW_MS)
        val staleDenied = active.renew(duty, bootstrap(entitled = false), 2)
        assertFalse(staleDenied.keepListening { revoked = true; active.revoke() })
        assertTrue(revoked)
        assertFalse(active.renew(duty, original, 2).keepListening {})
    }

    @Test fun sensitiveRolesHaveAHardDeadlineEvenWithBoosterInTheSameAccount() {
        val duty = body("clubId" to 2, "mode" to "BOOSTER_MODE")
        val staff = body("clubId" to 9, "mode" to "MERCHANT_MODE")
        val normal = bootstrap()
        val sensitive = listOf(
            JsonObject(normal + ("identities" to JsonArray(listOf(duty, staff)))),
            JsonObject(normal + ("externalPromoter" to JsonPrimitive(true)))
        )
        for (frame in sensitive) {
            val active = lease(frame)
            clock += PolicyLease.LIFETIME_MS - 10000
            assertFalse(active.canRoll())
            assertNull(active.beginRenewal(foreground = true))
            assertNull(active.beginRenewal())
            clock += 10000
            assertEquals(0L, active.remaining())
        }
    }

    @Test fun localExitWinsOverExpirationButNeverAffectsANewerGeneration() {
        val admission = lease()
        val root = ClubApi("http://127.0.0.1:40819/", "2.0.4", "local", buildCode = 7)
        val api = root.forSession(2, admission)
        try {
            assertTrue(api.permitsReset(current = true, next = null))
            clock += PolicyLease.LIFETIME_MS
            assertFalse(api.permitsReset(current = true, next = "new"))
            assertFalse(api.permitsReset(current = true, next = null))
            assertTrue(api.permitsReset(current = true, next = ""))
            assertFalse(api.permitsReset(current = false, next = ""))
        } finally {
            admission.revoke()
            root.close()
        }
    }

    @Test fun allWorkspaceClientsCarryBuildAndHttp426RevokesOnlyTheCurrentGeneration() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = AtomicInteger(0)
        server.createContext("/") { exchange ->
            val valid = exchange.requestHeaders.getFirst("X-App-Build") == "7" &&
                exchange.requestHeaders.getFirst("X-App-Version") == "2.0.4"
            val path = exchange.requestURI.path
            val status = if (!valid) 400 else if (path.endsWith("bootstrap")) 200 else 426
            val data = if (status == 200) bootstrap() else JsonNull
            val value = body("code" to (if (status == 200) 200 else status * 100), "data" to data).toString().toByteArray()
            if (valid) requests.incrementAndGet()
            exchange.sendResponseHeaders(status, value.size.toLong())
            exchange.responseBody.use { it.write(value) }
        }
        server.start()
        val start = ClubApi("http://127.0.0.1:${server.address.port}/", "2.0.4", "local", buildCode = 7)
        val generation = lease()
        val active = start.forSession(2, generation)
        val duty = active.at(2, Mode.BOOSTER_MODE)
        val admin = active.at(2, Mode.MERCHANT_MODE)
        val separate = start.forSession(2, lease())
        try {
            runBlocking {
                assertEquals(accepted, start.get(API + "bootstrap").androidPolicy().agreement)
                clock += PolicyLease.LIFETIME_MS - 30000
                assertEquals(PolicyRenewal.DENIED, active.renewVisiblePolicy { false })
                assertEquals(PolicyRenewal.RENEWED, active.renewVisiblePolicy { true })
                assertTrue(runCatching { admin.get(MERCHANT + "me") }.isFailure)
                withTimeout(1500) { generation.awaitExpiry() }
                assertTrue(generation.updateBlocked)
                assertTrue(active.permitsReset(current = true, next = ""))
                assertFalse(active.permitsReset(current = false, next = ""))
                assertFalse(active.permitsReset(current = true, next = "new"))
                assertFalse(active.permitsReset(current = true, next = null))
                assertFalse(active.policyActive)
                assertFalse(duty.policyActive)
                assertTrue(separate.policyActive)
                assertTrue(runCatching { active.media(STORE + "media/2/7") }.isFailure)
                assertTrue(runCatching { active.at(2).get(STORE + "home") }.isFailure)
                assertEquals(3, requests.get())
                separate.checkUpgradeClose(1008, "OTHER")
                assertTrue(separate.policyActive)
                separate.checkUpgradeClose(1008, "ANDROID_UPDATE_REQUIRED")
                assertFalse(separate.policyActive)
            }
        } finally {
            generation.revoke()
            separate.close()
            start.close()
            server.stop(0)
        }
    }
}
