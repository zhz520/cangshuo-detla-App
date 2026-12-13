package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PushContractTest {
    @Test fun optInAndRoleScopeAreRequiredWhileReceiptsRemainSessionBound() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val invalid = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { e ->
            val path = e.requestURI.path
            val workspace = e.requestHeaders.getFirst("X-Workspace-Mode")
            val raw = e.requestBody.bufferedReader().use { it.readText() }
            if (e.requestHeaders.getFirst("X-Club-Id") != "2" || e.requestHeaders.getFirst("Authorization") == null
                || e.requestMethod != "GET" && e.requestHeaders.getFirst("Idempotency-Key").isNullOrBlank()) invalid += path
            if (path.endsWith("/push-devices") && !Json.parseToJsonElement(raw).flag("consent")) invalid += path
            requests += e.requestMethod + " " + workspace + " " + path
            val result = body("submitted" to true, "received" to true, "revoked" to true)
            val data = body("code" to 200, "data" to result).toString().encodeToByteArray()
            e.responseHeaders.add("Content-Type", "application/json")
            e.sendResponseHeaders(200, data.size.toLong())
            e.responseBody.use { it.write(data) }
        }
        server.start()
        val base = "http://127.0.0.1:${server.address.port}/"
        val client = ClubApi(base, "local-test", UUID.randomUUID().toString(), 2)
        try {
            val rid = UUID.randomUUID().toString()
            assertTrue(runCatching { PushContract(ClubApi(base, "local-test"), Mode.PLAYER_MODE) }.isFailure)
            for (mode in Mode.entries) {
                val push = PushContract(client, mode)
                val before = requests.size
                assertTrue(runCatching { push.register(rid, "1", false, true) }.isFailure)
                assertTrue(runCatching { push.register(rid, "1", true, false) }.isFailure)
                assertTrue(runCatching { push.register(rid, "", true, true) }.isFailure)
                assertTrue(runCatching { push.receipt("invalid") }.isFailure)
                assertTrue(runCatching { push.revoke(0) }.isFailure)
                assertEquals(before, requests.size)
                push.preferences()
                push.save(body("enabled" to false))
                push.register(rid, "1", true, true)
                push.status()
                push.receipt("1." + "f".repeat(64))
                push.revoke(1)
                assertEquals(listOf(
                    "GET $mode ${mode.prefix}push-preferences",
                    "PUT $mode ${mode.prefix}push-preferences",
                    "POST $mode ${mode.prefix}push-devices",
                    "GET PLAYER_MODE /api/v1/account/push",
                    "POST PLAYER_MODE /api/v1/account/push/receipt",
                    "POST PLAYER_MODE /api/v1/account/push/revoke"
                ), requests.drop(before))
            }
            assertTrue(invalid.isEmpty())
        } finally { server.stop(0) }
    }
}
