<script setup lang="ts">
import { computed, defineAsyncComponent, ref, shallowRef, watch } from 'vue'
import { Download, Grid, TrendCharts } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context'
import { readableError } from '../../core/api'
import { analytics, conversion, metricText, reportCsv, type Analytics, type Metric, type WindowDays } from './analytics'

const chartFailed = ref(false)
const TrendChart = defineAsyncComponent({
  loader: () => import('./TrendChart.vue'),
  onError(_error, _retry, fail) {
    chartFailed.value = true
    table.value = true
    fail()
  },
})
const { session, can, api } = useAdmin()
const days = ref<WindowDays>(7)
const report = shallowRef<Analytics>()
const metric = ref<Metric>('gmvCents')
const table = ref(false)
const error = ref('')
const refresh = ref(0)
const canExport = computed(() => can('A1.read') && session.value?.roles.includes('SUPER_ADMIN'))
const finance = computed(() => can('A5.read'))
const labels = computed<Partial<Record<Metric, string>>>(() => ({
  gmvCents: '实付 GMV', paidOrders: '付款订单', buyers: '付款人数', newUsers: '新注册用户',
  csLocks: '5 小时锁客', csConverted: '转化锁数',
  ...(finance.value ? { splitCents: '现金分账' } : {}),
}))
const conversionRate = computed(() => {
  const series = report.value!.trend
  return conversion(series.reduce((n, d) => n + BigInt(d.csLocks), 0n),
    series.reduce((n, d) => n + BigInt(d.csConverted), 0n))
})
// Miniature previews share the exact daily series and an integer-only vertical scale.
function preview(values: bigint[]) {
  const max = values.reduce((a, b) => a > b ? a : b)
  return values.map((v, i) => {
    const y = max ? 24n - v * 22n / max : 24n
    return Math.round(i * 88 / (values.length - 1)) + ',' + y
  }).join(' ')
}
const cards = computed(() => {
  const series = report.value?.trend
  if (!series) return []
  return (Object.keys(labels.value) as Metric[]).map((key, index) => {
    const values = series.map(row => BigInt(row[key]!))
    return {
      key, name: key === 'buyers' ? '今日付款人数' : labels.value[key],
      value: metricText(key, key === 'buyers' ? values.at(-1)! : values.reduce((sum, v) => sum + v, 0n)),
      points: index < 4 ? preview(values) : undefined,
    }
  })
})
const ranking = computed(() => {
  const clubs = report.value?.ranking ?? []
  const max = clubs.reduce((n, c) => BigInt(c.gmvCents) > n ? BigInt(c.gmvCents) : n, 0n)
  return clubs.map(c => ({
    ...c, amount: metricText('gmvCents', BigInt(c.gmvCents)),
    width: (max ? BigInt(c.gmvCents) * 100n / max : 0n) + '%',
  }))
})

watch([days, refresh, () => session.value?.epoch], async ([period], _, cleanup) => {
  report.value = undefined
  error.value = ''
  if (!can('A1.read')) return
  if (!finance.value && metric.value === 'splitCents') metric.value = 'gmvCents'
  const ctrl = new AbortController()
  cleanup(() => ctrl.abort())
  try {
    const data = await api.get('/ops/manage/analytics', {
      query: { days: period }, signal: ctrl.signal, decode: v => analytics(v, period, finance.value),
    })
    if (!ctrl.signal.aborted) report.value = data
  } catch (e) {
    if (!ctrl.signal.aborted) error.value = readableError(e)
  }
}, { immediate: true })

