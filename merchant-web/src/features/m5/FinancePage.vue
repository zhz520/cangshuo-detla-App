<script setup lang="ts">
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
    <header class="ui-page-head"><h1>收款与账务</h1><button class="ui-btn" type="button" @click="refresh">刷新</button></header>
    <nav class="ui-toolbar" aria-label="财务视图">
      <button class="ui-btn" type="button" :aria-pressed="tab==='ledger'" @click="tab='ledger';refresh()">抵扣金与分账</button>
      <button v-if="canOwner" class="ui-btn" type="button" :aria-pressed="tab==='changes'" @click="tab='changes';refresh()">支付变更工单</button>
      <button class="ui-btn" type="button" :aria-pressed="tab==='recovery'" @click="tab='recovery';refresh()">达人追偿</button>
      <button v-if="session?.official===false" class="ui-btn" type="button" :aria-pressed="tab==='invoices'" @click="tab='invoices';refresh()">月度开票</button>
    </nav>
    <ActionFeedback v-bind="{error:action.error.value,note:action.note.value,canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
    <template v-if="tab==='ledger'">
      <article class="ui-panel">
        <h2>微信分账授权</h2>
        <p v-if="canObserve&&h.state.value==='loading'" role="status">正在核验本地观测</p>
        <template v-else-if="canObserve&&h.data.value?.status==='LOCAL_OBSERVED'">
          <p class="ui-status">本地已观测 · 非生产授权</p>
          <p>分账上限 {{h.data.value.maxSharingBps}} bps · {{timeText(h.data.value.observedAt)}}</p>
        </template>
        <p v-else class="ui-status">未核验 · 不代表当前可收款</p>
      </article>
      <PanelFeedback :state="f.state.value" :error="f.error.value" @reload="f.load"/>
      <template v-if="f.data.value">
        <div class="ui-grid">
          <article class="ui-panel"><h2>可用抵扣金</h2><strong>{{centsText(f.data.value.account.availableCents)}}</strong></article>
          <article class="ui-panel"><h2>预留抵扣金</h2><strong>{{centsText(f.data.value.account.reservedCents)}}</strong></article>
        </div>
        <article class="ui-panel">
          <div class="ui-toolbar"><h2>抵扣金流水（最近 100 条）</h2>
            <select class="ui-input" v-model="ledgerKind" aria-label="流水类型"><option value="">全部类型</option>
              <option v-for="k in new Set(f.data.value.ledger.map(row=>row.kind))" :key="k" :value="k">{{ label(k) }}</option></select>
          </div>
          <div v-if="entries.length" class="ui-table-wrap"><table class="ui-table">
            <thead><tr><th>流水序号</th><th>类型</th><th>可用变动</th><th>变动后</th><th>预留变动</th><th>发生时间</th></tr></thead>
            <tbody><tr v-for="row in entries" :key="row.seq">
              <td>{{row.seq}}</td><td>{{label(row.kind)}}</td><td>{{centsText(row.deltaCents)}}</td><td>{{centsText(row.balanceCents)}}</td>
              <td>{{centsText(row.heldCents)}}</td><td>{{timeText(row.createdAt)}}</td>
            </tr></tbody>
          </table></div><p v-else class="ui-empty">{{ f.data.value.ledger.length?'没有符合筛选条件的流水':'暂无抵扣金流水' }}</p>
        </article>
        <article class="ui-panel">
          <div class="ui-toolbar"><h2>分账记录（最近 100 条）</h2>
            <input v-model="orderId" class="ui-input" type="search" placeholder="订单 ID" inputmode="numeric" maxlength="19" autocomplete="off" aria-label="搜索分账订单">
            <select class="ui-input" v-model="splitState" aria-label="分账状态"><option value="">全部状态</option>
              <option v-for="s in new Set(f.data.value.splits.map(row=>row.status))" :key="s" :value="s">{{ label(s) }}</option></select>
          </div>
          <div v-if="shares.length" class="ui-table-wrap"><table class="ui-table">
            <thead><tr><th>订单</th><th>收款主体</th><th>状态</th><th>分账</th><th>抵扣</th><th>退分账</th><th>退回抵扣</th></tr></thead>
            <tbody><tr v-for="row in shares" :key="row.orderId">
              <td>{{row.orderId}}</td><td>{{row.maskedMerchant??'—'}}</td><td>{{label(row.status)}}</td>
              <td>{{centsText(row.paidCents)}}</td><td>{{centsText(row.rebateCents)}}</td>
              <td>{{centsText(row.returnedCents)}}</td><td>{{centsText(row.restoredCents)}}</td>
            </tr></tbody>
          </table></div><p v-else class="ui-empty">{{ f.data.value.splits.length?'没有符合筛选条件的分账':'暂无分账记录' }}</p>
        </article>
      </template>
    </template>
    <template v-if="tab==='changes'&&canOwner">
      <form class="ui-panel ui-toolbar" @submit.prevent="openChange">
        <label>变更类型 <select v-model="kind" class="ui-input">
          <option value="AUTHORIZATION">分账授权</option><option value="SUBJECT">主体资料</option><option value="SETTLEMENT">结算资料</option>
        </select></label>
        <label v-if="kind==='AUTHORIZATION'"><input v-model="suspension" type="checkbox"> 授权已停用</label>
        <button class="ui-btn" :disabled="!action.beforeSubmit(canOwner)">提交平台</button>
      </form>
      <PanelFeedback :state="c.state.value" :error="c.error.value" @reload="c.load"/>
      <article v-if="c.data.value" class="ui-panel">
        <h2>工单记录</h2><div v-if="c.data.value.items.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>工单</th><th>类型</th><th>原因</th><th>状态</th><th>提出时间</th><th>平台受理</th></tr></thead>
          <tbody><tr v-for="row in c.data.value.items" :key="row.requestId"><td>{{row.requestId}}</td><td>{{label(row.category)}}</td>
            <td>{{label(row.reasonCode)}}</td><td>{{label(row.status)}}</td><td>{{timeText(row.openedAt)}}</td><td>{{timeText(row.handledAt)}}</td></tr></tbody>
        </table></div><p v-else class="ui-empty">此页无工单</p>
        <div class="ui-toolbar"><button class="ui-btn" :disabled="cPage===1" @click="cPage--;c.load()">上一页</button>
          <span>第 {{cPage}} 页</span><button class="ui-btn" :disabled="!c.data.value.hasMore" @click="cPage++;c.load()">下一页</button></div>
      </article>
    </template>
    <template v-if="tab==='recovery'">
      <form class="ui-toolbar" @submit.prevent="search">
        <label>达人 ID <input class="ui-input" v-model.trim="player" inputmode="numeric" maxlength="19"></label><button class="ui-btn">查询</button>
      </form>
      <PanelFeedback :state="r.state.value" :error="r.error.value" @reload="r.load"/>
      <article v-if="r.data.value" class="ui-panel">
        <h2>追偿账本</h2><div v-if="r.data.value.items.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>流水</th><th>订单</th><th>达人</th><th>计入追偿</th><th>实追</th><th>当前待追</th><th>发生时间</th></tr></thead>
          <tbody><tr v-for="row in r.data.value.items" :key="row.postingId">
            <td>{{row.postingId}}</td><td>{{row.orderId}}</td><td>{{row.name}}</td><td>{{centsText(row.chargedCents)}}</td>
            <td>{{centsText(row.recoveredCents)}}</td><td>{{centsText(row.currentDueCents)}}</td><td>{{timeText(row.postedAt)}}</td></tr></tbody>
        </table></div><p v-else class="ui-empty">此页无追偿流水</p>
        <div class="ui-toolbar"><button class="ui-btn" :disabled="rPage===1" @click="rPage--;r.load()">上一页</button>
          <span>第 {{rPage}} 页</span><button class="ui-btn" :disabled="!r.data.value.hasMore" @click="rPage++;r.load()">下一页</button></div>
      </article>
    </template>
    <template v-if="tab==='invoices'&&session?.official===false">
      <form v-if="canOwner&&i.state.value==='ready'" class="ui-panel ui-toolbar" @submit.prevent="applyInvoice">
        <label>开票月份（北京时间） <input v-model="period" type="month" class="ui-input" required></label>
        <button class="ui-btn" :disabled="!action.beforeSubmit(canOwner)">申请开票</button>
      </form>
      <PanelFeedback :state="i.state.value" :error="i.error.value" @reload="i.load"/>
      <article v-if="i.data.value" class="ui-panel"><h2>月度申请</h2>
        <div v-if="i.data.value.items.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>编号</th><th>账期</th><th>总计</th><th>折扣</th><th>净开票额</th><th>状态</th></tr></thead>
          <tbody><tr v-for="row in i.data.value.items" :key="row.requestId">
            <td>{{row.requestId}}</td><td>{{row.period}}</td><td>{{centsText(row.grossCents)}}</td><td>{{centsText(row.discountCents)}}</td>
            <td>{{centsText(row.amountCents)}}</td><td>{{label(row.state)}}</td></tr></tbody>
        </table></div><p v-else class="ui-empty">此页无开票申请</p>
        <div class="ui-toolbar"><button class="ui-btn" :disabled="iPage===1" @click="iPage--;i.load()">上一页</button>
          <span>第 {{iPage}} 页</span><button class="ui-btn" :disabled="!i.data.value.hasMore" @click="iPage++;i.load()">下一页</button></div>
      </article>
    </template>
  </section>
</template>
