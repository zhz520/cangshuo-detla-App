package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OrderArchiveContractTest {
    @Test fun archiveRequestsNeverActivateAnOldClubOrDropAnIdempotencyKey() = runBlocking {
        val calls = CopyOnWriteArrayList<List<String?>>()
        val bodies = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val order = 9_007_199_254_740_993L
        server.createContext(API) { exchange ->
            val headers = exchange.requestHeaders
            calls.add(listOf(exchange.requestMethod,exchange.requestURI.toString(),headers.getFirst("X-Club-Id"),
                headers.getFirst("X-Workspace-Mode"),headers.getFirst("Authorization"),headers.getFirst("Idempotency-Key")))
            bodies.add(exchange.requestBody.bufferedReader().use { it.readText() })
            val payload = body("code" to 200,"data" to body("orderId" to order)).toString().toByteArray()
            exchange.responseHeaders.add("Content-Type","application/json")
            exchange.sendResponseHeaders(200,payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()
        val origin = "http://127.0.0.1:${server.address.port}/"
        val current = ClubApi(origin,"local-test","archive-session",3)
        val guest = ClubApi(origin,"local-test")
        try {
            val api = OrderArchiveApi(current)
            assertEquals(order,api.page(0).num("orderId"))
            api.detail(2,order)
            repeat(2) { api.refund(2,order,123L,"测试原路退费","stable-key") }
            api.complain(2,order,"测试订单投诉",byteArrayOf(1,2,3),"image/png","image-key")
            api.complain(2,order,"不附图片",null,"","text-key")
            api.appeal(2,order,"appeal-key")
            assertEquals(3L,current.club)
            assertTrue(runCatching { OrderArchiveApi(guest).page(0) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { api.detail(0,order) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(7,calls.size)
            assertEquals(listOf("GET",API+"order-archive?after=0",null),calls.first().take(3))
            assertEquals(API+"order-archive/2/$order",calls[1][1])
            assertTrue(calls.all { it[3]=="PLAYER_MODE" && it[4]=="Bearer archive-session" })
            assertTrue(calls.drop(1).all { it[2]=="2" })
            assertEquals(calls[2],calls[3])
            assertEquals(API+"orders/$order/refunds?scope=archive",calls[2][1])
            assertEquals("stable-key",calls[2].last())
            assertTrue(bodies[2].contains("\"amountCents\":123"))
            assertEquals(API+"orders/$order/complaints?scope=archive",calls[4][1])
            assertTrue(bodies[4].contains("测试订单投诉") && bodies[4].contains("name=\"file\""))
            assertTrue(bodies[5].contains("不附图片") && !bodies[5].contains("name=\"file\""))
            assertEquals(API+"orders/$order/complaints/appeal",calls[6][1])
        } finally {
            current.close()
            guest.close()
            server.stop(0)
        }
    }
}
