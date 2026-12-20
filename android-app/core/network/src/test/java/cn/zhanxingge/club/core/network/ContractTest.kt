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
    @Test fun shortIdRequiresALivePlayerSessionAndExactAsciiDigits() {
        val guest = ClubApi("http://127.0.0.1:1/", "1", club = 1)
        val player = ClubApi("http://127.0.0.1:1/", "1", java.util.UUID.randomUUID().toString(), 1)
        assertNull(guest.currentBossId("7281946"))
        assertNull(player.at(0).currentBossId("7281946"))
        assertNull(player.at(1, Mode.MERCHANT_MODE).currentBossId("7281946"))
        assertNull(player.at(1, Mode.BOOSTER_MODE).currentBossId("7281946"))
        for (invalid in listOf("", "123456", "123456789", "1234567 ", "１２３４５６７", "1234a67")) {
            assertNull(player.currentBossId(invalid))
        }
        assertEquals("01234567", player.currentBossId("01234567"))
        player.close()
        assertNull(player.currentBossId("7281946"))
    }

    private suspend fun verifyOnboardingAndJoin(first: ClubApi): ClubApi {
        val code = body("inviteCode" to "潮汐aB8")
        val target = first.get(API+"bootstrap")
        assertEquals(1L,target.num("lastActiveClubId"))
        assertTrue(target.authenticatedBootstrap())
        assertNotNull(target.demoTitleFor(1))
        val me = first.get(API + "profile")
        assertEquals("7281946", first.currentBossId(me.str("bossShortId")))
        val photo = first.media(first.get(STORE + "home").rows("banners").first().str("imageUrl"))
        val uploaded = first.upload(photo, "image/png", avatar = true)
        val mediaId = uploaded.num("mediaId")
        assertTrue(mediaId > 0)
        assertEquals("/api/v1/club/media/1/$mediaId", uploaded.str("url"))
        first.write(API + "profile", body("nickname" to "星词", "gender" to "保密",
            "avatarMediaId" to mediaId), "PUT")
        val onboarded = first.get(API + "profile")
        assertEquals("星词", onboarded.str("nickname"))
        assertEquals("保密", onboarded.str("gender"))
        assertEquals(uploaded.str("url"), onboarded.str("avatarUrl"))
        val club = first.write(API+"clubs/resolve-invite",code).num("clubId")
        val buyer = first.at(club)
        buyer.write(API+"my-clubs/join",code)
        buyer.write(API+"my-clubs/$club/preferences",body("pinned" to true),"PATCH")
        assertEquals(40301,(runCatching { first.get(STORE+"home") }.exceptionOrNull() as Rejected).code)
        assertNull(buyer.get(API + "bootstrap").demoTitleFor(1))
        assertNotEquals("星词", buyer.get(API + "profile").str("nickname"))
        return buyer
    }

    @Test fun liveClubFlow() {
        val port = System.getenv("DELTA_TEST_PORT")?.toIntOrNull()
        val pwd = System.getenv("DELTA_TEST_SEED")
        assumeTrue(port != null && !pwd.isNullOrBlank())
        val origin = "http://127.0.0.1:$port/"
        val guest = ClubApi(origin,"2.0.4-debug")
        runBlocking {
            val boot = guest.get(API+"bootstrap")
            assertEquals(boot.str("privacyVersion"), boot.androidPolicy().agreement.version)
            val demo = guest.at(boot.num("lastActiveClubId"))
            assertTrue(demo.get(STORE+"home").rows("products").isNotEmpty())
            suspend fun login(id: String, mode: Mode = Mode.PLAYER_MODE): ClubApi {
                val session = guest.write(API+"auth/password-login",body("bossShortId" to id,"password" to pwd))
                return ClubApi(origin,"2.0.4-debug",session.str("accessToken"),session.num("lastActiveClubId"),mode)
            }
            val first = login("7281946")
            assertFalse(boot.authenticatedBootstrap())
            val buyer = verifyOnboardingAndJoin(first)
            val club = buyer.club
            val home = buyer.get(STORE+"home")
            assertEquals("潮汐电竞",home.child("club").str("clubName"))
            val png = buyer.media(home.rows("banners").first().str("imageUrl"))
            assertTrue(png.isNotEmpty())
            val avatar = buyer.upload(png,"image/png",true)
            buyer.write(API+"profile",body("nickname" to "联调","avatarMediaId" to avatar.num("mediaId")),"PUT")
            val profile = buyer.get(API+"profile")
            assertEquals("联调", profile.str("nickname"))
            assertEquals("7281946", buyer.currentBossId(profile.str("bossShortId")))
            val pro = login("5371692", Mode.BOOSTER_MODE)
            val manager = login("3902785",Mode.MERCHANT_MODE)
            val other = pro.at(club,Mode.MERCHANT_MODE)
            assertEquals(2,pro.at(club).get(API+"bootstrap").rows("identities").size)
            assertTrue(manager.get(MERCHANT+"me").str("name").isNotBlank())
            val storefront = STORE + "storefront"
            val decor = MERCHANT + "storefront"
            val before = manager.get(decor)
            assertTrue(buyer.get(storefront).str("priceListUrl").isEmpty())
            val image = manager.upload(png, "image/png")
            val evidence = manager.upload(png, "image/png", scope = "EVIDENCE")
            fun settings(priceId: Long?) = body("name" to before.str("name"), "notice" to before.str("notice"),
                "hours" to "10:00–23:00", "licenseId" to evidence.num("mediaId"), "priceListId" to priceId)
            manager.write(decor, settings(image.num("mediaId")), "PUT")
            val publicInfo = buyer.get(storefront)
            assertEquals(StoreDetails("10:00–23:00", image.str("url")), buyer.storeDetails())
            assertEquals("10:00–23:00", publicInfo.str("hours"))
            assertEquals(image.str("url"), publicInfo.str("priceListUrl"))
            assertTrue(buyer.media(publicInfo.str("priceListUrl")).isNotEmpty())
            assertTrue(runCatching { buyer.media(STORE + "media/$club/0") }.exceptionOrNull() is java.io.IOException)
            assertTrue(runCatching { demo.media(publicInfo.str("priceListUrl")) }.exceptionOrNull() is IllegalArgumentException)
            assertFalse(publicInfo.jsonObject.keys.any { it.contains("license", ignoreCase = true) })
            assertTrue(runCatching { buyer.media(STORE + "media/$club/" + evidence.num("mediaId")) }.isFailure)
            assertTrue(demo.get(storefront).str("priceListUrl").isEmpty())
            assertEquals(40301, (runCatching { first.get(storefront) }.exceptionOrNull() as Rejected).code)
            manager.write(decor, settings(null), "PUT")
            assertTrue(buyer.storeDetails().priceListUrl.isEmpty())
            val sheet = buyer.priceSheet()
            val detail = buyer.get(STORE + "products/211")
            val variants = sheet.filter { it.productId == "211" }
            assertEquals(listOf(2101L to 1990L, 2102L to 5490L), variants.map { it.skuId to it.cents })
            assertTrue(variants.all { it.title == detail.str("title") && it.name.isNotEmpty() })
            val secondQuote = buyer.write(API + "orders/quote", body("skuId" to variants.last().skuId, "quantity" to 1))
            assertEquals(5490L, secondQuote.num("payAmountCents"))
            assertEquals(detail.rows("skus").map { it.num("skuId") to it.num("priceCents") },
                variants.map { it.skuId to it.cents })
            assertEquals("NORMAL", buyer.get(API + "checkout/" + variants.first().skuId).str("purchaseMode"))
            manager.write(MERCHANT+"cs-locks",body("bossShortId" to "7281946"))
            val sku = variants.first().skuId
            buyer.write(API+"cart/$sku",body("quantity" to 1),"PUT")
            assertTrue(buyer.get(API+"cart").rows().single().flag("available"))
            val item = body("skuId" to sku,"quantity" to 1)
            val amount = buyer.write(API+"orders/quote",item).num("payAmountCents")
            val order = buyer.write(API+"orders",JsonObject(item + body("expectedCents" to amount,"fromCart" to true)))
            val id = order.num("orderId")
            assertTrue(id > 0)
            val cashier = WeChatCashier(PaymentTarget.resume(buyer, id, amount),
                WxLabIdentity("wx1234567890abcd11", "1000000011")) { true }
            val offer = cashier.refresh()
            assertEquals(WeChatCashier.Phase.READY, offer.phase)
            cashier.submit(offer, { _, _ -> fail("LocalIsv must not launch WeChat") }, { fail() })
            val pending = cashier.refresh()
            assertEquals(WeChatCashier.Phase.PENDING, pending.phase)
            val attempt = requireNotNull(pending.attempt)
            assertTrue(buyer.get(API+"pay/attempts/$attempt").flag("localConfirmation"))
            buyer.write(API+"local/pay/$attempt/confirm",body("state" to "PAID_CONFIRMED","amountCents" to amount))
            assertEquals(WeChatCashier.Phase.PAID, cashier.refresh().phase)
            val occupied = ClubEntry(buyer, {}, { fail("blocked exit reset the session") })
            val blockers = occupied.checkDeparture(club)
            assertTrue("openOrder" in blockers.blockers)
            assertEquals(40906, (runCatching { occupied.leave(blockers) }.exceptionOrNull() as Rejected).code)
            assertEquals(id,pro.get(BOOSTER+"hall/orders").rows().first().num("orderId"))
            pro.write(BOOSTER+"hall/orders/$id/grab")
            val group = buyer.openConversation(ChatTarget.Order(id), java.util.UUID.randomUUID().toString())
            val groupPath = API+"conversations/$group"
            buyer.write("$groupPath/messages",body("clientMessageId" to java.util.UUID.randomUUID().toString(),"body" to "准备中"))
            val worker = pro.at(club)
            try {
                assertEquals(group, worker.openConversation(ChatTarget.Order(id), java.util.UUID.randomUUID().toString()))
                assertEquals("准备中",worker.get("$groupPath/messages").rows().single().str("body"))
            } finally { worker.close() }
            pro.write(BOOSTER+"orders/$id/complete",body("detail" to "完成"))
            assertTrue(buyer.write(API+"orders/$id/accept").flag("settled"))
            assertTrue(buyer.get(groupPath).flag("closed"))
            val archived = runCatching {
                buyer.write("$groupPath/messages",body("clientMessageId" to java.util.UUID.randomUUID().toString(),"body" to "已结束"))
            }.exceptionOrNull()
            assertEquals(40907,(archived as Rejected).code)
            val refund = buyer.write(API+"orders/$id/refunds",body("reason" to "退一半","amountCents" to amount/2)).num("refundId")
            val yes = body("approve" to true)
            manager.write(MERCHANT+"refunds/$refund/cs-review",yes)
            val approve = MERCHANT + "refunds/$refund/approve-online"
            assertEquals(40302, (runCatching { other.write(approve, yes) }.exceptionOrNull() as Rejected).code)
            val role = manager.write(MERCHANT + "rbac/roles", body("name" to "独立终审",
                "permissions" to JsonArray(listOf(JsonPrimitive("refund.approve")))))
            manager.write(MERCHANT + "staff", body("name" to "独立终审", "bossShortId" to "4893512",
                "roleIds" to JsonArray(listOf(JsonPrimitive(role.num("roleId"))))))
            val finalReviewer = login("4893512", Mode.MERCHANT_MODE)
            finalReviewer.write(approve, yes)
            finalReviewer.close()
            assertEquals("SUCCEEDED",buyer.get(API+"refunds/$refund").str("status"))
            val past = requireNotNull(PaymentHistory.forDetail(buyer, id, buyer.get(API+"orders/$id")))
            val original = past.read { true }
            assertEquals(PaymentHistory.State.PAID, original.state)
            assertEquals(amount, original.originalCents)
            val push = PushContract(buyer, Mode.PLAYER_MODE)
            val defaults = push.preferences()
            val changes = JsonObject(defaults + body("enabled" to true, "dnd" to true, "start" to "22:15",
                "end" to "07:40", "categories" to body("chat" to "SILENT_BANNER", "refund" to "OFF")))
            push.save(changes)
            val savedPush = push.preferences()
            assertTrue(savedPush.flag("dnd"))
            assertEquals("22:15", savedPush.str("start"))
            assertEquals("07:40", savedPush.str("end"))
            assertEquals("SILENT_BANNER", savedPush.child("categories").str("chat"))
            assertEquals("OFF", savedPush.child("categories").str("refund"))
            assertFalse(PushContract(manager, Mode.MERCHANT_MODE).preferences().flag("dnd"))
            val pushState = push.status()
            assertFalse(pushState.flag("available"))
            assertTrue(pushState.child("route").isEmpty())
            val denied = runCatching {
                push.register(java.util.UUID.randomUUID().toString(), boot.str("privacyVersion"), true, true)
            }.exceptionOrNull()
            assertEquals(50300, (denied as Rejected).code)
            push.save(defaults)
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

            var preview = ClubEntry.State()
            var transitions = 0
            val entry = ClubEntry(buyer, { preview = it }, { transitions++ })
            entry.edit("/s/山岚６６")
            entry.resolve()
            assertEquals(3L, preview.clubId)
            entry.join()
            assertEquals(3L, buyer.get(API+"bootstrap").num("lastActiveClubId"))
            entry.preferences(club, pinned = false, muted = true)
            val memberships = buyer.get(API + "my-clubs")
            assertEquals(3L, memberships.num("lastActiveClubId"))
            val saved = memberships.rows("clubs").single { it.num("clubId") == club }
            assertTrue(saved.flag("muteNotifications"))
            assertFalse(saved.flag("pinned"))
            entry.preferences(club, pinned = true, muted = false)
            entry.switch(club)
            val third = entry.checkDeparture(3)
            assertTrue(third.blockers.isEmpty())
            entry.leave(third)
            assertEquals(40906, (runCatching { entry.leave(third) }.exceptionOrNull() as Rejected).code)
            val finalState = buyer.get(API + "bootstrap")
            assertEquals(club, finalState.num("lastActiveClubId"))
            assertEquals(club, finalState.rows("clubs").single().num("clubId"))
            assertFalse(finalState.officialVisit(club))
            assertFalse(finalState.rows("clubs").single().flag("muteNotifications"))
            assertTrue(finalState.rows("clubs").single().flag("pinned"))
            assertEquals(3, transitions)
            listOf(guest,demo,first,buyer,manager,pro,other,receiver).forEach { it.close() }
        }
    }
}
