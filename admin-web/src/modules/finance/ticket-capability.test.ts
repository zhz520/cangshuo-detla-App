import assert from 'node:assert/strict'
import test from 'node:test'
import {correctionReviewMode,ticketPage} from './ticket-capability.ts'

const correction={state:'PENDING',finding:'WRONG_CONTROL_AMOUNT',ownTicket:false,ticketId:'9223372036854775807',
  originalId:'9007199254740999',reason:'核对控制分录',decisionReason:null,businessDay:'2026-12-16',
  postedCents:'1991',billCents:'1990',redId:null,blueId:null}
const investigation={...correction,state:'INVESTIGATE',finding:'INVESTIGATE',postedCents:null,billCents:null}
const page=(item:unknown,executor?:string)=>({page:1,hasMore:false,items:[item],correctionExecutor:executor})

test('missing or absent executor closes correction, independent of an accredited checker',()=>{
  for(const reported of [undefined,'UNAVAILABLE']){
    const {items:[row],executor}=ticketPage(page(correction,reported),1)
    assert.ok(row)
    assert.equal(executor,'UNAVAILABLE')
    assert.equal(row.finding,'WRONG_CONTROL_AMOUNT')
    assert.equal(row.posted,'1991')
    assert.equal(correctionReviewMode(row,executor,true,true),'NONE')
  }
  assert.throws(()=>ticketPage(page(correction,'PRODUCTION_READY'),1))
  assert.throws(()=>ticketPage(page({...correction,postedCents:1991},'ISOLATED_FIXTURE'),1))
  assert.throws(()=>ticketPage(page({...correction,state:'INVESTIGATE'},'UNAVAILABLE'),1))
})

test('isolated executor is not approval; custody, separate actor, active state and exact amounts still matter',()=>{
  const {items:[row],executor}=ticketPage(page(correction,'ISOLATED_FIXTURE'),1)
  assert.ok(row)
  assert.equal(row.ticket,'9223372036854775807')
  assert.equal(correctionReviewMode(row,executor,true,true),'CORRECTION_REVIEW')
  assert.equal(correctionReviewMode(row,executor,true,false),'NONE')
  assert.equal(correctionReviewMode(row,executor,false,true),'NONE')
  assert.equal(correctionReviewMode({...row,own:true},executor,true,true),'NONE')
  assert.equal(correctionReviewMode({...row,state:'EXPIRED'},executor,true,true),'NONE')
  assert.equal(correctionReviewMode({...row,bill:null},executor,true,true),'NONE')
})

test('nonposting investigations can be rejected separately even with no correction executor',()=>{
  const {items:[row],executor}=ticketPage(page(investigation,'UNAVAILABLE'),1)
  assert.ok(row)
  for(const finding of ['INVESTIGATE','CHANNEL_CONFLICT'] as const)
    assert.equal(correctionReviewMode({...row,finding},executor,true,false),'INVESTIGATION_REJECT')
  assert.equal(correctionReviewMode({...row,own:true},executor,true,false),'NONE')
  assert.equal(correctionReviewMode({...row,state:'REJECTED'},executor,true,false),'NONE')
  assert.equal(correctionReviewMode(row,executor,false,false),'NONE')
})
