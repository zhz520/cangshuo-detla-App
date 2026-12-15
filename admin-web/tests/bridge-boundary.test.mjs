import {test} from 'node:test'
import assert from 'node:assert/strict'
import {bridgeAllowed,bridgeRequestAllowed,bodyLimit} from '../src/core/bridge.ts'
import {pathFor} from '../src/core/api.ts'

const host='127.0.0.1:4178'
const origin='http://'+host
const read={host,'sec-fetch-site':'same-origin','x-client-type':'PLATFORM_WEB'}
const login={...read,origin,'idempotency-key':'local-1','content-type':'application/json;charset=UTF-8','content-length':'128'}
const bearer='Bearer paw_'+'a'.repeat(43)
const prefix='/platform-api/v1/'
const permit=(method,path,headers)=>bridgeRequestAllowed(method,prefix+path,headers,4178)

test('canonical platform routes share the client matcher; other namespaces, ambiguous and sensitive query strings do not pass',()=>{
  assert.equal(bridgeAllowed('GET',pathFor('GET','/admins',{after:'9',limit:30})),true)
  for(const url of ['/merchant-api/v1/web/me','/api/v1/bootstrap','/media/public/'+('a'.repeat(64))+'.jpg',
    'https://example.invalid/platform-api/v1/roles',prefix+'ops/unknown',prefix+'auth/register',
    prefix+'auth/me?',prefix+'admins?after=1&after=2',prefix+'admins?%61fter=1',prefix+'admins?after=%31',
    prefix+'admins?phone=1',prefix+'admins?nickname=test',prefix+'admins?after=1&&limit=2',
    prefix+'admins?after=1#x',prefix+'roles/../admins',prefix+'roles%2f',prefix+'admin-role-requests/0/approve'])
    assert.equal(bridgeAllowed('GET',url),false,url)
  assert.equal(bridgeAllowed('OPTIONS',prefix+'auth/me'),false)
  assert.equal(bridgeAllowed('GET',prefix+'auth/login'),false)
})

test('loopback bridge pins host and browser origin, denies forged workspace, credential and upgrade headers',()=>{
  assert.equal(permit('GET','auth/me',read),true) // anonymous denial belongs to Java
  assert.equal(permit('GET','auth/me',{...read,authorization:bearer}),true)
  assert.equal(permit('POST','auth/login',login),true)
  assert.equal(permit('POST','auth/logout',{...read,authorization:bearer,origin,'idempotency-key':'local-2'}),true)
  for(const bad of [{origin:'null'},{host:'127.0.0.1:4177',origin:'http://127.0.0.1:4177'},
    {'sec-fetch-site':'same-site'},{'x-client-type':'MERCHANT_WEB'},{'x-workspace-mode':'MERCHANT_MODE'},
    {'x-club-id':'1'},{'x-forwarded-for':'127.0.0.1'},{cookie:'a=b'},{upgrade:'websocket'},
    {'x-operator-proof':'x'},{'content-length':'1'},{authorization:'Bearer not-an-admin-token'}])
    assert.equal(permit('GET','auth/me',{...read,...bad}),false)
  for(const bad of [{origin:undefined},{'idempotency-key':''},{'content-type':'text/plain'},{authorization:bearer},
    {'content-length':'4097'},{'content-encoding':'gzip'},{'transfer-encoding':'chunked'}])
    assert.equal(permit('POST','auth/login',{...login,...bad}),false)
  assert.equal(permit('POST','auth/logout',{...read,origin,'idempotency-key':'local-2'}),false)
})

test('the larger encoded request limits apply only to media and evidence registration',()=>{
  for(const endpoint of ['catalog/10/assets','catalog/10/disclosure'])
    assert.equal(bodyLimit(prefix+'ops/'+endpoint),900000)
  for(const endpoint of ['finance/invoices/3/register','finance/claims/42/proof'])
    assert.equal(bodyLimit(prefix+'ops/'+endpoint),1572864)
  for(const endpoint of ['catalog/2/storefront','catalog/2/assets/4','finance/invoices/3/proof','finance/claims/42/register'])
    assert.equal(bodyLimit(prefix+'ops/'+endpoint),131072)
})
