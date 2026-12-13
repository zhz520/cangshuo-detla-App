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
fun MerchantFinanceScreen(store:AppLiveStore,onNavigate:(String)->Unit) {
    var tab by remember { mutableStateOf("分账") }
    val path=when(tab) {
        "提现" -> "withdraws"
        "退押" -> "deposits"
        "员工" -> "staff"
        "排班" -> "shifts"
        "角色" -> "rbac/roles"
        "推广" -> "promoter/dashboard"
        else -> "finance"
    }
    val state=merchantData(store,if(store.demo)"" else path)
    val data=state.data
    MerchantPage(state,"财务与设置",trailing={
        RoleSwitchCapsule(currentRole=store.accountRole,onClick={store.showRoleSwitcherSheet=true})
    },tabs={
        if(!store.demo)SlidingUnderlineTabs(listOf("分账","抵扣金","提现","退押","追偿","员工","角色","排班","推广","招商申请"),tab,{tab=it})
    }) {
        if(store.demo) item{ Caption("模拟订单不参与真实分账、提现或推广结算。") }
        else when(tab) {
            "分账" -> {
                item{Caption("微信服务商分账 · 收款商户信息仅供查阅")}
                if(data.rows("splits").isEmpty())item{ Caption("暂无分账记录") }
                items(data.rows("splits")){row->
                    SurfaceCard{
                        Heading(row.str("maskedMerchant")+" · "+row.str("status"))
                        Caption("订单 "+row.str("orderId"))
                        Caption("实分 ¥"+row.num("paidCents").toYuan()+"  ·  已回退 ¥"+row.num("returnedCents").toYuan())
                        Caption("抵扣 ¥"+row.num("rebateCents").toYuan()+"  ·  已返还 ¥"+row.num("restoredCents").toYuan())
                    }
                }
            }
            "抵扣金" -> {
                item {
                    SurfaceCard {
                        val account=data.child("account")
                        Heading("商业折扣抵扣金  ¥"+account.num("availableCents").toYuan())
                        Caption("已锁定 ¥"+account.num("reservedCents").toYuan()+" · 仅抵扣分账服务费，不可提现")
                    }
                }
                items(data.rows("ledger")){row->
                    SurfaceCard {
                        Heading(row.str("kind")+" · ¥"+row.num("deltaCents").toYuan())
                        Caption("余额 ¥"+row.num("balanceCents").toYuan()+" · "+row.str("createdAt"))
                    }
                }
            }
            "追偿" -> {
                if(data.rows("debts").isEmpty())item{Caption("暂无追偿记录")}
                items(data.rows("debts")){row->
                    SurfaceCard {
                        Heading(row.str("name")+" · 待追回 ¥"+row.num("dueCents").toYuan())
                        Caption("订单 "+row.str("orderId")+" · 已收回 ¥"+row.num("recoveredCents").toYuan())
                    }
                }
            }
            "提现","退押" -> {
                val withdrawal=tab=="提现"
                if(data.rows().isEmpty())item{Caption("暂无记录")}
                items(data.rows(),key={it.str(if(withdrawal)"withdrawId" else "depositNo")}){row->
                    SurfaceCard {
                        val status=row.str("status")
                        val id=row.str(if(withdrawal)"withdrawId" else "depositNo")
                        val manual=withdrawal && row.str("method")=="MANUAL"
                        Heading("达人 "+row.str("playerId")+" · ¥"+row.num("amountCents").toYuan())
                        Caption(tab+"单号 "+id)
                        if(withdrawal && status!="PENDING_AUDIT" && !(manual && status=="MANUAL_CLAIMED")) {
                            Caption(if(status.contains("UNKNOWN")||status=="AUTO_PENDING")"渠道未明确结果，禁止线下补打" else status)
                        } else if(manual) {
                            val proof=row.num("evidenceId")
                            if(row.num("claimStaffId")>0) {
                                Caption("处理人 #"+row.str("claimStaffId")+" · "+row.str("claimedAt"))
                                Caption("已核验收款账户 "+row.str("maskedAccount"))
                            }
                            if(proof<=0L && status=="PENDING_AUDIT") {
                                PrimaryButton("认领线下处理",{
                                    store.showConfirm("独占认领本单？","仅锁定处理权，不会转账。认领后不可驳回或转派，请先核对有无在途打款。",
                                        onConfirm={state.send("withdraws/$id/claim",success="已认领，请核对原单，勿重复打款")})
                                },compact=true)
                                OutlineButton("驳回未付款申请",{
                                    store.showConfirm("确认尚未付款？","驳回后将退回冻结余额。",danger=true,onConfirm={
                                        state.send("withdraws/$id/approve",body("approve" to false))
                                    })
                                },compact=true)
                            } else if(proof<=0L) {
                                if(row.flag("canUpload")) {
                                    Caption("请核对原单打款结果。只可上传已到账凭证，状态不明时不要补打。")
                                    MerchantImageField(state,"上传已付款凭证",privateFile=true,withdrawalId=row.num("withdrawId"))
                                } else Caption("已由其他财务人员认领，禁止重复打款。")
                            } else if(!row.flag("canVerify")) {
                                Caption("凭证已提交，等待其他财务人员核验。请勿重复付款。")
                            } else {
                                Caption("请核对实际到账记录、收款人和金额。请勿重复付款。")
                                if(MerchantEvidence(state,MERCHANT+"withdraws/$id/evidence/$proof")) {
                                    val reason=FormField("核验备注",reset=proof)
                                    PrimaryButton("确认独立核验",{
                                        if(reason.length !in 1..255) store.showToast("请填写 1 至 255 字核验备注")
                                        else store.showConfirm("确认此笔已到账？","仅核销已付款凭证，不会发起转账。",onConfirm={
                                            state.send("withdraws/$id/manual-voucher",body("mediaId" to proof,"reason" to reason),
                                                success="独立核验完成")
                                        })
                                    },compact=true)
                                }
                            }
                        } else {
                            val approveLabel=if(withdrawal)"通过自动提现" else "同意原路退押"
                            Options(listOf("驳回",approveLabel)){ option ->
                                store.showConfirm(option+"？","请核对申请人和金额。",onConfirm={
                                    state.send(path+"/"+id+(if(withdrawal)"/approve" else "/review"),body("approve" to (option==approveLabel)))
                                })
                            }
                        }
                    }
                }
            }
            "角色" -> items(listOf(body())+data.rows(),key={it.str("roleId").ifBlank{"new"}}){r->
                SurfaceCard {
                    Heading(r.str("name").ifBlank { "新角色" }+" · ID "+r.str("roleId"))
                    val name=FormField("角色名",r.str("name"))
                    val subscriptions=FormField("推送事件 · chat、dispatch，用逗号分隔",r.str("pushEvents").values().joinToString(","))
                    val grants=FormField("权限码 · 以逗号分隔",r.str("permissions").values().joinToString(","))
                    PrimaryButton("保存权限",{
                        state.send("rbac/roles"+(if(r.isEmpty())"" else "/"+r.str("roleId")),
                            body("name" to name,"permissions" to JsonArray(grants.values().map{JsonPrimitive(it)}),
                                "pushEvents" to JsonArray(subscriptions.values().map{JsonPrimitive(it)})),if(r.isEmpty())"POST" else "PUT")
                    },compact=true)
                }
            }
            "员工" -> items(listOf(body())+data.rows(),key={it.str("staffId").ifBlank{"new"}}){r->
                SurfaceCard {
                    val id=r.str("staffId")
                    Heading(r.str("name").ifBlank { "添加员工" }+" · "+id)
                    if(id.isNotBlank())Caption(r.str("status")+" · "+if(r.str("dutyStatus")=="ON_DUTY")"在岗" else "离线")
                    val name=if(id.isBlank())FormField("员工名称")else ""
                    val boss=if(id.isBlank())FormField("老板短 ID")else ""
                    val roles=FormField("角色 ID · 多角色以逗号分隔",r.str("roleIds"))
                    Options(if(id.isBlank())listOf("新增员工") else listOf("更新角色","停用员工")){choice->
                        val ids=roles.values().mapNotNull{it.toLongOrNull()}
                        if(choice=="停用员工")store.showConfirm("停用员工？","将立即失去本店后台权限。",danger=true,onConfirm={
                            state.send("staff/"+id,method="DELETE")
                        }) else if(ids.size!=roles.values().size || ids.isEmpty())store.showToast("请检查角色 ID")
                        else if(id.isBlank())state.send("staff",body("bossShortId" to boss,"name" to name,"roleIds" to ids.ids()))
                        else state.send("staff/"+id+"/roles",body("roleIds" to ids.ids()),"PUT")
                    }
                }
            }
            "排班" -> {
                item{
                    SurfaceCard {
                        val staff=FormField("员工 ID").toLongOrNull()
                        val start=FormField("上班 · 北京时间 yyyy-MM-dd HH:mm").replace(" ","T")
                        val end=FormField("下班 · 北京时间 yyyy-MM-dd HH:mm").replace(" ","T")
                        PrimaryButton("新增排班",{
                            if(staff==null)store.showToast("请填写员工 ID") else state.send("staff/$staff/shifts",body("start" to start,"end" to end))
                        })
                    }
                }
                items(data.rows()){row->
                    SurfaceCard {
                        Heading(row.str("name")+" · "+row.str("state"))
                        Caption(row.str("startAt")+" 至 "+row.str("endAt"))
                        if(row.str("state")=="PLANNED")OutlineButton("取消排班",{
                            state.send("staff/"+row.str("staffId")+"/cancel-shift",body("start" to row.str("startAt"),"end" to row.str("endAt")))
                        },compact=true)
                    }
                }
            }
            "招商申请" -> item {
                SurfaceCard {
                    val code=FormField("申请专属招商码")
                    PrimaryButton("申请认证推广员",{
                        state.send("promoter/apply",body("code" to code),success="已提交资质审核")
                    })
                    val referral=FormField("引荐方招商码")
                    OutlineButton("绑定引荐方",{
                        store.showConfirm("确认绑定？","仅限本店首次付费订单之前，绑定后不可修改。",onConfirm={
                            state.send("promoter/bind",body("code" to referral))
                        })
                    })
                }
            }
            else -> promoterItems(state,true)
        }
    }
}

