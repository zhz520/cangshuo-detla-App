import {test} from 'node:test'
import assert from 'node:assert/strict'
import {adminBrowserSetCookie,bridgeAllowed,bridgeRequestAllowed,bodyLimit} from '../src/core/bridge.ts'
import {createAdminApi,pathFor} from '../src/core/api.ts'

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
  assert.equal(permit('GET','auth/me',{...read,cookie:'delta_plat_sid=paw_'+'a'.repeat(43)}),true)
  assert.equal(permit('POST','auth/login',login),true)
  assert.equal(permit('POST','auth/logout',{...read,authorization:bearer,origin,'idempotency-key':'local-2'}),true)
  assert.equal(permit('POST','auth/logout',{...read,cookie:'delta_plat_sid=paw_'+'a'.repeat(43),origin,'idempotency-key':'local-2'}),true)
  for(const bad of [{origin:'null'},{host:'127.0.0.1:4177',origin:'http://127.0.0.1:4177'},
    {'sec-fetch-site':'same-site'},{'x-client-type':'MERCHANT_WEB'},{'x-workspace-mode':'MERCHANT_MODE'},
    {'x-club-id':'1'},{'x-forwarded-for':'127.0.0.1'},{cookie:'a=b'},{cookie:'delta_plat_sid=bad'},{upgrade:'websocket'},
    {'x-operator-proof':'x'},{'content-length':'1'},{authorization:'Bearer not-an-admin-token'}])
    assert.equal(permit('GET','auth/me',{...read,...bad}),false)
  for(const bad of [{origin:undefined},{'idempotency-key':''},{'content-type':'text/plain'},{authorization:bearer},
    {'content-length':'4097'},{'content-encoding':'gzip'},{'transfer-encoding':'chunked'}])
    assert.equal(permit('POST','auth/login',{...login,...bad}),false)
  assert.equal(permit('POST','auth/logout',{...read,origin,'idempotency-key':'local-2'}),false)
})

test('registered console routes obey the same method, tenant, object, query and upload constraints end to end',()=>{
  const write={...login,authorization:bearer}
  for(const path of ['admins','admins/1/access','admins/1/reset','admins/1/retire','auth/change-password','auth/finance-enrollment'])
    assert.equal(permit('POST',path,write),true,path)
  for(const path of ['admins/0/access','admins/01/reset','admins/1/retire?force=true','auth/register'])
    assert.equal(permit('POST',path,write),false,path)
  assert.equal(permit('GET','ops/catalog/clubs?page=1',read),true)
  for(const item of ['products','categories','banners','news','assets','invites']){
    const resource='ops/catalog/2/'+item
    assert.equal(permit('GET',resource+'?page=3',read),true,item)
    assert.equal(permit('GET',resource+'/8',read),true,item)
    assert.equal(permit('POST',resource,write),true,item)
    assert.equal(permit('POST',resource+'/8',write),false,item)
    assert.equal(permit('POST',resource+'?page=3',write),false,item)
  }
  for(const path of ['storefront','disclosure','assets']){
    const url='ops/catalog/2/'+path
    const cap=path==='storefront'?131072:900000
    assert.equal(permit('POST',url,{...write,'content-length':String(cap)}),true)
    assert.equal(permit('POST',url,{...write,'content-length':String(cap+1)}),false)
  }
  for(const bad of ['0/news','01/invites','1/../admin','1/assets/9223372036854775808','1/disclosure','1/news?mobile=1'])
    assert.equal(permit('GET','ops/catalog/'+bad,read),false,bad)
})

test('proxied finance and moderation endpoints are narrow and independent of query key order',()=>{
  const write={...login,authorization:bearer}
  for(const query of ['limit=50&after=9223372036854775807','after=9223372036854775807&limit=50'])
    assert.equal(permit('GET','admins?'+query,read),true,query)
  assert.equal(permit('GET','audit-logs?actor=0&permission=&module=&from=0&until=0&before=0&limit=100',read),true)
  for(const query of ['limit=101','after=9223372036854775808','after=1&after=2','after=%30','limit=01','limit='+('9'.repeat(40))])
    assert.equal(permit('GET','admins?'+query,read),false,query)
  assert.equal(permit('GET','ops/catalog/orders?ref=O_9&page=1',read),true)
  assert.equal(permit('POST','ops/catalog/users/search',write),true)
  assert.equal(permit('GET','ops/catalog/users/search?phone=123',read),false)
  assert.equal(permit('GET','ops/catalog/orders?ref=ABC.DEF',read),false)
  assert.equal(permit('GET','ops/finance/summary/2?date=2024-02-29',read),true)
  assert.equal(permit('GET','ops/finance/summary/2?date=2025-02-29',read),false)
  assert.equal(permit('POST','ops/finance/invoices/2/register',write),true)
  assert.equal(permit('POST','ops/finance/periods',write),false)
  assert.equal(permit('GET','ops/publishing/preview?chunk=4&kind=STORE&purpose=MODERATION&clubId=1&itemId=1&revision=1',read),true)
  for(const bad of ['chunk=5','chunk=0&chunk=0','kind=CHAT','purpose=download','clubId=0','revision=0'])
    assert.equal(permit('GET','ops/publishing/preview?'+bad,read),false,bad)
  assert.equal(permit('POST','ops/publishing/preview',write),false)
  assert.equal(permit('GET','ops/publishing/future-feature',read),false)
})

