package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Retires page objects synchronously, independently of when Compose disposes an old frame. Main-thread only. */
internal class IntakeEpoch(started: Boolean) {
    var foreground by mutableStateOf(started)
        private set
    var value by mutableLongStateOf(0L)
        private set
    private var erase: (() -> Unit)? = null

    fun active(expected: Long) = foreground && value == expected

    fun attach(expected: Long, scrub: () -> Unit) {
        if (!active(expected)) { scrub(); return }
        check(erase == null)
        erase = scrub
    }

    fun detach(expected: Long) {
        if (value == expected) scrub()
    }

    private fun scrub() {
        val callback = erase
        erase = null
        callback?.invoke()
    }

    fun stop() {
        foreground = false
        value++
        scrub()
    }

    fun start() { foreground = true }
}
