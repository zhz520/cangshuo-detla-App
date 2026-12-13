package cn.zhanxingge.club.core.network

import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class StoreSearchContractTest {
    @Test fun historyIsBoundedAuthenticatedAndCannotTravelAcrossAccountsOrClubs() {
        assertFalse(validSearchTerm("测".repeat(54)))
        assertFalse(validSearchTerm("\u202E"))
        assertFalse(validSearchTerm("\n"))
        assertTrue(validSearchTerm("战术 🎮"))
        val previous = (1..15).map { "key-$it" }
        val terms = SearchTerms.recent(previous, "  KEY-3  ")
        assertEquals(12, terms.size)
        assertEquals("KEY-3", terms.first())
        assertFalse("key-3" in terms)
        assertEquals(terms, SearchTerms.recent(terms, " "))
        assertEquals(terms, SearchTerms.recent(terms, "x".repeat(65)))
        val key = KeyGenerator.getInstance("AES").generateKey()
        val scope = "member-a:2"
        val encrypted = SearchTerms.seal(key, scope, terms)
        assertNotEquals(encrypted, SearchTerms.seal(key, scope, terms))
        assertEquals(terms, SearchTerms.open(key, scope, encrypted))
        for (other in listOf("member-b:2", "member-a:3", "")) {
            assertTrue(runCatching { SearchTerms.open(key, other, encrypted) }.isFailure)
        }
        assertTrue(runCatching { SearchTerms.open(key, scope, encrypted.drop(4)) }.isFailure)
        assertTrue(runCatching { SearchTerms.seal(key, "", terms) }.isFailure)
    }

    @Test fun searchRealStoreAndFollowBothKindsOfHit() {
        val port = System.getenv("DELTA_TEST_PORT")?.toIntOrNull()
        val password = System.getenv("DELTA_TEST_SEED")
        assumeTrue(port != null && port in 1..65535 && !password.isNullOrBlank())
        val origin = "http://127.0.0.1:$port/"
        runBlocking {
            val guest = ClubApi(origin, "1", club = 1)
            val session = guest.write(API + "auth/password-login", body("bossShortId" to "3902785", "password" to password))
            val buyer = ClubApi(origin, "1", session.str("accessToken"), 2)
            val other = buyer.at(3)
            val merchant = buyer.at(2, Mode.MERCHANT_MODE)
            try {
                val demo = guest.searchStore("峡谷")
                assertEquals("", demo.historyScope)
                assertEquals(111L, demo.products.single().num("productId"))
                // The 220 profile alone does not entitle the owner to storefront exposure.
                val actor = guest.write(API + "auth/password-login", body("bossShortId" to "2598374", "password" to password))
                val secondPlayer = ClubApi(origin, "1", actor.str("accessToken"), 2)
                assertTrue(buyer.searchStore("长风").players.isEmpty())
                secondPlayer.write(API + "my-clubs/join", body("inviteCode" to "潮汐Ab8"))
                try {
                    val first = buyer.searchStore("", pageSize = 1, sort = "PRICE_ASC")
                    val second = buyer.searchStore("", page = 2, pageSize = 1, sort = "PRICE_ASC")
                    assertTrue(first.moreProducts && first.morePlayers)
                    assertEquals(220L, second.players.single().num("playerId"))
                    assertEquals(listOf("210", "220"), buyer.playerRoster(setOf("220", "310"), 1).map { it.str("playerId") })
                    assertTrue(first.historyScope.isNotBlank() && first.historyScope == second.historyScope)
                    val result = buyer.searchStore(" 战术 ", platform = "端游", minCents = 3990, maxCents = 3990)
                    val product = result.products.single()
                    val player = result.players.single()
                    assertEquals(212L, product.num("productId"))
                    assertEquals(220L, player.num("playerId"))
                    assertEquals(product.str("title"), buyer.get(STORE + "products/212").str("title"))
                    assertEquals(player.str("name"), buyer.get(STORE + "players/220").str("name"))
                    assertFalse("bossShortId" in player)
                } finally {
                    try { secondPlayer.write(API + "my-clubs/2", method = "DELETE") }
                    finally { secondPlayer.close() }
                }
                assertTrue(buyer.searchStore("长风").players.isEmpty())
                val key = java.util.UUID.randomUUID().toString()
                val chat = buyer.openConversation(ChatTarget.Player(210, "售前客服"), key)
                assertEquals(chat, buyer.openConversation(ChatTarget.Player(210, "room:2"), key))
                assertEquals("DIRECT", buyer.get(API + "conversations/$chat").str("channel"))
                assertEquals(chat, buyer.openConversation(ChatTarget.Existing(chat, "售后客服"), key))
                assertTrue(buyer.searchStore("山岚").products.isEmpty())
                assertTrue(buyer.searchStore("云山").players.isEmpty())
                assertTrue(buyer.searchStore("% & ? # +").products.isEmpty())
                assertEquals(40301, (runCatching { other.searchStore("战场") }.exceptionOrNull() as Rejected).code)
                assertTrue(runCatching { merchant.searchStore("") }.exceptionOrNull() is IllegalArgumentException)
                assertTrue(runCatching { buyer.searchStore("", pageSize = 25) }.exceptionOrNull() is IllegalArgumentException)
                buyer.close()
                assertTrue(runCatching { buyer.searchStore("") }.exceptionOrNull() is IllegalArgumentException)
            } finally {
                guest.close()
                buyer.close()
                other.close()
                merchant.close()
            }
        }
    }
}
