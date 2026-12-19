import test from 'node:test'
import assert from 'node:assert/strict'
import { AdminApiError,createAdminApi,pathFor } from '../src/core/api.ts'
import { createAdminSession } from '../src/core/session.ts'
import { allowed,locate,toHash,validateRoutes,groups } from '../src/core/routes.ts'
import { bridgeAllowed } from '../src/core/bridge.ts'
import { cents,formatCents,adminId,platformClubScope } from '../src/core/decimal.ts'

const token='paw_'+'x'.repeat(43)
function response(data,code=200){return new Response(JSON.stringify({code,data}),{
  status:code===200?200:Math.floor(code/100),headers:{'Content-Type':'application/json'},
})}
test('admin browser API rejects direct-only or malformed paths and secret queries',()=>{
  for(const [verb,path] of [['GET','/account-closures/123'],['POST','/ops/governance/intakes/7/open'],
    ['POST','/ops/clubs/1/payment-config-versions'],['POST','/ops/promotions/7/pay'],
    ['GET','/merchant-api/v1/web/me'],['GET','//api.invalid/roles'],['GET','/ops/../roles'],
    ['POST','/ops/account-closures/8/approve'],['GET','/ops/video/8']])assert.throws(()=>pathFor(verb,path),AdminApiError)
  assert.throws(()=>pathFor('GET','/ops/media',{proof:'ABC'}),AdminApiError)
  assert.throws(()=>pathFor('POST','/ops/agreements',{clubId:'3'}),AdminApiError)
  assert.equal(pathFor('GET','/ops/clubs/31/payments',{page:2}),'/platform-api/v1/ops/clubs/31/payments?page=2')
  assert.equal(pathFor('POST','/ops/lifecycle/clubs/9007199254740995/referrals/5'),'/platform-api/v1/ops/lifecycle/clubs/9007199254740995/referrals/5')
  for(const id of ['01','0','9223372036854775808'])assert.throws(()=>pathFor('POST','/ops/lifecycle/clubs/'+id+'/referrals/5'))
  assert.throws(()=>pathFor('POST','/ops/lifecycle/clubs/7/referrals/5',{clubId:7}))
  assert.throws(()=>pathFor('POST','/ops/payment-change-requests/5/receipt',{clubId:'7'}))
})
test('fresh login and role refresh stay Cookie-only while new grants rotate scope',async t=>{
  const received=[]
  const expiresAt=new Date(Date.now()+180000).toISOString()
  const base={actorId:'9007199254740997',roles:['OPS_CHECKER'],permissions:['A11.read','A11.approve'],expiresAt,tokenType:'PLATFORM_ADMIN_TOKEN'}
  const app=createAdminSession(async(url,init)=>{
    const h=init.headers
    received.push({url,init})
    assert.equal(h.get('X-Client-Type'),'PLATFORM_WEB')
    assert.equal(h.has('X-Club-Id'),false)
    assert.equal(h.has('X-Workspace-Mode'),false)
    assert.equal(init.referrerPolicy,'strict-origin')
    assert.equal(init.mode,'same-origin')
    assert.equal(init.redirect,'error')
    assert.equal(init.credentials,'same-origin')
    assert.equal(h.has('Authorization'),false)
    if(url.endsWith('/auth/login'))return response(base)
    if(url.endsWith('/auth/me'))return response({...base,permissions:['A11.read']})
    return response({revoked:true})
  })
  t.after(()=>app.clear())
  await app.login('ops_a','temporary test phrase')
  const old=app.session.value.epoch
  assert.equal(app.session.value.actorId,'9007199254740997')
  assert.equal(Object.hasOwn(app.session.value,'token'),false)
  const mutation=app.api.prepareWrite('POST','/ops/publishing/closures',{body:{requestId:'9',accept:true},decode:v=>v})
  await app.refreshIdentity()
  assert.equal(app.can('A11.approve'),false)
  assert.ok(app.session.value.epoch>old)
  await assert.rejects(mutation.run(undefined,'test credential'),e=>e.kind==='scope')
  assert.equal(received.length,2)
  await app.logout()
  assert.equal(app.session.value,null)
})
test('same idempotency key and snapshotted body are reused; the current password is never retained for retries',async()=>{
  const life=new AbortController(),scope={token,epoch:1,signal:life.signal}
  const calls=[]
  const api=createAdminApi({capture:()=>scope,current:()=>!life.signal.aborted,reject(){},fetcher:async(url,init)=>{
    calls.push({url,key:init.headers.get('Idempotency-Key'),proof:init.headers.get('X-Operator-Proof'),body:init.body})
    return response({ok:true})
  }})
  const payload={id:'9223372036854775807',accept:true}
  const write=api.prepareWrite('POST','/ops/publishing/words',{body:payload,decode:v=>v})
  payload.accept=false
  await write.run(undefined,'first-try-only')
  await write.run()
  assert.deepEqual(calls.map(c=>c.key),[write.key,write.key])
  assert.deepEqual(calls.map(c=>c.proof),[null,null])
  assert.deepEqual(JSON.parse(calls[0].body),{...payload,accept:true,currentPassword:'first-try-only'})
  assert.deepEqual(JSON.parse(calls[1].body),{...payload,accept:true})
  assert.ok(!calls[0].url.includes('first-try-only'))
  assert.throws(()=>api.prepareWrite('POST','/ops/publishing/words',{body:{operatorProof:'x'},decode:v=>v}))
})
test('stale response is not committed across a session epoch and never rendered with dropped authority',async()=>{
  let resolve
  const abort=new AbortController(),scope={token,epoch:1,signal:abort.signal}
  const api=createAdminApi({capture:()=>scope,current:()=>!abort.signal.aborted,reject(){},fetcher:()=>new Promise(ok=>{resolve=ok})})
  const loading=api.get('/ops/publishing/media',{query:{clubId:'2',kind:'STORE'},decode:v=>v})
  abort.abort()
  resolve(response({items:[]}))
  await assert.rejects(loading,e=>e.kind==='scope')
})
test('groups, permissions, and decimal value display do not spill route credentials',()=>{
  const row={id:'a7.media',path:'/a7/media/:id',title:'复核',access:{allOf:['A7.read']},load:()=>Promise.resolve({default:{}})}
  assert.equal(groups.length,7)
  validateRoutes([row])
  assert.throws(()=>validateRoutes([row,row]))
  assert.equal(allowed(row.access,['A7.write']),false)
  const hash=toHash(row,{params:{id:'9007199254740993'}})
  assert.equal(locate(hash,[row]).params.id,'9007199254740993')
  assert.equal(locate(hash+'?proof=abc',[row]),null)
  assert.equal(formatCents(cents('-9007199254740993')),'-90071992547409.93')
  assert.throws(()=>adminId(9007199254740993))
})

