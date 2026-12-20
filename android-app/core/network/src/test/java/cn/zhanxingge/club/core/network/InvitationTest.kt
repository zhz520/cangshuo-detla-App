package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class InvitationTest {
    @Test fun acceptOnlyBoundedInviteOrExactCustomerLink() {
        val origin = "https:" + "//club.idcgov.cn"
        assertEquals("潮汐aB8", invitationCode("   /s/潮 汐ａＢ８ "))
        assertEquals("Ab12", invitationCode("Ab12"))
        assertNull(invitationCode("Ab12", linkOnly = true))
        assertNull(invitationCode("/s/Ab12", linkOnly = true))
        assertEquals("潮汐aB8", invitationCode("$origin/s/%E6%BD%AE%E6%B1%90aB8", linkOnly = true))
        listOf("", "a", "a".repeat(17), " ".repeat(300) + "AB", "/S/AB", "A\nB", "A\u200bB",
            "$origin:443/s/AB", "$origin.invalid/s/AB", "$origin@localhost/s/AB", "$origin/s/a%2Fb",
            "$origin/s/AB?x=1", "$origin/s/AB#x", "$origin/s/AB/..", "$origin/s/AB%00", "$origin/s/%xx",
            "$origin/booster/AB", "file:///s/AB", "content://local/s/AB").forEach { assertNull(it, invitationCode(it)) }
    }

    @Test fun demoPickerRequiresAuthenticatedBootstrapAndMatchingEnabledCard() {
        val empty = JsonArray(emptyList())
        fun frame(id: Long = 1, enabled: Boolean = true, memberships: JsonArray = empty) = body(
            "lastActiveClubId" to 1, "officialExperienceClubId" to 1, "clubs" to memberships,
            "identities" to empty,
            "entryConfig" to body("officialDemoEnabled" to enabled,
                "officialDemoCard" to body("name" to "星阁", "clubId" to id)))
        assertEquals("星阁", frame().demoTitleFor(1))
        assertNull(JsonObject(frame() - "identities").demoTitleFor(1))
        assertNull(frame(2).demoTitleFor(1))
        assertNull(frame(enabled = false).demoTitleFor(1))
        assertNull(frame(memberships = JsonArray(listOf(body("clubId" to 2)))).demoTitleFor(1))
    }

    @Test fun visitAndMenuRefuseGuestOrMismatchingScope() {
        val official = body("lastActiveClubId" to 1, "officialExperienceClubId" to 1, "clubs" to JsonArray(emptyList()))
        assertTrue(official.officialVisit(1))
        assertFalse(official.officialVisit(2))
        assertFalse(body().officialVisit(0))
        assertFalse(body("lastActiveClubId" to 1, "officialExperienceClubId" to 1).officialVisit(1))
        assertFalse(body("lastActiveClubId" to 2, "externalPromoter" to "true").canRefer(2, true))
        val mixed = body("lastActiveClubId" to 1, "officialExperienceClubId" to 1,
            "clubs" to JsonArray(listOf(body("clubId" to 2))))
        assertFalse(mixed.officialVisit(1))
        assertFalse(official.canRefer(1, true))
        val access = body("lastActiveClubId" to 2, "externalPromoter" to true)
        assertTrue(access.canRefer(2, true))
        assertFalse(access.canRefer(2, false))
        assertFalse(access.canRefer(3, true))
        assertFalse(access.canRefer(0, true))
    }
}