test('V050 and V051 installed routes are enforceable without adding a signed or alternate write path',()=>{
  const write={...login,authorization:bearer}
  for(const route of ['dashboard','intakes/2','intakes/2/evidence','clubs/8','clubs/8/runoff','closures?page=2'])
    assert.equal(permit('GET','ops/lifecycle/'+route,read),true,route)
  for(const route of ['maintenance','intakes/2/decision','clubs/8/profile','clubs/8/status','clubs/8/payments',
    'clubs/8/runoff','clubs/8/close','clubs/8/referrals/12'])
    assert.equal(permit('POST','ops/lifecycle/'+route,write),true,route)
  assert.equal(permit('GET','ops/finance/payments/8?page=2',read),true)
  assert.equal(permit('POST','ops/finance/payments/8/1/review',write),true)
  assert.equal(permit('POST','auth/finance-enrollment',login),false)
  assert.equal(permit('POST','auth/finance-enrollment',write),true)
  for(const route of ['ops/maintenance','ops/A3-B/review','ops/A7/review','ops/A11/review','ops/versions',
    'ops/fees/0/proposals','ops/invoices/proposals/5/review','ops/payment-change-requests/5/receipt',
    'admins/5/role-requests','admin-role-requests/5/approve','ops/lifecycle/intakes/2/evidence',
    'ops/lifecycle/clubs/8/referrals/1?clubId=8','ops/finance/payments/8/1/review?override=yes'])
    assert.equal(permit('POST',route,write),false,route)
  assert.equal(permit('POST','ops/lifecycle/maintenance',{...write,'x-operator-proof':'example'}),false)
  assert.equal(permit('GET','admin-role-requests?after=0&limit=10',read),true)
  assert.equal(permit('GET','ops/fees/proposals?page=1',read),true)
})

test('web client never stores or sends a signing string and keeps identity and finance verification body-only',async()=>{
  const calls=[]
  const scope={token:bearer.slice(7),epoch:1,signal:new AbortController().signal}
  const api=createAdminApi({capture:()=>scope,current:()=>true,reject(){},fetcher:async(url,init)=>{
    calls.push({url,body:JSON.parse(init.body),header:init.headers.get('X-Operator-Proof'),key:init.headers.get('Idempotency-Key')})
    return Response.json({code:200,data:true})
  }})
  const step=api.prepareWrite('POST','/ops/lifecycle/maintenance',{body:{enabled:false},decode:x=>x})
  assert.equal(Object.hasOwn(step,'runLegacyProof'),false)
  await step.run(undefined,'test confirmation')
  await step.run()
  assert.deepEqual(calls[0].body,{enabled:false,currentPassword:'test confirmation'})
  assert.deepEqual(calls[1].body,{enabled:false})
  assert.equal(calls[0].key,calls[1].key)
  for(const [route,extra] of [['/admins/2/access',[]],['/auth/finance-enrollment',['next test value','test enrollment']]]){
    const intent=api.prepareWrite('POST',route,{body:{},decode:x=>x})
    assert.throws(()=>intent.run())
    await intent.run(undefined,'current test value',...extra)
  }
  assert.deepEqual(calls[3].body,{currentPassword:'current test value',newPassword:'next test value',enrollmentCode:'test enrollment'})
  assert.ok(calls.every(c=>c.header===null&&!c.url.includes('test')))
})

test('the larger encoded request limits apply only to media and evidence registration',()=>{
  for(const endpoint of ['catalog/10/assets','catalog/10/disclosure'])
    assert.equal(bodyLimit(prefix+'ops/'+endpoint),900000)
  for(const endpoint of ['finance/invoices/3/register','finance/claims/42/proof'])
    assert.equal(bodyLimit(prefix+'ops/'+endpoint),1572864)
  for(const endpoint of ['catalog/2/storefront','catalog/2/assets/4','finance/invoices/3/proof','finance/claims/42/register'])
    assert.equal(bodyLimit(prefix+'ops/'+endpoint),131072)
})

