import {allowed as catalogAllowed} from '../modules/catalog/allowlist.ts'
import {allowed as financeAllowed} from '../modules/finance/allowlist.ts'
import {allowed as safetyAllowed} from '../modules/safety/allowlist.ts'
import {allowed as lifecycleAllowed} from '../modules/lifecycle/allowlist.ts'
import {allowed as manageAllowed} from '../modules/manage/allowlist.ts'

export const mainlandPhone = /^1[3-9][0-9]{9}$/
export type AdminPath = `/${string}`
export type Query = Readonly<Record<string,string|number|boolean|null|undefined>>
export type Decode<T> = (value: unknown) => T
export interface ReadOptions<T>{ decode:Decode<T>; query?:Query; signal?:AbortSignal }
export interface WriteOptions<T>{ decode:Decode<T>; body?:unknown; query?:Query }
export interface Mutation<T>{
  readonly key:string
  run(signal?:AbortSignal,currentPassword?:string,newPassword?:string,enrollmentCode?:string):Promise<T>
}
export interface AdminApi{
  get<T>(path:AdminPath,options:ReadOptions<T>):Promise<T>
  prepareWrite<T>(method:'POST',path:AdminPath,options:WriteOptions<T>):Mutation<T>
}
type Kind = 'business' | 'scope' | 'protocol' | 'transport'
const hints: Record<number,string> = {
  40000:'输入不符合要求。',40002:'缺少请求标识。',40100:'平台登录凭据无效或会话已过期。',
  40302:'当前密码错误、权限不足或需回避此操作。',40400:'记录不可用。',40900:'请求重放冲突，请查阅当前结果。',
  40906:'仍有未清事项，不能推进。',40907:'状态或版本已变，请刷新后重新核对。',
  42900:'请求过于频繁，请稍后再试。',50300:'当前能力不可用或缺少可信验证。',
}
export class AdminApiError extends Error{
  readonly kind:Kind
  readonly code:number
  readonly status:number
  constructor(kind:Kind,code=0,status=0) {
    super(kind==='business' ? hints[code]||'服务器拒绝了此操作。' : {
      scope:'平台会话已改变。',protocol:'服务器响应不符合已知契约。',transport:'网络中断，操作结果可能尚未确认。',
    }[kind])
    this.name='AdminApiError';this.kind=kind;this.code=code;this.status=status
  }
}
export function readableError(error:unknown):string{
  return error instanceof AdminApiError ? error.message : '当前操作未能完成。'
}
const prefix='/platform-api/v1'
const id='[1-9][0-9]{0,18}'
const inPath=(pattern:string,path:string)=>new RegExp('^'+pattern+'$').test(path)
const reads=new Set(['intakes','clubs','closures','fees','checks','ledger','exceptions','levels','promoters','settlements','invoices','payment-change-requests',
  'fees/proposals','levels/proposals','promoters/proposals','invoices/proposals'])
// List each reviewed module explicitly. The Vite bridge reuses pathFor without a second route grammar.
type RouteMatch = (method:'GET'|'POST',path:string)=>readonly string[]|undefined
const modules:readonly RouteMatch[]=[
  catalogAllowed,
  financeAllowed,
  safetyAllowed,
  lifecycleAllowed,
  manageAllowed,
]
function allowed(method:'GET'|'POST',path:string):boolean {
  if(method==='GET') {
    return ['/auth/me','/roles','/admins','/admin-role-requests','/audit-logs'].includes(path) ||
      (path.startsWith('/ops/') && reads.has(path.slice(5))) ||
      inPath('/ops/clubs/'+id+'/payments',path)
  }
  return path==='/auth/logout' || path==='/auth/change-password' || path==='/auth/finance-enrollment' || path==='/admins' ||
    inPath('/admins/'+id+'/(?:access|reset|retire)',path)
}
const queryParameters: Readonly<Record<string,readonly string[]>>={
  '/admins':['after','limit'],'/admin-role-requests':['after','limit'],'/audit-logs':['before','actor','permission','module','from','until','limit'],
  '/ops/checks':['clubId','date'],'/ops/ledger':['clubId','date','page'],'/ops/exceptions':['clubId','page'],
  '/ops/payment-change-requests':['clubId','pending','page','size'],
}
const paged=new Set(['intakes','clubs','closures','fees','levels','promoters','settlements','invoices',
  'fees/proposals','levels/proposals','promoters/proposals','invoices/proposals'])
