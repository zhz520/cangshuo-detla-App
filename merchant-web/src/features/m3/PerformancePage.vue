<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useMerchant } from '../../core/context'
import { bps } from '../../core/decimal'
import { performance, usefulError } from './data'

const { api, can, session, leaseBlob, releaseBlob } = useMerchant()
const shopDate = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit' })
function localDate() {
  const date = Object.fromEntries(shopDate.formatToParts(new Date()).map(p => [p.type, p.value]))
  return [date.year, date.month, date.day].join('-')
}
const from = ref(localDate())
const to = ref(localDate())
const rate = ref('0')
const busy = ref(false)
const exporting = ref(false)
const error = ref('')
const exportError = ref('')
const data = ref<ReturnType<typeof performance> | null>(null)
const allowed = computed(() => !!session.value && can('cs.rank'))
const canExport = computed(() => allowed.value && !!session.value?.owner && data.value?.canExport === true)
interface Filters { from: string; to: string; commissionBps: number }
const applied = ref<Filters | null>(null)
let request: AbortController | undefined
let csv: AbortController | undefined
let downloadLink: string | undefined
let revokeTimer: ReturnType<typeof setTimeout> | undefined

function release() {
  clearTimeout(revokeTimer)
  if (downloadLink) releaseBlob(downloadLink)
  downloadLink = undefined
}
function cancel() {
  request?.abort()
  csv?.abort()
  request = csv = undefined
  release()
  busy.value = exporting.value = false
  error.value = exportError.value = ''
  data.value = null
  applied.value = null
}
function formatReportCents(v: string) {
  const negative = v.startsWith('-')
  const digits = (negative ? v.slice(1) : v).padStart(3, '0')
  return (negative ? '-' : '') + digits.slice(0, -2) + '.' + digits.slice(-2)
}
function dateMs(v: string) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(v)) return NaN
  const d = new Date(v + 'T00:00:00Z')
  return !Number.isNaN(d.valueOf()) && d.toISOString().slice(0,10) === v ? d.valueOf() : NaN
}
function period(days:number){
  to.value=localDate()
  from.value=new Date(dateMs(to.value)-(days-1)*86400000).toISOString().slice(0,10)
  search()
}
function form(): Filters | null {
  const days = (dateMs(to.value) - dateMs(from.value)) / 86400000
  if (!Number.isInteger(days) || days < 0 || days >= 93 || (from.value < '2000-01-01') || to.value > localDate()) {
    error.value = '请按上海时间选择不超过 93 天的日期范围。'
    return null
  }
  if (!/^(0|[1-9][0-9]{0,4})$/.test(rate.value) || Number(rate.value) > 10000) {
    error.value = '提成估算比例须填写 0–10000 bps 的整数。'
    return null
  }
  return { from: from.value, to: to.value, commissionBps: bps(Number(rate.value)) }
}
async function load(filters: Filters, page: number) {
  if (!allowed.value) return
  cancel()
  const scope = new AbortController()
  request = scope
  busy.value = true
  try {
    const result = await api.get('/reports/cs', { query: { ...filters, page, size: 30 }, decode: performance, signal: scope.signal })
    if (request !== scope || scope.signal.aborted || !allowed.value) return
    if (result.page !== page || result.commissionBps !== filters.commissionBps) throw new TypeError('报表上下文不一致')
    data.value = result
    applied.value = filters
  } catch (e) {
    if (request === scope && !scope.signal.aborted) error.value = usefulError(e, '无法读取客服业绩。')
  } finally { if (request === scope) busy.value = false }
}
function search() { const next = form(); if (next) void load(next, 1) }
function go(step: number) { if (applied.value && data.value) void load(applied.value, data.value.page + step) }
async function download() {
  if (!canExport.value || !applied.value || exporting.value) return
  csv?.abort()
  release()
  const scope = new AbortController()
  const query = applied.value
  csv = scope
  exporting.value = true
  exportError.value = ''
  try {
    const blob = await api.download('/reports/cs.csv', { query: { ...query },
      contentTypes: ['text/csv'], maxBytes: 8 * 1024 * 1024, signal: scope.signal })
    if (csv !== scope || scope.signal.aborted || !canExport.value) return
    downloadLink = leaseBlob(blob)
    const a = document.createElement('a')
    a.href = downloadLink
    a.download = '客服业绩-' + query.from + '-' + query.to + '.csv'
    document.body.append(a)
    try { a.click() } finally { a.remove() }
    revokeTimer = setTimeout(release, 1000)
  } catch (e) {
    if (csv === scope && !scope.signal.aborted) exportError.value = usefulError(e, 'CSV 未能下载。')
  } finally { if (csv === scope) exporting.value = false }
}
watch(() => [session.value?.epoch, can('cs.rank'), session.value?.owner] as const, () => {
  cancel()
  const date = localDate()
  from.value = to.value = date
  rate.value = '0'
  if (allowed.value) search()
}, { immediate: true, flush: 'sync' })
onBeforeUnmount(cancel)
</script>

