import test from 'node:test'
import assert from 'node:assert/strict'
import {allowed} from '../src/modules/catalog/allowlist.ts'
import {amount,blank,command,detailFor,endpoint,newSku,pageFor,previewFor,resultFor} from '../src/features/a3b/catalog.ts'
const big='9223372036854775807'
test('bounded catalog route, method, shop, query and object ids',()=>{
  assert.deepEqual(allowed('GET','/ops/catalog/clubs'),['page'])
  assert.deepEqual(allowed('GET',endpoint(big,'assets',big)),[])
  assert.deepEqual(allowed('POST',endpoint('1','disclosure')),[])
  for(const bad of ['clubs','0/news','01/products','1/assets/2','1/../assets','1/private','1/assets?club=2','9223372036854775808/assets'])
    assert.equal(allowed('POST','/ops/catalog/'+bad),undefined)
  assert.throws(()=>endpoint(big,'products','00'))
})
test('exact prices and positive cents',()=>{
  assert.equal(amount('0.01'),'1')
  assert.equal(amount('21474836.47'),'2147483647')
  for(const v of ['0.00','-1','0.011','1e2','00','1.','21474836.48'])assert.throws(()=>amount(v))
})
test('each live SKU needs a client decision and explicit review; drafts carry no client grants',()=>{
  const f={...blank(),title:'真实服务',categoryId:big,mediaId:'31',active:true,skus:[{...newSku(),price:'9.91',name:'基础'}]}
  assert.throws(()=>command('products',f))
  f.serviceReviewed=true
  assert.throws(()=>command('products',f))
  f.skus[0]!.clients.push('APP_ANDROID')
  const live=command('products',f)
  assert.match(JSON.stringify(live),/"priceCents":"991"/)
  f.active=false
  assert.doesNotMatch(JSON.stringify(command('products',f)),/APP_ANDROID/)
  assert.throws(()=>command('products',f,true))
})
test('reject stale shop, id, revision and preview responses',()=>{
  assert.throws(()=>pageFor('1',1)({clubId:'2',page:1,items:[],more:false}))
  assert.throws(()=>detailFor('1',big,'banners')({id:big,clubId:'1',version:'x',title:'海报'}))
  assert.throws(()=>previewFor('2',big)({id:big,clubId:'2',mime:'image/svg+xml',base64:'PHN2Zz4='}))
  assert.throws(()=>resultFor('2',big)({clubId:'1',id:big}))
  assert.equal(resultFor('2',big)({clubId:'2',id:big}),big)
})
