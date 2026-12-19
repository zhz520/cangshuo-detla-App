<script setup lang="ts">
import { computed } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { canInspectStore } from '../../core/storeSignals.ts'
import { allowed } from '../../core/routes.ts'
import { routes } from '../../app/registry.ts'
import AnalyticsPanel from './AnalyticsPanel.vue'
import UiIcon from '../../ui/UiIcon.vue'
import { formatCents } from '../../core/decimal.ts'
import { dashboard, endpoints, formatBps, paymentHealth, rebateBalance, receipt } from './contracts.ts'
import { useAction, useRead } from './useM1.ts'

const { api, session, can, navigate, refreshIdentity } = useMerchant()
const overview = useRead(signal => api.get(endpoints.dashboard, { decode: dashboard, signal }), () => can('orders.read') && !session.value?.official)
const rebate = useRead(signal => api.get(endpoints.finance, { decode: rebateBalance, signal }), () => can('finance.read') && !session.value?.official)
const mayReadPayment = computed(() => can('finance.read') && canInspectStore(session.value))
const shortcuts = computed(() => routes.filter(route =>
  allowed(route.access, session.value) && (['m1.reports','m1.invites','m1.dispatch','m1.store','m3.locks'].includes(route.id)
    || (!session.value?.official && ['m2.queue','m2.proxy','m4.players'].includes(route.id)))))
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
      <div><h1>经营概览</h1><p>{{ session?.clubName }}</p></div>
      <div class="ui-toolbar">
        <button v-if="can('orders.read') && !session?.official" class="ui-btn" :disabled="overview.busy.value" @click="overview.refresh">
          <UiIcon name="refresh"/>刷新概况
        </button>
        <span class="ui-badge" :class="onDuty ? 'ui-badge--ok' : 'ui-badge--orange'">{{ session?.status === 'ON_DUTY' ? '在岗' : session?.status === 'OFF_DUTY' ? '下班' : '状态未确认' }}</span>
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
    <AnalyticsPanel v-else/>
    <div v-if="overview.busy.value && !overview.value.value" class="ui-skeleton" role="status">正在读取经营概览…</div>
    <div v-else-if="overview.error.value" class="ui-error" role="alert">{{ overview.error.value }}
      <button class="ui-btn" @click="overview.refresh">重试</button>
    </div>
    <template v-else-if="overview.value.value">
      <div class="ui-grid m1-metrics">
        <article class="ui-panel"><h2>在岗员工</h2><p>{{ overview.value.value.onDuty }}</p></article>
        <button class="ui-panel task" @click="navigate('m2.refunds')"><span>待审退款 <UiIcon name="chevron-right"/></span><p>{{ overview.value.value.pending }}</p></button>
        <button v-if="can('cs.lock')" class="ui-panel task" @click="navigate('m3.conversations')"><span>我的未关闭会话 <UiIcon name="chevron-right"/></span><p>{{ overview.value.value.chats }}</p></button>
        <article v-else class="ui-panel"><h2>我的未关闭会话</h2><p>{{ overview.value.value.chats }}</p></article>
      </div>
      <details class="ui-panel"><summary>近 7 天订单台账 · 按订单付款时间</summary>
        <p v-if="today" class="ui-muted">今日未全退订单 {{ today.paid }} 笔，扣除退款后 ¥{{ formatCents(today.netCents) }}。台账包含尚未匹配渠道回单的订单。</p>
        <div v-if="overview.value.value.days.length" class="ui-table-wrap">
          <table class="ui-table">
            <thead><tr><th scope="col">日期</th><th scope="col">有效支付单</th><th scope="col">净实收</th></tr></thead>
            <tbody><tr v-for="day in overview.value.value.days" :key="day.dayLabel"><td>{{ day.dayLabel }}</td><td>{{ day.paid }}</td><td>¥{{ formatCents(day.netCents) }}</td></tr></tbody>
          </table>
        </div>
        <p v-else class="ui-empty">暂无记录。</p>
      </details>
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
    <div v-if="shortcuts.length" class="ui-panel">
      <h2>快捷入口</h2>
      <div class="ui-toolbar">
        <button v-for="route in shortcuts" :key="route.id" type="button" class="ui-btn" @click="navigate(route.id)">{{ route.title }}</button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.m1-metrics { grid-template-columns: repeat(auto-fit,minmax(min(155px,100%),1fr)); }
.task { text-align:left; }
.task:hover { border-color:var(--ui-accent); }
.task span { display:flex; justify-content:space-between; align-items:center; }
.m1-metrics h2,.task span { color:var(--ui-text-secondary); font-size: .9rem; font-weight: 600; }
.m1-metrics .ui-panel p { color:var(--ui-text); font-weight:600; margin: .55rem 0 .1rem; font-size: 1.6rem; font-variant-numeric: tabular-nums; }
</style>
