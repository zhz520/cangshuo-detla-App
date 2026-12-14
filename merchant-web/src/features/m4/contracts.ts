type Obj=Record<string,unknown>
const bad=():never=>{throw new Error('目录或审核数据格式异常，请刷新。')}
const obj=(x:unknown):Obj=>x!==null&&typeof x==='object'&&!Array.isArray(x)?x as Obj:bad()
const txt=(x:unknown):string=>typeof x==='string'?x:bad()
const optional=(x:unknown):string|null=>x===null||x===undefined?null:txt(x)
const array=<T>(x:unknown,f:(x:unknown)=>T):T[]=>Array.isArray(x)?x.map(f):bad()
const bool=(v:unknown):boolean=>v===true||v===1?true:v===false||v===0?false:bad()
const numberOf=(x:unknown):number=>typeof x==='number'&&Number.isSafeInteger(x)&&x>=0?x:bad()
const longMax=9223372036854775807n
export const key=(v:unknown):string=>{
    const s=txt(v)
    return /^[1-9][0-9]{0,18}$/.test(s)&&BigInt(s)<=longMax?s:bad()
}
const money=(v:unknown):string=>{
    const s=txt(v)
    return /^(0|[1-9][0-9]{0,18})$/.test(s)&&BigInt(s)<=longMax?s:bad()
}
const optionalKey=(v:unknown)=>v===null||v===undefined||v==='0'?null:key(v)
const nullableMoney=(v:unknown)=>v===null||v===undefined?null:money(v)
const level=(v:unknown)=>v==='0'?'0':key(v)
export const images=['image/png','image/jpeg'] as const
export const MAX_IMAGE=5*1024*1024
export const fields=['REGION','GAME_ID','TIER','NOTE'] as const
export type Field=typeof fields[number]
export const fieldNames:Readonly<Record<Field,string>>={REGION:'游戏区服',GAME_ID:'游戏账号',TIER:'段位',NOTE:'服务备注'}
export const fieldSet=(v:unknown):Field[]=>{
    if(v===null||v===undefined)return []
    let data:unknown=v
    if(typeof v==='string')try{data=JSON.parse(v)}catch{return bad()}
    const values=array(data,x=>{const f=txt(x) as Field;return fields.includes(f)?f:bad()})
    if(new Set(values).size!==values.length)return bad()
    return values
}
export const modes=['NORMAL','CONSULT','PAUSED'] as const
export type Mode=typeof modes[number]
export const modeNames:Readonly<Record<Mode,string>>={NORMAL:'正常购买',CONSULT:'仅咨询',PAUSED:'暂停交易'}
function mode(v:unknown){const m=txt(v) as Mode;return modes.includes(m)?m:bad()}
export const readCatalog=(value:unknown)=>{
    const c=obj(value)
    if(c.targetClient!=='APP_ANDROID')return bad()
    return {
        categories:array(c.categories,x=>{const p=obj(x);return {categoryId:key(p.categoryId),name:txt(p.name),orderFields:fieldSet(p.orderFields),usesDefault:p.orderFields==null}}),
        products:array(c.products,x=>{const p=obj(x);return {
            productId:key(p.productId),categoryId:key(p.categoryId),title:txt(p.title),description:txt(p.description),
            game:txt(p.game),platform:txt(p.platform),mediaId:optionalKey(p.mediaId),onSale:bool(p.onSale),purchaseMode:mode(p.purchaseMode)
        }}),
        skus:array(c.skus,x=>{const p=obj(x);return {
            skuId:key(p.skuId),productId:key(p.productId),name:txt(p.name),unit:txt(p.unit),priceCents:money(p.priceCents),
            onSale:bool(p.onSale),approved:bool(p.approved)
        }}),
        addons:array(c.addons,x=>{const p=obj(x);return {
            addonId:key(p.addonId),productId:key(p.productId),name:txt(p.name),priceCents:money(p.priceCents),active:bool(p.active)
        }})
    }
}
export type Catalog=ReturnType<typeof readCatalog>
export const batchOps=['ON','OFF','CATEGORY','PRICE','COPY','DELETE',...modes] as const
export type BatchOp=typeof batchOps[number]
export const batchNames:Readonly<Record<BatchOp,string>>={
    ON:'上架',OFF:'下架',CATEGORY:'改分类',PRICE:'批量改价',COPY:'复制为草稿',DELETE:'归档',
    NORMAL:'正常购买',CONSULT:'仅咨询',PAUSED:'暂停交易'
}
export const price=(v:unknown)=>{
    const s=money(v)
    if(BigInt(s)===0n||BigInt(s)>2147483647n)throw new Error('价格须为 1 至 2147483647 整数分。')
    return s
}
export function batchBody(operation:BatchOp,selected:readonly string[],choice?:string){
    if(!batchOps.includes(operation)||selected.length<1||selected.length>50||
        new Set(selected).size!==selected.length)throw new Error('请选择 1–50 个不同的本店商品。')
    const base={operation,productIds:selected.map(key)}
    if(operation==='CATEGORY')return {...base,categoryId:key(choice)}
    if(operation==='PRICE')return {...base,priceCents:price(choice)}
    return base
}
export const batchResult=(value:unknown)=>{const c=obj(value);return {count:numberOf(c.count),copies:array(c.copies,key)}}
const revision=(x:unknown)=>{const s=txt(x);return /^[0-9a-f]{64}$/.test(s)?s:bad()}
export const media=(value:unknown)=>{const o=obj(value);return {hasMore:bool(o.hasMore),items:array(o.items,x=>{
    const p=obj(x),mime=txt(p.mime);if(mime!=='image/jpeg'&&mime!=='image/png')return bad()
    return {mediaId:key(p.mediaId),label:txt(p.label),pinned:bool(p.pinned),mime,bytes:numberOf(p.bytes),revision:revision(p.revision),
        references:array(p.references,x=>{const p=obj(x);return {kind:txt(p.kind),refId:key(p.refId)}}),truncated:bool(p.truncated)}
})}}
export type Asset=ReturnType<typeof media>['items'][number]
export const archiveBody=(asset:Asset)=>{
    if(asset.truncated||asset.references.length)throw new Error('仍被引用的素材不能归档。')
    return {items:[{mediaId:key(asset.mediaId),revision:revision(asset.revision)}]}
}
export const replaceBody=(asset:Asset,target:Asset)=>{
    if(asset.truncated||!asset.references.length||asset.mediaId===target.mediaId)
        throw new Error('需选择有效的不同替换素材，并且源图必须有可替换的引用。')
    return {replacementId:key(target.mediaId),revision:revision(asset.revision)}
}
export const assetReceipt=(value:unknown)=>key(obj(value).mediaId)

