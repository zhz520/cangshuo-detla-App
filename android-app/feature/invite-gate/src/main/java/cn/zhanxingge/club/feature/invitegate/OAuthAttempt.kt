package cn.zhanxingge.club.feature.invitegate

import cn.zhanxingge.club.core.network.*
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.json.JsonElement

internal enum class SocialProvider(val label: String, val endpoint: String) {
    WECHAT("微信", "https://open.weixin.qq.com/connect/qrconnect"),
    QQ("QQ", "https://graph.qq.com/oauth2.0/authorize"),
    APPLE("Apple", "https://appleid.apple.com/auth/authorize");

    val slug get() = name.lowercase()
    val path get() = API + "auth/oauth/" + slug

    /** Never launch arbitrary data from a network response, deep link or clipboard. */
    fun checkedUrl(raw: String): String {
        require(raw.length in 1..2048 && raw.all { it.code in 33..126 })
        val uri = URI(raw)
        require(raw.substringBefore('?') == endpoint && uri.scheme == "https" && uri.rawUserInfo == null)
        require(uri.rawFragment == if (this == WECHAT) "wechat_redirect" else null)
        val args = mutableMapOf<String, String>()
        for (pair in requireNotNull(uri.rawQuery).split('&')) {
            val key = pair.substringBefore('=')
            val value = URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
            require(value.isNotEmpty() && args.put(key, value) == null)
        }
        require(args["response_type"] == "code" && args["state"]?.matches(Regex("[a-f0-9]{32}")) == true)
        require(args["redirect_uri"] == "https://club.idcgov.cn$path/callback")
        val baseKeys = setOf("redirect_uri", "response_type", "state")
        when (this) {
            WECHAT -> {
                require(args.keys == baseKeys + setOf("appid", "scope") && args["scope"] == "snsapi_login")
                require(args["appid"]?.matches(Regex("wx[0-9a-fA-F]{16}")) == true)
            }
            QQ -> {
                require(args.keys == baseKeys + setOf("client_id", "scope", "display"))
                require(args["scope"] == "get_user_info" && args["display"] == "mobile")
                require(args["client_id"]?.matches(Regex("[0-9]{5,20}")) == true)
            }
            APPLE -> {
                require(args.keys == baseKeys + setOf("client_id", "response_mode", "nonce"))
                require(args["response_mode"] == "form_post" && args["nonce"]?.matches(keyPattern) == true)
                require(args["client_id"]?.matches(Regex("[a-zA-Z0-9.-]{3,180}")) == true)
            }
        }
        return raw
    }
}

private val keyPattern = Regex("[a-zA-Z0-9_-]{43}")
private fun encode(value: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(value)
internal fun challengeOf(verifier: String) = encode(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()))

// Kept only by the current Activity, outside an expiring foreground lease. Never holds a ClubApi,
// consent, phone, browser receipt, SMS code or token. A new admission always rechecks policy.
class OAuthReturnState {
    internal var pending: OAuthAttempt? = null
    val waiting: Boolean get() = pending != null
}

internal class OAuthAttempt(
    val provider: SocialProvider,
    private val flowId: String,
    private val verifier: String,
    started: Long
) {
    init { require(flowId.matches(keyPattern) && verifier.matches(keyPattern)) }
    var deadline = started + 300_000L
        private set
    var binding = false
        private set

    fun awaitPhone(now: Long) {
        check(!binding && now < deadline)
        binding = true
        deadline = now + 300_000L
    }

    private fun request(action: String, vararg fields: Pair<String, Any>) = body(
        "action" to action, "flowId" to flowId, "verifier" to verifier, *fields
    )
    fun finish(receipt: String, device: String) = request("FINISH", "receipt" to receipt, "deviceName" to device)
    fun send(challenge: JsonElement) = request(
        "SEND", "phone" to challenge.str("phone"), "challengeId" to challenge.str("challengeId"), "answer" to challenge.str("answer")
    )
    fun bind(phone: String, code: String, device: String) = request(
        "BIND", "phone" to phone, "code" to code, "deviceName" to device, "confirm" to true
    )

    companion object {
        suspend fun start(api: ClubApi, provider: SocialProvider, now: Long): Pair<OAuthAttempt, String> {
            check(api.policyActive && !api.signedIn)
            val verifier = encode(ByteArray(32).also { SecureRandom().nextBytes(it) })
            val result = api.write(provider.path, body("action" to "START", "challenge" to challengeOf(verifier)))
            check(result.str("provider") == provider.slug && result.num("expiresIn") == 300L)
            return OAuthAttempt(provider, result.str("flowId"), verifier, now) to provider.checkedUrl(result.str("authorizationUrl"))
        }
    }
}
