package cn.zhanxingge.club.core.network

data class SheetPrice(val productId: String, val title: String, val skuId: Long, val name: String, val unit: String, val cents: Long)

// The catalog shows a minimum price, not the SKU that should be submitted.
suspend fun ClubApi.priceSheet(): List<SheetPrice> =
    get(STORE + "price-sheet").rows().map { line ->
        SheetPrice(line.str("productId"), line.str("title"), line.num("skuId"),
            line.str("name"), line.str("unit"), line.num("priceCents"))
    }.filter { (it.productId.toLongOrNull() ?: 0L) > 0 && it.skuId > 0 && it.cents > 0 && it.name.isNotBlank() }
