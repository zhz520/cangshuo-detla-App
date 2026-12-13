package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WithdrawalEvidenceContractTest {
    @Test fun onlySignedMerchantCanLoadBoundReceipt() = runBlocking {
        val calls = CopyOnWriteArrayList<List<String?>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val path = MERCHANT+"withdraws/37/evidence"
        val proof = 9_007_199_254_740_993L
        val image = byteArrayOf(1,2,3)
        server.createContext(path) { exchange ->
            val headers = exchange.requestHeaders
            calls.add(listOf(exchange.requestMethod,exchange.requestURI.path,headers.getFirst("Authorization"),
                headers.getFirst("X-Club-Id"),headers.getFirst("X-Workspace-Mode")))
            val upload = exchange.requestMethod == "POST"
            val result = if(upload) {
                exchange.requestBody.use { it.readBytes() }
                body("code" to 200,"data" to body("mediaId" to proof)).toString().toByteArray()
            } else image
            exchange.responseHeaders.add("Content-Type",if(upload)"application/json" else "image/png")
            exchange.responseHeaders.add("Cache-Control","private, no-store")
            exchange.sendResponseHeaders(200,result.size.toLong())
            exchange.responseBody.use { it.write(result) }
        }
        server.start()
        val origin = "http://127.0.0.1:${server.address.port}/"
        val api = ClubApi(origin,"local-test","test-session",2,Mode.MERCHANT_MODE)
        val booster = api.at(2,Mode.BOOSTER_MODE)
        val guest = ClubApi(origin,"local-test","",2,Mode.MERCHANT_MODE)
        try {
            assertEquals(proof,api.uploadWithdrawalEvidence(37,image,"image/png").num("mediaId"))
            assertArrayEquals(image,api.media("$path/$proof"))
            for(client in listOf(booster,guest)) {
                assertTrue(runCatching { client.media("$path/$proof") }.exceptionOrNull() is IllegalArgumentException)
                assertTrue(runCatching { client.uploadWithdrawalEvidence(37,image,"image/png") }.exceptionOrNull() is IllegalArgumentException)
            }
            assertTrue(runCatching { api.media("$path/0") }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { api.uploadWithdrawalEvidence(37,image,"audio/wav") }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching {
                api.uploadWithdrawalEvidence(37,ByteArray(5*1024*1024+1),"image/png")
            }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(listOf(
                listOf("POST",path,"Bearer test-session","2","MERCHANT_MODE"),
                listOf("GET","$path/$proof","Bearer test-session","2","MERCHANT_MODE")
            ),calls.toList())
        } finally {
            api.close()
            booster.close()
            guest.close()
            server.stop(0)
        }
    }
}
