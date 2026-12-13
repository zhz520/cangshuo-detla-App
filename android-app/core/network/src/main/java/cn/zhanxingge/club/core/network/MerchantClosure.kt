package cn.zhanxingge.club.core.network

import kotlinx.serialization.json.*

/** Owner preview is scoped to the selected club. Never send a confirmation for another session. */
class MerchantClosure private constructor(
    val clubId: Long,
    val settling: Boolean,
    val expiringCents: Long,
    val blockers: List<String>
) {
    companion object {
        const val PREVIEW = "club/close-preview"
        const val APPLY = "club/close-apply"

        fun parse(currentClub: Long, value: JsonElement): MerchantClosure {
            require(currentClub > 0 && value.num("clubId") == currentClub)
            val phase = value.str("state")
            require(phase == "ACTIVE" || phase == "SETTLING")
            val cents = requireNotNull(value.str("expiringRebateCents").toLongOrNull())
            require(cents >= 0)
            val items = requireNotNull(value.jsonObject["blockers"] as? JsonArray).map {
                require(it.jsonPrimitive.isString && it.jsonPrimitive.content.isNotBlank())
                it.jsonPrimitive.content
            }
            return MerchantClosure(currentClub, phase == "SETTLING", cents, items)
        }
    }

    fun confirmStop(currentClub: Long): JsonObject {
        require(currentClub == clubId && !settling)
        return body("clubId" to clubId, "stopNewOrders" to true)
    }
}
