import {adminId,bps,cents,cursor,formatCents} from '../../core/decimal.ts'

function bad():never { throw new TypeError('不符合财务响应契约') }
export function record(x:unknown):Record<string,unknown> {
  if (!x || typeof x!=='object' || Array.isArray(x)) return bad()
  return x as Record<string,unknown>
}
function list<T>(x:unknown, decode:(row:unknown)=>T,max=30):T[] {
  if (!Array.isArray(x) || x.length>max) return bad()
  return x.map(decode)
}
export function text(x:unknown):string {
  if(typeof x!=='string'||!x.trim()||x.length>400||/[\x00-\x1f\x7f]/.test(x)) return bad()
  return x
}
function timestamp(x:unknown):string {
  if(typeof x==='number' && Number.isSafeInteger(x) && x>=0 && x<8640000000000000)
    return new Date(x).toISOString()
  return text(x)
}
function flag(x:unknown):boolean {
  if(x===true || x===1 || x==='1') return true
  if(x===false || x===0 || x==='0') return false
  return bad()
}
function integer(x:unknown,min:number,max:number):number {
  if(typeof x!=='number'||!Number.isSafeInteger(x)||x<min||x>max) return bad()
  return x
}
function count(x:unknown):string {
  return cursor(typeof x==='number'?String(integer(x,0,Number.MAX_SAFE_INTEGER)):x)
}
function nullable<T>(x:unknown,decode:(v:unknown)=>T):T|null { return x===null?null:decode(x) }
export type Page<T>={page:number;hasMore:boolean;items:T[]}
function page<T>(x:unknown,decode:(row:Record<string,unknown>)=>T):Page<T> {
  const r=record(x)
  return {page:integer(r.page,1,1_000_000),hasMore:flag(r.hasMore),items:list(r.items,v=>decode(record(v)))}
}
function oneOf<const T extends readonly string[]>(x:unknown,allowed:T):T[number] {
  return typeof x==='string'&&allowed.includes(x)?x:bad()
}
export function decodeFees(x:unknown) {
  const r=record(x)
  return {...page(r,v=>({
    clubId:adminId(v.clubId),clubName:text(v.clubName),customBps:nullable(v.customBps,bps),
    paymentEnabled:flag(v.paymentEnabled),ceilingBps:nullable(v.ceilingBps,bps),
    inspectedAt:nullable(v.inspectedAt,timestamp),lastInspection:nullable(v.lastInspection,text),
    circuitBroken:nullable(v.circuitBroken,flag),validUntil:nullable(v.validUntil,timestamp),
    lastAuthorized:nullable(v.lastAuthorized,flag),agingAlerts:count(v.agingAlerts),
  })),defaultBps:nullable(r.defaultBps,bps)}
}
const states=['PENDING','APPROVED','REJECTED','EXPIRED'] as const
const invoiceStates=['OFFLINE_DOCUMENT_REGISTERED','PENDING','PENDING_FINAL','REJECTED','AWAITING_TAX_PROVIDER'] as const
const invoiceQueueStates=['PENDING','REJECTED','EXPIRED','AWAITING_TAX_PROVIDER'] as const
const invoiceProposalStates=[...states,'AWAITING_TAX_PROVIDER'] as const
const proposalBase=(r:Record<string,unknown>)=>({
  proposalId:adminId(r.proposalId),createdAt:timestamp(r.createdAt),ownProposal:flag(r.ownProposal),
  decidedAt:nullable(r.decidedAt,timestamp),
})
export function decodeFeeProposals(x:unknown) {
  return page(x,r=>{
    const targetId=cursor(r.targetId),feeBps=nullable(record(r.terms).feeBps,bps)
    if(targetId==='0'&&feeBps===null) return bad()
    return {...proposalBase(r),targetId,state:oneOf(r.state,states),feeBps}
  })
}
export function decodeInvoiceProposals(x:unknown) {
  return page(x,r=>{
    if(record(r.terms).discountReviewed!==true) return bad()
    return {...proposalBase(r),targetId:adminId(r.targetId),state:oneOf(r.state,invoiceQueueStates)}
  })
}
export function decodeInvoices(x:unknown) {
  return page(x,r=>{
    const period=text(r.period)
    if(!/^[0-9]{4}-(0[1-9]|1[0-2])$/.test(period)) return bad()
    const grossCents=cents(r.grossCents),discountCents=cents(r.discountCents),amountCents=cents(r.amountCents)
    if(BigInt(discountCents)<0n||BigInt(amountCents)<=0n||BigInt(grossCents)-BigInt(discountCents)!==BigInt(amountCents)) return bad()
    return {requestId:adminId(r.requestId),clubId:adminId(r.clubId),period,grossCents,discountCents,amountCents,
      submittedAt:timestamp(r.submittedAt),state:oneOf(r.state,invoiceStates)}
  })
}
export function decodeReceipt(x:unknown) {
  const r=record(x)
  return {proposalId:adminId(r.proposalId),targetId:cursor(r.targetId),state:oneOf(r.state,invoiceProposalStates)}
}
export type Receipt=ReturnType<typeof decodeReceipt>
export function expectedReceipt(targetId:string,state:Receipt['state'],proposal?:string) {
  return (x:unknown):Receipt=>{
    const result=decodeReceipt(x)
    if(result.targetId!==targetId || result.state!==state || (proposal!==undefined&&result.proposalId!==proposal)) return bad()
    return result
  }
}
export function mayReview(row:{ownProposal:boolean;state:string},mayApprove:boolean):boolean {
  return mayApprove && !row.ownProposal && row.state==='PENDING'
}
export function feeTarget(x:string):string { return cursor(x.trim()) }
export function feeInput(value:string,target:string,inherited:boolean):number|null {
  if(inherited) return target==='0'?bad():null
  if(!/^(?:0|[1-9][0-9]{0,4})$/.test(value.trim())) return bad()
  return bps(Number(value.trim()))
}
export function feeLabel(value:number|null):string { return value===null?'未提供':value+' bps' }
export function money(value:string|null):string { return value===null?'未取得':'¥ '+formatCents(value) }
export function stateLabel(value:string):string {
  return ({PENDING:'待复核',APPROVED:'已复核通过',REJECTED:'已驳回',EXPIRED:'已过期',
    OFFLINE_DOCUMENT_REGISTERED:'线下凭证已登记',PENDING_FINAL:'待异人复核',AWAITING_TAX_PROVIDER:'待税务服务 · 未开票'} as Record<string,string>)[value]??'未知状态'
}