function boundedInteger(value:string,min:bigint,max:bigint):boolean {
  if(!/^(?:0|[1-9][0-9]{0,18})$/.test(value))return false
  const n=BigInt(value)
  return n>=min&&n<=max
}
function validQuery(path:AdminPath,key:string,value:string):boolean {
  switch(key){
    case 'days':
      return path==='/ops/manage/analytics' && (value==='7'||value==='30')
    case 'clubId':
      if(path==='/ops/manage/app/banners'||path==='/ops/manage/app/notices')
        return value==='-1'||boundedInteger(value,0n,9223372036854775807n)
      if(['/ops/manage/users','/ops/manage/categories','/ops/manage/products','/ops/manage/talents',
        '/ops/manage/cs/staff','/ops/manage/cs/conversations','/ops/manage/cs/locks','/ops/manage/app/shortcuts'].includes(path))
        return boundedInteger(value,0n,9223372036854775807n)
      return boundedInteger(value,1n,9223372036854775807n)
    case 'userId':case 'orderId':case 'conversationId':
    case 'revision':case 'itemId':case 'signalId':case 'requestId':
      return boundedInteger(value,1n,9223372036854775807n)
    case 'after':case 'before':case 'actor':
      return boundedInteger(value,0n,9223372036854775807n)
    case 'from':case 'until':
      return boundedInteger(value,0n,253402300799n)
    case 'page':
      return boundedInteger(value,1n,path.startsWith('/ops/manage/')?100000n:1000000n)
    case 'limit':case 'size':
      return boundedInteger(value,1n,100n)
    case 'chunk':
      return /^[0-4]$/.test(value)
    case 'permission':
      return value===''||/^A(?:[1-9]|1[0-5]|3-B)\.(?:read|write|approve|draft)$/.test(value)
    case 'module':
      return value===''||/^A(?:[1-9]|1[0-5]|3-B)$/.test(value)
    case 'ref':
      return /^[0-9A-Za-z_-]{1,32}$/.test(value)
    case 'date': {
      if(!/^20[0-9]{2}-[0-9]{2}-[0-9]{2}$/.test(value))return false
      const stamp=Date.parse(value+'T00:00:00Z')
      return Number.isFinite(stamp)&&new Date(stamp).toISOString().slice(0,10)===value
    }
    case 'pending':
      return value==='true'||value==='false'
    case 'kind':
      return value==='CARD'||value==='STORE'
    case 'purpose':
      return value==='MODERATION'
    case 'q':
      if(path==='/ops/manage/users')return /^[0-9]{0,19}$/.test(value)&&!mainlandPhone.test(value)
      if(path==='/ops/manage/orders')return /^[0-9A-Za-z_-]{0,32}$/.test(value)
      return value.length<=64&&!/[\u0000-\u001F\u007F]/.test(value)&&!mainlandPhone.test(value)
    case 'status':
      if(path==='/ops/manage/users')return value===''||['ACTIVE','FROZEN','PLAT_PAUSED','PLAT_BANNED','DELETED'].includes(value)
      if(path==='/ops/manage/orders')return value===''||['WAIT_PAY','CANCELLED','WAIT_GRAB','SERVING','WAIT_CONFIRM','WAIT_ACCEPT','COMPLETED','REFUNDED'].includes(value)
      if(path==='/ops/manage/clubs')return value===''||['ACTIVE','INACTIVE','FROZEN','PENDING_AUDIT','CLOSED'].includes(value)
      if(path==='/ops/manage/talents')return value===''||['PUBLISHED','OFFLINE','APPROVED','PENDING','REJECTED','FROZEN','TERMINATED'].includes(value)
      if(path==='/ops/manage/cs/conversations')return value===''||['OPEN','CLOSED'].includes(value)
      return false
    case 'source':
      return value===''||['REAL','DEMO','ALL'].includes(value)
    case 'isDemo':
      return value==='0'||value==='1'
    case 'mode':
      return value===''||['ALL','OFFICIAL_DEMO','PRIVATE_CLUB'].includes(value)
    case 'platform':
      return value===''||['PC','MOBILE','ALL','端游','手游','双端'].includes(value)
    case 'onSale':
      return value===''||value==='0'||value==='1'
    case 'ageStatus':
      return value===''||['UNKNOWN','MINOR','ADULT_VERIFIED'].includes(value)
    case 'clientType':
      return value===''||['APP_ANDROID','APP_IOS','APP_HARMONY'].includes(value)
    case 'patchKind':
      return value===''||['CONFIG','NATIVE_PATCH'].includes(value)
    default:return false
  }
}
export function pathFor(method:'GET'|'POST',path:AdminPath,query?:Query):string {
  if (typeof path!=='string'||!/^\/[a-zA-Z0-9-]+(?:\/[a-zA-Z0-9-]+)*$/.test(path)
      ||(method!=='GET'&&method!=='POST'))throw new AdminApiError('protocol')
  const byModule=modules.map(test=>test(method,path)).find(keys=>keys!==undefined)
  if ((!byModule&&!allowed(method,path)) ||
    path.split('/').some(segment=>/^\d{19}$/.test(segment)&&segment>'9223372036854775807'))
    throw new AdminApiError('protocol')
  const q=new URLSearchParams()
  const fields=byModule??(queryParameters[path] || ((path.startsWith('/ops/')&&paged.has(path.slice(5)))||
    inPath('/ops/clubs/'+id+'/payments',path)?['page']:[]))
  for(const [k,v] of Object.entries(query||{})) {
    if(v==null)continue
    if(method!=='GET'||!fields.includes(k)||!['string','number','boolean'].includes(typeof v)||
      (typeof v==='number'&&!Number.isSafeInteger(v))||!validQuery(path,k,String(v)))throw new AdminApiError('protocol')
    q.append(k,String(v))
  }
  if(path==='/ops/manage/analytics' && !q.has('days'))throw new AdminApiError('protocol')
  return prefix+path+(q.size?'?'+q.toString():'')
}
export const COOKIE_SESSION='__cookie__'
interface Scope {token:string;epoch:number;signal:AbortSignal}
interface ApiDeps {capture():Scope; current(scope:Scope):boolean; reject(scope:Scope,e:AdminApiError):void; fetcher?:typeof fetch}
const tokenPattern=/^paw_[A-Za-z0-9_-]{43}$/
const jsonLimit=2*1024*1024
async function envelope<T>(response:Response,decode:Decode<T>):Promise<T>{
  if(response.headers.get('Content-Type')?.split(';')[0]?.trim().toLowerCase()!=='application/json') {
    if(response.body) void response.body.cancel().catch(()=>{})
    if(response.status===401) throw new AdminApiError('business',40100,401)
    throw new AdminApiError('protocol',0,response.status)
  }
  const reader=response.body?.getReader()
  if(!reader)throw new AdminApiError('protocol')
  const utf8=new TextDecoder('utf-8',{fatal:true})
  let size=0,body=''
  try {
    for(;;) {
      const result=await reader.read()
      if(result.done)break
      size+=result.value.byteLength
      if(size>jsonLimit) throw new Error()
      body+=utf8.decode(result.value,{stream:true})
    }
    body+=utf8.decode()
  }catch {
    void reader.cancel().catch(()=>{})
    throw new AdminApiError('protocol',0,response.status)
  }finally {reader.releaseLock()}
  let data:unknown
  try {data=JSON.parse(body)}catch{throw new AdminApiError('protocol',0,response.status)}
  if(!data||typeof data!=='object'||Array.isArray(data))throw new AdminApiError('protocol')
  const payload=data as Record<string,unknown>,code=payload.code
  if(code!==200) {
    if(typeof code==='number'&&Number.isInteger(code)&&code>=40000&&code<=59999&&Math.floor(code/100)===response.status)
      throw new AdminApiError('business',code,response.status)
    throw new AdminApiError('protocol',0,response.status)
  }
  if(response.status!==200||!Object.hasOwn(payload,'data'))throw new AdminApiError('protocol',0,response.status)
  try {return decode(payload.data)}catch{throw new AdminApiError('protocol',0,response.status)}
}
function bodyOf(value:unknown,identity=false):string|undefined {
  if(value===undefined)return
  try {return JSON.stringify(value,(k,v:unknown)=>{
    if(!identity&&/password|enrollmentCode|bearer|token|proof|authorization|cookie|credential|private.?key/i.test(k))throw new Error()
    if(typeof v==='number'&&!Number.isSafeInteger(v))throw new Error()
    return v
  })}catch{throw new AdminApiError('protocol')}
}
// The browser records payment metadata, not payment-provider credentials.
export const paymentMetadataKeys = ['provider','spMchid','spAppid','certSerialNo','notifyOrigin'] as const
function userSaveBody(value:unknown):string {
  if(!value||typeof value!=='object'||Array.isArray(value))throw new AdminApiError('protocol')
  // Only the exact account fields and target password are allowed here.
  // Operator verification stays separate, in Mutation.run().
  const fields:Record<string,(v:string)=>boolean>={
    userId:v=>boundedInteger(v,1n,9223372036854775807n),
    phone:v=>mainlandPhone.test(v),
    shortId:v=>/^[0-9]{7,8}$/.test(v),
    password:v=>{const bytes=new TextEncoder().encode(v).length;return bytes>=8&&bytes<=72},
    status:v=>v==='ACTIVE'||v==='FROZEN',
  }
  const entries=Object.entries(value)
  if(entries.some(([k,v])=>!Object.hasOwn(fields,k)||typeof v!=='string'||!fields[k]?.(v)))
    throw new AdminApiError('protocol')
  const clean=Object.fromEntries(entries) as Record<string,string>
  if(clean.userId ? !!(clean.phone||clean.shortId) : !clean.phone||!clean.password)
    throw new AdminApiError('protocol')
  return bodyOf(clean,true)!
}
function businessBody(path:AdminPath,value:unknown):string|undefined {
  if(path==='/ops/manage/users/save')return userSaveBody(value)
  const body=bodyOf(value)
  if((path!=='/ops/manage/channels/save'&&path!=='/ops/manage/channels/batch')||body===undefined)return body
  const request:unknown=JSON.parse(body)
  if(!request||typeof request!=='object'||Array.isArray(request))throw new AdminApiError('protocol')
  const channel=request as Record<string,unknown>
  if(path==='/ops/manage/channels/batch'){
    if(channel.enabled===true&&Array.isArray(channel.channelKeys)&&channel.channelKeys.includes('PAY_WECHAT_ISV'))throw new AdminApiError('protocol')
    return body
  }
  if(channel.channelKey!=='PAY_WECHAT_ISV')return body
  const config=channel.config
  if(channel.enabled!==false||Object.hasOwn(channel,'secrets')||!config||typeof config!=='object'||Array.isArray(config)||
    Object.keys(config).some(k=>!paymentMetadataKeys.some(publicKey=>k===publicKey)))throw new AdminApiError('protocol')
  return body
}
async function send<T>(fetcher:typeof fetch,url:string,method:'GET'|'POST',decode:Decode<T>,o:{
  token?:string; key?:string; body?:string; signal?:AbortSignal
}):Promise<T>{
  const headers=new Headers({Accept:'application/json','X-Client-Type':'PLATFORM_WEB'})
  if(o.token&&o.token!==COOKIE_SESSION) {
    if(!tokenPattern.test(o.token))throw new AdminApiError('scope')
    headers.set('Authorization','Bearer '+o.token)
  }
  if(o.key)headers.set('Idempotency-Key',o.key)
  if(o.body!==undefined)headers.set('Content-Type','application/json;charset=UTF-8')
  let response:Response
  try{
    response=await fetcher(url,{method,headers,body:o.body,signal:o.signal,mode:'same-origin',
      credentials:'same-origin',referrerPolicy:'strict-origin',cache:'no-store',redirect:'error'})
  }catch{
    if(o.signal?.aborted)throw new AdminApiError('scope')
    throw new AdminApiError('transport')
  }
  return envelope(response,decode)
}
export function createAdminApi(deps:ApiDeps):AdminApi {
  const fetcher=deps.fetcher??fetch
  async function request<T>(scope:Scope,method:'GET'|'POST',url:string,decode:Decode<T>,options:{
    key?:string;body?:string;signal?:AbortSignal
  }):Promise<T>{
    if(!deps.current(scope)||options.signal?.aborted)throw new AdminApiError('scope')
    try{
      const signal=options.signal?AbortSignal.any([scope.signal,options.signal]):scope.signal
      const result=await send(fetcher,url,method,decode,{...options,signal,token:scope.token})
      if(!deps.current(scope)||signal.aborted)throw new AdminApiError('scope')
      return result
    }catch(error){
      if(!deps.current(scope)||options.signal?.aborted)throw new AdminApiError('scope')
      if(error instanceof AdminApiError)deps.reject(scope,error)
      throw error
    }
  }
  return {
    get<T>(path:AdminPath,o:ReadOptions<T>){if(path==='/auth/me')throw new AdminApiError('protocol')
      return request(deps.capture(),'GET',pathFor('GET',path,o.query),o.decode,{signal:o.signal})},
    prepareWrite<T>(method:'POST',path:AdminPath,o:WriteOptions<T>){
      if(path==='/auth/logout')throw new AdminApiError('protocol')
      const scope=deps.capture(),url=pathFor(method,path,o.query),body=businessBody(path,o.body),key=crypto.randomUUID(),decode=o.decode
      const userSave=path==='/ops/manage/users/save'
      const userStepUp=userSave&&Object.hasOwn(JSON.parse(body!),'password')
      const enrolling=path==='/auth/finance-enrollment'
      const rotates=enrolling||path==='/admins'||path==='/auth/change-password'||inPath('/admins/'+id+'/reset',path)
      const protectedRoute=rotates||inPath('/admins/'+id+'/(?:access|retire)',path)
      return {
        key,
        run:(signal,currentPassword,newPassword,enrollmentCode)=>{
          if(userSave&&userStepUp!==(currentPassword!==undefined))throw new AdminApiError('protocol')
          if(enrolling!==(enrollmentCode!==undefined))throw new AdminApiError('protocol')
          if(rotates!==(newPassword!==undefined)||((protectedRoute||newPassword!==undefined)&&!currentPassword))
            throw new AdminApiError('protocol')
          let wire=body
          if(currentPassword!==undefined){
            if(!currentPassword||typeof currentPassword!=='string'||new TextEncoder().encode(currentPassword).length>72)
              throw new AdminApiError('protocol')
            const snapshot:unknown=body===undefined?{}:JSON.parse(body)
            if(!snapshot||typeof snapshot!=='object'||Array.isArray(snapshot))throw new AdminApiError('protocol')
            wire=bodyOf({...snapshot,currentPassword,newPassword,enrollmentCode},true)
          }
          return request(scope,method,url,decode,{key,body:wire,signal})
        },
      }
    },
  }
}
// Identity operations are separately fixed to these three routes; login can never carry a bearer.
export function identityApi(fetcher:typeof fetch=fetch){
  return {
    login<T>(username:string,password:string,decode:Decode<T>,signal:AbortSignal){
      return send(fetcher,prefix+'/auth/login','POST',decode,{body:bodyOf({username,password},true),key:crypto.randomUUID(),signal})
    },
    me<T>(token:string|undefined,decode:Decode<T>,signal:AbortSignal){
      return send(fetcher,prefix+'/auth/me','GET',decode,{token,signal})
    },
    logout(token:string|undefined,signal:AbortSignal){
      return send(fetcher,prefix+'/auth/logout','POST',value=>{
        if(!value||typeof value!=='object'||(value as Record<string,unknown>).revoked!==true)throw new Error()
        return true
      },{token,key:crypto.randomUUID(),signal})
    },
  }
}
