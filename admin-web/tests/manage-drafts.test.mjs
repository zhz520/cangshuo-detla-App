import { test } from 'node:test'
import assert from 'node:assert/strict'
import { channelCredentialDraft, defaultL1Config, patchCanActivate, patchDraftData, releaseCanActivate } from '../src/modules/manage/drafts.ts'

test('only Android optional and Android L1 can activate; each L1 draft clears irrelevant native artifacts',()=>{
  assert.equal(releaseCanActivate('APP_ANDROID','OPTIONAL'),true)
  assert.equal(patchCanActivate('APP_ANDROID','CONFIG'),true)
  for(const client of ['APP_IOS','APP_HARMONY','OTHER']){
    assert.equal(releaseCanActivate(client,'OPTIONAL'),false)
    assert.equal(patchCanActivate(client,'CONFIG'),false)
  }
  assert.equal(releaseCanActivate('APP_ANDROID','MANDATORY'),false)
  assert.equal(patchCanActivate('APP_ANDROID','NATIVE_PATCH'),false)
  const form={patchKind:'CONFIG',baseVersionCode:3,downloadUrl:'fixture',patchSha256:'fixture',
    patchSignature:'fixture',patchBytes:99,configText:defaultL1Config}
  assert.deepEqual(patchDraftData(form),{baseVersionCode:0,downloadUrl:'',patchSha256:'',patchSignature:'',
    patchBytes:0,configJson:{homeAnnouncement:''}})
  assert.deepEqual(patchDraftData({...form,configText:'{"homeAnnouncement":"海风","showPromoBanner":false}'}).configJson,
    {homeAnnouncement:'海风',showPromoBanner:false})
  for(const data of [{homeNotice:'mistake'},{showPromoBanner:'false'},{homeAnnouncement:'<text>'},
    {homeAnnouncement:'x'.repeat(141)},{homeAnnouncement:'x\ny'},null,[]]){
    assert.throws(()=>patchDraftData({...form,configText:JSON.stringify(data)}),SyntaxError)
  }
  assert.equal(patchDraftData({...form,patchKind:'NATIVE_PATCH'}).patchBytes,99)
})

test('SMS draft credentials may be left untouched or replaced only as a full pair',()=>{
  assert.equal(channelCredentialDraft('SMS_ALIYUN',{accessKeyId:' ',accessKeySecret:''}),undefined)
  assert.throws(()=>channelCredentialDraft('SMS_ALIYUN',{accessKeyId:'fixture',accessKeySecret:''}),TypeError)
  assert.throws(()=>channelCredentialDraft('SMS_ALIYUN',{accessKeyId:'',accessKeySecret:'fixture'}),TypeError)
  assert.deepEqual(channelCredentialDraft('SMS_ALIYUN',{accessKeyId:'fixture1',accessKeySecret:'fixture2'}),
    {accessKeyId:'fixture1',accessKeySecret:'fixture2'})
  assert.deepEqual(channelCredentialDraft('OAUTH_WECHAT',{appSecret:'fixture'}),{appSecret:'fixture'})
})
