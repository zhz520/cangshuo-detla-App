import {test} from 'node:test'
import assert from 'node:assert/strict'
import {amountOf,catalog,complaints,id,money,orderFilters,refundStage,refunds,replacements,reviews,type Refund} from '../src/features/m2/contracts.ts'

test('规范十进制字段完整保留 63 位主键和金额，拒绝 Number/前导零/浮点或溢出',()=>{
    assert.equal(id('9223372036854775807'),'9223372036854775807')
    assert.equal(money('9007199254740993'),'9007199254740993')
    for(const value of [9007199254740993,'0009','-2','1e3','1.1','9223372036854775808']){
        assert.throws(()=>id(value))
        assert.throws(()=>money(value))
    }
})
test('建单目录限定 APP_ANDROID 的有效普通 SKU，数量/加购在整数分重新核对',()=>{
    const c={
        targetClient:'APP_ANDROID',categories:[{categoryId:'5',orderFields:'["REGION","NOTE"]'}],
        products:[
            {productId:'20',categoryId:'5',title:'测试商品',onSale:true,purchaseMode:'NORMAL'},
            {productId:'21',categoryId:'5',title:'仅咨询',onSale:true,purchaseMode:'CONSULT'}
        ],
        skus:[
            {skuId:'9007199254740993',productId:'20',name:'单局',unit:'局',priceCents:'1999',onSale:true,approved:true},
            {skuId:'25',productId:'20',name:'套餐',unit:'组',priceCents:'9900',onSale:true,approved:false},
            {skuId:'26',productId:'21',name:'咨询',unit:'次',priceCents:'999',onSale:true,approved:true}
        ],
        addons:[{addonId:'40',productId:'20',name:'录屏',priceCents:'200',active:true},
            {addonId:'41',productId:'21',name:'录屏',priceCents:'300',active:true}]
    }
    const [sku]=catalog(c)
    assert.equal(catalog(c).length,1)
    assert.equal(sku.id,'9007199254740993')
    assert.deepEqual(sku.fields,['REGION','NOTE'])
    assert.equal(amountOf(sku,3,['40']),'6597')
    assert.throws(()=>amountOf(sku,3,['40','40']))
    assert.throws(()=>amountOf(sku,3,['41']))
    assert.throws(()=>amountOf(sku,100,[]))
    assert.throws(()=>amountOf({...sku,priceCents:'0'},1,['40']))
    assert.throws(()=>catalog({...c,targetClient:'H5_BROWSER'}))
})
test('路由过滤只提交白名单搜索，保留完整主键，不接多个不明确状态',()=>{
    assert.deepEqual(orderFilters({status:'WAIT_GRAB',productId:'9207199254740993',customerUserId:'12',
        urgent:'false',from:'2026-10-01',to:'2026-10-12'},1),{
        page:'1',size:'30',status:'WAIT_GRAB',productId:'9207199254740993',urgent:'false',from:'2026-10-01',to:'2026-10-12'
    })
    assert.throws(()=>orderFilters({from:'2026-10-01'},1))
})
test('退款阶段依赖服务端状态、实际权限和非同一客服，未知/处理中没有补打权限',()=>{
    const base:Refund={refundId:'21',orderId:'31',amountCents:'100',reason:'测试',
        status:'WAIT_MANAGER_APPROVE',reviewerId:'9',responsiblePlayerId:null,responsibilityReason:null,
        confirmedStaffId:null,responsibleName:null,participants:null,recoveryRule:'NONE',canApprove:true,canReject:true}
    assert.equal(refundStage(base,'9',()=>true),null)
    assert.equal(refundStage(base,'10',()=>false),null)
    assert.equal(refundStage(base,'10',p=>p==='refund.approve'),'approve-online')
    assert.equal(refundStage({...base,canApprove:false,canReject:false},'10',()=>true),null)
    const onlyReject={...base,canApprove:false}
    assert.equal(refundStage(onlyReject,'10',()=>true),'approve-online')
    assert.equal(refundStage(onlyReject,'10',()=>true,false),'approve-online')
    assert.equal(refundStage(onlyReject,'10',()=>true,true),null)
    assert.equal(refundStage(onlyReject,'9',()=>true,false),null)
    assert.equal(refundStage({...onlyReject,status:'WAIT_CS_REVIEW'},'10',p=>p==='refund.review',false),'cs-review')
    assert.equal(refundStage({...base,status:'WAIT_CS_REVIEW'},'10',p=>p==='refund.review'),'cs-review')
    for(const status of ['PROCESSING_ONLINE','UNKNOWN','SUCCEEDED','FAILED']){
        assert.equal(refundStage({...base,status},'10',()=>true),null)
    }
})
test('评价投影使用员工专属不透明引用，不保留订单、买家或媒体 ID',()=>{
    const raw={reviewRef:'a'.repeat(64),playerId:'20',name:'测试',stars:4,body:'空',tags:[],photoCount:2,
        publishedDay:'2026-12-01',orderId:'30',customerUserId:'41',mediaIds:['51']}
    const r=reviews({items:[raw],page:1,size:30,hasMore:false}).items[0]
    assert.equal(r.reviewRef,raw.reviewRef)
    for(const k of ['orderId','customerUserId','mediaIds'])assert.equal(k in r,false)
    assert.throws(()=>reviews({items:[{...raw,reviewRef:'30'}],page:1,size:30,hasMore:false}))
    for(const value of [false,1,'true',null,undefined]){
        assert.equal(reviews({items:[{...raw,canHide:value}],page:1,size:30,hasMore:false}).items[0].canHide,false)
    }
    assert.equal(reviews({items:[{...raw,canHide:true}],page:1,size:30,hasMore:false}).items[0].canHide,true)
})
test('order ops do not infer reviewer eligibility from roles, string flags or hidden actor IDs',()=>{
    const complaint={orderId:'57',reason:'复核',state:'OPEN',evidenceId:null,buyerUserId:'123'}
    const replace={requestId:'59',orderId:'57',kind:'REPLACE_ALL',reason:'待接力',retainedBps:3000,targetId:null,
        createdAt:'2026-12-14T04:50:52',requesterUserId:'123'}
    const refund={refundId:'60',orderId:'57',reason:'复核',status:'WAIT_CS_REVIEW',amountCents:'100',recoveryRule:'NONE'}
    for(const value of [false,1,'true',null,undefined]){
        assert.equal(complaints([{...complaint,canResolve:value}])[0].canResolve,false)
        assert.equal(replacements([{...replace,canReview:value}])[0].canReview,false)
        assert.equal(refundStage(refunds([{...refund,canApprove:value,canReject:value,canReview:true}])[0],'10',()=>true),null)
    }
    assert.equal('buyerUserId' in complaints([{...complaint,canResolve:true}])[0],false)
    assert.equal(replacements([{...replace,canReview:true}])[0].canReview,true)
    assert.equal(replacements([{...replace,canReview:true,needsStaleResolution:true}])[0].needsStaleResolution,true)
    assert.equal(replacements([{...replace,canReview:true,needsStaleResolution:'true'}])[0].needsStaleResolution,false)
    assert.equal(replacements([{...replace,canReview:false,needsStaleResolution:true}])[0].needsStaleResolution,false)
})
