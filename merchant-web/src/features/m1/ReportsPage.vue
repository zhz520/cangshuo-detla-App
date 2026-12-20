<script setup lang="ts">
import ArtDateField from '../../ui/art/ArtDateField.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtSearchBar from '../../ui/art/ArtSearchBar.vue'
import { ElAlert } from 'element-plus/es/components/alert/index'
import { computed, onScopeDispose, ref, watch } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { formatCents } from '../../core/decimal.ts'
import { endpoints, finishedDays, formatBps, message, reports, validateRange } from './contracts.ts'
import { useRead } from './useM1.ts'

const { api, session, can, leaseBlob, releaseBlob } = useMerchant()
const initial = finishedDays()
const from = ref(initial.from), to = ref(initial.to), applied = ref(initial), offset = ref(0)
const tableSize = ref<'small' | 'default' | 'large'>('default')
const tableStripe = ref(true)
const tableBorder = ref(false)
const tableFullscreen = ref(false)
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
    <header class="art-card-header ui-page-head"><div><h1>经营分析</h1><p>已结束的上海自然日，最多 31 天。</p></div></header>
    <ArtEmpty v-if="session?.official">官方体验空间不生成实际营收报告。</ArtEmpty>
    <template v-else>
      <ArtSearchBar class="art-card ui-toolbar ui-panel" @submit.prevent="search">
        <ArtButton v-for="n in [1,7,30]" :key="n" class="ui-btn" :disabled="state.busy.value || exporting" @click="range(n)">{{ n===1?'昨日':'最近 '+n+' 个完整日' }}</ArtButton>
        <ArtDateField label="起始日期" v-model="from" type="date" required/>
        <ArtDateField label="截止日期" v-model="to" type="date" required/>
        <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="state.busy.value || exporting">查询</ArtButton>
        <ArtButton class="ui-btn" :disabled="!selected || state.busy.value || !state.value.value || exporting" @click="exportCsv" :loading="exporting">导出 CSV</ArtButton>
      </ArtSearchBar>
      <ElAlert v-if="error || exportError" class="ui-error" type="error" :closable="false"><template #title>{{ error || exportError }}</template></ElAlert>
      <ArtLoading v-if="state.busy.value"/>
      <ElAlert v-if="state.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ state.error.value }}
        <ArtButton class="ui-btn" @click="state.refresh">重试</ArtButton>
      </template></ElAlert>
      <template v-if="state.value.value && !state.busy.value">
        <article class="art-card ui-panel">
          <h2>本期与上期</h2>
          <div class="ui-table-wrap">
            <ArtTable :data="[state.value.value.current, state.value.value.previous]" row-key="from" :columns="[
              { prop:'from', label:'周期', minWidth:164 },
              { prop:'paidCents', label:'实付', minWidth:96, align:'right' },
              { prop:'paidOrders', label:'实付订单', minWidth:96 },
              { prop:'newPayingCustomers', label:'首购 / 老客人数', minWidth:154 },
              { prop:'returningBps', label:'老客率', minWidth:96, align:'right' },
              { prop:'couponOrders', label:'优惠核销', minWidth:96 },
              { prop:'refundBps', label:'队列退款率', minWidth:98, align:'right' },
              { prop:'cohortRefundedCents', label:'队列已退', minWidth:96, align:'right' },
            ]">
              <template #from="{ row:period, $index:i }">{{ i === 0 ? '本期' : '前一等长周期' }}<br>{{ period.from }} 至 {{ period.to }}</template>
              <template #paidCents="{ row:period }">¥{{ formatCents(period.paidCents) }}</template>
              <template #paidOrders="{ row:period }">{{ period.paidOrders }}</template>
              <template #newPayingCustomers="{ row:period }">{{ period.newPayingCustomers }} / {{ period.returningCustomers }}</template>
              <template #returningBps="{ row:period }">{{ formatBps(period.returningBps) }}</template>
              <template #couponOrders="{ row:period }">{{ period.couponOrders }} 单 · ¥{{ formatCents(period.couponCents) }}</template>
              <template #refundBps="{ row:period }">{{ formatBps(period.refundBps) }}</template>
              <template #cohortRefundedCents="{ row:period }">¥{{ formatCents(period.cohortRefundedCents) }}</template>
            </ArtTable>
          </div>
          <p>老客指周期开始前已有实付订单的支付用户；队列退款按这些订单截至查询时的成功退款计。</p>
        </article>
        <article class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
          <ArtTableHeader
            v-model:table-size="tableSize"
            v-model:stripe="tableStripe"
            v-model:border="tableBorder"
            v-model:fullscreen="tableFullscreen"
            title="毛利日报"
            :loading="state.busy.value"
            @refresh="state.refresh"
          />
          <div v-if="state.value.value.daily.length" class="ui-table-wrap"><ArtTable :data="state.value.value.daily" row-key="date" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
              { prop:'date', label:'事件日', minWidth:125 },
              { prop:'paidOrders', label:'实付订单', minWidth:96 },
              { prop:'paidCents', label:'实付', minWidth:96, align:'right' },
              { prop:'refundedCents', label:'实退', minWidth:96, align:'right' },
              { prop:'netCashFeeCents', label:'净现金服务费', minWidth:112, align:'right' },
              { prop:'playerEarnedCents', label:'达人分成', minWidth:96, align:'right' },
              { prop:'cashMarginCents', label:'现金口径毛利', minWidth:112, align:'right' },
            ]">
              <template #date="{ row:day }">{{ day.date }}</template>
              <template #paidOrders="{ row:day }">{{ day.paidOrders }}</template>
              <template #paidCents="{ row:day }">¥{{ formatCents(day.paidCents) }}</template>
              <template #refundedCents="{ row:day }">¥{{ formatCents(day.refundedCents) }}</template>
              <template #netCashFeeCents="{ row:day }">¥{{ formatCents(day.netCashFeeCents) }}</template>
              <template #playerEarnedCents="{ row:day }">¥{{ formatCents(day.playerEarnedCents) }}</template>
              <template #cashMarginCents="{ row:day }">¥{{ formatCents(day.cashMarginCents) }}</template>
            </ArtTable></div>
          <ArtEmpty v-else>暂无日报。</ArtEmpty>
          <p>按资金事件日统计，不代表最终到账或通过外部对账。</p>
        </article>
        <article class="art-card ui-panel">
          <div class="ui-toolbar"><h2>商品退款</h2>
            <ArtButton class="ui-btn" :disabled="offset === 0" @click="page(-1)">上一页</ArtButton>
            <ArtButton class="ui-btn" :disabled="!state.value.value.hasMore" @click="page(1)">下一页</ArtButton>
          </div>
          <div v-if="state.value.value.products.length" class="ui-table-wrap"><ArtTable :data="state.value.value.products" row-key="productId" :columns="[
              { prop:'productId', label:'商品编号', minWidth:96 },
              { prop:'paidOrders', label:'实付订单', minWidth:96 },
              { prop:'paidCents', label:'实付金额', minWidth:96, align:'right' },
              { prop:'refundedOrders', label:'已退款订单', minWidth:98 },
              { prop:'refundBps', label:'退款率', minWidth:96, align:'right' },
              { prop:'cohortRefundedCents', label:'已退金额', minWidth:96, align:'right' },
            ]">
              <template #productId="{ row:product }">{{ product.productId }}</template>
              <template #paidOrders="{ row:product }">{{ product.paidOrders }}</template>
              <template #paidCents="{ row:product }">¥{{ formatCents(product.paidCents) }}</template>
              <template #refundedOrders="{ row:product }">{{ product.refundedOrders }}</template>
              <template #refundBps="{ row:product }">{{ formatBps(product.refundBps) }}</template>
              <template #cohortRefundedCents="{ row:product }">¥{{ formatCents(product.cohortRefundedCents) }}</template>
            </ArtTable></div>
          <ArtEmpty v-else>此周期暂无实付商品。</ArtEmpty>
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
