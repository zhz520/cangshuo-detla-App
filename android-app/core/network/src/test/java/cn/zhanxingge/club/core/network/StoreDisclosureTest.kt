package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StoreDisclosureTest {
    @Test fun sameClubReentryCannotReviveOldNoticeAndMediaRemainsScoped() {
        val origin = "http://127.0.0.1:40211/"
        val first = ClubApi(origin, "local", club = 2)
        val other = first.at(3)
        val returned = other.at(2)
        val article = StoreNotice(first, body("announcementId" to "11", "cta" to "看商品", "productId" to "25"))
        val poster = STORE + "media/2/81"
        val publicUrl = origin + "media/public/" + "a".repeat(64) + ".png"
        try {
            assertEquals("25", article.targetFor(first, "11"))
            assertEquals(poster, first.storeImage(poster))
            assertEquals(publicUrl, first.storeImage(publicUrl))
            assertTrue(other.storeImage(poster).isBlank())
            listOf(STORE + "media/2/0", STORE + "license", MERCHANT + "club/media/2/81",
                publicUrl + "?query=1", publicUrl.replace(".png", ".wav")).forEach { assertTrue(first.storeImage(it).isBlank()) }
            for (session in listOf(other, returned)) {
                assertEquals(40301, (runCatching { article.targetFor(session, "11") }.exceptionOrNull() as Rejected).code)
            }
            assertEquals(40301, (runCatching { article.targetFor(first, "12") }.exceptionOrNull() as Rejected).code)
            first.close()
            assertTrue(first.storeImage(poster).isBlank())
            assertEquals(40301, (runCatching { article.targetFor(first, "11") }.exceptionOrNull() as Rejected).code)
        } finally {
            first.close()
            other.close()
            returned.close()
        }
    }

    @Test fun staleOrWithdrawnContentNeverOpensAProductAndWrongClubPosterIsRejected() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val linked = java.util.concurrent.atomic.AtomicLong(57)
        server.createContext(STORE) { exchange ->
            val path = exchange.requestURI.path.removePrefix(STORE)
            val article = body("announcementId" to 4, "title" to "活动", "body" to "本店说明", "cta" to "查看", "productId" to linked.get())
            val value = if (path == "storefront") body("priceListUrl" to STORE + "media/3/81") else article
            val code = if (path == "announcements/6" || path == "announcements/4" && linked.get() == 0L) 40400 else 200
            val payload = body("code" to code, "data" to value).toString().toByteArray()
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()
        val api = ClubApi("http://127.0.0.1:${server.address.port}/", "local", club = 2)
        try {
            runBlocking {
                val notice = api.readNotice("4")
                assertEquals("57", notice.checkedTarget(api, "4"))
                linked.set(61)
                assertEquals(40907, (runCatching { notice.checkedTarget(api, "4") }.exceptionOrNull() as Rejected).code)
                linked.set(0)
                assertEquals(40400, (runCatching { notice.checkedTarget(api, "4") }.exceptionOrNull() as Rejected).code)
                assertEquals(40907, (runCatching { api.readNotice("5") }.exceptionOrNull() as Rejected).code)
                assertEquals(40400, (runCatching { api.readNotice("6") }.exceptionOrNull() as Rejected).code)
                assertEquals(40000, (runCatching { api.readNotice("4/0") }.exceptionOrNull() as Rejected).code)
                assertEquals(40907, (runCatching { api.storeDetails() }.exceptionOrNull() as Rejected).code)
            }
        } finally {
            api.close()
            server.stop(0)
        }
    }
}
