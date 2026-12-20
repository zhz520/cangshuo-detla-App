<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import {ref,onMounted} from 'vue'
import {adminId} from '../../core/decimal.ts'
import {obj} from './contracts.ts'
import {useDesk} from './useDesk.ts'
import ConfirmAction from './ConfirmAction.vue'

const {write,error,notice,busy,confirm,prepare,read,load,commit}=useDesk('A11')
const reasons:Record<string,string>={
  openOrder:'订单未完成',teamWork:'协作未结束',pendingPayment:'付款待确认',pendingFinance:'财务事项未核销',
  pendingRefund:'退款未决',complaint:'存在争议',demoOrder:'体验单未完结',wallet:'钱包未清',playerFunds:'达人收益未清',
  deposit:'保证金未清',withdrawal:'提现未完结',recovery:'待追缴',serving:'履约中',playerRole:'达人身份未退出',
  staffRole:'员工身份未退出',ownerRole:'商家主体待交接',promoter:'推广员账务或身份待处理',consentChanged:'用户同意或账号状态已变化',
  historicalClaims:'历史交易权益需保护',identityArchive:'身份档案需保留',pendingVoice:'语音审核中',activeAttribution:'客服归属锁定中',
  delivering:'正在推送',withdrawalProof:'提现凭证需复查',relatedBusiness:'存在关联业务或受保护数据',sharedMedia:'媒体被引用',
  retainedMedia:'存在待核验媒体',inactive:'账号已停用',approvalChanged:'审批人权限版本已变，需重新申请',
}
function queue(v:unknown){
  if(!Array.isArray(v)||v.length>50)throw new TypeError()
  return v.map(row=>{
    const r=obj(row)
    if(typeof r.requestedAt!=='string'||typeof r.reviewAfter!=='string'||!['PENDING','CLEARED'].includes(String(r.state)))throw new TypeError()
    return {id:adminId(r.requestId),created:r.requestedAt,after:r.reviewAfter,cleared:r.state==='CLEARED'}
  })
}
function check(v:unknown){
  const x=obj(v)
  if(typeof x.mature!=='boolean'||typeof x.cleared!=='boolean'||typeof x.snapshot!=='string'||!/^[0-9a-f]{64}$/.test(x.snapshot)||
     !Array.isArray(x.blockers)||x.blockers.some(y=>typeof y!=='string'))throw new TypeError()
  return {id:adminId(x.requestId),mature:x.mature,cleared:x.cleared,snapshot:x.snapshot,
    blockers:x.blockers.map((y:string)=>reasons[y]??'其他受保护事项')}
}
const cursor=ref('0'),rows=ref<ReturnType<typeof queue>>([]),detail=ref<ReturnType<typeof check>>(),typed=ref('')
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
function refresh(after=cursor.value){
  detail.value=undefined;typed.value=''
  return load(()=>read('/ops/publishing/closures',queue,{after}),data=>{cursor.value=after;rows.value=data})
}
onMounted(()=>refresh())
function inspect(requestId:string){
  typed.value='';detail.value=undefined;notice.value=''
  return load(()=>read('/ops/publishing/precheck',check,{requestId}),v=>{
    if(v.id!==requestId)throw new TypeError()
    detail.value=v
  })
}
function decide(action:'APPROVE'|'REJECT'|'EXECUTE'){
  const d=detail.value
  if(!d||!d.mature||action!=='REJECT'&&d.blockers.length)return
  if(action==='EXECUTE'&&(!d.cleared||typed.value!==d.id))return
  prepare('/ops/publishing/closures',{requestId:d.id,snapshot:d.snapshot,action,confirmRequest:action==='EXECUTE'?typed.value:null},
    '工单 '+d.id+' · '+({APPROVE:'通过清账审核。尚不注销账号，用户仍可撤回。',REJECT:'驳回本次申请，保留账号。',EXECUTE:'永久注销，撤销所有会话并清除个人资料。操作不可撤销，受保护账务和审计不删除。'})[action])
}
</script>
<template>
  <main class="ui-page">
    <header class="ui-page-head">
      <div><h1>账号注销审批</h1><p>按用户本人提交的申请逐单审核。冷静期结束后才可决策。</p></div>
      <ArtButton class="ui-btn" :disabled="busy" @click="refresh()">刷新</ArtButton>
    </header>
    <ArtLoading v-if="busy" />
    <p v-if="error" class="ui-error" role="alert">{{error}}</p><p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <ArtCard as="section" v-if="detail" class="ui-panel">
      <h2>清账预检 · {{detail.id}}</h2>
      <p>{{!detail.mature?'仍在冷静期':detail.cleared?'审批已通过，未执行注销':'等待审批'}}</p>
      <p v-if="detail.blockers.length" class="ui-error">{{detail.blockers.join('、')}}</p>
      <p v-else>本次预检未发现阻断项。提交时会再次核验全部俱乐部中的关联业务与同意记录。</p>
      <div v-if="detail.mature&&write" class="ui-toolbar">
        <ArtButton class="ui-btn" :disabled="busy" @click="decide('REJECT')">驳回</ArtButton>
        <ArtButton type="primary" v-if="!detail.cleared" class="ui-btn ui-btn--primary" :disabled="busy||!!detail.blockers.length" @click="decide('APPROVE')">通过清账审核</ArtButton>
        <template v-else-if="!detail.blockers.length">
          <ElInput v-model.trim="typed" class="art-field" placeholder="输入完整工单号" aria-label="确认注销工单号" maxlength="19" autocomplete="off" />
          <ArtButton type="danger" plain class="ui-btn ui-btn--danger" :disabled="busy||typed!==detail.id" @click="decide('EXECUTE')">执行永久注销</ArtButton>
        </template>
      </div>
    </ArtCard>
    <ArtCard as="section" class="ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="待办工单"
        :show-add="false"
        :searchable="false"
        :loading="busy"
        @refresh="refresh()"
      />
      <div v-if="rows.length" class="ui-table-wrap">
        <ArtTable :data="rows" row-key="id" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
          <ElTableColumn label="工单号" min-width="138">
            <template #default="{ row }">{{row.id}}</template>
          </ElTableColumn>
          <ElTableColumn label="申请时间（UTC）" min-width="165">
            <template #default="{ row }">{{row.created.slice(0,16).replace('T',' ')}}</template>
          </ElTableColumn>
          <ElTableColumn label="可审核时间（UTC）" min-width="165">
            <template #default="{ row }">{{row.after.slice(0,16).replace('T',' ')}}</template>
          </ElTableColumn>
          <ElTableColumn label="进度" min-width="138">
            <template #default="{ row }">{{row.cleared?'待执行':'待审核'}}</template>
          </ElTableColumn>
          <ElTableColumn label="操作" min-width="250">
            <template #default="{ row }"><ArtButton class="ui-btn" :disabled="busy" @click="inspect(row.id)">清账预检</ArtButton></template>
          </ElTableColumn>
        </ArtTable>
      </div>
      <ElEmpty v-else-if="!busy" class="ui-empty" :image-size="82"><template #description>当前没有待办工单</template></ElEmpty>
      <div class="ui-toolbar">
        <ArtButton v-if="cursor!=='0'" class="ui-btn" :disabled="busy" @click="refresh('0')">首页</ArtButton>
        <ArtButton v-if="rows.length===50" class="ui-btn" :disabled="busy" @click="refresh(rows.at(-1)?.id)">下一页</ArtButton>
      </div>
    </ArtCard>
    <ConfirmAction v-if="confirm" :label="confirm.label" @cancel="confirm=null" @confirm="commit($event,refresh)"/>
  </main>
</template>
<style scoped>
.ui-toolbar{margin-top:16px}.ui-panel p+p{margin-top:10px}
</style>
