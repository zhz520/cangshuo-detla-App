package cn.zhanxingge.club.core.network

import cn.zhanxingge.club.core.network.WeChatCashier.Phase
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class WeChatCashierTest {
    private val lab = WxLabIdentity("wx1234567890abcd11", "1000000011")
    private val payReq = body(
        "appId" to lab.appId, "partnerId" to lab.partnerId, "prepayId" to "wx_test", "packageValue" to "Sign=WXPay",
        "nonceStr" to "1b".repeat(16), "timeStamp" to Instant.now().epochSecond.toString(),
        "sign" to Base64.getEncoder().encodeToString(ByteArray(256) { it.toByte() })
    )
    private fun row(state: String = "NOT_STARTED", batch: Boolean = false, vararg extra: Pair<String, Any?>) =
        JsonObject(body("clubId" to 2, "orderId" to 10, "amountCents" to if (batch) 5300 else 2300,
            "orderIds" to buildJsonArray { add(10); if (batch) add(11) }, "batchId" to if (batch) 35 else null,
            "paymentAttemptId" to if (state == "NOT_STARTED") null else "P10",
            "orderStatus" to if (state == "PAID_CONFIRMED") "WAIT_GRAB" else "WAIT_PAY",
            "attemptState" to state, "canStartPay" to (state == "NOT_STARTED"), "canRetryPay" to false,
            "reviewRequired" to false, "localConfirmation" to false,
            "nextPollAfterMs" to if (state == "PENDING_CONFIRM") 2000 else 0) + body(*extra))

    private class Request(val path: String, val body: String, val key: String?, val scoped: Boolean)
    private inner class Fixture : AutoCloseable {
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val api = ClubApi("http://127.0.0.1:${server.address.port}/", "1", "lab-session", 2)
        val calls = CopyOnWriteArrayList<Request>()
        val target = PaymentTarget.resume(api, 10, 2300)
        @Volatile var reply = row()
        @Volatile var rejected = false
        @Volatile var beforeReturn: () -> Unit = {}
        init {
            server.createContext("/") { exchange ->
                val headers = exchange.requestHeaders
                calls += Request(exchange.requestMethod + " " + exchange.requestURI.path,
                    exchange.requestBody.use { it.readBytes().decodeToString() }, headers.getFirst("Idempotency-Key"),
                    headers.getFirst("X-Workspace-Mode") == "PLAYER_MODE" &&
                        headers.getFirst("Authorization") == "Bearer lab-session" && headers.getFirst("X-Club-Id") == "2")
                val data = body("code" to if (rejected) 50300 else 200, "data" to reply).toString().encodeToByteArray()
                beforeReturn()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(if (rejected) 503 else 200, data.size.toLong())
                exchange.responseBody.use { it.write(data) }
            }
            server.start()
        }
        override fun close() { api.close(); server.stop(0) }
    }

    @Test fun originalLaunchIsSingleUseAndOnlyBoundGetCanConfirm() = runBlocking {
        Fixture().use { f ->
            val cashier = WeChatCashier(f.target, lab) { true }
            val first = cashier.refresh()
            assertEquals(Phase.READY, first.phase)
            f.reply = row("PENDING_CONFIRM", false, "wxPay" to payReq)
            var returned: (() -> Unit)? = null
            var wakes = 0
            cashier.submit(first, { req, signal ->
                returned = signal
                assertEquals(payReq, body("appId" to req.appId, "partnerId" to req.partnerId,
                    "packageValue" to req.packageValue, "prepayId" to req.prepayId, "timeStamp" to req.timeStamp,
                    "nonceStr" to req.nonceStr, "sign" to req.sign))
                assertFalse(req.toString().contains(req.sign))
            }, { wakes++ })
            assertTrue(runCatching { cashier.submit(first, { _, _ -> fail() }, {}) }.isFailure)
            assertEquals("POST /api/v1/pay/prepay", f.calls.last().path)
            assertEquals(body("orderId" to 10).toString(), f.calls.last().body)
            assertFalse(f.calls.last().key.isNullOrBlank())
            repeat(2) { requireNotNull(returned).invoke() }
            assertEquals(1, wakes)
            assertEquals(2, f.calls.size)
            val pending = cashier.refresh()
            assertEquals(Phase.PENDING, pending.phase)
            assertEquals(2000L, pending.pollMillis)
            assertEquals("GET /api/v1/pay/attempts/P10", f.calls.last().path)
            f.reply = row("PAID_CONFIRMED", false, "paymentAttemptId" to "P11")
            assertTrue(runCatching { cashier.refresh() }.isFailure)
            f.reply = row("PAID_CONFIRMED")
            assertEquals(Phase.PAID, cashier.refresh().phase)
            assertTrue(f.calls.all { it.scoped })
            assertEquals(1, f.calls.count { it.path.startsWith("POST") })
        }
    }

    @Test fun secondChildRestoresBoundBatchAndUnknownPostOnlyQueriesOriginal() = runBlocking {
        Fixture().use { f ->
            val target = PaymentTarget.resume(f.api, 11, 3000)
            val cashier = WeChatCashier(target, lab) { true }
            f.reply = row(batch = true)
            val offer = cashier.refresh()
            assertEquals("GET /api/v1/orders/11/pay-attempt", f.calls.single().path)
            assertEquals(listOf(10L, 11L), offer.target.orders)
            assertEquals(5300L, offer.target.amountCents)
            f.rejected = true
            val err = runCatching { cashier.submit(offer, { _, _ -> fail() }, {}) }.exceptionOrNull()
            assertEquals(50300, (err as Rejected).code)
            val attempt = f.calls.last()
            assertEquals(body("batchId" to 35).toString(), attempt.body)
            f.rejected = false
            f.reply = row("PENDING_CONFIRM", true)
            val pending = cashier.refresh()
            assertEquals(Phase.PENDING, pending.phase)
            assertTrue(runCatching { cashier.submit(pending, { _, _ -> fail() }, {}) }.isFailure)
            f.reply = row("PAID_CONFIRMED", true, "orderIds" to buildJsonArray { add(10); add(12) })
            assertTrue(runCatching { cashier.refresh() }.isFailure)
            f.reply = row("PAID_CONFIRMED", true)
            assertEquals(Phase.PAID, cashier.refresh().phase)
            assertEquals("GET /api/v1/pay/attempts/P10", f.calls.last().path)
            assertEquals(1, f.calls.count { it.path.startsWith("POST") })
        }
    }

    @Test fun checkoutBatchPinsAmountMembershipAndCanonicalRetryKey() = runBlocking {
        Fixture().use { f ->
            val source = mutableListOf(11L, 10L)
            val selection = PaymentTarget.checkout(f.api, source, 5300, 35)
            source.clear()
            val cashier = WeChatCashier(selection, lab) { true }
            for (bad in listOf(row(), row("NOT_STARTED", true, "amountCents" to 5301),
                row("NOT_STARTED", true, "batchId" to 36), row("NOT_STARTED", true, "clubId" to 3),
                row("NOT_STARTED", true, "orderIds" to buildJsonArray { add(11); add(11) }))) {
                f.reply = bad
                assertTrue(runCatching { cashier.refresh() }.isFailure)
            }
            f.reply = row(batch = true)
            val offer = cashier.refresh()
            f.reply = row("PENDING_CONFIRM", true, "wxPay" to payReq)
            var launched = 0
            cashier.submit(offer, { _, _ -> launched++ }, {})
            assertEquals(1, launched)
            assertEquals(body("batchId" to 35).toString(), f.calls.last().body)
            val firstKey = f.calls.last().key
            f.reply = row("CLOSED_UNPAID", true, "canRetryPay" to true)
            val retry = cashier.refresh()
            assertEquals(Phase.RETRY, retry.phase)
            f.reply = row("PENDING_CONFIRM", true, "paymentAttemptId" to "P20", "wxPay" to payReq)
            cashier.submit(retry, { _, _ -> launched++ }, {})
            assertNotEquals(firstKey, f.calls.last().key)
            assertEquals(2, launched)
            f.reply = row("PAID_CONFIRMED", true, "paymentAttemptId" to "P20", "reviewRequired" to true)
            assertEquals(Phase.REVIEW, cashier.refresh().phase)
            assertEquals("GET /api/v1/pay/attempts/P20", f.calls.last().path)
        }
    }

    @Test fun conflictingTerminalTimeoutOrReviewNeverOffersRepayment() = runBlocking {
        Fixture().use { f ->
            for (bad in listOf(row("CLOSED_UNPAID"), row("NOT_STARTED", false, "canStartPay" to false),
                row("PENDING_CONFIRM", false, "canRetryPay" to true), row("UNKNOWN", false, "canRetryPay" to true),
                row("PAID_CONFIRMED", false, "orderStatus" to "WAIT_PAY"),
                row("FAILED_PRE_SEND", false, "canRetryPay" to true, "orderStatus" to "CANCELLED"),
                row("CLOSED_UNPAID", false, "canRetryPay" to true, "reviewRequired" to true))) {
                f.reply = bad
                val cashier = WeChatCashier(f.target, lab) { true }
                val denied = cashier.refresh()
                assertFalse(denied.phase in setOf(Phase.PAID, Phase.READY, Phase.RETRY))
                assertTrue(runCatching { cashier.submit(denied, { _, _ -> fail() }, {}) }.isFailure)
            }
            assertTrue(f.calls.all { it.path.startsWith("GET") })
        }
    }

    @Test fun postCloseAndAfterRefundRecordsReadLatestGroupOnlyOnDemand() = runBlocking {
        Fixture().use { f ->
            val closed = body("orderId" to 10, "status" to "CANCELLED", "amountCents" to 2300,
                "attempt" to body("paymentAttemptId" to "P10"))
            val refunded = body("orderId" to 11, "status" to "REFUNDED", "amountCents" to 0,
                "attempt" to body("paymentAttemptId" to "P11"))
            val one = requireNotNull(PaymentHistory.forDetail(f.api, 10, closed))
            val other = requireNotNull(PaymentHistory.forDetail(f.api, 11, refunded))
            assertTrue(f.calls.isEmpty())
            f.reply = row("CLOSED_UNPAID", false, "orderStatus" to "CANCELLED")
            assertEquals(PaymentHistory.State.UNPAID, one.read { true }.state)
            f.reply = row("PENDING_CONFIRM", false, "orderStatus" to "CANCELLED", "reviewRequired" to true,
                "nextPollAfterMs" to 0)
            assertEquals(PaymentHistory.State.REVIEW, one.read { true }.state)
            f.reply = row("PAID_CONFIRMED", true, "orderStatus" to "REFUNDED")
            val result = other.read { true }
            assertEquals(PaymentHistory.State.PAID, result.state)
            assertEquals(5300L, result.originalCents)
            assertEquals(2, result.count)
            f.reply = row("PAID_CONFIRMED", true, "reviewRequired" to true)
            assertEquals(PaymentHistory.State.REVIEW, other.read { true }.state)
            assertEquals(listOf(10, 10, 11, 11).map { "GET /api/v1/orders/$it/pay-attempt" }, f.calls.map { it.path })
            assertTrue(f.calls.all { it.scoped && it.key == null })
        }
    }

    @Test fun historyRejectsWrongSessionMissingAttemptAndUnrelatedGroups() = runBlocking {
        Fixture().use { f ->
            val noAttempt = body("orderId" to 10, "status" to "CANCELLED")
            val valid = JsonObject(noAttempt + body("attempt" to body("paymentAttemptId" to "P10")))
            assertNull(PaymentHistory.forDetail(f.api, 10, noAttempt))
            assertNull(PaymentHistory.forDetail(f.api, 11, valid))
            assertNull(PaymentHistory.forDetail(f.api.at(2, Mode.MERCHANT_MODE), 10, valid))
            assertNull(PaymentHistory.forDetail(f.api, 10, JsonObject(valid + body("status" to "WAIT_PAY"))))
            val record = requireNotNull(PaymentHistory.forDetail(f.api, 10, valid))
            assertTrue(runCatching { record.read { false } }.isFailure)
            assertTrue(f.calls.isEmpty())
            for (bad in listOf(row(), row("PAID_CONFIRMED", false, "clubId" to 3),
                row("PAID_CONFIRMED", false, "paymentAttemptId" to "P99"),
                row("PAID_CONFIRMED", true, "orderId" to 11, "orderIds" to buildJsonArray { add(11); add(12) }))) {
                f.reply = bad
                assertTrue(runCatching { record.read { true } }.isFailure)
            }
            val focused = java.util.concurrent.atomic.AtomicBoolean(true)
            f.reply = row("PAID_CONFIRMED")
            f.beforeReturn = { focused.set(false) }
            assertTrue(runCatching { record.read { focused.get() } }.isFailure)
            f.api.close()
            assertTrue(runCatching { record.read { true } }.isFailure)
            assertEquals(5, f.calls.size)
            assertTrue(f.calls.all { it.path == "GET /api/v1/orders/10/pay-attempt" })
        }
    }

    @Test fun invalidOrUnexpectedSdkArgumentsAreNeverDispatched() {
        for (change in listOf(body("appId" to "wxOther"), body("partnerId" to "1000000000"),
            body("packageValue" to "other"), body("timeStamp" to "1000000000"), body("timeStamp" to 12345),
            body("nonceStr" to "bad"), body("sign" to "invalid"), body("prepayId" to "a/b"),
            body("extra" to "navigate"))) {
            assertTrue(runCatching { WxPayReq(JsonObject(payReq + change), lab) }.isFailure)
        }
    }

    @Test fun accountRoleAndLifecycleFenceBlocksLateLaunchAndSdkReturn() = runBlocking {
        Fixture().use { f ->
            val second = f.api.at(2)
            assertFalse(f.target.belongsTo(second))
            assertFalse(f.target.belongsTo(f.api.at(1)))
            assertTrue(runCatching { PaymentTarget.resume(f.api.at(2, Mode.MERCHANT_MODE), 10, 2300) }.isFailure)
            assertTrue(runCatching { PaymentTarget.resume(f.api.at(2, Mode.BOOSTER_MODE), 10, 2300) }.isFailure)
            val active = java.util.concurrent.atomic.AtomicBoolean(true)
            val disabled = WeChatCashier(f.target, null) { true }
            val notAllowed = disabled.refresh()
            assertTrue(runCatching { disabled.submit(notAllowed, { _, _ -> fail() }, {}) }.isFailure)
            assertEquals(1, f.calls.size)
            val cashier = WeChatCashier(f.target, lab) { active.get() }
            val start = cashier.refresh()
            f.beforeReturn = { active.set(false) }
            f.reply = row("PENDING_CONFIRM", false, "wxPay" to payReq)
            var handoffs = 0
            val result = runCatching { cashier.submit(start, { _, _ -> handoffs++ }, {}) }.exceptionOrNull()
            assertEquals(40302, (result as Rejected).code)
            assertEquals(0, handoffs)
            f.beforeReturn = {}
            active.set(true)
            f.reply = row()
            val fresh = WeChatCashier(f.target, lab) { true }
            val latest = fresh.refresh()
            f.reply = row("PENDING_CONFIRM", false, "wxPay" to payReq)
            var returns = 0
            var callback: (() -> Unit)? = null
            fresh.submit(latest, { _, signal -> callback = signal }, { returns++ })
            f.api.close()
            requireNotNull(callback).invoke()
            assertEquals(0, returns)
            assertTrue(runCatching { fresh.refresh() }.isFailure)
            second.close()
        }
    }
}
