<script setup lang="ts">
import { computed,onBeforeUnmount,ref,shallowRef } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { type AdminPath,type Mutation,readableError } from '../../core/api.ts'
import { adminId,bps } from '../../core/decimal.ts'
import ProofSubmit from '../../ui/ProofSubmit.vue'
import {restrictionDraft,type RestrictionChoice,type RestrictionScope} from './restrictions.ts'
import { agreements,closures,delivery,media,safety,screens,result,type Area } from './data.ts'

const {api,session,route,can}=useAdmin()
const roleCase=route.value?.id
const page=(roleCase?.split('.')[0]?.toUpperCase()??'A7') as Area
const closurePage=roleCase==='a11.closures'
const heading={A7:'音视图复核',A8:'聊天合规巡检',A9:'违禁词与限制',A10:'版本与域名',A11:closurePage?'账号注销审批':'平台协议'}[page]
const clubInput=ref(''),dateInput=ref(''),club=ref('')
const error=ref(''),notice=ref(''),loading=ref(false),saving=ref(false),ready=ref(false)
const status=ref<ReturnType<typeof media>['board']|null>(null)
const asset=ref<ReturnType<typeof media>|null>(null)
const report=ref<ReturnType<typeof screens>|null>(null)
const release=ref<ReturnType<typeof delivery>|null>(null)
const policy=ref<ReturnType<typeof agreements>|null>(null)
const requests=ref<ReturnType<typeof closures>|null>(null)
const requestPage=ref('0')
const selected=ref<{kind:'CARD'|'STORE';id:string;revision:string}|null>(null)
const verdict=ref('ACKNOWLEDGE')
const terms=ref(''),privacy=ref(''),words=ref('')
const scopeType=ref<RestrictionScope>('PERSON')
const boss=ref(''),reason=ref('FRAUD')
const restricted=ref<RestrictionChoice|null>(null)
const client=ref('APP_ANDROID'),minimum=ref('0'),latest=ref(''),latestName=ref(''),rollout=ref('0'),notes=ref('')
const origins=ref<string[]>([])
const draftClient=ref('APP_ANDROID'),draftNotes=ref('')
const copyDraft=computed(()=>page==='A10'&&can('A10.draft'))
const authorizedRead=computed(()=>can(page+'.read'))
const write=computed(()=>can(page+'.write'))
const approve=computed(()=>can(page+'.approve'))
const intent=shallowRef<{intent:string;permission:string;action:Mutation<ReturnType<typeof result>>;title:string}|null>(null)
const life=new AbortController()
let inflight:AbortController|undefined
let sequence=0
const same=(epoch:number)=>!life.signal.aborted&&session.value?.epoch===epoch
function dismiss(){intent.value=null;boss.value=''}
function clearBoard(){
  restricted.value=null;boss.value=''
  ready.value=false;status.value=null;asset.value=null;report.value=null;release.value=null;policy.value=null;requests.value=null;selected.value=null
}
async function load(){
  const epoch=session.value?.epoch
  if(!epoch||!authorizedRead.value)return
  let id=''
  if(page==='A7'||page==='A8'){
    try{id=adminId(clubInput.value.trim())}catch{error.value='请输入有效的门店编号。';return}
  }
  inflight?.abort()
  const request=new AbortController()
  inflight=request
  const signal=AbortSignal.any([life.signal,request.signal]), next=++sequence
  const current=()=>next===sequence&&same(epoch)&&!signal.aborted
  loading.value=true;error.value='';dismiss();clearBoard()
  try{
    switch(page){
      case 'A7':{
        const dto=await api.get('/ops/media',{decode:media,query:{clubId:id},signal})
        if(!current())return
        if(dto.clubId!==id)throw new TypeError()
        asset.value=dto;status.value=dto.board;club.value=id;break
      }
      case 'A8':{
        const dto=await api.get('/ops/compliance',{decode:screens,query:{clubId:id,date:dateInput.value||undefined},signal})
        if(!current())return
        if(dto.clubId!==id)throw new TypeError()
        report.value=dto;status.value=dto.board;club.value=id;break
      }
      case 'A9':{
        const dto=await api.get('/ops/safety',{decode:safety,signal})
        if(!current())return
        status.value=dto.board;break
      }
      case 'A10':{
        const dto=await api.get('/ops/delivery',{decode:delivery,signal})
        if(!current())return
        release.value=dto;status.value=dto.board;break
      }
      case 'A11':{
        if(closurePage){
          const dto=await api.get('/ops/account-closures',{decode:closures,query:{after:requestPage.value},signal})
          if(!current())return
          requests.value=dto;status.value=dto.board
        }else{
          const dto=await api.get('/ops/agreements',{decode:agreements,signal})
          if(!current())return
          policy.value=dto;status.value=dto.board
        }
      }
    }
    ready.value=true
  }catch(e){if(current())error.value=readableError(e)}
  finally{if(current())loading.value=false}
}
function start(){requestPage.value='0';notice.value='';void load()}
async function saveReleaseCopy(){
  const epoch=session.value?.epoch
  if(!copyDraft.value||!ready.value||saving.value||!epoch)return
  const body={client:draftClient.value,notes:draftNotes.value.trim()}
  if(!body.notes)return
  saving.value=true;notice.value='';error.value=''
  try{
    const id=await api.prepareWrite('POST','/ops/versions',{body,releaseCopy:true,decode:(value:unknown)=>{
      if(!value||typeof value!=='object')throw new TypeError()
      const x=value as Record<string,unknown>
      if(x.state!=='DRAFT_ONLY')throw new TypeError()
      return adminId(x.draftId)
    }}).run(life.signal)
    if(same(epoch)){draftNotes.value='';notice.value='草稿已保存（'+id+'），未发布。';void load()}
  }catch(e){if(same(epoch))error.value=readableError(e)}
  finally{if(same(epoch))saving.value=false}
}
function nextClosure(){
  const last=requests.value?.requests.at(-1)?.requestId
  if(!last||requests.value?.requests.length!==50)return
  requestPage.value=last;void load()
}
function rev(target:string){return status.value?.active.find(x=>x.target===target)?.revision??'0'}
async function stage(path:AdminPath,target:string,value:Record<string,unknown>,label:string,expectedRevision?:string){
  if(!write.value||!ready.value||saving.value||intent.value)return
  const epoch=session.value?.epoch
  if(!epoch)return
  saving.value=true;error.value='';notice.value=''
  try{
    const payload={expected:expectedRevision??rev(target),value}
    const preview=await api.prepareWrite('POST',path,{decode:result,body:payload}).run(life.signal)
    if(!same(epoch))return
    if(preview.state!=='PREVIEW'||!preview.intent)throw new TypeError()
    intent.value={intent:preview.intent,permission:page+'.write',title:label,
      action:api.prepareWrite('POST',path,{decode:result,body:{...payload,intent:preview.intent}})}
  }catch(e){if(same(epoch))error.value=readableError(e)}finally{if(same(epoch))saving.value=false}
}
function decide(p:NonNullable<typeof status.value>['pending'][number],accept:boolean){
  if(!approve.value||!ready.value||p.mine||saving.value||intent.value||
    !status.value?.pending.some(row=>row.id===p.id))return
  const digest=accept?p.approveIntent:p.rejectIntent
  try{
    intent.value={intent:digest,permission:page+'.approve',title:accept?'核准提案':'拒绝提案',
      action:api.prepareWrite('POST',`/ops/${page}/review`,{decode:result,body:{id:p.id,accept,intent:digest}})}
  }catch(e){error.value=readableError(e)}
}
async function submit(proof:string){
  const pending=intent.value,epoch=session.value?.epoch
  if(!pending||!epoch||!can(pending.permission)||saving.value)return
  saving.value=true;error.value=''
  try{
    const reply=await pending.action.runLegacyProof(life.signal,proof)
    if(!same(epoch))return
    notice.value=({PENDING:'已进入独立复核队列。',ACTIVE:'已生效。',TRIAGED:'已记录分诊，不代表原件已审批。',
      SEPARATE_SIGNED_REVIEW_REQUIRED:'已转交独立签审；未执行注销。',REJECTED:'提案已拒绝。'} as Record<string,string>)[reply.state]??'请刷新查看状态。'
    dismiss()
    await load()
  }catch(e){if(same(epoch))error.value=readableError(e)}
  finally{if(same(epoch))saving.value=false}
}
function offerMedia(kind:'CARD'|'STORE',id:string,revision:string){
  if(!write.value||intent.value||saving.value)return
  selected.value={kind,id,revision}
}
function mediaAction(){
  const x=selected.value,rows=asset.value
  if(!x||!rows||!(x.kind==='CARD'?rows.cards.some(i=>i.id===x.id&&i.revision===x.revision):rows.assets.some(i=>i.id===x.id)))return
  void stage('/ops/media',`MEDIA:${club.value}:${x.kind}:${x.id}:${x.revision}`,
    {clubId:club.value,kind:x.kind,itemId:x.id,revision:x.revision,verdict:verdict.value},'提交复核分诊')
}
function screenAction(){
  const dto=report.value
  if(dto?.observation?.alertState!=='REVIEW_PENDING')return
  void stage('/ops/compliance',`SCREEN:${dto.clubId}:${dto.date}`,{clubId:dto.clubId,date:dto.date,verdict:verdict.value},'提交合规分诊')
}
function wordAction(){
  const list=words.value.split(/[\n、,，]+/).map(x=>x.trim()).filter(Boolean)
  void stage('/ops/words','WORDS',{terms:list},'发布完整违禁词表')
}
function currentRestrictions(){
  return (status.value?.active??[]).map(row=>row.restriction).filter((value):value is RestrictionChoice=>value!==null)
}
function usePolicyRow(row:NonNullable<typeof status.value>['active'][number]){
  const choice=row.restriction
  if(!choice||intent.value||saving.value)return
  if(currentRestrictions().filter(candidate=>candidate.target===choice.target).length!==1){
    error.value='记录无法唯一确认，不能修改。';return
  }
  scopeType.value=choice.scope
  restricted.value=choice
  boss.value=''
}
function startNewRestriction(){restricted.value=null;boss.value=''}
function restrictAction(){
  if(!write.value||saving.value||intent.value)return
  if(!/^[0-9]{7,8}$/.test(boss.value)){error.value='请输入已核对的老板短 ID。';return}
  try{
    const draft=restrictionDraft({shortId:boss.value,scope:scopeType.value,reason:reason.value,selected:restricted.value},currentRestrictions())
    boss.value=''
    void stage('/ops/restrictions',draft.target,draft.value,draft.label,draft.expected)
  }catch{error.value='选中记录已变化、不可唯一识别或不属于当前范围，请刷新核对。'}
}
function integer(value:string,low:number,max:number){
  if(!/^(0|[1-9][0-9]{0,9})$/.test(value)||Number(value)<low||Number(value)>max)throw new TypeError()
  return Number(value)
}
function versionAction(){
  try{
    const current=integer(latest.value,1,2147483647),min=integer(minimum.value,0,current)
    const rate=bps(integer(rollout.value,0,10000))
    void stage('/ops/versions',client.value,{client:client.value,latestCode:current,latestName:latestName.value,
      minimumCode:min,rolloutBps:rate,notes:notes.value},'发布客户端策略')
  }catch{error.value='请核对版本码、最低版本和灰度基点。'}
}
function originAction(){
  const current=release.value,list=[...origins.value]
  if(!current||list.length<1||list.length>8||
     current.origins.find(x=>x.value===list[0])?.state!=='HEALTHY'||
     !list.every(h=>current.origins.some(x=>x.value===h))){
    error.value='请选择自有来源，首选来源必须有新鲜健康记录。';return
  }
  void stage('/ops/domains','H5',{origins:list},'发布自有展示来源顺序')
}
function closureAction(id:string,referral:'REFER_APPROVAL'|'REFER_REJECTION'){
  if(!requests.value?.requests.some(r=>r.requestId===id&&r.mature))return
  void stage('/ops/account-closures','CLOSURE:'+id,{requestId:id,referral},'转交独立注销签审')
}
if(page!=='A7'&&page!=='A8')void load()
onBeforeUnmount(()=>{life.abort();inflight?.abort();dismiss();clearBoard()})
</script>

