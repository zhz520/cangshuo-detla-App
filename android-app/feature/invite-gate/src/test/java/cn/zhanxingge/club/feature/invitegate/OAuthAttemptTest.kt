package cn.zhanxingge.club.feature.invitegate

import cn.zhanxingge.club.core.network.*
import java.net.URLEncoder
import org.junit.Assert.*
import org.junit.Test

class OAuthAttemptTest {
    private val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
    private fun url(provider: SocialProvider): String {
        val redirect = URLEncoder.encode("https://club.idcgov.cn${provider.path}/callback", "UTF-8")
        val base = "${provider.endpoint}?state=${"f".repeat(32)}&redirect_uri=$redirect&response_type=code"
        return base + when (provider) {
            SocialProvider.WECHAT -> "&appid=wx${"b".repeat(16)}&scope=snsapi_login#wechat_redirect"
            SocialProvider.QQ -> "&client_id=12345678&scope=get_user_info&display=mobile"
            SocialProvider.APPLE -> "&client_id=cn.example.local&response_mode=form_post&nonce=${"a".repeat(43)}"
        }
    }

    @Test fun officialBrowserOriginsAndFixedCallbackPathsOnly() {
        assertEquals(setOf("wechat", "qq", "apple"), SocialProvider.entries.map { it.slug }.toSet())
        for (provider in SocialProvider.entries) {
            val good = url(provider)
            assertEquals(good, provider.checkedUrl(good))
            for (bad in listOf(
                good.replaceFirst("https:", "http:"), good.replaceFirst("https:", "intent:"),
                good.replaceFirst("://", "://other.invalid@"), good.replaceFirst("club.idcgov.cn", "other.invalid"),
                good.replaceFirst("state=", "state=1&state="), good.replace("=code", "=token"),
                good.replaceFirst("/auth", "/else"), good.replaceFirst("?", "?subject=1&")
            )) {
                if (bad != good) assertThrows(IllegalArgumentException::class.java) { provider.checkedUrl(bad) }
            }
        }
    }

    @Test fun s256MatchesRfcAndEphemeralReturnDoesNotCacheCredentials() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", challengeOf(verifier))
        val attempt = OAuthAttempt(SocialProvider.QQ, "P".repeat(43), verifier, 1_000L)
        assertEquals(301_000L, attempt.deadline)
        assertFalse(attempt.finish("12345678", "phone").containsKey("phone"))
        val data = attempt.send(body("phone" to "19900000000", "answer" to "10001", "challengeId" to "challenge"))
        assertEquals("SEND", data.str("action"))
        assertFalse(data.containsKey("purpose"))
        assertFalse(attempt.toString().contains(verifier))
        attempt.awaitPhone(2_000L)
        assertEquals(302_000L, attempt.deadline)
        assertTrue(attempt.bind("19900000000", "123456", "phone").flag("confirm"))
        assertThrows(IllegalStateException::class.java) { attempt.awaitPhone(2_001L) }
    }
}
