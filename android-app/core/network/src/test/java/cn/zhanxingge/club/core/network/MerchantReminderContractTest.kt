package cn.zhanxingge.club.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class MerchantReminderContractTest {
    @Test fun reminderLanesNeverShareMembershipOrEnableABusinessAction() = runBlocking {
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val paths=CopyOnWriteArrayList<List<String?>>()
        val team="a".repeat(32)
        val lock="b".repeat(32)
        fun notice(key: String,kind: String) =
            body("noticeKey" to key,"category" to kind,"createdAt" to "2026-04-01T09:05:00")
        server.createContext(MERCHANT+"reminders/") { exchange ->
            val headers=exchange.requestHeaders
            val route=exchange.requestURI.path.substringAfter("reminders/")
            paths.add(listOf(exchange.requestMethod,route,headers.getFirst("X-Club-Id"),
                headers.getFirst("X-Workspace-Mode"),headers.getFirst("Idempotency-Key")))
            val rejected=route=="finance"
            val data=when(route) {
                "dispatch" -> JsonArray(listOf(notice(team,"TEAM"),notice(lock,"WITHDRAWAL")))
                "cs" -> JsonArray(listOf(notice(team,"TEAM"),notice(lock,"LOCK"),notice("../","LOCK")))
                else -> body("read" to true)
            }
            val payload=body("code" to (if(rejected)40302 else 200),"data" to data).toString().toByteArray()
            exchange.sendResponseHeaders(if(rejected)403 else 200,payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()
        val origin="http://127.0.0.1:"+server.address.port+"/"
        val buyer=ClubApi(origin,"local-test","session",2)
        val staff=buyer.at(2,Mode.MERCHANT_MODE)
        val other=buyer.at(3,Mode.MERCHANT_MODE)
        try {
            assertTrue(runCatching { MerchantReminderFeed(buyer) }.isFailure)
            val feed=MerchantReminderFeed(staff)
            val inbox=requireNotNull(feed.unread())
            assertEquals(setOf("TEAM","LOCK"),inbox.map { it.category }.toSet())
            assertEquals(2,inbox.size)
            val item=inbox.single { it.category=="LOCK" }
            assertEquals("2026-04-01 09:05",item.time)
            assertTrue(runCatching { MerchantReminderFeed(other).markRead(item) }.isFailure)
            repeat(2) { feed.markRead(item) }
            assertEquals(5,paths.size)
            assertTrue(paths.all { it[2]=="2" && it[3]=="MERCHANT_MODE" })
            assertEquals(paths[3],paths[4])
            assertEquals(listOf("POST","cs/"+lock+"/read","2","MERCHANT_MODE","reminder-"+lock),paths[3])
        } finally {
            buyer.close()
            staff.close()
            other.close()
            server.stop(0)
        }
    }
}
