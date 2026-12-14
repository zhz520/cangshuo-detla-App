// Merchant M2 boundary. Long identifiers and money never pass through Number.
type Obj = Record<string, unknown>
export type Decoder<T> = (value: unknown) => T
const bad = (): never => { throw new Error('订单接口返回了未预期的数据。') }
const object = (x: unknown): Obj => x !== null && typeof x === 'object' && !Array.isArray(x) ? x as Obj : bad()
const text = (x: unknown): string => typeof x === 'string' ? x : bad()
const optionalText = (x: unknown): string | null => x === null || x === undefined ? null : text(x)
const list = <T>(x: unknown, decode: Decoder<T>): T[] => Array.isArray(x) ? x.map(decode) : bad()
const nonnegative = (x: unknown): number => typeof x === 'number' && Number.isSafeInteger(x) && x >= 0 ? x : bad()
const truth = (x: unknown): boolean => x === true || x === 1 ? true : x === false || x === 0 ? false : bad()
const LONG = 9223372036854775807n
export const id = (x: unknown): string => {
    const s = text(x)
    return /^[1-9][0-9]{0,18}$/.test(s) && BigInt(s) <= LONG ? s : bad()
}
const optId = (x: unknown): string | null => x === null || x === undefined || x === '0' ? null : id(x)
export const money = (x: unknown): string => {
    const s = text(x)
    return /^(0|[1-9][0-9]{0,18})$/.test(s) && BigInt(s) <= LONG ? s : bad()
}
const optMoney = (x: unknown): string | null => x === null || x === undefined ? null : money(x)
const optBps = (x: unknown): number | null => x === null || x === undefined ? null : nonnegative(x)
export const orderStatuses = ['WAIT_PAY','WAIT_GRAB','SERVING','WAIT_CONFIRM','COMPLETED','CANCELLED','REFUNDED'] as const
export const labels: Readonly<Record<string, string>> = Object.freeze({
    WAIT_PAY:'待买家付款',WAIT_GRAB:'待接单',SERVING:'进行中',WAIT_CONFIRM:'待确认',COMPLETED:'已完成',
    CANCELLED:'已取消',REFUNDED:'已退款',WAIT_CS_REVIEW:'待客服初审',WAIT_MANAGER_APPROVE:'待异人终审',
    PROCESSING_ONLINE:'原路退款处理中',SUCCEEDED:'已确认退款',FAILED:'退款失败',REJECTED:'已驳回',
    SUCCESS:'成功',READY:'待提交',SENT:'已提交',UNKNOWN:'渠道结果未知',DISPUTED:'待核实',CLOSED:'已结案',
    STALE:'已关闭失效申请',PENDING:'待处理',OPEN:'待处理',APPEALED:'申诉待处理',CUSTOMER_REFUND:'客户原路退款',
    COMMISSION_RETURN:'平台退佣',REBATE_RETURN:'抵扣金退回',CREATED:'建立订单',PAID:'支付已确认',
    REPLACEMENT_REQUEST:'发起换人',REFUND_REQUEST:'发起退款',UNSETTLED:'未结算',SETTLED:'已结算',
    TEAM_CONFIRMED:'团队需独立确认归责',SOLO_AUTO:'单人规则',NONE:'暂无追偿记录'
})
export const label = (value: string) => Object.prototype.hasOwnProperty.call(labels,value) ? labels[value] : value

