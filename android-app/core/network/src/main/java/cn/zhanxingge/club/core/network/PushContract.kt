package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

// 所有路径从不可变的店铺与工作台派生。回执只发给登录会话，客户端不能指定其他收件人。
class PushContract(private val account: ClubApi, private val mode: Mode) {
    private val client = account.at(account.club, mode)
    private val session = account.at(account.club)
    private val statusPath = API + "account/push"

    init { require(account.signedIn && account.club > 0) }

    suspend fun preferences() = client.get(mode.prefix + "push-preferences").jsonObject
    suspend fun save(value: JsonObject) = client.write(mode.prefix + "push-preferences", value, "PUT").jsonObject
    suspend fun status() = session.get(statusPath).jsonObject

    suspend fun register(id: String, privacy: String, consent: Boolean, permission: Boolean) {
        require(consent && permission && privacy.isNotBlank() && id.matches(Regex("[A-Za-z0-9_-]{12,128}")))
        check(client.write(mode.prefix + "push-devices",
            body("registrationId" to id, "privacyVersion" to privacy, "consent" to true)).flag("submitted"))
    }

    suspend fun receipt(proof: String): JsonObject {
        require(proof.matches(Regex("[1-9][0-9]{0,18}[.][0-9a-f]{64}")))
        return session.write(statusPath + "/receipt", body("proof" to proof)).jsonObject
    }

    suspend fun revoke(handle: Long) {
        require(handle > 0)
        check(session.write(statusPath + "/revoke", body("deviceId" to handle)).flag("revoked"))
    }
}
