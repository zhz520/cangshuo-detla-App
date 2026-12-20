<script setup lang="ts">
import ArtDateField from '../../ui/art/ArtDateField.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtSearchBar from '../../ui/art/ArtSearchBar.vue'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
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
const tableSize = ref<'small' | 'default' | 'large'>('default')
const tableStripe = ref(true)
const tableBorder = ref(false)
const tableFullscreen = ref(false)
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
    <header class="art-card-header ui-page-head"><h1>客服业绩</h1></header>
    <ArtSearchBar class="art-card ui-toolbar ui-panel" @submit.prevent="search">
      <ArtButton v-for="n in [1,7,30]" :key="n" class="ui-btn" :disabled="busy" @click="period(n)">{{ n===1?'今天':'近 '+n+' 天' }}</ArtButton>
      <ArtDateField label="起始日" v-model="from" type="date" required :max="localDate()"/>
      <ArtDateField label="截止日" v-model="to" type="date" required :max="localDate()"/>
      <label>提成估算 (bps) <ElInput v-model.trim="rate" type="text" inputmode="numeric" maxlength="5" class="art-input" required/></label>
      <ArtButton native-type="submit" class="ui-btn" :disabled="busy">查询</ArtButton>
    </ArtSearchBar>
    <ElAlert v-if="error" class="ui-error" type="error" :closable="false"><template #title>{{ error }}</template></ElAlert>
    <ArtLoading v-if="busy"/>
    <section v-if="data && applied" class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="业绩明细"
        :loading="busy"
        @refresh="search"
      >
        <template #left>
          <span>{{ applied.from }} 至 {{ applied.to }}（上海）</span>
          <span>提成按 {{ formatReportCents(String(applied.commissionBps)) }}% 估算，非应付款</span>
          <ArtButton v-if="canExport" class="ui-btn" :disabled="exporting" @click="download" :loading="exporting">导出 CSV</ArtButton>
        </template>
      </ArtTableHeader>
      <ElAlert v-if="exportError" class="ui-error" type="error" :closable="false"><template #title>{{ exportError }}</template></ElAlert>
      <ArtEmpty v-if="!data.items.length">所选日期没有客服业绩</ArtEmpty>
      <div v-else class="ui-table-wrap">
        <ArtTable :data="data.items" row-key="id" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
          { prop:'name', label:'客服', minWidth:164 },
          { prop:'netCents', label:'净业绩', minWidth:96, align:'right' },
          { prop:'orders', label:'支付单', minWidth:96 },
          { prop:'adjustments', label:'归属调整', minWidth:96 },
          { prop:'lockCount', label:'锁客', minWidth:96 },
          { prop:'converted', label:'5 小时成交', minWidth:112 },
          { prop:'conversionBps', label:'转化率', minWidth:96, align:'right' },
          { prop:'estimatedCommissionCents', label:'估算提成', minWidth:96, align:'right' },
        ]">
          <template #name="{ row:staff }">{{ staff.name }}</template>
          <template #netCents="{ row:staff }">¥{{ formatReportCents(staff.netCents) }}</template>
          <template #orders="{ row:staff }">{{ staff.orders }}</template>
          <template #adjustments="{ row:staff }">{{ staff.adjustments }}</template>
          <template #lockCount="{ row:staff }">{{ staff.lockCount }}</template>
          <template #converted="{ row:staff }">{{ staff.converted }}</template>
          <template #conversionBps="{ row:staff }">{{ staff.conversionBps === null ? '—' : formatReportCents(String(staff.conversionBps)) + '%' }}</template>
          <template #estimatedCommissionCents="{ row:staff }">¥{{ formatReportCents(staff.estimatedCommissionCents) }}</template>
        </ArtTable>
      </div>
      <div class="ui-toolbar">
        <ArtButton class="ui-btn" :disabled="data.page <= 1" @click="go(-1)">上一页</ArtButton>
        <span>第 {{ data.page }} 页</span>
        <ArtButton class="ui-btn" :disabled="!data.hasMore" @click="go(1)">下一页</ArtButton>
      </div>
    </section>
  </section>
</template>