export function dateText(x:unknown):string {
  const v=text(x)
  if(!/^[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(v)|| v<'2000-01-01') return bad()
  const n=Date.parse(v+'T00:00:00Z')
  return Number.isNaN(n)||new Date(n).toISOString().slice(0,10)!==v?bad():v
}
const outcomes=['PASS','FAIL','NOT_VERIFIABLE'] as const
export type Outcome=typeof outcomes[number]
const checkFields=(r:Record<string,unknown>)=>({
  checkNo:integer(r.checkNo,1,9),result:oneOf(r.result,outcomes),anomalies:count(r.anomalies),reason:text(r.reason),
})
export function checkGrade(result:Outcome,checks:readonly {checkNo:number;result:Outcome;anomalies:string}[]):Outcome {
  if(result==='FAIL'||checks.some(c=>c.result==='FAIL')) return 'FAIL'
  const distinct=new Set(checks.map(c=>c.checkNo))
  return result==='PASS' && checks.length===9 && distinct.size===9 &&
    checks.every(c=>Number.isInteger(c.checkNo)&&c.checkNo>=1&&c.checkNo<=9&&c.result==='PASS'&&c.anomalies==='0')
    ?'PASS':'NOT_VERIFIABLE'
}
export function decodeChecks(x:unknown) {
  const r=record(x),a=record(r.audit)
  const checks=list(a.checks,v=>checkFields(record(v)),32),result=oneOf(a.result,outcomes)
  const bills=list(r.bills,value=>{
    const b=record(value)
    return {version:adminId(b.version),trades:count(b.trades),splits:count(b.splits),recordedAt:timestamp(b.recordedAt)}
  },1000)
  const serverGrade=checkGrade(result,checks),grade=serverGrade==='PASS'&&!bills.length?'NOT_VERIFIABLE':serverGrade
  return {clubId:adminId(r.clubId),businessDay:dateText(r.businessDay),bills, audit:{checkedAt:timestamp(a.checkedAt),result,grade,checks,
    pendingActions:count(a.pendingActions),overdueOrders:count(a.overdueOrders),
    promoEarnedCents:cents(a.promoEarnedCents),promoPenaltyCents:cents(a.promoPenaltyCents),promoNetCents:cents(a.promoNetCents),
    promoFrozenCents:cents(a.promoFrozenCents),promoPaidCents:cents(a.promoPaidCents),
    promoRecoveryCents:cents(a.promoRecoveryCents),promoAvailableCents:cents(a.promoAvailableCents)}}
}
export function decodeLedger(x:unknown) {
  const r=record(x)
  return {businessDay:dateText(r.businessDay),postings:page(r.postings,v=>({
    actionId:adminId(v.actionId),leg:text(v.leg),
    account:oneOf(v.account,['WX_FUNDS','WX_PAYABLE','WX_COMMISSION','WX_RELEASED','WX_RELEASE_CONTROL','OTHER']),
    seq:adminId(v.seq),deltaCents:cents(v.deltaCents),beforeCents:cents(v.beforeCents),
    afterCents:cents(v.afterCents),postedAt:timestamp(v.postedAt),
  })),rebates:page(r.rebates,v=>({seq:adminId(v.seq),kind:text(v.kind),
    availableCents:cents(v.availableCents),reservedCents:cents(v.reservedCents),postedAt:timestamp(v.postedAt)}))}
}
export function decodeExceptions(x:unknown) {
  const r=record(x)
  return {cases:page(r.cases,v=>({
    actionId:adminId(v.actionId),businessDay:dateText(v.businessDay),finding:text(v.finding),
    postedCents:nullable(v.postedCents,cents),businessCents:nullable(v.businessCents,cents),billCents:nullable(v.billCents,cents),
    redId:nullable(v.redId,adminId),blueId:nullable(v.blueId,adminId),correctionDay:nullable(v.correctionDay,dateText),proposed:flag(v.proposed),
  })),alerts:page(r.alerts,v=>({...checkFields(v),businessDay:dateText(v.businessDay),observedAt:timestamp(v.observedAt)}))}
}
