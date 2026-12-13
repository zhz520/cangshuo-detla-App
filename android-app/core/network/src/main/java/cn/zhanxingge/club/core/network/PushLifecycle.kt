package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.JsonObject

// 仅协调本机授权；普通安装包不装配任何通道。暂停保留本人绑定，撤销另留服务端重试句柄。
object PushLifecycle {
    interface Device {
        fun detach()
        fun forgetBinding()
        val startedOrPending: Boolean
        fun pending()
        fun stop()
        fun clearNotifications()
        fun withdraw()
        fun stopped(): Boolean
    }

    fun suspendDevice(device: Device, revoke: Boolean): Boolean {
        device.detach()
        if (revoke) device.forgetBinding()
        if (!device.startedOrPending) return true
        device.pending()
        // 任一步失败也必须继续撤回采集授权。只有全部成功才能抹除跨进程重试标记。
        val stopped = runCatching { device.stop() }.isSuccess
        val cleared = runCatching { device.clearNotifications() }.isSuccess
        val withdrawn = runCatching { device.withdraw() }.isSuccess
        return stopped && cleared && withdrawn && device.stopped()
    }

    // status 由后端按当前登录会话独占查询；不能用相同店铺或相同身份推断是原账号。
    fun verifiedMode(status: JsonObject, device: Long, club: Long, role: String?): Mode? {
        val route = status.child("route")
        if (device <= 0 || club <= 0 || !status.flag("available") || !route.flag("verified") ||
            route.num("deviceId") != device || route.num("clubId") != club) return null
        return Mode.entries.singleOrNull { it.name == role && it.name == route.str("roleScope") + "_MODE" }
    }

    // 只在主线程使用。会话对象（不是可重复的昵称）和俱乐部必须同时匹配。
    // 关闭后即使马上重新开启，也不能复用先前请求、确认框或系统回调的票据。
    class Openings {
        private var session: Any? = null
        private var club = 0L
        private val blocked = mutableSetOf<Mode>()
        private val tickets = mutableMapOf<Mode, Any>()

        fun attach(owner: Any, clubId: Long) {
            detach()
            session = owner
            club = clubId
        }

        fun detach() {
            session = null
            blocked.clear()
            tickets.clear()
        }

        fun preference(owner: Any, clubId: Long, mode: Mode, enabled: Boolean): Boolean {
            if (session !== owner || clubId != club || club <= 0) return false
            if (enabled) blocked.remove(mode) else {
                blocked.add(mode)
                tickets.remove(mode)
            }
            return true
        }

        fun ticket(owner: Any, clubId: Long, mode: Mode): Any? =
            if (session === owner && clubId == club && club > 0 && mode !in blocked) tickets.getOrPut(mode) { Any() }
            else null

        fun valid(mode: Mode, ticket: Any?, pageActive: Boolean) =
            pageActive && ticket != null && tickets[mode] === ticket
    }
}
