<script setup lang="ts">
import ArtRequiredSelect from '../../ui/art/ArtRequiredSelect.vue'
import ArtFilePicker from '../../ui/art/ArtFilePicker.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElCheckbox } from 'element-plus/es/components/checkbox/index'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { computed, onMounted, ref, watch } from 'vue'
import { useMerchant } from '../../core/context'
import { ack, fileAck, label, positive, promotion } from './contracts'
import { centsText, useAction, usePanel } from './useM5'
import PanelFeedback from './PanelFeedback.vue'
import ActionFeedback from './ActionFeedback.vue'

const merchant=useMerchant()
const owner=computed(()=>!!merchant.session.value?.owner&&!merchant.session.value.official&&merchant.can('promo.manage'))
const dashboard=usePanel(signal=>merchant.api.get('/promoter/dashboard',{decode:promotion,signal}))
const action=useAction()
const tableSize=ref<'small'|'default'|'large'>('default')
const tableStripe=ref(true)
const tableBorder=ref(false)
const tableFullscreen=ref(false)
const codeInput=ref(''), codeMode=ref<'apply'|'bind'>('apply')
const source=ref(''), value=ref(''), kind=ref<'rebate'|'invoice'>('rebate'), acknowledged=ref(false)
const invoiceMediaId=ref<string|null>(null), doc=ref<File|null>(null)
const eligible=computed(()=>dashboard.data.value?.clubs.filter(c=>positive(c.payableCents))??[])
const selectedClub=computed(()=>eligible.value.find(item=>item.sourceClubId===source.value))
const period=ref('')
const statements=computed(()=>dashboard.data.value?.statements.filter(s=>!period.value||s.settleMonth===period.value)??[])
watch([source,value,kind,invoiceMediaId],()=>{acknowledged.value=false})
watch(source,()=>{invoiceMediaId.value=null;doc.value=null;value.value=''})
const todayRequest=ref<string|null>(null)
const canUpload=computed(()=>owner.value&&merchant.can('orders.read'))
async function refresh(){todayRequest.value=null;acknowledged.value=false;await dashboard.load();if(dashboard.data.value)codeMode.value='bind'}
onMounted(refresh)
function enterCode(){
  if(!action.beforeSubmit(owner.value))return
  const code=codeInput.value.normalize('NFKC').trim().replace(/^\/s\//,'')
  if(!/^[\p{Script=Han}A-Za-z0-9]{2,16}$/u.test(code))return action.reject('推广码须为 2–16 个汉字、字母或数字。')
  const apply=codeMode.value==='apply'
  action.submit('POST',apply?'/promoter/apply':'/promoter/bind',{decode:ack,body:{code}},()=>{
    codeInput.value='';refresh()
  },apply?'推广申请已提交，等待平台认证。':'已绑定推广归属。')
}
function chooseFile(e:Event){
  const input=e.target as HTMLInputElement, value=input.files?.item(0)??null
  invoiceMediaId.value=null;doc.value=null
  if(!value)return
  if(!['image/png','image/jpeg'].includes(value.type)||value.size<1||value.size>2*1024*1024){
    input.value='';return action.reject('请选不超过 2 MiB 的 PNG 或 JPEG 凭证。')
  }
  doc.value=value
}
function upload(){
  if(!doc.value||!action.beforeSubmit(canUpload.value))return
  const body=new FormData();body.append('file',doc.value)
  action.submit('POST','/media',{query:{scope:'EVIDENCE'},decode:fileAck,body},
    receipt=>{invoiceMediaId.value=receipt.mediaId;doc.value=null},'私有凭证已附加，尚未提交申请。')
}
function requestFunds(){
  if(!action.beforeSubmit(owner.value)||!acknowledged.value)return
  const club=eligible.value.find(row=>row.sourceClubId===source.value)
  const amountCents=positive(value.value)
  if(!club||!amountCents||BigInt(amountCents)>BigInt(club.payableCents))return action.reject('申请金额不得超过可申请余额。')
  const rebate=kind.value==='rebate'
  if(!rebate&&(!invoiceMediaId.value||!canUpload.value))return action.reject('请先附加本店私有发票凭证。')
  const body={sourceClubId:club.sourceClubId,amountCents,acknowledged:true,invoiceMediaId:rebate?null:invoiceMediaId.value}
  action.submit('POST',rebate?'/promoter/convert-to-rebate':'/promoter/surplus-cashout',{decode:ack,body},()=>{
    acknowledged.value=false;source.value='';value.value='';invoiceMediaId.value=null;doc.value=null;refresh()
  },'申请已提交，待平台处理。')
}
function postRebate(){
  if(!action.beforeSubmit(owner.value))return
  const row=dashboard.data.value?.requests.find(r=>r.requestId===todayRequest.value)
  if(!row||row.kind!=='REBATE'||row.state!=='REVIEWED')return
  action.submit('POST',`/promoter/requests/${row.requestId}/post-rebate`,{decode:ack},()=>{
    todayRequest.value=null;refresh()
  },'已按平台复核结果记入商业折扣抵扣金。')
}
</script>
<template>
  <section class="ui-page">
    <header class="art-card-header ui-page-head"><h1>门店推广</h1><ArtButton class="ui-btn" @click="refresh">刷新</ArtButton></header>
    <ActionFeedback v-bind="{error:action.error.value,note:action.note.value,canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
    <ArtEmpty v-if="dashboard.code.value===40400">此账号暂无可见的已激活推广档案。已提交的申请由平台认证。</ArtEmpty>
    <PanelFeedback v-else :state="dashboard.state.value" :error="dashboard.error.value" @reload="refresh"/>
    <ArtForm v-if="owner" class="art-card ui-panel ui-toolbar" @submit.prevent="enterCode">
      <label>推广方式 <ElSelect v-model="codeMode" class="art-select" :empty-values="[null,undefined]">
        <ElOption v-if="!dashboard.data.value" value="apply" label="申请本店推广码"/><ElOption value="bind" label="绑定推广归属"/>
      </ElSelect></label>
      <label>推广码 <ElInput v-model.trim="codeInput" class="art-input" maxlength="32" required/></label>
      <ArtButton native-type="submit" class="ui-btn" :disabled="!action.beforeSubmit(owner)||(codeMode==='apply'&&!!dashboard.data.value)" :loading="action.busy.value">提交</ArtButton>
    </ArtForm>
    <template v-if="dashboard.data.value">
      <article class="art-card ui-panel">
        <h2>{{dashboard.data.value.levelName}}</h2>
        <p>推广码 <strong>{{dashboard.data.value.code}}</strong> · {{dashboard.data.value.shareBps}} bps · {{dashboard.data.value.lifetime?'终身归属':'按绑定期限'}}</p>
      </article>
      <article class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="一级推广归属"
          :loading="dashboard.state.value==='loading'"
          @refresh="refresh"
        />
        <div v-if="dashboard.data.value.clubs.length" class="ui-table-wrap"><ArtTable :data="dashboard.data.value.clubs" row-key="sourceClubId" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
            { prop:'name', label:'归属门店', minWidth:164 },
            { prop:'lifetime', label:'有效期', minWidth:96 },
            { prop:'earnedCents', label:'累计净额', minWidth:96, align:'right' },
            { prop:'monthCents', label:'本月', minWidth:96, align:'right' },
            { prop:'heldCents', label:'待审', minWidth:96, align:'right' },
            { prop:'settledCents', label:'已结', minWidth:96, align:'right' },
            { prop:'frozenCents', label:'冻结', minWidth:96, align:'right' },
            { prop:'recoveryCents', label:'追偿', minWidth:96, align:'right' },
            { prop:'payableCents', label:'可申请', minWidth:96, align:'right' },
          ]">
            <template #name="{ row:c }">{{c.name}}</template>
            <template #lifetime="{ row:c }">{{c.lifetime?'终身':c.expiresAt??'—'}}</template>
            <template #earnedCents="{ row:c }">{{centsText(c.earnedCents)}}</template>
            <template #monthCents="{ row:c }">{{centsText(c.monthCents)}}</template>
            <template #heldCents="{ row:c }">{{centsText(c.heldCents)}}</template>
            <template #settledCents="{ row:c }">{{centsText(c.settledCents)}}</template>
            <template #frozenCents="{ row:c }">{{centsText(c.frozenCents)}}</template>
            <template #recoveryCents="{ row:c }">{{centsText(c.recoveryCents)}}</template>
            <template #payableCents="{ row:c }">{{centsText(c.payableCents)}}</template>
          </ArtTable></div><ArtEmpty v-else>暂无已归属门店</ArtEmpty>
      </article>
      <article class="art-card ui-panel">
        <div class="ui-toolbar"><h2>推广月结</h2>
          <ElSelect v-model="period" class="art-select" aria-label="推广账期" :empty-values="[null,undefined]"><ElOption value="" label="全部账期"/>
            <ElOption v-for="p in new Set(dashboard.data.value.statements.map(s=>s.settleMonth))" :key="p" :value="p" :label="p"/>
          </ElSelect>
        </div>
        <div v-if="statements.length" class="ui-table-wrap"><ArtTable :data="statements" :row-key="s => s.sourceClubId+s.settleMonth" :columns="[
            { prop:'settleMonth', label:'账期', minWidth:96 },
            { prop:'name', label:'门店', minWidth:164 },
            { prop:'earnedCents', label:'佣金', minWidth:96, align:'right' },
            { prop:'refundCents', label:'退单扣减', minWidth:96, align:'right' },
            { prop:'penaltyCents', label:'违规扣罚', minWidth:96, align:'right' },
            { prop:'releaseCents', label:'释放', minWidth:96, align:'right' },
            { prop:'netCents', label:'净额', minWidth:96, align:'right' },
          ]">
            <template #settleMonth="{ row:s }">{{s.settleMonth}}</template>
            <template #name="{ row:s }">{{s.name}}</template>
            <template #earnedCents="{ row:s }">{{centsText(s.earnedCents)}}</template>
            <template #refundCents="{ row:s }">{{centsText(s.refundCents)}}</template>
            <template #penaltyCents="{ row:s }">{{centsText(s.penaltyCents)}}</template>
            <template #releaseCents="{ row:s }">{{centsText(s.releaseCents)}}</template>
            <template #netCents="{ row:s }">{{centsText(s.netCents)}}</template>
          </ArtTable></div><ArtEmpty v-else>暂无已封存账期</ArtEmpty>
      </article>
      <ArtForm v-if="owner&&eligible.length" class="art-card ui-panel" @submit.prevent="requestFunds">
        <h2>提交推广结算申请</h2>
        <div class="ui-toolbar">
          <ArtRequiredSelect v-model="source" :disabled="action.busy.value||action.canRetry.value" label="来源门店" placeholder="请选择"
            :options="eligible.map(c=>({value:c.sourceClubId,label:c.name+' · '+centsText(c.payableCents)}))"/>
          <label>申请金额（分） <ElInput v-model.trim="value" class="art-input" inputmode="numeric" maxlength="19" required/></label>
          <ArtButton type="primary" link v-if="selectedClub" class="ui-btn ui-btn--link" @click="value=selectedClub.payableCents">填入全部可申请金额</ArtButton>
          <label>用途 <ElSelect v-model="kind" class="art-select" :empty-values="[null,undefined]"><ElOption value="rebate" label="转商业折扣抵扣金"/><ElOption v-if="canUpload" value="invoice" label="企业凭票申请"/></ElSelect></label>
        </div>
        <p v-if="selectedClub && positive(value)" class="ui-caption">
          {{ selectedClub.name }} · 申请 {{ centsText(value) }} / 可申请 {{ centsText(selectedClub.payableCents) }}
        </p>
        <div v-if="kind==='invoice'" :key="source" class="ui-toolbar">
          <ArtFilePicker label="选择发票凭证" :file="doc" @change="chooseFile"/>
          <ArtButton class="ui-btn" :disabled="!doc||!action.beforeSubmit(canUpload)" @click="upload" :loading="action.busy.value">附加凭证</ArtButton>
          <span v-if="invoiceMediaId" class="ui-status">已附加凭证</span>
        </div>
        <ElCheckbox v-model="acknowledged">已核对来源与申请金额，由平台审核</ElCheckbox>
        <ArtButton native-type="submit" class="ui-btn" :disabled="!acknowledged||!action.beforeSubmit(owner)" :loading="action.busy.value">提交审核</ArtButton>
      </ArtForm>
      <article class="art-card ui-panel">
        <h2>申请记录</h2>
        <div v-if="dashboard.data.value.requests.length" class="ui-table-wrap"><ArtTable :data="dashboard.data.value.requests" row-key="requestId" :columns="[
            { prop:'requestId', label:'申请', minWidth:96 },
            { prop:'settleMonth', label:'账期', minWidth:96 },
            { prop:'kind', label:'方式', minWidth:96 },
            { prop:'amountCents', label:'金额', minWidth:96, align:'right' },
            { prop:'taxCents', label:'税额', minWidth:96, align:'right' },
            { prop:'state', label:'状态', minWidth:96 },
            { prop:'actions', label:'操作', minWidth:204 },
          ]">
            <template #requestId="{ row:r }">{{r.requestId}}</template>
            <template #settleMonth="{ row:r }">{{r.settleMonth??'—'}}</template>
            <template #kind="{ row:r }">{{label(r.kind)}}</template>
            <template #amountCents="{ row:r }">{{centsText(r.amountCents)}}</template>
            <template #taxCents="{ row:r }">{{centsText(r.taxCents)}}</template>
            <template #state="{ row:r }">{{label(r.state)}}</template>
            <template #actions="{ row:r }">
              <template v-if="owner&&r.kind==='REBATE'&&r.state==='REVIEWED'">
              <ArtButton v-if="todayRequest!==r.requestId" class="ui-btn" @click="todayRequest=r.requestId">转入抵扣金</ArtButton>
              <ArtButton v-else class="ui-btn" :disabled="!action.beforeSubmit(owner)" @click="postRebate">确认转入 {{centsText(r.amountCents)}}</ArtButton>
              </template><span v-else>—</span>
            </template>
          </ArtTable></div><ArtEmpty v-else>暂无结算申请</ArtEmpty>
      </article>
    </template>
  </section>
</template>