test('development proxy rejects direct-only paths and query parameters on referral writes',()=>{
  assert.equal(bridgeAllowed('POST','/platform-api/v1/auth/login'),true)
  assert.equal(bridgeAllowed('POST','/platform-api/v1/auth/login?x='),false)
  assert.equal(bridgeAllowed('POST','/platform-api/v1/ops/lifecycle/clubs/9/referrals/5'),true)
  assert.equal(bridgeAllowed('POST','/platform-api/v1/ops/lifecycle/clubs/9/referrals/5?clubId=9'),false)
  assert.equal(bridgeAllowed('POST','/platform-api/v1/ops/clubs/5/payment-config-versions/2/activate'),false)
  assert.equal(bridgeAllowed('GET','/platform-api/v1/ops/publishing/media?clubId=2&kind=STORE'),true)
})

test('current password lives only on one HTTPS body and never becomes a header, reusable intent or query',async()=>{
  const calls=[],controller=new AbortController(),scope={token,epoch:1,signal:controller.signal}
  const api=createAdminApi({capture:()=>scope,current:()=>true,reject(){},fetcher:async(url,request)=>{
    calls.push({url,request})
    return response({ok:true})
  }})
  const current=crypto.randomUUID()+'.'+crypto.randomUUID().slice(0,6)+'.'+crypto.randomUUID().slice(0,6)
  const next=crypto.randomUUID()
  const rotate=api.prepareWrite('POST','/auth/change-password',{body:{},decode:v=>v})
  await rotate.run(undefined,current,next)
  assert.equal(calls.length,1)
  assert.deepEqual(JSON.parse(calls[0].request.body),{currentPassword:current,newPassword:next})
  assert.equal(calls[0].request.headers.has('X-Operator-Proof'),false)
  for(const secret of [current,next]){
    assert.ok(!calls[0].url.includes(secret))
    assert.ok(!JSON.stringify([...calls[0].request.headers]).includes(secret))
    assert.ok(!JSON.stringify(rotate).includes(secret))
  }
  assert.throws(()=>rotate.run(),AdminApiError)
  assert.throws(()=>api.prepareWrite('POST','/admins',{body:{currentPassword:current},decode:v=>v}),AdminApiError)
  assert.throws(()=>pathFor('GET','/admins',{currentPassword:current}),AdminApiError)
  assert.throws(()=>pathFor('GET','/admins/123/reset'),AdminApiError)
  assert.throws(()=>pathFor('POST','/admins/123/promote'),AdminApiError)
  for(const suffix of ['access','reset','retire'])
    assert.equal(pathFor('POST','/admins/123/'+suffix),'/platform-api/v1/admins/123/'+suffix)
})

