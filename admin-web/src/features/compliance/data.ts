import {adminId,cursor,bps} from '../../core/decimal.ts'
import {restrictionChoice} from './restrictions.ts'
type Row=Record<string,unknown>
export function object(v:unknown):Row{
  if(!v||typeof v!=='object'||Array.isArray(v))throw new TypeError()
  return v as Row
}
export function list<T>(v:unknown,decode:(input:unknown)=>T){
  if(!Array.isArray(v))throw new TypeError()
  return v.map(decode)
}
export function string(v:unknown){if(typeof v!=='string')throw new TypeError();return v}
export function optionalText(v:unknown){return v==null?null:string(v)}
export function flag(v:unknown){if(v!==1&&v!==0&&v!==true&&v!==false)throw new TypeError();return v===1||v===true}
export function numeric(v:unknown,zero=false){if(typeof v==='number'&&Number.isSafeInteger(v))v=String(v);return zero?cursor(v):adminId(v)}
export function digest(v:unknown){if(typeof v!=='string'||!/^[a-f0-9]{64}$/.test(v))throw new TypeError();return v}
export type Area='A7'|'A8'|'A9'|'A10'|'A11'
const knownStates=new Set(['PREVIEW','PENDING','ACTIVE','TRIAGED','SEPARATE_SIGNED_REVIEW_REQUIRED','REJECTED'])
export function result(v:unknown){
  const x=object(v),state=string(x.state)
  if(!knownStates.has(state))throw new TypeError()
  return {state,revision:numeric(x.revision),intent:x.intent==null?null:digest(x.intent)}
}
function origin(v:string):string{
  if(!/^https:\/\/(?:[a-z0-9][a-z0-9-]*\.)+[a-z]{2,24}$/.test(v))throw new TypeError()
  return v
}
type Projection={name:string;value:string}[]
function fields(v:unknown,area:Area,target:string):Projection{
  const x=object(v)
  function show(name:string,data:string):{name:string;value:string}{return {name,value:data}}
  const verdict=()=>show('处置',x.verdict==='ACKNOWLEDGE'?'记录已查阅':'建议进一步核查')
  if(area==='A7')return [show('店铺编号',numeric(x.clubId)),show('资料编号',numeric(x.itemId)),show('资料类型',x.kind==='CARD'?'达人档案':'经营素材'),verdict()]
  if(area==='A8')return [show('店铺编号',numeric(x.clubId)),show('上海业务日',string(x.date)),verdict()]
  if(area==='A9')return target==='WORDS'?[show('违禁词',list(x.terms,string).join('、'))]:[
    show('范围',x.scope==='PERSON'?'实名关联':'已验证推送关联'),show('别名',string(x.alias)),
    show('状态',flag(x.blocked)?'限制发送':'解除限制'),show('原因',string(x.reason))]
  if(area==='A10')return target==='H5'?[show('来源顺序',list(x.origins,z=>origin(string(z))).join('\n'))]:[
    show('设备端',string(x.client)),show('最新版本',string(x.latestName)),show('最新版本码',numeric(x.latestCode)),
    show('最低版本码',numeric(x.minimumCode,true)),show('灰度',String(bps(x.rolloutBps))+' bps'),show('版本说明',string(x.notes))]
  if(target.startsWith('CLOSURE:'))return [show('请求编号',numeric(x.requestId)),show('转交建议',x.referral==='REFER_APPROVAL'?'建议批准':'建议拒绝')]
  return [show('版本',string(x.version)),show('服务协议',string(x.terms)),show('隐私政策',string(x.privacy))]
}
export function board(v:unknown,area:Area){
  const x=object(v)
  const scoped=(target:string,value:unknown)=>{
    const details=object(value)
    let valid=false
    switch(area){
      case 'A7':valid=numeric(details.clubId)===numeric(x.clubId)&&
        (details.kind==='CARD'||details.kind==='STORE')&&target===
        'MEDIA:'+numeric(x.clubId)+':'+details.kind+':'+numeric(details.itemId)+':'+numeric(details.revision,true);break
      case 'A8':valid=numeric(details.clubId)===numeric(x.clubId)&&details.date===x.date&&
        target==='SCREEN:'+numeric(x.clubId)+':'+string(x.date);break
      case 'A9':valid=target==='WORDS'||/^BLOCK:[a-f0-9]{12}$/.test(target);break
      case 'A10':valid=['APP_ANDROID','APP_IOS','APP_HARMONY','H5'].includes(target);break
      case 'A11':valid=Object.hasOwn(x,'pendingRequests')?/^CLOSURE:[1-9][0-9]{0,18}$/.test(target):target==='AGREEMENT';break
    }
    if(!valid)throw new TypeError()
    return target
  }
  return {
    pending:list(x.pending,p=>{
      const a=object(p), target=scoped(string(a.target),a.value)
      return {id:adminId(a.id),target,revision:numeric(a.revision),mine:flag(a.mine),
        createdAt:string(a.createdAt),approveIntent:digest(a.approveIntent),rejectIntent:digest(a.rejectIntent),fields:fields(a.value,area,target)}
    }),
    active:list(x.active,p=>{
      const a=object(p),target=scoped(string(a.target),a.value)
      const revision=numeric(a.revision)
      return {target,revision,decidedAt:string(a.decidedAt),fields:fields(a.value,area,target),
        restriction:area==='A9'&&target.startsWith('BLOCK:')?restrictionChoice(target,revision,object(a.value)):null}
    }),
  }
}
export const categories={
  SEXUAL:'色情',GAMBLING:'赌博',OFF_PLATFORM:'诱导私下交易',CHEAT_THEFT:'外挂盗号',
  LAUNDERING:'洗钱跑分',THREAT:'威胁',MINOR_RISK:'未成年风险',OTHER_ILLEGAL:'其他违法',
}
export function media(v:unknown){
  const x=object(v)
  if(x.preview!=='NO_PURPOSE_GRANT'||x.video!=='NO_VIDEO_SOURCE')throw new TypeError()
  return {board:board(v,'A7'),clubId:numeric(x.clubId),
    cards:list(x.cards,y=>{const a=object(y);return {id:adminId(a.itemId),revision:numeric(a.revision),state:string(a.state),
      seconds:numeric(a.seconds,true),signed:flag(a.signedScan),createdAt:string(a.createdAt)}}),
    assets:list(x.assets,y=>{const a=object(y);return {id:adminId(a.itemId),mime:string(a.mime),createdAt:string(a.createdAt)}}),
  }
}
export function screens(v:unknown){
  const x=object(v),o=object(x.observation),raw=Object.keys(o).length?object(o.counts):undefined
  if(x.provider!=='NOT_VERIFIABLE'||x.mail!=='NOT_VERIFIABLE'||
    x.source!==(raw?'LOCAL_RULE_COUNTS':'NO_OBSERVATION'))throw new TypeError()
  return {board:board(v,'A8'),clubId:numeric(x.clubId),date:string(x.date),source:string(x.source),
    ai:string(x.provider),mail:string(x.mail),observation:raw?{sampled:numeric(o.sampled,true),
      alertState:string(o.alertState),recordedAt:string(o.recordedAt),
      counts:Object.entries(categories).map(([code,label])=>({label,total:numeric(raw[code],true)}))}:null }
}
export function safety(v:unknown){return {board:board(v,'A9')}}
export function delivery(v:unknown){
  const x=object(v),legacy=object(x.legacyAndroid)
  const origins=Object.entries(object(x.ownedOrigins)).map(([value,state])=>({value:origin(value),state:string(state)}))
  const copyDrafts=x.copyDrafts===undefined?[]:list(x.copyDrafts,v=>{
    const d=object(v)
    return {draftId:adminId(d.draftId),client:string(d.client),notes:string(d.notes),createdAt:string(d.createdAt)}
  })
  return {board:board(v,'A10'),origins,copyDrafts,legacy:{name:string(legacy.latestName),code:string(legacy.latestCode)}}
}
export function agreements(v:unknown){
  return {board:board(v,'A11'),privacyVersion:string(object(v).privacyVersion)}
}
export function closures(v:unknown){
  const x=object(v)
  if(x.execution!=='SEPARATE_SIGNED_REVIEW_REQUIRED')throw new TypeError()
  return {board:board(v,'A11'),execution:x.execution,
    requests:list(x.pendingRequests,p=>{const a=object(p);return {requestId:adminId(a.requestId),requestedAt:string(a.requestedAt),
      reviewAfter:string(a.reviewAfter),mature:flag(a.mature)}})}
}