<template>
 <section v-if="authorizedRead" class="ui-page">
  <header class="ui-page-head"><h1>{{heading}}</h1><button v-if="page!=='A7'&&page!=='A8'" class="ui-btn" type="button" :disabled="loading||saving" @click="start">刷新</button></header>
  <form v-if="page==='A7'||page==='A8'" class="ui-toolbar" @submit.prevent="start">
   <label>门店编号 <input v-model.trim="clubInput" class="ui-input" inputmode="numeric" maxlength="19" required :disabled="saving"></label>
   <label v-if="page==='A8'">业务日（上海） <input v-model="dateInput" type="date" class="ui-input" :disabled="saving"></label>
   <button class="ui-btn" type="submit" :disabled="loading||saving">查询</button>
  </form>
  <p v-if="notice" class="ui-status" role="status">{{notice}}</p>
  <p v-if="error" class="ui-error" role="alert">{{error}}</p>
  <p v-if="loading" class="ui-skeleton" role="status">正在读取服务器记录…</p>
  <p v-if="!loading&&!ready&&!error" class="ui-empty">请选择查询范围。</p>
  <template v-if="ready">
   <section v-if="asset" class="ui-panel">
    <h2>待复核档案与经营素材</h2>
    <p class="ui-status">仅展示元数据。当前无原件查看授权，亦无可核验的视频来源。</p>
    <div class="ui-table-wrap"><table class="ui-table"><thead><tr><th>资料</th><th>状态</th><th>时间</th><th v-if="write">分诊</th></tr></thead>
     <tbody>
      <tr v-for="row in asset.cards" :key="'card-'+row.id+'-'+row.revision"><td>达人档案 {{row.id}} / {{row.revision}}</td><td>{{row.state}} · {{row.seconds}} 秒 · {{row.signed?'有机审签据':'暂无可核验签据'}}</td><td>{{row.createdAt}}</td><td v-if="write"><button class="ui-btn" type="button" :disabled="!!intent||saving" @click="offerMedia('CARD',row.id,row.revision)">选择</button></td></tr>
      <tr v-for="row in asset.assets" :key="'asset-'+row.id"><td>经营素材 {{row.id}}</td><td>{{row.mime}}</td><td>{{row.createdAt}}</td><td v-if="write"><button class="ui-btn" type="button" :disabled="!!intent||saving" @click="offerMedia('STORE',row.id,'0')">选择</button></td></tr>
     </tbody></table></div>
    <p v-if="!asset.assets.length&&!asset.cards.length" class="ui-empty">没有可查看的资料。</p>
    <form v-if="selected&&write&&!intent" class="ui-toolbar" @submit.prevent="mediaAction">
     <span>资料 {{selected.id}}</span><select v-model="verdict" aria-label="分诊动作" class="ui-input"><option value="ACKNOWLEDGE">记录已查阅</option><option value="ESCALATE">建议进一步核查</option></select>
     <button class="ui-btn" type="submit" :disabled="!!intent||saving">准备提案</button>
    </form>
   </section>

   <section v-if="report" class="ui-panel">
    <h2>{{report.date}} 规则抽检</h2>
    <p class="ui-status">AI 判定未核验 · 告警送达未核验</p>
    <p v-if="!report.observation" class="ui-empty">没有本地抽检记录。不代表未命中风险。</p>
    <template v-else>
     <p>样本 {{report.observation.sampled}} 条 · {{report.observation.alertState==='REVIEW_PENDING'?'发现规则命中':'抽检未命中规则'}}</p>
     <div class="ui-table-wrap"><table class="ui-table"><thead><tr><th>分类</th><th>命中条数</th></tr></thead><tbody><tr v-for="row in report.observation.counts" :key="row.label"><td>{{row.label}}</td><td>{{row.total}}</td></tr></tbody></table></div>
     <form v-if="write&&!intent&&report.observation.alertState==='REVIEW_PENDING'" class="ui-toolbar" @submit.prevent="screenAction">
      <select v-model="verdict" aria-label="分诊动作" class="ui-input"><option value="ACKNOWLEDGE">记录已查阅</option><option value="ESCALATE">建议进一步核查</option></select>
      <button class="ui-btn" type="submit" :disabled="!!intent||saving">准备提案</button>
     </form>
    </template>
   </section>

   <template v-if="page==='A9'">
    <p class="ui-status">规则只影响新聊天发送。设备范围是账号关联的已验证推送登记，不是硬件永久封禁。</p>
    <section v-if="write&&!intent" class="ui-grid">
     <form class="ui-panel admin-fields" @submit.prevent="wordAction">
      <h2>发布完整词表</h2><label>每行一个词（留空将清空词表）<textarea v-model="words" class="ui-input" rows="5" maxlength="8192" /></label>
      <button class="ui-btn" type="submit" :disabled="!!intent||saving">准备词表提案</button>
     </form>
     <form class="ui-panel admin-fields" @submit.prevent="restrictAction">
      <h2>{{restricted?.blocked?'解除发送限制':'限制发送'}}</h2>
      <p v-if="restricted" class="ui-status">已选 {{restricted.target}} / v{{restricted.revision}}。输入的短 ID 必须与此记录一致。
       <button class="ui-btn" type="button" @click="startNewRestriction">取消现有记录选择</button></p>
      <label>范围 <select v-model="scopeType" class="ui-input" :disabled="!!restricted"><option value="PERSON">已核实名关联</option><option value="DEVICE">已验证推送登记</option></select></label>
      <label>已知老板短 ID <input v-model.trim="boss" class="ui-input" type="text" maxlength="8" required inputmode="numeric" autocomplete="off"></label>
      <label v-if="!restricted?.blocked">原因 <select v-model="reason" class="ui-input"><option value="FRAUD">欺诈</option><option value="HARASSMENT">骚扰</option><option value="PROHIBITED_CONTENT">违禁内容</option></select></label>
      <button class="ui-btn" type="submit" :disabled="!!intent||saving">{{restricted?'核对目标后准备变更':'准备新建限制'}}</button>
     </form>
    </section>
   </template>

   <section v-if="release" class="ui-grid">
    <article class="ui-panel admin-fields">
     <h2>客户端策略</h2><p>旧 Android 版本：{{release.legacy.name||'未配置'}} <span v-if="release.legacy.code">（{{release.legacy.code}}）</span></p>
     <p class="ui-status">此处仅更新引导策略，不发布安装包。</p>
     <form v-if="copyDraft" class="admin-fields" @submit.prevent="saveReleaseCopy">
      <p class="ui-status">仅记录发布说明草稿，不设置版本号、不发布，也不改变最低版本或强制更新。</p>
      <label>草稿客户端 <select v-model="draftClient" class="ui-input"><option value="APP_ANDROID">Android</option><option value="APP_IOS">iOS</option><option value="APP_HARMONY">HarmonyOS NEXT</option></select></label>
      <label>说明草稿 <textarea v-model="draftNotes" data-testid="release-copy-notes" class="ui-input" required maxlength="600" rows="3" /></label>
      <button class="ui-btn" type="submit" :disabled="saving">保存发布说明草稿</button>
     </form>
     <ul v-if="copyDraft&&release.copyDrafts.length" class="admin-fields" aria-label="近期说明草稿">
      <li v-for="draft in release.copyDrafts" :key="draft.draftId">
       <span>{{draft.client}} · {{draft.createdAt}}</span><p>{{draft.notes}}</p>
      </li>
     </ul>
     <form v-if="write&&!intent" class="admin-fields" @submit.prevent="versionAction">
      <label>客户端 <select v-model="client" class="ui-input"><option value="APP_ANDROID">Android</option><option value="APP_IOS">iOS</option><option value="APP_HARMONY">HarmonyOS NEXT</option></select></label>
      <label>最新版本码 <input v-model.trim="latest" class="ui-input" inputmode="numeric" required maxlength="10"></label>
      <label>版本名称 <input v-model.trim="latestName" class="ui-input" required maxlength="31"></label>
      <label>最低版本码 <input v-model.trim="minimum" class="ui-input" inputmode="numeric" required maxlength="10"></label>
      <label>灰度基点 <input v-model.trim="rollout" class="ui-input" inputmode="numeric" required maxlength="5"></label>
      <label>发布说明 <textarea v-model="notes" class="ui-input" required maxlength="600" rows="3" /></label>
      <button class="ui-btn" type="submit" :disabled="!!intent||saving">准备版本提案</button>
     </form>
    </article>
    <article class="ui-panel admin-fields">
     <h2>自有展示来源</h2><p v-if="!release.origins.length" class="ui-empty">未配置已核验的自有来源。</p>
     <form v-else class="admin-fields" @submit.prevent="originAction">
      <p class="ui-status">按选择顺序排列。仅新鲜健康来源才可用，不修改支付域。</p>
      <label v-for="item in release.origins" :key="item.value">
       <input v-if="write&&!intent" v-model="origins" type="checkbox" :value="item.value"> {{item.value}} · {{item.state==='HEALTHY'?'健康':item.state==='UNAVAILABLE'?'不可用':item.state==='STALE'?'记录过期':'未核验'}}
      </label>
      <ol v-if="origins.length"><li v-for="origin in origins" :key="origin">{{origin}}</li></ol>
      <button v-if="write&&!intent" class="ui-btn" type="submit" :disabled="saving||!origins.length">准备域名提案</button>
     </form>
    </article>
   </section>

   <section v-if="policy" class="ui-panel admin-fields">
    <h2>当前协议版本 {{policy.privacyVersion}}</h2>
    <form v-if="write&&!intent" class="admin-fields" @submit.prevent="stage('/ops/agreements','AGREEMENT',{terms,privacy},'发布新的协议版本')">
     <label>服务协议 <textarea v-model="terms" class="ui-input" required maxlength="7500" rows="7" /></label>
     <label>隐私政策 <textarea v-model="privacy" class="ui-input" required maxlength="7500" rows="7" /></label>
     <button class="ui-btn" type="submit" :disabled="!!intent||saving">准备协议提案</button>
    </form>
   </section>

   <section v-if="requests" class="ui-panel">
    <h2>待审核的注销申请</h2><p class="ui-status">这里只提交建议并转交独立签审。不执行注销，也不跳过清算或保管核验。</p>
    <p v-if="!requests.requests.length" class="ui-empty">没有待查看申请。</p>
    <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr><th>请求</th><th>申请时间</th><th>进入审核时间</th><th>状态</th></tr></thead><tbody>
     <tr v-for="r in requests.requests" :key="r.requestId"><td>{{r.requestId}}</td><td>{{r.requestedAt}}</td><td>{{r.reviewAfter}}</td><td>
      <div v-if="r.mature&&write&&!intent" class="ui-toolbar">
       <button class="ui-btn" type="button" :disabled="!!intent||saving" @click="closureAction(r.requestId,'REFER_APPROVAL')">建议批准</button>
       <button class="ui-btn" type="button" :disabled="!!intent||saving" @click="closureAction(r.requestId,'REFER_REJECTION')">建议拒绝</button>
      </div><span v-else>{{r.mature?'等待审核':'冷静期未满'}}</span>
     </td></tr>
    </tbody></table></div><button v-if="requests.requests.length===50" class="ui-btn" type="button" :disabled="!!intent||saving" @click="nextClosure">下一页</button>
   </section>

   <ProofSubmit v-if="intent" :label="intent.title" :permission="intent.permission" :intent="intent.intent"
     :request-key="intent.action.key" :submit="submit" :busy="saving" @cancel="dismiss" />
   <div v-if="status" class="ui-grid">
    <section class="ui-panel admin-list">
     <h2>待异人复核</h2><p v-if="!status.pending.length" class="ui-empty">暂无待核对记录。</p>
     <article v-for="entry in status.pending" :key="entry.id">
      <strong>{{entry.target}} · v{{entry.revision}}</strong>
      <dl><template v-for="field in entry.fields" :key="field.name"><dt>{{field.name}}</dt><dd>{{field.value}}</dd></template></dl>
      <p v-if="entry.mine" class="ui-status">本人经办，不可复核。</p>
      <div v-else-if="approve" class="ui-toolbar">
       <button class="ui-btn" type="button" :disabled="!!intent||saving" @click="decide(entry,true)">准备核准</button>
       <button class="ui-btn" type="button" :disabled="!!intent||saving" @click="decide(entry,false)">准备拒绝</button>
      </div>
     </article>
    </section>
    <section class="ui-panel admin-list">
     <h2>最近生效或转交</h2><p v-if="!status.active.length" class="ui-empty">暂无记录。</p>
     <details v-for="entry in status.active" :key="entry.target">
      <summary>{{entry.target}} · v{{entry.revision}}</summary>
      <dl><template v-for="field in entry.fields" :key="field.name"><dt>{{field.name}}</dt><dd>{{field.value}}</dd></template></dl>
      <button v-if="page==='A9'&&write&&entry.target.startsWith('BLOCK:')" class="ui-btn" type="button" :disabled="!!intent||saving" @click="usePolicyRow(entry)">选择此记录变更</button>
     </details>
    </section>
   </div>
  </template>
 </section>
</template>
<style scoped>
.admin-fields,.admin-list{display:grid;align-content:start;gap:12px}
.admin-fields textarea{display:block;width:100%;resize:vertical}
.admin-list article,.admin-list details{padding:12px 0;border-block-start:1px solid var(--ui-line)}
.admin-list dt{color:var(--ui-muted)}
.admin-list dd{margin:0 0 6px;white-space:pre-wrap;overflow-wrap:anywhere}
</style>
