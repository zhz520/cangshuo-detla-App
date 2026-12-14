<script setup lang="ts">
import {computed,onBeforeUnmount,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context'
import type {Mutation} from '../../core/api'
import {clubs,closures,display,id,paymentVersions,receipt,receiptFor,referrals,timestamp,
    type ReceiptChoice,type Referral} from '../a2/contracts'
const {api,session,route,can,navigate}=useAdmin()
const mode=computed(()=>route.value?.id??'a3.clubs')
const page=ref(1),busy=ref(false),saving=ref(false),warning=ref(''),notice=ref(''),readError=ref('')
const pendingOnly=ref(true),handoff=ref<string>()
const tenants=shallowRef<ReturnType<typeof clubs>>()
const versions=shallowRef<ReturnType<typeof paymentVersions>>()
const closing=shallowRef<ReturnType<typeof closures>>()
const inbox=shallowRef<ReturnType<typeof referrals>>()
const offer=shallowRef<{row:Referral;outcome:ReceiptChoice;call:Mutation<ReturnType<ReturnType<typeof receipt>>>}>()
const activeData=computed(()=>tenants.value??versions.value??closing.value??inbox.value)
const activeClub=computed(()=>route.value?.params.clubId??'')
const filterClub=computed(()=>route.value?.query.clubId)
const tabs=[['a3.clubs','俱乐部'],['a3.closures','清偿记录'],['a3.referrals','收款变更转介']] as const
const title=computed(()=>mode.value==='a3.payments'?'俱乐部支付版本':tabs.find(x=>x[0]===mode.value)?.[1]??'俱乐部')
const stop=computed(()=>busy.value||saving.value||!!offer.value)
const message=(e:unknown)=>e instanceof Error?e.message:'当前请求未完成。'
let reader:AbortController|undefined,mutator:AbortController|undefined
let sequence=0
async function read(){
    reader?.abort()
    const ctrl=new AbortController();reader=ctrl
    const signal=ctrl.signal,seq=++sequence,epoch=session.value?.epoch
    const good=()=>!signal.aborted&&seq===sequence&&epoch===session.value?.epoch
    busy.value=true;readError.value='';handoff.value=undefined
    tenants.value=undefined;versions.value=undefined;closing.value=undefined;inbox.value=undefined
    try{
        if(!session.value||!can('A3.read'))return
        const query={page:page.value}
        if(mode.value==='a3.clubs'){
            const out=await api.get('/ops/clubs',{decode:clubs,query,signal});if(good())tenants.value=out
        }else if(mode.value==='a3.payments'){
            const club=id(activeClub.value)
            if(club==='1')throw new Error('官方体验空间不走私域支付版本，请到官方体验页面查看。')
            const out=await api.get(`/ops/clubs/${club}/payments`,{decode:paymentVersions,query,signal});if(good())versions.value=out
        }else if(mode.value==='a3.closures'){
            const out=await api.get('/ops/closures',{decode:closures,query,signal});if(good())closing.value=out
        }else if(mode.value==='a3.referrals'){
            const out=await api.get('/ops/payment-change-requests',{decode:referrals,signal,query:{...query,pending:pendingOnly.value,
                ...(filterClub.value?{clubId:id(filterClub.value)}:{})}});if(good())inbox.value=out
        }
    }catch(e){if(good())readError.value=message(e)}finally{if(good())busy.value=false}
}
watch(()=>[mode.value,activeClub.value,filterClub.value,session.value?.actorId,session.value?.epoch,session.value?.permissions.join('|')],()=>{
    mutator?.abort();saving.value=false;offer.value=undefined;notice.value='';warning.value=''
    page.value=1;pendingOnly.value=true;void read()
},{immediate:true})
onBeforeUnmount(()=>{reader?.abort();mutator?.abort();sequence++})
function pageBy(delta:number){if(stop.value)return;page.value=Math.max(1,page.value+delta);void read()}
function open(offerRow:Referral,outcome:ReceiptChoice){
    if(stop.value)return
    try{
        if(!inbox.value?.items.some(r=>r.requestId===offerRow.requestId&&r.clubId===offerRow.clubId&&r.status==='OPEN'))
            throw new Error('此条请求已不在当前可处理范围。')
        const {path,body,query}=receiptFor(offerRow,outcome,can('A3.write'))
        const call=api.prepareWrite('POST',path,{body,query,decode:receipt({clubId:offerRow.clubId,requestId:offerRow.requestId,outcome})})
        offer.value={row:offerRow,outcome,call};warning.value='';notice.value=''
    }catch(e){warning.value=message(e)}
}
function cancel(){if(!saving.value){offer.value=undefined;warning.value=''}}
async function submit(){
    const current=offer.value
    if(!current||saving.value||!can('A3.write'))return
    const ctrl=new AbortController();mutator=ctrl
    const seq=sequence,epoch=session.value?.epoch
    const good=()=>!ctrl.signal.aborted&&seq===sequence&&epoch===session.value?.epoch&&offer.value===current
    saving.value=true;warning.value=''
    try{
        const out=await current.call.run(ctrl.signal)
        if(!good())return
        notice.value=out.status==='REFERRED'?'转介回执已登记。没有启用或变更任何收款配置。':'已登记不转介。当前收款配置未变更。'
        offer.value=undefined;saving.value=false;await read()
    }catch(e){
        if(!good())return
        const a=e as {kind?:string}
        if(a.kind==='transport'||a.kind==='protocol')warning.value='未确认回执是否落库，可用原请求重试；不要创建重复回执。'
        else{offer.value=undefined;warning.value=message(e)}
    }finally{if(!ctrl.signal.aborted&&epoch===session.value?.epoch)saving.value=false}
}
</script>
<template>
<section class="ui-page">
    <header class="ui-page-head"><div><h1>{{ title }}</h1><p>浏览器不处理支付签名、收款凭据、配置启用或关店终审。</p></div>
        <button class="ui-btn" :disabled="stop" @click="read()">刷新</button></header>
    <nav class="ui-toolbar" aria-label="A3 俱乐部治理">
        <button v-for="[r,name] in tabs" :key="r" class="ui-btn" :aria-current="mode===r?'page':undefined" :disabled="stop" @click="navigate(r)">{{ name }}</button>
    </nav>
    <p v-if="busy" class="ui-skeleton" role="status">正在读取真实俱乐部记录…</p>
    <p v-if="readError" class="ui-error" role="alert">{{ readError }}</p>
    <p v-if="warning" class="ui-error" role="alert">{{ warning }}</p>
    <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>

    <template v-if="tenants">
        <p class="ui-status">收款开关只是配置，不证明真实收款、分账或退款已经可用。</p>
        <article v-for="c in tenants.items" :key="c.clubId" class="ui-panel">
            <h2>{{ c.clubName }}（{{ c.clubId }}）</h2><p>{{ c.officialDemo?'官方直营体验':'私域俱乐部' }} · {{ display(c.status) }}</p>
            <template v-if="!c.officialDemo">
                <dl class="ui-grid a3-facts">
                    <div><dt>收款开关</dt><dd>{{ c.paymentEnabled?'已打开（配置）':'已关闭' }}</dd></div>
                    <div><dt>结算模式</dt><dd>{{ display(c.channel) }}</dd></div>
                    <div><dt>通道进件</dt><dd>{{ display(c.onboarding) }}</dd></div>
                    <div><dt>授权巡检记录</dt><dd>{{ display(c.lastInspection) }} · 有效期 {{ timestamp(c.validUntil) }}</dd></div>
                    <div><dt>授权熔断标记</dt><dd>{{ c.circuitBroken===null?'无观测':c.circuitBroken?'已熔断':'记录未熔断' }}</dd></div>
                    <div><dt>当前核验版本</dt><dd>{{ c.activeVersion??'无' }}</dd></div>
                </dl>
                <p v-if="c.closingSince">已登记退店清偿，申请于 {{ timestamp(c.closingSince) }}；不等于已关店。</p>
                <div class="ui-toolbar">
                    <button class="ui-btn" :disabled="stop" @click="navigate('a3.payments',{params:{clubId:c.clubId}})">去敏版本列表</button>
                    <button class="ui-btn" :disabled="stop" @click="navigate('a3.referrals',{query:{clubId:c.clubId}})">本店收款变更转介</button>
                </div>
            </template>
            <p v-else>官方模拟单不从该私域配置路径办理。</p>
        </article>
    </template>

    <template v-if="versions">
        <p class="ui-status">俱乐部 {{ activeClub }}。已退役版本保留给旧单查退，不会被此页面重新启用。只返回去敏版本信息。</p>
        <article v-for="v in versions.items" :key="v.version" class="ui-panel">
            <h2>配置版本 {{ v.version }} · {{ display(v.state) }}</h2>
            <p>{{ display(v.channel) }} · 收款标识 {{ v.maskedReceiver??'未显示' }} · {{ v.verified?'核验标记已记录':'无已核验标记' }}</p>
            <p>{{ v.reviewed?'已有审核留痕':'未有审核留痕' }}<span v-if="v.ownDraft"> · 本人经办</span></p>
            <button v-if="v.state==='DRAFT'" class="ui-btn" :aria-expanded="handoff===v.version"
                @click="handoff=handoff===v.version?undefined:v.version">查看签名交接信息</button>
            <div v-if="handoff===v.version" class="ui-status">
                <p>俱乐部 {{ activeClub }} · 配置版本 {{ v.version }} · 支付配置复核（A3.approve）。</p>
                <p>由独立审核员核对已存在的经办草案、版本、原渠道证据与审批材料后，在隔离签名客户端处理。这里未执行激活或发送凭据。</p>
            </div>
        </article>
    </template>

    <template v-if="closing">
        <p class="ui-status">显示真实关店申请、签名检查和终审时点。申请、检查与关闭是不同阶段。</p>
        <article v-for="r in closing.items" :key="r.clubId" class="ui-panel">
            <h2>{{ r.name }}（{{ r.clubId }}）</h2><p>当前状态：{{ display(r.status) }}</p>
            <dl class="ui-grid a3-facts"><div><dt>申请</dt><dd>{{ timestamp(r.requestedAt) }}</dd></div>
                <div><dt>清偿检查</dt><dd>{{ timestamp(r.checkedAt) }}</dd></div><div><dt>签名终审关闭</dt><dd>{{ timestamp(r.closedAt) }}</dd></div></dl>
            <button v-if="!r.closedAt" class="ui-btn" :aria-expanded="handoff===r.clubId"
                @click="handoff=handoff===r.clubId?undefined:r.clubId">查看清偿交接信息</button>
            <div v-if="handoff===r.clubId" class="ui-status">
                <p>俱乐部 {{ r.clubId }} · {{ r.checkedAt?'异人清偿终审（A3.approve）':'清偿核查（A3.write）' }}。</p>
                <p>已查不等于清偿通过。需受控客户端重新核验全部持有、未决退款及账务；未在网页结案。</p>
            </div>
        </article>
    </template>

    <template v-if="mode==='a3.referrals'">
        <form class="ui-toolbar" @submit.prevent="page=1;read()">
            <label><input v-model="pendingOnly" type="checkbox" :disabled="stop" />仅待登记回执</label>
            <span v-if="filterClub">门店 {{ filterClub }}</span>
            <button class="ui-btn" :disabled="stop">应用筛选</button>
            <button v-if="filterClub" type="button" class="ui-btn" :disabled="stop" @click="navigate('a3.referrals')">全部门店</button>
        </form>
        <p class="ui-status">转介回执是独立运营记录。不创建收款版本，不表示渠道已激活，不代表已联系银行或其他第三方。</p>
        <article v-for="r in inbox?.items??[]" :key="r.clubId+':'+r.requestId" class="ui-panel">
            <h2>{{ display(r.category) }} · {{ display(r.status) }}</h2>
            <p>门店 {{ r.clubId }} · 请求 {{ r.requestId }} · {{ display(r.reasonCode) }}</p>
            <p>发起 {{ timestamp(r.openedAt) }} · 回执 {{ timestamp(r.handledAt) }}</p>
            <div v-if="r.status==='OPEN'&&can('A3.write')" class="ui-toolbar">
                <button class="ui-btn" :disabled="stop" @click="open(r,'DECLINED')">准备不转介</button>
                <button class="ui-btn ui-btn--primary" :disabled="stop" @click="open(r,'REFERRED')">准备登记转介</button>
            </div>
        </article>
        <section v-if="offer" class="ui-panel" aria-label="确认转介回执">
            <h2>确认{{ display(offer.outcome) }}</h2><p>门店 {{ offer.row.clubId }} · 请求 {{ offer.row.requestId }}</p>
            <p>服务端会检查当前角色、门店和与发起人独立性。只登记一次，不变更支付配置。</p>
            <div class="ui-toolbar"><button class="ui-btn" :disabled="saving" @click="cancel">取消</button>
                <button class="ui-btn ui-btn--primary" :disabled="saving" @click="submit">{{ saving?'正在核实回执…':'确认登记' }}</button></div>
        </section>
    </template>
    <p v-if="activeData&&!activeData.items.length" class="ui-empty">没有该条件下的记录。</p>
    <div v-if="activeData" class="ui-toolbar">
        <button class="ui-btn" :disabled="stop||page===1" @click="pageBy(-1)">上一页</button><span>第 {{ page }} 页</span>
        <button class="ui-btn" :disabled="stop||!activeData.hasMore" @click="pageBy(1)">下一页</button>
    </div>
</section>
</template>
<style scoped>
.a3-facts{grid-template-columns:repeat(auto-fit,minmax(13rem,1fr));}
.a3-facts dd{margin:.4rem 0;}
</style>
