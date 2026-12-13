package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// 必须由隔离联调进程显式提供随机回环端口和临时种子；不使用应用默认地址。
class SupportFeedContractTest {
    @Test fun assignedRoomReconnectReadAndReplay() {
        val port = System.getenv("DELTA_TEST_PORT")?.toIntOrNull()
        val password = System.getenv("DELTA_TEST_SEED")
        assumeTrue(port != null && port in 1..65535 && !password.isNullOrBlank())
        val origin = "http://127.0.0.1:$port/"
        val guest = ClubApi(origin, "1")
        runBlocking {
            suspend fun login(id: String, mode: Mode): ClubApi {
                val session = guest.write(API+"auth/password-login", body("bossShortId" to id,"password" to password))
                return ClubApi(origin,"1",session.str("accessToken"),2,mode)
            }
            val buyer = login("4893512", Mode.PLAYER_MODE)
            val cs = login("3902785", Mode.MERCHANT_MODE)
            val id = buyer.write(API+"conversations",body("channel" to "AFTERSALE")).num("conversationId")
            val path = "conversations/$id"
            val feed = SupportFeed(cs,id)
            suspend fun message(text: String) = buyer.write(API+"$path/messages",
                body("clientMessageId" to UUID.randomUUID().toString(),"body" to text)).num("messageId")
            try {
                val ready = CompletableDeferred<Unit>()
                val event = async {
                    withTimeout(10000) {
                        cs.supportSignals(id).onEach { if(it == 0L) ready.complete(Unit) }.first { it > 0 }
                    }
                }
                withTimeout(10000) { ready.await() }
                val first = message("售后咨询")
                assertEquals(first, event.await())
                val received = mutableListOf<Long>()
                feed.catchUp(null) { page -> received.addAll(page.map { it.num("messageId") }) }
                assertEquals(first, received.last())
                // 停止收帧后发生的消息，必须通过再次连接时的 HTTP 补拉找回。
                val offline = message("补充说明")
                assertEquals(0L, withTimeout(10000) { cs.supportSignals(id).first() })
                feed.catchUp(first) { page -> received.addAll(page.map { it.num("messageId") }) }
                feed.catchUp(offline) { fail("重复收到历史消息") }
                assertEquals(listOf(first,offline),received.takeLast(2))
                assertEquals(first,feed.older(offline).last().num("messageId"))
                feed.markRead(offline)
                feed.markRead(offline)
                val row = cs.get(MERCHANT+"conversations").rows().single { it.num("conversationId") == id }
                assertEquals(0L,row.num("unread"))
                val key = UUID.randomUUID().toString()
                feed.reply("已记录",key)
                feed.reply("已记录",key)
                assertEquals(1,buyer.get(API+"$path/messages?after=$offline").rows().size)
            } finally {
                try { buyer.write(API+"$path/close") }
                finally { buyer.close();cs.close();guest.close() }
            }
        }
    }

    @Test fun boundedPagesAndReadRecoveryOnMalformedResponses() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val path = MERCHANT+"conversations/52"
        val calls = AtomicInteger()
        val readKeys = CopyOnWriteArrayList<String>()
        server.createContext(path) { exchange ->
            exchange.requestBody.use { it.readBytes() }
            var status = 200
            val data = when (exchange.requestURI.path) {
                "$path/read" -> {
                    readKeys.add(exchange.requestHeaders.getFirst("Idempotency-Key"))
                    if (readKeys.size == 1) { status=502; "<html>gateway</html>" }
                    else body("code" to 200,"data" to body("read" to true)).toString()
                }
                else -> when (calls.incrementAndGet()) {
                    1 -> "{"
                    2 -> ""
                    else -> {
                        val after = exchange.requestURI.query.substringAfter("after=").toLong()
                        val page = kotlinx.serialization.json.JsonArray((1L..100L).map { body("messageId" to after+it) })
                        body("code" to 200,"data" to page).toString()
                    }
                }
            }.toByteArray()
            exchange.responseHeaders.add("Content-Type","application/json")
            exchange.sendResponseHeaders(status,data.size.toLong())
            exchange.responseBody.use { it.write(data) }
        }
        server.start()
        val client = ClubApi("http://127.0.0.1:${server.address.port}/","1","local-fixture",2,Mode.MERCHANT_MODE)
        try {
            val feed=SupportFeed(client,52)
            repeat(2) {
                val failure=runCatching { feed.catchUp(0) { fail("不能消费损坏的响应") } }.exceptionOrNull()
                assertTrue(failure is IOException)
            }
            val cursors=mutableListOf<Long>()
            assertTrue(feed.catchUp(0) { cursors.add(it.last().num("messageId")) })
            assertEquals(listOf(100L,200L,300L),cursors)
            assertEquals(5,calls.get())
            withTimeout(5000) { feed.markRead(300) }
            assertEquals(listOf("cs-read-52-300","cs-read-52-300"),readKeys.toList())
        } finally {
            client.close()
            server.stop(0)
        }
    }
}
