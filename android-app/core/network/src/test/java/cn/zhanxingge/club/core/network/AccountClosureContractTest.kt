package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AccountClosureContractTest {
    @Test fun exactSelfServiceScopeProofAndRequestId() = runBlocking {
        val calls = CopyOnWriteArrayList<List<String?>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val id = "9007199254740993"
        server.createContext(API) { ex ->
            val h = ex.requestHeaders
            calls.add(listOf(ex.requestMethod,ex.requestURI.path,h.getFirst("X-Club-Id"),
                h.getFirst("X-Workspace-Mode"),h.getFirst("Authorization"),h.getFirst("Idempotency-Key"),
                ex.requestBody.bufferedReader().use { it.readText() }))
            val data = body("pending" to body("requestId" to id,"state" to "PENDING"))
            val payload = body("code" to 200,"data" to data).toString().toByteArray()
            ex.responseHeaders.add("Content-Type","application/json")
            ex.sendResponseHeaders(200,payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
        }
        server.start()
        val origin = "http://127.0.0.1:${server.address.port}/"
        val current = ClubApi(origin,"local-test","fixture",3,Mode.MERCHANT_MODE)
        val guest = ClubApi(origin,"local-test")
        try {
            val api = AccountClosureApi(current)
            val pending = api.check().child("pending")
            assertEquals(id, pending.str("requestId"))
            api.request("","123456","sms-key")
            api.withdraw(pending.str("requestId"),"withdraw-key")
            assertTrue(runCatching { api.request("fixture","123456") }.isFailure)
            assertTrue(runCatching { api.withdraw("0") }.isFailure)
            assertTrue(runCatching { AccountClosureApi(guest).check() }.isFailure)
            assertEquals(3,calls.size)
            assertTrue(calls.all { it[2]==null && it[3]=="PLAYER_MODE" && it[4]=="Bearer fixture" })
            assertEquals(listOf("GET",API+"account/delete-check"),calls.first().take(2))
            assertEquals(API+"account/delete-request",calls[1][1])
            assertEquals("sms-key",calls[1][5])
            assertEquals(body("code" to "123456").toString(),calls[1].last())
            assertEquals(API+"account/delete-request/withdraw",calls[2][1])
            assertEquals("withdraw-key",calls[2][5])
            assertEquals(body("requestId" to id.toLong()).toString(),calls[2].last())
            assertEquals(3L,current.club)
            assertEquals(Mode.MERCHANT_MODE,current.mode)
        } finally {
            current.close()
            guest.close()
            server.stop(0)
        }
    }
}
