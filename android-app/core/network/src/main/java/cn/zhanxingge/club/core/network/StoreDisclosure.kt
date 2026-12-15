package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.JsonObject

data class StoreDetails(val hours: String, val priceListUrl: String)

suspend fun ClubApi.storeDetails(): StoreDetails {
    if (!canSearch) throw Rejected(40301)
    val value = get(STORE + "storefront")
    if (!canSearch) throw Rejected(40301)
    val url = value.str("priceListUrl")
    if (url.isNotBlank() && storeImage(url).isEmpty()) throw Rejected(40907)
    return StoreDetails(value.str("hours").trim(), storeImage(url))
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