@Composable
fun PromoterDashboardScreen(store:AppLiveStore,onBack:()->Unit,onNavigate:(String)->Unit) {
    val state=merchantData(store,"promoter/dashboard",player=true)
    MerchantPage(state,"推广员",onBack,trailing={
        RoleSwitchCapsule(currentRole=store.accountRole,onClick={store.showRoleSwitcherSheet=true})
    },tabs={
        SlidingUnderlineTabs(listOf("总览","俱乐部","月结发票"),store.prTab,{store.prTab=it})
    }) { promoterItems(state,false) }
}

private fun LazyListScope.promoterItems(state:MerchantData,merchant:Boolean) {
    val d=state.data
    val tab=state.store.prTab
    val clubs=d.rows("clubs")
    if(merchant||tab=="总览")item {
        SurfaceCard {
            Heading(d.str("levelName")+" · "+if(d.flag("lifetime"))"终身抽佣" else "按绑定有效期")
            Caption("平台实收净服务费分润比例 "+d.num("shareBps").toYuan()+"% · 一级直推")
            Heading("本月预估 ¥"+clubs.sumOf { it.num("monthCents") }.toYuan())
            Caption("累计已结算 ¥"+clubs.sumOf { it.num("settledCents") }.toYuan())
            Heading("招商码 "+d.str("code"))
            ShareCode(d.str("code"))
            if (merchant) StoreEntrySwitch(state.store)
        }
    }
    if(merchant||tab=="俱乐部")items(clubs,key={it.str("sourceClubId")}) { row ->
        SurfaceCard {
            Heading(row.str("name")+" · "+if(row.flag("lifetime"))"终身" else row.str("expiresAt"))
            Caption("未转换应付 ¥"+row.num("payableCents").toYuan()+" · 审核中 ¥"+row.num("heldCents").toYuan())
            if(row.num("payableCents")>0 && (merchant||d.num("linkedClubId")==0L)) {
                if(!merchant && d.str("entityType")=="NATURAL_PERSON")Caption("自然人推广费需平台代扣审核")
                else {
                    val amount=FormField("申请金额（元）").cents()
                    var rebate by remember { mutableStateOf(merchant) }
                    if(merchant) Toggle("转为商业折扣抵扣金",rebate){rebate=it}
                    val invoice=if(rebate)null else MerchantImageField(state,"市场推广服务费发票",privateFile=true)
                    val path=when {rebate->"convert-to-rebate";merchant->"surplus-cashout";else->"settlements"}
                    PrimaryButton(if(rebate)"申请转抵扣金" else "申请对公结算",{
                        state.store.showConfirm("提交结算申请？",if(rebate)"财税复核后入账抵扣金，不可提现或撤销。" else "仅提交票税审核，不会直接打款。",onConfirm={
                            state.send("promoter/"+path,body("sourceClubId" to row.num("sourceClubId"),"amountCents" to amount,
                                "acknowledged" to true,"invoiceMediaId" to invoice),success="已提交审核")
                        })
                    })
                }
            }
        }
    }
    if(merchant||tab=="月结发票") {
        if(d.rows("requests").isEmpty())item {Caption("暂无结算申请")}
        items(d.rows("requests")) {row->
            SurfaceCard {
                Heading(row.str("state")+" · ¥"+row.num("amountCents").toYuan())
                Caption(row.str("createdAt")+" · "+if(row.str("kind")=="REBATE")"抵扣金" else "对公结算")
                if(merchant && row.str("state")=="REVIEWED" && row.str("kind")=="REBATE")
                    PrimaryButton("确认入账抵扣金",{
                        state.store.showConfirm("确认入账？","入账后不能撤销，不能提现。",onConfirm={
                            state.send("promoter/requests/"+row.str("requestId")+"/post-rebate")
                        })
                    })
            }
        }
    }
}
