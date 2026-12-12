package cn.zhanxingge.club.core.network

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Only ever point this test at a fresh, loopback-only local seed instance.
class ContractTest {
    @Test fun liveClubFlow() {
        val port = System.getenv("DELTA_TEST_PORT")?.toIntOrNull()
        val pwd = System.getenv("DELTA_TEST_SEED")
        assumeTrue(port != null && !pwd.isNullOrBlank())
        val origin = "http://127.0.0.1:$port/"
        val guest = ClubApi(origin,"2.0.4-debug")
        runBlocking {
            val boot = guest.get(API+"bootstrap")
            val demo = guest.at(boot.num("lastActiveClubId"))
            assertTrue(demo.get(STORE+"home").rows("products").isNotEmpty())
            suspend fun login(id: String, mode: Mode = Mode.PLAYER_MODE): ClubApi {
                val session = guest.write(API+"auth/password-login",body("bossShortId" to id,"password" to pwd))
                return ClubApi(origin,"2.0.4-debug",session.str("accessToken"),session.num("lastActiveClubId"),mode)
            }
            val first = login("7281946")
            val code = body("inviteCode" to "潮汐aB8")
            val target = first.get(API+"bootstrap")
            assertEquals(1L,target.num("lastActiveClubId"))
            val club = first.write(API+"clubs/resolve-invite",code).num("clubId")
            val buyer = first.at(club)
            buyer.write(API+"my-clubs/join",code)
            buyer.write(API+"my-clubs/$club/preferences",body("pinned" to true),"PATCH")
            assertEquals(40301,(runCatching { first.get(STORE+"home") }.exceptionOrNull() as Rejected).code)
            val home = buyer.get(STORE+"home")
            assertEquals("潮汐电竞",home.child("club").str("clubName"))
            val png = buyer.media(home.rows("banners").first().str("imageUrl"))
            assertTrue(png.isNotEmpty())
            val avatar = buyer.upload(png,"image/png",true)
            buyer.write(API+"profile",body("nickname" to "联调","avatarMediaId" to avatar.num("mediaId")),"PUT")
            assertEquals("联调",buyer.get(API+"profile").str("nickname"))
            val pro = login("5371692", Mode.BOOSTER_MODE)
            val manager = login("3902785",Mode.MERCHANT_MODE)
            val other = pro.at(club,Mode.MERCHANT_MODE)
            assertEquals(2,pro.at(club).get(API+"bootstrap").rows("identities").size)
            assertTrue(manager.get(MERCHANT+"me").str("name").isNotBlank())
            manager.write(MERCHANT+"cs-locks",body("bossShortId" to "7281946"))
            val sku = buyer.get(STORE+"products/211").rows("skus").first().num("skuId")
            buyer.write(API+"cart/$sku",body("quantity" to 1),"PUT")
            assertTrue(buyer.get(API+"cart").rows().single().flag("available"))
            val item = body("skuId" to sku,"quantity" to 1)
            val amount = buyer.write(API+"orders/quote",item).num("payAmountCents")
            val order = buyer.write(API+"orders",JsonObject(item + body("expectedCents" to amount,"fromCart" to true)))
            val id = order.num("orderId")
            assertTrue(id > 0)
            val attempt = buyer.write(API+"pay/prepay",body("orderId" to id)).str("paymentAttemptId")
            assertTrue(buyer.get(API+"pay/attempts/$attempt").flag("localConfirmation"))
            buyer.write(API+"local/pay/$attempt/confirm",body("state" to "PAID_CONFIRMED","amountCents" to amount))
            assertEquals(id,pro.get(BOOSTER+"hall/orders").rows().first().num("orderId"))
            pro.write(BOOSTER+"hall/orders/$id/grab")
            pro.write(BOOSTER+"orders/$id/complete",body("detail" to "完成"))
            assertTrue(buyer.write(API+"orders/$id/accept").flag("settled"))
            val refund = buyer.write(API+"orders/$id/refunds",body("reason" to "退一半","amountCents" to amount/2)).num("refundId")
            val yes = body("approve" to true)
            manager.write(MERCHANT+"refunds/$refund/cs-review",yes)
            other.write(MERCHANT+"refunds/$refund/approve-online",yes)
            assertEquals("SUCCEEDED",buyer.get(API+"refunds/$refund").str("status"))
            val prefs = pro.get(BOOSTER+"push-preferences")
            pro.write(BOOSTER+"push-preferences",prefs.jsonObject,"PUT")
            val cid = buyer.write(API+"conversations",body("playerId" to 210)).num("conversationId")
            val receiver = pro.at(club)
            val frame = async { withTimeout(10000) { receiver.messages().first() } }
            delay(1000)
            val path = API+"conversations/$cid/messages"
            buyer.write(path,body("clientMessageId" to "local-1","body" to "联调消息"))
            assertEquals(cid,frame.await())
            assertEquals("联调消息",receiver.get(path).rows().single().str("body"))
            buyer.write(API+"favorites/210",method = "PUT")
            buyer.write(API+"favorites/210",method = "DELETE")
            assertTrue(buyer.get(API+"favorites").rows().isEmpty())
            listOf(guest,demo,first,buyer,manager,pro,other,receiver).forEach { it.close() }
        }
    }
}
