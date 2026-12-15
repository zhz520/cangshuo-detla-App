import {adminId,formatCents} from '../../core/decimal.ts'
import type {AdminPath} from '../../core/api.ts'
import {amount} from './catalog.ts'

export const modules={talents:'达人档案',users:'平台用户',orders:'订单进度',reviews:'评价审核',complaints:'投诉处理'}
export type Module=keyof typeof modules
export const actions={
  SAVE:'保存档案',PUBLISH:'上架 / 解冻',OFFLINE:'下架',FREEZE:'冻结',ARCHIVE:'归档删除',APPROVE:'审核通过',REJECT:'驳回',
  NOTE:'修改备注',PAUSE:'停用',BAN:'封禁',RESTORE:'恢复',CLAIM:'介入',RELEASE:'转回商家',CLOSE:'非资金结案',HIDE:'下架',
} as const
export type Action=keyof typeof actions
export const reasons={VERIFIED:'资料已核验',SECURITY:'安全风险',INAPPROPRIATE:'违规内容',SERVICE:'服务争议',
  RESOLVED:'已妥善解决',NEED_MERCHANT:'需商家后续处理',CORRECTION:'更正资料'}
const statuses:Record<string,string>={
  ACTIVE:'正常',PLAT_BANNED:'平台封禁',PLAT_PAUSED:'平台停用',OPEN:'待处理',CLOSED:'已结案',APPEALED:'已申诉',
  UNPUBLISHED:'未公开',HIDDEN:'已下架',VISIBLE:'待复核',APPROVED:'已通过',REJECTED:'已驳回',PENDING:'申请待审',
  FROZEN:'已冻结',OFFLINE:'未上架',PUBLISHED:'已上架',WAIT_PAY:'待支付',WAIT_GRAB:'待接单',SERVING:'进行中',
  WAIT_ACCEPT:'待验收',WAIT_CONFIRM:'待确认',COMPLETED:'已完成',CANCELLED:'已取消',REFUNDED:'已退款',
  ADULT_VERIFIED:'已核验成年',MINOR:'未成年',UNKNOWN:'尚未核验',
}
export const statusText=(s:string)=>statuses[s]||s
export function route(kind:Module,club:string,id=''):AdminPath{
  const scope=kind==='users'||(kind==='orders'&&!club)?'':adminId(club)+'/'
  if(id&&kind!=='users'&&!(kind==='orders'&&scope))throw new Error('需要精确的目标店铺。')
  return `/ops/catalog/${scope}${kind}${id?'/'+adminId(id):''}`
}
function check(v:unknown,msg='无法确认当前记录。'):asserts v{if(!v)throw new Error(msg)}
function object(v:unknown){check(v&&!Array.isArray(v)&&typeof v==='object');return v as Record<string,unknown>}
function arr(v:unknown){check(Array.isArray(v));return v as unknown[]}
function text(v:unknown){if(v==null)return '';check(typeof v==='string');return v}
function flag(v:unknown){return v===true||v==='1'||v===1}
function size(v:unknown){if(v==null)return 0;const n=Number(v);check(Number.isSafeInteger(n)&&n>=0);return n}
function money(v:unknown){return v==null?'':formatCents(text(v))}
function decode(value:unknown,kind:Module,club:string,lookup=false){
  const r=object(value)
  const id=adminId(r.id),version=text(r.version)
  if(!lookup&&kind!=='orders'&&!(kind==='users'&&!r.version))check(/^[a-f0-9]{64}$/.test(version))
  const target=r.clubId==null?club:adminId(r.clubId)
  if(club)check(target===club)
  if(kind==='orders')check(target)
  if(!lookup)check(text(r.status))
  return {id,version,status:text(r.status),profileId:r.profileId?adminId(r.profileId):'',clubId:target,
    name:text(r.name),game:text(r.game),groupName:text(r.groupName),title:text(r.title),specialty:text(r.specialty),bio:text(r.bio),
    available:flag(r.available),hasAvatar:flag(r.hasAvatar),hasCover:flag(r.hasCover),hasVoice:flag(r.hasVoice),albumCount:size(r.albumCount),
    price:money(r.priceCents),level:size(r.levelId),held:flag(r.held),shortId:text(r.shortId),age:text(r.age),
    note:text(r.note),hasNote:flag(r.hasNote),phone:text(r.phone),clubs:size(r.clubs),
    memberships:arr(r.memberships??[]).map(v=>{const b=object(v);return {club:text(b.club),nickname:text(b.nickname),clubId:adminId(b.clubId)}}),
    shop:text(r.shop),ref:text(r.ref),demo:flag(r.demo),amount:money(r.amountCents),pending:money(r.pendingCents),returned:money(r.returnedCents),
    createdAt:text(r.createdAt),paidAt:text(r.paidAt),complaint:r.complaint?text(object(r.complaint).state):'',
    progress:arr(r.progress??[]).map(v=>{const p=object(v);return {time:text(p.createdAt),type:text(p.type)}}),
    stars:size(r.stars),text:text(r.textValue),claimed:flag(r.claimed),hasEvidence:flag(r.hasEvidence)}
}
export type Entry=ReturnType<typeof decode>
export function decodePage(kind:Module,club:string,page:number,lookup=false){
  return (v:unknown)=>{
    const r=object(v);check(r.page===page&&r.clubId===(club||'0')&&typeof r.more==='boolean')
    const rows=arr(r.items).map(item=>decode(item,kind,club,lookup))
    check(rows.length<=20);return {rows,more:r.more}
  }
}
export function decodeOne(kind:Module,club:string,id:string){
  return (v:unknown)=>{const r=decode(v,kind,club);check(r.id===id);return r}
}
export function decisions(kind:Module,r:Entry):Action[]{
  switch(kind){
    case 'users':
      if(r.status==='ACTIVE')return ['NOTE','PAUSE','BAN']
      if(r.status==='PLAT_PAUSED')return ['NOTE','BAN','RESTORE']
      return r.status==='PLAT_BANNED'?['NOTE','RESTORE']:['NOTE']
    case 'complaints':return r.status==='CLOSED'?[]:r.claimed?['CLOSE','RELEASE']:['CLAIM']
    case 'reviews':return r.status==='VISIBLE'?['APPROVE','HIDE']:r.status==='APPROVED'?['HIDE']:r.status==='HIDDEN'?['RESTORE']:[]
    case 'talents':
      if(r.clubId==='1')return r.status==='PUBLISHED'?['SAVE','OFFLINE','FREEZE','ARCHIVE']:['SAVE','PUBLISH','ARCHIVE']
      if(r.status==='PENDING')return ['APPROVE','REJECT']
      if(r.status==='APPROVED')return ['SAVE','FREEZE','ARCHIVE']
      if(r.status==='FROZEN')return r.held?['SAVE','PUBLISH','ARCHIVE']:['SAVE','ARCHIVE']
      return []
    default:return []
  }
}
export function defaultCard(item?:Entry){
  return {name:item?.name||'',game:item?.game||'',groupName:item?.groupName||'',title:item?.title||'',
    specialty:item?.specialty||'',bio:item?.bio||'',available:!!item?.available,price:item?.price||'',level:item?.level??0,
    avatarId:'',coverId:'',voiceId:'',clearVoice:false,replaceAlbum:false,album:[] as string[],photo:''}
}
export function cardValue(f:ReturnType<typeof defaultCard>,club:string,action:Action,creating:boolean){
  check(!creating||(club==='1'&&action==='SAVE'),'私域只能审核已有达人申请。')
  if(action!=='SAVE')return {action,...(action==='PUBLISH'&&club==='1'?{available:f.available}:{})}
  check(f.name.trim()&&f.game.trim()&&(!creating||f.avatarId),'请填写姓名、游戏并核对头像。')
  check(!(f.clearVoice&&f.voiceId),'移除与替换语音无法同时提交。')
  if(f.replaceAlbum)check(f.album.length<=9&&new Set(f.album).size===f.album.length&&!f.photo,'请确认相册所选图片均已加入、无重复。')
  return {action,name:f.name.trim(),game:f.game.trim(),title:f.title.trim(),bio:f.bio.trim(),specialty:f.specialty.trim(),
    ...(club==='1'?{groupName:f.groupName.trim(),available:f.available,coverId:f.coverId?adminId(f.coverId):null}:
      {priceCents:amount(f.price),level:size(f.level)}),avatarId:f.avatarId?adminId(f.avatarId):null,
    voiceId:f.voiceId?adminId(f.voiceId):null,clearVoice:f.clearVoice,album:f.replaceAlbum?f.album.map(adminId):null}
}
export function accepted(club:string,id=''){
  return (v:unknown)=>{const r=object(v);if(club)check(r.clubId===club);const n=adminId(r.id);if(id)check(n===id);return n}
}
