import { test } from 'node:test'
import assert from 'node:assert/strict'
import { money,id,health,withdrawActions,editableStaff,shift,changes,invoices,label } from './contracts.ts'
test('exact cents and ids',()=>{assert.equal(id('9007199254740993'),'9007199254740993');assert.equal(money('-9223372036854775808'),'-9223372036854775808');for(const v of [1,'1e3','0.1','001','9223372036854775808'])assert.throws(()=>money(v))})
test('uncertain or complete withdrawals never show payout actions',()=>{
  for(const status of ['AUTO_PENDING','AUTO_UNKNOWN','MANUAL_PAID','REJECTED','UNRECOGNIZED'])assert.deepEqual(Object.values(withdrawActions({status,method:'AUTO',evidenceId:null,canUpload:true,canVerify:true})),Array(6).fill(false))
})
test('manual voucher requires distinct authorization and existing evidence',()=>{
  const row={status:'MANUAL_CLAIMED',method:'MANUAL',evidenceId:'42',canUpload:true,canVerify:false}
  assert.equal(withdrawActions(row).view,true);assert.equal(withdrawActions(row).verify,false)
  assert.equal(withdrawActions({...row,canVerify:true}).verify,true);assert.equal(withdrawActions({...row,evidenceId:null,canVerify:true}).verify,false)
})
test('local health is not live and cannot expose private fields',()=>{
  assert.deepEqual(health({status:'UNKNOWN',secret:'discard'}),{status:'UNKNOWN'})
  assert.throws(()=>health({status:'HEALTHY'}))
  assert.deepEqual(health({status:'LOCAL_OBSERVED',maxSharingBps:3300,observedAt:'time',secret:'discard'}),{status:'LOCAL_OBSERVED',maxSharingBps:3300,observedAt:'time'})
})
test('no self/owner/disabled assignment and shifts interpreted at UTC+8',()=>{
  const row={editable:true,self:false,owner:false,status:'ACTIVE'}
  assert.equal(editableStaff(row),true);assert.equal(editableStaff({...row,self:true}),false)
  assert.equal(editableStaff({...row,owner:true}),false);assert.equal(editableStaff({...row,status:'SUSPENDED'}),false)
  const now=Date.parse('2026-12-14T12:00:00Z')
  assert.deepEqual(shift('2026-12-14T20:30','2026-12-15T00:00',now),{start:'2026-12-14T20:30:00',end:'2026-12-15T00:00:00'})
  assert.equal(shift('2026-12-14T20:30','2026-12-16T00:00',now),null)
})
test('referral receipt is never represented as config activation',()=>{
  const open={requestId:'42',category:'AUTHORIZATION',reasonCode:'GRANT_EXPIRING',openedAt:'time',status:'OPEN'}
  assert.equal(changes({page:1,hasMore:false,items:[open]}).items[0].status,'OPEN')
  assert.throws(()=>changes({page:1,hasMore:false,items:[{...open,status:'ACTIVE'}]}))
})
test('approved invoice remains awaiting external provider',()=>{
  const invoice={requestId:'42',period:'2026-11',grossCents:'9007199254740993',discountCents:'5',amountCents:'9007199254740988',submittedAt:'time',state:'AWAITING_TAX_PROVIDER'}
  assert.equal(invoices({page:1,hasMore:false,items:[invoice]}).items[0].state,'AWAITING_TAX_PROVIDER')
  const registered=invoices({page:1,hasMore:false,items:[{...invoice,state:'OFFLINE_DOCUMENT_REGISTERED'}]})
  assert.match(label(registered.items[0].state),/未核验税务渠道/)
  assert.throws(()=>invoices({page:1,hasMore:false,items:[{...invoice,state:'ISSUED'}]}))
})
