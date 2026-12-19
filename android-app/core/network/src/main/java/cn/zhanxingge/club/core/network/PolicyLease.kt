package cn.zhanxingge.club.core.network

import java.util.WeakHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

enum class PolicyRenewal {
    RENEWED, SUPERSEDED_SAME_SCOPE, DENIED;

    fun keepListening(revoke: () -> Unit): Boolean {
        if (this != DENIED) return true
        revoke()
        return false
    }
}

/** Non-persistent authorization for one foreground generation. A locked listener never renews it. */
class PolicyLease(
    private val accepted: AppAgreement, val buildCode: Int, private val elapsed: () -> Long
) {
    companion object {
        const val LIFETIME_MS = 300_000L
        const val RESUME_MS = 30_000L
        const val RENEW_MS = 45_000L
        const val FOREGROUND_MS = 90_000L
    }
    init { require(buildCode > 0) }
    private val clients = WeakHashMap<ClubApi, Unit>()
    private val revoked = CompletableDeferred<Unit>()
    @Volatile var updateBlocked: Boolean = false
        private set
    internal fun blockBuild() { updateBlocked = true; revoke() }
    private var issued = elapsed()
    private var away: Long? = null
    private var revision = 0L
    private var checkedAt = issued
    private var frame: JsonElement? = null
    private var allowsRolling = false
    private var proof: ListeningProof? = null
    internal fun clock() = elapsed
    internal fun invalidated() = revoked.isCompleted || updateBlocked
    @Synchronized internal fun listeningProof(club: Long) = proof?.takeIf {
        it.club == club && !invalidated() && remaining() > 0
    }
    private fun frameOf(init: JsonElement) = body(
        "lastActiveClubId" to (init as? kotlinx.serialization.json.JsonObject)?.get("lastActiveClubId"),
        "clubs" to (init as? kotlinx.serialization.json.JsonObject)?.get("clubs"),
        "identities" to (init as? kotlinx.serialization.json.JsonObject)?.get("identities"),
        "externalPromoter" to (init as? kotlinx.serialization.json.JsonObject)?.get("externalPromoter"),
        "officialExperienceClubId" to (init as? kotlinx.serialization.json.JsonObject)?.get("officialExperienceClubId"),
        "version" to init.child("version"),
        "maintenance" to init.child("maintenance"),
        "entryConfig" to init.child("entryConfig")
    )
    @Synchronized fun bindScope(init: JsonElement) {
        check(frame == null && !invalidated())
        frame = frameOf(init)
        proof = try {
            ListeningProof.from(init, buildCode).takeIf { init.androidPolicy().agreement == accepted }
        } catch (_: PolicyUnavailable) { null }
        // Bootstrap does not contain granular merchant grants or the promoter certification proof.
        // Any such workspace on this session, including hidden/precomposed routes, keeps a hard cap.
        allowsRolling = !init.flag("externalPromoter") &&
            init.rows("identities").none { it.str("mode") == Mode.MERCHANT_MODE.name }
    }

    @Synchronized fun canRoll(): Boolean = allowsRolling

    @Synchronized fun remaining(): Long {
        val age = elapsed() - issued
        return if (revoked.isCompleted || age !in 0L until LIFETIME_MS) 0 else LIFETIME_MS - age
    }

    @Synchronized internal fun bind(api: ClubApi) {
        if (!revoked.isCompleted) clients[api] = Unit
    }

    @Synchronized internal fun unbind(api: ClubApi) { clients.remove(api) }

    fun revoke() {
        val bound = synchronized(this) {
            if (!revoked.complete(Unit)) return
            frame = null
            proof = null
            clients.keys.toList().also { clients.clear() }
        }
        bound.forEach { it.close() }
    }

    suspend fun awaitExpiry() {
        while (true) {
            val left = remaining()
            if (left == 0L || withTimeoutOrNull(left) { revoked.await() } != null) return
        }
    }

    @Synchronized fun stopped() { if (away == null) away = elapsed() }

    @Synchronized fun mayResume(): Boolean {
        val since = away
        away = null
        return remaining() > 0 && (since == null || elapsed() - maxOf(issued, since) in 0L until RESUME_MS)
    }

    internal class Ticket(val owner: PolicyLease, val revision: Long, val started: Long, val foreground: Boolean)
    @Synchronized internal fun beginRenewal(foreground: Boolean = false): Ticket? {
        val limit = if (foreground) FOREGROUND_MS else RENEW_MS
        return if (allowsRolling && remaining() in 1L..limit) Ticket(this, revision, elapsed(), foreground) else null
    }

    // A successful refresh cannot carry privilege or a navigation stack across a change of scope.
    @Synchronized internal fun renew(ticket: Ticket, bootstrap: JsonElement, club: Long): PolicyRenewal {
        val now = elapsed()
        if (ticket.owner !== this || !allowsRolling || club <= 0 || remaining() == 0L || now - ticket.started !in 0L..15_000L ||
            (ticket.foreground && frame == null) || (frame != null && frame != frameOf(bootstrap))) return PolicyRenewal.DENIED
        val policy = bootstrap.androidPolicy()
        if (policy.agreement != accepted || policy.release.action(buildCode) == ReleaseAction.REQUIRED ||
            bootstrap.child("maintenance")["enabled"] != JsonPrimitive(false) ||
            bootstrap.num("lastActiveClubId") != club ||
            (!ticket.foreground && bootstrap.rows("identities").none {
                it.num("clubId") == club && it.str("mode") == Mode.BOOSTER_MODE.name
            })) return PolicyRenewal.DENIED
        // Validate this response's exact scopes and policy first. A later accepted response cannot
        // mask evidence of a withdrawal, different workspace, maintenance or a new mandatory build.
        if (revision != ticket.revision) {
            return if (frame != null && revision == ticket.revision + 1 && checkedAt >= ticket.started &&
                now - checkedAt in 0L..15_000L && remaining() > RENEW_MS) PolicyRenewal.SUPERSEDED_SAME_SCOPE
            else PolicyRenewal.DENIED
        }
        issued = ticket.started
        checkedAt = now
        revision++
        return PolicyRenewal.RENEWED
    }
}
