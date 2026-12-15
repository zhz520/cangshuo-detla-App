package cn.zhanxingge.club.core.network

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.serialization.json.*

/** APP-only projections. The merchant rebate ledger and private invoice objects are not payment evidence. */
data class ReferralSummary(
    val code: String, val levelName: String, val lifetime: Boolean, val shareBps: Long, val personal: Boolean,
    val month: String, val activeClubs: Long, val estimateCents: Long?, val verifiedNetCents: Long?, val noPayouts: Boolean,
    val codeEnabled: Boolean = true
)
data class ReferralSource(val id: Long, val name: String, val opened: Instant?, val expires: Instant?)
data class ReferralPage(val sources: List<ReferralSource>, val next: Long?)
data class ReferralAmounts(val earned: Long, val refunded: Long, val withheld: Long, val released: Long, val net: Long)
data class ReviewedSeal(val sealedAt: Instant, val amounts: ReferralAmounts)
data class OfflineReview(val tax: Long, val paidNet: Long?, val verifiedAt: Instant?)
data class ReferralMonth(
    val id: Long, val name: String?, val month: String, val sealedAt: Instant?, val verified: ReferralAmounts?,
    val web: ReviewedSeal? = null
)
enum class ReferralCheck { PENDING, REVIEW_VERIFIED, REBATE_POSTED, PAY_VERIFIED, REJECTED, NOT_VERIFIABLE }
data class ReferralReceipt(
    val id: Long, val name: String?, val month: String?, val kind: String, val gross: Long,
    val check: ReferralCheck, val tax: Long?, val paidNet: Long?, val paidAt: Instant?,
    val web: OfflineReview? = null
)
data class ReferralHistory(
    val statements: List<ReferralMonth>, val moreStatements: Boolean,
    val requests: List<ReferralReceipt>, val moreRequests: Boolean
)

private const val LIMIT = 30
private fun invalid(): Nothing = throw Rejected(40907)
private fun JsonObject.number(field: String): Long {
    val value = str(field)
    return value.toLongOrNull()?.takeIf { it.toString() == value } ?: invalid()
}
private fun JsonObject.positive(key: String) = number(key).takeIf { it > 0 } ?: invalid()
private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }
    ?.content ?: invalid()
private fun JsonObject.toggle(key: String) = when (this[key]) {
    JsonPrimitive(true), JsonPrimitive(1) -> true
    JsonPrimitive(false), JsonPrimitive(0) -> false
    else -> invalid()
}
private fun JsonObject.month(key: String) =
    text(key).takeIf { it.matches(Regex("[0-9]{4}-(0[1-9]|1[0-2])")) } ?: invalid()

private fun JsonObject.time(key: String): Instant? {
    if (this[key] == null || this[key] == JsonNull) return null
    val raw = text(key)
    // Server stores UTC DATETIME; older SQL projections may omit the offset.
    return runCatching { Instant.parse(raw) }.getOrNull()
        ?: runCatching { LocalDateTime.parse(raw.replace(' ', 'T')).toInstant(ZoneOffset.UTC) }.getOrNull()
        ?: invalid()
}

private fun JsonObject.list(): List<JsonObject> {
    val array = get("items") as? JsonArray ?: invalid()
    if (array.size > LIMIT || (toggle("hasMore") && array.size != LIMIT)) invalid()
    return array.map { it as? JsonObject ?: invalid() }
}

// No snapshot of a stored user or workspace can be used after Account/Club switch.
private suspend fun ClubApi.personalProjection(path: String): JsonObject {
    if (!playerSession) throw Rejected(40301)
    val value = get(API + "promoter/" + path)
    if (!playerSession) throw Rejected(40301)
    return value as? JsonObject ?: invalid()
}

suspend fun ClubApi.referralSummary(): ReferralSummary = personalProjection("workbench").let { j ->
    val estimated = when (j.text("estimateState")) {
        "NO_LEDGER" -> null
        "LEDGER_ESTIMATE" -> j.number("currentEstimateCents")
        else -> invalid()
    }
    val state = j.text("payoutState")
    val verified = when (state) {
        "VERIFIED" -> j.positive("verifiedPaidNetCents")
        "NO_PAYOUTS", "NOT_VERIFIABLE" -> null
        else -> invalid()
    }
    val personal = when (j.text("entityType")) {
        "NATURAL_PERSON" -> true
        "ENTERPRISE", "INDIVIDUAL_BIZ" -> false
        else -> invalid()
    }
    ReferralSummary(j.text("code").takeIf { it.length <= 32 && it.none(Char::isISOControl) } ?: invalid(),
        j.text("levelName"), j.toggle("lifetime"), j.number("shareBps").takeIf { it in 0L..10000L } ?: invalid(),
        personal, j.month("month"), j.number("activeSourceClubs").takeIf { it >= 0 } ?: invalid(),
        estimated, verified, state == "NO_PAYOUTS", when (j["codeEnabled"]) {
            null, JsonPrimitive(true) -> true
            JsonPrimitive(false) -> false
            else -> invalid()
        })
}

