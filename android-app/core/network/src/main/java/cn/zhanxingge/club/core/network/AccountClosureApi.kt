package cn.zhanxingge.club.core.network

import java.util.UUID
import kotlinx.serialization.json.JsonElement

// Account-wide self-service only. No platform decision or merchant context on this client.
class AccountClosureApi(private val current: ClubApi) {
    private suspend fun scoped(block: suspend (ClubApi) -> JsonElement): JsonElement {
        require(current.signedIn)
        val api = current.at(0, Mode.PLAYER_MODE)
        return try { block(api) } finally { api.close() }
    }

    suspend fun check() = scoped { it.get(API + "account/delete-check") }

    suspend fun request(password: String, code: String, key: String = UUID.randomUUID().toString()) = scoped {
        require((password.isNotBlank() && code.isEmpty()) || (password.isEmpty() && code.matches(Regex("[0-9]{6}"))))
        val proof = if (password.isEmpty()) body("code" to code) else body("password" to password)
        it.write(API + "account/delete-request", proof, key = key)
    }

    suspend fun withdraw(id: String, key: String = UUID.randomUUID().toString()) = scoped {
        val request = requireNotNull(id.toLongOrNull())
        require(request > 0 && request.toString() == id)
        it.write(API + "account/delete-request/withdraw", body("requestId" to request), key = key)
    }
}