export const players=(value:unknown)=>array(value,x=>{const p=obj(x);return {
    playerId:key(p.playerId),name:txt(p.name),game:txt(p.game),status:txt(p.status),levelId:level(p.levelId),
    duty:txt(p.duty),rankLabel:optional(p.rankLabel),hasProof:optionalKey(p.proofMediaId)!==null,canManage:p.canManage===true,
    canApproveApplication:p.canApproveApplication===true
}})
export type Player=ReturnType<typeof players>[number]
export const playerActions={
    PENDING:['APPROVE','REJECT'],APPROVED:['FREEZE','TERMINATE'],FROZEN:['UNFREEZE','TERMINATE']
} as const
export type PlayerAction=typeof playerActions[keyof typeof playerActions][number]
export const actionNames:Readonly<Record<PlayerAction,string>>={
    APPROVE:'批准入驻',REJECT:'拒绝入驻',FREEZE:'冻结达人',UNFREEZE:'解除冻结',TERMINATE:'办理退出'
}
export function allowedPlayerActions(p:Player):readonly PlayerAction[]{
    if(p.canManage!==true)return []
    if(p.status==='PENDING')return p.hasProof&&p.canApproveApplication===true?playerActions.PENDING:['REJECT']
    if(p.status==='APPROVED')return playerActions.APPROVED
    if(p.status==='FROZEN')return playerActions.FROZEN
    return []
}
export const playerTerms=(value:unknown)=>{const o=obj(value);return {
    hasMore:bool(o.hasMore),items:array(o.items,x=>{const p=obj(x);return {
        playerId:key(p.playerId),name:txt(p.name),levelId:level(p.levelId),shareBps:numberOf(p.shareBps),
        paidDepositCents:money(p.paidDepositCents),defaultDepositCents:money(p.defaultDepositCents),
        overrideDepositCents:nullableMoney(p.overrideDepositCents),requiredDepositCents:money(p.requiredDepositCents),
        grabsLastHour:numberOf(p.grabsLastHour)
    }})
}}
export const depositNo=(v:unknown)=>{const s=txt(v);return /^[A-Za-z0-9_-]{1,64}$/.test(s)?s:bad()}
export const deposits=(value:unknown)=>array(value,x=>{const p=obj(x);return {
    depositNo:depositNo(p.depositNo),playerId:key(p.playerId),amountCents:money(p.amountCents),canReview:p.canReview===true
}})
export const depositResult=(value:unknown)=>{const o=obj(value);return {status:txt(o.status)}}
export const mutationValue=(value:unknown)=>obj(value)

export const profileReviews=(value:unknown)=>array(value,x=>{const p=obj(x);return {
    playerId:key(p.playerId),revision:key(typeof p.revision==='number'?String(numberOf(p.revision)):p.revision),
    oldName:txt(p.oldName),name:txt(p.name),specialty:txt(p.specialty),bio:txt(p.bio),
    voiceSec:p.voiceSec==null?null:numberOf(p.voiceSec),createdAt:txt(p.createdAt)
}})
export type ProfileReview=ReturnType<typeof profileReviews>[number]
