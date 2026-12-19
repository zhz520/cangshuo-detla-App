<script setup lang="ts">
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { ElRadioButton, ElRadioGroup } from 'element-plus/es/components/radio/index'
import 'element-plus/theme-chalk/el-radio-group.css'
import 'element-plus/theme-chalk/el-radio-button.css'
import { useMerchant } from '../../core/context.ts'
import { formatCents } from '../../core/decimal.ts'
import { analytics, type WindowDays } from './contracts.ts'
import { useRead } from './useM1.ts'
import UiIcon from '../../ui/UiIcon.vue'

const TrendPlot = defineAsyncComponent(() => import('./TrendPlot.vue'))
const { api, can, session } = useMerchant()
const days = ref<WindowDays>(7)
const labels = {gmvCents:'支付 GMV',paidOrders:'付款订单',buyers:'付款人数',newUsers:'新入店'}
const metric = ref<keyof typeof labels>('gmvCents')
const {value:report,busy,error,refresh} = useRead(signal => {
  const range = days.value
  return api.get('/reports/analytics',{signal,query:{days:range},decode:data=>analytics(data,range)})
}, () => can('orders.read') && session.value?.official===false)
watch(days, () => { report.value=undefined; void refresh() })
const metrics = computed(() => {
  const rows = report.value?.trend
  if (!rows) return []
  return (Object.keys(labels) as (keyof typeof labels)[]).map(key => {
    const display = (offset: number) => {
      const day = rows.at(offset)!
      return key === 'gmvCents' ? '¥' + formatCents(day.gmvCents) : day[key].toLocaleString('zh-CN')
    }
    return { key, title:labels[key], today:display(-1), previous:display(-2) }
  })
})
const dateLabel = computed(() => days.value+' 天 · 截至 '+ report.value?.asOf+'（上海）')
</script>

<template>
  <section class="analytics">
    <div class="ui-toolbar">
      <h2>今日经营 <small>渠道确认付款 · 退款前</small></h2>
      <ElRadioGroup v-model="days" aria-label="统计周期">
        <ElRadioButton :value="7">近 7 天</ElRadioButton>
        <ElRadioButton :value="30">近 30 天</ElRadioButton>
      </ElRadioGroup>
      <button class="icon-action" aria-label="刷新经营趋势" title="刷新经营趋势" :disabled="busy" @click="refresh"><UiIcon name="refresh"/></button>
    </div>
    <div v-if="busy" class="ui-skeleton" role="status">正在读取经营趋势…</div>
    <div v-else-if="error" role="alert" class="ui-error">{{ error }} <button class="ui-btn" @click="refresh">重试</button></div>
    <template v-else-if="report">
      <div class="metrics" role="group" aria-label="选择趋势指标">
        <button v-for="item in metrics" :key="item.key" type="button" class="ui-panel metric"
          :aria-pressed="metric===item.key" @click="metric=item.key">
          <span>{{ item.title }}<UiIcon :name="item.key==='gmvCents'?'finance':item.key==='paidOrders'?'orders':item.key==='buyers'?'people':'building'"/></span>
          <strong>{{ item.today }}</strong>
          <small>昨日全天 {{ item.previous }}</small>
        </button>
      </div>
      <div class="analysis-grid">
        <article class="ui-panel">
          <header class="ui-page-head">
            <div><h2>{{ labels[metric] }}</h2><p>{{ dateLabel }}</p></div>
            <small>含今日 · 退款前</small>
          </header>
          <TrendPlot :rows="report.trend" :metric="metric" :label="labels[metric]"/>
          <details><summary>每日明细 · 成功付款，退款前</summary>
            <div class="ui-table-wrap"><table class="ui-table">
              <thead><tr><th>日期</th><th>GMV</th><th>付款订单</th><th>付款人数</th><th>新入店</th></tr></thead>
              <tbody><tr v-for="day in report.trend" :key="day.date">
                <td>{{ day.date }}</td><td>¥{{ formatCents(day.gmvCents) }}</td><td>{{ day.paidOrders }}</td><td>{{ day.buyers }}</td><td>{{ day.newUsers }}</td>
              </tr></tbody>
            </table></div>
          </details>
        </article>
        <article class="ui-panel ranking">
          <h2>商品排行 <small>近 {{ days }} 天 · GMV 前 10</small></h2>
          <ol v-if="report.ranking.length">
            <li v-for="(r,i) in report.ranking" :key="i">
              <strong>{{ String(i+1).padStart(2,'0') }}</strong>
              <div><span :title="r.name">{{ r.name }}</span><small>{{ r.paidOrders }} 单</small></div>
              <b>¥{{ formatCents(r.gmvCents) }}</b>
            </li>
          </ol>
          <p v-else class="ui-empty">本期暂无付款商品</p>
        </article>
      </div>
    </template>
  </section>
</template>
<style scoped>
.analytics { display:grid; gap:12px; grid-template-columns:minmax(0,1fr);
  --el-color-primary:var(--ui-accent); --el-color-white:var(--ui-bg); --el-border-color:var(--ui-line-strong);
  --el-radio-button-checked-text-color:var(--ui-bg);
  --el-text-color-regular:var(--ui-text-secondary); --el-fill-color-blank:var(--ui-bg);
  --el-border:1px solid var(--ui-line); --el-border-radius-base:8px; --el-font-size-base:13px; }
.analytics h2 { font-size:16px; margin:0 auto 0 0; }
.metrics { display:grid; gap:var(--ui-gap); grid-template-columns:repeat(4,minmax(0,1fr)); }
.metric { text-align:left; display:grid; gap:6px; padding:clamp(12px,1.4vw,var(--ui-space)); align-content:start; }
.metric span { display:flex; align-items:center; justify-content:space-between; color:var(--ui-text-secondary); }
.metric .ui-icon { width:20px; height:20px; color:var(--ui-accent); }
.metric strong { font-size:clamp(20px,2vw,30px); font-weight:650; line-height:1.35; font-variant-numeric:tabular-nums; }
.metric:hover,.metric[aria-pressed=true] { border-color:var(--ui-accent); }
.metric[aria-pressed=true] { background:linear-gradient(115deg,var(--ui-accent-soft),var(--ui-bg)); }
.metric[aria-pressed=true] strong { color:var(--ui-accent); }
@media(max-width:800px) { .metrics { grid-template-columns:repeat(2,minmax(0,1fr)); gap:10px; } }
.analysis-grid { display:grid; grid-template-columns:minmax(0,2fr) minmax(274px,1fr); gap:var(--ui-gap); align-items:start; }
.analytics summary,small { color:var(--ui-text-secondary); font-weight:400; font-size:12px; }
.ranking ol { list-style:none; padding:0; max-height:318px; overflow:auto; margin:12px 0 0; }
.ranking li { display:flex; gap:12px; align-items:center; padding:8px 3px; font-variant-numeric:tabular-nums; }
.ranking strong { color:var(--ui-muted); font-size:15px; }
.ranking li:nth-child(-n+3) strong { color:var(--ui-accent); }
.ranking span { display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.ranking b { margin-left:auto; max-width:48%; font-weight:550; }
@media(max-width:1150px) { .analysis-grid { grid-template-columns:minmax(0,1fr); } }
</style>
