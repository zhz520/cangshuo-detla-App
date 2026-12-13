package cn.zhanxingge.club.core.network

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class BoosterCardContractTest {
    @Test fun recordedClipAndTextStayPrivateUntilReviewAndCanBeWithdrawn() {
        val port = System.getenv("DELTA_TEST_PORT")?.toIntOrNull()
        val seed = System.getenv("DELTA_TEST_SEED")
        assumeTrue(port != null && !seed.isNullOrBlank())
        val origin = "http://127.0.0.1:$port/"
        val guest = ClubApi(origin, "2.0.4-debug")
        runBlocking {
            val auth = guest.write(API + "auth/password-login", body("bossShortId" to "5371692", "password" to seed))
            val worker = ClubApi(origin, "2.0.4-debug", auth.str("accessToken"), 2, Mode.BOOSTER_MODE)
            val customer = worker.at(2)
            try {
                val profile = BOOSTER + "profile"
                val previous = worker.get(profile)
                val before = customer.get(STORE + "players/210")
                val expected = previous.rows("history").firstOrNull()?.num("revision") ?: 0L
                val draft = body("name" to "语音复核", "specialty" to "沟通", "bio" to "测试简介", "expected" to expected)
                val key = UUID.randomUUID().toString()
                val wave = ByteBuffer.allocate(16044).order(ByteOrder.LITTLE_ENDIAN)
                    .put("RIFF".toByteArray()).putInt(16036).put("WAVEfmt ".toByteArray()).putInt(16)
                    .putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
                    .put("data".toByteArray()).putInt(16000).put(ByteArray(16000)).array()
                val submitted = worker.submitCard(draft, wave, key)
                val revision = submitted.num("revision")
                try {
                    assertEquals(expected + 1, revision)
                    assertEquals("WAIT_SCAN", submitted.str("state"))
                    assertEquals(submitted, worker.submitCard(draft, wave, key))
                    val mine = worker.get(profile)
                    assertEquals(previous.child("current"), mine.child("current"))
                    assertEquals("WAIT_SCAN", mine.rows("history").first().str("state"))
                    assertEquals(1L, mine.rows("history").first().num("voiceSec"))
                    assertEquals(before, customer.get(STORE + "players/210"))
                    assertTrue(runCatching { customer.media(MERCHANT + "profile-reviews/210/$revision/voice") }
                        .exceptionOrNull() is IllegalArgumentException)
                } finally {
                    worker.write(profile + "/revisions/$revision/withdraw")
                }
                assertEquals("WITHDRAWN", worker.get(profile).rows("history").first().str("state"))
                assertEquals(before, customer.get(STORE + "players/210"))
            } finally {
                customer.close()
                worker.close()
                guest.close()
            }
        }
    }
}
