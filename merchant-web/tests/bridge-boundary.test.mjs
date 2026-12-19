import assert from 'node:assert/strict'
import {test} from 'node:test'
import {merchantBrowserSetCookie,merchantRequestAllowed} from '../src/core/bridge.ts'

const host='127.0.0.1:4177'
const origin='http://'+host
const read={host,'x-client-type':'MERCHANT_WEB','x-workspace-mode':'MERCHANT_MODE','sec-fetch-site':'same-origin'}
const login={...read,origin,'idempotency-key':'test','content-length':'150','content-type':'application/json; charset=UTF-8'}
const auth={authorization:'Bearer x.y.z','x-club-id':'2'}
const permit=(method,path,headers)=>merchantRequestAllowed(method,'/merchant-api/v1'+path,headers,4177)

test('merchant HTTP keeps login, same-club requests and public media separate from platform and App paths',()=>{
  assert.equal(permit('POST','/auth/password-login',login),true)
  assert.equal(permit('POST','/auth/password-login',{...login,...auth}),false)
  assert.equal(permit('GET','/auth/session',{...read,cookie:'delta_merch_sid=a.b.c'}),true)
  assert.equal(permit('GET','/auth/session',{...read,cookie:'evil=1'}),false)
  assert.equal(permit('POST','/auth/change-password',{...login,cookie:'delta_merch_sid=a.b.c'}),true)
  assert.equal(permit('GET','/web/me',{...read,...auth}),true)
  assert.equal(permit('GET','/web/me',{...read,authorization:'Bearer paw_'+'x'.repeat(43)}),false)
  assert.equal(permit('POST','/web/invoices',{...login,...auth}),true)
  assert.equal(permit('GET','/web/invoices?page=1',{...read,...auth}),true)
  assert.equal(permit('GET','/web/invoices?page=1&page=2',{...read,...auth}),false)
  assert.equal(permit('GET','/web/invoices?phone=1',{...read,...auth}),false)
  assert.equal(permit('POST','/media?scope=CHAT',{...login,...auth,'content-type':'multipart/form-data; boundary=local'}),true)
  const asset='/media/public/'+'f'.repeat(64)+'.jpg'
  assert.equal(merchantRequestAllowed('GET',asset,read,4177),true)
  assert.equal(merchantRequestAllowed('GET',asset,{...read,...auth},4177),false)
  for(const path of ['/api/v1/bootstrap','/platform-api/v1/auth/me','/media/private/x',asset+'?secret=x'])
    assert.equal(merchantRequestAllowed('GET',path,read,4177),false)
})

test('analytics permits only canonical merchant-cookie GET windows within a selected club',()=>{
  const headers={...read,cookie:'delta_merch_sid=a.b.c','x-club-id':auth['x-club-id']}
  const path='/reports/analytics'
  for(const days of [7,30])assert.equal(permit('GET',path+'?days='+days,headers),true)
  for(const suffix of ['', '?days=07','?days=31','?days=7&days=30','?days=7&clubId=2','?days=%37',
    '?DAYS=7','/extra?days=7','.csv?days=7','/?days=7']){
    assert.equal(permit('GET',path+suffix,headers),false,suffix)
  }
  const url=path+'?days=7'
  for(const h of [{...read,...auth},{...headers,...auth},{...headers,cookie:undefined},
    {...headers,'x-club-id':undefined},{...headers,'x-club-id':'9223372036854775808'},
    {...headers,'x-client-type':'APP_ANDROID'},{...headers,'x-workspace-mode':'PLATFORM_MODE'}]){
    assert.equal(permit('GET',url,h),false)
  }
  for(const method of ['POST','PUT','DELETE','PATCH','HEAD'])
    assert.equal(permit(method,url,{...headers,...login}),false)
})

test('real owner consent sends only its two exact paths and bounded same-origin JSON',()=>{
  const write={...login,...auth}
  assert.equal(permit('GET','/web/closure-ticket',{...read,...auth}),true)
  assert.equal(permit('POST','/web/closure-ticket/decision',{...write,'content-length':'2048'}),true)
  for(const [method,path,header] of [
    ['GET','/web/closure-ticket?clubId=2',{...read,...auth}],
    ['GET','/web/closure-ticket/decision',{...read,...auth}],
    ['POST','/web/closure-ticket',write],
    ['PUT','/web/closure-ticket/decision',write],
    ['POST','/web/closure-ticket/decision?ticket=x',write],
    ['POST','/web/closure-ticket/decision',{...write,'content-length':'2049'}],
    ['POST','/web/closure-ticket/decision',{...write,'content-type':'multipart/form-data; boundary=x'}],
    ['POST','/web/closure-ticket/decision',{...write,'content-length':'0','content-type':undefined}],
    ['POST','/web/closure-ticket/decision',{...write,authorization:undefined}],
    ['POST','/web/closure-ticket/decision',{...write,origin:'null'}],
  ])assert.equal(permit(method,path,header),false,path)
})

test('merchant WebSocket only upgrades the exact chat path with a same-origin ticket protocol',()=>{
  const ws={host,origin,upgrade:'websocket','sec-websocket-protocol':'delta.chat.v1, ticket.'+'a'.repeat(43)}
  assert.equal(permit('POST','/ws/ticket',{...login,...auth}),true)
  assert.equal(permit('GET','/ws/chat',ws),true)
  for(const path of ['/ws/chat?ticket=a','/ws/chat/','/ws/ticket','/web/me','/orders'])
    assert.equal(permit('GET',path,ws),false)
  for(const bad of [{upgrade:undefined},{origin:'null'},{origin:'http://127.0.0.1:4178'},{'sec-websocket-protocol':'delta.chat.v1'},auth])
    assert.equal(permit('GET','/ws/chat',{...ws,...bad}),false)
})

test('merchant bridge only permits own cookie issue at login/refresh and clear at self-auth writes',()=>{
  const route='/merchant-api/v1/auth/'
  const attributes='; Path=/merchant-api/v1; HttpOnly; SameSite=Strict; Max-Age='
  const set='delta_merch_sid=aaa.bbb.ccc'+attributes+'604800; Secure'
  const clear='delta_merch_sid='+attributes+'0; Secure'
  assert.equal(merchantBrowserSetCookie('POST',route+'password-login',[set]),set)
  assert.equal(merchantBrowserSetCookie('GET',route+'session',[set]),set)
  assert.equal(merchantBrowserSetCookie('POST',route+'logout',[clear]),clear)
  assert.equal(merchantBrowserSetCookie('POST',route+'change-password',[clear]),clear)
  for(const values of [[set,set],[clear],[set+'; Domain=idcgov.cn'],[set.replace('SameSite=Strict','SameSite=Lax')]])
    assert.equal(merchantBrowserSetCookie('POST',route+'password-login',values),undefined)
  for(const [method,path] of [['POST',route+'session'],['GET','/merchant-api/v1/ws/chat'],['GET','/media/public/test.jpg'],
    ['POST',route+'password-login?q=x'],['POST','/merchant-api/v1/web/invoices'],['POST','/platform-api/v1/auth/login']])
    assert.equal(merchantBrowserSetCookie(method,path,[set]),undefined)
})