suspend fun ClubApi.referralSources(after: Long): ReferralPage {
    if (after < 0) throw Rejected(40000)
    val response = personalProjection("referred-clubs?after=$after&limit=$LIMIT")
    var previous = after
    val sources = response.list().map { item ->
        val id = item.positive("sourceClubId")
        if (id <= previous || item.text("verificationState") != "NOT_VERIFIABLE" ||
            item.text("proofRequirement") != "ORIGINAL_PAYMENT_AND_RECONCILED_DAILY_BILLS") invalid()
        previous = id
        val expiry = item.time("expiresAt")
        if (item.toggle("lifetime") != (expiry == null)) invalid()
        // No estimated sales or cash contribution from the older, mixed-basis dashboard.
        ReferralSource(id, item.text("name"), item.time("openedAt"), expiry)
    }
    val next = if (response.toggle("hasMore"))
        response.positive("nextAfter").takeIf { it == previous && it > after } ?: invalid() else null
    return ReferralPage(sources, next)
}

private fun JsonObject.currentName(): String? {
    if (get("sourceClubId") == null || get("sourceClubId") == JsonNull) return null
    positive("sourceClubId")
    return text("name")
}

// Keep a platform-reviewed document separate from independently signed payment evidence.
private fun JsonObject.webReview(): JsonObject? {
    val raw = this["webVerification"] ?: return null
    if (raw == JsonNull) return null
    if (text("verificationState") != "NOT_VERIFIABLE") invalid()
    return raw as? JsonObject ?: invalid()
}

private fun JsonObject.webMoney(key: String): Long {
    val raw = text(key)
    return raw.toLongOrNull()?.takeIf { it.toString() == raw } ?: invalid()
}

private fun JsonObject.amounts(web: Boolean): ReferralAmounts {
    fun cents(key: String) = if (web) webMoney(key) else number(key)
    val value = ReferralAmounts(cents("earnedCents"), cents("refundCents"), cents("penaltyCents"),
        cents("releaseCents"), cents("netCents"))
    if (minOf(value.earned, value.refunded, value.withheld, value.released) < 0 ||
        value.earned.toBigInteger() - value.refunded.toBigInteger() - value.withheld.toBigInteger() +
            value.released.toBigInteger() != value.net.toBigInteger()) invalid()
    return value
}

private fun JsonObject.statement(): ReferralMonth {
    val signed = when (text("verificationState")) {
        "NOT_VERIFIABLE" -> null
        "SIGNED_SEAL" -> amounts(web = false)
        else -> invalid()
    }
    val web = webReview()?.let {
        if (it.text("state") != "WEB_VERIFIED_SEAL") invalid()
        ReviewedSeal(it.time("sealedAt") ?: invalid(), it.amounts(web = true))
    }
    return ReferralMonth(positive("statementId"), currentName(), month("settleMonth"),
        if (signed == null) null else time("sealedAt") ?: invalid(), signed, web)
}

