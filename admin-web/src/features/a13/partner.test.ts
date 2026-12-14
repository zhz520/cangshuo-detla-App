import assert from 'node:assert/strict'
import {test} from 'node:test'
import {canReview,handoff,levelTerms,makeLevel,makePromoter,maySetPolicy,pageOf,ratio,
  readClaim,readLevel,readPromoter,readProposal,receipt,recorded,settlement} from './partner.ts'
import {formatCents} from '../../core/decimal.ts'

const levelId='9223372036854775807', promoterId='9007199254740993'
const stamp='2026-12-14T01:02:03.123Z'
const claim=()=>({requestId:'5',clubId:'2',promoterId,period:'2026-11',kind:'BANK_INVOICE',state:'REVIEWED',
  amountCents:'9223372036854775807',taxCents:'0',invoiceAttached:1,paymentRecordedAt:null,paymentEvidence:null})
test('A13 uses exact contract ranges and never injects thresholds or status fields',()=>{
  const terms=makeLevel('STANDARD','普通等级','1500',false,'12')
  assert.deepEqual(terms,{code:'STANDARD',name:'普通等级',shareBps:1500,lifetime:false,months:12})
  for(const v of ['1499','3301','01500','15.00','-1500','1e3','1500\n']) assert.throws(()=>makeLevel('STANDARD','普通',''+v,true,'12'))
  assert.throws(()=>levelTerms({...terms,minActiveClubs:10}))
  assert.throws(()=>makeLevel('BAD<script>','普通','1500',false,'12'))
  assert.throws(()=>makeLevel('AB','普通','1500',false,'121'))
  assert.equal(ratio(3300),'33.00%')
  assert.equal(pageOf({page:1,hasMore:false,items:[{...terms,levelId,enabled:'1'}]},readLevel).items[0]?.levelId,levelId)
})
test('A13/A14 approval cannot operate on own, expired or final proposal',()=>{
  const p=readProposal({proposalId:'17',targetId:levelId,createdAt:stamp,decidedAt:null,ownProposal:0,state:'PENDING',
    terms:{code:'ZZ',name:'级别',shareBps:3000,lifetime:false,months:2}},levelTerms)
  assert.equal(canReview(true,p),true)
  assert.equal(canReview(false,p),false)
  assert.equal(canReview(true,{...p,ownProposal:true}),false)
  assert.equal(canReview(true,{...p,state:'EXPIRED'}),false)
  assert.equal(canReview(true,{...p,state:'APPROVED'}),false)
  assert.throws(()=>receipt({proposalId:'17',targetId:levelId,state:'PAID'}))
})
test('A14 exposes existing code only when all bounded certification signals exist',()=>{
  const raw={promoterId,entityType:'ENTERPRISE',status:'ACTIVE',levelId,customBps:null,customLifetime:null,
    effectiveBps:1600,lifetime:0,adultVerified:true,signedContract:1,certified:true,promoCode:'已有CODE'}
  assert.equal(readPromoter(raw).promoCode,'已有CODE')
  for(const off of [{status:'PENDING_AUDIT'},{adultVerified:false},{signedContract:false},{certified:false}]){
    const p=readPromoter({...raw,...off})
    assert.equal(p.promoCode,null)
    assert.equal(maySetPolicy(p),false)
  }
  assert.equal(readPromoter({...raw,promoCode:'https://example.invalid'}).promoCode,null)
  assert.deepEqual(makePromoter(levelId,'','inherit'),{levelId,customBps:null,customLifetime:null})
  assert.deepEqual(makePromoter(levelId,'3299','no'),{levelId,customBps:3299,customLifetime:false})
  assert.throws(()=>makePromoter(9007199254740993,'1700','yes'))
  assert.throws(()=>makePromoter(levelId,'33.00','yes'))
})
test('A15 preserves exact signed cents and keeps month and claim separate',()=>{
  const all=settlement({
    months:{page:1,hasMore:false,items:[{clubId:'2',promoterId,period:'2026-11',earnedCents:'9223372036854775807',
      refundCents:'15',penaltyCents:'10',releaseCents:'0',netCents:'-9223372036854775808'}]},
    claims:{page:1,hasMore:true,items:[claim()]},
  })
  assert.equal(all.months.items[0]?.promoterId,promoterId)
  assert.equal(formatCents(all.months.items[0]!.netCents),'-92233720368547758.08')
  assert.equal(all.claims.items[0]?.amountCents,'9223372036854775807')
  assert.throws(()=>readClaim({...claim(),amountCents:1}))
  assert.throws(()=>readClaim({...claim(),taxCents:'1'}))
  assert.throws(()=>readClaim({...claim(),period:'2026-13'}))
})
test('A15 only confirms independently recorded paid evidence with complete time and digest',()=>{
  const proved={...claim(),state:'PAID',paymentRecordedAt:stamp,paymentEvidence:'a'.repeat(64)}
  assert.equal(recorded(readClaim(proved)),true)
  for(const off of [{state:'REVIEWED'},{paymentEvidence:null},{paymentEvidence:'0'.repeat(64)},
    {paymentEvidence:'not a digest'},{paymentRecordedAt:null},{paymentRecordedAt:'unverified'},
    {paymentRecordedAt:'2026-02-30T12:00:00Z'},{kind:'REBATE'}]){
    assert.equal(recorded(readClaim({...proved,...off})),false)
  }
  assert.equal(handoff(readClaim(proved),{maker:true,checker:true}),null)
})
test('A15 handoff does not admit absent period, missing invoice, wrong status or permission',()=>{
  const c=readClaim(claim())
  assert.equal(handoff(c,{maker:false,checker:true}),'独立复核')
  assert.equal(handoff(c,{maker:true,checker:false}),null)
  assert.equal(handoff({...c,state:'PENDING_INVOICE'},{maker:true,checker:false}),'初审')
  assert.equal(handoff({...c,state:'PENDING_INVOICE',invoiceAttached:false},{maker:true,checker:true}),null)
  assert.equal(handoff({...c,period:null},{maker:true,checker:true}),null)
  assert.equal(handoff({...c,state:'REJECTED'},{maker:true,checker:true}),null)
})

test('A13 reads the exact SQL unsigned duration without accepting out-of-range months or changing proposal terms',()=>{
  const terms={code:'STANDARD',name:'普通等级',shareBps:1500,lifetime:false,months:12}
  const row={...terms,levelId,enabled:true}
  for(const [months,result] of [['1',1],['12',12],['120',120],[1,1],[120,120]] as const){
    assert.equal(readLevel({...row,months}).months,result)
  }
  for(const months of ['00','01','0','121',' 12','12\n','12.0','1e2','+12','-12','9223372036854775807','',0,121,12.5,null,undefined]){
    assert.throws(()=>readLevel({...row,months}))
  }
  assert.throws(()=>readLevel({...row,shareBps:'1500'}))
  assert.throws(()=>levelTerms({...terms,months:'12'}))
})
