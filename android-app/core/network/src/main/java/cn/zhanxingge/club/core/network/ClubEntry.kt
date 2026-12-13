package cn.zhanxingge.club.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** P05/P06 transitions run on the screen scope. An invite is never split from its resolved destination. */
class ClubEntry(
    private val api: ClubApi,
    private val render: (State) -> Unit,
    private val activated: () -> Unit
) {
    data class State(val text: String = "", val clubId: Long? = null, val name: String = "")

    private var state = State()
    private var changing = false
    private fun publish(next: State) {
        state = next
        render(next)
    }
    fun edit(text: String) {
        if (!changing && text != state.text) publish(State(text))
    }
    suspend fun resolve() {
        if (changing) return
        val pending = State(state.text)
        publish(pending)
        val code = invitationCode(pending.text) ?: throw Rejected(40000)
        val reply = api.write(API + "clubs/resolve-invite", body("inviteCode" to code))
        currentCoroutineContext().ensureActive()
        // Identity also rejects an earlier A response after A -> B -> A or a retry.
        if (state !== pending || changing) return
        val id = reply.num("clubId")
        val name = reply.str("clubName")
        if (id <= 0 || name.isBlank()) throw Rejected(40400)
        publish(State(code, id, name))
    }
    suspend fun join() {
        val preview = state
        val target = preview.clubId ?: throw Rejected(40000)
        activate(target, preview.text.trim())
    }
    suspend fun switch(target: Long) = activate(target, null)

    /** A preference change must never also change the active club. */
    suspend fun preferences(target: Long, pinned: Boolean? = null, muted: Boolean? = null) {
        if (pinned == null && muted == null) throw Rejected(40000)
        scoped<Unit>(target) { client ->
            val result = client.write(API + "my-clubs/$target/preferences",
                body("pinned" to pinned, "muteNotifications" to muted), "PATCH")
            if (result.num("clubId") != target) throw Rejected(40301)
        }
    }

    class Departure internal constructor(val target: Long, val blockers: List<String>)

    private var checked: Departure? = null
    suspend fun checkDeparture(target: Long): Departure = scoped(target) { client ->
        val result = client.get(API + "my-clubs/$target/leave-check") as? JsonObject ?: throw Rejected(40907)
        val reasons = (result["blockers"] as? JsonArray)?.map {
            (it as? JsonPrimitive)?.contentOrNull ?: throw Rejected(40907)
        } ?: throw Rejected(40907)
        // Reject an absent or inconsistent permission instead of assuming an empty list means success.
        if (reasons.isEmpty() != result.flag("canLeave")) throw Rejected(40907)
        Departure(target, reasons)
    }.also { if (it.blockers.isEmpty()) checked = it }

    suspend fun leave(approved: Departure) {
        if (approved !== checked || approved.blockers.isNotEmpty()) throw Rejected(40906)
        val target = approved.target
        scoped<Unit>(target) { client ->
            val result = client.write(API + "my-clubs/$target", method = "DELETE")
            if (result.num("leftClubId") != target) throw Rejected(40301)
        }
        publish(State())
        activated()
    }

    private suspend fun <T> scoped(target: Long, action: suspend (ClubApi) -> T): T {
        if (target <= 0 || !api.signedIn) throw Rejected(40301)
        if (changing) throw Rejected(40907)
        changing = true
        checked = null
        val client = api.at(target)
        try {
            val result = action(client)
            currentCoroutineContext().ensureActive()
            return result
        } finally {
            client.close()
            changing = false
        }
    }

    private suspend fun activate(target: Long, code: String?) {
        if (changing) return
        scoped<Unit>(target) { scoped ->
            val reply = if (code != null) scoped.write(API + "my-clubs/join", body("inviteCode" to code))
            else scoped.write(API + "my-clubs/$target/preferences", body("activate" to true), "PATCH")
            currentCoroutineContext().ensureActive()
            if (reply.num("clubId") != target || (code != null && reply.num("lastActiveClubId") != target))
                throw Rejected(40301)
        }
        publish(State())
        activated()
    }
}
