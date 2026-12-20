<script setup lang="ts">
import ArtRequiredSelect from '../../ui/art/ArtRequiredSelect.vue'
import ArtDateField from '../../ui/art/ArtDateField.vue'
import { ElRadioGroup, ElRadio } from 'element-plus/es/components/radio/index'
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElCheckbox, ElCheckboxGroup } from 'element-plus/es/components/checkbox/index'
import { ElTag } from 'element-plus/es/components/tag/index'
import { ElTabs, ElTabPane } from 'element-plus/es/components/tabs/index'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import ArtSearchBar from '../../ui/art/ArtSearchBar.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import ArtTimelineListCard from '../../ui/art/ArtTimelineListCard.vue'
import WorkDialog from '../../ui/WorkDialog.vue'
import { useMerchant } from '../../core/context'
import { formatCents } from '../../core/decimal'
import { confirmationScope, mayDispatch, type Confirmation } from '../../core/confirmation'
import type { MerchantPath } from '../../core/api'
import { amountOf, candidates, catalog, complaints, fieldLabel, id, label, mediaTypes, orderDetail,
    orderFilters, orderPage, orderStatuses, proxyReceipt, refundStage, refunds, replacements,
    reviewReasonLabels, reviewReasons, reviews, writeResult, type Refund, type Sku } from './contracts'

const {api,session,route,can,navigate,leaseBlob,releaseBlob}=useMerchant()
const view=computed(()=>route.value?.id??'m2.orders')
const filter=reactive({status:'',orderNo:'',productId:'',playerId:'',urgent:'',from:'',to:''})
const statusSearch=ref('')
const applied=ref({...filter})
const appliedStage=ref('')
const changed=computed(()=>statusSearch.value!==appliedStage.value ||
    (Object.keys(filter) as (keyof typeof filter)[]).some(k=>filter[k]!==applied.value[k]))
const preset=ref<number>()
function quickDays(days:number){
    const today=Date.now()+8*3600000
    filter.to=new Date(today).toISOString().slice(0,10)
    filter.from=new Date(today-(days-1)*86400000).toISOString().slice(0,10)
    preset.value=days
    reloadNow()
}
function clearFilters(){
    Object.assign(filter,{status:'',orderNo:'',productId:'',playerId:'',urgent:'',from:'',to:''})
    statusSearch.value='';preset.value=undefined
    reloadNow()
}
const stars=ref('')
const reviewPlayer=ref('')
const pageNum=ref(1)
const timelinePage=ref(1)
const events = computed(() => (detail.value?.timeline.items ?? []).map(e => ({
  id: [e.kind, e.eventId, e.occurredAt].join(':'),
  time: shanghai(e.occurredAt), content: label(e.kind) ?? e.kind, status: 'var(--ui-accent)',
})))
const rows=shallowRef<ReturnType<typeof orderPage>>()
const detail=shallowRef<ReturnType<typeof orderDetail>>()
const available=shallowRef<ReturnType<typeof candidates>>([])
const cases=shallowRef<ReturnType<typeof complaints>>([])
const queue=shallowRef<ReturnType<typeof refunds>>([])
const change=shallowRef<ReturnType<typeof replacements>>([])
const feedback=shallowRef<ReturnType<typeof reviews>>()
const choices=shallowRef<Sku[]>([])
const pending=shallowRef<{title:string; summary:readonly string[]; confirmation:Confirmation;
    firstCheck:()=>boolean; run:(signal?:AbortSignal)=>Promise<unknown>; after?: (out:unknown)=>string}>()
const action=ref<'assign'|'resolve'|'replace'|'review'|'refund'|null>(null)
const actionId=ref('')
const approve=ref(true)
const draft=ref('')
const refundAmount=ref('')
const activeRefund=computed(()=>action.value==='refund'?queue.value.find(r=>r.refundId===actionId.value):undefined)
const afterQuery=ref(''),actionable=ref(false),refundState=ref('')
const containsId=(...ids:string[])=>ids.some(value=>value.includes(afterQuery.value.trim()))
const visibleRefunds=computed(()=>queue.value.filter(r=>containsId(r.refundId,r.orderId)
    &&(!refundState.value||r.status===refundState.value)&&(!actionable.value||stage(r))))
const visibleCases=computed(()=>cases.value.filter(c=>containsId(c.orderId)&&(!actionable.value||c.canResolve&&can('orders.manage'))))
const visibleChanges=computed(()=>change.value.filter(c=>containsId(c.requestId,c.orderId)&&(!actionable.value||c.canReview)))
const staleReplacement=computed(()=>action.value==='replace'&&change.value.some(r=>r.requestId===actionId.value&&r.needsStaleResolution))
const selectPlayer=ref('')
const playerQuery=ref(''),skuQuery=ref(''),finding=ref(false)
let lookup:AbortController|undefined
const filteredCandidates=computed(()=>available.value.filter(p=>p.playerId===selectPlayer.value||
    [p.playerId,p.name].some(s=>s.toLowerCase().includes(playerQuery.value.trim().toLowerCase()))))
const skuMatches=computed(()=>choices.value.filter(s=>[s.id,s.name,s.title].some(v=>v.toLowerCase().includes(skuQuery.value.trim().toLowerCase()))))
const reviewReason=ref<typeof reviewReasons[number]>('PERSONAL_INFO')
const me=reactive({shortId:'', skuId:'',quantity:1,urgent:false,addons:[] as string[], fields:{} as Record<string,string>})
const receipt=shallowRef<ReturnType<typeof proxyReceipt>>()
const chosen=computed(()=>choices.value.find(x=>x.id===me.skuId))
const subtotal=computed(()=>{try{return chosen.value?amountOf(chosen.value,me.quantity,me.addons):null}catch{return null}})
const busy=ref(false),writing=ref(false),readError=ref(''),warning=ref(''),notice=ref(''),photo=ref<string>()
let fetcher:AbortController|undefined,writer:AbortController|undefined,media:AbortController|undefined
let render=0
const headers=[
    ['m2.orders','全部订单'],['m2.queue','待派单'],['m2.active','进行中'],['m2.refunds','原路退款审批'],
    ['m2.complaints','投诉处理'],['m2.replacements','换人接力'],['m2.reviews','评价治理'],
] as const
const tabAllowed=(tab:string)=>tab==='m2.replacements'?can('orders.manage'):
    tab==='m2.reviews'?can('orders.read')&&can('orders.manage'):can('orders.read')
