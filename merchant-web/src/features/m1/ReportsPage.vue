<script setup lang="ts">
import { computed, onScopeDispose, ref, watch } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { formatCents } from '../../core/decimal.ts'
import { endpoints, finishedDays, formatBps, message, reports, validateRange } from './contracts.ts'
import { useRead } from './useM1.ts'

const { api, session, can, leaseBlob, releaseBlob } = useMerchant()
const initial = finishedDays()
const from = ref(initial.from), to = ref(initial.to), applied = ref(initial), offset = ref(0)
const error = ref(''), exporting = ref(false), exportError = ref('')
let exportController: AbortController | undefined
let exportUrl: string | undefined
let releaseTimer: number | undefined
const selected = computed(() => from.value === applied.value.from && to.value === applied.value.to)
const size = 25
function clearExport() {
  exportController?.abort()
  exportController = undefined
  exporting.value = false
  if (releaseTimer !== undefined) window.clearTimeout(releaseTimer)
  if (exportUrl) releaseBlob(exportUrl)
  exportUrl = undefined
}
watch(() => session.value?.epoch, () => {
  clearExport(); exportError.value = ''; error.value = ''; offset.value = 0
  applied.value = finishedDays(); from.value = applied.value.from; to.value = applied.value.to
}, { flush: 'sync' })
onScopeDispose(clearExport)
const state = useRead(signal => api.get(endpoints.reports, {
  decode: reports, query: { ...applied.value, offset: offset.value, limit: size }, signal,
}), () => can('finance.read') && !session.value?.official)
function range(days:number) {
  to.value=finishedDays().to
  from.value=new Date(Date.parse(to.value+'T00:00:00Z')-(days-1)*86400000).toISOString().slice(0,10)
  search()
}
function search() {
  try { applied.value = validateRange(from.value, to.value); offset.value = 0; error.value = ''; void state.refresh() }
  catch (problem) { error.value = message(problem) }
}
function page(step: number) {
  offset.value = Math.max(0, offset.value + step * size)
  void state.refresh()
}
async function exportCsv() {
  if (!session.value || !selected.value || exporting.value || !state.value.value || !can('finance.read')) return
  clearExport()
  const controller = new AbortController()
  exportController = controller
  const epoch = session.value.epoch
  const range = { ...applied.value }
  exportError.value = ''; exporting.value = true
  try {
    const blob = await api.download(endpoints.csv, { query: range, signal: controller.signal,
      contentTypes: ['text/csv'], maxBytes: 5 * 1024 * 1024 })
    if (controller.signal.aborted || session.value?.epoch !== epoch) return
    const url = leaseBlob(blob)
    exportUrl = url
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = '门店经营分析-' + range.from + '-' + range.to + '.csv'
    anchor.click()
    releaseTimer = window.setTimeout(() => { if (exportUrl === url) { releaseBlob(url); exportUrl = undefined } }, 1000)
  } catch (problem) { if (!controller.signal.aborted) exportError.value = message(problem) }
  finally { if (exportController === controller) exporting.value = false }
}
const reasonNames: Record<string, string> = { COMPLAINT: '投诉', PLAYER_REQUEST: '玩家申请', OTHER: '其他' }
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head"><div><h1>经营分析</h1><p>已结束的上海自然日，最多 31 天。</p></div></header>
    <p v-if="session?.official" class="ui-empty">官方体验空间不生成实际营收报告。</p>
    <template v-else>
      <form class="ui-toolbar ui-panel" @submit.prevent="search">
        <button type="button" v-for="n in [1,7,30]" :key="n" class="ui-btn" :disabled="state.busy.value || exporting" @click="range(n)">{{ n===1?'昨日':'最近 '+n+' 个完整日' }}</button>
        <label>起始日期 <input v-model="from" class="ui-input" type="date" required></label>
        <label>截止日期 <input v-model="to" class="ui-input" type="date" required></label>
        <button class="ui-btn ui-btn--primary" :disabled="state.busy.value || exporting">查询</button>
        <button type="button" class="ui-btn" :disabled="!selected || state.busy.value || !state.value.value || exporting" @click="exportCsv">
          {{ exporting ? '正在导出…' : '导出 CSV' }}
        </button>
      </form>
      <p v-if="error || exportError" class="ui-error" role="alert">{{ error || exportError }}</p>
      <p v-if="state.busy.value" class="ui-status" role="status">正在读取报表…</p>
      <p v-if="state.error.value" class="ui-error" role="alert">{{ state.error.value }}
        <button type="button" class="ui-btn" @click="state.refresh">重试</button>
      </p>
      <template v-if="state.value.value && !state.busy.value">
        <article class="ui-panel">
          <h2>本期与上期</h2>
          <div class="ui-table-wrap">
            <table class="ui-table">
              <thead><tr><th>周期</th><th>实付</th><th>实付订单</th><th>首购 / 老客人数</th><th>老客率</th><th>优惠核销</th><th>队列退款率</th><th>队列已退</th></tr></thead>
              <tbody>
                <tr v-for="(period, i) in [state.value.value.current, state.value.value.previous]" :key="period.from">
                  <td>{{ i === 0 ? '本期' : '前一等长周期' }}<br>{{ period.from }} 至 {{ period.to }}</td>
                  <td>¥{{ formatCents(period.paidCents) }}</td><td>{{ period.paidOrders }}</td>
                  <td>{{ period.newPayingCustomers }} / {{ period.returningCustomers }}</td><td>{{ formatBps(period.returningBps) }}</td>
                  <td>{{ period.couponOrders }} 单 · ¥{{ formatCents(period.couponCents) }}</td>
                  <td>{{ formatBps(period.refundBps) }}</td><td>¥{{ formatCents(period.cohortRefundedCents) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p>老客指周期开始前已有实付订单的支付用户；队列退款按这些订单截至查询时的成功退款计。</p>
        </article>
        <article class="ui-panel">
          <h2>毛利日报</h2>
          <div v-if="state.value.value.daily.length" class="ui-table-wrap"><table class="ui-table">
            <thead><tr><th>事件日</th><th>实付订单</th><th>实付</th><th>实退</th><th>净现金服务费</th><th>达人分成</th><th>现金口径毛利</th></tr></thead>
            <tbody><tr v-for="day in state.value.value.daily" :key="day.date">
              <td>{{ day.date }}</td><td>{{ day.paidOrders }}</td><td>¥{{ formatCents(day.paidCents) }}</td>
              <td>¥{{ formatCents(day.refundedCents) }}</td><td>¥{{ formatCents(day.netCashFeeCents) }}</td>
              <td>¥{{ formatCents(day.playerEarnedCents) }}</td><td>¥{{ formatCents(day.cashMarginCents) }}</td>
            </tr></tbody>
          </table></div>
          <p v-else class="ui-empty">暂无日报。</p>
          <p>按资金事件日统计，不代表最终到账或通过外部对账。</p>
        </article>
        <article class="ui-panel">
          <div class="ui-toolbar"><h2>商品退款</h2>
            <button type="button" class="ui-btn" :disabled="offset === 0" @click="page(-1)">上一页</button>
            <button type="button" class="ui-btn" :disabled="!state.value.value.hasMore" @click="page(1)">下一页</button>
          </div>
          <div v-if="state.value.value.products.length" class="ui-table-wrap"><table class="ui-table">
            <thead><tr><th>商品编号</th><th>实付订单</th><th>实付金额</th><th>已退款订单</th><th>退款率</th><th>已退金额</th></tr></thead>
            <tbody><tr v-for="product in state.value.value.products" :key="product.productId">
              <td>{{ product.productId }}</td><td>{{ product.paidOrders }}</td><td>¥{{ formatCents(product.paidCents) }}</td>
              <td>{{ product.refundedOrders }}</td><td>{{ formatBps(product.refundBps) }}</td><td>¥{{ formatCents(product.cohortRefundedCents) }}</td>
            </tr></tbody>
          </table></div>
          <p v-else class="ui-empty">此周期暂无实付商品。</p>
          <ul v-if="state.value.value.refundReasons.length">
            <li v-for="reason in state.value.value.refundReasons" :key="reason.kind">
              {{ reasonNames[reason.kind] ?? reason.kind }}：{{ reason.refunds }} 笔，¥{{ formatCents(reason.amountCents) }}
            </li>
          </ul>
        </article>
      </template>
    </template>
  </section>
</template>
