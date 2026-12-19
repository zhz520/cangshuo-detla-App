import { readonly,shallowRef } from 'vue'
import { adminId } from './decimal.ts'
import { AdminApiError,COOKIE_SESSION,createAdminApi,identityApi } from './api.ts'
import type { AdminSessionView } from './context.ts'

const tokenFormat=/^paw_[A-Za-z0-9_-]{43}$/
const grantFormat=/^A(?:[1-9]|1[0-5]|3-B)\.(?:read|write|approve)$/
const roleFormat=/^[A-Z_]{3,40}$/
function object(input:unknown):Record<string,unknown>{
  if(!input||typeof input!=='object'||Array.isArray(input))throw new TypeError()
  return input as Record<string,unknown>
}
function array(v:unknown,r:RegExp):string[]{
  if(!Array.isArray(v)||v.length>64||v.some(x=>typeof x!=='string'||!r.test(x))||new Set(v).size!==v.length)throw new TypeError()
  return [...v].sort()
}
type Summary=Omit<AdminSessionView,'epoch'>
function identity(input:unknown):Summary{
  const p=object(input)
  if(p.tokenType!=='PLATFORM_ADMIN_TOKEN'||typeof p.expiresAt!=='string'||
    !/^[0-9T:.Z-]+Z$/.test(p.expiresAt)||!(Date.parse(p.expiresAt)>Date.now()))throw new TypeError()
  const permissions=array(p.permissions,grantFormat),roles=array(p.roles,roleFormat)
  const drafts=p.draftPermissions===undefined?[]:array(p.draftPermissions,/^A10[.]draft$/)
  if(drafts.length&&(!permissions.includes('A10.read')||(!roles.includes('SUPER_ADMIN')&&
    (!roles.includes('BASIC_ADMIN_DRAFT')||permissions.some(x=>!x.endsWith('.read'))))))throw new TypeError()
  const independent=p.independent===true,passwordChangeRequired=p.passwordChangeRequired===true
  if((p.independent!==undefined&&typeof p.independent!=='boolean')||
     (p.passwordChangeRequired!==undefined&&typeof p.passwordChangeRequired!=='boolean')||
     (passwordChangeRequired&&(!independent||permissions.length||drafts.length))||
     (roles.includes('SUPER_ADMIN')&&(!independent||roles.length!==1||p.actorId!=='9223372036854775807')))throw new TypeError()
  const financeEnrollmentAllowed=p.financeEnrollmentAllowed===true,financiallyAccredited=p.financiallyAccredited===true
  if((financeEnrollmentAllowed&&(!independent||passwordChangeRequired))||(financiallyAccredited&&!financeEnrollmentAllowed))
    throw new TypeError()
  return {independent,passwordChangeRequired,financeEnrollmentAllowed,financiallyAccredited,actorId:adminId(p.actorId),permissions:[...permissions,...drafts],roles,expiresAt:p.expiresAt}
}
function signed(input:unknown){
  const p=object(input)
  if(typeof p.accessToken!=='string'||!tokenFormat.test(p.accessToken))throw new TypeError()
  return { summary:identity(input),token:p.accessToken }
}
export function createAdminSession(fetcher?:typeof fetch){
  const state=shallowRef<AdminSessionView|null>(null),session=readonly(state)
  const edge=identityApi(fetcher)
  let epoch=0, token:string|null=null, life=new AbortController(), attempt:AbortController|undefined
  let deadline:ReturnType<typeof setTimeout>|undefined
  let updating:Promise<void>|undefined
  function rotate(){
    life.abort();life=new AbortController()
    epoch++
  }
  function clear(){
    attempt?.abort();attempt=undefined
    clearTimeout(deadline);updating=undefined
    token=null;rotate();state.value=null
  }
  function set(summary:Summary){
    rotate()
    state.value={...summary,epoch}
    clearTimeout(deadline)
    deadline=setTimeout(()=>{ void refreshIdentity().catch(()=>{}) },Math.max(0,Date.parse(summary.expiresAt)-Date.now()))
  }
  function capture(){
    if(!token||!state.value)throw new AdminApiError('scope')
    return {token,epoch,signal:life.signal}
  }
  function current(scope:ReturnType<typeof capture>){
    return !scope.signal.aborted&&scope.epoch===epoch&&scope.token===token
  }
  function refreshIdentity():Promise<void>{
    if(updating)return updating
    if(!token||!state.value)return Promise.resolve()
    const scope=capture()
    const job=(async()=>{
      try{
        const fresh=await edge.me(scope.token,identity,scope.signal)
        if(!current(scope))return
        const previous=state.value
        if(!previous||fresh.actorId!==previous.actorId){clear();throw new AdminApiError('scope')}
        if(fresh.financeEnrollmentAllowed!==previous.financeEnrollmentAllowed||fresh.financiallyAccredited!==previous.financiallyAccredited||
           fresh.passwordChangeRequired!==previous.passwordChangeRequired||fresh.independent!==previous.independent||
           fresh.expiresAt!==previous.expiresAt||fresh.permissions.join()!==previous.permissions.join()||fresh.roles.join()!==previous.roles.join())set(fresh)
      }catch(e){
        // Every refresh must re-prove session authority before displaying protected content.
        if(current(scope))clear()
        throw e
      }
    })()
    updating=job
    void job.finally(()=>{if(updating===job)updating=undefined}).catch(()=>{})
    return job
  }
  const api=createAdminApi({capture,current,fetcher,reject(scope,e){
    if(current(scope)&&e.kind==='business'&&(e.code===40100||e.code===40302))
      void refreshIdentity().catch(()=>{})
  }})
  async function restore():Promise<boolean>{
    if(token&&state.value)return true
    const request=new AbortController()
    attempt=request
    try{
      const fresh=await edge.me(undefined,identity,request.signal)
      if(attempt!==request||request.signal.aborted)return false
      token=COOKIE_SESSION;set(fresh)
      return true
    }catch{
      return false
    }finally{if(attempt===request)attempt=undefined}
  }
  async function login(username:string,password:string){
    clear()
    const request=new AbortController()
    attempt=request
    try{
      const reply=await edge.login(username,password,signed,request.signal)
      if(attempt!==request||request.signal.aborted)throw new AdminApiError('scope')
      token=reply.token;set(reply.summary)
    }finally {if(attempt===request)attempt=undefined}
  }
  async function logout(){
    const old=token
    clear()
    if(!old)return
    const request=new AbortController()
    const timer=setTimeout(()=>request.abort(),4000)
    try {await edge.logout(old,request.signal)}
    finally {clearTimeout(timer)}
  }
  return {session,api,restore,login,logout,clear,refreshIdentity,can:(permission:string)=>!!state.value?.permissions.includes(permission)}
}
