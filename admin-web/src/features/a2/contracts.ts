type O=Record<string,unknown>
const bad=():never=>{throw new Error('平台记录未符合已知契约。')}
const obj=(v:unknown):O=>v!==null&&typeof v==='object'&&!Array.isArray(v)?v as O:bad()
const text=(v:unknown):string=>typeof v==='string'?v:bad()
const opt=(v:unknown):string|null=>v==null?null:text(v)
export const id=(v:unknown):string=>{const s=text(v); return /^[1-9][0-9]{0,18}$/.test(s)&&BigInt(s)<=9223372036854775807n?s:bad()}
const optId=(v:unknown)=>v==null?null:id(v)
const flag=(v:unknown):boolean=>v===true||v===1?true:v===false||v===0?false:bad()
const maybeFlag=(v:unknown)=>v==null?null:flag(v)
const evidence=(status:unknown,at:unknown)=>({status:opt(status),at:opt(at)})
const intakeStates=['PENDING_IDENTITY','PENDING_MANDATE','PENDING_SERVICE','PENDING_REVIEW','OPENED','REJECTED','WITHDRAWN','EXPIRED'] as const
const intakeState=(v:unknown)=>{
    const state=v==='PENDING_FINAL'?'PENDING_REVIEW':text(v) as typeof intakeStates[number]
    return intakeStates.includes(state)?state:bad()
}
const webScreening=(v:unknown)=>v==null||v==='NONE'?'NONE' as const:v==='RECORDED'?'RECORDED' as const:bad()
const p=(value:unknown)=>{
    if(typeof value!=='number'||!Number.isSafeInteger(value)||value<1||value>1_000_000)return bad()
    return value
}
function page<T>(v:unknown,decode:(v:unknown)=>T){
    const o=obj(v)
    return {page:p(o.page),hasMore:flag(o.hasMore),items:Array.isArray(o.items)?o.items.map(decode):bad()}
}
export const intakes=(v:unknown)=>page(v,x=>{const o=obj(x);return {
    applicationId:id(o.applicationId),submittedAt:text(o.submittedAt),expiresAt:text(o.expiresAt),
    delegated:flag(o.delegated),state:intakeState(o.state),webScreening:webScreening(o.webScreening),
    license:evidence(o.licenseStatus,o.licenseAt),mandate:evidence(o.mandateStatus,o.mandateAt),
    service:evidence(o.serviceStatus,o.serviceAt)
}})
export type Intake=ReturnType<typeof intakes>['items'][number]
export const clubs=(v:unknown)=>page(v,x=>{const o=obj(x);return {
    clubId:id(o.clubId),clubName:text(o.clubName),status:text(o.status),officialDemo:flag(o.officialDemo),
    paymentEnabled:flag(o.paymentEnabled),channel:text(o.channel),onboarding:opt(o.onboarding),
    lastInspection:opt(o.lastInspection),validUntil:opt(o.validUntil),circuitBroken:maybeFlag(o.circuitBroken),
    activeVersion:optId(o.activeVersion),closingSince:opt(o.closingSince)
}})
export type Club=ReturnType<typeof clubs>['items'][number]
export const paymentVersions=(v:unknown)=>page(v,x=>{const o=obj(x),mask=text(o.maskedReceiver);return {
    version:id(o.version),channel:text(o.channel),state:text(o.state),verified:flag(o.verified),
    // Show at most the tail of the server-redacted receiver; never retain a raw identifier.
    maskedReceiver:/^\*{4}[A-Za-z0-9._-]{1,4}$/.test(mask)?mask:null,ownDraft:flag(o.ownDraft),reviewed:flag(o.reviewed)
}})
export const closures=(v:unknown)=>page(v,x=>{const o=obj(x);return {
    clubId:id(o.clubId),name:text(o.clubName),status:text(o.status),requestedAt:text(o.requestedAt),
    checkedAt:opt(o.checkedAt),closedAt:opt(o.closedAt),source:text(o.source),
    platformActor:optId(o.platformActor),platformRequestedAt:opt(o.platformRequestedAt),
    platformStatus:opt(o.platformStatus)
}})
const referralStates=['OPEN','REFERRED','DECLINED'] as const
type ReferralState=typeof referralStates[number]
const state=(v:unknown)=>{const s=text(v) as ReferralState;return referralStates.includes(s)?s:bad()}
export const referrals=(v:unknown)=>page(v,x=>{const o=obj(x);return {
    clubId:id(o.clubId),requestId:id(o.requestId),category:text(o.category),reasonCode:text(o.reasonCode),
    status:state(o.status),openedAt:text(o.openedAt),handledAt:opt(o.handledAt)
}})
export type Referral=ReturnType<typeof referrals>['items'][number]
export type ReceiptChoice='REFERRED'|'DECLINED'
export function receiptFor(row:Referral,outcome:ReceiptChoice,canWrite:boolean){
    if(!canWrite||row.status!=='OPEN'||(outcome!=='REFERRED'&&outcome!=='DECLINED'))throw new Error('仅授权经办可登记当前待处理的转介。')
    const clubId=id(row.clubId),requestId=id(row.requestId)
    return {path:`/ops/lifecycle/clubs/${clubId}/referrals/${requestId}` as const,body:{outcome}}
}
export const receipt=(expected:{clubId:string;requestId:string;outcome:ReceiptChoice})=>(v:unknown)=>{
    const o=obj(v)
    if(o.clubId!==expected.clubId||o.requestId!==expected.requestId||o.status!==expected.outcome)return bad()
    return {clubId:id(o.clubId),requestId:id(o.requestId),status:expected.outcome}
}
export const timestamp=(v:string|null|undefined)=>{
    if(!v)return '未记录'
    return v.replace('T',' ').replace(/Z$/,'')+' UTC'
}
export const display=(value:string|null)=>{
    const labels:Readonly<Record<string,string>>={
        PENDING_IDENTITY:'待主体核验',PENDING_MANDATE:'待授权委托',PENDING_SERVICE:'待服务签约',PENDING_REVIEW:'待审查',PENDING_FINAL:'已提交复核',
        OPENED:'已开店',REJECTED:'已驳回',WITHDRAWN:'已撤回',EXPIRED:'已过期',ACTIVE:'当前有效',INACTIVE:'未启用',CLOSED:'已关闭',
        FROZEN:'已冻结',SUSPENDED:'已暂停',RETIRED:'已退役（保留旧单链）',DRAFT:'申请记录（复核结论见上方）',HEALTHY:'记录为正常（非实收证明）',NO_PROOF:'缺独立证据',
        NO_ACTIVE_CONFIGURATION:'无有效配置',OFF:'关闭',DISABLED:'未授权',CHECK_PENDING:'待下一次检查',STALE_PROOF:'证据过期或过旧',
        BELOW_FEE:'授权不足',INVALID_PROOF:'证据无效',INVALID_RATE:'比例无效',NEED_NEW_PROOF:'需重新获取证据',SETTLING:'清偿中',
        WECHAT_ISV_PS:'微信服务商分账',OPEN:'待登记回执',REFERRED:'已登记转介',DECLINED:'已登记不转介',PENDING_OWNER:'待店主确认',
        SUBJECT:'主体变更',SETTLEMENT:'结算信息变更',AUTHORIZATION:'授权变更',REGISTRATION_CHANGED:'登记信息变动',
        BANK_CHANGED:'结算资料变动',GRANT_EXPIRING:'分账授权临近失效',VERIFIED:'核验通过',SIGNED:'签署证明已验',PASSED:'通过'
    }
    return value?(Object.hasOwn(labels,value)?labels[value]:value):'未观测'
}
export function intakeQueueLabel(x:Intake){
    return x.state.startsWith('PENDING_')&&x.webScreening==='RECORDED'
        ?'初审已登记（需核对当前材料）':display(x.state)
}