const allowedTabs=computed(()=>headers.filter(p=>tabAllowed(p[0])))
const activeTab=computed({
    get:()=>allowedTabs.value.some(p=>p[0]===view.value)?view.value:'m2.orders',
    set:(val:string)=>{if(!writing.value&&!pending.value&&val!==view.value)navigate(val as typeof headers[number][0])},
})
const showSearch=ref(true)
const tableSize=ref<'small'|'default'|'large'>('default')
const tableStripe=ref(true)
const tableBorder=ref(false)
const tableFullscreen=ref(false)
const titles:Record<string,string>={'m2.detail':'订单详情','m2.proxy':'人工代客建单'}
const currentTitle=computed(()=>titles[view.value]??headers.find(p=>p[0]===view.value)?.[1]??'订单与售后')
const listMode=computed(()=>can('orders.read')&&['m2.orders','m2.queue','m2.active'].includes(view.value))
const def=(v:unknown,fallback='操作未完成，请稍后重试。')=>v instanceof Error?v.message:fallback
const actionTitle={assign:'指派达人',resolve:'投诉裁决',replace:'换人审核',review:'评价下架',refund:'原路退款审批'}
const amount=(v:string|null|undefined)=>v==null?'未显示':'¥'+formatCents(v)
const shanghai=(s:string|null|undefined)=>{
    if(!s)return '未记录'
    const ts=new Date(/Z$|[+-]\d{2}:\d{2}$/.test(s)?s:s.replace(' ','T')+'Z')
    return Number.isNaN(ts.getTime())?s:new Intl.DateTimeFormat('zh-CN',{dateStyle:'medium',timeStyle:'short',timeZone:'Asia/Shanghai'}).format(ts)
}
const queryId=(s:string)=>s.trim()?id(s.trim()):''
const goto=(oid:string)=>{if(!writing.value && !pending.value)navigate('m2.detail',{params:{orderId:oid}})}
const stage=(r:Refund,decision?:boolean)=>refundStage(r,session.value?.staffId??'',can,decision)
const scope=()=>confirmationScope(session.value,route.value)
function closePhoto() {
    media?.abort()
    if(photo.value)releaseBlob(photo.value)
    photo.value=undefined
}
function resetChoice() { me.addons=[];me.fields={} }
function clearAction() {
    if(writing.value)return
    lookup?.abort();lookup=undefined;finding.value=false;playerQuery.value='';available.value=[]
    action.value=null;actionId.value='';pending.value=undefined
    draft.value='';refundAmount.value='';selectPlayer.value='';approve.value=true;warning.value=''
}
async function readPage() {
    fetcher?.abort();closePhoto()
    const ctl=new AbortController();fetcher=ctl
    const serial=++render
    const good=()=>!ctl.signal.aborted && serial===render
    readError.value='';busy.value=true
    rows.value=undefined;detail.value=undefined;available.value=[];cases.value=[];queue.value=[]
    change.value=[];feedback.value=undefined;choices.value=[]
    try {
        if(!session.value || session.value.official)return
        const signal=ctl.signal
        if(listMode.value){
            const status=view.value==='m2.queue'?'WAIT_GRAB':view.value==='m2.active'?appliedStage.value||'SERVING':applied.value.status
            const out=await api.get('/orders/search',{signal,decode:orderPage,query:orderFilters({...applied.value,status},pageNum.value)})
            if(good())rows.value=out
        }else if(view.value==='m2.detail'){
            const orderId=id(route.value?.params?.orderId)
            const out=await api.get(`/orders/${orderId}`,{signal,decode:orderDetail,query:{timelinePage:String(timelinePage.value)}})
            if(good())detail.value=out
        }else if(view.value==='m2.refunds'){
            const out=await api.get('/refunds',{signal,decode:refunds});if(good())queue.value=out
        }else if(view.value==='m2.complaints'){
            const out=await api.get('/complaints',{signal,decode:complaints});if(good())cases.value=out
        }else if(view.value==='m2.replacements'){
            const out=await api.get('/replacements',{signal,decode:replacements});if(good())change.value=out
        }else if(view.value==='m2.reviews'){
            const q:Record<string,string>={page:String(pageNum.value),size:'30'}
            if(stars.value)q.stars=stars.value
            if(reviewPlayer.value.trim())q.playerId=queryId(reviewPlayer.value)
            const out=await api.get('/reviews',{signal,decode:reviews,query:q});if(good())feedback.value=out
        }else if(view.value==='m2.proxy'){
            const out=await api.get('/catalog',{signal,decode:catalog});if(good())choices.value=out
        }
    }catch(e){if(good())readError.value=def(e,'读取失败。')}finally{if(good())busy.value=false}
}
function reloadNow(){
    if(busy.value||writing.value||pending.value)return
    applied.value={...filter};appliedStage.value=statusSearch.value
    pageNum.value=1;void readPage()
}
function goPage(delta:number){pageNum.value=Math.max(1,pageNum.value+delta);void readPage()}
function goTimeline(delta:number){timelinePage.value=Math.max(1,timelinePage.value+delta);void readPage()}
watch(scope,()=>{
    writer?.abort();writing.value=false;clearAction();notice.value='';receipt.value=undefined
    busy.value=false;pageNum.value=1;timelinePage.value=1
    Object.assign(filter,{status:'',orderNo:'',productId:'',playerId:'',urgent:'',from:'',to:''})
    Object.assign(me,{shortId:'',skuId:'',quantity:1,urgent:false,addons:[],fields:{}})
    statusSearch.value='';stars.value='';reviewPlayer.value='';appliedStage.value='';applied.value={...filter}
    afterQuery.value='';actionable.value=false;refundState.value='';skuQuery.value='';preset.value=undefined
    void readPage()
},{immediate:true})
onBeforeUnmount(()=>{lookup?.abort();fetcher?.abort();writer?.abort();closePhoto();render++})
function canBegin(kind:NonNullable<typeof action.value>,key:string) {
    if(kind==='assign')return can('orders.manage')&&detail.value?.orderId===key&&detail.value.status==='WAIT_GRAB'
    if(kind==='resolve')return can('orders.manage')&&cases.value.some(r=>r.orderId===key&&r.canResolve===true)
    if(kind==='replace')return can('orders.manage')&&change.value.some(r=>r.requestId===key&&r.canReview===true)
    if(kind==='review')return tabAllowed('m2.reviews')&&feedback.value?.items.some(r=>r.reviewRef===key&&r.canHide===true)===true
    return queue.value.some(r=>r.refundId===key&&!!stage(r))
}
function show(kind:NonNullable<typeof action.value>, key:string) {
    if(busy.value||!canBegin(kind,key)){warning.value='当前会话无此操作资格。请重试记录。';return}
    clearAction();notice.value='';action.value=kind;actionId.value=key
    const refund=activeRefund.value
    if(refund?.responsiblePlayerId)selectPlayer.value=refund.responsiblePlayerId
    if(refund)approve.value=!!stage(refund,true)
    if(staleReplacement.value)approve.value=false
}
async function choosePlayer() {
    if(!detail.value || !can('orders.manage'))return
    const oid=detail.value.orderId, epoch=session.value?.epoch
    show('assign',oid)
    if(action.value!=='assign')return
    lookup?.abort()
    const request=lookup=new AbortController()
    finding.value=true
    const valid=()=>!request.signal.aborted && session.value?.epoch===epoch && action.value==='assign' && actionId.value===oid
    try{
        const data=await api.get(`/orders/${oid}/eligible`,{decode:candidates,signal:request.signal})
        if(valid())available.value=data
    }catch(e){if(valid())warning.value=def(e)}
    finally{if(valid())finding.value=false}
}
async function displayMedia(path:MerchantPath) {
    closePhoto();warning.value=''
    const ctl=new AbortController();media=ctl
    const epoch=session.value?.epoch
    try{
        const file=await api.download(path,{signal:ctl.signal,contentTypes:mediaTypes,maxBytes:5_242_880})
        if(!ctl.signal.aborted&&epoch===session.value?.epoch)photo.value=leaseBlob(file)
    }catch(e){if(!ctl.signal.aborted&&epoch===session.value?.epoch)warning.value=def(e,'证据图片不可用。')}
}
async function execute() {
    if(!pending.value || writing.value)return
    const cmd=pending.value,currentScope=scope()
    if(!mayDispatch(cmd.confirmation,currentScope,render,()=>!busy.value&&cmd.firstCheck())){
        clearAction();warning.value='会话或待审核记录已经刷新，请按最新权限重新核对。';return
    }
    const ctl=new AbortController();writer=ctl
    const fresh=()=>!ctl.signal.aborted&&currentScope===scope()
    writing.value=true;warning.value=''
    try{
        const out=await cmd.run(ctl.signal)
        if(!fresh())return
        notice.value=cmd.after?.(out)??'已提交'
        writing.value=false;clearAction()
        if(view.value!=='m2.proxy')await readPage()
    }catch(e){
        if(!fresh())return
        const error=e as {kind?:string;code?:number}
        const uncertain=error?.kind==='transport'||error?.kind==='protocol'
        warning.value=uncertain?'结果未确认，请重试或刷新记录，勿重复新建。':
            error?.code===40203?'本店暂未开通此渠道，请刷新核对进度。':def(e)
        if(uncertain)cmd.confirmation.retryUnknown=true
        else pending.value=undefined
    }finally{if(fresh())writing.value=false}
}
function confirmAction(){
    if(!action.value||pending.value||writing.value)return
    try{
        const key=actionId.value,kind=action.value,decision=approve.value
        if(busy.value||!canBegin(kind,key))throw new Error('当前会话无此操作资格。请重试记录。')
        const selectedPlayer=selectPlayer.value
        let firstCheck=()=>canBegin(kind,key)
        const reason=draft.value.trim()
        let path:MerchantPath
        let title='',summary:string[]=[],body:Record<string,string|boolean>={}
        if(action.value==='assign'){
            if(!can('orders.manage')||!available.value.some(p=>p.playerId===selectPlayer.value))
                throw new Error('请在当前候选中选择达人。')
            path=`/orders/${id(key)}/assign`;title='确认指派该达人';body={playerId:id(selectedPlayer)}
            firstCheck=()=>canBegin(kind,key)&&available.value.some(p=>p.playerId===selectedPlayer)
            summary=['订单 '+(detail.value?.orderNo??key),'指派给 '+available.value.find(p=>p.playerId===selectPlayer.value)?.name+'（'+selectPlayer.value+'）']
        }else if(action.value==='replace'){
            if(!can('orders.manage')||!reason)throw new Error('请填写换人审核理由。')
            const stale=staleReplacement.value
            path=`/replacements/${id(key)}/review`;title=stale?'关闭失效换人申请':decision?'批准换人接力':'驳回换人接力'
            body={approve:!stale&&decision,reason}
            summary=['换人申请 '+key,'说明：'+reason,...(stale?['原订单已离开履约中，本次只标记失效，不执行换人。']:[])]
            firstCheck=()=>canBegin(kind,key)&&change.value.some(r=>r.requestId===key&&r.needsStaleResolution===stale)
        }else if(action.value==='resolve'){
            if(!can('orders.manage')||!reason)throw new Error('请填写裁决说明。')
            path=`/complaints/${id(key)}/resolve`;title='结案并提交裁决';body={reason}
            if(refundAmount.value.trim()){
                const p=refundAmount.value.trim()
                if(!/^[1-9][0-9]{0,18}$/.test(p)||BigInt(p)>9223372036854775807n)
                    throw new Error('拟退金额请输入正整数分。不退款请留空。')
                body.refundCents=p
            }
            summary=['订单 '+key,'说明：'+reason,typeof body.refundCents==='string'?'提出原路退费 '+amount(body.refundCents)+'（待异人双审）':'仅结案，不发起退款']
        }else if(action.value==='review'){
            if(!tabAllowed('m2.reviews')||!/^[a-f0-9]{64}$/.test(key))throw new Error('评价引用已失效，请刷新。')
            path=`/reviews/${key}/hide`;title='下架此违规评价';body={reason:reviewReason.value}
            summary=['违规类别：'+reviewReasonLabels[reviewReason.value],'仅下架评价及晒图，不改变订单。']
        }else{
            const r=activeRefund.value,step=r&&stage(r,decision)
            if(!r||!step)throw new Error('当前阶段和独立审核资格不允许此决定。')
            path=`/refunds/${id(key)}/${step}`;title=decision?'批准本阶段原路退款':'驳回本阶段退款'
            firstCheck=()=>canBegin(kind,key)&&queue.value.some(row=>row.refundId===key&&stage(row,decision)===step)
            body={approve:decision}
            if(reason)body.reason=reason
            if(approve.value&&selectPlayer.value.trim()){
                if(step==='cs-review'&&!reason)throw new Error('指明责任达人时必须填写依据。')
                if(step==='approve-online'&&selectPlayer.value.trim()!==r.responsiblePlayerId)
                    throw new Error('终审只能确认初审所提的同一责任达人，也可以留空不确认。')
                body.responsiblePlayerId=id(selectPlayer.value.trim())
            }
            summary=['订单 '+r.orderId,'退款单 '+r.refundId+' · '+amount(r.amountCents),!decision?'仅驳回，不调用支付渠道。':
                step==='cs-review'?'仅初审，不发起支付退款。':'异人终审；到账以原支付渠道状态为准。']
            if(reason)summary.push('审核说明：'+reason)
            if(typeof body.responsiblePlayerId==='string')summary.push('责任达人 '+body.responsiblePlayerId)
        }
        if(reason.length>255)throw new Error('说明不得超过 255 字。')
        const cmd=api.prepareWrite('POST',path,{body,decode:writeResult})
        pending.value={title,summary,confirmation:{scope:scope(),version:render,retryUnknown:false},firstCheck,
            run:signal=>cmd.run(signal),after:out=>{
            const r=out as ReturnType<typeof writeResult>
            if(path.includes('/complaints/'))return r.refundId?'投诉已结案，退款单已进入客服初审，尚未退款。':'投诉已结案，未发起退款。'
            return r.state?'当前状态：'+label(r.state):'操作已完成。'
        }}
        warning.value=''
    }catch(e){warning.value=def(e)}
}
function confirmProxy() {
    if(!chosen.value||!subtotal.value||pending.value)return
    try{
        if(!can('orders.manage')||!can('catalog.read')||!/^\d{7,8}$/.test(me.shortId.trim()))
            throw new Error('请选择有效商品，并填写本店顾客的 7–8 位短号。')
        const sku=chosen.value,fields:Record<string,string>={}
        for(const key of sku.fields){
            const value=me.fields[key]?.trim()??''
            if(value.length>(key==='NOTE'?500:64)||(!value&&sku.required&&key!=='NOTE'))
                throw new Error('请填写有效的'+fieldLabel[key]+'。')
            if(value)fields[key]=value
        }
        const cmd=api.prepareWrite('POST','/orders/proxy',{decode:proxyReceipt,body:{
            bossShortId:me.shortId.trim(),item:{skuId:sku.id,quantity:me.quantity,expectedCents:subtotal.value,
                urgent:me.urgent,addonIds:[...me.addons],fields}
        }})
        pending.value={title:'仅创建待支付订单',summary:[sku.title+' · '+sku.name+' × '+me.quantity,'顾客短号 '+me.shortId.trim(),
            '预估金额 '+amount(subtotal.value)+'，以实际订单为准。',...sku.addons.filter(a=>me.addons.includes(a.id)).map(a=>'加购：'+a.name)],
            confirmation:{scope:scope(),version:render,retryUnknown:false},
            firstCheck:()=>can('orders.manage')&&can('catalog.read')&&choices.value.some(row=>row.id===sku.id),
            run:signal=>cmd.run(signal),after:out=>{
            receipt.value=out as ReturnType<typeof proxyReceipt>
            return '订单已创建，等待顾客在自己的 Android App 中付款。商家未代付。'
        }}
        warning.value=''
    }catch(e){warning.value=def(e)}
}
</script>

