package cn.zhanxingge.club.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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
        val code = pending.text.trim()
        if (code.isBlank()) throw Rejected(40000)
        val reply = api.write(API + "clubs/resolve-invite", body("inviteCode" to code))
        currentCoroutineContext().ensureActive()
        // Identity also rejects an earlier A response after A -> B -> A or a retry.
        if (state !== pending || changing) return
        val id = reply.num("clubId")
        val name = reply.str("clubName")
        if (id <= 0 || name.isBlank()) throw Rejected(40400)
        publish(pending.copy(clubId = id, name = name))
    }
    suspend fun join() {
        val preview = state
        val target = preview.clubId ?: throw Rejected(40000)
        activate(target, preview.text.trim())
    }
    suspend fun switch(target: Long) = activate(target, null)

    private suspend fun activate(target: Long, code: String?) {
        if (changing) return
        if (target <= 0 || !api.signedIn) throw Rejected(40301)
        changing = true
        val scoped = api.at(target)
        try {
            val reply = if (code != null) scoped.write(API + "my-clubs/join", body("inviteCode" to code))
            else scoped.write(API + "my-clubs/$target/preferences", body("activate" to true), "PATCH")
            currentCoroutineContext().ensureActive()
            if (reply.num("clubId") != target || (code != null && reply.num("lastActiveClubId") != target))
                throw Rejected(40301)
            publish(State())
            activated()
        } finally {
            scoped.close()
            changing = false
        }
    }
}
