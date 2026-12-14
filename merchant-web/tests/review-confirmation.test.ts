import test from 'node:test'
import assert from 'node:assert/strict'
import {confirmationScope,mayDispatch} from '../src/core/confirmation.ts'

test('首发只使用最新同店同员工、同路由及当前页面代际的批准提示',()=>{
    const actor={epoch:5,clubId:'2',staffId:'201',permissions:['orders.read','refund.approve']}
    const route={id:'m2.refunds',params:{},query:{page:'1'}}
    const scope=confirmationScope(actor,route)
    const intent={scope,version:9,retryUnknown:false}
    assert.equal(mayDispatch(intent,scope,9,()=>true),true)
    assert.equal(mayDispatch(intent,scope,9,()=>false),false)
    assert.equal(mayDispatch(intent,scope,10,()=>true),false)
    for(const changed of [confirmationScope(actor,{...route,query:{page:'2'}}),
        confirmationScope(actor,{...route,id:'m2.complaints'}),confirmationScope({...actor,clubId:'3'},route),
        confirmationScope({...actor,permissions:['orders.read']},route),confirmationScope(null,route)]){
        assert.equal(mayDispatch(intent,changed,9,()=>true),false)
    }
})

test('同一次已发送但结果未知才可保留请求，即使列表行因已有结果刷新消失；切店或切路不重试',()=>{
    const actor={epoch:5,clubId:'2',staffId:'201',permissions:['withdraw.approve']}
    const route={id:'m4.deposits'}
    const scope=confirmationScope(actor,route)
    const intent={scope,version:11,retryUnknown:false}
    const stale=()=>{throw new Error('拒绝复用过期读模型')}
    assert.equal(mayDispatch(intent,scope,12,stale),false)
    intent.retryUnknown=true
    assert.equal(mayDispatch(intent,scope,12,stale),true)
    assert.equal(mayDispatch(intent,confirmationScope({...actor,epoch:6},route),12,stale),false)
    assert.equal(mayDispatch(intent,confirmationScope(actor,{id:'m4.players'}),12,stale),false)
})
