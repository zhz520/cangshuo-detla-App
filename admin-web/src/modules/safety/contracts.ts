export const platforms={APP_ANDROID:'Android',APP_IOS:'iOS',APP_HARMONY:'鸿蒙'}
export type Platform=keyof typeof platforms
export type Release={client:Platform;latestCode:number;latestName:string;minimumCode:number;rolloutBps:number;notes:string}
export type Copy={version?:string;terms:string;privacy:string;resign?:boolean}
export type History<T>={seq:number;revision:number;createdAt:string;value:T}
export type Board<T>={key:string;seq:number;revision:number;active?:T;history:History<T>[]}
export function obj(x:unknown){
  if(!x||typeof x!=='object'||Array.isArray(x))throw new TypeError()
  return x as Record<string,unknown>
}
function int(x:unknown,max=2147483647){
  if(typeof x!=='number'||!Number.isInteger(x)||x<0||x>max)throw new TypeError()
  return x
}
function text(x:unknown,max=7500){
  if(typeof x!=='string'||!x.length||x.length>max)throw new TypeError()
  return x
}
function list<T>(v:unknown,max:number,parse:(x:unknown)=>T){
  if(!Array.isArray(v)||v.length>max)throw new TypeError()
  return v.map(parse)
}
function unique<T>(values:T[]){
  if(new Set(values).size!==values.length)throw new TypeError()
  return values
}
function board<T>(raw:unknown,key:string,parse:(x:unknown)=>T):Board<T>{
  const d=obj(raw),seq=int(d.seq),revision=int(d.revision)
  if(d.key!==key||!!revision!==(d.active!==undefined))throw new TypeError()
  const history=list(d.history,12,x=>{
    const e=obj(x)
    return {seq:int(e.seq),revision:int(e.revision),createdAt:text(e.createdAt,32),value:parse(e.value)}
  })
  if(history.length!==Math.min(seq,12)||history.some((e,i)=>e.seq!==seq-i||e.revision>revision))throw new TypeError()
  return {key,seq,revision,history,active:revision?parse(d.active):undefined}
}
export function versions(raw:unknown){
  const d=obj(raw)
  const clients=list(d.clients,3,x=>{
    const code=text(obj(x).key)
    if(!Object.hasOwn(platforms,code))throw new TypeError()
    return board<Release>(x,code,value=>{
      const o=obj(value),latestCode=int(o.latestCode),minimumCode=int(o.minimumCode)
      if(o.client!==code||!latestCode||minimumCode>latestCode)throw new TypeError()
      return {client:code as Platform,latestCode,minimumCode,latestName:text(o.latestName,31),
        rolloutBps:int(o.rolloutBps,10000),notes:text(o.notes,600)}
    })
  })
  if(unique(clients.map(v=>v.key)).length!==3)throw new TypeError()
  return {clients,androidFloor:int(d.androidFloor)}
}
export function agreements(raw:unknown){
  const d=obj(raw),consentVersion=text(d.consentVersion,48)
  const agreement=board<Copy>(d.agreement,'AGREEMENT',v=>{
    const o=obj(v)
    if(o.version===undefined&&typeof o.resign!=='boolean')throw new TypeError()
    return {terms:text(o.terms),privacy:text(o.privacy),
      version:o.version===undefined?undefined:text(o.version,48),resign:o.resign===true}
  })
  if(agreement.active&&agreement.active.version!==consentVersion)throw new TypeError()
  return {agreement,consentVersion}
}
function origin(x:unknown){
  const v=text(x,250)
  if(!/^https:\/\/(?:[a-z0-9][a-z0-9-]{0,61}[a-z0-9]\.|[a-z0-9]\.)+[a-z]{2,24}$/.test(v)||new URL(v).origin!==v)throw new TypeError()
  return v
}
export const health={HEALTHY:'正常',STALE:'监测过期',UNAVAILABLE:'不可用',NOT_VERIFIABLE:'未验证'}
export function domains(raw:unknown){
  const d=obj(raw)
  const owned=Object.entries(obj(d.owned)).map(([host,state])=>{
    if(typeof state!=='string'||!Object.hasOwn(health,state))throw new TypeError()
    return {host:origin(host),state:state as keyof typeof health}
  })
  return {pool:board(d.pool,'H5',v=>({origins:unique(list(obj(v).origins,8,origin))})),owned}
}
export function words(raw:unknown){return board(raw,'WORDS',v=>({terms:unique(list(obj(v).terms,256,x=>text(x,30)))}))}
export function receipt(raw:unknown){
  const o=obj(raw)
  if(typeof o.state==='string'&&['SCANNED','RESOLVED','DISMISSED','RESTRICTED','PASSED','REMOVED'].includes(o.state))
    return {state:o.state,seq:0,revision:0}
  if((o.state==='CLEARED'||o.state==='REJECTED'||o.state==='ERASED')&&typeof o.requestId==='string'&&/^[1-9][0-9]{0,18}$/.test(o.requestId))
    return {state:o.state,seq:0,revision:0}
  if(o.state!=='PUBLISHED'&&o.state!=='DRAFT')throw new TypeError()
  return {state:o.state,seq:int(o.seq),revision:int(o.revision)}
}
