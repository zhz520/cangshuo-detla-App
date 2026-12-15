package cn.zhanxingge.club.core.network

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class DisclosureContractTest {
    @Test fun licenseAndUnsignedTermsUseTheCurrentUserAndWorkspace() {
        val port = System.getenv("DELTA_TEST_PORT")?.toIntOrNull()
        val seed = System.getenv("DELTA_TEST_SEED")
        assumeTrue(port != null && !seed.isNullOrBlank())
        val origin = "http://127.0.0.1:$port/"
        val guest = ClubApi(origin,"2.0.4-debug")
        runBlocking {
            val auth = guest.write(API+"auth/password-login",body("bossShortId" to "3902785", "password" to seed))
            val buyer = ClubApi(origin,"2.0.4-debug",auth.str("accessToken"),2)
            val owner = buyer.at(2,Mode.MERCHANT_MODE)
            try {
                val docs = buyer.get(API+"merchant-agreements").rows()
                assertEquals(listOf("service","mandate"),docs.map { it.str("kind") })
                assertTrue(docs.all { it.str("body").isNotBlank() && it.str("sha256").length == 64 })
                val current = owner.get(MERCHANT+"license")
                assertTrue(current.flag("canPublish"))
                assertFalse(current.flag("hasImage"))
                val bytes = ByteArrayOutputStream().use { out ->
                    assertTrue(ImageIO.write(BufferedImage(320,240,BufferedImage.TYPE_INT_RGB),"jpeg",out))
                    out.toByteArray()
                }
                val receipt = owner.publishLicense(current.num("revision"),bytes,UUID.randomUUID().toString())
                try {
                    val display = buyer.get(STORE+"license")
                    assertTrue(display.flag("published"))
                    assertTrue(display.str("imageBase64").isBlank())
                    assertFalse(guest.at(1).get(STORE+"license").flag("published"))
                    val wrongClub = buyer.at(3)
                    try {
                        assertEquals(40301, (runCatching { wrongClub.get(STORE + "license") }.exceptionOrNull() as Rejected).code)
                    } finally {
                        wrongClub.close()
                    }
                } finally {
                    owner.write(MERCHANT+"license/"+receipt.num("revision")+"/revoke")
                }
                assertFalse(buyer.get(STORE+"license").flag("published"))
            } finally {
                owner.close()
                buyer.close()
                guest.close()
            }
        }
    }
}
