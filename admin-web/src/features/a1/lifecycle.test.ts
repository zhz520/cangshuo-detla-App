import test from 'node:test'
import assert from 'node:assert/strict'
import {allowed} from '../../modules/lifecycle/allowlist.ts'
import {overview,result,profile,image,settlement,maintenanceDraft,runoffQueueLabel,review,evidenceReadinessNotice} from './lifecycle.ts'

test('runoff queue distinguishes expiry, actual pause, pending confirmation and formal owner request',()=>{
  assert.equal(runoffQueueLabel('PLATFORM','NEW_ORDERS_PAUSED'),'已停止新订单（未进入清偿）')
  assert.equal(runoffQueueLabel('PLATFORM','EXPIRED'),'工单超时，可重新登记')
  assert.equal(runoffQueueLabel('PLATFORM','PENDING_OWNER'),'平台登记（待店主确认）')
  assert.equal(runoffQueueLabel('OWNER','OWNER_REQUEST_RECORDED'),'已有停单申请')
})

test('intake detail binds verified evidence to exact decimal IDs and never grants authority from a queue status',()=>{
  const row={name:'测试门店',company:'测试主体',type:'ENTERPRISE',creditSuffix:'1234',revision:'a'.repeat(64)}
  for(const readiness of ['UNCONFIGURED','PENDING','UNUSABLE'] as const){
    const checked=review({...row,verified:false,evidenceReadiness:readiness})
    assert.equal(checked.screeningId,undefined)
    assert.notEqual(evidenceReadinessNotice(checked.evidenceReadiness),'')
    assert.throws(()=>review({...row,verified:false,evidenceReadiness:readiness,screeningId:'9223372036854775807',myScreening:false}))
  }
  const screened={...row,evidenceReadiness:'VERIFIED',verified:true,screeningId:'9223372036854775807',myScreening:false}
  assert.equal(review(screened).screeningId,'9223372036854775807')
  assert.throws(()=>review({...screened,screeningId:9007199254740993}))
  assert.throws(()=>review({...screened,evidenceReadiness:'RECORDED'}))
  assert.equal(result('OPENED')({status:'OPENED',clubId:'9223372036854775807'}).club,'9223372036854775807')
})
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
test('maintenance form validates announcement text and accepts only a real future UTC recovery time',()=>{
  const now=Date.parse('2026-01-01T01:00:00Z')
  const on={enabled:true,message:' 版本维护\r\n稍后恢复 ',recoveryAt:'2026-01-01T02:00:00Z'}
  assert.deepEqual(maintenanceDraft(on,now),{enabled:true,message:'版本维护\n稍后恢复',recoveryAt:on.recoveryAt})
  assert.deepEqual(maintenanceDraft({enabled:false,message:'服务已恢复。',recoveryAt:''},now),
    {enabled:false,message:'服务已恢复。',recoveryAt:''})
  for(const recoveryAt of ['2026-01-01T01:00:00Z','2026-02-30T02:00:00Z','2026-01-01T02:00:00','2026-01-01T02:00:00+00:00'])
    assert.throws(()=>maintenanceDraft({...on,recoveryAt},now))
  for(const message of ['','<script>','维\u200B护','长'.repeat(161)])
    assert.throws(()=>maintenanceDraft({...on,message},now))
  assert.throws(()=>maintenanceDraft({...on,enabled:false},now))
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
