<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { init, use, type ECharts } from 'echarts/core'
import { BarChart, LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { metricText, type Day, type Metric } from './analytics'

use([LineChart, BarChart, GridComponent, TooltipComponent, CanvasRenderer])
const props = defineProps<{ rows: Day[]; metric: Metric; label: string }>()
const host = ref<HTMLDivElement>()
let chart: ECharts | undefined
let resize: ResizeObserver | undefined
let theme: MutationObserver | undefined

function draw() {
  if (!host.value || !chart) return
  const css = getComputedStyle(host.value)
  const color = (key: string) => css.getPropertyValue('--' + key).trim()
  const { rows, metric, label } = props
  const values: bigint[] = []
  for (const row of rows) {
    const value = row[metric]
    if (value == null) {
      chart.clear()
      return
    }
    values.push(BigInt(value))
  }
  // Only bounded drawing coordinates become numbers. Labels, totals and exports use original integers.
  const peak = values.reduce((a, b) => a > b ? a : b)
  const ceiling = peak === 0n ? 4n : ((peak + 3n) / 4n) * 4n
  const coordinateMax = 100000000n
  const compact = metric === 'gmvCents' || metric === 'splitCents' ? 100n : 1n
  const axisLabel = (tick: number) => {
    const n = BigInt(Math.round(tick)) * ceiling / coordinateMax
    if (n >= 100000000n * compact) return String(n / (100000000n * compact)) + '.' + (n / (10000000n * compact)) % 10n + '亿'
    if (n >= 10000n * compact) return String(n / (10000n * compact)) + '.' + (n / (1000n * compact)) % 10n + '万'
    return metricText(metric, n)
  }
  const line = metric === 'gmvCents' || metric === 'buyers'
  chart.setOption({
    animation: false,
    grid: { top: 18, left: 6, right: 24, bottom: 14, containLabel: true },
    color: [color('chart')],
    tooltip: {
      renderMode: 'richText', trigger: 'axis', confine: true,
      axisPointer: { type: line ? 'line' : 'shadow', lineStyle: { color: color('muted') } },
      backgroundColor: color('surface'), borderColor: color('line'),
      textStyle: { color: color('ink'), fontSize: 13 },
      formatter: (points: { dataIndex: number }[]) => {
        const i = points[0]?.dataIndex
        return i === undefined ? '' : rows[i]!.date + '\n' + label + '  ' + metricText(metric, values[i]!)
      },
    },
    xAxis: {
      type: 'category', data: rows.map(d => d.date.slice(5)), boundaryGap: !line,
      axisTick: { show: false }, axisLine: { lineStyle: { color: color('line') } },
      axisLabel: { color: color('muted'), hideOverlap: true, margin: 14 },
    },
    yAxis: {
      type: 'value', min: 0, max: Number(coordinateMax), interval: Number(coordinateMax / 4n),
      splitLine: { lineStyle: { type: 'dashed', color: color('line') } },
      axisLabel: { color: color('muted'), formatter: axisLabel },
    },
    series: [{
      type: line ? 'line' : 'bar', name: label, data: values.map(v => Number(v * coordinateMax / ceiling)),
      showSymbol: rows.length === 7, symbolSize: 7, lineStyle: { width: 3 },
      areaStyle: line ? { opacity: 0.1 } : undefined,
      emphasis: { scale: false },
      barMaxWidth: 34, itemStyle: { borderRadius: [5, 5, 0, 0] },
    }],
  }, true)
  chart.getZr().refreshImmediately()
}

onMounted(() => {
  if (!host.value) return
  chart = init(host.value, undefined, { renderer: 'canvas' })
  resize = new ResizeObserver(() => {
    const el = host.value
    if (!el || !chart || !el.clientWidth || !el.clientHeight) return
    if (chart.getWidth() === el.clientWidth && chart.getHeight() === el.clientHeight) return
    chart.resize({ width: el.clientWidth, height: el.clientHeight })
    chart.getZr().refreshImmediately()
  })
  resize.observe(host.value)
  theme = new MutationObserver(draw)
  theme.observe(document.documentElement, { attributes: true, attributeFilter: ['class', 'data-palette'] })
  draw()
})
watch(() => [props.rows, props.metric], draw, { flush: 'post' })
onBeforeUnmount(() => {
  resize?.disconnect()
  theme?.disconnect()
  chart?.dispose()
  chart = undefined
})
</script>

<template>
  <div ref="host" class="trend-canvas" role="img" :aria-label="label + '每日趋势，可切换明细查看数据'" />
</template>

<style scoped>
.trend-canvas { width: 100%; height: 278px; min-width: 0; }
</style>
