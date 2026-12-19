package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class StoreDetails(val hours: String, val priceListUrl: String)

/** Only the store's product detail can be opened from a banner. Other editorial targets are display-only. */
fun JsonObject.storeBannerProduct(): String? {
    val product = str("productId")
    if ("targetType" in this) {
        if (str("targetType") != "PRODUCT" || str("targetValue") != product) return null
    }
    return product.takeIf { it.toLongOrNull()?.let { id -> id > 0 && id.toString() == product } == true }
}

suspend fun ClubApi.storeDetails(): StoreDetails {
    if (!canSearch) throw Rejected(40301)
    val value = get(STORE + "storefront")
    if (!canSearch) throw Rejected(40301)
    val url = value.str("priceListUrl")
    if (url.isNotBlank() && storeImage(url).isEmpty()) throw Rejected(40907)
    return StoreDetails(value.str("hours").trim(), storeImage(url))
}

/** null means a legacy home omitted the field. An explicit empty or malformed field replaces prior entries. */
fun JsonElement.storeShortcutRows(): List<JsonObject>? {
    val home = this as? JsonObject ?: return emptyList()
    if ("shortcuts" !in home) return null
    val items = home["shortcuts"] as? JsonArray ?: return emptyList()
    if (items.size > 5) return emptyList()
    val seen = mutableSetOf<Long>()
    return items.map {
        val row = it as? JsonObject ?: return emptyList()
        val slot = row.num("slotNo")
        if (slot !in 1L..5L || !seen.add(slot) || row.str("title").isBlank() ||
            row.str("actionType") !in setOf("PRICE_SHEET", "CATEGORY", "RANKING", "PRESALE_CS", "AFTERSALE_CS",
                "TALENTS", "INVITE", "NOTICE", "PRODUCT", "CLUB_HOME")) return emptyList()
        row
    }
}

/** A notice is not a global navigation command. Switching sessions invalidates even a same-club link. */
class StoreNotice internal constructor(private val owner: ClubApi, val item: JsonObject) {
    val linked: Boolean get() = item.num("productId") > 0 && item.str("cta").isNotBlank()

    suspend fun checkedTarget(active: ClubApi, currentId: String): String {
        val expected = targetFor(active, currentId)
        val latest = active.readNotice(currentId)
        if (latest.targetFor(active, currentId) != expected ||
            latest.item.str("cta") != item.str("cta") || latest.item.str("publishedAt") != item.str("publishedAt"))
            throw Rejected(40907)
        return expected
    }

    fun targetFor(active: ClubApi, currentId: String): String {
        if (active !== owner || !owner.canSearch || currentId != item.str("announcementId")) throw Rejected(40301)
        if (!linked) throw Rejected(40320)
        return item.num("productId").toString()
    }
}

suspend fun ClubApi.readNotice(id: String): StoreNotice {
    if (!canSearch) throw Rejected(40301)
    val key = id.toLongOrNull()?.takeIf { it > 0 && it.toString() == id } ?: throw Rejected(40000)
    val value = get(STORE + "announcements/$key") as? JsonObject ?: throw Rejected(40907)
    if (!canSearch) throw Rejected(40301)
    if (value.str("announcementId") != id || value.str("title").isBlank() || value.str("body").isBlank())
        throw Rejected(40907)
    return StoreNotice(this, value)
}
