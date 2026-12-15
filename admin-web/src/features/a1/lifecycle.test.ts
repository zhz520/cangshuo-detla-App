import test from 'node:test'
import assert from 'node:assert/strict'
import {allowed} from '../../modules/lifecycle/allowlist.ts'
import {overview,result,profile,image,settlement} from './lifecycle.ts'
test('lifecycle route allowlist separates scope, verbs and exact IDs',()=>{
  assert.deepEqual(allowed('GET','/ops/lifecycle/closures'),['page'])
  assert.deepEqual(allowed('POST','/ops/lifecycle/clubs/23/payments'),[])
  assert.deepEqual(allowed('GET','/ops/lifecycle/intakes/8/evidence'),[])
  assert.deepEqual(allowed('POST','/ops/lifecycle/intakes/8/finalize'),[])
  assert.equal(allowed('GET','/ops/lifecycle/intakes/8/finalize'),undefined)
  for(const path of ['clubs/0/close','clubs/01/referrals/1','clubs/9223372036854775808/status',
    'intakes/1/evidence','clubs/2/payments/1','maintenance/','../ops/dashboard','clubs/2/referrals/1?other=3'])
    assert.equal(allowed('POST','/ops/lifecycle/'+path),undefined)
  assert.equal(allowed('GET','/ops/lifecycle/clubs/4/close'),undefined)
})
test('money and cross-shop receipts keep exact IDs; no evidence data URI or stale response',()=>{
  assert.throws(()=>result('CLOSED','2')({clubId:'3',status:'CLOSED'}))
  assert.throws(()=>result('DRAFT','2')({clubId:'2',status:'ACTIVE'}))
  assert.throws(()=>profile('1')({clubId:'2'}))
  assert.throws(()=>image('a'.repeat(64))({revision:'b'.repeat(64),image:'data:image/png;base64,x'}))
  assert.throws(()=>settlement({state:'ACTIVE',blockers:[],revision:'a'.repeat(64),expiringRebateCents:2.5}))
  assert.equal(overview({maintenance:{enabled:false,message:'维护',recoveryAt:''},revision:'a'.repeat(64),
    users:'4',clubs:'2',activeClubs:1,orders:'1',liveSessions:'3',openChats:'0',intakeCount:'1',
    runoffCount:0,referralCount:'0',pushAdapter:'NOT_CONFIGURED',asOf:'UTC',gmvCents:'9007199254740993',
    netCashCents:'-1',netRebateCents:'0'}).gmv,'9007199254740993')
})
