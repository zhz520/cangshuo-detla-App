<script setup lang="ts">
import ArtDateField from '../../ui/art/ArtDateField.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElCheckbox } from 'element-plus/es/components/checkbox/index'
import { ElTabs, ElTabPane } from 'element-plus/es/components/tabs/index'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import ArtSearchBar from '../../ui/art/ArtSearchBar.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { computed, onMounted, ref } from 'vue'
import { useMerchant } from '../../core/context'
import { canInspectStore } from '../../core/storeSignals.ts'
import { ack, finance, changes, health, invoices, recovery, label, positive } from './contracts'
import { centsText, timeText, useAction, usePanel } from './useM5'
import PanelFeedback from './PanelFeedback.vue'
import ActionFeedback from './ActionFeedback.vue'

const {api,can,session}=useMerchant()
const canOwner=computed(()=>!!session.value?.owner && !session.value.official && can('finance.read'))
const canObserve=computed(()=>can('finance.read') && canInspectStore(session.value))
const f=usePanel(signal=>api.get('/finance',{decode:finance,signal}))
const cPage=ref(1),iPage=ref(1),rPage=ref(1)
const c=usePanel(signal=>api.get('/payment-change-requests',{decode:changes,query:{page:cPage.value},signal}))
const i=usePanel(signal=>api.get('/web/invoices',{decode:invoices,query:{page:iPage.value},signal}))
const player=ref(''),filter=ref<string|undefined>()
const r=usePanel(signal=>api.get('/finance/recovery',{decode:recovery,query:{page:rPage.value,playerId:filter.value},signal}))
const h=usePanel(signal=>api.get('/web/payment-health',{decode:health,signal}))
const action=useAction()
const ledgerKind=ref(''),splitState=ref(''),orderId=ref('')
const entries=computed(()=>f.data.value?.ledger.filter(l=>!ledgerKind.value || l.kind===ledgerKind.value)??[])
const shares=computed(()=>f.data.value?.splits.filter(s=>
  (!splitState.value || s.status===splitState.value) && s.orderId.includes(orderId.value.trim()))??[])
