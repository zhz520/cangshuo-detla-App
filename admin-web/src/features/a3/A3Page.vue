<script setup lang="ts">
import ArtCheck from '../../components/art/ArtCheck.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtDrawer from '../../components/art/ArtDrawer.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import {computed,onBeforeUnmount,reactive,ref,shallowRef,watch} from 'vue'
import {ElMessage} from 'element-plus'
import {useAdmin} from '../../core/context'
import {formatCents} from '../../core/decimal'
import {clubs,closures,display,id,paymentVersions,referrals,timestamp,type Referral} from '../a2/contracts'
import {hint,profile,settlement,runoffQueueLabel,type Action} from '../a1/lifecycle'
import ConfirmAction from '../a1/ConfirmAction.vue'
import CatalogPicker from '../a3b/CatalogPicker.vue'
import PaymentActivation from '../../modules/finance/PaymentActivation.vue'

const {api,session,route,can,navigate}=useAdmin()
const mode=computed(()=>route.value?.id??'a3.clubs')
const activeClub=computed(()=>route.value?.params.clubId??'')
const filterClub=computed(()=>route.value?.query.clubId)
const superAdmin=computed(()=>session.value?.roles.includes('SUPER_ADMIN'))
const finance=computed(()=>session.value?.financiallyAccredited===true)
const tabs=[['a3.clubs','俱乐部'],['a3.closures','关店清偿'],['a3.referrals','收款变更']] as const
const title=computed(()=>mode.value==='a3.payments'?'微信支付配置':tabs.find(x=>x[0]===mode.value)?.[1]??'俱乐部')
const activeTab=computed({
  get:()=>mode.value==='a3.payments'?'a3.clubs':mode.value,
  set:(val:string)=>{if(val!==mode.value)navigate(val as 'a3.clubs'|'a3.closures'|'a3.referrals')},
})
const tableSize=ref<'small'|'default'|'large'>('default')
const tableStripe=ref(true)
const tableBorder=ref(false)
const tableFullscreen=ref(false)
const page=ref(1),busy=ref(false),pending=ref(true),error=ref(''),notice=ref('')
const tenants=shallowRef<ReturnType<typeof clubs>>(),versions=shallowRef<ReturnType<typeof paymentVersions>>()
const closing=shallowRef<ReturnType<typeof closures>>(),inbox=shallowRef<ReturnType<typeof referrals>>()
const activeData=computed(()=>tenants.value??versions.value??closing.value??inbox.value)
const action=shallowRef<Action>(),editor=ref<ReturnType<ReturnType<typeof profile>>>()
const runoff=shallowRef<ReturnType<typeof settlement>>(),selected=ref(''),runoffReason=ref('')
const latest=computed(()=>versions.value?.items[0]?.version??'0')
const next=computed(()=>String(BigInt(latest.value)+1n))
const payment=reactive({receiver:'',app:'',evidence:''})
const pickedClubs=ref<string[]>([])
const quickOpen=ref(false)
const quickSaving=ref(false)
const quickForm=reactive({clubId:'',clubName:'',noticeText:''})
const batchNoticeOpen=ref(false)
const batchNoticeText=ref('')
const batchSaving=ref(false)
const inviteDrawerOpen=ref(false)
const inviteClub=ref<{clubId:string;clubName:string}|null>(null)
const invites=shallowRef<Array<{codeId:string;inviteCode:string;channelLabel:string;joinedCount:number;maxUses:number|null;status:string;createdAt:string}>>([])
const inviteForm=reactive({inviteCode:'',channelLabel:'平台创建',maxUses:0})
const inviteSaving=ref(false)
async function openInvites(c:{clubId:string;clubName:string}){
  inviteClub.value=c;inviteDrawerOpen.value=true;invites.value=[]
  try{
    const res=await api.get('/ops/manage/clubs/invites',{query:{clubId:c.clubId},decode:x=>x as {items:typeof invites.value}})
    invites.value=res.items.map(i=>({...i,codeId:String(i.codeId)}))
  }catch(e){ElMessage.error(hint(e))}
}
async function addInvite(){
  if(!inviteClub.value||!inviteForm.inviteCode.trim())return
  inviteSaving.value=true
  try{
    await api.prepareWrite('POST','/ops/manage/clubs/invites/save',{
      body:{clubId:inviteClub.value.clubId,inviteCode:inviteForm.inviteCode.trim(),channelLabel:inviteForm.channelLabel.trim(),maxUses:inviteForm.maxUses},
      decode:x=>x,
    }).run()
    inviteForm.inviteCode='';ElMessage.success('邀请码已新增')
    await openInvites(inviteClub.value)
  }catch(e){ElMessage.error(hint(e))}
  finally{inviteSaving.value=false}
}
async function disableInvite(codeId:string){
  if(!inviteClub.value)return
  try{
    await api.prepareWrite('POST','/ops/manage/clubs/invites/delete',{body:{clubId:inviteClub.value.clubId,codeId},decode:x=>x}).run()
    ElMessage.success('邀请码已停用')
    await openInvites(inviteClub.value)
  }catch(e){ElMessage.error(hint(e))}
}
const selectableClubs=computed(()=>(tenants.value?.items??[]).filter(c=>!c.officialDemo&&c.status!=='CLOSED').map(c=>c.clubId))
const allClubsPicked=computed(()=>selectableClubs.value.length>0&&selectableClubs.value.every(cid=>pickedClubs.value.includes(cid)))
function toggleAllClubs(e:Event){
  const checked=(e.target as HTMLInputElement).checked
  pickedClubs.value=checked?[...selectableClubs.value]:[]
}
function toggleClub(clubId:string,e:Event){
  const checked=(e.target as HTMLInputElement).checked
  pickedClubs.value=checked?[...new Set([...pickedClubs.value,clubId])]:pickedClubs.value.filter(x=>x!==clubId)
}
function openQuickEdit(c:{clubId:string;clubName:string}){
  quickForm.clubId=c.clubId
  quickForm.clubName=c.clubName
  quickForm.noticeText=''
  quickOpen.value=true
}
async function submitQuickEdit(){
  if(!quickForm.clubName.trim()){ElMessage.error('请填写俱乐部名称');return}
  quickSaving.value=true
  try{
    const body:Record<string,unknown>={clubId:quickForm.clubId,clubName:quickForm.clubName.trim()}
    if(quickForm.noticeText.trim())body.noticeText=quickForm.noticeText.trim()
    await api.prepareWrite('POST','/ops/manage/clubs/save',{body,decode:x=>x}).run()
    quickOpen.value=false
    ElMessage.success('俱乐部资料已更新')
    read()
  }catch(e){ElMessage.error(hint(e))}
  finally{quickSaving.value=false}
}
async function submitBatchNotice(){
  if(!pickedClubs.value.length){ElMessage.error('请先勾选俱乐部');return}
  if(!batchNoticeText.value.trim()){ElMessage.error('请输入公告内容');return}
  batchSaving.value=true
  try{
    await api.prepareWrite('POST','/ops/manage/clubs/batch',{
      body:{clubIds:pickedClubs.value,action:'UPDATE_NOTICE',noticeText:batchNoticeText.value.trim()},
      decode:x=>x,
    }).run()
    const count=pickedClubs.value.length
    batchNoticeOpen.value=false
    batchNoticeText.value=''
    pickedClubs.value=[]
    ElMessage.success(`已为 ${count} 家俱乐部更新公告`)
    read()
  }catch(e){ElMessage.error(hint(e))}
  finally{batchSaving.value=false}
}
let ctrl:AbortController|undefined
function clear(){
  ctrl?.abort();busy.value=false;error.value='';action.value=undefined
  editor.value=undefined;runoff.value=undefined;selected.value='';runoffReason.value=''
  Object.assign(payment,{receiver:'',app:'',evidence:''})
}
async function perform(work:(signal:AbortSignal)=>Promise<void>){
  ctrl?.abort();ctrl=new AbortController()
  const signal=ctrl.signal;busy.value=true;error.value=''
  try{await work(signal)}catch(e){if(!signal.aborted)error.value=hint(e)}
  finally{if(!signal.aborted)busy.value=false}
}
function read(change=0){
  clear();pickedClubs.value=[];page.value=Math.max(1,page.value+change)
  tenants.value=undefined;versions.value=undefined;closing.value=undefined;inbox.value=undefined
  if(!session.value||!can('A3.read'))return
  void perform(async signal=>{
    const query={page:page.value}
    if(mode.value==='a3.clubs'){
      const out=await api.get('/ops/clubs',{decode:clubs,query,signal});if(!signal.aborted)tenants.value=out
    }else if(mode.value==='a3.payments'){
      const club=id(activeClub.value)
      if(club==='1')throw new Error('官方体验空间不使用私域收款配置。')
      const out=await api.get(`/ops/clubs/${club}/payments`,{decode:paymentVersions,query,signal});if(!signal.aborted)versions.value=out
    }else if(mode.value==='a3.closures'){
      const out=await api.get('/ops/lifecycle/closures',{decode:closures,query,signal});if(!signal.aborted)closing.value=out
    }else if(mode.value==='a3.referrals'){
      const out=await api.get('/ops/payment-change-requests',{decode:referrals,signal,query:{...query,pending:pending.value,
        ...(filterClub.value?{clubId:id(filterClub.value)}:{})}});if(!signal.aborted)inbox.value=out
    }
  })
}
watch(()=>[mode.value,activeClub.value,filterClub.value,session.value?.epoch],()=>{
  notice.value='';page.value=1;pending.value=true;read()
},{immediate:true})
onBeforeUnmount(clear)

