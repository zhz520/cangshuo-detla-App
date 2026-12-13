package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class TargetClubFlowTest {
    @Test fun previewJoinAndSwitchStayBoundToTarget() = runBlocking {
        val calls = CopyOnWriteArrayList<String>()
        val mediaCache = CopyOnWriteArrayList<String>()
        val slow = CountDownLatch(1)
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext(STORE + "media/2/21") { exchange ->
            mediaCache.add(exchange.requestHeaders.getFirst("Cache-Control").orEmpty())
            exchange.sendResponseHeaders(200, 1)
            exchange.responseBody.use { it.write(1) }
        }
        server.createContext(API) { exchange ->
            val path = exchange.requestURI.path.removePrefix(API)
            val input = Json.parseToJsonElement(exchange.requestBody.bufferedReader().readText())
            val club = exchange.requestHeaders.getFirst("X-Club-Id")
            calls.add("${exchange.requestMethod} $path $club")
            val data = when(path) {
                "clubs/resolve-invite" -> {
                    val stale = input.str("inviteCode") == "过期"
                    if(stale) { slow.countDown(); release.await(4,TimeUnit.SECONDS) }
                    body("clubId" to if(stale)9 else 2,"clubName" to "新俱乐部")
                }
                "my-clubs/join" -> body("clubId" to 2,"lastActiveClubId" to 2)
                "my-clubs/3/preferences" -> body("clubId" to 3)
                else -> body("clubId" to 999)
            }
            val response = body("code" to 200,"data" to data).toString().toByteArray()
            exchange.responseHeaders.add("Content-Type","application/json")
            exchange.sendResponseHeaders(200,response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        val api = ClubApi("http://127.0.0.1:${server.address.port}/","local-test","test-session",1)
        try {
            var state=ClubEntry.State()
            var resets=0
            val store=ClubEntry(api,{state=it},{resets++})
            store.edit("过期")
            val stale=async(start=CoroutineStart.UNDISPATCHED){ store.resolve() }
            assertTrue(withContext(Dispatchers.IO){slow.await(3,TimeUnit.SECONDS)})
            store.edit("切换")
            store.edit("过期")
            release.countDown()
            stale.await()
            assertNull(state.clubId)
            store.edit("潮汐aB8")
            store.resolve()
            assertEquals(2L,state.clubId)
            store.edit("其他")
            assertNull(state.clubId)
            assertTrue(runCatching { store.join() }.exceptionOrNull() is Rejected)
            store.edit("潮汐aB8")
            store.resolve()
            store.join()
            assertEquals(1,resets)
            assertEquals("POST my-clubs/join 2",calls.last())
            val current = api.at(2)
            assertArrayEquals(byteArrayOf(1), current.media(STORE + "media/2/21"))
            assertTrue(mediaCache.single().contains("no-cache"))
            assertTrue(mediaCache.single().contains("no-store"))
            val next=ClubEntry(current,{}, {resets++})
            next.switch(3)
            assertEquals("PATCH my-clubs/3/preferences 3",calls.last())
            assertEquals(2,resets)
            assertEquals(40301,(runCatching { next.switch(4) }.exceptionOrNull() as Rejected).code)
            assertEquals(2,resets)
        } finally {
            release.countDown()
            server.stop(0)
            api.close()
        }
    }
}
