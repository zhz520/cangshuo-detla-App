<script setup lang="ts">
import {computed,onBeforeUnmount,reactive,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context'
import type {Mutation} from '../../core/api'
import {formatCents} from '../../core/decimal'
import ProofSubmit from '../../ui/ProofSubmit.vue'
import {changeResult,demoDraft,explain,maintenanceDraft,previewResult,readDashboard,readDemo,revisionOf,topology,voteOf,
    type Area,type Demo,type Maintenance,type Pending,type Value} from './contracts'

const props=defineProps<{area:Area}>()
const {api,session,can}=useAdmin()
const area=props.area
const paths=topology[area]
const readCode=area+'.read',makerCode=area+'.write',reviewCode=area+'.approve'
const dashboard=shallowRef<ReturnType<typeof readDashboard>>()
const demo=shallowRef<ReturnType<typeof readDemo>>()
const maintenance=reactive<Maintenance>({enabled:false,message:'',recoveryAt:''})
const storefront=reactive<Demo>({name:'',hours:'',notice:'',priceListId:''})
const pictureMode=ref<'keep'|'replace'|'clear'>('keep')
const expected=computed(()=>revisionOf(dashboard.value?.active??demo.value?.active??[]))
const pending=computed(()=>dashboard.value?.pending??demo.value?.pending??[])
const waiting=ref(false),sending=ref(false),notice=ref(''),error=ref('')
const previewMode=shallowRef<{run:Mutation<ReturnType<typeof previewResult>>;body:Readonly<{expected:number;value:Value}>}>()
interface SignedAction {
    permission:string;intent:string;key:string;details:readonly string[];label:string
    run:Mutation<ReturnType<ReturnType<typeof changeResult>>>
}
const signed=shallowRef<SignedAction>()
let readCtl:AbortController|undefined, actionCtl:AbortController|undefined
let generation=0
const scope=()=>session.value?.epoch
const message=(err:unknown)=>err instanceof Error?err.message:'当前操作未完成。'
const yuan=(x:string)=>'¥'+formatCents(x)
const utc=(x:string)=>x.replace('T',' ').replace(/Z$/,'')+' UTC'
const signalLabel=(x:string)=>({
    RESPONDING:'数据库有响应',CONFIGURED:'已配置（非送达证明）',NOT_CONFIGURED:'未配置',
    NOT_VERIFIABLE:'不可核验',UNKNOWN:'未知',PREVIEW_ONLY:'只读演练'
} as Record<string,string>)[x]??'不可核验'
const free=computed(()=>!waiting.value&&!sending.value&&!signed.value&&!previewMode.value)
function resetAction(){
    if(sending.value)return
    signed.value=undefined;previewMode.value=undefined;error.value=''
}
async function load(){
    readCtl?.abort()
    const ctl=new AbortController();readCtl=ctl
    const serial=++generation, epoch=scope()
    const current=()=>!ctl.signal.aborted&&scope()===epoch&&serial===generation
    waiting.value=true;error.value=''
    dashboard.value=undefined;demo.value=undefined
    try{
        if(!session.value||!can(readCode))return
        if(area==='A1'){
            const data=await api.get(paths.read,{decode:readDashboard,signal:ctl.signal})
            if(current()){dashboard.value=data;Object.assign(maintenance,data.current)}
        }else{
            const data=await api.get(paths.read,{decode:readDemo,signal:ctl.signal})
            if(current()){
                demo.value=data
                Object.assign(storefront,{name:data.current.name,hours:data.current.hours,notice:data.current.notice,priceListId:''})
                pictureMode.value='keep'
            }
        }
    }catch(err){if(current())error.value=message(err)}finally{if(current())waiting.value=false}
}
watch(()=>[session.value?.actorId,scope(),session.value?.permissions.join('|')],()=>{
    actionCtl?.abort();sending.value=false;resetAction();notice.value='';void load()
},{immediate:true})
onBeforeUnmount(()=>{readCtl?.abort();actionCtl?.abort();generation++})
function draft(){
    if(!can(makerCode)||!free.value||!(dashboard.value||demo.value))return
    try{
        const value=area==='A1'?maintenanceDraft(maintenance):demoDraft(storefront,demo.value?.images.map(i=>i.mediaId)??[],pictureMode.value)
        const body=Object.freeze({expected:expected.value,value:Object.freeze(value)})
        const run=api.prepareWrite('POST',paths.stage,{body,decode:previewResult})
        previewMode.value={run,body}
        notice.value='';error.value=''
        void preview()
    }catch(err){error.value=message(err)}
}
async function preview(){
    const current=previewMode.value
    if(!current||sending.value||!can(makerCode))return
    const ctl=new AbortController();actionCtl=ctl
    const serial=generation,epoch=scope()
    const alive=()=>!ctl.signal.aborted&&scope()===epoch&&serial===generation&&previewMode.value===current
    sending.value=true;error.value=''
    try{
        const out=await current.run.run(ctl.signal)
        if(!alive())return
        if(out.revision!==current.body.expected+1)throw new Error('服务端版本已经变化，请刷新。')
        const body=Object.freeze({...current.body,intent:out.intent})
        const run=api.prepareWrite('POST',paths.stage,{body,decode:changeResult('PENDING')})
        signed.value={permission:makerCode,intent:out.intent,key:run.key,run,label:'签名提交待异人复核',
            details:[...explain(body.value),'拟议版本 '+out.revision,'提交成功只进入待复核，不会直接生效。']}
        previewMode.value=undefined
    }catch(err){
        if(!alive())return
        const e=err as {kind?:string}
        if(e?.kind==='transport'||e?.kind==='protocol')error.value='预览结果未确认，可原键重试；尚未签名提交提案。'
        else{previewMode.value=undefined;error.value=message(err)}
    }finally{if(!ctl.signal.aborted&&scope()===epoch)sending.value=false}
}
function vote(row:Pending,accept:boolean){
    if(!free.value)return
    try{
        if(!pending.value.some(p=>p.id===row.id&&p.revision===row.revision))throw new Error('该提案已不在待复核范围。')
        const body=Object.freeze(voteOf(row,accept,can(reviewCode)))
        const run=api.prepareWrite('POST',paths.review,{body,decode:changeResult(accept?'ACTIVE':'REJECTED')})
        signed.value={permission:reviewCode,intent:body.intent,key:run.key,run,
            label:accept?'签名同意并应用':'签名驳回提案',details:['提案 '+body.id+' · 版本 '+row.revision,...explain(row.value)]}
        notice.value='';error.value=''
    }catch(err){error.value=message(err)}
}
async function submitProof(proof:string){
    const op=signed.value
    if(!op||sending.value||!can(op.permission))return
    const ctl=new AbortController();actionCtl=ctl
    const serial=generation,epoch=scope()
    const alive=()=>!ctl.signal.aborted&&scope()===epoch&&serial===generation&&signed.value===op
    sending.value=true;error.value=''
    try{
        // ProofSubmit immediately clears its input. Never copy the proof into
        // reactive state, a URL, a message payload, or storage.
        const out=await op.run.runLegacyProof(ctl.signal,proof)
        if(!alive())return
        notice.value=out.state==='PENDING'?'提案 '+out.id+' 已进入异人复核，当前设置未改变。':
            out.state==='ACTIVE'?'独立签名已核验，服务端确认已应用。':'服务端确认已驳回，当前设置未改变。'
        signed.value=undefined;sending.value=false;await load()
    }catch(err){
        if(!alive())return
        const e=err as {kind?:string;code?:number}
        if(e?.kind==='transport'||e?.kind==='protocol'){
            error.value='执行结果未确认。检查对应提案，或为同一幂等键重新取得独立签名后重试。'
        }else if(e?.code===40907||e?.code===40900){
            signed.value=undefined;error.value='当前状态或版本已变，请重新读取后核对，不要复用旧证明。'
        }else error.value=message(err)
    }finally{if(!ctl.signal.aborted&&scope()===epoch)sending.value=false}
}
</script>

<template>
<section class="ui-page ops-area">
    <header class="ui-page-head"><div>
        <h1>{{ area==='A1'?'平台经营大盘':'官方直营体验空间' }}</h1>
        <p>{{ area==='A1'?'经营快照、运行观测与系统维护提案':'固定官方 club 1，仅管理公开门面，不含私域账号、收款或资金操作。' }}</p>
    </div><button type="button" class="ui-btn" :disabled="!free" @click="load">重新读取</button></header>
    <p v-if="waiting" class="ui-skeleton" role="status">正在读取控制台数据…</p>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
    <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>

    <template v-if="dashboard">
        <p class="ui-status">数据截至 {{ utc(dashboard.asOf) }}。金额不含官方模拟单；会话数是有效登录会话，不是实时独立在线人数。</p>
        <section class="ui-panel"><h2>经营快照</h2><dl class="ui-grid ops-metrics">
            <div><dt>活跃私域俱乐部</dt><dd>{{ dashboard.activeClubs }}</dd></div>
            <div><dt>累计实付交易额</dt><dd>{{ yuan(dashboard.gmvCents) }}</dd></div>
            <div><dt>分账净现金</dt><dd>{{ yuan(dashboard.netCashCents) }}</dd></div>
            <div><dt>净抵扣核销</dt><dd>{{ yuan(dashboard.netRebateCents) }}</dd></div>
            <div><dt>有效登录会话</dt><dd>{{ dashboard.liveSessions }}</dd></div>
            <div><dt>未关闭会话</dt><dd>{{ dashboard.openChats }}</dd></div>
        </dl></section>
        <section class="ui-panel"><h2>服务现况</h2><dl class="ui-grid ops-metrics">
            <div><dt>当前查询</dt><dd>{{ signalLabel(dashboard.database) }}</dd></div>
            <div><dt>IM 网关</dt><dd>{{ signalLabel(dashboard.imHealth) }}</dd></div>
            <div><dt>推送适配器</dt><dd>{{ signalLabel(dashboard.pushAdapter) }}</dd></div>
            <div><dt>小时冷备</dt><dd>{{ signalLabel(dashboard.hourlyBackup) }}</dd></div>
            <div><dt>JVM 堆字节（已用／上限）</dt><dd>{{ dashboard.heapUsedBytes }} / {{ dashboard.heapMaxBytes }}</dd></div>
        </dl>
        <h3>近一小时推送记录</h3>
        <p v-if="!dashboard.pushLastHour.length" class="ui-empty">无发送事件，不能判断可送达。</p>
        <ul v-else><li v-for="r in dashboard.pushLastHour" :key="r.state">{{ r.state }}：{{ r.total }}</li></ul>
        <h3>隔离回读观测</h3>
        <p v-if="!dashboard.labReadback.length" class="ui-empty">暂无本地回读证据。</p>
        <p v-for="r in dashboard.labReadback" :key="r.throughHour">{{ utc(r.throughHour) }} · 已校验 {{ r.verifiedHours }} 小时 ·
            {{ r.stale?'已过有效观测期':r.result }}（仅本地，不能判定 COS 备份）</p></section>
        <section class="ui-panel"><h2>当前维护状态</h2>
            <p>{{ dashboard.current.enabled?'维护已开启':'维护未开启' }} · 生效版本 {{ expected }}</p>
            <p v-if="dashboard.current.message">{{ dashboard.current.message }}</p>
            <p>预计恢复（UTC）：{{ dashboard.current.recoveryAt||'未设置' }}。预计时间不等于自动关闭维护。</p>
        </section>
        <form v-if="can(makerCode)&&!signed&&!previewMode" class="ui-panel ops-form" @submit.prevent="draft">
            <h2>提出维护变更</h2>
            <p>维护开关影响全平台；预览和经办签名提交不会直接切换状态，须异人复核。</p>
            <label><input v-model="maintenance.enabled" type="checkbox" @change="!maintenance.enabled&&(maintenance.recoveryAt='')" />开启网站维护</label>
            <label>公开公告<textarea v-model="maintenance.message" class="ui-input" maxlength="160" required /></label>
            <label v-if="maintenance.enabled">预计恢复 UTC（可选）<input v-model="maintenance.recoveryAt" class="ui-input"
                placeholder="YYYY-MM-DDTHH:mm:ssZ" maxlength="20" autocomplete="off" /></label>
            <button class="ui-btn ui-btn--primary" :disabled="!free">请求服务器预览</button>
        </form>
    </template>
    <template v-if="demo">
        <section class="ui-panel"><h2>当前门面</h2><p>{{ demo.current.name }} · 生效版本 {{ expected }}</p>
            <p>营业时间：{{ demo.current.hours||'未填写' }}；价目图：{{ demo.hasPriceList?'已关联':'未关联' }}</p>
            <p>{{ demo.current.notice||'暂无公告' }}</p></section>
        <section class="ui-panel"><h2>示范商品</h2><p v-if="!demo.products.length" class="ui-empty">服务端未返回示范商品。</p>
            <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr><th>编号</th><th>商品</th><th>状态</th></tr></thead>
                <tbody><tr v-for="r in demo.products" :key="r.productId"><td>{{ r.productId }}</td><td>{{ r.title }}</td><td>{{ r.onSale?'在售':'下架' }}</td></tr></tbody>
            </table></div><p>平台此处只读展示商品，不直接创建商品或批准客户端准入。</p></section>
        <section class="ui-panel"><h2>客服在岗摘要</h2><p v-if="!demo.support.length" class="ui-empty">服务端未返回有客服许可的官方员工。</p>
            <ul v-else><li v-for="r in demo.support" :key="r.staffId">员工 {{ r.staffId }} · {{ r.duty==='ON_DUTY'?'在岗':r.duty==='OFF_DUTY'?'下岗':'未核验' }}</li></ul>
            <p>不在此处新建账号、调整角色或扩大官方店权限。</p></section>
        <form v-if="can(makerCode)&&!signed&&!previewMode" class="ui-panel ops-form" @submit.prevent="draft">
            <h2>提出门面变更</h2>
            <label>官方名称<input v-model="storefront.name" class="ui-input" maxlength="64" required /></label>
            <label>营业时间<input v-model="storefront.hours" class="ui-input" maxlength="100" required /></label>
            <label>公告<textarea v-model="storefront.notice" class="ui-input" maxlength="500" /></label>
            <label>价目图处理<select v-model="pictureMode" class="ui-input">
                <option value="keep">保持不变</option><option value="replace" :disabled="!demo.images.length">更换为已登记素材</option><option value="clear">撤下现有价目图</option>
            </select></label>
            <label v-if="pictureMode==='replace'">官方经营素材<select v-model="storefront.priceListId" class="ui-input" required>
                <option value="">请选择</option><option v-for="i in demo.images" :key="i.mediaId" :value="i.mediaId">{{ i.mediaId }} · {{ i.mime }}</option>
            </select></label>
            <p v-if="!demo.images.length">当前没有可选的官方经营素材。不接受私人图片、证照、外链或任意媒体编号。</p>
            <button class="ui-btn ui-btn--primary" :disabled="!free">请求服务器预览</button>
        </form>
    </template>

    <section v-if="previewMode" class="ui-panel">
        <h2>经办预览</h2><p>预览不改变业务数据。</p>
        <button v-if="!sending" class="ui-btn" @click="resetAction">取消</button>
        <button v-if="!sending" class="ui-btn" @click="preview">重试同一预览</button>
    </section>
    <section v-if="signed" class="ui-panel" aria-label="独立签名确认">
        <h2>签名确认</h2><ul><li v-for="(line,n) in signed.details" :key="n">{{ line }}</li></ul>
        <ProofSubmit :label="signed.label" :permission="signed.permission" :intent="signed.intent"
            :request-key="signed.key" :busy="sending" :submit="submitProof" @cancel="resetAction" />
    </section>
    <section v-if="dashboard||demo" class="ui-panel">
        <h2>待异人复核</h2><p v-if="!pending.length" class="ui-empty">没有服务端仍受理的待复核提案。</p>
        <article v-for="q in pending" :key="q.id" class="ops-item">
            <h3>提案 {{ q.id }} · 版本 {{ q.revision }}</h3><p>{{ utc(q.createdAt) }}<span v-if="q.mine"> · 本人经办</span></p>
            <ul><li v-for="(line,n) in explain(q.value)" :key="n">{{ line }}</li></ul>
            <div v-if="can(reviewCode)&&!q.mine" class="ui-toolbar">
                <button type="button" class="ui-btn" :disabled="!free" @click="vote(q,false)">准备驳回复核</button>
                <button type="button" class="ui-btn ui-btn--primary" :disabled="!free" @click="vote(q,true)">准备同意复核</button>
            </div>
            <p v-else-if="q.mine">本人不能复核自己的提案。</p>
        </article>
    </section>
</section>
</template>

<style scoped>
.ops-metrics{grid-template-columns:repeat(auto-fit,minmax(11rem,1fr));}
.ops-metrics dd{font-size:1.15rem;font-weight:600;margin:.35rem 0;}
.ops-form{display:grid;gap:.75rem;}
.ops-form label{display:grid;gap:.35rem;}
.ops-form input[type=checkbox]{justify-self:start;}
.ops-item{padding-block:.7rem;}
</style>
