import assert from 'node:assert/strict'
import test from 'node:test'
import {clubs,closures,intakeQueueLabel,intakes,paymentVersions,receipt,receiptFor,referrals} from '../src/features/a2/contracts.ts'
const b='9223372036854775807',a='9007199254740999'
const wrapper=(rows:unknown[])=>({page:1,hasMore:false,items:rows})
test('intake queue status is a recorded receipt only; no private artifacts, digests, actor or action eligibility',()=>{
    const row={applicationId:b,submittedAt:'2026-01-01T01:00:00Z',expiresAt:'2026-01-02T01:00:00Z',
        delegated:0,state:'PENDING_REVIEW',webScreening:'RECORDED',licenseStatus:null,
        serviceDocument:'a'.repeat(64),licenseEvidence:'b'.repeat(64),licenseFile:'N/A',applicant:'Not projected',
        screeningId:b,actor:b,eligible:true}
    const [it]=intakes(wrapper([row])).items
    assert.equal(it.applicationId,b)
    assert.deepEqual(it.license,{status:null,at:null})
    assert.equal('document' in it.service,false)
    for(const key of ['licenseFile','applicant','screeningId','actor','eligible'])assert.equal(key in it,false)
    assert.equal(intakeQueueLabel(it),'初审已登记（需核对当前材料）')
    assert.equal(intakeQueueLabel({...it,state:'OPENED'}),'已开店')
    const [legacy]=intakes(wrapper([{...row,state:'PENDING_FINAL',webScreening:undefined}])).items
    assert.equal(intakeQueueLabel(legacy),'待审查')
    assert.throws(()=>intakes(wrapper([{...row,webScreening:'ELIGIBLE'}])))
})
test('unknown authorization is not favorable; official scope remains explicit and 63-bit club ID exact',()=>{
    const data={clubId:a,clubName:'测试私域',status:'ACTIVE',officialDemo:0,paymentEnabled:1,channel:'WECHAT_ISV_PS',
        onboarding:'ACTIVE',lastInspection:null,circuitBroken:null,activeVersion:b}
    const [r]=clubs(wrapper([data])).items
    assert.equal(r.clubId,a)
    assert.equal(r.circuitBroken,null)
    assert.equal(r.lastInspection,null)
    assert.equal(r.paymentEnabled,true)
    assert.equal(r.officialDemo,false)
    assert.throws(()=>clubs(wrapper([{...data,clubId:9007199254740999}])))
})
test('payments preserve retired status while discarding a raw receiver, API key and credential fields',()=>{
    const item={version:b,channel:'WECHAT_ISV_PS',state:'RETIRED',verified:true,maskedReceiver:'1234567888',
        ownDraft:false,reviewed:true,receiver:'88776655',credentialRef:'NEVER'}
    const [p]=paymentVersions(wrapper([item])).items
    assert.equal(p.version,b)
    assert.equal(p.maskedReceiver,null)
    assert.equal(p.state,'RETIRED')
    assert.equal('receiver' in p,false)
    assert.equal('credentialRef' in p,false)
    assert.equal(paymentVersions(wrapper([{...item,maskedReceiver:'****1234'}])).items[0].maskedReceiver,'****1234')
})
test('referral mutation binds the exact request and club, only stores a valid narrow receipt',()=>{
    const initial={clubId:a,requestId:b,category:'SETTLEMENT',reasonCode:'BANK_CHANGED',status:'OPEN',
        openedAt:'2026-01-01T01:00:00Z',handledAt:null,receiver:'not forwarded'}
    const [r]=referrals(wrapper([initial])).items
    assert.equal('receiver' in r,false)
    assert.deepEqual(receiptFor(r,'REFERRED',true),{
        path:'/ops/lifecycle/clubs/'+a+'/referrals/'+b,body:{outcome:'REFERRED'}
    })
    assert.throws(()=>receiptFor(r,'REFERRED',false))
    assert.throws(()=>receiptFor({...r,status:'REFERRED'},'DECLINED',true))
    const validate=receipt({clubId:a,requestId:b,outcome:'REFERRED'})
    assert.deepEqual(validate({clubId:a,requestId:b,status:'REFERRED'}),{clubId:a,requestId:b,status:'REFERRED'})
    assert.throws(()=>validate({clubId:'2',requestId:b,status:'REFERRED'}))
    assert.throws(()=>validate({clubId:a,requestId:b,status:'ACTIVE'}))
})
test('closure certification time is not invented by web when only the request exists',()=>{
    const [r]=closures(wrapper([{clubId:'2',clubName:'测试',status:'ACTIVE',requestedAt:'2026-01-01T01:00:00Z',checkedAt:null,closedAt:null,source:'PLATFORM',platformActor:'9',platformRequestedAt:'2026-01-01T01:00:00Z'}])).items
    assert.equal(r.checkedAt,null)
    assert.equal(r.closedAt,null)
    assert.equal(r.status,'ACTIVE')
})
