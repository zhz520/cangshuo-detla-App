import assert from 'node:assert/strict'
import {test} from 'node:test'
import {claimControls,periodExecutor,readMarker} from './period-capability.ts'

const pending={
  period:'2026-11',kind:'WITHHOLD',state:'PENDING_TAX',taxCents:'1',
  periodRecorded:true,distinctApplicant:true,liveReview:false,ownReview:null,bank:false,tax:false
}

test('A15 defaults to unavailable yet keeps the existing non-posting rejection for a scoped pending claim',()=>{
  for(const raw of [undefined,'PRODUCTION','READY','isolated_fixture',null]){
    const executor=periodExecutor(raw)
    assert.equal(executor,'UNAVAILABLE')
    assert.deepEqual(claimControls(executor,pending),{deny:true,approve:false,proof:false,settle:false,waiting:false})
  }
  for(const r of [{...pending,period:null},{...pending,periodRecorded:false},{...pending,distinctApplicant:false},
    {...pending,state:'REVIEWED'},{...pending,kind:'BANK_INVOICE'},{...pending,state:'PAID'}]){
    assert.equal(claimControls('UNAVAILABLE',r).deny,false)
  }
  assert.equal(claimControls('UNAVAILABLE',{...pending,kind:'BANK_INVOICE',state:'PENDING_INVOICE'}).deny,true)
})

test('A15 isolated positive controls match the source, current review actor, and required copies',()=>{
  assert.equal(claimControls('ISOLATED_FIXTURE',pending).approve,true)
  assert.equal(claimControls('ISOLATED_FIXTURE',{...pending,kind:'BANK_INVOICE',state:'PENDING_INVOICE'}).approve,false)
  assert.equal(claimControls('ISOLATED_FIXTURE',{...pending,kind:'REBATE'}).approve,false)
  const reviewed={...pending,state:'REVIEWED',liveReview:true}
  assert.equal(claimControls('ISOLATED_FIXTURE',{...reviewed,ownReview:true}).proof,true)
  assert.equal(claimControls('ISOLATED_FIXTURE',{...reviewed,ownReview:false,bank:true}).settle,false)
  assert.equal(claimControls('ISOLATED_FIXTURE',{...reviewed,ownReview:false,bank:true,tax:true}).settle,true)
  assert.equal(claimControls('ISOLATED_FIXTURE',{...reviewed,ownReview:true,bank:true,tax:true}).settle,false)
  assert.equal(claimControls('ISOLATED_FIXTURE',{...reviewed,ownReview:null,bank:true,tax:true}).settle,false)
  assert.equal(claimControls('ISOLATED_FIXTURE',{...reviewed,ownReview:false,bank:true,tax:true,liveReview:false}).settle,false)
  assert.equal(claimControls('UNAVAILABLE',{...reviewed,ownReview:false,bank:true,tax:true}).settle,false)
  assert.deepEqual(['0','1',0,1,false,true,'false',null].map(readMarker),[false,true,false,true,false,true,null,null])
})
