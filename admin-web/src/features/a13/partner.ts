import {adminId,bps,cents,type AdminId} from '../../core/decimal.ts'

export function object(v:unknown):Record<string,unknown>{
  if(v===null||typeof v!=='object'||Array.isArray(v)) throw new TypeError('响应格式无效')
  return v as Record<string,unknown>
}
function exact(v:unknown,keys:readonly string[]):Record<string,unknown>{
  const d=object(v)
  if(Object.keys(d).length!==keys.length||!keys.every(k=>Object.hasOwn(d,k))) throw new TypeError('提案字段不符合约定')
  return d
}
export function text(v:unknown,max=128):string {
  if(typeof v!=='string'||!v.trim()||v.length>max||/[\u0000-\u001f]/.test(v))throw new TypeError('文本无效')
  return v
}
function boolean(v:unknown):boolean{
  if(v===true||v===1||v==='1')return true
  if(v===false||v===0||v==='0')return false
  throw new TypeError('状态无效')
}
function small(v:unknown,lower:number,upper:number):number{
  if(typeof v!=='number'||!Number.isInteger(v)||v<lower||v>upper)throw new TypeError('超出允许范围')
  return v
}
function formInteger(s:string,lower:number,upper:number):number{
  if(!/^(?:0|[1-9][0-9]{0,4})$/.test(s))throw new TypeError('需要规范整数')
  return small(Number(s),lower,upper)
}
function tag(v:unknown):string{
  const t=text(v,40)
  if(!/^[A-Z][A-Z0-9_]*$/.test(t))throw new TypeError('状态无效')
  return t
}
function timestamp(v:unknown):string|null{
  if(v===null)return null
  const t=text(v,40)
  const g=/^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2}):(\d{2})(?:\.\d{1,9})?(?:Z|[+-]\d{2}:\d{2})?$/.exec(t)
  if(!g||!Number.isFinite(Date.parse(t.replace(' ','T'))))throw new TypeError('时间格式无效')
  const year=Number(g[1]),mo=Number(g[2]),day=Number(g[3])
  const leap=year%4===0&&(year%100!==0||year%400===0)
  const last=[31,leap?29:28,31,30,31,30,31,31,30,31,30,31][mo-1]
  if(year<1||!last||day<1||day>last||Number(g[4])>23||Number(g[5])>59||Number(g[6])>59)throw new TypeError('时间格式无效')
  return t
}
function evidenceTime(v:unknown):string|null{
  try{return timestamp(v)}catch{return null}
}
function month(v:unknown):string{
  const t=text(v,7)
  if(!/^[0-9]{4}-(?:0[1-9]|1[0-2])$/.test(t))throw new TypeError('账期格式无效')
  return t
}
export interface Page<T>{page:number;hasMore:boolean;items:readonly T[]}
export function pageOf<T>(v:unknown,decode:(row:unknown)=>T):Page<T>{
  const d=object(v)
  if(typeof d.hasMore!=='boolean'||!Array.isArray(d.items)||d.items.length>30)throw new TypeError('分页数据无效')
  return {page:small(d.page,1,1000000),hasMore:d.hasMore,items:d.items.map(decode)}
}
export interface LevelTerms{code:string;name:string;shareBps:number;lifetime:boolean;months:number}
export interface Level extends LevelTerms{levelId:AdminId;enabled:boolean}
function readLevelMonths(v:unknown):number{
  // JDBC INT UNSIGNED is a Long, serialized as a canonical decimal by PlatformSession.
  return typeof v==='string'?formInteger(v,1,120):small(v,1,120)
}
export function readLevel(v:unknown):Level{
  const d=object(v)
  return {levelId:adminId(d.levelId),code:text(d.code,32),name:text(d.name,64),shareBps:bps(d.shareBps),
    lifetime:boolean(d.lifetime),months:readLevelMonths(d.months),enabled:boolean(d.enabled)}
}
export function levelTerms(v:unknown):LevelTerms{
  const d=exact(v,['code','name','shareBps','lifetime','months'])
  const code=text(d.code,32),name=text(d.name,64)
  if(!/^[A-Z][A-Z0-9_]{1,31}$/.test(code)||!/^[\p{L}\p{N}_ -]{1,64}$/u.test(name)||
      typeof d.lifetime!=='boolean')throw new TypeError('等级名称或代码不符合格式')
  return {code,name,shareBps:small(d.shareBps,1500,3300),lifetime:d.lifetime,months:small(d.months,1,120)}
}
export function makeLevel(code:string,name:string,share:string,lifetime:boolean,months:string):LevelTerms{
  return levelTerms({code,name,shareBps:formInteger(share,1500,3300),lifetime,months:formInteger(months,1,120)})
}
export interface Promoter{
  promoterId:AdminId;entityType:string;status:string;levelId:AdminId;customBps:number|null;
  customLifetime:boolean|null;effectiveBps:number;lifetime:boolean;adultVerified:boolean;signedContract:boolean;certified:boolean;promoCode:string|null;
}
export function maySetPolicy(p:Pick<Promoter,'status'|'adultVerified'|'signedContract'|'certified'>):boolean{
  return p.status==='ACTIVE'&&p.adultVerified&&p.signedContract&&p.certified
}
export function readPromoter(v:unknown):Promoter{
  const d=object(v)
  const out:Promoter={promoterId:adminId(d.promoterId),entityType:tag(d.entityType),status:tag(d.status),
    levelId:adminId(d.levelId),customBps:d.customBps===null?null:bps(d.customBps),customLifetime:d.customLifetime===null?null:boolean(d.customLifetime),
    effectiveBps:bps(d.effectiveBps),lifetime:boolean(d.lifetime),adultVerified:boolean(d.adultVerified),
    signedContract:boolean(d.signedContract),certified:boolean(d.certified),promoCode:null}
  if(maySetPolicy(out)&&d.promoCode!==null){
    const code=text(d.promoCode,32)
    if(/^[\p{L}\p{N}_-]{1,32}$/u.test(code))out.promoCode=code
  }
  return out
}
export interface PromoterTerms{levelId:AdminId;customBps:number|null;customLifetime:boolean|null}
export function promoterTerms(v:unknown):PromoterTerms{
  const d=exact(v,['levelId','customBps','customLifetime'])
  if(d.customLifetime!==null&&typeof d.customLifetime!=='boolean')throw new TypeError('覆盖开关无效')
  return {levelId:adminId(d.levelId),customBps:d.customBps===null?null:small(d.customBps,1500,3300),customLifetime:d.customLifetime}
}
export function makePromoter(level:unknown,share:string,lifetime:'inherit'|'yes'|'no'):PromoterTerms{
  if(!['inherit','yes','no'].includes(lifetime))throw new TypeError('覆盖开关无效')
  return promoterTerms({levelId:level,customBps:share===''?null:formInteger(share,1500,3300),
    customLifetime:lifetime==='inherit'?null:lifetime==='yes'})
}
export interface Proposal<T>{proposalId:AdminId;targetId:AdminId;createdAt:string|null;ownProposal:boolean;terms:T;state:string;decidedAt:string|null}
export function readProposal<T>(v:unknown,decode:(v:unknown)=>T):Proposal<T>{
  const d=object(v)
  return {proposalId:adminId(d.proposalId),targetId:adminId(d.targetId),createdAt:timestamp(d.createdAt),
    ownProposal:boolean(d.ownProposal),terms:decode(d.terms),state:tag(d.state),decidedAt:timestamp(d.decidedAt)}
}
export function receipt(v:unknown):Pick<Proposal<unknown>,'proposalId'|'targetId'|'state'>{
  const d=object(v),state=tag(d.state)
  if(!['PENDING','APPROVED','REJECTED'].includes(state))throw new TypeError('提案结果未确认')
  return {proposalId:adminId(d.proposalId),targetId:adminId(d.targetId),state}
}
export function canReview(granted:boolean,p:Pick<Proposal<unknown>,'ownProposal'|'state'>):boolean{
  return granted&&!p.ownProposal&&p.state==='PENDING'
}
export function ratio(n:number):string{
  bps(n)
  return String(Math.trunc(n/100))+'.'+String(n%100).padStart(2,'0')+'%'
}
export function stateName(s:string):string{
  return ({PENDING:'待复核',APPROVED:'已通过',REJECTED:'已驳回',EXPIRED:'已过期',ACTIVE:'启用',
    PENDING_AUDIT:'待认证',DISABLED:'停用',PENDING_INVOICE:'待发票审核',PENDING_TAX:'待税务审核',
    REVIEWED:'已初审，待核验',CONVERTED:'已转抵扣金',PAID:'账面已标记打款'} as Record<string,string>)[s]??s
}
interface PeriodKey{clubId:AdminId;promoterId:AdminId;period:string}
export interface SettlementMonth extends PeriodKey{
  earnedCents:string;refundCents:string;penaltyCents:string;releaseCents:string;netCents:string;
}
export interface Claim extends Omit<PeriodKey,'period'>{
  requestId:AdminId;period:string|null;kind:string;state:string;amountCents:string;taxCents:string;invoiceAttached:boolean;
  paymentRecordedAt:string|null;paymentEvidence:string|null;
}
function readMonth(v:unknown):SettlementMonth{
  const d=object(v)
  return {clubId:adminId(d.clubId),promoterId:adminId(d.promoterId),period:month(d.period),
    earnedCents:cents(d.earnedCents),refundCents:cents(d.refundCents),penaltyCents:cents(d.penaltyCents),
    releaseCents:cents(d.releaseCents),netCents:cents(d.netCents)}
}
export function readClaim(v:unknown):Claim{
  const d=object(v),amount=cents(d.amountCents),tax=cents(d.taxCents)
  const kind=tag(d.kind)
  if(!['REBATE','BANK_INVOICE','WITHHOLD'].includes(kind)||BigInt(amount)<=0n||BigInt(tax)<0n||
     BigInt(tax)>=BigInt(amount)||(kind!=='WITHHOLD'&&tax!=='0'))throw new TypeError('结算金额或类型无效')
  const p=d.paymentEvidence
  return {requestId:adminId(d.requestId),clubId:adminId(d.clubId),promoterId:adminId(d.promoterId),
    period:d.period===null?null:month(d.period),kind,state:tag(d.state),amountCents:amount,taxCents:tax,
    invoiceAttached:boolean(d.invoiceAttached),paymentRecordedAt:evidenceTime(d.paymentRecordedAt),
    paymentEvidence:typeof p==='string'&&/^(?!0{64}$)[a-f0-9]{64}$/.test(p)?p:null}
}
export function settlement(v:unknown):{months:Page<SettlementMonth>;claims:Page<Claim>}{
  const d=object(v)
  return {months:pageOf(d.months,readMonth),claims:pageOf(d.claims,readClaim)}
}
export function recorded(claim:Claim):boolean{
  return ['BANK_INVOICE','WITHHOLD'].includes(claim.kind)&&claim.state==='PAID'&&!!claim.paymentEvidence&&!!claim.paymentRecordedAt
}
export function handoff(claim:Claim,grants:{maker:boolean;checker:boolean}):'初审'|'独立复核'|null{
  if(!claim.period||recorded(claim))return null
  if(claim.kind==='BANK_INVOICE'&&!claim.invoiceAttached)return null
  if(grants.maker&&((claim.kind==='BANK_INVOICE'&&claim.state==='PENDING_INVOICE')||
      (['REBATE','WITHHOLD'].includes(claim.kind)&&claim.state==='PENDING_TAX')))return '初审'
  if(grants.checker&&claim.state==='REVIEWED')return '独立复核'
  return null
}