const orderRow = (x: unknown) => {
    const o = object(x)
    return {
        orderId:id(o.orderId),orderNo:text(o.orderNo),status:text(o.status),mode:text(o.mode),
        skuId:id(o.skuId),productId:id(o.productId),title:text(o.title),skuName:text(o.skuName),
        playerId:optId(o.playerId),teamSize:nonnegative(o.teamSize),urgent:truth(o.urgent),
        createdAt:text(o.createdAt),paidAt:optionalText(o.paidAt),completedAt:optionalText(o.completedAt),
        amountCents:money(o.amountCents),returnedCents:money(o.returnedCents),pendingCents:money(o.pendingCents),
        settlement:text(o.settlement),complaintStatus:optionalText(o.complaintStatus),replacementPending:truth(o.replacementPending)
    }
}
export type Order = ReturnType<typeof orderRow>
function page<T>(x: unknown, decode: Decoder<T>) {
    const o=object(x)
    return { items:list(o.items,decode),page:nonnegative(o.page),size:nonnegative(o.size),hasMore:truth(o.hasMore) }
}
export const orderPage = (x: unknown) => page(x,orderRow)
export const orderDetail = (x: unknown) => {
    const o=object(x)
    return { ...orderRow(o),
        players:list(o.players,x=>{const p=object(x);return {playerId:id(p.playerId),name:text(p.name),state:text(p.state),shareBps:optBps(p.shareBps)}}),
        timeline:page(o.timeline,x=>{const p=object(x);return {eventId:money(p.eventId),kind:text(p.kind),occurredAt:text(p.occurredAt)}}),
        refunds:list(o.refunds,x=>{const p=object(x);return {
            refundId:id(p.refundId),status:text(p.status),mode:optionalText(p.mode),phase:optionalText(p.phase),
            amountCents:money(p.amountCents),feeReturnCents:optMoney(p.feeReturnCents),
            reviewedAt:optionalText(p.reviewedAt),approvedAt:optionalText(p.approvedAt),updatedAt:text(p.updatedAt)
        }}),
        refundLegs:list(o.refundLegs,x=>{const p=object(x);return {
            refundId:id(p.refundId),kind:text(p.leg),state:text(p.state),amountCents:optMoney(p.amountCents)
        }})
    }
}
export type Detail = ReturnType<typeof orderDetail>
export const candidates = (x: unknown) => list(x,x=>{const p=object(x);return {
    playerId:id(p.playerId),name:text(p.name),levelId:optId(p.levelId)
}})
export const replacements = (x: unknown) => list(x,x=>{const p=object(x);return {
    requestId:id(p.requestId),orderId:id(p.orderId),kind:text(p.kind),reason:text(p.reason),
    retainedBps:nonnegative(p.retainedBps),targetId:optId(p.targetId),createdAt:text(p.createdAt),canReview:p.canReview===true,
    needsStaleResolution:p.canReview===true&&p.needsStaleResolution===true
}})
export const complaints = (x: unknown) => list(x,x=>{const p=object(x);return {
    orderId:id(p.orderId),state:text(p.state),reason:text(p.reason),hasEvidence:optId(p.evidenceId)!==null,canResolve:p.canResolve===true
}})
export const refunds = (x: unknown) => list(x,x=>{const p=object(x);return {
    refundId:id(p.refundId),orderId:id(p.orderId),status:text(p.status),amountCents:money(p.amountCents),reason:text(p.reason),
    reviewerId:optId(p.reviewerId),responsiblePlayerId:optId(p.responsiblePlayerId),
    responsibilityReason:optionalText(p.responsibilityReason),confirmedStaffId:optId(p.confirmedStaffId),
    responsibleName:optionalText(p.responsibleName),participants:optionalText(p.participants),recoveryRule:text(p.recoveryRule),
    canApprove:p.canApprove===true,canReject:p.canReject===true
}})
export type Refund = ReturnType<typeof refunds>[number]
export const reviewReasons = ['SPAM','HARASSMENT','PERSONAL_INFO','UNLAWFUL_CONTENT'] as const
export const reviewReasonLabels: Readonly<Record<typeof reviewReasons[number],string>> = {
    SPAM:'广告刷屏',HARASSMENT:'骚扰辱骂',PERSONAL_INFO:'暴露个人信息',UNLAWFUL_CONTENT:'违法违规内容'
}
const ref = (x:unknown) => { const s=text(x); return /^[0-9a-f]{64}$/.test(s) ? s : bad() }
export const reviews = (x: unknown) => page(x,x=>{const p=object(x);return {
    reviewRef:ref(p.reviewRef),playerId:id(p.playerId),name:text(p.name),stars:nonnegative(p.stars),
    body:optionalText(p.body),tags:list(p.tags,text),photoCount:nonnegative(p.photoCount),publishedDay:text(p.publishedDay),
    canHide:p.canHide===true
}})
export const mediaTypes = ['image/png','image/jpeg'] as const