test('V056 manage browser route contract is exact across paths, methods and query values',()=>{
  const write={...login,authorization:bearer}
  const paths=[
    ['users','?q=9223372036854775807&status=FROZEN&ageStatus=MINOR&page=100000&size=100'],
    ['orders','?clubId=9223372036854775807&q=ORDER-2&status=WAIT_CONFIRM&page=100000&size=100'],
    ['channels',''],['releases','?clientType=APP_ANDROID'],['patches','?patchKind=CONFIG'],
  ]
  for(const [path,query] of paths){
    assert.equal(permit('GET','ops/manage/'+path+query,read),true,path)
    assert.equal(permit('POST','ops/manage/'+path,write),false,path)
    assert.equal(permit('HEAD','ops/manage/'+path,read),false,path)
  }
  const posts=['users/batch','users/save','users/delete','orders/batch','clubs/batch','clubs/save','channels/save','channels/batch',
    'releases/save','releases/batch','patches/save','patches/batch']
  for(const path of posts){
    const r='ops/manage/'+path
    assert.equal(permit('POST',r,write),true,path)
    assert.equal(permit('POST',r,login),false,path)
    assert.equal(permit('GET',r,read),false,path)
    assert.equal(permit('POST',r+'?page=1',write),false,path)
  }
  for(const bad of ['unknown','users/status','orders/2','users?ageStatus=VERIFIED','users?status=WAIT_PAY',
    'users?page=100001','users?size=101','users?page=1&page=2','users?q=%61','users?q=ID_A','users?q=12345678901234567890','users?q=13800000000','users?phone=1',
    'orders?status=FROZEN','orders?clubId=0','orders?clubId=9223372036854775808','orders?page=100001',
    'orders?ageStatus=MINOR','channels?page=1','releases?clientType=android',
    'releases?status=ACTIVE','patches?patchKind=EXECUTABLE','patches?clientType=APP_ANDROID'])
    assert.equal(permit('GET','ops/manage/'+bad,read),false,bad)
  assert.equal(permit('GET','ops/manage/users?status=&q=&ageStatus=',read),true)
  assert.equal(permit('GET','ops/manage/users?q=13800000',read),true)
  for(const route of ['users/save','users/delete','orders/batch','clubs/save']){
    const path='ops/manage/'+route
    assert.equal(permit('POST',path,{...write,'content-type':undefined,'content-length':'0'}),false,path)
    assert.equal(permit('POST',path,{...write,'content-length':'131073'}),false,path)
    assert.equal(permit('POST',path,{...write,'content-length':'131072'}),true,path)
    assert.equal(permit('POST',path,{...write,'content-type':'text/plain'}),false,path)
    assert.equal(permit('POST',path,{...write,'x-promotion-proof':'fixture'}),false,path)
  }
  assert.equal(permit('GET','ops/manage/orders?status=&q=&size=1',read),true)
  assert.equal(permit('GET','ops/manage/releases?clientType=',read),true)
  assert.equal(permit('GET','ops/manage/patches?patchKind=',read),true)
})

test('payment channel records accept public metadata but cannot send credentials from the browser',async()=>{
  const sent=[],scope={token:bearer.slice(7),epoch:1,signal:new AbortController().signal}
  const api=createAdminApi({capture:()=>scope,current:()=>true,reject(){},fetcher:async(url,init)=>{
    sent.push({url,body:JSON.parse(init.body)})
    return Response.json({code:200,data:true})
  }})
  const pay={channelKey:'PAY_WECHAT_ISV',enabled:false,config:{provider:'WECHAT_ISV_PS',spMchid:'1234'}}
  const prepare=body=>api.prepareWrite('POST','/ops/manage/channels/save',{body,decode:x=>x})
  for(const body of [{...pay,secrets:{privateKeyPem:'fixture'}},{...pay,secrets:{apiV3Key:'fixture'}},
    {...pay,config:{...pay.config,apiV3Key:'fixture'}},{...pay,secrets:{}},{...pay,enabled:true}])
    assert.throws(()=>prepare(body),{kind:'protocol'})
  assert.throws(()=>api.prepareWrite('POST','/ops/manage/channels/batch',{
    body:{channelKeys:['PAY_WECHAT_ISV','SMS_ALIYUN'],enabled:true},decode:x=>x,
  }),{kind:'protocol'})
  assert.equal(sent.length,0)
  assert.equal(await prepare(pay).run(),true)
  assert.deepEqual(sent,[{url:prefix+'ops/manage/channels/save',body:pay}])
})

