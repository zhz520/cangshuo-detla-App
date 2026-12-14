package cn.zhanxingge.club.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// The title is display text only. A stage name, club nickname or subject is never a routing command.
sealed class ChatTarget(val title: String) {
    class Existing(val conversationId: Long, title: String) : ChatTarget(title) {
        init { require(conversationId > 0) }
    }
    class Player(val playerId: Long, title: String) : ChatTarget(title) {
        init { require(playerId > 0) }
    }
    class Order(val orderId: Long) : ChatTarget("订单协同 · " + orderId.toString().takeLast(6)) {
        init { require(orderId > 0) }
    }
    object Presale : ChatTarget("售前客服")
    object Aftersale : ChatTarget("售后客服")
}

suspend fun ClubApi.openConversation(target: ChatTarget, key: String): Long {
    require(signedIn && mode == Mode.PLAYER_MODE && club > 0)
    currentCoroutineContext().ensureActive()
    val channel = when (target) {
        is ChatTarget.Existing -> return target.conversationId
        is ChatTarget.Order -> {
            val result = write(API + "orders/${target.orderId}/conversation", key = key)
            currentCoroutineContext().ensureActive()
            if (result.str("channel") != "ORDER" || result.num("orderId") != target.orderId ||
                result.num("conversationId") <= 0) throw Rejected(40907)
            return result.num("conversationId")
        }
        is ChatTarget.Player -> "DIRECT"
        ChatTarget.Presale -> "PRESALE"
        ChatTarget.Aftersale -> "AFTERSALE"
    }
    val contact = if (target is ChatTarget.Player) body("playerId" to target.playerId)
        else body("channel" to channel)
    val response = write(API + "conversations", contact, key = key)
    currentCoroutineContext().ensureActive()
    if (response.str("channel") != channel || response.num("conversationId") <= 0) throw Rejected(40907)
    return response.num("conversationId")
}