function inspect(club:string,close=false){
  clear();selected.value=club;notice.value=''
  void perform(async signal=>{
    if(close){
      const data=await api.get(`/ops/lifecycle/clubs/${club}/runoff`,{decode:settlement,signal})
      if(!signal.aborted)runoff.value=data
    }else{
      const data=await api.get(`/ops/lifecycle/clubs/${club}`,{decode:profile(club),signal})
      if(!signal.aborted)editor.value=data
    }
  })
}
function edit(){
  const row=editor.value
  if(!row||!superAdmin.value)return
  try{
    action.value={title:'更新俱乐部资料',description:row.name+' · '+row.id,path:`/ops/lifecycle/clubs/${row.id}/profile`,
      body:{name:row.name.trim(),profile:row.profile.trim(),logoId:row.logo?id(row.logo):null,revision:row.revision},
      club:row.id,expect:'UPDATED'}
  }catch(e){error.value=hint(e)}
}
const changes={DISABLE:['停用','INACTIVE'],ENABLE:['启用','ACTIVE'],FREEZE:['冻结','FROZEN'],UNFREEZE:['解冻','ACTIVE']} as const
function status(change:keyof typeof changes){
  const row=editor.value
  if(!row||!superAdmin.value)return
  action.value={title:changes[change][0]+'俱乐部',description:'目标俱乐部：'+row.id+'。此操作会改变整店访问状态，不会保存本页资料改动。',
    path:`/ops/lifecycle/clubs/${row.id}/status`,body:{action:change,revision:row.revision},club:row.id,expect:changes[change][1]}
}
const labels:Record<string,string>={orders:'未结订单',originalRefundWindow:'原路退款保障期内',refunds:'退款未结',splits:'分账在途',
  paymentEvidence:'支付证据待核',outstanding:'未完结资金指令',complaints:'待办投诉',replacements:'换人未结',assignments:'履约在途',
  activeSupport:'客服会话或锁客中',sending:'通知发送中',withdrawals:'提现或收益未清',deposits:'押金未清',recovery:'待追偿',
  promotion:'推广未结',reserved:'抵扣金占用',billConflict:'账单冲突',openDispute:'差错未决',missingBill:'缺渠道账单',
  reconciliation:'对账未通过',wallet:'预付余额未清',paymentDraft:'收款版本待审',paymentReferral:'收款变更待处理'}
