package cn.zhanxingge.club.core.network

import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ProductFavoritesContractTest {
    @Test fun ownStoreSavedProductsRoundTrip() {
        val port = System.getenv("DELTA_TEST_PORT")?.toIntOrNull()
        val password = System.getenv("DELTA_TEST_SEED")
        assumeTrue(port != null && port in 1..65535 && !password.isNullOrBlank())
        val origin = "http://127.0.0.1:$port/"
        runBlocking {
            val guest = ClubApi(origin, "1")
            val session = guest.write(API + "auth/password-login", body("bossShortId" to "3902785", "password" to password))
            val buyer = ClubApi(origin, "1", session.str("accessToken"), 2)
            val other = buyer.at(3)
            try {
                // 220 尚未加入或已经离店；310 属于第三店。加入后的第二页由 StoreSearchContractTest 核验。
                assertEquals(listOf("210"), buyer.playerRoster(emptySet(), 1).map { it.str("playerId") })
                assertEquals(listOf("210"),
                    buyer.playerRoster(setOf("220", "310"), 1).map { it.str("playerId") })
                val key = UUID.randomUUID().toString()
                buyer.setProductFavorite(211, true, key)
                buyer.setProductFavorite(211, true, key)
                val saved = buyer.savedProducts().getValue("211")
                val product = buyer.get(STORE + "products/211")
                assertEquals(product.str("title"), saved.title)
                assertEquals(product.str("imageUrl"), saved.imageUrl)
                assertEquals(product.rows("skus").minOf { it.num("priceCents") }, saved.cents)
                assertEquals(40301, (runCatching { other.savedProducts() }.exceptionOrNull() as Rejected).code)
                buyer.setProductFavorite(211, false)
                buyer.setProductFavorite(211, true, key)
                assertFalse("211" in buyer.savedProducts())
            } finally {
                buyer.close()
                other.close()
                guest.close()
            }
        }
    }
}
