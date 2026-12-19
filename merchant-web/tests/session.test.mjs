
import assert from 'node:assert/strict'
import {resolveObjectURL} from 'node:buffer'
import {test} from 'node:test'
import {createSession} from '../src/core/session.ts'
import {merchantRequestAllowed} from '../src/core/bridge.ts'
import {merchantId} from '../src/core/decimal.ts'

const first='9007199254740993', second='9223372036854775807'
const ok=data=>Response.json({code:200,data})
const staff=(clubId,permissions=['orders.read','cs.lock'])=>({clubId,staffId:'471',name:'测试员工',status:'ON_DUTY',owner:0,official:false,permissions})
const login=()=>ok({expiresIn:120,clubs:[{clubId:first,clubName:'测试一'},{clubId:second,clubName:'测试二'}]})
test('session store never selects an ambiguous club, aborts old identity and revokes leases on switch',async()=>{
  let firstResponse, delay=true
  const store=createSession(async(path,ops)=>{
    const headers=new Headers(ops.headers)
    if(path.endsWith('/password-login')) {assert.equal(headers.has('X-Club-Id'),false);return login()}
    if(path.endsWith('/logout')) {
      assert.equal(headers.has('Authorization'),false)
      assert.equal(headers.has('X-Club-Id'),false)
      return ok({revoked:true})
    }
    assert.ok(path.endsWith('/web/me'))
    const clubId=headers.get('X-Club-Id')
    if(clubId===first&&delay) return new Promise(r=>{firstResponse=r})
    return ok(staff(clubId))
  })
  try {
    await store.login('1234567','test password')
    assert.equal(store.loggedIn.value,true)
    assert.equal(store.session.value,null)
    const stale=store.switchClub(merchantId(first))
    await store.switchClub(merchantId(second))
    firstResponse(ok(staff(first)))
    await assert.rejects(stale,e=>e.kind==='scope')
    assert.equal(store.session.value.clubId,second)
    assert.equal('token' in store.session.value,false)
    assert.equal(store.can('orders.read'),true)
    const oldEpoch=store.session.value.epoch
    const url=store.leaseBlob(new Blob(['test']))
    assert.ok(resolveObjectURL(url))
    delay=false
    await store.switchClub(merchantId(first))
    assert.notEqual(store.session.value.epoch,oldEpoch)
    assert.equal(resolveObjectURL(url),undefined)
  } finally {await store.logout()}
  assert.equal(store.session.value,null)
  assert.equal(store.loggedIn.value,false)
})
test('authorization refresh makes removed grants unavailable and invalidates prepared actions',async()=>{
  let permissions=['orders.read']
  let writes=0
  const store=createSession(async(path,ops)=>{
    if(path.endsWith('/password-login')) return login()
    if(path.endsWith('/logout')) return ok({revoked:true})
    if(path.endsWith('/web/me')) return ok(staff(new Headers(ops.headers).get('X-Club-Id'),permissions))
    writes++
    return ok(null)
  })
  try {
    await store.login('1234567','test password')
    await store.switchClub(merchantId(first))
    const m=store.api.prepareWrite('POST','/orders/proxy',{decode:()=>undefined,body:{}})
    assert.equal(store.can('orders.read'),true)
    permissions=[]
    await store.refreshIdentity()
    assert.equal(store.can('orders.read'),false)
    await assert.rejects(m.run(),e=>e.kind==='scope')
    await assert.rejects(store.openChat(),e=>e.code===40302)
    assert.equal(writes,0)
  } finally {await store.logout()}
})

test('employee phone and short ID reuse the same credential-free merchant login request path',async()=>{
  const calls=[]
  const host='127.0.0.1:4179'
  const store=createSession(async(url,init)=>{
    if(url.endsWith('/logout'))return ok({revoked:true})
    assert.equal(url,'/merchant-api/v1/auth/password-login')
    const headers=new Headers(init.headers)
    assert.equal(headers.has('Authorization'),false)
    assert.equal(headers.has('X-Club-Id'),false)
    assert.equal(init.credentials,'same-origin')
    assert.equal(merchantRequestAllowed(init.method,url,{...Object.fromEntries(headers),host,origin:'http://'+host,
      'content-length':String(Buffer.byteLength(init.body))},4179),true)
    calls.push(JSON.parse(init.body))
    return login()
  })
  try {
    await assert.rejects(store.login('00000000000','test password'),e=>e.code===40000)
    await store.login(' 13800000000 ','test password')
    await store.logout()
    await store.login('1380000','test password')
    assert.deepEqual(calls,[{phone:'13800000000',password:'test password'},{shortId:'1380000',password:'test password'}])
  }finally{await store.logout()}
})

test('merchant restores a Cookie-backed account and sends no JS credential on scoped reads or logout',async()=>{
  const calls=[]
  const store=createSession(async(url,init)=>{
    const h=new Headers(init.headers)
    assert.equal(h.has('Authorization'),false)
    assert.equal(init.credentials,'same-origin')
    calls.push([url,h.get('X-Club-Id')])
    if(url.endsWith('/session'))return ok({expiresIn:120,clubs:[{clubId:first,clubName:'测试门店'}]})
    if(url.endsWith('/web/me'))return ok(staff(first))
    if(url.endsWith('/orders'))return ok({items:[]})
    if(url.endsWith('/logout'))return ok({revoked:true})
    assert.fail('Unexpected endpoint')
  })
  try{
    assert.equal(await store.restore(),true)
    await store.api.get('/orders',{decode:x=>x})
  }finally{await store.logout()}
  assert.deepEqual(calls,[['/merchant-api/v1/auth/session',null],['/merchant-api/v1/web/me',first],
    ['/merchant-api/v1/orders',first],['/merchant-api/v1/auth/logout',null]])
})
