<script setup lang="ts">
import ArtDetails from '../../ui/art/ArtDetails.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtStatsCard from '../../ui/art/ArtStatsCard.vue'
import ArtDataListCard from '../../ui/art/ArtDataListCard.vue'
import ArtIconButton from '../../ui/art/ArtIconButton.vue'
import { ElAlert } from 'element-plus/es/components/alert/index'
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { ElRadioButton, ElRadioGroup } from 'element-plus/es/components/radio/index'
import 'element-plus/theme-chalk/el-radio-group.css'
import 'element-plus/theme-chalk/el-radio-button.css'
import { useMerchant } from '../../core/context.ts'
import { formatCents } from '../../core/decimal.ts'
import { analytics, type WindowDays } from './contracts.ts'
import { useRead } from './useM1.ts'

const TrendPlot = defineAsyncComponent({ loader:()=>import('./TrendPlot.vue'), loadingComponent:ArtLoading, delay:120 })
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
      <ArtIconButton icon="refresh" aria-label="刷新经营趋势" title="刷新经营趋势" :disabled="busy" @click="refresh"/>
    </div>
    <ArtLoading v-if="busy"/>
    <ElAlert v-else-if="error" role="alert" class="ui-error" type="error" :closable="false"><template #title>{{ error }} <ArtButton class="ui-btn" @click="refresh">重试</ArtButton></template></ElAlert>
    <template v-else-if="report">
      <div class="metrics" role="group" aria-label="选择趋势指标">
        <ArtStatsCard v-for="item in metrics" :key="item.key" interactive class="metric"
          :aria-pressed="metric===item.key" @click="metric=item.key"
          :icon="item.key==='gmvCents'?'finance':item.key==='paidOrders'?'orders':item.key==='buyers'?'people':'building'"
          :title="item.title" :count="item.today" :description="'昨日全天 '+item.previous"/>
      </div>
      <div class="analysis-grid">
        <article class="art-card ui-panel">
          <header class="art-card-header ui-page-head">
            <div><h2>{{ labels[metric] }}</h2><p>{{ dateLabel }}</p></div>
            <small>含今日 · 退款前</small>
          </header>
          <TrendPlot :rows="report.trend" :metric="metric" :label="labels[metric]"/>
          <ArtDetails><template #title>每日明细 · 成功付款，退款前</template>
            <div class="ui-table-wrap"><ArtTable :data="report.trend" row-key="date" :columns="[
                { prop:'date', label:'日期', minWidth:125 },
                { prop:'gmvCents', label:'GMV', minWidth:96, align:'right' },
                { prop:'paidOrders', label:'付款订单', minWidth:96 },
                { prop:'buyers', label:'付款人数', minWidth:96 },
                { prop:'newUsers', label:'新入店', minWidth:96 },
              ]">
                <template #date="{ row:day }">{{ day.date }}</template>
                <template #gmvCents="{ row:day }">¥{{ formatCents(day.gmvCents) }}</template>
                <template #paidOrders="{ row:day }">{{ day.paidOrders }}</template>
                <template #buyers="{ row:day }">{{ day.buyers }}</template>
                <template #newUsers="{ row:day }">{{ day.newUsers }}</template>
              </ArtTable></div>
          </ArtDetails>
        </article>
        <ArtDataListCard title="商品排行" :subtitle="'近 '+days+' 天 · GMV 前 10'"
          :list="report.ranking.map(r=>({title:r.name,status:r.paidOrders+' 单',time:'¥'+formatCents(r.gmvCents)}))"/>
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
@media(max-width:800px) { .metrics { grid-template-columns:repeat(2,minmax(0,1fr)); gap:10px; } }
.analysis-grid { display:grid; grid-template-columns:minmax(0,2fr) minmax(274px,1fr); gap:var(--ui-gap); align-items:start; }
.analytics small { color:var(--ui-text-secondary); font-weight:400; font-size:12px; }
@media(max-width:1150px) { .analysis-grid { grid-template-columns:minmax(0,1fr); } }
</style>