const tab=ref<'ledger'|'changes'|'recovery'|'invoices'>('ledger')
const tableSize=ref<'small'|'default'|'large'>('default')
const tableStripe=ref(true)
const tableBorder=ref(false)
const tableFullscreen=ref(false)
const kind=ref<'SUBJECT'|'SETTLEMENT'|'AUTHORIZATION'>('AUTHORIZATION')
const suspension=ref(false), period=ref('')
function refresh(){
  if(tab.value==='ledger'){void f.load(); if(canObserve.value)void h.load()}
  if(tab.value==='changes'&&canOwner.value)void c.load()
  if(tab.value==='invoices')void i.load()
  if(tab.value==='recovery')void r.load()
}
onMounted(refresh)
function openChange(){
  if(!action.beforeSubmit(canOwner.value))return
  const category=kind.value
  const reasonCode=category==='SUBJECT'?'REGISTRATION_CHANGED':category==='SETTLEMENT'?'BANK_CHANGED':
    suspension.value?'SUSPENDED':'GRANT_EXPIRING'
  action.submit('POST','/payment-change-requests',{decode:ack,body:{category,reasonCode}},
    ()=>{cPage.value=1;void c.load()},'已提交变更工单；收款配置未改变。')
}
function applyInvoice(){
  if(!action.beforeSubmit(canOwner.value))return
  const current=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit'}).format(new Date())
  if(!/^20[0-9]{2}-(0[1-9]|1[0-2])$/.test(period.value)||period.value>=current)
    return action.reject('请选择已结束的上海自然月。')
  action.submit('POST','/web/invoices',{decode:ack,body:{period:period.value}},
    ()=>{iPage.value=1;void i.load()},'已提交，等待平台审核；尚未开票。')
}
function search(){
  if(player.value&&!positive(player.value))return action.reject('达人 ID 必须是正整数。')
  filter.value=player.value||undefined;rPage.value=1;void r.load()
}
</script>
<template>
  <section class="ui-page">
    <header class="art-card-header ui-page-head"><h1>收款与账务</h1><ArtButton class="ui-btn" @click="refresh">刷新</ArtButton></header>
    <ElTabs :model-value="tab" @tab-change="(name) => { tab = name as 'ledger'|'changes'|'recovery'|'invoices'; refresh() }">
      <ElTabPane name="ledger" label="抵扣金与分账" />
      <ElTabPane v-if="canOwner" name="changes" label="支付变更工单" />
      <ElTabPane name="recovery" label="达人追偿" />
      <ElTabPane v-if="session?.official===false" name="invoices" label="月度开票" />
    </ElTabs>
    <ActionFeedback v-bind="{error:action.error.value,note:action.note.value,canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
    <template v-if="tab==='ledger'">
      <article class="art-card ui-panel">
        <h2>微信分账授权</h2>
        <ArtLoading v-if="canObserve&&h.state.value==='loading'"/>
        <template v-else-if="canObserve&&h.data.value?.status==='LOCAL_OBSERVED'">
          <p class="ui-status">仅有测试记录，尚未确认正式授权</p>
          <p>分账上限 {{h.data.value.maxSharingBps}} bps · {{timeText(h.data.value.observedAt)}}</p>
        </template>
        <p v-else class="ui-status">未核验 · 不代表当前可收款</p>
      </article>
      <PanelFeedback :state="f.state.value" :error="f.error.value" @reload="f.load"/>
      <template v-if="f.data.value">
        <div class="ui-grid">
          <article class="art-card ui-panel"><h2>可用抵扣金</h2><strong>{{centsText(f.data.value.account.availableCents)}}</strong></article>
          <article class="art-card ui-panel"><h2>预留抵扣金</h2><strong>{{centsText(f.data.value.account.reservedCents)}}</strong></article>
        </div>
        <article class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
          <ArtTableHeader
            v-model:table-size="tableSize"
            v-model:stripe="tableStripe"
            v-model:border="tableBorder"
            v-model:fullscreen="tableFullscreen"
            title="抵扣金流水（最近 100 条）"
            :loading="f.state.value==='loading'"
            @refresh="f.load"
          >
            <template #left>
              <ElSelect class="art-select" style="width:150px" v-model="ledgerKind" aria-label="流水类型" :empty-values="[null,undefined]"><ElOption value="" label="全部类型"/>
                <ElOption v-for="k in new Set(f.data.value.ledger.map(row=>row.kind))" :key="k" :value="k" :label="label(k)"/></ElSelect>
            </template>
          </ArtTableHeader>
          <div v-if="entries.length" class="ui-table-wrap"><ArtTable :data="entries" row-key="seq" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
              { prop:'seq', label:'流水序号', minWidth:96 },
              { prop:'kind', label:'类型', minWidth:96 },
              { prop:'deltaCents', label:'可用变动', minWidth:96, align:'right' },
              { prop:'balanceCents', label:'变动后', minWidth:96, align:'right' },
              { prop:'heldCents', label:'预留变动', minWidth:96, align:'right' },
              { prop:'createdAt', label:'发生时间', minWidth:164 },
            ]">
              <template #seq="{ row:row }">{{row.seq}}</template>
              <template #kind="{ row:row }">{{label(row.kind)}}</template>
              <template #deltaCents="{ row:row }">{{centsText(row.deltaCents)}}</template>
              <template #balanceCents="{ row:row }">{{centsText(row.balanceCents)}}</template>
              <template #heldCents="{ row:row }">{{centsText(row.heldCents)}}</template>
              <template #createdAt="{ row:row }">{{timeText(row.createdAt)}}</template>
            </ArtTable></div><ArtEmpty v-else>{{ f.data.value.ledger.length?'没有符合筛选条件的流水':'暂无抵扣金流水' }}</ArtEmpty>
        </article>
        <article class="art-card ui-panel">
          <div class="ui-toolbar"><h2>分账记录（最近 100 条）</h2>
            <ElInput v-model="orderId" class="art-input" type="search" clearable placeholder="订单 ID" inputmode="numeric" maxlength="19" autocomplete="off" aria-label="搜索分账订单"/>
            <ElSelect class="art-select" v-model="splitState" aria-label="分账状态" :empty-values="[null,undefined]"><ElOption value="" label="全部状态"/>
              <ElOption v-for="s in new Set(f.data.value.splits.map(row=>row.status))" :key="s" :value="s" :label="label(s)"/></ElSelect>
          </div>
          <div v-if="shares.length" class="ui-table-wrap"><ArtTable :data="shares" row-key="orderId" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
              { prop:'orderId', label:'订单', minWidth:96 },
              { prop:'maskedMerchant', label:'收款主体', minWidth:96 },
              { prop:'status', label:'状态', minWidth:96 },
              { prop:'paidCents', label:'分账', minWidth:96, align:'right' },
              { prop:'rebateCents', label:'抵扣', minWidth:96, align:'right' },
              { prop:'returnedCents', label:'退分账', minWidth:96, align:'right' },
              { prop:'restoredCents', label:'退回抵扣', minWidth:96, align:'right' },
            ]">
              <template #orderId="{ row:row }">{{row.orderId}}</template>
              <template #maskedMerchant="{ row:row }">{{row.maskedMerchant??'—'}}</template>
              <template #status="{ row:row }">{{label(row.status)}}</template>
              <template #paidCents="{ row:row }">{{centsText(row.paidCents)}}</template>
              <template #rebateCents="{ row:row }">{{centsText(row.rebateCents)}}</template>
              <template #returnedCents="{ row:row }">{{centsText(row.returnedCents)}}</template>
              <template #restoredCents="{ row:row }">{{centsText(row.restoredCents)}}</template>
            </ArtTable></div><ArtEmpty v-else>{{ f.data.value.splits.length?'没有符合筛选条件的分账':'暂无分账记录' }}</ArtEmpty>
        </article>
      </template>
    </template>
    <template v-if="tab==='changes'&&canOwner">
      <ArtForm class="art-card ui-panel ui-toolbar" @submit.prevent="openChange">
        <label>变更类型 <ElSelect v-model="kind" class="art-select" :empty-values="[null,undefined]">
          <ElOption value="AUTHORIZATION" label="分账授权"/><ElOption value="SUBJECT" label="主体资料"/><ElOption value="SETTLEMENT" label="结算资料"/>
        </ElSelect></label>
        <ElCheckbox v-if="kind==='AUTHORIZATION'" v-model="suspension">授权已停用</ElCheckbox>
        <ArtButton native-type="submit" class="ui-btn" :disabled="!action.beforeSubmit(canOwner)" :loading="action.busy.value">提交平台</ArtButton>
      </ArtForm>
      <PanelFeedback :state="c.state.value" :error="c.error.value" @reload="c.load"/>
      <article v-if="c.data.value" class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="工单记录"
          :loading="c.state.value==='loading'"
          @refresh="c.load"
        />
        <div v-if="c.data.value.items.length" class="ui-table-wrap"><ArtTable :data="c.data.value.items" row-key="requestId" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
            { prop:'requestId', label:'工单', minWidth:96 },
            { prop:'category', label:'类型', minWidth:96 },
            { prop:'reasonCode', label:'原因', minWidth:96 },
            { prop:'status', label:'状态', minWidth:96 },
            { prop:'openedAt', label:'提出时间', minWidth:164 },
            { prop:'handledAt', label:'平台受理', minWidth:164 },
          ]">
            <template #requestId="{ row:row }">{{row.requestId}}</template>
            <template #category="{ row:row }">{{label(row.category)}}</template>
            <template #reasonCode="{ row:row }">{{label(row.reasonCode)}}</template>
            <template #status="{ row:row }">{{label(row.status)}}</template>
            <template #openedAt="{ row:row }">{{timeText(row.openedAt)}}</template>
            <template #handledAt="{ row:row }">{{timeText(row.handledAt)}}</template>
          </ArtTable></div><ArtEmpty v-else>此页无工单</ArtEmpty>
        <div class="ui-toolbar"><ArtButton class="ui-btn" :disabled="cPage===1" @click="cPage--;c.load()">上一页</ArtButton>
          <span>第 {{cPage}} 页</span><ArtButton class="ui-btn" :disabled="!c.data.value.hasMore" @click="cPage++;c.load()">下一页</ArtButton></div>
      </article>
    </template>
    <template v-if="tab==='recovery'">
      <ArtSearchBar class="ui-toolbar" @submit.prevent="search">
        <label>达人 ID <ElInput class="art-input" v-model.trim="player" inputmode="numeric" maxlength="19"/></label><ArtButton native-type="submit" class="ui-btn">查询</ArtButton>
      </ArtSearchBar>
      <PanelFeedback :state="r.state.value" :error="r.error.value" @reload="r.load"/>
      <article v-if="r.data.value" class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="追偿账本"
          :loading="r.state.value==='loading'"
          @refresh="r.load"
        />
        <div v-if="r.data.value.items.length" class="ui-table-wrap"><ArtTable :data="r.data.value.items" row-key="postingId" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
            { prop:'postingId', label:'流水', minWidth:96 },
            { prop:'orderId', label:'订单', minWidth:96 },
            { prop:'name', label:'达人', minWidth:164 },
            { prop:'chargedCents', label:'计入追偿', minWidth:96, align:'right' },
            { prop:'recoveredCents', label:'实追', minWidth:96, align:'right' },
            { prop:'currentDueCents', label:'当前待追', minWidth:96, align:'right' },
            { prop:'postedAt', label:'发生时间', minWidth:164 },
          ]">
            <template #postingId="{ row:row }">{{row.postingId}}</template>
            <template #orderId="{ row:row }">{{row.orderId}}</template>
            <template #name="{ row:row }">{{row.name}}</template>
            <template #chargedCents="{ row:row }">{{centsText(row.chargedCents)}}</template>
            <template #recoveredCents="{ row:row }">{{centsText(row.recoveredCents)}}</template>
            <template #currentDueCents="{ row:row }">{{centsText(row.currentDueCents)}}</template>
            <template #postedAt="{ row:row }">{{timeText(row.postedAt)}}</template>
          </ArtTable></div><ArtEmpty v-else>此页无追偿流水</ArtEmpty>
        <div class="ui-toolbar"><ArtButton class="ui-btn" :disabled="rPage===1" @click="rPage--;r.load()">上一页</ArtButton>
          <span>第 {{rPage}} 页</span><ArtButton class="ui-btn" :disabled="!r.data.value.hasMore" @click="rPage++;r.load()">下一页</ArtButton></div>
      </article>
    </template>
    <template v-if="tab==='invoices'&&session?.official===false">
      <ArtForm v-if="canOwner&&i.state.value==='ready'" class="art-card ui-panel ui-toolbar" @submit.prevent="applyInvoice">
        <ArtDateField label="开票月份（北京时间）" v-model="period" type="month" required/>
        <ArtButton native-type="submit" class="ui-btn" :disabled="!action.beforeSubmit(canOwner)" :loading="action.busy.value">申请开票</ArtButton>
      </ArtForm>
      <PanelFeedback :state="i.state.value" :error="i.error.value" @reload="i.load"/>
      <article v-if="i.data.value" class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="月度申请"
          :loading="i.state.value==='loading'"
          @refresh="i.load"
        />
        <div v-if="i.data.value.items.length" class="ui-table-wrap"><ArtTable :data="i.data.value.items" row-key="requestId" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
            { prop:'requestId', label:'编号', minWidth:96 },
            { prop:'period', label:'账期', minWidth:96 },
            { prop:'grossCents', label:'总计', minWidth:96, align:'right' },
            { prop:'discountCents', label:'折扣', minWidth:96, align:'right' },
            { prop:'amountCents', label:'净开票额', minWidth:96, align:'right' },
            { prop:'state', label:'状态', minWidth:96 },
          ]">
            <template #requestId="{ row:row }">{{row.requestId}}</template>
            <template #period="{ row:row }">{{row.period}}</template>
            <template #grossCents="{ row:row }">{{centsText(row.grossCents)}}</template>
            <template #discountCents="{ row:row }">{{centsText(row.discountCents)}}</template>
            <template #amountCents="{ row:row }">{{centsText(row.amountCents)}}</template>
            <template #state="{ row:row }">{{label(row.state)}}</template>
          </ArtTable></div><ArtEmpty v-else>此页无开票申请</ArtEmpty>
        <div class="ui-toolbar"><ArtButton class="ui-btn" :disabled="iPage===1" @click="iPage--;i.load()">上一页</ArtButton>
          <span>第 {{iPage}} 页</span><ArtButton class="ui-btn" :disabled="!i.data.value.hasMore" @click="iPage++;i.load()">下一页</ArtButton></div>
      </article>
    </template>
  </section>
</template>
