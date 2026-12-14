import assert from 'node:assert/strict'
import test from 'node:test'
import { closures,delivery,media,safety,screens } from '../src/features/compliance/data.ts'

const empty={pending:[],active:[]}
const proof='0'.repeat(64)
function pending(target,value){return {id:'11',target,value,revision:'1',mine:false,createdAt:'2026-12-14',approveIntent:proof,rejectIntent:proof}}
test('media projects only authorized metadata and refuses cross-tenant pending tickets',()=>{
  const base={...empty,clubId:'2',preview:'NO_PURPOSE_GRANT',video:'NO_VIDEO_SOURCE',cards:[{
    itemId:'9007199254740995',revision:'1',state:'WAIT_SCAN',seconds:9,signedScan:false,createdAt:'2026-12-14',voiceBytes:'private',
  }],assets:[]}
  assert.equal(media(base).cards[0].id,'9007199254740995')
  assert.equal(Object.hasOwn(media(base).cards[0],'voiceBytes'),false)
  assert.throws(()=>media({...base,pending:[pending('MEDIA:3:CARD:11:1',{clubId:'3',kind:'CARD',itemId:'11',revision:1})]}))
})
test('missing rule sample is not rendered as clean and an unrelated business day is rejected',()=>{
  const base={...empty,clubId:'2',date:'2026-12-13',provider:'NOT_VERIFIABLE',mail:'NOT_VERIFIABLE',source:'NO_OBSERVATION',observation:{}}
  assert.equal(screens(base).observation,null)
  assert.throws(()=>screens({...base,source:'LOCAL_RULE_COUNTS'}))
  assert.throws(()=>screens({...base,pending:[pending('SCREEN:2:2026-12-10',{clubId:'2',date:'2026-12-10',verdict:'ACKNOWLEDGE'})]}))
})
test('chat restrictions render a short alias only, never the account binding used by review',()=>{
  const body={scope:'PERSON',alias:'abceabcdfedd',blocked:true,reason:'FRAUD',subjectDigest:'private',bossShortId:'92715468'}
  const decoded=safety({...empty,pending:[pending('BLOCK:abceabcdfedd',body)]})
  assert.ok(!JSON.stringify(decoded).includes('private'))
  assert.ok(!JSON.stringify(decoded).includes('92715468'))
  assert.ok(JSON.stringify(decoded).includes('abceabcdfedd'))
})
test('display source health is not inferred and current A11 execution can only be a signed referral',()=>{
  const y=delivery({...empty,ownedOrigins:{'https://shop.example':'NOT_VERIFIABLE'},legacyAndroid:{latestCode:'1',latestName:'1.0'}})
  assert.equal(y.origins[0].state,'NOT_VERIFIABLE')
  assert.throws(()=>delivery({...empty,ownedOrigins:{'https://shop.example/path':'HEALTHY'},legacyAndroid:{latestCode:'1',latestName:'1.0'}}))
  const flow={...empty,execution:'SEPARATE_SIGNED_REVIEW_REQUIRED',pendingRequests:[]}
  assert.equal(closures(flow).execution,'SEPARATE_SIGNED_REVIEW_REQUIRED')
  assert.throws(()=>closures({...flow,execution:'APPROVED'}))
})
