import test from 'node:test'
import assert from 'node:assert/strict'
import {route,cardValue,defaultCard,decodePage,decodeOne,decisions,accepted} from '../src/features/a3b/desk.ts'
import {allowed} from '../src/modules/catalog/allowlist.ts'

test('PII search stays in POST bodies; order details stay inside one shop',()=>{
  assert.deepEqual(allowed('POST','/ops/catalog/users/search'),[])
  assert.equal(allowed('GET','/ops/catalog/users/search'),undefined)
  assert.deepEqual(allowed('GET',route('orders','')),['page','ref'])
  assert.deepEqual(allowed('GET',route('orders','2','503')),[])
  assert.equal(allowed('POST',route('orders','2','503')),undefined)
  assert.throws(()=>route('orders','','503'))
  assert.throws(()=>decodeOne('orders','3','503')({clubId:'2',id:'503',status:'COMPLETED'}))
  assert.throws(()=>accepted('2','501')({clubId:'2',id:'503'}))
})
test('review recovery is limited to platform holds, not merchant-hidden content',()=>{
  const row=(status:string)=>decodeOne('reviews','2','503')({id:'503',profileId:'210',status,version:'b'.repeat(64)})
  assert.deepEqual(decisions('reviews',row('UNPUBLISHED')),[])
  assert.deepEqual(decisions('reviews',row('HIDDEN')),['RESTORE'])
  assert.deepEqual(decisions('reviews',row('VISIBLE')),['APPROVE','HIDE'])
  assert.throws(()=>decodePage('reviews','2',1)({page:1,clubId:'3',more:false,items:[]}))
})
test('real profiles require an existing application; only the demo may add cards',()=>{
  const f={...defaultCard(),name:'训练员',game:'训练课',groupName:'一组',avatarId:'29',price:'18.20'}
  assert.throws(()=>cardValue(f,'2','SAVE',true))
  assert.match(JSON.stringify(cardValue(f,'1','SAVE',true)),/一组/)
  assert.match(JSON.stringify(cardValue(f,'2','SAVE',false)),/"priceCents":"1820"/)
  assert.throws(()=>cardValue({...f,replaceAlbum:true,album:['1','1']},'1','SAVE',false))
  assert.throws(()=>cardValue({...f,clearVoice:true,voiceId:'2'},'1','SAVE',false))
})
test('platform claimant cannot directly create refunds or re-enable unrelated account states',()=>{
  const c=decodeOne('complaints','1','55')({id:'55',claimed:1,status:'OPEN',version:'f'.repeat(64)})
  assert.deepEqual(decisions('complaints',c),['CLOSE','RELEASE'])
  const u=decodeOne('users','','101')({id:'101',status:'THIRD_PARTY_BAN',version:'a'.repeat(64)})
  assert.ok(!decisions('users',u).includes('RESTORE'))
})
