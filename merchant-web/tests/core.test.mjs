
import assert from 'node:assert/strict'
import {test} from 'node:test'
import {bps,cents,centsInput,cursor,formatCents,merchantId} from '../src/core/decimal.ts'
import {ApiError,accountWire,createMerchantApi,pathFor} from '../src/core/api.ts'
import {allowed,matchRoute,routeHash,validateRoutes} from '../src/core/routes.ts'

const ok = value => Response.json({code:200,message:'OK',data:value})
function harness(fetcher) {
  let ac = new AbortController()
  let scope={token:'session.opaque',clubId:merchantId('9007199254740993'),signal:ac.signal,epoch:1}
  const errors=[]
  const api=createMerchantApi({
    capture:()=>scope,current:s=>s===scope&&!s.signal.aborted,reject:(s,e)=>errors.push([s.epoch,e.code]),fetcher,
  })
  return {api,errors,switchScope() {
    ac.abort()
    ac=new AbortController()
    scope={token:'session.opaque',clubId:merchantId('9223372036854775807'),signal:ac.signal,epoch:scope.epoch+1}
  }}
}
test('canonical IDs, signed cents, precision and bps',()=>{
  assert.equal(merchantId('9007199254740993'),'9007199254740993')
  assert.equal(formatCents('9223372036854775807'),'92233720368547758.07')
  assert.equal(formatCents('-9223372036854775808'),'-92233720368547758.08')
  assert.equal(formatCents('-1'),'-0.01')
  assert.equal(cursor('0'),'0')
  assert.equal(cents('-1'),'-1')
  assert.equal(bps(600),600)
  for(const v of ['0','01','-1',9007199254740993,'9223372036854775808','1e3','1.0',' -1','1\n']) assert.throws(()=>merchantId(v))
  for(const v of [1,'-1','-0','+1','0001','0\n']) assert.throws(()=>centsInput(v))
  for(const v of [-1,1.5,10001,'600']) assert.throws(()=>bps(v))
})
test('paths and query strings are normalized only inside the intended API',()=>{
  assert.equal(pathFor('/orders',{search:'小周 & other'}),'/merchant-api/v1/orders?search=%E5%B0%8F%E5%91%A8+%26+other')
  assert.equal(pathFor('/merchant-api/v1/media/library/456',undefined,true),'/merchant-api/v1/media/library/456')
  for(const p of ['https://example.invalid/a','//example.invalid','/../auth/logout','/%2Fadmin','/a#x','/a?x=1','/merchant-api/v1/orders','/a\\x','/a/']) assert.throws(()=>pathFor(p))
  assert.throws(()=>pathFor('/orders',{id:9223372036854775807}))
})
test('signed request snapshots JSON and Idempotency-Key across explicit same-action retry',async()=>{
  const observed=[]
  let count=0
  const {api}=harness(async (url,options)=>{
    observed.push({url,options,headers:new Headers(options.headers)})
    if(++count===1) throw new Error('offline')
    return ok({id:'9223372036854775807'})
  })
  const body={orderId:'9007199254740993',priceCents:'1234'}
  const m=api.prepareWrite('POST','/orders/proxy',{body,decode:value=>merchantId(value.id)})
  body.orderId='123';body.priceCents='0'
  await assert.rejects(m.run(),e=>e.kind==='transport')
  assert.equal(await m.run(),'9223372036854775807')
  assert.equal(observed.length,2)
  assert.equal(observed[0].url,'/merchant-api/v1/orders/proxy')
  for(const call of observed) {
    assert.equal(call.options.body,'{"orderId":"9007199254740993","priceCents":"1234"}')
    assert.equal(call.headers.get('Idempotency-Key'),m.key)
    assert.equal(call.headers.get('X-Club-Id'),'9007199254740993')
    assert.equal(call.headers.get('Authorization'),'Bearer session.opaque')
    assert.equal(call.headers.get('X-Client-Type'),'MERCHANT_WEB')
    assert.equal(call.headers.get('X-Workspace-Mode'),'MERCHANT_MODE')
    assert.equal(call.options.credentials,'same-origin')
    assert.equal(call.options.mode,'same-origin')
    assert.equal(call.options.redirect,'error')
    assert.equal(call.options.cache,'no-store')
    assert.equal(call.options.referrerPolicy,'strict-origin')
  }
  assert.notEqual(api.prepareWrite('POST','/orders/proxy',{body,decode:()=>undefined}).key,m.key)
})
test('in-flight scope invalidation prevents rendering stale data and never resends on another tenant',async()=>{
  let emit
  let calls=0
  const {api,switchScope}=harness(async()=>{calls++;return new Promise(resolve=>{emit=resolve})})
  const m=api.prepareWrite('POST','/orders/proxy',{body:{},decode:v=>v})
  const old=m.run()
  assert.equal(m.run(),old)
  switchScope()
  emit(ok({private:'only previous tenant'}))
  await assert.rejects(old,e=>e.kind==='scope')
  await assert.rejects(m.run(),e=>e.kind==='scope')
  assert.equal(calls,1)
})
test('auth uses no guessed club and same-session errors ignore server strings',async()=>{
  const data=await accountWire('/auth/password-login',{method:'POST',key:'one',body:{shortId:'1234567',password:'test-only'},
    decode:v=>v,fetcher:async(url,o)=>{
      assert.equal(url,'/merchant-api/v1/auth/password-login')
      const headers=new Headers(o.headers)
      assert.equal(headers.has('Authorization'),false)
      assert.equal(headers.has('X-Club-Id'),false)
      assert.equal(headers.get('Idempotency-Key'),'one')
      return ok({shortId:'1234567'})
    }})
  assert.equal(data.shortId,'1234567')
  const {api,errors}=harness(async()=>Response.json({code:40302,data:null,message:'raw message not shown'},{status:403}))
  await assert.rejects(api.get('/finance',{decode:v=>v}),e=>e instanceof ApiError&&e.code===40302&&e.status===403&&!e.message.includes('raw'))
  assert.deepEqual(errors,[[1,40302]])
})
test('binary loader takes only approved types and never sends auth to public media',async()=>{
  let calls=0
  const uri='/media/public/'+'a'.repeat(64)+'.png'
  const {api}=harness(async(url,o)=>{
    calls++
    assert.equal(url,uri)
    const h=new Headers(o.headers)
    assert.equal(h.has('Authorization'),false)
    assert.equal(h.has('X-Club-Id'),false)
    return new Response(new Uint8Array([0,1,2,3,4]),{headers:{'Content-Type':'image/png'}})
  })
  const opts={contentTypes:['image/png'],maxBytes:5}
  assert.equal((await api.download(uri,opts)).size,5)
  await assert.rejects(api.download(uri,{...opts,maxBytes:4}),e=>e.kind==='protocol')
  await assert.rejects(api.download(uri,{...opts,contentTypes:['image/svg+xml']}),e=>e.kind==='protocol')
  assert.equal(calls,2)
})
test('route registries validate duplicates, tenant-class permissions, strict dynamic IDs',()=>{
  const r={id:'m2.detail',path:'/m2/orders/:id',title:'订单',access:{allOf:['orders.read']},load:async()=>({default:{}})}
  const root={id:'m2.list',path:'/m2/orders/list',title:'列表',navLabel:'列表',access:{anyOf:['orders.read','orders.manage']},load:r.load}
  const items=[r,root]
  validateRoutes(items)
  assert.throws(()=>validateRoutes([r,{...r,path:'/m2/orders/:other',id:'m2.other'}]))
  assert.equal(allowed(r.access,null),false)
  assert.equal(allowed(r.access,{owner:true,permissions:[]}),false)
  assert.equal(allowed(root.access,{owner:false,permissions:['orders.manage']}),true)
  assert.equal(matchRoute('#/m2/orders/list',items)?.id,'m2.list')
  const h=routeHash(r,{params:{id:'9223372036854775807'},query:{tab:'history'}})
  assert.equal(matchRoute(h,items)?.params.id,'9223372036854775807')
  assert.equal(matchRoute('#/m2/orders/1?authToken=hidden',items),null)
  assert.equal(matchRoute('#/m2/orders/01',items),null)
})
test('multipart request stores a snapshot and lets fetch set Content-Type',async()=>{
  const {api}=harness(async(url,o)=>{
    assert.equal(url,'/merchant-api/v1/media?scope=CHAT')
    assert.equal(new Headers(o.headers).has('Content-Type'),false)
    assert.equal(o.body.get('file').name,'upload.png')
    assert.equal(o.body.get('note'),'initial')
    return ok({id:'95'})
  })
  const data=new FormData()
  data.append('file',new Blob([new Uint8Array([1,2])],{type:'image/png'}),'upload.png')
  data.append('note','initial')
  const action=api.prepareWrite('POST','/media',{body:data,query:{scope:'CHAT'},decode:v=>merchantId(v.id)})
  data.set('note','changed');data.delete('file')
  assert.equal(await action.run(),'95')
})