function download() {
  if (!canExport.value || !report.value || report.value.days !== days.value) return
  const url = URL.createObjectURL(new Blob([reportCsv(report.value, finance.value)], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = 'platform-' + report.value.trend[0]!.date + '-' + report.value.trend.at(-1)!.date + '.csv'
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
defineExpose({ reload: () => refresh.value++ })
</script>

<template>
  <section v-if="can('A1.read')" class="analysis ui-panel">
    <header class="ui-page-head">
      <div>
        <h2>交易与增长</h2>
        <p>上海时间 · 真实付款，退款前口径<span v-if="report"> · 截至 {{ new Date(report.asOf).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false }) }}</span></p>
      </div>
      <div class="ui-toolbar">
        <el-radio-group v-model="days" aria-label="经营周期">
          <el-radio-button :value="7">近 7 天</el-radio-button>
          <el-radio-button :value="30">近 30 天</el-radio-button>
        </el-radio-group>
        <el-button v-if="canExport" :icon="Download" :disabled="!report" @click="download">导出汇总</el-button>
      </div>
    </header>
    <div v-if="error" class="ui-error" role="alert">{{ error }} <button class="ui-btn ui-btn--link" @click="refresh++">重试</button></div>
    <el-skeleton v-else-if="!report" :rows="6" animated />
    <template v-else>
      <div role="group" aria-label="切换趋势指标" class="metrics">
        <button v-for="card in cards" :key="card.key" :class="{ secondary: !card.points }"
          :aria-pressed="metric === card.key" @click="metric = card.key; table = chartFailed">
          <span>{{ card.name }}</span>
          <svg v-if="card.points" aria-hidden="true" viewBox="0 0 88 26" preserveAspectRatio="none">
            <polyline :points="card.points" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" />
          </svg>
          <strong>{{ card.value }}</strong>
        </button>
        <div class="conversion">
          <span>锁客转化率</span>
          <strong>{{ conversionRate }}</strong>
        </div>
      </div>
      <div class="ui-toolbar summary">
        <small>按锁定日统计，每个锁客窗口只计一次</small>
        <small v-if="finance">现金分账按成功日统计，未扣退佣</small>
      </div>
      <div class="figures">
        <section>
          <header class="ui-page-head">
            <h3>{{ table ? '每日明细' : labels[metric] + '趋势' }}</h3>
            <span v-if="chartFailed" class="ui-muted" role="status">图表未能加载，已切换明细</span>
            <el-button v-else link type="primary" :icon="table ? TrendCharts : Grid" @click="table = !table">
              {{ table ? '查看趋势' : '每日明细' }}
            </el-button>
          </header>
          <div v-if="table" class="ui-table-wrap daily" tabindex="0" aria-label="每日交易明细">
            <table class="ui-table">
              <thead><tr><th>日期</th><th v-for="label in labels" :key="label">{{ label }}</th></tr></thead>
              <tbody>
                <tr v-for="d in report.trend" :key="d.date">
                  <td>{{ d.date }}</td><td>{{ metricText('gmvCents', BigInt(d.gmvCents)) }}</td>
                  <td>{{ d.paidOrders }}</td><td>{{ d.buyers }}</td><td>{{ d.newUsers }}</td>
                  <td>{{ d.csLocks }}</td><td>{{ d.csConverted }}</td>
                  <td v-if="finance">{{ metricText('splitCents', BigInt(d.splitCents!)) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <TrendChart v-else :metric="metric" :rows="report.trend" :label="labels[metric]!" />
        </section>
        <section class="leaders">
          <header class="ui-page-head"><h3>俱乐部 GMV 排行</h3><small class="ui-muted">TOP 10</small></header>
          <p v-if="!ranking.length" class="ui-empty">本期暂无上榜俱乐部</p>
          <ol v-else tabindex="0" aria-label="俱乐部排行">
            <li v-for="(club, i) in ranking" :key="i">
              <b>{{ String(i + 1).padStart(2, '0') }}</b>
              <div>
                <div class="rank-line">
                  <span :title="club.name">{{ club.name }}</span>
                  <small>{{ club.paidOrders }} 单</small>
                  <strong>{{ club.amount }}</strong>
                </div>
                <div class="track"><i :style="{ width: club.width }" /></div>
              </div>
            </li>
          </ol>
        </section>
      </div>
    </template>
  </section>
</template>

<style scoped>
.analysis { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--gap); }
.metrics, .figures { display: grid; gap: 12px; grid-template-columns: repeat(4, minmax(0, 1fr)); }
.metrics:not(:has(button:nth-child(7))) .conversion { grid-column: span 2; }
.summary { color: var(--muted); gap: 4px 18px; }
.summary small { font-size: 12px; }
.metrics button, .conversion { min-width: 0; text-align: left; font-size: 13px; padding: var(--space); color: var(--muted); border-radius: 12px; border: 1px solid var(--line); background: var(--surface); }
.metrics button:not(.secondary) { display: grid; grid-template-columns: auto 1fr; align-items: center; gap: 0 10px; }
.metrics svg { justify-self: end; width: min(100%, 84px); height: 25px; color: var(--chart); overflow: hidden; }
.metrics button:nth-child(2) svg { color: var(--ok); }
.metrics button:nth-child(3) svg { color: var(--warn); }
.metrics button:nth-child(4) svg { color: #9168dc; }
.metrics .secondary, .conversion { padding: 9px 12px; display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 4px; }
.metrics .secondary strong, .conversion strong { margin: 0; font-size: 15px; }
.conversion { background: var(--surface-subtle); border: none; }
.metrics strong { grid-column: 1 / -1; }
.metrics button:hover, .metrics button[aria-pressed=true] { border-color: var(--chart); color: var(--chart); background: var(--accent-soft); }
.metrics strong { display: block; margin-top: 8px; font-size: clamp(17px, 1.45vw, 23px); color: var(--ink); line-height: 1.18; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
.metrics button[aria-pressed=true] strong { color: inherit; }
.figures { grid-template-columns: minmax(0, 1.9fr) minmax(290px, 1fr); gap: 24px; }
.figures header { min-height: 30px; margin-bottom: 12px; }
.figures h3 { font-size: 15px; margin: 0; }
.daily, ol { height: 278px; overflow: auto; margin: 0; padding: 0; }
.daily td { white-space: nowrap; }
.daily :is(td, th):not(:first-child) { text-align: right; }
.daily tr > :first-child { position: sticky; left: 0; background: var(--surface-subtle); }
.daily th:first-child { z-index: 2; }
.leaders { border-left: 1px solid var(--line); padding-left: 20px; }
li { display: grid; grid-template-columns: 24px minmax(0, 1fr); gap: 6px; padding: 5px 4px 12px 0; font-size: 13px; font-variant-numeric: tabular-nums; }
li b, small { color: var(--muted); }
li:nth-child(-n+3) b { color: var(--chart); }
.rank-line { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.rank-line span { flex: 1; min-width: 4em; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.rank-line strong { min-width: 0; overflow-wrap: anywhere; }
.track { margin-top: 8px; height: 4px; border-radius: 8px; background: var(--line); }
.track i { display: block; height: 100%; border-radius: inherit; background: var(--chart); }
@media (max-width: 1100px) {
  .figures { grid-template-columns: minmax(0, 1fr); }
  .leaders { padding: 14px 0 0; border: 0; border-top: 1px solid var(--line); }
  ol { height: auto; max-height: 278px; }
}
@media (max-width: 760px), (min-width: 901px) and (max-width: 1040px) {
  .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
  .metrics button { padding: 12px; }
  .metrics button:not(.secondary) { grid-template-columns: minmax(0, 1fr); }
  .metrics svg { grid-column: 1; grid-row: 3; margin-top: 8px; justify-self: start; width: 100%; height: 18px; }
  .metrics .secondary, .conversion { flex-direction: column; align-items: start; padding: 10px 12px; }
}
</style>
