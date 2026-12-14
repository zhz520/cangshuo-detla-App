<script setup lang="ts">
import { computed } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { formatCents } from '../../core/decimal.ts'
import { dashboard, endpoints, formatBps, paymentHealth, rebateBalance, receipt } from './contracts.ts'
import { useAction, useRead } from './useM1.ts'

const { api, session, can, navigate, refreshIdentity } = useMerchant()
const overview = useRead(signal => api.get(endpoints.dashboard, { decode: dashboard, signal }), () => can('orders.read') && !session.value?.official)
const rebate = useRead(signal => api.get(endpoints.finance, { decode: rebateBalance, signal }), () => can('finance.read') && !session.value?.official)
const mayReadPayment = computed(() => Boolean(session.value?.owner && !session.value.official) && can('finance.read') && can('rbac.manage'))
const payment = useRead(signal => api.get(endpoints.payment, { decode: paymentHealth, signal }), () => mayReadPayment.value)
const action = useAction()
const today = computed(() => overview.value.value?.days.at(-1))
const onDuty = computed(() => session.value?.status === 'ON_DUTY')
function toggleDuty() {
  if (!can('staff.duty')) return
  const status = onDuty.value ? 'OFF_DUTY' : 'ON_DUTY'
  action.run(() => api.prepareWrite('PUT', endpoints.duty, { decode: receipt, body: { status } }),
    async () => { await refreshIdentity(); await overview.refresh() })
}
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <div><h1>工作台</h1><p>{{ session?.clubName }}</p></div>
      <div class="ui-toolbar">
        <span class="ui-status">{{ session?.status === 'ON_DUTY' ? '在岗' : session?.status === 'OFF_DUTY' ? '下班' : '状态未确认' }}</span>
        <button v-if="can('staff.duty')" class="ui-btn ui-btn--primary" :disabled="action.busy.value" @click="toggleDuty">
          {{ onDuty ? '下班' : '上班' }}
        </button>
      </div>
    </header>
    <p v-if="action.error.value" class="ui-error" role="alert">{{ action.error.value }}
      <button v-if="action.canRetry.value" class="ui-btn" @click="action.retry">重试刚才操作</button>
    </p>
    <p v-else-if="action.status.value" class="ui-status" role="status">{{ action.status.value }}</p>
    <div v-if="session?.official" class="ui-empty">官方体验空间的模拟单不计入门店实收。</div>
    <div v-else-if="!can('orders.read')" class="ui-empty">当前账号没有经营概览权限。</div>
    <div v-else-if="overview.busy.value && !overview.value.value" class="ui-skeleton" role="status">正在读取经营概览…</div>
    <div v-else-if="overview.error.value" class="ui-error" role="alert">{{ overview.error.value }}
      <button class="ui-btn" @click="overview.refresh">重试</button>
    </div>
    <template v-else-if="overview.value.value">
      <div class="ui-grid m1-metrics">
        <article class="ui-panel"><h2>今日净实收</h2><p>{{ today ? '¥' + formatCents(today.netCents) : '—' }}</p></article>
        <article class="ui-panel"><h2>今日有效支付单</h2><p>{{ today?.paid ?? '—' }}</p></article>
        <article class="ui-panel"><h2>在岗员工</h2><p>{{ overview.value.value.onDuty }}</p></article>
        <article class="ui-panel"><h2>待审退款</h2><p>{{ overview.value.value.pending }}</p></article>
      </div>
      <div class="ui-panel">
        <header class="ui-toolbar"><h2>近 7 天（北京时间）</h2>
          <span class="ui-status">本人未关闭会话 {{ overview.value.value.chats }}</span>
          <button class="ui-btn" :disabled="overview.busy.value" @click="overview.refresh">刷新</button>
        </header>
        <div v-if="overview.value.value.days.length" class="ui-table-wrap">
          <table class="ui-table">
            <thead><tr><th scope="col">日期</th><th scope="col">有效支付单</th><th scope="col">净实收</th></tr></thead>
            <tbody><tr v-for="day in overview.value.value.days" :key="day.dayLabel"><td>{{ day.dayLabel }}</td><td>{{ day.paid }}</td><td>¥{{ formatCents(day.netCents) }}</td></tr></tbody>
          </table>
        </div>
        <p v-else class="ui-empty">暂无记录。</p>
      </div>
    </template>
    <article v-if="can('finance.read') && !session?.official" class="ui-panel">
      <h2>分账与抵扣金</h2>
      <div class="ui-grid m1-metrics">
        <div><h3>可用抵扣金</h3>
          <span v-if="rebate.value.value">¥{{ formatCents(rebate.value.value.availableCents) }}</span>
          <span v-else-if="rebate.busy.value">读取中…</span>
          <span v-else>{{ rebate.error.value || '暂无记录' }}</span>
          <button v-if="rebate.error.value" class="ui-btn" type="button" @click="rebate.refresh">重试</button>
        </div>
        <div><h3>分账授权</h3>
          <span v-if="payment.value.value?.observedLocally">隔离环境有可核验记录 · 上限 {{ formatBps(payment.value.value.maximumBps) }}</span>
          <span v-else-if="payment.busy.value">读取中…</span>
          <span v-else>当前不可核验</span>
        </div>
      </div>
    </article>
    <div v-if="can('finance.read') || can('catalog.read') || can('dispatch.write')" class="ui-panel">
      <h2>快捷入口</h2>
      <div class="ui-toolbar">
        <button v-if="can('finance.read')" class="ui-btn" @click="navigate('m1.reports')">经营分析</button>
        <button v-if="can('catalog.read')" class="ui-btn" @click="navigate('m1.invites')">邀请码</button>
        <button v-if="can('catalog.read')" class="ui-btn" @click="navigate('m1.store')">门店装修</button>
        <button v-if="can('dispatch.write')" class="ui-btn" @click="navigate('m1.dispatch')">语音与派单</button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.m1-metrics { grid-template-columns: repeat(auto-fit,minmax(155px,1fr)); }
.m1-metrics h2 { font-size: .9rem; font-weight: 600; }
.m1-metrics p { margin: .55rem 0 .1rem; font-size: 1.6rem; font-variant-numeric: tabular-nums; }
</style>
