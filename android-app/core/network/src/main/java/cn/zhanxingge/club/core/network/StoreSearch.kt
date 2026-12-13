package cn.zhanxingge.club.core.network

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

fun validSearchTerm(value: String): Boolean = value.length <= 64 && value.encodeToByteArray().size <= 160 &&
    value.codePoints().noneMatch {
        Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() ||
            Character.getType(it) == Character.SURROGATE.toInt()
    }

class StoreSearchResults(
    val products: List<JsonObject>, val players: List<JsonObject>,
    val moreProducts: Boolean, val morePlayers: Boolean, val historyScope: String
)

// Send a single bounded request per page. Never use a query parameter, a shared catalog cache,
// analytics, or a server-side history endpoint for search terms.
suspend fun ClubApi.searchStore(
    keyword: String, page: Int = 1, pageSize: Int = 20, sort: String = "RECOMMEND",
    platform: String? = null, minCents: Long = 0, maxCents: Long? = null
): StoreSearchResults {
    require(canSearch && validSearchTerm(keyword))
    require(page in 1..100 && pageSize in 1..24 && minCents >= 0 && (maxCents == null || maxCents >= minCents))
    currentCoroutineContext().ensureActive()
    val data = write(STORE + "search", body("keyword" to keyword.trim(), "page" to page, "pageSize" to pageSize,
        "sort" to sort, "platform" to platform, "minCents" to minCents, "maxCents" to maxCents)) as? JsonObject
        ?: throw Rejected(50000)
    currentCoroutineContext().ensureActive()
    if (!canSearch || data.num("clubId") != club || data.num("page") != page.toLong()) throw Rejected(40301)
    fun section(key: String, id: String, name: String): List<JsonObject> {
        val source = data[key] as? JsonArray ?: throw Rejected(50000)
        if (source.size > pageSize) throw Rejected(50000)
        return source.map {
            if (it !is JsonObject || it.num(id) <= 0 || it.str(name).isBlank()) throw Rejected(50000)
            it
        }
    }
    val products = section("products", "productId", "title")
    if (products.any { it.num("priceCents") <= 0 }) throw Rejected(50000)
    return StoreSearchResults(products, section("players", "playerId", "name"),
        data.flag("moreProducts"), data.flag("morePlayers"), localSearchScope(data.str("historyScope")))
}

object SearchTerms {
    fun recent(terms: List<String>, added: String): List<String> = (listOf(added) + terms)
        .map { it.trim() }.filter { it.isNotEmpty() && validSearchTerm(it) }
        .distinctBy { it.lowercase() }.take(12)

    // A copied preference from a different account, club or server will not authenticate.
    fun seal(key: SecretKey, scope: String, terms: List<String>): String {
        require(scope.isNotEmpty())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(scope.encodeToByteArray())
        val clear = JsonArray(recent(terms, "").map(::JsonPrimitive)).toString().encodeToByteArray()
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(clear))
    }

    fun open(key: SecretKey, scope: String, encoded: String): List<String> {
        require(scope.isNotEmpty() && encoded.length <= 8192)
        val bytes = Base64.getDecoder().decode(encoded)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(scope.encodeToByteArray())
        val terms = Json.parseToJsonElement(cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()).jsonArray
        return recent(terms.map { it.jsonPrimitive.content }, "")
    }
}
