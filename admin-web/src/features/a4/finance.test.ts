import {bridgeAllowed} from '../../core/bridge.ts'
import {allowed,locate,toHash,validateRoutes} from '../../core/routes.ts'
import {a4Routes} from './routes.ts'
import {a5Routes} from '../a5/routes.ts'
import {a6Routes} from '../a6/routes.ts'
import {test} from 'node:test'
import assert from 'node:assert/strict'
import {createAdminApi,pathFor} from '../../core/api.ts'
import {checkGrade,dateText,decodeChecks,decodeExceptions,decodeFeeProposals,decodeFees,decodeInvoiceProposals,
  decodeInvoices,decodeLedger,expectedReceipt,feeInput,feeTarget,mayReview,money,stateLabel} from './contracts.ts'

const checkedAt='2026-12-14T02:05:00'
const day='2026-12-13',large='9223372036854775806',packet=(items:unknown[])=>({page:1,hasMore:false,items})
const mark=Array.from({length:9},(_,i)=>({checkNo:i+1,result:'PASS' as const,anomalies:'0',reason:'OBSERVED'}))
const invoice={requestId:large,clubId:'2',period:'2026-11',grossCents:large,discountCents:'59',
  amountCents:'9223372036854775747',submittedAt:checkedAt,state:'PENDING'}
const proposal={proposalId:'991',targetId:large,createdAt:checkedAt,ownProposal:'0',decidedAt:null,state:'PENDING'}

