package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.JsonElement

// Requests are scoped independently. Never activate, rejoin or persist the target club.
class OrderArchiveApi(private val current: ClubApi) {
    private suspend fun request(club: Long, block: suspend (ClubApi) -> JsonElement): JsonElement {
        require(current.signedIn)
        val scoped = current.at(club,Mode.PLAYER_MODE)
        return try { block(scoped) } finally { scoped.close() }
    }

    suspend fun page(after: Long) = request(0) {
        require(after >= 0)
        it.get(API+"order-archive?after=$after")
    }

    suspend fun detail(club: Long, order: Long) = request(club) {
        require(club > 0 && order > 0)
        it.get(API+"order-archive/$club/$order")
    }

    suspend fun refund(club: Long, order: Long, amountCents: Long, reason: String, key: String) = request(club) {
        require(club > 0 && order > 0 && amountCents > 0 && reason.isNotBlank() && reason.length <= 500)
        it.write(API+"orders/$order/refunds?scope=archive",body("amountCents" to amountCents,"reason" to reason),key=key)
    }

    suspend fun complain(club: Long, order: Long, reason: String, bytes: ByteArray?, mime: String, key: String) =
        request(club) { it.archiveComplaint(order,reason,bytes,mime,key) }

    suspend fun appeal(club: Long, order: Long, key: String) = request(club) {
        require(club > 0 && order > 0)
        it.write(API+"orders/$order/complaints/appeal",key=key)
    }
}
