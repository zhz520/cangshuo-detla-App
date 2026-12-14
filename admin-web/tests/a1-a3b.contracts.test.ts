import assert from 'node:assert/strict'
import test from 'node:test'
import {changeResult,demoDraft,maintenanceDraft,previewResult,readDashboard,readDemo,revisionOf,topology,voteOf} from '../src/features/a1/contracts.ts'

const bigintId='9223372036854775807'
const h1='a'.repeat(64),h2='b'.repeat(64)
test('maintenance only allows a real future UTC instant when enabling; no hidden HTML/control',()=>{
    const now=Date.parse('2026-01-01T01:00:00Z')
    assert.deepEqual(maintenanceDraft({enabled:true,message:' 版本维护 ',recoveryAt:'2026-01-01T02:00:00Z'},now),
        {enabled:true,message:'版本维护',recoveryAt:'2026-01-01T02:00:00Z'})
    for(const at of ['2026-01-01T00:00:00Z','2026-02-30T02:00:00Z','2026-01-01T02:00:00']){
        assert.throws(()=>maintenanceDraft({enabled:true,message:'维护',recoveryAt:at},now))
    }
    assert.throws(()=>maintenanceDraft({enabled:false,message:'完成',recoveryAt:'2026-01-01T02:00:00Z'},now))
    assert.throws(()=>maintenanceDraft({enabled:true,message:'<span>维护</span>',recoveryAt:''},now))
    assert.throws(()=>maintenanceDraft({enabled:true,message:'维\u200B护',recoveryAt:''},now))
})
test('official storefront cannot take an arbitrary image, simultaneously clear and replace, or use a tenant argument',()=>{
    const form={name:'公开演练空间',hours:'09:00-18:00',notice:'',priceListId:bigintId,clearPriceList:true,clubId:2}
    assert.deepEqual(demoDraft(form,[bigintId],'replace'),{name:form.name,hours:form.hours,notice:'',priceListId:bigintId})
    assert.deepEqual(demoDraft(form,[bigintId],'clear'),{name:form.name,hours:form.hours,notice:'',clearPriceList:true})
    assert.throws(()=>demoDraft(form,['10'],'replace'))
    assert.equal('clubId' in demoDraft(form,[],'keep'),false)
    assert.deepEqual(topology['A3-B'],{read:'/ops/demo',stage:'/ops/demo',review:'/ops/A3-B/review',target:'DEMO'})
})
test('admin data retains audited large decimals; UNKNOWN and signed local backup are not converted to live status',()=>{
    const d=readDashboard({asOf:'2026-12-01T12:34:56',activeClubs:'12',liveSessions:'31',openChats:'4',
        gmvCents:bigintId,netCashCents:'-98',netRebateCents:'23',maintenance:{enabled:false,message:'维护已结束',recoveryAt:''},
        database:'RESPONDING',imHealth:'NOT_VERIFIABLE',hourlyBackup:'NOT_VERIFIABLE',pushAdapter:'NOT_CONFIGURED',heapUsedBytes:'99',heapMaxBytes:'100',
        pushLastHour:[],labReadback:[{throughHour:'2026-12-01T10:30:00',stale:false,result:'PREVIEW_ONLY',verifiedHours:2}],
        pending:[],active:[]})
    assert.equal(d.gmvCents,bigintId)
    assert.equal(d.netCashCents,'-98')
    assert.equal(d.hourlyBackup,'NOT_VERIFIABLE')
    assert.equal(d.labReadback[0].result,'PREVIEW_ONLY')
})
test('review uses right immutable decision intent; unavailable or same actor never obtains a write body',()=>{
    const p={id:bigintId,target:'DEMO',revision:1,value:{name:'官方店',hours:'09:00',notice:''},mine:false,
        approveIntent:h1,rejectIntent:h2,createdAt:'2026-12-01T01:01:00'}
    assert.deepEqual(voteOf(p,true,true),{id:bigintId,accept:true,intent:h1})
    assert.deepEqual(voteOf(p,false,true),{id:bigintId,accept:false,intent:h2})
    assert.throws(()=>voteOf({...p,mine:true},true,true))
    assert.throws(()=>voteOf(p,false,false))
    assert.equal(revisionOf([{revision:1},{revision:3}]),3)
})
test('preview is not pending nor applied; board rejects unrelated subjects and arbitrary media MIME',()=>{
    assert.deepEqual(previewResult({state:'PREVIEW',revision:'1',intent:h1}),{revision:1,intent:h1})
    assert.throws(()=>previewResult({state:'ACTIVE',revision:1,intent:h1}))
    assert.throws(()=>changeResult('PENDING')({state:'ACTIVE',revision:1,id:bigintId}))
    const base={storefront:{name:'官方空间',hours:'',notice:'',hasPriceList:0},products:[],support:[],images:[],active:[],pending:[]}
    assert.equal(readDemo(base).hasPriceList,false)
    assert.throws(()=>readDemo({...base,active:[{target:'MAINTENANCE'}]}))
    assert.throws(()=>readDemo({...base,images:[{mediaId:bigintId,mime:'image/svg+xml'}]}))
})

test('A3-B reads the decimal-form MySQL price-list flag without loosening other fields',()=>{
    const demo={storefront:{name:'官方空间',hours:'',notice:'',hasPriceList:'0'},products:[],support:[],images:[],active:[],pending:[]}
    assert.equal(readDemo(demo).hasPriceList,false)
    assert.equal(readDemo({...demo,storefront:{...demo.storefront,hasPriceList:'1'}}).hasPriceList,true)
    for(const value of ['00','01','2','true','false',' 1','1.0','',2,null,undefined]){
        assert.throws(()=>readDemo({...demo,storefront:{...demo.storefront,hasPriceList:value}}))
    }
    assert.throws(()=>readDemo({...demo,products:[{productId:bigintId,title:'商品',onSale:'1'}]}))
    assert.throws(()=>readDemo({...demo,products:[{productId:1,title:'商品',onSale:true}]}))
})
