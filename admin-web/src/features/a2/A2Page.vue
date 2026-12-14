<script setup lang="ts">
import {onBeforeUnmount,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context'
import {display,handoff,intakes,timestamp} from './contracts'
const {api,session,can}=useAdmin()
const data=shallowRef<ReturnType<typeof intakes>>()
const page=ref(1),busy=ref(false),error=ref(''),chosen=ref<string>()
let ctl:AbortController|undefined
let serial=0
const abbreviated=(s:string|null)=>s?s.slice(0,12)+'…'+s.slice(-8):'未提供摘要'
async function load(change=0){
    ctl?.abort()
    page.value=Math.max(1,page.value+change)
    const own=new AbortController();ctl=own
    const seq=++serial, epoch=session.value?.epoch
    const good=()=>!own.signal.aborted&&seq===serial&&epoch===session.value?.epoch
    busy.value=true;error.value='';data.value=undefined;chosen.value=undefined
    try{
        if(!session.value||!can('A2.read'))return
        const out=await api.get('/ops/intakes',{query:{page:page.value},decode:intakes,signal:own.signal})
        if(good())data.value=out
    }catch(e){if(good())error.value=e instanceof Error?e.message:'未读取到当前入驻记录。'}
    finally{if(good())busy.value=false}
}
watch(()=>[session.value?.actorId,session.value?.epoch,session.value?.permissions.join('|')],()=>{
    page.value=1;void load()
},{immediate:true})
onBeforeUnmount(()=>{ctl?.abort();serial++})
</script>
<template>
<section class="ui-page">
    <header class="ui-page-head"><div><h1>俱乐部入驻依据</h1><p>仅查看主体核验、授权委托、服务签约的状态与证据摘要。</p></div>
        <button class="ui-btn" :disabled="busy" @click="load()">刷新</button></header>
    <p class="ui-status">电子签和执照原件不在浏览器下发。初审与终审必须由各自授权、互不关联的人员使用隔离签名客户端完成。</p>
    <p v-if="busy" class="ui-skeleton" role="status">正在读取真实入驻记录…</p>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
    <p v-if="data&&!data.items.length" class="ui-empty">没有当前页的入驻记录。</p>
    <article v-for="r in data?.items??[]" :key="r.applicationId" class="ui-panel">
        <h2>申请 {{ r.applicationId }} · {{ display(r.state) }}</h2>
        <p>提交 {{ timestamp(r.submittedAt) }} · 申请有效期 {{ timestamp(r.expiresAt) }} · {{ r.delegated?'委托经营':'本人经营' }}</p>
        <dl class="ui-grid a2-facts">
            <div><dt>营业主体核验：{{ display(r.license.status) }}</dt><dd>{{ timestamp(r.license.at) }} · 证据 {{ abbreviated(r.license.digest) }}</dd></div>
            <div><dt>授权委托：{{ r.delegated?display(r.mandate.status):'不适用' }}</dt>
                <dd v-if="r.delegated">{{ timestamp(r.mandate.at) }} · 证据 {{ abbreviated(r.mandate.digest) }} · 文档摘要 {{ abbreviated(r.mandate.document) }}</dd></div>
            <div><dt>服务签约：{{ display(r.service.status) }}</dt><dd>{{ timestamp(r.service.at) }} · 证据 {{ abbreviated(r.service.digest) }} · 文档摘要 {{ abbreviated(r.service.document) }}</dd></div>
        </dl>
        <button v-if="handoff(r)" class="ui-btn" :aria-expanded="chosen===r.applicationId"
            @click="chosen=chosen===r.applicationId?undefined:r.applicationId">查看签名交接信息</button>
        <div v-if="chosen===r.applicationId" class="ui-status">
            <p>申请 {{ r.applicationId }} · {{ handoff(r)?.label }} · 受控角色 {{ handoff(r)?.permission }}</p>
            <p>{{ handoff(r)?.instruction }}</p><p>这里只显示交接信息，未提交审核，也未联系审查员。</p>
        </div>
    </article>
    <div v-if="data" class="ui-toolbar">
        <button class="ui-btn" :disabled="busy||page===1" @click="load(-1)">上一页</button>
        <span>第 {{ page }} 页</span><button class="ui-btn" :disabled="busy||!data.hasMore" @click="load(1)">下一页</button>
    </div>
</section>
</template>
<style scoped>
.a2-facts{grid-template-columns:repeat(auto-fit,minmax(14rem,1fr));}
.a2-facts dd{margin:.35rem 0;overflow-wrap:anywhere;}
</style>
