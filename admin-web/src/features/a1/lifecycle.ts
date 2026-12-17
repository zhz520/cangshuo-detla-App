import {adminId,cents,cursor} from '../../core/decimal.ts'
import type {AdminPath} from '../../core/api.ts'
export interface Action {title:string;description:string;path:AdminPath;body:unknown;expect:string;club?:string}
interface MaintenanceDraft {enabled:boolean;message:string;recoveryAt:string}
export function maintenanceDraft(draft:MaintenanceDraft,now=Date.now()):MaintenanceDraft {
  const message=draft.message.replace(/\r\n/g,'\n').trim()
  if(!message||message.length>160||/[<>\u0000-\u0009\u000b-\u001f\u007f-\u009f\p{Cf}]/u.test(message))
    throw new Error('请输入符合长度要求的公开说明，不得含 HTML 或控制字符。')
  const recoveryAt=draft.recoveryAt.trim()
  if(recoveryAt){
    const instant=Date.parse(recoveryAt)
    if(!draft.enabled||!/^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$/.test(recoveryAt)||
       !Number.isFinite(instant)||instant<=now||new Date(instant).toISOString().replace('.000Z','Z')!==recoveryAt)
      throw new Error('启用维护时可填写未来的 UTC 时间，关闭维护时必须留空。')
  }
  return {enabled:draft.enabled,message,recoveryAt}
}
function invalid():never{throw new Error('平台返回内容不符合约定。')}
const object=(x:unknown)=>x&&typeof x==='object'&&!Array.isArray(x)?x as Record<string,unknown>:invalid()
const str=(x:unknown)=>typeof x==='string'?x:invalid()
const bool=(x:unknown)=>x===true||x===1||x==='1'?true:x===false||x===0||x==='0'?false:invalid()
const rev=(x:unknown)=>typeof x==='string'&&/^[a-f0-9]{64}$/.test(x)?x:invalid()
const count=(x:unknown)=>typeof x==='number'&&Number.isSafeInteger(x)?cursor(String(x)):cursor(x)
export const result=(expected:string,club?:string)=>(value:unknown)=>{
  const o=object(value)
  if(o.status!==expected||club&&club!==o.clubId)return invalid()
  return {status:expected,club:o.clubId==null?undefined:adminId(o.clubId)}
}
export function overview(x:unknown){
  const o=object(x),m=object(o.maintenance)
  return {
    asOf:str(o.asOf),activeClubs:count(o.activeClubs),clubs:count(o.clubs),users:count(o.users),orders:count(o.orders),
    gmv:cents(o.gmvCents),cash:cents(o.netCashCents),rebates:cents(o.netRebateCents),
    intake:count(o.intakeCount),runoff:count(o.runoffCount),referrals:count(o.referralCount),
    sessions:count(o.liveSessions),chats:count(o.openChats),push:str(o.pushAdapter),
    revision:rev(o.revision),current:{enabled:bool(m.enabled),message:str(m.message),recoveryAt:str(m.recoveryAt)}
  }
}
const evidenceStates=['UNCONFIGURED','PENDING','UNUSABLE','VERIFIED'] as const
export type EvidenceReadiness=typeof evidenceStates[number]
export function review(x:unknown){
  const o=object(x),verified=bool(o.verified)
  const readiness=(o.evidenceReadiness??(verified?'VERIFIED':'PENDING')) as EvidenceReadiness
  if(!evidenceStates.includes(readiness)||verified!==(readiness==='VERIFIED')
     ||!verified&&(o.transferClub!=null||o.screeningId!=null))return invalid()
  return {name:str(o.name),company:str(o.company),type:str(o.type),creditSuffix:str(o.creditSuffix),verified,evidenceReadiness:readiness,
    transferClub:o.transferClub==null?undefined:adminId(o.transferClub),revision:rev(o.revision),
    screeningId:o.screeningId==null?undefined:adminId(o.screeningId),myScreening:o.screeningId!=null&&bool(o.myScreening)}
}
export const evidenceReadinessNotice=(state:EvidenceReadiness)=>({
  UNCONFIGURED:'独立材料核验未配置，暂不能初审通过或终审。',
  PENDING:'仍在等待资质、签约或限时审查材料。',
  UNUSABLE:'当前材料无法用于审查，请等待可信来源重新提供。',
  VERIFIED:''
})[state]
export const image=(expected:string)=>(x:unknown)=>{
  const o=object(x)
  if(rev(o.revision)!==expected||typeof o.image!=='string'||!/^\/9j\/[0-9A-Za-z+/]+=*$/.test(o.image))return invalid()
  const bytes=Uint8Array.from(atob(o.image),c=>c.charCodeAt(0))
  if(bytes.length<4||bytes.length>1_400_000||bytes.at(-2)!==255||bytes.at(-1)!==217)return invalid()
  return new Blob([bytes],{type:'image/jpeg'})
}
export const profile=(club:string)=>(x:unknown)=>{
  const o=object(x)
  if(adminId(o.clubId)!==club)return invalid()
  return {id:club,name:str(o.name),profile:str(o.profile),owner:o.owner==null?'':str(o.owner),logo:o.logoId==null?'':String(adminId(o.logoId)),
    status:str(o.status),official:bool(o.official),closing:bool(o.closing),revision:rev(o.revision)}
}
export const settlement=(x:unknown)=>{
  const o=object(x)
  if(!Array.isArray(o.blockers)||!['ACTIVE','SETTLING'].includes(str(o.state)))return invalid()
  return {revision:rev(o.revision),state:str(o.state),blockers:o.blockers.map(str),rebate:count(o.expiringRebateCents),
    checkId:o.checkId==null?undefined:adminId(o.checkId),myCheck:o.checkId!=null&&bool(o.myCheck),platformPending:bool(o.platformPending),ownerRecorded:bool(o.ownerRecorded),newOrdersPaused:o.newOrdersPaused===true,ticketExpired:o.ticketExpired===true,effectiveWrites:bool(o.effectiveWrites)}
}
export const runoffQueueLabel=(source:string,status?:string|null)=>source==='OWNER'?'已有停单申请':
  status==='NEW_ORDERS_PAUSED'?'已停止新订单（未进入清偿）':status==='RESPONSE_PENDING_VERIFICATION'?'收到响应，待核验':
  status==='EXPIRED'?'工单超时，可重新登记':status==='DECLINED'?'店主已拒绝':'平台登记（待店主确认）'
export const hint=(e:unknown)=>e instanceof Error?e.message:'读取失败，请刷新。'
