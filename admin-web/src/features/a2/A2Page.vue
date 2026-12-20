<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import {onBeforeUnmount,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context'
import {intakeQueueLabel,intakes,timestamp,type Intake} from './contracts'
import {evidenceReadinessNotice,hint,image,review,type Action} from '../a1/lifecycle'
import ConfirmAction from '../a1/ConfirmAction.vue'
const {api,session,can,navigate}=useAdmin()
const data=shallowRef<ReturnType<typeof intakes>>(),chosen=shallowRef<Intake>(),details=shallowRef<ReturnType<typeof review>>()
const page=ref(1),busy=ref(false),error=ref(''),notice=ref(''),reason=ref(''),preview=ref('')
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
const action=shallowRef<Action>()
let ctrl:AbortController|undefined,timer:ReturnType<typeof setTimeout>|undefined
function clear(){
  if(preview.value)URL.revokeObjectURL(preview.value)
  preview.value='';clearTimeout(timer)
}
function reset(){
  ctrl?.abort();clear()
  details.value=undefined;chosen.value=undefined;action.value=undefined
  reason.value='';busy.value=false;error.value=''
}
async function perform(work:(signal:AbortSignal)=>Promise<void>){
  ctrl?.abort();ctrl=new AbortController()
  const signal=ctrl.signal;busy.value=true;error.value=''
  try{await work(signal)}catch(e){if(!signal.aborted)error.value=hint(e)}
  finally{if(!signal.aborted)busy.value=false}
}
function load(change=0){
  const previous=change===0?chosen.value?.applicationId:undefined
  reset();data.value=undefined;page.value=Math.max(1,page.value+change)
  if(!session.value||!can('A2.read'))return
  void perform(async signal=>{
    const out=await api.get('/ops/intakes',{query:{page:page.value},decode:intakes,signal})
    if(signal.aborted)return
    data.value=out
    const selected=out.items.find(item=>item.applicationId===previous)
    if(selected){chosen.value=selected;await refreshDetails(selected,signal)}
  })
}
watch(()=>session.value?.epoch,()=>{notice.value='';page.value=1;load()},{immediate:true})
onBeforeUnmount(reset)
async function refreshDetails(r:Intake,signal:AbortSignal){
  if(!(can('A2.write')||can('A2.approve'))||!r.state.startsWith('PENDING_'))return
  const out=await api.get(`/ops/lifecycle/intakes/${r.applicationId}`,{decode:review,signal})
  if(!signal.aborted&&chosen.value?.applicationId===r.applicationId)details.value=out
}
function select(r:Intake){
  reset();notice.value='';chosen.value=r
  void perform(signal=>refreshDetails(r,signal))
}
function view(){
  const item=chosen.value,d=details.value
  if(!d?.verified||!item||busy.value)return
  clear()
  void perform(async signal=>{
    const bytes=await api.get(`/ops/lifecycle/intakes/${item.applicationId}/evidence`,{decode:image(d.revision),signal})
    if(!signal.aborted){preview.value=URL.createObjectURL(bytes);timer=setTimeout(clear,60_000)}
  })
}
function decide(step:'REJECT'|'SCREEN'|'FINAL'){
  const item=chosen.value,d=details.value
  const reject=step==='REJECT',final=step==='FINAL'
  if(busy.value||!item||!d||(!reject&&!d.verified)||(!final&&!can('A2.write')))return
  if(reject&&!reason.value.trim()){error.value='请填写驳回原因。';return}
  if(final&&(!d.screeningId||d.myScreening||!can('A2.approve')||!session.value?.financiallyAccredited
     ||(d.transferClub&&!session.value?.roles.includes('SUPER_ADMIN'))))return
  clear()
  action.value={title:reject?'驳回申请':!final?'初审通过':d.transferClub?'终审并变更归属':'终审并创建俱乐部',
    description:d.company+' · '+d.name+'\n'+(reject?'原因：'+reason.value.trim():!final
      ?'提交这一版本材料给另一位经核验的管理员复核；不会开店或移交权限。':d.transferClub
      ?'向已核验的新经营人移交俱乐部 '+d.transferClub+' 的店主权限。':'为申请人创建私域店及店主工作台。收款默认关闭。'),
    path:`/ops/lifecycle/intakes/${item.applicationId}/${final?'finalize':'decision'}`,
    body:{revision:d.revision,action:reject?'REJECT':d.transferClub?'TRANSFER':'OPEN',
      screeningId:final?d.screeningId:undefined,clubId:reject?undefined:d.transferClub,reason:reject?reason.value.trim():''},
    expect:reject?'REJECTED':!final?'PENDING_FINAL':d.transferClub?'TRANSFERRED':'OPENED'}
}
function saved(status:string,club?:string){
  notice.value=status==='REJECTED'?'申请已驳回。':status==='PENDING_FINAL'?'当前材料的初审已登记，终审仍须重新核验。门店未变更。':
    status==='TRANSFERRED'?'已变更俱乐部归属：'+club:'已创建私域俱乐部：'+club
  load()
}
</script>
<template>
<section class="ui-page">
  <header class="ui-page-head"><h1>入驻审核</h1>
    <div class="ui-toolbar"><ArtButton v-if="can('A3.read')" class="ui-btn" @click="navigate('a3.clubs')">俱乐部列表</ArtButton>
      <ArtButton class="ui-btn" :disabled="busy" @click="load()">刷新</ArtButton></div></header>
  <ArtLoading v-if="busy" />
  <p v-if="error" class="ui-error" role="alert">{{error}}</p>
  <p v-if="notice" class="ui-status" role="status">{{notice}}</p>
  <ArtCard as="article" v-if="chosen" class="ui-panel">
    <header class="ui-page-head"><h2>申请 {{chosen.applicationId}}</h2><div class="ui-toolbar">
      <ArtButton class="ui-btn" :disabled="busy" @click="load()">刷新此申请</ArtButton>
      <ArtButton class="ui-btn" @click="reset">收起</ArtButton></div></header>
    <p v-if="details">{{details.name}} · {{details.company}} · {{details.type==='ENTERPRISE'?'企业':'个体户'}} · 信用代码尾号 {{details.creditSuffix}}</p>
    <p>营业执照：{{chosen.license.status==='LICENSE_LIVE'?'已收到核验记录':'待核验'}} ·
       经营授权：{{!chosen.delegated?'本人经营':chosen.mandate.status==='SEAL_DELEGATE'?'已收到委托签章':'待签章'}} ·
       服务协议：{{chosen.service.status==='PLATFORM_MERCHANT'?'已收到签章':'待签约'}}</p>
    <p v-if="details&&!details.verified" class="ui-status">{{evidenceReadinessNotice(details.evidenceReadiness)}}</p>
    <p v-if="chosen.webScreening==='RECORDED'&&!details?.screeningId" class="ui-status">队列已有初审记录，不能据此终审。请核对当前材料。</p>
    <template v-if="details?.verified">
      <ArtButton class="ui-btn" @click="preview?clear():view()" :disabled="busy">{{preview?'关闭预览':'预览营业执照（仅限入驻审查，60 秒）'}}</ArtButton>
      <img v-if="preview" class="lc-evidence" :src="preview" alt="入驻核验专用脱敏副本" @error="clear"/>
    </template>
    <template v-if="details&&can('A2.write')">
      <label class="lc-reason">驳回原因<ElInput type="textarea" v-model="reason" class="art-field" maxlength="180" placeholder="请描述待补正的材料，不填写个人敏感信息。" /></label>
      <div class="ui-toolbar">
        <ArtButton class="ui-btn" :disabled="busy||!reason.trim()" @click="decide('REJECT')">驳回</ArtButton>
        <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="busy||!details.verified||!!reason.trim()" @click="decide('SCREEN')">
          {{details.screeningId?'重新初审当前材料':'初审通过'}}</ArtButton>
      </div>
    </template>
    <p v-if="details?.screeningId" class="ui-status">当前材料的初审已登记。须由另一位管理员重新核验并终审，门店尚未变更。</p>
    <ArtButton type="primary" v-if="details?.screeningId&&can('A2.approve')&&(!details.transferClub||session?.roles.includes('SUPER_ADMIN'))"
      class="ui-btn ui-btn--primary" :disabled="busy||details.myScreening||!session?.financiallyAccredited"
      @click="decide('FINAL')">{{details.transferClub?'终审并变更归属':'终审并创建俱乐部'}}</ArtButton>
  </ArtCard>
  <ElEmpty v-if="data&&!data.items.length" class="ui-empty" :image-size="82"><template #description>没有当前页的入驻记录。</template></ElEmpty>
  <div v-if="data?.items.length" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
    <ArtTableHeader
      v-model:table-size="tableSize"
      v-model:stripe="tableStripe"
      v-model:border="tableBorder"
      v-model:fullscreen="tableFullscreen"
      title="入驻申请队列"
      :show-add="false"
      :searchable="false"
      :loading="busy"
      @refresh="load()"
    />
    <ArtTable :data="data.items" row-key="applicationId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
      <ElTableColumn label="申请编号" min-width="165">
        <template #default="{ row: r }">{{r.applicationId}}</template>
      </ElTableColumn>
      <ElTableColumn label="经营方式" min-width="138">
        <template #default="{ row: r }">{{r.delegated?'委托':'本人'}}</template>
      </ElTableColumn>
      <ElTableColumn label="状态" min-width="165">
        <template #default="{ row: r }">{{intakeQueueLabel(r)}}</template>
      </ElTableColumn>
      <ElTableColumn label="申请时间" min-width="165">
        <template #default="{ row: r }">{{timestamp(r.submittedAt)}}</template>
      </ElTableColumn>
      <ElTableColumn label="截止时间" min-width="165">
        <template #default="{ row: r }">{{timestamp(r.expiresAt)}}</template>
      </ElTableColumn>
      <ElTableColumn label="操作" min-width="250">
        <template #default="{ row: r }"><ArtButton class="ui-btn" :disabled="busy" @click="select(r)">{{(can('A2.write')||can('A2.approve'))&&r.state.startsWith('PENDING_')?'审查':'查看'}}</ArtButton></template>
      </ElTableColumn>
    </ArtTable>
  </div>
  <div v-if="data" class="ui-toolbar"><ArtButton class="ui-btn" :disabled="busy||page===1" @click="load(-1)">上一页</ArtButton>
    <span>第 {{page}} 页</span><ArtButton class="ui-btn" :disabled="busy||!data.hasMore" @click="load(1)">下一页</ArtButton></div>
  <ConfirmAction v-if="action" v-bind="action" @cancel="action=undefined" @saved="saved"/>
</section>
</template>
<style scoped>
.lc-reason{display:grid;gap:.4rem;max-width:40rem;margin:1rem 0}
.lc-evidence{display:block;max-width:100%;max-height:52vh;margin:.8rem 0}
</style>
