package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.network.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*


@Composable
internal fun Workspace.CatalogAdmin(canEdit: Boolean) {
    val types = mapOf("products" to "商品","skus" to "规格","banners" to "轮播","announcements" to "公告")
    Load(MERCHANT+"catalog") { data ->
        if (page.route == "editor") {
            Editor(data,args.str("kind"),args.child("item"))
        } else {
            var type by remember { mutableStateOf("products") }
            Actions {
                types.forEach { (kind,title) -> FilterChip(type == kind,{ type = kind },{ Text(title) }) }
            }
            if (canEdit) Action("新增"+types[type]) { open("editor","新增"+types[type],body("kind" to type)) }
            Rows(data.rows(type)) { v ->
                Panel {
                    Heading(v.str("title").ifBlank { v.str("name") })
                    when (type) {
                        "products" -> Note(v.str("game")+" · "+v.str("platform"))
                        "skus" -> Note(v.num("priceCents").yuan()+"/"+v.str("unit")+
                            (if (v.flag("approved")) " · 已准入" else " · 待准入"))
                        "announcements" -> Note(v.str("summary"))
                    }
                    val check = when(type) { "announcements" -> "published"; "banners" -> "active"; else -> "onSale" }
                    val active = v.flag(check)
                    Note(if (active) "已启用" else "已停用")
                    if (canEdit) Link("编辑") { open("editor","编辑"+types[type],body("kind" to type,"item" to v)) }
                }
            }
        }
    }
}

@Composable
private fun Workspace.Editor(catalog: JsonElement, type: String, v: JsonObject) {
    var name by remember { mutableStateOf(v.str("title").ifBlank { v.str("name") }) }
    var game by remember { mutableStateOf(v.str("game")) }
    var platform by remember { mutableStateOf(v.str("platform")) }
    var unit by remember { mutableStateOf(v.str("unit")) }
    var price by remember { mutableStateOf(v.num("priceCents").yuan().removePrefix("¥")) }
    var detail by remember { mutableStateOf(v.str("description").ifBlank { v.str("body") }) }
    var summary by remember { mutableStateOf(v.str("summary")) }
    var pinned by remember { mutableStateOf(v.flag("pinned")) }
    var category by remember { mutableLongStateOf(v.num("categoryId")) }
    var product by remember { mutableLongStateOf(v.num("productId")) }
    var media by remember { mutableLongStateOf(v.num("mediaId")) }
    var enabled by remember { mutableStateOf(v.flag("onSale") || v.flag("active") || v.flag("published")) }
    Panel {
        Field("名称",name) { name = it }
        if (type == "products" || type == "banners") {
            Upload(if (media == 0L) "上传封面" else "更换封面") { media = it }
        }
        if (type == "banners" || type == "skus") {
            Heading("关联商品")
            Actions {
                catalog.rows("products").forEach { p ->
                    FilterChip(product == p.num("productId"),{ product = p.num("productId") },{ Text(p.str("title")) },
                        enabled = type != "skus" || v.isEmpty())
                }
            }
        }
        when(type) {
            "products" -> {
                Actions {
                    catalog.rows("categories").forEach { c ->
                        FilterChip(category == c.num("categoryId"),{ category = c.num("categoryId") },{ Text(c.str("name")) })
                    }
                }
                Field("游戏",game) { game = it }
                Field("平台",platform) { platform = it }
                Field("详情",detail) { detail = it }
            }
            "skus" -> {
                Field("单位",unit) { unit = it }
                Field("单价（元）",price) { price = it }
            }
            "announcements" -> {
                Field("摘要",summary) { summary = it }
                Field("内容",detail) { detail = it }
                Toggle("置顶",pinned) { pinned = it }
            }
        }
        Toggle("启用",enabled) { enabled = it }
        if (type in listOf("products","skus")) Note("内容或价格变更后需重新准入")
        Action("保存",name.isNotBlank() && !busy) {
            val input = when (type) {
                "products" -> body("productId" to v["productId"],"categoryId" to category,"title" to name,"game" to game,
                    "platform" to platform,"description" to detail,"mediaId" to media,"onSale" to enabled)
                "skus" -> body("skuId" to v["skuId"],"productId" to product,"name" to name,"priceCents" to price.cents(),
                    "unit" to unit,"onSale" to enabled)
                "banners" -> body("bannerId" to v["bannerId"],"productId" to product,"title" to name,"sortOrder" to v.num("sortOrder"),
                    "mediaId" to media,"active" to enabled)
                else -> body("announcementId" to v["announcementId"],"title" to name,"body" to detail,"summary" to summary,
                    "pinned" to pinned,"published" to enabled)
            }
            send(MERCHANT+type,input,"PUT") { back() }
        }
    }
}
