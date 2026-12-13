package cn.zhanxingge.club.core.network

import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

// /favorites 只提供关注 ID 和摘要；卡片必须来自当前门店可见的达人名录。
suspend fun ClubApi.playerRoster(followed: Set<String>, pageSize: Int = 100): List<JsonObject> {
    require(pageSize in 1..100)
    val remaining = followed.toMutableSet()
    val players = linkedMapOf<String, JsonObject>()
    var page = 1
    do {
        val rows = get(STORE + "players?pageSize=$pageSize&page=" + page) as? JsonArray ?: throw Rejected(50000)
        for (row in rows) {
            val id = row.str("playerId")
            if (row !is JsonObject || row.num("playerId") <= 0) throw Rejected(50000)
            // 首页供达人广场复用；后续页只保留关注项，不让大店的整份名录常驻内存。
            if (page == 1 || id in remaining) players[id] = row
            remaining.remove(id)
        }
        page++
    } while (remaining.isNotEmpty() && rows.size == pageSize)
    return players.values.toList()
}

data class SavedProduct(val id: String, val title: String, val game: String, val imageUrl: String, val cents: Long)

suspend fun ClubApi.savedProducts(): Map<String, SavedProduct> {
    val items = linkedMapOf<String, SavedProduct>()
    var page = 1
    do {
        val response = get(API + "product-favorites?pageSize=100&page=" + page++) as? JsonArray ?: throw Rejected(50000)
        for (row in response) {
            val id = row.num("productId")
            val cents = row.num("priceCents")
            if (id <= 0 || cents <= 0 || row.str("title").isBlank()) throw Rejected(50000)
            items[id.toString()] = SavedProduct(id.toString(), row.str("title"), row.str("game"), row.str("imageUrl"), cents)
        }
    } while (response.size == 100)
    return items
}

suspend fun ClubApi.setProductFavorite(id: Long, saved: Boolean, key: String = UUID.randomUUID().toString()) {
    require(id > 0)
    val result = write(API + "product-favorites/$id", method = if (saved) "PUT" else "DELETE", key = key)
    if (result.num("productId") != id || result.str("saved") != saved.toString()) throw Rejected(40907)
}
