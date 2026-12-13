package cn.zhanxingge.club.core.network

import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

// P13 knows the entire purchase. P17 knows just the tapped order until the owner-scoped read.
class PaymentTarget private constructor(
    internal val owner: ClubApi, ids: List<Long>, val amountCents: Long, val batchId: Long?, private val fromList: Boolean
) {
    val orders: List<Long> = Collections.unmodifiableList(ids.sorted())
    val orderId get() = orders.first()
    val local get() = owner.localCashier
    fun belongsTo(api: ClubApi) = owner === api && api.playerSession

    init {
        require(owner.playerSession && orders.size in 1..30 && orders.all { it > 0 } &&
            orders.distinct().size == orders.size && amountCents > 0)
        require(if (orders.size == 1) batchId == null else batchId != null && batchId > 0)
    }

    companion object {
        fun checkout(api: ClubApi, orders: List<Long>, cents: Long, batch: Long?) =
            PaymentTarget(api, orders, cents, batch, false)
        fun resume(api: ClubApi, selected: Long, cents: Long) =
            PaymentTarget(api, listOf(selected), cents, null, true)
        internal fun group(owner: ClubApi, row: JsonObject): PaymentTarget {
            require(row.num("clubId") == owner.club)
            val ids = row.getValue("orderIds").jsonArray.map { it.jsonPrimitive.long }
            val batch = row["batchId"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.long
            val actual = checkout(owner, ids, row.num("amountCents"), batch)
            require(row.num("orderId") == actual.orderId)
            return actual
        }
    }

    internal fun bind(row: JsonObject): PaymentTarget {
        val actual = group(owner, row)
        if (fromList && actual.batchId != null) {
            require(orderId in actual.orders && actual.amountCents > amountCents)
        } else {
            require(orders == actual.orders && batchId == actual.batchId && amountCents == actual.amountCents)
        }
        return actual
    }
}

// P17 history is a deliberate one-shot read, never a checkout or an SDK handoff.
// The order summary is net of refunds. Only the owner's attempt has the original group total.
class PaymentHistory private constructor(private val api: ClubApi, private val order: Long, private val child: String) {
    enum class State { PAID, UNPAID, REVIEW }
    class Record internal constructor(val state: State, val originalCents: Long, val count: Int)

    companion object {
        private val paid = setOf("WAIT_GRAB", "SERVING", "WAIT_CONFIRM", "COMPLETED", "REFUNDED")
        private val attemptPattern = Regex("[A-Za-z0-9_-]{1,64}")
        fun forDetail(api: ClubApi, selected: Long, detail: JsonElement): PaymentHistory? {
            if (!api.playerSession || selected <= 0 || detail.num("orderId") != selected ||
                detail.str("status") !in paid && detail.str("status") != "CANCELLED") return null
            val child = detail.child("attempt")["paymentAttemptId"] as? JsonPrimitive ?: return null
            if (!child.isString || !child.content.matches(attemptPattern)) return null
            return PaymentHistory(api, selected, child.content)
        }
    }

    suspend fun read(active: () -> Boolean): Record {
        suspend fun guard() {
            currentCoroutineContext().ensureActive()
            if (!api.playerSession || !active()) throw Rejected(40302)
        }
        guard()
        val row = api.get(API + "orders/$order/pay-attempt").jsonObject
        guard()
        val group = PaymentTarget.group(api, row)
        val first = row.getValue("paymentAttemptId").jsonPrimitive
        require(first.isString && first.content.matches(attemptPattern) && order in group.orders)
        // The server uses the lowest child as the group's cursor, not necessarily the tapped child.
        require((order == group.orderId) == (first.content == child))
        require(row["localConfirmation"] == JsonPrimitive(false) ||
            (api.localCashier && row["localConfirmation"] == JsonPrimitive(true)))
        val status = row.str("orderStatus")
        val attempt = row.str("attemptState")
        val state = when {
            row["reviewRequired"] != JsonPrimitive(false) || row["canStartPay"] != JsonPrimitive(false) ||
                row["canRetryPay"] != JsonPrimitive(false) -> State.REVIEW
            attempt == "PAID_CONFIRMED" && status in paid -> State.PAID
            attempt in setOf("CLOSED_UNPAID", "FAILED_PRE_SEND") && status == "CANCELLED" -> State.UNPAID
            else -> State.REVIEW
        }
        return Record(state, group.amountCents, group.orders.size)
    }
}

// The normal builds have no credentials or SDK. A lab identity is valid only on a loopback client.
class WxLabIdentity(val appId: String, val partnerId: String)

// PayReq fields are opaque strings. Never put the request into UI state, logs, a URL or saved state.
class WxPayReq internal constructor(raw: JsonObject, pinned: WxLabIdentity) {
    private fun JsonObject.field(key: String) = getValue(key).jsonPrimitive.also { require(it.isString) }.content
    val appId = raw.field("appId")
    val partnerId = raw.field("partnerId")
    val prepayId = raw.field("prepayId")
    val packageValue = raw.field("packageValue")
    val nonceStr = raw.field("nonceStr")
    val timeStamp = raw.field("timeStamp")
    val sign = raw.field("sign")

    init {
        require(raw.size == 7 && appId == pinned.appId && partnerId == pinned.partnerId &&
            packageValue == "Sign=WXPay" && prepayId.matches(Regex("[A-Za-z0-9_-]{1,64}")) &&
            nonceStr.matches(Regex("[0-9a-f]{32}")) && timeStamp.matches(Regex("[1-9][0-9]{9}")) &&
            timeStamp.toLong() - Instant.now().epochSecond in -300L..300L && sign.length == 344)
        val signature = Base64.getDecoder().decode(sign)
        require(signature.size == 256 && Base64.getEncoder().encodeToString(signature) == sign)
    }
    override fun toString() = "WeChat APP PayReq"
}

class WeChatCashier(
    private val selected: PaymentTarget, identity: WxLabIdentity?, private val active: () -> Boolean
) {
    enum class Phase { READY, RETRY, PENDING, REVIEW, PAID, CLOSED }
    class Snapshot internal constructor(
        val selection: PaymentTarget, val target: PaymentTarget, val phase: Phase, val attempt: String?, val pollMillis: Long
    )

    private var target = selected
    private val api = selected.owner
    private val lab = identity?.takeIf { api.localCashier }
    val sandbox get() = lab != null
    private val lock = Mutex()
    private var shown: Snapshot? = null
    private var cursor: String? = null

    private suspend fun guard() {
        currentCoroutineContext().ensureActive()
        if (!api.playerSession || !active()) throw Rejected(40302)
    }

    private fun parse(row: JsonObject, expected: String?): Snapshot {
        val original = target.bind(row)
        val state = row.str("attemptState")
        val attempt = row["paymentAttemptId"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.let {
            require(it.isString && it.content.matches(Regex("[A-Za-z0-9_-]{1,64}")))
            it.content
        }
        require((state == "NOT_STARTED") == (attempt == null) && (expected == null || attempt == expected))
        val status = row.str("orderStatus")
        val waiting = status == "WAIT_PAY"
        fun flag(key: String): Boolean {
            val value = row.getValue(key).jsonPrimitive
            require(!value.isString)
            return value.boolean
        }
        require(!flag("localConfirmation") || sandbox)
        val start = flag("canStartPay")
        val retry = flag("canRetryPay")
        val phase = when {
            flag("reviewRequired") || (start && state != "NOT_STARTED") ||
                (retry && state !in setOf("CLOSED_UNPAID", "FAILED_PRE_SEND")) -> Phase.REVIEW
            state == "PAID_CONFIRMED" && status in setOf("WAIT_GRAB", "SERVING", "WAIT_CONFIRM", "COMPLETED") -> Phase.PAID
            state == "PENDING_CONFIRM" && waiting -> Phase.PENDING
            state == "NOT_STARTED" && waiting && start -> Phase.READY
            state in setOf("CLOSED_UNPAID", "FAILED_PRE_SEND") && waiting && retry -> Phase.RETRY
            status in setOf("CANCELLED", "REFUNDED") || state in setOf("CLOSED_UNPAID", "FAILED_PRE_SEND", "NOT_STARTED") -> Phase.CLOSED
            else -> Phase.REVIEW
        }
        val delay = if (phase == Phase.PENDING) row.num("nextPollAfterMs").also { require(it in 1000L..60000L) } else 0L
        return Snapshot(selected, original, phase, attempt, delay)
    }

    // The only source of a PAID screen is this authenticated, uncached GET.
    suspend fun refresh(): Snapshot = lock.withLock {
        guard()
        shown = null
        val path = cursor?.let { "pay/attempts/$it" } ?: "orders/${target.orderId}/pay-attempt"
        val result = api.get(API + path).jsonObject
        guard()
        val next = parse(result, cursor)
        target = next.target
        cursor = next.attempt
        shown = next
        next
    }

    // Consume the exact displayed offer once. A lost response resolves by order, never by a blind POST.
    suspend fun submit(
        offer: Snapshot, launch: (request: WxPayReq, onReturn: () -> Unit) -> Unit, synchronize: () -> Unit
    ) = lock.withLock {
        guard()
        val registered = lab ?: throw Rejected(50300)
        if (shown !== offer || offer.phase !in setOf(Phase.READY, Phase.RETRY)) throw Rejected(40907)
        shown = null
        cursor = null
        val request = target.batchId?.let { body("batchId" to it) } ?: body("orderId" to target.orderId)
        // Deterministic across P13/P17 and process recreation. Only a terminal previous attempt changes this key.
        val binding = "wx-app:${api.club}:$request:${offer.attempt.orEmpty()}"
        val key = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(binding.encodeToByteArray()))
        val response = api.write(API + "pay/prepay", request, key = key).jsonObject
        guard()
        val pending = parse(response, null)
        require(pending.attempt != null)
        cursor = pending.attempt
        val payload = response["wxPay"]?.takeUnless { it is JsonNull } ?: return@withLock
        require(pending.phase == Phase.PENDING && pending.attempt != offer.attempt &&
            response["localConfirmation"] == JsonPrimitive(false))
        val req = WxPayReq(payload.jsonObject, registered)
        val returned = AtomicBoolean()
        launch(req) {
            // Neither an SDK response code nor an external Intent can supply a payment result.
            if (returned.compareAndSet(false, true) && api.playerSession && active() &&
                cursor == pending.attempt) synchronize()
        }
    }
}