<template>
<section class="ui-page m2-workbench">
    <header class="art-card-header ui-page-head">
        <div class="ui-toolbar"><h1>{{ currentTitle }}</h1>
            <ArtButton text v-if="session && !session.official && view!=='m2.proxy'" class="ui-btn ui-btn--quiet"
                :disabled="busy || writing || !!pending" @click="readPage">刷新</ArtButton>
        </div>
        <ArtButton type="primary" v-if="session && !session.official && can('orders.manage') && can('catalog.read') && view!=='m2.proxy'"
            class="ui-btn ui-btn--primary" :disabled="writing || !!pending" @click="navigate('m2.proxy')">人工代客建单</ArtButton>
    </header>
    <ArtEmpty v-if="!session || session.official">体验空间不提供此业务</ArtEmpty>
    <template v-else>
        <ElTabs v-model="activeTab" :before-leave="() => !(writing || !!pending)">
            <ElTabPane v-for="[tab,name] in allowedTabs" :key="tab" :name="tab" :label="name" />
        </ElTabs>
        <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>
        <ElAlert v-if="readError" class="ui-error" type="error" :closable="false"><template #title>{{ readError }} <ArtButton class="ui-btn" @click="readPage()">重试</ArtButton></template></ElAlert>
        <ElAlert v-if="warning && !action && !pending" class="ui-error" type="error" :closable="false"><template #title>{{ warning }}</template></ElAlert>
        <ArtLoading v-if="busy"/>
        <ArtEmpty v-if="view==='m2.orders' && !can('orders.read')">无权查看订单列表</ArtEmpty>
        <template v-if="listMode">
            <ArtSearchBar v-if="showSearch" class="art-card ui-panel search-orders" @submit.prevent="reloadNow" :items="[
                { key:'orderNo', label:'订单编号' },
                { key:'productId', label:'商品 ID' },
                { key:'playerId', label:'达人 ID' },
                { key:'status', label:'状态', hidden:view!=='m2.orders' },
                { key:'statusSearch', label:'阶段', hidden:view!=='m2.active' },
                { key:'urgent', label:'加急' },
                { key:'from', label:'起日（上海）' },
                { key:'to', label:'止日（上海）' },
            ]">
                <template #orderNo><ElInput v-model="filter.orderNo" class="art-input" autocomplete="off" maxlength="32"/></template>
                <template #productId><ElInput v-model.trim="filter.productId" class="art-input" inputmode="numeric"/></template>
                <template #playerId><ElInput v-model.trim="filter.playerId" class="art-input" inputmode="numeric"/></template>
                <template #status><ElSelect v-model="filter.status" class="art-select" :empty-values="[null,undefined]"><ElOption value="" label="全部"/>
                    <ElOption v-for="v in orderStatuses" :key="v" :value="v" :label="label(v)"/></ElSelect></template>
                <template #statusSearch><ElSelect v-model="statusSearch" class="art-select" :empty-values="[null,undefined]"><ElOption value="" label="进行中"/>
                    <ElOption value="WAIT_CONFIRM" label="待确认"/></ElSelect></template>
                <template #urgent><ElSelect v-model="filter.urgent" class="art-select" :empty-values="[null,undefined]"><ElOption value="" label="不限"/><ElOption value="true" label="是"/><ElOption value="false" label="否"/></ElSelect></template>
                <template #from><ArtDateField v-model="filter.from" @change="preset=undefined" hide-label label="起日（上海）" type="date"/></template>
                <template #to><ArtDateField v-model="filter.to" @change="preset=undefined" hide-label label="止日（上海）" type="date"/></template>
                <div class="ui-toolbar">
                    <ArtButton text v-for="days in [1,7,30]" :key="days" class="ui-btn ui-btn--quiet" :aria-pressed="preset===days"
                        :disabled="busy" @click="quickDays(days)">{{ days===1?'今天':'近 '+days+' 天' }}</ArtButton>
                    <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="busy || writing || !!pending">查询</ArtButton>
                    <ArtButton class="ui-btn" :disabled="busy" @click="clearFilters">重置</ArtButton>
                    <small v-if="changed">筛选条件尚未应用</small>
                </div>
            </ArtSearchBar>
            <div v-if="rows?.items.length" class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
                <ArtTableHeader
                    v-model:table-size="tableSize"
                    v-model:stripe="tableStripe"
                    v-model:border="tableBorder"
                    v-model:fullscreen="tableFullscreen"
                    :title="currentTitle"
                    :searchable="true"
                    :show-search="showSearch"
                    :loading="busy"
                    @toggle-search="showSearch = !showSearch"
                    @refresh="readPage"
                />
                <ArtTable class="order-table" :data="rows.items" row-key="orderId" :loading="busy" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
                  { prop:'orderId', label:'订单 / 创建时间（上海）', minWidth:218 },
                  { prop:'title', label:'商品规格', minWidth:164 },
                  { prop:'status', label:'履约', minWidth:96 },
                  { prop:'amountCents', label:'应付 / 原路已退', minWidth:154, align:'right' },
                  { prop:'complaintStatus', label:'售后', minWidth:96 },
                  { prop:'actions', label:'操作', minWidth:144 },
                ]">
                  <template #orderId="{ row:o }"><ArtButton type="primary" link class="ui-btn ui-btn--link" @click="goto(o.orderId)">{{ o.orderNo }}</ArtButton><br><small>{{ shanghai(o.createdAt) }}</small></template>
                  <template #title="{ row:o }">{{ o.title }}<br><small>{{ o.skuName }}</small></template>
                  <template #status="{ row:o }">
                    <ElTag disable-transitions class="ui-badge" :class="o.status==='COMPLETED'?'ui-badge--ok':'ui-badge--accent'">{{ label(o.status) }}</ElTag>
                    <ElTag disable-transitions v-if="o.urgent" class="ui-badge ui-badge--warn">加急</ElTag>
                    <div v-if="o.replacementPending">换人待审</div>
                  </template>
                  <template #amountCents="{ row:o }"><strong>{{ amount(o.amountCents) }}</strong><br><small>{{ amount(o.returnedCents) }}</small></template>
                  <template #complaintStatus="{ row:o }">
                    <div v-if="o.complaintStatus">{{ label(o.complaintStatus) }}</div>
                    <ElTag disable-transitions v-if="o.pendingCents!=='0'" class="ui-badge ui-badge--orange">待退 {{ amount(o.pendingCents) }}</ElTag>
                    <span v-else-if="!o.complaintStatus">—</span>
                  </template>
                  <template #actions="{ row:o }"><ArtButton class="ui-btn" @click="goto(o.orderId)">{{ o.status==='WAIT_GRAB' && can('orders.manage')?'查看与派单':'订单详情' }}</ArtButton></template>
                </ArtTable>
            </div>
            <ArtEmpty v-else-if="rows">没有符合筛选条件的订单。</ArtEmpty>
            <div v-if="rows" class="ui-pager"><ArtButton class="ui-btn" :disabled="pageNum<=1" @click="goPage(-1)">上一页</ArtButton>
                <span>第 {{ pageNum }} 页</span><ArtButton class="ui-btn" :disabled="!rows.hasMore" @click="goPage(1)">下一页</ArtButton></div>
        </template>

        <template v-if="view==='m2.detail' && detail">
            <article class="art-card ui-panel">
                <h2>{{ detail.title }} · {{ detail.skuName }}</h2>
                <p>{{ detail.orderNo }} · {{ label(detail.status) }} · {{ label(detail.settlement) }}</p>
                <dl class="ui-grid order-amounts">
                    <div><dt>应付</dt><dd>{{ amount(detail.amountCents) }}</dd></div>
                    <div><dt>原路已退</dt><dd>{{ amount(detail.returnedCents) }}</dd></div>
                    <div><dt>待退占额</dt><dd>{{ amount(detail.pendingCents) }}</dd></div>
                </dl>
                <div v-if="detail.urgent||detail.complaintStatus||detail.replacementPending" class="ui-toolbar">
                    <ElTag disable-transitions v-if="detail.urgent" class="ui-badge ui-badge--warn">加急</ElTag>
                    <ElTag disable-transitions v-if="detail.complaintStatus" class="ui-badge ui-badge--orange">投诉 · {{ label(detail.complaintStatus) }}</ElTag>
                    <ElTag disable-transitions v-if="detail.replacementPending" class="ui-badge ui-badge--accent">换人待审</ElTag>
                </div>
                <p>创建时间 {{ shanghai(detail.createdAt) }} · 支付时间 {{ shanghai(detail.paidAt) }}</p>
                <ArtButton type="primary" v-if="detail.status==='WAIT_GRAB' && can('orders.manage')" class="ui-btn ui-btn--primary"
                    :disabled="!!action || !!pending" @click="choosePlayer">查看合格达人并指派</ArtButton>
            </article>
            <section class="art-card ui-panel"><h2>履约达人</h2><p v-if="!detail.players.length">暂无履约达人。</p>
                <ul><li v-for="p in detail.players" :key="p.playerId">{{ p.name }} · {{ label(p.state) }}
                    <span v-if="p.shareBps!==null"> · 分成 {{ p.shareBps }} bps</span></li></ul></section>
            <section class="art-card ui-panel">
                <ArtTimelineListCard v-if="events.length" title="进度时间轴" :list="events" />
                <p v-else class="ui-caption">本页暂无履约事件</p>
                <div class="ui-toolbar"><ArtButton class="ui-btn" :disabled="writing || !!pending || timelinePage<=1" @click="goTimeline(-1)">上一页</ArtButton>
                    <span>第 {{ timelinePage }} 页</span><ArtButton class="ui-btn" :disabled="writing || !!pending || !detail.timeline.hasMore" @click="goTimeline(1)">下一页</ArtButton></div>
            </section>
            <section class="art-card ui-panel"><h2>退款与退佣进度</h2><p v-if="!detail.refunds.length">暂无退款记录。</p>
                <article v-for="r in detail.refunds" :key="r.refundId" class="m2-item">
                    <h3>退款单 {{ r.refundId }}</h3><p>{{ label(r.status) }} · 申请 {{ amount(r.amountCents) }}</p>
                    <p>初审 {{ shanghai(r.reviewedAt) }} · 终审 {{ shanghai(r.approvedAt) }} · 更新 {{ shanghai(r.updatedAt) }}</p>
                    <ul><li v-for="leg in detail.refundLegs.filter(x=>x.refundId===r.refundId)" :key="leg.kind">
                        {{ label(leg.kind) }}：{{ label(leg.state) }}<span v-if="leg.amountCents!==null"> · {{ amount(leg.amountCents) }}</span>
                    </li></ul><p v-if="!detail.refundLegs.some(x=>x.refundId===r.refundId)">尚未生成渠道执行记录。</p>
                </article>
            </section>
        </template>

        <div v-if="['m2.refunds','m2.complaints','m2.replacements'].includes(view) && !busy && !readError" class="ui-filter-bar">
            <div class="ui-toolbar">
                <ElInput class="art-input" type="search" clearable v-model="afterQuery" maxlength="19" inputmode="numeric" autocomplete="off" aria-label="按编号筛选" placeholder="订单 ID / 申请 ID"/>
                <ElSelect v-if="view==='m2.refunds'" class="art-select" v-model="refundState" aria-label="退款进度" :empty-values="[null,undefined]">
                    <ElOption value="" label="全部进度"/><ElOption v-for="s in new Set(queue.map(r=>r.status))" :value="s" :key="s" :label="label(s)"/>
                </ElSelect>
                <ElCheckbox v-model="actionable">只看我可处理</ElCheckbox>
                <ArtButton text class="ui-btn ui-btn--quiet" @click="afterQuery='';refundState='';actionable=false">重置</ArtButton>
            </div>
            <span>当前列表 · 匹配 {{ view==='m2.refunds'?visibleRefunds.length:view==='m2.complaints'?visibleCases.length:visibleChanges.length }} 条</span>
        </div>
        <template v-if="view==='m2.refunds' && !busy && !readError">
            <p class="ui-status">客服先审，不同的店长或授权财务再终审。提交不表示已经到账，客户退款与平台退佣分别以渠道状态为准。</p>
            <ArtEmpty v-if="!queue.length">暂无退款单。</ArtEmpty>
            <ArtEmpty v-else-if="!visibleRefunds.length">没有符合条件的退款单。</ArtEmpty>
            <article v-for="r in visibleRefunds" :key="r.refundId" class="art-card ui-panel">
                <header class="art-card-header ui-page-head"><h2>退款单 {{ r.refundId }}</h2><strong>{{ amount(r.amountCents) }}</strong></header>
                <div class="ui-toolbar"><ElTag disable-transitions class="ui-badge ui-badge--accent">{{ label(r.status) }}</ElTag>订单 {{ r.orderId }}</div>
                <p>{{ r.reason }}</p>
                <p v-if="r.responsibilityReason">归责依据：{{ r.responsibilityReason }}</p>
                <p v-if="r.responsibleName">归责记录：{{ r.responsibleName }} · {{ r.confirmedStaffId?'异人确认':'待独立确认' }}</p>
                <div class="ui-toolbar">
                    <ArtButton class="ui-btn" @click="goto(r.orderId)">订单与渠道进度</ArtButton>
                    <ArtButton type="primary" v-if="stage(r)" class="ui-btn ui-btn--primary" :disabled="!!action || !!pending"
                        @click="show('refund',r.refundId)">{{ !r.canApprove&&r.canReject?'仅可驳回':
                            stage(r)==='cs-review'?'客服初审':'授权财务终审' }}</ArtButton>
                    <span v-else-if="r.status==='WAIT_MANAGER_APPROVE' && r.reviewerId===session.staffId">同一客服不可终审</span>
                </div>
            </article>
        </template>

        <template v-if="view==='m2.complaints' && !busy && !readError">
            <ArtEmpty v-if="!cases.length">暂无待处理投诉或申诉。</ArtEmpty>
            <ArtEmpty v-else-if="!visibleCases.length">没有符合条件的投诉。</ArtEmpty>
            <article v-for="c in visibleCases" :key="c.orderId" class="art-card ui-panel">
                <h2>订单 {{ c.orderId }}</h2><p>{{ label(c.state) }} · {{ c.reason }}</p>
                <div class="ui-toolbar"><ArtButton class="ui-btn" @click="goto(c.orderId)">订单详情</ArtButton>
                    <ArtButton v-if="c.hasEvidence" class="ui-btn" @click="displayMedia(`/complaints/${c.orderId}/evidence`)">查看私密证据</ArtButton>
                    <ArtButton type="primary" v-if="c.canResolve===true && can('orders.manage')" class="ui-btn ui-btn--primary" :disabled="!!action || !!pending"
                        @click="show('resolve',c.orderId)">提交裁决</ArtButton></div>
            </article>
        </template>

        <template v-if="view==='m2.replacements' && !busy && !readError">
            <ArtEmpty v-if="!change.length">暂无待审核的换人申请。</ArtEmpty>
            <ArtEmpty v-else-if="!visibleChanges.length">没有符合条件的换人申请。</ArtEmpty>
            <article v-for="r in visibleChanges" :key="r.requestId" class="art-card ui-panel">
                <h2>换人申请 {{ r.requestId }}</h2><p>订单 {{ r.orderId }}</p><p>{{ label(r.kind) }} · {{ shanghai(r.createdAt) }}</p><p>{{ r.reason }}</p>
                <p>原达人保留 {{ r.retainedBps }} bps<span v-if="r.targetId"> · 接替达人 {{ r.targetId }}</span></p>
                <div class="ui-toolbar"><ArtButton v-if="can('orders.read')" class="ui-btn" @click="goto(r.orderId)">订单详情</ArtButton>
                    <ArtButton type="primary" v-if="r.canReview===true" class="ui-btn ui-btn--primary" :disabled="!!action || !!pending" @click="show('replace',r.requestId)">{{ r.needsStaleResolution?'关闭失效申请':'审核' }}</ArtButton></div>
            </article>
        </template>

        <template v-if="view==='m2.reviews'">
            <ArtSearchBar class="ui-toolbar" @submit.prevent="reloadNow">
                <label>达人 ID<ElInput v-model="reviewPlayer" class="art-input" inputmode="numeric"/></label>
                <label>评分<ElSelect v-model="stars" class="art-select" :empty-values="[null,undefined]"><ElOption value="" label="全部"/>
                    <ElOption v-for="n in 5" :key="n" :value="String(n)" :label="(n) + ' 星'"/></ElSelect></label>
                <ArtButton native-type="submit" class="ui-btn" :disabled="busy">查询</ArtButton>
            </ArtSearchBar>
            <ArtEmpty v-if="feedback && !feedback.items.length">没有符合条件的已发布评价。</ArtEmpty>
            <article v-for="r in feedback?.items??[]" :key="r.reviewRef" class="art-card ui-panel">
                <h2>{{ r.name }} · {{ r.stars }} 星</h2><p>{{ r.publishedDay }}</p><p v-if="r.body">{{ r.body }}</p><p>{{ r.tags.join(' · ') }}</p>
                <div class="ui-toolbar"><ArtButton v-for="n in Math.min(r.photoCount,6)" :key="n" class="ui-btn"
                    @click="displayMedia(`/reviews/${r.reviewRef}/media/${n-1}`)">查看晒图 {{ n }}</ArtButton>
                    <ArtButton type="danger" plain v-if="r.canHide===true" class="ui-btn ui-btn--danger" :disabled="!!action || !!pending" @click="show('review',r.reviewRef)">违规下架</ArtButton></div>
            </article>
            <div v-if="feedback" class="ui-toolbar"><ArtButton class="ui-btn" :disabled="pageNum<=1" @click="goPage(-1)">上一页</ArtButton>
                <span>第 {{ pageNum }} 页</span><ArtButton class="ui-btn" :disabled="!feedback.hasMore" @click="goPage(1)">下一页</ArtButton></div>
        </template>

        <template v-if="view==='m2.proxy' && !busy && !readError">
            <ArtEmpty v-if="!choices.length">暂无可售的 Android 规格</ArtEmpty>
            <article v-if="receipt" class="art-card ui-panel"><h2>待支付订单 {{ receipt.orderId }}</h2><p>应付 {{ amount(receipt.payAmountCents) }}</p>
                <ArtButton v-if="can('orders.read')" class="ui-btn" @click="goto(receipt.orderId)">查看订单</ArtButton>
            </article>
            <ArtForm v-else-if="choices.length && !pending" class="art-card ui-panel m2-form" @submit.prevent="confirmProxy">
                <h2>填写顾客与服务信息</h2>
                <label>顾客短号<ElInput v-model="me.shortId" class="art-input" autocomplete="off" inputmode="numeric" maxlength="8" required/></label>
                <label>查找规格<ElInput v-model="skuQuery" class="art-input" type="search" clearable placeholder="商品名 / SKU 名称或编号" autocomplete="off" @input="me.skuId='';resetChoice()"/></label>
                <p v-if="!skuMatches.length" class="ui-caption">没有匹配的可售规格</p>
                <ArtRequiredSelect v-model="me.skuId" @change="resetChoice" label="服务规格" placeholder="请选择"
                  :options="skuMatches.map(s=>({value:s.id,label:s.title+' · '+s.name+' · '+amount(s.priceCents)+' / '+s.unit}))"/>
                <label>数量<ElInput v-model.number="me.quantity" class="art-input" type="number" min="1" max="99" required/></label>
                <ElCheckbox v-model="me.urgent">按加急提交</ElCheckbox>
                <fieldset v-if="chosen?.addons.length"><legend>加购</legend>
                    <ElCheckboxGroup v-model="me.addons">
                        <ElCheckbox v-for="a in chosen.addons" :key="a.id" :value="a.id">{{ a.name }} · {{ amount(a.priceCents) }}</ElCheckbox>
                    </ElCheckboxGroup>
                </fieldset>
                <label v-for="f in chosen?.fields??[]" :key="f">{{ fieldLabel[f] }}<ElInput v-model="me.fields[f]"
                    class="art-input" :maxlength="f==='NOTE'?500:64" :required="!!chosen?.required && f!=='NOTE'" autocomplete="off"/></label>
                <p v-if="subtotal">预估金额 {{ amount(subtotal) }}，不含指定达人等未开放选项。以实际订单为准。</p>
                <ElAlert v-else-if="chosen" class="ui-error" type="error" :closable="false"><template #title>当前规格、加购或数量未得出有效金额，不能建单。</template></ElAlert>
                <p>只建立待支付订单。顾客必须在自己的 Android App 付款，商家页面不会调起支付。</p>
                <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="!subtotal || !!pending">核对建单信息</ArtButton>
            </ArtForm>
        </template>

        <WorkDialog v-if="action && !pending" :label="actionTitle[action]" @cancel="clearAction">
        <ArtForm class="m2-form" @submit.prevent="confirmAction">
            <p v-if="action==='assign' && detail">订单 {{ detail.orderNo }} · {{ detail.title }} · {{ detail.skuName }}</p>
            <p v-else-if="activeRefund">订单 {{ activeRefund.orderId }} · 退款单 {{ activeRefund.refundId }} · {{ amount(activeRefund.amountCents) }}</p>
            <p v-else-if="action==='resolve'">订单 {{ actionId }} · {{ cases.find(c=>c.orderId===actionId)?.reason }}</p>
            <p v-else-if="action==='replace'">换人申请 {{ actionId }} · {{ change.find(c=>c.requestId===actionId)?.reason }}</p>
            <p v-else-if="action==='review'">{{ feedback?.items.find(r=>r.reviewRef===actionId)?.body }}</p>
            <template v-if="action==='assign'">
                <ArtLoading v-if="finding"/>
                <template v-else-if="available.length">
                    <ElInput v-model="playerQuery" class="art-input" type="search" clearable placeholder="达人昵称 / 编号" aria-label="筛选候选达人" autocomplete="off" @input="selectPlayer=''"/>
                    <ArtRequiredSelect v-model="selectPlayer" :label="'合格达人（'+filteredCandidates.length+'）'" placeholder="请选择"
                      :options="filteredCandidates.map(p=>({value:p.playerId,label:p.name+' · '+p.playerId+' · 等级 '+(p.levelId??'未设置')}))"/>
                </template>
                <p v-else-if="!warning">当前没有合格达人。</p>
                <ArtButton class="ui-btn" :disabled="finding" @click="choosePlayer">刷新候选</ArtButton>
            </template>
            <p v-if="staleReplacement">原订单已离开履约中，本次只标记失效，不执行换人。</p>
            <fieldset v-if="(action==='replace'&&!staleReplacement)||action==='refund'"><legend>审核结果</legend>
              <ElRadioGroup v-model="approve" aria-label="审核结果">
                <ElRadio :value="true"
                    :disabled="action==='refund' && (!activeRefund || !stage(activeRefund,true))">批准</ElRadio>
                <ElRadio :value="false"
                    :disabled="action==='refund' && (!activeRefund || !stage(activeRefund,false))">驳回</ElRadio>
              </ElRadioGroup>
            </fieldset>
            <label v-if="action==='review'">违规类别<ElSelect v-model="reviewReason" class="art-select" :empty-values="[null,undefined]">
                <ElOption v-for="v in reviewReasons" :key="v" :value="v" :label="reviewReasonLabels[v]"/></ElSelect></label>
            <label v-if="action==='resolve'||action==='replace'||action==='refund'">处理说明<ElInput type="textarea" v-model="draft" class="art-input" maxlength="255" :required="action!=='refund'"/></label>
            <label v-if="action==='resolve'">拟退客户金额（整数分；留空只结案）<ElInput v-model="refundAmount" class="art-input" inputmode="numeric" maxlength="19"/></label>
            <p v-if="action==='resolve'">产生的退款单仍需异人双审，并不直接退款。</p>
            <label v-if="action==='refund' && approve && activeRefund?.recoveryRule==='TEAM_CONFIRMED'">
                责任达人 ID（可留空，不影响客户原路退款）<ElInput v-model="selectPlayer" class="art-input" inputmode="numeric" maxlength="19"/></label>
            <ElAlert v-if="warning" class="ui-error" type="error" :closable="false"><template #title>{{ warning }}</template></ElAlert>
            <div class="ui-toolbar"><ArtButton class="ui-btn" @click="clearAction">取消</ArtButton>
                <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="action==='assign' && (finding || !selectPlayer)">检查后继续</ArtButton></div>
        </ArtForm>
        </WorkDialog>
        <WorkDialog v-if="pending" :label="pending.title" :busy="writing" @cancel="clearAction">
            <ElAlert v-if="warning" class="ui-error" type="error" :closable="false"><template #title>{{ warning }}</template></ElAlert><ul><li v-for="(line,n) in pending.summary" :key="n">{{ line }}</li></ul>
            <p>提交结果未确认时，请在此重试，勿重复新建。</p>
            <div class="ui-toolbar"><ArtButton class="ui-btn" :disabled="writing" @click="clearAction">取消</ArtButton>
                <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="writing" @click="execute" :loading="writing">确认提交</ArtButton></div>
        </WorkDialog>
        <WorkDialog v-if="photo" label="受限图片预览" @cancel="closePhoto">
            <img class="m2-photo" :src="photo" alt="当前已授权的私有图片" />
        </WorkDialog>
    </template>
</section>
</template>

<style scoped>
.m2-workbench label { display: inline-flex; flex-wrap: wrap; align-items: center; gap: .35rem .6rem; }
.order-table .ui-btn--link { padding-inline:0; }
.m2-workbench small, .event-list time { color:var(--ui-muted); }
.m2-workbench .order-amounts { margin:16px 0; grid-template-columns:repeat(auto-fit,minmax(min(130px,100%),1fr)); }
.order-amounts dd { font-size:20px; }
.m2-form { display: grid; gap: .9rem; }
.m2-form fieldset { display: flex; flex-wrap: wrap; gap: 1rem; }
.m2-item { padding-block: .5rem; }
.m2-photo { display: block; max-inline-size: 100%; max-block-size: 70vh; object-fit: contain; margin-block-start: .75rem; }
</style>
