
package cn.zhanxingge.club.feature.boosterworkbench

/** Main-thread identity handoff; Intents carry only a disposable generation, never a credential. */
internal class DispatchOwner<T : Any> {
    private var last = 0
    var generation: Int? = null
        private set
    private var value: T? = null

    fun start(entry: T): Int? {
        if (generation != null) return null
        val id = ++last
        value = entry
        generation = id
        return id
    }

    fun get(id: Int): T? = value.takeIf { id == generation }

    fun take(id: Int): T? {
        val previous = get(id) ?: return null
        value = null
        generation = null
        return previous
    }
}