<template>
  <section v-if="allowed" class="ui-page">
    <header class="ui-page-head"><h1>客服业绩</h1></header>
    <form class="ui-toolbar ui-panel" @submit.prevent="search">
      <button type="button" v-for="n in [1,7,30]" :key="n" class="ui-btn" :disabled="busy" @click="period(n)">{{ n===1?'今天':'近 '+n+' 天' }}</button>
      <label>起始日 <input v-model="from" type="date" class="ui-input" required :max="localDate()"></label>
      <label>截止日 <input v-model="to" type="date" class="ui-input" required :max="localDate()"></label>
      <label>提成估算 (bps) <input v-model.trim="rate" type="text" inputmode="numeric" maxlength="5" class="ui-input" required></label>
      <button type="submit" class="ui-btn" :disabled="busy">查询</button>
    </form>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
    <p v-if="busy" class="ui-skeleton" role="status">正在读取业绩…</p>
    <section v-if="data && applied" class="ui-panel">
      <div class="ui-toolbar">
        <span>{{ applied.from }} 至 {{ applied.to }}（上海）</span>
        <span>提成按 {{ formatReportCents(String(applied.commissionBps)) }}% 估算，非应付款</span>
        <button v-if="canExport" class="ui-btn" type="button" :disabled="exporting" @click="download">导出 CSV</button>
      </div>
      <p v-if="exportError" class="ui-error" role="alert">{{ exportError }}</p>
      <p v-if="!data.items.length" class="ui-empty">所选日期没有客服业绩</p>
      <div v-else class="ui-table-wrap">
        <table class="ui-table">
          <thead><tr><th>客服</th><th>净业绩</th><th>支付单</th><th>归属调整</th><th>锁客</th><th>5 小时成交</th><th>转化率</th><th>估算提成</th></tr></thead>
          <tbody><tr v-for="staff in data.items" :key="staff.id">
            <td>{{ staff.name }}</td><td>¥{{ formatReportCents(staff.netCents) }}</td><td>{{ staff.orders }}</td>
            <td>{{ staff.adjustments }}</td><td>{{ staff.lockCount }}</td><td>{{ staff.converted }}</td>
            <td>{{ staff.conversionBps === null ? '—' : formatReportCents(String(staff.conversionBps)) + '%' }}</td>
            <td>¥{{ formatReportCents(staff.estimatedCommissionCents) }}</td>
          </tr></tbody>
        </table>
      </div>
      <div class="ui-toolbar">
        <button type="button" class="ui-btn" :disabled="data.page <= 1" @click="go(-1)">上一页</button>
        <span>第 {{ data.page }} 页</span>
        <button type="button" class="ui-btn" :disabled="!data.hasMore" @click="go(1)">下一页</button>
      </div>
    </section>
  </section>
</template>