test('A4 service carries only bounded bps and plural historical readings',()=>{
  assert.equal(feeInput('0',large,false),0)
  assert.equal(feeInput('10000','0',false),10000)
  assert.equal(feeInput('',large,true),null)
  assert.throws(()=>feeInput('', '0', true))
  assert.throws(()=>feeInput('10001',large,false))
  assert.throws(()=>feeInput('1.5',large,false))
  assert.throws(()=>feeTarget('01'))
  assert.equal(feeTarget(large),large)
  assert.equal(decodeFees({...packet([{clubId:large,clubName:'已授权试验店',customBps:null,paymentEnabled:0,ceilingBps:null,
    inspectedAt:null,lastInspection:null,circuitBroken:null,validUntil:null,lastAuthorized:null,agingAlerts:large}]),defaultBps:300})
    .items[0]?.agingAlerts,large)
  assert.equal(decodeFeeProposals(packet([{...proposal,targetId:'0',terms:{feeBps:175}}])).items[0]?.feeBps,175)
  assert.throws(()=>decodeFeeProposals(packet([{...proposal,targetId:'0',terms:{feeBps:null}}])))
})
test('only non-own pending entry with corresponding live permission may be selected',()=>{
  assert.equal(mayReview({state:'PENDING',ownProposal:false},true),true)
  for(const state of ['EXPIRED','REJECTED','APPROVED','AWAITING_TAX_PROVIDER','UNKNOWN'])
    assert.equal(mayReview({state,ownProposal:false},true),false)
  assert.equal(mayReview({state:'PENDING',ownProposal:true},true),false)
  assert.equal(mayReview({state:'PENDING',ownProposal:false},false),false)
})
test('9/9 only with overall PASS and nine exact, unique passing checks',()=>{
  assert.equal(checkGrade('PASS',mark),'PASS')
  assert.equal(checkGrade('PASS',mark.slice(1)),'NOT_VERIFIABLE')
  assert.equal(checkGrade('PASS',[...mark.slice(1),mark[1]!]),'NOT_VERIFIABLE')
  assert.equal(checkGrade('PASS',[...mark,{...mark[0]!,checkNo:10}]),'NOT_VERIFIABLE')
  assert.equal(checkGrade('PASS',[...mark.slice(1),{...mark[0]!,checkNo:10}]),'NOT_VERIFIABLE')
  assert.equal(checkGrade('PASS',[...mark.slice(1),{...mark[0]!,anomalies:'1'}]),'NOT_VERIFIABLE')
  assert.equal(checkGrade('NOT_VERIFIABLE',mark),'NOT_VERIFIABLE')
  assert.equal(checkGrade('FAIL',mark),'FAIL')
  assert.equal(checkGrade('PASS',[...mark.slice(1),{...mark[0]!,result:'FAIL'}]),'FAIL')
})
test('missing channel bills and unknown checks remain unknown, never synthetic zero pass',()=>{
  const r=decodeChecks({clubId:large,businessDay:day,bills:[],audit:{checkedAt,result:'NOT_VERIFIABLE',
    checks:[{...mark[0],result:'NOT_VERIFIABLE'},...mark.slice(1)],pendingActions:'0',overdueOrders:'0',
    promoEarnedCents:large,promoPenaltyCents:'-200',promoNetCents:'-9007199254740993',promoFrozenCents:'0',
    promoPaidCents:'0',promoRecoveryCents:'0',promoAvailableCents:'0'}})
  assert.equal(r.audit.grade,'NOT_VERIFIABLE')
  assert.equal(r.bills.length,0)
  const complete={clubId:large,businessDay:day,bills:[],audit:{...r.audit,result:'PASS',checks:mark}}
  assert.equal(decodeChecks(complete).audit.grade,'NOT_VERIFIABLE')
  assert.equal(decodeChecks({...complete,bills:[{version:'1',trades:'0',splits:'0',recordedAt:checkedAt}]}).audit.grade,'PASS')
  assert.equal(money(null),'未取得')
  assert.equal(money(r.audit.promoNetCents),'¥ -90071992547409.93')
  assert.throws(()=>dateText('2026-02-29'))
})
test('read-only ledger keeps the authoritative type and full 63-bit cents and identifiers',()=>{
  const r=decodeLedger({businessDay:day,postings:packet([{actionId:large,seq:'1',leg:'COMMISSION_RETURN',
    account:'WX_PAYABLE',deltaCents:'-9007199254740993',beforeCents:large,afterCents:'9214364837600034813',postedAt:checkedAt}]),
    rebates:packet([])})
  assert.equal(r.postings.items[0]?.actionId,large)
  assert.equal(r.postings.items[0]?.deltaCents,'-9007199254740993')
  assert.equal(r.postings.items[0]?.leg,'COMMISSION_RETURN')
  assert.throws(()=>pathFor('POST','/ops/finance/exceptions/991/resolve'))
  assert.throws(()=>pathFor('POST','/ops/clubs/2/wechat-ps-check'))
})
test('A5 red and blue records preserve independent references and null unknown amounts',()=>{
  const r=decodeExceptions({cases:packet([{actionId:large,businessDay:day,finding:'WRONG_CONTROL_AMOUNT',postedCents:'4',
    businessCents:'5',billCents:null,redId:'991',blueId:'992',correctionDay:day,proposed:true}]),alerts:packet([])})
  assert.equal(r.cases.items[0]?.redId,'991')
  assert.equal(r.cases.items[0]?.blueId,'992')
  assert.equal(r.cases.items[0]?.billCents,null)
})
test('A6 requires reviewed discounts, exact amounts and renders incomplete provider state',()=>{
  assert.equal(decodeInvoices(packet([invoice])).items[0]?.amountCents,invoice.amountCents)
  assert.throws(()=>decodeInvoices(packet([{...invoice,grossCents:Number(large)}])))
  assert.throws(()=>decodeInvoices(packet([{...invoice,amountCents:'0'}])))
  assert.throws(()=>decodeInvoiceProposals(packet([{...proposal,terms:{discountReviewed:false}}])))
  assert.equal(decodeInvoiceProposals(packet([{...proposal,terms:{discountReviewed:true}}])).items[0]?.targetId,large)
  assert.equal(stateLabel('AWAITING_TAX_PROVIDER'),'待税务服务 · 未开票')
  const decode=expectedReceipt(large,'AWAITING_TAX_PROVIDER','991')
  assert.equal(decode({...proposal,state:'AWAITING_TAX_PROVIDER'}).state,'AWAITING_TAX_PROVIDER')
  assert.throws(()=>decode({...proposal,state:'APPROVED'}))
  assert.throws(()=>decode({...proposal,targetId:'2',state:'AWAITING_TAX_PROVIDER'}))
})
test('exact A4/A6 management paths: same immutable request key/body on network retry; no proof',async()=>{
  const seen:Array<{url:string;key:string|null;proof:string|null;body:unknown}>=[]
  let state='PENDING',targetId='0',failed=false
  const scope={token:'paw_'+'A'.repeat(43),epoch:1,signal:new AbortController().signal}
  const api=createAdminApi({capture:()=>scope,current:value=>value===scope,reject:()=>{},fetcher:async(url,init)=>{
    const headers=new Headers(init?.headers)
    seen.push({url:String(url),key:headers.get('Idempotency-Key'),proof:headers.get('X-Operator-Proof'),body:JSON.parse(String(init?.body))})
    if(!failed){failed=true;throw new TypeError('network')}
    return Response.json({code:200,data:{proposalId:'991',targetId,state}})
  }})
  const a=api.prepareWrite('POST','/ops/finance/fees/0',{decode:expectedReceipt('0','PENDING'),body:{terms:{feeBps:225}}})
  await assert.rejects(a.run())
  assert.equal((await a.run()).proposalId,'991')
  assert.deepEqual(seen[0],seen[1])
  state='REJECTED'
  await api.prepareWrite('POST','/ops/finance/fees/105',{decode:expectedReceipt('0','REJECTED','991'),body:{approve:false}}).run()
  state='PENDING';targetId=large
  await api.prepareWrite('POST',`/ops/finance/invoices/${large}/register`,{decode:expectedReceipt(large,'PENDING'),body:{discountReviewed:true}}).run()
  state='AWAITING_TAX_PROVIDER'
  await api.prepareWrite('POST','/ops/finance/invoices/991/review',{decode:expectedReceipt(large,'AWAITING_TAX_PROVIDER','991'),body:{approve:true}}).run()
  assert.deepEqual(seen.map(r=>r.url),[
    '/platform-api/v1/ops/finance/fees/0','/platform-api/v1/ops/finance/fees/0','/platform-api/v1/ops/finance/fees/105',
    '/platform-api/v1/ops/finance/invoices/'+large+'/register','/platform-api/v1/ops/finance/invoices/991/review'])
  assert.equal(new Set(seen.map(r=>r.key)).size,4)
  assert.ok(seen.every(r=>r.key&&r.proof===null))
})

