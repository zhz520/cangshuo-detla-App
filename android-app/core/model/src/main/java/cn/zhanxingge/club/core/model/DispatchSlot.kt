package cn.zhanxingge.club.core.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import cn.zhanxingge.club.core.network.ClubApi
import cn.zhanxingge.club.core.network.ListeningPort

/** Main-thread stop handle. Never keep the prior Store, an Activity, a general client or routes here. */
class DispatchSlot {
    internal var revision by mutableIntStateOf(0)
        private set
    internal var current: Registration? = null
        private set

    inner class Registration internal constructor(val port: ListeningPort) {
        var cancel: (() -> Unit)? = null
        fun finish() {
            port.close()
            cancel = null
            if (current === this) {
                current = null
                revision++
            }
        }
    }

    internal fun start(api: ClubApi): Registration? {
        if (current != null) return null
        val run = Registration(api.beginListening() ?: return null)
        current = run
        return run
    }

    internal fun park(api: ClubApi) {
        val run = current ?: return
        if (!api.releaseForeground(run.port)) stop()
    }

    internal fun restore(api: ClubApi): Boolean {
        val run = current ?: return false
        if (api.acceptListening(run.port)) return true
        stop()
        return false
    }

    fun stop() {
        val run = current
        if (run == null) { revision++; return }
        val cancel = run.cancel
        run.finish()
        cancel?.invoke()
    }
}