test('only exact user save carries the target password and independent current-password check in the protected body',async()=>{
  const calls=[],scope={token:bearer.slice(7),epoch:1,signal:new AbortController().signal}
  const api=createAdminApi({capture:()=>scope,current:()=>true,reject(){},fetcher:async(url,init)=>{
    const wire=new Headers(init.headers)
    assert.equal(bridgeRequestAllowed(init.method,url,{...read,origin,authorization:wire.get('Authorization'),
      'idempotency-key':wire.get('Idempotency-Key'),'content-length':String(Buffer.byteLength(init.body)),
      'content-type':wire.get('Content-Type')},4178),true)
    assert.equal(init.credentials,'same-origin')
    assert.equal(init.cache,'no-store')
    assert.equal(url,'/platform-api/v1/ops/manage/users/save')
    calls.push(JSON.parse(init.body))
    return Response.json({code:200,data:{created:true}})
  }})
  const route='/ops/manage/users/save'
  const create={phone:'13800000000',shortId:'1380000',status:'ACTIVE',password:'synthetic target password'}
  const id='9223372036854775807'
  const operator='synthetic operator password'
  const prepare=body=>api.prepareWrite('POST',route,{body,decode:x=>x})
  for(const body of [{...create,currentPassword:operator},{...create,proof:'fixture'},
    {...create,credentials:'fixture'},{...create,password:'短短'},{...create,password:{value:'fixture'}},
    {...create,password:'密'.repeat(25)},{userId:id,phone:create.phone},{userId:id,shortId:create.shortId},
    {userId:'9223372036854775808',status:'ACTIVE'},{phone:create.phone}])
    assert.throws(()=>prepare(body),{kind:'protocol'})
  assert.throws(()=>api.prepareWrite('POST','/ops/manage/users/batch',{body:{password:create.password},decode:x=>x}),{kind:'protocol'})
  assert.throws(()=>api.get('/ops/manage/users',{query:{q:create.phone},decode:x=>x}),{kind:'protocol'})
  assert.throws(()=>prepare(create).run(),{kind:'protocol'})
  assert.throws(()=>prepare({userId:id,status:'FROZEN'}).run(undefined,operator),{kind:'protocol'})
  assert.equal(calls.length,0)
  await prepare(create).run(undefined,operator)
  await prepare({userId:id,password:create.password}).run(undefined,operator)
  await prepare({userId:id,status:'FROZEN'}).run()
  assert.deepEqual(calls,[{...create,currentPassword:operator},
    {userId:id,password:create.password,currentPassword:operator},{userId:id,status:'FROZEN'}])
})

test('canonical name search round-trips Unicode, space and plus only on selected manage reads',()=>{
  const q='张 三 C++'
  for(const r of ['clubs','products','talents','cs/staff']){
    const p='/ops/manage/'+r
    assert.equal(bridgeAllowed('GET',pathFor('GET',p,{q})),true,r)
    assert.equal(permit('GET',p.slice(1)+'?q=%41',read),false,r)
  }
  assert.equal(bridgeAllowed('GET',pathFor('GET','/ops/manage/products',{platform:'双端'})),true)
  assert.equal(permit('GET','ops/manage/users?q=13800000000',read),false)
  assert.equal(permit('GET','ops/manage/users?q=%E5%BC%A0',read),false)
  assert.equal(permit('POST','ops/manage/clubs?q=title',login),false)
  assert.equal(permit('GET','ops/manage/app/banners?clubId=-1',read),true)
  assert.equal(permit('GET','ops/manage/app/notices?clubId=0',read),true)
  for(const path of ['ops/manage/app/shortcuts?clubId=-1','ops/manage/categories?clubId=-1','ops/manage/users?clubId=-1',
    'ops/manage/talents?clubId=','ops/manage/cs/messages?clubId=0&conversationId=1'])
    assert.equal(permit('GET',path,read),false,path)
  for(const path of ['ops/manage/clubs/create','ops/manage/clubs/delete','ops/manage/cs/reply','ops/manage/cs/close'])
    assert.equal(permit('POST',path,{...login,authorization:bearer}),false,path)
})
test('only exact admin identity routes set or clear the bounded host-only session cookie',()=>{
  const token='delta_plat_sid=paw_'+'a'.repeat(43)
  const attributes='; Path=/platform-api/v1; HttpOnly; SameSite=Strict; Max-Age='
  const good=token+attributes+'604800; Secure'
  const clear='delta_plat_sid='+attributes+'0; Secure'
  assert.equal(adminBrowserSetCookie('POST',prefix+'auth/login',[good,'other=ignore']),good)
  for(const route of ['logout','change-password','finance-enrollment'])
    assert.equal(adminBrowserSetCookie('POST',prefix+'auth/'+route,[clear]),clear,route)
  for(const values of [[good,good],[clear],[good+'; Domain=idcgov.cn'],[good.replace('HttpOnly; ','')]])
    assert.equal(adminBrowserSetCookie('POST',prefix+'auth/login',values),undefined)
  for(const [method,route] of [['GET','auth/login'],['GET','auth/me'],['POST','auth/login?q=x'],['POST','ops/manage/users/save']])
    assert.equal(adminBrowserSetCookie(method,prefix+route,[good]),undefined)
})
