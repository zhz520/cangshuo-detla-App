package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ReferralProjectionTest {
    private data class Request(val path: String, val args: String?, val key: String?, val data: JsonObject?)
    private class Local {
        val calls = CopyOnWriteArrayList<Request>()
        @Volatile var reply: (Request) -> JsonObject = { error("Unexpected route") }

        fun check(block: suspend (ClubApi) -> Unit) {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext(API + "promoter/") { exchange ->
                val request = Request(exchange.requestURI.path.removePrefix(API + "promoter/"), exchange.requestURI.rawQuery,
                    exchange.requestHeaders.getFirst("Idempotency-Key"),
                    if (exchange.requestMethod != "POST") null else Json.parseToJsonElement(
                        exchange.requestBody.bufferedReader().use { it.readText() }).jsonObject)
                calls += request
                val result = if (exchange.requestHeaders.getFirst("X-Club-Id") == "3" &&
                    exchange.requestHeaders.getFirst("X-Workspace-Mode") == "PLAYER_MODE")
                    runCatching { reply(request) }.getOrElse { body("code" to 50000) }
                    else body("code" to 40301)
                val bytes = result.toString().toByteArray()
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
            val api = ClubApi("http://127.0.0.1:${server.address.port}/", "2.0.4", "local", 3)
            try { runBlocking { block(api) } }
            finally { api.close(); server.stop(0) }
        }
    }

    private fun ok(data: JsonObject) = body("code" to 200, "data" to data)

    private fun home(paid: String = "NO_PAYOUTS", person: String = "NATURAL_PERSON") = body(
        "levelName" to "合作伙伴", "code" to "LOCAL92", "entityType" to person, "lifetime" to 1,
        "shareBps" to 1500, "month" to "2026-12", "activeSourceClubs" to 1,
        "estimateState" to "NO_LEDGER", "currentEstimateCents" to null, "payoutState" to paid,
        "verifiedPaidNetCents" to 8)

    private fun source(id: Long = 2) = body("sourceClubId" to id.toString(), "name" to "合作店$id", "lifetime" to true,
        "verificationState" to "NOT_VERIFIABLE", "proofRequirement" to "ORIGINAL_PAYMENT_AND_RECONCILED_DAILY_BILLS")

    private fun page(items: List<JsonObject>, next: Long? = null) =
        body("items" to JsonArray(items), "page" to 1, "hasMore" to (next != null), "nextAfter" to next?.toString())

    private fun statement(net: Long = 9, check: String = "SIGNED_SEAL") = body(
        "statementId" to "18", "sourceClubId" to "2", "name" to "合作店2", "settleMonth" to "2026-11",
        "earnedCents" to 12, "refundCents" to 3, "penaltyCents" to 2, "releaseCents" to 2, "netCents" to net,
        "sealedAt" to "2026-12-01T01:00:00", "verificationState" to check)

    private fun request(check: String, net: Any = 8) = body("requestId" to "37", "kind" to "WITHHOLD",
        "name" to "历史未授权名称", "state" to if (check == "REVIEW_VERIFIED") "REVIEWED" else "PAID",
        "settleMonth" to "2026-11", "grossCents" to 9, "taxCents" to 1, "paidNetCents" to net,
        "verifiedAt" to "2026-12-02T01:00:00Z", "verificationState" to check)

    private fun history(bill: JsonObject, claim: JsonObject) = ok(body(
        "statements" to page(listOf(bill)), "requests" to page(listOf(claim))))

    private suspend fun reject(code: Int, block: suspend () -> Unit) {
        assertEquals(code, (runCatching { block() }.exceptionOrNull() as Rejected).code)
    }

    @Test fun unsupportedOrInactiveWorkspacesCannotReadOrFallBackToLegacyTotals() {
        val client = Local()
        client.reply = { body("code" to 40302) }
        client.check { api ->
            val merchant = api.at(3, Mode.MERCHANT_MODE)
            try { reject(40301) { merchant.referralSummary() } } finally { merchant.close() }
            reject(40000) { api.referralHistory(1, 0) }
            reject(40000) { api.referralSources(-1) }
            assertTrue(client.calls.isEmpty())
            reject(40302) { api.referralApplications(0) }
            assertEquals(listOf("workbench"), client.calls.map { it.path })
            client.reply = { ok(home()) }
            val initial = api.referralSummary()
            assertTrue(initial.noPayouts)
            assertNull(initial.estimateCents)
            assertNull(initial.verifiedNetCents)
            client.reply = { ok(home("NOT_VERIFIABLE")) }
            assertNull(api.referralSummary().verifiedNetCents)
            client.reply = { ok(home("VERIFIED")) }
            assertEquals(8L, api.referralSummary().verifiedNetCents)
            api.close()
            reject(40301) { api.referralSummary() }
        }
    }

    @Test fun cursorIsBoundedStrictlyOrderedAndUnverifiedContributionsAreAbsent() {
        val local = Local()
        val first = (1L..30L).map { source(it) }
        local.reply = { ok(page(first, 30)) }
        local.check { api ->
            val response = api.referralSources(0)
            assertEquals(30L, response.next)
            assertEquals("after=0&limit=30", local.calls.single().args)
            assertNull(response.sources.first().opened)
            assertNull(response.sources.first().expires)
            local.reply = { ok(page(listOf(source(31)))) }
            assertNull(api.referralSources(30).next)
            assertEquals("after=30&limit=30", local.calls.last().args)
            local.reply = { ok(page(first, 29)) }
            reject(40907) { api.referralSources(0) }
            local.reply = { ok(page(listOf(source(22), source(22)))) }
            reject(40907) { api.referralSources(0) }
        }
    }

    @Test fun suspendedCodesAndReviewedWebEvidenceRemainSeparateFromSignedPayments() {
        val local = Local()
        fun JsonObject.fields(vararg updates: Pair<String, Any>) = JsonObject(this + body(*updates))
        fun sealed(net: Any = "9") = body("state" to "WEB_VERIFIED_SEAL", "sealedAt" to "2026-12-01T02:00:00Z",
            "earnedCents" to "12", "refundCents" to "3", "penaltyCents" to "2", "releaseCents" to "2", "netCents" to net)
        fun bill(proof: JsonObject = sealed()) = statement(check = "NOT_VERIFIABLE").fields("webVerification" to proof)
        val reviewed = body("state" to "WEB_REVIEWED", "taxCents" to "1", "paidNetCents" to JsonNull, "verifiedAt" to JsonNull)
        val paid = body("state" to "WEB_OFFLINE_SETTLED", "taxCents" to "1", "paidNetCents" to "8",
            "verifiedAt" to "2026-12-02T13:00:00Z")
        fun claim(proof: JsonObject, state: String = "PAID") = request("NOT_VERIFIABLE")
            .fields("state" to state, "webVerification" to proof)
        local.reply = { ok(home()) }
        local.check { api ->
            assertTrue(api.referralSummary().codeEnabled)
            local.reply = { ok(home().fields("codeEnabled" to false)) }
            assertFalse(api.referralSummary().codeEnabled)
            local.reply = { ok(home().fields("codeEnabled" to "false")) }
            reject(40907) { api.referralSummary() }
            local.reply = { history(bill(), claim(reviewed, "REVIEWED")) }
            val approved = api.referralHistory(1, 1)
            assertNull(approved.statements.single().verified)
            assertEquals(9L, approved.statements.single().web?.amounts?.net)
            assertNull(approved.requests.single().web?.paidNet)
            assertEquals(1L, approved.requests.single().web?.tax)
            local.reply = { history(bill(), claim(paid)) }
            val settled = api.referralHistory(1, 1).requests.single()
            assertEquals(ReferralCheck.NOT_VERIFIABLE, settled.check)
            assertNull(settled.paidNet)
            assertEquals(8L, settled.web?.paidNet)
            assertNotNull(settled.web?.verifiedAt)
            for (bad in listOf(history(bill(sealed("8")), claim(paid)), history(bill(sealed(9)), claim(paid)),
                history(bill(), claim(reviewed)), history(bill(), claim(paid, "REVIEWED")),
                history(bill(), claim(paid.fields("paidNetCents" to "9"))),
                history(bill(), claim(reviewed.fields("paidNetCents" to "8"), "REVIEWED")),
                history(statement().fields("webVerification" to sealed()), claim(paid)))) {
                local.reply = { bad }
                reject(40907) { api.referralHistory(1, 1) }
            }
        }
    }

    @Test fun sealConfirmationAndPaymentHaveSeparateEvidenceAndNetMustBalance() {
        val local = Local()
        local.reply = { history(statement(), request("PAY_VERIFIED")) }
        local.check { api ->
            val result = api.referralHistory(1, 1)
            assertEquals("statementPage=1&requestPage=1&limit=30", local.calls.single().args)
            assertEquals(9L, result.statements.single().verified?.net)
            val paid = result.requests.single()
            assertNull(paid.name)
            assertEquals(1L, paid.tax)
            assertEquals(8L, paid.paidNet)
            assertNotNull(paid.paidAt)
            local.reply = { history(statement(check = "NOT_VERIFIABLE"), request("REVIEW_VERIFIED")) }
            val reviewed = api.referralHistory(1, 1)
            assertNull(reviewed.statements.single().verified)
            assertNull(reviewed.requests.single().paidNet)
            assertNull(reviewed.requests.single().paidAt)
            local.reply = { history(statement(11), request("PAY_VERIFIED")) }
            reject(40907) { api.referralHistory(1, 1) }
            for (bad in listOf("8.0", 9, -1)) {
                local.reply = { history(statement(), request("PAY_VERIFIED", bad)) }
                reject(40907) { api.referralHistory(1, 1) }
            }
            local.reply = { history(statement(), request("NOT_VERIFIABLE")) }
            assertNull(api.referralHistory(1, 1).requests.single().paidNet)
            reject(40907) { api.referralHistory(2, 1) }
        }
    }

    @Test fun oneExplicitClosedBusinessDayChecksExactScopeAndSignedMoney() {
        val local = Local()
        val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
        val date = today.minusDays(1)
        fun proof(id: String = "2", day: String = date.toString(),
                  scope: String = "VERIFIED_PROMOTER_ORDER_SUBSET", zone: String = "Asia/Shanghai",
                  known: Boolean = true, count: Any = 2, net: Any = "-817") = ok(body(
            "sourceClubId" to id, "businessDate" to day, "zone" to zone, "scope" to scope,
            "evidenceState" to if (known) "VERIFIED" else "NOT_VERIFIABLE",
            "verifiedOrderCount" to if (known) count else JsonNull,
            "effectiveSalesCents" to if (known) "9223372036854775807" else JsonNull,
            "netCashContributionCents" to if (known) net else JsonNull))
        local.reply = { proof() }
        local.check { api ->
            reject(40000) { api.referralCashDay(2, today) }
            reject(40000) { api.referralCashDay(2, today.minusDays(32)) }
            reject(40000) { api.referralCashDay(-1, date) }
            assertTrue(local.calls.isEmpty())
            val day = api.referralCashDay(2, date)
            assertEquals("referred-clubs/2/verified-cash", local.calls.single().path)
            assertEquals("date=$date", local.calls.single().args)
            assertEquals(VerifiedReferralAmounts(2, Long.MAX_VALUE, -817), day.amounts)
            assertTrue(day.matches(api, 2, date))
            assertFalse(day.matches(api, 2, date.minusDays(1)))
            assertFalse(day.matches(api, 1, date))
            val sameClubNewSession = api.at(3)
            try { assertFalse(day.matches(sameClubNewSession, 2, date)) } finally { sameClubNewSession.close() }
            local.reply = { proof(known = false) }
            assertNull(api.referralCashDay(2, date).amounts)
            local.reply = { proof(net = "0") }
            assertEquals(0L, api.referralCashDay(2, date).amounts?.netCashContributionCents)
            for (bad in listOf(proof(id = "7"), proof(day = date.minusDays(1).toString()),
                proof(scope = "WHOLE_CLUB"), proof(zone = "UTC"), proof(count = 0), proof(count = "2"),
                proof(count = 65), proof(net = -817), proof(net = "08"), proof(net = "--3"))) {
                local.reply = { bad }
                reject(40907) { api.referralCashDay(2, date) }
            }
            local.reply = { body("code" to 40400) }
            reject(40400) { api.referralCashDay(2, date) }
            api.close()
            assertFalse(day.matches(api, 2, date))
        }
    }

    @Test fun claimUsesOnlyActiveSourceAndRechecksIdentityBeforeOneIdempotentWrite() {
        val local = Local()
        val attempts = AtomicInteger()
        local.reply = { request ->
            when (request.path) {
                "workbench" -> ok(home(person = "ENTERPRISE"))
                "referred-clubs" -> ok(page(listOf(source())))
                "dashboard" -> ok(body("code" to "LOCAL92", "status" to "ACTIVE", "entityType" to "ENTERPRISE",
                    "linkedClubId" to 0, "clubs" to JsonArray(listOf(body("sourceClubId" to 99, "name" to "历史"),
                        body("sourceClubId" to 2, "name" to "合作店2", "payableCents" to if (attempts.get() > 0) 0 else 9, "heldCents" to 1,
                            "frozenCents" to -7, "recoveryCents" to 0, "settledCents" to 100)))))
                "settlements" -> if (attempts.incrementAndGet() == 1) body("code" to 50000)
                    else ok(body("requestId" to "55", "state" to "PENDING_INVOICE"))
                else -> body("code" to 40400)
            }
        }
        local.check { api ->
            val form = api.referralApplications(0).items.single()
            assertEquals(2L, form.source.id)
            assertEquals(9L, form.payable)
            assertEquals(-7L, form.frozen)
            val returned = api.at(3)
            try { reject(40301) { form.submit(returned, 9, 80) { true } } } finally { returned.close() }
            reject(40000) { form.submit(api, 10, 80) { true } }
            reject(40000) { form.submit(api, 9, null) { true } }
            reject(40301) { form.submit(api, 9, 80) { false } }
            reject(50000) { form.submit(api, 9, 80) { true } }
            reject(40907) { form.submit(api, 8, 80) { true } }
            // Switching tabs reconstructs the form. The original key and upload remain scoped to this client.
            val reopened = api.referralApplications(0).items.single()
            assertEquals(0L, reopened.payable)
            assertEquals(9L, reopened.pendingAmount)
            assertEquals(55L, reopened.retry(api) { true })
            assertNull(reopened.pendingAmount)
            reject(40907) { reopened.retry(api) { true } }
            val sent = local.calls.filter { it.path == "settlements" }
            assertEquals(2, sent.size)
            assertFalse(sent.first().key.isNullOrBlank())
            assertEquals(sent.first().key, sent.last().key)
            assertEquals(body("sourceClubId" to 2, "amountCents" to 9, "acknowledged" to true, "invoiceMediaId" to 80),
                sent.last().data)
        }
    }
}
