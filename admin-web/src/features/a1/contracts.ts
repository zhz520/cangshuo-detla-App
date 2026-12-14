type Obj=Record<string,unknown>
export type Area='A1'|'A3-B'
export const topology={
    A1:{read:'/ops/dashboard',stage:'/ops/maintenance',review:'/ops/A1/review',target:'MAINTENANCE'},
    'A3-B':{read:'/ops/demo',stage:'/ops/demo',review:'/ops/A3-B/review',target:'DEMO'}
} as const
const fail=():never=>{throw new Error('服务端返回的数据与控制台契约不符。')}
const object=(a:unknown):Obj=>a&&typeof a==='object'&&!Array.isArray(a)?a as Obj:fail()
const text=(a:unknown):string=>typeof a==='string'?a:fail()
const bool=(a:unknown):boolean=>a===true||a===1?true:a===false||a===0?false:fail()
const list=<T>(a:unknown,read:(v:unknown)=>T):T[]=>Array.isArray(a)?a.map(read):fail()
const decimal=(value:unknown,signed=false):string=>{
    const s=text(value)
    if(!(signed?/^(?:0|-?[1-9][0-9]{0,18})$/:/^(?:0|[1-9][0-9]{0,18})$/).test(s))return fail()
    const v=BigInt(s)
    return v>=-9223372036854775808n&&v<=9223372036854775807n?s:fail()
}
const whole=(x:unknown)=>typeof x==='number'&&Number.isSafeInteger(x)&&x>=0?decimal(String(x)):decimal(x)
const id=(x:unknown)=>{const s=decimal(x);return s==='0'?fail():s}
const digest=(x:unknown)=>{const s=text(x);return /^[a-f0-9]{64}$/.test(s)?s:fail()}
function rev(x:unknown){
    const v=BigInt(whole(x))
    if(v>2147483647n)return fail()
    return Number(v)
}
function publicText(value:string,limit:number,empty=false){
    const text=value.replace(/\r\n/g,'\n').trim()
    if((!text&&!empty)||text.length>limit||/[<>\u0000-\u0009\u000b-\u001f\u007f-\u009f\p{Cf}]/u.test(text))
        throw new Error('请输入符合长度要求的公开说明，不得含 HTML 或控制字符。')
    return text
}
export type Maintenance={enabled:boolean;message:string;recoveryAt:string}
export type Demo={name:string;hours:string;notice:string;priceListId?:string;clearPriceList?:boolean}
export type Value=Maintenance|Demo
const maintenance=(x:unknown):Maintenance=>{const o=object(x);return {enabled:bool(o.enabled),message:text(o.message),recoveryAt:text(o.recoveryAt)}}
const demo=(x:unknown):Demo=>{const o=object(x);return {
    name:text(o.name),hours:text(o.hours),notice:text(o.notice),
    ...(o.priceListId!=null?{priceListId:id(whole(o.priceListId))}:{}),
    ...(o.clearPriceList!=null?{clearPriceList:bool(o.clearPriceList)}:{})
}}
export const maintenanceDraft=(draft:Maintenance,now=Date.now()):Maintenance=>{
    const message=publicText(draft.message,160)
    const recoveryAt=draft.recoveryAt.trim()
    if(recoveryAt){
        const instant=Date.parse(recoveryAt)
        if(!draft.enabled||!/^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$/.test(recoveryAt)||
            !Number.isFinite(instant)||instant<=now||new Date(instant).toISOString().replace('.000Z','Z')!==recoveryAt)
            throw new Error('启用维护时，可填未来的 UTC 时间（例如 2026-12-15T02:00:00Z），关闭维护时必须留空。')
    }
    return {enabled:draft.enabled,message,recoveryAt}
}
export const demoDraft=(value:Demo,eligible:readonly string[],mode:'keep'|'replace'|'clear'):Demo=>{
    const result:Demo={name:publicText(value.name,64),hours:publicText(value.hours,100),notice:publicText(value.notice,500,true)}
    if(mode==='replace'){
        const item=id(value.priceListId)
        if(!eligible.includes(item))throw new Error('仅可使用列表中已登记的官方经营素材。')
        result.priceListId=item
    }
    if(mode==='clear')result.clearPriceList=true
    return result
}
function board<T extends Value>(o:Obj,readValue:(data:unknown)=>T,target:string){
    const active=list(o.active,x=>{const p=object(x);if(p.target!==target)return fail()
        return {target,revision:rev(p.revision),value:readValue(p.value),decidedAt:text(p.decidedAt)}
    })
    const pending=list(o.pending,x=>{const p=object(x);if(p.target!==target)return fail()
        return {id:id(p.id),target,revision:rev(p.revision),value:readValue(p.value),mine:bool(p.mine),
            approveIntent:digest(p.approveIntent),rejectIntent:digest(p.rejectIntent),createdAt:text(p.createdAt)}
    })
    return {active,pending}
}
export type Pending=ReturnType<typeof board>['pending'][number]
export const readDashboard=(x:unknown)=>{
    const o=object(x)
    return {area:'A1' as const,...board(o,maintenance,'MAINTENANCE'),
        asOf:text(o.asOf),activeClubs:whole(o.activeClubs),liveSessions:whole(o.liveSessions),openChats:whole(o.openChats),
        gmvCents:decimal(o.gmvCents),netCashCents:decimal(o.netCashCents,true),netRebateCents:decimal(o.netRebateCents,true),
        current:maintenance(o.maintenance),database:text(o.database),pushAdapter:text(o.pushAdapter),
        imHealth:text(o.imHealth),hourlyBackup:text(o.hourlyBackup),heapUsedBytes:whole(o.heapUsedBytes),heapMaxBytes:whole(o.heapMaxBytes),
        pushLastHour:list(o.pushLastHour,x=>{const q=object(x);return {state:text(q.state),total:whole(q.total)}}),
        labReadback:list(o.labReadback,x=>{const q=object(x);return {throughHour:text(q.throughHour),verifiedHours:whole(q.verifiedHours),
            result:text(q.result),stale:bool(q.stale)}})
    }
}
export const readDemo=(x:unknown)=>{
    const o=object(x),store=object(o.storefront)
    return {area:'A3-B' as const,...board(o,demo,'DEMO'),current:demo(store),hasPriceList:store.hasPriceList==="0"?false:store.hasPriceList==="1"?true:bool(store.hasPriceList),
        products:list(o.products,x=>{const q=object(x);return {productId:id(q.productId),title:text(q.title),onSale:bool(q.onSale)}}),
        support:list(o.support,x=>{const q=object(x);return {staffId:id(q.staffId),duty:text(q.duty)}}),
        images:list(o.images,x=>{const q=object(x);const mime=text(q.mime);if(mime!=='image/png'&&mime!=='image/jpeg')return fail()
            return {mediaId:id(q.mediaId),mime}})
    }
}
export const previewResult=(a:unknown)=>{
    const v=object(a);return v.state==='PREVIEW'?{intent:digest(v.intent),revision:rev(v.revision)}:fail()
}
export const changeResult=(expect:'PENDING'|'ACTIVE'|'REJECTED')=>(a:unknown)=>{
    const v=object(a);return v.state===expect?{state:expect,id:id(v.id),revision:rev(v.revision)}:fail()
}
export function voteOf(p:Pending,accept:boolean,canApprove:boolean){
    if(!canApprove||p.mine)throw new Error('必须由与提案人独立的审核员复核。')
    return {id:id(p.id),accept,intent:digest(accept?p.approveIntent:p.rejectIntent)}
}
export const revisionOf=(rows:readonly {revision:number}[])=>rows.reduce((n,row)=>Math.max(n,row.revision),0)
export function explain(value:Value):readonly string[]{
    if('enabled' in value)return [value.enabled?'启用系统维护':'结束系统维护','公开公告：'+value.message,
        '预计恢复（UTC）：'+(value.recoveryAt||'未填写')]
    return ['官方体验名称：'+value.name,'营业时间：'+value.hours,'公告：'+(value.notice||'无'),
        '价目图：'+(value.priceListId?'更换为 '+value.priceListId:value.clearPriceList?'清空':'保持不变')]
}