private fun JsonObject.receipt(): ReferralReceipt {
    val id = positive("requestId")
    val state = text("state")
    val kind = text("kind").takeIf { it in setOf("BANK_INVOICE", "WITHHOLD", "REBATE") } ?: invalid()
    val check = ReferralCheck.entries.firstOrNull { it.name == text("verificationState") } ?: invalid()
    val month = if (str("settleMonth").isBlank()) null else month("settleMonth")
    val gross = positive("grossCents")
    val reviewed = check == ReferralCheck.PAY_VERIFIED || check == ReferralCheck.REVIEW_VERIFIED
    val tax = if (reviewed) number("taxCents").takeIf { it in 0L until gross && (it == 0L || kind == "WITHHOLD") } ?: invalid()
        else null
    val paid = check == ReferralCheck.PAY_VERIFIED
    val net = if (paid) positive("paidNetCents").takeIf { it == gross - requireNotNull(tax) } ?: invalid() else null
    val valid = when (check) {
        ReferralCheck.PAY_VERIFIED -> state == "PAID" && kind != "REBATE" && month != null
        ReferralCheck.REBATE_POSTED -> state == "CONVERTED" && kind == "REBATE" && month != null
        ReferralCheck.REVIEW_VERIFIED -> state == "REVIEWED" && month != null
        ReferralCheck.PENDING -> month != null && state == (if (kind == "BANK_INVOICE") "PENDING_INVOICE" else "PENDING_TAX")
        ReferralCheck.REJECTED -> state == "REJECTED"
        ReferralCheck.NOT_VERIFIABLE -> true
    }
    if (!valid) invalid()
    val web = webReview()?.let { proof ->
        if (month == null || kind == "REBATE") invalid()
        val withheld = proof.webMoney("taxCents").takeIf { it in 0L until gross && (it == 0L || kind == "WITHHOLD") } ?: invalid()
        when (proof.text("state")) {
            "WEB_REVIEWED" -> {
                if (state != "REVIEWED" || listOf("paidNetCents", "verifiedAt").any { proof[it] != null && proof[it] != JsonNull }) invalid()
                OfflineReview(withheld, null, null)
            }
            "WEB_OFFLINE_SETTLED" -> {
                val amount = proof.webMoney("paidNetCents")
                if (state != "PAID" || amount != gross - withheld) invalid()
                OfflineReview(withheld, amount, proof.time("verifiedAt") ?: invalid())
            }
            else -> invalid()
        }
    }
    return ReferralReceipt(id, currentName(), month, kind, gross, check, tax, net,
        if (paid) time("verifiedAt") ?: invalid() else null, web)
}

suspend fun ClubApi.referralHistory(statementPage: Int, requestPage: Int): ReferralHistory {
    if (statementPage !in 1..10000 || requestPage !in 1..10000) throw Rejected(40000)
    val response = personalProjection("settlement-history?statementPage=$statementPage&requestPage=$requestPage&limit=$LIMIT")
    val statements = response.child("statements")
    val requests = response.child("requests")
    if (statements.number("page") != statementPage.toLong() || requests.number("page") != requestPage.toLong()) invalid()
    val bills = statements.list().map { it.statement() }
    val records = requests.list().map { it.receipt() }
    if (bills.map { it.id }.distinct().size != bills.size || records.map { it.id }.distinct().size != records.size) invalid()
    return ReferralHistory(bills, statements.toggle("hasMore") && statementPage < 10000, records,
        requests.toggle("hasMore") && requestPage < 10000)
}

/** A closed Shanghai business day's verified promoter orders, not the month's or whole store's totals. */
data class VerifiedReferralAmounts(val orders: Long, val effectiveSalesCents: Long, val netCashContributionCents: Long)
class ReferralCashDay internal constructor(
    private val owner: ClubApi, val sourceId: Long, val date: LocalDate, val amounts: VerifiedReferralAmounts?
) {
    fun matches(api: ClubApi, id: Long, businessDate: LocalDate): Boolean =
        api === owner && api.playerSession && sourceId == id && date == businessDate
}

fun referralBusinessDate(value: String): LocalDate? {
    if (!value.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) return null
    val day = runCatching { LocalDate.parse(value) }.getOrNull() ?: return null
    val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
    return day.takeIf { it >= today.minusDays(31) && it < today }
}

suspend fun ClubApi.referralCashDay(sourceId: Long, date: LocalDate): ReferralCashDay {
    if (sourceId <= 0 || referralBusinessDate(date.toString()) != date) throw Rejected(40000)
    val reply = personalProjection("referred-clubs/$sourceId/verified-cash?date=$date")
    if (reply.text("sourceClubId") != sourceId.toString() || reply.text("businessDate") != date.toString() ||
        reply.text("zone") != "Asia/Shanghai" || reply.text("scope") != "VERIFIED_PROMOTER_ORDER_SUBSET") invalid()
    val amounts = when (reply.text("evidenceState")) {
        "NOT_VERIFIABLE" -> {
            if (listOf("verifiedOrderCount", "effectiveSalesCents", "netCashContributionCents")
                    .any { reply[it] != JsonNull }) invalid()
            null
        }
        "VERIFIED" -> {
            val count = reply["verifiedOrderCount"] as? JsonPrimitive ?: invalid()
            if (count.isString) invalid()
            val orders = reply.positive("verifiedOrderCount").takeIf { it <= 64 } ?: invalid()
            // Money is lossless, signed, canonical integer cents, not a JavaScript number or currency string.
            reply.text("effectiveSalesCents")
            reply.text("netCashContributionCents")
            VerifiedReferralAmounts(orders, reply.number("effectiveSalesCents"), reply.number("netCashContributionCents"))
        }
        else -> invalid()
    }
    return ReferralCashDay(this, sourceId, date, amounts)
}

