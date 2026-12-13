package cn.zhanxingge.club.feature.merchantworkbench

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.zhanxingge.club.core.designsystem.components.*
import cn.zhanxingge.club.core.designsystem.theme.AppColors
import cn.zhanxingge.club.core.model.*
import cn.zhanxingge.club.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
fun MerchantCatalogScreen(store:AppLiveStore,onNavigate:(String)->Unit) {
    val tab=store.m4Tab
    val state=merchantData(store,when(tab) {
        "达人","审核" -> "players"
        "主页复审" -> "profile-reviews"
        else -> "catalog"
    })
    val data=state.data
    var selected by remember(tab,data){mutableStateOf<Set<Long>>(emptySet())}
    MerchantPage(state,"商品与达人",trailing={
        PrimaryButton("+ 新商品",{onNavigate(AppRoutes.M4_NEW)},compact=true)
    },tabs={
        SlidingUnderlineTabs(listOf("商品","分类","达人","审核","主页复审"),tab,{store.m4Tab=it})
    }) {
        when(tab) {
            "商品" -> {
                val products=data.rows("products")
                val skus=data.rows("skus").groupBy { it.num("productId") }
                item {
                    SurfaceCard {
                        Heading("已选 ${selected.size} 件 · 每批最多 50 件")
                        Caption("改分类、调价需重新审核。复制品仅存为草稿。")
                        if(selected.isNotEmpty()) {
                            val operations=mapOf("上架" to "ON","下架" to "OFF","改分类" to "CATEGORY","调价" to "PRICE",
                                "复制" to "COPY","删除" to "DELETE","直接购买" to "NORMAL","咨询" to "CONSULT","暂停" to "PAUSED")
                            var action by remember { mutableStateOf("") }
                            Options(operations.keys.toList(),action){action=it}
                            if(action.isNotBlank()) {
                                val price=if(action=="调价")FormField("所选商品所有规格统一单价（元）").cents() else null
                                val category=if(action=="改分类")CategoryPicker(data) else null
                                PrimaryButton("确认"+action,{
                                    store.showConfirm("批量"+action+"？","将更新选中的 ${selected.size} 件商品。",danger=action=="删除",onConfirm={
                                        state.send("products/batch",body("operation" to operations[action],"productIds" to selected.sorted().ids(),
                                            "priceCents" to price,"categoryId" to category)) {selected=emptySet()}
                                    })
                                })
                            }
                        }
                    }
                }
                items(products,key={it.str("productId")}) { row ->
                    val pid=row.num("productId")
                    SurfaceCard {
                        Toggle(row.str("title"),pid in selected){
                            if(!it)selected=selected-pid else if(selected.size<50)selected=selected+pid
                        }
                        val mode=when(row.str("purchaseMode")){"CONSULT"->"仅咨询";"PAUSED"->"暂停";else->"直接购买"}
                        Caption("ID $pid  ·  "+(if(row.flag("onSale"))"上架" else "下架")+" · "+mode)
                        skus[pid].orEmpty().forEach { sku ->
                            Caption(sku.str("name")+" · ¥"+sku.num("priceCents").toYuan()+
                                (if(!sku.flag("approved"))" · 待准入" else if(!sku.flag("onSale"))" · 已下架" else " · 已准入"))
                        }
                    }
                }
            }
            "分类" -> items(listOf(body())+data.rows("categories"),key={it.str("categoryId").ifBlank{"new"}}) { row ->
                SurfaceCard {
                    Heading(row.str("name").ifBlank { "新建分类" })
                    val name=FormField("分类名",row.str("name"))
                    var fields by remember(row) { mutableStateOf(row.str("orderFields").values().toSet()) }
                    mapOf("REGION" to "游戏区服","GAME_ID" to "游戏 ID","TIER" to "段位","NOTE" to "备注（选填）").forEach { (k,v) ->
                        Toggle(v,k in fields){fields=if(it)fields+k else fields-k}
                    }
                    PrimaryButton("保存下单表单",{
                        state.send("categories",body("categoryId" to row.str("categoryId").toLongOrNull(),"name" to name,
                            "orderFields" to JsonArray(fields.map { JsonPrimitive(it) })),"PUT")
                    })
                }
            }
            "主页复审" -> if (state.error.isBlank()) {
                val revisions = data.rows()
                item { Caption(if (revisions.isEmpty()) "暂无通过机审的待复核主页" else "仅店主可复核，批准后将在本店展示。") }
                items(revisions, key = { it.str("playerId") + "/" + it.str("revision") }) { row ->
                    val path = "profile-reviews/" + row.str("playerId") + "/" + row.str("revision")
                    SurfaceCard {
                        Heading(row.str("oldName") + " → " + row.str("name"))
                        Caption("标签：" + row.str("specialty").ifBlank { "无" })
                        Caption("简介：" + row.str("bio").ifBlank { "无" })
                        if (row.num("voiceSec") > 0) {
                            CardVoicePreview(store, path, "试听新录音 · " + row.str("voiceSec") + " 秒") {
                                state.client.media(MERCHANT + path + "/voice")
                            }
                        } else Caption("保留原语音")
                        val reason = FormField("审核意见 · 必填，最多 160 字", reset = path)
                        Options(listOf("批准发布", "驳回")) { label ->
                            val approve = label == "批准发布"
                            if (reason.length !in 1..160) store.showToast("请填写 1 至 160 字的审核意见")
                            else store.showConfirm(label + " · " + row.str("name") + "？", reason,
                                danger = !approve, onConfirm = {
                                    state.send(path, body("action" to if (approve) "APPROVE" else "REJECT",
                                        "reason" to reason), success = if (approve) "主页已更新" else "已驳回")
                                })
                        }
                    }
                }
            }
            else -> {
                val rows=data.rows().filter { (it.str("status")=="PENDING")== (tab=="审核") }
                if(rows.isEmpty())item{Caption("暂无记录")}
                items(rows,key={it.str("playerId")}) { row ->
                    val pid=row.str("playerId")
                    SurfaceCard {
                        Heading(row.str("name")+" · "+row.str("game"))
                        Caption(row.str("status")+" · 等级 "+row.str("levelId")+" · "+row.str("rankLabel"))
                        val actions=when(row.str("status")){
                            "PENDING" -> mapOf("批准" to "APPROVE","驳回" to "REJECT")
                            "FROZEN" -> mapOf("解冻" to "UNFREEZE","清账解约" to "TERMINATE")
                            "APPROVED" -> mapOf("调级" to "LEVEL","冻结" to "FREEZE","清账解约" to "TERMINATE")
                            else -> emptyMap()
                        }
                        if(actions.isNotEmpty()) {
                            if(tab=="审核")MerchantEvidence(state,MERCHANT+"players/"+pid+"/proof")
                            val reason=FormField("操作理由 · 必填")
                            val level=if("调级" in actions) FormField("等级 ID",row.str("levelId")).toLongOrNull() else null
                            Options(actions.keys.toList()) { action ->
                                store.showConfirm(action+" · "+row.str("name")+"？",if(action=="清账解约")
                                    "存在未结订单、押金或追偿时无法解约。" else reason,onConfirm={
                                    state.send("players/"+pid+"/review",body("action" to actions[action],"reason" to reason,
                                        "levelId" to (if(action=="调级")level else null)))
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryPicker(data:JsonElement):Long? {
    var id by remember(data) { mutableStateOf<Long?>(null) }
    val categories=data.rows("categories")
    Caption("选择分类")
    val labels=categories.associate { (it.str("name")+" #"+it.str("categoryId")) to it.num("categoryId") }
    Options(labels.keys.toList(),labels.entries.find { it.value==id }?.key.orEmpty()){id=labels[it]}
    return id
}

@Composable
fun MerchantPublishSkuScreen(store:AppLiveStore,onBack:()->Unit) {
    val state=merchantData(store,"catalog")
    var draft by remember {mutableStateOf<Long?>(null)}
    MerchantPage(state,"新建服务",onBack){
        item {
            SurfaceCard {
                if(draft==null) {
                    val category=CategoryPicker(state.data)
                    val title=FormField("商品标题")
                    val desc=FormField("服务内容")
                    val game=FormField("游戏")
                    val platform=FormField("平台")
                    val cover=MerchantImageField(state,"商品封面")
                    PrimaryButton("保存草稿并添加规格",{
                        state.send("products",body("categoryId" to category,"title" to title,"description" to desc,
                            "game" to game,"platform" to platform,"mediaId" to cover,"onSale" to false),"PUT") {
                            draft=it.num("productId")
                        }
                    })
                } else {
                    Heading("添加服务规格")
                    val name=FormField("规格名")
                    val price=FormField("单价（元）")
                    val unit=FormField("单位")
                    Caption("商品将保留为草稿。平台准入审核通过后方可销售。")
                    PrimaryButton("保存规格",{
                        state.send("skus",body("productId" to draft,"name" to name,"priceCents" to price.cents(),
                            "unit" to unit,"onSale" to true),"PUT") {onBack()}
                    })
                }
            }
        }
    }
}
