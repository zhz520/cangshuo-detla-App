
import type {MerchantId} from './decimal.ts'
export type MerchantPath = `/${string}`
export type Query = Readonly<Record<string, string | number | boolean | null | undefined>>
export type Decode<T> = (data: unknown) => T
export type MutationMethod = 'POST' | 'PUT' | 'PATCH' | 'DELETE'
export interface Mutation<T> { readonly key: string; run(signal?: AbortSignal): Promise<T> }
interface ReadOptions<T> {decode: Decode<T>; query?: Query; signal?: AbortSignal}
interface WriteOptions<T> {decode: Decode<T>; query?: Query; body?: unknown}
export interface DownloadOptions {query?: Query; signal?: AbortSignal; contentTypes: readonly string[]; maxBytes: number}
export interface MerchantApi {
  get<T>(path: MerchantPath, o: ReadOptions<T>): Promise<T>
  prepareWrite<T>(method: MutationMethod, path: MerchantPath, o: WriteOptions<T>): Mutation<T>
  download(path: MerchantPath, o: DownloadOptions): Promise<Blob>
}
type ErrorKind = 'business' | 'transport' | 'protocol' | 'scope'
const hints: Record<number, string> = {
  40000: '请检查输入内容', 40100: '请重新登录', 40203: '本店当前不支持此交易', 40300: '此请求不允许',
  40301: '当前门店无权访问', 40302: '权限或在岗状态不足', 40319: '该用户不可购买', 40400: '记录不存在或不可访问',
  40900: '状态已变更，请刷新后确认', 40901: '该达人当前有未完成任务', 40902: '客户已有有效归属',
  40903: '该客户仍在冷却期', 40905: '当前状态或审核身份不满足要求',
  41300: '文件或请求过大', 42900: '操作太频繁，请稍后再试',
}
export class ApiError extends Error {
  readonly kind: ErrorKind
  readonly code: number
  readonly status: number
  constructor(kind: ErrorKind, code = 0, status = 0) {
    super(kind === 'business' ? (hints[code] || '当前操作无法完成') : ({
      transport: '连接中断，请检查网络并确认操作结果',
      protocol: '服务响应格式异常', scope: '当前会话或门店已变更',
    })[kind])
    this.name='ApiError'; this.kind=kind; this.code=code; this.status=status
  }
}
export function readableError(e: unknown): string {
  return e instanceof ApiError ? e.message : '当前操作无法完成'
}
const prefix = '/merchant-api/v1'
const publicAsset = /^\/media\/public\/[0-9a-f]{64}\.(?:jpg|png|wav|m4a)$/
const segment = /^[A-Za-z0-9_-][A-Za-z0-9._-]{0,127}$/
const mimes = new Set(['text/csv','application/octet-stream','image/jpeg','image/png','audio/wav','audio/x-wav','audio/mp4','audio/mpeg','application/pdf'])
const methods = new Set(['POST','PUT','PATCH','DELETE'])
export function pathFor(path: MerchantPath, query?: Query, binary=false): string {
  if (typeof path !== 'string' || !path.startsWith('/')) throw new ApiError('protocol')
  const isPublic = binary && publicAsset.test(path)
  let relative: string = path
  if (!isPublic) {
    if (binary && path.startsWith(prefix+'/')) relative = path.slice(prefix.length)
    if (relative.startsWith(prefix+'/') || relative===prefix || !relative.slice(1).split('/').every(p=>segment.test(p))) throw new ApiError('protocol')
    relative = prefix + relative
  }
  const q = new URLSearchParams()
  for (const [k,v] of Object.entries(query||{})) {
    if (v==null) continue
    if (!segment.test(k)||isPublic||!['number','string','boolean'].includes(typeof v)||(typeof v==='number'&&!Number.isSafeInteger(v))) throw new ApiError('protocol')
    q.append(k,String(v))
  }
  if (relative.toLowerCase().startsWith(prefix+'/reports/analytics') &&
      (binary || relative!==prefix+'/reports/analytics' || !/^days=(7|30)$/.test(q.toString()))) throw new ApiError('protocol')
  return relative + (q.size ? '?'+q.toString() : '')
}
interface RequestBinding {token?: string; clubId?: MerchantId; signal?: AbortSignal}
export interface CommerceScope extends RequestBinding {token:string;clubId:MerchantId;signal:AbortSignal;epoch:number}
interface ApiDependencies {
  capture():CommerceScope
  current(s:CommerceScope):boolean
  reject(s:CommerceScope,error:ApiError):void
  fetcher?:typeof fetch
}
function freezeBody(value: unknown): BodyInit | undefined {
  if (value === undefined) return
  if (value instanceof FormData) {
    const copy=new FormData()
    value.forEach((v,k)=>copy.append(k,v))
    return copy
  }
  try {
    const result=JSON.stringify(value,(_k,v:unknown)=>{
      if(typeof v==='number'&&!Number.isSafeInteger(v)) throw new ApiError('protocol')
      return v
    })
    if(result===undefined) throw new ApiError('protocol')
    return result
  } catch {throw new ApiError('protocol')}
}
export const COOKIE_SESSION = '__cookie__'
function headers(binding:RequestBinding={}, key?:string,body?:BodyInit,accept='application/json'):Headers {
  const h=new Headers({'X-Client-Type':'MERCHANT_WEB','X-Workspace-Mode':'MERCHANT_MODE','X-App-Version':'1.0.0',Accept:accept})
  if (binding.token && binding.token !== COOKIE_SESSION) h.set('Authorization','Bearer '+binding.token)
  if (binding.clubId) h.set('X-Club-Id',binding.clubId)
  if (key) h.set('Idempotency-Key',key)
  if (typeof body==='string') h.set('Content-Type','application/json; charset=UTF-8')
  return h
}
function mime(res:Response):string {return res.headers.get('Content-Type')?.split(';',1)[0]?.trim().toLowerCase()||''}
function discard(res:Response):void { if (res.body) void res.body.cancel().catch(()=>{}) }
async function bounded(res:Response,limit:number):Promise<ArrayBuffer> {
  const len=res.headers.get('Content-Length')
  if (len && (!/^[0-9]+$/.test(len)||Number(len)>limit)) {discard(res);throw new ApiError('protocol')}
  const reader=res.body?.getReader()
  if(!reader) throw new ApiError('protocol')
  const parts:Uint8Array[]=[]
  let total=0
  try {
    for (;;) {
      const {value,done}=await reader.read()
      if(done) break
      total+=value.byteLength
      if(total>limit) throw new ApiError('protocol')
      parts.push(value)
    }
  } catch(e) { void reader.cancel().catch(()=>{}); throw e }
  finally {reader.releaseLock()}
  const buffer=new ArrayBuffer(total), out=new Uint8Array(buffer)
  let offset=0
  for (const part of parts) {out.set(part,offset);offset+=part.length}
  return buffer
}
async function envelope(res:Response):Promise<unknown> {
  if (mime(res)!=='application/json') {
    discard(res)
    if(res.status===401) throw new ApiError('business',40100,401)
    throw new ApiError('protocol',0,res.status)
  }
  const bytes=await bounded(res,8*1024*1024)
  let value:unknown
  try {value=JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(bytes))}
  catch {throw new ApiError('protocol',0,res.status)}
  if (typeof value!=='object'||value===null||!('code' in value)||typeof value.code!=='number'||!Number.isSafeInteger(value.code)) throw new ApiError('protocol',0,res.status)
  if (value.code!==200) throw new ApiError('business',value.code,res.status)
  if (!res.ok||!('data' in value)) throw new ApiError('protocol',0,res.status)
  return value.data
}
interface WireOptions {
  binding?:RequestBinding;key?:string;body?:BodyInit;signal?:AbortSignal;accept?:string;fetcher?:typeof fetch
}
async function wire<T>(url:string,method:string,o:WireOptions, bodyRead:(res:Response)=>Promise<T>):Promise<T> {
  const ss=[o.signal,o.binding?.signal].filter((s):s is AbortSignal=>!!s)
  const signal=ss.length>1?AbortSignal.any(ss):ss[0]
  if (signal?.aborted) throw new ApiError('scope')
  try {
    const res=await (o.fetcher||fetch)(url,{method,
      headers:headers(url.startsWith('/media/public/')?{}:o.binding,o.key,o.body,o.accept),
      body:o.body,signal,mode:'same-origin',redirect:'error',credentials:url.startsWith('/media/public/')?'omit':'same-origin',cache:'no-store',referrerPolicy:'strict-origin',
    })
    if(signal?.aborted) {discard(res);throw new ApiError('scope')}
    const result=await bodyRead(res)
    if(signal?.aborted) throw new ApiError('scope')
    return result
  } catch(e) {
    if(signal?.aborted) throw new ApiError('scope')
    if(e instanceof ApiError) throw e
    throw new ApiError('transport')
  }
}
async function decodeResponse<T>(res:Response, decode:Decode<T>):Promise<T> {
  const data=await envelope(res)
  try{return decode(data)}catch{throw new ApiError('protocol',0,res.status)}
}
export function accountWire<T>(path:'/auth/password-login'|'/auth/logout'|'/auth/session'|'/auth/change-password'|'/web/me',o:{
  method:'GET'|'POST';binding?:RequestBinding;key?:string;body?:unknown;decode:Decode<T>;fetcher?:typeof fetch
}):Promise<T> {return wire(pathFor(path),o.method,{...o,body:freezeBody(o.body)},r=>decodeResponse(r,o.decode))}
export function createMerchantApi(deps:ApiDependencies):MerchantApi {
  async function scoped<T>(s:CommerceScope,fn:()=>Promise<T>):Promise<T> {
    if(!deps.current(s)) throw new ApiError('scope')
    try {
      const v=await fn()
      if(!deps.current(s)) throw new ApiError('scope')
      return v
    } catch(e) {
      if(!deps.current(s)) throw new ApiError('scope')
      if(e instanceof ApiError) deps.reject(s,e)
      throw e
    }
  }
  function guard(url:string):void {
    if(url.startsWith(prefix+'/auth/')||url.split('?')[0]===prefix+'/web/me') throw new ApiError('protocol')
  }
  return {
    async get(path,o) {
      const s=deps.capture(), url=pathFor(path,o.query)
      guard(url)
      if(path==='/reports/analytics' && s.token!==COOKIE_SESSION) throw new ApiError('scope')
      return scoped(s,()=>wire(url,'GET',{binding:s,signal:o.signal,fetcher:deps.fetcher},r=>decodeResponse(r,o.decode)))
    },
    prepareWrite<T>(method:MutationMethod,path:MerchantPath,o:WriteOptions<T>) {
      if(!methods.has(method) || path.startsWith('/reports/analytics')) throw new ApiError('protocol')
      const s=deps.capture(), url=pathFor(path,o.query), key=crypto.randomUUID(), body=freezeBody(o.body), decode=o.decode
      guard(url)
      let pending:Promise<T>|undefined
      return {key,run(signal) {
        if(!deps.current(s)) return Promise.reject(new ApiError('scope'))
        if(pending) return pending
        pending=scoped(s,()=>wire(url,method,{binding:s,key,body,signal,fetcher:deps.fetcher},r=>decodeResponse(r,decode)))
        void pending.then(()=>{pending=undefined},()=>{pending=undefined})
        return pending
      }}
    },
    async download(path,o) {
      const s=deps.capture(), url=pathFor(path,o.query,true)
      guard(url)
      const allowed=[...o.contentTypes], cap=o.maxBytes
      if(!Number.isSafeInteger(cap)||cap<1||cap>32*1024*1024||!allowed.length||!allowed.every(m=>mimes.has(m))) throw new ApiError('protocol')
      return scoped(s,()=>wire(url,'GET',{binding:s,signal:o.signal,accept:allowed.join(', '),fetcher:deps.fetcher},async r=>{
        const type=mime(r)
        if(type==='application/json'||!r.ok) {await envelope(r);throw new ApiError('protocol',0,r.status)}
        if(!allowed.includes(type)) {discard(r);throw new ApiError('protocol',0,r.status)}
        return new Blob([await bounded(r,cap)],{type})
      }))
    },
  }
}