const steps={START:['登记平台清偿工单','PENDING_OWNER','等待门店经营人独立确认；登记不会停止营业、下单或支付。'],
  CHECK:['提交清偿核查','CHECKED','核查结果交由另一位具备资金权限的管理员复核。'],
  CLOSE:['确认永久关店','CLOSED','将清退成员、停用员工、退役支付配置并使剩余抵扣金失效。不可撤销。']} as const
function advance(step:keyof typeof steps){
  const s=runoff.value,club=selected.value
  if(!s||!club||step==='START'&&!runoffReason.value.trim())return
  action.value={title:steps[step][0],description:'门店 '+club+' · 剩余抵扣金 ¥'+formatCents(s.rebate)+'\n'+steps[step][2]+(step==='START'?'\n原因：'+runoffReason.value.trim():''),
    path:`/ops/lifecycle/clubs/${club}/${step==='CLOSE'?'close':'runoff'}`,
    body:{action:step,revision:s.revision,checkId:step==='CLOSE'?s.checkId:undefined,reason:step==='START'?runoffReason.value.trim():undefined},club,expect:steps[step][1]}
}
function createVersion(){
  const club=activeClub.value
  if(!versions.value||page.value!==1||!can('A3.write')||!finance.value)return
  action.value={title:'提交收款版本 '+next.value,description:'门店 '+club+' · 微信商户号尾号 '+payment.receiver.slice(-4)+'。提交后等待异人复核，不开启实收。',
    path:`/ops/lifecycle/clubs/${club}/payments`,body:{...payment,previousVersion:latest.value},club,expect:'DRAFT'}
}
function receipt(r:Referral,outcome:'REFERRED'|'DECLINED'){
  if(!can('A3.write')||r.status!=='OPEN')return
  action.value={title:outcome==='REFERRED'?'接收变更请求':'驳回变更请求',
    description:'门店 '+r.clubId+' · '+display(r.category)+'。仅登记受理结果，不切换收款配置。',
    path:`/ops/lifecycle/clubs/${r.clubId}/referrals/${r.requestId}`,body:{outcome},club:r.clubId,expect:outcome}
}
function saved(result:string){
  notice.value=({UPDATED:'俱乐部资料已更新。',CHECKED:'已核查，待另一位管理员终审。',PENDING_OWNER:'平台工单已登记，待门店经营人确认；未停止营业。',DRAFT:'新版本已提交，待异人复核。'} as Record<string,string>)[result]
    ??'操作已完成：'+display(result)
  read()
}
</script>
<template>
<section class="ui-page">
  <header class="ui-page-head"><div><h1>{{title}}</h1><p v-if="activeClub">俱乐部 {{activeClub}}</p></div>
    <div class="ui-toolbar">
      <ArtButton type="primary" v-if="mode==='a3.clubs'&&can('A2.read')" class="ui-btn ui-btn--primary" @click="navigate('a2.intakes')">通过入驻审核创建俱乐部</ArtButton>
      <ArtButton v-if="mode==='a3.clubs'&&can('A2.write')" class="ui-btn" @click="navigate('a2.intakes')">从入驻申请新建</ArtButton>
      <ArtButton class="ui-btn" :disabled="busy" @click="read()">刷新</ArtButton>
    </div>
  </header>
  <ElTabs v-model="activeTab" class="a3-tabs">
    <ElTabPane v-for="[r,name] in tabs" :key="r" :name="r" :label="name" />
  </ElTabs>
  <ArtLoading v-if="busy" />
  <p v-if="error" class="ui-error" role="alert">{{error}}</p>
  <p v-if="notice" class="ui-status" role="status">{{notice}}</p>
  <ArtCard as="section" v-if="editor&&superAdmin" class="ui-panel">
    <header class="ui-page-head"><h2>俱乐部 {{editor.id}} · {{display(editor.status)}}</h2>
      <ArtButton class="ui-btn" @click="clear">收起</ArtButton></header>
    <ArtForm class="lc-form" @submit.prevent="edit">
      <label>俱乐部名称<ElInput v-model="editor.name" class="art-field" required maxlength="64" /></label>
      <CatalogPicker v-if="editor.status==='ACTIVE'" :key="editor.id" v-model="editor.logo" :club="editor.id" kind="assets" label="门店 Logo" optional/>
      <span v-else>恢复营业后可更换 Logo。</span>
      <label class="wide">简介<ElInput type="textarea" v-model="editor.profile" class="art-field" maxlength="500" /></label>
      <div class="ui-toolbar wide">
        <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary">保存资料</ArtButton>
        <span>店主短 ID：{{editor.owner}}</span>
        <ArtButton v-if="!editor.official&&can('A2.write')" native-type="button" class="ui-btn" @click="navigate('a2.intakes')">审查主体授权并变更归属</ArtButton>
      </div>
    </ArtForm>
    <div v-if="!editor.official&&!editor.closing" class="ui-toolbar">
      <template v-if="editor.status==='ACTIVE'">
        <ArtButton class="ui-btn" @click="status('DISABLE')">停用</ArtButton><ArtButton class="ui-btn" @click="status('FREEZE')">冻结</ArtButton>
      </template>
      <ArtButton v-if="editor.status==='INACTIVE'" class="ui-btn" @click="status('ENABLE')">启用</ArtButton>
      <ArtButton v-if="editor.status==='FROZEN'" class="ui-btn" @click="status('UNFREEZE')">解冻</ArtButton>
    </div>
  </ArtCard>
  <ArtCard as="section" v-if="runoff" class="ui-panel">
    <header class="ui-page-head"><h2>清偿预检 · {{selected}}</h2><ArtButton class="ui-btn" @click="clear">收起</ArtButton></header>
    <p>剩余抵扣金 ¥{{formatCents(runoff.rebate)}} · {{display(runoff.state)}}</p>
    <p v-if="runoff.blockers.length" class="ui-error">尚未清结：{{runoff.blockers.map(s=>labels[s]??'资金审计未通过').join('、')}}</p>
    <p v-if="runoff.newOrdersPaused" class="ui-status">已停止新订单；历史订单、售后仍可处理，尚未进入正式清偿或关店。</p>
    <p v-else-if="runoff.ticketExpired" class="ui-status">原工单已过期，尚未停止新订单。可重新登记并请店主确认。</p>
    <p v-else-if="runoff.ownerRecorded" class="ui-status">已记录店主同意，待核实。门店仍正常接单，不能发起正式清偿核查。</p>
    <p v-else-if="runoff.platformPending" class="ui-status">平台登记，待门店经营人确认。门店仍正常营业。</p>
    <p v-if="!finance" class="ui-status">清偿操作需具备资金经办或复核资质。</p>
    <div v-else class="ui-toolbar">
      <template v-if="runoff.state==='ACTIVE'&&can('A3.write')&&!runoff.platformPending">
        <label>平台工单原因 <ElInput v-model="runoffReason" class="art-field" maxlength="180" required /></label>
        <ArtButton class="ui-btn" :disabled="busy||!runoffReason.trim()" @click="advance('START')">登记平台清偿工单</ArtButton>
      </template>
      <span v-if="runoff.state==='SETTLING'&&!runoff.effectiveWrites">可信清偿写入服务未配置，当前只读核对，不能确认闭店或核销抵扣金。</span>
      <ArtButton v-if="runoff.effectiveWrites&&runoff.state==='SETTLING'&&can('A3.write')" class="ui-btn" :disabled="!!runoff.blockers.length" @click="advance('CHECK')">提交核查</ArtButton>
      <ArtButton v-if="runoff.effectiveWrites&&runoff.checkId&&can('A3.approve')" class="ui-btn" :disabled="runoff.myCheck||!!runoff.blockers.length" @click="advance('CLOSE')">终审关店</ArtButton>
      <span v-if="runoff.myCheck">已核查，请另一人终审。</span>
    </div>
  </ArtCard>
  <div v-if="mode==='a3.clubs'&&superAdmin&&pickedClubs.length" class="ui-batch-bar">
    <span>已选 <strong>{{pickedClubs.length}}</strong> 家俱乐部</span>
    <ArtButton type="primary" class="ui-btn ui-btn--primary" native-type="button" @click="batchNoticeOpen=true">批量更新公告</ArtButton>
    <ArtButton link class="ui-btn ui-btn--ghost" native-type="button" @click="pickedClubs=[]">取消选择</ArtButton>
  </div>
  <div v-if="tenants?.items.length" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
    <ArtTableHeader
      v-model:table-size="tableSize"
      v-model:stripe="tableStripe"
      v-model:border="tableBorder"
      v-model:fullscreen="tableFullscreen"
      title="俱乐部列表"
      :show-add="false"
      :searchable="false"
      :selected-count="pickedClubs.length"
      :loading="busy"
      @clear-selection="pickedClubs = []"
      @refresh="read()"
    />
    <ArtTable :data="tenants.items" row-key="clubId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
      <ElTableColumn v-if="superAdmin" width="48">
        <template #header><ArtCheck><input type="checkbox" :checked="allClubsPicked" :disabled="!selectableClubs.length" aria-label="全选俱乐部" @change="toggleAllClubs" /></ArtCheck></template>
        <template #default="{ row: c }"><ArtCheck><input type="checkbox" :checked="pickedClubs.includes(c.clubId)" :disabled="c.officialDemo||c.status==='CLOSED'" :aria-label="'选择 '+c.clubName" @change="toggleClub(c.clubId,$event)" /></ArtCheck></template>
      </ElTableColumn>
      <ElTableColumn label="俱乐部" min-width="165">
        <template #default="{ row: c }"><strong>{{c.clubName}}</strong><br><small class="ui-muted">{{c.clubId}}</small></template>
      </ElTableColumn>
      <ElTableColumn label="状态" min-width="165">
        <template #default="{ row: c }"><ElTag disable-transitions class="ui-badge" :class="c.status==='ACTIVE'?'ui-badge--ok':c.status==='CLOSED'?'ui-badge--danger':'ui-badge--warn'">{{c.officialDemo?'官方体验':c.closingSince&&c.status!=='CLOSED'?'清偿中':display(c.status)}}</ElTag></template>
      </ElTableColumn>
      <ElTableColumn label="收款配置" min-width="138">
        <template #default="{ row: c }">{{c.officialDemo?'不适用':c.paymentEnabled?'版本 '+c.activeVersion:'关闭'}}</template>
      </ElTableColumn>
      <ElTableColumn label="授权巡检" min-width="138">
        <template #default="{ row: c }">{{display(c.lastInspection)}}<br><small v-if="c.validUntil" class="ui-muted">{{timestamp(c.validUntil)}}</small></template>
      </ElTableColumn>
      <ElTableColumn label="操作" min-width="250">
        <template #default="{ row: c }">
          <div class="ui-toolbar">
            <ArtButton size="small" v-if="superAdmin&&!c.officialDemo&&c.status!=='CLOSED'" class="ui-btn ui-btn--sm" @click="openQuickEdit(c)">快捷编辑</ArtButton>
            <ArtButton size="small" v-if="superAdmin&&c.status!=='CLOSED'&&!c.closingSince" class="ui-btn ui-btn--sm" @click="inspect(c.clubId)">资料与状态</ArtButton>
            <template v-if="!c.officialDemo">
              <ArtButton size="small" v-if="superAdmin&&c.status!=='CLOSED'" class="ui-btn ui-btn--sm" @click="openInvites(c)">邀请码</ArtButton>
              <ArtButton size="small" class="ui-btn ui-btn--sm" @click="navigate('a3.payments',{params:{clubId:c.clubId}})">支付版本</ArtButton>
              <ArtButton size="small" class="ui-btn ui-btn--sm" @click="navigate('a3.referrals',{query:{clubId:c.clubId}})">变更请求</ArtButton>
              <ArtButton size="small" v-if="c.status==='ACTIVE'" class="ui-btn ui-btn--sm" @click="inspect(c.clubId,true)">清偿</ArtButton>
              <ArtButton size="small" v-if="superAdmin&&c.status!=='CLOSED'" class="ui-btn ui-btn--sm" @click="navigate('a3.closures',{query:{clubId:c.clubId}})">关店清偿</ArtButton>
            </template>
          </div>
        </template>
      </ElTableColumn>
    </ArtTable>
  </div>
  <ArtDrawer v-model="quickOpen" :title="'快捷编辑俱乐部 · '+quickForm.clubId" size="460px" destroy-on-close>
    <ArtForm class="ui-form-grid" @submit.prevent="submitQuickEdit">
      <label class="ui-field"><span>俱乐部名称</span><ElInput v-model.trim="quickForm.clubName" class="art-field" required maxlength="64" /></label>
      <label class="ui-field"><span>俱乐部公告（留空保持不变）</span><ElInput type="textarea" v-model="quickForm.noticeText" class="art-field" rows="4" maxlength="500" placeholder="输入新的门店公告内容" /></label>
    </ArtForm>
    <template #footer>
      <ArtButton class="ui-btn" native-type="button" :disabled="quickSaving" @click="quickOpen=false">取消</ArtButton>
      <ArtButton type="primary" :loading="quickSaving" class="ui-btn ui-btn--primary" native-type="button" :disabled="quickSaving" @click="submitQuickEdit">保存修改</ArtButton>
    </template>
  </ArtDrawer>
  <ArtDrawer v-model="batchNoticeOpen" :title="'批量更新俱乐部公告（已选 '+pickedClubs.length+' 家）'" size="460px" destroy-on-close>
    <ArtForm class="ui-form-grid" @submit.prevent="submitBatchNotice">
      <label class="ui-field"><span>统一公告内容</span><ElInput type="textarea" v-model="batchNoticeText" class="art-field" rows="5" maxlength="500" required placeholder="输入将同步下发至已选俱乐部的公告内容" /></label>
    </ArtForm>
    <template #footer>
      <ArtButton class="ui-btn" native-type="button" :disabled="batchSaving" @click="batchNoticeOpen=false">取消</ArtButton>
      <ArtButton type="primary" :loading="batchSaving" class="ui-btn ui-btn--primary" native-type="button" :disabled="batchSaving" @click="submitBatchNotice">确认下发</ArtButton>
    </template>
  </ArtDrawer>
  <template v-if="versions">
    <ArtCard as="section" v-if="can('A3.write')&&page===1" class="ui-panel"><h2>录入版本 {{next}}</h2>
      <p v-if="!finance" class="ui-status">当前身份尚未核验资金经办资质。</p>
      <ArtForm v-else class="lc-form" @submit.prevent="createVersion">
        <label>微信子商户号<ElInput v-model.trim="payment.receiver" class="art-field" inputmode="numeric" required pattern="[1-9][0-9]{7,11}" maxlength="12" /></label>
        <label>微信应用 ID<ElInput v-model.trim="payment.app" class="art-field" required pattern="wx[0-9a-f]{16}" maxlength="18" /></label>
        <label class="wide">渠道授权材料 SHA-256<ElInput v-model.trim="payment.evidence" class="art-field" required pattern="[0-9a-f]{64}" maxlength="64" /></label>
        <div class="ui-toolbar wide"><span>受控密钥别名：club-{{activeClub}}-v{{next}}</span>
          <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary">提交异人复核</ArtButton></div>
      </ArtForm>
    </ArtCard>
    <PaymentActivation :key="activeClub+'-'+latest" :club-id="activeClub" @refresh="read()"/>
    <div v-if="versions.items.length" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="历史收款版本"
        :show-add="false"
        :searchable="false"
        :loading="busy"
        @refresh="read()"
      />
      <ArtTable :data="versions.items" row-key="version" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
        <ElTableColumn label="版本" min-width="138">
          <template #default="{ row: v }">{{v.version}}</template>
        </ElTableColumn>
        <ElTableColumn label="状态" min-width="165">
          <template #default="{ row: v }">{{display(v.state)}}</template>
        </ElTableColumn>
        <ElTableColumn label="通道" min-width="138">
          <template #default="{ row: v }">{{display(v.channel)}}</template>
        </ElTableColumn>
        <ElTableColumn label="商户号" min-width="138">
          <template #default="{ row: v }">{{v.maskedReceiver??'未披露'}}</template>
        </ElTableColumn>
        <ElTableColumn label="渠道核验" min-width="138">
          <template #default="{ row: v }">{{v.verified?'已核验':'未核验'}}</template>
        </ElTableColumn>
      </ArtTable>
    </div>
  </template>
  <div v-if="closing?.items.length" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
    <ArtTableHeader
      v-model:table-size="tableSize"
      v-model:stripe="tableStripe"
      v-model:border="tableBorder"
      v-model:fullscreen="tableFullscreen"
      title="关店清偿列表"
      :show-add="false"
      :searchable="false"
      :loading="busy"
      @refresh="read()"
    />
    <ArtTable :data="closing.items" row-key="clubId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
      <ElTableColumn label="俱乐部" min-width="165">
        <template #default="{ row: r }">{{r.name}} · {{r.clubId}}</template>
      </ElTableColumn>
      <ElTableColumn label="申请" min-width="138">
        <template #default="{ row: r }">
          {{runoffQueueLabel(r.source,r.platformStatus)}} · {{timestamp(r.requestedAt)}}
          <small v-if="r.platformActor"><br/>平台经办 {{r.platformActor}} · {{timestamp(r.platformRequestedAt)}}</small>
        </template>
      </ElTableColumn>
      <ElTableColumn label="核查" min-width="138">
        <template #default="{ row: r }">{{timestamp(r.checkedAt)}}</template>
      </ElTableColumn>
      <ElTableColumn label="终审" min-width="138">
        <template #default="{ row: r }">
          <ArtButton v-if="!r.closedAt" class="ui-btn" @click="inspect(r.clubId,true)">进度与清偿</ArtButton>
          <span v-else>{{timestamp(r.closedAt)}}</span>
        </template>
      </ElTableColumn>
    </ArtTable>
  </div>
  <template v-if="mode==='a3.referrals'">
    <ArtForm class="ui-toolbar" @submit.prevent="page=1;read()">
      <label><ArtCheck><input v-model="pending" type="checkbox" /></ArtCheck> 仅待处理</label><span v-if="filterClub">门店 {{filterClub}}</span>
      <ArtButton native-type="submit" class="ui-btn">筛选</ArtButton><ArtButton v-if="filterClub" native-type="button" class="ui-btn" @click="navigate('a3.referrals')">全部门店</ArtButton>
    </ArtForm>
    <div v-if="inbox?.items.length" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="收款变更请求"
        :show-add="false"
        :searchable="false"
        :loading="busy"
        @refresh="read()"
      />
      <ArtTable :data="inbox.items" :row-key="(r: any) => r.clubId+':'+r.requestId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
        <ElTableColumn label="门店" min-width="165">
          <template #default="{ row: r }">{{r.clubId}}</template>
        </ElTableColumn>
        <ElTableColumn label="类别" min-width="138">
          <template #default="{ row: r }">{{display(r.category)}} · {{display(r.reasonCode)}}</template>
        </ElTableColumn>
        <ElTableColumn label="发起时间" min-width="165">
          <template #default="{ row: r }">{{timestamp(r.openedAt)}}</template>
        </ElTableColumn>
        <ElTableColumn label="处理结果" min-width="138">
          <template #default="{ row: r }">
            <div v-if="r.status==='OPEN'&&can('A3.write')" class="ui-toolbar">
              <ArtButton class="ui-btn" @click="receipt(r,'DECLINED')">驳回</ArtButton><ArtButton class="ui-btn" @click="receipt(r,'REFERRED')">受理</ArtButton>
            </div><span v-else>{{display(r.status)}} · {{timestamp(r.handledAt)}}</span>
          </template>
        </ElTableColumn>
      </ArtTable>
    </div>
  </template>
  <ElEmpty v-if="activeData&&!activeData.items.length" class="ui-empty" :image-size="82"><template #description>没有该条件下的记录。</template></ElEmpty>
  <div v-if="activeData" class="ui-toolbar"><ArtButton class="ui-btn" :disabled="busy||page===1" @click="read(-1)">上一页</ArtButton>
    <span>第 {{page}} 页</span><ArtButton class="ui-btn" :disabled="busy||!activeData.hasMore" @click="read(1)">下一页</ArtButton></div>
  <ArtDrawer v-model="inviteDrawerOpen" :title="'邀请码管理 · '+(inviteClub?.clubName??'')" size="500px">
    <div style="display:flex;gap:8px;margin-bottom:14px">
      <el-input v-model="inviteForm.inviteCode" placeholder="新邀请码（汉字/字母/数字）" maxlength="16" />
      <el-input v-model="inviteForm.channelLabel" placeholder="渠道标签" style="width:130px" maxlength="32" />
      <ArtButton type="primary" :loading="inviteSaving" @click="addInvite">新增</ArtButton>
    </div>
    <ArtTable :data="invites" border size="small">
      <el-table-column prop="inviteCode" label="邀请码" width="120" />
      <el-table-column prop="channelLabel" label="渠道" />
      <el-table-column prop="joinedCount" label="已绑定" width="70" align="center" />
      <el-table-column prop="status" label="状态" width="80" align="center" />
      <el-table-column label="操作" width="70" align="center">
        <template #default="{ row }">
          <ArtButton v-if="row.status==='ACTIVE'" link type="danger" size="small" @click="disableInvite(row.codeId)">停用</ArtButton>
        </template>
      </el-table-column>
    </ArtTable>
  </ArtDrawer>
  <ConfirmAction v-if="action" v-bind="action" @cancel="action=undefined" @saved="saved"/>
</section>
</template>
<style scoped>
.lc-form{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(17rem,100%),1fr));gap:1rem;margin:1rem 0}
.lc-form .wide{grid-column:1/-1}.lc-form .art-field{width:100%;margin-top:.35rem}
.ui-table td{overflow-wrap:anywhere}.ui-table small{font-variant-numeric:tabular-nums}
</style>
