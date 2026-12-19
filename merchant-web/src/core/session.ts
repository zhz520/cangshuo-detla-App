
import {computed,shallowRef} from 'vue'
import {ApiError,COOKIE_SESSION,accountWire,createMerchantApi,type CommerceScope} from './api.ts'
import {merchantId,type MerchantId} from './decimal.ts'
import type {MerchantSessionView} from './context.ts'

type Club={readonly clubId:MerchantId;readonly clubName:string}
type Login={token:string;expiresIn:number;clubs:readonly Club[]}
type Staff=Omit<MerchantSessionView,'clubName'|'epoch'>
const onDuty='ON_DUTY'
function object(v:unknown):Record<string,unknown> {
  if(typeof v!=='object'||v===null||Array.isArray(v)) throw new TypeError('对象无效')
  return v as Record<string,unknown>
}
function text(v:unknown,max=256):string {
  if(typeof v!=='string'||v.length>max||/[\u0000-\u001F]/.test(v)) throw new TypeError('文本无效')
  return v
}
function boolean(v:unknown):boolean {
  if(v===true||v===1) return true
  if(v===false||v===0) return false
  throw new TypeError('布尔值无效')
}
const LAST_CLUB_KEY='delta_merchant_last_club'
function readLastClub():string{try{return typeof sessionStorage!=='undefined'?(sessionStorage.getItem(LAST_CLUB_KEY)??''):''}catch{return ''}}
function writeLastClub(id:string):void{try{if(typeof sessionStorage!=='undefined'){if(id)sessionStorage.setItem(LAST_CLUB_KEY,id);else sessionStorage.removeItem(LAST_CLUB_KEY)}}catch{/* ignore */}}
export function decodeLogin(v:unknown):Login {
  const d=object(v)
  const token=d.token===undefined?COOKIE_SESSION:text(d.token,8192)
  if((token!==COOKIE_SESSION&&!/^[A-Za-z0-9_.\-]+$/.test(token))||typeof d.expiresIn!=='number'||!Number.isSafeInteger(d.expiresIn)||
    d.expiresIn<1||d.expiresIn>86400||!Array.isArray(d.clubs)||!d.clubs.length||d.clubs.length>1000) throw new TypeError('登录会话无效')
  const clubs=d.clubs.map(v=>{
    const club=object(v)
    return Object.freeze({clubId:merchantId(club.clubId),clubName:text(club.clubName)})
  })
  if(new Set(clubs.map(c=>c.clubId)).size!==clubs.length) throw new TypeError('门店清单无效')
  return {token,expiresIn:d.expiresIn,clubs:Object.freeze(clubs)}
}
export function decodeStaff(v:unknown):Staff {
  const d=object(v)
  if(!Array.isArray(d.permissions)||d.permissions.length>500) throw new TypeError('权限无效')
  const permissions=Object.freeze([...new Set(d.permissions.map(permission=>{
    const p=text(permission,80)
    if(!/^[a-zA-Z0-9_.-]+$/.test(p)) throw new TypeError('权限无效')
    return p
  }))].sort())
  return {clubId:merchantId(d.clubId),staffId:merchantId(d.staffId),name:text(d.name),status:text(d.status,40),
    owner:boolean(d.owner),official:boolean(d.official),permissions}
}
function chatTicket(v:unknown):string {
  const d=object(v)
  if(typeof d.ticket!=='string'||!/^[A-Za-z0-9_-]{43}$/.test(d.ticket)||typeof d.expiresIn!=='number'||
     !Number.isInteger(d.expiresIn)||d.expiresIn<1||d.expiresIn>30) throw new TypeError('聊天票据无效')
  return d.ticket
}
function sameStaff(a:MerchantSessionView,b:Staff):boolean {
  return a.staffId===b.staffId&&a.clubId===b.clubId&&a.name===b.name&&a.status===b.status&&a.owner===b.owner&&
    a.official===b.official&&a.permissions.length===b.permissions.length&&a.permissions.every((p,i)=>p===b.permissions[i])
}
export function createSession(fetcher?:typeof fetch) {
  const view=shallowRef<MerchantSessionView|null>(null)
  const clubs=shallowRef<readonly Club[]>([])
  const busy=shallowRef(false)
  const sessionMessage=shallowRef('')
  const loggedIn=shallowRef(false)
  let token='', epoch=0, accountSerial=0, identitySerial=0, selected:Club|null=null
  let lifetime=new AbortController(), scope=new AbortController()
  let expiry:ReturnType<typeof setTimeout>|undefined, identityJob:Promise<void>|undefined
  const blobs=new Set<string>(), sockets=new Set<WebSocket>()
  function releaseBlob(url:string):void {if(blobs.delete(url)) URL.revokeObjectURL(url)}
  function invalidateScope():void {
    epoch++
    scope.abort()
    scope=new AbortController()
    for(const ws of sockets) ws.close(1000)
    sockets.clear()
    for(const url of blobs) releaseBlob(url)
  }
  function clearAccount():void {
    accountSerial++
    identitySerial++
    token='';selected=null;view.value=null;clubs.value=[];loggedIn.value=false;busy.value=false
    identityJob=undefined
    lifetime.abort()
    lifetime=new AbortController()
    if(expiry!==undefined) clearTimeout(expiry)
    expiry=undefined
    invalidateScope()
  }
  function capture():CommerceScope {
    if(!token||!view.value) throw new ApiError('scope')
    return {token,clubId:view.value.clubId,signal:scope.signal,epoch}
  }
  function current(s:CommerceScope):boolean {
    return s.epoch===epoch&&!s.signal.aborted&&s.clubId===view.value?.clubId&&token!==''&&token===s.token
  }
  function reject(s:CommerceScope,e:ApiError):void {
    if(!current(s)) return
    if(e.code===40100||e.status===401) {
      clearAccount()
      sessionMessage.value='会话已失效，请重新登录'
    } else if(e.code===40301) {
      abandonClub()
      sessionMessage.value='当前门店无权访问，请重新选择'
    } else if(e.code===40302) {
      void refreshIdentity().catch(()=>{})
    }
  }
  const api=createMerchantApi({capture,current,reject,fetcher})
  function abandonClub():void {
    identitySerial++
    identityJob=undefined
    selected=null;view.value=null
    invalidateScope()
  }
  async function login(account:string,password:string):Promise<void> {
    const clean=account.trim()
    const isPhone=/^1[3-9][0-9]{9}$/.test(clean)
    const isShort=/^[0-9]{7,8}$/.test(clean)
    if((!isPhone&&!isShort)||!password||password.length>256) throw new ApiError('business',40000)
    clearAccount()
    writeLastClub('')
    sessionMessage.value=''
    const serial=accountSerial
    busy.value=true
    try {
      const result=await accountWire('/auth/password-login',{method:'POST',key:crypto.randomUUID(),
        body:isPhone?{phone:clean,password}:{shortId:clean,password},
        binding:{signal:lifetime.signal},decode:decodeLogin,fetcher})
      if(serial!==accountSerial) throw new ApiError('scope')
      token=result.token
      clubs.value=result.clubs
      loggedIn.value=true
      expiry=setTimeout(()=>{
        if(serial!==accountSerial) return
        void restore().then(ok=>{if(!ok&&serial===accountSerial){clearAccount();sessionMessage.value='会话已到期，请重新登录'}})
      },Math.max(0,result.expiresIn*1000-500))
      const first=result.clubs[0]
      if(result.clubs.length===1 && first) await switchClub(first.clubId)
    } finally {if(serial===accountSerial) busy.value=false}
  }
  async function restore():Promise<boolean> {
    if(loggedIn.value && token && token!==COOKIE_SESSION) return true
    const serial=accountSerial
    try {
      const result=await accountWire('/auth/session',{method:'GET',binding:{signal:lifetime.signal},decode:decodeLogin,fetcher})
      if(serial!==accountSerial) return false
      token=COOKIE_SESSION
      clubs.value=result.clubs
      loggedIn.value=true
      if(expiry!==undefined) clearTimeout(expiry)
      expiry=setTimeout(()=>{
        if(serial!==accountSerial) return
        void restore().then(ok=>{if(!ok&&serial===accountSerial){clearAccount();sessionMessage.value='会话已到期，请重新登录'}})
      },Math.max(0,result.expiresIn*1000-500))
      const saved=readLastClub()
      const target=result.clubs.find(c=>c.clubId===saved) ?? (result.clubs.length===1 ? result.clubs[0] : undefined)
      if(target) await switchClub(target.clubId)
      return true
    } catch { return false }
  }
  async function logout():Promise<void> {
    const prior=token
    clearAccount()
    writeLastClub('')
    sessionMessage.value=''
    if(!prior) return
    try {
      await accountWire('/auth/logout',{method:'POST',key:crypto.randomUUID(),binding:{token:prior,signal:AbortSignal.timeout(8000)},
        decode:()=>undefined,fetcher})
    } catch(e) {
      if(e instanceof ApiError&&(e.code===40100||e.status===401)) return
      if(!loggedIn.value) sessionMessage.value='已退出本机，服务端注销未确认'
    }
  }
  async function switchClub(id:MerchantId):Promise<void> {
    const next=clubs.value.find(c=>c.clubId===id)
    if(!token||!next) throw new ApiError('scope')
    if(view.value?.clubId===id) return
    abandonClub()
    sessionMessage.value=''
    selected=next
    writeLastClub(next.clubId)
    await refreshIdentity()
  }
  function refreshIdentity():Promise<void> {
    if(identityJob) return identityJob
    if(!token||!selected) return Promise.reject(new ApiError('scope'))
    const serial=identitySerial, club=selected
    const pending=accountWire('/web/me',{method:'GET',binding:{token,clubId:club.clubId,signal:scope.signal},
      decode:decodeStaff,fetcher}).then(result=>{
      if(serial!==identitySerial||selected!==club) throw new ApiError('scope')
      if(result.clubId!==club.clubId) throw new ApiError('protocol')
      const previous=view.value
      if(!previous||!sameStaff(previous,result)) {
        if(previous) invalidateScope()
        view.value=Object.freeze({...result,clubName:club.clubName,epoch})
      }
    }).catch(e=>{
      if(serial!==identitySerial) throw new ApiError('scope')
      if(e instanceof ApiError&&(e.code===40100||e.status===401)) {
        clearAccount()
        sessionMessage.value='会话已失效，请重新登录'
      } else if(e instanceof ApiError&&(e.code===40301||e.code===40302)) {
        abandonClub()
        sessionMessage.value='无法进入此门店，请重新选择'
      } else if(view.value) {
        abandonClub()
        sessionMessage.value='无法核验当前权限，请重新选择门店'
      }
      throw e
    })
    identityJob=pending
    void pending.then(()=>{if(identityJob===pending) identityJob=undefined},()=>{if(identityJob===pending) identityJob=undefined})
    return pending
  }
  function can(permission:string):boolean {return view.value?.permissions.includes(permission)??false}
  async function openChat(conversationId?:MerchantId,signal?:AbortSignal):Promise<WebSocket> {
    if(!can('cs.lock')||view.value?.status!==onDuty) throw new ApiError('business',40302)
    const s=capture()
    const ticket=await api.prepareWrite('POST','/ws/ticket',{
      body:conversationId===undefined?{}:{conversationId:merchantId(conversationId)},decode:chatTicket
    }).run(signal)
    if(!current(s)||signal?.aborted) throw new ApiError('scope')
    if(location.protocol!=='http:'&&location.protocol!=='https:') throw new ApiError('protocol')
    const url=new URL('/merchant-api/v1/ws/chat',location.origin)
    url.protocol=location.protocol==='https:'?'wss:':'ws:'
    const ws=new WebSocket(url,['delta.chat.v1','ticket.'+ticket])
    sockets.add(ws)
    const connectionSignal=signal?AbortSignal.any([signal,s.signal]):s.signal
    return new Promise((resolve,reject)=>{
      function drop():void {
        sockets.delete(ws)
        connectionSignal.removeEventListener('abort',abort)
      }
      const abort=()=>{
        ws.close(1000)
        drop()
        reject(new ApiError('scope'))
      }
      connectionSignal.addEventListener('abort',abort,{once:true})
      const timeout=setTimeout(()=>{ws.close(1000);drop();reject(new ApiError('transport'))},8000)
      ws.addEventListener('open',()=>{
        clearTimeout(timeout)
        if(!current(s)||connectionSignal.aborted) {abort();return}
        if(ws.protocol!=='delta.chat.v1') {ws.close(1000);drop();reject(new ApiError('protocol'));return}
        resolve(ws)
      },{once:true})
      ws.addEventListener('close',()=>{clearTimeout(timeout);drop();reject(new ApiError('transport'))},{once:true})
      ws.addEventListener('error',()=>{clearTimeout(timeout);ws.close(1000);drop();reject(new ApiError('transport'))},{once:true})
      if(connectionSignal.aborted) abort()
    })
  }
  return {api,
    session:computed(()=>view.value),clubs:computed(()=>clubs.value),busy:computed(()=>busy.value),
    loggedIn:computed(()=>loggedIn.value),message:computed(()=>sessionMessage.value),
    login,restore,logout,switchClub,refreshIdentity,can,openChat,releaseBlob,
    leaseBlob(blob:Blob):string {
      capture()
      const url=URL.createObjectURL(blob)
      blobs.add(url)
      return url
    }
  }
}
