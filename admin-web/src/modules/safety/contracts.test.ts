import assert from 'node:assert/strict'
import test from 'node:test'
import {allowed} from './allowlist.ts'
import {agreements,domains,platforms,versions,words} from './contracts.ts'

const blank={seq:0,revision:0,history:[]}
test('release history is isolated by platform and drafts never masquerade as live',()=>{
  const clients=Object.keys(platforms).map(key=>({...blank,key}))
  assert.equal(versions({androidFloor:1,clients}).clients.length,3)
  assert.throws(()=>versions({androidFloor:1,clients:[clients[0],clients[0],clients[1]]}))
  assert.throws(()=>versions({androidFloor:1,clients:clients.map(c=>({...c,revision:1}))}))
})
test('reject mismatched consent, malformed revisions and arbitrary domain URLs',()=>{
  const x={...blank,key:'AGREEMENT',revision:1,active:{version:'p1',terms:'条款',privacy:'隐私'}}
  assert.throws(()=>agreements({agreement:x,consentVersion:'p2'}))
  assert.equal(agreements({agreement:x,consentVersion:'p1'}).agreement.active?.terms,'条款')
  assert.throws(()=>words({...blank,key:'WORDS',seq:2}))
  assert.throws(()=>domains({owned:{'https://a.invalid/hidden':'HEALTHY'},pool:{...blank,key:'H5'}}))
})
test('publishing bridge allows exact verbs and names only',()=>{
  assert.deepEqual(allowed('POST','/ops/publishing/domains'),[])
  assert.equal(allowed('GET','/ops/publishing/restrictions'),undefined)
  assert.equal(allowed('GET','/ops/publishing/domains/'),undefined)
  assert.equal(allowed('GET','/ops/publishing/../admin'),undefined)
})
