import test from 'node:test'
import assert from 'node:assert/strict'
import { restrictionChoice, restrictionDraft } from '../src/features/compliance/restrictions.ts'

const a=restrictionChoice('BLOCK:abcdef012345','1',{scope:'PERSON',blocked:true,alias:'abcdef012345'})
const b=restrictionChoice('BLOCK:112233445566','1',{scope:'PERSON',blocked:true,alias:'112233445566'})
const input={scope:'PERSON',shortId:'4893512',reason:'FRAUD'}

test('A9 action binds the selected redacted target, not just its revision',()=>{
  const draft=restrictionDraft({...input,selected:a},[a,b])
  assert.equal(draft.expected,'1')
  assert.deepEqual(draft.value,{targetRef:a.target,scope:'PERSON',bossShortId:'4893512',blocked:false,reason:'REVOKE'})
  assert.notEqual(draft.value.targetRef,b.target)
  assert.ok(draft.label.includes('实名关联'))
  assert.ok(draft.label.includes(a.target))
  assert.ok(draft.label.includes('48···12'))
  assert.ok(!draft.label.includes(input.shortId))
})

test('stale selection, duplicate alias or scope change cannot turn into new action',()=>{
  for(const list of [[b],[a,a],[{...a,revision:'2'},b],[{...a,scope:'DEVICE'}]]){
    assert.throws(()=>restrictionDraft({...input,selected:a},list),TypeError)
  }
  assert.throws(()=>restrictionDraft({...input,scope:'DEVICE',selected:a},[a,b]))
  assert.throws(()=>restrictionChoice(a.target,'1',{scope:'PERSON',blocked:true,alias:'112233445566'}))
})

test('new restriction never accepts a previous record or a revoke disposition',()=>{
  const draft=restrictionDraft({...input,selected:null},[a,b])
  assert.equal(draft.expected,'0')
  assert.equal(draft.value.targetRef,null)
  assert.equal(draft.value.blocked,true)
  assert.throws(()=>restrictionDraft({...input,reason:'REVOKE',selected:null},[a,b]))
})