test('registered routes require exact grants, and the bridge exposes only verified web flows',()=>{
  const routes=[...a4Routes,...a5Routes,...a6Routes]
  validateRoutes(routes)
  assert.equal(routes.length,5)
  for(const route of routes) {
    assert.equal(locate(toHash(route),routes)?.id,route.id)
    const scope=route.id.split('.')[0]?.toUpperCase()+'.read'
    assert.equal(allowed(route.access,[]),false)
    assert.equal(allowed(route.access,[scope]),true)
    assert.equal(allowed(route.access,[scope.replace('.read','.approve')]),false)
  }
  for(const path of ['/ops/fees','/ops/fees/proposals?page=1','/ops/checks?clubId=2&date=2026-12-13',
    '/ops/exceptions?clubId=2&page=1','/ops/ledger?clubId=2&page=1','/ops/invoices','/ops/invoices/proposals'])
    assert.equal(bridgeAllowed('GET','/platform-api/v1'+path),true)
  for(const path of ['/ops/finance/fees/0','/ops/finance/fees/91','/ops/finance/invoices/93/review','/ops/finance/invoices/99/register'])
    assert.equal(bridgeAllowed('POST','/platform-api/v1'+path),true)
  for(const path of ['/ops/fees/0/proposals','/ops/fees/proposals/91/review','/ops/invoices/93/proposals','/ops/invoices/proposals/99/review'])
    assert.equal(bridgeAllowed('POST','/platform-api/v1'+path),false)
  for(const path of ['/ops/finance/exceptions/99/propose','/ops/finance/exceptions/99/resolve','/ops/clubs/2/wechat-ps-check'])
    assert.equal(bridgeAllowed('POST','/platform-api/v1'+path),false)
})
