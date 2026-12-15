package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ListeningPortTest {
    private val accepted = AppAgreement.published("policy-3-0000000000000001", "服务条款", "隐私说明")
    private var now = 1_000L

    private fun bootstrap(club: Long = 2, staff: Boolean = true, promoter: Boolean = false, booster: Boolean = true,
                          open: Boolean = true, maintenance: Boolean = false, forced: Boolean = false,
                          agreement: AppAgreement = accepted): JsonObject = body(
        "privacyVersion" to agreement.version,
        "agreement" to body("version" to agreement.version, "terms" to agreement.terms, "privacy" to agreement.privacy),
        "version" to body("latestName" to "1.2", "latestCode" to 9, "minimumCode" to 1,
            "notes" to "说明", "eligible" to true, "updateRequired" to forced),
        "maintenance" to body("enabled" to maintenance), "lastActiveClubId" to club,
        "clubs" to JsonArray(listOf(body("clubId" to club, "status" to if (open) "ACTIVE" else "CLOSING",
            "active" to 1, "booster" to 1, "nickname" to "测试会员"))),
        "externalPromoter" to promoter, "identities" to buildJsonArray {
            if (booster) add(body("clubId" to club, "mode" to "BOOSTER_MODE"))
            if (staff) add(body("clubId" to club, "mode" to "MERCHANT_MODE"))
        })
    private fun lease(init: JsonObject = bootstrap()) = PolicyLease(accepted, 7) { now }.also { it.bindScope(init) }

    private fun duty(on: Boolean = true, left: Long = 60_000L, id: Long = 1L, permitted: Boolean = true) =
        body("on" to on, "remainingMs" to left, "offers" to JsonArray(listOf(body(
            "orderId" to id, "assigned" to true, "permitted" to permitted))))

    private inner class Fixture {
        val paths = CopyOnWriteArrayList<String>()
        @Volatile var frame = bootstrap()
        @Volatile var evidence = duty()
        @Volatile var status = 200
        @Volatile var beforeReply: (() -> Unit)? = null
        @Volatile var endpointErrors: Map<String, Int> = emptyMap()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val origin = "http://127.0.0.1:${server.address.port}/"
        val client = ClubApi(origin, "1.0", "local-test", buildCode = 7)
        init {
            server.createContext("/") { exchange ->
                val path = exchange.requestURI.toString()
                val policy = path == API + "bootstrap"
                val headers = exchange.requestHeaders
                val valid = exchange.requestMethod == "GET" && (policy || path == BOOSTER + "announcements/locked") &&
                    headers.getFirst("X-Club-Id") == "2" && headers.getFirst("X-Client-Type") == "APP_ANDROID" &&
                    headers.getFirst("X-App-Build") == "7" && headers.getFirst("X-App-Version") == "1.0" &&
                    headers.getFirst("X-Workspace-Mode") == if (policy) "PLAYER_MODE" else "BOOSTER_MODE"
                paths.add(path)
                beforeReply?.invoke()
                val authenticated = headers.getFirst("Authorization") == "Bearer local-test"
                val requestFault = endpointErrors[path]?.takeIf { authenticated && when (path) {
                    API + "account/password" -> exchange.requestMethod == "POST" &&
                        headers.getFirst("X-Workspace-Mode") == "PLAYER_MODE"
                    BOOSTER + "orders/1/progress" -> exchange.requestMethod == "POST" &&
                        headers.getFirst("X-Workspace-Mode") == "BOOSTER_MODE"
                    BOOSTER + "announcements" -> exchange.requestMethod == "GET" &&
                        headers.getFirst("X-Workspace-Mode") == "BOOSTER_MODE"
                    else -> false
                } && headers.getFirst("X-Club-Id") == "2" }
                exchange.requestBody.use { it.readBytes() }
                val code = requestFault?.div(100) ?: if (valid && authenticated) status else 400
                if (code == 302) exchange.responseHeaders.add("Location", origin + "merchant-api/v1/finance")
                val payload = body("code" to (requestFault ?: if (code == 200) 200 else 40302),
                    "data" to if (policy) frame else evidence)
                    .toString().encodeToByteArray()
                exchange.sendResponseHeaders(code, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            }
            server.start()
        }
    }

    private fun local(test: suspend Fixture.() -> Unit) {
        val fixture = Fixture()
        try { runBlocking { withTimeout(15_000) { fixture.test() } } }
        finally { fixture.client.close(); fixture.server.stop(0) }
    }

    @Test fun realLockedAndPolicyChecksCanOutliveEitherSensitiveForegroundButNeverRenewIt() = local {
        for (initial in listOf(bootstrap(), bootstrap(staff = false, promoter = true))) {
            frame = initial
            paths.clear()
            evidence = duty()
            val admission = lease(frame)
            val foreground = client.forSession(2, admission)
            val financial = foreground.at(2, Mode.MERCHANT_MODE)
            val port = requireNotNull(foreground.beginListening())
            assertFalse(foreground.releaseForeground(port))
            assertFalse(admission.canRoll())
            assertNull(requireNotNull(port.next()).assigned)
            repeat(6) {
                now += 44_000
                assertNotNull(port.next())
            }
            assertEquals(2, paths.count { it == API + "bootstrap" })
            assertEquals(36_000L, admission.remaining())
            now += 36_000
            assertFalse(financial.policyActive)
            assertTrue(foreground.releaseForeground(port))
            admission.revoke()
            assertTrue(runCatching { financial.get(MERCHANT + "finance") }.isFailure)
            evidence = duty(id = 2)
            assertEquals(true, requireNotNull(port.next()).assigned)
            assertFalse(foreground.policyActive)
            assertFalse(paths.any { it != BOOSTER + "announcements/locked" && it != API + "bootstrap" })
            val next = client.forSession(2, lease(initial))
            assertTrue(next.acceptListening(port))
            assertFalse(next.acceptListening(port))
            assertFalse(foreground.releaseForeground(port))
            evidence = duty(on = false)
            assertNull(port.next())
            assertFalse(next.policyActive)
            assertEquals(0L, port.remaining)
        }
    }

    @Test fun noGeneralReaderOrAlternateRequestContextAndRedirectCannotEscape() = local {
        val active = client.forSession(2, lease())
        assertNull(client.beginListening())
        assertNull(active.at(3).beginListening())
        assertNull(active.at(2, Mode.MERCHANT_MODE).beginListening())
        assertNull(ClubApi(origin, "1.0", buildCode = 7).forSession(2, lease()).beginListening())
        assertNull(client.forSession(2, lease(bootstrap(booster = false))).beginListening())
        assertTrue(paths.isEmpty())
        status = 302
        val run = requireNotNull(active.beginListening())
        assertNull(run.next())
        assertFalse(active.policyActive)
        assertEquals(listOf(BOOSTER + "announcements/locked"), paths.toList())
        assertFalse(ListeningPort.Signal::class.java.declaredFields.any {
            it.type == String::class.java || JsonElement::class.java.isAssignableFrom(it.type)
        })
    }

    @Test fun identityScopeBuildConsentOrMaintenanceChangesCannotRenew() = local {
        val sameVersionDifferentCopy = AppAgreement.published(accepted.version, "已修改", accepted.privacy)
        for (changed in listOf(bootstrap(club = 3), bootstrap(booster = false), bootstrap(staff = false),
            bootstrap(promoter = true), bootstrap(open = false), bootstrap(forced = true),
            bootstrap(agreement = sameVersionDifferentCopy), bootstrap(maintenance = true), body())) {
            frame = changed
            val active = client.forSession(2, lease())
            val port = requireNotNull(active.beginListening())
            assertNull(port.next())
            assertFalse(active.policyActive)
            assertEquals(0L, port.remaining)
        }
    }

    @Test fun absentShiftMalformedOrPermissionDenialKillsBothAndNoFreshGenerationCanResurrectIt() = local {
        for ((http, data) in listOf(200 to duty(left = 0), 200 to duty(on = false), 200 to body("on" to true),
            401 to duty(), 403 to duty(), 426 to duty())) {
            status = http
            evidence = data
            val current = lease()
            val active = client.forSession(2, current)
            val port = requireNotNull(active.beginListening())
            assertNull(port.next())
            assertFalse(active.policyActive)
            assertEquals(http == 426, current.updateBlocked)
            assertFalse(active.releaseForeground(port))
            assertFalse(client.forSession(2, lease()).acceptListening(port))
            val count = paths.size
            assertNull(port.next())
            assertEquals(count, paths.size)
        }
    }

    @Test fun parkedRunCannotBeAdoptedAcrossSessionTenantOrPermissionBoundary() = local {
        val current = lease()
        val api = client.forSession(2, current)
        val port = requireNotNull(api.beginListening())
        assertNotNull(port.next())
        assertTrue(api.releaseForeground(port))
        current.revoke()
        val other = ClubApi(origin, "1.0", "local-test", buildCode = 7)
        assertFalse(other.forSession(2, lease()).acceptListening(port))
        assertFalse(client.forSession(3, lease(bootstrap(club = 3))).acceptListening(port))
        assertFalse(client.forSession(2, lease(bootstrap(staff = false))).acceptListening(port))
        port.close()
        assertFalse(client.forSession(2, lease()).acceptListening(port))
        assertEquals(0L, port.remaining)
    }

    @Test fun oldReplyCannotReopenStoppedRunOrRevokeANewerOne() = local {
        val first = client.forSession(2, lease())
        val port = requireNotNull(first.beginListening())
        val reached = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        beforeReply = { reached.countDown(); proceed.await(4, TimeUnit.SECONDS) }
        coroutineScope {
            val pending = async(start = CoroutineStart.UNDISPATCHED) { port.next() }
            try {
                assertTrue(withContext(Dispatchers.IO) { reached.await(3, TimeUnit.SECONDS) })
                assertNull(port.next())
                port.close()
                beforeReply = null
            } finally { proceed.countDown() }
            assertNull(pending.await())
        }
        assertTrue(first.policyActive)
        val latest = requireNotNull(first.beginListening())
        assertNotNull(latest.next())
        port.deny()
        assertTrue(first.policyActive)
        assertTrue(latest.remaining > 0)
        latest.close()
    }

    @Test fun expiredShiftAndMissedRollingCheckCannotBeExtendedByDelayedWork() = local {
        val first = client.forSession(2, lease())
        val port = requireNotNull(first.beginListening())
        evidence = duty(left = 300)
        assertNotNull(port.next())
        now += 300
        assertNull(port.next())
        assertFalse(first.policyActive)
        val next = client.forSession(2, lease())
        val rolling = requireNotNull(next.beginListening())
        evidence = duty()
        assertNotNull(rolling.next())
        repeat(5) { now += 50_000; assertNotNull(rolling.next()) }
        frame = bootstrap(maintenance = true)
        now += 10_000
        assertNull(rolling.next())
        assertFalse(next.policyActive)
    }

    @Test fun ordinaryOrderConflictResourceDenialAndWrongPasswordDoNotKillIndependentListening() = local {
        val admission = lease()
        val front = client.forSession(2, admission)
        val booster = front.at(2, Mode.BOOSTER_MODE)
        val port = requireNotNull(front.beginListening())
        assertNotNull(port.next())
        val report = BOOSTER + "orders/1/progress"
        val password = API + "account/password"
        for ((path, denied) in listOf(report to 40907, report to 40302, password to 40100)) {
            endpointErrors = mapOf(path to denied)
            now += 100
            val error = runCatching {
                if (path == report) booster.write(path, body("detail" to "状态已经变化", "mediaId" to 1))
                else front.write(path, body("oldPassword" to "wrong-test-password", "newPassword" to "changed-test-password"))
            }.exceptionOrNull()
            assertEquals(denied, (error as Rejected).code)
            assertEquals(PolicyLease.LIFETIME_MS - (now - 1000L), admission.remaining())
            assertTrue(front.policyActive)
            assertTrue(booster.policyActive)
            assertTrue(port.remaining > 0L)
        }
        assertEquals(1, paths.count { it == API + "bootstrap" })
        assertEquals(1, paths.count { it == BOOSTER + "announcements/locked" })
        evidence = duty(id = 2)
        assertEquals(true, requireNotNull(port.next()).assigned)
        assertTrue(front.policyActive)
        // The same HTTP status is authoritative from the fixed, real on-duty channel.
        status = 403
        assertNull(port.next())
        assertFalse(front.policyActive)
        assertFalse(booster.policyActive)
        assertEquals(0L, port.remaining)
    }

    @Test fun dedicatedVisibleDutyProbeDistinguishesIdentityAndScopeFailuresFromBusinessErrors() = local {
        for (code in listOf(40100, 40301, 40302, 40318, 40319, 42600)) {
            val front = client.forSession(2, lease())
            val booster = front.at(2, Mode.BOOSTER_MODE)
            val port = requireNotNull(front.beginListening())
            assertNotNull(port.next())
            endpointErrors = mapOf(BOOSTER + "announcements" to code)
            val error = runCatching { booster.boosterAnnouncements() }.exceptionOrNull()
            assertEquals(code, (error as Rejected).code)
            assertFalse(front.policyActive)
            assertEquals(0L, port.remaining)
        }
    }

    @Test fun sixHoursIsAnAbsoluteLimitEvenWithFreshLaterChecks() {
        val start = 1_000L
        val last = start + 6 * 60 * 60 * 1000L
        assertEquals(1L, ListeningPort.budget(start, last - 10, last + 1000, last - 1))
        assertEquals(0L, ListeningPort.budget(start, last - 10, last + 1000, last))
        assertEquals(0L, ListeningPort.budget(start, start, last + 1000, start + PolicyLease.LIFETIME_MS))
        assertEquals(0L, ListeningPort.budget(start, start, last + 1000, start - 1))
    }
}