test('a provisional account never exposes business grants before changing password',async t=>{
  const metadata={actorId:'301',tokenType:'PLATFORM_ADMIN_TOKEN',roles:['AUDITOR'],
    expiresAt:new Date(Date.now()+180000).toISOString(),passwordChangeRequired:true,independent:true}
  let invalid=true
  const app=createAdminSession(async()=>response({...metadata,permissions:invalid?['A12.read']:[]}))
  t.after(()=>app.clear())
  await assert.rejects(app.login('auditor',crypto.randomUUID()),AdminApiError)
  assert.equal(app.session.value,null)
  invalid=false
  await app.login('auditor',crypto.randomUUID())
  assert.equal(app.session.value.passwordChangeRequired,true)
  assert.equal(app.can('A12.read'),false)
})

test('financial onboarding never snapshots a receipt code in a prepared action',async()=>{
  const scope={token,epoch:3,signal:new AbortController().signal}
  const code=crypto.randomUUID(),current=crypto.randomUUID(),fresh=crypto.randomUUID()
  const api=createAdminApi({capture:()=>scope,current:()=>true,reject(){},fetcher:async(url,init)=>{
    assert.equal(url,'/platform-api/v1/auth/finance-enrollment')
    assert.deepEqual(JSON.parse(init.body),{currentPassword:current,newPassword:fresh,enrollmentCode:code})
    assert.ok(!JSON.stringify([...init.headers]).includes(code))
    return response({revoked:true})
  }})
  const action=api.prepareWrite('POST','/auth/finance-enrollment',{body:{},decode:v=>v})
  assert.throws(()=>action.run(undefined,current,fresh),AdminApiError)
  assert.throws(()=>api.prepareWrite('POST','/auth/finance-enrollment',{body:{enrollmentCode:code},decode:v=>v}),AdminApiError)
  await action.run(undefined,current,fresh,code)
  assert.ok(!JSON.stringify(action).includes(code))
})

test('cookie-backed session restores across page reload without placing token in JS storage',async t=>{
  const expiresAt=new Date(Date.now()+86400000).toISOString()
  const base={actorId:'9223372036854775807',roles:['SUPER_ADMIN'],permissions:['A1.read','A1.write','A10.read'],expiresAt,tokenType:'PLATFORM_ADMIN_TOKEN',independent:true}
  const seen=[]
  const app=createAdminSession(async(url,init)=>{
    seen.push({url,credentials:init.credentials,auth:init.headers.get('Authorization')})
    if(url.endsWith('/auth/me'))return response(base)
    return response({items:[]})
  })
  t.after(()=>app.clear())
  assert.equal(await app.restore(),true)
  assert.equal(app.session.value.actorId,'9223372036854775807')
  await app.api.get('/ops/manage/app/settings',{decode:v=>v})
  assert.equal(seen[0].credentials,'same-origin')
  assert.equal(seen[0].auth,null)
  assert.equal(seen[1].auth,null)
})

test('app banner, shortcut and notice writes preserve a 64-bit tenant ID and global zero on the wire',async()=>{
  const sent=[]
  const scope={token:'__cookie__',epoch:1,signal:new AbortController().signal}
  const api=createAdminApi({capture:()=>scope,current:()=>true,reject(){},fetcher:async(url,init)=>{
    assert.equal(init.headers.has('Authorization'),false)
    sent.push([url,JSON.parse(init.body).clubId])
    return response({ok:true})
  }})
  for(const r of ['banners','shortcuts','notices']){
    for(const clubId of ['0','9007199254740993','9223372036854775807']){
      const path='/ops/manage/app/'+r+'/save'
      await api.prepareWrite('POST',path,{body:{clubId:platformClubScope(clubId)},decode:x=>x}).run()
      assert.deepEqual(sent.at(-1),['/platform-api/v1'+path,clubId])
    }
  }
  for(const v of ['-1','01','9223372036854775808',5])assert.throws(()=>platformClubScope(v))
})