const formFields = ['REGION','GAME_ID','TIER','NOTE'] as const
export type OrderField = typeof formFields[number]
export const fieldLabel: Readonly<Record<OrderField,string>> = {
    REGION:'区服',GAME_ID:'游戏账号',TIER:'段位',NOTE:'给履约方的备注'
}
function fields(value: unknown): OrderField[] {
    if(value===null||value===undefined) return [...formFields]
    let raw: unknown = value
    if(typeof value==='string'){try {raw=JSON.parse(value)} catch {return bad()}}
    return list(raw,item=>{
        const key=text(item)
        if(!formFields.includes(key as OrderField))return bad()
        return key as OrderField
    })
}
export const catalog = (value: unknown) => {
    const o=object(value)
    if (o.targetClient!=='APP_ANDROID') return bad()
    const categories = list(o.categories,x=>{const c=object(x);return {id:id(c.categoryId),fields:fields(c.orderFields),required:c.orderFields!=null}})
    const products = list(o.products,x=>{const p=object(x);return {
        id:id(p.productId),category:id(p.categoryId),title:text(p.title),available:truth(p.onSale)&&p.purchaseMode==='NORMAL'
    }})
    const addons = list(o.addons,x=>{const a=object(x);return {
        id:id(a.addonId),productId:id(a.productId),name:text(a.name),priceCents:money(a.priceCents),active:truth(a.active)
    }})
    return list(o.skus,x=>{const s=object(x);return {
        id:id(s.skuId),productId:id(s.productId),name:text(s.name),unit:text(s.unit),priceCents:money(s.priceCents),
        approved:truth(s.onSale)&&truth(s.approved)
    }}).flatMap(s=>{
        const p=products.find(p=>p.id===s.productId)
        const c=categories.find(c=>c.id===p?.category)
        return s.approved && p?.available && c ? [{
            ...s,title:p.title,fields:c.fields,required:c.required,addons:addons.filter(a=>a.productId===p.id&&a.active)
        }] : []
    })
}
export type Sku = ReturnType<typeof catalog>[number]
export const proxyReceipt = (x:unknown) => {
    const p=object(x)
    return p.orderStatus==='WAIT_PAY' ? {orderId:id(p.orderId),payAmountCents:money(p.payAmountCents)} : bad()
}
export const writeResult = (x:unknown) => {
    const p=object(x)
    return { state:optionalText(p.state??p.status),refundId:optId(p.refundId),orderId:optId(p.orderId) }
}
export function amountOf(sku:Sku, quantity:number, addonIds: readonly string[]): string {
    if(!Number.isInteger(quantity) || quantity<1 || quantity>99 || addonIds.length>20 ||
        new Set(addonIds).size!==addonIds.length) throw new Error('数量或加购选项无效。')
    let each=BigInt(money(sku.priceCents))
    if(each<=0n || each>2147483647n)throw new Error('当前规格没有有效价格。')
    for(const aid of addonIds){
        const a=sku.addons.find(a=>a.id===aid)
        if(!a) throw new Error('加购项不属于当前规格。')
        each+=BigInt(money(a.priceCents))
    }
    const total=each*BigInt(quantity)
    if(total<=0n || total>2147483647n)throw new Error('订单金额超出可建单范围。')
    return total.toString()
}
export function refundStage(row: Refund, staffId:string, can:(permission:string)=>boolean, approve?:boolean) {
    const allowed=approve===true?row.canApprove===true:approve===false?row.canReject===true:
        row.canApprove===true||row.canReject===true
    if(!allowed)return null
    if(row.status==='WAIT_CS_REVIEW' && can('refund.review'))return 'cs-review'
    if(row.status==='WAIT_MANAGER_APPROVE' && row.reviewerId && row.reviewerId!==staffId && can('refund.approve'))
        return 'approve-online'
    return null
}
export function orderFilters(query:Record<string,string>, pageNum:number) {
    const result:Record<string,string>={page:String(pageNum),size:'30'}
    if(query.status && orderStatuses.includes(query.status as typeof orderStatuses[number]))result.status=query.status
    if(query.orderNo?.trim()){
        if(!/^[A-Za-z0-9_.:-]{1,32}$/.test(query.orderNo.trim()))throw new Error('请输入完整、有效的订单编号。')
        result.orderNo=query.orderNo.trim()
    }
    for(const key of ['playerId','productId']) if(query[key])result[key]=id(query[key])
    if(query.urgent==='true'||query.urgent==='false')result.urgent=query.urgent
    if(query.from||query.to){
        if(!query.from||!query.to||query.from>query.to)throw new Error('请选择有效的起止日期，最多 93 天。')
        result.from=query.from
        result.to=query.to
    }
    return result
}
