import assert from 'node:assert/strict'
import {test} from 'node:test'
import {allowed,matchRoute,routeHash} from '../src/core/routes.ts'
import {settingsSections,canInspectStore,canDecideOwnerConsent} from '../src/core/storeSignals.ts'
import {m5Routes} from '../src/features/m5/routes.ts'
import {createSession} from '../src/core/session.ts'
import {merchantId} from '../src/core/decimal.ts'

const settings=m5Routes.find(r=>r.id==='m5.settings')
const local='http://127.0.0.1:4177'
const privateOwner={owner:true,official:false,permissions:['rbac.manage']}
const menu=actor=>m5Routes.filter(r=>r.navLabel&&allowed(r.access,actor)).map(r=>r.id)

test('M5 direct URL and menu select the same reachable sections, never a blank page',()=>{
  assert.equal(matchRoute(routeHash(settings),m5Routes)?.id,'m5.settings')
  assert.deepEqual(menu(null),[])
  assert.deepEqual(menu({...privateOwner,owner:false}),['m5.staff'])
  assert.deepEqual(menu({...privateOwner,official:true}),['m5.staff'])
  assert.deepEqual(menu({...privateOwner,permissions:['staff.duty']}),['m5.settings'])
  const prior=Object.getOwnPropertyDescriptor(globalThis,'location')
  try {
    for(const origin of [local,'https://merchant.example.invalid']) {
      Object.defineProperty(globalThis,'location',{value:{origin},configurable:true})
      for(const owner of [false,true])for(const official of [false,true]) {
        for(const permissions of [[],['staff.duty'],['rbac.manage'],['staff.duty','rbac.manage']]){
          const actor={owner,official,permissions}
          const push=permissions.includes('staff.duty')
          const consent=owner&&!official&&permissions.includes('rbac.manage')
          const preview=origin===local&&consent
          assert.deepEqual(settingsSections(actor),{push,preview,consent,available:push||consent})
          assert.equal(allowed(settings.access,actor),push||consent)
          assert.equal(menu(actor).includes('m5.settings'),push||consent)
        }
      }
    }
  } finally {
    if(prior)Object.defineProperty(globalThis,'location',prior)
    else delete globalThis.location
  }
})
test('owner consent remains visible on HTTPS without enabling lab-only closure previews',()=>{
  const prod='https://merchant.example.invalid'
  assert.deepEqual(settingsSections(privateOwner,prod),{push:false,preview:false,consent:true,available:true})
  for(const actor of [null,{...privateOwner,owner:false},{...privateOwner,official:true},{...privateOwner,official:undefined},
    {...privateOwner,permissions:['staff.duty']}])assert.equal(canDecideOwnerConsent(actor),false)
})

test('lab-only closure and payment indicators require a positively identified private store and loopback HTTP',()=>{
  assert.equal(canInspectStore(privateOwner,'http://localhost:5177'),true)
  for(const origin of ['','https://merchant.example.invalid','http://localhost:65536','http://127.0.0.1.evil.invalid:4177','https://localhost:4177'])
    assert.equal(canInspectStore(privateOwner,origin),false)
  assert.equal(canInspectStore({...privateOwner,official:undefined},local),false)
  assert.equal(canInspectStore({...privateOwner,permissions:['finance.read']},local),false)
})
test('a live identity refresh withdraws M5 preferences on staff.duty revocation and clears on logout',async()=>{
  let rights=['staff.duty','rbac.manage']
  const ok=data=>Response.json({code:200,data})
  const store=createSession(async path=>{
    if(path.endsWith('/password-login'))return ok({token:'isolated.test',expiresIn:120,clubs:[{clubId:'15',clubName:'隔离店'}]})
    if(path.endsWith('/logout'))return ok({revoked:true})
    assert.equal(path,'/merchant-api/v1/web/me')
    return ok({clubId:'15',staffId:'16',name:'员工',status:'OFF_DUTY',owner:false,official:false,permissions:rights})
  })
  try {
    await store.login('1234567','test-only')
    assert.equal(store.session.value.clubId,merchantId('15'))
    assert.deepEqual(menu(store.session.value),['m5.staff','m5.settings'])
    rights=['rbac.manage']
    await store.refreshIdentity()
    assert.deepEqual(menu(store.session.value),['m5.staff'])
  }finally {await store.logout()}
  assert.deepEqual(menu(store.session.value),[])
})
