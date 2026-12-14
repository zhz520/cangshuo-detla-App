import test from 'node:test'
import assert from 'node:assert/strict'
import {allowedPlayerActions,archiveBody,batchBody,deposits,fieldSet,media,players,playerTerms,price,profileReviews,readCatalog,replaceBody} from '../src/features/m4/contracts.ts'

const big='9007199254740999'
test('batch permits only current operation fields, exact 63-bit IDs, 1–50 distinct products',()=>{
    assert.deepEqual(batchBody('COPY',[big],'11'),{operation:'COPY',productIds:[big]})
    assert.deepEqual(batchBody('PRICE',[big],'1001'),{operation:'PRICE',productIds:[big],priceCents:'1001'})
    assert.deepEqual(batchBody('CATEGORY',[big],'11'),{operation:'CATEGORY',productIds:[big],categoryId:'11'})
    assert.deepEqual(batchBody('CONSULT',[big]),{operation:'CONSULT',productIds:[big]})
    assert.throws(()=>batchBody('OFF',[big,big]))
    assert.throws(()=>batchBody('ON',Array.from({length:51},(_,i)=>String(i+1))))
    for(const wrong of [2,'0','01999','1.5','2147483648'])assert.throws(()=>price(wrong))
})
test('dynamic fields are server keys only, and catalog distinguishes approved from on-sale',()=>{
    assert.deepEqual(fieldSet('["NOTE","REGION"]'),['NOTE','REGION'])
    assert.throws(()=>fieldSet(['REGION','REGION']))
    assert.throws(()=>fieldSet(['BOSS_ID']))
    const c={targetClient:'APP_ANDROID',categories:[{categoryId:'1',name:'训练',orderFields:null}],
        products:[{productId:big,categoryId:'1',title:'临时商品',description:'说明',game:'示例',platform:'手游',mediaId:'2',onSale:true,purchaseMode:'CONSULT'}],
        skus:[{skuId:'11',productId:big,name:'小时',unit:'条',onSale:true,approved:false,priceCents:'5800'}],addons:[]}
    const decoded=readCatalog(c)
    assert.equal(decoded.categories[0].usesDefault,true)
    assert.equal(decoded.products[0].purchaseMode,'CONSULT')
    assert.equal(decoded.skus[0].onSale,true)
    assert.equal(decoded.skus[0].approved,false)
    assert.throws(()=>readCatalog({...c,targetClient:'MERCHANT_WEB'}))
})
test('media uses strict image types, same-library references and immutable revision input',()=>{
    const raw={mediaId:big,label:'目录素材',pinned:false,mime:'image/png',bytes:123,revision:'f'.repeat(64),
        references:[{kind:'PRODUCT',refId:'12'}],truncated:false,url:'/not-used'}
    const a=media({items:[raw],hasMore:false}).items[0]
    const b=media({items:[{...raw,mediaId:'25',references:[]}],hasMore:false}).items[0]
    assert.equal('url' in a,false)
    assert.deepEqual(replaceBody(a,b),{replacementId:'25',revision:raw.revision})
    assert.throws(()=>replaceBody(a,a))
    assert.throws(()=>archiveBody(a))
    assert.deepEqual(archiveBody(b),{items:[{mediaId:'25',revision:raw.revision}]})
    assert.throws(()=>archiveBody({...b,truncated:true}))
    assert.throws(()=>media({items:[{...raw,mime:'image/svg+xml'}],hasMore:false}))
})
test('player actions depend on live state and uploaded proof; no guessed grade/limits/override operation',()=>{
    const p={playerId:big,name:'店内达人',game:'示例',status:'PENDING',levelId:'0',duty:'OFF_DUTY',rankLabel:null,hasProof:false,canManage:true,canApproveApplication:false}
    assert.deepEqual(allowedPlayerActions(p),['REJECT'])
    assert.deepEqual(allowedPlayerActions({...p,hasProof:true}),['REJECT'])
    assert.deepEqual(allowedPlayerActions({...p,hasProof:true,canApproveApplication:true}),['APPROVE','REJECT'])
    assert.deepEqual(allowedPlayerActions({...p,status:'APPROVED'}),['FREEZE','TERMINATE'])
    assert.deepEqual(allowedPlayerActions({...p,status:'TERMINATED'}),[])
    const data=playerTerms({hasMore:false,items:[{...p,shareBps:6000,defaultDepositCents:'1000',
        paidDepositCents:'0',requiredDepositCents:'0',overrideDepositCents:'0',grabsLastHour:17,allowlist:true}]})
    assert.equal(data.items[0].overrideDepositCents,'0')
    assert.equal(data.items[0].grabsLastHour,17)
    assert.equal('allowlist' in data.items[0],false)
    for(const hint of [false,1,'true',null,undefined]){
        const result=players([{...p,proofMediaId:'22',canManage:hint}])[0]
        assert.deepEqual(allowedPlayerActions(result),[])
        assert.equal(deposits([{depositNo:'DP21',playerId:big,amountCents:'500',canReview:hint,userId:'123'}])[0].canReview,false)
    }
    assert.deepEqual(allowedPlayerActions(players([{...p,proofMediaId:'22',canManage:true,canApproveApplication:'true'}])[0]),['REJECT'])
    assert.deepEqual(allowedPlayerActions(players([{...p,proofMediaId:'22',canManage:true,canApproveApplication:true}])[0]),['APPROVE','REJECT'])
    const [deposit]=deposits([{depositNo:'DP21',playerId:big,amountCents:'500',canReview:true,userId:'123'}])
    assert.deepEqual(deposit,{depositNo:'DP21',playerId:big,amountCents:'500',canReview:true})
})

test('profile review revisions accept small safe numeric revisions and preserve opaque big strings',()=>{
    const r={playerId:big,revision:12,oldName:'线上旧版',name:'新稿',specialty:'陪练',bio:'简介',voiceSec:null,createdAt:'2026-12-14T12:34:42'}
    assert.equal(profileReviews([r])[0].revision,'12')
    assert.equal(profileReviews([{...r,revision:big}])[0].revision,big)
    assert.throws(()=>profileReviews([{...r,revision:9007199254740993}]))
})
