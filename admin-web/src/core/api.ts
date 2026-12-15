import {allowed as catalogAllowed} from '../modules/catalog/allowlist.ts'
import {allowed as financeAllowed} from '../modules/finance/allowlist.ts'
import {allowed as safetyAllowed} from '../modules/safety/allowlist.ts'

export type AdminPath = `/${string}`
export type Query = Readonly<Record<string,string|number|boolean|null|undefined>>
export type Decode<T> = (value: unknown) => T
export interface ReadOptions<T>{ decode:Decode<T>; query?:Query; signal?:AbortSignal }
export interface WriteOptions<T>{ decode:Decode<T>; body?:unknown; query?:Query; releaseCopy?:true }
export interface Mutation<T>{
  readonly key:string
  run(signal?:AbortSignal,currentPassword?:string,newPassword?:string,enrollmentCode?:string):Promise<T>
  runLegacyProof(signal:AbortSignal|undefined,proof:string):Promise<T>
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
const posts=new Set(['maintenance','demo','media','compliance','words','restrictions','versions','domains','agreements','account-closures'])
const reads=new Set(['dashboard','demo','media','compliance','safety','delivery','agreements','account-closures',
  'intakes','clubs','closures','fees','checks','ledger','exceptions','levels','promoters','settlements','invoices','payment-change-requests',
  'fees/proposals','levels/proposals','promoters/proposals','invoices/proposals'])
// List each reviewed module explicitly. The Vite bridge reuses pathFor without a second route grammar.
type RouteMatch = (method:'GET'|'POST',path:string)=>readonly string[]|undefined
const modules:readonly RouteMatch[]=[
  catalogAllowed,
  financeAllowed,
  safetyAllowed,
]
function allowed(method:'GET'|'POST',path:string):boolean {
  if(method==='GET') {
    return ['/auth/me','/roles','/admins','/admin-role-requests','/audit-logs'].includes(path) ||
      (path.startsWith('/ops/') && reads.has(path.slice(5))) ||
      inPath('/ops/clubs/'+id+'/payments',path)
  }
  return path==='/auth/logout' || path==='/auth/change-password' || path==='/auth/finance-enrollment' || path==='/admins' ||
    inPath('/admins/'+id+'/(?:access|reset|retire)',path) ||
    (path.startsWith('/ops/') && posts.has(path.slice(5))) ||
    /^\/ops\/(?:A1|A3-B|A7|A8|A9|A10|A11)\/review$/.test(path) ||
    inPath('/admins/'+id+'/role-requests',path) ||
    inPath('/admin-role-requests/'+id+'/approve',path) ||
    inPath('/ops/(?:fees|levels|promoters|invoices)/'+ '(?:0|'+id+')'+'/proposals',path) ||
    inPath('/ops/(?:fees|levels|promoters|invoices)/proposals/'+id+'/review',path) ||
    inPath('/ops/payment-change-requests/'+id+'/receipt',path)
}
const queryParameters: Readonly<Record<string,readonly string[]>>={
  '/admins':['after','limit'],'/admin-role-requests':['after','limit'],'/audit-logs':['before','actor','permission','module','from','until','limit'],
  '/ops/media':['clubId'],'/ops/compliance':['clubId','date'],'/ops/account-closures':['after'],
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
function validQuery(key:string,value:string):boolean {
  switch(key){
    case 'clubId':case 'revision':case 'itemId':case 'signalId':case 'requestId':
      return boundedInteger(value,1n,9223372036854775807n)
    case 'after':case 'before':case 'actor':
      return boundedInteger(value,0n,9223372036854775807n)
    case 'from':case 'until':
      return boundedInteger(value,0n,253402300799n)
    case 'page':
      return boundedInteger(value,1n,1000000n)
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
  const receipt=method==='POST'&&inPath('/ops/payment-change-requests/'+id+'/receipt',path)
  const fields=byModule??(receipt?['clubId']:queryParameters[path] || ((path.startsWith('/ops/')&&paged.has(path.slice(5)))||
    inPath('/ops/clubs/'+id+'/payments',path)?['page']:[]))
  for(const [k,v] of Object.entries(query||{})) {
    if(v==null)continue
    if((method!=='GET'&&!receipt)||!fields.includes(k)||!['string','number','boolean'].includes(typeof v)||
      (typeof v==='number'&&!Number.isSafeInteger(v))||!validQuery(k,String(v)))throw new AdminApiError('protocol')
    q.append(k,String(v))
  }
  if(receipt&&(q.size!==1||!inPath(id,q.get('clubId')??'')||typeof query?.clubId!=='string'||
     (query.clubId.length===19&&query.clubId>'9223372036854775807')))throw new AdminApiError('protocol')
  return prefix+path+(q.size?'?'+q.toString():'')
}
interface Scope {token:string;epoch:number;signal:AbortSignal}
interface ApiDeps {capture():Scope; current(scope:Scope):boolean; reject(scope:Scope,e:AdminApiError):void; fetcher?:typeof fetch}
const tokenPattern=/^paw_[A-Za-z0-9_-]{43}$/
const proofPattern=/^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/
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
async function send<T>(fetcher:typeof fetch,url:string,method:'GET'|'POST',decode:Decode<T>,o:{
  token?:string; key?:string; body?:string; signal?:AbortSignal; proof?:string; releaseCopy?:true
}):Promise<T>{
  const headers=new Headers({Accept:'application/json','X-Client-Type':'PLATFORM_WEB'})
  if(o.token) {
    if(!tokenPattern.test(o.token))throw new AdminApiError('scope')
    headers.set('Authorization','Bearer '+o.token)
  }
  if(o.key)headers.set('Idempotency-Key',o.key)
  if(o.body!==undefined)headers.set('Content-Type',o.releaseCopy?
    'application/vnd.delta.release-draft+json':'application/json;charset=UTF-8')
  if(o.proof!==undefined) {
    if(method!=='POST'||o.proof.length>4096||!proofPattern.test(o.proof))throw new AdminApiError('business',40100,401)
    headers.set('X-Operator-Proof',o.proof)
  }
  let response:Response
  try{
    response=await fetcher(url,{method,headers,body:o.body,signal:o.signal,mode:'same-origin',
      credentials:'omit',referrerPolicy:'strict-origin',cache:'no-store',redirect:'error'})
  }catch{
    if(o.signal?.aborted)throw new AdminApiError('scope')
    throw new AdminApiError('transport')
  }
  return envelope(response,decode)
}
export function createAdminApi(deps:ApiDeps):AdminApi {
  const fetcher=deps.fetcher??fetch
  async function request<T>(scope:Scope,method:'GET'|'POST',url:string,decode:Decode<T>,options:{
    key?:string;body?:string;signal?:AbortSignal;proof?:string;releaseCopy?:true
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
      if(path==='/auth/logout'||(o.releaseCopy&&(path!=='/ops/versions'||!o.body)))throw new AdminApiError('protocol')
      const scope=deps.capture(),url=pathFor(method,path,o.query),body=bodyOf(o.body),key=crypto.randomUUID(),decode=o.decode
      const releaseCopy=o.releaseCopy
      const enrolling=path==='/auth/finance-enrollment'
      const rotates=enrolling||path==='/admins'||path==='/auth/change-password'||inPath('/admins/'+id+'/reset',path)
      const protectedRoute=rotates||inPath('/admins/'+id+'/(?:access|retire)',path)
      return {
        key,
        // Old isolated signatures must never be inferred from the format of a current password.
        runLegacyProof:(signal,proof)=>{
          if(releaseCopy||!/^\/ops\/(?:(?:A1|A3-B|A7|A8|A9|A10|A11)\/review|maintenance|demo|media|compliance|words|restrictions|versions|domains|agreements|account-closures)$/.test(path))
            throw new AdminApiError('protocol')
          return request(scope,method,url,decode,{key,body,signal,proof})
        },
        run:(signal,currentPassword,newPassword,enrollmentCode)=>{
          if(enrolling!==(enrollmentCode!==undefined))throw new AdminApiError('protocol')
          if(rotates!==(newPassword!==undefined)||((protectedRoute||newPassword!==undefined)&&!currentPassword))
            throw new AdminApiError('protocol')
          let wire=body
          if(currentPassword!==undefined){
            if(releaseCopy||!currentPassword||typeof currentPassword!=='string'||new TextEncoder().encode(currentPassword).length>72)
              throw new AdminApiError('protocol')
            const snapshot:unknown=body===undefined?{}:JSON.parse(body)
            if(!snapshot||typeof snapshot!=='object'||Array.isArray(snapshot))throw new AdminApiError('protocol')
            wire=bodyOf({...snapshot,currentPassword,newPassword,enrollmentCode},true)
          }
          return request(scope,method,url,decode,{key,body:wire,signal,releaseCopy})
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
    me<T>(token:string,decode:Decode<T>,signal:AbortSignal){
      return send(fetcher,prefix+'/auth/me','GET',decode,{token,signal})
    },
    logout(token:string,signal:AbortSignal){
      return send(fetcher,prefix+'/auth/logout','POST',value=>{
        if(!value||typeof value!=='object'||(value as Record<string,unknown>).revoked!==true)throw new Error()
        return true
      },{token,key:crypto.randomUUID(),signal})
    },
  }
}