/** Pending write state stays attached to one live player client and source, not to a composable tab. */
private data class ClaimAttempt(val payload: JsonObject, val key: String)
private class ClaimSlot {
    val mutex = kotlinx.coroutines.sync.Mutex()
    @Volatile var unknown: ClaimAttempt? = null
}
private val claims = java.util.WeakHashMap<ClubApi, MutableMap<Long, ClaimSlot>>()
private fun ClubApi.claimSlot(source: Long): ClaimSlot = synchronized(claims) {
    claims.getOrPut(this) { mutableMapOf() }.getOrPut(source) { ClaimSlot() }
}

/** Legacy balances are for input limits only, never used as receipts or as sales. */
class ReferralApplication internal constructor(
    private val owner: ClubApi, private val code: String, val source: ReferralSource, val personal: Boolean,
    val payable: Long, val held: Long, val frozen: Long, val recovery: Long
) {
    private val slot = owner.claimSlot(source.id)
    private var submitted = false
    val pendingAmount: Long? get() = slot.unknown?.payload?.num("amountCents")?.takeIf { owner.playerSession }

    suspend fun retry(api: ClubApi, stillVisible: () -> Boolean): Long {
        val prior = slot.unknown ?: throw Rejected(40907)
        return write(api, prior.payload, prior, stillVisible)
    }

    suspend fun submit(api: ClubApi, amount: Long, invoice: Long?, stillVisible: () -> Boolean): Long {
        if (owner !== api || !api.playerSession || !stillVisible()) throw Rejected(40301)
        if (amount !in 1L..payable || personal != (invoice == null) || invoice != null && invoice <= 0) throw Rejected(40000)
        return write(api, body("sourceClubId" to source.id, "amountCents" to amount, "acknowledged" to true,
            "invoiceMediaId" to invoice), null, stillVisible)
    }

    private suspend fun write(api: ClubApi, payload: JsonObject, replay: ClaimAttempt?, stillVisible: () -> Boolean): Long {
        if (owner !== api || !api.playerSession || !stillVisible()) throw Rejected(40301)
        if (!slot.mutex.tryLock()) throw Rejected(40907)
        try {
            if (submitted) throw Rejected(40907)
            val previous = slot.unknown
            if ((replay != null && previous !== replay) || (previous != null && previous.payload != payload)) throw Rejected(40907)
            val summary = api.referralSummary()
            if (summary.code != code || summary.personal != personal ||
                api.referralSources(source.id - 1).sources.firstOrNull() != source || !api.playerSession || !stillVisible())
                throw Rejected(40301)
            val key = previous?.key ?: java.util.UUID.randomUUID().toString()
            slot.unknown = ClaimAttempt(payload, key)
            val reply = try {
                api.write(API + "promoter/settlements", payload, key = key)
            } catch (e: Rejected) {
                // A revoked role/workspace says nothing about an earlier attempt's result.
                if (e.code in setOf(40000, 40906)) slot.unknown = null
                throw e
            }
            if (reply.num("requestId") <= 0 ||
                reply.str("state") != (if (personal) "PENDING_TAX" else "PENDING_INVOICE")) invalid()
            submitted = true
            slot.unknown = null
            return reply.num("requestId")
        } finally {
            slot.mutex.unlock()
        }
    }
}

data class ReferralApplications(val items: List<ReferralApplication>, val next: Long?)

suspend fun ClubApi.referralApplications(after: Long): ReferralApplications {
    val principal = referralSummary()
    val page = referralSources(after)
    if (page.sources.isEmpty()) return ReferralApplications(emptyList(), null)
    val limits = personalProjection("dashboard")
    val entity = limits.str("entityType")
    if (limits.number("linkedClubId") != 0L || limits.str("code") != principal.code || limits.str("status") != "ACTIVE" ||
        entity !in setOf("NATURAL_PERSON", "ENTERPRISE", "INDIVIDUAL_BIZ") ||
        (entity == "NATURAL_PERSON") != principal.personal) throw Rejected(40302)
    val rows = limits.rows("clubs").groupBy { it.num("sourceClubId") }
    val form = page.sources.map { source ->
        val row = rows[source.id]?.singleOrNull()?.takeIf { it.str("name") == source.name } ?: invalid()
        fun balance(key: String) = row.number(key).takeIf { it >= 0 } ?: invalid()
        ReferralApplication(this, principal.code, source, principal.personal, balance("payableCents"),
            balance("heldCents"), row.number("frozenCents"), balance("recoveryCents"))
    }
    return ReferralApplications(form, page.next)
}
